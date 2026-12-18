package com.lowdevco.fynzo.data

import java.time.LocalDate

/** Id of the seeded "Bills" category (see SeedCategories). */
const val BILLS_CATEGORY_ID = "default-expense-bills"
const val SALARY_CATEGORY_ID = "default-income-salary"

/**
 * The due date one cycle after [epochDay].
 * shortcut: a bill on the 31st drifts to the 28th after February; store the original day if users notice.
 */
fun nextDue(epochDay: Long, cycle: Cycle): Long {
    val d = LocalDate.ofEpochDay(epochDay)
    return when (cycle) {
        Cycle.WEEKLY -> d.plusWeeks(1)
        Cycle.MONTHLY -> d.plusMonths(1)
        Cycle.YEARLY -> d.plusYears(1)
    }.toEpochDay()
}

/** Roughly what a subscription costs per month, for the total at the top of the list. */
fun monthlyCost(amount: Long, cycle: Cycle): Long = when (cycle) {
    Cycle.WEEKLY -> amount * 52 / 12
    Cycle.MONTHLY -> amount
    Cycle.YEARLY -> amount / 12
}

/** "due today", "due tomorrow", "3 days overdue" or "due in 5 days". */
fun dueLabel(dueDay: Long, today: Long): String = when (val days = dueDay - today) {
    0L -> "due today"
    1L -> "due tomorrow"
    -1L -> "1 day overdue"
    else -> if (days < 0) "${-days} days overdue" else "due in $days days"
}

/**
 * Monthly EMI for a [total] repaid over [months] (no interest added: enter the total you'll pay).
 * shortcut: rounds down, so the last EMI can be a few paise short of the total; fine for tracking.
 */
fun emiInstallment(total: Long, months: Int): Long = total / months

/**
 * Unused budget per category from last month's [previous] rows, to add to this month's limit.
 * shortcut: carries one month only (no chaining through older months) and never carries overspending.
 */
fun rolloverCarry(previous: List<BudgetRow>): Map<String, Long> =
    previous.associate { it.budget.categoryId to (it.budget.amount - it.spent).coerceAtLeast(0) }

/** How far along an EMI is. [paid] and [total] are null when the tenure isn't known (EMIs from before v4). */
data class EmiProgress(val paid: Int?, val total: Int?, val left: Int, val repaid: Long?, val outstanding: Long)

fun emiProgress(s: Subscription): EmiProgress? {
    val left = s.remaining ?: return null
    val paid = s.totalPayments?.let { (it - left).coerceAtLeast(0) }
    return EmiProgress(paid, s.totalPayments, left, paid?.let { it * s.amount }, left * s.amount)
}
