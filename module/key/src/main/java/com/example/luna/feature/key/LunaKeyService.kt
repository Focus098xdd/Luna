package com.example.luna.feature.key

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import java.util.function.IntConsumer

/**
 * LunaKeyService: gives the device's buttons something else to do. It runs inside Luna's accessibility service, which
 * hands it the keys ([onKey]) and does what a button is bound to ([KeyHost.perform]).
 *
 * Android never shows accessibility services the power button. That one is read as a shell ([RawKeys]): Luna notices it,
 * but only LunaCamera, where it is the shutter ([SHUTTER]), keeps Android from reacting. Without root and Shizuku only the screen, going off and at once on again, tells of two presses.
 *
 * A button is its Android key code, or its negative scan code if Android has no name for it. Main thread only.
 */
@SuppressLint("StaticFieldLeak") // the host is let go in stop()
object LunaKeyService {
    const val POWER = KeyEvent.KEYCODE_POWER
    /** What [KeyHost.perform] gets for the power button in LunaCamera. */
    const val SHUTTER = "SHUTTER"
    private const val PREFS = "luna_keys"
    private const val KEY_ON = "on"
    private const val KEY_ADDED = "added"
    private const val KEY_SHUTTER = "shutter"
    /** Between two presses that belong together, in milliseconds like the rest; Android's own double press allows as much. */
    private const val GAP = 300L
    private const val HOLD = 500L
    private const val VOLUME_EVERY = 80L

    private val main = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var host: KeyHost? = null
    private var raw: RawKeys? = null
    private var learner: IntConsumer? = null
    private val pressed = HashSet<Int>()
    /** Volume buttons that are down according to [RawKeys]: with the power button they mean a screenshot, for example. */
    private val rawVolume = HashSet<Int>()
    private var isCamera = false
    private var isHeld = false
    private var bound = emptyMap<Int, Button>()
    private var screenOff = 0L
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> refresh() }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                screenOff = SystemClock.elapsedRealtime()
                for (code in pressed - POWER) bound[code]?.cancel() // Android doesn't tell any more when these are let go
                pressed.retainAll(setOf(POWER))
            } else if (raw?.isReading != true && SystemClock.elapsedRealtime() - screenOff <= GAP) {
                if (POWER in bound) action(context, POWER, Gesture.DOUBLE)?.let { host?.perform(it) }
            }
        }
    }

    // ---- Settings ----

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic fun isOn(context: Context) = prefs(context).getBoolean(KEY_ON, false)

    @JvmStatic fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON, on).apply()

    /** Whether the power button takes photos in LunaCamera. */
    @JvmStatic fun isShutter(context: Context) = prefs(context).getBoolean(KEY_SHUTTER, true)

    @JvmStatic fun setShutter(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_SHUTTER, on).apply()

    /** What this does, or null: what Android does. */
    @JvmStatic fun action(context: Context, button: Int, gesture: Gesture): String? =
        prefs(context).getString("$button:${gesture.id}", null)

    /** @param action null for what Android does */
    @JvmStatic fun bind(context: Context, button: Int, gesture: Gesture, action: String?) =
        prefs(context).edit().putString("$button:${gesture.id}", action).apply() // null removes it

    /** Power and volume, then those the user added. */
    @JvmStatic fun buttons(context: Context): List<Int> =
        listOf(POWER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN) + added(context).map { it.toInt() }.sorted()

    private fun added(context: Context): Set<String> = prefs(context).getStringSet(KEY_ADDED, null).orEmpty()

    @JvmStatic fun add(context: Context, button: Int) {
        if (button !in buttons(context)) prefs(context).edit().putStringSet(KEY_ADDED, added(context) + button.toString()).apply()
    }

    @JvmStatic fun remove(context: Context, button: Int) {
        val edit = prefs(context).edit().putStringSet(KEY_ADDED, added(context) - button.toString())
        for (each in Gesture.entries) edit.remove("$button:${each.id}")
        edit.apply()
    }

    /** Tells the next button that is pressed, which then does nothing else; null stops waiting. */
    @JvmStatic fun learn(found: IntConsumer?) {
        learner = found
        refresh()
    }

    /** It runs, so buttons can be bound and learned. */
    @JvmStatic val isRunning: Boolean get() = host != null

    // ---- In the accessibility service ----

    @JvmStatic fun start(service: Context, host: KeyHost) {
        stop() // Android may start the new service before it ends the old one
        context = service
        this.host = host
        prefs(service).registerOnSharedPreferenceChangeListener(changed)
        service.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        refresh()
    }

    /** LunaCamera came to the front, or left it. The volume buttons go to it as they are: it zooms with them. */
    @JvmStatic fun setCamera(inFront: Boolean) {
        if (inFront == isCamera) return
        isCamera = inFront
        refresh()
    }

    /** Only while [RawKeys] gets the button may Android not: else nobody would. */
    private fun hold() {
        val wanted = raw?.isReading == true && bound[POWER]?.actions?.get(Gesture.PRESS) == SHUTTER
        if (wanted == isHeld) return
        isHeld = wanted
        host?.holdPower(wanted)
    }

    @JvmStatic fun stop() {
        val service = context ?: return
        prefs(service).unregisterOnSharedPreferenceChangeListener(changed)
        service.unregisterReceiver(screen)
        forget()
        raw?.close()
        raw = null
        hold()
        learner = null
        isCamera = false
        context = null
        host = null
    }

    /** Takes over the settings. Also call it when root or Shizuku may have become available. */
    @JvmStatic fun refresh() {
        val context = context ?: return
        val host = host ?: return
        forget()
        if (isOn(context)) {
            bound = buttons(context).filter { it == POWER || !isCamera }.associateWith { button ->
                if (isCamera && isShutter(context) && host.canHoldPower) mapOf(Gesture.PRESS to SHUTTER)
                else Gesture.entries.mapNotNull { gesture -> action(context, button, gesture)?.let { gesture to it } }.toMap()
            }.filterValues { it.isNotEmpty() }.mapValues { (button, actions) -> Button(button, actions) }
        }
        host.filterKeys(learner != null || bound.keys.any { it != POWER })
        // For the shutter it reads all the time: starting takes a second or more, and it costs nothing until a button is pressed.
        if (POWER !in bound && !(isOn(context) && isShutter(context) && host.canHoldPower)) {
            raw?.close()
            raw = null
        } else if (raw == null) {
            raw = RawKeys(host, ::onRaw) {
                if (raw?.isOver == true) {
                    raw = null
                    pressed -= POWER
                    rawVolume.clear()
                }
                hold()
            }.also { it.start() }
        }
        hold()
    }

    private fun forget() {
        for (each in bound.values) each.cancel()
        bound = emptyMap()
        pressed.clear()
        rawVolume.clear()
    }

    /** @return whether nobody else gets this key */
    @JvmStatic fun onKey(event: KeyEvent): Boolean {
        val code = if (event.keyCode != KeyEvent.KEYCODE_UNKNOWN) event.keyCode else -event.scanCode
        val isDown = event.action == KeyEvent.ACTION_DOWN
        learner?.let {
            if (isDown) {
                learn(null)
                it.accept(code)
            }
            return true
        }
        if (event.repeatCount == 0) press(code, isDown)
        return bound[code]?.stops == true
    }

    private fun onRaw(code: Int, isDown: Boolean) {
        when {
            code == POWER -> press(code, isDown)
            isDown -> rawVolume += code
            else -> rawVolume -= code
        }
        if (POWER in pressed && rawVolume.isNotEmpty()) bound[POWER]?.cancel()
    }

    private fun press(code: Int, isDown: Boolean) {
        if (isDown) pressed += code else pressed -= code
        when {
            pressed.size > 1 -> for (each in bound.values) each.cancel() // several at once mean something of their own
            isDown -> bound[code]?.down()
            else -> bound[code]?.up()
        }
    }

    /** One button with something bound to it. */
    private class Button(code: Int, val actions: Map<Gesture, String>) {
        private val volume = when (code) {
            KeyEvent.KEYCODE_VOLUME_UP -> AudioManager.ADJUST_RAISE
            KeyEvent.KEYCODE_VOLUME_DOWN -> AudioManager.ADJUST_LOWER
            else -> 0
        }

        /**
         * Android doesn't get it. The volume is changed here instead when it turns out that nothing is bound to what was
         * done; other buttons can't be made up for, so they are only kept if a press has something else to do.
         */
        val stops = volume != 0 || Gesture.PRESS in actions
        private val most = Gesture.entries.indexOfLast { it != Gesture.HOLD && it in actions } + 1
        private val presses = Presses(most, GAP, HOLD, ::done)
        private val check = Runnable {
            presses.check(SystemClock.elapsedRealtime())
            schedule()
        }
        private val changeVolume = object : Runnable {
            override fun run() {
                changeVolume()
                main.postDelayed(this, VOLUME_EVERY)
            }
        }

        fun down() {
            presses.down(SystemClock.elapsedRealtime())
            schedule()
        }

        fun up() {
            main.removeCallbacks(changeVolume)
            presses.up(SystemClock.elapsedRealtime())
            schedule()
        }

        fun cancel() {
            main.removeCallbacks(changeVolume)
            presses.cancel()
            schedule()
        }

        private fun schedule() {
            main.removeCallbacks(check)
            presses.due?.let { main.postDelayed(check, it - SystemClock.elapsedRealtime()) }
        }

        private fun done(gesture: Gesture) {
            val action = actions[gesture]
            when {
                action != null -> host?.perform(action)
                volume == 0 -> Unit
                gesture == Gesture.HOLD -> changeVolume.run()
                else -> repeat(gesture.ordinal + 1) { changeVolume() }
            }
        }

        /** Of what is heard now: music, a call or the ringtone. */
        private fun changeVolume() {
            context?.getSystemService(AudioManager::class.java)?.adjustVolume(volume, AudioManager.FLAG_SHOW_UI)
        }
    }
}
