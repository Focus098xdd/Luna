package net.prototux.aare.ui.car

import android.app.Application
import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.View
import java.io.File
import org.mapsforge.core.graphics.Style
import org.mapsforge.core.model.LatLong
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.util.AndroidUtil
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.layer.download.TileDownloadLayer
import org.mapsforge.map.layer.download.tilesource.OpenStreetMapMapnik
import org.mapsforge.map.layer.overlay.FixedPixelCircle
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.map.view.InputListener

/**
 * OpenStreetMap, drawn by mapsforge: from a downloaded country file ([mapFile]), or live from
 * OpenStreetMap's own server. A blue dot marks the phone's place. [onTouched]: the user moved it.
 */
internal class OsmMapView(context: Context, mapFile: File?, onTouched: () -> Unit) {
    val view: MapView
    private val download: TileDownloadLayer?
    private val dot: FixedPixelCircle
    private var night = false

    init {
        prepareGraphics(context)
        view = MapView(context).apply {
            isClickable = true
            mapScaleBar.isVisible = false
            setBuiltInZoomControls(false)
            setZoomLevelMin(3)
            setZoomLevelMax(19)
        }
        fun cache(id: String, keep: Boolean): TileCache =
            AndroidUtil.createTileCache(context, id, view.model.displayModel.tileSize, 1f, view.model.frameBufferModel.overdrawFactor, keep)
        if (mapFile != null) {
            download = null
            view.layerManager.layers.add(TileRendererLayer(cache("luna-map-file", false), MapFile(mapFile), view.model.mapViewPosition, AndroidGraphicFactory.INSTANCE)
                .apply { setXmlRenderTheme(MapsforgeThemes.DEFAULT) })
        } else {
            // OpenStreetMap's rules: say which app asks, and keep tiles for a week.
            val source = OpenStreetMapMapnik.INSTANCE.apply { setUserAgent("LunaAuto/1.0 (Android)") }
            download = TileDownloadLayer(cache("luna-map-osm", true), view.model.mapViewPosition, source, AndroidGraphicFactory.INSTANCE)
                .apply { setCacheTimeToLive(7L * 24 * 60 * 60 * 1000) }
            view.layerManager.layers.add(download)
            download.start()
        }
        val density = context.resources.displayMetrics.density
        fun paint(colour: Int, style: Style) = AndroidGraphicFactory.INSTANCE.createPaint().apply { color = colour; setStyle(style); strokeWidth = 3 * density }
        dot = FixedPixelCircle(LatLong(0.0, 0.0), 9 * density, paint(0xFF2E7BFF.toInt(), Style.FILL), paint(0xFFFFFFFF.toInt(), Style.STROKE)).apply { isVisible = false }
        view.layerManager.layers.add(dot)
        view.addInputListener(object : InputListener {
            override fun onMoveEvent() = onTouched()
            override fun onZoomEvent() = Unit
        })
    }

    fun show(place: LatLong, zoom: Int? = null) {
        zoom?.let { view.setZoomLevel(it.toByte()) }
        view.setCenter(place)
    }

    fun mark(place: LatLong) {
        dot.setLatLong(place)
        dot.isVisible = true
        dot.requestRedraw()
    }

    /** Dark colours at night: light and dark change places, the hues stay (water blue, parks green). */
    fun night(on: Boolean) {
        if (on == night) return
        night = on
        view.setLayerType(if (on) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE, if (on) Paint().apply { colorFilter = ColorMatrixColorFilter(NIGHT) } else null)
    }

    fun close() {
        download?.onPause()
        view.destroyAll()
    }

    private companion object {
        private val NIGHT = ColorMatrix(floatArrayOf(
            0.52f, -1.29f, -0.13f, 0f, 240f,
            -0.38f, -0.39f, -0.13f, 0f, 240f,
            -0.38f, -1.29f, 0.77f, 0f, 240f,
            0f, 0f, 0f, 1f, 0f,
        ))
        private var ready = false

        /** mapsforge needs its Android graphics backend created once per process, before any map view. */
        private fun prepareGraphics(context: Context) {
            if (ready) return
            AndroidGraphicFactory.createInstance(context.applicationContext as Application)
            ready = true
        }
    }
}
