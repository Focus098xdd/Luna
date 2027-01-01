package com.example.luna.feature.link

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Scans another device's LunaConnect code, and returns its text as [EXTRA_TEXT]. */
class ScanActivity : ComponentActivity() {
    private lateinit var preview: PreviewView
    private lateinit var hint: TextView
    private var camera: ExecutorService? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val edge = (24 * resources.displayMetrics.density).toInt()
        preview = PreviewView(this)
        hint = TextView(this).apply {
            setText(R.string.link_scan_hint)
            textSize = 17f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0x99000000.toInt())
            gravity = Gravity.CENTER
            setPadding(edge, edge, edge, edge)
        }
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            addView(preview)
            addView(hint, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        })
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else if (state == null) requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    @Deprecated("Deprecated in Java") // the plain API is enough for one permission
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, results)
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            start()
        } else {
            Toast.makeText(this, R.string.link_scan_no_camera, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun start() {
        val worker = Executors.newSingleThreadExecutor().also { camera = it }
        val controller = LifecycleCameraController(this)
        controller.setEnabledUseCases(CameraController.IMAGE_ANALYSIS)
        controller.setImageAnalysisAnalyzer(worker) { image -> image.use(::read)?.let { text -> runOnUiThread { found(text) } } }
        controller.bindToLifecycle(this)
        preview.controller = controller
    }

    /** The first plane is the brightness, which is all a QR code needs. */
    private fun read(image: ImageProxy): String? {
        val plane = image.planes[0]
        val brightness = ByteArray(plane.rowStride * image.height)
        plane.buffer.get(brightness, 0, minOf(plane.buffer.remaining(), brightness.size))
        return QrCodes.read(brightness, plane.rowStride, image.width, image.height)
    }

    private fun found(text: String) {
        if (isFinishing) return
        if (LinkInvite.parse(text) == null) {
            hint.setText(R.string.link_scan_other)
            return
        }
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        camera?.shutdown()
    }

    companion object {
        const val EXTRA_TEXT = "text"
    }
}
