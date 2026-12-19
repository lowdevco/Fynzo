package com.lowdevco.fynzo.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfirmationCodeTest {
    @Test fun onlyTheDisplayedCodeConfirmsAndOnlyOnce() {
        val code = ConfirmationCode()
        assertTrue(code.text.matches(Regex("FYNZO[0-9]{5}")))
        assertFalse(code.consume(""))
        assertFalse(code.consume(code.text.lowercase()))
        assertFalse(code.consume(code.text.dropLast(1)))
        assertFalse(code.consume(code.text + "0"))
        assertTrue(code.consume(code.text))
        assertFalse(code.consume(code.text))
    }
}
