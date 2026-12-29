package dev.jixue.math;

/** Unit-interval curves for animation, combat timing and physical constraints. */
public final class Easing {
    private Easing() {}

    public static double smooth(double x) {
        x = Math.clamp(x, 0., 1.);
        return x * x * (3. - 2. * x);
    }

    public static float smooth(float x) {
        x = Math.clamp(x, 0f, 1f);
        return x * x * (3f - 2f * x);
    }

    public static float smoother(float x) {
        x = Math.clamp(x, 0f, 1f);
        return x * x * x * (x * (x * 6f - 15f) + 10f);
    }
}
