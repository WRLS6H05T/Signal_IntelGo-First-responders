package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FoxHuntTest {

    private fun fox(lat: Double?, lon: Double?) = CommandMessage(
        kind = CommandKind.FOX,
        team = "MEDIC 1",
        unit = "lead",
        lat = lat,
        lon = lon,
    )

    @Test
    fun aTargetNearbyReadsInMetres() {
        assertEquals("111 m · N 000°", FoxHunt.rangeAndBearing(0.0, 0.0, fox(0.001, 0.0)))
    }

    @Test
    fun aTargetToTheEastReadsEast() {
        assertEquals("1.1 km · E 090°", FoxHunt.rangeAndBearing(0.0, 0.0, fox(0.0, 0.01)))
    }

    @Test
    fun aTargetOverAHundredKilometresAwayReadsInKilometres() {
        assertEquals("111.2 km · N 000°", FoxHunt.rangeAndBearing(0.0, 0.0, fox(1.0, 0.0)))
    }

    @Test
    fun aTargetWithoutAPlaceHasNoLabel() {
        assertNull(FoxHunt.rangeAndBearing(0.0, 0.0, fox(null, null)))
        assertNull(FoxHunt.rangeAndBearing(0.0, 0.0, fox(70.0, null)))
    }
}
