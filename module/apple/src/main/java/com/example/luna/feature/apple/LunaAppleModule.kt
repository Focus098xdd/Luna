package com.example.luna.feature.apple

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.example.luna.common.LunaModuleApi
import com.example.luna.common.ModuleStatus

/** LunaApple: AirPods ([AirPods]) and an AirPlay receiver ([AirPlayService]). */
class LunaAppleModule(private val context: Context) : LunaModuleApi {

    override val moduleId: String = "luna-apple"
    override val moduleName: String = "LunaApple"

    override fun initialize() {
        AirPods.sync(context)
        if (ApplePrefs.isOn(context, ApplePrefs.AIRPLAY)) AirPlayService.sync(context)
    }

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) ModuleStatus.PermissionRequired(Manifest.permission.BLUETOOTH_CONNECT)
        else ModuleStatus.Available

    /** Nothing to stop: both follow their switches in Luna Settings, not the Luna screen. */
    override fun shutdown() = Unit
}
