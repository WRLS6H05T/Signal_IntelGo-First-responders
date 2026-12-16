package dev.skyward.rf.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertTonesTest {

    @Test
    fun `every watch family has its own pattern`() {
        val kinds = WatchKind.values().toList()
        val patterns = kinds.map { AlertTones.pattern(it) }
        for ((i, a) in patterns.withIndex()) {
            assertTrue("${kinds[i]} is empty", a.isNotEmpty())
            assertTrue("${kinds[i]} has no sound", a.any { it.hz > 0.0 && it.ms > 0 })
            for (j in i + 1 until patterns.size) {
                assertNotEquals("${kinds[i]} and ${kinds[j]} share a pattern", a, patterns[j])
            }
        }
    }

    @Test
    fun `each pattern makes the samples its timing asks for`() {
        for (kind in WatchKind.values()) {
            val pcm = AlertTones.pcm(kind)
            val expected = AlertTones.pattern(kind).sumOf { it.ms * AlertTones.SAMPLE_RATE / 1000 }
            assertEquals(kind.name, expected, pcm.size)
            assertTrue(kind.name, pcm.any { it.toInt() != 0 })
            assertEquals(kind.name, AlertTones.totalMs(kind), AlertTones.pattern(kind).sumOf { it.ms })
        }
    }
}
