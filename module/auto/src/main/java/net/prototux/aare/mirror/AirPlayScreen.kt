package net.prototux.aare.mirror

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Airplay
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.luna.feature.apple.AirPlayService
import com.example.luna.feature.apple.ApplePrefs
import net.prototux.aare.R
import net.prototux.aare.host.CarRuntime

/**
 * The screen an iPhone, iPad or Mac mirrors to this phone ([AirPlayService]), on the car's screen: first how to
 * connect, then the code to type, then the picture. The sound goes the way of the phone's other sound.
 */
@Composable
internal fun AirPlayScreen(runtime: CarRuntime, driving: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    var changes by remember { mutableIntStateOf(0) } // the service has no Compose state: read it again after each change
    DisposableEffect(Unit) {
        val listener = Runnable { changes++ }
        AirPlayService.addListener(listener)
        // In the car the picture belongs there, so the phone doesn't open its own screen for it.
        if (!runtime.onPhone) AirPlayService.onCar = true
        onDispose {
            AirPlayService.removeListener(listener)
            if (!runtime.onPhone) AirPlayService.onCar = false
        }
    }
    val (service, code, mirroring, aspect) = remember(changes) {
        AirPlayService.running.let { State(it, it?.code, it?.mirroring == true, it?.aspect ?: 0f) }
    }
    var asked by remember { mutableStateOf(false) }

    Box(modifier.background(if (mirroring) Color.Black else MaterialTheme.colorScheme.background)) {
        when {
            code != null -> Message(stringResource(com.example.luna.feature.apple.R.string.airplay_code, code), large = true)
            service != null && mirroring && driving -> PausedWhileDriving(runtime, stringResource(R.string.airplay_paused))
            service != null && mirroring -> AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).apply {
                        holder.addCallback(object : SurfaceHolder.Callback {
                            override fun surfaceCreated(holder: SurfaceHolder) = Unit
                            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = service.video.setSurface(holder.surface)
                            override fun surfaceDestroyed(holder: SurfaceHolder) = service.video.clearSurface(holder.surface)
                        })
                    }
                },
                modifier = if (aspect > 0f) Modifier.align(Alignment.Center).aspectRatio(aspect) else Modifier.fillMaxSize(),
            )
            service != null -> Message(stringResource(com.example.luna.feature.apple.R.string.airplay_ready_text, ApplePrefs.airPlayName(context)) +
                "\n" + stringResource(R.string.airplay_same_network))
            else -> Message(stringResource(if (asked) R.string.airplay_not_started else R.string.airplay_off)) {
                asked = true
                ApplePrefs.set(context, ApplePrefs.AIRPLAY, true)
                AirPlayService.sync(context)
            }
        }
    }
}

private data class State(val service: AirPlayService?, val code: String?, val mirroring: Boolean, val aspect: Float)

@Composable
private fun Message(text: String, large: Boolean = false, turnOn: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Airplay, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onBackground)
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onBackground,
            style = if (large) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium)
        turnOn?.let { Button(it) { Text(stringResource(R.string.airplay_turn_on)) } }
    }
}
