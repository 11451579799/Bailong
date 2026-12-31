package dev.jixue.flight;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Live inputs shared by authoritative simulation and client pose prediction. */
public interface FlightHost {
    float heading();
    int posture();
    int staggerTicks();
    int casting();
    int clock();
    float aim();
    Vec3 watchedEye();
    int arrivalAge();
    BlockPos stormCenter();
    int severedHorns();
    BlockPos footing();
    int visualPhase();
    int contact();
    boolean isEngaged();
    boolean isAscended();
    float floor();
    float support();
    boolean lastStand();
    boolean lowPass();
    int sweepHand();
    String landingData();

    boolean clearMovingSpine(Vector3f[] next, Vector3f[] previous, Vector3f travel);
}
