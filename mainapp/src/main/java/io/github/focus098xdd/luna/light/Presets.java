package io.github.focus098xdd.luna.light;

import static io.github.focus098xdd.luna.light.Adjust.*;

/** Ready-made looks. Their names are in R.array.light_presets, in this order. */
final class Presets {
    private Presets() { }

    /** Slider values in pairs: which, value. */
    private static final Object[][] ALL = {
            {},
            { CONTRAST, 12, HIGHLIGHTS, -25, SHADOWS, 20, CLARITY, 12, VIBRANCE, 35, SATURATION, 6 }, // Vivid
            { HIGHLIGHTS, -20, SHADOWS, 25, TEMP, 28, TINT, 6, VIBRANCE, 15 }, // Warm
            { CONTRAST, 8, SHADOWS, 10, TEMP, -28, SATURATION, -8 }, // Cool
            { EXPOSURE, 0.2f, HIGHLIGHTS, -40, SHADOWS, 30, TEMP, 45, TINT, 12, VIBRANCE, 25, CLARITY, 8 }, // Golden Hour
            { CONTRAST, 25, HIGHLIGHTS, -40, BLACKS, -20, TEMP, -10, TINT, -6, SATURATION, -18, VIGNETTE, -20 }, // Cinematic
            { EXPOSURE, -0.3f, CONTRAST, 20, HIGHLIGHTS, -50, SATURATION, -28, CLARITY, 18, VIGNETTE, -30 }, // Moody
            { CONTRAST, -12, BLACKS, 60, HIGHLIGHTS, -20, SATURATION, -12, GRAIN, 18 }, // Matte
            { CONTRAST, -20, BLACKS, 80, WHITES, -20, SATURATION, -25, TEMP, 12, GRAIN, 30 }, // Faded Film
            { EXPOSURE, 0.35f, CONTRAST, -10, SHADOWS, 30, CLARITY, -25, VIBRANCE, 10 }, // Soft
            { SATURATION, -100, CONTRAST, 12, HIGHLIGHTS, -15, SHADOWS, 10 }, // B&W
            { SATURATION, -100, CONTRAST, 55, CLARITY, 35, BLACKS, -25, GRAIN, 30, VIGNETTE, -20 }, // B&W Punch
    };

    static int count() {
        return ALL.length;
    }

    static float[] values(int index) {
        float[] values = new float[COUNT];
        Object[] pairs = ALL[index];
        for (int i = 0; i < pairs.length; i += 2) {
            values[((Adjust) pairs[i]).ordinal()] = ((Number) pairs[i + 1]).floatValue();
        }
        return values;
    }
}
