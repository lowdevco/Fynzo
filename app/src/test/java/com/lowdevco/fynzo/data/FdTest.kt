package com.lowdevco.fynzo.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FdTest {
    private val fd = Account(id = "fd", name = "SBI FD", type = AccountType.FD, openingBalance = 100_000_00, interestRate = 700, startDate = 0)

    @Test fun compoundsQuarterly() {
        assertEquals(100_000_00L, fdValue(fd, emptyList(), 0))
        // 7% a year, quarterly: 1.0175^4 = 1.071859 -> ₹1,07,185.90
        assertEquals(107_185_90L, fdValue(fd, emptyList(), 365))
        assertEquals(100_000_00L, fdValue(fd.copy(interestRate = null), emptyList(), 365)) // no rate: no interest
    }

    @Test fun depositsAndWithdrawalsGrowFromTheirOwnDates() {
        val txns = listOf(
            Txn(accountId = "bank", toAccountId = "fd", amount = 50_000_00, type = TxnType.TRANSFER, date = 365), // top-up after a year
            Txn(accountId = "fd", toAccountId = "bank", amount = 10_000_00, type = TxnType.TRANSFER, date = 365), // and a withdrawal
            Txn(accountId = "bank", toAccountId = "fd", amount = 1, type = TxnType.TRANSFER, date = 400, deletedAt = 1), // deleted: ignored
        )
        assertEquals(107_185_90L + 40_000_00L, fdValue(fd, txns, 365))
        assertEquals(140_000_00L, fdValue(fd, txns, 0)) // future flows count at face value, like the balance
    }

    @Test fun futureStartFdKeepsFaceValueAndSelfTransfersAreIgnored() {
        val future = fd.copy(openingBalance = 0, startDate = 100)
        val txns = listOf(
            Txn(accountId = "bank", toAccountId = "fd", amount = 50_000_00, type = TxnType.TRANSFER, date = 100),
            Txn(accountId = "fd", toAccountId = "fd", amount = 9_999_00, type = TxnType.TRANSFER, date = 100),
        )
        assertEquals(50_000_00L, fdValue(future, txns, 95)) // was 0 before the start date
    }

    @Test fun interestStopsAtMaturity() {
        assertEquals(fdValue(fd, emptyList(), 365), fdValue(fd.copy(maturityDate = 365), emptyList(), 2000))
    }

    @Test fun closedFdReturnsZero() {
        val closeTxns = listOf(
            Txn(accountId = "fd", amount = 7_185_90, type = TxnType.INCOME, date = 365), // interest credited
            Txn(accountId = "fd", toAccountId = "bank", amount = 107_185_90, type = TxnType.TRANSFER, date = 365), // transferred out
        )
        assertEquals(0L, fdValue(fd, closeTxns, 365))
    }

    @Test fun cardLimitFromFdOrFixed() {
        val card = Account(name = "Card", type = AccountType.CREDIT, openingBalance = 0, creditLimit = 50_000)
        assertEquals(50_000L, cardLimit(card, null))
        assertEquals(90_000L, cardLimit(card.copy(securedByFdId = "fd", fdLimitPercent = 90), 100_000))
        assertEquals(50_000L, cardLimit(card.copy(securedByFdId = "fd", fdLimitPercent = 90), null)) // FD deleted: fall back
        assertEquals(null, cardLimit(card.copy(creditLimit = null), null))
        val status = CardStatus(cycleSpend = 0, owed = 30_000, dueDate = null, limit = 90_000)
        assertEquals(60_000L, status.available)
        assertEquals(33, status.usedPercent)
    }
}
