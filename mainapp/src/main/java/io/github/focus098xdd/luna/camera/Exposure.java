package io.github.focus098xdd.luna.camera;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shutter and ISO as numbers, and the metering for when only one of them is automatic: Android's own automatic exposure
 * always sets both, so a fixed 180° shutter with automatic ISO has to be metered here, from the picture's brightness.
 */
final class Exposure {
    static final float[] ANGLES = { 1.1f, 2.8f, 5.6f, 11.2f, 22.5f, 45, 60, 72, 90, 108, 120, 144, 172.8f, 180, 216, 270, 360 };
    private static final int[] FRACTIONS = { 12000, 10000, 8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640,
            500, 400, 320, 250, 200, 160, 125, 100, 80, 60, 50, 48, 40, 30, 25, 24, 20, 15, 13, 10, 8, 6, 5, 4 };
    private static final double[] SECONDS = { 0.3, 0.4, 0.5, 0.6, 0.8, 1, 1.3, 1.6, 2, 2.5, 3.2, 4, 5, 6, 8, 10, 13, 15, 20, 25, 30 };
    private static final int[] ISOS = { 25, 32, 40, 50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600,
            2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600 };
    /** How bright a picture should be on average, 0..1 as it is shown. */
    private static final double TARGET = 0.42;
    private static final double GAMMA = 2.2;

    long nanos = 1_000_000_000L / 50;
    int iso = 100;

    static long nanos(float angle, int fps) {
        return Math.round(1e9 * angle / 360 / fps);
    }

    /** What the sensor can do, from short to long. */
    static List<Long> speeds(long min, long max) {
        List<Long> speeds = new ArrayList<>();
        for (int each : FRACTIONS) if (1_000_000_000L / each >= min && 1_000_000_000L / each <= max) speeds.add(1_000_000_000L / each);
        for (double each : SECONDS) if (each * 1e9 >= min && each * 1e9 <= max) speeds.add(Math.round(each * 1e9));
        return speeds;
    }

    static List<Integer> isos(int min, int max) {
        List<Integer> isos = new ArrayList<>();
        isos.add(min);
        for (int each : ISOS) if (each > min && each < max) isos.add(each);
        if (max > min) isos.add(max);
        return isos;
    }

    static String speed(long nanos) {
        double seconds = nanos / 1e9;
        if (seconds >= 0.29) return String.format(Locale.getDefault(), seconds >= 10 ? "%.0fs" : "%.1fs", seconds);
        return "1/" + Math.round(1 / Math.max(1e-6, seconds));
    }

    static String angle(double angle) {
        return String.format(Locale.getDefault(), Math.abs(angle - Math.rint(angle)) < 0.05 ? "%.0f°" : "%.1f°", angle);
    }

    /**
     * One step towards the right brightness. It goes only part of the way, because the next frames were taken before it.
     *
     * @param brightness the picture's average, 0..1
     * @param ev stops brighter than usual
     * @param fixedNanos the shutter to keep, or 0
     * @param fixedIso the ISO to keep, or 0
     * @param usual the shutter to prefer when neither is fixed
     * @return whether anything changed
     */
    boolean meter(double brightness, double ev, long fixedNanos, int fixedIso, long usual, long minNanos, long maxNanos, int minIso, int maxIso) {
        double stops = GAMMA * Math.log(TARGET / Math.max(0.02, brightness)) / Math.log(2) + ev;
        double light = (double) nanos * iso * (Math.abs(stops) < 0.12 ? 1 : Math.pow(2, 0.4 * Math.max(-3, Math.min(3, stops))));
        long wasNanos = nanos;
        int wasIso = iso;
        nanos = fixedNanos > 0 ? fixedNanos : fixedIso > 0 ? clamp(light / fixedIso, minNanos, maxNanos) : usual;
        iso = fixedIso > 0 ? fixedIso : (int) clamp(light / nanos, minIso, maxIso);
        if (fixedNanos <= 0 && fixedIso <= 0) nanos = clamp(light / iso, minNanos, usual); // too bright for the lowest ISO
        return nanos != wasNanos || iso != wasIso;
    }

    /** The same light in at most {@code longest}, so that the viewfinder keeps moving during a long exposure. */
    static Exposure within(long longest, long nanos, int iso, int maxIso) {
        Exposure short_ = new Exposure();
        short_.nanos = Math.min(nanos, longest);
        short_.iso = (int) clamp((double) iso * nanos / short_.nanos, iso, Math.max(iso, maxIso));
        return short_;
    }

    /** What the sensor is asked for: as far as it goes, and more only if {@code boost} percent can't make up for the rest. */
    static int sensorPart(int iso, int most, int boost) {
        return Math.max(Math.min(iso, most), iso * 100 / boost);
    }

    /** What is missing to {@code iso} when the sensor does {@code sensor}, in percent: 100 for nothing. */
    static int boost(int iso, int sensor) {
        return Math.round(100f * iso / sensor);
    }

    private static long clamp(double value, long min, long max) {
        return Math.round(Math.max(min, Math.min(max, value)));
    }
}
