package com.lowdevco.fynzo.data

/** Everything you own minus everything you owe. Credit-card debt is inside [everyday]. */
data class NetWorth(
    val everyday: Long,
    val fds: Long,
    val jars: Long,
    val assets: Long,
    val owedToYou: Long,
    val youOwe: Long,
    val loans: Long,
) {
    val total get() = everyday + fds + jars + assets + owedToYou - youOwe - loans
}

/** [fdFlows] are the transactions of FD accounts, so FDs count with their interest so far. */
fun netWorth(
    accounts: List<AccountWithBalance>,
    assets: List<Asset>,
    debts: List<DebtRow>,
    recurring: List<Subscription>,
    fdFlows: List<Txn>,
    today: Long,
): NetWorth {
    fun open(dir: DebtDirection) = debts.filter { it.debt.direction == dir }.sumOf { (it.debt.amount - it.repaid).coerceAtLeast(0) }
    fun of(type: AccountType) = accounts.filter { it.account.type == type }
    return NetWorth(
        everyday = accounts.filter { it.account.type.isEveryday }.sumOf { it.balance },
        fds = of(AccountType.FD).sumOf { fd -> if (fd.balance <= 0) 0 else fdValue(fd.account, fdFlows, today) },
        jars = of(AccountType.GOAL).sumOf { it.balance },
        assets = assets.filter { it.kind != AssetKind.FD }.sumOf { it.value },
        owedToYou = open(DebtDirection.LENT),
        youOwe = open(DebtDirection.BORROWED),
        // Loan accounts count what is still owed. EMIs count their payments left, unless they pay
        // into a loan account, which already holds that debt.
        // An overpaid loan (positive balance) is money owed back to you, so it lowers this.
        loans = of(AccountType.LOAN).sumOf { -it.balance } +
            recurring.filter { it.type == TxnType.EXPENSE && of(AccountType.LOAN).none { l -> l.account.id == it.loanAccountId } }.sumOf {
                val left = (it.remaining ?: 0).coerceAtLeast(0)
                it.amount * left + if (left > 0) it.finalExtra else 0L
            },
    )
}
