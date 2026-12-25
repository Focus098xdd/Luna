package com.example.luna.feature.link

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import java.io.DataInputStream
import java.util.concurrent.Executors
import org.json.JSONObject

/** A linked device's screen, seen and controlled from here. Use it from the main thread; [Listener] runs there too. */
class RemoteScreen internal constructor(private val listener: Listener) {
    interface Listener {
        fun onPicture(picture: Bitmap)
        /** It's over; OK when it was shown and then ended. */
        fun onEnd(result: LinkResult)
    }

    private val main = Handler(Looper.getMainLooper())
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "luna-link-control").apply { isDaemon = true } }
    @Volatile private var connection: LinkConnection? = null
    @Volatile private var closed = false
    @Volatile private var next: Bitmap? = null

    /** Shows what arrives until either side ends it. Not on the main thread. */
    internal fun show(connection: LinkConnection) {
        this.connection = connection
        val input = DataInputStream(connection.input)
        try {
            while (!closed) {
                val length = input.readInt()
                require(length in 0..MAX_PICTURE) { "not a picture" }
                if (length == 0) continue
                val bytes = ByteArray(length).also(input::readFully)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, length, bounds)
                require(bounds.outWidth in 1..MAX_SIDE && bounds.outHeight in 1..MAX_SIDE) { "not a picture" }
                next = BitmapFactory.decodeByteArray(bytes, 0, length) ?: continue
                main.post { next?.let { next = null; if (!closed) listener.onPicture(it) } } // only the newest
            }
        } catch (e: java.io.IOException) {
            // Ended there, or the link broke.
        }
    }

    internal fun ended(result: LinkResult) {
        sender.shutdown()
        if (!closed) listener.onEnd(result)
    }

    fun gesture(strokes: List<RemoteStroke>) = send(RemoteStroke.write(strokes))

    /** "back", "home" or "recents". */
    fun button(name: String) = send(JSONObject().put("button", name))

    private fun send(message: JSONObject) {
        val to = connection ?: return
        if (!sender.isShutdown) sender.execute { runCatching { to.send(message) } }
    }

    fun close() {
        closed = true
        if (!sender.isShutdown) sender.execute { connection?.close() }
    }

    private companion object {
        const val MAX_PICTURE = 8 shl 20
        const val MAX_SIDE = 4096
    }
}
