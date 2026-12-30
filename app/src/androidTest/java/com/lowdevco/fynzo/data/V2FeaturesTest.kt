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
class V2FeaturesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(context, FynzoDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private suspend fun balance(id: String) = db.accounts().observeWithBalance().first().single { it.account.id == id }.balance

    /**
     * Builds a real version-1 database from the exported v1 schema, then opens it with the
     * current code so Room runs the 1 -> 2 upgrade and checks the result against the v2 schema.
     */
    @Test fun upgradeFromV1KeepsDataAndFillsNewColumns() = runBlocking {
        val name = "upgrade-test.db"
        createOldDatabase(context, name, 1) { v1 ->
            v1.execSQL("INSERT INTO accounts (id, name, type, openingBalance, currency, createdAt, updatedAt) VALUES ('a', 'Bank', 'SAVINGS', 500, 'INR', 0, 0)")
            v1.execSQL("INSERT INTO subscriptions (id, name, amount, cycle, nextDueDate, updatedAt) VALUES ('s', 'Netflix', 199, 'MONTHLY', 20805, 0)")
        }

        val upgraded = FynzoDatabase.build(context, name) // same setup as the app
        try {
            assertEquals(500L, upgraded.accounts().observeWithBalance().first().single().balance)
            val sub = upgraded.subscriptions().observeAll().first().single()
            assertEquals(listOf<Any?>(TxnType.EXPENSE, false, null, null), listOf(sub.type, sub.autoAdd, sub.remaining, sub.categoryId))
            assertEquals(emptyList<Asset>(), upgraded.assets().observeAll().first()) // new table exists
        } finally {
            upgraded.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun lendingAndRepaymentsMoveBalancesButAreNotSpending() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 10_000)
        db.accounts().upsert(bank)
        val lent = Debt(person = "Rahul", direction = DebtDirection.LENT, amount = 3_000, date = 20800, accountId = bank.id)
        val borrowed = Debt(person = "Amit", direction = DebtDirection.BORROWED, amount = 1_000, date = 20800, accountId = bank.id)
        db.debts().upsert(lent)
        db.debts().upsert(borrowed)
        assertEquals(8_000L, balance(bank.id))

        db.debts().upsertPayment(DebtPayment(debtId = lent.id, amount = 1_200, date = 20801, accountId = bank.id))
        db.debts().upsertPayment(DebtPayment(debtId = borrowed.id, amount = 1_000, date = 20801, accountId = bank.id))
        assertEquals(8_200L, balance(bank.id))
        assertEquals(mapOf("Rahul" to 1_200L, "Amit" to 1_000L), db.debts().observeAll().first().associate { it.debt.person to it.repaid })
        assertEquals(emptyList<TxnRow>(), db.txns().observe(0, 99999, null, null).first()) // never a transaction

        // Only Rahul's open debt is due; Amit is settled.
        db.debts().upsert(lent.copy(dueDate = 20810))
        db.debts().upsert(borrowed.copy(dueDate = 20810))
        assertEquals(listOf("Rahul"), db.debts().dueBetween(20810, 20811).map { it.debt.person })

        // Deleting the loan undoes it and its repayment.
        db.debts().delete(lent.id)
        assertEquals(10_000L, balance(bank.id))
    }

    @Test fun autoAddBackfillsAndCountsDownEmis() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 0)
        db.accounts().upsert(bank)
        db.categories().upsert(Category(id = SALARY_CATEGORY_ID, name = "Salary", type = CategoryType.INCOME, color = 0))
        // Salary due 3 weeks ago, weekly: 4 receipts up to today (20800).
        db.subscriptions().upsert(Subscription(name = "Pay", amount = 1_000, cycle = Cycle.WEEKLY, nextDueDate = 20779, accountId = bank.id, type = TxnType.INCOME, autoAdd = true))
        // EMI with 2 left, monthly, first due long ago: only 2 payments, then paid off.
        db.subscriptions().upsert(Subscription(name = "EMI", amount = 300, cycle = Cycle.MONTHLY, nextDueDate = 20600, accountId = bank.id, remaining = 2, autoAdd = true))
        // Not auto-add: untouched.
        db.subscriptions().upsert(Subscription(name = "Manual", amount = 50, cycle = Cycle.MONTHLY, nextDueDate = 20700, accountId = bank.id))

        val added = db.subscriptions().runAutoAdd(today = 20800)
        assertEquals(mapOf("Pay" to List(4) { 1_000L }, "EMI" to List(2) { 300L }), added.groupBy({ it.first.name }, { it.second }))
        assertEquals(0, db.subscriptions().runAutoAdd(today = 20800).size) // running twice must not double-add

        val txns = db.txns().observe(0, 99999, null, null).first()
        assertEquals(4, txns.count { it.txn.note == "Pay" && it.txn.type == TxnType.INCOME && it.txn.categoryId == SALARY_CATEGORY_ID })
        assertEquals(listOf(20779L, 20786L, 20793L, 20800L), txns.filter { it.txn.note == "Pay" }.map { it.txn.date }.sorted())
        assertEquals(2, txns.count { it.txn.note == "EMI" })
        assertEquals(0, txns.count { it.txn.note == "Manual" })
        assertEquals(4_000L - 600, balance(bank.id))
        val subs = db.subscriptions().observeAll().first().associateBy { it.name }
        assertEquals(20807L, subs["Pay"]!!.nextDueDate)
        assertEquals(0, subs["EMI"]!!.remaining)
    }
}
