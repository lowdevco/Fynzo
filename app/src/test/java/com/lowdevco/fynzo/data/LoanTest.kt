package com.lowdevco.fynzo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LoanTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()
    private val loan = Account(id = "loan", name = "Bike loan", type = AccountType.LOAN, openingBalance = -60_000, targetAmount = 100_000)

    @Test fun showsProgressAndLastEmiFromLinkedEmi() {
        val emi = Subscription(name = "Bike EMI", amount = 20_000, cycle = Cycle.MONTHLY, nextDueDate = day(2027, 1, 31),
            remaining = 3, totalPayments = 5, loanAccountId = "loan")
        val status = loanStatus(AccountWithBalance(loan, -60_000), listOf(emi))
        assertEquals(60_000L, status.owed)
        assertEquals(40, status.repaidPercent)
        assertEquals(emi, status.emi)
        assertEquals(3, status.paymentsLeft)
        assertEquals(day(2027, 3, 31), status.lastPayment) // keeps the 31st after February
    }

    @Test fun paidOffLoanIgnoresFinishedEmi() {
        val done = Subscription(name = "Bike EMI", amount = 20_000, cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 0, loanAccountId = "loan")
        val status = loanStatus(AccountWithBalance(loan, 0), listOf(done))
        assertEquals(0L, status.owed)
        assertEquals(100, status.repaidPercent)
        assertNull(status.emi)
        assertNull(status.lastPayment)
    }

    @Test fun withoutOriginalAmountThereIsNoPercent() {
        val status = loanStatus(AccountWithBalance(loan.copy(targetAmount = null), -500), emptyList())
        assertNull(status.repaidPercent)
        assertNull(status.paymentsLeft)
    }

    @Test fun netWorthCountsLoanOnceNotAlsoItsEmi() {
        val linked = Subscription(name = "Bike EMI", amount = 20_000, cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 3, loanAccountId = "loan")
        val other = Subscription(name = "Phone EMI", amount = 1_000, cycle = Cycle.MONTHLY, nextDueDate = 0, remaining = 2)
        val nw = netWorth(listOf(AccountWithBalance(loan, -60_000)), emptyList(), emptyList(), listOf(linked, other), emptyList(), 0)
        assertEquals(0L, nw.everyday) // loans stay out of everyday balances
        assertEquals(62_000L, nw.loans)
    }

    @Test fun loansAreNotEverydayAccounts() {
        assertEquals(false, AccountType.LOAN.isEveryday)
    }
}
