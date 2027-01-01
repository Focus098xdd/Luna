package com.example.luna.feature.link

import android.Manifest
import android.content.Context
import com.example.luna.common.LunaModuleApi
import com.example.luna.common.ModuleStatus

/** LunaConnect: links Luna devices on the same network. [LunaConnect] does the work. */
class LunaConnectModule(private val context: Context) : LunaModuleApi {
    override val moduleId: String = "luna-link"
    override val moduleName: String = "LunaConnect"

    override fun initialize() = LunaConnect.sync(context)

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus =
        if (LunaConnect.isOn(context) && LunaConnect.needsPermission(context)) ModuleStatus.PermissionRequired(Manifest.permission.ACCESS_LOCAL_NETWORK)
        else ModuleStatus.Available

    override fun shutdown() {}
}
