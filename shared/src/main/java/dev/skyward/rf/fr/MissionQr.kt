package dev.skyward.rf.fr

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.util.Locale

/**
 * What is inside a mission QR code: the key, and the team the holder joins.
 *
 * The format is one line of text with a fixed prefix and two fields, so a scanned code can be
 * refused whole rather than half-applied. The team is reduced to capitals, digits, a space,
 * a dash and an underscore - what fits a badge and a notification - and the key stays
 * URL-safe base64.
 */
object MissionQrPayload {

    const val PREFIX = "SIGINTEL1"
    const val MAX_TEAM = 12

    data class Payload(val key: ByteArray, val team: String)

    fun sanitizeTeam(raw: String): String = raw.trim().uppercase(Locale.US)
        .replace(Regex("[^A-Z0-9 _-]"), "")
        .trim()
        .take(MAX_TEAM)

    fun encode(key: ByteArray, team: String): String =
        "$PREFIX|${sanitizeTeam(team)}|${MissionCrypto.encodeKey(key)}"

    fun parse(text: String): Payload? {
        val clean = text.trim()
        if (clean.length > 512) return null
        val parts = clean.split('|')
        if (parts.size != 3 || parts[0] != PREFIX) return null
        val key = MissionCrypto.decodeKey(parts[2]) ?: return null
        return Payload(key, sanitizeTeam(parts[1]))
    }
}

/** Renders the QR pattern; the phone and the desk draw it with their own canvas. */
object MissionQr {

    /**
     * A square matrix of dark modules, [size] pixels a side. A margin of one module keeps the
     * code readable when a camera is close to the screen.
     */
    fun matrix(text: String, size: Int = 512): Array<BooleanArray> {
        val side = size.coerceIn(64, 2048)
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        if (text.isBlank()) return emptyArray()
        val bit = runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side, hints)
        }.getOrNull() ?: return emptyArray()
        return Array(bit.height) { y -> BooleanArray(bit.width) { x -> bit.get(x, y) } }
    }

    /**
     * The QR pattern at module resolution: one cell per dark or light module, quiet zone
     * included. Drawing this is a few hundred rectangles; drawing the pixel-sized matrix the
     * encoder returns was a quarter of a million rectangles per frame and froze the phone.
     */
    fun modules(text: String): Array<BooleanArray> {
        if (text.isBlank()) return emptyArray()
        val hints = mapOf(
            EncodeHintType.MARGIN to 1,
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        // A requested size of 1 makes ZXing return one pixel per module with no upscaling.
        val bit = runCatching {
            QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 1, 1, hints)
        }.getOrNull() ?: return emptyArray()
        return Array(bit.height) { y -> BooleanArray(bit.width) { x -> bit.get(x, y) } }
    }
}
