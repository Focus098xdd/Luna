package net.prototux.aare.ui.car

import android.content.Context
import android.media.AudioManager
import android.os.BatteryManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.prototux.aare.R
import net.prototux.aare.car.CarData
import net.prototux.aare.ui.theme.LocalCarDimens

/**
 * "Tesla": AARE's Tesla Model 3 / Model Y infotainment layout — a full-height split screen with
 * a clean navigation map + floating "Navigate" search bar on the left, a dark charcoal 3D vehicle
 * visualization panel with interactive frunk/trunk/lock callouts and cabin/media cards on the
 * right, and a persistent black bottom dock with volume, colorful app squircles, and climate.
 *
 * Picked by `state.shellLayout` ([net.prototux.aare.Settings.LAYOUT_TESLA]).
 */
private object Ts {
    val dockBg = Color(0xFF0B0C0F)
    val panelTop = Color(0xFF33373E)
    val panelMid = Color(0xFF23262C)
    val panelBottom = Color(0xFF1A1C21)
    val divider = Color(0xFF181A1F)
    val card = Color(0xFF2D3138)
    val cardAlt = Color(0xFF383C44)
    val pill = Color(0xDE272A30)
    val border = Color.White.copy(alpha = 0.10f)
    val text = Color(0xFFF4F6F9)
    val muted = Color(0xFF9EA5B0)
    val dim = Color(0xFF686F7A)
    val blue = Color(0xFF2E86FF)
    val green = Color(0xFF22C55E)
    val amber = Color(0xFFF59E0B)
    val red = Color(0xFFEF4444)

    // Map aesthetic matching the reference screen: muted warm-grey terrain with crisp white roads.
    val mapLand = Color(0xFFBAB8B1)
    val mapPark = Color(0xFFAFAEA6)
    val mapRoadMinor = Color(0xFF9B9992)
    val mapRoadMajor = Color(0xFFF5F5F3)
}

@Composable
internal fun TeslaShell(
    state: CarUiState,
    actions: CarActions,
    appContent: @Composable (CarAppEntry, Modifier) -> Unit,
    navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    overlay: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = darkColorScheme(
        primary = Ts.blue,
        onPrimary = Color.White,
        surface = Ts.panelMid,
        surfaceContainer = Ts.card,
        surfaceContainerHigh = Ts.cardAlt,
        onSurface = Ts.text,
        onSurfaceVariant = Ts.muted,
        background = Ts.dockBg,
        onBackground = Ts.text,
        outlineVariant = Ts.border,
    )
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalCarDimens provides LocalCarDimens.current.copy(cardRadius = 16.dp, gutter = 8.dp)) {
            Column(Modifier.fillMaxSize().background(Ts.dockBg).then(modifier)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (val screen = state.screen) {
                        CarScreen.Dashboard -> TeslaDashboard(state, actions, navMap, Modifier.fillMaxSize())
                        CarScreen.Launcher -> TeslaLauncher(state, actions, Modifier.fillMaxSize())
                        is CarScreen.App -> {
                            val app = state.app(screen.appId)
                            if (app != null) appContent(app, Modifier.fillMaxSize())
                            else TeslaDashboard(state, actions, navMap, Modifier.fillMaxSize())
                        }
                    }
                    overlay(Modifier.align(Alignment.BottomCenter))
                    NoticeOverlay(state, actions, Modifier.align(Alignment.TopCenter))
                    CallOverlay(state, actions, Modifier.align(Alignment.TopCenter))
                }
                TeslaBottomDock(state, actions)
            }
        }
    }
}

// ---------------------------------------------------------------- dashboard

@Composable
private fun TeslaDashboard(
    state: CarUiState,
    actions: CarActions,
    navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    modifier: Modifier,
) {
    Row(modifier) {
        TeslaMapPane(state, actions, navMap, Modifier.weight(1.48f).fillMaxHeight())
        Box(Modifier.width(1.dp).fillMaxHeight().background(Ts.divider))
        TeslaVehiclePane(state, actions, Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun TeslaMapPane(
    state: CarUiState,
    actions: CarActions,
    navMap: @Composable (CarAppEntry, Modifier) -> Unit,
    modifier: Modifier,
) {
    val ctx = LocalContext.current
    val nav = state.app(state.activeNavAppId)
    val hostedNav = nav?.takeIf {
        it.kind == CarAppKind.NAVIGATION ||
            it.kind == CarAppKind.PROJECTED ||
            it.kind == CarAppKind.OFFLINE_MAP
    }
    var northUp by remember { mutableStateOf(true) }

    Box(modifier.background(Ts.mapLand)) {
        if (hostedNav != null) {
            navMap(hostedNav, Modifier.fillMaxSize())
        } else {
            TeslaVectorMapCanvas(northUp, Modifier.fillMaxSize().clipToBounds())
        }

        // Top overlay strip: compass on left, weather/time/profile in center, Navigate search on right.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MapToolPill(Icons.Rounded.Explore, active = northUp) { northUp = !northUp }
                MapToolPill(Icons.Rounded.MyLocation, active = false) {
                    state.navApp()?.let(actions::openApp) ?: actions.openLauncher()
                }
            }
            Spacer(Modifier.width(10.dp))
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(Ts.pill).border(1.dp, Ts.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WeatherChip(state.weather)
                Clock()
                Icon(Icons.Rounded.Person, null, tint = Ts.muted, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.width(196.dp).height(38.dp).clip(RoundedCornerShape(8.dp))
                    .background(Ts.pill).border(1.dp, Ts.border, RoundedCornerShape(8.dp))
                    .clickable { state.navApp()?.let(actions::openApp) ?: actions.openLauncher() }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = Ts.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.tesla_navigate),
                    color = Ts.muted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Turn-by-turn guidance pill when navigating from phone notifications.
        val guidance = state.phoneGuidance
        if (guidance != null && hostedNav == null) {
            Row(
                Modifier.align(Alignment.BottomStart).padding(12.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Ts.pill)
                    .border(1.dp, Ts.border, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Navigation, null, tint = Ts.blue, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(guidance.primary, color = Ts.text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    if (guidance.secondary.isNotEmpty()) {
                        Text(guidance.secondary, color = Ts.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun MapToolPill(icon: ImageVector, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(8.dp))
            .background(Ts.pill).border(1.dp, Ts.border, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (active) Ts.blue else Ts.text, modifier = Modifier.size(18.dp))
    }
}

/** Stylized Tesla daylight vector map for when no live projection/offline map is active yet. */
@Composable
private fun TeslaVectorMapCanvas(northUp: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height

        drawRect(Ts.mapLand)

        // Subtle green-grey park/campus zones.
        drawRoundRect(
            color = Ts.mapPark,
            topLeft = Offset(w * 0.08f, h * 0.14f),
            size = Size(w * 0.34f, h * 0.42f),
            cornerRadius = CornerRadius(48f, 48f),
        )
        drawRoundRect(
            color = Ts.mapPark,
            topLeft = Offset(w * 0.54f, h * 0.58f),
            size = Size(w * 0.38f, h * 0.34f),
            cornerRadius = CornerRadius(40f, 40f),
        )

        // Secondary street network.
        val minorStroke = Stroke(width = 3.5f, cap = StrokeCap.Round)
        val minorPaths = listOf(
            Path().apply { moveTo(w * 0.05f, h * 0.32f); lineTo(w * 0.46f, h * 0.28f); lineTo(w * 0.72f, h * 0.45f) },
            Path().apply { moveTo(w * 0.12f, h * 0.75f); lineTo(w * 0.44f, h * 0.54f); lineTo(w * 0.65f, h * 0.12f) },
            Path().apply { moveTo(w * 0.20f, h * 0.10f); lineTo(w * 0.35f, h * 0.88f) },
            Path().apply { moveTo(w * 0.62f, h * 0.48f); lineTo(w * 0.94f, h * 0.66f) },
            Path().apply { moveTo(w * 0.04f, h * 0.56f); lineTo(w * 0.32f, h * 0.62f) },
        )
        minorPaths.forEach { drawPath(it, Ts.mapRoadMinor, style = minorStroke) }

        // Sweeping white highway arc on the right/top (matching the screenshot's highway curve).
        val highway = Path().apply {
            moveTo(w * 0.32f, -10f)
            cubicTo(w * 0.48f, h * 0.22f, w * 0.56f, h * 0.50f, w * 1.05f, h * 0.42f)
        }
        drawPath(highway, Color(0xFFD5D4CE), style = Stroke(width = 20f, cap = StrokeCap.Round))
        drawPath(highway, Ts.mapRoadMajor, style = Stroke(width = 13f, cap = StrokeCap.Round))

        val arterial = Path().apply {
            moveTo(w * 0.36f, h + 10f)
            cubicTo(w * 0.50f, h * 0.72f, w * 0.68f, h * 0.60f, w * 0.96f, h * 0.18f)
        }
        drawPath(arterial, Ts.mapRoadMajor, style = Stroke(width = 8f, cap = StrokeCap.Round))

        // Navigation position arrow near center-left.
        val cx = w * 0.48f
        val cy = h * 0.56f
        val tilt = if (northUp) 0f else -14f
        drawCircle(Color.White.copy(alpha = 0.55f), radius = 22f, center = Offset(cx, cy))
        val arrow = Path().apply {
            moveTo(cx + tilt * 0.2f, cy - 13f)
            lineTo(cx + 10f, cy + 10f)
            lineTo(cx, cy + 4f)
            lineTo(cx - 10f, cy + 10f)
            close()
        }
        drawPath(arrow, Color(0xFFE05246))
        drawPath(arrow, Color.White, style = Stroke(width = 2f, join = StrokeJoin.Round))
    }
}

// ---------------------------------------------------------------- right vehicle pane

@Composable
private fun TeslaVehiclePane(state: CarUiState, actions: CarActions, modifier: Modifier) {
    val ctx = LocalContext.current
    val carData by CarData.state.collectAsState()
    val gpsSpeed by rememberGpsSpeedKmh()
    val carPhoto = rememberCarPicture()

    val speedKmh = carData.speed?.value?.metersPerSecond?.times(3.6f) ?: gpsSpeed ?: 0f
    val activeGear = when (carData.gearName) {
        "reverse" -> "R"
        "neutral" -> "N"
        "drive" -> "D"
        "park" -> "P"
        else -> if (speedKmh > 2f) "D" else "P"
    }
    val batteryPct = carData.fuel?.value?.levelPercent ?: rememberPhoneBatteryPercent(ctx)

    var frunkOpen by remember { mutableStateOf(false) }
    var trunkOpen by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(true) }
    var cabinWarm by remember { mutableStateOf(false) }

    Column(
        modifier.background(Brush.verticalGradient(listOf(Ts.panelTop, Ts.panelMid, Ts.panelBottom)))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        // Top vehicle status bar: gear selector on left, battery & connectivity on right.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("P", "R", "N", "D").forEach { g ->
                    val on = g == activeGear
                    Text(
                        g,
                        color = if (on) Ts.text else Ts.dim,
                        fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    )
                }
                if (speedKmh >= 1f) {
                    Spacer(Modifier.width(4.dp))
                    Text("${speedKmh.toInt()} km/h", color = Ts.muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (state.headUnitName.isNotBlank()) state.headUnitName else stringResource(R.string.tesla_tap_to_drive),
                    color = Ts.muted,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(Icons.Rounded.Bluetooth, null, tint = if (carData.connected) Ts.blue else Ts.muted, modifier = Modifier.size(13.dp))
                BatteryPill(batteryPct)
            }
        }

        // Center interactive 3D-style vehicle showcase.
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (carPhoto != null) {
                Box(Modifier.fillMaxSize().padding(18.dp), contentAlignment = Alignment.Center) {
                    CarPicture(carPhoto, rememberLightLevels(), Modifier.fillMaxWidth(0.86f).aspectRatio(16f / 9f))
                }
            } else {
                TeslaBlueSedanCanvas(frunkOpen = frunkOpen, trunkOpen = trunkOpen, unlocked = !locked, modifier = Modifier.fillMaxSize().clipToBounds())
            }

            // Floating Tesla-style callouts: Open Frunk, Lock, Open Trunk, Car Data badge.
            VehicleCallout(
                label = stringResource(if (frunkOpen) R.string.tesla_close_frunk else R.string.tesla_open_frunk),
                active = frunkOpen,
                modifier = Modifier.align(Alignment.TopStart).padding(top = 12.dp, start = 44.dp),
            ) { frunkOpen = !frunkOpen }

            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 10.dp)
                    .size(30.dp).clip(CircleShape)
                    .background(if (!locked) Ts.blue.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Ts.border, CircleShape)
                    .clickable { locked = !locked },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen, null, tint = Ts.text, modifier = Modifier.size(15.dp))
            }

            VehicleCallout(
                label = stringResource(if (trunkOpen) R.string.tesla_close_trunk else R.string.tesla_open_trunk),
                active = trunkOpen,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 52.dp),
            ) { trunkOpen = !trunkOpen }

            Box(
                Modifier.align(Alignment.CenterEnd).offset(y = (-18).dp)
                    .size(28.dp).clip(CircleShape)
                    .background(Ts.red.copy(alpha = 0.22f))
                    .border(1.dp, Ts.red.copy(alpha = 0.55f), CircleShape)
                    .clickable {
                        state.apps.firstOrNull { it.kind == CarAppKind.CAR_DATA }?.let(actions::openApp)
                            ?: state.apps.firstOrNull { it.kind == CarAppKind.SETTINGS }?.let(actions::openApp)
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Warning, null, tint = Ts.red, modifier = Modifier.size(14.dp))
            }
        }

        // Bottom split subcards inside the right pane: Media/Status + Top-down Cabin diagram.
        Row(Modifier.fillMaxWidth().height(92.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TeslaMediaOrStatusTile(state, actions, Modifier.weight(1f).fillMaxHeight())
            TeslaCabinTile(cabinWarm, Modifier.weight(1f).fillMaxHeight()) { cabinWarm = !cabinWarm }
        }
    }
}

@Composable
private fun BatteryPill(percent: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("$percent%", color = Ts.text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier.width(20.dp).height(10.dp).clip(RoundedCornerShape(2.5.dp))
                .border(1.dp, Ts.muted, RoundedCornerShape(2.5.dp)).padding(1.5.dp),
        ) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth((percent / 100f).coerceIn(0.1f, 1f))
                    .clip(RoundedCornerShape(1.dp))
                    .background(if (percent <= 20) Ts.amber else Ts.green),
            )
        }
    }
}

@Composable
private fun VehicleCallout(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint by animateColorAsState(if (active) Ts.blue else Ts.muted, label = "callout")
    Column(
        modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            label,
            color = if (active) Ts.blue else Ts.text,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.height(3.dp))
        Box(Modifier.width(1.dp).height(26.dp).background(tint.copy(alpha = 0.7f)))
        Box(Modifier.size(4.dp).clip(CircleShape).background(tint))
    }
}

@Composable
private fun TeslaMediaOrStatusTile(state: CarUiState, actions: CarActions, modifier: Modifier) {
    val np = state.nowPlaying
    val media = state.app(np?.appId ?: state.activeMediaAppId)
    val notice = state.notices.firstOrNull()
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier.clip(shape)
            .background(
                if (np != null) Brush.linearGradient(listOf(Ts.cardAlt, Ts.card))
                else Brush.linearGradient(listOf(Color(0xFF473A2C), Color(0xFF2D2722))),
            )
            .border(1.dp, Ts.border, shape)
            .clickable {
                if (np != null) actions.mediaPlayPause()
                else media?.let(actions::openApp) ?: actions.openLauncher()
            }
            .padding(10.dp),
    ) {
        when {
            np != null -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                if (np.art != null) {
                    Image(np.art.asImageBitmap(), null, Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)).background(Ts.blue.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.MusicNote, null, tint = Ts.text, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(np.title, color = Ts.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(np.subtitle, color = Ts.muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(if (np.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = Ts.text, modifier = Modifier.size(20.dp))
            }
            notice != null -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text(notice.title, color = Ts.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(notice.text, color = Ts.muted, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            else -> Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.DirectionsCar, null, tint = Ts.amber, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(stringResource(R.string.tesla_ready), color = Ts.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(stringResource(R.string.dash_no_messages), color = Ts.muted, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun TeslaCabinTile(warm: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.clip(shape).background(Ts.card).border(1.dp, Ts.border, shape).clickable(onClick = onClick).padding(8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val cy = h * 0.5f
            val bodyW = w * 0.72f
            val bodyH = h * 0.72f
            val left = cx - bodyW / 2f
            val top = cy - bodyH / 2f

            // Top-down cabin outer body (horizontal orientation matching screenshot).
            drawRoundRect(
                color = Color(0xFFE5E7EB),
                topLeft = Offset(left, top),
                size = Size(bodyW, bodyH),
                cornerRadius = CornerRadius(bodyH * 0.42f, bodyH * 0.42f),
            )
            // Windshield & rear glass cut-outs.
            drawRoundRect(
                color = Color(0xFF474C55),
                topLeft = Offset(left + bodyW * 0.14f, top + bodyH * 0.14f),
                size = Size(bodyW * 0.72f, bodyH * 0.72f),
                cornerRadius = CornerRadius(bodyH * 0.25f, bodyH * 0.25f),
            )
            // Four seats (2 front, 2 rear) inside cabin.
            val seatColor = if (warm) Color(0xFFF59E0B) else Color(0xFFD1D5DB)
            val seatW = bodyW * 0.16f
            val seatH = bodyH * 0.22f
            // Front seats (left side of horizontal silhouette).
            drawRoundRect(seatColor, Offset(left + bodyW * 0.26f, top + bodyH * 0.20f), Size(seatW, seatH), CornerRadius(6f, 6f))
            drawRoundRect(seatColor, Offset(left + bodyW * 0.26f, top + bodyH * 0.58f), Size(seatW, seatH), CornerRadius(6f, 6f))
            // Rear seats.
            drawRoundRect(Color(0xFFD1D5DB), Offset(left + bodyW * 0.54f, top + bodyH * 0.20f), Size(seatW, seatH), CornerRadius(6f, 6f))
            drawRoundRect(Color(0xFFD1D5DB), Offset(left + bodyW * 0.54f, top + bodyH * 0.58f), Size(seatW, seatH), CornerRadius(6f, 6f))
            // Steering wheel glyph.
            drawCircle(Color(0xFF9CA3AF), radius = bodyH * 0.08f, center = Offset(left + bodyW * 0.21f, top + bodyH * 0.31f), style = Stroke(width = 3f))
        }
    }
}

/** Angled 3/4 metallic-blue sedan vector artwork with floor shadow & reflections. */
@Composable
private fun TeslaBlueSedanCanvas(frunkOpen: Boolean, trunkOpen: Boolean, unlocked: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.50f
        val cy = h * 0.62f
        val s = minOf(w * 1.02f, h * 1.65f)

        // Ground shadow + subtle floor reflection.
        drawOval(
            brush = Brush.radialGradient(
                listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent),
                center = Offset(cx, cy + s * 0.14f),
                radius = s * 0.48f,
            ),
            topLeft = Offset(cx - s * 0.46f, cy - s * 0.04f),
            size = Size(s * 0.92f, s * 0.32f),
        )
        drawOval(
            brush = Brush.radialGradient(
                listOf(Color(0xFF1D6CE0).copy(alpha = 0.18f), Color.Transparent),
                center = Offset(cx - s * 0.06f, cy + s * 0.18f),
                radius = s * 0.38f,
            ),
            topLeft = Offset(cx - s * 0.42f, cy + s * 0.06f),
            size = Size(s * 0.82f, s * 0.22f),
        )

        // Main lower body silhouette (facing front-left at 3/4 angle).
        val body = Path().apply {
            moveTo(cx - s * 0.38f, cy + s * 0.03f) // front bumper
            cubicTo(cx - s * 0.41f, cy - s * 0.06f, cx - s * 0.28f, cy - s * 0.14f, cx - s * 0.14f, cy - s * 0.17f) // hood
            lineTo(cx + s * 0.14f, cy - s * 0.21f) // roofline
            cubicTo(cx + s * 0.28f, cy - s * 0.18f, cx + s * 0.38f, cy - s * 0.12f, cx + s * 0.41f, cy - s * 0.04f) // rear deck
            lineTo(cx + s * 0.38f, cy + s * 0.06f) // rear bumper
            lineTo(cx - s * 0.14f, cy + s * 0.16f) // lower rocker
            cubicTo(cx - s * 0.28f, cy + s * 0.15f, cx - s * 0.36f, cy + s * 0.10f, cx - s * 0.38f, cy + s * 0.03f)
            close()
        }
        drawPath(
            body,
            Brush.linearGradient(
                listOf(Color(0xFF0A4DA8), Color(0xFF1F7CEB), Color(0xFF0C3E87)),
                start = Offset(cx - s * 0.4f, cy - s * 0.2f),
                end = Offset(cx + s * 0.4f, cy + s * 0.2f),
            ),
        )

        // Hood lift highlight if frunk is toggled open.
        if (frunkOpen) {
            val hood = Path().apply {
                moveTo(cx - s * 0.34f, cy - s * 0.06f)
                lineTo(cx - s * 0.12f, cy - s * 0.22f)
                lineTo(cx + s * 0.02f, cy - s * 0.16f)
                lineTo(cx - s * 0.24f, cy - s * 0.02f)
                close()
            }
            drawPath(hood, Color(0xFF3A96FF).copy(alpha = 0.85f))
        }

        // Trunk lift highlight if trunk is toggled open.
        if (trunkOpen) {
            val trunk = Path().apply {
                moveTo(cx + s * 0.24f, cy - s * 0.16f)
                lineTo(cx + s * 0.40f, cy - s * 0.18f)
                lineTo(cx + s * 0.39f, cy - s * 0.06f)
                lineTo(cx + s * 0.22f, cy - s * 0.08f)
                close()
            }
            drawPath(trunk, Color(0xFF3A96FF).copy(alpha = 0.85f))
        }

        // Side metallic highlight sweep.
        val sideSweep = Path().apply {
            moveTo(cx - s * 0.24f, cy + s * 0.04f)
            quadraticTo(cx + s * 0.04f, cy - s * 0.02f, cx + s * 0.32f, cy - s * 0.04f)
            lineTo(cx + s * 0.30f, cy + s * 0.02f)
            quadraticTo(cx + s * 0.02f, cy + s * 0.06f, cx - s * 0.22f, cy + s * 0.09f)
            close()
        }
        drawPath(sideSweep, Brush.horizontalGradient(listOf(Color(0xFF4CA8FF).copy(alpha = 0.45f), Color(0xFF1055B5).copy(alpha = 0.2f))))

        // Panoramic tinted glass canopy & windshield.
        val glass = Path().apply {
            moveTo(cx - s * 0.17f, cy - s * 0.14f)
            cubicTo(cx - s * 0.08f, cy - s * 0.25f, cx + s * 0.12f, cy - s * 0.26f, cx + s * 0.26f, cy - s * 0.16f)
            lineTo(cx + s * 0.18f, cy - s * 0.09f)
            lineTo(cx - s * 0.08f, cy - s * 0.07f)
            close()
        }
        drawPath(glass, Brush.linearGradient(listOf(Color(0xFF141B26), Color(0xFF283548))))
        drawLine(Color.White.copy(alpha = 0.28f), Offset(cx - s * 0.08f, cy - s * 0.19f), Offset(cx + s * 0.14f, cy - s * 0.20f), strokeWidth = 2.5f)

        // Headlight DRL signature (brighter when unlocked).
        val drlColor = if (unlocked) Color(0xFFE0F2FE) else Color(0xFF93C5FD)
        drawLine(drlColor, Offset(cx - s * 0.35f, cy - s * 0.02f), Offset(cx - s * 0.25f, cy - s * 0.04f), strokeWidth = 4.5f, cap = StrokeCap.Round)
        drawLine(drlColor.copy(alpha = 0.7f), Offset(cx - s * 0.20f, cy + s * 0.06f), Offset(cx - s * 0.11f, cy + s * 0.04f), strokeWidth = 4f, cap = StrokeCap.Round)

        // Front & rear dark alloy wheels.
        drawTeslaWheel(Offset(cx - s * 0.02f, cy + s * 0.11f), s * 0.078f)
        drawTeslaWheel(Offset(cx + s * 0.28f, cy + s * 0.04f), s * 0.065f)
    }
}

private fun DrawScope.drawTeslaWheel(center: Offset, radius: Float) {
    drawCircle(Color(0xFF0E1014), radius = radius * 1.08f, center = center)
    drawCircle(Color(0xFF2D323B), radius = radius * 0.78f, center = center)
    drawCircle(Color(0xFF4B5563), radius = radius * 0.74f, center = center, style = Stroke(width = 2.5f))
    drawCircle(Color(0xFF9CA3AF), radius = radius * 0.18f, center = center)
}

// ---------------------------------------------------------------- app launcher

@Composable
private fun TeslaLauncher(state: CarUiState, actions: CarActions, modifier: Modifier) {
    Column(modifier.background(Ts.panelBottom).padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dash_menu_apps), color = Ts.text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.dash_menu_home),
                color = Ts.blue,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { actions.goHome() }.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(136.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(state.apps, key = { it.id }) { app ->
                Column(
                    Modifier.clip(RoundedCornerShape(16.dp)).background(Ts.card).border(1.dp, Ts.border, RoundedCornerShape(16.dp))
                        .clickable { actions.openApp(app) }.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppIcon(app, 64)
                    Spacer(Modifier.height(10.dp))
                    Text(app.label, color = Ts.text, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- bottom dock

@Composable
private fun TeslaBottomDock(state: CarUiState, actions: CarActions) {
    val ctx = LocalContext.current
    var tempC by remember { mutableIntStateOf(29) } // 29 == HI
    val nav = state.navApp()
    val media = state.app(state.activeMediaAppId) ?: state.apps.firstOrNull { it.kind == CarAppKind.MEDIA }
    val phone = state.apps.firstOrNull { it.kind == CarAppKind.PHONE }
    val notif = state.apps.firstOrNull { it.kind == CarAppKind.NOTIFICATIONS }
    val carDataApp = state.apps.firstOrNull { it.kind == CarAppKind.CAR_DATA } ?: state.apps.firstOrNull { it.kind == CarAppKind.BROWSER }
    val settingsApp = state.apps.firstOrNull { it.kind == CarAppKind.SETTINGS }

    fun isActive(app: CarAppEntry?) = app != null && state.screen == CarScreen.App(app.id)

    Row(
        Modifier.fillMaxWidth().height(64.dp).background(Ts.dockBg).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Car icon + volume stepper.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(
                Icons.Rounded.DirectionsCar,
                stringResource(R.string.tesla_car_controls),
                tint = if (state.screen == CarScreen.Dashboard) Ts.text else Ts.muted,
                modifier = Modifier.size(30.dp).clip(CircleShape).clickable {
                    if (state.screen == CarScreen.Dashboard) settingsApp?.let(actions::openApp) else actions.goHome()
                }.padding(2.dp),
            )
            Spacer(Modifier.width(4.dp))
            StepperControl(
                onMinus = { adjustVolume(ctx, AudioManager.ADJUST_LOWER) },
                onPlus = { adjustVolume(ctx, AudioManager.ADJUST_RAISE) },
            ) {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Ts.text, modifier = Modifier.size(20.dp))
            }
        }

        // Center: Tesla colorful app squircle dock.
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockAppIcon(
                icon = Icons.Rounded.Home,
                bg = Brush.linearGradient(listOf(Color(0xFF333942), Color(0xFF1F2329))),
                active = state.screen == CarScreen.Dashboard,
            ) { actions.goHome() }

            DockAppIcon(
                icon = Icons.Rounded.Map,
                bg = Brush.linearGradient(listOf(Color(0xFF34D399), Color(0xFF059669))),
                active = isActive(nav),
            ) { nav?.let(actions::openApp) ?: actions.openLauncher() }

            DockAppIcon(
                icon = Icons.Rounded.MusicNote,
                bg = Brush.linearGradient(listOf(Color(0xFF22C55E), Color(0xFF15803D))),
                active = isActive(media),
            ) { media?.let(actions::openApp) ?: actions.openLauncher() }

            DockAppIcon(
                icon = Icons.Rounded.Call,
                bg = Brush.linearGradient(listOf(Color(0xFF4ADE80), Color(0xFF16A34A))),
                active = isActive(phone),
            ) { phone?.let(actions::openApp) ?: actions.openLauncher() }

            DockAppIcon(
                icon = Icons.Rounded.Forum,
                bg = Brush.linearGradient(listOf(Color(0xFF60A5FA), Color(0xFF2563EB))),
                active = isActive(notif),
                badge = state.unseen > 0,
            ) { notif?.let(actions::openApp) ?: actions.openLauncher() }

            DockAppIcon(
                icon = if (carDataApp?.kind == CarAppKind.BROWSER) Icons.Rounded.Language else Icons.Rounded.Speed,
                bg = Brush.linearGradient(listOf(Color(0xFF818CF8), Color(0xFF4F46E5))),
                active = isActive(carDataApp),
            ) { carDataApp?.let(actions::openApp) ?: actions.openLauncher() }

            DockAppIcon(
                icon = Icons.Rounded.Apps,
                bg = Brush.linearGradient(listOf(Color(0xFF4B5563), Color(0xFF374151))),
                active = state.screen == CarScreen.Launcher,
            ) { if (state.screen == CarScreen.Launcher) actions.goHome() else actions.openLauncher() }

            DockAppIcon(
                icon = Icons.Rounded.Settings,
                bg = Brush.linearGradient(listOf(Color(0xFF6B7280), Color(0xFF374151))),
                active = isActive(settingsApp),
            ) { settingsApp?.let(actions::openApp) ?: actions.openLauncher() }
        }

        // Right: Climate stepper + voice mic.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StepperControl(
                onMinus = { tempC = (tempC - 1).coerceAtLeast(15) },
                onPlus = { tempC = (tempC + 1).coerceAtMost(29) },
            ) {
                val label = when (tempC) {
                    29 -> stringResource(R.string.tesla_climate_hi)
                    15 -> stringResource(R.string.tesla_climate_lo)
                    else -> "${tempC}°"
                }
                Text(label, color = Ts.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(if (state.listening) Ts.blue else Color.White.copy(alpha = 0.08f))
                    .clickable { actions.assistant() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Mic, stringResource(R.string.assistant_mic_label), tint = Ts.text, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun DockAppIcon(
    icon: ImageVector,
    bg: Brush,
    active: Boolean,
    badge: Boolean = false,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(bg).clickable(onClick = onClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            if (badge) {
                Box(Modifier.size(9.dp).offset(x = 2.dp, y = (-2).dp).clip(CircleShape).background(Ts.red))
            }
        }
        Spacer(Modifier.height(3.dp))
        Box(
            Modifier.width(14.dp).height(2.dp).clip(CircleShape)
                .background(if (active) Color.White else Color.Transparent),
        )
    }
}

@Composable
private fun StepperControl(onMinus: () -> Unit, onPlus: () -> Unit, center: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
            null,
            tint = Ts.muted,
            modifier = Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onMinus).padding(2.dp),
        )
        Box(Modifier.width(34.dp), contentAlignment = Alignment.Center) { center() }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            null,
            tint = Ts.muted,
            modifier = Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onPlus).padding(2.dp),
        )
    }
}

// ---------------------------------------------------------------- helpers

private fun adjustVolume(context: Context, direction: Int) {
    runCatching {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }
}

@Composable
private fun rememberPhoneBatteryPercent(context: Context): Int = remember {
    runCatching {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 1..100 }
    }.getOrNull() ?: 88
}
