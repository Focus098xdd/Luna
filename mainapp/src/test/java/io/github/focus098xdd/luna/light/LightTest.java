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

    @Test public void upscalerHasAllItsWeights() {
        assertEquals(Upscaler.weights() * 2L, new java.io.File("src/main/assets/light/upscale.weights").length());
    }

    @Test public void upscalesWhatFitsInMemory() {
        assertTrue(Upscaler.fits(4096, 3072, 2));
        assertFalse(Upscaler.fits(4096, 3072, 4));
        assertTrue(Upscaler.fits(1600, 1200, 4));
        assertFalse(Upscaler.fits(60_000, 60_000, 4)); // more than an int can count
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

    /** Each part with its sliders, such as "sky: EXPOSURE -0.6 | photo: TEMP 35"; "!" for everything but the part. */
    private static String wish(String text) {
        StringBuilder result = new StringBuilder();
        for (Prompt.Step step : Prompt.read(text).steps) {
            if (result.length() > 0) result.append(" | ");
            result.append(step.around ? "!" : "").append(step.part == null ? "photo" : step.part).append(':');
            for (Adjust adjust : Adjust.values()) {
                float value = value(step.change, adjust);
                if (value != 0) result.append(' ').append(adjust).append(' ').append(Math.round(value * 100) / 100.0);
            }
        }
        return result.toString();
    }

    /** Only which parts a wish is for. */
    private static String parts(String text) {
        return wish(text).replaceAll(":[^|]*(\\| |$)", ",").replaceAll(",$", "");
    }

    @Test public void wishesBecomeSliders() {
        assertEquals("sky: EXPOSURE -0.6", wish("make the sky darker"));
        assertEquals("sky: EXPOSURE -0.6", wish("The sky is too bright!"));
        assertEquals("sky: EXPOSURE -0.3", wish("darken the sky a bit"));
        assertEquals("photo: TEMP 56.0 TINT 6.4", wish("Make it much warmer please"));
        assertEquals("photo: CONTRAST -30.0", wish("less contrast"));
        assertEquals("sky: CONTRAST 30.0", wish("give the sky more contrast"));
        assertEquals("photo: CONTRAST 20.0", wish("contrast +20"));
        assertEquals("photo: EXPOSURE -1.0", wish("lower the exposure by 1"));
        assertEquals("photo: EXPOSURE -0.4", wish("decrease brightness by 20%"));
        assertEquals("photo: TEMP 35.0 TINT 4.0", wish("make the light warmer"));
        assertEquals("photo: VIBRANCE 40.0 SATURATION 15.0", wish("more color"));
        assertEquals("photo: CONTRAST 10.0 SATURATION -100.0", wish("black and white"));
        assertEquals("photo: SHADOWS -40.0", wish("darker shadows"));
        assertEquals("photo: SHADOWS 40.0", wish("lift the dark areas"));
        assertEquals("photo: HIGHLIGHTS -40.0", wish("recover the highlights"));
        assertEquals("photo: SHADOW_HUE 212.0 SHADOW_TONE 30.0", wish("make the shadows blue"));
        assertEquals("photo: VIGNETTE -35.0", wish("add a vignette"));
        assertEquals("a typo", wish("make the sky dramatic"), wish("make the sky more dramtic"));
        assertEquals("a typo in one half", wish("warmer and softer"), wish("warmer and softr"));
        for (String typo : new String[] { "brigter", "brighetr", "brightr" }) assertEquals(typo, wish("brighter sky"), wish("make the sky " + typo));
        assertEquals("two typos", wish("make it dramatic and softer"), wish("Make it look Dramtic and softr"));
        assertEquals(wish("make the sky more blue"), wish("Bluer sky"));
        assertEquals("photo: CONTRAST 18.0 CLARITY 15.0 DEHAZE 80.0", wish("remove the haze"));
        assertTrue(Prompt.read("make it look better").auto);
        assertTrue(Prompt.read("enhance this photo").auto);
        assertFalse(Prompt.read("enhance the contrast").auto);
        assertFalse(Prompt.read("make the sky better").auto);
    }

    @Test public void wishesNameParts() {
        assertEquals("sky", parts("make sky look more dramatic"));
        assertEquals("photo", parts("make the whole picture moody"));
        assertEquals("red car", parts("make the red car brighter"));
        assertEquals("car", parts("make the car red"));
        assertEquals("woman in the red dress", parts("brighten the woman in the red dress"));
        assertEquals("night sky", parts("make the night sky brighter"));
        assertEquals("sunset", parts("make the sunset more orange"));
        assertEquals("sky", parts("make the sky look like a sunset"));
        assertEquals("sky,trees", parts("make the sky more blue and the trees greener"));
        assertEquals("sky,sea", parts("make the sky and the sea darker"));
        assertEquals("sky", parts("make the sky blue, darker and more dramatic"));
        assertEquals("sky,photo", parts("make the sky pink and the whole photo warmer"));
        assertEquals("red car,!red car", parts("red car darker, everything else gray"));
        assertEquals("!person", parts("make the background darker"));
        assertEquals("!car", parts("everything except the car black and white"));
        assertEquals("person", parts("make me brighter"));
        assertEquals("dress", parts("make her dress red"));
        assertEquals("lights", parts("make the lights brighter"));
        assertEquals("reds", parts("make the reds more vivid"));
    }

    @Test public void unknownWishesChangeNothing() {
        for (String text : new String[] { "make the sky look more xxxx", "make it xxxx" }) {
            assertEquals(text, "", wish(text));
            assertEquals(text, "xxxx", Prompt.read(text).unknown);
        }
        assertEquals("sky xxxx", Prompt.read("make the sky xxxx").open);
        assertEquals("not blue", "", wish("blur the background"));
        assertEquals("not good", "", wish("make the food look scrumptious"));
        assertEquals("clouds", Prompt.read("add clouds to the sky").open);
        assertEquals("not burning", "building", Prompt.read("make it warmer and the building").open);
        assertEquals("not peach", "beach", Prompt.read("sky darker and beach").open);
        assertEquals("the rest is said too", "xxxx", Prompt.read("make it warmer and look xxxx").unknown);
        assertEquals("", wish("remove the car"));
        assertEquals("", wish("ทำให้ท้องฟ้าสวยขึ้น"));
        assertEquals("", wish("..., and & 12"));
    }

    @Test public void wishesAddUp() {
        float[] values = new float[Adjust.COUNT];
        for (int i = 0; i < 9; i++) Prompt.read("make the sky more pink").steps.get(0).addTo(values);
        assertEquals("it ends where the slider ends", 100, value(values, Adjust.COLOR_TONE), 0);
        Prompt.read("make the sky more blue").steps.get(0).addTo(values);
        assertEquals("another colour starts over", 42, value(values, Adjust.COLOR_TONE), 0);
        assertEquals(212, value(values, Adjust.COLOR_HUE), 0);
        Prompt.read("sky less pink").steps.get(0).addTo(values);
        assertEquals("there is no pink overlay to take away", 42, value(values, Adjust.COLOR_TONE), 0);
        Prompt.read("make the sky less blue").steps.get(0).addTo(values);
        assertEquals(0, value(values, Adjust.COLOR_TONE), 0);
        Prompt.read("make the sky vintage").steps.get(0).addTo(values);
        assertEquals("a mask has no grain", 0, value(values, Adjust.GRAIN), 0);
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

    /** A dark roof before a bright sky: the mask that stops 12 pixels short reaches it, and goes no further. */
    @Test public void skyReachesWhatStandsBeforeIt() {
        int side = MaskMath.FINE;
        int[] photo = new int[side * side];
        byte[] mask = new byte[side * side];
        for (int i = 0; i < photo.length; i++) {
            photo[i] = i / side < 500 ? 0xFF80A8E0 : 0xFF403830;
            if (i / side > 5 && i / side < 488) mask[i] = (byte) 255;
        }
        byte[] reached = MaskMath.reach(mask, photo);
        assertTrue((reached[497 * side + 300] & 0xFF) > 240);
        assertTrue((reached[503 * side + 300] & 0xFF) < 10);
        assertEquals(255, reached[100 * side + 300] & 0xFF);
        assertEquals("up to the photo's edge", 255, reached[300] & 0xFF);
        Arrays.fill(photo, 0xFF80A8E0);
        assertEquals("nothing to go by", 0, MaskMath.reach(mask, photo)[495 * side + 300] & 0xFF);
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
