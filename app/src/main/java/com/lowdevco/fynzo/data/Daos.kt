package com.lowdevco.fynzo.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    // Balance is calculated, never stored: opening + income - expense - transfers out + transfers in.
    @Query(
        """
        SELECT a.*, a.openingBalance
            + COALESCE((SELECT SUM(CASE WHEN t.type = 'INCOME' THEN t.amount ELSE -t.amount END)
                        FROM transactions t WHERE t.accountId = a.id AND t.deletedAt IS NULL), 0)
            + COALESCE((SELECT SUM(t.amount) FROM transactions t
                        WHERE t.toAccountId = a.id AND t.type = 'TRANSFER' AND t.deletedAt IS NULL), 0)
            AS balance
        FROM accounts a
        WHERE a.deletedAt IS NULL
        ORDER BY a.createdAt
        """
    )
    fun observeWithBalance(): Flow<List<AccountWithBalance>>

    @Upsert
    suspend fun upsert(account: Account)

    @Query("UPDATE accounts SET deletedAt = :time, updatedAt = :time WHERE id = :id")
    suspend fun softDelete(id: String, time: Long)

    @Query(
        """UPDATE transactions SET deletedAt = :time, updatedAt = :time
           WHERE (accountId = :id OR toAccountId = :id) AND deletedAt IS NULL"""
    )
    suspend fun softDeleteTxns(id: String, time: Long)

    /** Deletes the account and every transaction in or out of it. */
    @Transaction
    suspend fun delete(id: String) {
        val time = now()
        softDeleteTxns(id, time)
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

    @Query("UPDATE transactions SET categoryId = NULL, updatedAt = :time WHERE categoryId = :id")
    suspend fun uncategorise(id: String, time: Long)

    @Query("UPDATE budgets SET deletedAt = :time, updatedAt = :time WHERE categoryId = :id AND deletedAt IS NULL")
    suspend fun softDeleteBudgets(id: String, time: Long)

    /** Deletes the category; its transactions become uncategorised, its budgets are removed. */
    @Transaction
    suspend fun delete(id: String) {
        val time = now()
        uncategorise(id, time)
        softDeleteBudgets(id, time)
        softDelete(id, time)
    }
}

@Dao
interface TxnDao {
    /** Transactions between two epoch days, newest first. Null filters mean "all". */
    @Query(
        """
        SELECT t.*, a.name AS accountName, a.currency AS currency, ta.name AS toAccountName,
               c.name AS categoryName, c.color AS categoryColor
        FROM transactions t
        JOIN accounts a ON a.id = t.accountId
        LEFT JOIN accounts ta ON ta.id = t.toAccountId
        LEFT JOIN categories c ON c.id = t.categoryId AND c.deletedAt IS NULL
        WHERE t.deletedAt IS NULL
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
