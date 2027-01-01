package com.example.luna.feature.link

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.annotation.RequiresApi
import com.example.luna.common.Peer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * LunaConnect where there is no shared network: this device announces an open Bluetooth LE channel, and linked
 * devices find it by the name only they can work out ([bluetoothTag]). [LinkNode] runs the same TLS over it.
 */
@SuppressLint("MissingPermission") // LunaConnect starts it only with the permissions
@RequiresApi(Build.VERSION_CODES.Q) // channels need Android 10
internal class LinkBluetooth(private val context: Context, private val id: String, private val node: LinkNode) {
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val main = Handler(Looper.getMainLooper())
    private var server: BluetoothServerSocket? = null
    private val renew = Runnable { if (server != null) announce() }
    private val switched = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0)) {
                BluetoothAdapter.STATE_ON -> listen()
                BluetoothAdapter.STATE_TURNING_OFF -> hush()
            }
        }
    }

    fun start() {
        context.registerReceiver(switched, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED))
        node.bluetooth = ::connect
        listen()
    }

    fun stop() {
        node.bluetooth = null
        runCatching { context.unregisterReceiver(switched) }
        hush()
    }

    // ---- Being found ----

    @Synchronized private fun listen() {
        if (server != null || adapter?.isEnabled != true) return
        try {
            // "Insecure" only means Android doesn't pair the devices first: TLS protects what is said.
            val socket = adapter.listenUsingInsecureL2capChannel()
            server = socket
            thread(name = "luna-link-bluetooth", isDaemon = true) {
                while (server === socket) {
                    val client = try { socket.accept() } catch (e: Exception) { break }
                    thread(name = "luna-link-bluetooth-client", isDaemon = true) { node.serve(client.raw()) }
                }
            }
            announce()
        } catch (e: Exception) {
            Log.w(TAG, "No Bluetooth channel", e)
        }
    }

    @Synchronized private fun hush() {
        main.removeCallbacks(renew)
        runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(announcement) }
        runCatching { server?.close() }
        server = null
    }

    @Synchronized private fun announce() {
        val psm = server?.psm ?: return
        val now = System.currentTimeMillis()
        main.removeCallbacks(renew)
        main.postDelayed(renew, HOUR - now % HOUR + 1_000)
        runCatching {
            val advertiser = adapter?.bluetoothLeAdvertiser ?: return
            advertiser.stopAdvertising(announcement)
            advertiser.startAdvertising(
                // Low power (once a second) is too rare: a Galaxy Tab S6 Lite on Wi-Fi hears about one in ten and found nobody.
                AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_BALANCED)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).build(),
                AdvertiseData.Builder().addServiceData(SERVICE, bluetoothTag(id, now) + byteArrayOf((psm shr 8).toByte(), psm.toByte())).build(),
                announcement)
        }.onFailure { Log.w(TAG, "Not announced over Bluetooth", it) }
    }

    private val announcement = object : AdvertiseCallback() {
        override fun onStartFailure(error: Int) { Log.w(TAG, "Not announced over Bluetooth: $error") }
    }

    // ---- Finding a linked device ----

    /** One search at a time: Android stops apps that start many. Blocks for up to [SEARCH_SECONDS]. */
    @Synchronized private fun search(peer: Peer): ScanResult? {
        val scanner = adapter?.takeIf { it.isEnabled }?.bluetoothLeScanner ?: return null
        val found = CompletableFuture<ScanResult?>()
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, result: ScanResult) { found.complete(result) }
            override fun onScanFailed(error: Int) { Log.w(TAG, "Can't search over Bluetooth: $error"); found.complete(null) }
        }
        val now = System.currentTimeMillis()
        val mask = ByteArray(8) { if (it < 6) -1 else 0 } // the tag, whatever the channel is
        // The other clock may be a little off.
        val filters = listOf(now, now - HOUR, now + HOUR).map {
            ScanFilter.Builder().setServiceData(SERVICE, bluetoothTag(peer.id, it) + ByteArray(2), mask).build()
        }
        scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        try {
            return runCatching { found.get(SEARCH_SECONDS, TimeUnit.SECONDS) }.getOrNull()
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
    }

    private fun connect(peer: Peer): RawLink? {
        val result = search(peer) ?: return null
        val data = result.scanRecord?.getServiceData(SERVICE)?.takeIf { it.size == 8 } ?: return null
        val socket = result.device.createInsecureL2capChannel((data[6].toInt() and 0xFF shl 8) or (data[7].toInt() and 0xFF))
        try {
            socket.connect()
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw e
        }
        return socket.raw()
    }

    private fun BluetoothSocket.raw() = RawLink(inputStream, outputStream, this)

    companion object {
        private const val TAG = "LunaConnect"
        private const val SEARCH_SECONDS = 15L
        private val SERVICE = ParcelUuid.fromString("7f3c9a52-1d64-4a7e-9b0d-6c756e614c4b")

        /** What the user still has to allow for the Bluetooth fallback; empty where it can't work. */
        fun missingPermissions(context: Context): List<String> = when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE) -> emptyList()
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
            else -> listOf(Manifest.permission.ACCESS_FINE_LOCATION) // finding devices counts as location there
        }.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
    }
}
