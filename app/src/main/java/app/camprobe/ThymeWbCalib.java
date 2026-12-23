package app.camprobe;

import java.util.Locale;

/**
 * v0.9.9 manual WB model derived from the S5KHMX calibration recorded in
 * p1dumps/calibration_static.json (the same ColorMatrix1/2 written by ThymeDngWriter).
 * Runtime CameraCharacteristics on this HAL returns null for SENSOR_COLOR_TRANSFORM1/2;
 * the driver therefore uses the verified static calibration as its owned fallback.
 *
 * ColorMatrix maps XYZ -> camera response. For a locus white point at temperature T we
 * interpolate ColorMatrix1 (D65, 6504 K) and ColorMatrix2 (Standard Light A, 2856 K)
 * linearly in mired, multiply by XYZ, then normalize channel equalization gains to G=1.
 * Tint is an exponential green/magenta trim: positive = magenta (R and B up), negative = green.
 */
final class ThymeWbCalib {
    private ThymeWbCalib() {}

    // DNG ColorMatrix1 = SENSOR_COLOR_TRANSFORM1, reference illuminant D65 (21), raw denominator 128.
    private static final double[][] CM_D65 = {
        {94.0 / 128.0, -16.0 / 128.0, -11.0 / 128.0},
        {-35.0 / 128.0, 142.0 / 128.0, 18.0 / 128.0},
        {-2.0 / 128.0, 28.0 / 128.0, 52.0 / 128.0}
    };
    // DNG ColorMatrix2 = SENSOR_COLOR_TRANSFORM2, reference illuminant Standard Light A (17).
    private static final double[][] CM_A = {
        {142.0 / 128.0, -47.0 / 128.0, 0.0 / 128.0},
        {-47.0 / 128.0, 158.0 / 128.0, 61.0 / 128.0},
        {-1.0 / 128.0, 14.0 / 128.0, 98.0 / 128.0}
    };
    static final int REF_A_K = 2856;
    static final int REF_D65_K = 6504;
    static final int MIN_K = 2000, MAX_K = 10000;
    static final int MIN_TINT = -50, MAX_TINT = 50;
    static final double TINT_STOPS_AT_FULL_SCALE = 1.0; // tint/100 EV is applied equally to R and B relative to G.

    /** Planckian locus approximate CIE 1931 xy (Kim et al. cubic anchors), used below 4000 K. */
    private static double[] planckXy(double t) {
        double x;
        if (t <= 4000.0) x = -0.2661239e9 / (t * t * t) - 0.2343589e6 / (t * t) + 0.8776956e3 / t + 0.179910;
        else x = -3.0258469e9 / (t * t * t) + 2.1070379e6 / (t * t) + 0.2226347e3 / t + 0.240390;
        double y;
        if (t <= 2222.0) y = -1.1063814 * x * x * x - 1.34811020 * x * x + 2.18555832 * x - 0.20219683;
        else if (t <= 4000.0) y = -0.9549476 * x * x * x - 1.37418593 * x * x + 2.09137015 * x - 0.16748867;
        else y = 3.081758 * x * x * x - 5.8733867 * x * x + 3.75112997 * x - 0.37001483;
        return new double[]{x, y};
    }

    /** CIE daylight locus above 4000 K (matches D65 anchor to rounding of the cubic fit). */
    private static double[] daylightXy(double t) {
        double x;
        if (t <= 7000.0) x = -4.6070e9 / (t * t * t) + 2.9678e6 / (t * t) + 0.09911e3 / t + 0.244063;
        else x = -2.0064e9 / (t * t * t) + 1.9018e6 / (t * t) + 0.24748e3 / t + 0.237040;
        double y = -3.000 * x * x + 2.870 * x - 0.275;
        return new double[]{x, y};
    }

    static double[] locusXy(int kelvin) {
        int k = Math.max(MIN_K, Math.min(MAX_K, kelvin));
        return k <= 4000 ? planckXy(k) : daylightXy(k);
    }

    /** Returns gains normalized to G=1: {R,1,B}. Never reads or uses preview sRGB gamma values. */
    static double[] gainsFor(int kelvin, int tint) {
        int k = Math.max(MIN_K, Math.min(MAX_K, kelvin));
        int ti = Math.max(MIN_TINT, Math.min(MAX_TINT, tint));
        double[] xy = locusXy(k);
        double x = xy[0], y = xy[1];
        double[] xyz = {x / y, 1.0, (1.0 - x - y) / y};
        double m = 1e6 / k, mA = 1e6 / REF_A_K, mD = 1e6 / REF_D65_K;
        double w = Math.max(0.0, Math.min(1.0, (mA - m) / (mA - mD)));
        double[] sensor = new double[3];
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++)
            sensor[r] += ((1.0 - w) * CM_A[r][c] + w * CM_D65[r][c]) * xyz[c];
        double g = sensor[1];
        double rg = g / sensor[0];
        double bg = g / sensor[2];
        double trim = Math.pow(2.0, ti / 100.0);
        rg *= trim;
        bg *= trim;
        rg = Math.max(0.25, Math.min(4.0, rg));
        bg = Math.max(0.15, Math.min(6.0, bg));
        return new double[]{rg, 1.0, bg};
    }

    static String summary(int kelvin, int tint) {
        double[] xy = locusXy(kelvin);
        double[] g = gainsFor(kelvin, tint);
        return String.format(Locale.US, "model=ColorMatrix1(D65/6504K)+ColorMatrix2(LightA/2856K) miredInterp kelvin=%d tint=%d locusXy=%.5f,%.5f gains=%.6f,1.000000,%.6f", kelvin, tint, xy[0], xy[1], g[0], g[2]);
    }
}
