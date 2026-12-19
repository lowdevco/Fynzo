package com.lowdevco.fynzo.update

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCheckTest {
    @Test fun comparesVersionsNumberByNumber() {
        assertEquals(true, isNewer("v1.0.1", "1.0.0"))
        assertEquals(true, isNewer("v0.10.0", "0.9.2")) // not alphabetical
        assertEquals(true, isNewer("1.0", "0.9.9"))
        assertEquals(false, isNewer("v1.0.0", "1.0.0"))
        assertEquals(false, isNewer("v1.0", "1.0.0"))
        assertEquals(false, isNewer("v0.9.9", "1.0.0"))
    }
}
