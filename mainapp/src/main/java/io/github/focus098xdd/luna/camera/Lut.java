package io.github.focus098xdd.luna.camera;

import java.io.BufferedReader;
import java.io.IOException;

/** A 3D look-up table: the colour that every colour turns into. Red changes fastest, as in .cube files. */
final class Lut {
    private static final int SIDE = 33;
    private static final int MAX_SIDE = 65;

    final int side;
    /** Three bytes for each colour. */
    final byte[] colors;

    private Lut(int side, byte[] colors) {
        this.side = side;
        this.colors = colors;
    }

    private interface Look {
        /** Changes red, green and blue, all 0..1; what is outside is cut off. */
        void change(float[] rgb);
    }

    /** The looks that come with the app, in the order of R.array.camera_luts. */
    static final int BUILT_IN = 5;

    static Lut builtIn(int index) {
        switch (index) {
            case 0: return of(rgb -> { // teal shadows, orange light
                float luma = curve(luma(rgb), 0.35f);
                saturate(rgb, 0.9f);
                float warm = (luma - 0.45f) * 0.22f;
                rgb[0] = curve(rgb[0], 0.35f) + warm;
                rgb[1] = curve(rgb[1], 0.35f) + warm * 0.15f;
                rgb[2] = curve(rgb[2], 0.35f) - warm * 1.1f;
            });
            case 1: return of(rgb -> { // faded, warm film
                saturate(rgb, 0.75f);
                rgb[0] = 0.07f + rgb[0] * 0.91f;
                rgb[1] = 0.055f + rgb[1] * 0.88f;
                rgb[2] = 0.075f + rgb[2] * 0.77f;
            });
            case 2: return of(rgb -> { // black and white
                float gray = curve(rgb[0] * 0.35f + rgb[1] * 0.55f + rgb[2] * 0.1f, 0.4f);
                rgb[0] = rgb[1] = rgb[2] = gray;
            });
            case 3: return of(rgb -> { // vivid
                saturate(rgb, 1.35f);
                for (int i = 0; i < 3; i++) rgb[i] = curve(rgb[i], 0.3f);
            });
            default: return of(rgb -> { // day for night
                saturate(rgb, 0.45f);
                rgb[0] = rgb[0] * rgb[0] * 0.42f;
                rgb[1] = rgb[1] * rgb[1] * 0.55f + 0.005f;
                rgb[2] = rgb[2] * rgb[2] * 0.78f + 0.025f;
            });
        }
    }

    private static float luma(float[] rgb) {
        return rgb[0] * 0.2126f + rgb[1] * 0.7152f + rgb[2] * 0.0722f;
    }

    private static void saturate(float[] rgb, float by) {
        float luma = luma(rgb);
        for (int i = 0; i < 3; i++) rgb[i] = luma + (rgb[i] - luma) * by;
    }

    /** More contrast in the middle; black and white stay. */
    private static float curve(float x, float by) {
        x = Math.max(0, Math.min(1, x));
        return x + (x * x * (3 - 2 * x) - x) * by;
    }

    private static Lut of(Look look) {
        byte[] colors = new byte[SIDE * SIDE * SIDE * 3];
        float[] rgb = new float[3];
        for (int i = 0; i < colors.length / 3; i++) {
            rgb[0] = i % SIDE / (SIDE - 1f);
            rgb[1] = i / SIDE % SIDE / (SIDE - 1f);
            rgb[2] = i / SIDE / SIDE / (SIDE - 1f);
            look.change(rgb);
            for (int j = 0; j < 3; j++) colors[i * 3 + j] = toByte(rgb[j]);
        }
        return new Lut(SIDE, colors);
    }

    private static byte toByte(float value) {
        return (byte) Math.round(255 * Math.max(0, Math.min(1, value)));
    }

    /** Reads a .cube file. Fails on anything that isn't a whole 3D table for colours from 0 to 1. */
    static Lut read(BufferedReader file) throws IOException {
        byte[] colors = null;
        int side = 0;
        int next = 0;
        try {
            for (String line; (line = file.readLine()) != null; ) {
                String[] words = line.trim().split("\\s+");
                if (words[0].isEmpty() || words[0].startsWith("#") || words[0].equals("TITLE")) continue;
                if (words[0].equals("LUT_3D_SIZE")) {
                    side = Integer.parseInt(words[1]);
                    if (side < 2 || side > MAX_SIDE) throw new IOException("Size " + side);
                    colors = new byte[side * side * side * 3];
                } else if (words[0].startsWith("DOMAIN_")) {
                    float wanted = words[0].equals("DOMAIN_MIN") ? 0 : 1;
                    for (int i = 1; i <= 3; i++) if (Float.parseFloat(words[i]) != wanted) throw new IOException(line);
                } else if (Character.isLetter(words[0].charAt(0))) {
                    throw new IOException(line); // such as LUT_1D_SIZE
                } else {
                    if (colors == null || next == colors.length) throw new IOException("Too many colours");
                    for (int i = 0; i < 3; i++) colors[next++] = toByte(Float.parseFloat(words[i]));
                }
            }
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            throw new IOException(e);
        }
        if (colors == null || next != colors.length) throw new IOException("Colours are missing");
        return new Lut(side, colors);
    }

    /** Changes ARGB pixels, mixing the eight nearest entries as the GPU does. */
    void apply(int[] pixels, int count) {
        int[] step = { 3, 3 * side, 3 * side * side };
        float[] part = new float[3];
        for (int i = 0; i < count; i++) {
            int pixel = pixels[i];
            int at = 0;
            for (int c = 0; c < 3; c++) {
                float place = (pixel >> (16 - 8 * c) & 0xFF) / 255f * (side - 1);
                int low = Math.min(side - 2, (int) place);
                part[c] = place - low;
                at += low * step[c];
            }
            int result = pixel & 0xFF000000;
            for (int c = 0; c < 3; c++) {
                float sum = 0;
                for (int corner = 0; corner < 8; corner++) {
                    float weight = 1;
                    int from = at + c;
                    for (int d = 0; d < 3; d++) {
                        boolean high = (corner >> d & 1) == 1;
                        weight *= high ? part[d] : 1 - part[d];
                        if (high) from += step[d];
                    }
                    sum += weight * (colors[from] & 0xFF);
                }
                result |= Math.round(sum) << (16 - 8 * c);
            }
            pixels[i] = result;
        }
    }
}
