package ru.bergen.amadeus

import org.junit.Assert.*
import org.junit.Test

class UpdatesTest {
    @Test fun versionsMatchAndroidCodes() {
        assertEquals(101, updateCode("0.1.1"))
        assertEquals(102, updateCode("0.1.2"))
        assertTrue(updateCode("0.10.0")!! > updateCode("0.9.99")!!)
        assertEquals(10000, updateCode("1.0.0"))
    }

    @Test fun rejectAmbiguousOrInvalidVersions() {
        listOf("0.1.100", "1.2", "1.2.3-rc", "../1.2.3").forEach { assertNull(updateCode(it)) }
    }
}
