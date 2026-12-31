package dev.jixue.flight;

import static dev.jixue.math.Easing.smooth;
import static dev.jixue.math.Easing.smoother;

import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import static dev.jixue.flight.Flight.*;

/** Reused 60Hz flight motion solver, pose composer, and secondary-motion integrator. */
final class FlightSolver {
    private final Flight f;

    FlightSolver(Flight f) {
        this.f = f;
    }

    float releaseAge = 30;
    private float[] staggerTurns;
    private float groundedAge, riseAge, groundedWeight;
    private static final int TAIL_DELAY = 24, RISE_FADE = 18, RISE_END = TAIL_DELAY + RISE_FADE;
    private final float[] spineLift = new float[LINKS];
    private Vec3 priorOrigin;
    private final Vector3f travel = new Vector3f();
    private Vector3f headFwd, headUp, headRight;
    private float invDt, clk, castBlend, ceremony, stagger, aimRad;
    float action, reach, roll;
    private float whipFrame, coil, sweepLoad;
    private float mantle;
    private float windup, chest, claw, recovery, movePitch, moveYaw, moveRoll, moveStreamline, spineRipple;
    private float roar, moveDashActive, specialTuck, flying;
    float speed3d;
    private float longAccel, yawRateRad, bankAngle, room;
    private float thrustEffort, diveStreamline, activeCastBlend, cruise, follow, nearGroundHead, free, watch;
    private float gestureDt, nod, highGlide, combat, battleEnergy;
    float lastLook;
    private Move move;
    private boolean isTail, enteringSweep, inRite, lungeCast, isCastRoar;
    private Quaternionf root, neckTurn, glance;
    private final Quaternionf skull = new Quaternionf(), ring = new Quaternionf(), headCorrection = new Quaternionf();
    private final MotionTrack.Cursor quiet = tracks.new Cursor(), strike = tracks.new Cursor();
    private MotionTrack.Cursor whip;
    private Vector3f[] rest, next;
    private double wx, wy, wz;
    // Reusable scratch objects for zero-allocation 60Hz pose composition
    private final Vector3f scV1 = new Vector3f(), scV2 = new Vector3f(), scV3 = new Vector3f(),
            scV4 = new Vector3f(), scV5 = new Vector3f(), scV6 = new Vector3f(), scV7 = new Vector3f(),
            scV8 = new Vector3f();
    private final Quaternionf scQ1 = new Quaternionf(), scQ2 = new Quaternionf(), scQ3 = new Quaternionf();
    private final Matrix3f scMat = new Matrix3f();
    private final Vector3f scNeckExit = new Vector3f(), scHeadFwd = new Vector3f(), scHeadUp = new Vector3f(),
            scHeadRight = new Vector3f(), scNeutral = new Vector3f(), scRotated = new Vector3f(),
            scUp = new Vector3f(), scSky = new Vector3f();
    private final Quaternionf scRoot = new Quaternionf(), scNeckTurn = new Quaternionf(), scGlance = new Quaternionf(),
            scAim = new Quaternionf(), scTwist = new Quaternionf(), scMid = new Quaternionf();

    void controls(Vec3 origin, int castId, float serverClock, float dt, int posture) {
        priorOrigin = f.last;
        travel.set((float) (origin.x - priorOrigin.x), (float) (origin.y - priorOrigin.y),
                (float) (origin.z - priorOrigin.z));
        f.last = origin;
        invDt = 1f / Math.max(0.05f, dt);
        Vector3f velPerTick = scV1.set(travel).mul(invDt);

        f.prevSmoothVel.set(f.smoothVel);
        float velAlpha = 1f - (float) Math.exp(-dt * 1.9f);
        f.smoothVel.lerp(velPerTick, velAlpha);
        // The network/root interpolator may deliver a different increment
        // during each substep. Filter its derivative before posing the animal.
        f.sRawVel.set(f.smoothVel).sub(f.prevSmoothVel).mul(invDt);
        f.smoothAccel.lerp(f.sRawVel, 1f - (float) Math.exp(-dt * .85f));

        f.prevLocalClock = f.localClock;
        f.transitionAge += dt;
        if (releaseAge < 30) releaseAge += dt;
        // No flight history exists at spawn. Never replay the launch on a cast.
        if (castId != 0 || posture != 0)
            f.launchAge = 50;
        else if (f.now != null)
            f.launchAge = Math.min(50f, f.launchAge + dt);
        boolean changed = castId != f.lastCastId;
        if (changed) {
            // Capture the solved curve, not a library pose. Re-anchoring its
            // tangents at the moving skull also handles a cast interruption.
            if (f.now != null && (f.lastCastId != 0 || serverClock >= -14f)) {
                f.captureCourse();
            }
            f.lastCastId = castId;
            f.sweepRecovering = false;
            if (castId != 0) {
                f.localClock = f.prevLocalClock = serverClock;
                f.windTotal = Math.max(14f, -serverClock);
            } else {
                f.localClock = f.prevLocalClock = -500f;
            }
        } else if (castId != 0) {
            f.localClock += dt;
            float diff = serverClock - f.localClock;
            if (Math.abs(diff) > 5.5f) {
                f.localClock = serverClock;
                f.prevLocalClock = serverClock - dt;
            } else if (Math.abs(diff) > 1.25f) {
                f.localClock += diff * (1f - (float) Math.exp(-dt * 0.7f));
            }
        }

        move = Move.fromCast(castId);
        isTail = move == Move.TAIL;
        enteringSweep = changed && isTail;
        clk = move != null ? f.localClock : -500f;

        float targetCastBlend = move != null ? 1f : 0f;
        castBlend = f.castSpring.step(targetCastBlend, targetCastBlend > f.castSpring.val ? 0.45f : 0.25f, dt);
        combat = f.combatSpring.step(f.engaged ? 1f : 0f, f.engaged ? 0.85f : 0.26f, dt);
        battleEnergy = combat * (1f + 0.20f * (f.tier - 1) + (f.ascended ? 0.24f : 0f));
        ceremony = f.ceremonySpring.step(posture == ROARING ? 1f : 0f, .53f, dt);
        mantle = f.tier < 2 ? 0 : ceremony * smoother((Battle.DOME_RAIN - f.riteClock) / 34f)
                * smoother((f.riteClock - 4f) / 29f);
        updateLanding(origin, dt);
        float targetStagger = posture == 2 ? 1.0f : posture == 1 ? (f.duel ? .91f : .35f) : 0f;
        if (staggerTurns != null && posture == 2)
            targetStagger *= 1f - smooth(riseAge / 9f);
        stagger = f.staggerSpring.step(targetStagger, targetStagger > f.staggerSpring.val ? 0.55f : 0.32f, dt);

        aimRad = (float) Math.toRadians(f.aimYaw);
        if (isTail) {
            action = smoother((clk + 16f) / 11f) * smoother((32f - clk) / 14f);
            reach = smoother((clk + 14f) / 12f) * smoother((17f - clk) / 14f);
            roll = smoother((clk + 16f) / 14f) * smoother((31f - clk) / 21f);
            float rawFrame = Math.clamp(clk + 45f, 0f, N - 1f);
            if (rawFrame >= 20f && rawFrame <= 50f) {
                float u = (rawFrame - 20f) / 30f;
                float warped = u * u * (3f - 2f * u);
                whipFrame = 20f + 30f * (u * 0.45f + warped * 0.55f);
            } else {
                whipFrame = rawFrame;
            }
        } else {
            // A stagger can cancel the sweep at full extension. Blend the last
            // sampled pose out over five ticks without advancing its hit window.
            float release = dt / 5f;
            action = Math.max(0, action - release);
            roll = Math.max(0, roll - release);
            reach = Math.max(0, reach - release);
        }

        // Start carrying the tail around during the wind-up. Saving all
        // displacement for the release packs the tip against the moving waist.
        sweepLoad = isTail ? Math.max(action, .52f * smoother((clk + 30f) / 17f) * smoother(-clk / 8f)) : action;

        // Load from the current pose. A moving dragon keeps its trajectory while
        // the muzzle and shoulders lead the lift. A hover can use the full spine.
        lungeCast = move == Move.DASH || move == Move.LANCE;
        coil = lungeCast ? castBlend * coil(clk) : 0f;
        // Set the crest and shoulders early, then release in the original hit window.
        windup = move != null ? castBlend * smoother((clk + 21f) / 12f) * smoother((2f - clk) / 4f) : 0f;
        if (move == Move.SKYFALL || move == Move.REBOUND)
            windup = castBlend * smoother((clk + move.wind) / 16f) * smoother((3f - clk) / 6f);
        float calm = f.tier == 1 && posture == 0 && move == null && !f.engaged ? 1f : 0f;
        f.restLid += (calm - f.restLid) * (1f - (float) Math.exp(-dt * (calm > 0f ? .17f : (f.engaged ? .72f : .48f))));
        float inhale = move == Move.FROST || move == Move.THUNDER || move == Move.ECLIPSE || move == Move.STAR
                || move == Move.PETAL || move == Move.REBOUND || move == Move.SKYFALL ? windup : 0f;
        chest = Math.max(inhale, ceremony);
        claw = move == Move.WAVE ? clawBeat(clk) + clawBeat(clk - 22f)
                : move == Move.SKYFALL ? clawBeat(clk - Battle.SKY_IMPACT)
                : move == Move.ECLIPSE ? clawBeat(clk - 48f) : 0f;
        recovery = move != null ? castBlend * tuckWindow(clk - move.duration(), -3f, 3f, 13f) : 0f;
        movePitch = 0f;
        moveYaw = 0f;
        moveRoll = 0f;
        moveStreamline = 0f;
        spineRipple = 0f;
        if (windup > 0f) {
            switch (move) {
            case SKYFALL -> {
                moveRoll = -.53f * windup;
                movePitch = -.32f * windup;
                spineRipple = 1.4f * windup;
            }
            case REBOUND -> movePitch = -.46f * windup;
            case CYCLONE -> {
                moveRoll = .64f * windup;
                moveYaw = 34 * windup;
            }
            case RING -> {
                moveRoll = (-.38f - .14f * combat) * windup;
                movePitch = (-.10f - .08f * combat) * windup;
            }
            case HAIL -> {
                moveRoll = .14f * windup;
                movePitch = (-.23f - .10f * combat) * windup;
            }
            case STAR, PETAL -> {
                moveRoll = (move == Move.STAR ? .30f : -.30f) * (1f + .10f * combat) * windup;
                movePitch = (-.17f - .05f * combat) * windup;
            }
            case THUNDER -> {
                movePitch = -.09f * combat * windup;
            }
            case FROST -> {
                // Proud throat-swell inhale lift before sweeping dragon breath across the arena.
                movePitch = -.10f * combat * windup;
            }
            case DASH, LANCE -> {
                // Predatory lowered brow and coiled strike readiness before launching.
                movePitch = .09f * combat * windup;
            }
            default -> {
            }
            }
        }
        if (move != null && !isTail && clk >= 0f) {
            switch (move) {
            case SKYFALL -> {
                moveStreamline = tuckWindow(clk, 0f, 5f, 17f);
                movePitch = .78f * moveStreamline - .28f * pulseBell(clk, 20, 5, 10);
                spineRipple = 1.85f * pulseBell(clk, 16, 6, 14);
            }
            case REBOUND, CYCLONE -> {
                float snap = pulseBell(clk, 2, 3, 6);
                movePitch = .45f * snap;
                moveRoll = move == Move.CYCLONE ? -.8f * snap : 0;
                spineRipple = 1.6f * snap;
            }
            case DASH -> {
                float burst = smoother(clk / 2f) * smoother(1f - clk / 14f);
                movePitch = (0.30f + 0.08f * combat) * burst;
                moveStreamline = burst;
                spineRipple = 0.55f * combat * burst;
            }
            case FROST -> {
                float env = smoother(clk / 2.5f) * smoother((18f - clk) / 4f);
                movePitch = (0.22f + 0.08f * combat) * env;
                moveYaw = (float) (-22.0 + 44.0 * smoother(clk / 17f)) * env;
                spineRipple = (0.85f + 0.35f * combat) * env;
            }
            case LANCE -> {
                float b1 = smoother(clk / 2f) * smoother(1f - clk / 14f);
                float b2 = smoother((clk - 17f) / 2f) * smoother((32f - clk) / 13f);
                float turnBank = pulseBell(clk, 16.5f, 3f, 3f);
                float lunge = Math.max(b1, b2);
                movePitch = (0.32f + 0.08f * combat) * lunge;
                moveRoll = (0.42f + 0.16f * combat) * turnBank;
                moveStreamline = Math.max(tuckWindow(clk, 0f, 3f, 14f), tuckWindow(clk, 19f, 22f, 32f));
                spineRipple = Math.max(pulseBell(clk, 2f, 3f, 8f), pulseBell(clk, 21f, 3f, 8f))
                        * (1.15f + 0.25f * combat);
            }
            case RING -> {
                float env = smoother(clk / 3f) * smoother((20f - clk) / 5f);
                moveRoll += (0.40f + 0.16f * combat) * env;
                movePitch += (0.16f + 0.06f * combat) * env;
                spineRipple = (1.25f + 0.35f * combat) * env;
            }
            case WAVE -> {
                float b1 = pulseBell(clk, 3f, 3f, 10f), b2 = pulseBell(clk, 23f, 3f, 11f);
                float strike = Math.max(b1, b2);
                movePitch = (0.40f + 0.08f * combat) * strike - (0.24f + 0.14f * combat) * pulseBell(clk, 14f, 5f, 5f);
                spineRipple = strike * (1.45f + 0.25f * combat);
            }
            case HAIL -> {
                float strike = Math.max(pulseBell(clk, 2f, 4f, 10f), pulseBell(clk, 13f, 3f, 8f));
                movePitch += (0.26f + 0.08f * combat) * strike;
                spineRipple = strike * (1.05f + 0.25f * combat);
            }
            case THUNDER -> {
                float b = Math.max(pulseBell(clk, 2f, 4f, 10f),
                        Math.max(f.mutedThunder ? 0f : pulseBell(clk, 17f, 4f, 10f), pulseBell(clk, 32f, 4f, 12f)));
                movePitch = (0.34f + 0.10f * combat) * b
                        - (f.mutedThunder ? 0f : (0.18f + 0.08f * combat) * pulseBell(clk, 11f, 4f, 4f))
                        - (0.18f + 0.08f * combat) * pulseBell(clk, 26f, 4f, 4f);
                spineRipple = b * (1.25f + 0.35f * combat);
            }
            case STAR, PETAL -> {
                float b1 = pulseBell(clk, 2f, 5f, 14f), b2 = pulseBell(clk, 26f, 5f, 16f);
                float strike = Math.max(b1, b2);
                movePitch += (0.30f + 0.12f * combat) * strike;
                moveYaw = (10f + 4f * combat) * (b2 - b1);
                moveRoll += (0.22f + 0.12f * combat) * (b2 - b1);
                spineRipple = strike * (1.25f + 0.35f * combat);
            }
            case ECLIPSE -> {
                float b1 = pulseBell(clk, 2f, 5f, 14f), b2 = pulseBell(clk, 26f, 5f, 14f),
                        b3 = pulseBell(clk, 50f, 6f, 18f);
                float strike = Math.max(b1, Math.max(b2, b3));
                float plunge = pulseBell(clk, 43f, 7f, 6f);
                movePitch = (0.34f + 0.08f * combat) * strike + (0.42f + 0.10f * combat) * plunge
                        - (0.24f + 0.10f * combat) * pulseBell(clk, 36f, 5f, 5f);
                moveYaw = (10f + 4f * combat) * (b2 - b1);
                moveRoll = (0.26f + 0.10f * combat) * (b3 - b2);
                moveStreamline = 0.85f * tuckWindow(clk, 36f, 43f, 49f);
                spineRipple = strike * (1.5f + 0.25f * combat);
            }
            default -> {
            }
            }
            movePitch *= castBlend;
            moveYaw *= castBlend;
            moveRoll *= castBlend;
            spineRipple *= castBlend;
        }

        isCastRoar = move != null && !isTail && move != Move.DASH && move != Move.LANCE && move != Move.FROST;
        float targetRoar = isCastRoar
                ? (clk >= -2f ? castBlend * pulseBell(clk, 4f, 5f, 18f) : 0f)
                : move == Move.FROST ? (clk >= -2f && clk <= 18f ? castBlend * 0.75f : 0f)
                        : move == Move.LANCE
                                ? (((clk >= -2f && clk <= 13f) || (clk >= 18f && clk <= 31f)) ? castBlend * 0.70f : 0f)
                                : (move == Move.DASH && clk >= -2f && clk <= 14f ? castBlend * 0.65f : 0f);
        float call = ceremony * (f.tier >= 2 ? .16f + .84f * smooth((32f - f.riteClock) / 8f) : 1f);
        roar = f.roarSpring.step(Math.max(call, targetRoar), 0.75f, dt);
    }

    void solve(Vec3 origin, float heading, float age, float dt, FlightCollider.Collider collider, boolean renderParts) {
        // C2 critically-damped yaw closely synchronized with visualRoot, plus signed forward speed so reversing never triggers flight-trail pull
        float yaw = f.yawSpring.stepAngle(heading, 1.15f + 0.65f * action, dt);
        float yawRad = (float) Math.toRadians(yaw);
        float fwdX = -(float) Math.sin(yawRad), fwdZ = (float) Math.cos(yawRad);
        float hFwdDot = f.smoothVel.x * fwdX + f.smoothVel.z * fwdZ;
        float fwdSpeed = Math.max(0f, hFwdDot) + (hFwdDot >= -0.02f ? 0.35f * Math.abs(f.smoothVel.y) : 0f);
        float thrust = smooth((fwdSpeed - .032f) / .26f);
        float drive = f.driveSpring.step(thrust, thrust > f.driveSpring.val ? 0.44f : 0.11f, dt);
        moveDashActive = (move == Move.DASH && clk >= 0f) ? moveStreamline : 0f;
        // These poses tuck the limbs without borrowing the dash acceleration and corkscrew.
        specialTuck = move == Move.LANCE || move == Move.SKYFALL || move == Move.ECLIPSE ? castBlend * moveStreamline : 0f;
        flying = Math.min(1f, Math.max(drive, moveDashActive)) * (1f - action);

        float yawRate = f.yawSpring.vel;
        float hSpeed = (float) Math.hypot(f.smoothVel.x, f.smoothVel.z);
        speed3d = f.smoothVel.length();
        longAccel = f.smoothAccel.x * fwdX + f.smoothAccel.z * fwdZ;
        yawRateRad = (float) Math.toRadians(yawRate);
        float centripetal = Math.max(0f, hFwdDot) * yawRateRad;
        // Turn load comes from the change of the velocity vector. A glance
        // across the path on its own should not roll the entire animal.
        float lateralAccel = (f.smoothVel.x * f.smoothAccel.z - f.smoothVel.z * f.smoothAccel.x) / Math.max(.12f, hSpeed);
        centripetal += .48f * flying * (1f - castBlend) * (lateralAccel - centripetal);
        float coordBank = Math.clamp((float) Math.atan2(centripetal, 0.068f), -0.56f, 0.56f);
        float targetBank = coordBank * (0.20f + 0.80f * flying) + moveRoll;
        targetBank -= .18f * recovery * Math.clamp(f.bankSpring.val * 5f, -1f, 1f);
        bankAngle = f.bankSpring.step(targetBank, 0.36f, dt);
        // A straight thrust or brake should not always kick the fan to one side.
        f.swingTail(.33f * targetBank + .25f * f.sweepHand * roll + (.14f * coil - .12f * recovery) * bankAngle, dt);
        if (f.flinchAge < 8f)
            f.flinchAge += dt;
        float kick = f.flinchAge < 8f
                ? .10f * f.flinchSign * (float) Math.sin(Math.PI * f.flinchAge / 8f) * (1f - stagger) * (1f - action)
                : 0f;

        float gamma = (float) Math.atan2(-f.smoothVel.y, Math.max(0.20f, hSpeed));
        float flareAoA = Math.clamp(-longAccel * 1.75f, -0.10f, 0.24f) * flying * (1f - moveDashActive);
        // Reuse the last head probe and anticipate the floor while diving.
        float horizon = 2f + 2.5f * smooth((-f.smoothVel.y - .25f) / .3f);
        room = smooth((f.headClearance + horizon * Math.min(0f, f.smoothVel.y) - 2.6f) / 4.4f);
        float limitPitch = .24f + .71f * room;
        float arch = chest * (1f - flying) + .65f * ceremony * flying;
        // A vertical departure has little forward speed. Let the nose rise
        // with lift instead of waiting for the horizontal drive threshold.
        float departure = (1f - smooth((f.launchAge - 12f) / 18f)) * room * smooth(f.smoothVel.y / .15f);
        float pitchDrive = flying + (1f - flying) * departure * smooth(speed3d / .33f);
        float targetPitch = gamma * pitchDrive + flareAoA + 0.24f * stagger + movePitch
                - .22f * coil - .27f * arch - .20f * Math.max(0f, claw)
                - .17f * recovery * (1f - stagger) * (1f - action);
        float pitchAngle = f.pitchSpring.step(Math.clamp(targetPitch, -limitPitch, limitPitch),
                .38f - .15f * departure + .68f * (1f - room) * smooth((Math.abs(f.pitchSpring.val) - .24f) / .25f), dt);

        thrustEffort = Math.clamp(longAccel * 2.6f + Math.max(0f, f.smoothVel.y) * 1.3f, -0.45f, 0.85f);
        diveStreamline = Math.max(moveDashActive, smooth((speed3d - 0.42f) / 0.34f));
        diveStreamline += 0.30f * specialTuck * (1f - diveStreamline);
        // One filtered speed drives both the travelling wave and the authored
        // limb cycle. A steady glide has a steady beat, even during a bank.
        float pace = f.cadence.step(Math.min(speed3d, .70f), .40f, dt);
        f.body.load(pace, f.smoothAccel.dot(f.smoothVel) / Math.max(.16f, speed3d), f.smoothVel.y, f.bankSpring.vel, dt);
        float bankEffort = Math.min(1f, Math.abs(bankAngle) * 1.2f);
        float hold = 1f - .72f * coil;
        // Weighty, authoritative celestial swim cadence (never frantic rapid wriggling).
        f.lastSwimMul = (.46f + .68f * pace - .19f * (1 - smooth(pace / .22f))) * (1f + .08f * battleEnergy) * hold;
        f.swimPhase += .114f * f.lastSwimMul * dt;
        // Keep a trace of motion in the hands and fins while the body is coiled.
        f.quietPhase = (f.quietPhase + (.49f + .24f * pace) * (1f + .08f * combat) * (1f - .61f * coil) * dt) % N;
        if (!Float.isFinite(f.quietPhase))
            f.quietPhase = 0f;

        // Ease out of cruise before contact and unwind during the recovery echo.
        // An interrupted cast also decays through the spring instead of jumping to idle.
        float attackWeight = move == null ? 0f : smoother((clk + 5f) / 6f)
                * smoother((move.duration() + 10f - clk) / 11f);
        activeCastBlend = f.engagement.step(Math.max(action, attackWeight * castBlend), 0.72f, dt);
        float smoothMoveYaw = f.moveYawSpring.step(moveYaw, 0.55f, dt);
        float sweepClock = isTail ? clk : whipFrame - 45f;
        float swing = 45f + 4.5f * flying - f.sweepHand * roll * (50f + Math.clamp(sweepClock * 1.35f, -20f, 14f))
                + smoothMoveYaw;
        float idleTilt = 0.26f - 0.08f * flying - 0.06f * activeCastBlend;
        root = scRoot.rotationY((float) Math.toRadians(swing - yaw))
                .rotateX(0.21f * reach)
                .rotateZ((float) Math.sin(age * .063) * .03f + idleTilt - 0.44f * reach);
        if (Math.abs(pitchAngle) > 1e-5f)
            root.premul(scQ1.rotationAxis(pitchAngle, fwdZ, 0f, -fwdX));
        if (Math.abs(bankAngle) > 1e-5f)
            root.premul(scQ1.rotationAxis(bankAngle, fwdX, 0f, fwdZ));
        root.normalize();

        Vector3f[] quietPivots = f.bufQuiet;
        quiet.idle(f.quietPhase);
        quiet.pivots(quietPivots);
        Vector3f[] whipPivots = null;
        whip = null;
        if (action > 0.001f) {
            whipPivots = f.bufWhip;
            strike.strike(whipFrame);
            whip = strike;
            whip.pivots(whipPivots);
        }

        rest = f.bufRest;
        next = f.now == f.bufNextA ? f.bufNextB : f.bufNextA;
        for (int i = 0; i < LINKS; i++) {
            Vector3f base = whipPivots != null ? rest[i].set(quietPivots[i]).lerp(whipPivots[i], action)
                    : rest[i].set(quietPivots[i]);
            base.rotate(root);
        }
        // Fold the neck during a break or a low final pass. Ordinary recovery only reaches .35.
        // Release the lowered socket over the actual push-off instead of
        // amplifying the steep middle of the stagger spring a second time.
        float settle = riseAge > 0 ? 1f - smooth(riseAge / 15f) : smooth((stagger - .35f) / .65f);
        // Lower only the neck through a called dive. Keep the airborne body
        // and its momentum independent of the stagger and takeoff clocks.
        settle = Math.max(settle, f.neckLowering.step(f.lowPass ? 1f : 0f, f.lowPass ? .46f : .30f, dt));
        if (settle > 0) {
            float drop = Math.max(0f, rest[0].y + RENDER_Y_OFFSET - WORLD_RAD[0]) * settle;
            for (int i = 0; i < 16; i++)
                rest[i].y -= drop * smooth(1f - i / 16f);
        }
        Vector3f neckExit = scNeckExit.set(rest[1]).sub(rest[0]);
        if (neckExit.lengthSquared() < 1e-7f)
            neckExit.set(-fwdX, 0f, -fwdZ);
        neckExit.normalize();
        headFwd = scHeadFwd.set(fwdX, Math.clamp(-pitchAngle * 0.35f, -0.28f, 0.28f), fwdZ).normalize();
        Vector3f flightBack = scV1.set(headFwd).negate();
        // The first joint is the attachment point of the head, not the entity origin.
        Vec3 headSocket = origin.add(rest[0].x, rest[0].y, rest[0].z);
        boolean leavingRite = inRite && f.riteClock == 0;
        inRite = f.tier >= 2 && f.riteClock > 0;
        if (isTail && !f.sweepRecovering && clk >= 5f && clk < 18f && f.now != null) {
            f.seedTrail(headSocket);
            f.sweepRecovering = true;
        } else if (f.now != null && (leavingRite || riseAge > 0 && riseAge <= dt)) {
            // The head may have travelled only a few blocks while the body
            // wound around the storm. Leave on the settled curve.
            f.seedTrail(headSocket);
        } else if (f.now != null && speed3d > .015f) {
            if (f.count == 0) {
                // The section the head has not flown through yet starts on
                // the resolved spine. Its shape travels backward as we advance.
                f.first = 0;
                f.count = LINKS;
                Vec3 anchor = priorOrigin.add(f.now[0].x, f.now[0].y, f.now[0].z);
                for (int i = 0; i < LINKS; i++) {
                    Vector3f offset = f.sDiffTmp.set(f.now[i]).sub(f.now[0]).mul(TRAIL_SCALE);
                    f.trace[i] = anchor.add(offset.x, offset.y, offset.z);
                }
            }
            f.remember(headSocket, headFwd);
        }
        Vector3f[] dirs = f.path();

        next[0].set(rest[0]);
        f.body.advance(origin, next[0], f.watchedEye, yawRad, pitchAngle, bankAngle, thrustEffort, spineRipple,
                activeCastBlend, stagger, f.smoothVel.y, f.tailArc, flying, combat, lastLook, dt);
        neckTurn = scNeckTurn.rotationY(f.body.neck() * (1 - action))
                .rotateAxis(f.body.bow() * (1 - action), fwdZ, 0f, -fwdX);
        neckExit.rotate(neckTurn);
        f.lastNeckExit.set(neckExit);
        // The skull can change pitch before the old trail has curved.
        cruise = flying * (1f - castBlend) * (1f - stagger);
        float swimming = flying * (1f - activeCastBlend) * (1f - stagger);
        float pitchLead = cruise * room * (1f - departure) * Math.clamp(.95f * f.pitchSpring.vel, -.075f, .075f);
        var guide = scV2.set(next[0]);
        int tracked = 0;
        for (int i = 1; i < LINKS && dirs[i] != null; i++)
            tracked = i;

        follow = f.followSpring
                .step(smooth((speed3d - .018f) / .12f) * room * (1f - activeCastBlend) * (1f - stagger), .56f, dt);
        int flown = Math.min(f.measured, tracked);
        f.guideCourse(flightBack, dirs, flown, speed3d, dt);
        // A short wind-up can begin after the normal sampling window. Take
        // its bearings from the moving body, never from a previous strike.
        if (isTail && (enteringSweep || clk <= -36f || f.now == null || f.transitionAge <= dt)) {
            float prev = 0;
            for (int i = 1; i < LINKS; i++) {
                Vector3f dir = clk > -36f && f.now != null ? f.sDelta.set(f.now[i]).sub(f.now[i - 1]) : f.course[i];
                float a = (float) Math.atan2(dir.x, -dir.z) - aimRad;
                prev = f.sweepFrom[i] = prev + (float) Math.IEEEremainder(a - prev, 2 * Math.PI);
            }
        }

        wx = origin.x;
        wy = origin.y + RENDER_Y_OFFSET;
        wz = origin.z;
        float bed = (float) (f.flightPlane - wy);
        // Only a measured climb can load the spine. A blocked head has no lift to transmit.
        float rising = 0;
        if (riseAge > 0 && Float.isFinite(bed)) {
            if (riseAge <= dt)
                java.util.Arrays.fill(spineLift, 0f);
            spineLift[0] = Math.max(0, next[0].y - bed - WORLD_RAD[0]);
            rising = (1f - smoother((riseAge - RISE_FADE) / TAIL_DELAY)) * (1f - activeCastBlend);
        }
        double gyHead0 = collider != null ? collider.smoothGroundY(wx + next[0].x, wz + next[0].z, wy + next[0].y)
                : Double.NaN;
        float contactWeight = landingContacts(yawRad, gyHead0);
        float clearHead0 = !Double.isNaN(gyHead0) ? (float) ((wy + next[0].y) - gyHead0)
                : (f.floor > -1000f ? (next[0].y - f.floor) : 10f);
        f.headClearance += (clearHead0 - f.headClearance)
                * (1f - (float) Math.exp(-dt * (clearHead0 < f.headClearance ? 1.1f : .35f)));
        nearGroundHead = smooth((3.5f - clearHead0) / 2.2f);
        float waveAmpScale = Math.clamp(
                (0.94f + 0.22f * Math.max(0f, thrustEffort) + 0.13f * bankEffort) * (1f - 0.30f * diveStreamline),
                0.46f, 1.26f);
        // Until the roar, the arrival completely defines every tangent.
        // Keep the trail warm for release, but skip discarded terrain
        // probes, inertial targets and free-flight collision prediction.
        if (f.descent >= 0 && f.descent <= Descent.ROAR) {
            arrivalCues(dt, renderParts, waveAmpScale, swimming);
            aimHead(dt, kick, pitchLead, departure, gamma - pitchAngle, settle);
            finishSpine(origin, age, dt, collider, renderParts, neckExit, swimming, contactWeight);
            return;
        }
        float dynLift = Math.min(1f, (speed3d * speed3d) / 0.14f);
        // Leave space for the bank in tight turns and for the cast's own windup.
        float undulation = dynLift * room * (1 - coil) * (1 - action)
                * (1f - .60f * smooth(Math.abs(bankAngle) / .30f));
        // When the route is shorter than the animal, carry the altitude
        // gained on that route into a shallow rising arc behind the hips.
        // Fade it out as real samples reach the tip.
        float rise = flown == 0 ? 0f : -f.bufSamples[flown].y;
        // Level the leading third in open air. Keep the travelling crest in the hips and fan.
        highGlide = swimming * smooth((f.headClearance - 5f) / 7f) * (1f - departure)
                * (1f - diveStreamline) * (1f - smooth(Math.abs(bankAngle) / .43f));
        float takeoff = smooth((rise - 1f) / 6f) * (1f - activeCastBlend) * (1f - stagger) * (1f - rising);
        // A 70-block tail can still be following ground samples well after
        // takeoff. Let the back share the lift as the head clears the court.
        // An early sweep warning may begin during the climb. Release the
        // back as the tail winds up, before the active strike.
        float freeBack = isTail ? 1f - smooth((clk + 25f) / 12f) : 1f;
        // A reverse stroke already follows the bank. Holding it back here
        // would leave too much of the turn for the last few wind-up ticks.
        float gather = isTail ? f.sweepGather(clk) : 0f;
        float sweepSpeed = 3.6f * sweepLoad * smoother((clk + 30f) / 14f);
        float rain = f.tier < 2 ? 0 : ceremony * smooth((Battle.DOME_RAIN + 20f - f.riteClock) / 24f);
        float turnLimit = -1f;
        if (isTail && f.duel && f.sweepHand > 0 && f.now != null && clk < -1f) {
            float load = smooth((clk + f.windTotal) / 6f) * smooth((-clk - 1f) / 9f);
            turnLimit = (float) Math.cos(Math.PI + load * (.36f * dt - Math.PI));
        }
        float carry = bed > -1000 && f.collapseTicks == 0
                ? Math.clamp((next[0].y - bed - 4f) * .52f, 0f, 7.5f) * (1f - stagger) * freeBack : 0;
        // After the falling wave reaches the tail, dissipate momentum and
        // gradually stop pulling displaced links back through obstacles.
        float groundFriction = staggerTurns != null ? .70f * smooth((groundedAge - 12f) / 22f)
                : .9f * smooth((f.collapseTicks - 75f) / 45f);
        float breath = staggerTurns == null ? 0 : .06f * (1f + (float) Math.sin(groundedAge * .18f));
        double cachedGTop = gyHead0;
        for (int i = 1; i < LINKS; i++) {
            float u = i / (LINKS - 1f);
            Vector3f stepDir = f.sStepDir.set(rest[i]).sub(rest[i - 1]).normalize();
            float ribcage = chestWeight(i), loin = waistWeight(i);
            float freedom = room * swimming * (.025f + .045f * loin + .045f * smooth((u - .54f) / .38f))
                    * smooth((i - 10f) / 15f);
            float stream = smoother((i - 1f) / 9f) * (1f - freedom);
            // Fair the chest over a longer span. The flexible waist and tail
            // retain their own travelling bend as they change heading.
            float span = room * flying * (1f - activeCastBlend) * (1f - stagger) * smooth(u / .23f);
            float localFlow = room * swimming;
            Vector3f flow = f.courseTarget.set(f.course[i]).mul(2f + localFlow)
                    .fma(1f - localFlow, f.course[Math.max(1, i - 6)])
                    .fma(1f - localFlow, f.course[Math.min(LINKS - 1, i + 6)])
                    .fma(localFlow, f.course[Math.max(1, i - 4)]).fma(localFlow, f.course[Math.min(LINKS - 1, i + 4)]);
            if (span > 0) {
                float wide = span * (.27f + .73f * ribcage);
                flow.fma(span, f.course[Math.max(1, i - 2)]).fma(span, f.course[Math.min(LINKS - 1, i + 2)])
                        .fma(wide, f.course[Math.max(1, i - 9)]).fma(wide, f.course[Math.min(LINKS - 1, i + 9)]);
            }
            if (flow.lengthSquared() < .01f)
                flow.set(f.course[i]);
            stepDir.lerp(flow.normalize(), stream);
            if (stepDir.lengthSquared() < 1e-6f)
                stepDir.set(f.course[i]);
            stepDir.normalize();
            // Compute smooth ground clearance for terrain-adaptive serpentine wave flattening
            double gx = wx + guide.x, gyRef = wy + guide.y, gz = wz + guide.z;
            float sink = sinkWeight(u);
            if (sink > 0 && f.now != null) {
                // A tower can divert a coil several metres from its intended
                // arc. Sample under the actual joint, in the new root frame.
                gx = wx + f.now[i].x - travel.x;
                gz = wz + f.now[i].z - travel.z;
                gyRef = wy + f.now[i].y - travel.y;
            }
            double gTop;
            if (collider == null) {
                gTop = Double.NaN;
            } else if (renderParts || sink > 0 || f.collapseTicks > 0 || (i & 3) == 1) {
                gTop = collider.smoothGroundY(gx, gz, gyRef);
                cachedGTop = gTop;
            } else {
                gTop = cachedGTop;
            }
            float clear = (!Double.isNaN(gTop)) ? (float) (gyRef - gTop) : (f.floor > -1000f ? (guide.y - f.floor) : 10f);
            float nearGround = smooth((3.8f - clear) / 2.6f);

            f.body.shape(i, stepDir, f.swimPhase, dt, flying, action, stagger, nearGround, waveAmpScale, stream,
                    room * swimming, combat);
            if (isTail) {
                f.sweepCourse(i, arc[i] / arc[LINKS - 1], clk, gather, stepDir, aimRad);
                if (i > 6 && turnLimit > -1f)
                    limitDirection(stepDir, f.sDelta.set(f.now[i]).sub(f.now[i - 1]).normalize(), turnLimit);
            }
            // A very slow, broad S carries the stopping impulse into the
            // trailing half without pulling it back towards the muzzle.
            if (flying < 1f && action < 1f) {
                float drift = (1 - flying) * (1 - action) * (1 - coil) * smooth(u / .33f);
                float bend = drift * .16f * (float) Math.sin(4.4f * u - .30f * f.swimPhase);
                stepDir.rotateY(bend);
            }
            // Let the lifting impulse reach the shoulder first, then the hips
            // and fan. Contacts and the recorded path are never delayed.
            float liftFront = f.launchAge >= 44f ? 1f : smoother((f.launchAge - 16f * u) / (10f + 18f * u));
            float flex = f.tailFlex[i] = u > .50f ? smooth((u - .5f) / .46f) * room * (1f - nearGround) * (1f - action)
                    : 0f;
            if (flex > 0f) {
                float side = flex * f.body.tailBend(i);
                float x = stepDir.x;
                stepDir.x -= side * stepDir.z;
                stepDir.z += side * x;
                stepDir.normalize();
            }
            if ((coil > 0f || arch > 0f) && u < .55f) {
                // Two opposing arcs between shoulders and waist compress the
                // attack pose without moving the neck socket or resetting the tail.
                float fore = smooth((u - .035f) / .10f) * smooth((.27f - u) / .11f);
                float waist = smooth((u - .16f) / .12f) * smooth((.55f - u) / .19f);
                float curl = coil * (.48f * fore - .33f * waist);
                stepDir.x += curl * fwdZ;
                stepDir.z -= curl * fwdX;
                stepDir.y += (.46f * fore - .29f * waist) * arch * (1f - nearGround);
                stepDir.normalize();
            }
            // A travelling sagittal wave: lower the chest behind the skull,
            // then arch the loin. Long majestic single-crest wavelength avoids inchworm kinks.
            if (undulation > 0f) {
                float lift = liftFront * undulation * (1 - nearGround) * smooth(u / .08f);
                lift *= 1f - .20f * highGlide * smooth((.54f - u) / .32f);
                float lead = smooth((.77f - u) / .22f);
                float train = smooth((u - .47f) / .31f);
                float glide = flying * (1f - activeCastBlend) * (1f - stagger) * (1f - .48f * diveStreamline);
                stepDir.y += lift * (-(.075f - .040f * glide) * lead * (float) Math.sin(4.2f * u)
                        + (.085f + .035f * train + .020f * glide) * (float) Math.sin(4.8f * u - .50f * f.swimPhase));
                stepDir.normalize();
            }
            // Spread rising flight over the back. A steep path sample
            // behind the head must not feed a vertical dive into the loin.
            if (stepDir.y < -.20f && u > .12f && action < 1f) {
                float support = smooth((u - .12f) / .51f) * (1f - activeCastBlend) * (1f - stagger);
                float slope = -stepDir.y - .20f;
                stepDir.y += support * (slope - .14f * (float) Math.tanh(slope / .14f));
                stepDir.normalize();
            }
            // The neck has crested but the hips are still climbing. Keep a
            // long arch through the diagonal between them, even in a bank.
            if (takeoff > 0f && u > .14f && u < .82f) {
                float crest = (u - .14f) / .68f;
                float arcLift = .235f * takeoff * room * (1f - nearGround) * (1f - action);
                stepDir.y -= arcLift * (float) Math.sin(6.2831853f * crest) * smooth(crest / .18f)
                        * smooth((1f - crest) / .18f);
                stepDir.normalize();
            }
            if (takeoff > 0f && i > tracked) {
                float lift = takeoff * smooth((i - tracked) / 19f) * smooth((u - .24f) / .44f);
                float slope = .035f + .15f * (float) Math.sin(9f * u - .4f * f.swimPhase);
                stepDir.y += lift * (slope - stepDir.y);
                stepDir.normalize();
            }
            // Caudal J-hook tail counterweight when climbing or banking sharply
            if (u > 0.70f && stagger < 0.2f) {
                float jLift = Math.clamp(Math.max(f.body.tailLift(i) * .85f, Math.abs(f.body.bank(i)) * .60f), 0f, 0.32f)
                        * smooth((u - 0.70f) / 0.22f) * (1f - action) * (1f - stagger);
                if (jLift > 0.002f) {
                    stepDir.y += liftFront * jLift;
                    stepDir.normalize();
                }
            }
            blendCast(i, u, fwdX, fwdZ, nearGround, stepDir);
            if (isTail && f.floor > -1000 && u > .19f) {
                // Send the downstroke from hip to tip. Bias the tangent, never teleport a joint
                // through a wall or override the contact, curvature and travelling-length solves.
                float load = smooth((clk + 27 - 9 * u) / 14) * smooth((18 - clk) / 11);
                float pitch = Math.clamp((f.floor + WORLD_RAD[i] + .22f - guide.y) * .21f, -.53f, .16f);
                stepDir.y += (pitch - stepDir.y) * load * smooth((u - .19f) / .25f);
                stepDir.normalize();
            }
            // Carry the chest over the approach instead of dragging all 88 links after
            // the head into a crater. Keep the sweep and the broken neck low and reachable.
            float clearance = carry * smooth((u - .045f) / .19f) * (1f - rising);
            if (bed > -1000 && freeBack > 0f && i > 2) {
                float archHeight = freeBack * (1 - stagger) * smooth((u - .025f) / .25f)
                        * (1.55f + .65f * smooth((u - .55f) / .32f)) + clearance;
                float gap = guide.y - bed - WORLD_RAD[i] - archHeight;
                if (gap < 2.5f) {
                    float slope = Math.clamp(-gap * .30f, -.68f, .40f);
                    if (stepDir.y < slope)
                        limitDirection(stepDir, f.sDiffTmp.set(0, 1, 0), slope);
                }
            }
            float restHeight = 0;
            if (sink > 0) {
                restHeight = settleLink(i, dt, bed, gTop, sink, guide.y, stepDir, breath * ribcage);
            }
            if (rising > 0)
                guideRise(i, bed, guide.y, stepDir, rising, dt);
            guide.fma(length[i], stepDir);
            if (i <= tracked && follow > 0f && sink < 1f) {
                float slack = swimming * room * (.12f + .20f * loin + .20f * smooth((u - .5f) / .36f));
                float weight = .235f * (1f - sink) * (1f - rising) * (1f - slack) * follow * smooth((i - 1f) / 7f)
                        * smooth((tracked + 6f - i) / 10f) * (1f - action);
                // Correct position as well as tangent. Without this a nod at the
                // socket displaces the whole 46-block body in the same frame.
                // Fair the join between the initial horizontal spine and the
                // climb. Mirrored taps preserve a straight trail exactly.
                int spanAlong = Math.min(9, Math.min(i, tracked - i));
                int inner = spanAlong / 2;
                Vector3f prior = f.sDiffTmp.set(f.bufSamples[i]).mul(.26f)
                        .fma(.22f, f.bufSamples[i - inner]).fma(.22f, f.bufSamples[i + inner])
                        .fma(.15f, f.bufSamples[i - spanAlong]).fma(.15f, f.bufSamples[i + spanAlong])
                        .mul(1f / TRAIL_SCALE).add(next[0]);
                // A position blend shortens the chord on a tight bend. Steer
                // tangentially, then advance exactly one segment to avoid buckling.
                prior.sub(guide);
                prior.fma(-prior.dot(stepDir), stepDir);
                guide.fma(-length[i], stepDir);
                float steering = weight / (length[i] + weight * prior.length());
                stepDir.fma(steering, prior).normalize();
                guide.fma(length[i], stepDir);
            }
            Vector3f target = next[i].set(guide);
            if (f.now != null) {
                predictLink(i, u, dt, stepDir, liftFront, swimming, loin, nearGround, dynLift, rising * (1f - sink));
                if (clearance > 0) {
                    // Soft acceleration only. Leave the length, terrain and
                    // self-contact constraints free to bend around parapets.
                    float below = bed + WORLD_RAD[i] + clearance - target.y;
                    if (below > 0)
                        target.y += Math.min(.54f, below * .19f) * dt;
                }
                // Start sliding along a wall before the length solver hits it.
                // Probe the swept centre with the real radius, not a larger box
                // that would lift the whole dragon off the ground.
                if (collider != null && i > 6 && action < .05f && f.linkVel[i].lengthSquared() > .09f) {
                    Vector3f ahead = f.sDelta.set(f.now[i]).sub(travel).fma(2.1f, f.linkVel[i]);
                    if (collider.resolve(wx + ahead.x, wy + ahead.y, wz + ahead.z, WORLD_RAD[i], f.sDiffTmp)) {
                        float inward = f.linkVel[i].dot(f.sDiffTmp);
                        if (inward < 0f) {
                            if (f.sDiffTmp.lengthSquared() > .16f)
                                f.sDiffTmp.normalize(.4f);
                            target.fma(.92f * dt, f.sDiffTmp);
                        }
                    }
                }
                // Let settled rings lose lift independently. Terrain and
                // self-contact projections still decide the actual height.
                if (sink > 0 && Double.isFinite(gTop) && i > 3) {
                    float settleWeight = sink * smooth((i - 3f) / 6f);
                    if (groundFriction > 0)
                        target.lerp(f.sDelta.set(f.now[i]).sub(travel), groundFriction * settleWeight);
                    float above = target.y - restHeight;
                    if (above > 0)
                        target.y -= Math.min(above * .75f, .46f) * settleWeight * dt;
                    if (above > .6f && Float.isFinite(bed)) {
                        // A ring balanced on the edge of a broken column can
                        // slide sideways as it loses lift. Only push down a
                        // measured slope, never towards a missing floor.
                        float dx = -stepDir.z * WORLD_RAD[i], dz = stepDir.x * WORLD_RAD[i];
                        double left = collider.smoothGroundY(gx - dx, gz - dz, gyRef);
                        double right = collider.smoothGroundY(gx + dx, gz + dz, gyRef);
                        if (Double.isFinite(left) && Double.isFinite(right)) {
                            float slope = Math.clamp((float) (left - right) * .55f, -1f, 1f);
                            float slide = .15f * slope * smooth((above - .6f) / .9f) * settleWeight * dt;
                            target.add(dx * slide, 0, dz * slide);
                        }
                    }
                }
                // A long tail can move many blocks from one small change in
                // heading. Bound the free motion before contacts and length solve.
                if (i > 1) {
                    float freeSpeed = (.76f + .28f * u + .25f * flex) * (1f - .57f * rain);
                    float limit = (freeSpeed + sweepSpeed + speed3d) * dt;
                    Vector3f delta = f.sDelta.set(target).sub(f.now[i]).add(travel);
                    if (delta.lengthSquared() > limit * limit)
                        target.set(f.now[i]).sub(travel).add(delta.normalize(limit));
                }
            }

        }

        aimHead(dt, kick, pitchLead, departure, gamma - pitchAngle, settle);
        finishSpine(origin, age, dt, collider, renderParts, neckExit, swimming, contactWeight);
    }

    private void predictLink(int i, float u, float dt, Vector3f stepDir, float liftFront, float swimming,
            float loin, float nearGround, float dynLift, float released) {
        float flex = f.tailFlex[i];
        Vector3f target = next[i];
        // Anisotropic quadratic fluid drag + dynamic-pressure lift support / low-speed gravity sag
        Vector3f tHat = f.sTHat.set(f.now[i]).sub(f.now[i - 1]);
        if (tHat.lengthSquared() > 1e-6f)
            tHat.normalize();
        else
            tHat.set(stepDir);
        Vector3f v = f.sVel.set(f.linkVel[i]);
        // Carry momentum locally, including when a low bank leaves little room
        // for swimming. Only read the previous solve, never this step's parent.
        float carry = f.collapseTicks == 0 && staggerTurns == null
                ? smooth((u - .08f) / .35f) * (1f - sweepLoad) * (1f - stagger) : 0;
        if (carry > 0)
            v.lerp(f.linkVel[Math.max(0, i - 3)], .20f * carry * dt);
        if (released > 0f) {
            float mix = .22f * released * dt;
            v.mul(1f - 2f * mix).fma(mix, f.linkVel[Math.max(0, i - 4)])
                    .fma(mix, f.linkVel[Math.min(LINKS - 1, i + 4)]);
        }
        // Damp free recoil while the rear still lacks a measured path.
        if (liftFront < 1f)
            v.mul(1f - .86f * (1f - liftFront) * smooth(u / .4f) * dt);
        float vProj = v.dot(tHat);
        Vector3f vPar = f.sVPar.set(tHat).mul(vProj);
        Vector3f vPerp = f.sVPerp.set(v).sub(vPar);
        float parDamp = 1f / (1f + 0.055f * vPar.length() * dt);
        float freeRecoil = swimming * room * (.11f * loin + .15f * flex);
        float perpDamp = 1f
                / (1f + (.54f - .12f * flex - freeRecoil) * (BODY_RAD[i] / .45f) * vPerp.length() * dt);
        v.set(vPar).mul(parDamp).fma(perpDamp, vPerp);
        float gravSag = -0.016f * (1f - dynLift) * (1f - action) * (0.25f + 0.75f * u) * (1f - nearGround);
        float groundCushion = 0.018f * nearGround * dynLift * (1f - action);
        float staggerSettle = -0.042f * stagger * (1f - action) * (0.15f + 0.85f * u)
                * (1f - nearGround * 0.75f);
        v.y += (gravSag + groundCushion + staggerSettle) * dt;
        float maxSpd = 1.15f + .45f * flex;
        if (v.lengthSquared() > maxSpd * maxSpd)
            v.normalize(maxSpd);
        Vector3f predicted = f.sPred.set(f.now[i]).sub(travel).fma(dt, v);
        float flexScale = 0.97f + 0.12f * Math.min(1f, spineRipple);
        float baseTether = Math.clamp(((0.33f - 0.20f * u) * flexScale) / Math.max(0.75f, INV_MASS[i] * 0.85f),
                0.10f, 0.42f);
        // Let airborne rear links carry momentum into recovery. Keep
        // authored tail strikes, contact constraints and speed caps intact.
        baseTether *= 1f - (.16f + .12f * recovery) * flex - .10f * swimming * room * loin;
        float tether = dt == 1f ? baseTether : 1f - (float) Math.pow(1f - baseTether, dt);
        if (carry > 0 && f.duel) {
            // A turn at the socket displaces a distant guide much farther
            // than the intervening vertebrae can travel. Bound its pull in
            // the moving frame, keeping the predicted velocity intact.
            Vector3f pull = f.sDelta.set(target).sub(predicted);
            float reach = 1.15f + .8f * speed3d;
            if (pull.lengthSquared() > reach * reach)
                target.lerp(pull.normalize(reach).add(predicted), carry);
        }
        target.set(predicted.lerp(target, tether + (1f - tether) * action));
        // Old flight samples can still be climbing when the head is falling.
        // Remove that lift in world space, keeping lateral momentum and any
        // faster downward motion. The terrain pass supplies the support.
        if (f.staggerTicks > PursuitPath.STAGGER_RISE_TICKS && i > 6) {
            float weight = stagger * smooth((u - .08f) / .42f);
            float descent = Math.max(.26f, -.40f * f.smoothVel.y * (1f - .38f * u));
            float fallingY = f.now[i].y - travel.y - descent * dt;
            target.y += weight * Math.min(0f, fallingY - target.y);
        }
        // While the head is climbing, old ground samples should not yank a
        // released link back down. Preserve any descent already under way.
        if (released > 0 && travel.y > 0) {
            float coastY = f.now[i].y - travel.y + dt * (Math.min(0, v.y) - .08f * dt);
            target.y += smooth(released * 2f) * Math.max(0, coastY - target.y);
        }
    }

    // Use the same clock for the 20 Hz server and the client's fractional steps.
    // A living dragon must be able to lift out of a partial fall (e.g. repulse).
    private void updateLanding(Vec3 origin, float dt) {
        if (f.now == null || f.collapseTicks > 0) {
            staggerTurns = null;
            groundedAge = riseAge = groundedWeight = 0;
        }
        if (f.collapseTicks > 0 || f.staggerTicks == 0 && groundedAge == 0)
            return;
        if (f.staggerTicks > PursuitPath.STAGGER_RISE_TICKS && (groundedAge > 0 || origin.y - f.flightPlane < 2.2)) {
            groundedAge += dt;
            riseAge = 0;
        } else if (groundedAge > 0) {
            riseAge += dt;
            if (riseAge >= RISE_END) {
                staggerTurns = null;
                groundedAge = riseAge = 0;
            }
        }
        groundedWeight = smooth(groundedAge / 12f) * (1f - smooth(riseAge / 9f));
    }

    private float landingContacts(float yawRad, double ground) {
        if (f.collapseTicks > 0) {
            if (f.fallTurns == null)
                f.fallTurns = landingCourse(f.now == null ? rest : f.now, yawRad);
            // Wait for the tail to descend. A skull supported on the lip of a
            // terrace can sit above the centre probe, but a void offers no grip.
            if (!Double.isFinite(ground))
                return 0;
            float gap = (float) (wy + next[0].y - ground) - WORLD_RAD[0];
            return sinkWeight(1f) * (1f - smooth((gap - 2f) / 2f));
        }
        if (groundedAge > 0 && staggerTurns == null)
            staggerTurns = landingCourse(f.now == null ? rest : f.now, yawRad);
        return groundedWeight;
    }

    private float sinkWeight(float u) {
        if (staggerTurns == null)
            return f.collapseTicks == 0 ? 0 : smoother((f.collapseTicks - 8 - 40 * u) / (22 + 9 * u));
        // The chest takes the load first. Leave the tip free to follow through,
        // then release the same joints in order as the forelegs push off.
        return smoother((groundedAge - 20f * u) / (10f + 7f * u))
                * (1f - smoother((riseAge - TAIL_DELAY * u) / 11f));
    }

    // Implicit first-order response to the preceding joint. The time constants sum
    // to the same travel time at 20 and 60 Hz. The ordinary flight tangent still
    // carries the turn, and the unsupported tail carries less of the climb.
    private void guideRise(int i, float bed, float guideY, Vector3f dir, float weight, float dt) {
        float response = TAIL_DELAY * length[i] / arc[LINKS - 1];
        spineLift[i] += (spineLift[i - 1] - spineLift[i]) * dt / (dt + response);
        float support = 1f - .32f * arc[i] / arc[LINKS - 1];
        float error = bed + WORLD_RAD[i] + support * spineLift[i] - guideY;
        float slope = Math.clamp(error * .61f, -.78f, .42f);
        dir.y += (slope - dir.y) * (.58f * weight);
        if (dir.lengthSquared() > 1e-6f)
            dir.normalize();
    }

    private float settleLink(int i, float dt, float bed, double gTop, float sink, float guideY, Vector3f stepDir,
            float breath) {
        float land = Float.isFinite(bed) ? bed : f.floor;
        // Across a terrace the head's flight plane can sit above
        // solid ground. Ease down only as a real lower surface comes
        // within reach. Keep the full flight guard over the void.
        float local = Double.isFinite(gTop) ? (float) (gTop - wy) : land;
        // Only a permanent landing can descend below the flight guard into a crater.
        if (f.collapseTicks > 0) {
            float depth = Math.clamp(land - local, 0f, 7f / f.scale) * sink;
            float step = .20f * dt;
            f.restingDrop[i] += Math.clamp(depth - f.restingDrop[i], -step, step);
            land -= f.restingDrop[i];
        }
        // The height field also sees the tops of bamboo and gate pillars.
        // Only contact with their actual volume can lift the chain above
        // the flight plane. A neighbouring tall column must not pull it up.
        if (Float.isFinite(bed))
            local = Math.min(local, bed);
        land = Math.max(land, local);
        float restHeight = land + WORLD_RAD[i] + .04f + breath;
        float slope = Math.clamp((restHeight - guideY) * .42f, -.65f, .52f);
        float turn = staggerTurns != null ? staggerTurns[i] : f.fallTurns[i];
        Vector3f flat = f.sDiffTmp.set((float) Math.sin(turn), slope, -(float) Math.cos(turn)).normalize();
        stepDir.lerp(flat, sink);
        if (stepDir.lengthSquared() < .001f)
            stepDir.set(flat);
        stepDir.normalize();
        return restHeight;
    }

    private void blendCast(int i, float u, float fwdX, float fwdZ, float nearGround, Vector3f stepDir) {
        // Reorient tangents, never individual meshes. The same constrained chain drives
        // hitboxes and rendering, and clearance fades the downward curl against terrain.
        if (mantle > .001f) {
            float bend = mantle * smooth(u / .13f) * (1f - nearGround);
            float angle = f.tier == 3 ? 5.4f * u : 1.04f * (float) Math.sin(6.28f * u);
            float x = (float) Math.sin(angle), z = (float) Math.cos(angle);
            float pitch = f.tier == 3 ? -.95f + 1.3f * smooth((u - .58f) / .31f)
                    : -.34f * (float) Math.sin(8f * u);
            Vector3f tangent = f.courseTarget.set(fwdZ * x - fwdX * z, pitch, -fwdX * x - fwdZ * z).normalize();
            if (stepDir.dot(tangent) < -.9f)
                stepDir.y -= .25f * bend;
            stepDir.lerp(tangent, bend);
            if (stepDir.lengthSquared() < 1e-5f)
                stepDir.set(tangent);
            stepDir.normalize();
        }
        // Feed the new action in from the neck. Finish well before the
        // authored tail strike, even on the shortest wind-ups.
        if (f.transitionAge < 26f) {
            float mix = smoother((f.transitionAge - 6f * u) / (6f + 13f * u));
            if (mix < 1f) {
                Vector3f prior = f.entryDir[i];
                if (prior.dot(stepDir) < -.85f) {
                    Quaternionf turn = scQ2.rotationTo(prior, stepDir);
                    stepDir.set(prior).rotate(scQ3.identity().slerp(turn, mix));
                } else
                    stepDir.lerp(prior, 1f - mix).normalize();
            }
        }
    }

    void arrivalCues(float dt, boolean renderParts, float amplitude, float swimming) {
        for (int i = 1; i < LINKS; i++) {
            float u = i / (LINKS - 1f);
            f.tailFlex[i] = smooth((u - .5f) / .46f) * room * (1 - action);
            // Only the client needs the delayed roll, bank and limb phase.
            if (renderParts)
                f.body.shape(i, f.sStepDir.set(0, 0, -1), f.swimPhase, dt, flying, action, stagger,
                        0, amplitude, 0, room * swimming, combat);
        }
    }

    // Keep solve() below HotSpot's 8,000-byte method compilation limit.
    private float travelLimit(float dt) {
        // The forward length pass can push the parent beyond its child's target.
        // Limit motion again on the length sphere, before the final contact checks.
        float reach = (1.55f + speed3d + 3.6f * sweepLoad) * dt;
        if (releaseAge < 26 && f.lastCastId == 0) {
            // Preserve room for root translation, release the excess speed
            // gradually as the body takes up the opening turn.
            float blend = smoother((releaseAge - 7) / 19);
            reach -= (1 - blend) * (1.04f + .28f * speed3d) * dt;
        }
        return reach;
    }

    private void finishSpine(Vec3 origin, float age, float dt, FlightCollider.Collider collider, boolean renderParts,
            Vector3f neckExit, float swimming, float contactWeight) {
        float floorBound = isTail ? smooth((clk + 45f) / 10f) * smooth((32f - clk) / 13f) : 1f;
        if (f.descent < 0 && f.serverHost != null && f.now != null
                && f.serverHost.clearMovingSpine(next, f.now, travel)) {
            if (collider instanceof FlightCollider.LevelCollider levelCollider)
                levelCollider.beginTick();
        }
        float arrival = f.descent + age - (float)Math.ceil(age);
        // Solve the flight target before blending it in. Applying the full
        // skull constraints to a vertical neck would kick it sideways on release.
        if (f.descent < 0 || arrival > Descent.ROAR)
            f.contacts.solve(next, rest, wx, wy, wz, collider, neckExit, headFwd, headUp, headRight, action, floorBound, dt,
                    renderParts, f.now, travel, travelLimit(dt), f.tailFlex, f.floor, f.flightPlane, f.restingDrop,
                    contactWeight, f.collapseTicks > 0 ? f.fallTurns : staggerTurns,
                    f.duel, move == Move.SKYFALL && clk < 0);
        if (f.descent >= 0)
            descendingPose(arrival, (float)(1 - Descent.ramp(arrival, Descent.ROAR, Descent.END)));
        else
            coast = null;
        updateVelocities(dt, swimming);
        if (!renderParts) {
            f.now = next;
            f.oldOrigin = f.poseOrigin == null ? origin : f.poseOrigin;
            f.poseOrigin = origin;
            f.updateWorldBounds(origin);
        }
    }

    private Coast coast;

    private void diveLink(Vector3f dst, double t, double s, double u, double yaw, double a) {
        double stroke = Descent.stroke(t, u);
        double rise = Descent.ramp(t, 150 + u*37, 193 + u*33);
        double coil = a - s/13.5;
        double sweep = 1.08*Math.sin(s*.193 - stroke*.076);
        double elevation = .1*Math.cos(2*coil) + .15*Math.sin(.42*s - t*.15);
        double carry = Descent.ramp(u,.36,.69);
        double pitch = 1.30 - .36*Math.sin(s*.23-stroke*.065)
                - .74*Descent.ramp(t,207,Descent.STOP)*Math.exp(-s*.21);
        pitch = pitch*(1-carry) + (.08+.24*Math.sin(s*.26-stroke*.1))*carry;
        double dir = -Math.PI*.5 - coil;
        double finish = -Math.PI + sweep + carry*(u-.45)*5.8;
        dir += (finish-dir)*rise;
        elevation += (pitch-elevation)*rise;
        double h = Math.cos(elevation);
        dst.set((float)(Math.sin(dir+yaw)*h), (float)Math.sin(elevation), (float)(Math.cos(dir+yaw)*h));
    }

    // Differentiate the same incoming curve for 20 Hz, 60 Hz and late
    // trackers. Integrating angular drag analytically avoids substep drift.
    private final class Coast {
        final Vector3f[] axis = newVecArr(), velocity = newVecArr();

        Coast(double yaw, double a) {
            for (int i=1; i<LINKS; i++) {
                double s = arc[i]*f.scale, u = arc[i]/arc[LINKS-1];
                diveLink(axis[i], Descent.STOP, s, u, yaw, a);
                diveLink(velocity[i], Descent.STOP-.125, s, u, yaw, a);
                velocity[i].sub(axis[i]).mul(-8);
                velocity[i].fma(-velocity[i].dot(axis[i]),axis[i]);
            }
        }

        void tangent(int i, double elapsed, Vector3f dst) {
            float distance = (float)Descent.coast(elapsed, arc[i]/arc[LINKS-1]);
            dst.set(axis[i]).fma(distance, velocity[i]).normalize();
        }
    }

    // Build from tangents, never lerp two sets of world positions. Every vertebra
    // keeps its length. The brake and rebound reach the hips later than the neck.
    private void descendingPose(float t, float weight) {
        double yaw = -Math.toRadians(f.descentYaw);
        float brakeX = (float)-Math.sin(yaw), brakeZ = (float)-Math.cos(yaw);
        double easeOut = Math.clamp(t-161, 0., 18.);
        double a = Descent.orbit(Math.min(t, 161) + easeOut*(1-easeOut/36));
        double turn = Descent.ramp(t, 146, 188);
        double brake = Descent.ramp(t, 207, 221);
        double call = Descent.ramp(t, 240, 249) * (1 - Descent.ramp(t, 253, 269));
        double dip = .12 + 1.25 * turn - .86 * brake - .52 * call;
        double az = (Math.PI * .5 - a) * (1 - turn) + yaw
                + .075 * Math.sin((t-221)*.15) * brake * (1-call);
        if (f.watchedEye != null && t > Descent.STOP - 10 && t < Descent.ROAR + 4) {
            double dx = f.watchedEye.x - wx, dz = f.watchedEye.z - wz;
            double look = Descent.ramp(t, Descent.STOP - 10, Descent.STOP + 6) * (1-call);
            az += look * Math.clamp(Math.IEEEremainder(Math.atan2(dx, dz)-az, 2*Math.PI), -.40, .40);
            dip += look * Math.clamp(Math.atan2(wy-f.watchedEye.y, Math.hypot(dx,dz))-dip, -.14, .18);
        }
        var gaze = scV4.set((float)(Math.sin(az)*Math.cos(dip)), (float)-Math.sin(dip),
                (float)(Math.cos(az)*Math.cos(dip)));
        var right = scV5.set((float)Math.cos(az), 0, (float)-Math.sin(az));
        var up = scV6.set(gaze).cross(right).rotateAxis((float)(.135 * Descent.ramp(t,221,234)
                * (1 - Descent.ramp(t,239,248))), gaze.x, gaze.y, gaze.z);
        var offset = scQ1.rotationTo(headFwd, gaze);
        var before = scV7.set(headUp).rotate(offset);
        float twist = (float)Math.atan2(scV8.set(before).cross(up).dot(gaze), before.dot(up));
        offset.premul(scQ2.rotationAxis(twist, gaze)).slerp(scQ3.identity(), 1-weight);
        glance.premul(offset).normalize();
        f.lastHeadFwd.set(headFwd.rotate(offset));
        f.lastHeadUp.set(headUp.rotate(offset));
        headRight.rotate(offset);
        var prior = scV8.set(next[0]);
        next[0].lerp(scV1.set(0, .52f - RENDER_Y_OFFSET + .07f*(float)Math.sin(.12*Math.min(t, Descent.STOP)), 0), weight);
        for (int i = 1; i < LINKS; i++) {
            double s = arc[i] * f.scale, u = arc[i] / arc[LINKS-1];
            Vector3f link = scV2;
            if (t < Descent.STOP) {
                diveLink(link, t, s, u, yaw, a);
            } else {
                // No new power stroke during the stare.
                if (coast == null)
                    coast = new Coast(yaw, a);
                coast.tangent(i, t - Descent.STOP, link);
            }
            float flex = Descent.flex(t, u);
            if (flex != 0)
                link.add(brakeX*flex, -.45f*flex, brakeZ*flex).normalize();
            if (weight < 1) {
                scV3.set(next[i]).sub(prior);
                prior.set(next[i]);
                if (scV3.lengthSquared() > 1e-8f)
                    link.lerp(scV3.normalize(), 1-weight).normalize();
            }
            next[i].set(next[i-1]).fma(length[i], link);
        }
        f.contacts.clear();
    }

    private void aimHead(float dt, float kick, float pitchLead, float departure, float pitchDelta,
            float settle) {
        // Look into a turn, then settle onto the telegraphed bearing. Keep the
        // neck tangent for trail history, but point the shields with the skull.
        quiet.rotationInto(HEAD, skull);
        // The Blender idle track includes a repeated left/right head scan.
        // Fade that local gesture out in flight, leaving the actual neck
        // movement and the steering/attack poses in control of the head.
        quiet.rotationInto(segment[0], ring);
        Quaternionf neutralHead = scQ1.set(NEUTRAL_HEAD).premul(ring);
        Quaternionf authored = scQ2.set(skull);
        skull.slerp(neutralHead, (.24f + .68f * flying) * (1f - activeCastBlend));
        if (whip != null) {
            Quaternionf strikeHead = whip.rotationInto(HEAD, scQ3);
            authored.slerp(strikeHead, action);
            skull.slerp(strikeHead, action);
        }
        headCorrection.set(skull).mul(authored.conjugate()).normalize();
        skull.premul(root).premul(neckTurn).normalize();
        headFwd.set(SKULL_FORWARD).rotate(skull);
        headUp = scHeadUp.set(SKULL_UP).rotate(skull);
        headRight = scHeadRight.set(headUp).cross(headFwd).normalize();
        free = (1f - action) * (1f - stagger);
        boolean directionalCast = move == Move.FROST || move == Move.DASH || move == Move.LANCE;
        float focus = directionalCast ? activeCastBlend : 0f;
        float bearing = (float) Math.toRadians(f.aimYaw);
        float aimSide = -(float) Math.sin(bearing) * headRight.x + (float) Math.cos(bearing) * headRight.z;
        float lead = Math.clamp(-yawRateRad * (1.9f + 1.3f * cruise), -.23f, .23f);
        watch = f.body.focus() * (1 - activeCastBlend);
        float fixation = watch * (1f - (.34f - .08f * combat) * cruise);
        float track = lead * (1 - fixation) + f.body.sightYaw(headFwd, headRight) * fixation + f.body.search();
        float look = f.lookSpring.step(free * ((1f - focus) * track + focus * Math.clamp(aimSide, -.43f, .43f)),
                .46f + .06f * combat - .08f * f.restLid * (1f - fixation), dt);
        float strike = Math.min(1f, spineRipple);
        // Let the muzzle rise before the chest, holding the roar across the
        // end of the windup. Limit the extra lift if already climbing.
        float preLift = Math.max(1f - flying, smoother((clk + 1f) / 3f));
        float raise = isCastRoar ? castBlend * preLift * smoother((clk + 19f) / 10f) * smoother((2f - clk) / 4f) : 0f;
        float dip = free * (-raise * Math.clamp(.12f - headFwd.y, 0f, .50f) + .19f * strike + .12f * moveDashActive)
                + .20f * stagger - .09f * Math.clamp(-longAccel * 3f, 0f, 1f) * flying;
        dip += free * fixation * f.body.sightDip(headUp) + pitchLead;
        dip -= .045f * highGlide * (1f - fixation);
        dip += departure * (1f - fixation) * Math.clamp(.65f * pitchDelta, -.30f, .30f);
        dip -= free * chest * (.17f - .03f * flying) + .14f * ceremony * free;
        dip += mantle * (f.tier == 3 ? .78f : .56f) * smooth((f.riteClock - 23f) / 9f);
        dip -= nearGroundHead * Math.max(0f, dip + .09f);
        if (settle > 0) {
            // The long muzzle extends well past the neck contact. Rest the jaw nearly level
            // even when the authored skull and the diving body both point down.
            float restingDip = (float) Math.atan2(headFwd.y, headUp.y) + .14f;
            dip += settle * (Math.clamp(restingDip, -.95f, .95f) - dip);
        }
        if (riseAge > 0)
            dip -= .30f * smooth(riseAge / 7f) * (1f - smooth((riseAge - 9f) / 13f)) * (1f - activeCastBlend);
        gestureDt = f.contact ? dt * .72f : dt;
        nod = f.nodSpring.step(dip, .48f + .18f * activeCastBlend, gestureDt);
        float tilt = f.tiltSpring.step(-.24f * bankAngle * free + .10f * groundedWeight,
                .48f - .09f * f.restLid, gestureDt);
        look += kick * (1f - .65f * focus);
        lastLook = look;
        tilt += .7f * kick;
        float headYaw = look - f.body.headCarry() * (1f - fixation) * free;
        glance = scGlance.rotationAxis(headYaw, headUp).rotateAxis(nod, headRight)
                .rotateAxis(tilt, headFwd).normalize();
        headFwd.rotate(glance);
        headUp.rotate(glance);
        headRight.rotate(glance);
        f.lastHeadFwd.set(headFwd);
        f.lastHeadUp.set(headUp);
    }

    private void updateVelocities(float dt, float swimming) {
        // Filter vertebra velocities and damp rebound at contacts.
        if (f.now != null) {
            for (int i = 0; i < LINKS; i++) {
                float velFilter = 1f - (float) Math.exp(-dt * (1.4f - .30f * swimming * room * f.tailFlex[i]));
                Vector3f rawVel = f.sRawVel.set(next[i]).sub(f.now[i]).add(travel).mul(invDt);
                float maxVel = 1.10f + .45f * f.tailFlex[i];
                if (rawVel.lengthSquared() > maxVel * maxVel)
                    rawVel.normalize(maxVel);
                f.linkVel[i].lerp(rawVel, velFilter);
                if (f.contacts.touched(i))
                    f.linkVel[i].mul(0.55f);
            }
        }
    }

    void compose(Vec3 origin, float dt, FlightCollider.Collider collider) {
        // Twist-free parallel transport + gentle incremental sky-up roll (eliminates +/-180 deg ring/fin flips)
        if (f.ringBuffers == null)
            f.ringBuffers = new Flight.RingBuffers();
        var turns = f.ringBuffers.turns;
        var curTangents = f.ringBuffers.tangents;
        var ringRotations = f.ringBuffers.rings;
        var neutral = scNeutral;
        var rotated = scRotated;
        var up = scUp;
        var sky = scSky;
        var aim = scAim;
        var twistRotation = scTwist;
        float skyRate = 1f - (float) Math.exp(-dt * 0.95f);
        float opening = f.descent >= Descent.ROAR
                ? smooth((f.descent - Descent.ROAR) / 16f)
                : 1 - smooth((releaseAge - 16) / 14f);
        for (int i = 0; i < LINKS; i++) {
            int a = Math.max(0, i - 1), b = Math.min(LINKS - 1, i + 1);
            neutral.set(rest[b]).sub(rest[a]);
            if (neutral.lengthSquared() > 1e-8f)
                neutral.normalize();
            else
                neutral.set(0, 0, 1);
            Vector3f actual = curTangents[i].set(next[b]).sub(next[a]);
            if (actual.lengthSquared() > 1e-8f)
                actual.normalize();
            else
                actual.set(neutral);
            // Distribute the turning load across the overlapping plates.
            // The joint positions, collision volumes and head stay exact.
            if (opening > 0 && i > 1) {
                int left = Math.max(0, i - 4), right = Math.min(LINKS - 1, i + 4);
                float w = .84f * opening * smooth((i - 1) / 4f);
                rotated.set(next[right]).sub(next[left]);
                if (rotated.lengthSquared() > .01f)
                    actual.lerp(rotated.normalize(), w).normalize();
            }
            Quaternionf q = turns[i];
            if (i == 0) {
                ringRotations[0].set(ring);
                q.set(neckTurn);
                continue;
            }
            quiet.rotationInto(segment[i], ringRotations[i]);
            aim.rotationTo(neutral, actual);
            if (f.bend != null) {
                rotated.set(neutral).rotate(f.bend[i]);
                q.rotationTo(rotated, actual).mul(f.bend[i]).normalize();
                if (Math.abs(actual.y) < .88f) {
                    float u = i / (LINKS - 1f);
                    double gyRing = collider != null
                            ? collider.smoothGroundY(wx + next[i].x, wz + next[i].z, wy + next[i].y)
                            : Double.NaN;
                    float clearRing = !Double.isNaN(gyRing) ? (float) ((wy + next[i].y) - gyRing)
                            : (f.floor > -1000f ? (next[i].y - f.floor) : 10f);
                    float ringNearGround = smooth((3.5f - clearRing) / 2.2f);
                    float diveCorkscrew = moveDashActive * 0.36f * (float) Math.sin(Math.PI * u);
                    // Carry the inside shoulder into a high bank while leaving
                    // the skimming and trailing rings free to level out.
                    float shoulder = 1f
                            + (.085f + .25f * cruise * room) * (1f - ringNearGround) * smooth(u / .13f)
                                    * smooth((.54f - u) / .23f)
                            + .50f * cruise * room * smooth((clearRing - 4.0f) / 3f) * chestWeight(i);
                    float localBank = bankAngle + cruise * (f.body.bank(i) - bankAngle);
                    float ringBank = Math.clamp((localBank * shoulder * (1f - 0.45f * u) + diveCorkscrew)
                            * (1f - 0.94f * ringNearGround) * (1f - stagger), -0.62f, 0.62f);
                    up.set(0, 1, 0).rotate(ringRotations[i]).rotate(root).rotate(q);
                    up.fma(-up.dot(actual), actual);
                    if (up.lengthSquared() > 1e-6f) {
                        up.normalize();
                        sky.set(0, 1, 0).fma(-actual.y, actual);
                        if (sky.lengthSquared() > 1e-6f) {
                            sky.normalize();
                            // actual points head->tail (-fwd), so -ringBank aligns dorsal ridge inward with the turn
                            if (Math.abs(ringBank) > 1e-4f)
                                sky.rotateAxis(-ringBank, actual.x, actual.y, actual.z);
                            float twistErr = (float) Math.atan2(rotated.set(up).cross(sky).dot(actual), up.dot(sky));
                            twistErr = Math.clamp(twistErr, -1.5f, 1.5f);
                            float fade = smooth(i / 6f) * smooth((0.88f - Math.abs(actual.y)) / .24f);
                            q.premul(twistRotation.rotationAxis(twistErr * skyRate * fade, actual));
                        }
                    }
                }
                float hoverRelax = 0.20f * (1f - smooth(i / 6f));
                float linkRelax = 1f - (float) Math.exp(-dt * (hoverRelax + .18f * action));
                q.slerp(aim, linkRelax).normalize();
            } else {
                q.set(aim);
            }
            if (!q.isFinite())
                q.identity();

        }
        // Neighbor ring twist smoothing pass (flows like a continuous silk ribbon with zero per-ring flicker)
        // All previous bends have been consumed. The unsmoothed turns can
        // become part bases only after the neighbour pass is complete.
        var smoothedTurns = f.ringBuffers.smoothed;
        smoothedTurns[0].set(neckTurn);
        smoothedTurns[LINKS - 1].set(turns[LINKS - 1]);
        var mid = scMid;
        for (int i = 1; i < LINKS - 1; i++) {
            mid.set(turns[i - 1]).slerp(turns[i + 1], 0.5f);
            float blend = i == 1 ? 0.38f : i == 2 ? 0.26f : 0.18f;
            smoothedTurns[i].set(turns[i]).slerp(mid, blend).normalize();
            if (!smoothedTurns[i].isFinite())
                smoothedTurns[i].set(turns[i]);
        }
        Quaternionf[] bases = turns;
        turns = smoothedTurns;
        for (int i = 0; i < LINKS; i++) {
            var bRot = bases[i].set(turns[i]).mul(root);
            if (i > 0)
                bRot.premul(twistRotation.rotationAxis(f.body.twist(i), curTangents[i]));
            Vector3f u = up.set(0f, 1f, 0f).rotate(ringRotations[i]).rotate(bRot);
            Vector3f act = curTangents[i];
            u.fma(-u.dot(act), act);
            if (u.lengthSquared() > 1e-6f)
                f.lastRingUp[i].set(u).normalize();
            else
                f.lastRingUp[i].set(0f, 1f, 0f);
        }
        f.now = next;
        f.bend = turns;
        f.oldOrigin = f.poseOrigin == null ? origin : f.poseOrigin;
        f.poseOrigin = origin;
        f.updateWorldBounds(origin);

        if (f.poseRing == null) {
            f.poseRing = new Pose[4];
            for (int r = 0; r < f.poseRing.length; r++)
                f.poseRing[r] = new Pose(vectors(PARTS), rotations(PARTS));
        }
        Pose targetPose = f.poseRing[f.poseRingIdx++ & 3];
        Vector3f[] pos = targetPose.p();
        Quaternionf[] rot = targetPose.r();
        for (int i = 0; i < PARTS; i++) {
            if (i == HEAD) {
                pos[i].zero();
                rot[i].set(skull).premul(glance).normalize();
                continue;
            }
            int j = attach[i];
            var basis = bases[j];
            Quaternionf qRot = rot[i];
            if (i == segment[j])
                qRot.set(ringRotations[j]);
            else
                quiet.rotationInto(i, qRot);
            if (whip != null)
                qRot.slerp(whip.rotationInto(i, scQ1), action);
            if (i <= 6)
                qRot.premul(headCorrection);
            qRot.premul(basis).normalize();
            if (i <= 6) {
                pos[i].zero();
                qRot.premul(glance).normalize();
                continue;
            }
            if (i == segment[j]) {
                // SLERP changes the local offset nonlinearly. Anchor each ring
                // to the solved joint even halfway through a sweep or stagger.
                if (f.pose != null && j > 6 && dt < .6f) {
                    Quaternionf prior = f.pose.r()[i];
                    float dot = Math.abs(prior.dot(qRot));
                    // At most 36 degrees per substep. Keep normal banking untouched.
                    if (dot < .9510565f)
                        qRot.slerp(prior, 1f - .31415927f / (float) Math.acos(dot)).normalize();
                }
                pos[i].set(next[j]).sub(scV1.set(localPivot[i]).rotate(qRot));
                continue;
            }
            Vector3f qOff = quiet.offsetInto(i, pos[i]);
            if (whip != null)
                qOff.lerp(whip.offsetInto(i, scV1), action);
            qOff.rotate(basis).add(next[j]);
        }

        // Aerodynamic & inertial secondary motion on jaw, whiskers, mane silk, limbs, tail fan, and moon pearl
        float qAero = Math.min(1f, (speed3d * speed3d) / 0.22f);
        float windStrength = f.windSpring.step(Math.max(qAero, moveDashActive), 0.52f, dt);
        float battleWind = Math.max(windStrength, Math.min(1f, (.36f + .16f * (f.tier - 1) + (f.ascended ? .18f : 0f)) * combat));
        f.flutterPhase += (0.28f + 0.56f * battleWind) * (1f + .18f * combat) * (1f - .24f * f.restLid) * gestureDt;
        float decelFlare = Math.clamp(-longAccel * (1.8f + 3.7f * cruise), 0f, 1f) * (1f - moveDashActive);
        float targetLimbTuck = 0.30f * Math.max(diveStreamline, windStrength * 0.75f) - 0.15f * decelFlare
                - 0.12f * nearGroundHead * flying * (1f - moveDashActive) - 0.24f * stagger;
        targetLimbTuck += cruise * (.14f * diveStreamline + .18f * Math.max(0f, thrustEffort) - .22f * decelFlare);
        float limbTuck = f.limbTuckSpring.step((targetLimbTuck + 0.16f * specialTuck) * (1f - action), 0.52f, dt);
        float breath = move == Move.FROST ? castBlend * smoother((clk + 2f) / 3f) * smoother((20f - clk) / 4f) : 0f;
        float snap = lungeCast ? Math.max(bite(clk), move == Move.LANCE ? bite(clk - 19f) : 0f) * castBlend : 0f;
        float cry = isCastRoar ? castBlend * smoother(clk / 2f) * smoother((13f - clk) / 6f) : 0f;
        // Subtle bared-fang combat snarl during engaged stalking & attack windups (kept at 0 when un-engaged).
        float snarl = combat * (1f - stagger) * (1f - action)
                * (0.16f * windup + (f.tier >= 2 || f.ascended ? 0.085f : 0.045f) * (1f - castBlend));
        float targetJaw = Math.max(Math.max(snap, snarl),
                .63f * Math.max(Math.max(cry, breath), lungeCast ? .18f * roar : roar))
                + .06f * Math.max(0f, thrustEffort);
        // Hold the bite on confirmed contact without delaying the next attack.
        float jawOpen = f.jawSpring.step(Math.clamp(targetJaw, 0f, .63f), .95f, f.contact ? dt * .055f : dt);
        Vector3f targetLag = scV1.set(f.smoothAccel).mul(-2.4f).fma(-.28f, f.smoothVel);
        // An orbiting pearl has its own momentum around the turning head.
        targetLag.fma(1.45f * yawRateRad, headRight).fma(1.35f * f.pitchSpring.vel, headUp);
        if (targetLag.lengthSquared() > 0.62f * 0.62f)
            targetLag.normalize(0.62f);
        f.pearlLag.set(f.pearlX.elastic(targetLag.x, .58f, .94f, dt),
                f.pearlY.elastic(targetLag.y, .58f, .94f, dt),
                f.pearlZ.elastic(targetLag.z, .58f, .94f, dt));
        if (f.pearlLag.lengthSquared() > 0.68f * 0.68f)
            f.pearlLag.normalize(0.68f);
        if (!f.pearlLag.isFinite())
            f.pearlLag.zero();

        {
            rot[0].premul(scQ1.rotationAxis(jawOpen, headRight));
            // Positive yaw turns towards -right, making +right the outside.
            float turn = Math.clamp(1.28f * bankAngle + 2.2f * yawRateRad, -1f, 1f) * free;
            if (f.maneFollow == null)
                f.maneFollow = new Quaternionf(rot[HEAD]);
            if (f.whiskerFollow == null)
                f.whiskerFollow = new Quaternionf(rot[HEAD]);
            Quaternionf drag = follow(f.maneFollow, rot[HEAD], .42f, .22f, dt, scQ2);
            Quaternionf whiskerDrag = follow(f.whiskerFollow, rot[HEAD], .58f, .115f, dt, scQ3);
            // 1..2: Ornaments, 3..4: Mane Silk, 5..6: Whiskers sweep back into slipstream with wind & storm-static flutter
            for (int idx = 1; idx <= 6; idx++) {
                float sideSign = (idx & 1) == 1 ? 1f : -1f;
                float sweepBase = idx >= 5 ? 0.24f : (idx >= 3 ? 0.26f : 0.14f);
                float fltAmp = idx >= 5 ? .018f : (idx >= 3 ? .028f : .015f);
                // Mirror the axial slipstream, then advect both tips to the
                // outside of the turn. bindHead keeps their roots seated.
                int phase = idx >= 5 ? 5 : idx;
                float staticSurge = combat * (idx >= 3 ? (0.018f + 0.012f * windup) * (float) Math.sin(f.flutterPhase * 1.45f + idx * 1.7f) : 0f);
                float yawFlt = sideSign * (sweepBase * battleWind
                        + fltAmp * battleWind * (float) Math.sin(f.flutterPhase * 1.15f + phase * 1.7f) + staticSurge);
                float pitchFlt = 0.03f * battleWind * (float) Math.cos(f.flutterPhase * 1.3f + phase)
                        + 0.035f * combat * windup * (idx >= 3 ? 1f : 0f);
                if (idx >= 5) {
                    yawFlt -= .175f * turn;
                    pitchFlt += .062f * sideSign * turn;
                }
                Quaternionf qPart = scQ1.rotationAxis(yawFlt, headUp).rotateAxis(pitchFlt, headRight)
                        .normalize();
                if (idx == 3 || idx == 4)
                    qPart.premul(drag);
                else if (idx >= 5)
                    qPart.premul(whiskerDrag);
                rot[idx].premul(qPart).normalize();
            }
            bindHead(pos, rot, scV1);
            // Limb groups in the rig are far fore, far hind, near fore, near hind.
            // Actuate shoulders independently, then rotate all four children of
            // each leg as a unit so wrists and claws stay on their sockets.
            float paddle = (1f - action) * (1f - coil) * (1f - Math.max(moveDashActive, specialTuck));
            // Signed change of speed along the actual flight path. A bank at
            // constant speed must not trigger a braking gesture.
            float load = Math.clamp(f.smoothAccel.dot(f.smoothVel) / Math.max(.18f, speed3d) * 23f, -1f, 1f);
            float fore = f.foreLoad.step(load, .64f, dt);
            float hind = f.hindLoad.step(fore, .42f, dt);
            float rake = move == Move.RING || move == Move.STAR || move == Move.PETAL
                    ? windup + (.62f + .26f * combat) * spineRipple
                    : 0f;
            float hoverPress = move == Move.HAIL || move == Move.THUNDER || (combat > 0f && move == Move.STAR)
                    ? windup + (.75f + .24f * combat) * spineRipple : 0f;
            // Sovereign storm-conjuring mudra: lift both foreclaws high during sorcery windup, press down on beat.
            float conjuring = combat * (move == Move.THUNDER || move == Move.STAR || move == Move.PETAL || move == Move.ECLIPSE
                    ? (0.28f * windup - 0.16f * Math.min(1f, spineRipple)) : 0f);
            // Lift the swept palms farther forward on the windup only.
            // Keep the impact angle, recoil and beat timing unchanged.
            float clawReach = 1.2f * claw + (move == Move.ECLIPSE ? .24f : .19f) * Math.max(0f, claw);
            // The wrists lag one neck length behind a rising head. Open
            // the shoulders during lift-off, after the low counter window.
            float riseFlare = f.duel && f.collapseTicks == 0 ? smooth((f.smoothVel.y - .07f) / .26f)
                    * (1f - stagger) * (1f - smooth((f.headClearance - 10f) / 5f)) : 0;
            for (int gi = 0; gi < 4; gi++) {
                int firstPart = 7 + 4 * gi, linkIdx = attach[firstPart];
                boolean front = (gi & 1) == 0;
                float side = gi < 2 ? -1f : 1f;
                float stroke = (float) Math.sin(f.swimPhase * 1.7f + (front ? 0f : 2.4f)) * side;
                stroke += (f.body.stroke(linkIdx) * side - stroke) * (.48f * cruise * room);
                float sweep = paddle * (.09f + .13f * flying) * stroke * (1f - .55f * diveStreamline);
                float press = front ? (.13f + .17f * side) * hoverPress : 0f;
                float stalkPoise = front ? .15f * combat * paddle * (1f - activeCastBlend) * (1f - diveStreamline) : 0f;
                // Alternate the lead palm. The other claw stays braced until the rebound.
                float leadPalm = move == Move.WAVE ? side * (1f - 2f * smooth((clk - 6f) / 8f)) : 0f;
                float reachTarget = front
                        ? (.32f * chest + clawReach * (1f + .32f * leadPalm) * castBlend + conjuring + stalkPoise
                                + (f.tier == 2 ? .40f : -.24f) * mantle)
                                * (1f - .85f * specialTuck * (1f - Math.max(0f, claw)))
                                + .29f * side * rake + press
                        : .12f * claw - .12f * chest;
                float reachAngle = f.strides[gi].step((reachTarget + sweep) * (1f - action), front ? 1.45f : .85f, dt);
                float flare = front ? .22f * roar + .18f * stagger + .34f * chest + .20f * Math.max(0f, claw)
                        + .17f * rake + .14f * combat * (1f - diveStreamline) + .18f * Math.max(0f, conjuring)
                        : .10f * stagger + .06f * combat * (1f - diveStreamline);
                float fold = limbTuck - reachAngle + (front ? .23f * coil : 0f);
                if (front && staggerTurns != null) {
                    float push = smooth(riseAge / 4f) * (1f - smooth((riseAge - 5f) / 8f));
                    fold -= .22f * groundedWeight + .36f * push;
                    flare += .19f * groundedWeight + .25f * push;
                }
                float glide = paddle * (1f - activeCastBlend);
                float outside = side * (turn + .32f * cruise * (f.body.bank(linkIdx) - bankAngle));
                fold += glide * (front ? -.24f - .21f * outside : .112f + .035f * windStrength);
                flare += glide * (front ? .031f + .088f * outside + .76f * riseFlare : .048f);
                fold -= highGlide * (front ? .075f : .025f);
                flare += highGlide * (front ? .055f : .035f);
                float driveLoad = front ? fore : hind;
                float brake = Math.max(0f, -driveLoad);
                float tuck = cruise * (.60f * diveStreamline + .40f * driveLoad);
                fold += (front ? .39f : .27f) * tuck - cruise * brake * (front ? .31f : .20f);
                flare += cruise * (brake * (front ? .35f : .22f) + Math.max(0f, outside) * (front ? .07f : .045f))
                        - .065f * tuck;
                // Tuck the inside hand clear of the pearl when looking
                // down across the inside wing of a pursuit turn.
                if (front)
                    flare -= .19f * watch * glide * smooth(nod / .45f) * smooth(-outside / .45f);
                // A vertical dive has no unique world-down plane. Use the
                // parallel-transported ring frame there instead of dropping the pose.
                Vector3f limbBack = curTangents[linkIdx];
                Vector3f right = scV1.set(limbBack).cross(f.lastRingUp[linkIdx]);
                if (right.lengthSquared() < 1e-6f)
                    continue;
                right.normalize();
                // Look ahead along the actual spine. Open the elbow spur and
                // hock away from the inside arc before the body rolls under it.
                Vector3f ahead = scV2.set(next[linkIdx + 9]).sub(next[linkIdx]);
                float inside = smooth((side * right.dot(ahead) / Math.max(.01f, ahead.length()) - .03f) / .37f) * glide;
                flare += inside * (front ? .043f : .13f);
                if (front)
                    flare -= .125f * glide * smooth((limbBack.y - .29f) / .46f);
                fold -= inside * (front ? .07f : .13f);
                Quaternionf qLimb = scQ1
                        .rotationAxis(-side * inside * (front ? .25f : .32f), f.lastRingUp[linkIdx])
                        .rotateAxis(-side * flare * (1f - action), limbBack)
                        .rotateAxis(fold, right).normalize();
                Vector3f socket = scV3.set(shoulder[gi]).rotate(rot[firstPart]).add(pos[firstPart]);
                socket.lerp(next[linkIdx], 1f - cruise);
                for (int k = firstPart; k < firstPart + 4; k++)
                    rotatePartAround(pos, rot, k, socket, qLimb);
                // In mesh order the palm precedes both the elbow and the wrist.
                // Carry every descendant around the same moving hinge.
                if (cruise > 0f) {
                    float gather = tuck - .25f * cruise * brake + .23f * cruise * stroke;
                    int elbow = firstPart + 2, wrist = firstPart + 3;
                    socket.set(localPivot[elbow]).rotate(rot[elbow]).add(pos[elbow]);
                    Quaternionf hinge = qLimb.rotationAxis((front ? -.27f : .23f) * gather, right);
                    for (int k = firstPart + 1; k <= wrist; k++)
                        rotatePartAround(pos, rot, k, socket, hinge);
                    socket.set(localPivot[wrist]).rotate(rot[wrist]).add(pos[wrist]);
                    hinge.rotationAxis((front ? .33f : -.19f) * gather, right);
                    rotatePartAround(pos, rot, wrist, socket, hinge);
                    rotatePartAround(pos, rot, firstPart + 1, socket, hinge);
                }
                if (!front && glide > 0f) {
                    // Keep the trailing foot under the haunch until the falling
                    // inside arc approaches it. Open at the hip, preserving all
                    // three joint lengths and the wrist's independent attitude.
                    int palm = firstPart + 1;
                    Vector3f foot = scV4.set(localPivot[palm]).rotate(rot[palm]).add(pos[palm]);
                    float gap = Float.POSITIVE_INFINITY;
                    for (int j = linkIdx + 4; j <= linkIdx + 12; j++)
                        gap = Math.min(gap, foot.distance(next[j]) - BODY_RAD[j]);
                    float ease = smooth((1.78f - gap) / 1.22f);
                    socket.set(shoulder[gi]).rotate(rot[firstPart]).add(pos[firstPart]);
                    qLimb.rotationAxis(-.206f * glide * ease, right);
                    foot.sub(socket).rotate(qLimb);
                    // When both feet are swept under a steep bank the inner
                    // talons must still pass on opposite sides of the keel.
                    float span = side * right.dot(foot) + side * right.dot(scV5.set(socket).sub(next[linkIdx]));
                    float open = .121f * glide * smooth((2.51f - span) / .75f);
                    Vector3f axis = foot.cross(right, scV5);
                    if (open > 0f && axis.lengthSquared() > 1e-6f)
                        qLimb.premul(scQ2.rotationAxis(side * open, axis.normalize()));
                    if (ease > 0f || open > 0f)
                        for (int k = firstPart; k < firstPart + 4; k++)
                            rotatePartAround(pos, rot, k, socket, qLimb);
                }
                float pitch = (front ? .875f : .926f) + .04f * stroke - (front ? .06f : .025f) * outside;
                flexPalm(pos, rot, gi, limbBack, right, side, pitch - .35f * cruise * brake + .18f * tuck,
                        1f - action, scV4, scV5, scV6, scV7, scV8, scMat, scQ3);
            }
            f.bracePalm(pos, rot, wx, wy, wz);
            // The shaft takes the turn first. Drag the two shorter locks
            // separately in a bank and let the flexible tip follow last.
            int last = LINKS - 1;
            float wind = f.descent >= Descent.STOP && f.descent < Descent.ROAR
                    ? 0 : Math.min(1f, f.linkVel[last].lengthSquared() / .25f);
            Vector3f lateral = scV1.set(f.lastRingUp[last]).cross(curTangents[last]);
            if (lateral.lengthSquared() < 1e-5f)
                lateral.set(headRight);
            lateral.normalize();
            float crosswind = Math.clamp(f.linkVel[last].dot(lateral) * 1.4f, -1f, 1f);
            for (int i = TRAIN; i <= TIP; i++) {
                int slot = i - TRAIN;
                float side = slot == 1 ? 1f : slot == 2 ? -1f : 0f;
                float rate = i == TRAIN ? .62f : i == TIP ? .23f : .38f + .085f * side * crosswind;
                float limit = i == TRAIN ? .16f : i == TIP ? .38f : .25f;
                if (f.fanFollow[slot] == null)
                    f.fanFollow[slot] = new Quaternionf(rot[i]);
                Quaternionf lag = follow(f.fanFollow[slot], rot[i], rate, limit, dt, scQ1);
                float phase = f.flutterPhase * .78f
                        - (i == TRAIN ? 0f : i == TIP ? 1.42f : .72f + .38f * side * crosswind);
                float angle = wind * (i == TRAIN ? .013f : i == TIP ? .050f : .031f) * (float) Math.sin(phase);
                rot[i].premul(lag).premul(scQ2.rotationAxis(angle, lateral)).normalize();
            }
            bindTrain(pos, rot, scV2);
            // Carry the bead beneath the same front palm through banks, never swap hands.
            // Work with the centre, leaving the independent axial spin intact.
            Vector3f spin = scV1.set(localPivot[PEARL]).rotate(rot[PEARL]);
            Vector3f palm = scV2.set(localPivot[PEARL_PALM]).rotate(rot[PEARL_PALM]).add(pos[PEARL_PALM]);
            Vector3f target = scV3.set(palm).fma(-.46f, curTangents[attach[PEARL_PALM]])
                    .add(0, -1.92f + .09f * (float) Math.sin(f.swimPhase * 1.6f), 0);
            // Draw the pearl to the muzzle for the lightning sequence, then return it gradually.
            if (move == Move.THUNDER || move == Move.ECLIPSE || move == Move.PETAL
                    || (combat > 0.05f && move == Move.STAR)) {
                float release = move == Move.THUNDER ? 30f : 24f;
                float draw = castBlend * smoother((clk + 25f) / 17f) * smoother((release + 15f - clk) / 16f);
                Vector3f orbit = scV4.set(spin).add(pos[PEARL]).sub(next[0]);
                scV5.set(orbit).rotate(glance);
                target.lerp(orbit.lerp(scV5, .67f).add(next[0]), draw);
            }
            if (combat > 0.05f) {
                target.y += 0.08f * combat * (float) Math.sin(f.swimPhase * 3.1f);
            }
            // The palm leads by about one tick. Acceleration lag adds the longer, slower swing.
            if (!f.pearlReady) {
                f.pearlFollow.set(target);
                f.pearlReady = true;
            } else {
                f.pearlFollow.lerp(target, 1f - (float) Math.exp(-1.15f * dt));
            }
            target.set(f.pearlFollow).add(f.pearlLag);
            double groundY = collider == null ? Double.NaN : collider.smoothGroundY(wx + target.x, wz + target.z,
                    wy + palm.y);
            if (Double.isFinite(groundY))
                target.y = Math.max(target.y, (float) (groundY - wy) + .94f);
            // On a low pass roll the bead forward rather than pinning it inside the talons.
            float clearance = palm.distance(target);
            if (clearance < 1.62f) {
                float forward = target.sub(palm).dot(headFwd);
                float beadReach = (float) Math.sqrt(1.62f * 1.62f - clearance * clearance + forward * forward);
                target.add(palm).fma(beadReach - forward, headFwd);
                if (Double.isFinite(groundY))
                    target.y = Math.max(target.y, (float) (groundY - wy) + .94f);
            }
            pos[PEARL].set(target).sub(spin);
            // Resolve the residual when the jaw itself opens or the head
            // pitches sharply. Work in jaw space so spin cannot orbit the bead.
            Quaternionf invJaw = scQ1.set(rot[0]).conjugate();
            Vector3f bead = scV4.set(localPivot[PEARL]).rotate(rot[PEARL]).add(pos[PEARL])
                    .sub(pos[0]).rotate(invJaw);
            Vector3f clear = scV5.set(bead);
            for (int j = 0; j < beard.length; j++) {
                float d = clear.distance(beard[j]);
                if (d < pearlClearance[j] && d > 1e-5f)
                    clear.sub(beard[j]).mul(pearlClearance[j] / d).add(beard[j]);
            }
            pos[PEARL].add(clear.sub(bead).rotate(rot[0]));
            clearWhiskers(pos, rot, bead.set(localPivot[PEARL]).rotate(rot[PEARL]).add(pos[PEARL]));
        }

        f.old = f.pose;
        f.pose = targetPose;
        if (f.old == null || f.velOld == null) {
            f.old = f.pose;
            f.velOld = new Vector3f[PARTS];
            f.velNew = new Vector3f[PARTS];
            for (int i = 0; i < PARTS; i++) {
                f.velOld[i] = new Vector3f();
                f.velNew[i] = new Vector3f();
            }
        } else {
            for (int i = 0; i < PARTS; i++)
                f.velOld[i].set(f.velNew[i]);
            f.updatePoseVel();
        }
    }
}
