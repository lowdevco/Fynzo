package com.lowdevco.fynzo.data

import java.time.Instant
import java.time.ZoneId
import kotlin.math.pow
import kotlin.math.roundToLong

/** Money moving in (+) or out (-) of [accountId] on a day. */
private fun Txn.flowFor(accountId: String): Long = when {
    type == TxnType.TRANSFER && toAccountId == this.accountId -> 0
    type == TxnType.TRANSFER && toAccountId == accountId -> amount
    type == TxnType.TRANSFER && this.accountId == accountId -> -amount
    type == TxnType.INCOME && this.accountId == accountId -> amount
    type == TxnType.EXPENSE && this.accountId == accountId -> -amount
    else -> 0
}

/**
 * Estimated FD value on [onDay] with quarterly compounding, the usual for Indian bank FDs. Every
 * deposit grows from its own date; withdrawals stop growing from theirs. Interest stops at maturity.
 * An estimate: banks round per quarter and may pay out instead of compounding.
 */
fun fdValue(fd: Account, txns: List<Txn>, onDay: Long): Long {
    val until = minOf(onDay, fd.maturityDate ?: onDay)
    val quarterly = (fd.interestRate ?: 0) / 40_000.0 // basis points per year -> fraction per quarter
    val createdDay = Instant.ofEpochMilli(fd.createdAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    // Future-dated flows count at face value (0 quarters), like the balance does, so a
    // not-yet-started FD isn't worth zero.
    val flows = listOf((fd.startDate ?: createdDay) to fd.openingBalance) +
        txns.filter { it.deletedAt == null }.map { it.date to it.flowFor(fd.id) }
    if (flows.sumOf { it.second } <= 0L) return 0L
    return flows.sumOf { (day, amount) ->
        val quarters = 4 * (until - day).coerceAtLeast(0) / 365.0
        (amount * (1 + quarterly).pow(quarters)).roundToLong()
    }
}

/** Card limit: a fixed amount, or [Account.fdLimitPercent] of the backing FD's balance. */
fun cardLimit(card: Account, fdBalance: Long?): Long? =
    if (card.securedByFdId != null && fdBalance != null) fdBalance.coerceAtLeast(0) * (card.fdLimitPercent ?: 100) / 100 else card.creditLimit
