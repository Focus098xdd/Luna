package io.github.focus098xdd.luna.light;

/** Turns SAM 3's coarse masks into ones that follow the photo's edges. */
final class MaskMath {
    /** Side of the masks SAM 3 gives; they cover the whole photo, stretched to a square. */
    static final int COARSE = 288;
    /** Side of the photo SAM 3 looks at, and of the finished masks. */
    static final int FINE = 1008;
    private static final int RADIUS = 10; // three of the coarse pixels
    private static final int EDGE = 12;
    private static final float SMOOTH = 4e-4f;

    private MaskMath() { }

    /**
     * Enlarges a mask with a guided filter, so its edge lies on the edge in the photo.
     * @param coarse above 0 where the object is, {@link #COARSE} squared
     * @param photo the photo's pixels, {@link #FINE} squared
     * @return 0..255 per pixel
     */
    static byte[] refine(float[] coarse, int[] photo) {
        int count = FINE * FINE;
        float[] guide = new float[count];
        float[] mask = new float[count];
        float scale = COARSE / (float) FINE;
        for (int y = 0; y < FINE; y++) {
            float sy = Math.max(0, Math.min(COARSE - 1.001f, (y + 0.5f) * scale - 0.5f));
            int y0 = (int) sy;
            float fy = sy - y0;
            for (int x = 0; x < FINE; x++) {
                float sx = Math.max(0, Math.min(COARSE - 1.001f, (x + 0.5f) * scale - 0.5f));
                int x0 = (int) sx;
                float fx = sx - x0;
                int at = y0 * COARSE + x0;
                float logit = (coarse[at] * (1 - fx) + coarse[at + 1] * fx) * (1 - fy)
                        + (coarse[at + COARSE] * (1 - fx) + coarse[at + COARSE + 1] * fx) * fy;
                int i = y * FINE + x;
                mask[i] = (float) (1 / (1 + Math.exp(-logit)));
                guide[i] = luma(photo[i]) / 255f;
            }
        }
        float[] meanGuide = blur(guide);
        float[] meanMask = blur(mask);
        float[] a = new float[count];
        float[] b = new float[count];
        for (int i = 0; i < count; i++) {
            a[i] = guide[i] * mask[i];
            b[i] = guide[i] * guide[i];
        }
        a = blur(a);
        b = blur(b);
        for (int i = 0; i < count; i++) {
            float slope = (a[i] - meanGuide[i] * meanMask[i]) / (b[i] - meanGuide[i] * meanGuide[i] + SMOOTH);
            a[i] = slope;
            b[i] = meanMask[i] - slope * meanGuide[i];
        }
        a = blur(a);
        b = blur(b);
        byte[] out = new byte[count];
        for (int i = 0; i < count; i++) {
            float value = (a[i] * guide[i] + b[i] - 0.5f) * 1.6f + 0.5f; // the filter softens; sharpen it back
            out[i] = (byte) Math.round(255 * Math.max(0, Math.min(1, value)));
        }
        return out;
    }

    /**
     * Lets a sky reach what stands in front of it: SAM 3 stops some pixels short of roofs and well before thin branches,
     * which shows as a bright line once the sky gets darker. Pixels next to the mask join it when their colour is much
     * closer to what is inside it around there than to what is outside. Tried on trees, roofs and snowy mountains.
     */
    static byte[] reach(byte[] from, int[] photo) {
        int count = FINE * FINE;
        float[] mask = new float[count];
        for (int i = 0; i < count; i++) { // the mask also stops short of the photo's own edges: there it goes on as it was
            int x = Math.max(EDGE, Math.min(FINE - 1 - EDGE, i % FINE));
            int y = Math.max(EDGE, Math.min(FINE - 1 - EDGE, i / FINE));
            mask[i] = Math.max(from[i] & 0xFF, from[y * FINE + x] & 0xFF) / 255f;
        }
        for (int time = 0; time < 3; time++) {
            float[] share = blur(mask);
            float[] toInside = new float[count];
            float[] toOutside = new float[count];
            float[] apart = new float[count];
            for (int shift = 0; shift <= 16; shift += 8) {
                float[] all = new float[count];
                float[] inside = new float[count];
                for (int i = 0; i < count; i++) {
                    all[i] = (photo[i] >> shift & 0xFF) / 255f;
                    inside[i] = all[i] * mask[i];
                }
                all = blur(all);
                inside = blur(inside);
                for (int i = 0; i < count; i++) {
                    float here = (photo[i] >> shift & 0xFF) / 255f;
                    float in = inside[i] / Math.max(share[i], 1e-4f);
                    float out = (all[i] - inside[i]) / Math.max(1 - share[i], 1e-4f);
                    toInside[i] += (here - in) * (here - in);
                    toOutside[i] += (here - out) * (here - out);
                    apart[i] += (in - out) * (in - out);
                }
            }
            for (int i = 0; i < count; i++) {
                float alike = step(0.7f, 0.9f, toOutside[i] / (toInside[i] + toOutside[i] + 1e-6f));
                mask[i] = Math.max(mask[i], alike * step(0.004f, 0.016f, apart[i]) * step(0.05f, 0.1f, share[i]));
            }
        }
        mask = meanAcross(meanAcross(mask, 1), 1);
        byte[] out = new byte[count];
        for (int i = 0; i < count; i++) out[i] = (byte) Math.round(255 * Math.min(1, mask[i]));
        return out;
    }

    /** 0 up to {@code from}, 1 beyond {@code to}, smooth in between. */
    private static float step(float from, float to, float value) {
        float at = Math.max(0, Math.min(1, (value - from) / (to - from)));
        return at * at * (3 - 2 * at);
    }

    static int luma(int argb) {
        return (54 * (argb >> 16 & 0xFF) + 183 * (argb >> 8 & 0xFF) + 19 * (argb & 0xFF)) >> 8;
    }

    /** The mean of the square around each pixel. */
    private static float[] blur(float[] in) {
        return meanAcross(meanAcross(in, RADIUS), RADIUS);
    }

    /** The mean along each row, turned on its side, so that doing it twice does both directions. */
    private static float[] meanAcross(float[] in, int radius) {
        float[] out = new float[in.length];
        for (int y = 0; y < FINE; y++) {
            int row = y * FINE;
            double sum = 0;
            for (int x = 0; x < radius; x++) sum += in[row + x];
            for (int x = 0; x < FINE; x++) {
                if (x + radius < FINE) sum += in[row + x + radius];
                if (x - radius - 1 >= 0) sum -= in[row + x - radius - 1];
                int width = Math.min(FINE - 1, x + radius) - Math.max(0, x - radius) + 1;
                out[x * FINE + y] = (float) (sum / width);
            }
        }
        return out;
    }

    /** Joins the masks of everything found into one: 3 where any of them is, -3 elsewhere. Rows are packed bits. */
    static void join(byte[] bits, int offset, float[] into) {
        for (int i = 0; i < COARSE * COARSE; i++) {
            if ((bits[offset + (i >> 3)] & (0x80 >> (i & 7))) != 0) into[i] = 3;
        }
    }
}
