package net.prototux.aare.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestDriveTest {
    private fun TestDrive.drive(seconds: Int) = (1..seconds * 10).fold(this) { car, _ -> car.step(0.1f) }

    @Test fun acceleratesOnlyInGear() {
        assertTrue(TestDrive(gear = "D", accelerator = 1f).drive(5).kmh in 50f..100f)
        assertTrue(TestDrive(gear = "D", accelerator = 1f).drive(300).kmh in 140f..180f)
        assertTrue(TestDrive(gear = "R", accelerator = 1f).drive(60).kmh in 10f..20f)
        for (gear in listOf("P", "N")) assertEquals(0f, TestDrive(gear, accelerator = 1f).drive(5).kmh, 0f)
    }

    @Test fun brakesToAStopAndStaysThere() {
        assertEquals(0f, TestDrive("D", brake = 1f, kmh = 100f).drive(4).kmh, 0f)
        assertTrue(TestDrive("D", kmh = 100f).drive(4).kmh in 80f..99f) // rolls on without a pedal
    }

    @Test fun noParkOrReverseOnTheMove() {
        val moving = TestDrive("D", kmh = 50f)
        assertFalse(moving.canShift("P") || moving.canShift("R"))
        assertTrue(moving.canShift("N") && moving.copy(gear = "N").canShift("D") && moving.copy(kmh = 0f).canShift("P"))
    }

    @Test fun reachesTheCarScreenLikeTheFeed() {
        val s = CarData.State().withFeed(TestDrive("R", brake = 0.5f, kmh = 7.2f, turn = "left", headlights = "high",
            open = setOf(CarDoor.BOOT, CarDoor.REAR_LEFT)).json(), 1)
        assertEquals("reverse", s.gearName)
        assertEquals(2f, s.speed!!.value.metersPerSecond, 0.01f)
        assertEquals(CarData.Lights(CarData.HeadLights.HIGH, CarData.Turn.LEFT, hazard = false, brake = true, fog = false, reverse = true), s.lights!!.value)
        assertEquals(CarData.Doors(hoodOpen = false, trunkOpen = true, doorsOpen = listOf(false, false, true, false)), s.doors!!.value)
    }
}
