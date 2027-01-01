package com.example.luna.feature.link

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.Certificate
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

// The parts of LunaConnect that need no Android: codes, the QR text, proofs and message lines.

/** The one-time code of a pairing: 8 characters (40 bits), without the look-alikes 0/O and 1/I. */
internal object LinkCode {
    private const val ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val LENGTH = 8

    fun create(random: SecureRandom = SecureRandom()): String = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    /** What someone typed as a code (any case, with or without the dash), or null when it can't be one. */
    fun parse(typed: String): String? =
        typed.uppercase().filter { it != '-' && !it.isWhitespace() }.takeIf { code -> code.length == LENGTH && code.all { it in ALPHABET } }

    fun forDisplay(code: String): String = code.chunked(4).joinToString("-")
}

/** What the QR code says: the one-time [code], and where the device showing it can be reached. */
data class LinkInvite(val code: String, val name: String, val addresses: List<String>, val port: Int) {
    override fun toString(): String = "$PREFIX$code:$port:${addresses.joinToString(",")}:$name"

    companion object {
        /** The app's old name: devices with an older Luna read it, so it stays. */
        private const val PREFIX = "LUNALINK:1:"

        /** Reads a scanned code; null when it isn't Luna's. Only local addresses count: a QR code can come from anywhere. */
        @JvmStatic fun parse(text: String): LinkInvite? {
            if (!text.startsWith(PREFIX)) return null
            val parts = text.removePrefix(PREFIX).split(":", limit = 4)
            if (parts.size != 4) return null
            val code = LinkCode.parse(parts[0]) ?: return null
            val port = parts[1].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val addresses = parts[2].split(",").filter { IPV4.matches(it) && isLocal(InetAddress.getByName(it)) }.take(4)
            return if (addresses.isEmpty()) null else LinkInvite(code, cleanName(parts[3]), addresses, port)
        }

        private val IPV4 = Regex("""((25[0-5]|2[0-4]\d|1?\d?\d)(\.|$)){4}""")
    }
}

/**
 * Proves that both ends know the code. It covers both public keys, so someone in between, who has to
 * use a key of their own, gets a proof that fits neither end. The slow hash keeps them from finding
 * the code by trying them all before it expires.
 */
internal class PairingProof(code: String, serverId: String, clientId: String, nonce: String) {
    private val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(code.toCharArray(), "$serverId|$clientId|$nonce".toByteArray(), 100_000, 256)).encoded

    val ofClient = sign("client")
    val ofServer = sign("server")

    private fun sign(role: String): String =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(role.toByteArray()).hex()

    companion object {
        fun nonce(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.hex()

        fun matches(expected: String, given: String): Boolean = MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())
    }
}

private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

/** A device's id: the SHA-256 of its public key. */
internal fun idOf(certificate: Certificate): String = MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded).hex()

/** A name from another device, fit to show. */
internal fun cleanName(name: String): String = name.filterNot { it.isISOControl() }.trim().take(40).ifEmpty { "Luna" }

/** This network or this device, not the internet. */
internal fun isLocal(address: InetAddress): Boolean = address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
    (address.address.size == 16 && address.address[0].toInt() and 0xFE == 0xFC)

/** "host:port" as an address, or null. */
internal fun socketAddress(text: String): InetSocketAddress? {
    val port = text.substringAfterLast(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    return runCatching { InetSocketAddress(InetAddress.getByName(text.substringBeforeLast(':')), port) }.getOrNull()
}

/** One message: a line of JSON. Throws on anything else, which ends the connection. */
internal fun InputStream.readMessage(): JSONObject {
    val line = ByteArrayOutputStream()
    while (true) {
        val b = read()
        if (b == '\n'.code) return JSONObject(line.toString("UTF-8"))
        require(b >= 0 && line.size() < 8192) { "not a message" }
        line.write(b)
    }
}

/** What a linked device says about itself. */
class LinkStatus internal constructor(json: JSONObject, /** Bluetooth carried the answer. */ @JvmField val overBluetooth: Boolean) {
    /** Percent, or -1. */
    @JvmField val battery: Int = json.optInt("battery", -1).coerceIn(-1, 100)
    @JvmField val charging: Boolean = json.optBoolean("charging")
    /** "wifi", "mobile", "cable" or "none". */
    @JvmField val network: String = json.optString("network")
    /** 0 to 4, or -1. */
    @JvmField val signal: Int = json.optInt("signal", -1).coerceIn(-1, 4)
    @JvmField val model: String = cleanName(json.optString("model"))
    @JvmField val isTablet: Boolean = json.optBoolean("tablet")
    @JvmField val sharesFiles: Boolean = json.optBoolean("files")
    @JvmField val sharesScreen: Boolean = json.optBoolean("screen")
}

/** One finger's way over a remote screen: [points] are x, y, x, y… from 0 to 1. */
class RemoteStroke(@JvmField val startMillis: Long, @JvmField val durationMillis: Long, @JvmField val points: FloatArray) {
    companion object {
        private const val MAX_FINGERS = 10
        private const val MAX_POINTS = 60 // keeps ten fingers' message under the limit of a line
        private const val MAX_MILLIS = 30_000L

        internal fun write(strokes: List<RemoteStroke>): JSONObject = JSONObject().put("strokes", JSONArray(strokes.map { stroke ->
            val count = stroke.points.size / 2
            val step = maxOf(1, (count + MAX_POINTS - 2) / (MAX_POINTS - 1))
            // Every few points, and always the last one.
            val kept = (0 until count step step).toMutableList().apply { if (last() != count - 1) add(count - 1) }
            JSONObject().put("start", stroke.startMillis).put("ms", stroke.durationMillis)
                .put("points", JSONArray(kept.flatMap { listOf(stroke.points[2 * it], stroke.points[2 * it + 1]) }.map { Math.round(it * 10_000) }))
        }))

        /** Reads a gesture from another device, kept within what Android accepts; null when there is none. */
        internal fun read(message: JSONObject): List<RemoteStroke>? {
            val list = message.optJSONArray("strokes") ?: return null
            return (0 until minOf(list.length(), MAX_FINGERS)).mapNotNull { list.optJSONObject(it) }.mapNotNull { stroke ->
                val points = stroke.optJSONArray("points") ?: return@mapNotNull null
                val values = FloatArray(points.length() / 2 * 2) { (points.optInt(it) / 10_000f).coerceIn(0f, 1f) }
                if (values.isEmpty()) null
                else RemoteStroke(stroke.optLong("start").coerceIn(0, MAX_MILLIS), stroke.optLong("ms").coerceIn(1, MAX_MILLIS), values)
            }.ifEmpty { null }
        }
    }
}

/**
 * What a device calls itself in Bluetooth announcements: changes every hour, and only linked devices,
 * who know its [id], can tell whose it is.
 */
internal fun bluetoothTag(id: String, millis: Long): ByteArray =
    MessageDigest.getInstance("SHA-256").digest("luna-link|$id|${millis / HOUR}".toByteArray()).copyOf(6)

internal const val HOUR = 3_600_000L
