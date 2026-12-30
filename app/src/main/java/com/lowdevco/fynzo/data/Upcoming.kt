package com.lowdevco.fynzo.data

/**
 * One thing coming up. [amount] is + for money in, - for money out, 0 for reminders only (FD maturity,
 * jar deadline). [affectsBalance]: it moves your everyday balance when it happens.
 */
data class Upcoming(
    val date: Long,
    val title: String,
    val detail: String,
    val amount: Long,
    val affectsBalance: Boolean,
    val overdue: Boolean = false,
)

/**
 * Everything due from today to [until]: recurring bills/income/EMIs (each occurrence), card bills,
 * lend/borrow due dates, FD maturities and jar deadlines. Overdue items are shown on today.
 * [recentTxns]: the last 62 days, to tell which card bills are paid (see [cardBills]).
 */
fun upcomingItems(
    today: Long,
    until: Long,
    recurring: List<Subscription>,
    accounts: List<AccountWithBalance>,
    debts: List<DebtRow>,
    fdFlows: List<Txn>,
    recentTxns: List<Txn>,
    money: (Long) -> String,
): List<Upcoming> {
    val items = mutableListOf<Upcoming>()
    val names = accounts.associate { it.account.id to it.account.name }
    val everyday = accounts.filter { it.account.type.isEveryday }.map { it.account.id }.toSet()

    for (s in recurring.cappedByLoans(accounts)) {
        var due = s.nextDueDate
        var left = s.remaining ?: Int.MAX_VALUE
        val sign = if (s.type == TxnType.INCOME) 1 else -1
        val kind = when {
            s.type == TxnType.INCOME -> "Income"
            s.remaining != null -> "EMI"
            else -> "Bill"
        }
        while (due <= until && left > 0) {
            // For EMIs: which payment this is when the tenure is known, else how many are left after it.
            val emiLeft = when {
                s.remaining == null -> ""
                s.totalPayments != null -> " ${s.totalPayments - left + 1} of ${s.totalPayments}"
                else -> " · ${left - 1} left after this"
            }
            items += Upcoming(
                date = maxOf(due, today),
                title = s.name,
                detail = listOfNotNull(kind + emiLeft, s.accountId?.let { names[it] }, "added automatically".takeIf { s.autoAdd }).joinToString(" · "),
                amount = sign * s.dueAmount(left),
                affectsBalance = s.accountId != null && s.accountId in everyday,
                overdue = due < today,
            )
            due = nextDue(due, s.cycle, s.scheduleDay())
            left--
        }
    }
    for (a in accounts) {
        val acc = a.account
        for ((due, amount) in cardBills(a, recentTxns, today)) {
            // Paying the card moves money bank -> card: the debt is already inside your total balance.
            if (due <= until) items += Upcoming(maxOf(due, today), "${acc.name} bill", "Credit card · pay with a transfer from your bank", -amount, affectsBalance = false, overdue = due < today)
        }
        // A matured FD still holding money stays on today, overdue, until it is closed.
        if (acc.type == AccountType.FD && a.balance > 0 && acc.maturityDate != null && acc.maturityDate <= until) {
            items += Upcoming(maxOf(acc.maturityDate, today), "${acc.name} ${if (acc.maturityDate < today) "matured" else "matures"}", "About ${money(fdValue(acc, fdFlows, acc.maturityDate))} · close it to move the money", 0, affectsBalance = false, overdue = acc.maturityDate < today)
        }
        if (acc.type == AccountType.GOAL && acc.deadline != null && acc.deadline in today..until) {
            val toGo = (acc.targetAmount ?: 0) - a.balance
            items += Upcoming(acc.deadline, "${acc.name} deadline", if (toGo > 0) "Savings jar · ${money(toGo)} to go" else "Savings jar · target reached", 0, affectsBalance = false)
        }
    }
    for ((d, repaid) in debts) {
        val due = d.dueDate ?: continue
        val left = d.amount - repaid
        if (left <= 0 || due > until) continue
        val lent = d.direction == DebtDirection.LENT
        items += Upcoming(
            date = maxOf(due, today),
            title = if (lent) "${d.person} pays you back" else "Repay ${d.person}",
            detail = if (lent) "Lent" else "Borrowed",
            amount = if (lent) left else -left,
            affectsBalance = d.accountId != null && d.accountId in everyday,
            overdue = due < today,
        )
    }
    return items.sortedWith(compareBy({ it.date }, { !it.overdue }, { it.title }))
}
