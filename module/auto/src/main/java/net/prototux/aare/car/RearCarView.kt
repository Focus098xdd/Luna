package net.prototux.aare.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The user's car from behind, for LunaMaps' Drive View; Luna's own car if theirs is only a photo. Drawn in 3D
 * once, which takes seconds, and from then on a picture of that. Always [SIZE] pixels wide and high: scale it,
 * since after a new size Filament goes on drawing for the old one. Stays empty if this device can't show it.
 */
class RearCarView(context: Context) : FrameLayout(context) {
    private var scope: CoroutineScope? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scope = MainScope().also { it.launch { show() } }
    }

    private suspend fun show() {
        val model = withContext(Dispatchers.IO) { CarLibrary.chosenModel(context) ?: CarLibrary.ownCar(context) } ?: return
        val look = listOf(model.file, model.file.length(), model.file.lastModified(), model.paint, model.setup.turn, model.setup.tip, PITCH, ZOOM)
        val file = File(context.cacheDir, "$PICTURE${look.joinToString().hashCode()}.png")
        val picture = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path) } ?: (draw(model) ?: return).also {
            withContext(Dispatchers.IO) { save(it, file) }
        }
        picture.setHasMipMap(true) // it is often shown much smaller
        addView(ImageView(context).apply { setImageBitmap(picture) }, SIZE, SIZE)
        if (childCount > 1) removeViewAt(0) // and with it the 3D engine
    }

    private suspend fun draw(model: CarLibrary.Model): Bitmap? {
        val view = TextureView(context)
        val car = runCatching { CarModel3d(view, model.file, model.paint) }.onFailure { Log.w("RearCarView", "No 3D here", it) }.getOrNull() ?: return null
        addView(view, SIZE, SIZE) // only now: Filament isn't told the size of a view that is there already
        car.setup = model.setup.copy(yaw = 180f, pitch = PITCH)
        car.zoom = ZOOM
        while (!car.failed) {
            car.draw(System.nanoTime())
            if (car.idle && car.visible) {
                delay(300) // until the last frame has arrived
                if (view.isAvailable) view.bitmap?.let { return it }
            }
            delay(16)
        }
        return null
    }

    private fun save(picture: Bitmap, file: File) {
        runCatching {
            context.cacheDir.listFiles { f -> f.name.startsWith(PICTURE) }.orEmpty().forEach { it.delete() } // of the car before
            val part = File(file.path + ".part")
            part.outputStream().use { check(picture.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(part.renameTo(file))
        }.onFailure { Log.w("RearCarView", "Picture not saved", it) } // drawn again next time
    }

    override fun onDetachedFromWindow() {
        scope?.cancel()
        super.onDetachedFromWindow()
        removeAllViews() // CarModel3d has ended with its view
    }

    companion object {
        const val SIZE = 512
        /** Degrees from which it is looked down at. */
        const val PITCH = 24f
        private const val ZOOM = 1.2f
        private const val PICTURE = "rear-car-"
        /** This view's height in lengths of the car, which stands in its middle. */
        const val CAR_LENGTHS = 2.469f / ZOOM / 2f
    }
}
