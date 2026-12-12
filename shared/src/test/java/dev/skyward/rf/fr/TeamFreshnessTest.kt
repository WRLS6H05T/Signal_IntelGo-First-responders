package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamFreshnessTest {

    private val now = 1_700_000_000_000L

    @Test
    fun staleStartsAtSixtySeconds() {
        assertFalse(TeamFreshness.isStale(now - 59_999, now))
        assertTrue(TeamFreshness.isStale(now - 60_000, now))
        assertTrue(TeamFreshness.isStale(now - 120_000, now))
    }

    @Test
    fun aReportWithNoTimeIsStale() {
        assertTrue(TeamFreshness.isStale(0L, now))
    }

    @Test
    fun ageIsWholeSecondsAndNeverNegative() {
        assertEquals(0L, TeamFreshness.ageSeconds(now + 5_000, now))
        assertEquals(59L, TeamFreshness.ageSeconds(now - 59_999, now))
        assertEquals(61L, TeamFreshness.ageSeconds(now - 61_000, now))
        assertEquals("0s ago", TeamFreshness.ageLabel(now - 400, now))
        assertEquals("1m 5s ago", TeamFreshness.ageLabel(now - 65_000, now))
    }

    @Test
    fun accuracyIsInMetresOrSaysUnknown() {
        assertEquals("±12 m", TeamFreshness.accuracyLabel(12.4))
        assertEquals("±0 m", TeamFreshness.accuracyLabel(0.0))
        assertEquals("accuracy unknown", TeamFreshness.accuracyLabel(null))
        assertEquals("accuracy unknown", TeamFreshness.accuracyLabel(Double.NaN))
        assertEquals("accuracy unknown", TeamFreshness.accuracyLabel(-1.0))
    }
}
