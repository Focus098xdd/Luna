package com.example.luna.feature.key

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import java.io.Closeable

/**
 * The power and volume buttons as the kernel reports them, read with Android's getevent. That needs the rights of a
 * shell, works while the screen is off too, and can't keep Android from reacting.
 */
internal class RawKeys(private val host: KeyHost, private val onKey: (Int, Boolean) -> Unit, private val onEnd: () -> Unit) : Closeable {
    private val main = Handler(Looper.getMainLooper())
    private var stream: Closeable? = null
    private var isClosed = false

    /** It gets the power button; until then, or without the rights, it doesn't. */
    var isReading = false
        private set

    fun start() {
        val list = StringBuffer()
        stream = host.stream("getevent -pl", { list.append(it).append('\n') }) {
            if (!isClosed) read(devices(list.toString()))
        }
    }

    private fun read(devices: List<String>) {
        if (devices.isEmpty()) return end()
        isReading = true
        val command = devices.singleOrNull()?.let { "exec getevent -lq $it" }
            ?: devices.joinToString(" ", postfix = " wait") { "getevent -lq $it &" }
        stream = host.stream(command, { line ->
            key(line)?.let { (code, isDown) -> main.post { if (!isClosed) onKey(code, isDown) } }
        }) { if (!isClosed) end() }
    }

    private fun end() {
        close()
        onEnd()
    }

    override fun close() {
        isClosed = true
        isReading = false
        stream?.close()
    }

    companion object {
        private val CODES = mapOf(
            "KEY_POWER" to KeyEvent.KEYCODE_POWER,
            "KEY_VOLUMEUP" to KeyEvent.KEYCODE_VOLUME_UP,
            "KEY_VOLUMEDOWN" to KeyEvent.KEYCODE_VOLUME_DOWN,
        )
        private val DEVICE = Regex("""add device \d+: (/dev/input/\w+)""")
        private val KEY = Regex("""\b(KEY_\w+)\s+(DOWN|UP)\b""")

        /** The devices with these buttons in what "getevent -pl" writes. Touchscreens that claim a power button only wake with it. */
        fun devices(list: String): List<String> {
            val starts = DEVICE.findAll(list).toList()
            val found = starts.mapIndexed { i, start ->
                start.groupValues[1] to list.substring(start.range.last + 1, starts.getOrNull(i + 1)?.range?.first ?: list.length)
            }.filter { (_, about) -> "ABS_MT_" !in about && about.split(Regex("\\s+")).any { it in CODES } }
            return if (found.any { (_, about) -> "KEY_POWER" in about }) found.map { it.first } else emptyList()
        }

        /** A line of "getevent -l": which button, and whether it went down. */
        fun key(line: String): Pair<Int, Boolean>? {
            val (name, state) = KEY.find(line)?.destructured ?: return null
            return (CODES[name] ?: return null) to (state == "DOWN")
        }
    }
}
