package com.example.luna.feature.link

import com.example.luna.common.Peer
import java.io.BufferedInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager
import kotlin.concurrent.thread
import org.json.JSONObject

/** How a request to another device ended. */
enum class LinkResult { OK, UNREACHABLE, WRONG_CODE, NO_CODE, UNLINKED, FAILED }

/** This device's key and its self-signed certificate (EC). */
class LinkIdentity(key: PrivateKey, certificate: X509Certificate) {
    val id: String = idOf(certificate)
    internal val tls: SSLContext = SSLContext.getInstance("TLS").apply { init(arrayOf(OwnKey(key, certificate)), arrayOf(AnyKey), null) }

    private class OwnKey(private val key: PrivateKey, private val certificate: X509Certificate) : X509ExtendedKeyManager() {
        private fun alias(types: Array<out String>) = if (types.any { it.startsWith("EC") }) "luna" else null
        override fun getClientAliases(type: String, issuers: Array<out Principal>?) = arrayOf("luna")
        override fun getServerAliases(type: String, issuers: Array<out Principal>?) = arrayOf("luna")
        override fun chooseClientAlias(types: Array<out String>, issuers: Array<out Principal>?, socket: Socket?) = alias(types)
        override fun chooseServerAlias(type: String, issuers: Array<out Principal>?, socket: Socket?) = alias(arrayOf(type))
        override fun getCertificateChain(alias: String) = arrayOf(certificate)
        override fun getPrivateKey(alias: String) = key
    }

    /**
     * Lets any key through the handshake, because no authority vouches for a Luna device: TLS proves the
     * other side holds its key, and LinkNode compares that key's id with the linked devices, or asks for
     * the code, before anything else is said.
     */
    @Suppress("CustomX509TrustManager", "TrustAllX509TrustManager")
    private object AnyKey : X509ExtendedTrustManager() {
        private fun check(chain: Array<out X509Certificate>?) { if (chain.isNullOrEmpty()) throw CertificateException("no key") }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?, socket: Socket?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?, socket: Socket?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, type: String?, engine: SSLEngine?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, type: String?, engine: SSLEngine?) = check(chain)
        override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    }
}

/**
 * One end of LunaLink: answers other devices and sends to them. Each request is one TLS connection
 * in which both sides prove their key, with one line of JSON each way.
 *
 * Pairing: the device showing the code calls [offer]; the other one calls [pair] with that code.
 */
class LinkNode(
    private val identity: LinkIdentity,
    private val name: String,
    private val peers: PairingRepository,
    private val now: () -> Long,
    private val events: Events,
) {
    /** Called from network threads. */
    interface Events {
        fun onLinked(peer: Peer)
        fun onUnlinked(peer: Peer)
        fun onHello(peer: Peer)
        /** The code was used, or guessed wrong too often. */
        fun onOfferEnded()
    }

    /** A code that links one device, until [expiresAt]. */
    class Offer internal constructor(val code: String, val expiresAt: Long) {
        internal val attempts = AtomicInteger(MAX_ATTEMPTS)
    }

    private val offer = AtomicReference<Offer?>()
    private var server: SSLServerSocket? = null
    val port: Int get() = server?.localPort ?: 0

    /** Starts answering on [port], or on any free one when it's taken. */
    fun start(port: Int) {
        val socket = runCatching { listen(port) }.getOrElse { listen(0) }
        server = socket
        val slots = Semaphore(MAX_CLIENTS)
        thread(name = "luna-link", isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() as SSLSocket } catch (e: Exception) { if (socket.isClosed) break else continue }
                if (!isLocal(client.inetAddress) || !slots.tryAcquire()) { runCatching { client.close() }; continue }
                thread(name = "luna-link-client", isDaemon = true) {
                    try { client.use(::serve) } catch (e: Exception) { /* gone, or not a Luna device */ } finally { slots.release() }
                }
            }
        }
    }

    private fun listen(port: Int) = (identity.tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
        try {
            needClientAuth = true
            enabledProtocols = supportedProtocols.filter { it in PROTOCOLS }.toTypedArray()
            reuseAddress = true
            bind(InetSocketAddress(port))
        } catch (e: Exception) {
            close()
            throw e
        }
    }

    fun stop() {
        offer.set(null)
        server?.close()
        server = null
    }

    // ---- Answering ----

    /** Replaces any earlier code with a new one. */
    fun offer(): Offer = Offer(LinkCode.create(), now() + OFFER_MILLIS).also { offer.set(it) }

    /** The code that would be accepted now. */
    fun currentOffer(): Offer? = offer.get()?.takeIf { now() < it.expiresAt }

    fun cancelOffer() = offer.set(null)

    private fun serve(client: SSLSocket) {
        client.soTimeout = TIMEOUT
        client.startHandshake()
        val id = idOf(client.session.peerCertificates[0])
        val request = BufferedInputStream(client.inputStream).readMessage()
        val address = request.optInt("port").takeIf { it in 1..65535 }?.let { "${client.inetAddress.hostAddress}:$it" }
        val reply = if (request.optString("type") == "pair") acceptPairing(id, address, request) else answer(id, address, request)
        client.write(reply)
    }

    private fun answer(id: String, address: String?, request: JSONObject): JSONObject {
        val peer = peers.find(id) ?: return error("unlinked")
        when (request.optString("type")) {
            "ping" -> {}
            "hello" -> events.onHello(peer)
            "unlink" -> { peers.remove(id); events.onUnlinked(peer); return ok() }
            else -> return error("unknown")
        }
        peers.update(id) { it.copy(name = cleanName(request.optString("name")), address = address ?: it.address) }
        return ok()
    }

    private fun acceptPairing(id: String, address: String?, request: JSONObject): JSONObject {
        val offer = currentOffer() ?: return error("no-code")
        if (offer.attempts.getAndDecrement() <= 0) return error("no-code")
        val proof = PairingProof(offer.code, identity.id, id, request.getString("nonce"))
        if (!PairingProof.matches(proof.ofClient, request.optString("proof"))) {
            if (offer.attempts.get() <= 0 && this.offer.compareAndSet(offer, null)) events.onOfferEnded()
            return error("wrong-code")
        }
        // Only one device gets it, even if two answer at once.
        if (!this.offer.compareAndSet(offer, null)) return error("no-code")
        val peer = Peer(id, cleanName(request.optString("name")), address.orEmpty(), now())
        peers.save(peer)
        events.onOfferEnded()
        events.onLinked(peer)
        return ok().put("proof", proof.ofServer)
    }

    private fun ok() = JSONObject().put("ok", true).put("name", name)
    private fun error(reason: String) = JSONObject().put("ok", false).put("error", reason)

    // ---- Asking. These block; call them off the main thread. ----

    /** Links with the device that shows [code] at one of [addresses] ("host:port"). */
    fun pair(code: String, addresses: List<String>): LinkResult {
        val nonce = PairingProof.nonce()
        var proof: PairingProof? = null
        var serverId = ""
        val (result, reply, address) = request(addresses) { id ->
            serverId = id
            val own = PairingProof(code, id, identity.id, nonce).also { proof = it }
            message("pair").put("nonce", nonce).put("proof", own.ofClient)
        }
        if (result != LinkResult.OK) return result
        // It must know the code too: otherwise anyone who answers at that address could pose as the other device.
        if (!PairingProof.matches(proof!!.ofServer, reply!!.optString("proof"))) return LinkResult.FAILED
        val peer = Peer(serverId, cleanName(reply.optString("name")), address!!, now())
        peers.save(peer)
        events.onLinked(peer)
        return LinkResult.OK
    }

    /** Asks a linked device whether it's there. [foundAt]: where it was just seen, tried first. */
    fun ping(peer: Peer, foundAt: String? = null): LinkResult = send(peer, "ping", foundAt)

    /** Shows a greeting on a linked device. */
    fun hello(peer: Peer): LinkResult = send(peer, "hello", null)

    /** Forgets a device here, and there too when it can be reached. */
    fun unlink(peer: Peer) {
        peers.remove(peer.id)
        events.onUnlinked(peer)
        send(peer, "unlink", null)
    }

    private fun send(peer: Peer, type: String, foundAt: String?): LinkResult {
        val (result, reply, address) = request(listOfNotNull(foundAt, peer.address).distinct()) { id -> if (id == peer.id) message(type) else null }
        if (result == LinkResult.OK) peers.update(peer.id) { it.copy(name = cleanName(reply!!.optString("name")), address = address!!) }
        return result
    }

    private fun message(type: String) = JSONObject().put("type", type).put("name", name).put("port", port)

    private data class Answer(val result: LinkResult, val reply: JSONObject? = null, val address: String? = null)

    /** Tries each address until one answers. [message] gets the id the device proved, and returns null to say nothing to it. */
    private fun request(addresses: List<String>, message: (String) -> JSONObject?): Answer {
        for (address in addresses) {
            val target = socketAddress(address) ?: continue
            try {
                (identity.tls.socketFactory.createSocket() as SSLSocket).use { socket ->
                    socket.enabledProtocols = socket.supportedProtocols.filter { it in PROTOCOLS }.toTypedArray()
                    socket.connect(target, CONNECT_TIMEOUT)
                    socket.soTimeout = TIMEOUT
                    socket.startHandshake()
                    val request = message(idOf(socket.session.peerCertificates[0])) ?: return@use
                    socket.write(request)
                    val reply = BufferedInputStream(socket.inputStream).readMessage()
                    if (reply.optBoolean("ok")) return Answer(LinkResult.OK, reply, address)
                    return Answer(when (reply.optString("error")) {
                        "wrong-code" -> LinkResult.WRONG_CODE
                        "no-code" -> LinkResult.NO_CODE
                        "unlinked" -> LinkResult.UNLINKED
                        else -> LinkResult.FAILED
                    })
                }
            } catch (e: Exception) {
                // Not there: the next address may be.
            }
        }
        return Answer(LinkResult.UNREACHABLE)
    }

    private fun SSLSocket.write(message: JSONObject) {
        outputStream.write("$message\n".toByteArray())
        outputStream.flush()
    }

    companion object {
        const val OFFER_MILLIS = 5 * 60_000L
        internal const val MAX_ATTEMPTS = 5
        private const val MAX_CLIENTS = 4
        private const val CONNECT_TIMEOUT = 3_000
        private const val TIMEOUT = 10_000
        private val PROTOCOLS = setOf("TLSv1.2", "TLSv1.3")
    }
}
