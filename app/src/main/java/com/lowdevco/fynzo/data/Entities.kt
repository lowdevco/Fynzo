package com.lowdevco.fynzo.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

// Every row has a UUID id, updatedAt and a soft-delete deletedAt so it can be merged with
// Google Drive sync later. Money is in minor units (paise). Dates are LocalDate.toEpochDay().
// No foreign keys: rows are soft-deleted, so the app keeps references consistent itself.

fun newId(): String = UUID.randomUUID().toString()
fun now(): Long = System.currentTimeMillis()

enum class AccountType { CHECKING, SAVINGS, CREDIT, CASH }
enum class CategoryType { INCOME, EXPENSE }
enum class TxnType { INCOME, EXPENSE, TRANSFER }
enum class Cycle { WEEKLY, MONTHLY, YEARLY }

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val type: AccountType,
    /** Negative for money owed, e.g. a credit card's starting debt. */
    val openingBalance: Long,
    val currency: String = "INR",
    val createdAt: Long = now(),
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

@Entity(tableName = "categories")
data class Category(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val type: CategoryType,
    val color: Int,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

/** Named Txn because Room already has an @Transaction annotation. */
@Entity(
    tableName = "transactions",
    indices = [Index("date"), Index("accountId"), Index("toAccountId"), Index("categoryId")],
)
data class Txn(
    @PrimaryKey val id: String = newId(),
    val accountId: String,
    /** Only for TRANSFER: the account the money goes to. */
    val toAccountId: String? = null,
    val categoryId: String? = null,
    /** Always positive; [type] decides the direction. */
    val amount: Long,
    val type: TxnType,
    val date: Long,
    val note: String = "",
    val createdAt: Long = now(),
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

@Entity(tableName = "budgets", indices = [Index(value = ["categoryId", "month"], unique = true)])
data class Budget(
    @PrimaryKey val id: String = newId(),
    val categoryId: String,
    val amount: Long,
    /** "yyyy-MM" */
    val month: String,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

@Entity(tableName = "goals")
data class Goal(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val targetAmount: Long,
    val savedAmount: Long = 0,
    val deadline: Long? = null,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

@Entity(tableName = "subscriptions")
data class Subscription(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val amount: Long,
    val cycle: Cycle,
    val nextDueDate: Long,
    val accountId: String? = null,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

/** A transaction plus the names the list needs. */
data class TxnRow(
    @Embedded val txn: Txn,
    val accountName: String,
    val currency: String,
    val toAccountName: String?,
    val categoryName: String?,
    val categoryColor: Int?,
)

data class AccountWithBalance(
    @Embedded val account: Account,
    val balance: Long,
)
