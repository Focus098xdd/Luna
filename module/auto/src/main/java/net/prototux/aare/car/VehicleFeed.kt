package net.prototux.aare.car

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.util.Log
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Semaphore
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime
import org.json.JSONObject

/**
 * Receives car data (like an OBD2 reader's) from another device on the local network, such as a
 * box or app that passes a car SDK's values on. One JSON object per line over TCP; see
 * VEHICLE_FEED.md. Receive only: nothing here can control the car, and it never lifts the
 * driving restrictions, which follow the car's own signal.
 */
object VehicleFeed {
    const val PORT = 48620
    private const val SERVICE_TYPE = "_luna-car._tcp."
    private const val TAG = "VehicleFeed"

    /** [peer]: the name of the device sending now. */
    data class Status(val listening: Boolean = false, val peer: String? = null)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status
    private var server: Server? = null

    /** Starts or stops to match the setting, while a car screen (or the phone app's preview of it) is running. */
    @Synchronized
    fun sync(context: Context) {
        val settings = Settings(context)
        val code = if (settings.vehicleFeed && CarRuntime.active != null) settings.vehicleFeedCode else null
        if (server?.code == code) return
        server?.close()
        server = code?.let { runCatching { Server(context.applicationContext, it) }.onFailure { e -> Log.w(TAG, "Can't listen", e) }.getOrNull() }
        _status.value = Status(listening = server != null)
    }

    /** Android 17 blocks local network connections until the user allows them. */
    fun needsPermission(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
        context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

    /** This phone's addresses on local networks, for a sender that can't search for the service. */
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence().filter { it.isUp && !it.isLoopback }.flatMap { it.inetAddresses.asSequence() }
            .filter { it is Inet4Address && it.isSiteLocalAddress }.mapNotNull { it.hostAddress }.toList()
    }.getOrDefault(emptyList())

    private class Server(context: Context, val code: String) {
        private val socket = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(PORT)) }
        private val slots = Semaphore(4)
        private var current: Socket? = null
        private var closed = false
        private val nsd = context.getSystemService(NsdManager::class.java)
        private val registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, error: Int) { Log.w(TAG, "Not advertised: $error") }
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, error: Int) {}
        }

        init {
            // Being found by name is a convenience: the address works without it.
            runCatching {
                nsd.registerService(NsdServiceInfo().apply { serviceName = "Luna"; serviceType = SERVICE_TYPE; port = PORT }, NsdManager.PROTOCOL_DNS_SD, registration)
            }.onFailure { Log.w(TAG, "Not advertised", it) }
            thread(name = "vehicle-feed", isDaemon = true) {
                while (!socket.isClosed) {
                    val client = try { socket.accept() } catch (e: Exception) { break }
                    if (!isLocal(client.inetAddress) || !slots.tryAcquire()) { client.close(); continue }
                    thread(name = "vehicle-feed-client", isDaemon = true) {
                        try { client.use(::serve) } catch (e: Throwable) { Log.i(TAG, "Sender gone: ${e.message}") } finally { slots.release(); ended(client) }
                    }
                }
            }
        }

        private fun serve(client: Socket) {
            // Silence this long means the sender is gone: a frozen speed is worse than none.
            client.soTimeout = 10_000
            serveFeed(client.getInputStream(), client.getOutputStream(), code, onPeer = { started(client, it) }) { values ->
                synchronized(this) { if (current === client) CarData.feed { it.withFeed(values, System.currentTimeMillis()) } }
            }
        }

        /** The newest authenticated sender wins. */
        private fun started(client: Socket, name: String) = synchronized(this) {
            if (closed) { client.close(); return@synchronized }
            current?.close()
            current = client
            _status.value = Status(listening = true, peer = name) // first: it stops a test drive from adding more
            CarData.feed { CarData.State() }
        }

        private fun ended(client: Socket) = synchronized(this) {
            if (current !== client) return@synchronized
            current = null
            CarData.feed { CarData.State() }
            if (!closed) _status.value = Status(listening = true)
        }

        fun close() {
            runCatching { nsd.unregisterService(registration) }
            socket.close()
            synchronized(this) { closed = true; current }?.let { it.close(); ended(it) }
        }
    }
}

/** This network or this phone, not the internet. */
internal fun isLocal(address: InetAddress): Boolean = address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
    (address.address.size == 16 && address.address[0].toInt() and 0xFE == 0xFC)

/** The answer a sender must give to our [nonce]: only someone who knows the [code] can. */
internal fun feedProof(code: String, nonce: String): String = Mac.getInstance("HmacSHA256")
    .apply { init(SecretKeySpec(code.toByteArray(), "HmacSHA256")) }.doFinal(nonce.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * One sender's conversation: we send a nonce, it proves it knows the code, then sends values until it hangs up.
 * shortcut: the values aren't encrypted, others on the same Wi-Fi could read them; use TLS before sending location or anything private.
 */
internal fun serveFeed(input: InputStream, output: OutputStream, code: String, onPeer: (String) -> Unit, onValues: (JSONObject) -> Unit) {
    val lines = BufferedInputStream(input)
    fun send(o: JSONObject) { output.write("$o\n".toByteArray()); output.flush() }
    val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    send(JSONObject().put("luna", 1).put("nonce", nonce))
    val hello = lines.jsonLine() ?: return
    if (!MessageDigest.isEqual(feedProof(code, nonce).toByteArray(), hello.optString("auth").toByteArray())) {
        send(JSONObject().put("ok", false).put("error", "wrong code"))
        return
    }
    onPeer(hello.optString("name").trim().take(40).ifEmpty { "Car" })
    send(JSONObject().put("ok", true))
    while (true) onValues(lines.jsonLine() ?: return)
}

/** The next line as JSON; null at the end. Throws on anything else, which ends the connection. */
private fun InputStream.jsonLine(): JSONObject? {
    val line = java.io.ByteArrayOutputStream()
    while (true) {
        val b = read()
        if (b < 0) return null
        if (b == '\n'.code) return JSONObject(line.toString("UTF-8"))
        require(line.size() < 8192) { "line too long" }
        line.write(b)
    }
}

/** These values with a feed message's added. Keys that are missing, unknown or out of range change nothing. */
internal fun CarData.State.withFeed(o: JSONObject, now: Long): CarData.State {
    fun <T> T.at() = CarData.Timed(this, now)
    fun num(key: String, range: ClosedFloatingPointRange<Double>): Float? = (o.opt(key) as? Number)?.toDouble()?.takeIf { it in range }?.toFloat()
    fun flag(key: String): Boolean? = o.opt(key) as? Boolean
    fun text(key: String): String? = (o.opt(key) as? String)?.trim()?.take(40)?.ifEmpty { null }

    val fuelLevel = num("fuel_percent", 0.0..100.0)?.toInt()
    val range = num("range_km", 0.0..3000.0)?.toInt()
    val low = flag("low_fuel")
    val odometerKm = num("odometer_km", 0.0..5_000_000.0)
    val gearNumber = when (val g = o.opt("gear")) {
        "P" -> 101; "R" -> 102; "N" -> 0; "D" -> 100
        is Int -> g.takeIf { it in 1..12 }
        else -> null
    }
    val head = when (o.opt("headlights")) { "off" -> CarData.HeadLights.OFF; "on" -> CarData.HeadLights.ON; "high" -> CarData.HeadLights.HIGH; else -> null }
    val turn = when (o.opt("turn")) { "none" -> CarData.Turn.NONE; "left" -> CarData.Turn.LEFT; "right" -> CarData.Turn.RIGHT; else -> null }
    val hazard = flag("hazard")
    val brake = flag("brake_lights")
    val fog = flag("fog_lights")
    val reverse = flag("reverse_lights")
    val hood = flag("hood_open")
    val trunk = flag("trunk_open")
    val doorList = o.optJSONArray("doors_open")?.let { a -> List(minOf(a.length(), 8)) { a.opt(it) == true } }
    val tires = o.optJSONArray("tires_kpa")?.let { a -> List(minOf(a.length(), 8)) { (a.opt(it) as? Number)?.toFloat() } }
        ?.takeIf { list -> list.isNotEmpty() && list.all { it != null && it in 0f..1500f } }?.filterNotNull()
    val codes = o.optJSONArray("trouble_codes")?.let { a -> List(minOf(a.length(), 32)) { a.optString(it) }.filter { TROUBLE_CODE.matches(it) } }
    val make = text("make")
    val model = text("model")

    val oldFuel = fuel?.value
    val oldLights = lights?.value
    val oldDoors = doors?.value
    return copy(
        connected = true,
        identity = if (make != null || model != null) CarData.Identity(make ?: identity?.make.orEmpty(), model ?: identity?.model.orEmpty(), num("year", 1900.0..2100.0)?.toInt() ?: identity?.year) else identity,
        speed = num("speed_kmh", -100.0..500.0)?.let { CarData.Speed(it / 3.6f, null, null).at() } ?: speed,
        rpm = num("rpm", 0.0..30_000.0)?.at() ?: rpm,
        gear = gearNumber?.at() ?: gear,
        parkingBrake = flag("parking_brake")?.at() ?: parkingBrake,
        fuel = if (fuelLevel != null || range != null || low != null) CarData.Fuel(fuelLevel ?: oldFuel?.levelPercent, range ?: oldFuel?.rangeKm, low ?: oldFuel?.low).at() else fuel,
        odometer = odometerKm?.let { CarData.Odometer(it, num("trip_km", 0.0..100_000.0)).at() } ?: odometer,
        environment = num("outside_c", -60.0..70.0)?.let { CarData.Environment(it, null, null).at() } ?: environment,
        hvac = num("cabin_c", -60.0..100.0)?.let { CarData.Hvac(null, it).at() } ?: hvac,
        deadReckoning = num("steering_deg", -1500.0..1500.0)?.let { CarData.DeadReckoning(it, emptyList()).at() } ?: deadReckoning,
        doors = if (hood != null || trunk != null || doorList != null) CarData.Doors(hood ?: oldDoors?.hoodOpen, trunk ?: oldDoors?.trunkOpen, doorList ?: oldDoors?.doorsOpen.orEmpty()).at() else doors,
        lights = if (listOf(head, turn, hazard, brake, fog, reverse).any { it != null }) CarData.Lights(head ?: oldLights?.headLights, turn ?: oldLights?.turn, hazard ?: oldLights?.hazard,
            brake ?: oldLights?.brake, fog ?: oldLights?.fog, reverse ?: oldLights?.reverse).at() else lights,
        tirePressuresKpa = tires?.at() ?: tirePressuresKpa,
        coolantC = num("coolant_c", -60.0..250.0)?.at() ?: coolantC,
        batteryVolts = num("battery_v", 0.0..1000.0)?.at() ?: batteryVolts,
        troubleCodes = codes?.at() ?: troubleCodes,
    )
}

private val TROUBLE_CODE = Regex("[PCBU][0-9A-F]{4}")
