package com.example.luna.feature.board

import android.content.Context
import com.example.luna.common.*

/**
 * LunaBoard — custom keyboard service.
 *
 * The app declares an InputMethodService; the user must enable and select
 * LunaBoard in Android input settings before it becomes the active keyboard.
 * Luna cannot silently replace the system keyboard.
 */
class LunaBoardModule(private val context: Context) : com.example.luna.common.LunaModuleApi {

    override val moduleId: String = "luna-board"
    override val moduleName: String = "LunaBoard"

    private val controller = LunaKeyboardController(context)

    override fun initialize() {
        // Frame: registration happens via manifest + user enabling the IME.
    }

    override fun isAvailable(): Boolean = true

    override fun status(): com.example.luna.common.ModuleStatus {
        return if (controller.isImeAvailable()) ModuleStatus.Available
        else ModuleStatus.PermissionRequired("android.permission.BIND_INPUT_METHOD (user must enable IME)")
    }

    override fun shutdown() {
        controller.release()
    }

    fun keyboardController(): LunaKeyboardController = controller
}
