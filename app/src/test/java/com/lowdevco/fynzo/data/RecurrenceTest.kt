package com.lowdevco.fynzo.data

import com.lowdevco.fynzo.work.Reminder
import com.lowdevco.fynzo.work.reminders
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class RecurrenceTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    @Test fun nextDueMovesOneCycle() {
        assertEquals(day(2026, 12, 25), nextDue(day(2026, 12, 18), Cycle.WEEKLY))
        assertEquals(day(2027, 1, 18), nextDue(day(2026, 12, 18), Cycle.MONTHLY))
        assertEquals(day(2027, 2, 28), nextDue(day(2027, 1, 31), Cycle.MONTHLY)) // short month clamps
        assertEquals(day(2027, 12, 18), nextDue(day(2026, 12, 18), Cycle.YEARLY))
    }

    @Test fun monthlyCostNormalisesCycles() {
        assertEquals(1200L, monthlyCost(1200, Cycle.MONTHLY))
        assertEquals(1000L, monthlyCost(12000, Cycle.YEARLY))
        assertEquals(433L, monthlyCost(100, Cycle.WEEKLY)) // 100 * 52 / 12
    }

    @Test fun dueLabels() {
        val today = day(2026, 12, 18)
        assertEquals("due today", dueLabel(today, today))
        assertEquals("due tomorrow", dueLabel(today + 1, today))
        assertEquals("due in 5 days", dueLabel(today + 5, today))
        assertEquals("1 day overdue", dueLabel(today - 1, today))
        assertEquals("3 days overdue", dueLabel(today - 3, today))
    }

    @Test fun reminderLinesCoverBillsCardsAndPeople() {
        val today = day(2026, 12, 18)
        assertEquals(emptyList<Reminder>(), reminders(emptyList(), emptyList(), emptyList(), today, "INR"))
        val subs = listOf(
            Subscription(name = "Rent", amount = 1500000, cycle = Cycle.MONTHLY, nextDueDate = today),
            Subscription(name = "Netflix", amount = 19900, cycle = Cycle.MONTHLY, nextDueDate = today + 1),
        )
        val card = { due: Int, balance: Long ->
            AccountWithBalance(Account(name = "HDFC", type = AccountType.CREDIT, openingBalance = 0, dueDay = due), balance)
        }
        val cards = listOf(card(19, -250050), card(19, 0), card(25, -100)) // owed + due tomorrow, nothing owed, not due yet
        val debts = listOf(
            DebtRow(Debt(person = "Rahul", direction = DebtDirection.LENT, amount = 1000, date = 0, dueDate = today), repaid = 400),
            DebtRow(Debt(person = "Amit", direction = DebtDirection.BORROWED, amount = 500, date = 0, dueDate = today + 1), repaid = 0),
        )
        val all = reminders(subs, cards, debts, today, "INR")
        assertEquals(listOf("Rent", "Netflix"), all.mapNotNull { it.entry?.name }) // only these can be marked as paid
        assertEquals(all.size, all.map { it.tag }.toSet().size)
        val lines = all.map { "${it.title}: ${it.text}".replace('\u00A0', ' ') }
        assertEquals(
            listOf(
                "Rent: ₹15,000.00 is due today",
                "Netflix: ₹199.00 is due tomorrow",
                "HDFC bill: ₹2,500.50 is due tomorrow",
                "Rahul owes you ₹6.00: Due today",
                "Repay Amit ₹5.00: Due tomorrow",
            ),
            lines,
        )
    }

    @Test fun shortMonthDoesNotChangeSchedule() {
        val feb = nextDue(day(2027, 1, 31), Cycle.MONTHLY, 31)
        assertEquals(day(2027, 3, 31), nextDue(feb, Cycle.MONTHLY, 31))
        assertEquals(day(2027, 3, 28), nextDue(feb, Cycle.MONTHLY, 28))
    }
}

class EmiProgressTest {
    @Test fun ongoingEmiShowsPaidRepaidAndLeft() {
        // ₹30,000 over 12 months, 4 already paid before adding it to Fynzo.
        val emi = Subscription(name = "Phone", amount = emiInstallment(30_000, 12), cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 8, totalPayments = 12)
        assertEquals(EmiProgress(paid = 4, total = 12, left = 8, repaid = 10_000, outstanding = 20_000), emiProgress(emi))
        // Paying one more moves one month from "left" to "paid".
        assertEquals(5, emiProgress(emi.copy(remaining = 7))!!.paid)
        // EMIs saved before tenure existed still show what's left.
        assertEquals(EmiProgress(null, null, 8, null, 20_000), emiProgress(emi.copy(totalPayments = null)))
        assertEquals(null, emiProgress(emi.copy(remaining = null))) // not an EMI
    }

    @Test fun finalEmiPaymentClearsBalance() {
        val s = Subscription(name = "Test", amount = 33, remaining = 3, totalPayments = 3,
            nextDueDate = 1, cycle = Cycle.MONTHLY, finalExtra = 1)
        assertEquals(100L, (1..3).sumOf { s.dueAmount(it) })
        assertEquals(34L, emiProgress(s.copy(remaining = 1))!!.outstanding)
        assertEquals(100L, emiProgress(s.copy(remaining = 0))!!.repaid)
    }
}
