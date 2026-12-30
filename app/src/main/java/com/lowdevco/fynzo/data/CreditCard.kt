package com.lowdevco.fynzo.data

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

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

data class CardBill(val due: Long, val amount: Long)

/**
 * What is owed on a card and when, soonest first: an unpaid bill whose due date has passed stays (overdue)
 * until it is covered, and the rest is due on the next due date. Spending after a bill's statement isn't
 * part of that bill, so it never keeps a paid bill open. [txns] must reach back 62 days.
 */
fun cardBills(card: AccountWithBalance, txns: List<Txn>, today: Long): List<CardBill> {
    val a = card.account
    val dueDay = a.dueDay
    val owed = -card.balance
    if (a.type != AccountType.CREDIT || dueDay == null || owed <= 0) return emptyList()
    fun unpaid(statement: Long) = (owed - txns.filter {
        it.deletedAt == null && it.accountId == a.id && it.type != TxnType.INCOME && it.date > statement
    }.sumOf { it.amount }).coerceAtLeast(0)

    val last = lastStatementDate(dueDay, today) // the latest due date up to today
    val created = Instant.ofEpochMilli(a.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    // shortcut: with no statement day, assumes the usual 20 days between statement and due date.
    val overdue = if (last == today || created > last) 0
        else unpaid(a.statementDay?.let { lastStatementDate(it, last - 1) } ?: (last - 20))
    val next = nextCardDueDate(dueDay, today)
    val nextBill = if (a.statementDay == null) owed else unpaid(lastStatementDate(a.statementDay, next - 1))
    return listOf(
        CardBill(last, overdue),
        // This bill is already paid: newer spending is due a month later.
        CardBill(if (nextBill > overdue) next else nextCardDueDate(dueDay, next + 1), owed - overdue),
    ).filter { it.amount > 0 }
}

/** What a credit card shows: spending since the last statement, what is owed, when it's due and the limit. */
data class CardStatus(val cycleSpend: Long, val owed: Long, val dueDate: Long?, val limit: Long? = null, val overdue: Long = 0) {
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
    val bill = cardBills(card, expenses, today).firstOrNull()
    return CardStatus(
        spend, (-card.balance).coerceAtLeast(0), bill?.due ?: card.account.dueDay?.let { nextCardDueDate(it, today) },
        cardLimit(card.account, fdBalance), bill?.takeIf { it.due < today }?.amount ?: 0,
    )
}
