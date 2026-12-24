package net.prototux.aare.car

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VisibleBoxTest {
    private val solid = 0xFF000000.toInt()

    @Test fun boxGoesAroundTheVisiblePixels() {
        val image = IntArray(5 * 4)
        image[1 * 5 + 2] = solid
        image[3 * 5 + 1] = solid
        assertArrayEquals(intArrayOf(1, 1, 2, 3), visibleBox(image, 5))
    }

    @Test fun emptyImageHasNoBox() = assertNull(visibleBox(IntArray(20), 5))
}
