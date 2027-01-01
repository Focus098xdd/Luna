package com.example.luna.common

/**
 * Inter-module events routed by the app shell. Feature modules publish to this
 * bus; the shell dispatches to interested modules. Keeps modules decoupled.
 */
sealed class LunaEvent {
    data object AppStarted : LunaEvent()
    data object AppBackgrounded : LunaEvent()
    data object AppForegrounded : LunaEvent()

    /** A peer was discovered or trusted. Carried by LunaConnect. */
    data class PeerTrusted(val peer: Peer) : LunaEvent()

    /** An ongoing activity started/stopped. Carried by LunaDynamicIsland. */
    data class ActivityStateChanged(val active: Boolean) : LunaEvent()

    /** A quick action was triggered. Carried by LunaControlCenter. */
    data class QuickActionTriggered(val actionId: String) : LunaEvent()
}
