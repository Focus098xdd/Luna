package io.github.focus098xdd.luna.glass;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The box blur used for the Liquid Glass backdrops. */
public class LiquidGlassBlurTest {
    private static final int W = 24;
    private static final int H = 16;

    @Test public void flatColourStaysFlat() {
        int[] in = new int[W * H];
        java.util.Arrays.fill(in, 0xFF336699);
        int[] out = new int[W * H];
        LiquidGlass.boxBlur(in, out, W, H, true);
        for (int pixel : out) assertEquals(0xFF336699, pixel);
        LiquidGlass.boxBlur(out, in, W, H, false);
        for (int pixel : in) assertEquals(0xFF336699, pixel);
    }

    @Test public void spreadsABrightDotSideways() {
        int[] in = new int[W * H];
        java.util.Arrays.fill(in, 0xFF000000);
        int centre = 8 * W + 12;
        in[centre] = 0xFFFFFFFF;
        int[] out = new int[W * H];
        LiquidGlass.boxBlur(in, out, W, H, true);
        int dimmed = out[centre] & 0xFF;
        assertTrue("dot is dimmed", dimmed < 0xFF && dimmed > 0);
        assertTrue("neighbour lit", (out[centre + 3] & 0xFF) > 0);
        assertEquals("other rows untouched", 0, out[centre + W] & 0xFF);
        assertEquals("alpha kept", 0xFF, out[centre] >>> 24);
    }
}
