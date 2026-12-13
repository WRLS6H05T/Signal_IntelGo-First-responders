package dev.skyward.rf.fr

/**
 * Position reports held while the command router is down.
 *
 * A tunnel, a dead spot or a broker restart used to leave a hole in the desk's trail: the ten
 * second loop tried once, failed, and threw the fix away. The fix is cheap to keep and a trail
 * with the hole in it is worse than no trail, because the desk reads a straight line across
 * ground the unit never crossed.
 *
 * Two limits keep the hold honest. The oldest report is dropped once it is [maxAgeMs] old,
 * because a fix from twenty minutes ago drawn now would put the unit where it is not; and the
 * queue is capped at [limit] rows, so a phone in a basement for a shift cannot grow it for ever.
 * Nothing is written to disk: a hold is for a lost link, not for a restart.
 */
class PositionOutbox(
    private val limit: Int = 60,
    private val maxAgeMs: Long = 10 * 60_000L,
) {

    private val rows = ArrayDeque<CommandMessage>()

    /** Holds one report. The newest of a full queue pushes the oldest out. */
    @Synchronized
    fun add(message: CommandMessage, now: Long = System.currentTimeMillis()) {
        dropStale(now)
        rows.addLast(message)
        while (rows.size > limit) rows.removeFirst()
    }

    /**
     * Sends the held reports, oldest first, and stops at the first one the link refuses.
     *
     * A report leaves the queue only after it was accepted, so a link that dies halfway
     * through a flush loses nothing and a second flush carries on from the same row.
     */
    @Synchronized
    fun flush(now: Long = System.currentTimeMillis(), send: (CommandMessage) -> Boolean): Boolean {
        dropStale(now)
        while (rows.isNotEmpty()) {
            if (!send(rows.first())) return false
            rows.removeFirst()
        }
        return true
    }

    @Synchronized
    fun size(now: Long = System.currentTimeMillis()): Int {
        dropStale(now)
        return rows.size
    }

    @Synchronized
    fun clear() = rows.clear()

    private fun dropStale(now: Long) {
        while (rows.isNotEmpty() && now - rows.first().at > maxAgeMs) rows.removeFirst()
    }
}
