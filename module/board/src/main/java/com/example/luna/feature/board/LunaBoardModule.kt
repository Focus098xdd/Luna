package com.example.luna.feature.board

import android.Manifest
import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import com.example.luna.common.LunaModuleApi
import com.example.luna.common.ModuleStatus

/** LunaBoard: the keyboard. Android runs LunaBoardService once the user has turned it on and picked it. */
class LunaBoardModule(private val context: Context) : LunaModuleApi {
    override val moduleId: String = "luna-board"
    override val moduleName: String = "LunaBoard"

    override fun initialize() {}

    override fun isAvailable(): Boolean = true

    override fun status(): ModuleStatus =
        if (isEnabled(context)) ModuleStatus.Available else ModuleStatus.PermissionRequired(Manifest.permission.BIND_INPUT_METHOD)

    override fun shutdown() {}

    companion object {
        /** Turned on in Android's keyboard settings. */
        @JvmStatic fun isEnabled(context: Context): Boolean =
            context.getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == context.packageName }

        /** The keyboard in use now. */
        @JvmStatic fun isSelected(context: Context): Boolean =
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("${context.packageName}/") == true
    }
}
