package com.example.luna.feature.apple

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.jqssun.airplay.bridge.LogListener
import io.github.jqssun.airplay.bridge.NativeBridge
import io.github.jqssun.airplay.bridge.RaopCallbackHandler
import io.github.jqssun.airplay.discovery.MdnsService
import io.github.jqssun.airplay.discovery.NsdServiceManager
import io.github.jqssun.airplay.renderer.VideoRenderer
import java.io.File
import java.security.SecureRandom
import kotlin.math.pow

/**
 * The AirPlay receiver: while it runs, iPhones, iPads and Macs on the same network can mirror their
 * screen to this device ([AirPlayActivity] shows it) or play sound on it. The protocol is UxPlay's,
 * through the native part of android-airplay-server (see the module's README).
 */
class AirPlayService : Service(), RaopCallbackHandler, LogListener {
    val video = VideoRenderer(this)

    /** The code to type on the sender, while one is asked for. */
    @Volatile var code: String? = null
        private set
    @Volatile var mirroring = false
        private set
    /** Width divided by height of the mirrored screen. */
    @Volatile var aspect = 0f
        private set

    private val main = Handler(Looper.getMainLooper())
    private val nsd by lazy { NsdServiceManager(this) }
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "luna:airplay")
            .apply { setReferenceCounted(false) }
    }
    private var handle = 0L
    private var name = ""
    private var connections = 0
    private var volumeDb = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_TURN_OFF) ApplePrefs.set(this, ApplePrefs.AIRPLAY, false)
        if (handle == 0L) name = ApplePrefs.airPlayName(this) // a running server keeps the name it announced
        createChannel()
        ServiceCompat.startForeground(this, NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        val ready = ApplePrefs.isOn(this, ApplePrefs.AIRPLAY) && (handle != 0L || startServer())
        if (!ready) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        notifyListeners()
        return START_STICKY
    }

    override fun onDestroy() {
        running = null
        stopServer()
        notifyListeners()
        super.onDestroy()
    }

    private fun startServer(): Boolean {
        if (needsPermission(this)) return false
        try {
            val audio = getSystemService(AudioManager::class.java)
            NativeBridge.nativeSetDefaultStreamValues(
                audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 0,
                audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0)
            handle = NativeBridge.nativeInit(this, deviceId(), name, File(noBackupFilesDir, "airplay.pem").path,
                true, ApplePrefs.isOn(this, ApplePrefs.AIRPLAY_CODE))
        } catch (e: LinkageError) {
            Log.e(TAG, "No AirPlay on this processor", e)
        }
        if (handle == 0L) return false

        val (width, height) = displaySize()
        NativeBridge.nativeSetH265Enabled(handle, video.selectDecoders(width, height, FPS, null))
        NativeBridge.nativeSetCodecs(handle, hasDecoder("audio/alac"), true)
        NativeBridge.nativeSetHlsEnabled(handle, false)
        NativeBridge.nativeSetFeature(handle, NativeBridge.FT_MIRROR, true)
        NativeBridge.nativeSetFeature(handle, NativeBridge.FT_AUDIO, true)
        NativeBridge.nativeSetPlist(handle, "maxFPS", FPS)
        NativeBridge.nativeServerAudioConfigure(handle, 0, 95, 0, false, false, true, true, false)
        advertiseSize()

        val port = NativeBridge.nativeStart(handle, PORT)
        if (port < 0) {
            stopServer()
            return false
        }
        nsd.acquireMulticastLock()
        nsd.register(listOf(
            MdnsService(NativeBridge.nativeGetRaopServiceName(handle) ?: name, "_raop._tcp", port,
                NativeBridge.nativeGetRaopTxtRecords(handle).orEmpty()),
            MdnsService(name, "_airplay._tcp", port, NativeBridge.nativeGetAirplayTxtRecords(handle).orEmpty())))
        return true
    }

    private fun stopServer() {
        nsd.release()
        if (handle != 0L) {
            NativeBridge.nativeStop(handle)
            NativeBridge.nativeDestroy(handle)
            handle = 0L
        }
        video.release()
        wakeLock.release()
        mirroring = false
        code = null
    }

    /** A made-up network address that stays the same, by which senders recognise this device. */
    private fun deviceId(): ByteArray {
        val file = File(noBackupFilesDir, "airplay.id")
        if (file.length() == 6L) return file.readBytes()
        val id = ByteArray(6).also(SecureRandom()::nextBytes)
        id[0] = ((id[0].toInt() and 0xF0) or 0x0A).toByte() // locally administered, unicast
        file.writeBytes(id)
        return id
    }

    private fun hasDecoder(mime: String) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
        !codec.isEncoder && codec.supportedTypes.any { it.equals(mime, ignoreCase = true) }
    }

    /** The whole screen in its current orientation; lying, for a car's screen. */
    private fun displaySize(): Pair<Int, Int> {
        val mode = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).mode
        val long = maxOf(mode.physicalWidth, mode.physicalHeight)
        val short = minOf(mode.physicalWidth, mode.physicalHeight)
        if (onCar) return long to short
        return if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) short to long else long to short
    }

    /** Tells senders the size to use from their next connection on. */
    private fun advertiseSize() {
        val (width, height) = displaySize()
        val (maxWidth, maxHeight) = video.maxResolution()
        NativeBridge.nativeSetDisplaySize(handle, minOf(width, maxWidth), minOf(height, maxHeight), FPS)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (handle != 0L) advertiseSize()
    }

    /** Shows the current state in the notification and on the AirPlay screen. */
    private fun changed(show: Boolean) = main.post {
        if (running != this) return@post
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
        notifyListeners()
        if (!show || onCar) return@post
        try {
            startActivity(Intent(this, AirPlayActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            Log.w(TAG, "Can't open the AirPlay screen; the notification does", e)
        }
    }

    private fun createChannel() = getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, getString(R.string.airplay_channel), NotificationManager.IMPORTANCE_LOW))

    private fun notification(): Notification {
        val shown = code
        val active = shown != null || mirroring
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setOngoing(true)
            .setContentTitle(when {
                shown != null -> getString(R.string.airplay_code, shown)
                mirroring -> getString(R.string.airplay_connected)
                else -> getString(R.string.airplay_ready)
            })
            .setContentText(when {
                shown != null -> getString(R.string.airplay_code_text)
                mirroring -> getString(R.string.airplay_open)
                else -> getString(R.string.airplay_ready_text, name)
            })
            .addAction(0, getString(R.string.airplay_turn_off), PendingIntent.getService(this, 0,
                Intent(this, AirPlayService::class.java).setAction(ACTION_TURN_OFF), PendingIntent.FLAG_IMMUTABLE))
        if (active) builder.setContentIntent(PendingIntent.getActivity(this, 0,
            Intent(this, AirPlayActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        return builder.build()
    }

    // ---- From the native server, on its threads ----

    override fun onDisplayPin(pin: String) {
        main.removeCallbacks(expireCode)
        main.postDelayed(expireCode, CODE_MS)
        code = pin
        changed(show = true)
    }

    /**
     * The sender hangs up after asking for a code and connects again once it is typed, so a closed
     * connection does not mean it gave up: the code stays until it is used or this runs.
     */
    private val expireCode = Runnable { clearCode() }

    private fun clearCode() {
        main.removeCallbacks(expireCode)
        if (code == null) return
        code = null
        changed(show = false)
    }

    override fun onVideoSize(srcW: Float, srcH: Float, w: Float, h: Float) {
        clearCode()
        if (w <= 0 || h <= 0) return
        video.setResolution(w.toInt(), h.toInt())
        aspect = w / h
        changed(show = false)
    }

    override fun onVideoData(data: ByteArray, ntpTimeNs: Long, isH265: Boolean) = video.feedFrame(data, ntpTimeNs, isH265)

    override fun onMirrorRunning(running: Boolean) {
        if (running) video.startSession() else video.stopSession()
        mirroring = running
        changed(show = running)
    }

    override fun onAudioFormat(ct: Int, spf: Int, usingScreen: Boolean) {
        clearCode()
        NativeBridge.nativeServerAudioStart(handle)
        NativeBridge.nativeServerAudioFormat(handle, ct, spf)
    }

    override fun onClientVolume(db: Float) {
        volumeDb = db
        NativeBridge.nativeServerAudioSetClientGain(handle, if (db <= -30f) 0f else 10f.pow(db / 20f))
    }

    override fun onClientVolumeQuery(): Float = volumeDb

    @Synchronized override fun onConnectionInit() {
        if (connections++ == 0) wakeLock.acquire()
    }

    @Synchronized override fun onConnectionDestroy() {
        connections = (connections - 1).coerceAtLeast(0)
        if (connections > 0) return
        NativeBridge.nativeServerAudioStop(handle)
        wakeLock.release()
    }

    override fun onLog(msg: String) {
        Log.i(TAG, msg)
    }

    // Not used: track details, remote control, and video sent as a link instead of a picture.
    override fun onAudioTeardown() = Unit
    override fun onConnectionReset(reason: Int) = Unit
    override fun onMetadata(data: ByteArray) = Unit
    override fun onCoverArt(data: ByteArray) = Unit
    override fun onProgress(start: Long, curr: Long, end: Long) = Unit
    override fun onDacpId(dacpId: String, activeRemote: String) = Unit
    override fun onVideoPlay(location: String, startPositionSeconds: Float) = Unit
    override fun onVideoScrub(positionSeconds: Float) = Unit
    override fun onVideoRate(rate: Float) = Unit
    override fun onVideoStop() = Unit
    override fun onVideoSessionPoll() = Unit

    companion object {
        private const val TAG = "LunaAirPlay"
        private const val CHANNEL = "luna_airplay"
        private const val NOTIFICATION = 7100
        private const val PORT = 7000
        private const val FPS = 60
        private const val CODE_MS = 120_000L
        private const val ACTION_TURN_OFF = "com.example.luna.feature.apple.AIRPLAY_OFF"

        /** The running receiver, or null. Main thread. */
        var running: AirPlayService? = null
            private set

        /** The car's screen shows the picture (Luna Auto), so [AirPlayActivity] stays away. Main thread. */
        var onCar = false
            set(on) {
                if (field == on) return
                field = on
                running?.run { if (handle != 0L) advertiseSize() }
                notifyListeners()
            }

        private val listeners = LinkedHashSet<Runnable>()

        /** [listener] runs on the main thread when the receiver starts or stops, or its code, mirroring or [onCar] changes. */
        fun addListener(listener: Runnable) { listeners += listener }

        fun removeListener(listener: Runnable) { listeners -= listener }

        private fun notifyListeners() = listeners.toList().forEach(Runnable::run)

        /** Android 17 asks before an app may use the local network. */
        @JvmStatic fun needsPermission(context: Context) = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

        /** Starts or stops the receiver, as the setting says. */
        @JvmStatic fun sync(context: Context) {
            val intent = Intent(context, AirPlayService::class.java)
            if (!ApplePrefs.isOn(context, ApplePrefs.AIRPLAY)) {
                context.stopService(intent)
                return
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) { // Luna isn't on screen; the next start of the home screen tries again
                Log.w(TAG, "Can't start AirPlay from the background", e)
            }
        }
    }
}
