package com.example.luna.feature.apple

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * The connected AirPods: battery, ear detection and noise control. Call it on the main thread;
 * listeners are called there too.
 *
 * Two sources: the pods' own control channel (exact, and the only way to switch noise control, but
 * many phones' Bluetooth can't open it), and until that answers their public Bluetooth LE broadcast.
 *
 * shortcut: runs in Luna's process without a service of its own, so it stops if Android kills the
 * launcher; give it a foreground service if that happens in practice.
 */
@SuppressLint("MissingPermission") // every call that needs one is guarded by a SecurityException catch
object AirPods {
    private const val TAG = "LunaAirPods"
    private val SERVICE = ParcelUuid.fromString(AapPackets.SERVICE)
    /** The broadcast has no usable identity, so weaker ones are taken for someone else's AirPods. */
    private const val MIN_RSSI = -75
    private const val SILENT_MS = 10_000L
    private val RETRY_MS = longArrayOf(0, 3_000, 10_000)

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Runnable>()
    private lateinit var app: Context
    private var receiver: BroadcastReceiver? = null
    private var session: Session? = null

    /** Null while no AirPods are connected or they haven't said anything yet. */
    @JvmStatic val status: AirPodsStatus? get() = session?.status

    /** The connected AirPods' Bluetooth address, or null. */
    @JvmStatic val address: String? get() = session?.device?.address

    /** The current mode; null if these AirPods have none or this phone can't reach the control channel. */
    @JvmStatic val noiseMode: NoiseMode? get() = session?.noiseMode

    @JvmStatic fun addListener(listener: Runnable) { listeners.addIfAbsent(listener) }

    @JvmStatic fun removeListener(listener: Runnable) { listeners.remove(listener) }

    @JvmStatic fun setNoiseMode(mode: NoiseMode) { session?.send(AapPackets.setNoiseMode(mode)) }

    /** Starts or stops following AirPods, as the setting says. Call again once Bluetooth is permitted. */
    @JvmStatic fun sync(context: Context) {
        app = context.applicationContext
        if (!ApplePrefs.isOn(app, ApplePrefs.AIRPODS)) {
            receiver?.let(app::unregisterReceiver)
            receiver = null
            disconnected()
            return
        }
        if (receiver == null) {
            receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = onAudioConnection(intent)
            }
            ContextCompat.registerReceiver(app, receiver, IntentFilter(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED),
                ContextCompat.RECEIVER_EXPORTED)
        }
        if (session == null) findConnected()
    }

    private fun adapter(): BluetoothAdapter? = app.getSystemService(BluetoothManager::class.java)?.adapter

    /** AirPods that were connected before Luna started. */
    private fun findConnected() {
        val adapter = adapter() ?: return
        adapter.getProfileProxy(app, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                try {
                    if (session == null && receiver != null) proxy.connectedDevices.firstOrNull(::isAirPods)?.let(::connected)
                } catch (e: SecurityException) {
                    Log.i(TAG, "Bluetooth is not permitted yet")
                }
                adapter.closeProfileProxy(profile, proxy)
            }

            override fun onServiceDisconnected(profile: Int) = Unit
        }, BluetoothProfile.A2DP)
    }

    private fun onAudioConnection(intent: Intent) {
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
        when (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)) {
            BluetoothProfile.STATE_CONNECTED -> if (isAirPods(device)) connected(device)
            BluetoothProfile.STATE_DISCONNECTED -> if (device == session?.device) disconnected()
        }
    }

    private fun isAirPods(device: BluetoothDevice) = try {
        device.uuids?.contains(SERVICE) == true
    } catch (e: SecurityException) {
        false
    }

    private fun connected(device: BluetoothDevice) {
        if (device == session?.device) return
        session?.close()
        session = Session(device).also { it.open() }
        notifyListeners()
    }

    private fun disconnected() {
        session?.close() ?: return
        session = null
        notifyListeners()
    }

    private fun notifyListeners() = listeners.forEach(Runnable::run)

    /** One connection of one pair of AirPods. */
    private class Session(val device: BluetoothDevice) {
        var status: AirPodsStatus? = null
            private set
        var noiseMode: NoiseMode? = null
            private set
        private var ear = EarPlayback()
        @Volatile private var closed = false
        @Volatile private var socket: BluetoothSocket? = null

        private var scanning = false
        private var heardAddress: String? = null
        private var heardRssi = 0
        private var heardAt = 0L

        fun open() {
            startScan()
            thread(name = "airpods") { controlChannel() }
        }

        fun close() {
            closed = true
            stopScan()
            closeSocket()
        }

        fun send(packet: ByteArray) {
            val out = socket ?: return
            thread(name = "airpods-send") {
                try {
                    out.outputStream.write(packet)
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't send to the AirPods", e)
                }
            }
        }

        private fun update(next: AirPodsStatus) {
            if (next == status) return
            status = next
            if (ApplePrefs.isOn(app, ApplePrefs.EAR_DETECTION)) {
                val audio = app.getSystemService(AudioManager::class.java)
                when (ear.onInEar(next.inEar, audio.isMusicActive)) {
                    EarPlayback.Action.PAUSE -> audio.press(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    EarPlayback.Action.PLAY -> audio.press(KeyEvent.KEYCODE_MEDIA_PLAY)
                    null -> Unit
                }
            }
            notifyListeners()
        }

        private fun AudioManager.press(key: Int) {
            dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }

        // ---- Control channel ----

        private fun controlChannel() {
            for (delay in RETRY_MS) {
                Thread.sleep(delay)
                if (closed) return
                try {
                    val opened = openSocket()
                    socket = opened
                    if (closed) return closeSocket()
                    opened.connect()
                    AapPackets.GREETING.forEach(opened.outputStream::write)
                    val buffer = ByteArray(1024)
                    while (true) {
                        val size = opened.inputStream.read(buffer)
                        if (size < 0) break
                        val packet = buffer.copyOf(size)
                        main.post { if (!closed) onPacket(packet) }
                    }
                } catch (e: Exception) {
                    if (!closed) Log.i(TAG, "No AirPods control channel: $e")
                }
                closeSocket()
                main.post {
                    if (closed) return@post
                    noiseMode = null
                    startScan()
                    notifyListeners()
                }
            }
        }

        private fun onPacket(packet: ByteArray) {
            AapPackets.noiseMode(packet)?.let {
                noiseMode = it
                notifyListeners()
            }
            AapPackets.update(status ?: AirPodsStatus(), packet)?.let {
                if (scanning) {
                    stopScan() // the exact source answers
                    ear = EarPlayback()
                }
                update(it)
            }
        }

        private fun closeSocket() {
            try {
                socket?.close()
            } catch (e: Exception) {
                Log.i(TAG, "Closing the control channel: $e")
            }
            socket = null
        }

        /** Android has no public way to open a classic L2CAP channel; the constructor changed over the versions. */
        private fun openSocket(): BluetoothSocket {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) HiddenApiBypass.addHiddenApiExemptions("Landroid/bluetooth/")
            val l2cap = 3
            val attempts = listOf(
                listOf(adapter(), device, l2cap, true, true, AapPackets.PSM, SERVICE), // Android 16 QPR3
                listOf(device, l2cap, true, true, AapPackets.PSM, SERVICE),
                listOf(device, l2cap, 1, true, true, AapPackets.PSM, SERVICE),
                listOf(l2cap, 1, true, true, device, AapPackets.PSM, SERVICE),
                listOf(l2cap, true, true, device, AapPackets.PSM, SERVICE),
            )
            for (arguments in attempts) {
                val types = arguments.map { it!!::class.javaPrimitiveType ?: it.javaClass }.toTypedArray()
                val constructor = try {
                    BluetoothSocket::class.java.getDeclaredConstructor(*types)
                } catch (e: NoSuchMethodException) {
                    continue
                }
                constructor.isAccessible = true
                return constructor.newInstance(*arguments.toTypedArray())
            }
            throw UnsupportedOperationException("no known BluetoothSocket constructor")
        }

        // ---- Broadcast ----

        private val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (!scanning || result.rssi < MIN_RSSI) return
                val data = result.scanRecord?.getManufacturerSpecificData(AirPodsStatus.APPLE) ?: return
                val heard = AirPodsStatus.fromAdvertisement(data) ?: return
                val now = SystemClock.elapsedRealtime()
                val sender = result.device.address
                if (sender != heardAddress) {
                    // The address changes now and then, so follow the closest sender.
                    if (now - heardAt < SILENT_MS && result.rssi <= heardRssi) return
                    heardAddress = sender
                    ear = EarPlayback() // may be another pair: don't compare with the last one
                }
                heardRssi = result.rssi
                heardAt = now
                // The case only reports while it is open: keep its last level.
                update(heard.copy(case = heard.case ?: status?.case))
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "Bluetooth scan failed: $errorCode")
                scanning = false
            }
        }

        private fun startScan() {
            if (scanning) return
            val size = 2 + AirPodsStatus.MESSAGE_LENGTH
            val filter = ScanFilter.Builder().setManufacturerData(AirPodsStatus.APPLE,
                ByteArray(size).also { it[0] = AirPodsStatus.MESSAGE_TYPE; it[1] = AirPodsStatus.MESSAGE_LENGTH },
                ByteArray(size).also { it[0] = -1; it[1] = -1 }).build()
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build()
            try {
                val scanner = adapter()?.bluetoothLeScanner ?: return
                scanner.startScan(listOf(filter), settings, scanCallback)
                scanning = true
            } catch (e: SecurityException) {
                Log.i(TAG, "Bluetooth scanning is not permitted")
            }
        }

        private fun stopScan() {
            if (!scanning) return
            scanning = false
            try {
                adapter()?.bluetoothLeScanner?.stopScan(scanCallback)
            } catch (e: RuntimeException) { // not permitted any more, or Bluetooth is off
                Log.i(TAG, "Stopping the scan: $e")
            }
        }
    }
}
