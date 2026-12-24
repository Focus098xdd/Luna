package com.example.luna.feature.apple

/** The AirPods' listening modes, with their value on the wire. */
enum class NoiseMode(val wire: Byte) { OFF(1), NOISE_CANCELLATION(2), TRANSPARENCY(3), ADAPTIVE(4) }

/**
 * Apple's accessory protocol over L2CAP: only what Luna uses. Every packet arrives in one read. The
 * formats are documented by LibrePods ("AAP Definitions"). Not related to module/aap (Android Auto).
 */
object AapPackets {
    const val PSM = 0x1001
    const val SERVICE = "74ec2172-0bad-4d01-8f77-997b2be0722a"

    /** Sent in this order right after connecting: hello, tell me everything, allow Adaptive. */
    val GREETING = listOf(
        bytes(0, 0, 4, 0, 1, 0, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        bytes(4, 0, 4, 0, 0x0F, 0, 0xFF, 0xFF, 0xFF, 0xFF),
        bytes(4, 0, 4, 0, 0x4D, 0, 0xD7, 0, 0, 0, 0, 0, 0, 0),
    )

    fun setNoiseMode(mode: NoiseMode) = bytes(4, 0, 4, 0, 9, 0, 0x0D, mode.wire.toInt(), 0, 0, 0)

    /** The mode a packet announces, or null if it is about something else. */
    fun noiseMode(packet: ByteArray): NoiseMode? {
        if (!packet.isMessage(0x09) || packet.size < 8 || packet[6].toInt() != 0x0D) return null
        return NoiseMode.entries.firstOrNull { it.wire == packet[7] }
    }

    /** [status] updated with a packet's batteries or ear state; null if the packet has neither. */
    fun update(status: AirPodsStatus, packet: ByteArray): AirPodsStatus? = when {
        packet.isMessage(0x04) && packet.size > 6 -> {
            var next = status
            for (index in 0 until packet[6].toInt()) {
                val at = 7 + index * 5
                if (at + 3 >= packet.size) break
                val level = packet[at + 2].toInt()
                val state = packet[at + 3].toInt()
                val battery = if (state == DISCONNECTED || level !in 0..100) null else PodBattery(level, state == CHARGING || state == CHARGING_OPTIMIZED)
                next = when (packet[at].toInt()) {
                    0x01 -> next.copy(left = battery, single = true)
                    0x04 -> next.copy(left = battery)
                    0x02 -> next.copy(right = battery)
                    0x08 -> next.copy(case = battery)
                    else -> next
                }
            }
            next
        }
        packet.isMessage(0x06) && packet.size >= 8 ->
            status.copy(inEar = (if (packet[6].toInt() == 0) 1 else 0) + (if (packet[7].toInt() == 0) 1 else 0))
        else -> null
    }

    private const val CHARGING = 1
    private const val DISCONNECTED = 4
    private const val CHARGING_OPTIMIZED = 5

    private fun ByteArray.isMessage(opcode: Int) =
        size >= 6 && this[0].toInt() == 4 && this[2].toInt() == 4 && this[4].toInt() == opcode && this[5].toInt() == 0

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
