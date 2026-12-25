package com.example.luna.feature.controlcenter

import android.content.Context
import com.example.luna.common.*

/**
 * LunaControlCenter — quick actions. Notifications are read by mainapp's MediaListenerService,
 * the only listener, so that Android lists Luna once.
 *
 * Quick actions call public Android APIs where available; unsupported
 * controls remain optional.
 */
class LunaControlCenterModule(private val context: Context) : com.example.luna.common.LunaModuleApi {

    override val moduleId: String = "luna-controlcenter"
    override val moduleName: String = "LunaControlCenter"

    private val dispatcher = QuickActionDispatcher(context)

    override fun initialize() {}

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus {
        return ModuleStatus.Available
    }

    override fun shutdown() {}

    fun dispatcher(): QuickActionDispatcher = dispatcher
}
