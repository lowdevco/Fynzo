package com.lowdevco.fynzo.ui.dashboard

import com.lowdevco.fynzo.data.dueAmount
import com.lowdevco.fynzo.data.scheduleDay
import com.lowdevco.fynzo.data.Subscription
import com.lowdevco.fynzo.data.TxnRow
import com.lowdevco.fynzo.data.TxnType
import com.lowdevco.fynzo.data.nextDue
import java.time.LocalDate
import java.time.YearMonth

data class MonthTotal(val month: YearMonth, val income: Long, val expense: Long)
data class CategorySpend(val name: String, val color: Int?, val total: Long)

/** Income and expense per month, in the order of [months]. Transfers are not counted. */
fun monthlyTotals(rows: List<TxnRow>, months: List<YearMonth>): List<MonthTotal> {
    val byMonth = rows.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.txn.date)) }
    return months.map { m ->
        val list = byMonth[m].orEmpty()
        MonthTotal(
            m,
            list.filter { it.txn.type == TxnType.INCOME }.sumOf { it.txn.amount },
            list.filter { it.txn.type == TxnType.EXPENSE }.sumOf { it.txn.amount },
        )
    }
}

/** This month's expenses per category, biggest first; anything past [top] folds into "Other". */
fun spendingByCategory(rows: List<TxnRow>, month: YearMonth, top: Int = 5): List<CategorySpend> {
    val sorted = rows
        .filter { it.txn.type == TxnType.EXPENSE && YearMonth.from(LocalDate.ofEpochDay(it.txn.date)) == month }
        .groupBy { it.txn.categoryId }
        .map { (_, list) ->
            CategorySpend(list[0].categoryName ?: "Uncategorised", list[0].categoryColor, list.sumOf { it.txn.amount })
        }
        .sortedByDescending { it.total }
    if (sorted.size <= top + 1) return sorted
    return sorted.take(top) + CategorySpend("Other", null, sorted.drop(top).sumOf { it.total })
}

/** A category whose spending changed a lot compared with the same days last month. */
data class SpendChange(val name: String, val now: Long, val before: Long) {
    val percent get() = ((now - before) * 100.0 / before).toInt() // Double: no Long overflow, toInt saturates
}

/**
 * Compares this month so far with the same days of last month (1st to today's date), so early in
 * the month spending isn't always "down". Returns the total change and up to [top] categories
 * that moved by at least [minPercent] percent.
 */
fun spendingChanges(rows: List<TxnRow>, today: LocalDate, top: Int = 3, minPercent: Int = 20): Pair<SpendChange?, List<SpendChange>> {
    val thisFrom = today.withDayOfMonth(1)
    val last = YearMonth.from(today).minusMonths(1)
    val lastTo = last.atDay(minOf(today.dayOfMonth, last.lengthOfMonth()))
    fun spend(from: LocalDate, to: LocalDate) = rows.filter {
        it.txn.type == TxnType.EXPENSE && LocalDate.ofEpochDay(it.txn.date) in from..to
    }
    val now = spend(thisFrom, today)
    val before = spend(last.atDay(1), lastTo)
    val total = SpendChange("Total", now.sumOf { it.txn.amount }, before.sumOf { it.txn.amount }).takeIf { it.before > 0 }
    val beforeBy = before.groupBy { it.txn.categoryId }.mapValues { (_, l) -> l.sumOf { it.txn.amount } }
    val changes = now.groupBy { it.txn.categoryId }
        .mapNotNull { (id, l) ->
            val b = beforeBy[id]?.takeIf { it > 0 } ?: return@mapNotNull null
            SpendChange(l[0].categoryName ?: "Uncategorised", l.sumOf { it.txn.amount }, b)
        }
        .filter { kotlin.math.abs(it.percent) >= minPercent }
        .sortedByDescending { kotlin.math.abs(it.now - it.before) }
        .take(top)
    return total to changes
}

data class Forecast(val balance: Long, val dailySpend: Long, val incomeDue: Long, val billsDue: Long, val monthEnd: LocalDate)

/**
 * End-of-month balance: today's balance, plus recurring income and minus recurring bills/EMIs still
 * due this month (only ones linked to an account), minus the average daily spending so far for each
 * day left. shortcut: bills already paid this month also raise the daily average, so this leans cautious.
 */
fun forecastMonthEnd(balance: Long, rows: List<TxnRow>, recurring: List<Subscription>, today: LocalDate): Forecast? {
    val end = YearMonth.from(today).atEndOfMonth()
    val daysLeft = end.toEpochDay() - today.toEpochDay()
    if (daysLeft <= 0) return null
    val spentSoFar = rows.filter {
        it.txn.type == TxnType.EXPENSE && LocalDate.ofEpochDay(it.txn.date) in today.withDayOfMonth(1)..today
    }.sumOf { it.txn.amount }
    val daily = spentSoFar / today.dayOfMonth
    var income = 0L
    var bills = 0L
    for (s in recurring) {
        if (s.accountId == null) continue
        var due = s.nextDueDate
        var left = s.remaining ?: Int.MAX_VALUE
        while (due <= end.toEpochDay() && left > 0) {
            // Overdue and due-today entries are still unpaid (paying moves nextDueDate), so they count too.
            if (s.type == TxnType.INCOME) income += s.dueAmount(left) else bills += s.dueAmount(left)
            due = nextDue(due, s.cycle, s.scheduleDay())
            left--
        }
    }
    return Forecast(balance + income - bills - daily * daysLeft, daily, income, bills, end)
}
