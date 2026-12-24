package net.prototux.aare.ui.car

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AirlineSeatReclineExtra
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.prototux.aare.BuildConfig
import net.prototux.aare.R
import net.prototux.aare.Settings
import net.prototux.aare.car.CarData
import net.prototux.aare.car.CarLibrary
import net.prototux.aare.car.VehicleFeed
import net.prototux.aare.service.ProjectionService

/** Figma's blue for switches and the chosen car. */
internal val LunaBlue = Color(0xFF005CFF)

private enum class LunaPage(val title: Int, val icon: ImageVector) {
    DISPLAY(R.string.setup_category_display, Icons.Rounded.Tv),
    CAR(R.string.luna_settings_car, Icons.Rounded.DirectionsCar),
    DATA(R.string.luna_settings_data, Icons.Rounded.Sensors),
    SOUND(R.string.setup_category_sound, Icons.AutoMirrored.Rounded.VolumeUp),
    MESSAGES(R.string.luna_settings_messages, Icons.Rounded.Notifications),
    DRIVING(R.string.setup_category_driving, Icons.Rounded.AirlineSeatReclineExtra),
    CONNECTION(R.string.setup_category_connection, Icons.Rounded.Wifi),
    ABOUT(R.string.setup_category_about, Icons.Rounded.Info),
}

/**
 * Luna's settings, after "Menu Screens" in the Tesla Dashboard UI Component Library: the pages in a
 * list on the left, outlined segments and blue switches on the right. Without the settings Luna's own
 * colours make useless (style, dark bar, hiding the side bar).
 */
@Composable
internal fun LunaSettingsScreen(settings: Settings, modifier: Modifier, onLayoutChange: (String) -> Unit) {
    var page by rememberSaveable { mutableStateOf(LunaPage.DISPLAY) }
    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.background(scheme.background)) {
        val listWidth = (maxWidth * 0.34f).coerceIn(150.dp, 250.dp)
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(listWidth).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
                LunaPage.entries.forEach { p ->
                    val shape = RoundedCornerShape(6.dp)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(if (p == page) segmentOn() else Color.Transparent)
                            .carFocusHighlight(shape).selectable(p == page, role = Role.Tab) { page = p }.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(p.icon, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(stringResource(p.title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            // A new page starts at its top.
            key(page) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    when (page) {
                        LunaPage.DISPLAY -> DisplayPage(settings, onLayoutChange)
                        LunaPage.CAR -> CarPage(settings)
                        LunaPage.DATA -> DataPage(settings)
                        LunaPage.SOUND -> {
                            Toggle(R.string.setup_switch_auto_speaker, settings.autoSpeakerOnCall) { settings.autoSpeakerOnCall = it }
                            Line()
                            Toggle(R.string.setup_switch_audio_next_connection, settings.carAudio) { settings.carAudio = it }
                        }
                        LunaPage.MESSAGES -> {
                            Toggle(R.string.setup_switch_message_notifications, settings.messageBanners) { settings.messageBanners = it }
                            Line()
                            Toggle(R.string.msg_toggle_read_aloud_title, settings.readMessagesAloud) { settings.readMessagesAloud = it }
                        }
                        LunaPage.DRIVING -> Toggle(R.string.setup_switch_passenger, settings.ignoreDriving) { settings.ignoreDriving = it }
                        LunaPage.CONNECTION -> Segments(R.string.setup_choice_wireless_compat, wirelessCompatOptions(), settings.wirelessCompatMode) { settings.wirelessCompatMode = it }
                        LunaPage.ABOUT -> {
                            Text(stringResource(R.string.auto_name), style = MaterialTheme.typography.headlineSmall)
                            Hint(stringResource(R.string.setup_about_text, BuildConfig.VERSION_NAME))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.DisplayPage(settings: Settings, onLayoutChange: (String) -> Unit) {
    Segments(R.string.setup_choice_colors, listOf(
        Settings.THEME_AUTO to stringResource(R.string.setup_choice_colors_auto),
        Settings.THEME_LIGHT to stringResource(R.string.setup_choice_light),
        Settings.THEME_DARK to stringResource(R.string.setup_choice_dark),
    ), settings.carTheme) { settings.carTheme = it }
    Line()
    Segments(R.string.setup_choice_driver_side, driverSideOptions(), settings.driverSide) { settings.driverSide = it }
    Line()
    Segments(R.string.setup_choice_bar, railChoiceOptions().filter { it.first != RAIL_CHOICE_AUTO_HIDE }, settings.railPosition) { applyRailChoice(settings, it) }
    Line()
    Segments(R.string.setup_choice_layout, layoutOptions(), settings.carLayout) { settings.carLayout = it; onLayoutChange(it) }
}

@Composable
private fun CarPage(settings: Settings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var chosen by remember { mutableStateOf(settings.carModel) }
    CarLibraryTiles(rememberCars(), chosen) { id ->
        chosen = id
        scope.launch(Dispatchers.IO) { CarLibrary.choose(context, id) }
    }
    Hint(stringResource(R.string.car_library_hint_car))
}

@Composable
private fun DataPage(settings: Settings) {
    val car by CarData.state.collectAsState()
    val projection by ProjectionService.state.collectAsState()
    var on by remember { mutableStateOf(settings.vehicleFeed) }
    Toggle(R.string.feed_toggle, on) { on = it; settings.vehicleFeed = it }
    Text(feedStatus(on), style = MaterialTheme.typography.titleMedium)
    Hint(stringResource(R.string.feed_hint))
    val lines = carDataLines(car, projection)
    if (lines.isNotEmpty()) Line()
    lines.forEach { (label, value) ->
        Row(Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.End)
        }
    }
}

/** What the vehicle feed is doing, in words. */
@Composable
internal fun feedStatus(on: Boolean): String {
    val status by VehicleFeed.status.collectAsState()
    val peer = status.peer
    return when {
        !on -> stringResource(R.string.feed_off)
        VehicleFeed.needsPermission(LocalContext.current) -> stringResource(R.string.feed_permission)
        peer != null -> stringResource(R.string.feed_receiving, peer)
        status.listening -> stringResource(R.string.feed_waiting)
        else -> stringResource(R.string.feed_failed)
    }
}

@Composable
private fun segmentOn() = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFF6A6A6A) else Color(0xFFD0D0D0)

/** Figma's segmented control: one outlined box, the chosen part filled. Wraps to more rows of equal parts when they don't fit. */
@Composable
private fun Segments(title: Int, options: List<Pair<String, String>>, initial: String, onSelect: (String) -> Unit) {
    var selected by remember { mutableStateOf(initial) }
    val line = MaterialTheme.colorScheme.outline
    val shape = RoundedCornerShape(6.dp)
    Column {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints {
            val perRow = (maxWidth / 120.dp).toInt().coerceIn(1, 4)
            Column(Modifier.clip(shape).border(1.dp, line, shape)) {
                options.chunked(perRow).forEachIndexed { row, parts ->
                    if (row > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                        parts.forEachIndexed { i, (value, label) ->
                            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(line))
                            Box(
                                Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp).background(if (value == selected) segmentOn() else MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .carFocusHighlight(shape).selectable(value == selected, role = Role.RadioButton) { selected = value; onSelect(value) }.padding(8.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
                        }
                        repeat(perRow - parts.size) { if (options.size > perRow) Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/** Figma's row: a blue switch on the left, its name beside it. */
@Composable
private fun Toggle(title: Int, initial: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(initial) }
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).carFocusHighlight(shape).toggleable(on, role = Role.Switch) { on = it; onChange(it) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = LunaBlue, checkedThumbColor = Color.White, checkedBorderColor = LunaBlue))
        Spacer(Modifier.width(18.dp))
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
