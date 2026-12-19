package com.lowdevco.fynzo.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TxnDaoTest {
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, FynzoDatabase::class.java,
        ).build()
    }

    @After fun close() = db.close()

    private suspend fun notes(from: Long, to: Long, account: String? = null, category: String? = null) =
        db.txns().observe(from, to, account, category).first().map { it.txn.note }

    @Test fun filtersByMonthAccountAndCategory() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 0)
        val cash = Account(name = "Cash", type = AccountType.CASH, openingBalance = 0)
        val food = Category(name = "Food", type = CategoryType.EXPENSE, color = 0)
        db.accounts().upsert(bank)
        db.accounts().upsert(cash)
        db.categories().upsert(food)
        val deleted = Txn(accountId = bank.id, amount = 1, type = TxnType.EXPENSE, date = 10, note = "deleted")
        listOf(
            Txn(accountId = bank.id, categoryId = food.id, amount = 1, type = TxnType.EXPENSE, date = 10, note = "lunch"),
            Txn(accountId = cash.id, amount = 1, type = TxnType.INCOME, date = 12, note = "gift"),
            Txn(accountId = bank.id, toAccountId = cash.id, amount = 1, type = TxnType.TRANSFER, date = 11, note = "atm"),
            Txn(accountId = bank.id, amount = 1, type = TxnType.EXPENSE, date = 40, note = "next month"),
            deleted,
        ).forEach { db.txns().upsert(it) }
        db.txns().softDelete(deleted.id)

        assertEquals(listOf("next month", "gift", "atm"), db.txns().observeRecent().first().map { it.txn.note })
        assertEquals(listOf("gift", "atm", "lunch"), notes(1, 31)) // newest first, deleted and out-of-range hidden
        assertEquals(listOf("gift", "atm"), notes(1, 31, account = cash.id)) // transfer into Cash counts
        assertEquals(listOf("lunch"), notes(1, 31, category = food.id))

        // Deleting a category keeps its transactions, uncategorised.
        db.categories().delete(food.id)
        val lunch = db.txns().observe(1, 31, bank.id, null).first().first { it.txn.note == "lunch" }
        assertEquals(null, lunch.txn.categoryId)
        assertEquals(null, lunch.categoryName)
    }
}
