package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionQrTest {

    @Test
    fun payloadCarriesKeyAndTeam() {
        val key = MissionCrypto.newKey()
        val text = MissionQrPayload.encode(key, " medic 1 ")
        assertTrue(text.startsWith("SIGINTEL1|MEDIC 1|"))
        val parsed = MissionQrPayload.parse(text)
        assertNotNull(parsed)
        assertEquals("MEDIC 1", parsed!!.team)
        assertEquals(MissionCrypto.encodeKey(key), MissionCrypto.encodeKey(parsed.key))
    }

    @Test
    fun aForeignOrShortCodeIsRefused() {
        assertNull(MissionQrPayload.parse("https://example.test"))
        assertNull(MissionQrPayload.parse("SIGINTEL1|A1|short"))
        assertNull(MissionQrPayload.parse("SIGINTEL1|A1"))
    }

    @Test
    fun teamIsReducedToBadgeCharacters() {
        assertEquals("A-1 BLUE", MissionQrPayload.sanitizeTeam("a-1 blue!"))
        assertEquals("ABCDEFGHIJKL", MissionQrPayload.sanitizeTeam("abcdefghijklmnop"))
    }

    @Test
    fun matrixHasDarkModules() {
        val matrix = MissionQr.matrix("SIGINTEL1|A1|${MissionCrypto.encodeKey(MissionCrypto.newKey())}", 256)
        assertTrue(matrix.size >= 64)
        assertTrue(matrix.any { row -> row.any { it } })
    }

    @Test
    fun modulesAreModuleSizedAndDrawable() {
        val modules = MissionQr.modules("SIGINTEL1|A1|${MissionCrypto.encodeKey(MissionCrypto.newKey())}")
        assertTrue(modules.size in 21..80)
        assertTrue(modules.all { it.size == modules.size })
        assertTrue(modules.any { row -> row.any { it } })
        assertTrue(MissionQr.modules("").isEmpty())
    }
}
