package net.prototux.aare.ui.car

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import net.prototux.aare.R
import net.prototux.aare.car.CarData
import net.prototux.aare.car.CarDoor
import net.prototux.aare.ui.label

// What Luna's panel shows around the parked car while it fills the whole screen.

/** The light behind the car, and the floor it stands on. */
internal fun lunaFloor(night: Boolean): Brush =
    if (night) Brush.verticalGradient(0f to Color(0xFF1A1B1D), 0.6f to Color(0xFF3B3E42), 1f to Color(0xFF17181A))
    else Brush.verticalGradient(0f to Color(0xFFF7F7F7), 0.55f to Color(0xFFE9EAEB), 1f to Color(0xFFC9CBCD))

/** A soft shadow under the car: the same patch of floor a few times, each a little larger. */
@Composable
internal fun LunaShadow(places: CarPlaces, night: Boolean, modifier: Modifier) = Canvas(modifier.fillMaxSize()) {
    val at = places.ground.map { Offset(it.x * size.width, it.y * size.height) }
    if (at.size != 4) return@Canvas
    val middle = (at[0] + at[1] + at[2] + at[3]) / 4f
    val across = (at[1] + at[2] - at[0] - at[3]) / 4f
    val along = (at[2] + at[3] - at[0] - at[1]) / 4f
    for (step in 0..15) {
        val large = 0.75f + step * 0.03f
        val patch = Path().apply {
            for (i in 0 until 48) { // between a circle and the car's box
                val x = cos(i * PI / 24).toFloat()
                val z = sin(i * PI / 24).toFloat()
                val p = middle + across * (large * sign(x) * sqrt(abs(x))) + along * (large * sign(z) * sqrt(abs(z)))
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
            close()
        }
        drawPath(patch, Color.Black.copy(alpha = if (night) 0.08f else 0.035f))
    }
}

/** Music and the way to the map, under or beside the car. */
@Composable
internal fun LunaCarCards(state: CarUiState, actions: CarActions, c: LunaColors, u: Dp, wide: Boolean, modifier: Modifier) {
    val card = Modifier.widthIn(max = (u * 640).coerceAtLeast(if (wide) 220.dp else 260.dp))
    Row(modifier.fillMaxWidth().padding(u * 24), if (wide) Arrangement.SpaceBetween else Arrangement.spacedBy(u * 24, Alignment.CenterHorizontally), Alignment.Bottom) {
        LunaMedia(state, actions, c, u, Modifier.weight(1f, fill = false).then(card))
        LunaNavigateCard(state, actions, c, u, Modifier.weight(1f, fill = false).then(card))
    }
}

/** A line from each lid and each open door to its name and state: lids above the roof, doors below. */
@Composable
internal fun LunaCallouts(doors: CarData.Doors, places: CarPlaces, c: LunaColors, u: Dp, modifier: Modifier) {
    val shown = places.doors.filter { (door, _) -> isOpen(doors, door) == true || (door.lid && isOpen(doors, door) != null) }
    // Seen from straight ahead both lids are in one line: their names then stand side by side.
    val lids = places.doors.filterKeys { it.lid }.values.map { it.x }
    val apart = if (lids.size == 2 && abs(lids[0] - lids[1]) < 0.14f) 0.07f else 0f
    fun x(door: CarDoor, at: Offset) = at.x + when (door) { CarDoor.BONNET -> -apart; CarDoor.BOOT -> apart; else -> 0f }
    val text = (u * 88).coerceAtLeast(44.dp) // two lines, at least this far from the edge
    fun end(door: CarDoor, at: Offset, height: Float, text: Float) =
        if (door.lid) maxOf(minOf(places.roof, at.y) * height - text / 3, text) else minOf(at.y * height + text, height - text)
    Canvas(modifier.fillMaxSize()) {
        shown.forEach { (door, at) ->
            val from = Offset(at.x * size.width, at.y * size.height)
            drawLine(c.muted, from, Offset(x(door, at) * size.width, end(door, at, size.height, text.toPx())), 1.5.dp.toPx())
            drawCircle(c.ink, 3.dp.toPx(), from)
        }
    }
    shown.forEach { (door, at) ->
        val open = isOpen(doors, door) == true
        Column(
            modifier.layout { m, space ->
                val label = m.measure(space.copy(minWidth = 0, minHeight = 0))
                val left = (x(door, at) * space.maxWidth - label.width / 2).roundToInt().coerceIn(0, maxOf(0, space.maxWidth - label.width))
                val end = end(door, at, space.maxHeight.toFloat(), text.toPx()).roundToInt()
                layout(space.maxWidth, space.maxHeight) { label.place(left, if (door.lid) end - label.height else end) }
            }.clip(RoundedCornerShape(8.dp)).background(c.float).padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(door.label), style = lunaText(26, u, c.ink, FontWeight.SemiBold))
            Text(stringResource(if (open) R.string.luna_open else R.string.luna_closed), style = lunaText(22, u, if (open) LunaRed else c.muted))
        }
    }
}

/** What the car says about [door]; null when it says nothing. */
internal fun isOpen(doors: CarData.Doors, door: CarDoor): Boolean? = when (door) {
    CarDoor.BONNET -> doors.hoodOpen
    CarDoor.BOOT -> doors.trunkOpen
    else -> doors.doorsOpen.getOrNull(door.ordinal)
}

/** Opens the map; Home and Work too when the navigation app can look them up (Luna's own map can't yet). */
@Composable
private fun LunaNavigateCard(state: CarUiState, actions: CarActions, c: LunaColors, u: Dp, modifier: Modifier) {
    val shape = RoundedCornerShape(u * 10)
    val nav = state.navApp()
    Column(modifier.shadow(u * 10, shape).clip(shape).background(c.card)) {
        LunaNavigateRow(Icons.Rounded.Search, R.string.luna_navigate, c, u) { nav?.let(actions::openApp) ?: actions.openLauncher() }
        if (nav != null && nav.kind != CarAppKind.OFFLINE_MAP) {
            LunaNavigateRow(Icons.Rounded.Home, R.string.dash_menu_home, c, u) { actions.navigateTo("Home") }
            LunaNavigateRow(Icons.Rounded.Work, R.string.dash_work, c, u) { actions.navigateTo("Work") }
        }
    }
}

@Composable
private fun LunaNavigateRow(icon: ImageVector, label: Int, c: LunaColors, u: Dp, onClick: () -> Unit) {
    val shape = RoundedCornerShape(u * 10)
    Row(
        Modifier.fillMaxWidth().heightIn(min = (u * 84).coerceAtLeast(48.dp)).carFocusHighlight(shape).clickable(onClick = onClick).padding(horizontal = u * 28),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size((u * 36).coerceAtLeast(22.dp)), tint = c.ink)
        Spacer(Modifier.width(u * 20))
        Text(stringResource(label), style = lunaText(28, u, c.ink), maxLines = 1)
    }
}
