package io.github.focus098xdd.luna.camera;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.Deque;

/** LunaCamera's logic without a camera: exposure, white balance, LUTs and where things are. */
public class CameraTest {
    private static final long MS = 1_000_000;

    @Test public void shutterAnglesAndSpeeds() {
        assertEquals("1/48", Exposure.speed(Exposure.nanos(180, 24)));
        assertEquals("1/50", Exposure.speed(Exposure.nanos(172.8f, 24)));
        assertEquals("1/60", Exposure.speed(Exposure.nanos(180, 30)));
        assertEquals("2.0s", Exposure.speed(2000 * MS));
        assertEquals("180°", Exposure.angle(180));
        assertEquals("172.8°", Exposure.angle(172.8));
        assertEquals("[100, 125, 160, 200, 210]", Exposure.isos(100, 210).toString());
        for (long each : Exposure.speeds(100_000, 500 * MS)) assertTrue(each >= 100_000 && each <= 500 * MS);
    }

    /** A camera whose pictures come three steps after their settings; returns the brightness it ends at. */
    private static double settle(Exposure exposure, double scene, long fixedNanos, int fixedIso) {
        Deque<Double> light = new ArrayDeque<>();
        for (int i = 0; i < 3; i++) light.add((double) exposure.nanos * exposure.iso);
        double seen = 0;
        double least = 1;
        double most = 0;
        for (int i = 0; i < 80; i++) {
            seen = Math.min(1, Math.pow(light.remove() * scene, 1 / 2.2));
            exposure.meter(seen, 0, fixedNanos, fixedIso, 20 * MS, 50_000, 40 * MS, 100, 3200);
            light.add((double) exposure.nanos * exposure.iso);
            if (i < 60) continue;
            least = Math.min(least, seen);
            most = Math.max(most, seen);
        }
        assertTrue("steady: " + least + " to " + most, most - least < 0.02);
        return seen;
    }

    @Test public void metersWhatIsAutomatic() {
        double scene = 0.15 / (20 * MS * 800.0); // right at 1/50 and about ISO 800
        Exposure exposure = new Exposure();
        assertEquals(0.42, settle(exposure, scene, 20 * MS, 0), 0.03);
        assertEquals(20 * MS, exposure.nanos);
        assertEquals(800, exposure.iso, 120);

        exposure = new Exposure();
        assertEquals(0.42, settle(exposure, scene, 0, 1600), 0.03);
        assertEquals(1600, exposure.iso);
        assertEquals(10 * MS, exposure.nanos, 1.5 * MS);

        exposure = new Exposure();
        settle(exposure, scene * 1000, 0, 0);
        assertEquals("bright: lowest ISO, short shutter", 100, exposure.iso);
        assertTrue(exposure.nanos < MS);

        exposure = new Exposure();
        settle(exposure, scene / 1000, 20 * MS, 0);
        assertEquals("dark: as far as it goes", 3200, exposure.iso);
        settle(exposure, scene, 20 * MS, 0);
        assertEquals("and back", 800, exposure.iso, 120);
    }

    @Test public void viewfinderNeverWaits() {
        Exposure shown = Exposure.within(50 * MS, 200 * MS, 100, 3200);
        assertEquals(50 * MS, shown.nanos);
        assertEquals(400, shown.iso);
        assertEquals(3200, Exposure.within(50 * MS, 30_000 * MS, 100, 3200).iso);
        assertEquals(100, Exposure.within(50 * MS, 10 * MS, 100, 3200).iso);
    }

    /** What a sensor can't do itself is made up for, so that every ISO is as bright through every lens. */
    @Test public void isoGoesOnWhereTheSensorStops() {
        for (int iso : Exposure.isos(100, 6400)) for (int most : new int[] { 800, 1600, 6400 }) {
            int sensor = Exposure.sensorPart(iso, most, 3199);
            assertTrue(sensor <= most);
            assertEquals(iso, sensor * Exposure.boost(iso, sensor) / 100f, iso * 0.005f);
        }
        assertEquals(100, Exposure.boost(1600, 1600));
        assertEquals(400, Exposure.boost(6400, 1600));
        assertEquals(6400, Exposure.sensorPart(6400, 800, 100)); // it can't brighten: leave it all to the sensor
    }

    // Made up, but shaped like a phone sensor's: under standard A and under D65.
    private static final WhiteBalance BALANCE = new WhiteBalance(
            new double[] { 1.0, -0.39, -0.10, -0.42, 1.28, 0.15, -0.06, 0.22, 0.52 }, 2856,
            new double[] { 0.86, -0.30, -0.10, -0.40, 1.27, 0.14, -0.05, 0.20, 0.55 }, 6504);

    @Test public void whiteBalanceGoesBothWays() {
        for (int kelvin : new int[] { 2500, 3200, 4300, 5600, 6500, 10000 }) {
            for (int tint : new int[] { -50, 0, 30 }) {
                float[] gains = BALANCE.gains(kelvin, tint);
                assertEquals(1, Math.min(gains[0], Math.min(gains[1], gains[2])), 0.001);
                int[] read = BALANCE.read(gains[0], gains[1], gains[2]);
                assertEquals(kelvin, read[0], kelvin * 0.02);
                assertEquals(tint, read[1], 2);
            }
        }
        float[] lamp = BALANCE.gains(3200, 0);
        float[] shade = BALANCE.gains(7500, 0);
        assertTrue("a higher temperature makes it warmer", shade[0] / shade[2] > lamp[0] / lamp[2]);
        float[] magenta = BALANCE.gains(5600, 40);
        float[] plain = BALANCE.gains(5600, 0);
        assertTrue("a higher tint makes it more magenta", magenta[0] / magenta[1] > plain[0] / plain[1]);
    }

    private static Lut cube(String text) throws IOException {
        return Lut.read(new BufferedReader(new StringReader(text)));
    }

    @Test public void readsCubeFiles() throws IOException {
        StringBuilder same = new StringBuilder("# made by hand\nTITLE \"Same\"\n\nLUT_3D_SIZE 2\nDOMAIN_MIN 0 0 0\nDOMAIN_MAX 1.0 1.0 1.0\n");
        for (int i = 0; i < 8; i++) same.append(i & 1).append(' ').append(i >> 1 & 1).append(' ').append(i >> 2).append(".0\r\n");
        int[] pixels = { 0xFF000000, 0xFFFFFFFF, 0xFF123456, 0x80C0FFEE };
        int[] expected = pixels.clone();
        cube(same.toString()).apply(pixels, 4);
        assertArrayEquals(expected, pixels);

        assertThrows(IOException.class, () -> cube(same + "0 0 0\n"));
        assertThrows(IOException.class, () -> cube("LUT_3D_SIZE 2\n0 0 0\n"));
        assertThrows(IOException.class, () -> cube("LUT_1D_SIZE 2\n0 0 0\n1 1 1\n"));
        assertThrows(IOException.class, () -> cube("LUT_3D_SIZE 100000\n"));
        assertThrows(IOException.class, () -> cube("LUT_3D_SIZE 2\n0 zero 0\n"));
        assertThrows(IOException.class, () -> cube("0 0 0\n"));
        assertThrows(IOException.class, () -> cube(""));
    }

    @Test public void builtInLooks() {
        for (int i = 0; i < Lut.BUILT_IN; i++) {
            int[] grays = { 0xFF000000, 0xFF808080, 0xFFFFFFFF };
            Lut.builtIn(i).apply(grays, 3);
            assertTrue("LUT " + i + " keeps the order", (grays[0] >> 8 & 0xFF) < (grays[1] >> 8 & 0xFF) && (grays[1] >> 8 & 0xFF) < (grays[2] >> 8 & 0xFF));
        }
        int[] red = { 0xFFE02010 };
        Lut.builtIn(2).apply(red, 1);
        assertEquals("black and white", red[0] >> 16 & 0xFF, red[0] & 0xFF);
    }

    @Test public void touchesReachTheSensor() {
        // Held upright, a phone's back sensor lies on its side: its left edge is the picture's top.
        assertEquals(90, Framing.rotation(90, 0, false));
        assertEquals(0, Framing.rotation(90, 90, false));
        assertEquals(180, Framing.rotation(90, 270, false));
        assertEquals(270, Framing.rotation(270, 0, true));
        assertEquals(0, Framing.rotation(270, 90, true));
        assertArrayEquals("top left", new float[] { 0, 3000 }, Framing.onSensor(0, 0, 90, false, 4000, 3000, 4 / 3f), 1);
        assertArrayEquals("no turn", new float[] { 1000, 750 }, Framing.onSensor(.25f, .25f, 0, false, 4000, 3000, 4 / 3f), 1);
        assertArrayEquals("16:9 leaves out the edges", new float[] { 0, 375 }, Framing.onSensor(0, 0, 0, false, 4000, 3000, 16 / 9f), 1);
        assertArrayEquals("mirrored", new float[] { 3000, 750 }, Framing.onSensor(.25f, .25f, 0, true, 4000, 3000, 4 / 3f), 1);
        for (int rotation = 0; rotation < 360; rotation += 90) {
            assertArrayEquals("the middle stays", new float[] { 2000, 1500 }, Framing.onSensor(.5f, .5f, rotation, true, 4000, 3000, 1.5f), 1);
        }
        assertArrayEquals(new float[] { 0, 25, 100, 75 }, Framing.fit(100, 100, 2), 0.01f);
        assertArrayEquals(new float[] { 25, 0, 75, 100 }, Framing.fit(100, 100, 0.5f), 0.01f);
    }

    @Test public void pictureKeepsOffTheControls() {
        // A phone on its side, 900 × 400, with 90 taken on the left and 170 on the right.
        assertArrayEquals("in the middle of what is free", new float[] { 143.3f, 0, 676.7f, 400 }, Framing.place(900, 400, 4 / 3f, 90, 0, 170, 0), 0.1f);
        assertArrayEquals("under the buttons rather than the settings", new float[] { 90, 0, 801.1f, 400 }, Framing.place(900, 400, 16 / 9f, 90, 0, 170, 0), 0.1f);
        assertArrayEquals("upright", new float[] { 0, 90, 400, 801.1f }, Framing.place(400, 900, 9 / 16f, 0, 90, 0, 170), 0.1f);
        assertArrayEquals("never off the screen", new float[] { 11.1f, 0, 722.2f, 400 }, Framing.place(722.2f, 400, 16 / 9f, 90, 0, 170, 0), 0.1f);
        assertArrayEquals("a tablet's whole width", new float[] { 0, 25.1f, 1333, 774.9f }, Framing.place(1333, 800, 16 / 9f, 90, 0, 170, 0), 0.1f);
    }

    @Test public void knowsWhatIsLevel() {
        assertEquals(0, Framing.roll(0, 9.8f, 0), 0.01f);
        assertEquals("on its side, and the screen with it", 0, Framing.roll(9.8f, 0, 90), 0.01f);
        assertEquals("on its other side", 0, Framing.roll(-9.8f, 0, 270), 0.01f);
        assertEquals("upside down", 0, Framing.roll(0, -9.8f, 180), 0.01f);
        assertEquals("tilted to the left", 10, Framing.roll((float) Math.sin(Math.toRadians(10)) * 9.8f, (float) Math.cos(Math.toRadians(10)) * 9.8f, 0), 0.01f);
        assertTrue("on a table", Float.isNaN(Framing.roll(0.3f, 0.2f, 0)));
    }

    @Test public void clips() {
        assertEquals("00:00:00:00", Framing.timecode(0, 24));
        assertEquals("00:00:01:12", Framing.timecode(1500 * MS, 24));
        assertEquals("01:01:01:00", Framing.timecode(3661_000 * MS, 60));
        assertTrue(Framing.bitrate(3840, 2160, 30, false, 2) > 45_000_000);
        assertTrue(Framing.bitrate(3840, 2160, 30, true, 2) < Framing.bitrate(3840, 2160, 30, false, 2));
        assertEquals(200_000_000, Framing.bitrate(7680, 4320, 60, false, 3));
    }

    @Test public void exifMovesOver() {
        byte[] original = { -1, -40, -1, -32, 0, 3, 7, -1, -31, 0, 4, 1, 2, -1, -38, 9, 9 };
        byte[] picture = { -1, -40, -1, -37, 5 };
        assertArrayEquals(new byte[] { -1, -40, -1, -31, 0, 4, 1, 2, -1, -37, 5 }, Framing.withExif(original, picture));
        assertArrayEquals("none to move", picture, Framing.withExif(picture, picture));
    }
}
