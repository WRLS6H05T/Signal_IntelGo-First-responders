package dev.skyward.rf.fr

import kotlin.math.roundToInt

/**
 * How old a team report is, and how exact its position claims to be.
 *
 * A pin that is wrong must not look the same as a pin that is right. Two labels do that work:
 * the age of the last message, which goes stale after one minute, and the GPS accuracy in
 * metres, which is drawn as a circle around the pin. Both are plain numbers so a chief can
 * read them without training.
 */
object TeamFreshness {

    /** A unit that has not reported for this long is marked stale. */
    const val STALE_AFTER_MS = 60_000L

    /** Whole seconds since the last message; 0 for a clock that is ahead. */
    fun ageSeconds(at: Long, now: Long): Long =
        (now - at).coerceAtLeast(0L) / 1000L

    /** True at one minute and after; true for a report with no time at all. */
    fun isStale(at: Long, now: Long): Boolean =
        at <= 0L || now - at >= STALE_AFTER_MS

    fun ageLabel(at: Long, now: Long): String {
        if (at <= 0L) return "time unknown"
        val seconds = ageSeconds(at, now)
        return if (seconds < 60) "${seconds}s ago" else "${seconds / 60}m ${seconds % 60}s ago"
    }

    /** "±12 m", or a plain statement that the sender did not supply one. */
    fun accuracyLabel(metres: Double?): String =
        if (metres == null || !metres.isFinite() || metres < 0) {
            "accuracy unknown"
        } else {
            "±${metres.roundToInt()} m"
        }

}
