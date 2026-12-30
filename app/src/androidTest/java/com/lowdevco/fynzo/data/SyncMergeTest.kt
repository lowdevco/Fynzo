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

/** Two phones syncing through one file: newest edit wins, deletions travel, nothing is lost. */
@RunWith(AndroidJUnit4::class)
class SyncMergeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var phoneA: FynzoDatabase
    private lateinit var phoneB: FynzoDatabase

    @Before fun open() {
        phoneA = Room.inMemoryDatabaseBuilder(context, FynzoDatabase::class.java).build()
        phoneB = Room.inMemoryDatabaseBuilder(context, FynzoDatabase::class.java).build()
    }

    @After fun close() {
        phoneA.close()
        phoneB.close()
    }

    private suspend fun notes(db: FynzoDatabase) = db.txns().observe(0, 99999, null, null).first().map { it.txn.note }.sorted()
    private suspend fun balances(db: FynzoDatabase) = db.accounts().observeWithBalance().first().associate { it.account.name to it.balance }

    @Test fun sameTimestampEditsConverge() = runBlocking {
        phoneA.accounts().upsert(Account(id = "bank", name = "Bank A", type = AccountType.SAVINGS, openingBalance = 0, updatedAt = 7))
        phoneB.accounts().upsert(Account(id = "bank", name = "Bank B", type = AccountType.SAVINGS, openingBalance = 0, updatedAt = 7))
        val a = exportBackup(phoneA)
        val b = exportBackup(phoneB)
        mergeSnapshot(phoneA, b)
        mergeSnapshot(phoneB, a)
        assertEquals(balances(phoneA).keys, balances(phoneB).keys)
    }

    @Test fun olderPhoneEditKeepsNewerColumns() = runBlocking {
        phoneA.accounts().upsert(Account(id = "loan", name = "Loan", type = AccountType.LOAN, openingBalance = -50_000, loanTotal = 120_000, color = 7, updatedAt = 1))
        // A v6 phone renames it later; its snapshot has no loanTotal column.
        val old = org.json.JSONObject(exportBackup(phoneA)).put("schemaVersion", 6)
        val row = old.getJSONObject("tables").getJSONArray("accounts").getJSONObject(0)
        row.remove("loanTotal"); row.remove("loanMonths"); row.remove("color")
        row.put("name", "Home loan").put("updatedAt", 5)
        mergeSnapshot(phoneA, old.toString())
        val loan = phoneA.accounts().observeWithBalance().first().single().account
        assertEquals(listOf<Any?>("Home loan", 120_000L, 7), listOf(loan.name, loan.loanTotal, loan.color))
    }

    @Test fun twoPhonesConverge() = runBlocking {
        val bank = Account(id = "bank", name = "Bank", type = AccountType.SAVINGS, openingBalance = 1000, updatedAt = 1)
        phoneA.accounts().upsert(bank)
        val lunch = Txn(id = "t1", accountId = "bank", amount = 100, type = TxnType.EXPENSE, date = 20800, note = "lunch", updatedAt = 10)
        phoneA.txns().upsert(lunch)

        // B syncs for the first time and gets everything.
        assertEquals(2, mergeSnapshot(phoneB, exportBackup(phoneA)))
        assertEquals(listOf("lunch"), notes(phoneB))

        // Offline, both edit: A renames lunch later than B does; B adds a coffee and deletes nothing.
        phoneB.txns().upsert(lunch.copy(note = "lunch (B)", updatedAt = 20))
        phoneA.txns().upsert(lunch.copy(note = "lunch (A)", amount = 150, updatedAt = 30))
        phoneB.txns().upsert(Txn(id = "t2", accountId = "bank", amount = 40, type = TxnType.EXPENSE, date = 20801, note = "coffee", updatedAt = 25))

        // B syncs (merges A's copy), then A syncs (merges B's copy).
        mergeSnapshot(phoneB, exportBackup(phoneA))
        mergeSnapshot(phoneA, exportBackup(phoneB))
        assertEquals(listOf("coffee", "lunch (A)"), notes(phoneA))
        assertEquals(notes(phoneA), notes(phoneB))
        assertEquals(mapOf("Bank" to 810L), balances(phoneA))
        assertEquals(balances(phoneA), balances(phoneB))

        // A deletes the coffee; the deletion reaches B. Merging again changes nothing.
        phoneA.txns().softDelete("t2", time = 40)
        mergeSnapshot(phoneB, exportBackup(phoneA))
        assertEquals(listOf("lunch (A)"), notes(phoneB))
        assertEquals(0, mergeSnapshot(phoneB, exportBackup(phoneA)))
    }

    @Test fun budgetsWithDifferentIdsConverge() = runBlocking {
        val budget = Budget(id = "a", categoryId = "food", month = "2026-12", amount = 100, updatedAt = 5)
        phoneA.budgets().upsert(budget)
        phoneB.budgets().upsert(budget.copy(id = "b", amount = 200))
        assertEquals(0, mergeSnapshot(phoneB, exportBackup(phoneA)))
        assertEquals(1, mergeSnapshot(phoneA, exportBackup(phoneB)))
        assertEquals(0, mergeSnapshot(phoneB, exportBackup(phoneA)))
    }

    @Test fun refusesDataFromANewerAppVersion() {
        assertThrows(BackupException::class.java) {
            mergeSnapshot(phoneA, """{"format":"fynzo-backup","schemaVersion":99,"tables":{}}""")
        }
    }
}
