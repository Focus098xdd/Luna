package com.example.luna.feature.key

import android.Manifest
import android.content.Context
import com.example.luna.common.LunaModuleApi
import com.example.luna.common.ModuleStatus

/** [LunaKeyService] as a module. Luna's accessibility service starts and stops it. */
class LunaKeyModule(private val context: Context) : LunaModuleApi {
    override val moduleId: String = "luna-key"
    override val moduleName: String = "LunaKeyService"

    override fun initialize() {}

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus =
        if (LunaKeyService.isOn(context) && !LunaKeyService.isRunning) ModuleStatus.PermissionRequired(Manifest.permission.BIND_ACCESSIBILITY_SERVICE)
        else ModuleStatus.Available

    override fun shutdown() {}
}
