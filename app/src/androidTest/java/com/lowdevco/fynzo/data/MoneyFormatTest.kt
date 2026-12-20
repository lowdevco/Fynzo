package com.lowdevco.fynzo.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** On device: Android's ICU formatter does Indian lakh grouping; the plain JVM one can't. */
@RunWith(AndroidJUnit4::class)
class MoneyFormatTest {
    @Test fun rupeesUseIndianGroupingWhateverThePhoneLanguage() {
        assertEquals("₹1,00,000.00", formatAmount(10_000_000, "INR"))
    }
}
