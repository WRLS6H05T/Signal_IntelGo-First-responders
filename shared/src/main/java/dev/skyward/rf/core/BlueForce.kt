package dev.skyward.rf.core

/** Which side of the picture a watch hit belongs to. */
enum class Allegiance(val label: String) {
    BLUE_FORCE("BLUE FORCE"),
    TARGET("TARGET"),
}

/**
 * Splits the watch list for a responder.
 *
 * Agency equipment - body cameras, TASERs, patrol-car routers and the access points radios
 * raise - is friendly kit and is grouped as BLUE FORCE. Surveillance that follows people and
 * vehicles - Flock plate readers and Bluetooth trackers - is grouped as TARGET. The radios
 * cannot tell a friend from a stranger; this split is a label for the operator, and a hit is
 * still a lead, not proof.
 */
object BlueForce {

    fun of(kind: WatchKind): Allegiance = when (kind) {
        WatchKind.AXON, WatchKind.TASER, WatchKind.POLICE_ROUTER, WatchKind.POLICE_RADIO ->
            Allegiance.BLUE_FORCE
        WatchKind.FLOCK, WatchKind.TRACKER -> Allegiance.TARGET
    }

    fun count(watches: List<WatchView>, side: Allegiance): Int =
        watches.count { of(it.kind) == side }
}
