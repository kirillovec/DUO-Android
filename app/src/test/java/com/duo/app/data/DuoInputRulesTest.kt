package com.duo.app.data

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DuoInputRulesTest {
    @Test
    fun inviteCodeKeepsOnlyServerAllowedCharacters() {
        assertEquals("ABCDEF1234", DuoInputRules.sanitizeInviteCode("abc-def 1234xyz"))
    }

    @Test
    fun inviteCodeRejectsLettersOutsideHexAlphabet() {
        assertFalse(DuoInputRules.isValidInviteCode("ABCDEF123G"))
        assertFalse(DuoInputRules.isValidInviteCode("АBCDEF1234"))
        assertTrue(DuoInputRules.isValidInviteCode("ABCDEF1234"))
    }

    @Test
    fun amountParserSupportsCommaAndRoundsToMinorUnits() {
        assertEquals(1235L, DuoInputRules.parseAmountMinor("12,345"))
        assertEquals(1200L, DuoInputRules.parseAmountMinor("12"))
    }

    @Test
    fun amountParserRejectsInvalidZeroNegativeAndOverflow() {
        assertNull(DuoInputRules.parseAmountMinor("abc"))
        assertNull(DuoInputRules.parseAmountMinor(""))
        assertNull(DuoInputRules.parseAmountMinor("0"))
        assertNull(DuoInputRules.parseAmountMinor("-1.00"))
        assertNull(DuoInputRules.parseAmountMinor("999999999999999999999999"))
        assertNull(DuoInputRules.parseAmountMinor("1.2.3"))
    }

    @Test
    fun eventDateTimeUsesExplicitZoneAndRejectsImpossibleDates() {
        assertEquals(
            "2026-12-31T23:45:00Z",
            DuoInputRules.parseEventStart("2026-12-31 23:45", ZoneId.of("UTC"))
        )
        assertNull(DuoInputRules.parseEventStart("2026-02-30 12:00", ZoneId.of("UTC")))
    }

    @Test
    fun eventDateTimeRejectsTimesInsideDaylightSavingGap() {
        val stockholm = ZoneId.of("Europe/Stockholm")
        assertNull(DuoInputRules.parseEventStart("2026-03-29 02:30", stockholm))
    }

    @Test
    fun eventDateTimeResolvesDaylightSavingOverlapDeterministically() {
        val stockholm = ZoneId.of("Europe/Stockholm")
        assertEquals(
            "2026-10-25T00:30:00Z",
            DuoInputRules.parseEventStart("2026-10-25 02:30", stockholm)
        )
    }

    @Test
    fun isoDateRejectsInvalidCalendarDate() {
        assertTrue(DuoInputRules.isValidIsoDate("2026-12-31"))
        assertFalse(DuoInputRules.isValidIsoDate("2026-02-30"))
    }
}
