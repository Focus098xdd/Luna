package io.github.focus098xdd.luna.camera;

import java.util.Locale;

/** Where things are: the picture on the screen, a touch on the sensor, and a frame in time. */
final class Framing {
    private Framing() { }

    /** How far the sensor's picture has to be turned clockwise to stand upright. */
    static int rotation(int sensor, int display, boolean front) {
        return ((front ? sensor + display : sensor - display) + 360) % 360;
    }

    /** The largest rectangle of this shape (width / height) in the middle: left, top, right, bottom. */
    static float[] fit(float width, float height, float ratio) {
        float w = Math.min(width, height * ratio);
        float h = w / ratio;
        return new float[] { (width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2 };
    }

    /**
     * Where a picture of this shape (width / height) goes when the controls take something of the edges: as large as it can
     * be, off them if there is room for that, else under those on the right or at the bottom. Left, top, right, bottom.
     */
    static float[] place(float width, float height, float ratio, float left, float top, float right, float bottom) {
        float w = Math.min(width, height * ratio);
        float h = w / ratio;
        float x = along(width, w, left, right);
        float y = along(height, h, top, bottom);
        return new float[] { x, y, x + w, y + h };
    }

    private static float along(float all, float size, float before, float after) {
        float room = all - before - after - size;
        return room >= 0 ? before + room / 2 : Math.min(before, all - size);
    }

    /** How far a device is from level, in degrees clockwise, by where it feels down to be and how its screen is turned (degrees); NaN when it lies too flat to say. */
    static float roll(float x, float y, int display) {
        if (Math.hypot(x, y) < 3) return Float.NaN; // of 9.8
        double roll = Math.toDegrees(Math.atan2(x, y)) - display;
        return (float) (roll - 360 * Math.floor((roll + 180) / 360));
    }

    /**
     * A point of the upright picture (0..1 from the top left) on the sensor, in its pixels. The picture is cut from the
     * sensor's middle; a front camera's is shown as in a mirror.
     */
    static float[] onSensor(float x, float y, int rotation, boolean mirrored, int sensorWidth, int sensorHeight, float ratio) {
        if (mirrored) x = 1 - x;
        float across = rotation == 90 ? y : rotation == 180 ? 1 - x : rotation == 270 ? 1 - y : x;
        float down = rotation == 90 ? 1 - x : rotation == 180 ? 1 - y : rotation == 270 ? x : y;
        float[] part = fit(sensorWidth, sensorHeight, ratio);
        return new float[] { part[0] + across * (part[2] - part[0]), part[1] + down * (part[3] - part[1]) };
    }

    static String timecode(long nanos, int fps) {
        long frames = Math.round(nanos / 1e9 * fps);
        long seconds = frames / fps;
        return String.format(Locale.ROOT, "%02d:%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60, frames % fps);
    }

    /** Bits per second. {@code quality} is 0 (low) to 3 (the most). */
    static int bitrate(int width, int height, int fps, boolean hevc, int quality) {
        double perPixel = new double[] { 0.07, 0.12, 0.2, 0.33 }[quality] * (hevc ? 0.7 : 1);
        return (int) Math.min(200_000_000, perPixel * width * height * fps);
    }

    /** Puts the EXIF block of {@code original} (time, exposure, which way is up) into {@code picture}; both are JPEG files. */
    static byte[] withExif(byte[] original, byte[] picture) {
        for (int at = 2; at + 4 < original.length && (original[at] & 0xFF) == 0xFF && (original[at + 1] & 0xFF) != 0xDA; ) {
            int length = 2 + ((original[at + 2] & 0xFF) << 8 | original[at + 3] & 0xFF);
            if ((original[at + 1] & 0xFF) == 0xE1 && at + length <= original.length) {
                byte[] result = new byte[picture.length + length];
                System.arraycopy(picture, 0, result, 0, 2);
                System.arraycopy(original, at, result, 2, length);
                System.arraycopy(picture, 2, result, 2 + length, picture.length - 2);
                return result;
            }
            at += length;
        }
        return picture;
    }
}
