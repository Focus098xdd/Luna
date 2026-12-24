package net.prototux.aare.host

import net.prototux.aare.Settings
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriverSideTest {
    @Test fun automaticFollowsTheCar() {
        assertTrue(onRight(Settings.RAIL_AUTO, auto = true))
        assertFalse(onRight(Settings.RAIL_AUTO, auto = false))
    }

    @Test fun aChosenSideWinsOverTheCar() {
        assertFalse(onRight(Settings.RAIL_LEFT, auto = true))
        assertTrue(onRight(Settings.RAIL_RIGHT, auto = false))
    }
}
