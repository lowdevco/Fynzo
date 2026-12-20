package com.lowdevco.fynzo.data

import java.time.LocalDate
import java.time.YearMonth

/** [day] of [month], moved to the month's last day when the month is shorter (e.g. 31 → 28 Feb). */
private fun YearMonth.clampedDay(day: Int): LocalDate = atDay(day.coerceIn(1, lengthOfMonth()))

/** The latest statement date on or before [today] for a card whose statement comes on [statementDay]. */
fun lastStatementDate(statementDay: Int, today: Long): Long {
    val t = LocalDate.ofEpochDay(today)
    val thisMonth = YearMonth.from(t).clampedDay(statementDay)
    return (if (thisMonth <= t) thisMonth else YearMonth.from(t).minusMonths(1).clampedDay(statementDay)).toEpochDay()
}

/** The next payment due date on or after [today] for a card due on [dueDay] each month. */
fun nextCardDueDate(dueDay: Int, today: Long): Long {
    val t = LocalDate.ofEpochDay(today)
    val thisMonth = YearMonth.from(t).clampedDay(dueDay)
    return (if (thisMonth >= t) thisMonth else YearMonth.from(t).plusMonths(1).clampedDay(dueDay)).toEpochDay()
}

/** What a credit card shows: spending since the last statement, what is owed, when it's due and the limit. */
data class CardStatus(val cycleSpend: Long, val owed: Long, val dueDate: Long?, val limit: Long? = null) {
    val available get() = limit?.let { it - owed }
    /** Percent of the limit in use; above 30% can lower a credit score. */
    val usedPercent get() = limit?.takeIf { it > 0 }?.let { (owed * 100 / it).toInt() }
}

fun cardStatus(card: AccountWithBalance, expenses: List<Txn>, today: Long, fdBalance: Long? = null): CardStatus {
    val from = card.account.statementDay?.let { lastStatementDate(it, today) + 1 } ?: (today - 30)
    val inCycle = expenses.filter { it.deletedAt == null && it.accountId == card.account.id && it.date in from..today }
    // Refunds (income on the card) take back spending from the same cycle.
    val spend = (inCycle.filter { it.type == TxnType.EXPENSE }.sumOf { it.amount } -
        inCycle.filter { it.type == TxnType.INCOME }.sumOf { it.amount }).coerceAtLeast(0)
    return CardStatus(
        spend, (-card.balance).coerceAtLeast(0), card.account.dueDay?.let { nextCardDueDate(it, today) }, cardLimit(card.account, fdBalance),
    )
}
