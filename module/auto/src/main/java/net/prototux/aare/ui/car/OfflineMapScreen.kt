package net.prototux.aare.ui.car

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File
import net.prototux.aare.R
import org.mapsforge.core.model.LatLong
import org.mapsforge.map.reader.MapFile

/**
 * Where F-Auto keeps downloaded offline map files and which are present. The maps are the same
 * mapsforge `.map` country files StradaOS downloads; they live in the app's own external files dir
 * (no storage permission needed) and are rendered by [OsmMapView].
 */
object OfflineMaps {
    fun dir(context: Context): File = File(context.getExternalFilesDir(null), "offline-maps").apply { mkdirs() }

    /** The downloaded country maps, newest-looking first (by name). */
    fun downloaded(context: Context): List<File> =
        dir(context).listFiles { f -> f.isFile && f.name.endsWith(".map") }?.sortedBy { it.name } ?: emptyList()

    fun hasAny(context: Context): Boolean = downloaded(context).isNotEmpty()

    /** A `.map` file's coverage box (immutable; safe to keep after the file is closed). */
    fun boundingBox(file: File): org.mapsforge.core.model.BoundingBox? = runCatching {
        val mf = MapFile(file)
        try { mf.boundingBox() } finally { mf.close() }
    }.getOrNull()
}

/**
 * "Offline map": OpenStreetMap following the phone's GPS. Uses the downloaded map of the country the phone is
 * in, else loads the map from the internet. Moving it stops following until the button is tapped.
 * A map only, for places without internet; LunaMaps has the directions.
 */
@Composable
fun OfflineMapScreen(night: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    // Boxes of neighbours overlap: the smallest one is the likeliest country.
    val files = remember {
        OfflineMaps.downloaded(context).mapNotNull { f -> OfflineMaps.boundingBox(f)?.let { f to it } }.sortedBy { (_, b) -> b.latitudeSpan * b.longitudeSpan }
    }
    val here = rememberGpsLatLon().value?.let { LatLong(it.first, it.second) }
    val file = (if (here == null) files.firstOrNull() else files.firstOrNull { (_, box) -> box.contains(here) })
    var follow by remember { mutableStateOf(true) }
    Box(modifier.clipToBounds()) {
        key(file?.first) {
            val map = remember { OsmMapView(context, file?.first) { follow = false }.apply { if (file != null) show(file.second.centerPoint, 8) else show(LatLong(20.0, 0.0), 3) } }
            DisposableEffect(Unit) { onDispose { map.close() } }
            AndroidView({ map.view }, Modifier.fillMaxSize())
            LaunchedEffect(night) { map.night(night) }
            var found by remember { mutableStateOf(false) }
            LaunchedEffect(here, follow) {
                here ?: return@LaunchedEffect
                map.mark(here)
                if (follow) { map.show(here, if (found) null else 16); found = true }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(12.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!follow && here != null) RoundButton(Icons.Rounded.MyLocation, R.string.map_follow) { follow = true }
                RoundButton(Icons.Rounded.Add, R.string.map_zoom_in) { map.view.model.mapViewPosition.zoomIn() }
                RoundButton(Icons.Rounded.Remove, R.string.map_zoom_out) { map.view.model.mapViewPosition.zoomOut() }
                Text(stringResource(R.string.map_credit), Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f)).padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/**
 * The phone's current position (GPS, seeded from the last known fix), or null without a fix or
 * location permission. Registers a listener while on screen and removes it on dispose.
 */
@Composable
fun rememberGpsLatLon(): State<Pair<Double, Double>?> {
    val location = rememberGpsLocation()
    return remember { derivedStateOf { location.value?.let { it.latitude to it.longitude } } }
}

@SuppressLint("MissingPermission")
@Composable
private fun rememberGpsLocation(): State<Location?> {
    val context = LocalContext.current
    val state = remember { mutableStateOf<Location?>(null) }
    DisposableEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        if (!granted || lm == null) {
            onDispose { }
        } else {
            runCatching { lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }
                .getOrNull()?.let { state.value = it }
            val listener = LocationListener { loc -> state.value = loc }
            val ok = runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 2f, listener) }.isSuccess
            onDispose { if (ok) runCatching { lm.removeUpdates(listener) } }
        }
    }
    return state
}
