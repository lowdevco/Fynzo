package com.lowdevco.fynzo.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinTest {
    @Test fun onlyTheRightPinMatchesAndThePinIsNotStored() {
        val stored = hashPin("0420")
        assertTrue(pinMatches("0420", stored))
        assertFalse(pinMatches("0421", stored))
        assertFalse("0420" in stored)
        assertNotEquals(stored, hashPin("0420")) // salted
    }

    @Test fun wrongTriesWaitLongerEachTime() {
        assertEquals(listOf(0L, 0L, 30_000L, 60_000L, 120_000L), listOf(1, 4, 5, 6, 7).map(::pinWaitMs))
        assertEquals(MAX_WAIT_MS, pinWaitMs(500))
    }
}
