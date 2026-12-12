package dev.skyward.rf.fr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MissionCryptoTest {

    @Test
    fun keyIsThirtyTwoBytesAndRoundTripsThroughText() {
        val key = MissionCrypto.newKey()
        assertTrue(key.size == 32)
        val text = MissionCrypto.encodeKey(key)
        assertArrayEquals(key, MissionCrypto.decodeKey(text))
    }

    @Test
    fun wrongLengthOrGarbageKeyIsRefused() {
        assertNull(MissionCrypto.decodeKey(""))
        assertNull(MissionCrypto.decodeKey("not base64 !!"))
        assertNull(MissionCrypto.decodeKey(MissionCrypto.encodeKey(ByteArray(16))))
    }

    @Test
    fun sealAndOpenRoundTrip() {
        val key = MissionCrypto.newKey()
        val plain = """{"kind":"pos","team":"A1"}""".toByteArray()
        val sealed = MissionCrypto.seal(plain, key)
        assertNotNull(sealed)
        assertTrue(MissionCrypto.isSealed(sealed!!))
        assertArrayEquals(plain, MissionCrypto.open(sealed, key))
    }

    @Test
    fun wrongKeyAndTamperedPacketAreRefused() {
        val key = MissionCrypto.newKey()
        val other = MissionCrypto.newKey()
        val sealed = MissionCrypto.seal("hello".toByteArray(), key)!!
        assertNull(MissionCrypto.open(sealed, other))
        val tampered = sealed.copyOf()
        tampered[tampered.size - 1] = (tampered.last().toInt() xor 0xFF).toByte()
        assertNull(MissionCrypto.open(tampered, key))
    }

    @Test
    fun plainTextIsNotSealed() {
        assertFalse(MissionCrypto.isSealed("{\"kind\":\"pos\"}".toByteArray()))
        assertNull(MissionCrypto.open("plain".toByteArray(), MissionCrypto.newKey()))
    }

    @Test
    fun fingerprintNamesTheKey() {
        val key = ByteArray(32) { it.toByte() }
        assertTrue(MissionCrypto.fingerprint(key).matches(Regex("[0-9A-F]{8}")))
    }
}
