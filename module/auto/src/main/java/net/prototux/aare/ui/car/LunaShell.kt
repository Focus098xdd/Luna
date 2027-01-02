package net.prototux.aare.ui.car

import android.content.Context
import android.os.Build
import android.provider.Settings.Global
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.prototux.aare.host.templates.LocalObstructions
import net.prototux.aare.host.templates.ObstructionRegistry
import net.prototux.aare.host.templates.obstructsMap
import net.prototux.aare.R
import net.prototux.aare.car.CarData
import net.prototux.aare.car.CarLight
import net.prototux.aare.host.CarRuntime
import net.prototux.aare.host.templates.CarFormat
import net.prototux.aare.ui.theme.LocalCarDimens
import net.prototux.aare.ui.theme.SourceSans
import net.prototux.aare.ui.theme.scaled

/** The light and dark versions of the "Tesla Dashboard UI Component Library" Figma page. The dock is black in both. */
internal class LunaColors(night: Boolean) {
    val map = if (night) Color(0xFF2B2B2B) else Color(0xFFF3F3F3)
    val panelTop = if (night) Color(0xFF1C1C1C) else Color(0xFFFBFBFB)
    val panelBottom = if (night) Color(0xFF161616) else Color(0xFFE4E4E4)
    val card = if (night) Color(0xFF3A3A3A) else Color(0xFFF7F7F7)
    val float = if (night) Color(0xE6101010) else Color(0xE6F0F0F0)
    val ink = if (night) Color(0xFFF2F2F2) else Color(0xFF171717)
    val muted = if (night) Color(0xFFA6A6A6) else Color(0xFF666666)
    val line = if (night) Color(0xFF444444) else Color(0xFFD6D6D6)
    val speed = if (night) Color(0xFFB0B0B0) else Color(0xFF5C5C5C)
}

private val Dock = Color(0xFF0A0A0A)
private val DockInk = Color(0xFFD8D8D8)
private val Green = Color(0xFF1FB141)
private val Blue = Color(0xFF2E7BFF)
internal val LunaRed = Color(0xFFE5342B)

/**
 * "Luna": the car's own panel beside the map (or the open app), over a black dock of apps. The app
 * menu floats over the map. Drawn for 1920x1200: `u` is one of those pixels on this screen.
 */
@Composable
internal fun LunaShell(
    state: CarUiState,
    actions: CarActions,
    appContent: @Composable (CarAppEntry, Modifier) -> Unit,
    navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    overlay: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = remember(state.night) { LunaColors(state.night) }
    val type = MaterialTheme.typography
    val scheme = MaterialTheme.colorScheme.copy(
        primary = c.ink, onPrimary = c.card, primaryContainer = c.ink, onPrimaryContainer = c.card,
        background = c.map, onBackground = c.ink, surface = c.map, onSurface = c.ink, onSurfaceVariant = c.muted,
        surfaceContainer = c.map, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card,
        secondaryContainer = c.line, onSecondaryContainer = c.ink, outlineVariant = c.line, outline = c.muted.copy(alpha = 0.5f),
    )
    MaterialTheme(colorScheme = scheme, typography = remember(type) { type.scaled(0.85f) }) {
        CompositionLocalProvider(LocalContentColor provides c.ink) {
            BoxWithConstraints(Modifier.fillMaxSize().background(Dock).then(modifier)) {
                // The large car makes way for an app, and for the map when the car drives off.
                val moving = CarData.state.collectAsState().value.isMoving
                LaunchedEffect(state.screen) { if (state.screen is CarScreen.App) state.carFull = false }
                LaunchedEffect(moving, state.drivingRestricted) { if (moving || state.drivingRestricted) state.carFull = false }
                val portrait = maxHeight > maxWidth
                val u = (if (portrait) maxWidth else maxHeight) / 1200
                val stage: @Composable (Modifier) -> Unit = { LunaStage(state, actions, appContent, navMap, c, u, it) }
                val panel: @Composable (Modifier) -> Unit = { LunaPanel(state, actions, c, u, it) }
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        // The large car is the panel over the whole screen: the same live 3D view, so it needn't load again.
                        val full = state.carFull && state.live3d
                        if (portrait) Column(Modifier.fillMaxSize()) {
                            if (!full) stage(Modifier.weight(2f).fillMaxWidth())
                            panel(Modifier.weight(1f).fillMaxWidth())
                        } else Row(Modifier.fillMaxSize()) {
                            // The panel sits next to the driver, or where the side bar setting puts it.
                            if (!state.railOnRight) panel(Modifier.weight(1f).fillMaxHeight())
                            if (!full) stage(Modifier.weight(2f).fillMaxHeight())
                            if (state.railOnRight) panel(Modifier.weight(1f).fillMaxHeight())
                        }
                        if (state.screen == CarScreen.Launcher) LunaAppMenu(state, actions, Modifier.align(Alignment.BottomCenter))
                        overlay(Modifier.align(Alignment.BottomCenter))
                        NoticeOverlay(state, actions, Modifier.align(Alignment.TopCenter))
                        CallOverlay(state, actions, Modifier.align(Alignment.TopCenter))
                    }
                    LunaDock(state, actions, u)
                }
            }
        }
    }
}

/** A size from the drawing in this screen's scale, but never too small to read. */
@Composable
internal fun lunaText(px: Int, u: Dp, color: Color, weight: FontWeight = FontWeight.Medium): TextStyle {
    val size = with(LocalDensity.current) { (u * px * 0.9f).coerceAtLeast(12.dp).toSp() }
    return TextStyle(fontFamily = SourceSans, fontWeight = weight, fontSize = size, color = color)
}

// ---------------------------------------------------------------- map or app

@Composable
private fun LunaStage(
    state: CarUiState, actions: CarActions,
    appContent: @Composable (CarAppEntry, Modifier) -> Unit, navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    c: LunaColors, u: Dp, modifier: Modifier,
) {
    val app = (state.screen as? CarScreen.App)?.let { state.app(it.appId) }
    Box(modifier.background(c.map)) {
        if (app != null) {
            // Apps draw their own header at the top, so the status row gets its own space instead of covering it.
            Column(Modifier.fillMaxSize()) {
                LunaStatusRow(state, u, c.ink, Modifier.background(c.panelTop))
                appContent(app, Modifier.weight(1f).fillMaxWidth())
            }
        } else {
            // The map keeps what matters beside what lies over it.
            val over = remember { ObstructionRegistry() }
            CompositionLocalProvider(LocalCarDimens provides LocalCarDimens.current.copy(cardRadius = 0.dp), LocalObstructions provides over) {
                NavCard(state, actions, navMap, Modifier.fillMaxSize())
            }
            CompositionLocalProvider(LocalObstructions provides over) {
                LunaStatusRow(state, u, Color.White, Modifier.obstructsMap().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.6f), Color.Transparent))))
                // Directions from an app on the phone already fill the map (NavCard's guidance card).
                if (state.phoneGuidance == null) LunaNavigateBox(state, actions, c, u, Modifier.align(if (state.railOnRight) Alignment.TopEnd else Alignment.TopStart).padding(start = u * 32, end = u * 32, top = (u * 76).coerceAtLeast(38.dp)).obstructsMap())
            }
        }
    }
}

@Composable
internal fun LunaStatusRow(state: CarUiState, u: Dp, color: Color, modifier: Modifier) {
    val context = LocalContext.current
    val phone = remember { phoneName(context) }
    val battery by produceState<Int?>(null) {
        while (true) {
            value = withContext(Dispatchers.Default) { runCatching { PhoneStatusInfo.read(context).battery }.getOrNull() }
            delay(15_000)
        }
    }
    val time by produceState(clockText(context)) {
        while (true) {
            delay(1_000 - System.currentTimeMillis() % 1_000 + 5)
            value = clockText(context)
        }
    }
    val style = lunaText(25, u, color)
    Row(
        modifier.fillMaxWidth().height((u * 66).coerceAtLeast(32.dp)).padding(horizontal = u * 32),
        horizontalArrangement = Arrangement.spacedBy(u * 40), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(time, style = style, maxLines = 1)
        state.weather?.let { Text("${it.temperature} ${if (it.unit.endsWith("F")) "°F" else "°C"}", style = style, maxLines = 1) }
        Text(battery?.let { "$phone ($it%)" } ?: phone, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
    }
}

/** "Navigate" opens the navigation app; on a trip the next turn takes its place. */
@Composable
private fun LunaNavigateBox(state: CarUiState, actions: CarActions, c: LunaColors, u: Dp, modifier: Modifier) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(u * 8)
    val nav = state.navApp()
    val trip = state.trip
    val step = trip?.steps?.firstOrNull()
    val open = { if (nav != null) actions.openApp(nav) else actions.openLauncher() }
    val box = modifier.shadow(u * 8, shape).clip(shape).background(c.float).carFocusHighlight(shape).clickable(onClick = open)
    if (step != null) {
        Column(box.width((u * 480).coerceAtLeast(220.dp)).padding(u * 28)) {
            state.tripArrow?.let {
                Image(it, null, Modifier.size((u * 110).coerceAtLeast(56.dp)), colorFilter = ColorFilter.tint(c.ink))
                Spacer(Modifier.height(u * 12))
            }
            trip.stepTravelEstimates.firstOrNull()?.remainingDistance?.let {
                Text(CarFormat.distance(it.displayDistance, it.displayUnit), style = lunaText(52, u, c.ink, FontWeight.SemiBold))
            }
            val road = (step.road ?: step.cue ?: trip.currentRoad)?.toString().orEmpty()
            if (road.isNotBlank()) Text(road, style = lunaText(30, u, c.ink), maxLines = 2, overflow = TextOverflow.Ellipsis)
            trip.destinationTravelEstimates.firstOrNull()?.arrivalTimeAtDestination?.let {
                Spacer(Modifier.height(u * 12))
                Text(stringResource(R.string.cluster_arrival_time, DateFormat.getTimeFormat(context).format(it.timeSinceEpochMillis)), style = lunaText(26, u, c.muted))
            }
        }
    } else {
        Row(box.width((u * 430).coerceAtLeast(180.dp)).height((u * 84).coerceAtLeast(52.dp)).padding(horizontal = u * 28), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = c.ink, modifier = Modifier.size((u * 36).coerceAtLeast(22.dp)))
            Spacer(Modifier.width(u * 20))
            Text(stringResource(R.string.luna_navigate), style = lunaText(28, u, c.ink), maxLines = 1)
        }
    }
}

private fun clockText(context: Context): String =
    DateFormat.format(if (DateFormat.is24HourFormat(context)) "HH:mm" else "hh:mm a", System.currentTimeMillis()).toString()

/** The name the owner gave the phone (Settings > About phone), else its model. */
private fun phoneName(context: Context): String =
    runCatching { Global.getString(context.contentResolver, Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

// ---------------------------------------------------------------- the car's panel

/** The letter to light up for [CarData.State.gearName], or null when the car doesn't say. */
internal fun gearLetter(gearName: String?): String? = when {
    gearName == "park" -> "P"
    gearName == "reverse" -> "R"
    gearName == "neutral" -> "N"
    gearName == "drive" || gearName?.startsWith("gear ") == true -> "D"
    else -> null
}

/** Gear, charge, speed, warning lights and the car itself, all from what the car reports, over the music. */
@Composable
private fun LunaPanel(state: CarUiState, actions: CarActions, c: LunaColors, u: Dp, modifier: Modifier) {
    val context = LocalContext.current
    val car by CarData.state.collectAsState()
    val gps by rememberGpsSpeedKmh()
    val photo = rememberCarPicture()
    val speed = car.speed?.value?.metersPerSecond?.times(3.6f) ?: gps

    val full = state.carFull && state.live3d
    var places by remember { mutableStateOf(CarPlaces()) }

    Column(modifier.background(if (full) lunaFloor(state.night) else Brush.verticalGradient(listOf(c.panelTop, c.panelBottom)))) {
        if (full) Row(Modifier.fillMaxWidth()) {
            LunaGearRow(car, c, u, Modifier.width(u * 640))
            Spacer(Modifier.weight(1f))
            LunaStatusRow(state, u, c.ink, Modifier.width(u * 760))
        } else {
            LunaGearRow(car, c, u, Modifier.fillMaxWidth())
            Box(Modifier.fillMaxWidth().padding(horizontal = u * 24).height(1.dp).background(c.line))
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val lamp = (u * 48).coerceAtLeast(24.dp)
            val levels = rememberLightLevels()
            // The car's own word, even when a passenger may use everything.
            val parked = !state.drivingRestricted && !car.isMoving
            val still = Modifier.fillMaxHeight(0.86f).fillMaxWidth(0.72f)
            // On a very wide screen the large car has its cards beside it, else below.
            val wide = maxWidth > maxHeight * 2.6f
            val room = if (!full) Modifier else Modifier.padding(bottom = if (wide) u * 24 else (u * 96).coerceAtLeast(52.dp) + (u * 90).coerceAtLeast(48.dp) + u * 48)
            if (full) LunaShadow(places, state.night, room)
            if (state.live3d) LiveCar(photo, car, levels, parked, still, room.fillMaxSize(), full) { if (full) places = it }
            else photo?.let { CarPicture(it, levels, still.align(Alignment.Center)) }
            Column(Modifier.padding(horizontal = u * 24, vertical = u * 14), verticalArrangement = Arrangement.spacedBy(u * 14)) {
                if (!full) speed?.let {
                    Column {
                        Text("${it.toInt()}", style = lunaText(84, u, c.speed))
                        Text(stringResource(R.string.car_data_speed_unit), style = lunaText(20, u, c.muted))
                    }
                }
                LunaLamps(car, lamp)
            }
            LunaTurnSignals(car, levels, Modifier.align(if (full) Alignment.Center else Alignment.BottomCenter).fillMaxWidth().padding(horizontal = lamp + u * 40, vertical = u * 14), lamp)
            if (full) {
                car.doors?.value?.let { LunaCallouts(it, places, c, u, room) }
                LunaCarCards(state, actions, c, u, wide, Modifier.align(Alignment.BottomCenter))
            }
            if (state.live3d && parked) Box(Modifier.align(Alignment.TopEnd).padding(u * 14)) {
                if (full) RoundButton(Icons.Rounded.CloseFullscreen, R.string.luna_car_small) { state.carFull = false }
                else RoundButton(Icons.Rounded.OpenInFull, R.string.luna_car_large) { actions.goHome(); state.carFull = true }
            }
        }
        if (!full) LunaMedia(state, actions, c, u, Modifier.fillMaxWidth().padding(u * 14))
    }
}

/** The gear, and what is left in the battery or tank. */
@Composable
internal fun LunaGearRow(car: CarData.State, c: LunaColors, u: Dp, modifier: Modifier) {
    val gear = gearLetter(car.gearName)
    val fuel = car.fuel?.value
    Row(modifier.height((u * 66).coerceAtLeast(32.dp)).padding(horizontal = u * 24), verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(u * 7)) {
            listOf("P", "R", "N", "D").forEach { Text(it, style = lunaText(25, u, if (it == gear) c.ink else Color(0xFF8E8E8E), FontWeight.SemiBold)) }
        }
        Spacer(Modifier.weight(1f))
        fuel?.levelPercent?.let {
            Text(listOfNotNull("$it%", fuel.rangeKm?.let { km -> "$km km" }).joinToString(" · "), style = lunaText(23, u, c.ink))
            Spacer(Modifier.width(u * 12))
            LunaBattery(it, c, u)
        }
    }
}

@Composable
internal fun ColumnScope.LunaLamps(car: CarData.State, size: Dp) =
    lunaWarnings(car).forEach { Icon(painterResource(it.icon), stringResource(it.label), Modifier.size(size), tint = it.color) }

/** Turn signals on the car's own side, blinking like the real ones; both for the hazard lights. */
@Composable
internal fun LunaTurnSignals(car: CarData.State, levels: Map<CarLight, Float>, modifier: Modifier, size: Dp) {
    val (left, right) = lunaTurnSignals(car)
    Row(modifier) {
        if (left) LunaTurnSignal(R.drawable.ic_luna_turn_left, R.string.luna_turn_left, CarLight.TURN_LEFT in levels, Modifier.size(size))
        Spacer(Modifier.weight(1f))
        if (right) LunaTurnSignal(R.drawable.ic_luna_turn_right, R.string.luna_turn_right, CarLight.TURN_RIGHT in levels, Modifier.size(size))
    }
}

@Composable
private fun LunaTurnSignal(icon: Int, label: Int, lit: Boolean, modifier: Modifier) =
    Icon(painterResource(icon), stringResource(label), modifier, tint = Green.copy(alpha = if (lit) 1f else 0.15f))

/** The left and the right turn signal. */
internal fun lunaTurnSignals(car: CarData.State): Pair<Boolean, Boolean> {
    val lights = car.lights?.value
    val both = lights?.hazard == true
    return (both || lights?.turn == CarData.Turn.LEFT) to (both || lights?.turn == CarData.Turn.RIGHT)
}

internal class LunaWarning(val icon: Int, val label: Int, val color: Color)

/** The lamps to show, only those the car reports as on. Turn signals have their own place. */
internal fun lunaWarnings(car: CarData.State): List<LunaWarning> = buildList {
    fun lamp(icon: Int, label: Int, color: Color) = add(LunaWarning(icon, label, color))
    val lights = car.lights?.value
    if (lights?.hazard == true) lamp(R.drawable.ic_luna_hazard, R.string.luna_hazard, LunaRed)
    when (lights?.headLights) {
        CarData.HeadLights.ON -> lamp(R.drawable.ic_luna_low_beam, R.string.luna_lights_on, Green)
        CarData.HeadLights.HIGH -> lamp(R.drawable.ic_luna_high_beam, R.string.luna_high_beam, Blue)
        else -> {}
    }
    if (lights?.fog == true) lamp(R.drawable.ic_luna_fog, R.string.luna_fog, Green)
    if (car.parkingBrake?.value == true) lamp(R.drawable.ic_luna_parking_brake, R.string.luna_parking_brake, LunaRed)
    if (car.doors?.value?.anyOpen == true) lamp(R.drawable.ic_luna_door_open, R.string.luna_door_open, LunaRed)
}

/** The Figma battery: a 32x16 body filled from the left, red at a quarter or less, and a small tip. */
@Composable
private fun LunaBattery(percent: Int, c: LunaColors, u: Dp) {
    val height = (u * 16).coerceAtLeast(9.dp)
    Canvas(Modifier.size(width = height * 36 / 16, height = height)) {
        val px = size.height / 16
        drawRoundRect(c.line, size = Size(32 * px, 16 * px), cornerRadius = CornerRadius(2 * px))
        drawRoundRect(if (percent <= 25) LunaRed else c.ink, size = Size(32 * px * percent.coerceIn(0, 100) / 100, 16 * px), cornerRadius = CornerRadius(px))
        drawRoundRect(c.line, topLeft = Offset(33 * px, 5 * px), size = Size(3 * px, 6 * px), cornerRadius = CornerRadius(px))
    }
}

@Composable
internal fun LunaMedia(state: CarUiState, actions: CarActions, c: LunaColors, u: Dp, modifier: Modifier) {
    val np = state.nowPlaying
    val app = state.app(np?.appId ?: state.activeMediaAppId)
    val shape = RoundedCornerShape(u * 10)
    val artSize = (u * 96).coerceAtLeast(52.dp)
    Column(modifier.shadow(u * 10, shape).clip(shape).background(c.card)) {
        Row(
            Modifier.fillMaxWidth().carFocusHighlight(shape).clickable { app?.let(actions::openApp) ?: actions.openLauncher() },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (np?.art != null) Image(np.art.asImageBitmap(), null, Modifier.size(artSize), contentScale = ContentScale.Crop)
            else Box(Modifier.size(artSize).background(c.line), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MusicNote, null, tint = c.muted) }
            Column(Modifier.weight(1f).padding(horizontal = u * 20)) {
                Text(np?.title ?: app?.label ?: stringResource(R.string.media_fallback_label), style = lunaText(27, u, c.ink, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(np?.subtitle ?: stringResource(R.string.media_nothing_playing), style = lunaText(21, u, c.muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val progress = if (np != null && np.durationMs > 0) (np.positionMs.toFloat() / np.durationMs).coerceIn(0f, 1f) else 0f
        Box(Modifier.fillMaxWidth().height(2.dp).background(c.line)) { Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(c.ink)) }
        Row(Modifier.fillMaxWidth().height((u * 90).coerceAtLeast(48.dp))) {
            LunaButton(Icons.Rounded.SkipPrevious, stringResource(R.string.media_action_previous), c.ink, u, actions::mediaPrevious)
            LunaButton(if (np?.playing == true) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(R.string.media_action_play_pause), c.ink, u, actions::mediaPlayPause)
            LunaButton(Icons.Rounded.SkipNext, stringResource(R.string.media_action_next), c.ink, u, actions::mediaNext)
        }
    }
}

@Composable
private fun RowScope.LunaButton(icon: ImageVector, label: String, tint: Color, u: Dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(u * 10)
    Box(Modifier.weight(1f).fillMaxHeight().clip(shape).carFocusHighlight(shape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size((u * 48).coerceAtLeast(28.dp)))
    }
}

// ---------------------------------------------------------------- dock and app menu

/** Settings, Luna's two own apps (LunaMaps and LunaCast), all apps, and voice. */
@Composable
private fun LunaDock(state: CarUiState, actions: CarActions, u: Dp) {
    Box(Modifier.fillMaxWidth().height((u * 124).coerceAtLeast(60.dp)).background(Brush.verticalGradient(listOf(Color(0xFF1C1C1C), Dock)))) {
        val cell = (u * 124).coerceAtLeast(60.dp)
        val settings = state.apps.firstOrNull { it.kind == CarAppKind.SETTINGS }
        val (driverEnd, otherEnd) = if (state.driverOnRight) Alignment.CenterEnd to Alignment.CenterStart else Alignment.CenterStart to Alignment.CenterEnd
        val apps = listOf(CarRuntime.LUNA_MAPS_ID, CarRuntime.PHONE_SCREEN_ID).mapNotNull(state::app)
        LunaDockButton(painterResource(R.drawable.ic_luna_car), stringResource(R.string.setup_app_entry_settings), u, Modifier.align(driverEnd).width(cell)) {
            if (settings == null || state.screen == CarScreen.App(settings.id)) actions.goHome() else actions.openApp(settings)
        }
        Row(Modifier.align(Alignment.Center)) {
            apps.forEach { app ->
                val shape = RoundedCornerShape(u * 16)
                Box(
                    Modifier.width(cell).fillMaxHeight().clip(shape).carFocusHighlight(shape)
                        .clickable { if (state.screen == CarScreen.App(app.id)) actions.goHome() else actions.openApp(app) },
                    contentAlignment = Alignment.Center,
                ) { AppIcon(app, (u * 62).coerceAtLeast(36.dp).value.toInt()) }
            }
            LunaDockButton(painterResource(R.drawable.ic_luna_apps), stringResource(R.string.dash_menu_apps), u, Modifier.width(cell)) {
                if (state.screen == CarScreen.Launcher) actions.goHome() else actions.openLauncher()
            }
        }
        LunaDockButton(rememberVectorPainter(Icons.Rounded.Mic), stringResource(R.string.assistant_settings_title), u, Modifier.align(otherEnd).width(cell), actions::assistant)
    }
}

@Composable
private fun LunaDockButton(icon: Painter, label: String, u: Dp, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(u * 16)
    Box(modifier.fillMaxHeight().clip(shape).carFocusHighlight(shape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = DockInk, modifier = Modifier.size((u * 50).coerceAtLeast(28.dp)))
    }
}

/** All apps on a dark panel above the dock; a tap beside it closes it. */
@Composable
private fun LunaAppMenu(state: CarUiState, actions: CarActions, modifier: Modifier) {
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = actions::goHome))
    val shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(104.dp),
        modifier = modifier.fillMaxWidth(0.72f).widthIn(max = 960.dp).fillMaxHeight(0.72f).wrapContentHeight(Alignment.Bottom)
            .shadow(12.dp, shape).clip(shape).background(Color(0xFF1B1B1B)),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(state.apps, key = { it.id }) { app ->
            val tile = RoundedCornerShape(12.dp)
            Column(
                Modifier.heightIn(min = 76.dp).clip(tile).carFocusHighlight(tile).clickable { actions.openApp(app) }.padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AppIcon(app, 52)
                Spacer(Modifier.height(8.dp))
                Text(app.label, style = MaterialTheme.typography.labelMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}
