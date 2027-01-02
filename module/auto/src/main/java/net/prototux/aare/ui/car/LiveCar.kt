package net.prototux.aare.ui.car

import android.util.Log
import android.view.TextureView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.prototux.aare.R
import net.prototux.aare.car.CarData
import net.prototux.aare.car.CarDoor
import net.prototux.aare.car.CarLibrary
import net.prototux.aare.car.CarLight
import net.prototux.aare.car.CarModel3d
import net.prototux.aare.car.CarPhoto
import net.prototux.aare.car.ModelSetup
import net.prototux.aare.car.openDoors

/** The car's picture, with its lights laid over it. */
@Composable
internal fun CarPicture(picture: CarLibrary.Picture, lights: Map<CarLight, Float>, modifier: Modifier) {
    Box(modifier) {
        Image(picture.image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        picture.lights.forEach { (light, glow) ->
            lights[light]?.let { Image(glow.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, alpha = it) }
        }
    }
}

/**
 * The user's car in 3D: its lights shine and its doors open as the car reports them. A drag turns it
 * and two fingers zoom; a minute without a touch, or 15 seconds while not [parked], turns it back.
 * In Drive it shows its rear, in Reverse its front ([facing]).
 * [front]: large and from the front, instead of the view chosen on the phone. [onPlaces] hears where its doors are.
 * [picture] shows until the model is loaded, and instead of it where there is none (a photo).
 */
@Composable
internal fun LiveCar(picture: CarLibrary.Picture?, car: CarData.State, lights: Map<CarLight, Float>, parked: Boolean, still: Modifier, modifier: Modifier,
            front: Boolean = false, onPlaces: ((CarPlaces) -> Unit)? = null) {
    val context = LocalContext.current
    val model by produceState<CarLibrary.Model?>(null, CarPhoto.version) { value = withContext(Dispatchers.IO) { CarLibrary.chosenModel(context) } }
    var shown by remember(model) { mutableStateOf(false) }
    var broken by remember(model) { mutableStateOf(false) }
    val facing = facing(gearLetter(car.gearName), car.isMoving)
    var moved by remember(model, front, facing) { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    var yaw by remember { mutableFloatStateOf(0f) }
    var pitch by remember { mutableFloatStateOf(0f) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var shape by remember { mutableFloatStateOf(1f) } // width to height
    val normalZoom = if (facing != null) FACING_ZOOM * (shape / 0.8f).coerceIn(0.5f, 1f) else if (front) FRONT_ZOOM * (shape / 1.8f).coerceIn(0.3f, 1f) else NORMAL_ZOOM * (shape / 1.1f).coerceIn(0.5f, 1f)
    fun ModelSetup.seen() = if (facing != null) copy(yaw = facing, pitch = 14f) else if (front) copy(yaw = 32f, pitch = 9f) else this
    LaunchedEffect(moved, touches, parked) { if (moved) { delay(if (parked) 60_000 else 15_000); moved = false } }

    val touch = if (!shown) Modifier else Modifier.pointerInput(model) {
        detectTransformGestures { _, pan, pinch, _ ->
            val start = model?.setup?.seen() ?: return@detectTransformGestures
            if (!moved) { yaw = start.yaw; pitch = start.pitch; zoom = normalZoom; moved = true }
            touches++
            yaw -= pan.x * 240f / size.width
            pitch = (pitch + pan.y * 180f / size.height).coerceIn(-10f, 90f)
            zoom = (zoom * pinch).coerceIn(0.6f, 3f)
        }
    }
    Box(modifier.onSizeChanged { shape = it.width / it.height.coerceAtLeast(1).toFloat() }.then(touch), contentAlignment = Alignment.Center) {
        if (!shown) {
            if (front && model != null && !broken) CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurfaceVariant)
            else picture?.let { CarPicture(it, lights, still) }
        }
        val m = model
        if (m != null && !broken) key(m) {
            // Parts found by name, once the model is there.
            var setup by remember { mutableStateOf(m.setup) }
            // Between its two places the car turns, instead of jumping.
            val seen = setup.seen()
            val turning = tween<Float>(700)
            val seenYaw by animateFloatAsState(seen.yaw, turning)
            val seenPitch by animateFloatAsState(seen.pitch, turning)
            val seenZoom by animateFloatAsState(normalZoom, turning)
            val pose by rememberUpdatedState(if (moved) setup.copy(yaw = yaw, pitch = pitch) else setup.copy(yaw = seenYaw, pitch = seenPitch))
            val size by rememberUpdatedState(if (moved) zoom else seenZoom)
            val glow by rememberUpdatedState(lights)
            val tell by rememberUpdatedState(onPlaces)
            val open by rememberUpdatedState(openDoors(car.doors?.value, setup.opens))
            var viewer by remember { mutableStateOf<CarModel3d?>(null) }
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).also { view -> viewer = runCatching { CarModel3d(view, m.file, m.paint) }.onFailure { Log.w("LiveCar", "No 3D here", it) }.getOrNull() }
                },
                modifier = Modifier.fillMaxSize().offset(y = if (moved && !front) (-20).dp else 0.dp),
            )
            LaunchedEffect(Unit) {
                val v = viewer
                var named = !m.byName
                while (v != null && !v.failed) {
                    withFrameNanos {
                        v.setup = pose
                        if (!named && v.ready) { named = true; setup = v.named() }
                        v.zoom = size
                        v.lights = glow
                        v.open = CarDoor.entries.filterTo(HashSet()) { d -> open shr d.ordinal and 1 == 1 }
                        v.draw(it)
                        if (v.visible) { shown = true; tell?.invoke(v.places()) }
                    }
                    // A still car needs no 60 looks a second: wait for a change (or a new size, which only draw notices).
                    if (v.idle) {
                        val now = listOf(pose, size, glow, open)
                        withTimeoutOrNull(500) { snapshotFlow { listOf(pose, size, glow, open) }.first { it != now } }
                    }
                }
                broken = true
                shown = false
            }
            if (moved) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                fun zoomBy(by: Float) { touches++; zoom = (zoom * by).coerceIn(0.6f, 3f) }
                RoundButton(Icons.Rounded.Remove, R.string.live_car_smaller) { zoomBy(0.8f) }
                RoundButton(Icons.Rounded.Add, R.string.live_car_larger) { zoomBy(1.25f) }
                RoundButton(Icons.Rounded.Close, R.string.live_car_close) { moved = false }
            }
        }
    }
}

/** Where things are in a [LiveCar], 0 to 1 from its top left: the doors, how high the roof is, and the four corners of the floor under the car. */
internal data class CarPlaces(val doors: Map<CarDoor, Offset> = emptyMap(), val roof: Float = 0f, val ground: List<Offset> = emptyList())

/** From where the car is looked at while it drives: 180 is from behind, 0 from the front; null for the usual view. */
internal fun facing(gear: String?, moving: Boolean): Float? = when {
    gear == "R" -> 0f
    gear == "D" || gear == null && moving -> 180f // many cars don't tell their gear
    else -> null
}

private const val FRONT_ZOOM = 2.1f

/** Seen from one end a car is a little smaller. */
private const val FACING_ZOOM = 1.35f

/** The whole car just fits. */
private const val NORMAL_ZOOM = 1.2f

@Composable
internal fun RoundButton(icon: ImageVector, label: Int, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)).carFocusHighlight(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, stringResource(label), Modifier.size(24.dp)) }
}
