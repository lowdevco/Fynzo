package com.lowdevco.fynzo.data

import com.lowdevco.fynzo.ui.stats.periodStats
import org.junit.Assert.assertEquals
import org.junit.Test

class UpcomingTest {
    private val today = 20805L
    private fun acc(id: String, type: AccountType, balance: Long, f: (Account) -> Account = { it }) =
        AccountWithBalance(f(Account(id = id, name = id, type = type, openingBalance = 0)), balance)

    @Test fun collectsEverythingDueInOrder() {
        val items = upcomingItems(
            today = today, until = today + 30,
            recurring = listOf(
                Subscription(name = "Netflix", amount = 199, cycle = Cycle.WEEKLY, nextDueDate = today - 2, accountId = "bank"), // overdue, then weekly
                Subscription(name = "EMI", amount = 2500, cycle = Cycle.MONTHLY, nextDueDate = today + 5, accountId = "bank", remaining = 1, totalPayments = 12),
                Subscription(name = "Salary", amount = 50000, cycle = Cycle.MONTHLY, nextDueDate = today + 14, type = TxnType.INCOME),
                Subscription(name = "Paid off", amount = 1, cycle = Cycle.MONTHLY, nextDueDate = today, remaining = 0),
            ),
            accounts = listOf(
                acc("card", AccountType.CREDIT, -3800) { it.copy(dueDay = 19) },
                acc("fd", AccountType.FD, 100_000) { it.copy(maturityDate = today + 20) },
                acc("jar", AccountType.GOAL, 1000) { it.copy(deadline = today + 40, targetAmount = 5000) }, // after the window
            ),
            debts = listOf(
                DebtRow(Debt(person = "Rahul", direction = DebtDirection.LENT, amount = 3000, date = 0, dueDate = today + 2, accountId = "bank"), repaid = 1000),
                DebtRow(Debt(person = "Amit", direction = DebtDirection.BORROWED, amount = 500, date = 0, dueDate = today + 60), repaid = 0), // after the window
                DebtRow(Debt(person = "Done", direction = DebtDirection.LENT, amount = 500, date = 0, dueDate = today), repaid = 500),
            ),
            fdFlows = emptyList(),
            recentTxns = emptyList(),
            money = { "₹$it" },
        )
        assertEquals(
            listOf(
                "Netflix" to -199L, "card bill" to -3800L, "Rahul pays you back" to 2000L, "EMI" to -2500L, "Netflix" to -199L,
                "Netflix" to -199L, "Salary" to 50000L, "Netflix" to -199L, "fd matures" to 0L, "Netflix" to -199L,
            ),
            items.map { it.title to it.amount },
        )
        assertEquals(true, items.first().overdue) // Netflix due 2 days ago shows today
        assertEquals(today, items.first().date)
        assertEquals(false, items.single { it.title == "Salary" }.affectsBalance) // no account set
        assertEquals("EMI 12 of 12", items.single { it.title == "EMI" }.detail)
    }

    @Test fun periodStatsLeaveOutTransfers() {
        fun row(amount: Long, type: TxnType, cat: String?, account: String = "Bank") = TxnRow(
            Txn(accountId = account, categoryId = cat, amount = amount, type = type, date = 0), account, "INR", null, cat, null,
        )
        val s = periodStats(
            listOf(
                row(50_000, TxnType.INCOME, "Salary"), row(6_000, TxnType.EXPENSE, "Food"), row(4_000, TxnType.EXPENSE, "Food", "Card"),
                row(10_000, TxnType.EXPENSE, "Rent"), row(20_000, TxnType.TRANSFER, null),
            ),
            days = 10,
        )
        assertEquals(listOf(50_000L, 20_000L, 30_000L, 2_000L), listOf(s.income, s.expense, s.net, s.perDay))
        assertEquals(60, s.savingsRate)
        assertEquals(listOf("Food" to 10_000L, "Rent" to 10_000L), s.categories.map { it.name to it.total })
        assertEquals(2, s.categories.first().count)
        assertEquals(listOf("Bank" to 16_000L, "Card" to 4_000L), s.accounts)
        assertEquals(listOf(10_000L, 6_000L, 4_000L), s.biggest.map { it.txn.amount })
    }
}
