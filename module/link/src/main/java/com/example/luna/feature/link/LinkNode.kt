package com.example.luna.feature.link

import com.example.luna.common.Peer
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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
enum class LinkResult {
    OK, UNREACHABLE, WRONG_CODE, NO_CODE, UNLINKED, FAILED,
    /** The other device doesn't share this, or its user said no. */
    REFUSED,
    /** Only Bluetooth reaches the other device, which is too slow for this. */
    NEEDS_NETWORK,
}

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
        override fun chooseEngineClientAlias(types: Array<out String>, issuers: Array<out Principal>?, engine: SSLEngine?) = alias(types)
        override fun chooseEngineServerAlias(type: String, issuers: Array<out Principal>?, engine: SSLEngine?) = alias(arrayOf(type))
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

/** An open connection to the device that proved to be [id]. */
class LinkConnection internal constructor(
    val id: String,
    val input: InputStream,
    val output: OutputStream,
    /** "host:port", or null over Bluetooth. */
    internal val address: String?,
    private val timeout: (Int) -> Unit,
    private val whenClosed: Closeable,
) : Closeable {
    val isBluetooth get() = address == null

    /** How long a read may wait; 0 is forever. Bluetooth has one fixed limit. */
    fun setTimeout(millis: Int) = timeout(millis)

    fun send(message: JSONObject) {
        output.write("$message\n".toByteArray())
        output.flush()
    }

    override fun close() { runCatching { whenClosed.close() } }
}

/** What this device shows to linked devices. Called from network threads; [LinkNode] has checked who asks. */
interface LinkHost {
    /** Battery, network and what is shared. */
    fun status(): JSONObject
    /** The files linked devices may use, or null when they aren't shared. */
    fun files(): File?
    /**
     * Asks the user whether [peer] may see and control the screen; false when not. After a yes it calls [begin],
     * then sends the screen and does what comes back until one side ends it.
     */
    fun shareScreen(peer: Peer, connection: LinkConnection, begin: () -> Unit): Boolean
}

/**
 * One end of LunaConnect: answers other devices and sends to them. Each request is one TLS connection
 * in which both sides prove their key, with one line of JSON each way; files and the screen follow it
 * on the same connection. Where the network doesn't reach, [bluetooth] carries the same TLS.
 *
 * Pairing: the device showing the code calls [offer]; the other one calls [pair] with that code.
 */
class LinkNode(
    private val identity: LinkIdentity,
    private val name: String,
    private val peers: PairingRepository,
    private val now: () -> Long,
    private val events: Events,
    private val host: LinkHost? = null,
) {
    /** Opens a Bluetooth channel to a linked device, or returns null when it isn't around. */
    @Volatile var bluetooth: ((Peer) -> RawLink?)? = null

    /** Called from network threads. */
    interface Events {
        fun onLinked(peer: Peer)
        fun onUnlinked(peer: Peer)
        fun onHello(peer: Peer)
        /** The code was used, or guessed wrong too often. */
        fun onOfferEnded()
        /** A linked device added a file here. */
        fun onReceived(peer: Peer, file: String) {}
    }

    /** A code that links one device, until [expiresAt]. */
    class Offer internal constructor(val code: String, val expiresAt: Long) {
        internal val attempts = AtomicInteger(MAX_ATTEMPTS)
    }

    private val offer = AtomicReference<Offer?>()
    private var server: SSLServerSocket? = null
    private val slots = Semaphore(MAX_CLIENTS)
    val port: Int get() = server?.localPort ?: 0

    /** Starts answering on [port], or on any free one when it's taken. */
    fun start(port: Int) {
        val socket = runCatching { listen(port) }.getOrElse { listen(0) }
        server = socket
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
        serve(client.connection(client.inetAddress.hostAddress.orEmpty()))
    }

    /** Answers one request that came in over Bluetooth, and closes [raw]. */
    fun serve(raw: RawLink) {
        if (!slots.tryAcquire()) return raw.close()
        try {
            secure(raw, client = false).use {
                serve(it)
                // Closing a Bluetooth channel drops what is still on its way, so the asking side hangs up first.
                while (it.input.read() >= 0) { /* what a refused sender still sends */ }
            }
        } catch (e: Exception) { /* gone, or not a Luna device */ } finally { raw.close(); slots.release() }
    }

    private fun serve(client: LinkConnection) {
        val request = client.input.readMessage()
        val address = client.address?.let { host -> request.optInt("port").takeIf { it in 1..65535 }?.let { "$host:$it" } }
        if (request.optString("type") == "pair") return client.send(acceptPairing(client.id, address, request))
        val peer = peers.find(client.id) ?: return client.send(error("unlinked"))
        if (request.optString("type") != "unlink") {
            peers.update(peer.id) { it.copy(name = cleanName(request.optString("name")), address = address ?: it.address) }
        }
        answer(peer, request, client)
    }

    private fun answer(peer: Peer, request: JSONObject, client: LinkConnection) {
        when (val type = request.optString("type")) {
            "ping" -> client.send(ok())
            "status" -> client.send(ok().put("status", host?.status() ?: JSONObject()))
            "hello" -> { events.onHello(peer); client.send(ok()) }
            "unlink" -> { peers.remove(peer.id); events.onUnlinked(peer); client.send(ok()) }
            "list", "get", "put" -> {
                val files = SharedFiles(host?.files() ?: return client.send(error("refused")))
                try { answerFiles(type, files, peer, request, client) } catch (e: IOException) { client.send(error("file")) }
            }
            "screen" -> when {
                client.isBluetooth -> client.send(error("network"))
                host?.shareScreen(peer, client) { client.send(ok()) } != true -> client.send(error("refused"))
            }
            else -> client.send(error("unknown"))
        }
    }

    private fun answerFiles(type: String, files: SharedFiles, peer: Peer, request: JSONObject, client: LinkConnection) {
        val path = request.optString("path")
        when (type) {
            "list" -> files.list(path).let { client.send(ok().put("size", it.size)); client.output.write(it) }
            "get" -> files.find(path).inputStream().use { file ->
                val size = file.channel.size()
                client.send(ok().put("size", size))
                SharedFiles.copyExactly(file, client.output, size) {}
            }
            "put" -> {
                client.send(ok())
                val saved = files.receive(path, request.optString("file"), request.optLong("size", -1), client.input)
                client.send(ok().put("file", saved))
                events.onReceived(peer, saved)
            }
        }
        client.output.flush()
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
    fun ping(peer: Peer, foundAt: String? = null): LinkResult = send(peer, message("ping"), foundAt)

    /** Shows a greeting on a linked device. */
    fun hello(peer: Peer): LinkResult = send(peer, message("hello"))

    /** Asks for battery, network and what is shared; [read] also gets whether Bluetooth carried it. */
    fun status(peer: Peer, foundAt: String? = null, read: (JSONObject, Boolean) -> Unit): LinkResult =
        send(peer, message("status"), foundAt) { reply, connection -> read(reply.optJSONObject("status") ?: JSONObject(), connection.isBluetooth) }

    fun list(peer: Peer, path: String, read: (List<RemoteFile>) -> Unit): LinkResult =
        send(peer, message("list").put("path", path)) { reply, connection ->
            val size = reply.getLong("size")
            require(size in 0..MAX_LIST) { "too long" }
            val list = ByteArrayOutputStream()
            SharedFiles.copyExactly(connection.input, list, size) {}
            read(SharedFiles.parse(list.toByteArray()))
        }

    /** Copies the file at [path] into [to]. [progress] gets the bytes so far and in all. */
    fun get(peer: Peer, path: String, to: OutputStream, progress: (Long, Long) -> Unit): LinkResult =
        send(peer, message("get").put("path", path)) { reply, connection ->
            val size = reply.getLong("size")
            SharedFiles.copyExactly(connection.input, to, size) { progress(it, size) }
        }

    /** Adds [size] bytes [from] here as a new file in the other device's [folder]. */
    fun put(peer: Peer, folder: String, file: String, size: Long, from: InputStream, progress: (Long, Long) -> Unit): LinkResult =
        send(peer, message("put").put("path", folder).put("file", file).put("size", size)) { _, connection ->
            SharedFiles.copyExactly(from, connection.output, size) { progress(it, size) }
            check(connection.input.readMessage().optBoolean("ok")) { "not saved" }
        }

    /** Asks to see and control the screen; [use] gets the connection, and it closes when [use] returns. */
    fun screen(peer: Peer, use: (LinkConnection) -> Unit): LinkResult =
        send(peer, message("screen"), timeout = ANSWER_TIMEOUT) { _, connection ->
            connection.setTimeout(TIMEOUT)
            use(connection)
        }

    /** Forgets a device here, and there too when it can be reached. */
    fun unlink(peer: Peer) {
        peers.remove(peer.id)
        events.onUnlinked(peer)
        send(peer, message("unlink"))
    }

    private fun send(
        peer: Peer, message: JSONObject, foundAt: String? = null, timeout: Int = TIMEOUT,
        read: (JSONObject, LinkConnection) -> Unit = { _, _ -> },
    ): LinkResult {
        val (result, reply, address) = request(listOfNotNull(foundAt, peer.address).distinct(), peer, timeout, read) { id -> if (id == peer.id) message else null }
        if (result == LinkResult.OK) peers.update(peer.id) { it.copy(name = cleanName(reply!!.optString("name")), address = address ?: it.address) }
        return result
    }

    private fun message(type: String) = JSONObject().put("type", type).put("name", name).put("port", port)

    private data class Answer(val result: LinkResult, val reply: JSONObject? = null, val address: String? = null)

    /**
     * Tries each address until one answers, then Bluetooth when [peer] is given. [message] gets the id the
     * device proved, and returns null to say nothing to it. [read] takes what follows a good answer.
     */
    private fun request(
        addresses: List<String>, peer: Peer? = null, timeout: Int = TIMEOUT,
        read: (JSONObject, LinkConnection) -> Unit = { _, _ -> }, message: (String) -> JSONObject?,
    ): Answer {
        for (address in addresses) {
            val target = socketAddress(address) ?: continue
            val socket = identity.tls.socketFactory.createSocket() as SSLSocket
            val answer = socket.use {
                try {
                    socket.enabledProtocols = socket.supportedProtocols.filter { it in PROTOCOLS }.toTypedArray()
                    socket.connect(target, CONNECT_TIMEOUT)
                    socket.soTimeout = TIMEOUT
                    socket.startHandshake()
                } catch (e: Exception) {
                    return@use null // not there: the next address may be
                }
                exchange(socket.connection(address), timeout, message, read)
            }
            if (answer != null) return answer
        }
        val raw = peer?.let { runCatching { bluetooth?.invoke(it) }.getOrNull() } ?: return Answer(LinkResult.UNREACHABLE)
        return raw.use {
            runCatching { secure(raw, client = true) }.getOrNull()?.use { exchange(it, timeout, message, read) }
        } ?: Answer(LinkResult.UNREACHABLE)
    }

    /** Asks and reads the answer; null when this isn't the right device or it said nothing. */
    private fun exchange(connection: LinkConnection, timeout: Int, message: (String) -> JSONObject?, read: (JSONObject, LinkConnection) -> Unit): Answer? {
        val reply = try {
            connection.send(message(connection.id) ?: return null)
            connection.setTimeout(timeout)
            connection.input.readMessage()
        } catch (e: Exception) {
            return null
        }
        if (reply.optBoolean("ok")) {
            // Once it has answered, a failure is one: asking again elsewhere could do a thing twice.
            return try { read(reply, connection); Answer(LinkResult.OK, reply, connection.address) } catch (e: Exception) { Answer(LinkResult.FAILED) }
        }
        return Answer(when (reply.optString("error")) {
            "wrong-code" -> LinkResult.WRONG_CODE
            "no-code" -> LinkResult.NO_CODE
            "unlinked" -> LinkResult.UNLINKED
            "refused" -> LinkResult.REFUSED
            "network" -> LinkResult.NEEDS_NETWORK
            else -> LinkResult.FAILED
        })
    }

    private fun SSLSocket.connection(address: String) = LinkConnection(idOf(session.peerCertificates[0]),
        BufferedInputStream(inputStream), outputStream, address, { soTimeout = it }, this)

    /** Runs TLS over a Bluetooth channel. */
    private fun secure(raw: RawLink, client: Boolean): LinkConnection {
        val engine = identity.tls.createSSLEngine().apply {
            useClientMode = client
            if (!client) needClientAuth = true
            enabledProtocols = supportedProtocols.filter { it in PROTOCOLS }.toTypedArray()
        }
        val tls = EngineTls(engine, raw, TIMEOUT.toLong())
        try {
            tls.handshake()
            return LinkConnection(idOf(engine.session.peerCertificates[0]), BufferedInputStream(tls.input), tls.output, null, {}, tls)
        } catch (e: Exception) {
            tls.close()
            throw e
        }
    }

    companion object {
        const val OFFER_MILLIS = 5 * 60_000L
        internal const val MAX_ATTEMPTS = 5
        private const val MAX_CLIENTS = 6
        private const val CONNECT_TIMEOUT = 3_000
        private const val TIMEOUT = 10_000
        /** For someone to say yes on the other device. */
        internal const val ANSWER_TIMEOUT = 45_000
        private const val MAX_LIST = 8L shl 20
        private val PROTOCOLS = setOf("TLSv1.2", "TLSv1.3")
    }
}
