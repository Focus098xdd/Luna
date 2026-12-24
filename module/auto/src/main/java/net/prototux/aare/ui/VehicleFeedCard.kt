package net.prototux.aare.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.car.VehicleFeed
import net.prototux.aare.ui.car.feedStatus

/** Switches the vehicle feed ([VehicleFeed]) on and shows what the sending device needs: address and code. */
@Composable
internal fun VehicleFeedCard(settings: Settings) {
    val context = LocalContext.current
    var on by remember { mutableStateOf(settings.vehicleFeed) }
    var code by remember { mutableStateOf(if (on) settings.vehicleFeedCode else "") }
    var asked by remember { mutableStateOf(0) } // draws the status again after the answer
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked++ }
    Section(stringResource(R.string.feed_title)) {
        Toggle(stringResource(R.string.feed_toggle), stringResource(R.string.feed_hint), on) {
            on = it
            if (it) code = settings.vehicleFeedCode
            settings.vehicleFeed = it
            if (it && VehicleFeed.needsPermission(context)) permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        @Suppress("UNUSED_EXPRESSION") asked
        Text(feedStatus(on), style = MaterialTheme.typography.titleSmall)
        if (!on) return@Section
        Spacer(Modifier.height(12.dp))
        SelectionContainer {
            val addresses = remember(asked) { VehicleFeed.addresses() }
            Text(
                stringResource(R.string.feed_address) + ": " + (addresses.joinToString(" / ") { "$it:${VehicleFeed.PORT}" }.ifEmpty { stringResource(R.string.feed_no_network) }) +
                    "\n" + stringResource(R.string.feed_code) + ": " + code,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.feed_code_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = {
                val clip = ClipData.newPlainText("code", code)
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
            }) { Text(stringResource(R.string.feed_copy)) }
            OutlinedButton(onClick = { code = settings.newVehicleFeedCode() }) { Text(stringResource(R.string.feed_new_code)) }
        }
    }
}
