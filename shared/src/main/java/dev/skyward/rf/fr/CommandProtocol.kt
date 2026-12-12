package dev.skyward.rf.fr

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * What the command router carries.
 *
 * Three kinds share one message so a router, a bridge or a log reader needs one shape:
 * a team position, a watch-list hit and an active fox hunt target. The team tag is on every
 * message and is also in the topic, so a phone on the wrong team hears nothing.
 *
 * The payload is JSON when no mission key is set, and the same bytes sealed by
 * [MissionCrypto] when one is. A receiver that holds a key refuses unsealed messages, so a
 * plain publisher cannot feed a team that has gone encrypted.
 */
@Serializable
data class CommandMessage(
    val v: Int = CommandProtocol.VERSION,
    val kind: String,
    val team: String,
    /** The sender's unit name, also shown beside its badge. */
    val unit: String = "",
    val name: String = "",
    val lat: Double? = null,
    val lon: Double? = null,
    /** When the report was made, in epoch milliseconds. */
    val at: Long = 0L,
    /** A watch family, a fox label, or a short note. */
    val label: String = "",
    /** Signal strength for a watch hit; 0 when it does not apply. */
    val rssi: Int = 0,
    /** The sender's team colour as #RRGGBB, so the desk draws its badge in the right colour. */
    val color: String = "",
    /**
     * The GPS accuracy of this position in metres, as the phone reports it. Null when the
     * sender has no accuracy to give: the receiver draws the pin as unknown rather than
     * pretending the dot is exact.
     */
    val accuracyM: Double? = null,
    /**
     * A status code from [TeamSignal]: en route, on scene, clear, or a call for help. Blank
     * when the sender has not set one. It rides on the position so the desk reads one fresh
     * row per unit rather than a position and a status that can disagree.
     */
    val status: String = "",
)

object CommandKind {
    const val POSITION = "pos"
    const val WATCH = "watch"
    const val FOX = "fox"

    /** A message about the team rather than a device: the desk's roll-call request. */
    const val STATUS = "status"

    fun valid(kind: String): Boolean =
        kind == POSITION || kind == WATCH || kind == FOX || kind == STATUS
}

object CommandProtocol {

    const val VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    /** `signalintel/v1/TEAM`, so a broker can keep teams apart without a filter. */
    fun topic(prefix: String, team: String): String {
        val base = prefix.trim().trimEnd('/').ifBlank { "signalintel/v1" }
        val tag = MissionQrPayload.sanitizeTeam(team).ifBlank { "UNASSIGNED" }.replace(' ', '_')
        return "$base/$tag"
    }

    fun encode(message: CommandMessage): ByteArray =
        json.encodeToString(CommandMessage.serializer(), message).toByteArray(Charsets.UTF_8)

    fun decode(bytes: ByteArray): CommandMessage? {
        if (bytes.isEmpty() || bytes.size > 64_000) return null
        val message = runCatching {
            json.decodeFromString(CommandMessage.serializer(), String(bytes, Charsets.UTF_8))
        }.getOrNull() ?: return null
        if (message.v != VERSION) return null
        if (!CommandKind.valid(message.kind)) return null
        if (message.team.isBlank()) return null
        val lat = message.lat
        val lon = message.lon
        if (lat != null && (lat.isNaN() || lat < -90 || lat > 90)) return null
        if (lon != null && (lon.isNaN() || lon < -180 || lon > 180)) return null
        if (message.at < 0) return null
        val accuracy = message.accuracyM
        if (accuracy != null && (!accuracy.isFinite() || accuracy < 0)) return null
        if (message.status.isNotBlank() && !TeamSignal.isValid(message.status)) return null
        return message
    }

    /**
     * Seals the message when [key] is set, otherwise leaves it as JSON.
     * Null only when sealing was asked for and failed.
     */
    fun pack(message: CommandMessage, key: ByteArray?): ByteArray? {
        val plain = encode(message)
        if (key == null) return plain
        return MissionCrypto.seal(plain, key)
    }

    /**
     * Unpacks a router payload. With a key, a packet must be sealed and must open; without
     * one, a sealed packet is unreadable and is dropped. This is the rule that stops a plain
     * publisher from joining an encrypted team.
     */
    fun unpack(bytes: ByteArray, key: ByteArray?): CommandMessage? {
        val plain = when {
            key == null -> {
                if (MissionCrypto.isSealed(bytes)) return null
                bytes
            }
            else -> MissionCrypto.open(bytes, key) ?: return null
        }
        return decode(plain)
    }
}
