package dev.jixue.flight;

import net.minecraft.world.phys.Vec3;
import static java.lang.Math.*;

/** One clock in level ticks, including the offering before the dragon exists. */
public final class Descent {
    public static final int SPAWN = 100, TEAR = 176, STOP = 218, ROAR = 245, END = 280;
    public static double ramp(double t, double from, double to) {
        double u = Math.clamp((t - from) / (to - from), 0., 1.);
        return u*u*(3-2*u);
    }

    // Angular drag after braking. No periodic forcing and no change of sign.
    static double coast(double elapsed, double fraction) {
        double tau = 1.8 + fraction*2.8;
        return -tau*expm1(-elapsed/tau);
    }

    // A single compression and a much smaller release. The wave starts
    // during deceleration and travels along material arc length.
    static float flex(double tick, double fraction) {
        double x = tick - (STOP - 5 + 11*fraction);
        if (x <= 0 || x >= 20)
            return 0;
        double response = .5*x*x*exp(-.5*x)*(1 - x/8)*(1 - ramp(x, 14, 20));
        return (float)(response * (.14 - .09*fraction) * ramp(fraction, 0, .09));
    }

    static double stroke(double tick, double fraction) {
        tick = min(tick, STOP);
        double start = STOP - 16 + 10*fraction;
        if (tick <= start)
            return tick;
        double x = Math.min(1., (tick - start)/20);
        return start + 20*x*(1-x*x*(1-.5*x));
    }

    static double orbit(double t) { return (t - 166) * .043; }

    // The last scripted travel tick is END-1. The ordinary mover integrates
    // this final displacement on END, then steering takes over from that speed.
    public static Vec3 exitVelocity(float yaw) {
        return path(END, yaw).subtract(path(END - 1, yaw));
    }

    // Low mist is swept out by the roar. The upper cloud deck outlasts it
    // and overlaps the first combat sky for another second and a half.
    public static final int SKY_END = END + 30;
    public static double ink(double age) {
        return ramp(age, 0, 40) * (1 - ramp(age, ROAR + 3, SKY_END));
    }

    // Clear the grove's 16-block bamboo before resuming low pursuit.
    // Ease out the minimum so the steering target never steps down in one tick.
    public static final int BANK_TICKS = 96;
    public static double bankHeight(int age, double normal) {
        return normal + max(0, 18.5 - normal) * (1 - ramp(age, 66, BANK_TICKS));
    }

    // The dragon circles behind the opening, then turns inwards and brakes over the steps.
    public static Vec3 path(double t, float yaw) {
        double a = orbit(t), approach = ramp(t, 147, 192);
        double r = 13.5 * (1 - approach);
        double plunge = Math.clamp((t - TEAR) / (STOP - TEAR), 0., 1.);
        double y = 29 + 1.4 * sin(a * 2) * (1 - approach);
        // A long accelerating fall and a short, finite stopping distance.
        y -= 22.5 * pow(plunge, 2.35) * (3.35 - 2.35 * plunge);
        double after = max(0, t - STOP);
        y += -.43 * sin(after * .39) * exp(-after * .105)
                + 1.3 * ramp(t, ROAR, ROAR + 12) + 3 * ramp(t, ROAR + 15, END);
        // Carry lift into the bank. Waiting for steering to climb at the grove
        // edge lets the first bamboo stems stop the horizontal mover.
        double turn = Math.clamp((t - (END - 21)) / 21., 0., 1.);
        double arc = turn * turn * turn;
        double bank = 3.78 * arc;
        y += 2.45 * arc;
        return new Vec3(r*sin(a) + bank, y, -r*cos(a) - 5.7*approach - 2*ramp(t, ROAR, END))
                .yRot((float)-toRadians(yaw));
    }
}
