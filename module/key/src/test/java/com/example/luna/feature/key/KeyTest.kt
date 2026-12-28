package com.example.luna.feature.key

import android.view.KeyEvent
import com.example.luna.feature.key.Gesture.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyTest {
    private val done = mutableListOf<Gesture>()

    /** Plays "down at, up at, down at, …" and lets the time in between pass as Android would. */
    private fun play(most: Int, vararg times: Long): List<Gesture> {
        done.clear()
        val presses = Presses(most, 300, 500) { done += it }
        fun pass(until: Long) {
            while (true) presses.check(presses.due?.takeIf { it <= until } ?: return)
        }
        times.forEachIndexed { i, time ->
            pass(time)
            if (i % 2 == 0) presses.down(time) else presses.up(time)
        }
        val atOnce = done.toList()
        pass(Long.MAX_VALUE)
        wasAtOnce = atOnce == done
        return done
    }

    private var wasAtOnce = false

    @Test fun pressesAreCounted() {
        assertEquals(listOf(PRESS), play(3, 0, 80))
        assertEquals(listOf(DOUBLE), play(3, 0, 80, 200, 280))
        assertEquals(listOf(TRIPLE), play(3, 0, 80, 200, 280, 400, 480))
        assertEquals("too slow for a double press", listOf(PRESS, PRESS), play(3, 0, 80, 500, 580))
    }

    @Test fun nothingWaitsLongerThanItMust() {
        play(1, 0, 80)
        assertEquals(listOf(PRESS), done)
        assertEquals(true, wasAtOnce)
        play(2, 0, 80, 200, 280)
        assertEquals(listOf(DOUBLE), done)
        assertEquals(true, wasAtOnce)
        play(2, 0, 80)
        assertEquals("another press could follow", false, wasAtOnce)
        assertEquals("only holding is bound", listOf(PRESS), play(0, 0, 80))
    }

    @Test fun holdingIsNoPress() {
        assertEquals(listOf(HOLD), play(1, 0, 900))
        assertEquals("pressed, then held", listOf(PRESS, HOLD), play(3, 0, 80, 200, 1500))
        assertEquals(listOf(HOLD, PRESS), play(1, 0, 900, 1000, 1080))
    }

    @Test fun aPressBeforeTheDeviceSleptStaysAlone() {
        val presses = Presses(2, 300, 500) { done += it }
        presses.down(0)
        presses.up(80)
        presses.down(600_000)
        assertEquals(listOf(PRESS), done)
        presses.up(600_080)
        presses.check(600_380)
        assertEquals(listOf(PRESS, PRESS), done)
    }

    @Test fun aCancelledPressIsForgotten() {
        val presses = Presses(1, 300, 500) { done += it }
        presses.down(0)
        presses.cancel()
        presses.up(80)
        presses.check(1000)
        assertEquals(emptyList<Gesture>(), done)
        assertNull(presses.due)
    }

    @Test fun findsTheButtonsAmongTheDevices() {
        val phone = """
            add device 1: /dev/input/event5
              name:     "touch"
              events:
                KEY (0001): KEY_POWER             KEY_WAKEUP            BTN_TOUCH
                ABS (0003): ABS_MT_SLOT           : value 0, min 0, max 9, fuzz 0, flat 0, resolution 0
            add device 2: /dev/input/event3
              name:     "gpio-keys"
              events:
                KEY (0001): KEY_VOLUMEUP
            add device 3: /dev/input/event2
              name:     "headset"
              events:
                KEY (0001): KEY_MEDIA             KEY_VOLUMEUP_X
            add device 4: /dev/input/event0
              name:     "pmic_pwrkey_resin"
              events:
                KEY (0001): KEY_VOLUMEDOWN        KEY_POWER
        """.trimIndent()
        assertEquals(listOf("/dev/input/event3", "/dev/input/event0"), RawKeys.devices(phone))
        assertEquals("no power button to read", emptyList<String>(), RawKeys.devices(phone.substringBefore("add device 4")))
        assertEquals(emptyList<String>(), RawKeys.devices("could not open /dev/input/event0, Permission denied"))
    }

    @Test fun readsWhatGeteventWrites() {
        assertEquals(KeyEvent.KEYCODE_POWER to true, RawKeys.key("EV_KEY       KEY_POWER            DOWN                "))
        assertEquals(KeyEvent.KEYCODE_VOLUME_UP to false, RawKeys.key("/dev/input/event3: EV_KEY       KEY_VOLUMEUP         UP"))
        assertNull(RawKeys.key("EV_SYN       SYN_REPORT           00000000"))
        assertNull(RawKeys.key("EV_KEY       KEY_POWER            REPEAT"))
        assertNull(RawKeys.key("EV_KEY       KEY_CAMERA           DOWN"))
    }
}
