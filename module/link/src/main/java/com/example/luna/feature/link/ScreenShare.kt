package com.example.luna.feature.link

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Log
import android.view.Display
import android.widget.Toast
import androidx.core.content.IntentCompat
import com.example.luna.common.Peer
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Does on this device what a linked one asks for: Luna's accessibility service. */
interface RemoteInput {
    fun gesture(strokes: List<RemoteStroke>)
    /** [name]: "back", "home" or "recents". */
    fun button(name: String)
}

/**
 * This device's screen, shown to a linked one: Android asks the user every time, then each changed picture
 * goes out as a JPEG (length, bytes; length 0 when nothing changed for a while) and gestures come back.
 *
 * shortcut: single pictures, about 15 a second and without sound; use a video codec if that isn't smooth enough.
 */
internal object ScreenShare {
    private const val TAG = "LunaConnect"
    private const val LONG_SIDE = 1280
    private const val QUALITY = 60
    private const val FRAME_MILLIS = 66L
    private const val QUIET_SECONDS = 2L

    private val busy = AtomicBoolean()
    private var answer: CompletableFuture<MediaProjection?>? = null
    @Volatile private var ending: (() -> Unit)? = null

    /** See [LinkHost.shareScreen]. */
    fun run(context: Context, peer: Peer, connection: LinkConnection, input: RemoteInput, begin: () -> Unit): Boolean {
        if (context.getSystemService(KeyguardManager::class.java).isKeyguardLocked || !busy.compareAndSet(false, true)) return false
        try {
            val projection = ask(context, peer) ?: return false
            try {
                begin()
                send(context, projection, connection, input)
            } finally {
                runCatching { projection.stop() }
            }
            return true
        } finally {
            ending = null
            context.stopService(Intent(context, ScreenShareService::class.java))
            busy.set(false)
        }
    }

    /** Ends what is shown now. */
    fun stop() { ending?.invoke() }

    fun answer(projection: MediaProjection?) { synchronized(this) { answer }?.complete(projection) }

    private fun ask(context: Context, peer: Peer): MediaProjection? {
        val question = CompletableFuture<MediaProjection?>()
        synchronized(this) { answer = question }
        context.startActivity(Intent(context, ScreenConsentActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION).putExtra(EXTRA_NAME, peer.name))
        // Less than the other device waits, so a late yes never starts a session nobody watches.
        val projection = runCatching { question.get(LinkNode.ANSWER_TIMEOUT - 5_000L, TimeUnit.MILLISECONDS) }.getOrNull()
        synchronized(this) { answer = null }
        if (projection == null) question.whenComplete { late, _ -> late?.stop() }
        return projection
    }

    private fun send(context: Context, projection: MediaProjection, connection: LinkConnection, input: RemoteInput) {
        val worker = HandlerThread("luna-link-screen").apply { start() }
        val handler = Handler(worker.looper)
        val ready = Semaphore(0)
        val ended = AtomicBoolean()
        val end = { ended.set(true); ready.release() }
        ending = end
        projection.registerCallback(object : MediaProjection.Callback() { override fun onStop() = end() }, handler)
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        fun reader(size: Point) = ImageReader.newInstance(size.x, size.y, PixelFormat.RGBA_8888, 2)
            .apply { setOnImageAvailableListener({ ready.release() }, handler) }

        var size = pictureSize(display)
        var reader = reader(size)
        val screen = checkNotNull(projection.createVirtualDisplay("LunaConnect", size.x, size.y, context.resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler))
        try {
            connection.setTimeout(0) // no touch for hours is fine; a dead link shows when sending
            thread(name = "luna-link-touch", isDaemon = true) {
                try {
                    while (!ended.get()) {
                        val message = connection.input.readMessage()
                        RemoteStroke.read(message)?.let(input::gesture)
                        message.optString("button").ifEmpty { null }?.let(input::button)
                    }
                } catch (e: Exception) {
                    end() // the other device hung up
                }
            }
            val output = DataOutputStream(connection.output.buffered(64 * 1024))
            val jpeg = ByteArrayOutputStream()
            var padded: Bitmap? = null // kept: a new one for every picture is megabytes a second
            while (true) {
                val changed = ready.tryAcquire(QUIET_SECONDS, TimeUnit.SECONDS)
                if (ended.get()) return
                ready.drainPermits()
                val now = pictureSize(display)
                if (now != size) { // turned: the picture turns with it
                    size = now
                    val old = reader
                    reader = reader(size)
                    screen.resize(size.x, size.y, context.resources.displayMetrics.densityDpi)
                    screen.surface = reader.surface
                    old.close()
                    continue
                }
                jpeg.reset()
                if (changed) reader.acquireLatestImage()?.use { image ->
                    val plane = image.planes[0]
                    val stride = plane.rowStride / plane.pixelStride
                    val whole = padded?.takeIf { it.width == stride && it.height == image.height }
                        ?: Bitmap.createBitmap(stride, image.height, Bitmap.Config.ARGB_8888).also { padded = it }
                    whole.copyPixelsFromBuffer(plane.buffer)
                    val picture = if (stride == image.width) whole else Bitmap.createBitmap(whole, 0, 0, image.width, image.height)
                    picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, jpeg)
                    if (picture !== whole) picture.recycle()
                }
                output.writeInt(jpeg.size())
                jpeg.writeTo(output)
                output.flush()
                if (changed) Thread.sleep(FRAME_MILLIS)
            }
        } finally {
            Log.i(TAG, "Screen no longer shown")
            screen.release()
            reader.close()
            worker.quitSafely()
        }
    }

    @Suppress("DEPRECATION") // the whole screen, bars included
    private fun pictureSize(display: Display): Point {
        val size = Point().also(display::getRealSize)
        val scale = minOf(1f, LONG_SIDE / maxOf(size.x, size.y).toFloat())
        return Point((size.x * scale).toInt() and -2, (size.y * scale).toInt() and -2)
    }

    const val EXTRA_NAME = "name"
}

/** Says who asks, and lets Android ask whether the screen may be shown. */
class ScreenConsentActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (state != null) return
        Toast.makeText(this, getString(R.string.link_screen_asks, intent.getStringExtra(ScreenShare.EXTRA_NAME)), Toast.LENGTH_LONG).show()
        val manager = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION") startActivityForResult(
            if (Build.VERSION.SDK_INT >= 34) manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
            else manager.createScreenCaptureIntent(), 1)
    }

    @Deprecated("a plain Activity has no other way to get a result")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (result == RESULT_OK && data != null) {
            startForegroundService(Intent(this, ScreenShareService::class.java)
                .putExtra(ScreenShareService.EXTRA_CONSENT, data).putExtra(ScreenShare.EXTRA_NAME, intent.getStringExtra(ScreenShare.EXTRA_NAME)))
        } else {
            ScreenShare.answer(null)
        }
        finish()
    }
}

/** Android shows a screen only while a service says so in a notification. */
class ScreenShareService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notifications = getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.link_screen_channel), NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(getString(R.string.link_screen_shown, intent?.getStringExtra(ScreenShare.EXTRA_NAME))).build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(ID, notification)
            val consent = IntentCompat.getParcelableExtra(intent!!, EXTRA_CONSENT, Intent::class.java)!!
            ScreenShare.answer(getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, consent))
        } catch (e: Exception) {
            Log.w("LunaConnect", "Can't show the screen", e)
            ScreenShare.answer(null)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        const val EXTRA_CONSENT = "consent"
        private const val CHANNEL = "luna-link-screen"
        private const val ID = 48621
    }
}
