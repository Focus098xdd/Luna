package com.example.luna.feature.board

import android.inputmethodservice.InputMethodService
import android.inputmethodservice.InputMethodManager
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

/**
 * LunaBoard IME service entry point.
 *
 * Declared in the module manifest with the BIND_INPUT_METHOD permission and
 * the android.view.InputMethod intent filter. The user enables/selects it in
 * Settings > System > Languages & input > On-screen keyboard.
 *
 * Frame only: no keyboard view UI is implemented here.
 */
class LunaImeService : InputMethodService() {

    private lateinit var controller: LunaKeyboardController

    override fun onCreate() {
        super.onCreate()
        controller = LunaKeyboardController(this)
    }

    override fun onCreateInputView(): View? {
        // Frame: returns null until a keyboard view is implemented.
        // The shell/module boundary deliberately does not ship a UI layout.
        return null
    }

    override fun onStartInput(editorInfo: EditorInfo, restarting: Boolean) {
        super.onStartInput(editorInfo, restarting)
        controller.onStartInput(editorInfo)
    }

    override fun onCurrentInputConnectionChanged(oldConnection: InputConnection?, newConnection: InputConnection?) {
        super.onCurrentInputConnectionChanged(oldConnection, newConnection)
        controller.onConnectionChanged(newConnection)
    }

    override fun onDestroy() {
        controller.release()
        super.onDestroy()
    }
}
