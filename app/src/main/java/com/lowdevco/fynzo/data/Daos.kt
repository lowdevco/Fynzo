package com.lowdevco.fynzo.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

// Balance is calculated, never stored: opening + income - expense - transfers out + transfers in
// + money borrowed - money lent, and the reverse for repayments.
private const val BALANCE_SELECT = """
        SELECT a.*, a.openingBalance
            + COALESCE((SELECT SUM(CASE WHEN t.type = 'INCOME' THEN t.amount ELSE -t.amount END)
                        FROM transactions t WHERE t.accountId = a.id AND t.deletedAt IS NULL
                          AND NOT EXISTS (SELECT 1 FROM accounts x WHERE x.id = t.toAccountId AND x.deletedAt IS NOT NULL)), 0)
            + COALESCE((SELECT SUM(t.amount) FROM transactions t
                        WHERE t.toAccountId = a.id AND t.type = 'TRANSFER' AND t.deletedAt IS NULL
                          AND EXISTS (SELECT 1 FROM accounts x WHERE x.id = t.accountId AND x.deletedAt IS NULL)), 0)
            + COALESCE((SELECT SUM(CASE WHEN d.direction = 'BORROWED' THEN d.amount ELSE -d.amount END)
                        FROM debts d WHERE d.accountId = a.id AND d.deletedAt IS NULL), 0)
            + COALESCE((SELECT SUM(CASE WHEN d.direction = 'LENT' THEN p.amount ELSE -p.amount END)
                        FROM debt_payments p JOIN debts d ON d.id = p.debtId
                        WHERE p.accountId = a.id AND p.deletedAt IS NULL AND d.deletedAt IS NULL), 0)
            AS balance
        FROM accounts a"""

@Dao
interface AccountDao {
    @Query("$BALANCE_SELECT WHERE a.deletedAt IS NULL ORDER BY a.createdAt")
    fun observeWithBalance(): Flow<List<AccountWithBalance>>

    /** Live balance of an active account, or null if it is missing or deleted. */
    @Query("SELECT balance FROM ($BALANCE_SELECT WHERE a.id = :id AND a.deletedAt IS NULL)")
    suspend fun balanceOf(id: String): Long?

    @Query("SELECT EXISTS(SELECT 1 FROM accounts WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    @Upsert
    suspend fun upsert(account: Account)

    @Query("UPDATE accounts SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long)

    @Query(
        """UPDATE transactions SET deletedAt = :time, updatedAt = :time
           WHERE (accountId = :id OR toAccountId = :id) AND deletedAt IS NULL"""
    )
    suspend fun softDeleteTxns(id: String, time: Long)

    @Upsert
    suspend fun upsertTxn(txn: Txn)

    /** New FD: paid from [from] (a transfer on the start date) or, without one, money from outside Fynzo. */
    @Transaction
    suspend fun createFd(fd: Account, amount: Long, from: String?) {
        // exists(): a second tap on Save must not fund the same FD twice.
        if (amount <= 0 || from == fd.id || exists(fd.id) || (from != null && balanceOf(from) == null)) return
        upsert(fd.copy(openingBalance = if (from == null) amount else 0))
        if (from != null) {
            upsertTxn(Txn(accountId = from, toAccountId = fd.id, amount = amount, type = TxnType.TRANSFER, date = fd.startDate ?: LocalDate.now().toEpochDay(), note = "New FD"))
        }
    }

    /**
     * Closes an FD at its live balance: what the bank paid above it is interest (income), less is an
     * early-closure penalty (expense). Then all of [received] moves to [to], leaving the FD at zero.
     * Does nothing if the FD is already closed (e.g. a double tap) or either account is gone.
     */
    @Transaction
    suspend fun closeFd(fdId: String, received: Long, to: String, date: Long) {
        val balance = balanceOf(fdId) ?: return
        if (fdId == to || balance <= 0 || received <= 0 || balanceOf(to) == null) return
        val diff = received - balance
        if (diff != 0L) {
            upsertTxn(
                Txn(
                    accountId = fdId, amount = kotlin.math.abs(diff), date = date,
                    type = if (diff > 0) TxnType.INCOME else TxnType.EXPENSE,
                    note = if (diff > 0) "FD interest" else "FD early closure penalty",
                )
            )
        }
        upsertTxn(Txn(accountId = fdId, toAccountId = to, amount = received, type = TxnType.TRANSFER, date = date, note = "FD closed"))
    }

    /** Transfer out of a jar or FD, only if it holds that much right now. */
    @Transaction
    suspend fun withdraw(txn: Txn) {
        val balance = balanceOf(txn.accountId) ?: return
        val to = txn.toAccountId ?: return
        if (to == txn.accountId || txn.amount !in 1..balance || balanceOf(to) == null) return
        upsertTxn(txn)
    }

    // Auto-add pauses: with no account it would only burn payments, and an EMI without its loan would become spending.
    @Query("UPDATE subscriptions SET accountId = NULL, autoAdd = 0, updatedAt = :time WHERE accountId = :id AND deletedAt IS NULL")
    suspend fun clearSubscriptionAccount(id: String, time: Long)

    @Query("UPDATE debts SET accountId = NULL, updatedAt = :time WHERE accountId = :id AND deletedAt IS NULL")
    suspend fun clearDebtAccount(id: String, time: Long)

    @Query("UPDATE debt_payments SET accountId = NULL, updatedAt = :time WHERE accountId = :id AND deletedAt IS NULL")
    suspend fun clearDebtPaymentAccount(id: String, time: Long)

    @Query("UPDATE subscriptions SET loanAccountId = NULL, autoAdd = 0, updatedAt = :time WHERE loanAccountId = :id AND deletedAt IS NULL")
    suspend fun clearSubscriptionLoan(id: String, time: Long)

    @Query("UPDATE accounts SET securedByFdId = NULL, fdLimitPercent = NULL, updatedAt = :time WHERE securedByFdId = :id AND deletedAt IS NULL")
    suspend fun clearSecuredByFd(id: String, time: Long)

    /** Deletes the account, every transaction in or out of it, and clears references from recurring/debts/secured cards. */
    @Transaction
    suspend fun delete(id: String) {
        val time = now()
        softDeleteTxns(id, time)
        clearSubscriptionAccount(id, time)
        clearSubscriptionLoan(id, time)
        clearDebtAccount(id, time)
        clearDebtPaymentAccount(id, time)
        clearSecuredByFd(id, time)
        softDelete(id, time)
    }
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories WHERE deletedAt IS NULL ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Category>>

    @Upsert
    suspend fun upsert(category: Category)

    @Query("UPDATE categories SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long)

    @Query("UPDATE transactions SET categoryId = NULL, updatedAt = :time WHERE categoryId = :id AND deletedAt IS NULL")
    suspend fun uncategorise(id: String, time: Long)

    @Query("UPDATE budgets SET deletedAt = :time, updatedAt = :time WHERE categoryId = :id AND deletedAt IS NULL")
    suspend fun softDeleteBudgets(id: String, time: Long)

    @Query("UPDATE subscriptions SET categoryId = NULL, updatedAt = :time WHERE categoryId = :id AND deletedAt IS NULL")
    suspend fun uncategoriseRecurring(id: String, time: Long)

    /** Deletes the category; its transactions and recurring entries become uncategorised, its budgets are removed. */
    @Transaction
    suspend fun delete(id: String) {
        val time = now()
        uncategorise(id, time)
        uncategoriseRecurring(id, time)
        softDeleteBudgets(id, time)
        softDelete(id, time)
    }
}

@Dao
interface TxnDao {
    /** Every live transaction in or out of an FD, for interest estimates. */
    @Query(
        """SELECT DISTINCT t.* FROM transactions t JOIN accounts a ON a.id = t.accountId OR a.id = t.toAccountId
           WHERE a.type = 'FD' AND t.deletedAt IS NULL AND a.deletedAt IS NULL"""
    )
    fun observeFdFlows(): Flow<List<Txn>>

    /** The newest transaction of [type], used to pre-fill the add form. */
    @Query("SELECT * FROM transactions WHERE deletedAt IS NULL AND type = :type ORDER BY createdAt DESC LIMIT 1")
    fun observeLatest(type: TxnType): Flow<Txn?>

    @Query(
        """SELECT t.*, a.name AS accountName, a.currency AS currency, ta.name AS toAccountName,
               c.name AS categoryName, c.color AS categoryColor, c.icon AS categoryIcon
           FROM transactions t
           JOIN accounts a ON a.id = t.accountId AND a.deletedAt IS NULL
           LEFT JOIN accounts ta ON ta.id = t.toAccountId
           LEFT JOIN categories c ON c.id = t.categoryId AND c.deletedAt IS NULL
           WHERE t.deletedAt IS NULL
             AND (t.toAccountId IS NULL OR ta.deletedAt IS NULL)
           ORDER BY t.date DESC, t.createdAt DESC LIMIT 3"""
    )
    fun observeRecent(): Flow<List<TxnRow>>

    /** Transactions between two epoch days, newest first. Null filters mean "all". */
    @Query(
        """
        SELECT t.*, a.name AS accountName, a.currency AS currency, ta.name AS toAccountName,
               c.name AS categoryName, c.color AS categoryColor, c.icon AS categoryIcon
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId AND a.deletedAt IS NULL
        LEFT JOIN accounts ta ON ta.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId AND c.deletedAt IS NULL
        WHERE t.deletedAt IS NULL
          AND (t.toAccountId IS NULL OR ta.deletedAt IS NULL)
          AND t.date BETWEEN :fromDay AND :toDay
          AND (:accountId IS NULL OR t.accountId = :accountId OR t.toAccountId = :accountId)
          AND (:categoryId IS NULL OR t.categoryId = :categoryId)
        ORDER BY t.date DESC, t.createdAt DESC
        """
    )
    fun observe(fromDay: Long, toDay: Long, accountId: String?, categoryId: String?): Flow<List<TxnRow>>

    @Upsert
    suspend fun upsert(txn: Txn)

    @Query("UPDATE transactions SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long = now())
}

@Dao
interface BudgetDao {
    /** Budgets for a month ("yyyy-MM") with what was spent in that category between the two epoch days. */
    @Query(
        """
        SELECT b.*, c.name AS categoryName, c.color AS categoryColor, c.icon AS categoryIcon,
            COALESCE((SELECT SUM(t.amount) FROM transactions t
                      WHERE t.categoryId = b.categoryId AND t.type = 'EXPENSE' AND t.deletedAt IS NULL
                        AND EXISTS (SELECT 1 FROM accounts x WHERE x.id = t.accountId AND x.deletedAt IS NULL)
                        AND t.date BETWEEN :fromDay AND :toDay), 0) AS spent
        FROM budgets b
        JOIN categories c ON c.id = b.categoryId AND c.deletedAt IS NULL
        WHERE b.month = :month AND b.deletedAt IS NULL
        ORDER BY c.name COLLATE NOCASE
        """
    )
    fun observe(month: String, fromDay: Long, toDay: Long): Flow<List<BudgetRow>>

    @Query("SELECT b.* FROM budgets b JOIN categories c ON c.id = b.categoryId AND c.deletedAt IS NULL WHERE b.month = :month AND b.deletedAt IS NULL")
    suspend fun forMonth(month: String): List<Budget>

    @Query("SELECT * FROM budgets WHERE categoryId = :categoryId AND month = :month")
    suspend fun find(categoryId: String, month: String): Budget?

    @Upsert
    suspend fun upsert(budget: Budget)

    @Query("UPDATE budgets SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long = now())

    /**
     * Saves a budget. A category has one row per month (unique index), so an earlier,
     * possibly deleted, row for the same category and month is reused instead of clashing.
     */
    @Transaction
    suspend fun save(budget: Budget) {
        val existing = find(budget.categoryId, budget.month)
        upsert(budget.copy(id = existing?.id ?: budget.id, deletedAt = null, updatedAt = now()))
    }

    /** Copies every budget of [from] into [to], keeping budgets [to] already has. */
    @Transaction
    suspend fun copyMonth(from: String, to: String) {
        val taken = forMonth(to).map { it.categoryId }.toSet()
        forMonth(from).filter { it.categoryId !in taken }
            .forEach { save(Budget(categoryId = it.categoryId, amount = it.amount, month = to)) }
    }
}


@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions WHERE deletedAt IS NULL ORDER BY nextDueDate, name COLLATE NOCASE")
    fun observeAll(): Flow<List<Subscription>>

    @Query(
        """SELECT * FROM subscriptions WHERE deletedAt IS NULL AND (remaining IS NULL OR remaining > 0)
           AND nextDueDate BETWEEN :fromDay AND :toDay ORDER BY nextDueDate"""
    )
    suspend fun dueBetween(fromDay: Long, toDay: Long): List<Subscription>

    @Query(
        """SELECT * FROM subscriptions WHERE deletedAt IS NULL AND autoAdd = 1
           AND (remaining IS NULL OR remaining > 0) AND nextDueDate <= :today"""
    )
    suspend fun autoAddDue(today: Long): List<Subscription>

    @Upsert
    suspend fun upsert(subscription: Subscription)

    @Query("SELECT * FROM accounts WHERE id = :id AND type = 'LOAN' AND deletedAt IS NULL")
    suspend fun activeLoan(id: String): Account?

    @Query("SELECT * FROM subscriptions WHERE id = :id")
    suspend fun currentEntry(id: String): Subscription?

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE loanAccountId = :loan AND id != :id AND deletedAt IS NULL)")
    suspend fun alreadyLinked(loan: String, id: String): Boolean

    @Upsert
    suspend fun saveLoan(account: Account)

    /** Already-paid EMIs include transfers in the ledger. Only the difference predates tracking. */
    @Transaction
    suspend fun saveEntry(entry: Subscription, previous: Subscription?): String? {
        if (currentEntry(entry.id) != previous) return "Entry changed. Reopen it to see the latest payments."
        if (entry.type == TxnType.TRANSFER || entry.amount <= 0) return "Enter an amount above zero."
        val time = now()
        val id = entry.loanAccountId
        if (id != null) {
            val loan = activeLoan(id) ?: return "This loan is no longer available."
            if (alreadyLinked(id, entry.id)) return "This loan already has an EMI. Edit that entry instead."
            val total = entry.contractTotal() ?: return "Check the total repayment and term."
            val progress = emiProgress(entry) ?: return "Enter the number of EMIs."
            if (progress.left !in 0..entry.totalPayments!! || entry.type != TxnType.EXPENSE ||
                (loan.loanTotal != null && loan.loanTotal != total) ||
                (loan.loanMonths != null && loan.loanMonths != entry.totalPayments))
                return "The repayment total or term changed. Reopen the loan."
            if (progress.left > 0 && (entry.accountId == id || entry.accountId?.let { activeAccountType(it) }?.isEveryday != true))
                return "Choose a payment account."
            // Everything already in the loan's ledger (payments in, charges out), not just transfers.
            val recorded = (balanceOf(id) ?: 0) - loan.openingBalance
            if (recorded > total - progress.outstanding)
                return "EMIs paid must include payments already recorded in Transactions."
            // Balance = opening + recorded = -outstanding. Never debit the bank for history.
            saveLoan(loan.copy(loanTotal = total, openingBalance = -progress.outstanding - recorded, updatedAt = time))
        }
        upsert(entry.copy(updatedAt = time))
        return null
    }

    @Upsert
    suspend fun upsertTxn(txn: Txn)

    @Query("SELECT id FROM categories WHERE id = :id AND deletedAt IS NULL")
    suspend fun activeCategoryId(id: String): String?

    @Query("SELECT id FROM accounts WHERE id = :id AND deletedAt IS NULL")
    suspend fun activeAccountId(id: String): String?

    @Query("SELECT type FROM accounts WHERE id = :id AND deletedAt IS NULL")
    suspend fun activeAccountType(id: String): AccountType?

    @Query("SELECT balance FROM ($BALANCE_SELECT WHERE a.id = :id AND a.deletedAt IS NULL)")
    suspend fun balanceOf(id: String): Long?

    @Query("UPDATE subscriptions SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long = now())

    /**
     * Records one payment (or receipt, for income) on [date]: adds the transaction when an active account is set,
     * counts down an EMI and moves the due date one cycle forward. The category falls back to the
     * seeded Bills / Salary category if the entry has none and that category still exists.
     * An EMI linked to a loan account is a transfer into that loan instead of spending, so it lowers what is owed.
     */
    @Transaction
    suspend fun pay(subscription: Subscription, date: Long): Subscription {
        val latest = currentEntry(subscription.id) ?: return subscription
        if (latest != subscription || latest.deletedAt != null) return latest
        if (subscription.remaining != null && subscription.remaining <= 0) return subscription
        val account = subscription.accountId?.let { activeAccountId(it) }
        val loan = subscription.loanAccountId?.takeIf { subscription.type == TxnType.EXPENSE }?.let { activeAccountId(it) }
        if (subscription.loanAccountId != null && (account == null || loan == null || account == loan)) return subscription
        if (account != null && loan != null) {
            // Prepaid or paid off: pay only what is still owed, and nothing once it is cleared.
            val owed = -(balanceOf(loan) ?: 0)
            if (owed <= 0) return subscription
            upsertTxn(Txn(accountId = account, toAccountId = loan, amount = minOf(subscription.dueAmount(), owed),
                type = TxnType.TRANSFER, date = date, note = subscription.name))
        } else if (account != null) {
            val fallback = if (subscription.type == TxnType.INCOME) SALARY_CATEGORY_ID else BILLS_CATEGORY_ID
            upsertTxn(
                Txn(
                    accountId = account,
                    categoryId = subscription.categoryId?.let { activeCategoryId(it) } ?: activeCategoryId(fallback),
                    amount = subscription.dueAmount(),
                    type = subscription.type,
                    date = date,
                    note = subscription.name,
                )
            )
        }
        val next = subscription.copy(
            nextDueDate = nextDue(subscription.nextDueDate, subscription.cycle, subscription.scheduleDay()),
            anchorDay = subscription.scheduleDay(),
            remaining = subscription.remaining?.minus(1),
            updatedAt = now(),
        )
        upsert(next)
        return next
    }

    /**
     * Adds every auto-add entry that has come due, back-filling missed cycles on their own dates.
     * Returns what was recorded: the entry and the amount, once per payment.
     */
    @Transaction
    suspend fun runAutoAdd(today: Long): List<Pair<Subscription, Long>> {
        val added = mutableListOf<Pair<Subscription, Long>>()
        for (s in autoAddDue(today)) {
            var current = s
            var steps = 0
            // The account may have been deleted on another phone: don't burn payments without recording them.
            if (s.accountId?.let { activeAccountId(it) } == null) continue
            // Cap: a due date decades in the past would otherwise back-fill thousands of weekly entries.
            while (current.nextDueDate <= today && (current.remaining ?: 1) > 0 && steps++ < 520) {
                // The last payment into a loan can be smaller than the EMI (see pay).
                val owed = current.loanAccountId?.takeIf { current.type == TxnType.EXPENSE }?.let { -(balanceOf(it) ?: 0) }
                val next = pay(current, current.nextDueDate)
                if (next.nextDueDate <= current.nextDueDate) break
                added += current to minOf(current.dueAmount(), owed ?: Long.MAX_VALUE)
                current = next
            }
        }
        return added
    }
}

/** Single-currency app for now: switching the currency relabels every account too. */
@Dao
interface CurrencyDao {
    @Query("UPDATE accounts SET currency = :code, updatedAt = :time WHERE currency != :code AND deletedAt IS NULL")
    suspend fun relabelAccounts(code: String, time: Long = now())
}

@Dao
interface DebtDao {
    @Query(
        """
        SELECT d.*, COALESCE((SELECT SUM(p.amount) FROM debt_payments p
                              WHERE p.debtId = d.id AND p.deletedAt IS NULL), 0) AS repaid
        FROM debts d WHERE d.deletedAt IS NULL
        ORDER BY (d.amount <= repaid), COALESCE(d.dueDate, 999999), d.date DESC
        """
    )
    fun observeAll(): Flow<List<DebtRow>>

    @Query("SELECT * FROM debt_payments WHERE debtId = :debtId AND deletedAt IS NULL ORDER BY date DESC")
    fun observePayments(debtId: String): Flow<List<DebtPayment>>

    /** Open debts whose due date falls in the window, for reminders. */
    @Query(
        """SELECT d.*, COALESCE((SELECT SUM(p.amount) FROM debt_payments p WHERE p.debtId = d.id AND p.deletedAt IS NULL), 0) AS repaid
           FROM debts d WHERE d.deletedAt IS NULL AND d.dueDate BETWEEN :fromDay AND :toDay AND d.amount > repaid"""
    )
    suspend fun dueBetween(fromDay: Long, toDay: Long): List<DebtRow>

    @Upsert
    suspend fun upsert(debt: Debt)

    @Upsert
    suspend fun upsertPayment(payment: DebtPayment)

    @Query(
        """SELECT d.amount - COALESCE((SELECT SUM(p.amount) FROM debt_payments p WHERE p.debtId = d.id AND p.deletedAt IS NULL), 0)
           FROM debts d WHERE d.id = :id AND d.deletedAt IS NULL"""
    )
    suspend fun leftOn(id: String): Long?

    /** Adds a repayment only if the debt is live and it doesn't repay more than is left (e.g. a double tap). */
    @Transaction
    suspend fun repay(payment: DebtPayment): Boolean {
        val left = leftOn(payment.debtId) ?: return false
        if (payment.amount !in 1..left) return false
        upsertPayment(payment)
        return true
    }

    @Query("UPDATE debt_payments SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDeletePayment(id: String, time: Long = now())

    @Query("UPDATE debts SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDeleteDebt(id: String, time: Long)

    @Query("UPDATE debt_payments SET deletedAt = :time, updatedAt = :time WHERE debtId = :id AND deletedAt IS NULL")
    suspend fun softDeletePayments(id: String, time: Long)

    /** Deletes the debt and its repayments, undoing their effect on account balances. */
    @Transaction
    suspend fun delete(id: String) {
        val time = now()
        softDeletePayments(id, time)
        softDeleteDebt(id, time)
    }
}

@Dao
interface AssetDao {
    @Query("SELECT * FROM assets WHERE deletedAt IS NULL ORDER BY value DESC")
    fun observeAll(): Flow<List<Asset>>

    @Upsert
    suspend fun upsert(asset: Asset)

    @Query("UPDATE assets SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long = now())
}
