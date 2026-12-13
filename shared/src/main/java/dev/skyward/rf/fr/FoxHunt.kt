package dev.skyward.rf.fr

import dev.skyward.rf.core.Geo
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The fox-hunt readout: how far away the target is, and which way to walk.
 *
 * A hunt needs a range and a direction, not two sets of coordinates on two phones. Distance
 * and bearing come from [Geo], the same code the map uses, so the hunt and the map cannot
 * disagree. A message on the fox list has already passed [CommandProtocol.decode], which
 * refuses a position outside the world, so only a missing place is checked here.
 */
object FoxHunt {

    private val POINTS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /** "1.4 km · NE 045°" from a hunter to [target]; null when the target sent no place. */
    fun rangeAndBearing(hereLat: Double, hereLon: Double, target: CommandMessage): String? {
        val lat = target.lat ?: return null
        val lon = target.lon ?: return null
        val range = Geo.distanceM(hereLat, hereLon, lat, lon)
        val bearing = Geo.bearingDeg(hereLat, hereLon, lat, lon)
        val distance = if (range < 1_000.0) {
            "${range.roundToInt()} m"
        } else {
            String.format(Locale.US, "%.1f km", range / 1_000.0)
        }
        // The compass point first, because that is what a person steers by.
        val point = POINTS[(bearing / 45.0).roundToInt() % 8]
        return String.format(Locale.US, "%s · %s %03d°", distance, point, bearing.roundToInt() % 360)
    }
}
