package dev.skyward.rf.sky

/**
 * The small part of the Meshtastic protobuf wire format the mesh layer reads.
 *
 * Gateways publish a `ServiceEnvelope` on `msh/<region>/2/e/<channel>/<gateway>` (binary
 * `MeshPacket`), and a node that opted in to map reporting publishes a `ServiceEnvelope`
 * carrying a `MapReport` on `msh/<region>/2/map/`. Firmware 2.8 removed the plaintext JSON
 * feed, so these are what a map has to decode to see current nodes. The decoder reads only
 * position, nodeinfo and map-report payloads; encrypted packets have no decoded payload and
 * are ignored.
 *
 * Written by hand rather than generated so the shared module keeps no protobuf runtime.
 */
object MeshtasticWire {

    const val PORT_POSITION = 3
    const val PORT_NODEINFO = 4
    const val PORT_MAP_REPORT = 73

    data class Packet(
        val from: Long,
        val portnum: Int,
        val payload: ByteArray,
        val snr: Double? = null,
    )

    data class Position(
        val lat: Double?,
        val lon: Double?,
        val altitudeM: Int?,
        val precisionBits: Int?,
    )

    data class User(
        val id: String?,
        val longName: String?,
        val shortName: String?,
        val role: Int?,
    )

    data class MapReport(
        val longName: String?,
        val shortName: String?,
        val role: Int?,
        val lat: Double?,
        val lon: Double?,
        val altitudeM: Int?,
        val precisionBits: Int?,
    )

    /** Decodes one MQTT payload: ServiceEnvelope { packet: MeshPacket { decoded: Data } }. */
    fun decodeEnvelope(bytes: ByteArray): Packet? {
        if (bytes.isEmpty()) return null
        val c = Cursor(bytes)
        var from: Long? = null
        var port = -1
        var payload: ByteArray? = null
        var snr: Double? = null
        while (c.more()) {
            val tag = c.varint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            if (field == 1 && wire == 2) {
                val pkt = c.bytes() ?: return null
                val p = decodeMeshPacket(pkt) ?: return null
                from = p.from
                port = p.portnum
                payload = p.payload
                snr = p.snr
            } else if (!c.skip(wire)) {
                return null
            }
        }
        if (from == null || port < 0 || payload == null) return null
        return Packet(from, port, payload, snr)
    }

    private fun decodeMeshPacket(bytes: ByteArray): Packet? {
        val c = Cursor(bytes)
        var from: Long? = null
        var snr: Double? = null
        var data: ByteArray? = null
        while (c.more()) {
            val tag = c.varint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 1 && wire == 5 -> {
                    val v = c.fixed32() ?: return null
                    from = v.toLong() and 0xFFFFFFFFL
                }
                field == 4 && wire == 2 -> data = c.bytes() ?: return null
                // The encrypted variant: a payload this decoder cannot read, and does not need.
                field == 5 && wire == 2 -> if (c.bytes() == null) return null
                field == 8 && wire == 5 -> {
                    val bits = c.fixed32() ?: return null
                    val f = Float.fromBits(bits).toDouble()
                    if (f.isFinite()) snr = f
                }
                else -> if (!c.skip(wire)) return null
            }
        }
        if (from == null || data == null) return null
        val decoded = decodeData(data) ?: return null
        return Packet(from, decoded.first, decoded.second, snr)
    }

    private fun decodeData(bytes: ByteArray): Pair<Int, ByteArray>? {
        val c = Cursor(bytes)
        var port = -1
        var payload: ByteArray? = null
        while (c.more()) {
            val tag = c.varint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 1 && wire == 0 -> port = (c.varint() ?: return null).toInt()
                field == 2 && wire == 2 -> payload = c.bytes() ?: return null
                else -> if (!c.skip(wire)) return null
            }
        }
        if (port < 0) return null
        return port to (payload ?: ByteArray(0))
    }

    fun decodePosition(bytes: ByteArray): Position? {
        val c = Cursor(bytes)
        var latI: Int? = null
        var lonI: Int? = null
        var alt: Int? = null
        var precision: Int? = null
        while (c.more()) {
            val tag = c.varint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 1 && wire == 5 -> latI = c.fixed32() ?: return null
                field == 2 && wire == 5 -> lonI = c.fixed32() ?: return null
                field == 3 && wire == 0 -> alt = (c.varint() ?: return null).toInt()
                field == 23 && wire == 0 -> precision = (c.varint() ?: return null).toInt()
                else -> if (!c.skip(wire)) return null
            }
        }
        val lat = latI?.let { it / 1e7 }
        val lon = lonI?.let { it / 1e7 }
        val valid = validPair(lat, lon)
        return Position(
            lat = if (valid) lat else null,
            lon = if (valid) lon else null,
            altitudeM = alt,
            precisionBits = precision,
        )
    }

    fun decodeUser(bytes: ByteArray): User? {
        val c = Cursor(bytes)
        var id: String? = null
        var longName: String? = null
        var shortName: String? = null
        var role: Int? = null
        while (c.more()) {
            val tag = c.varint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 1 && wire == 2 -> id = text(c.bytes() ?: return null)
                field == 2 && wire == 2 -> longName = text(c.bytes() ?: return null)
                field == 3 && wire == 2 -> shortName = text(c.bytes() ?: return null)
                field == 7 && wire == 0 -> role = (c.varint() ?: return null).toInt()
                else -> if (!c.skip(wire)) return null
            }
        }
        return User(id, longName, shortName, role)
    }

    fun decodeMapReport(bytes: ByteArray): MapReport? {
        val c = Cursor(bytes)
        var longName: String? = null
        var shortName: String? = null
        var role: Int? = null
        var latI: Int? = null
        var lonI: Int? = null
        var alt: Int? = null
        var precision: Int? = null
        while (c.more()) {
            val tag = c.varint() ?: return null
            val field = (tag ushr 3).toInt()
            val wire = (tag and 7L).toInt()
            when {
                field == 1 && wire == 2 -> longName = text(c.bytes() ?: return null)
                field == 2 && wire == 2 -> shortName = text(c.bytes() ?: return null)
                field == 3 && wire == 0 -> role = (c.varint() ?: return null).toInt()
                field == 9 && wire == 5 -> latI = c.fixed32() ?: return null
                field == 10 && wire == 5 -> lonI = c.fixed32() ?: return null
                field == 11 && wire == 0 -> alt = (c.varint() ?: return null).toInt()
                field == 12 && wire == 0 -> precision = (c.varint() ?: return null).toInt()
                else -> if (!c.skip(wire)) return null
            }
        }
        val lat = latI?.let { it / 1e7 }
        val lon = lonI?.let { it / 1e7 }
        val valid = validPair(lat, lon)
        return MapReport(
            longName = longName,
            shortName = shortName,
            role = role,
            lat = if (valid) lat else null,
            lon = if (valid) lon else null,
            altitudeM = alt,
            precisionBits = precision,
        )
    }

    private fun validPair(lat: Double?, lon: Double?): Boolean =
        lat != null && lon != null &&
            lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0 &&
            // A zero pair is "no position shared", not a node in the Gulf of Guinea.
            !(lat == 0.0 && lon == 0.0)

    private fun text(bytes: ByteArray): String =
        String(bytes, Charsets.UTF_8).trimEnd('\u0000').trim()

    private class Cursor(private val b: ByteArray) {
        private var i = 0

        fun more(): Boolean = i < b.size

        fun varint(): Long? {
            var result = 0L
            var shift = 0
            while (shift < 64) {
                if (i >= b.size) return null
                val x = b[i++].toInt() and 0xFF
                result = result or ((x and 0x7F).toLong() shl shift)
                if (x and 0x80 == 0) return result
                shift += 7
            }
            return null
        }

        fun fixed32(): Int? {
            if (b.size - i < 4) return null
            val v = (b[i].toInt() and 0xFF) or
                ((b[i + 1].toInt() and 0xFF) shl 8) or
                ((b[i + 2].toInt() and 0xFF) shl 16) or
                ((b[i + 3].toInt() and 0xFF) shl 24)
            i += 4
            return v
        }

        fun bytes(): ByteArray? {
            val n = varint() ?: return null
            if (n < 0 || n > (b.size - i).toLong()) return null
            val len = n.toInt()
            val out = b.copyOfRange(i, i + len)
            i += len
            return out
        }

        fun skip(wire: Int): Boolean {
            return when (wire) {
                0 -> varint() != null
                1 -> {
                    if (b.size - i < 8) return false
                    i += 8
                    true
                }
                2 -> {
                    val n = varint() ?: return false
                    if (n < 0 || n > (b.size - i).toLong()) return false
                    i += n.toInt()
                    true
                }
                5 -> {
                    if (b.size - i < 4) return false
                    i += 4
                    true
                }
                else -> false
            }
        }
    }
}
