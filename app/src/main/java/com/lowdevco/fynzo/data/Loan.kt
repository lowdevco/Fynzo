package com.lowdevco.fynzo.data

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
    val percent = original?.let { (100.0 * (it - owed).coerceAtLeast(0) / it).toInt().coerceAtMost(100) }
    val emi = recurring.firstOrNull {
        it.loanAccountId == loan.account.id && it.deletedAt == null && (it.remaining ?: 1) > 0 && it.amount > 0
    }
    val left = emi?.let { e -> e.remaining ?: ((owed + e.amount - 1) / e.amount).toInt() }
    var last = emi?.nextDueDate
    if (emi != null && left != null) repeat((left - 1).coerceAtLeast(0)) { last = nextDue(last!!, emi.cycle, emi.scheduleDay()) }
    return LoanStatus(owed, original, percent, emi, left, last.takeIf { (left ?: 0) > 0 })
}

/** "7.25" -> 725 basis points, for interest rates up to 50%. */
fun parseRate(text: String) = parseAmount(text, "INR")?.takeIf { it in 0..5_000 }?.toInt()
