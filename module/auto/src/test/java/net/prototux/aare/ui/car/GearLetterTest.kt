package net.prototux.aare.ui.car

import org.junit.Assert.assertEquals
import org.junit.Test

class GearLetterTest {
    @Test fun `lights the gear the car reports, and nothing when it reports none`() {
        val expected = mapOf("park" to "P", "reverse" to "R", "neutral" to "N", "drive" to "D", "gear 3" to "D", null to null)
        expected.forEach { (name, letter) -> assertEquals(letter, gearLetter(name)) }
    }

    @Test fun rearInDriveAndFrontInReverse() {
        assertEquals(180f, facing("D", false))
        assertEquals(0f, facing("R", true))
        assertEquals(180f, facing(null, true))
        assertEquals(null, facing(null, false))
        assertEquals(null, facing("P", false))
    }
}
