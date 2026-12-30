package com.lowdevco.fynzo.ui.stats

import com.lowdevco.fynzo.data.TxnRow
import com.lowdevco.fynzo.data.TxnType

data class CategoryStat(val name: String, val color: Int?, val total: Long, val count: Int, val id: String? = null, val icon: String? = null)

/** Income and spending for a period. Transfers (jars, FDs, card payments) are left out. */
data class PeriodStats(
    val income: Long,
    val expense: Long,
    val days: Int,
    val categories: List<CategoryStat>,
    val accounts: List<Pair<String, Long>>,
    val biggest: List<TxnRow>,
) {
    val net get() = income - expense
    /** Share of income not spent; null without income. */
    val savingsRate get() = if (income > 0) (net * 100 / income).toInt() else null
    val perDay get() = if (days > 0) expense / days else 0
}

/** [days] is how many days of the period have passed (the whole period once it's over). */
fun periodStats(rows: List<TxnRow>, days: Int): PeriodStats {
    val expenses = rows.filter { it.txn.type == TxnType.EXPENSE }
    return PeriodStats(
        income = rows.filter { it.txn.type == TxnType.INCOME }.sumOf { it.txn.amount },
        expense = expenses.sumOf { it.txn.amount },
        days = days,
        categories = expenses.groupBy { it.txn.categoryId }
            .map { (_, l) -> CategoryStat(l[0].categoryName ?: "Uncategorised", l[0].categoryColor, l.sumOf { it.txn.amount }, l.size, l[0].txn.categoryId, l[0].categoryIcon) }
            .sortedByDescending { it.total },
        accounts = expenses.groupBy { it.txn.accountId }.map { (_, l) -> l[0].accountName to l.sumOf { it.txn.amount } }.sortedByDescending { it.second },
        biggest = expenses.sortedByDescending { it.txn.amount }.take(5),
    )
}
