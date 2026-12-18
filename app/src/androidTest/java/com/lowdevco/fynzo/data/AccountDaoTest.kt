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
class AccountDaoTest {
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, FynzoDatabase::class.java,
        ).build()
    }

    @After fun close() = db.close()

    private suspend fun balances() = db.accounts().observeWithBalance().first().associate { it.account.name to it.balance }

    @Test fun balanceIsCalculatedFromTransactions() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 1000)
        val card = Account(name = "Card", type = AccountType.CREDIT, openingBalance = -500)
        db.accounts().upsert(bank)
        db.accounts().upsert(card)
        val expense = Txn(accountId = bank.id, amount = 50, type = TxnType.EXPENSE, date = 0)
        db.txns().upsert(Txn(accountId = bank.id, amount = 200, type = TxnType.INCOME, date = 0))
        db.txns().upsert(expense)
        db.txns().upsert(Txn(accountId = bank.id, toAccountId = card.id, amount = 100, type = TxnType.TRANSFER, date = 0))

        assertEquals(mapOf("Bank" to 1050L, "Card" to -400L), balances())

        db.txns().softDelete(expense.id)
        assertEquals(1100L, balances()["Bank"])

        // Deleting the card also deletes the transfer into it.
        db.accounts().delete(card.id)
        assertEquals(mapOf("Bank" to 1200L), balances())
    }
}
