package net.prototux.aare.ui.car

import net.prototux.aare.R
import net.prototux.aare.car.CarData
import org.junit.Assert.assertEquals
import org.junit.Test

class LunaWarningsTest {
    private fun shown(state: CarData.State) = lunaWarnings(state).map { it.label }

    @Test fun `shows nothing the car did not report`() = assertEquals(emptyList<Int>(), shown(CarData.State()))

    @Test fun `hazard lights light both turn signals`() {
        val lights = CarData.Lights(CarData.HeadLights.HIGH, CarData.Turn.LEFT, hazard = true)
        assertEquals(listOf(R.string.luna_hazard, R.string.luna_high_beam), shown(CarData.State(lights = CarData.Timed(lights, 0))))
        assertEquals(true to true, lunaTurnSignals(CarData.State(lights = CarData.Timed(lights, 0))))
        assertEquals(true to false, lunaTurnSignals(CarData.State(lights = CarData.Timed(lights.copy(hazard = false), 0))))
    }

    @Test fun `an open door and the parking brake are listed`() {
        val state = CarData.State(parkingBrake = CarData.Timed(true, 0), doors = CarData.Timed(CarData.Doors(false, false, listOf(false, true)), 0))
        assertEquals(listOf(R.string.luna_parking_brake, R.string.luna_door_open), shown(state))
    }
}
