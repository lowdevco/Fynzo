package com.lowdevco.fynzo.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupTest {
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, FynzoDatabase::class.java,
        ).build()
    }

    @After fun close() = db.close()

    private suspend fun snapshot() = listOf(
        db.accounts().observeWithBalance().first(),
        db.categories().observeAll().first(),
        db.txns().observe(0, 99999, null, null).first(),
        db.subscriptions().observeAll().first(),
    )

    @Test fun exportThenRestoreGivesBackTheSameData() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 1000)
        val food = Category(name = "Food", type = CategoryType.EXPENSE, color = -1)
        db.accounts().upsert(bank)
        db.categories().upsert(food)
        db.txns().upsert(Txn(accountId = bank.id, categoryId = food.id, amount = 250, type = TxnType.EXPENSE, date = 20800, note = "Lunch \"special\" ₹"))
        db.budgets().save(Budget(categoryId = food.id, amount = 5000, month = "2026-12"))
        db.accounts().upsert(Account(name = "Phone jar", type = AccountType.GOAL, openingBalance = 500, targetAmount = 40000))
        db.subscriptions().upsert(Subscription(name = "Netflix", amount = 199, cycle = Cycle.MONTHLY, nextDueDate = 20805))
        val before = snapshot()
        val backup = exportBackup(db)

        // Change everything, then restore.
        db.accounts().delete(bank.id)
        db.accounts().upsert(Account(name = "Other jar", type = AccountType.GOAL, openingBalance = 1))
        restoreBackup(db, backup)

        assertEquals(before, snapshot())
        assertEquals(1, db.budgets().forMonth("2026-12").size)
    }

    @Test fun localResetRemovesAllRecordsAndReseedsCategories() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 50)
        db.accounts().upsert(bank)
        db.subscriptions().upsert(Subscription(name = "Rent", amount = 10, cycle = Cycle.MONTHLY, nextDueDate = 100))
        db.categories().upsert(Category(name = "Private", type = CategoryType.EXPENSE, color = 1))
        db.resetFinancialData()
        val tables = org.json.JSONObject(exportBackup(db)).getJSONObject("tables")
        for (table in Tables - "categories") assertEquals(0, tables.getJSONArray(table).length())
        val categories = db.categories().observeAll().first()
        assertEquals(11, categories.size)
        assertEquals(true, categories.all { it.id.startsWith("default-") })
    }

    @Test fun badFilesChangeNothing() = runBlocking {
        db.accounts().upsert(Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 1000))
        val before = snapshot()

        assertThrows(BackupException::class.java) { restoreBackup(db, "not json") }
        assertThrows(BackupException::class.java) { restoreBackup(db, """{"format":"something-else"}""") }
        assertThrows(BackupException::class.java) {
            restoreBackup(db, """{"format":"fynzo-backup","schemaVersion":99,"tables":{}}""")
        }
        val incomplete = org.json.JSONObject(exportBackup(db))
        incomplete.getJSONObject("tables").remove("transactions")
        assertThrows(BackupException::class.java) { restoreBackup(db, incomplete.toString()) }
        val malformed = org.json.JSONObject(exportBackup(db))
        malformed.getJSONObject("tables").getJSONArray("accounts").getJSONObject(0).remove("openingBalance")
        assertThrows(BackupException::class.java) { restoreBackup(db, malformed.toString()) }
        // Valid header but a broken row: the delete must be rolled back too.
        assertThrows(BackupException::class.java) {
            restoreBackup(db, """{"format":"fynzo-backup","schemaVersion":3,"tables":{"accounts":[{"id":"x","nope":1}]}}""")
        }
        assertEquals(before, snapshot())
    }
}
