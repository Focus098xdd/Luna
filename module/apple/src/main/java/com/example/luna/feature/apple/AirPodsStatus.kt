package com.example.luna.feature.apple

/** One battery: its level in percent and whether it charges. */
data class PodBattery(val level: Int, val charging: Boolean)

/** What the AirPods last said. A battery is null while unknown (a pod out of reach, a closed case). */
data class AirPodsStatus(
    val left: PodBattery? = null,
    val right: PodBattery? = null,
    val case: PodBattery? = null,
    /** How many pods are in an ear: 0, 1 or 2. */
    val inEar: Int = 0,
    /** Over-ear AirPods: [left] is the only battery. */
    val single: Boolean = false,
) {
    /** The emptier pod, which is the number worth showing alone; null while both are unknown. */
    val lowest: Int? get() = listOfNotNull(left, right).minOfOrNull { it.level }

    companion object {
        /** Apple's company id in Bluetooth LE advertisements. */
        const val APPLE = 0x004C
        const val MESSAGE_TYPE: Byte = 0x07
        const val MESSAGE_LENGTH: Byte = 25

        // Over-ear models: one battery, a different ear layout.
        private val HEADPHONES = setOf(0x0A20, 0x1F20, 0x2D20)

        /**
         * Reads AirPods' public advertisement (Apple's manufacturer data, starting at the message type),
         * or null for anything else. Levels come in steps of 10%. The layout is documented by the CAPod
         * and LibrePods projects.
         */
        fun fromAdvertisement(data: ByteArray): AirPodsStatus? {
            if (data.size < 2 + MESSAGE_LENGTH || data[0] != MESSAGE_TYPE || data[1] != MESSAGE_LENGTH) return null
            fun byte(index: Int) = data[2 + index].toInt() and 0xFF
            if (byte(0) != 0x01) return null // another message of the same type, with other content
            val model = (byte(1) shl 8) or byte(2)
            val status = byte(3)
            val low = byte(4) and 0x0F
            val high = byte(4) shr 4
            val flags = byte(5) shr 4
            fun battery(nibble: Int, chargingBit: Int) =
                if (nibble == 15) null else PodBattery((nibble * 10).coerceAtMost(100), flags shr chargingBit and 1 == 1)

            if (model in HEADPHONES) {
                val level = battery(low, 0)
                return AirPodsStatus(left = level, inEar = if (status and 0x20 != 0) 2 else 0, single = true)
            }
            // The low nibble belongs to the pod that is sending, which is the left one if bit 5 is set.
            val leftSends = status and 0x20 != 0
            val sender = battery(low, 0)
            val other = battery(high, 1)
            return AirPodsStatus(
                left = if (leftSends) sender else other,
                right = if (leftSends) other else sender,
                case = battery(byte(5) and 0x0F, 2),
                inEar = (status shr 1 and 1) + (status shr 3 and 1),
            )
        }
    }
}

/** Pauses when a pod leaves the ear and resumes when it returns, but only what it paused itself. */
class EarPlayback {
    enum class Action { PAUSE, PLAY }

    private var last: Int? = null
    private var resumeAt = 0

    /** @param playing whether the device plays anything right now */
    fun onInEar(count: Int, playing: Boolean): Action? {
        val before = last
        last = count
        if (before == null || count == before) return null
        if (count < before) {
            if (!playing) return null
            resumeAt = before
            return Action.PAUSE
        }
        if (resumeAt == 0 || count < resumeAt) return null
        resumeAt = 0
        return if (playing) null else Action.PLAY
    }
}
