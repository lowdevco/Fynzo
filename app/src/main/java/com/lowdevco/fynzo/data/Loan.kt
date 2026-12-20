package com.lowdevco.fynzo.data

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** Fixed monthly payments at a nominal annual rate, rounded once to minor currency units. */
fun loanRepayment(principal: Long, annualBps: Int, months: Int): Long? {
    if (principal <= 0 || annualBps !in 0..5000 || months !in 1..600) return null
    if (annualBps == 0) return principal
    val mc = MathContext.DECIMAL128
    val rate = annualBps.toBigDecimal().divide(120000.toBigDecimal(), mc)
    val growth = (BigDecimal.ONE + rate).pow(months, mc)
    return try {
        (principal.toBigDecimal() * rate * growth * months.toBigDecimal())
            .divide(growth - BigDecimal.ONE, 0, RoundingMode.HALF_UP).longValueExact()
    } catch (_: ArithmeticException) {
        null
    }
}

fun Subscription.contractTotal(): Long? {
    val count = totalPayments ?: return null
    if (count !in 1..600 || finalExtra < 0 || amount !in 1..(Long.MAX_VALUE - finalExtra) / count) return null
    return amount * count + finalExtra
}


/**
 * Where a loan stands. [owed] comes from the loan account's balance; [repaidPercent] needs the original
 * amount. [emi] is the active recurring EMI paying into it, with its payments left and last due date.
 */
data class LoanStatus(
    val owed: Long,
    val original: Long?,
    val repaidPercent: Int?,
    val emi: Subscription?,
    val paymentsLeft: Int?,
    val lastPayment: Long?,
)

fun loanStatus(loan: AccountWithBalance, recurring: List<Subscription>): LoanStatus {
    val owed = (-loan.balance).coerceAtLeast(0)
    val original = loan.account.targetAmount?.takeIf { it > 0 }
    val percent = (loan.account.loanTotal ?: original)?.let { (100.0 * (it - owed).coerceAtLeast(0) / it).toInt().coerceAtMost(100) }
    val emi = recurring.firstOrNull {
        it.loanAccountId == loan.account.id && it.deletedAt == null && (it.remaining ?: 1) > 0 && it.amount > 0
    }
    val left = emi?.let { e -> paymentsToClear(owed, e.amount).let { n -> e.remaining?.let { minOf(it, n) } ?: n } }
    var last = emi?.nextDueDate
    if (emi != null && left != null) repeat((left - 1).coerceAtLeast(0)) { last = nextDue(last!!, emi.cycle, emi.scheduleDay()) }
    return LoanStatus(owed, original, percent, emi, left, last.takeIf { (left ?: 0) > 0 })
}

/** EMIs of [amount] still needed to clear [owed], capped at the 600-month maximum term. */
fun paymentsToClear(owed: Long, amount: Long): Int =
    if (owed <= 0 || amount <= 0) 0 else ((owed - 1) / amount + 1).coerceAtMost(600).toInt()

/** Linked EMIs capped by what their loan still owes, so prepaid or paid-off loans stop showing payments. */
fun List<Subscription>.cappedByLoans(accounts: List<AccountWithBalance>): List<Subscription> = map { s ->
    val loan = accounts.find { it.account.id == s.loanAccountId && it.account.type == AccountType.LOAN } ?: return@map s
    val n = paymentsToClear(-loan.balance, s.amount)
    s.copy(remaining = s.remaining?.let { minOf(it, n) } ?: n)
}

/** "7.25" -> 725 basis points, for interest rates up to 50%. */
fun parseRate(text: String) = parseAmount(text, "INR")?.takeIf { it in 0..5_000 }?.toInt()
