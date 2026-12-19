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
 */
fun upcomingItems(
    today: Long,
    until: Long,
    recurring: List<Subscription>,
    accounts: List<AccountWithBalance>,
    debts: List<DebtRow>,
    fdFlows: List<Txn>,
    money: (Long) -> String,
): List<Upcoming> {
    val items = mutableListOf<Upcoming>()
    val names = accounts.associate { it.account.id to it.account.name }

    for (s in recurring) {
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
                affectsBalance = s.accountId != null && s.accountId in names,
                overdue = due < today,
            )
            due = nextDue(due, s.cycle, s.scheduleDay())
            left--
        }
    }
    for (a in accounts) {
        val acc = a.account
        if (acc.type == AccountType.CREDIT && acc.dueDay != null && a.balance < 0) {
            val due = nextCardDueDate(acc.dueDay, today)
            // Paying the card moves money bank -> card: the debt is already inside your total balance.
            if (due <= until) items += Upcoming(due, "${acc.name} bill", "Credit card · pay with a transfer from your bank", a.balance, affectsBalance = false)
        }
        if (acc.type == AccountType.FD && a.balance > 0 && acc.maturityDate != null && acc.maturityDate in today..until) {
            items += Upcoming(acc.maturityDate, "${acc.name} matures", "About ${money(fdValue(acc, fdFlows, acc.maturityDate))} · close it to move the money", 0, affectsBalance = false)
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
            affectsBalance = d.accountId != null && d.accountId in names,
            overdue = due < today,
        )
    }
    return items.sortedWith(compareBy({ it.date }, { !it.overdue }, { it.title }))
}
