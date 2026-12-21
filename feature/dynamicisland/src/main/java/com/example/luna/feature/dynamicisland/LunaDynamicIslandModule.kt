package com.example.luna.feature.dynamicisland

import android.content.Context
import com.example.luna.common.*

/**
 * LunaDynamicIsland — ongoing activity surface.
 *
 * Keeps ongoing work in a foreground service with a visible notification, and
 * renders a compact panel via WindowManager overlay after the user grants
 * "display over other apps".
 */
class LunaDynamicIslandModule(private val context: Context) : com.example.luna.common.LunaModuleApi {

    override val moduleId: String = "luna-dynamicisland"
    override val moduleName: String = "LunaDynamicIsland"

    private val overlay = ActivityOverlay(context)
    private val foregroundService = LunaForegroundService(context)

    override fun initialize() {
        // Frame: overlay window and foreground service started on demand.
    }

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus {
        val canOverlay = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            android.provider.Settings.canDrawOverlays(context)
        } else {
            true
        }
        return if (canOverlay) ModuleStatus.Available
        else ModuleStatus.PermissionRequired("android.permission.SYSTEM_ALERT_WINDOW (user must grant overlay access)")
    }

    override fun shutdown() {
        overlay.release()
        foregroundService.stop()
    }

    fun overlay(): ActivityOverlay = overlay
    fun foregroundService(): LunaForegroundService = foregroundService
}
