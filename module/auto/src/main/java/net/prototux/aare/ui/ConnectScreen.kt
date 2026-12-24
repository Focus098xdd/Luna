package net.prototux.aare.ui

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings as AndroidSettings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import net.prototux.aare.DiagAapLog
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.mirror.LunaCastActivity
import net.prototux.aare.service.ProjectionService
import net.prototux.aare.transport.wireless.WirelessConnector

/** The phone app's first page: what the car connection is doing, and the two ways to connect. */
@Composable
internal fun ConnectScreen(
    settings: Settings, state: ProjectionService.State, refresh: Int, previewRuntime: CarRuntime, setup: @Composable () -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().systemBarsPadding(),
        contentPadding = TabContentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { StatusCard(state, previewRuntime) }
        if (!state.connected) {
            item { WirelessCard(settings, state, refresh) }
            item { UsbCard() }
            item { AndroidAutoConflictCard() }
        }
        item { LunaCastCard(state) }
        item { setup() }
        item { About() }
    }
}

@Composable
private fun isConnecting(state: ProjectionService.State) =
    !state.connected && state.status == stringResource(R.string.notif_status_connecting_wirelessly)

@Composable
private fun StatusCard(state: ProjectionService.State, previewRuntime: CarRuntime) {
    val ctx = LocalContext.current
    val connecting = isConnecting(state)
    val preview = { ctx.startActivity(Intent(ctx, CarPreviewActivity::class.java)) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.ic_luna_car), null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        state.connected -> state.headUnit.ifBlank { stringResource(R.string.setup_status_connected_caps) }
                        connecting -> state.status
                        else -> stringResource(R.string.notif_status_not_connected)
                    },
                    style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val detail = listOf(state.transport, state.video).filter { it.isNotBlank() }.joinToString(" · ")
                if (state.connected && detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (connecting) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
            else if (state.connected) Box(Modifier.size(12.dp).clip(CircleShape).background(Color(0xFF2FA36B)))
        }
        Spacer(Modifier.height(16.dp))
        LiveCarPreview(previewRuntime, Modifier.fillMaxWidth().aspectRatio(16f / 9f), preview)
        state.pendingTrust?.let { p ->
            Spacer(Modifier.height(12.dp))
            val label = stringResource(if (p.changed) R.string.setup_trust_new_cert else R.string.setup_trust_head_unit)
            Button({ ProjectionService.trust(ctx, p.peerKey, p.fingerprint) }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_trust_fingerprint_suffix, label, p.fingerprint.take(16)))
            }
        }
        state.lastError?.let {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.setup_status_last_error, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(8.dp))
        Row {
            TextButton(preview) { Text(stringResource(R.string.setup_preview_car_screen)) }
            Spacer(Modifier.weight(1f))
            if (state.connected) Button({ ProjectionService.stop(ctx) }) { Text(stringResource(R.string.setup_disconnect)) }
            else if (connecting) TextButton({ ProjectionService.stop(ctx) }) { Text(stringResource(R.string.connect_cancel)) }
        }
    }
}

/** Paired Bluetooth devices, split into the ones that look like a car and the rest. */
private class Paired(val cars: List<BluetoothDevice>, val others: List<BluetoothDevice>)

@SuppressLint("MissingPermission") // only called once WirelessConnector.missingPermissions() is empty
private fun paired(adapter: BluetoothAdapter): Paired {
    // Adapters don't always publish the Android Auto service (see WirelessConnector.findBondedByName),
    // so a device that calls itself car audio counts too, and the rest stays one tap away.
    val (cars, others) = adapter.bondedDevices.orEmpty().sortedBy { it.name ?: it.address }.partition {
        WirelessConnector.isHeadUnit(it) || it.bluetoothClass?.deviceClass in
            setOf(BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE)
    }
    return Paired(cars, others)
}

@Composable
private fun WirelessCard(settings: Settings, state: ProjectionService.State, refresh: Int) {
    val ctx = LocalContext.current
    var auto by remember { mutableStateOf(settings.wireless) }
    var showOthers by remember { mutableStateOf(false) }
    // Bluetooth switched on/off or a car paired while this page is open (the quick settings don't pause it).
    var changes by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) { changes++ } }
        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply { addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED) }
        ContextCompat.registerReceiver(ctx, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { ctx.unregisterReceiver(receiver) }
    }
    val connector = remember { WirelessConnector(ctx, DiagAapLog) }
    val askPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        changes++
        // Refused for good: Android no longer shows the dialog, so the app's settings page is the way.
        if (result.values.any { !it }) ctx.startSafely(appDetails(ctx))
    }
    val missing = remember(refresh, changes) { connector.missingPermissions() }
    val adapter = remember { ctx.getSystemService(BluetoothManager::class.java)?.adapter }
    val devices = remember(refresh, changes) {
        if (missing.isEmpty() && adapter?.isEnabled == true) runCatching { paired(adapter) }.getOrNull() else null
    }
    val busy = isConnecting(state)
    val openBluetooth = { ctx.startSafely(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS), Intent(AndroidSettings.ACTION_SETTINGS)) }

    Section(stringResource(R.string.setup_toggle_wireless_title)) {
        when {
            adapter == null -> Hint(stringResource(R.string.connect_no_bluetooth))
            missing.isNotEmpty() -> {
                Hint(stringResource(R.string.connect_permissions_hint))
                Button({ askPermissions.launch(missing.toTypedArray()) }) { Text(stringResource(R.string.connect_allow)) }
            }
            devices == null -> {
                Hint(stringResource(R.string.connect_bluetooth_off))
                Button(openBluetooth) { Text(stringResource(R.string.connect_open_bluetooth)) }
            }
            else -> {
                if (devices.cars.isEmpty()) Hint(stringResource(R.string.connect_no_cars))
                (if (showOthers) devices.cars + devices.others else devices.cars).forEach { DeviceRow(it, enabled = !busy) }
                Row {
                    TextButton(openBluetooth) { Text(stringResource(R.string.connect_pair_new)) }
                    if (devices.others.isNotEmpty() && !showOthers) TextButton({ showOthers = true }) { Text(stringResource(R.string.connect_show_all)) }
                }
            }
        }
        if (adapter != null) Toggle(stringResource(R.string.connect_auto_title), stringResource(R.string.setup_toggle_wireless_subtitle), auto) {
            auto = it; settings.wireless = it
            if (it && missing.isEmpty()) ProjectionService.probeWireless(ctx)
        }
    }
}

@SuppressLint("MissingPermission") // the list is only read with the permission
@Composable
private fun DeviceRow(device: BluetoothDevice, enabled: Boolean) {
    val ctx = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(device.name ?: device.address, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(12.dp))
        Button({ ProjectionService.startWireless(ctx, device.address) }, enabled = enabled) { Text(stringResource(R.string.setup_action_connect)) }
    }
}

@Composable
private fun UsbCard() {
    val ctx = LocalContext.current
    Section(stringResource(R.string.connect_usb_title)) {
        Hint(stringResource(R.string.connect_usb_hint))
        Button(
            { if (!ProjectionService.probeUsb(ctx)) Toast.makeText(ctx, R.string.connect_usb_none, Toast.LENGTH_LONG).show() },
            colors = ButtonDefaults.filledTonalButtonColors(),
        ) { Text(stringResource(R.string.connect_usb_check)) }
    }
}

/** LunaCast's switch on the phone: Android asks its question here, not in the car. */
@Composable
private fun LunaCastCard(state: ProjectionService.State) {
    val ctx = LocalContext.current
    Section(stringResource(R.string.lunacast)) {
        Hint(stringResource(R.string.lunacast_hint))
        if (state.audioCapture) Button({ ProjectionService.stopSharing() }, colors = ButtonDefaults.filledTonalButtonColors()) { Text(stringResource(R.string.lunacast_stop)) }
        else Button({ LunaCastActivity.start(ctx) }) { Text(stringResource(R.string.lunacast_start)) }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
