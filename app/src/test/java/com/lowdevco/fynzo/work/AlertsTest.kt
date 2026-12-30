package com.lowdevco.fynzo.work

import com.lowdevco.fynzo.data.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class AlertsTest {
    private fun budget(name: String, amount: Long, spent: Long) =
        BudgetRow(Budget(id = name, categoryId = name, amount = amount, month = "2026-12"), name, 0, spent)
    private fun acc(name: String, type: AccountType, balance: Long, f: (Account) -> Account) =
        AccountWithBalance(f(Account(id = name, name = name, type = type, openingBalance = 0)), balance)
    private fun String.plain() = replace('\u00A0', ' ')

    @Test fun reminderComesAtTheChosenTimeEvenAfterALateRun() {
        val nine = 9 * 60
        assertEquals(LocalDateTime.of(2026, 12, 22, 9, 0), nextReminder(LocalDateTime.of(2026, 12, 22, 7, 0), nine))
        assertEquals(LocalDateTime.of(2026, 12, 23, 9, 0), nextReminder(LocalDateTime.of(2026, 12, 22, 14, 10), nine))
        assertEquals(LocalDateTime.of(2026, 12, 23, 9, 0), nextReminder(LocalDateTime.of(2026, 12, 22, 9, 0), nine))
    }

    @Test fun budgetsAlertAt80PercentAndWhenOver() {
        fun keys(spent: Long, carry: Long = 0) = currentAlerts(listOf(budget("Food", 1000, spent)), mapOf("Food" to carry), emptyList(), "INR")
        assertEquals(emptyList<Alert>(), keys(799))
        assertEquals(listOf("budget:Food:1000:80"), keys(800).map { it.key })
        assertEquals(1, keys(1000).size) // exactly used up is not over
        val over = keys(1200)
        assertEquals(listOf("budget:Food:1000:80", "budget:Food:1000:over"), over.map { it.key })
        assertEquals(null, over.first().text) // only the stronger one is shown
        assertEquals("You've spent ₹2.00 more than this month's limit.", over.last().text!!.plain())
        assertEquals(1, keys(1200, carry = 300).size) // carried-over budget raises the limit
    }

    @Test fun jarAlertsOnceItsTargetIsReached() {
        val jars = listOf(
            acc("Trip", AccountType.GOAL, 5000) { it.copy(targetAmount = 5000) },
            acc("Car", AccountType.GOAL, 4999) { it.copy(targetAmount = 5000) },
            acc("Open", AccountType.GOAL, 4999) { it },
        )
        assertEquals(listOf("Trip reached its target"), currentAlerts(emptyList(), emptyMap(), jars, "INR").map { it.title })
    }

    @Test fun dailyReminderCoversFdsAndJarDeadlines() {
        val today = 20809L
        fun fd(name: String, matures: Long, balance: Long = 100_000) = acc(name, AccountType.FD, balance) { it.copy(openingBalance = balance, maturityDate = matures) }
        fun jar(name: String, deadline: Long, balance: Long = 1000) = acc(name, AccountType.GOAL, balance) { it.copy(targetAmount = 5000, deadline = deadline) }
        val lines = reminders(emptyList(), listOf(
            fd("SBI", today + 1), fd("Axis", today - 1), fd("Closed", today - 1, balance = 0), fd("Later", today + 2),
            jar("Trip", today + 7), jar("Bike", today), jar("Soon", today + 3), jar("Done", today + 1, balance = 5000),
        ), emptyList(), today, "INR").map { "${it.title}: ${it.text}".plain() }
        assertEquals(listOf(
            "SBI: Matures tomorrow (about ₹1,000.00)",
            "Axis: Matured 1 day ago (about ₹1,000.00). Close it to move the money.",
            "Trip jar: Due in 7 days, ₹40.00 to go",
            "Bike jar: Due today, ₹40.00 to go",
        ), lines)
    }

    @Test fun autoAddedEntriesAreGrouped() {
        val milk = Subscription(name = "Milk", amount = 100, cycle = Cycle.WEEKLY, nextDueDate = 0)
        val rent = Subscription(name = "Rent", amount = 1_000_000, cycle = Cycle.MONTHLY, nextDueDate = 0)
        assertEquals(listOf("Milk: ₹2.00 recorded (2 payments)", "Rent: ₹10,000.00 recorded"),
            autoAddLines(listOf(milk to 100L, milk.copy(nextDueDate = 7) to 100L, rent to 1_000_000L), "INR").map { it.plain() })
    }
}
