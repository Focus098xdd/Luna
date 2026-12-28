package io.github.focus098xdd.luna.camera;

/**
 * Color temperature and tint as the red, green and blue gains the camera takes, and back. The camera's own matrices say
 * how its sensor sees a light (the method of Adobe's DNG specification).
 */
final class WhiteBalance {
    static final int MIN = 2500;
    static final int MAX = 10000;
    static final int MAX_TINT = 50;

    private final double[] first;
    private final double[] second;
    private final double firstKelvin;
    private final double secondKelvin;

    /** @param first,second from CIE XYZ to the sensor's colours, in rows, under lights of these temperatures */
    WhiteBalance(double[] first, double firstKelvin, double[] second, double secondKelvin) {
        this.first = first;
        this.second = second;
        this.firstKelvin = firstKelvin;
        this.secondKelvin = secondKelvin;
    }

    /** The temperature of CameraMetadata's SENSOR_REFERENCE_ILLUMINANT1_* lights. */
    static double illuminant(int code) {
        switch (code) {
            case 3: case 17: case 24: return 2856; // tungsten, standard A, ISO studio tungsten
            case 2: case 14: return 4150; // fluorescent, cool white
            case 23: return 5003; // D50
            case 1: case 4: case 9: case 18: case 20: return 5500; // daylight, flash, fine weather, B, D55
            case 10: case 19: case 21: return 6504; // cloudy, C, D65
            case 11: case 22: return 7504; // shade, D75
            default: return 5000;
        }
    }

    /** What the sensor sees of a white paper in this light. */
    private double[] white(double kelvin, double tint) {
        double[] here = locus(kelvin);
        double[] next = locus(kelvin + 10);
        double du = next[0] - here[0];
        double dv = next[1] - here[1];
        double length = Math.hypot(du, dv);
        // Across the curve towards green: a greener light makes the corrected picture more magenta.
        double u = here[0] + dv / length * tint / 3000 * (du < 0 ? 1 : -1);
        double v = here[1] - du / length * tint / 3000 * (du < 0 ? 1 : -1);
        double x = 3 * u / (2 * u - 8 * v + 4);
        double y = 2 * v / (2 * u - 8 * v + 4);
        double[] xyz = { x / y, 1, (1 - x - y) / y };
        double mix = firstKelvin == secondKelvin ? 0
                : Math.max(0, Math.min(1, (1 / kelvin - 1 / firstKelvin) / (1 / secondKelvin - 1 / firstKelvin)));
        double[] seen = new double[3];
        for (int row = 0; row < 3; row++) {
            for (int i = 0; i < 3; i++) seen[row] += (first[row * 3 + i] * (1 - mix) + second[row * 3 + i] * mix) * xyz[i];
        }
        return seen;
    }

    /** A glowing body's colour in CIE 1960 u, v (Krystek's approximation). */
    private static double[] locus(double t) {
        return new double[] {
                (0.860117757 + 1.54118254e-4 * t + 1.28641212e-7 * t * t) / (1 + 8.42420235e-4 * t + 7.08145163e-7 * t * t),
                (0.317398726 + 4.22806245e-5 * t + 4.20481691e-8 * t * t) / (1 - 2.89741816e-5 * t + 1.61456053e-7 * t * t) };
    }

    /** Red, green and blue gains; the smallest is 1. */
    float[] gains(double kelvin, double tint) {
        double[] white = white(kelvin, tint);
        double most = Math.max(white[0], Math.max(white[1], white[2]));
        return new float[] { (float) (most / white[0]), (float) (most / white[1]), (float) (most / white[2]) };
    }

    /** The temperature and tint that these gains correct. */
    int[] read(float red, float green, float blue) {
        double kelvin = 5000;
        double tint = 0;
        for (int round = 0; round < 6; round++) {
            double low = 1700;
            double high = 15000;
            for (int i = 0; i < 24; i++) { // more blue against red: a higher temperature
                kelvin = (low + high) / 2;
                double[] white = white(kelvin, tint);
                if (white[2] / white[0] < red / blue) low = kelvin; else high = kelvin;
            }
            double least = -MAX_TINT;
            double most = MAX_TINT;
            for (int i = 0; i < 20; i++) { // more green: a higher tint
                tint = (least + most) / 2;
                double[] white = white(kelvin, tint);
                if (white[1] * white[1] / (white[0] * white[2]) < red * blue / (green * green)) least = tint; else most = tint;
            }
        }
        return new int[] { (int) Math.round(kelvin), (int) Math.round(tint) };
    }
}
