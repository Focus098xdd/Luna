package net.prototux.aare.ui

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import net.prototux.aare.R
import net.prototux.aare.car.CarData
import net.prototux.aare.car.CarDoor
import net.prototux.aare.car.TestDrive
import net.prototux.aare.car.VehicleFeed
import net.prototux.aare.car.withFeed

/** Outside the page: turning the phone, as the full screen does, makes the page anew. */
private var car by mutableStateOf(TestDrive())

/**
 * Drives a pretend car ([TestDrive]) while this page is open: the previews show what a real one would.
 * Steps aside for a connected car or a vehicle feed.
 */
@Composable
internal fun TestDriveCard(carConnected: Boolean, openCarScreen: () -> Unit) {
    val feed by VehicleFeed.status.collectAsState()
    val busy = carConnected || feed.peer != null
    if (busy) {
        Section(stringResource(R.string.test_title)) { Text(stringResource(R.string.test_busy)) }
        return
    }
    LaunchedEffect(Unit) {
        while (true) {
            car = car.step(0.1f)
            val values = car.json()
            if (VehicleFeed.status.value.peer == null) CarData.feed { it.withFeed(values, System.currentTimeMillis()) }
            TestDrive.moving.value = car.kmh > 1
            delay(100)
        }
    }
    val activity = LocalContext.current as? Activity
    DisposableEffect(Unit) {
        onDispose {
            if (activity?.isChangingConfigurations == true) return@onDispose
            car = TestDrive()
            TestDrive.moving.value = false
            if (VehicleFeed.status.value.peer == null) CarData.feed { CarData.State() }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Section(stringResource(R.string.test_drive)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("${car.kmh.toInt()}", style = MaterialTheme.typography.displayMedium)
                Text(" " + stringResource(R.string.car_data_speed_unit), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(openCarScreen) { Text(stringResource(R.string.test_open_screen)) }
            }
            Spacer(Modifier.height(12.dp))
            Choice(listOf("P", "R", "N", "D"), listOf("P", "R", "N", "D"), car.gear, { car.canShift(it) }) { car = car.copy(gear = it) }
            Spacer(Modifier.height(12.dp))
            // One foot: a pedal lets go of the other.
            Percent(R.string.test_accelerator, car.accelerator) { car = car.copy(accelerator = it, brake = 0f) }
            Percent(R.string.test_brake, car.brake) { car = car.copy(brake = it, accelerator = 0f) }
            Percent(R.string.test_charge, car.charge / 100f) { car = car.copy(charge = (it * 100).roundToInt()) }
            Switchable(R.string.luna_parking_brake, car.parkingBrake) { car = car.copy(parkingBrake = it) }
        }
        Section(stringResource(R.string.car_data_lights)) {
            Text(stringResource(R.string.car_light_head), style = MaterialTheme.typography.bodyMedium)
            Choice(listOf("off", "on", "high"), listOf(R.string.test_off, R.string.test_low, R.string.test_high).map { stringResource(it) }, car.headlights) { car = car.copy(headlights = it) }
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.test_turn), style = MaterialTheme.typography.bodyMedium)
            Choice(listOf("left", "none", "right"), listOf(R.string.test_left, R.string.test_off, R.string.test_right).map { stringResource(it) }, car.turn) { car = car.copy(turn = it) }
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switchable(R.string.luna_hazard, car.hazard) { car = car.copy(hazard = it) }
                Switchable(R.string.luna_fog, car.fog) { car = car.copy(fog = it) }
            }
        }
        Section(stringResource(R.string.test_doors)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CarDoor.entries.sortedByDescending { it.lid }.forEach { door -> Switchable(door.label, door in car.open) { car = car.copy(open = if (it) car.open + door else car.open - door) } }
            }
        }
        Text(stringResource(R.string.test_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Choice(values: List<String>, labels: List<String>, chosen: String, can: (String) -> Boolean = { true }, choose: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        values.forEachIndexed { i, v ->
            SegmentedButton(v == chosen, { choose(v) }, SegmentedButtonDefaults.itemShape(i, values.size), enabled = can(v), icon = {}) { Text(labels[i], maxLines = 1) }
        }
    }
}

@Composable
private fun Percent(label: Int, value: Float, change: (Float) -> Unit) {
    val name = stringResource(label)
    Row(Modifier.fillMaxWidth()) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text("${(value * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
    }
    Slider(value, change, Modifier.semantics { contentDescription = name })
}

@Composable
private fun Switchable(label: Int, on: Boolean, change: (Boolean) -> Unit) = FilterChip(on, { change(!on) }, { Text(stringResource(label)) })
