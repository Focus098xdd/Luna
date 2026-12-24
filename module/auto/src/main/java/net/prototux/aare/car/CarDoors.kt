package net.prototux.aare.car

import kotlin.math.cos
import kotlin.math.sin
import org.json.JSONArray
import org.json.JSONObject

/** What can open on a car. Left and right are the driver's, looking ahead. The first four are in the order of [CarData.Doors.doorsOpen]. */
internal enum class CarDoor(/** A part with this name is this door, see CUSTOM_MODELS.md. */ val partName: String) {
    FRONT_LEFT("door_front_left"), FRONT_RIGHT("door_front_right"), REAR_LEFT("door_rear_left"), REAR_RIGHT("door_rear_right"),
    BOOT("trunk"), BONNET("hood");

    val lid get() = this == BOOT || this == BONNET
}

/** What can shine on a car, and its colour. */
internal enum class CarLight(val partName: String, val red: Float, val green: Float, val blue: Float) {
    HEAD("light_head", 1f, 0.97f, 0.88f), FOG("light_fog", 1f, 0.9f, 0.6f), BRAKE("light_brake", 1f, 0.02f, 0.02f),
    REVERSE("light_reverse", 1f, 1f, 1f), TURN_LEFT("light_turn_left", 1f, 0.35f, 0f), TURN_RIGHT("light_turn_right", 1f, 0.35f, 0f),
}

/** How bright each light is, 0 to 1; without the ones that are off. [blink]: the turn signals are in their lit half. */
internal fun lightLevels(car: CarData.State, blink: Boolean): Map<CarLight, Float> = buildMap {
    val lights = car.lights?.value
    val head = lights?.headLights == CarData.HeadLights.ON || lights?.headLights == CarData.HeadLights.HIGH
    if (head) put(CarLight.HEAD, 1f)
    if (lights?.fog == true) put(CarLight.FOG, 1f)
    // The brake lights double as tail lights.
    if (lights?.brake == true) put(CarLight.BRAKE, 1f) else if (head) put(CarLight.BRAKE, 0.3f)
    if (lights?.reverse ?: (car.gear?.value == 102)) put(CarLight.REVERSE, 1f)
    if (blink && (lights?.hazard == true || lights?.turn == CarData.Turn.LEFT)) put(CarLight.TURN_LEFT, 1f)
    if (blink && (lights?.hazard == true || lights?.turn == CarData.Turn.RIGHT)) put(CarLight.TURN_RIGHT, 1f)
}

/** The edge a door turns on. */
internal enum class Hinge { FRONT, REAR, TOP }

/** [parts]: places in the model's list of parts, which never changes for the same file. */
internal data class DoorSetup(val parts: Set<Int> = emptySet(), val hinge: Hinge, val angle: Int = 60)

/** How the user set up a 3D model: which way it stands, the view for its picture, and its doors. */
internal data class ModelSetup(
    /** Quarter turns: around the car, and nose down (for files that count up along z). */
    val turn: Int = 0, val tip: Int = 0,
    /** Degrees around the car (0 looks at its front) and above it (90 is from the top). */
    val yaw: Float = 180f, val pitch: Float = 90f,
    val doors: Map<CarDoor, DoorSetup> = emptyMap(),
    /** The lamps: places in the model's list of parts. */
    val lights: Map<CarLight, Set<Int>> = emptyMap(),
) {
    /** Lights with a lamp to shine. */
    val shines: List<CarLight> get() = CarLight.entries.filter { lights[it]?.isNotEmpty() == true }

    /** Doors and lights found by the names of the [parts]: the name itself, or with anything but a letter behind it. */
    fun named(parts: List<String?>): ModelSetup {
        val names = parts.map { it.orEmpty().lowercase().replace(Regex("[^a-z0-9]+"), "_") }
        fun find(name: String) = names.indices.filter { names[it] == name || names[it].startsWith(name + "_") || Regex(name + "[0-9]+(_.*)?").matches(names[it]) }.toSet()
        return copy(
            doors = CarDoor.entries.associateWith { DoorSetup(find(it.partName), it.usualHinge()) }.filterValues { it.parts.isNotEmpty() },
            lights = CarLight.entries.associateWith { find(it.partName) }.filterValues { it.isNotEmpty() },
        )
    }

    /** Doors with parts to move. */
    val opens: List<CarDoor> get() = CarDoor.entries.filter { doors[it]?.parts?.isNotEmpty() == true }

    fun toJson() = JSONObject().put("turn", turn).put("tip", tip).put("yaw", yaw.toDouble()).put("pitch", pitch.toDouble())
        .put("doors", JSONObject().apply { opens.forEach { d -> doors.getValue(d).let { put(d.name, JSONObject().put("parts", JSONArray(it.parts.toList())).put("hinge", it.hinge.name).put("angle", it.angle)) } } })
        .put("lights", JSONObject().apply { shines.forEach { put(it.name, JSONArray(lights.getValue(it).toList())) } })

    companion object {
        fun of(o: JSONObject) = ModelSetup(o.getInt("turn"), o.getInt("tip"), o.getDouble("yaw").toFloat(), o.getDouble("pitch").toFloat(),
            o.getJSONObject("doors").let { all -> CarDoor.entries.filter { all.has(it.name) }.associateWith { d ->
                val s = all.getJSONObject(d.name)
                DoorSetup(numbers(s.getJSONArray("parts")), Hinge.valueOf(s.getString("hinge")), s.getInt("angle"))
            } },
            // Not in setups saved before lights existed.
            o.optJSONObject("lights")?.let { all -> CarLight.entries.filter { all.has(it.name) }.associateWith { numbers(all.getJSONArray(it.name)) } }.orEmpty())

        private fun numbers(a: JSONArray) = List(a.length()) { a.getInt(it) }.toSet()
    }
}

/** The doors in [can] that the car reports as open: a bit each, by [CarDoor.ordinal]. */
internal fun openDoors(doors: CarData.Doors?, can: Collection<CarDoor>): Int = can.filter { d ->
    when (d) {
        CarDoor.BOOT -> doors?.trunkOpen == true
        CarDoor.BONNET -> doors?.hoodOpen == true
        else -> doors?.doorsOpen?.getOrNull(d.ordinal) == true
    }
}.sumOf { 1 shl it.ordinal }

/** The usual hinge: doors open at the back, the boot opens backwards and the bonnet forwards. */
internal fun CarDoor.usualHinge() = if (this == CarDoor.BONNET) Hinge.REAR else Hinge.FRONT

/** A box: low x, y, z, then high x, y, z. The car looks along +z, with up at +y and its left at +x. */
internal fun hingeTurn(box: FloatArray, door: CarDoor, hinge: Hinge, angle: Float): Mat {
    val left = box[0] + box[3] >= 0
    val z = if (hinge == Hinge.REAR) box[2] else box[5]
    val away = if (hinge == Hinge.REAR) 1f else -1f
    val (at, turn) = when {
        // Lids swing up.
        door.lid -> floatArrayOf(0f, box[4], z) to floatArrayOf(-angle * away, 0f, 0f)
        // Wings: around the edge at the roof.
        hinge == Hinge.TOP -> floatArrayOf(if (left) box[0] else box[3], box[4], 0f) to floatArrayOf(0f, 0f, if (left) angle else -angle)
        // Around the outer edge of the pillar.
        else -> floatArrayOf(if (left) box[3] else box[0], 0f, z) to floatArrayOf(0f, angle * away * if (left) 1 else -1, 0f)
    }
    return Mat.move(at) * Mat.turn(turn) * Mat.move(FloatArray(3) { -at[it] })
}

/** A 4x4 matrix, column by column. */
internal class Mat(val m: FloatArray) {
    operator fun times(o: Mat) = Mat(FloatArray(16) { i -> (0..3).fold(0f) { sum, k -> sum + m[k * 4 + i % 4] * o.m[i / 4 * 4 + k] } })

    fun point(from: FloatArray, at: Int, to: FloatArray, put: Int) {
        for (r in 0..2) to[put + r] = m[r] * from[at] + m[4 + r] * from[at + 1] + m[8 + r] * from[at + 2] + m[12 + r]
    }

    fun direction(from: FloatArray, at: Int, to: FloatArray, put: Int) {
        for (r in 0..2) to[put + r] = m[r] * from[at] + m[4 + r] * from[at + 1] + m[8 + r] * from[at + 2]
    }

    /** The opposite of a pure turn. */
    fun turnedBack() = Mat(FloatArray(16) { m[it % 4 * 4 + it / 4] })

    companion object {
        private fun one() = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
        fun move(v: FloatArray?) = Mat(one().also { m -> v?.let { m[12] = it[0]; m[13] = it[1]; m[14] = it[2] } })
        fun size(v: FloatArray?) = Mat(one().also { m -> v?.let { m[0] = it[0]; m[5] = it[1]; m[10] = it[2] } })

        /** Degrees around x, then y, then z. */
        fun turn(v: FloatArray?): Mat {
            if (v == null) return Mat(one())
            val (x, y, z) = v.map { Math.toRadians(it.toDouble()) }
            fun m(vararg a: Double) = Mat(FloatArray(16) { a[it].toFloat() })
            return m(cos(z), sin(z), 0.0, 0.0, -sin(z), cos(z), 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0) *
                m(cos(y), 0.0, -sin(y), 0.0, 0.0, 1.0, 0.0, 0.0, sin(y), 0.0, cos(y), 0.0, 0.0, 0.0, 0.0, 1.0) *
                m(1.0, 0.0, 0.0, 0.0, 0.0, cos(x), sin(x), 0.0, 0.0, -sin(x), cos(x), 0.0, 0.0, 0.0, 0.0, 1.0)
        }
    }
}
