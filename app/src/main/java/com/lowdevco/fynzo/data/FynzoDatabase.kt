package com.lowdevco.fynzo.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Account::class, Category::class, Txn::class, Budget::class, Goal::class, Subscription::class],
    version = 1,
)
abstract class FynzoDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun categories(): CategoryDao
    abstract fun txns(): TxnDao

    companion object {
        fun build(context: Context): FynzoDatabase =
            Room.databaseBuilder(context, FynzoDatabase::class.java, "fynzo.db")
                .addCallback(SeedCategories)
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
