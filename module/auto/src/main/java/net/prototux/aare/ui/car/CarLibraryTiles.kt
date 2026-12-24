package net.prototux.aare.ui.car

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.car.CarData
import net.prototux.aare.car.CarLibrary
import net.prototux.aare.car.CarLight
import net.prototux.aare.car.CarPaint
import net.prototux.aare.car.CarPhoto
import net.prototux.aare.car.lightLevels

/** The cars in the library, read again when one is added, turned or removed. */
@Composable
internal fun rememberCars(): List<CarLibrary.Car> {
    val context = LocalContext.current
    val cars by produceState(emptyList(), CarPhoto.version) { value = withContext(Dispatchers.IO) { CarLibrary.list(context) } }
    return cars
}

/** The chosen car's picture, with its doors open as the car reports them. Null while it loads. */
@Composable
internal fun rememberCarPicture(): CarLibrary.Picture? {
    val context = LocalContext.current
    val car by CarData.state.collectAsState()
    val picture by produceState<CarLibrary.Picture?>(null, CarPhoto.version, car.doors?.value) { value = withContext(Dispatchers.IO) { CarLibrary.shown(context, car.doors?.value) } }
    return picture
}

/** How bright each light of the car is right now; the turn signals blink. */
@Composable
internal fun rememberLightLevels(): Map<CarLight, Float> {
    val car by CarData.state.collectAsState()
    val lights = car.lights?.value
    val blinks = lights?.hazard == true || (lights?.turn ?: CarData.Turn.NONE) != CarData.Turn.NONE
    val lit by produceState(true, blinks) { value = true; while (blinks) { delay(450); value = !value } }
    return lightLevels(car, lit)
}

/** The user's cars and Luna's own in its colours, to pick one from. For the phone and the car screen. */
@Composable
internal fun CarLibraryTiles(cars: List<CarLibrary.Car>, chosen: String, onChoose: (String) -> Unit) {
    val context = LocalContext.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        cars.forEach { car ->
            val picture by produceState<Bitmap?>(null, car.id, CarPhoto.version) { value = withContext(Dispatchers.IO) { CarLibrary.picture(context, car.id) } }
            Tile(car.name.ifEmpty { stringResource(R.string.car_library_title) }, chosen == car.id, { onChoose(car.id) }) {
                picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
        CarPaint.entries.forEach { paint ->
            val name = stringResource(when (paint) {
                CarPaint.WHITE -> R.string.car_paint_white
                CarPaint.SILVER -> R.string.car_paint_silver
                CarPaint.BLACK -> R.string.car_paint_black
                CarPaint.RED -> R.string.car_paint_red
                CarPaint.BLUE -> R.string.car_paint_blue
            })
            Tile(name, chosen == paint.id || (chosen.isEmpty() && paint == CarPaint.WHITE), { onChoose(paint.id) }) {
                Image(painterResource(paint.picture), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
    }
}

@Composable
private fun Tile(name: String, chosen: Boolean, onClick: () -> Unit, picture: @Composable () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.width(104.dp).clip(shape).background(scheme.surfaceContainerHigh)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) LunaBlue else scheme.outlineVariant, shape)
            .carFocusHighlight(shape).selectable(chosen, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(92.dp), contentAlignment = Alignment.Center) { picture() }
        Text(name, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
