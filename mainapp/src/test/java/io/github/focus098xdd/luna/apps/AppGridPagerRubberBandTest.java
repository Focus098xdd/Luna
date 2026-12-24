package io.github.focus098xdd.luna.apps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Resistance when dragging past the first / last launchpad page. */
public class AppGridPagerRubberBandTest {
    private static final float WIDTH = 2000f;

    @Test public void zeroStaysZero() {
        assertEquals(0f, AppGridPager.rubberBand(0f, WIDTH), 0.001f);
    }

    @Test public void keepsDirection() {
        assertTrue(AppGridPager.rubberBand(300f, WIDTH) > 0f);
        assertTrue(AppGridPager.rubberBand(-300f, WIDTH) < 0f);
        assertEquals(-AppGridPager.rubberBand(300f, WIDTH), AppGridPager.rubberBand(-300f, WIDTH), 0.001f);
    }

    @Test public void movesLessThanTheFingerAndGrowsMonotonically() {
        float previous = 0f;
        for (float dx = 100f; dx <= 6000f; dx += 100f) {
            float stretched = AppGridPager.rubberBand(dx, WIDTH);
            assertTrue("less than the finger at " + dx, stretched < dx);
            assertTrue("grows at " + dx, stretched > previous);
            assertTrue("never past one width at " + dx, stretched < WIDTH);
            previous = stretched;
        }
    }
}
