package net.prototux.aare.car

import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * A pretend car, to see what the car screen does without one. Its values take the vehicle feed's way
 * into [CarData] ([json]), so the car screen can't tell the difference.
 */
internal data class TestDrive(
    val gear: String = "P", val accelerator: Float = 0f, val brake: Float = 0f, val kmh: Float = 0f,
    val parkingBrake: Boolean = false,
    val headlights: String = "off", val fog: Boolean = false, val hazard: Boolean = false, val turn: String = "none",
    /** By [CarDoor]. */
    val open: Set<CarDoor> = emptySet(),
    val charge: Int = 82,
) {
    /** Like a real gearbox: no park, and no changing direction, on the move. */
    fun canShift(to: String) = to == gear || to == "N" || kmh < 3 || (gear == "N" && to == "D")

    /** The car [seconds] later: the accelerator pushes less near the top speed, the brakes and the road slow it down. */
    fun step(seconds: Float): TestDrive {
        if (gear == "P") return copy(kmh = 0f)
        val top = when (gear) { "D" -> 180f; "R" -> 20f; else -> 0f }
        val push = if (top > 0) accelerator * 20 * (1 - kmh / top).coerceAtLeast(0f) else 0f
        val slow = brake * 35 + (if (parkingBrake) 25 else 0) + 1 + kmh * 0.02f
        return copy(kmh = (kmh + (push - slow) * seconds).coerceAtLeast(0f))
    }

    fun json(): JSONObject = JSONObject()
        .put("speed_kmh", kmh.toDouble()).put("gear", gear).put("rpm", 800 + 5200.0 * accelerator)
        .put("parking_brake", parkingBrake || gear == "P")
        .put("headlights", headlights).put("fog_lights", fog).put("hazard", hazard).put("turn", turn)
        .put("brake_lights", brake > 0).put("reverse_lights", gear == "R")
        .put("hood_open", CarDoor.BONNET in open).put("trunk_open", CarDoor.BOOT in open)
        .put("doors_open", JSONArray(CarDoor.entries.filterNot { it.lid }.map { it in open }))
        .put("fuel_percent", charge).put("range_km", charge * 5).put("low_fuel", charge <= 15)

    companion object {
        /** The test car is on the move: previews on the phone then limit themselves as while driving. */
        val moving = MutableStateFlow(false)
    }
}
