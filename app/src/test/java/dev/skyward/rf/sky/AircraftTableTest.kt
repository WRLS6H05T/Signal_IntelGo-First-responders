package dev.skyward.rf.sky

import dev.skyward.rf.core.AircraftView
import org.junit.Assert.assertEquals
import org.junit.Test

class AircraftTableTest {

    private fun plane(hex: String, km: Double) = AircraftView(
        hex = hex,
        callSign = hex.uppercase(),
        reg = "",
        type = "",
        lat = 34.0,
        lon = -86.0,
        altFt = 1_000,
        groundSpeedKt = 100.0,
        trackDeg = 0.0,
        verticalRateFpm = 0,
        squawk = "",
        category = "",
        distanceKm = km,
        score = 50,
    )

    @Test
    fun `only contacts from the latest answer are kept`() {
        // The feed no longer lists abc123: it left the ring, so it must leave the map rather
        // than stay at its last position as if it were still there.
        val second = currentAircraft(listOf(plane("def456", 11.0)))
        assertEquals(listOf("def456"), second.map { it.hex })
    }

    @Test
    fun `contacts outside the ring are dropped and the list is sorted nearest first`() {
        val rows = currentAircraft(
            listOf(
                plane("far", AircraftSource.RANGE_KM + 1.0),
                plane("b", 20.0),
                plane("a", 5.0),
            ),
        )
        assertEquals(listOf("a", "b"), rows.map { it.hex })
    }

    @Test
    fun `a repeated hex is kept once and the cap holds`() {
        val rows = currentAircraft(
            listOf(plane("a", 5.0), plane("a", 4.0), plane("b", 6.0), plane("c", 7.0)),
            cap = 2,
        )
        assertEquals(listOf("a", "b"), rows.map { it.hex })
    }
}
