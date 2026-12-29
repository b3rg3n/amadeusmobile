package ru.bergen.amadeus

import org.junit.Assert.*
import org.junit.Test

class MobileSettingsTest {
    @Test fun pagesAreOnlyAddedForOpenDestinations() {
        assertEquals(3, pageCount(null, null))
        assertEquals(4, pageCount(Detail.Account, null))
        assertEquals(4, pageCount(Detail.Connections, null))
        assertEquals(5, pageCount(Detail.Connections, Provider.Plus))
        assertEquals(3, pageCount(null, Provider.Plus))
    }

    @Test fun balanceDoesNotAssumeRublesOrConfuseUsageWithRemainder() {
        assertEquals("0 $", money("0", "usd"))
        assertEquals("10.35 ₽", money("10.35", "RUB"))
        assertEquals("8", money("8", ""))
        assertEquals("75%", remainingQuota(25))
        assertThrows(IllegalArgumentException::class.java) { remainingQuota(101) }
        assertThrows(IllegalArgumentException::class.java) { money("null", "USD") }
    }
}
