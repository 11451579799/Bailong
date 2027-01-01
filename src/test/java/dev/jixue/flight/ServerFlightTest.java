package dev.jixue.flight;

import static java.lang.Math.*;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

/** Dedicated server workload. Keep client solver profiles out of the benchmark JVM. */
final class ServerFlightTest {
    @Test
    void hitboxThroughput() {
        serverRun();
        double msPerTick = serverRun();
        System.out.println("serverMsPerTick=" + msPerTick);
        if (msPerTick >= 0.50)
            throw new AssertionError("Server hitbox physics too slow: " + msPerTick + " ms/tick");
    }

    private static double serverRun() {
        Flight bench = new Flight();
        long start = 0;
        for (int i = 0; i < 1400; i++) {
            if (i == 400)
                start = System.nanoTime();
            double t = i * 0.03;
            Vec3 head = new Vec3(12 * sin(t), 70 + cos(t), 10 * sin(2 * t));
            float yaw = (float) toDegrees(atan2(-12 * 0.03 * cos(t), 20 * 0.03 * cos(2 * t)));
            bench.stepServerOnly(head, yaw, i, 0, -500, FlightTest.HILLS, 0, 0f, null);
            for (int p = 0; p < Flight.PART_COUNT; p++)
                bench.partCenter(head, p);
            bench.worldBounds();
        }
        return (System.nanoTime() - start) / 1e6 / 1000;
    }
}
