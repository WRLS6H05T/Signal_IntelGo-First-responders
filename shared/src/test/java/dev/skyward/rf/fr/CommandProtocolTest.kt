package dev.skyward.rf.fr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandProtocolTest {

    private fun position() = CommandMessage(
        kind = CommandKind.POSITION,
        team = "MEDIC 1",
        unit = "E-12",
        name = "Medic 12",
        lat = 51.5,
        lon = -0.12,
        at = 1_700_000_000_000,
    )

    @Test
    fun plainMessageRoundTrips() {
        val bytes = CommandProtocol.pack(position(), key = null)!!
        val back = CommandProtocol.unpack(bytes, key = null)
        assertNotNull(back)
        assertEquals(CommandKind.POSITION, back!!.kind)
        assertEquals("MEDIC 1", back.team)
        assertEquals(51.5, back.lat!!, 0.0)
    }

    @Test
    fun sealedMessageRoundTripsAndPlainIsRefusedWhenKeyed() {
        val key = MissionCrypto.newKey()
        val sealed = CommandProtocol.pack(position(), key)!!
        assertTrue(MissionCrypto.isSealed(sealed))
        assertEquals("E-12", CommandProtocol.unpack(sealed, key)!!.unit)

        val plain = CommandProtocol.encode(position())
        assertNull(CommandProtocol.unpack(plain, key))
        assertNull(CommandProtocol.unpack(sealed, null))
    }

    @Test
    fun accuracyTravelsWithThePosition() {
        val at = position().copy(accuracyM = 8.5)
        val back = CommandProtocol.unpack(CommandProtocol.pack(at, null)!!, null)
        assertEquals(8.5, back!!.accuracyM!!, 0.0)
    }

    @Test
    fun aNegativeAccuracyIsRefused() {
        assertNull(
            CommandProtocol.decode(
                CommandProtocol.encode(position().copy(accuracyM = -1.0)),
            ),
        )
    }

    @Test
    fun badMessagesAreRefused() {
        assertNull(CommandProtocol.decode("{}".toByteArray()))
        assertNull(
            CommandProtocol.decode(
                CommandProtocol.encode(position().copy(kind = "bogus")),
            ),
        )
        assertNull(
            CommandProtocol.decode(
                CommandProtocol.encode(position().copy(team = "")),
            ),
        )
        assertNull(
            CommandProtocol.decode(
                CommandProtocol.encode(position().copy(lat = 91.0)),
            ),
        )
    }

    @Test
    fun topicsAreOnePerTeam() {
        assertEquals("signalintel/v1/MEDIC_1", CommandProtocol.topic("signalintel/v1", "Medic 1"))
        assertEquals("signalintel/v1/UNASSIGNED", CommandProtocol.topic("", ""))
    }

    @Test
    fun watchFoxAndStatusKindsAreValid() {
        assertTrue(CommandKind.valid(CommandKind.WATCH))
        assertTrue(CommandKind.valid(CommandKind.FOX))
        assertTrue(CommandKind.valid(CommandKind.POSITION))
        assertTrue(CommandKind.valid(CommandKind.STATUS))
        assertTrue(!CommandKind.valid("bogus"))
    }

    @Test
    fun statusTravelsWithThePosition() {
        val back = CommandProtocol.unpack(
            CommandProtocol.pack(position().copy(status = TeamSignal.ON_SCENE), null)!!,
            null,
        )
        assertEquals(TeamSignal.ON_SCENE, back!!.status)
        assertEquals("ON SCENE", TeamSignal.label(back.status))
    }

    @Test
    fun anUnknownStatusIsRefused() {
        assertNull(
            CommandProtocol.decode(
                CommandProtocol.encode(position().copy(status = "panicking")),
            ),
        )
    }

    @Test
    fun aRollCallRequestCarriesNoPosition() {
        val ask = CommandMessage(
            kind = CommandKind.STATUS,
            team = "MEDIC 1",
            status = TeamSignal.ROLL_CALL,
            at = 1_700_000_000_000,
        )
        val back = CommandProtocol.unpack(CommandProtocol.pack(ask, null)!!, null)
        assertEquals(CommandKind.STATUS, back!!.kind)
        assertNull(back.lat)
        assertTrue(back.unit.isBlank())
    }
}
