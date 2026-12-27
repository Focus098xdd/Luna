package io.github.focus098xdd.luna.light;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;

/** LunaLight's logic without Android: geometry, the saved edit, Auto, masks and SAM 3's words. */
public class LightTest {
    private static final float RATIO = 1.5f;

    private static float[] photo(Geometry g, float x, float y) {
        return Geometry.apply(g.toPhoto(RATIO, false), x, y);
    }

    @Test public void untouchedShowsThePhotoAsItIs() {
        assertArrayEquals(new float[] { 0.2f, 0.7f }, photo(new Geometry(), 0.2f, 0.7f), 1e-5f);
        assertEquals(RATIO, new Geometry().ratio(RATIO), 1e-5f);
    }

    /** What is seen turns and mirrors as it is, whatever was done before. */
    @Test public void turnAndMirrorChangeWhatIsSeen() {
        Geometry g = new Geometry();
        g.angle = 10;
        g.crop = new float[] { 0.1f, 0.2f, 0.6f, 0.9f };
        for (int i = 0; i < 6; i++) {
            float ratio = g.ratio(RATIO);
            float[] before = photo(g, 0.3f, 0.8f);
            g.turn();
            assertArrayEquals(before, photo(g, 0.2f, 0.3f), 1e-4f); // (x, y) is now at (1 - y, x)
            assertEquals(1 / ratio, g.ratio(RATIO), 1e-4f);
            before = photo(g, 0.3f, 0.8f);
            if (i % 2 == 0) {
                g.mirror();
                assertArrayEquals(before, photo(g, 0.7f, 0.8f), 1e-4f);
            }
        }
    }

    @Test public void straighteningNeverShowsAnEmptyCorner() {
        for (int turns = 0; turns < 4; turns++) for (float angle = -45; angle <= 45; angle += 7.5f) {
            Geometry g = new Geometry();
            g.turns = turns;
            g.angle = angle;
            for (int corner = 0; corner < 4; corner++) {
                float[] at = photo(g, corner & 1, corner >> 1);
                for (float value : at) assertTrue(angle + ": " + value, value > -1e-4f && value < 1 + 1e-4f);
            }
        }
    }

    @Test public void invertGoesBack() {
        Geometry g = new Geometry();
        g.angle = 20;
        g.turns = 1;
        float[] to = g.toPhoto(RATIO, false);
        float[] at = Geometry.apply(to, 0.25f, 0.6f);
        assertArrayEquals(new float[] { 0.25f, 0.6f }, Geometry.apply(Geometry.invert(to), at[0], at[1]), 1e-4f);
    }

    @Test public void cropStaysInTheFrameAndKeepsItsShape() {
        float[] from = { 0.2f, 0.2f, 0.8f, 0.8f };
        assertArrayEquals(new float[] { 0.4f, 0, 1, 0.6f }, Geometry.drag(from, 0, 5, -5, 0), 1e-5f);
        assertArrayEquals(new float[] { 0.2f, 0.2f, 0.2f + Geometry.MIN_CROP, 0.8f }, Geometry.drag(from, 4, -5, 0, 0), 1e-5f);
        for (int sides : new int[] { 1, 2, 4, 8, 3, 6, 9, 12 }) for (float by : new float[] { -3, -0.1f, 0.1f, 3 }) {
            float[] crop = Geometry.drag(from, sides, by, by, 2);
            assertEquals(2, (crop[2] - crop[0]) / (crop[3] - crop[1]), 1e-3f);
            for (float value : crop) assertTrue(Arrays.toString(crop), value > -1e-5f && value < 1 + 1e-5f);
        }
        Geometry g = new Geometry();
        g.fitCrop(1 / RATIO); // a square of a 3:2 photo
        assertEquals(1, g.ratio(RATIO), 1e-4f);
    }

    @Test public void editSurvivesSaving() throws Exception {
        Edit edit = new Edit();
        edit.values[Adjust.EXPOSURE.ordinal()] = 0.35f;
        edit.geometry.turn();
        edit.geometry.angle = -3.25f;
        Edit.Mask mask = new Edit.Mask();
        mask.name = "Red \"car\"";
        mask.file = "mask_1.png";
        mask.inverted = true;
        mask.values[Adjust.SHARPEN.ordinal()] = 40;
        edit.masks.add(mask);
        Edit read = Edit.fromJson(edit.toJson());
        assertEquals(edit.toJson(), read.toJson());
        assertEquals("Red \"car\"", read.masks.get(0).name);
        assertEquals(0.35f, read.values[0], 1e-6f);
    }

    /** A photo of grey stripes between two values, with a colour over it. */
    private static int[] stripes(int from, int to, float red, float blue) {
        int[] pixels = new int[PhotoNet.SIDE * PhotoNet.SIDE];
        for (int i = 0; i < pixels.length; i++) {
            int value = Math.min(255, from + (to - from) * (i % PhotoNet.SIDE) / (PhotoNet.SIDE - 1));
            pixels[i] = 0xFF000000 | Math.min(255, Math.round(value * red)) << 16 | value << 8 | Math.min(255, Math.round(value * blue));
        }
        return pixels;
    }

    private static float[] enhance(int[] pixels, PhotoNet.Answer answer) {
        float[] values = new float[Adjust.COUNT];
        values[Adjust.CLARITY.ordinal()] = 30;
        values[Adjust.TEMP.ordinal()] = 99;
        AutoEnhance.apply(pixels, answer, values);
        assertEquals("Auto leaves Clarity alone", 30, values[Adjust.CLARITY.ordinal()], 0);
        for (Adjust adjust : Adjust.values()) {
            float value = values[adjust.ordinal()];
            assertTrue(adjust.name(), value >= adjust.min && value <= adjust.max);
        }
        return values;
    }

    private static float value(float[] values, Adjust adjust) {
        return values[adjust.ordinal()];
    }

    @Test public void autoCorrectsThePhoto() {
        float[] good = enhance(stripes(10, 238, 1, 1), null);
        assertEquals(0, value(good, Adjust.EXPOSURE), 0.1f);
        assertEquals(0, value(good, Adjust.TEMP), 0);
        assertEquals("black and white stays so", 0, value(good, Adjust.SATURATION), 0);
        float[] dark = enhance(stripes(4, 110, 1, 1), null);
        assertTrue(value(dark, Adjust.EXPOSURE) > 1 && value(dark, Adjust.EXPOSURE) <= 2.5f);
        float[] bright = enhance(stripes(90, 330, 1, 1), null); // over a quarter is white
        assertTrue(value(bright, Adjust.EXPOSURE) < 0 && value(bright, Adjust.CURVE_MIDTONES) < -20);
        assertTrue("white stays white", value(bright, Adjust.WHITES) > 20);
        assertTrue(value(enhance(stripes(10, 200, 1.2f, 0.7f), null), Adjust.TEMP) < -10);
        assertTrue(value(enhance(stripes(10, 200, 0.75f, 1.2f), null), Adjust.TEMP) > 10);
    }

    /** The model's numbers are 0..1 between a slider's ends: a half is no change. */
    @Test public void autoReadsTheModelsRecipe() {
        float[] recipe = new float[21];
        Arrays.fill(recipe, 0, 6, 0.5f);
        for (int i = 0; i < 5; i++) recipe[6 + i] = i / 4f;
        recipe[13] = recipe[14] = 0.5f;
        recipe[18] = recipe[20] = 1; // hue 0
        int[] photo = stripes(10, 238, 1, 1);
        assertArrayEquals(enhance(photo, null), enhance(photo, new PhotoNet.Answer(recipe, new float[10])), 0);
        recipe[0] = 0.75f; // +1 stop
        recipe[6] = 0.125f; // black becomes 1/8: half of what the slider can do
        recipe[11] = 1; // at most 0.3
        recipe[13] = 0.4f;
        recipe[15] = 0.2f;
        recipe[16] = 0.25f;
        recipe[17] = -1; // sine -1, cosine 0
        recipe[18] = 0;
        float[] styled = enhance(photo, new PhotoNet.Answer(recipe, new float[10]));
        assertEquals(1, value(styled, Adjust.EXPOSURE) - value(enhance(photo, null), Adjust.EXPOSURE), 0.051f);
        assertEquals(50, value(styled, Adjust.CURVE_BLACKS), 0);
        assertEquals(30, value(styled, Adjust.SHADOW_TONE), 0);
        assertEquals(270, value(styled, Adjust.SHADOW_HUE), 0);
        assertEquals(-20, value(styled, Adjust.SATURATION), 0);
        assertEquals(20, value(styled, Adjust.FADE), 0);
        assertEquals(-25, value(styled, Adjust.VIGNETTE), 0);
    }

    /** Edits from before the curve have fewer values. */
    @Test public void olderEditsStillOpen() throws Exception {
        Edit old = Edit.fromJson("{\"values\":[0.5,1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16],\"turns\":0,\"flip\":false,"
                + "\"angle\":0,\"crop\":[0,0,1,1],\"masks\":[]}");
        assertEquals(16, value(old.values, Adjust.NOISE), 0);
        assertEquals(0, value(old.values, Adjust.CURVE_BLACKS), 0);
        assertEquals(Adjust.COUNT, old.values.length);
    }

    /** The coarse mask is a few pixels off; the finished one ends where the photo's edge is. */
    @Test public void maskFollowsThePhotosEdge() {
        int side = MaskMath.FINE;
        int edge = 500;
        int[] photo = new int[side * side];
        for (int i = 0; i < photo.length; i++) photo[i] = i % side < edge ? 0xFF202020 : 0xFFD0D0D0;
        float[] coarse = new float[MaskMath.COARSE * MaskMath.COARSE];
        for (int i = 0; i < coarse.length; i++) coarse[i] = i % MaskMath.COARSE < 144 ? 8 : -8; // ends at 504
        byte[] mask = MaskMath.refine(coarse, photo);
        int row = 400 * side;
        assertTrue((mask[row + edge - 3] & 0xFF) > 200);
        assertTrue((mask[row + edge + 2] & 0xFF) < 100);
        assertEquals(255, mask[row + 100] & 0xFF);
        assertEquals(0, mask[row + 900] & 0xFF);
    }

    @Test public void foundMasksAreJoined() {
        float[] mask = new float[MaskMath.COARSE * MaskMath.COARSE];
        Arrays.fill(mask, -3);
        byte[] bits = new byte[2 * mask.length / 8];
        bits[mask.length / 8] = (byte) 0x81; // the second mask's first and eighth pixel
        MaskMath.join(bits, mask.length / 8, mask);
        assertArrayEquals(new float[] { 3, -3, -3, -3, -3, -3, -3, 3, -3 }, Arrays.copyOf(mask, 9), 0);
    }

    /** The expected ids are from the model's own tokenizer.json. */
    @Test public void onlyATokenGetsIntoTheHeader() {
        assertTrue(SamModel.isToken("hf_abcDEF0123456789"));
        assertFalse(SamModel.isToken("hf_abcDEF\n0123456789"));
        assertFalse(SamModel.isToken("https://huggingface.co"));
        assertFalse(SamModel.isToken("hf_abcdéfghij"));
    }

    @Test public void wordsBecomeClipsNumbers() throws Exception {
        try (InputStream merges = new GZIPInputStream(new FileInputStream("src/main/assets/light/clip_merges.gzip"))) {
            ClipTokenizer tokenizer = new ClipTokenizer(merges);
            long[] ids = tokenizer.encode("  Wheel ");
            assertArrayEquals(new long[] { 49406, 6744, 49407, 49407 }, Arrays.copyOf(ids, 4));
            assertEquals(ClipTokenizer.LENGTH, ids.length);
            assertArrayEquals(new long[] { 1, 1, 1, 0 }, Arrays.copyOf(ClipTokenizer.mask(ids), 4));
            long[] sentence = tokenizer.encode("a man's 12 skateboarders, ร้าน");
            assertArrayEquals(EXPECTED, Arrays.copyOf(sentence, EXPECTED.length));
            assertEquals(49407, tokenizer.encode("many words ".repeat(40))[ClipTokenizer.LENGTH - 1]);
        }
    }

    private static final long[] EXPECTED = { 49406, 320, 786, 568, 272, 273, 13740, 7837, 1923, 267, 27331, 13123, 12330, 503, 49407 };
}
