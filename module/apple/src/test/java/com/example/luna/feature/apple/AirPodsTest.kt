package com.example.luna.feature.apple

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirPodsTest {
    private fun hex(text: String) = text.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    // The broadcasts are recordings of real AirPods from CAPod's tests (GPL-3.0).

    @Test fun bothInTheCaseAndCharging() {
        val status = AirPodsStatus.fromAdvertisement(
            hex("07 19 01 14 20 55 88 F9 51 00 04 20 50 03 CA D5 C9 AC 0F FA 84 78 94 5A 4D DF F5"))!!
        assertEquals(AirPodsStatus(null, null, PodBattery(90, true), 0), status.copy(left = null, right = null))
        assertEquals(80, status.left!!.level)
        assertEquals(80, status.lowest)
    }

    @Test fun bothInTheEarAndCaseUnknown() {
        assertEquals(AirPodsStatus(PodBattery(100, false), PodBattery(90, false), null, 2), AirPodsStatus.fromAdvertisement(
            hex("07 19 01 14 20 2B 9A 8F 01 00 04 0F 26 1A C4 2B FA 2F B9 B6 08 CD 60 CB DF 75 AB")))
    }

    @Test fun rightPodSendingSwapsTheSides() {
        val left = hex("07 19 01 14 20 2B 9A 8F 01 00 04 0F 26 1A C4 2B FA 2F B9 B6 08 CD 60 CB DF 75 AB")
        left[5] = 0x0B
        val status = AirPodsStatus.fromAdvertisement(left)!!
        assertEquals(90, status.left!!.level)
        assertEquals(100, status.right!!.level)
    }

    @Test fun overEarModelsHaveOneBattery() {
        val worn = hex("07 19 01 0A 20 23 07 80 03 03 65 1F 28 32 D0 D9 71 43 00 9A 40 E7 6B EA 6C 2C FB")
        assertEquals(AirPodsStatus(PodBattery(70, false), null, null, 2, single = true), AirPodsStatus.fromAdvertisement(worn))
        worn[5] = 0x03
        assertEquals(0, AirPodsStatus.fromAdvertisement(worn)!!.inEar)
    }

    @Test fun otherBroadcastsAreIgnored() {
        assertNull(AirPodsStatus.fromAdvertisement(ByteArray(0)))
        assertNull(AirPodsStatus.fromAdvertisement(hex("10 05 01 14 20 55 88")))
        assertNull(AirPodsStatus.fromAdvertisement(ByteArray(27).also { it[0] = 7; it[1] = 25; it[2] = 7 }))
    }

    @Test fun controlChannelPackets() {
        val battery = AapPackets.update(AirPodsStatus(inEar = 1),
            hex("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01"))
        assertEquals(AirPodsStatus(PodBattery(99, true), PodBattery(100, false), PodBattery(17, false), 1), battery)
        assertEquals(1, AapPackets.update(AirPodsStatus(), hex("04 00 04 00 06 00 00 01"))!!.inEar)
        assertEquals(NoiseMode.TRANSPARENCY, AapPackets.noiseMode(hex("04 00 04 00 09 00 0D 03 00 00 00")))
        assertEquals(NoiseMode.TRANSPARENCY, AapPackets.noiseMode(AapPackets.setNoiseMode(NoiseMode.TRANSPARENCY)))
        assertNull(AapPackets.noiseMode(hex("04 00 04 00 09 00 28 01 00 00 00")))
        // Cut short: keeps what it could read, and doesn't crash.
        assertEquals(100, AapPackets.update(AirPodsStatus(), hex("04 00 04 00 04 00 03 02 01 64 02 01 04"))!!.right!!.level)
    }

    @Test fun earDetectionResumesOnlyWhatItPaused() {
        val ear = EarPlayback()
        assertNull(ear.onInEar(2, true)) // the first state is only a starting point
        assertEquals(EarPlayback.Action.PAUSE, ear.onInEar(1, true))
        assertNull(ear.onInEar(0, false))
        assertNull(ear.onInEar(1, false))
        assertEquals(EarPlayback.Action.PLAY, ear.onInEar(2, false))
        assertNull(ear.onInEar(1, false)) // the user had paused
        assertNull(ear.onInEar(2, false))
    }
}
