package net.prototux.aare.ui

import android.util.Log
import android.view.TextureView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FlipCameraAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.prototux.aare.R
import net.prototux.aare.car.CarDoor
import net.prototux.aare.car.CarLibrary
import net.prototux.aare.car.CarLight
import net.prototux.aare.car.CarModel3d
import net.prototux.aare.car.DoorSetup
import net.prototux.aare.car.Hinge
import net.prototux.aare.car.ModelSetup

/** Turn the car's 3D model to the wanted side and say which parts are its doors, then use that as its picture. */
@Composable
internal fun VehicleModelDialog(file: File, start: ModelSetup, onView: (File) -> Unit, onFailed: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var model by remember { mutableStateOf<CarModel3d?>(null) }
    var ready by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var setup by remember { mutableStateOf(start) }
    // The door being set up; it stands open meanwhile.
    var door by remember { mutableStateOf<CarDoor?>(null) }
    // Or the light; it shines meanwhile.
    var light by remember { mutableStateOf<CarLight?>(null) }
    val scope = rememberCoroutineScope()
    Dialog(onDismiss) {
        Surface(shape = RoundedCornerShape(24.dp)) {
            // The car keeps its place while the options below it change.
            Column(Modifier.widthIn(max = 480.dp).fillMaxHeight(0.92f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AndroidView(
                    factory = { ctx ->
                        // An old phone without OpenGL ES 3.
                        TextureView(ctx).also { view -> model = runCatching { CarModel3d(view, file) }.onFailure { Log.w("CarModel3d", "Viewer not opened", it) }.getOrNull() }
                    },
                    modifier = Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(16.dp)).background(Color(0xFF232626)).pointerInput(Unit) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            setup = setup.copy(yaw = setup.yaw - drag.x * 180f / size.width, pitch = (setup.pitch + drag.y * 180f / size.height).coerceIn(-10f, 90f))
                        }
                    }.pointerInput(Unit) {
                        detectTapGestures { at ->
                            val m = model ?: return@detectTapGestures
                            val d = door
                            val l = light
                            if (d == null && l == null) return@detectTapGestures
                            if (ready && !saving) scope.launch {
                                val part = m.partAt(at.x / size.width, at.y / size.height, d)
                                if (part != null) setup = if (d != null) m.toggle(d, part) else m.toggle(l!!, part) else Toast.makeText(context, R.string.vehicle_model_no_part, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
                LaunchedEffect(Unit) {
                    val m = model ?: return@LaunchedEffect onFailed()
                    var named = start.doors.isNotEmpty() || start.lights.isNotEmpty()
                    while (!m.failed) withFrameNanos {
                        m.setup = setup
                        if (!named && m.ready) { named = true; setup = m.named() }
                        m.open = setOfNotNull(door)
                        m.lights = light?.let { l -> mapOf(l to 1f) }.orEmpty()
                        m.draw(it)
                        ready = m.ready
                    }
                    onFailed()
                }
                Column(Modifier.weight(1.2f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            Triple(R.string.vehicle_model_top, 180f, 90f),
                            Triple(R.string.vehicle_model_front, 35f, 18f),
                            Triple(R.string.vehicle_model_rear, 205f, 22f),
                        ).forEach { (label, yaw, pitch) ->
                            OutlinedButton(onClick = { setup = setup.copy(yaw = yaw, pitch = pitch) }, enabled = !saving, modifier = Modifier.weight(1f)) { Text(stringResource(label), maxLines = 1) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.vehicle_model_hint), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        IconButton(onClick = { setup = setup.copy(turn = (setup.turn + 1) % 4) }, enabled = !saving) { Icon(Icons.AutoMirrored.Rounded.RotateRight, stringResource(R.string.vehicle_model_turn)) }
                        IconButton(onClick = { setup = setup.copy(tip = (setup.tip + 1) % 4) }, enabled = !saving) { Icon(Icons.Rounded.FlipCameraAndroid, stringResource(R.string.vehicle_model_tip)) }
                    }
                    Text(stringResource(R.string.vehicle_model_doors), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CarDoor.entries.forEach { d ->
                            val done = d in setup.opens
                            FilterChip(
                                selected = door == d,
                                onClick = {
                                    door = d.takeIf { it != door }
                                    light = null
                                    // Look at the side a new door is on.
                                    if (door == d && !done) setup = when (d) {
                                        CarDoor.FRONT_LEFT, CarDoor.REAR_LEFT -> setup.copy(yaw = 90f, pitch = 12f)
                                        CarDoor.FRONT_RIGHT, CarDoor.REAR_RIGHT -> setup.copy(yaw = -90f, pitch = 12f)
                                        CarDoor.BOOT -> setup.copy(yaw = 180f, pitch = 35f)
                                        CarDoor.BONNET -> setup.copy(yaw = 0f, pitch = 35f)
                                    }
                                },
                                enabled = !saving,
                                label = { Text(stringResource(d.label)) },
                                leadingIcon = if (done) ({ Icon(Icons.Rounded.Check, stringResource(R.string.vehicle_model_door_set), Modifier.size(18.dp)) }) else null,
                            )
                        }
                    }
                    Text(stringResource(R.string.vehicle_model_lights), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CarLight.entries.forEach { l ->
                            val done = l in setup.shines
                            FilterChip(
                                selected = light == l,
                                onClick = {
                                    light = l.takeIf { it != light }
                                    door = null
                                    if (light == l && !done) setup = when (l) {
                                        CarLight.HEAD, CarLight.FOG -> setup.copy(yaw = 0f, pitch = 10f)
                                        CarLight.BRAKE, CarLight.REVERSE -> setup.copy(yaw = 180f, pitch = 10f)
                                        CarLight.TURN_LEFT -> setup.copy(yaw = 30f, pitch = 10f)
                                        CarLight.TURN_RIGHT -> setup.copy(yaw = -30f, pitch = 10f)
                                    }
                                },
                                enabled = !saving,
                                label = { Text(stringResource(l.label)) },
                                leadingIcon = if (done) ({ Icon(Icons.Rounded.Check, stringResource(R.string.vehicle_model_door_set), Modifier.size(18.dp)) }) else null,
                            )
                        }
                    }
                    if (light != null) Text(stringResource(R.string.vehicle_model_light_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    door?.let { d ->
                        Text(stringResource(R.string.vehicle_model_door_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        setup.doors[d]?.takeIf { it.parts.isNotEmpty() }?.let { now ->
                            fun change(next: DoorSetup) { setup = setup.copy(doors = setup.doors + (d to next)) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(Hinge.FRONT to R.string.vehicle_model_hinge_front, Hinge.REAR to R.string.vehicle_model_hinge_rear, Hinge.TOP to R.string.vehicle_model_hinge_top)
                                    .filter { !d.lid || it.first != Hinge.TOP }
                                    .forEach { (hinge, label) -> FilterChip(now.hinge == hinge, { change(now.copy(hinge = hinge)) }, { Text(stringResource(label)) }, enabled = !saving) }
                            }
                            val angle = stringResource(R.string.vehicle_model_angle)
                            Slider(now.angle.toFloat(), { change(now.copy(angle = it.toInt())) }, Modifier.semantics { contentDescription = angle }, valueRange = 10f..90f, enabled = !saving)
                        }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
                    Button(enabled = ready && !saving, onClick = {
                        saving = true
                        scope.launch {
                            val dir = CarLibrary.newView(context)
                            if (runCatching { model!!.savePictures(dir) }.onFailure { if (it is CancellationException) throw it; Log.w("CarModel3d", "Pictures not saved", it) }.getOrDefault(false)) onView(dir) else onFailed()
                        }
                    }) { Text(stringResource(R.string.vehicle_model_use)) }
                }
            }
        }
    }
}

private val CarLight.label get() = when (this) {
    CarLight.HEAD -> R.string.car_light_head
    CarLight.FOG -> R.string.car_light_fog
    CarLight.BRAKE -> R.string.car_light_brake
    CarLight.REVERSE -> R.string.car_light_reverse
    CarLight.TURN_LEFT -> R.string.car_light_turn_left
    CarLight.TURN_RIGHT -> R.string.car_light_turn_right
}

internal val CarDoor.label get() = when (this) {
    CarDoor.FRONT_LEFT -> R.string.car_door_front_left
    CarDoor.FRONT_RIGHT -> R.string.car_door_front_right
    CarDoor.REAR_LEFT -> R.string.car_door_rear_left
    CarDoor.REAR_RIGHT -> R.string.car_door_rear_right
    CarDoor.BOOT -> R.string.car_door_boot
    CarDoor.BONNET -> R.string.car_door_bonnet
}
