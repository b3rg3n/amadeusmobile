package ru.bergen.amadeus

import org.junit.Assert.*
import org.junit.Test

class ReplyModeTest {
    @Test fun onlySearchNeedsAccount() {
        assertTrue(replyMode(true).allows("search_public_web"))
        assertFalse(replyMode(false).allows("search_public_web"))
        for (mode in listOf(replyMode(true), replyMode(false))) {
            for (tool in listOf("web_fetch", "local_time", "attachment_info")) {
                assertTrue(mode.allows(tool))
                assertFalse(ReplyMode.Whole.allows(tool))
            }
            assertFalse(mode.allows("unknown"))
        }
    }

    @Test fun detectUnsupportedTools() {
        assertTrue(rejectsTools("Tools not supported"))
        assertFalse(rejectsTools("context too long"))
    }
}
