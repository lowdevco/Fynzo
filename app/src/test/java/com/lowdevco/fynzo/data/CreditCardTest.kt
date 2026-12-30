package com.lowdevco.fynzo.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class CreditCardTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    @Test fun statementAndDueDates() {
        assertEquals(day(2026, 12, 15), lastStatementDate(15, day(2026, 12, 18)))
        assertEquals(day(2026, 11, 20), lastStatementDate(20, day(2026, 12, 18)))
        assertEquals(day(2026, 12, 18), lastStatementDate(18, day(2026, 12, 18))) // statement day itself
        assertEquals(day(2027, 2, 28), lastStatementDate(31, day(2027, 3, 5))) // short February
        assertEquals(day(2027, 1, 5), nextCardDueDate(5, day(2026, 12, 18)))
        assertEquals(day(2026, 12, 18), nextCardDueDate(18, day(2026, 12, 18)))
        assertEquals(day(2027, 2, 28), nextCardDueDate(30, day(2027, 2, 10)))
    }

    @Test fun cycleSpendOwedAndDue() {
        val today = day(2026, 12, 18)
        val card = AccountWithBalance(
            Account(id = "c", name = "Card", type = AccountType.CREDIT, openingBalance = 0, statementDay = 15, dueDay = 5), -900,
        )
        val txns = listOf(
            Txn(accountId = "c", amount = 300, type = TxnType.EXPENSE, date = day(2026, 12, 16)),
            Txn(accountId = "c", amount = 200, type = TxnType.EXPENSE, date = day(2026, 12, 15)), // on statement day: last cycle
            Txn(accountId = "other", amount = 999, type = TxnType.EXPENSE, date = day(2026, 12, 17)),
            Txn(accountId = "c", amount = 50, type = TxnType.INCOME, date = day(2026, 12, 17)), // refund: takes back spending this cycle
            Txn(accountId = "c", amount = 500, type = TxnType.EXPENSE, date = day(2026, 12, 17), deletedAt = 1L), // deleted: ignored
        )
        assertEquals(CardStatus(250, 900, day(2027, 1, 5)), cardStatus(card, txns, today))
        // A secured card's limit never goes negative, and with no limit there is no "% used".
        assertEquals(0L, cardLimit(card.account.copy(securedByFdId = "fd"), -5_000))
        assertEquals(null, CardStatus(0, 900, null, limit = 0).usedPercent)
    }
}

class CardBillTest {
    private fun day(m: Int, d: Int) = LocalDate.of(2026, m, d).toEpochDay()
    private val account = Account(id = "c", name = "Card", type = AccountType.CREDIT, openingBalance = 0, statementDay = 1, dueDay = 19, createdAt = 0)
    private fun spent(amount: Long, on: Long) = Txn(accountId = "c", amount = amount, type = TxnType.EXPENSE, date = on)

    @Test fun unpaidBillStaysOverdueUntilCovered() {
        val txns = listOf(spent(5000, day(11, 25)), spent(300, day(12, 10))) // billed 1 Dec; the second one 1 Jan
        val jan19 = LocalDate.of(2027, 1, 19).toEpochDay()
        fun bills(balance: Long, today: Long) = cardBills(AccountWithBalance(account, balance), txns, today)
        assertEquals(listOf(CardBill(day(12, 19), 5300)), bills(-5300, day(12, 19))) // due today: not overdue yet
        assertEquals(listOf(CardBill(day(12, 19), 5000), CardBill(jan19, 300)), bills(-5300, day(12, 22)))
        assertEquals(listOf(CardBill(day(12, 19), 1000), CardBill(jan19, 300)), bills(-1300, day(12, 22))) // part paid
        assertEquals(listOf(CardBill(jan19, 300)), bills(-300, day(12, 22))) // paid
        assertEquals(listOf(CardBill(jan19, 300)), bills(-300, day(12, 18))) // paid early: nothing due tomorrow
        assertEquals(emptyList<CardBill>(), bills(0, day(12, 22)))
    }

    @Test fun cardAddedAfterTheDueDateIsNotOverdue() {
        val added = java.time.Instant.parse("2026-12-21T12:00:00Z").toEpochMilli()
        val bills = cardBills(AccountWithBalance(account.copy(createdAt = added), -5000), emptyList(), day(12, 22))
        assertEquals(listOf(LocalDate.of(2027, 1, 19).toEpochDay()), bills.map { it.due })
    }

    @Test fun withoutStatementDayRecentSpendingIsNotOverdue() {
        val card = AccountWithBalance(account.copy(statementDay = null), -800)
        val bills = cardBills(card, listOf(spent(800, day(12, 10))), day(12, 22))
        assertEquals(listOf(CardBill(LocalDate.of(2027, 1, 19).toEpochDay(), 800)), bills)
    }
}

class RolloverTest {
    @Test fun carriesOnlyUnusedAmounts() {
        val rows = listOf(
            BudgetRow(Budget(categoryId = "food", amount = 5000, month = "2026-11"), "Food", 0, spent = 3800),
            BudgetRow(Budget(categoryId = "bills", amount = 2000, month = "2026-11"), "Bills", 0, spent = 2600),
        )
        assertEquals(mapOf("food" to 1200L, "bills" to 0L), rolloverCarry(rows))
    }
}

class NetWorthTest {
    @Test fun addsEverythingYouOwnAndSubtractsDebts() {
        val acc = { name: String, type: AccountType, balance: Long, extra: (Account) -> Account ->
            AccountWithBalance(extra(Account(id = name, name = name, type = type, openingBalance = balance)), balance)
        }
        val nw = netWorth(
            accounts = listOf(
                acc("Bank", AccountType.SAVINGS, 10_000) { it },
                acc("Card", AccountType.CREDIT, -2_000) { it },
                acc("FD", AccountType.FD, 100_000) { it.copy(interestRate = 700, startDate = 0) },
                acc("Jar", AccountType.GOAL, 3_000) { it },
            ),
            assets = listOf(Asset(name = "Gold", kind = AssetKind.GOLD, value = 5_000), Asset(name = "Old FD", kind = AssetKind.FD, value = 999)),
            debts = listOf(
                DebtRow(Debt(person = "A", direction = DebtDirection.LENT, amount = 1_000, date = 0), repaid = 400),
                DebtRow(Debt(person = "B", direction = DebtDirection.BORROWED, amount = 700, date = 0), repaid = 0),
            ),
            recurring = listOf(
                Subscription(name = "Phone EMI", amount = 2_500, cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 4),
                Subscription(name = "Netflix", amount = 199, cycle = Cycle.MONTHLY, nextDueDate = 0),
            ),
            fdFlows = emptyList(),
            today = 365,
        )
        assertEquals(NetWorth(everyday = 8_000, fds = 107_186, jars = 3_000, assets = 5_000, owedToYou = 600, youOwe = 700, loans = 10_000), nw)
        assertEquals(113_086L, nw.total)
    }

    @Test fun includesEmiFinalExtraOnlyWhilePaymentsRemain() {
        val nw = netWorth(
            accounts = emptyList(),
            assets = emptyList(),
            debts = emptyList(),
            recurring = listOf(
                Subscription(name = "Active EMI", amount = 1_000, finalExtra = 250, cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 2),
                Subscription(name = "Paid EMI", amount = 1_000, finalExtra = 250, cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 0),
            ),
            fdFlows = emptyList(),
            today = 0,
        )
        assertEquals(2_250L, nw.loans)
        assertEquals(-2_250L, nw.total)
    }
}
