package dev.skyward.rf.core

import kotlin.math.PI
import kotlin.math.sin

/**
 * One step of a watch alert tone: a sine at [hz] for [ms], or silence when [hz] is 0.
 *
 * The patterns are pure data so the phone and the desk play the same sound for the same family,
 * and so the matching can be tested on a machine with no speaker.
 */
data class AlertNote(val hz: Double, val ms: Int)

/**
 * The tone each watch family sounds.
 *
 * Every family has its own short pattern, so the operator knows what was heard without looking
 * at the screen: Flock three high pips, Axon a falling two-tone, TASER a low buzz, a patrol-car
 * router three middle pulses, a police radio a rising chirp, and a tracker three rising pings.
 * The phone and the desk synthesise the samples themselves; no audio file is stored or played.
 */
object AlertTones {

    const val SAMPLE_RATE = 22_050

    /** A short fade at each end of every note, in milliseconds, so a note does not click. */
    private const val EDGE_MS = 5.0

    private fun notes(vararg steps: Pair<Double, Int>): List<AlertNote> =
        steps.map { AlertNote(it.first, it.second) }

    fun pattern(kind: WatchKind): List<AlertNote> = when (kind) {
        WatchKind.FLOCK -> notes(
            1760.0 to 80, 0.0 to 45,
            1760.0 to 80, 0.0 to 45,
            1760.0 to 80,
        )
        WatchKind.AXON -> notes(
            1320.0 to 130, 0.0 to 35,
            880.0 to 170,
        )
        WatchKind.TASER -> notes(
            210.0 to 55, 0.0 to 30,
            210.0 to 55, 0.0 to 30,
            210.0 to 55, 0.0 to 30,
            210.0 to 55, 0.0 to 30,
            210.0 to 55,
        )
        WatchKind.POLICE_ROUTER -> notes(
            660.0 to 90, 0.0 to 55,
            660.0 to 90, 0.0 to 55,
            660.0 to 90,
        )
        WatchKind.POLICE_RADIO -> notes(
            950.0 to 100, 0.0 to 30,
            1400.0 to 130,
        )
        WatchKind.TRACKER -> notes(
            880.0 to 85, 0.0 to 30,
            1100.0 to 85, 0.0 to 30,
            1320.0 to 120,
        )
    }

    fun totalMs(kind: WatchKind): Int = pattern(kind).sumOf { it.ms }

    /** Signed 16-bit mono PCM for the family's pattern, ready for a speaker. */
    fun pcm(kind: WatchKind, rate: Int = SAMPLE_RATE, gain: Double = 0.78): ShortArray {
        val steps = pattern(kind)
        val out = ShortArray(steps.sumOf { it.ms * rate / 1000 })
        var at = 0
        for (note in steps) {
            val count = note.ms * rate / 1000
            if (note.hz > 0.0 && count > 0) {
                val fade = (rate * EDGE_MS / 1000.0).toInt().coerceAtLeast(1)
                for (i in 0 until count) {
                    val edge = minOf(1.0, i.toDouble() / fade, (count - i).toDouble() / fade)
                    val v = sin(2.0 * PI * note.hz * i / rate) * gain * edge
                    out[at + i] = (v * Short.MAX_VALUE)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }
            at += count
        }
        return out
    }
}
