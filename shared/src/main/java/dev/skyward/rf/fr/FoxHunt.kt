package dev.skyward.rf.fr

import dev.skyward.rf.core.Geo
import java.util.Locale
import kotlin.math.roundToInt

/** Where a target lies from where the hunter stands: metres away, and which way to walk. */
data class FoxBearing(val distanceM: Double, val bearingDeg: Double)

/**
 * The fox-hunt readout.
 *
 * A hunt needs two numbers and one direction, so the card can say how far away the target is
 * and which way to walk without the operator reading coordinates off two phones. Distance and
 * bearing come from [Geo], the same code the map uses, so the hunt and the map cannot disagree.
 */
object FoxHunt {

    private val POINTS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /**
     * The range and bearing to [target] from a hunter at [hereLat], [hereLon].
     *
     * Null when the target has no usable coordinates: a fox with no place is not a bearing.
     */
    fun bearing(hereLat: Double, hereLon: Double, target: CommandMessage): FoxBearing? {
        val lat = target.lat ?: return null
        val lon = target.lon ?: return null
        if (!lat.isFinite() || !lon.isFinite()) return null
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) return null
        return FoxBearing(
            distanceM = Geo.distanceM(hereLat, hereLon, lat, lon),
            bearingDeg = Geo.bearingDeg(hereLat, hereLon, lat, lon),
        )
    }

    /** "850 m" nearby, "1.4 km" further out: the unit a searcher says out loud. */
    fun rangeLabel(distanceM: Double): String = when {
        !distanceM.isFinite() -> "range unknown"
        distanceM < 1000.0 -> "${distanceM.roundToInt()} m"
        else -> String.format(Locale.US, "%.1f km", distanceM / 1000.0)
    }

    /** "NE 045°": the compass point first, because that is what a person steers by. */
    fun compassLabel(bearingDeg: Double): String {
        if (!bearingDeg.isFinite()) return "bearing unknown"
        val b = ((bearingDeg % 360.0) + 360.0) % 360.0
        val point = POINTS[(b / 45.0).roundToInt() % 8]
        return String.format(Locale.US, "%s %03d°", point, b.roundToInt() % 360)
    }
}
