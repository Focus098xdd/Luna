package net.prototux.aare.car

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarDoorsTest {
    private val leftDoor = floatArrayOf(0.9f, 0f, -0.5f, 1f, 1f, 0.5f)
    private fun Mat.at(x: Float, y: Float, z: Float) = FloatArray(3).also { point(floatArrayOf(x, y, z), 0, it, 0) }

    @Test fun doorsSwingOutAndLidsSwingUp() {
        // The far edge of the left door goes further left (+x), whichever edge it turns on; the hinge stays.
        assertTrue(hingeTurn(leftDoor, CarDoor.FRONT_LEFT, Hinge.FRONT, 60f).at(1f, 0f, -0.5f)[0] > 1.5f)
        assertTrue(hingeTurn(leftDoor, CarDoor.FRONT_LEFT, Hinge.REAR, 60f).at(1f, 0f, 0.5f)[0] > 1.5f)
        assertEquals(1f, hingeTurn(leftDoor, CarDoor.FRONT_LEFT, Hinge.FRONT, 60f).at(1f, 0f, 0.5f)[0], 1e-5f)
        assertTrue(hingeTurn(leftDoor, CarDoor.FRONT_LEFT, Hinge.TOP, 60f).at(0.9f, 0f, 0f)[0] > 1.5f)
        val rightDoor = floatArrayOf(-1f, 0f, -0.5f, -0.9f, 1f, 0.5f)
        assertTrue(hingeTurn(rightDoor, CarDoor.FRONT_RIGHT, Hinge.FRONT, 60f).at(-1f, 0f, -0.5f)[0] < -1.5f)
        assertTrue(hingeTurn(rightDoor, CarDoor.FRONT_RIGHT, Hinge.TOP, 60f).at(-0.9f, 0f, 0f)[0] < -1.5f)
        val boot = floatArrayOf(-0.8f, 0.8f, -2f, 0.8f, 1f, -1.2f)
        assertTrue(hingeTurn(boot, CarDoor.BOOT, Hinge.FRONT, 60f).at(0f, 1f, -2f)[1] > 1.5f)
        val bonnet = floatArrayOf(-0.8f, 0.8f, 1f, 0.8f, 1f, 2f)
        assertTrue(hingeTurn(bonnet, CarDoor.BONNET, Hinge.REAR, 60f).at(0f, 1f, 2f)[1] > 1.5f)
    }

    @Test fun onlyDoorsTheModelHasAreOpened() {
        val report = CarData.Doors(hoodOpen = true, trunkOpen = null, doorsOpen = listOf(false, true))
        assertEquals(0b100010, openDoors(report, CarDoor.entries))
        assertEquals(0b10, openDoors(report, listOf(CarDoor.FRONT_RIGHT, CarDoor.REAR_LEFT)))
        assertEquals(0, openDoors(null, CarDoor.entries))
    }

    @Test fun setupSurvivesSaving() {
        val setup = ModelSetup(1, 3, 90f, 20f, mapOf(CarDoor.BOOT to DoorSetup(setOf(3, 7), Hinge.FRONT, 45)), mapOf(CarLight.FOG to setOf(4)))
        assertEquals(setup, ModelSetup.of(JSONObject(setup.toJson().toString())))
        val old = setup.toJson().also { it.remove("lights") }
        assertEquals(setup.copy(lights = emptyMap()), ModelSetup.of(old))
    }

    @Test fun partsAreFoundByName() {
        val found = ModelSetup().named(listOf("Body", "Door_Front_Left", "door front left.001", "trunk", "Hoodie", "light_brake2", null, "hood-lid"))
        assertEquals(setOf(1, 2), found.doors.getValue(CarDoor.FRONT_LEFT).parts)
        assertEquals(listOf(CarDoor.FRONT_LEFT, CarDoor.BOOT, CarDoor.BONNET), found.opens)
        assertEquals(setOf(7), found.doors.getValue(CarDoor.BONNET).parts)
        assertEquals(mapOf(CarLight.BRAKE to setOf(5)), found.lights)
    }

    @Test fun lightsFollowTheCar() {
        fun levels(gear: Int?, lights: CarData.Lights?, blink: Boolean = true) =
            lightLevels(CarData.State(gear = gear?.let { CarData.Timed(it, 0) }, lights = lights?.let { CarData.Timed(it, 0) }), blink)
        assertEquals(emptyMap<CarLight, Float>(), levels(null, null))
        assertEquals(setOf(CarLight.REVERSE), levels(102, null).keys)
        val on = CarData.Lights(CarData.HeadLights.ON, CarData.Turn.LEFT, null)
        assertEquals(setOf(CarLight.HEAD, CarLight.BRAKE, CarLight.TURN_LEFT), levels(100, on).keys)
        assertTrue(levels(100, on).getValue(CarLight.BRAKE) < levels(100, on.copy(brake = true)).getValue(CarLight.BRAKE))
        assertEquals(setOf(CarLight.HEAD, CarLight.BRAKE), levels(100, on, blink = false).keys)
        assertEquals(setOf(CarLight.TURN_LEFT, CarLight.TURN_RIGHT), levels(null, CarData.Lights(null, null, true)).keys)
    }

    @Test fun theFeedFillsInTheLightsTheCarDoesNotSend() {
        val car = CarData.State(lights = CarData.Timed(CarData.Lights(CarData.HeadLights.ON, null, false), 1))
        val feed = CarData.State(lights = CarData.Timed(CarData.Lights(CarData.HeadLights.OFF, null, null, brake = true), 2))
        assertEquals(CarData.Lights(CarData.HeadLights.ON, null, false, brake = true), car.orElse(feed).lights?.value)
    }
}
