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
import org.json.JSONObject

// The parts of LunaLink that need no Android: codes, the QR text, proofs and message lines.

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
