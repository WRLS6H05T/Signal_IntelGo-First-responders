package dev.skyward.rf.fr

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The mission key and the envelope it seals.
 *
 * One 256-bit key is generated on the command laptop or the lead phone and carried to the
 * others by a QR code. Every BLE peer packet and every command-router message is sealed with
 * it, so a phone that does not hold the key reads nothing from the link.
 *
 * AES-256-GCM is authenticated encryption: a changed byte fails to open instead of arriving
 * as damaged data. A fresh random nonce goes with every message. The envelope is one marker
 * byte, the twelve-byte nonce and the ciphertext with its tag; plain packets are still
 * recognisable by their first byte, which is JSON (`{`), so a receiver with a key can refuse
 * them rather than trust an unsealed frame.
 *
 * Pure JVM, so the tests run without a phone and the desk uses the same code.
 */
object MissionCrypto {

    /** 256-bit key. */
    const val KEY_BYTES = 32

    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val SEALED_MARK = 1

    /** Bound into the tag, so a sealed packet cannot be replayed as another kind of message. */
    private val AAD = "Signal_IntelGo/mission/1".toByteArray(Charsets.UTF_8)

    private val random = SecureRandom()

    fun newKey(): ByteArray = ByteArray(KEY_BYTES).also { random.nextBytes(it) }

    /** URL-safe base64 without padding: safe in a QR code, a settings file and an MQTT topic. */
    fun encodeKey(key: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(key)

    /** Reads a key from settings or a QR payload; null unless it is exactly 32 bytes. */
    fun decodeKey(text: String): ByteArray? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val key = runCatching { Base64.getUrlDecoder().decode(clean) }.getOrNull() ?: return null
        return key.takeIf { it.size == KEY_BYTES }
    }

    /** A short label for the key, so two phones can confirm they hold the same one. */
    fun fingerprint(key: ByteArray): String =
        key.take(4).joinToString("") { String.format("%02X", it.toInt() and 0xFF) }

    fun isSealed(bytes: ByteArray): Boolean =
        bytes.isNotEmpty() && (bytes[0].toInt() and 0xFF) == SEALED_MARK

    /** Seals [plain] for every holder of [key]. Null when the cipher refuses. */
    fun seal(plain: ByteArray, key: ByteArray): ByteArray? {
        if (key.size != KEY_BYTES) return null
        return runCatching {
            val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(TAG_BITS, nonce),
            )
            cipher.updateAAD(AAD)
            val body = cipher.doFinal(plain)
            ByteArray(1 + nonce.size + body.size).also { out ->
                out[0] = SEALED_MARK.toByte()
                System.arraycopy(nonce, 0, out, 1, nonce.size)
                System.arraycopy(body, 0, out, 1 + nonce.size, body.size)
            }
        }.getOrNull()
    }

    /** Opens an envelope; null when it is not sealed, the key is wrong or the tag fails. */
    fun open(sealed: ByteArray, key: ByteArray): ByteArray? {
        if (!isSealed(sealed) || key.size != KEY_BYTES) return null
        if (sealed.size <= 1 + NONCE_BYTES) return null
        return runCatching {
            val nonce = sealed.copyOfRange(1, 1 + NONCE_BYTES)
            val body = sealed.copyOfRange(1 + NONCE_BYTES, sealed.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(TAG_BITS, nonce),
            )
            cipher.updateAAD(AAD)
            cipher.doFinal(body)
        }.getOrNull()
    }
}
