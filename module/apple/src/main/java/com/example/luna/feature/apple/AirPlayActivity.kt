package com.example.luna.feature.apple

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.roundToInt

/** Full screen: the code a sender must enter, then its mirrored screen. Closes when mirroring ends. */
class AirPlayActivity : Activity(), SurfaceHolder.Callback {
    private lateinit var codeView: TextView
    private lateinit var picture: SurfaceView
    private val onChanged = Runnable { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        picture = SurfaceView(this)
        picture.holder.addCallback(this)
        root.addView(picture)
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> root.post(::fitPicture) }
        codeView = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.BLACK)
            textSize = 32f
            gravity = Gravity.CENTER
        }
        root.addView(codeView)
        setContentView(root)
        WindowCompat.getInsetsController(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onStart() {
        super.onStart()
        AirPlayService.addListener(onChanged)
        refresh()
    }

    override fun onStop() {
        AirPlayService.removeListener(onChanged)
        super.onStop()
    }

    /** Makes the picture as large as fits without changing its shape. */
    private fun fitPicture() {
        val root = picture.parent as View
        val aspect = AirPlayService.running?.aspect ?: return
        if (aspect <= 0f || root.width == 0 || root.height == 0) return
        val width = minOf(root.width, (root.height * aspect).roundToInt())
        val height = minOf(root.height, (root.width / aspect).roundToInt())
        if (picture.width == width && picture.height == height) return
        picture.layoutParams = FrameLayout.LayoutParams(width, height, Gravity.CENTER)
    }

    private fun refresh() {
        if (AirPlayService.onCar) return finish()
        val service = AirPlayService.running
        fitPicture()
        val code = service?.code
        if (code == null && service?.mirroring != true) {
            // Between the right code and the first picture there is neither: wait for the picture a moment.
            codeView.text = null
            codeView.removeCallbacks(finishIfIdle)
            codeView.postDelayed(finishIfIdle, IDLE_MS)
            return
        }
        codeView.removeCallbacks(finishIfIdle)
        codeView.visibility = if (code == null) View.GONE else View.VISIBLE
        codeView.text = code?.let { getString(R.string.airplay_code, it) }
    }

    private val finishIfIdle = Runnable { finish() }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        AirPlayService.running?.video?.setSurface(holder.surface)
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        AirPlayService.running?.video?.clearSurface(holder.surface)
    }

    private companion object {
        const val IDLE_MS = 3_000L
    }
}
