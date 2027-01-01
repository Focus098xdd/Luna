package net.prototux.aare.mirror

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import net.prototux.aare.R
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.media.Placeholder
import net.prototux.aare.notify.CarNotificationListener
import net.prototux.aare.service.ProjectionService

/**
 * LunaCast: the phone's screen on the car screen, for apps Luna can't host. Touches
 * go back to the phone through [MirrorTouchService]. While driving it only shows a navigation
 * app, which needs [MirrorTouchService] to know the app in front. It is paused, with no frames
 * sent and no touch replayed, while the phone is locked.
 */
@Composable
internal fun MirrorScreen(runtime: CarRuntime, driving: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val guidance by CarNotificationListener.guidance.collectAsState()
    val foreground by MirrorTouchService.foregroundApp.collectAsState()
    val navApps = KNOWN_NAVIGATION + listOfNotNull(guidance?.packageName)
    // Driving: only when the app in front is known to be a navigation app. An unknown one (no
    // accessibility service) could be anything, a video included, even while a route is guiding.
    val locked = rememberKeyguardLocked()
    val allowed = !locked && (!driving || (foreground != null && foreground in navApps))
    val sharing = ProjectionService.state.collectAsState().value.audioCapture
    var mirroring by remember { mutableStateOf(true) }

    DisposableEffect(Unit) {
        val back: () -> Boolean = { MirrorTouchService.instance?.back() == true }
        runtime.screenBack = back
        // The next screen installs its own handler before this one fades out: leave that one alone.
        onDispose {
            if (runtime.screenBack === back) runtime.screenBack = null
            PhoneMirror.detach()
        }
    }

    Box(modifier.background(Color.Black)) {
        if (allowed && sharing) {
            AndroidView(
                factory = { ctx ->
                    var surface: Surface? = null
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                surface = Surface(st)
                                mirroring = PhoneMirror.attach(runtime.projection(), surface!!, w, h, runtime.densityDpi)
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                                surface?.let { mirroring = PhoneMirror.attach(runtime.projection(), it, w, h, runtime.densityDpi) }
                            }
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                PhoneMirror.detach()
                                surface?.release(); surface = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
            // Touches are caught above the mirror and replayed on the phone. Not in the preview: there
            // the replayed touch would land on this same picture, again and again.
            if (!runtime.onPhone) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = down.uptimeMillis
                    val points = arrayListOf(down.position)
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        points += c.position
                        c.consume()
                        if (!c.pressed) {
                            replay(context, size.width, size.height, points.map { it.x to it.y }, c.uptimeMillis - start, viewConfiguration.touchSlop)
                            break
                        }
                    }
                }
            })
        }
        when {
            locked -> Placeholder(stringResource(R.string.mirror_locked_placeholder),
                loading = false, icon = Icons.Rounded.Lock)
            !allowed -> PausedWhileDriving(runtime,
                if (MirrorTouchService.instance == null) stringResource(R.string.mirror_driving_no_accessibility)
                else stringResource(R.string.mirror_driving_nav_only))
            !sharing || !mirroring -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(56.dp))
                Text(stringResource(R.string.lunacast_start_hint), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                Button({
                    LunaCastActivity.start(context)
                    if (!runtime.onPhone) runtime.notice(context.getString(R.string.lunacast), context.getString(R.string.lunacast_look_at_phone))
                }) { Text(stringResource(R.string.lunacast_start)) }
            }
            // The picture works without it: a line, not a cover.
            MirrorTouchService.instance == null && !runtime.onPhone -> Text(stringResource(R.string.mirror_need_accessibility),
                Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = 0.7f)).padding(12.dp), color = Color.White, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Says why the picture is paused, with a button for a passenger to go on: it holds until the car disconnects. */
@Composable
internal fun PausedWhileDriving(runtime: CarRuntime, why: String) {
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
        Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.PauseCircle, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Text(why, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button({ runtime.passengerWatches = true }) { Text(stringResource(R.string.passenger_watches)) }
    }
}

/** Whether the phone is locked (lock screen up or screen off), kept current from the screen and unlock broadcasts. */
@Composable
private fun rememberKeyguardLocked(): Boolean {
    val context = LocalContext.current
    val keyguard = remember { context.getSystemService(KeyguardManager::class.java) }
    var locked by remember { mutableStateOf(keyguard.isKeyguardLocked) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { locked = keyguard.isKeyguardLocked }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        locked = keyguard.isKeyguardLocked
        onDispose { context.unregisterReceiver(receiver) }
    }
    return locked
}

/** Replays a car gesture on the phone: car pixels to phone pixels, through the letterboxing. */
private fun replay(context: android.content.Context, viewW: Int, viewH: Int, points: List<Pair<Float, Float>>, durationMs: Long, slop: Float) {
    val touch = MirrorTouchService.instance ?: return
    val phone = PhoneMirror.phoneScreenSize(context)
    // The mirror keeps the phone's aspect ratio, centered.
    val scale = minOf(viewW.toFloat() / phone.x, viewH.toFloat() / phone.y)
    val ox = (viewW - phone.x * scale) / 2
    val oy = (viewH - phone.y * scale) / 2
    val mapped = points.map { (x, y) -> (x - ox) / scale to (y - oy) / scale }
        .filter { (x, y) -> x in 0f..phone.x.toFloat() && y in 0f..phone.y.toFloat() }
    if (mapped.isEmpty()) return
    val (x0, y0) = points.first()
    val moved = points.any { (x, y) -> kotlin.math.hypot(x - x0, y - y0) > slop }
    if (moved) touch.swipe(mapped.filterIndexed { i, _ -> i % 3 == 0 || i == mapped.lastIndex }, durationMs)
    else if (durationMs > 500) touch.swipe(listOf(mapped.first()), durationMs) // long press
    else touch.tap(mapped.first().first, mapped.first().second)
}

/** Navigation apps that can't be hosted, recognised even before they post guidance. */
private val KNOWN_NAVIGATION = net.prototux.aare.host.CarAppInfo.KNOWN_NAVIGATION_PACKAGES
