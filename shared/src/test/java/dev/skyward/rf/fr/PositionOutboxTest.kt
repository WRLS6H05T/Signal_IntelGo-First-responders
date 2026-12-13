package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hold that fills the gap a tunnel leaves in the team trail.
 */
class PositionOutboxTest {

    private fun fix(at: Long, unit: String = "E-12") = CommandMessage(
        kind = CommandKind.POSITION,
        team = "MEDIC 1",
        unit = unit,
        lat = 51.5,
        lon = -0.12,
        at = at,
    )

    @Test
    fun `held reports go out oldest first when the link returns`() {
        val box = PositionOutbox()
        val now = 1_700_000_000_000L
        box.add(fix(now), now)
        // Still down: nothing leaves the hold and the fix stays.
        assertFalse(box.flush(now) { false })
        assertEquals(1, box.size(now))
        box.add(fix(now + 10_000), now + 10_000)
        assertEquals(2, box.size(now + 10_000))

        val sent = mutableListOf<Long>()
        val back = now + 20_000
        assertTrue(box.flush(back) { sent.add(it.at); true })
        assertEquals(listOf(now, now + 10_000), sent)
        assertEquals(0, box.size(back))
    }

    @Test
    fun `a link that dies halfway keeps the rest`() {
        val box = PositionOutbox()
        val t = 1_700_000_000_000L
        repeat(3) { i -> box.add(fix(t + i * 10_000), t + i * 10_000) }
        // The link takes one report and refuses the next, as a radio that dies mid-burst does.
        val taken = mutableListOf<Long>()
        assertFalse(
            box.flush(t + 30_000) { m ->
                if (taken.isNotEmpty()) return@flush false
                taken.add(m.at)
                true
            },
        )
        assertEquals(listOf(t), taken)
        assertEquals(2, box.size(t + 30_000))

        val rest = mutableListOf<Long>()
        assertTrue(box.flush(t + 40_000) { rest.add(it.at); true })
        assertEquals(listOf(t + 10_000, t + 20_000), rest)
    }

    @Test
    fun `a fix too old to be true is dropped instead of drawn`() {
        val box = PositionOutbox(maxAgeMs = 60_000)
        val t = 1_700_000_000_000L
        box.add(fix(t), t)
        box.add(fix(t + 5 * 60_000), t + 5 * 60_000)
        assertEquals(1, box.size(t + 5 * 60_000))
        val sent = mutableListOf<Long>()
        box.flush(t + 5 * 60_000) { sent.add(it.at); true }
        assertEquals(listOf(t + 5 * 60_000), sent)
    }

    @Test
    fun `a long outage keeps the newest reports and a bounded queue`() {
        val box = PositionOutbox(limit = 4)
        val t = 1_700_000_000_000L
        repeat(10) { i -> box.add(fix(t + i), t + i) }
        assertEquals(4, box.size(t + 9))
        val sent = mutableListOf<Long>()
        box.flush(t + 9) { sent.add(it.at); true }
        assertEquals(listOf(t + 6, t + 7, t + 8, t + 9), sent)
    }
}
