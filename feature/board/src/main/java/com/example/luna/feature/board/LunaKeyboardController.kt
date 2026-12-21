package com.example.luna.feature.board

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodInfo

/**
 * Keyboard input controller for LunaBoard.
 *
 * Proposed functions:
 *   - commitText(text, newCursorPosition)   -> commit finished text
 *   - setComposingText(text, newCursorPosition) -> show composing text
 *   - finishComposingText()                 -> finalize composition
 *   - sendKeyEvent(keyCode)                 -> deliver a key event
 *
 * No UI is implemented; this is the frame that bridges InputConnection to
 * Luna's text model.
 */
class LunaKeyboardController(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var connection: InputConnection? = null

    fun isImeAvailable(): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val currentPackage = context.packageName
        return imm.inputMethodList?.any { it.id.contains(currentPackage) } == true
    }

    fun onStartInput(editorInfo: EditorInfo) {
        // Frame: configure input type, caps, etc. before showing the keyboard.
    }

    fun onConnectionChanged(newConnection: InputConnection?) {
        connection = newConnection
    }

    /** Commit finished text to the current input connection. */
    fun commitText(text: String, newCursorPosition: Int) {
        mainHandler.post {
            connection?.commitText(text, newCursorPosition)
        }
    }

    /** Set composing text shown inline before commit. */
    fun setComposingText(text: String, newCursorPosition: Int) {
        mainHandler.post {
            connection?.setComposingText(text, newCursorPosition)
        }
    }

    /** Finalize the current composition. */
    fun finishComposingText() {
        mainHandler.post {
            connection?.finishComposingText()
        }
    }

    /** Send a key event to the current input connection. */
    fun sendKeyEvent(keyCode: Int) {
        mainHandler.post {
            connection?.performEditorAction(keyCode)
        }
    }

    fun release() {
        connection = null
    }
}
