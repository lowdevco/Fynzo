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
class SubscriptionDaoTest {
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, FynzoDatabase::class.java,
        ).build()
    }

    @After fun close() = db.close()

    @Test fun finalPaymentAndAnchorSurviveRestore() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 100)
        db.accounts().upsert(bank)
        val start = java.time.LocalDate.of(2027, 1, 31)
        val loan = Subscription(name = "Loan", accountId = bank.id, amount = 33,
            remaining = 3, totalPayments = 3, finalExtra = 1, nextDueDate = start.toEpochDay(), cycle = Cycle.MONTHLY)
        db.subscriptions().upsert(loan)
        db.subscriptions().pay(loan, loan.nextDueDate)
        restoreBackup(db, exportBackup(db))
        val feb = db.subscriptions().observeAll().first().single()
        val march = db.subscriptions().pay(feb, feb.nextDueDate)
        assertEquals(start.plusMonths(2).toEpochDay(), march.nextDueDate)
        db.subscriptions().pay(march, march.nextDueDate)
        assertEquals(0L, db.accounts().observeWithBalance().first().single().balance)
    }

    @Test fun payAddsExpenseAndMovesDueDate() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 1000)
        db.accounts().upsert(bank)
        db.categories().upsert(Category(id = BILLS_CATEGORY_ID, name = "Bills", type = CategoryType.EXPENSE, color = 0))
        val netflix = Subscription(name = "Netflix", amount = 199, cycle = Cycle.MONTHLY, nextDueDate = 20805, accountId = bank.id)
        val noAccount = Subscription(name = "Gym", amount = 500, cycle = Cycle.WEEKLY, nextDueDate = 20805)
        db.subscriptions().upsert(netflix)
        db.subscriptions().upsert(noAccount)

        db.subscriptions().pay(netflix, date = 20806)
        db.subscriptions().pay(noAccount, date = 20806)

        val txns = db.txns().observe(0, 99999, null, null).first()
        assertEquals(1, txns.size) // Gym has no account, so no expense
        assertEquals(listOf(199L, 20806L, BILLS_CATEGORY_ID, "Netflix"), txns[0].txn.let { listOf(it.amount, it.date, it.categoryId, it.note) })
        assertEquals(801L, db.accounts().observeWithBalance().first().single().balance)
        assertEquals(
            mapOf("Netflix" to nextDue(20805, Cycle.MONTHLY), "Gym" to 20812L),
            db.subscriptions().observeAll().first().associate { it.name to it.nextDueDate },
        )
        // Only bills due in the window are picked up for reminders.
        assertEquals(listOf("Gym"), db.subscriptions().dueBetween(20812, 20813).map { it.name })
    }

    @Test fun emiLinkedToLoanMovesMoneyIntoTheLoan() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 50_000)
        val loan = Account(name = "Bike loan", type = AccountType.LOAN, openingBalance = -30_000)
        db.accounts().upsert(bank)
        db.accounts().upsert(loan)
        val emi = Subscription(name = "Bike EMI", amount = 10_000, cycle = Cycle.MONTHLY, nextDueDate = 20805,
            accountId = bank.id, remaining = 3, totalPayments = 3, loanAccountId = loan.id)
        db.subscriptions().upsert(emi)

        db.subscriptions().pay(emi, 20805)

        val txn = db.txns().observe(0, 99999, null, null).first().single().txn
        assertEquals(listOf(TxnType.TRANSFER, bank.id, loan.id, 10_000L, null), listOf(txn.type, txn.accountId, txn.toAccountId, txn.amount, txn.categoryId))
        val balances = db.accounts().observeWithBalance().first().associate { it.account.name to it.balance }
        assertEquals(mapOf("Bank" to 40_000L, "Bike loan" to -20_000L), balances)

        // Deleting the loan unlinks the EMI; later payments go back to being plain spending.
        db.accounts().delete(loan.id)
        assertEquals(null, db.subscriptions().observeAll().first().single().loanAccountId)
    }
}
