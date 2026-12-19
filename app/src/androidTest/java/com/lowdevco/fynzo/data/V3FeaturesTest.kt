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
class V3FeaturesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, FynzoDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private suspend fun balances() = db.accounts().observeWithBalance().first().associate { it.account.name to it.balance }

    @Test fun upgradeFromV2MovesGoalsAndFdAssetsIntoAccounts() = runBlocking {
        val name = "upgrade-v2.db"
        createOldDatabase(context, name, 2) {
            it.execSQL("INSERT INTO accounts (id, name, type, openingBalance, currency, createdAt, updatedAt) VALUES ('a', 'Bank', 'SAVINGS', 500, 'INR', 0, 0)")
            it.execSQL("INSERT INTO goals (id, name, targetAmount, savedAmount, deadline, updatedAt) VALUES ('g', 'Phone', 40000, 12500, 21000, 0)")
            it.execSQL("INSERT INTO assets (id, name, kind, value, updatedAt) VALUES ('f', 'SBI FD', 'FD', 100000, 1766000000000)")
            it.execSQL("INSERT INTO assets (id, name, kind, value, updatedAt) VALUES ('au', 'Gold', 'GOLD', 5000, 0)")
        }
        val upgraded = FynzoDatabase.build(context, name) // same setup as the app
        try {
            val accounts = upgraded.accounts().observeWithBalance().first().associateBy { it.account.name }
            assertEquals(listOf(AccountType.GOAL, 12500L, 40000L, 21000L), accounts["Phone"]!!.let { listOf(it.account.type, it.balance, it.account.targetAmount, it.account.deadline) })
            assertEquals(listOf(AccountType.FD, 100000L, 20439L), accounts["SBI FD"]!!.let { listOf(it.account.type, it.balance, it.account.startDate) })
            assertEquals(500L, accounts["Bank"]!!.balance)
            assertEquals(listOf("Gold"), upgraded.assets().observeAll().first().map { it.name }) // non-FD assets stay
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun upgradeFromV3KeepsEmisAndLeavesTenureUnknown() = runBlocking {
        val name = "upgrade-v3.db"
        createOldDatabase(context, name, 3) {
            it.execSQL(
                "INSERT INTO subscriptions (id, name, amount, cycle, nextDueDate, type, remaining, autoAdd, updatedAt) " +
                    "VALUES ('e', 'Phone EMI', 2500, 'MONTHLY', 20812, 'EXPENSE', 8, 0, 0)"
            )
        }
        val upgraded = FynzoDatabase.build(context, name)
        try {
            val emi = upgraded.subscriptions().observeAll().first().single()
            assertEquals(listOf<Any?>(8, null), listOf(emi.remaining, emi.totalPayments))
            assertEquals(EmiProgress(null, null, 8, null, 20_000), emiProgress(emi))
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun restoringAV2BackupMovesGoalsToo() = runBlocking {
        restoreBackup(
            db,
            """{"format":"fynzo-backup","schemaVersion":2,"tables":{
                "accounts":[],"categories":[],"transactions":[],"budgets":[],"subscriptions":[],"debts":[],"debt_payments":[],
                "goals":[{"id":"g","name":"Trip","targetAmount":9000,"savedAmount":3000,"deadline":null,"updatedAt":0,"deletedAt":null}],
                "assets":[{"id":"f","name":"Old FD","kind":"FD","value":7000,"updatedAt":0,"deletedAt":null}]}}""",
        )
        assertEquals(mapOf("Trip" to 3000L, "Old FD" to 7000L), balances())
        assertEquals(emptyList<Asset>(), db.assets().observeAll().first())
    }

    @Test fun fdLifecycleMovesMoneyAndRecordsInterestOnlyAtClose() = runBlocking {
        val bank = Account(id = "bank", name = "Bank", type = AccountType.SAVINGS, openingBalance = 100_000)
        db.accounts().upsert(bank)
        val fd = Account(id = "fd", name = "FD", type = AccountType.FD, openingBalance = 0, interestRate = 700, startDate = 20000)
        db.accounts().createFd(fd, 50_000, from = "bank")
        assertEquals(mapOf("Bank" to 50_000L, "FD" to 50_000L), balances())

        db.txns().upsert(Txn(accountId = "bank", toAccountId = "fd", amount = 10_000, type = TxnType.TRANSFER, date = 20100)) // top-up
        db.txns().upsert(Txn(accountId = "fd", toAccountId = "bank", amount = 5_000, type = TxnType.TRANSFER, date = 20200)) // withdraw
        assertEquals(mapOf("Bank" to 45_000L, "FD" to 55_000L), balances())
        assertEquals(0, db.txns().observe(0, 99999, null, null).first().count { it.txn.type != TxnType.TRANSFER }) // nothing is income/spending yet

        db.accounts().closeFd("fd", balance = 55_000, received = 58_000, to = "bank", date = 20365)
        assertEquals(mapOf("Bank" to 103_000L, "FD" to 0L), balances())
        val income = db.txns().observe(0, 99999, null, null).first().filter { it.txn.type == TxnType.INCOME }
        assertEquals(listOf(3_000L), income.map { it.txn.amount }) // only the interest counts as income

        // Closing early for less than deposited records the shortfall as an expense.
        val fd2 = fd.copy(id = "fd2", name = "FD2")
        db.accounts().createFd(fd2, 20_000, from = null) // already open, not from a Fynzo account
        db.accounts().closeFd("fd2", balance = 20_000, received = 19_500, to = "bank", date = 20365)
        assertEquals(mapOf("Bank" to 122_500L, "FD" to 0L, "FD2" to 0L), balances())
        assertEquals(500L, db.txns().observe(0, 99999, null, null).first().single { it.txn.type == TxnType.EXPENSE }.txn.amount)
    }

    @Test fun jarTransfersAndDeletingAJarReturnsTheMoney() = runBlocking {
        db.accounts().upsert(Account(id = "bank", name = "Bank", type = AccountType.SAVINGS, openingBalance = 10_000))
        db.accounts().upsert(Account(id = "jar", name = "Jar", type = AccountType.GOAL, openingBalance = 1_000, targetAmount = 9_000))
        db.txns().upsert(Txn(accountId = "bank", toAccountId = "jar", amount = 4_000, type = TxnType.TRANSFER, date = 20800))
        db.txns().upsert(Txn(accountId = "jar", toAccountId = "bank", amount = 500, type = TxnType.TRANSFER, date = 20801))
        assertEquals(mapOf("Bank" to 6_500L, "Jar" to 4_500L), balances())

        db.accounts().delete("jar")
        assertEquals(mapOf("Bank" to 10_000L), balances()) // both transfers removed; the starting 1,000 wasn't from Bank
    }
}
