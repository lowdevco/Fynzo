package com.lowdevco.fynzo.data

import androidx.room.ColumnInfo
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

/**
 * Where money sits. CHECKING/SAVINGS/CREDIT/CASH are everyday accounts (spending and income happen
 * there). FD and GOAL hold set-aside money and LOAN tracks money owed: all three move only by transfers.
 */
enum class AccountType { CHECKING, SAVINGS, CREDIT, CASH, FD, GOAL, LOAN }

val AccountType.isEveryday get() = this != AccountType.FD && this != AccountType.GOAL && this != AccountType.LOAN
enum class CategoryType { INCOME, EXPENSE }
enum class TxnType { INCOME, EXPENSE, TRANSFER }
enum class Cycle { WEEKLY, MONTHLY, YEARLY }
enum class DebtDirection { LENT, BORROWED }
enum class AssetKind { FD, MUTUAL_FUND, STOCKS, GOLD, PPF_EPF, PROPERTY, OTHER }

@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val type: AccountType,
    /** Negative for money owed, e.g. a credit card's starting debt. */
    val openingBalance: Long,
    val currency: String = "INR",
    /** Credit cards only: day of month the statement is generated and the day payment is due (1-31). */
    val statementDay: Int? = null,
    val dueDay: Int? = null,
    /** Credit cards: the limit, or the FD that backs the card and what percent of it the limit is. */
    val creditLimit: Long? = null,
    val securedByFdId: String? = null,
    val fdLimitPercent: Int? = null,
    /** FDs and loans: yearly interest in basis points (7.25% = 725). FDs: start and maturity epoch days. */
    val interestRate: Int? = null,
    val startDate: Long? = null,
    val maturityDate: Long? = null,
    /** Savings jars: target amount and optional deadline. Loans: targetAmount is the original amount borrowed. */
    val targetAmount: Long? = null,
    val deadline: Long? = null,
    /** Full contracted repayment, independent of the opening balance after historical EMIs. */
    val loanTotal: Long? = null,
    /** Term used to calculate reducing-balance interest. Null for a lender-supplied total. */
    val loanMonths: Int? = null,
    /** Badge colour; null uses the app's green. */
    val color: Int? = null,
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
    /** A built-in icon's key or an emoji. Null falls back to the stock category's icon (see CategoryIcons.kt). */
    val icon: String? = null,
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

/** v2 goals. Kept only so old backups restore; their rows are moved into GOAL accounts (see LegacyData). */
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

/** A repeating bill, income (salary) or EMI. Table keeps its v1 name. */
@Entity(tableName = "subscriptions")
data class Subscription(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val amount: Long,
    val cycle: Cycle,
    val nextDueDate: Long,
    val accountId: String? = null,
    /** INCOME or EXPENSE. */
    @ColumnInfo(defaultValue = "EXPENSE") val type: TxnType = TxnType.EXPENSE,
    val categoryId: String? = null,
    /** EMIs: payments left. Null = repeats forever. */
    val remaining: Int? = null,
    /** EMIs: the loan's tenure in payments, so payments made = tenure - remaining. Null for EMIs added before v4. */
    val totalPayments: Int? = null,
    val anchorDay: Int? = null,
    @ColumnInfo(defaultValue = "0") val finalExtra: Long = 0,
    /** EMIs: the LOAN account each payment goes to, so paying lowers what is owed there. */
    val loanAccountId: String? = null,
    /** Add the transaction automatically on the due date instead of waiting for "Paid". */
    @ColumnInfo(defaultValue = "0") val autoAdd: Boolean = false,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

/** Money lent to or borrowed from a person. Moves [accountId]'s balance but is never income or spending. */
@Entity(tableName = "debts")
data class Debt(
    @PrimaryKey val id: String = newId(),
    val person: String,
    val direction: DebtDirection,
    val amount: Long,
    val date: Long,
    val dueDate: Long? = null,
    val accountId: String? = null,
    val note: String = "",
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

/** A (partial) repayment of a [Debt]. */
@Entity(tableName = "debt_payments", indices = [Index("debtId")])
data class DebtPayment(
    @PrimaryKey val id: String = newId(),
    val debtId: String,
    val amount: Long,
    val date: Long,
    val accountId: String? = null,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

/** An investment or other asset with a value the user updates by hand. */
@Entity(tableName = "assets")
data class Asset(
    @PrimaryKey val id: String = newId(),
    val name: String,
    val kind: AssetKind,
    val value: Long,
    val updatedAt: Long = now(),
    val deletedAt: Long? = null,
)

data class DebtRow(
    @Embedded val debt: Debt,
    val repaid: Long,
)

/** A transaction plus the names the list needs. */
data class TxnRow(
    @Embedded val txn: Txn,
    val accountName: String,
    val currency: String,
    val toAccountName: String?,
    val categoryName: String?,
    val categoryColor: Int?,
    val categoryIcon: String? = null,
)

data class BudgetRow(
    @Embedded val budget: Budget,
    val categoryName: String,
    val categoryColor: Int,
    val spent: Long,
    val categoryIcon: String? = null,
)

data class AccountWithBalance(
    @Embedded val account: Account,
    val balance: Long,
)
