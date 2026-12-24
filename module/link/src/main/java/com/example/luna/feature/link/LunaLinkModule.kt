package com.example.luna.feature.link

import android.Manifest
import android.content.Context
import com.example.luna.common.LunaModuleApi
import com.example.luna.common.ModuleStatus

/** LunaLink: links Luna devices on the same network. [LunaLink] does the work. */
class LunaLinkModule(private val context: Context) : LunaModuleApi {
    override val moduleId: String = "luna-link"
    override val moduleName: String = "LunaLink"

    override fun initialize() = LunaLink.sync(context)

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus =
        if (LunaLink.isOn(context) && LunaLink.needsPermission(context)) ModuleStatus.PermissionRequired(Manifest.permission.ACCESS_LOCAL_NETWORK)
        else ModuleStatus.Available

    override fun shutdown() {}
}
