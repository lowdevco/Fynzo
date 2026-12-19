package com.lowdevco.fynzo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Locale

class MoneyTest {
    @Test fun parsesToMinorUnits() {
        assertEquals(1250L, parseAmount("12.5", "INR"))
        assertEquals(1250L, parseAmount(" 12.50 ", "INR"))
        assertEquals(100000L, parseAmount("1,000", "INR"))
        assertEquals(-500000L, parseAmount("-5000", "INR"))
        assertEquals(1200L, parseAmount("1200", "JPY")) // yen has no decimals
    }

    @Test fun rejectsBadInput() {
        assertNull(parseAmount("12.555", "INR"))
        assertNull(parseAmount("abc", "INR"))
        assertNull(parseAmount("", "INR"))
        assertNull(parseAmount("12.5", "JPY"))
    }

    @Test fun roundTripsThroughTextField() {
        assertEquals("12.50", amountInputText(1250, "INR"))
        assertEquals(1250L, parseAmount(amountInputText(1250, "INR"), "INR"))
    }

    @Test fun formatsWithCurrency() {
        assertEquals("₹1,234.56", formatAmount(123456, "INR", Locale.US))
    }

    @Test fun rejectsAmbiguousGrouping() {
        for (input in listOf("12,50", "1,,000", "1e5", "1,000,12", "10.2,0", "1,")) {
            assertNull(input, parseAmount(input, "INR"))
        }
        assertEquals(12345678L, parseAmount("1,23,456.78", "INR")) // Indian grouping
        assertEquals(12345678L, parseAmount("123,456.78", "INR"))
    }
}
