package com.lowdevco.fynzo.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Account::class, Category::class, Txn::class, Budget::class, Goal::class, Subscription::class,
        Debt::class, DebtPayment::class, Asset::class,
    ],
    version = 4,
    // v2 only adds tables and columns, so Room generates the upgrade from the exported schemas.
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 3, to = 4)],
)
abstract class FynzoDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun categories(): CategoryDao
    abstract fun txns(): TxnDao
    abstract fun budgets(): BudgetDao
    abstract fun subscriptions(): SubscriptionDao
    abstract fun currency(): CurrencyDao
    abstract fun debts(): DebtDao
    abstract fun assets(): AssetDao

    companion object {
        fun build(context: Context, name: String = "fynzo.db"): FynzoDatabase =
            Room.databaseBuilder(context, FynzoDatabase::class.java, name)
                .addCallback(SeedCategories)
                .addMigrations(Migration2To3)
                .build()
    }
}

/** Default categories on first launch. Fixed ids so two synced phones don't get duplicates. */
private object SeedCategories : RoomDatabase.Callback() {
    private val defaults = listOf(
        Triple("Food", CategoryType.EXPENSE, 0xFFF0883E),
        Triple("Transport", CategoryType.EXPENSE, 0xFF1F6FEB),
        Triple("Shopping", CategoryType.EXPENSE, 0xFFDB61A2),
        Triple("Bills", CategoryType.EXPENSE, 0xFFDA3633),
        Triple("Health", CategoryType.EXPENSE, 0xFF238636),
        Triple("Entertainment", CategoryType.EXPENSE, 0xFF8957E5),
        Triple("Other", CategoryType.EXPENSE, 0xFF6E7681),
        Triple("Salary", CategoryType.INCOME, 0xFF238636),
        Triple("Business", CategoryType.INCOME, 0xFF1F6FEB),
        Triple("Gift", CategoryType.INCOME, 0xFFD29922),
        Triple("Other", CategoryType.INCOME, 0xFF6E7681),
    )

    override fun onCreate(db: SupportSQLiteDatabase) {
        val time = now()
        for ((name, type, color) in defaults) {
            db.execSQL(
                "INSERT INTO categories (id, name, type, color, updatedAt, deletedAt) VALUES (?, ?, ?, ?, ?, NULL)",
                arrayOf<Any>("default-${type.name.lowercase()}-${name.lowercase()}", name, type.name, color.toInt(), time),
            )
        }
    }
}
