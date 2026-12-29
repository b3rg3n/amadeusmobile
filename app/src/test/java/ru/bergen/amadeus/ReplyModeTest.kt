package ru.bergen.amadeus

import org.junit.Assert.*
import org.junit.Test

class ReplyModeTest {
    @Test fun plusUsesWholeResponsesEvenWithoutAccount() {
        assertEquals(ReplyMode.Whole, replyMode(Provider.Plus, false, false, "загугли Java"))
        assertEquals(ReplyMode.Search, replyMode(Provider.Plus, true, false, "Какая сейчас версия Java?"))
    }

    @Test fun searchDoesNotEnableOtherTools() {
        val mode = replyMode(Provider.Polza, true, false, "Привет! Загугли пж, какая сейчас версия Java")
        assertEquals(ReplyMode.Search, mode)
        assertTrue(mode.allows("search_public_web"))
        listOf("web_fetch", "attachment_info", "local_time").forEach { assertFalse(mode.allows(it)) }
        assertFalse(ReplyMode.Whole.allows("search_public_web"))
    }

    @Test fun preserveOrdinaryStreamingAndManualTools() {
        assertEquals(ReplyMode.Stream, replyMode(Provider.Compatible, true, false, "Привет"))
        assertEquals(ReplyMode.Stream, replyMode(Provider.Polza, false, false, "Погугли Java"))
        assertEquals(ReplyMode.Tools, replyMode(Provider.Plus, true, true, "Привет"))
    }
}
