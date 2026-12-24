package com.example.luna.feature.dynamicisland

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * WindowManager overlay panel for LunaDynamicIsland.
 *
 * Requires the user to grant "display over other apps" (SYSTEM_ALERT_WINDOW).
 * Frame only: no panel UI layout is implemented; the FrameLayout is a
 * placeholder container.
 */
class ActivityOverlay(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: FrameLayout? = null

    fun show() {
        if (overlayView != null) return
        overlayView = FrameLayout(context)
        val params = WindowManager.LayoutParams().apply {
            type = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_PHONE
            }
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            format = PixelFormat.TRANSLUCENT
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            width = WindowManager.LayoutParams.WRAP_CONTENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
        }
        windowManager.addView(overlayView!!, params)
    }

    fun hide() {
        overlayView?.let { windowManager.removeView(it) }
        overlayView = null
    }

    fun release() {
        hide()
    }
}
