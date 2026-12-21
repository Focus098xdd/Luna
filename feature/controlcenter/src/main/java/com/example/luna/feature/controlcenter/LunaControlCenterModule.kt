package com.example.luna.feature.controlcenter

import android.content.Context
import com.example.luna.common.*

/**
 * LunaControlCenter — custom notification feed & quick actions.
 *
 * Reads posted notifications only after the user grants Notification Access.
 * Quick actions call public Android APIs where available; unsupported
 * controls remain optional.
 */
class LunaControlCenterModule(private val context: Context) : com.example.luna.common.LunaModuleApi {

    override val moduleId: String = "luna-controlcenter"
    override val moduleName: String = "LunaControlCenter"

    private val reader = NotificationReader(context)
    private val feed = NotificationFeed(reader)
    private val dispatcher = QuickActionDispatcher(context)

    override fun initialize() {
        // Frame: listener registered via manifest; user grants access in Settings.
    }

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus {
        // Frame: Notification Access grant is a runtime Settings concern.
        // The shell should check Settings.Secure.ENABLED_NOTIFICATION_LISTENERS
        // before routing notification feed events to this module.
        return ModuleStatus.Available
    }

    override fun shutdown() {
        reader.release()
    }

    fun feed(): NotificationFeed = feed
    fun dispatcher(): QuickActionDispatcher = dispatcher
}
