package io.github.focus098xdd.luna.light;

import static io.github.focus098xdd.luna.light.Adjust.*;

import java.util.EnumSet;
import java.util.Set;

/**
 * Auto Enhance: slider values for a photo, never a picture. Two steps, because AdaptivePhotoNet's values hardly depend on
 * the photo (it asks for the same exposure when one is two stops too dark): the photo itself is measured and corrected
 * here, then the model adds its style. What the model sees in the photo guides the corrections.
 * The numbers were tuned on 33 photos, each also made too dark, too bright, dull, flat, harsh, warm and cool.
 */
final class AutoEnhance {
    /** Auto leaves these as the user has them. */
    private static final Set<Adjust> OTHERS = EnumSet.of(TEXTURE, CLARITY, DEHAZE, GRAIN, SHARPEN, NOISE);

    // What the model is sure of (PhotoNet.Answer.scene)
    private static final int SKIN = 2, OUTDOOR = 5, NIGHT = 6, BACKLIT = 8;

    private static final float[] LIGHT = new float[256];

    static {
        for (int i = 0; i < 256; i++) LIGHT[i] = (float) toLight(i / 255.0);
    }

    private AutoEnhance() { }

    /**
     * @param pixels a small copy of the photo, {@link PhotoNet#SIDE} squared
     * @param answer what the model says, or null to only correct the photo
     * @param values the sliders, changed in place
     */
    static void apply(int[] pixels, PhotoNet.Answer answer, float[] values) {
        for (Adjust adjust : Adjust.values()) if (!OTHERS.contains(adjust)) values[adjust.ordinal()] = 0;
        correct(pixels, answer == null ? new float[10] : answer.scene, values);
        if (answer != null) addStyle(answer.recipe, values);
        for (Adjust adjust : Adjust.values()) {
            int i = adjust.ordinal();
            float steps = adjust == EXPOSURE ? 20 : 1;
            if (!OTHERS.contains(adjust)) values[i] = Math.round(range(values[i], adjust.min, adjust.max) * steps) / steps;
        }
    }

    // ---- What the photo needs ----

    private static void correct(int[] pixels, float[] scene, float[] values) {
        int[] histogram = new int[256];
        double colorful = 0;
        for (int pixel : pixels) {
            histogram[MaskMath.luma(pixel)]++;
            int max = Math.max(pixel >> 16 & 0xFF, Math.max(pixel >> 8 & 0xFF, pixel & 0xFF));
            int min = Math.min(pixel >> 16 & 0xFF, Math.min(pixel >> 8 & 0xFF, pixel & 0xFF));
            colorful += (max - min) / (max + 8.0) / pixels.length;
        }
        double middle = percentile(histogram, 0.5) / 255.0;
        double high = percentile(histogram, 0.98) / 255.0;
        double burnt = 0; // the part of the photo that is white
        for (int i = 250; i < 256; i++) burnt += histogram[i] / (double) pixels.length;
        double over = range(3 * (burnt - 0.04), 0, 1);
        boolean night = scene[NIGHT] > 0.5f;

        // Too dark: its brightest parts are dark. Too bright: much of it is white.
        double stops = -0.5 * over;
        double dark = -1.04 * log2(Math.max(0.002, toLight(high))) - 0.68;
        if (dark > 0.25) {
            double most = log2(toLight(0.6) / Math.max(1e-4, toLight(middle))); // hazy photos are bright already
            stops = Math.min(range(1.1 * (dark - 0.25), 0, 2.5), Math.max(0, most)) * (night ? 0.35 : 1);
        }
        set(values, EXPOSURE, stops);

        // The rest is for the photo as it is with that exposure.
        double lowest = exposed(percentile(histogram, 0.02) / 255.0, stops);
        double low = exposed(percentile(histogram, 0.1) / 255.0, stops);
        double upper = exposed(percentile(histogram, 0.9) / 255.0, stops);
        high = exposed(high, stops);
        set(values, HIGHLIGHTS, -range((high - 0.88) * 150, 0, 15) * (1 - over));
        set(values, SHADOWS, range((0.16 - low) * 250, 0, 40) * (night ? 0.5 : 1));
        // White stays white: there is nothing to bring back in it, so only the middle gets darker, with the curve.
        set(values, WHITES, over > 0 ? range((1 / exposed(1, stops) - 1) / 0.3 * 100, 0, 60) : range((0.93 - high) * 200, 0, 50));
        set(values, CURVE_DARKS, -20 * over);
        set(values, CURVE_MIDTONES, -45 * over);
        set(values, CURVE_LIGHTS, -40 * over);
        set(values, BLACKS, -range((lowest - 0.06) * 250, 0, 100) * (1 - 0.5 * over));
        set(values, CONTRAST, range((0.45 - (upper - low)) * 110, 0, 35) - range((upper - low - 0.82) * 150, 0, 20));

        double[] cast = cast(pixels);
        double keep = scene[OUTDOOR] > 0.5f && scene[BACKLIT] > 0.5f ? 0.3 : 1; // a low sun is meant to be warm
        set(values, TEMP, range(-beyond(cast[0], 0.4) * 70, -45, 45) * keep);
        set(values, TINT, range(beyond(cast[1], 0.15) * 120, -25, 25) * keep);

        double dull = colorful > 0.03 ? range((0.17 - colorful) / 0.1, 0, 1) : 0; // less than that is black and white
        set(values, VIBRANCE, dull * 45);
        set(values, SATURATION, dull * (scene[SKIN] > 0.5f ? 18 : 40));
    }

    /**
     * The colour of the light, as red over blue and green over both, in stops. Four ways to guess it (the mean, the mean
     * of mostly bright pixels, the brightest, the edges) are each fooled by some photos, so only what all agree on counts.
     */
    private static double[] cast(int[] pixels) {
        int[] usable = new int[256];
        int count = 0;
        for (int pixel : pixels) {
            if (!usable(pixel)) continue;
            usable[MaskMath.luma(pixel)]++;
            count++;
        }
        if (count < 500) return new double[2];
        int bright = percentile(usable, 0.92);
        double[][] guesses = new double[4][3];
        int side = PhotoNet.SIDE;
        for (int i = 0; i < pixels.length; i++) {
            boolean ok = usable(pixels[i]);
            boolean inside = i % side < side - 1 && i + side < pixels.length;
            for (int c = 0; c < 3; c++) {
                int shift = 16 - 8 * c;
                double light = LIGHT[pixels[i] >> shift & 0xFF];
                if (ok) {
                    guesses[0][c] += light / count;
                    guesses[1][c] += Math.pow(light, 6) / count;
                    if (MaskMath.luma(pixels[i]) >= bright) guesses[2][c] += light;
                }
                if (inside) {
                    guesses[3][c] += Math.abs(LIGHT[pixels[i + 1] >> shift & 0xFF] - light)
                            + Math.abs(LIGHT[pixels[i + side] >> shift & 0xFF] - light);
                }
            }
        }
        for (int c = 0; c < 3; c++) guesses[1][c] = Math.pow(guesses[1][c], 1 / 6.0);
        double[] result = new double[2];
        for (int kind = 0; kind < 2; kind++) {
            double smallest = Double.MAX_VALUE;
            boolean plus = false;
            boolean minus = false;
            for (double[] guess : guesses) {
                double red = guess[0] + 1e-5, green = guess[1] + 1e-5, blue = guess[2] + 1e-5;
                double stops = kind == 0 ? log2(red / blue) : log2(green / Math.sqrt(red * blue));
                plus |= stops > 0;
                minus |= stops < 0;
                if (Math.abs(stops) < Math.abs(smallest)) smallest = stops;
            }
            result[kind] = plus && minus ? 0 : smallest;
        }
        return result;
    }

    /** Neither white nor almost black: those have no colour of the light in them. */
    private static boolean usable(int pixel) {
        return (pixel >> 16 & 0xFF) < 250 && (pixel >> 8 & 0xFF) < 250 && (pixel & 0xFF) < 250 && MaskMath.luma(pixel) > 12;
    }

    // ---- The model's style ----

    /**
     * Adds the model's recipe (its recipe_schema.json). The first 17 numbers come out as 0..1 between a slider's ends,
     * not as the slider's value, whatever its description says; the last four are two hues as sine and cosine.
     */
    private static void addStyle(float[] recipe, float[] values) {
        values[EXPOSURE.ordinal()] += recipe[0] * 4 - 2;
        Adjust[] both = { TEMP, TINT, SHADOWS, HIGHLIGHTS, CONTRAST };
        for (int i = 0; i < both.length; i++) values[both[i].ordinal()] += (recipe[1 + i] * 2 - 1) * 100;
        // The curve's five points: how bright 0, 1/4, 1/2, 3/4 and 1 become. A slider at 100 moves its point by 1/4.
        for (int i = 0; i < 5; i++) values[CURVE_BLACKS.ordinal() + i] += (recipe[6 + i] - i / 4f) * 400;
        values[SHADOW_TONE.ordinal()] += recipe[11] * 0.3f * 100;
        values[HIGHLIGHT_TONE.ordinal()] += recipe[12] * 0.3f * 100;
        values[SATURATION.ordinal()] += (recipe[13] * 2 - 1) * 100;
        values[VIBRANCE.ordinal()] += (recipe[14] * 2 - 1) * 100;
        values[FADE.ordinal()] += recipe[15] * 100;
        values[VIGNETTE.ordinal()] -= recipe[16] * 100; // it only darkens
        values[SHADOW_HUE.ordinal()] = hue(recipe[17], recipe[18]);
        values[HIGHLIGHT_HUE.ordinal()] = hue(recipe[19], recipe[20]);
    }

    private static float hue(float sine, float cosine) {
        return (float) (Math.toDegrees(Math.atan2(sine, cosine)) + 360) % 360;
    }

    // ---- Numbers ----

    private static void set(float[] values, Adjust adjust, double value) {
        values[adjust.ordinal()] = (float) value;
    }

    private static int percentile(int[] histogram, double part) {
        long total = 0;
        for (int count : histogram) total += count;
        double left = total * part;
        for (int i = 0; i < 256; i++) {
            left -= histogram[i];
            if (left < 0) return i;
        }
        return 255;
    }

    /** How bright a value is after {@code stops} of exposure, as develop.frag does it. */
    private static double exposed(double value, double stops) {
        double light = toLight(value) * Math.pow(2, stops);
        return Math.min(1, light <= 0.0031308 ? light * 12.92 : 1.055 * Math.pow(light, 1 / 2.4) - 0.055);
    }

    private static double toLight(double value) {
        return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4);
    }

    private static double beyond(double value, double free) {
        return Math.signum(value) * Math.max(0, Math.abs(value) - free);
    }

    private static double log2(double value) {
        return Math.log(value) / Math.log(2);
    }

    private static double range(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
