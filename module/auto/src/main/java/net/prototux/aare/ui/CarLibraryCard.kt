package net.prototux.aare.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.car.CarLibrary
import net.prototux.aare.car.CarModel3d
import net.prototux.aare.car.ModelSetup
import net.prototux.aare.car.CarPhoto
import net.prototux.aare.ui.car.CarLibraryTiles
import net.prototux.aare.ui.car.rememberCars

/** A model being turned: [carId] is null for a new car. */
private class Turning(val file: File, val name: String, val carId: String?, val setup: ModelSetup = ModelSetup())

/** The car library on the phone (Customize tab): choose, add from a 3D model or a photo, turn and remove. */
@Composable
internal fun CarLibraryCard(settings: Settings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cars = rememberCars()
    // Read again with the list, so a car added or removed here (or in the car) shows as chosen.
    var chosen by remember(cars) { mutableStateOf(settings.carModel) }
    var busy by remember { mutableStateOf(false) }
    var turning by remember { mutableStateOf<Turning?>(null) }
    fun toast(text: Int) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    fun work(failed: Int, block: () -> Boolean) {
        busy = true
        scope.launch {
            if (!withContext(Dispatchers.IO) { runCatching(block).getOrDefault(false) }) toast(failed)
            busy = false
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) work(R.string.car_library_failed) {
            CarPhoto.fromUri(context, uri)?.let { photo ->
                CarLibrary.add(context, displayName(context, uri).carName(), CarLibrary.newView(context).also { CarLibrary.write(it, 0, photo) }, null)
            } != null
        }
    }
    // Any file: phones don't know these types. Several, as an .obj has its colours in an .mtl.
    val modelPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) work(R.string.vehicle_model_failed) {
            turning = CarModel3d.import(context, uris)?.let { (file, uri) -> Turning(file, displayName(context, uri).carName(), null) }
            turning != null
        }
    }
    turning?.let { t ->
        VehicleModelDialog(
            t.file, t.setup,
            onView = { view ->
                turning = null
                work(R.string.car_library_failed) {
                    if (t.carId != null) { CarLibrary.setView(context, t.carId, view); true }
                    else CarLibrary.add(context, t.name, view, t.file).also { t.file.delete() } != null
                }
            },
            onFailed = { toast(R.string.vehicle_model_failed); turning = null },
            onDismiss = { turning = null },
        )
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.car_library_title), style = MaterialTheme.typography.bodyLarge)
        CarLibraryTiles(cars, chosen) { id ->
            chosen = id
            work(R.string.car_library_failed) { CarLibrary.choose(context, id); true }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(R.string.car_library_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.vehicle_model_formats), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { modelPicker.launch("*/*") }, enabled = !busy) { Text(stringResource(R.string.vehicle_model_add)) }
            Button(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = !busy) { Text(stringResource(R.string.vehicle_photo_add)) }
            cars.firstOrNull { it.id == chosen }?.let { car ->
                car.model?.let { file ->
                    OutlinedButton(onClick = { turning = Turning(file, car.name, car.id, car.setup) }, enabled = !busy) { Text(stringResource(R.string.car_library_turn)) }
                }
                OutlinedButton(onClick = { work(R.string.car_library_failed) { CarLibrary.delete(context, car.id); true } }, enabled = !busy) { Text(stringResource(R.string.vehicle_photo_remove)) }
            }
        }
    }
}

private fun String.carName() = substringBeforeLast('.').take(40)
