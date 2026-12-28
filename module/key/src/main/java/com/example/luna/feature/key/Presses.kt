package com.example.luna.feature.key

/** What is done with a button. The ids are saved: don't change them. */
enum class Gesture(internal val id: String) { PRESS("1"), DOUBLE("2"), TRIPLE("3"), HOLD("hold") }

/**
 * Tells pressing one button once, twice and three times and holding it apart. It has no clock of its own: call [check]
 * when [due] has come. Times are in milliseconds.
 *
 * @param most as many presses as mean something; after these it doesn't wait for another one
 */
internal class Presses(private val most: Int, private val gap: Long, private val hold: Long, private val done: (Gesture) -> Unit) {
    private var count = 0
    private var isDown = false

    /** When [check] is wanted, or null. */
    var due: Long? = null
        private set

    fun down(now: Long) {
        check(now) // the device may have slept through it
        isDown = true
        due = now + hold
    }

    fun up(now: Long) {
        if (!isDown) return // it was held, or another button was pressed with it
        isDown = false
        count++
        if (count >= most) finish() else due = now + gap
    }

    fun check(now: Long) {
        if (now < (due ?: return)) return
        val held = isDown
        finish()
        if (held) done(Gesture.HOLD)
    }

    fun cancel() {
        count = 0
        isDown = false
        due = null
    }

    private fun finish() {
        val presses = count
        cancel()
        if (presses > 0) done(Gesture.entries[presses - 1])
    }
}
