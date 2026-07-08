package dev.speccam.util;

/**
 * Scalar interpolation helpers used by the camera path sampler.
 */
public final class Interpolation {
    private Interpolation() {
    }

    public static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    /**
     * Centripetal-style Catmull-Rom on a uniform parameterization. p1 and p2 are the
     * segment endpoints; p0 and p3 are the neighbouring control points.
     */
    public static double catmullRom(double p0, double p1, double p2, double p3, double t) {
        double t2 = t * t;
        double t3 = t2 * t;
        return 0.5 * ((2.0 * p1)
                + (-p0 + p2) * t
                + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t2
                + (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t3);
    }

    /**
     * Unwraps {@code angle} so it is within 180 degrees of {@code reference},
     * letting angle sequences interpolate without 359-to-0 snaps.
     */
    public static float unwrapDegrees(float angle, float reference) {
        float result = angle;
        while (result - reference > 180.0f) result -= 360.0f;
        while (result - reference < -180.0f) result += 360.0f;
        return result;
    }
}
