package com.example.luna.feature.link

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import android.widget.Toast
import com.example.luna.common.Peer
import java.io.InterruptedIOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.concurrent.Executors
import javax.security.auth.x500.X500Principal

/**
 * LunaConnect on Android: keeps a [LinkNode] running while the setting is on, announces it on the local
 * network and finds others. Use it from the main thread; [listener] and callbacks run there too.
 *
 * shortcut: it answers only while Luna's process runs, which Android keeps up for the home app; add a
 * foreground service if it must work where Luna isn't the home app.
 */
object LunaConnect {
    /** What is known about a linked device now. */
    enum class State { CHECKING, CONNECTED, UNREACHABLE, UNLINKED }

    /** A device on this network that isn't linked yet. */
    class Nearby internal constructor(@JvmField val id: String, @JvmField val name: String, @JvmField val address: String)

    fun interface Callback { fun onResult(result: LinkResult) }

    private const val TAG = "LunaConnect"
    private const val PORT = 48621
    private const val SERVICE_TYPE = "_luna-link._tcp"
    private const val KEY_ALIAS = "luna-link"
    private const val PREFS = "luna_link"
    private const val KEY_ON = "on"
    private const val KEY_PEERS = "peers"
    private const val KEY_FILES = "files"
    private const val KEY_SCREEN = "screen"
    private const val ID_LENGTH = 16 // of the id, in the announcement: enough to tell devices apart

    private val main = Handler(Looper.getMainLooper())
    private val network = Executors.newCachedThreadPool { Thread(it, "luna-link-request").apply { isDaemon = true } }
    /** Starts and stops one after the other. */
    private val control = Executors.newSingleThreadExecutor { Thread(it, "luna-link-control").apply { isDaemon = true } }

    private class Running(val node: LinkNode, val peers: PairingRepository, val id: String, val name: String, val announcement: NsdManager.RegistrationListener) {
        var bluetooth: LinkBluetooth? = null
    }

    @Volatile private var running: Running? = null
    private val states = HashMap<String, State>()
    private val statuses = HashMap<String, LinkStatus>()
    private val found = LinkedHashMap<String, Nearby>()
    private var search: Search? = null

    /** Set by Luna's accessibility service while it runs; without it the screen isn't shared. */
    @Volatile @JvmField var input: RemoteInput? = null

    /** Told whenever anything the LunaConnect app shows changed. */
    @JvmField var listener: Runnable? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun changed() { main.post { listener?.run() } }

    /** Off until someone turns it on: it opens a server to the network. */
    @JvmStatic fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, false)

    @JvmStatic fun setOn(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_ON, on).apply()
        sync(context)
    }

    /** Android 17 asks before an app may use the local network. */
    @JvmStatic fun needsPermission(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

    /** Whether linked devices may look at, copy and add files. Off until someone turns it on, like the screen. */
    @JvmStatic fun sharesFiles(context: Context) = prefs(context).getBoolean(KEY_FILES, false)
    @JvmStatic fun setSharesFiles(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_FILES, on).apply()
    /** Whether Android lets Luna reach the shared files. */
    @JvmStatic fun canUseFiles(context: Context) = ThisDevice.canUseFiles(context)
    /** Where to allow it; null when it's a normal permission (WRITE_EXTERNAL_STORAGE). */
    @JvmStatic fun filesPage(context: Context) = ThisDevice.filesPage(context)

    /** Whether linked devices may ask to see and control the screen. */
    @JvmStatic fun sharesScreen(context: Context) = prefs(context).getBoolean(KEY_SCREEN, false)
    @JvmStatic fun setSharesScreen(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_SCREEN, on).apply()
        if (!on) ScreenShare.stop()
    }

    /** What the user still has to allow before Bluetooth can stand in for the network. */
    @JvmStatic fun missingBluetoothPermissions(context: Context): Array<String> = LinkBluetooth.missingPermissions(context).toTypedArray()

    @JvmStatic fun isRunning() = running != null

    /** What other devices call this one. */
    @JvmStatic fun deviceName(context: Context): String =
        cleanName(Settings.Global.getString(context.contentResolver, "device_name") ?: Build.MODEL)

    /** Starts or stops, as the setting says. */
    @JvmStatic fun sync(context: Context) {
        val app = context.applicationContext
        control.execute {
            val wanted = isOn(app) && !needsPermission(app)
            val now = running
            try {
                if (wanted && now == null) running = start(app)
                running?.let { if (wanted && it.bluetooth == null) it.bluetooth = bluetooth(app, it) }
                if (!wanted && now != null) {
                    running = null
                    ScreenShare.stop()
                    if (Build.VERSION.SDK_INT >= 29) now.bluetooth?.stop()
                    runCatching { app.getSystemService(NsdManager::class.java).unregisterService(now.announcement) }
                    now.node.stop()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Can't start", e)
            }
            changed()
        }
    }

    private fun bluetooth(context: Context, now: Running): LinkBluetooth? =
        if (Build.VERSION.SDK_INT < 29 || LinkBluetooth.missingPermissions(context).isNotEmpty()) null
        else LinkBluetooth(context, now.id, now.node).apply { start() }

    private fun start(context: Context): Running {
        val identity = identity()
        val name = deviceName(context)
        val peers = PairingRepository(prefs(context).getString(KEY_PEERS, null)) { prefs(context).edit().putString(KEY_PEERS, it).apply() }
        val node = LinkNode(identity, name, peers, System::currentTimeMillis, object : LinkNode.Events {
            override fun onLinked(peer: Peer) { tell(peer, State.CONNECTED, R.string.link_linked); main.post { check(peer) } }
            override fun onUnlinked(peer: Peer) { ScreenShare.stop(); tell(peer, null, R.string.link_unlinked) }
            override fun onReceived(peer: Peer, file: String) = tell(peer, State.CONNECTED, R.string.link_received, file)
            override fun onHello(peer: Peer) = tell(peer, State.CONNECTED, R.string.link_hello)
            override fun onOfferEnded() = changed()

            private fun tell(peer: Peer, state: State?, text: Int, detail: String = "") {
                main.post {
                    if (state == null) states.remove(peer.id) else states[peer.id] = state
                    Toast.makeText(context, context.getString(text, peer.name, detail), Toast.LENGTH_LONG).show()
                    listener?.run()
                }
            }
        }, ThisDevice(context))
        node.start(PORT)
        // Being found is a convenience: the QR code carries the address.
        val announcement = Announcement()
        runCatching {
            context.getSystemService(NsdManager::class.java).registerService(NsdServiceInfo().apply {
                serviceName = "Luna-${identity.id.take(8)}"
                serviceType = SERVICE_TYPE
                port = node.port
                setAttribute("id", identity.id.take(ID_LENGTH))
                setAttribute("name", name)
            }, NsdManager.PROTOCOL_DNS_SD, announcement)
        }.onFailure { Log.w(TAG, "Not announced", it) }
        return Running(node, peers, identity.id, name, announcement)
    }

    private class Announcement : NsdManager.RegistrationListener {
        override fun onServiceRegistered(info: NsdServiceInfo) {}
        override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { Log.w(TAG, "Not announced: $error") }
        override fun onServiceUnregistered(info: NsdServiceInfo) {}
        override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
    }

    /** This device's key, made once. It can't leave Android's key store. */
    private fun identity(): LinkIdentity {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (!store.containsAlias(KEY_ALIAS)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    // TLS hashes some messages itself, which needs DIGEST_NONE.
                    .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
                    .setCertificateSubject(X500Principal("CN=Luna"))
                    .setCertificateNotBefore(Date(0))
                    .build())
            }.generateKeyPair()
        }
        return LinkIdentity(store.getKey(KEY_ALIAS, null) as PrivateKey, store.getCertificate(KEY_ALIAS) as X509Certificate)
    }

    // ---- Linking ----

    /** A new one-time code for another device to scan or type, or null while LunaConnect isn't running. */
    @JvmStatic fun showCode(): LinkInvite? {
        val now = running ?: return null
        return LinkInvite(now.node.offer().code, now.name, localAddresses(), now.node.port)
    }

    /** Whether [invite] can still be used. */
    @JvmStatic fun isOffered(invite: LinkInvite): Boolean = running?.node?.currentOffer()?.code == invite.code

    @JvmStatic fun cancelCode() { running?.node?.cancelOffer() }

    @JvmStatic fun forDisplay(code: String) = LinkCode.forDisplay(code)

    /** Links with the device whose QR code was scanned. */
    @JvmStatic fun link(invite: LinkInvite, done: Callback) = link(invite.code, invite.addresses.map { "$it:${invite.port}" }, done)

    /** Links with a device found nearby, using the code it shows. */
    @JvmStatic fun link(device: Nearby, typedCode: String, done: Callback) {
        val code = LinkCode.parse(typedCode) ?: return done.onResult(LinkResult.WRONG_CODE)
        link(code, listOf(device.address), done)
    }

    private fun link(code: String, addresses: List<String>, done: Callback) = ask(done) { it.node.pair(code, addresses) }

    private fun ask(done: Callback, request: (Running) -> LinkResult) {
        val now = running ?: return done.onResult(LinkResult.FAILED)
        network.execute {
            val result = runCatching { request(now) }.onFailure { Log.w(TAG, "Request failed", it) }.getOrDefault(LinkResult.FAILED)
            main.post { done.onResult(result); listener?.run() }
        }
    }

    // ---- Linked devices ----

    @JvmStatic fun peers(): List<Peer> = running?.peers?.all().orEmpty()

    @JvmStatic fun state(peer: Peer): State = states[peer.id] ?: State.CHECKING

    /** What a linked device last said about itself, or null. */
    @JvmStatic fun status(peer: Peer): LinkStatus? = statuses[peer.id]

    /** Asks every linked device how it is. */
    @JvmStatic fun checkPeers() = peers().forEach(::check)

    private val checking = HashSet<String>()

    private fun check(peer: Peer) {
        if (!checking.add(peer.id)) return // a search over Bluetooth takes a while
        val seen = found[peer.id.take(ID_LENGTH)]?.address
        ask({ checking -= peer.id; if (it != LinkResult.FAILED) note(peer, it) }) {
            it.node.status(peer, seen) { json, bluetooth -> LinkStatus(json, bluetooth).let { main.post { statuses[peer.id] = it } } }
        }
    }

    private fun note(peer: Peer, result: LinkResult) {
        states[peer.id] = when (result) {
            LinkResult.UNLINKED -> State.UNLINKED
            LinkResult.UNREACHABLE -> State.UNREACHABLE
            else -> State.CONNECTED
        }
    }

    /** Shows a greeting on a linked device, to try the link. */
    @JvmStatic fun sayHello(peer: Peer, done: Callback) = ask({ note(peer, it); done.onResult(it) }) { it.node.hello(peer) }

    @JvmStatic fun unlink(peer: Peer) = ask({ }) { it.node.unlink(peer); LinkResult.OK }

    // ---- Files and screen of a linked device ----

    fun interface FilesCallback { fun onFiles(result: LinkResult, files: List<RemoteFile>) }

    /** Counts a transfer; [cancel] ends it. */
    abstract class Transfer {
        @Volatile internal var cancelled = false
        fun cancel() { cancelled = true }
        abstract fun onProgress(done: Long, size: Long)
        /** [file]: where a copied file is on this device, or null. */
        abstract fun onEnd(result: LinkResult, file: Uri?)

        private var shown = 0L
        internal fun progress(done: Long, size: Long) {
            if (cancelled) throw InterruptedIOException()
            val now = SystemClock.uptimeMillis()
            if (now - shown < 100 && done < size) return
            shown = now
            main.post { if (!cancelled) onProgress(done, size) }
        }
        internal fun end(result: LinkResult, file: Uri?) { if (!cancelled) onEnd(result, file) }
    }

    /** What is in [folder] ("" is the top) of a linked device. */
    @JvmStatic fun listFiles(peer: Peer, folder: String, done: FilesCallback) {
        var files = emptyList<RemoteFile>()
        ask({ done.onFiles(it, files) }) { it.node.list(peer, folder) { list -> files = list } }
    }

    /** Copies a file from a linked device into Download/LunaConnect here. */
    @JvmStatic fun download(context: Context, peer: Peer, path: String, transfer: Transfer) {
        val app = context.applicationContext
        var saved: Uri? = null
        ask({ transfer.end(it, saved) }) { now ->
            Downloads.save(app, path.substringAfterLast('/')) { output -> now.node.get(peer, path, output, transfer::progress) }
                .also { saved = it.second }.first
        }
    }

    /** Copies [file] from here into [folder] of a linked device. */
    @JvmStatic fun upload(context: Context, peer: Peer, folder: String, file: Uri, transfer: Transfer) {
        val app = context.applicationContext
        ask({ transfer.end(it, null) }) { now ->
            Downloads.open(app, file) { name, size, input -> now.node.put(peer, folder, name, size, input, transfer::progress) }
        }
    }

    /** Asks a linked device to show its screen. */
    @JvmStatic fun openScreen(peer: Peer, listener: RemoteScreen.Listener): RemoteScreen {
        val screen = RemoteScreen(listener)
        ask({ note(peer, it); screen.ended(it) }) { it.node.screen(peer, screen::show) }
        return screen
    }

    // ---- Finding devices ----

    /** Devices on this network that aren't linked yet; while [startSearch] is on. */
    @JvmStatic fun nearby(): List<Nearby> {
        val linked = peers().map { it.id.take(ID_LENGTH) }
        return found.values.filter { it.id !in linked }
    }

    @JvmStatic fun startSearch(context: Context) {
        val now = running ?: return
        if (search == null) search = Search(context.applicationContext.getSystemService(NsdManager::class.java), now.id.take(ID_LENGTH))
    }

    @JvmStatic fun stopSearch() {
        search?.stop()
        search = null
        found.clear()
    }

    /** Looks for announcements, and asks for the details of one at a time, as older Android versions need. */
    private class Search(private val nsd: NsdManager, private val ownId: String) : NsdManager.DiscoveryListener {
        private val waiting = ArrayDeque<NsdServiceInfo>()
        private val names = HashMap<String, String>() // announcement -> device id
        private var asking = false

        init {
            runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, this) }.onFailure { Log.w(TAG, "Can't search", it) }
        }

        fun stop() { runCatching { nsd.stopServiceDiscovery(this) } }

        private fun later(action: () -> Unit) { main.post { if (search === this) action() } }

        override fun onServiceFound(info: NsdServiceInfo) = later { waiting += info; next() }

        override fun onServiceLost(info: NsdServiceInfo) = later {
            names.remove(info.serviceName)?.let(found::remove)
            listener?.run()
        }

        @Suppress("DEPRECATION") // its replacement needs Android 14
        private fun next() {
            if (asking) return
            val info = waiting.removeFirstOrNull() ?: return
            asking = true
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) = later { asking = false; next() }
                override fun onServiceResolved(info: NsdServiceInfo) = later { asking = false; add(info); next() }
            })
        }

        @Suppress("DEPRECATION")
        private fun add(info: NsdServiceInfo) {
            val id = info.attributes["id"]?.toString(Charsets.UTF_8) ?: return
            val host = info.host?.takeIf(::isLocal) ?: return
            if (id == ownId) return
            names[info.serviceName] = id
            found[id] = Nearby(id, cleanName(info.attributes["name"]?.toString(Charsets.UTF_8).orEmpty()), "${host.hostAddress}:${info.port}")
            peers().firstOrNull { it.id.startsWith(id) }?.let(::check)
            listener?.run()
        }

        override fun onDiscoveryStarted(type: String) {}
        override fun onDiscoveryStopped(type: String) {}
        override fun onStartDiscoveryFailed(type: String, error: Int) { Log.w(TAG, "Can't search: $error") }
        override fun onStopDiscoveryFailed(type: String, error: Int) {}
    }

    /** This device's addresses on local networks, Wi-Fi and cable first. */
    private fun localAddresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("eth") || it.name.startsWith("ap")) 0 else 1 }
            .flatMap { it.inetAddresses.asSequence() }.filter { it is Inet4Address && it.isSiteLocalAddress }
            .mapNotNull { it.hostAddress }.take(4).toList()
    }.getOrDefault(emptyList())
}
