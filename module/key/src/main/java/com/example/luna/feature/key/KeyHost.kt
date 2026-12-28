package com.example.luna.feature.key

import java.io.Closeable
import java.util.function.Consumer

/** What [LunaKeyService] needs from the accessibility service it runs in. */
interface KeyHost {
    /** Does what a button is bound to; the app gives the actions their names. */
    fun perform(action: String)

    /** Whether Android should send the keys here before anyone else gets them. */
    fun filterKeys(on: Boolean)

    /** Whether [holdPower] can work here. */
    val canHoldPower: Boolean

    /**
     * Keeps Android from doing its own with a press of the power button, which would switch the screen off, or lets it
     * again. Nothing else may leave it held: the button would seem dead.
     */
    fun holdPower(on: Boolean)

    /**
     * Runs a command that goes on, as root or through Shizuku. [line] is called on another thread, [ended] on the main
     * thread and later: when it is over, which is soon without either.
     */
    fun stream(command: String, line: Consumer<String>, ended: Runnable): Closeable
}
