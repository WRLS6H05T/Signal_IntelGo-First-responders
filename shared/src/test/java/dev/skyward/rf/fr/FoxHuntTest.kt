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
    fun aTargetDueNorthReadsNorth() {
        val aim = FoxHunt.bearing(0.0, 0.0, fox(1.0, 0.0))!!
        assertEquals("N 000°", FoxHunt.compassLabel(aim.bearingDeg))
        assertEquals("111.2 km", FoxHunt.rangeLabel(aim.distanceM))
    }

    @Test
    fun aTargetDueEastReadsEast() {
        val aim = FoxHunt.bearing(0.0, 0.0, fox(0.0, 1.0))!!
        assertEquals("E 090°", FoxHunt.compassLabel(aim.bearingDeg))
    }

    @Test
    fun aTargetDueSouthReadsSouth() {
        val aim = FoxHunt.bearing(0.0, 0.0, fox(-1.0, 0.0))!!
        assertEquals("S 180°", FoxHunt.compassLabel(aim.bearingDeg))
    }

    @Test
    fun aBearingNearNorthWrapsToNorth() {
        assertEquals("N 350°", FoxHunt.compassLabel(350.0))
        assertEquals("NW 315°", FoxHunt.compassLabel(315.0))
    }

    @Test
    fun theRangeKeepsTheUnitAPersonSays() {
        assertEquals("850 m", FoxHunt.rangeLabel(850.0))
        assertEquals("1.4 km", FoxHunt.rangeLabel(1_400.0))
    }

    @Test
    fun aTargetWithoutAPlaceHasNoBearing() {
        assertNull(FoxHunt.bearing(0.0, 0.0, fox(null, null)))
        assertNull(FoxHunt.bearing(0.0, 0.0, fox(70.0, null)))
        assertNull(FoxHunt.bearing(0.0, 0.0, fox(120.0, 10.0)))
    }
}
