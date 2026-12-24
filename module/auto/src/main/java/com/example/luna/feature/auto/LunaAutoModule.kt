package com.example.luna.feature.auto

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.luna.common.LunaModuleApi
import com.example.luna.common.ModuleStatus
import net.prototux.aare.service.ProjectionService

/** LunaAuto: the phone side of Android Auto (AARE / F-Auto) behind Luna's module contract. */
class LunaAutoModule(private val context: Context) : LunaModuleApi {

    override val moduleId: String = "luna-auto"
    override val moduleName: String = "LunaAuto"

    override fun initialize() {
        ProjectionService.startIdleIfEnabled(context)
    }

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) ModuleStatus.PermissionRequired(Manifest.permission.BLUETOOTH_CONNECT)
        else ModuleStatus.Available

    /** Nothing to stop: a car session must outlive the Luna screen, and ends from its notification. */
    override fun shutdown() = Unit
}
