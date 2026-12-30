package com.lowdevco.fynzo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LoanTest {
    @Test fun reducingBalanceUsesAnnualRateAndFullTerm() {
        assertEquals(10_000_000L, loanRepayment(10_000_000, 0, 24))
        assertEquals(10_100_000L, loanRepayment(10_000_000, 1200, 1))
        assertEquals(11_297_633L, loanRepayment(10_000_000, 1200, 24))
        assertNull(loanRepayment(Long.MAX_VALUE, 1200, 24))
        assertNull(loanRepayment(100, 1200, 0))
    }

    @Test fun progressUsesTotalIncludingInterestInsteadOfPrincipal() {
        val account = Account(name = "Loan", type = AccountType.LOAN, openingBalance = -22000,
            targetAmount = 21000, loanTotal = 24000)
        assertEquals(8, loanStatus(AccountWithBalance(account, -22000), emptyList()).repaidPercent)
    }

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

    @Test fun prepaidLoanCapsEmisLeft() {
        val emi = Subscription(name = "Bike EMI", amount = 20_000, cycle = Cycle.MONTHLY, nextDueDate = day(2027, 1, 31),
            remaining = 3, totalPayments = 5, loanAccountId = "loan")
        assertEquals(1, loanStatus(AccountWithBalance(loan, -15_000), listOf(emi)).paymentsLeft)
        val paidOff = listOf(emi).cappedByLoans(listOf(AccountWithBalance(loan, 0)))
        assertEquals(0, paidOff.single().remaining)
        assertEquals(emptyList<Upcoming>(), upcomingItems(day(2027, 1, 1), day(2027, 12, 31), listOf(emi),
            listOf(AccountWithBalance(loan, 0)), emptyList(), emptyList(), emptyList()) { it.toString() })
    }

    @Test fun overpaidLoanRaisesNetWorth() {
        val bank = AccountWithBalance(Account(name = "Bank", type = AccountType.SAVINGS, openingBalance = 0), 90_000)
        val nw = netWorth(listOf(bank, AccountWithBalance(loan, 10_000)), emptyList(), emptyList(), emptyList(), emptyList(), 0)
        assertEquals(100_000L, nw.total)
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
