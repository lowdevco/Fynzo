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
class BudgetDaoTest {
    private lateinit var db: FynzoDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, FynzoDatabase::class.java,
        ).build()
    }

    @After fun close() = db.close()

    // December 2026 is epoch days 20788..20818.
    private suspend fun dec() = db.budgets().observe("2026-12", 20788, 20818).first()
        .associate { it.categoryName to (it.spent to it.budget.amount) }

    @Test fun spentCountsOnlyThatCategorysExpensesInTheMonth() = runBlocking {
        val bank = Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 0)
        val food = Category(name = "Food", type = CategoryType.EXPENSE, color = 0)
        val bills = Category(name = "Bills", type = CategoryType.EXPENSE, color = 0)
        db.accounts().upsert(bank)
        db.categories().upsert(food)
        db.categories().upsert(bills)
        val deleted = Txn(accountId = bank.id, categoryId = food.id, amount = 999, type = TxnType.EXPENSE, date = 20800)
        listOf(
            Txn(accountId = bank.id, categoryId = food.id, amount = 300, type = TxnType.EXPENSE, date = 20790),
            Txn(accountId = bank.id, categoryId = food.id, amount = 200, type = TxnType.EXPENSE, date = 20818),
            Txn(accountId = bank.id, categoryId = food.id, amount = 50, type = TxnType.EXPENSE, date = 20787), // November
            Txn(accountId = bank.id, categoryId = food.id, amount = 70, type = TxnType.INCOME, date = 20790), // refund-like income
            Txn(accountId = bank.id, categoryId = bills.id, amount = 40, type = TxnType.EXPENSE, date = 20790),
            deleted,
        ).forEach { db.txns().upsert(it) }
        db.txns().softDelete(deleted.id)
        db.budgets().save(Budget(categoryId = food.id, amount = 400, month = "2026-12"))

        assertEquals(mapOf("Food" to (500L to 400L)), dec())
    }

    @Test fun deleteThenReAddAndCopyMonth() = runBlocking {
        val food = Category(name = "Food", type = CategoryType.EXPENSE, color = 0)
        val bills = Category(name = "Bills", type = CategoryType.EXPENSE, color = 0)
        db.categories().upsert(food)
        db.categories().upsert(bills)

        val first = Budget(categoryId = food.id, amount = 400, month = "2026-12")
        db.budgets().save(first)
        db.budgets().softDelete(first.id)
        assertEquals(emptyMap<String, Pair<Long, Long>>(), dec())

        // Re-adding the same category and month must not clash with the deleted row.
        db.budgets().save(Budget(categoryId = food.id, amount = 600, month = "2026-12"))
        assertEquals(mapOf("Food" to (0L to 600L)), dec())

        // Copying November keeps December's own Food budget and adds Bills.
        db.budgets().save(Budget(categoryId = food.id, amount = 1, month = "2026-11"))
        db.budgets().save(Budget(categoryId = bills.id, amount = 250, month = "2026-11"))
        db.budgets().copyMonth("2026-11", "2026-12")
        assertEquals(mapOf("Food" to (0L to 600L), "Bills" to (0L to 250L)), dec())
    }
}
