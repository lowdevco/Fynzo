package com.lowdevco.fynzo.ui.dashboard

import com.lowdevco.fynzo.data.Txn
import com.lowdevco.fynzo.data.TxnRow
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.Cycle
import com.lowdevco.fynzo.data.Subscription
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.YearMonth

class DashboardDataTest {
    private val nov = YearMonth.of(2026, 11)
    private val dec = YearMonth.of(2026, 12)

    private fun row(type: TxnType, amount: Long, month: YearMonth, category: String? = null) = TxnRow(
        Txn(accountId = "a", categoryId = category, amount = amount, type = type, date = month.atDay(5).toEpochDay()),
        accountName = "A", currency = "INR", toAccountName = null, categoryName = category, categoryColor = null,
    )

    @Test fun totalsPerMonthIgnoreTransfers() {
        val rows = listOf(
            row(TxnType.INCOME, 1000, dec), row(TxnType.EXPENSE, 300, dec),
            row(TxnType.TRANSFER, 500, dec), row(TxnType.EXPENSE, 200, nov),
        )
        assertEquals(
            listOf(MonthTotal(nov, 0, 200), MonthTotal(dec, 1000, 300)),
            monthlyTotals(rows, listOf(nov, dec)),
        )
    }

    @Test fun categoriesSortedAndFoldedIntoOther() {
        val rows = listOf(
            row(TxnType.EXPENSE, 50, dec, "Food"), row(TxnType.EXPENSE, 70, dec, "Food"),
            row(TxnType.EXPENSE, 100, dec, "Bills"), row(TxnType.EXPENSE, 10, dec, "Fun"),
            row(TxnType.EXPENSE, 5, dec, "Gym"), row(TxnType.EXPENSE, 1, dec),
            row(TxnType.EXPENSE, 999, nov, "Food"), row(TxnType.INCOME, 999, dec, "Salary"),
        )
        assertEquals(
            listOf("Food" to 120L, "Bills" to 100L, "Other" to 16L),
            spendingByCategory(rows, dec, top = 2).map { it.name to it.total },
        )
        // With room for everything, no "Other" and uncategorised gets its own row.
        assertEquals(5, spendingByCategory(rows, dec, top = 5).size)
    }
}

class InsightsTest {
    private fun row(amount: Long, date: java.time.LocalDate, category: String?, type: TxnType = TxnType.EXPENSE) = TxnRow(
        Txn(accountId = "a", categoryId = category, amount = amount, type = type, date = date.toEpochDay()),
        accountName = "A", currency = "INR", toAccountName = null, categoryName = category, categoryColor = null,
    )

    @Test fun comparesSameDaysOfLastMonth() {
        val today = java.time.LocalDate.of(2026, 12, 10)
        val rows = listOf(
            row(1300, today.minusDays(2), "Food"), row(1000, java.time.LocalDate.of(2026, 11, 5), "Food"),
            row(5000, java.time.LocalDate.of(2026, 11, 25), "Food"), // after the 10th last month: not compared
            row(900, today, "Bills"), row(1000, java.time.LocalDate.of(2026, 11, 3), "Bills"), // -10%: too small
            row(400, today, "Shopping"), // nothing last month: no comparison
        )
        val (total, changes) = spendingChanges(rows, today)
        assertEquals(SpendChange("Total", 2600, 2000), total)
        assertEquals(30, total!!.percent)
        assertEquals(listOf(SpendChange("Food", 1300, 1000)), changes)
    }

    @Test fun zeroBeforeSpendDoesNotDivideByZero() {
        val today = java.time.LocalDate.of(2026, 12, 10)
        val rows = listOf(
            row(500, today, "Food"),
            row(0, java.time.LocalDate.of(2026, 11, 5), "Food"),
        )
        val (total, changes) = spendingChanges(rows, today)
        assertEquals(null, total)
        assertEquals(emptyList<SpendChange>(), changes)
    }

    @Test fun forecastAddsUpcomingRecurringAndDailySpend() {
        val today = java.time.LocalDate.of(2026, 12, 10) // 21 days left
        val rows = listOf(row(1000, today.minusDays(1), "Food"), row(50_000, today, "Salary", TxnType.INCOME))
        val recurring = listOf(
            Subscription(name = "Salary", amount = 30_000, cycle = Cycle.MONTHLY, nextDueDate = java.time.LocalDate.of(2026, 12, 31).toEpochDay(), accountId = "a", type = TxnType.INCOME),
            Subscription(name = "Gym", amount = 100, cycle = Cycle.WEEKLY, nextDueDate = java.time.LocalDate.of(2026, 12, 12).toEpochDay(), accountId = "a"), // 12, 19, 26
            Subscription(name = "EMI", amount = 500, cycle = Cycle.WEEKLY, nextDueDate = java.time.LocalDate.of(2026, 12, 12).toEpochDay(), accountId = "a", remaining = 1),
            Subscription(name = "No account", amount = 999, cycle = Cycle.MONTHLY, nextDueDate = java.time.LocalDate.of(2026, 12, 20).toEpochDay()),
        )
        val f = forecastMonthEnd(10_000, rows, recurring, today)!!
        assertEquals(100L, f.dailySpend) // 1000 over 10 days
        assertEquals(30_000L, f.incomeDue)
        assertEquals(800L, f.billsDue) // 3 gym weeks + the last EMI
        assertEquals(10_000L + 30_000 - 800 - 100 * 21, f.balance)
        assertEquals(null, forecastMonthEnd(0, rows, recurring, java.time.LocalDate.of(2026, 12, 31)))

        // Unpaid rent that is overdue or due today still has to come out this month.
        for (due in listOf(5, 10)) {
            val rent = Subscription(name = "Rent", amount = 25_000, cycle = Cycle.MONTHLY, nextDueDate = java.time.LocalDate.of(2026, 12, due).toEpochDay(), accountId = "a")
            assertEquals(25_000L, forecastMonthEnd(10_000, rows, listOf(rent), today)!!.billsDue)
        }
    }
}
