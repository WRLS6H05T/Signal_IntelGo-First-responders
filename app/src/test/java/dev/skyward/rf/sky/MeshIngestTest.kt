package dev.skyward.rf.sky

import dev.skyward.rf.core.Settings
import dev.skyward.rf.meshcore.MeshCore
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mesh JSON, as the bridges actually publish it.
 *
 * Some gateways and observer bridges quote every number in the packet. kotlinx's `doubleOrNull`
 * answers null for a JSON *string*, so those packets created a node and then never gave it a
 * position: listed in the table, counted in INTEL, and absent from the map.
 */
class MeshIngestTest {

    private fun source() = MeshSource { Settings() }

    @Test
    fun `a fixed-point position quoted as a string still places the node`() {
        val s = source()
        s.ingestJson(
            """{"sender":"!abc123","type":"position","payload":{"latitude_i":"515000000","longitude_i":"-1000000"}}""",
        )

        val n = s.nodesFlow.value.getValue("!abc123")
        assertEquals(51.5, n.lat ?: 0.0, 1e-7)
        assertEquals(-0.1, n.lon ?: 0.0, 1e-7)
    }

    @Test
    fun `a float position quoted as a string still places the node`() {
        val s = source()
        s.ingestJson(
            """{"sender":"!def456","type":"position","payload":{"latitude":"51.5074","longitude":"-0.1278"}}""",
        )

        val n = s.nodesFlow.value.getValue("!def456")
        assertEquals(51.5074, n.lat ?: 0.0, 1e-7)
    }

    @Test
    fun `a plain number position is unaffected`() {
        val s = source()
        s.ingestJson(
            """{"sender":"!123","type":"position","payload":{"latitude_i":515000000,"longitude_i":-1000000}}""",
        )

        val n = s.nodesFlow.value.getValue("!123")
        assertEquals(51.5, n.lat ?: 0.0, 1e-7)
    }

    @Test
    fun `a node with no position is still no position`() {
        val s = source()
        s.ingestJson("""{"sender":"!nope","type":"nodeinfo","payload":{"longname":"Roof node"}}""")

        val n = s.nodesFlow.value.getValue("!nope")
        assertNull(n.lat)
        assertEquals("Roof node", n.name)
    }

    @Test
    fun `a zero fixed-point pair falls back to the float position`() {
        val s = source()
        s.ingestJson(
            """{"sender":"!zero","type":"position","payload":{"latitude_i":0,"longitude_i":0,"latitude":34.5,"longitude":-86.5}}""",
        )

        val n = s.nodesFlow.value.getValue("!zero")
        assertEquals(34.5, n.lat ?: 0.0, 1e-7)
        assertEquals(-86.5, n.lon ?: 0.0, 1e-7)
    }

    @Test
    fun `a flat nodeinfo with long_name still names the node`() {
        val s = source()
        s.ingestJson("""{"sender":"!flat","type":"nodeinfo","long_name":"Flat Node"}""")

        assertEquals("Flat Node", s.nodesFlow.value.getValue("!flat").name)
    }

    @Test
    fun `a real map-report sample from the public broker places and names its node`() {
        // Captured from msh/US/2/map/ on the public broker: ServiceEnvelope -> MeshPacket ->
        // decoded Data (MAP_REPORT_APP) -> MapReport for KE4PMP_JR.
        val hex = "0a470d2081d8da15ffffffff223b084912370a094b4534504d505f4a5212044a525231" +
            "20042a0e322e372e32362e3534653064386430014d00002a135500005acf5835600e6801" +
            "700112084848616d666573741a09216461643838313230"
        val s = source()
        s.ingestBinary(hexBytes(hex))

        val n = s.nodesFlow.value.getValue("!dad88120")
        assertEquals("KE4PMP_JR", n.name)
        assertEquals(32.1519616, n.lat ?: 0.0, 1e-7)
        assertEquals(-81.6185344, n.lon ?: 0.0, 1e-7)
        assertEquals(53, n.altitudeM)
    }

    @Test
    fun `a binary position packet places the node at its fixed-point coordinates`() {
        val s = source()
        val pos = message { w ->
            fixed32Field(w, 1, 341234567)
            fixed32Field(w, 2, -861234567)
            varintField(w, 3, 210)
        }
        s.ingestBinary(envelope(0x12345678, 3, pos, snr = 7.5f))

        val n = s.nodesFlow.value.getValue("!12345678")
        assertEquals(34.1234567, n.lat ?: 0.0, 1e-7)
        assertEquals(-86.1234567, n.lon ?: 0.0, 1e-7)
        assertEquals(210, n.altitudeM)
        assertEquals(7.5, n.snr, 1e-4)
    }

    @Test
    fun `a binary nodeinfo then position keeps the node's name`() {
        val s = source()
        val user = message { w ->
            stringField(w, 1, "!a1b2c3d4")
            stringField(w, 2, "Boaz Relay")
            stringField(w, 3, "BOZ")
        }
        val pos = message { w ->
            fixed32Field(w, 1, 341234567)
            fixed32Field(w, 2, -861234567)
        }
        s.ingestBinary(envelope(0xa1b2c3d4.toInt(), 4, user))
        s.ingestBinary(envelope(0xa1b2c3d4.toInt(), 3, pos))

        val n = s.nodesFlow.value.getValue("!a1b2c3d4")
        assertEquals("Boaz Relay", n.name)
        assertEquals(34.1234567, n.lat ?: 0.0, 1e-7)
    }

    @Test
    fun `a coarser map report does not overwrite a more precise live position`() {
        val s = source()
        val precise = message { w ->
            fixed32Field(w, 1, 341234567)
            fixed32Field(w, 2, -861234567)
            varintField(w, 23, 32)
        }
        s.ingestBinary(envelope(0x0a0b0c0d, 3, precise))

        val report = message { w ->
            stringField(w, 1, "Ridge Node")
            fixed32Field(w, 9, 340000000)
            fixed32Field(w, 10, -860000000)
            varintField(w, 12, 14)
        }
        s.ingestBinary(envelope(0x0a0b0c0d, 73, report))

        val kept = s.nodesFlow.value.getValue("!0a0b0c0d")
        assertEquals(34.1234567, kept.lat ?: 0.0, 1e-7)
        assertEquals(-86.1234567, kept.lon ?: 0.0, 1e-7)
        assertEquals("Ridge Node", kept.name)

        // A finer position still moves the node.
        val finer = message { w ->
            fixed32Field(w, 1, 345000000)
            fixed32Field(w, 2, -865000000)
            varintField(w, 23, 32)
        }
        s.ingestBinary(envelope(0x0a0b0c0d, 3, finer))
        val moved = s.nodesFlow.value.getValue("!0a0b0c0d")
        assertEquals(34.5, moved.lat ?: 0.0, 1e-7)
        assertEquals(-86.5, moved.lon ?: 0.0, 1e-7)
    }

    @Test
    fun `an encrypted binary packet changes nothing`() {
        val s = source()
        val pkt = message { w ->
            fixed32Field(w, 1, 0x11223344)
            byteField(w, 5, byteArrayOf(1, 2, 3, 4))
        }
        val env = message { w -> byteField(w, 1, pkt) }
        s.ingestBinary(env)
        assertTrue(s.nodesFlow.value.isEmpty())
    }

    @Test
    fun `binary noise and JSON bytes are routed without throwing`() {
        val s = source()
        s.ingestMqttPayload(byteArrayOf(0x0a, 0x7f, 0x01))
        s.ingestMqttPayload(
            """{"sender":"!json","type":"position","payload":{"latitude_i":341234567,"longitude_i":-861234567}}""".toByteArray(),
        )
        val n = s.nodesFlow.value.getValue("!json")
        assertEquals(34.1234567, n.lat ?: 0.0, 1e-7)
    }

    @Test
    fun `binary feeds follow the configured json topic root`() {
        assertEquals(
            listOf("msh/US/2/map/#", "msh/US/2/e/#"),
            meshBinaryTopics("msh/US/2/json/#"),
        )
        assertEquals(
            listOf("msh/EU_868/2/map/#", "msh/EU_868/2/e/#"),
            meshBinaryTopics("msh/EU_868/2/json/Channel/USER"),
        )
        assertTrue(meshBinaryTopics("skyward/esp32/#").isEmpty())
    }

    @Test
    fun `a public CoreScope node list places repeaters and rooms from their own positions`() {
        val s = source()
        val body = """
            {"nodes":[
              {"public_key":"aa11bb22cc33dd44ee55ff660011223344556677889900aabbccddeeff001122","name":"Ridge Rpt","role":"repeater","lat":34.123456,"lon":-86.654321,"last_heard":"2026-12-17T02:54:19Z"},
              {"public_key":"bb11bb22cc33dd44ee55ff660011223344556677889900aabbccddeeff001122","name":"Room One","role":"room","lat":34.5,"lon":-86.5,"last_seen":"2026-12-17T02:54:19Z"},
              {"public_key":"cc11bb22cc33dd44ee55ff660011223344556677889900aabbccddeeff001122","name":"Handheld","role":"companion","lat":34.9,"lon":-86.9},
              {"public_key":"dd11bb22cc33dd44ee55ff660011223344556677889900aabbccddeeff001122","name":"No Pos","role":"repeater"},
              {"public_key":"ee11bb22cc33dd44ee55ff660011223344556677889900aabbccddeeff001122","name":"Bad","role":"repeater","lat":0,"lon":0}
            ]}
        """.trimIndent()

        val kept = s.ingestCoreNodesJson(body, observerLat = 32.0, observerLon = -81.0)

        assertEquals(2, kept)
        val rpt = s.nodesFlow.value.getValue("core:AA11BB22CC33DD44")
        assertEquals("Ridge Rpt", rpt.name)
        assertEquals(MeshCore.Role.REPEATER, rpt.role)
        assertEquals("meshcore", rpt.source)
        assertEquals(34.123456, rpt.lat ?: 0.0, 1e-7)
        assertEquals(-86.654321, rpt.lon ?: 0.0, 1e-7)
        assertEquals(
            java.time.Instant.parse("2026-12-17T02:54:19Z").toEpochMilli(),
            rpt.lastSeen,
        )
        assertEquals(MeshCore.Role.ROOM, s.nodesFlow.value.getValue("core:BB11BB22CC33DD44").role)
        assertTrue(s.nodesFlow.value.keys.none { it.contains("CC11") })
        assertTrue(s.nodesFlow.value.keys.none { it.contains("DD11") })
        assertTrue(s.nodesFlow.value.keys.none { it.contains("EE11") })
    }

    @Test
    fun `public node cap keeps the nearest nodes to the observer`() {
        val s = source()
        val body = """
            {"nodes":[
              {"public_key":"aa11bb22cc33dd44000000000000000000000000000000000000000000000001","name":"Far","role":"repeater","lat":40.0,"lon":-80.0},
              {"public_key":"aa11bb22cc33dd44000000000000000000000000000000000000000000000002","name":"Near","role":"repeater","lat":32.01,"lon":-81.01}
            ]}
        """.trimIndent()

        assertEquals(1, s.ingestCoreNodesJson(body, observerLat = 32.0, observerLon = -81.0, max = 1))

        assertEquals("Near", s.nodesFlow.value.getValue("core:AA11BB22CC33DD44").name)
    }

    @Test
    fun `a quoted SNR is read as a number`() {
        val s = source()
        s.ingestJson(
            """{"sender":"!snr","type":"position","snr":"7.5",""" +
                """"payload":{"latitude_i":"515000000","longitude_i":"-1000000"}}""",
        )

        val n = s.nodesFlow.value.getValue("!snr")
        assertTrue(n.snr > 7.0)
    }

    private fun hexBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun message(block: (ByteArrayOutputStream) -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        block(out)
        return out.toByteArray()
    }

    private fun envelope(from: Int, port: Int, payload: ByteArray, snr: Float? = null): ByteArray {
        val data = message { w ->
            varintField(w, 1, port.toLong())
            if (payload.isNotEmpty()) byteField(w, 2, payload)
        }
        val pkt = message { w ->
            fixed32Field(w, 1, from)
            byteField(w, 4, data)
            if (snr != null) fixed32Field(w, 8, snr.toRawBits())
        }
        return message { w -> byteField(w, 1, pkt) }
    }

    private fun varint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v and 0x7FL) or 0x80L).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun tag(out: ByteArrayOutputStream, field: Int, wire: Int) =
        varint(out, ((field shl 3) or wire).toLong())

    private fun varintField(out: ByteArrayOutputStream, field: Int, value: Long) {
        tag(out, field, 0)
        varint(out, value)
    }

    private fun fixed32Field(out: ByteArrayOutputStream, field: Int, bits: Int) {
        tag(out, field, 5)
        out.write(bits and 0xFF)
        out.write((bits ushr 8) and 0xFF)
        out.write((bits ushr 16) and 0xFF)
        out.write((bits ushr 24) and 0xFF)
    }

    private fun byteField(out: ByteArrayOutputStream, field: Int, data: ByteArray) {
        tag(out, field, 2)
        varint(out, data.size.toLong())
        out.write(data)
    }

    private fun stringField(out: ByteArrayOutputStream, field: Int, text: String) =
        byteField(out, field, text.toByteArray(Charsets.UTF_8))
}
