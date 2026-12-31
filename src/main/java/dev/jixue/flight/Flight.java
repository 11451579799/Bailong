package dev.jixue.flight;

import static dev.jixue.math.Easing.smooth;
import static dev.jixue.math.Easing.smoother;

import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.CombatMechanics;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Client spine & motion solver. Three fixed substeps per game tick. Rendering only interpolates snapshots. */
public final class Flight {
    public static final int PARTS, LINKS, N;
    public static final int[] attach, segment;
    public static final float[] length, arc;
    public static final float[] BODY_RAD, WORLD_RAD, INV_MASS;

    static final MotionTrack tracks;
    static final Quaternionf NEUTRAL_HEAD;
    static final Vector3f[] localPivot;
    static final Vector3f[] shoulder = new Vector3f[4];
    static final Quaternionf[] palmInverse = new Quaternionf[4];
    static final Vector3f[] beard;
    public static final Vector3f SEAL, SEAL_X, SEAL_Y, SEAL_Z;
    public static final Vector3f[][] HORNS = new Vector3f[2][5], LOCKS = new Vector3f[2][12], WHISKERS = new Vector3f[2][7];
    static final float[] pearlClearance;
    public static final int HEAD, PEARL, TRAIN, TIP;
    static final Vector3f SKULL_FORWARD, SKULL_UP;
    public static final float SIZE = 1.85f, ITEM_SCALE = 5.82f * SIZE;
    public static final float RENDER_Y_OFFSET = 1.68f * SIZE;
    static final float SUB_DT = 1f / 3f; // 60Hz simulation step in 20Hz tick units
    public static final int ROARING = 3;
    public static final float HEAD_SIZE, CROWN_HEIGHT;

    // The authored rig solves in its own units. Convert once at the world and mesh boundaries.
    public static final float STANDARD = 1.25f, ASCENDED = 1.55f, HEAD_FACTOR = 1.08f;
    final float scale;

    Flight() {
        this(1);
    }

    public Flight(float scale) {
        this.scale = scale;
    }

    public static float encounterScale(boolean ascended) {
        return ascended ? ASCENDED : STANDARD;
    }

    record Pose(Vector3f[] p, Quaternionf[] r, float scale) {
        Pose(Vector3f[] p, Quaternionf[] r) {
            this(p, r, 1f);
        }

        float meshScale(int part) {
            return Flight.meshScale(scale, part);
        }
    }

    static float meshScale(float scale, int part) {
        if (scale == 1)
            return 1;
        if (part == HEAD || part == 0 || part == PEARL)
            return scale * HEAD_FACTOR;
        if (part <= 6 || part >= TRAIN && part <= TIP)
            return scale * 1.16f;
        return part < 23 ? scale * 1.04f : scale;
    }

    public record PartSpec(String name, int link, float width, float height, float damageScale, float stanceScale,
            boolean weakpoint) {
        PartSpec resized(float ratio) {
            return new PartSpec(name, link, width * ratio, height * ratio, damageScale, stanceScale, weakpoint);
        }
    }

    // 16 parts along the 46.2-block spine (2x Ender Dragon's 8 parts):
    // weakpoints at snout & skull take 100% damage/stance; neck/chest/body/tail taper cleanly.
    static PartSpec[] partSpecs(float headRatio, float[] girth) {
        PartSpec[] parts = {
                new PartSpec("snout", -1, 2.45f, 2.15f, 1.00f, 1.00f, true),
                new PartSpec("skull", -2, 2.95f, 2.65f, 1.00f, 1.00f, true),
                new PartSpec("neck1", 4, 2.40f, 2.30f, 0.75f, 0.75f, false),
                new PartSpec("neck2", 9, 2.55f, 2.40f, 0.65f, 0.65f, false),
                new PartSpec("chest", 15, 2.80f, 2.60f, 0.60f, 0.55f, false),
                new PartSpec("forebody", 21, 2.60f, 2.45f, 0.55f, 0.50f, false),
                new PartSpec("midbody1", 27, 2.60f, 2.45f, 0.50f, 0.45f, false),
                new PartSpec("midbody2", 33, 2.55f, 2.40f, 0.50f, 0.45f, false),
                new PartSpec("midbody3", 39, 2.45f, 2.30f, 0.45f, 0.40f, false),
                new PartSpec("waist", 45, 2.35f, 2.20f, 0.45f, 0.40f, false),
                new PartSpec("pelvis", 51, 2.45f, 2.30f, 0.45f, 0.40f, false),
                new PartSpec("tail1", 57, 2.25f, 2.05f, 0.40f, 0.35f, false),
                new PartSpec("tail2", 63, 2.20f, 1.95f, 0.35f, 0.30f, false),
                new PartSpec("tail3", 69, 2.15f, 1.90f, 0.35f, 0.30f, false),
                new PartSpec("tail4", 75, 2.10f, 1.85f, 0.35f, 0.30f, false),
                new PartSpec("tail_tip", 81, 2.05f, 1.80f, 0.35f, 0.30f, false)
        };
        for (int i = 0; i < parts.length; i++) {
            int link = parts[i].link();
            parts[i] = parts[i].resized(link < 0 ? headRatio : girth[link]);
        }
        return parts;
    }

    public static final PartSpec[] PART_SPECS;
    public static final int PART_COUNT;

    public record RenderFrame(RenderPose pose, float ox, float oy, float oz, float smoothYaw, float smoothClock) {
    }

    /** Exact analytical C2 critically-damped spring (smooth acceleration & deceleration, zero overshoot). */
    static final class Spring1D {
        float val, vel;

        void reset(float v) {
            val = v;
            vel = 0f;
        }

        float step(float target, float omega, float dt) {
            if (dt <= 0f)
                return val;
            float exp = (float) Math.exp(-omega * dt);
            float x = val - target;
            float temp = (vel + omega * x) * dt;
            vel = (vel - omega * temp) * exp;
            val = target + (x + temp) * exp;
            return val;
        }

        float stepAngle(float targetDeg, float omega, float dt) {
            float err = (float) Math.IEEEremainder(targetDeg - val, 360.0);
            return step(val + err, omega, dt);
        }

        // Exact underdamped response for load-bearing motion. Keep network
        // interpolation and the action envelopes on the critical response.
        float elastic(float target, float omega, float damping, float dt) {
            if (dt <= 0f)
                return val;
            if (damping >= .999f)
                return step(target, omega, dt);
            float decay = damping * omega;
            float frequency = omega * (float) Math.sqrt(1f - damping * damping);
            float exp = (float) Math.exp(-decay * dt);
            float c = (float) Math.cos(frequency * dt), s = (float) Math.sin(frequency * dt);
            float x = val - target, v = vel;
            val = target + exp * (x * c + (v + decay * x) * s / frequency);
            vel = exp * (v * c - (decay * v + omega * omega * x) * s / frequency);
            return val;
        }
    }

    /** Double-precision 3D critically-damped spring for jitter-free world coordinates up to +/-30M. */
    static final class Spring3D {
        double x, y, z, vx, vy, vz;

        void reset(Vec3 p) {
            x = p.x;
            y = p.y;
            z = p.z;
            vx = vy = vz = 0.0;
        }

        Vec3 pos() {
            return new Vec3(x, y, z);
        }

        void step(Vec3 target, double omega, double dt) {
            if (dt <= 0.0)
                return;
            double exp = Math.exp(-omega * dt);
            double dx = x - target.x, dy = y - target.y, dz = z - target.z;
            double tx = (vx + omega * dx) * dt, ty = (vy + omega * dy) * dt, tz = (vz + omega * dz) * dt;
            vx = (vx - omega * tx) * exp;
            vy = (vy - omega * ty) * exp;
            vz = (vz - omega * tz) * exp;
            x = target.x + (dx + tx) * exp;
            y = target.y + (dy + ty) * exp;
            z = target.z + (dz + tz) * exp;
        }
    }


    static Vector3f read(DataInputStream in) throws IOException {
        return new Vector3f(in.readFloat(), in.readFloat(), in.readFloat());
    }

    static {
        try (var in = new DataInputStream(new BufferedInputStream(Flight.class.getResourceAsStream("/dev/jixue/flight.bin")))) {
            PARTS = in.readInt();
            LINKS = in.readInt();
            N = in.readInt();
            if (PARTS < 24 || PARTS > 200 || LINKS != 88 || N != 100)
                throw new IOException("Invalid flight rig");
            attach = new int[PARTS];
            for (int i = 0; i < PARTS; i++)
                attach[i] = in.readInt();
            segment = new int[LINKS];
            for (int i = 0; i < LINKS; i++)
                segment[i] = in.readInt();
            length = new float[LINKS];
            arc = new float[LINKS];
            var last = read(in).mul(SIZE);
            for (int i = 1; i < LINKS; i++) {
                var p = read(in).mul(SIZE);
                length[i] = last.distance(p);
                arc[i] = arc[i - 1] + length[i];
                last = p;
            }
            // The same cross sections that place the scales in Blender size the
            // collision spheres and the 16 independently damageable parts.
            if (in.readInt() != 0x464f524d)
                throw new IOException("Missing FORM profile in flight.bin");
            float headRatio = in.readFloat();
            if (!(headRatio > 0 && headRatio <= 2))
                throw new IOException("Invalid head size");
            HEAD_SIZE = SIZE * headRatio;
            float[] girth = new float[LINKS];
            BODY_RAD = new float[LINKS];
            WORLD_RAD = new float[LINKS];
            INV_MASS = new float[LINKS];
            for (int i = 0; i < LINKS; i++) {
                float r = in.readFloat() * SIZE;
                girth[i] = in.readFloat();
                if (!(r > 0 && r <= 4 && girth[i] > 0 && girth[i] <= 2))
                    throw new IOException("Invalid ring " + i);
                BODY_RAD[i] = i == 0 ? 0.85f * HEAD_SIZE : (i >= LINKS - 3 ? Math.max(r, 0.28f * SIZE) : r);
                WORLD_RAD[i] = i == 0 ? 0.88f * HEAD_SIZE : Math.max(0.44f * SIZE, r + 0.20f * SIZE);
            }
            PART_SPECS = partSpecs(headRatio, girth);
            PART_COUNT = PART_SPECS.length;
            INV_MASS[0] = 0f;
            for (int i = 1; i < LINKS; i++) {
                float rel = BODY_RAD[1] / Math.max(0.15f, BODY_RAD[i]);
                INV_MASS[i] = Math.clamp((float) Math.pow(rel, 1.25), 0.65f, 2.25f);
            }
            tracks = new MotionTrack(in, N, LINKS, PARTS, SIZE);
            localPivot = new Vector3f[PARTS];
            for (int i = 0; i < PARTS; i++)
                localPivot[i] = tracks.bindPivot(i);
            HEAD = in.readInt();
            int sockets = in.readInt();
            if (HEAD != PARTS - 1 || sockets != 7)
                throw new IOException("Invalid head rig");
            var neutral = tracks.new Cursor();
            neutral.idle(0);
            NEUTRAL_HEAD = neutral.rotationInto(segment[0], new Quaternionf()).conjugate()
                    .mul(neutral.rotationInto(HEAD, new Quaternionf()));
            SKULL_FORWARD = read(in);
            SKULL_UP = read(in);
            localPivot[HEAD] = read(in).mul(SIZE);
            for (int i = 0; i < sockets; i++)
                localPivot[in.readInt()] = read(in).mul(SIZE);
            float antlerLength = in.readFloat();
            if (!(antlerLength > 0 && antlerLength <= 2))
                throw new IOException("Invalid antler length");
            CROWN_HEIGHT = 1.35f * HEAD_SIZE * antlerLength;
            if (in.readInt() != 0x50415753)
                throw new IOException("Missing paw frames");
            for (int leg = 0; leg < 4; leg++) {
                localPivot[8 + 4 * leg] = read(in).mul(SIZE);
                palmInverse[leg] = new Quaternionf().setFromNormalized(
                        new Matrix3f(read(in), read(in), read(in))).normalize().conjugate();
            }
            PEARL = HEAD - 1;
            TIP = PEARL - 1;
            TRAIN = TIP - 3;
            if (TRAIN != segment[LINKS - 1] + 1)
                throw new IOException("Invalid tail layout");
            localPivot[PEARL] = read(in).mul(SIZE);
            int guards = in.readInt();
            if (guards < 1 || guards > 64)
                throw new IOException("Invalid chin guard count");
            beard = new Vector3f[guards];
            pearlClearance = new float[guards];
            for (int i = 0; i < guards; i++) {
                beard[i] = read(in).mul(SIZE);
                pearlClearance[i] = in.readFloat() * SIZE;
            }
            if (in.readInt() != 0x5441494c)
                throw new IOException("Missing tail sockets");
            Vector3f root = read(in).mul(SIZE);
            for (int i = TRAIN; i < TIP; i++)
                localPivot[i] = root;
            localPivot[TIP] = read(in).mul(SIZE);
            if (in.readInt() != 0x4c454753)
                throw new IOException("Missing limb sockets");
            for (int leg = 0; leg < 4; leg++) {
                shoulder[leg] = read(in).mul(SIZE);
                localPivot[9 + 4 * leg] = read(in).mul(SIZE);
                localPivot[10 + 4 * leg] = read(in).mul(SIZE);
            }
            if (in.readInt() != 0x43554553)
                throw new IOException("Missing crown sockets");
            SEAL = read(in).mul(SIZE);
            SEAL_X = read(in);
            SEAL_Y = read(in);
            SEAL_Z = read(in);
            for (int side = 0; side < 2; side++) {
                for (var row : new Vector3f[][] { HORNS[side], LOCKS[side], WHISKERS[side] })
                    for (int j = 0; j < row.length; j++)
                        row[j] = read(in).mul(SIZE);
            }
            if (in.read() != -1)
                throw new IOException("Extra data after crown sockets");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    static float selfMinDist(int i, int j) {
        return (BODY_RAD[i] + BODY_RAD[j]) * 1.14f + 0.10f;
    }

    final Vec3[] trace = new Vec3[640];
    int count, first, measured;
    private float travelLength;
    Vec3 last, lastStepOrigin, oldOrigin, poseOrigin, lastSubRawPos;
    private float lastStepHeading, lastSubRawYaw;
    final Vector3f smoothVel = new Vector3f();
    final Vector3f prevSmoothVel = new Vector3f();
    final Vector3f smoothAccel = new Vector3f();
    Vector3f[] now, linkVel;
    Quaternionf[] bend;
    Vector3f lastNeckExit = new Vector3f(0, 0, -1), lastHeadFwd = new Vector3f(0, 0, 1),
            lastHeadUp = new Vector3f(0, 1, 0);
    private AABB cachedBounds = new AABB(0, 0, 0, 0, 0, 0);
    private Vec3 solvedRoot = Vec3.ZERO;
    private int serverSimulatedTick = Integer.MIN_VALUE;
    private Vec3 lastServerPos = Vec3.ZERO;
    final Vector3f[] bufNextA = newVecArr(), bufNextB = newVecArr();
    final Vector3f[] bufQuiet = newVecArr(), bufWhip = newVecArr(), bufRest = newVecArr(),
            bufDirs = new Vector3f[LINKS], bufDirPool = newVecArr(), bufSamples = newVecArr(), bufRaw = newVecArr();
    final Vector3f sStepDir = new Vector3f(), sTHat = new Vector3f(), sVel = new Vector3f(),
            sVPar = new Vector3f(), sVPerp = new Vector3f(), sPred = new Vector3f(), sDelta = new Vector3f(),
            sRawVel = new Vector3f(), sDiffTmp = new Vector3f(), interpPivot = new Vector3f();
    private Vector3f[] startVelScratch;
    static Vector3f[] newVecArr() {
        return vectors(LINKS);
    }

    static Vector3f[] vectors(int size) {
        Vector3f[] a = new Vector3f[size];
        java.util.Arrays.setAll(a, i -> new Vector3f());
        return a;
    }

    static Quaternionf[] rotations(int size) {
        Quaternionf[] a = new Quaternionf[size];
        java.util.Arrays.setAll(a, i -> new Quaternionf());
        return a;
    }

    // Private to the client solver. Never return these arrays as a rendered pose.
    static final class RingBuffers {
        final Vector3f[] tangents = newVecArr();
        final Quaternionf[] turns = rotations(LINKS);
        final Quaternionf[] smoothed = rotations(LINKS);
        final Quaternionf[] rings = rotations(LINKS);
    }

    RingBuffers ringBuffers;

    // World-space tangents persist through braking. Speed drives the swim and
    // bank, never the choice between a flying spine and a folded idle mesh.
    final Vector3f[] course = newVecArr();
    final float[] sweepFrom = new float[LINKS];
    int sweepHand = 1;
    boolean sweepRecovering;
    // Sample slightly ahead on bends so the chest rounds a corner instead of
    // folding over it. Restore the physical segment scale in the guide.
    static final float TRAIL_SCALE = .89f;
    final Spring1D followSpring = new Spring1D();
    final Vector3f courseTarget = new Vector3f(), sweepDir = new Vector3f();
    final Spring1D driveSpring = new Spring1D();
    final Spring1D yawSpring = new Spring1D();
    final Spring1D bankSpring = new Spring1D();
    final Spring1D pitchSpring = new Spring1D();
    final Spring1D castSpring = new Spring1D();
    final Spring1D foreLoad = new Spring1D(), hindLoad = new Spring1D();
    final Spring1D limbTuckSpring = new Spring1D();
    final Spring1D jawSpring = new Spring1D();
    final Spring1D lookSpring = new Spring1D(), nodSpring = new Spring1D(), tiltSpring = new Spring1D();
    float aimYaw;
    final BodyFlow body = new BodyFlow();
    Vec3 watchedEye;
    final Spring1D windSpring = new Spring1D();
    final Spring1D staggerSpring = new Spring1D();
    final Spring1D neckLowering = new Spring1D();
    final Spring1D roarSpring = new Spring1D();
    final Spring1D ceremonySpring = new Spring1D();
    final Spring1D[] strides = { new Spring1D(), new Spring1D(), new Spring1D(), new Spring1D() };
    final float[] tailFlex = new float[LINKS];
    float tailArc, tailRate;
    float headClearance = 10f, flinchAge = 10f, flinchSign = 1f;
    private int lastHurtTime;
    static final int PEARL_PALM = 16;
    final Vector3f pearlFollow = new Vector3f();
    boolean pearlReady;
    final Vector3f pearlLag = new Vector3f();
    final Spring1D pearlX = new Spring1D(), pearlY = new Spring1D(), pearlZ = new Spring1D();
    final Vector3f[] lastRingUp = new Vector3f[LINKS];
    {
        for (int i = 0; i < LINKS; i++)
            lastRingUp[i] = new Vector3f(0, 1, 0);
    }
    float flutterPhase;
    Quaternionf maneFollow, whiskerFollow;
    final Quaternionf[] fanFollow = new Quaternionf[TIP - TRAIN + 1];

    // Damped absolute orientation, converted back to a small world-space
    // offset. Clamp angular lag even after a sharp about-face.
    static Quaternionf follow(Quaternionf previous, Quaternionf target, float rate, float maxAngle, float dt,
            Quaternionf out) {
        previous.slerp(target, 1f - (float) Math.exp(-rate * dt)).normalize();
        float angle = 2f * (float) Math.acos(Math.min(1f, Math.abs(previous.dot(target))));
        if (angle > maxAngle)
            previous.slerp(target, 1f - maxAngle / angle).normalize();
        return out.set(previous).div(target).normalize();
    }

    final Spring3D visualRoot = new Spring3D();
    private final Spring1D visualYaw = new Spring1D();

    private SilkFlow silkFlow;

    private final class Shot {
        final float[] silk = new float[SilkFlow.SIZE];
        final Vector3f[] centers = vectors(PARTS);
        final Vector3f[] velocity = vectors(PARTS);
        final Vector3f[] tangent = vectors(PARTS);
        Vector3f[] midOffset;
        boolean refit;
        final Quaternionf[] rotations = rotations(PARTS);
        double vx, vy, vz;
        Vec3 origin;
        float yaw, clock;

        void capture(Vec3 origin, float yaw, float clock, Pose pose, Shot previous) {
            refit = false;
            this.origin = origin;
            this.yaw = yaw;
            this.clock = clock;
            vx = previous == null ? 0 : origin.x - previous.origin.x;
            vy = previous == null ? 0 : origin.y - previous.origin.y;
            vz = previous == null ? 0 : origin.z - previous.origin.z;
            for (int i = 0; i < PARTS; i++) {
                rotations[i].set(pose.r[i]);
                centers[i].set(localPivot[i]).rotate(rotations[i]).add(pose.p[i]);
            }
            if (silkFlow == null)
                silkFlow = new SilkFlow();
            if (previous != null)
                silkFlow.advance(previous.rotations, rotations, smoothAccel, smoothVel);
            silkFlow.snapshot(silk);
            fitFold(centers);
            for (int i = 0; i < PARTS; i++) {
                if (previous == null)
                    velocity[i].zero();
                else
                    velocity[i].set(centers[i]).sub(previous.centers[i]);
                // Use a single shared slope at both ends of adjacent Hermite spans.
                // Only the current tick's interior knots can use lookahead.
                tangent[i].set(velocity[i]);
            }
        }
    }

    SpineImpact impact, fadingImpact;

    public void impact(int event) {
        SpineImpact reuse = fadingImpact;
        fadingImpact = impact;
        impact = reuse == null ? new SpineImpact() : reuse;
        impact.begin(simulatedTick, event);
    }

    private final Shot[] shots = new Shot[4];
    private int simulatedTick = Integer.MIN_VALUE;
    private float sampledPartial = -1;
    private RenderFrame lastRenderResult;
    private Pose interpolationScratch;

    final Spring1D cadence = new Spring1D();
    float swimPhase, quietPhase, lastSwimMul = 1f;

    float lastSwimSpeedMul() {
        return lastSwimMul;
    }

    float localClock = -500f, prevLocalClock = -500f, windTotal = 40f;
    int lastCastId;
    float transitionAge, launchAge;
    final Vector3f[] entryDir = newVecArr();
    float floor = -1e4f;
    float flightPlane = Float.NEGATIVE_INFINITY;
    boolean duel, lowPass;
    int collapseTicks, staggerTicks;
    float[] fallTurns;
    private String appliedLanding = "";
    float[] restingDrop;
    static final int[] CONTACT_LINKS = { 0, 9, 20, 32, 45, 58, 71, 83 };
    private int nextContact, contactTick;
    private List<Touchdown> landings = List.of();

    public record Touchdown(int tick, int link, Vec3 ground, Vec3 side, float radius) {}

    public List<Touchdown> landings() {
        return landings;
    }

    // Contact is measured from the solved spine, once per tick on each side.
    // Skip a section suspended across a gap instead of throwing snow in the air.
    Touchdown touchdown(FlightCollider.Collider ground) {
        if (collapseTicks <= 0 || collapseTicks > 112 || nextContact >= CONTACT_LINKS.length
                || collapseTicks < contactTick || now == null || ground == null)
            return null;
        int link = CONTACT_LINKS[nextContact];
        Vec3 point = worldLink(solvedRoot, link);
        double y = ground.smoothGroundY(point.x / scale, point.z / scale, point.y / scale) * scale;
        float radius = WORLD_RAD[link] * scale;
        double gap = point.y - radius - y;
        if (!Double.isFinite(y) || gap < -.45 || gap > .72) {
            if (collapseTicks >= Math.max(28, contactTick + 7)) {
                nextContact++;
                contactTick = collapseTicks + 3;
            }
            return null;
        }
        Vec3 along = worldLink(solvedRoot, link + 3).subtract(worldLink(solvedRoot, link - 3));
        Vec3 side = new Vec3(along.z, 0, -along.x).normalize();
        Touchdown hit = new Touchdown(collapseTicks, link, new Vec3(point.x, y, point.z), side, radius);
        nextContact++;
        contactTick = collapseTicks + (link < 20 ? 5 : 6);
        // Rendering may still be using the last snapshot.
        var events = new ArrayList<>(landings);
        events.add(hit);
        landings = List.copyOf(events);
        return hit;
    }

    void support(float worldY) {
        flightPlane = worldY / scale;
    }

    void duel(boolean active) {
        duel = active;
    }

    void collapse(int ticks) {
        if (ticks == 0 && collapseTicks == 0)
            return;
        collapseTicks = ticks;
        if (ticks == 0) {
            fallTurns = null;
            appliedLanding = "";
            restingDrop = null;
            landings = List.of();
            nextContact = contactTick = 0;
        } else if (restingDrop == null) {
            restingDrop = new float[LINKS];
        }
    }

    // The client runs three solver steps per tick and can see a different
    // bend at the instant of death. Agree on the fall direction before impact.
    public String landingData() {
        if (fallTurns == null)
            return "";
        var bytes = java.nio.ByteBuffer.allocate(LINKS * Float.BYTES);
        bytes.asFloatBuffer().put(fallTurns);
        return java.util.Base64.getEncoder().encodeToString(bytes.array());
    }

    void applyLanding(String data) {
        if (data.isEmpty() || data.equals(appliedLanding))
            return;
        appliedLanding = data;
        if (data.length() != 4 * ((LINKS * Float.BYTES + 2) / 3))
            return;
        try {
            byte[] bytes = java.util.Base64.getDecoder().decode(data);
            if (bytes.length != LINKS * Float.BYTES)
                return;
            float[] turns = new float[LINKS];
            java.nio.ByteBuffer.wrap(bytes).asFloatBuffer().get(turns);
            for (float turn : turns)
                if (!Float.isFinite(turn))
                    return;
            fallTurns = turns;
        } catch (IllegalArgumentException ignored) {
            // Keep the locally computed direction when loading damaged data.
        }
    }

    public static float courtYaw(Vec3 offset, float heading) {
        if (offset.horizontalDistanceSqr() < 4)
            return heading;
        float tangent = (float) Math.toDegrees(Math.atan2(offset.z, offset.x));
        return Math.abs(Math.IEEEremainder(tangent - heading, 360)) <= 90 ? tangent : tangent + 180;
    }

    // Integrate the measured links rather than spacing them by index. The
    // waist stays inside the four turrets and the last turn clears the head.
    public void courtCourse(Vec3 offset, float yaw, Vec3 witness) {
        fallTurns = new float[LINKS];
        double x = offset.x, z = offset.z, turn = Math.toRadians(yaw);
        double hand = x * Math.cos(turn) + z * Math.sin(turn) > 0 ? -1 : 1;
        double distance = witness.horizontalDistance();
        for (int i = 1; i < LINKS; i++) {
            double radius = Math.hypot(x, z);
            double target = 10.2 + 2.1 * smooth((arc[i] / arc[LINKS - 1] - .68f) / .32f);
            if (radius > 1) {
                // Start the bend before reaching the winning player. Make
                // room on their side without pushing the far side off court.
                if (distance > 2 && distance < 17) {
                    double aheadX = x + Math.sin(turn) * 3, aheadZ = z - Math.cos(turn) * 3;
                    double facing = (witness.x * aheadX + witness.z * aheadZ)
                            / (distance * Math.max(1, Math.hypot(aheadX, aheadZ)));
                    double ease = smooth((float) ((facing - .25) / .67));
                    double lane = distance < 9 ? Math.max(target, Math.min(12.5, distance + 5.6))
                            : Math.min(target, Math.max(6.3, distance - 5.4));
                    target += (lane - target) * ease;
                }
                double out = Math.clamp(.29 * (target - radius), -.85, 1.15);
                double wanted = Math.atan2(out * x - hand * z, -out * z - hand * x);
                turn += Math.clamp(Math.IEEEremainder(wanted - turn, 2 * Math.PI), -.16, .16);
            }
            fallTurns[i] = (float) turn;
            x += length[i] * scale * Math.sin(turn);
            z -= length[i] * scale * Math.cos(turn);
        }
    }

    // Preserve the heading of each bend as weight transfers to the ground. A
    // vertical dive has no reliable horizontal tangent, so carry the preceding
    // bend through that section instead of folding the neck back on itself.
    static float[] landingCourse(Vector3f[] joints, float yaw) {
        float[] turns = new float[LINKS];
        // Back from the skull is (sin(yaw), -cos(yaw)), even on a vertical dive.
        float turn = yaw;
        for (int i = 1; i < LINKS; i++) {
            int a = Math.max(0, i - 4), b = Math.min(LINKS - 1, i + 4);
            float x = joints[b].x - joints[a].x, z = joints[b].z - joints[a].z;
            if (x * x + z * z > .025f * (b - a) * (b - a)) {
                float diff = (float) Math.IEEEremainder(Math.atan2(x, -z) - turn, 2 * Math.PI);
                turn += Math.clamp(diff, -.105f, .105f);
            }
            turns[i] = turn;
        }
        return turns;
    }
    private FlightCollider.LevelCollider cachedCollider;
    private Level cachedLevel;
    FlightHost serverHost;
    Pose old, pose;
    Pose[] poseRing;
    int poseRingIdx;
    Vector3f[] velOld, velNew;

    static float chestWeight(int i) {
        return smooth((i - 10f) / 6f) * smooth((35f - i) / 7f);
    }

    static float waistWeight(int i) {
        return smooth((i - 26f) / 6f) * smooth((52f - i) / 6f);
    }

    static float easeIn(float a) {
        a = Math.clamp(a, 0f, 1f);
        return a * a;
    }

    static float pulseBell(float t, float peak, float rise, float fall) {
        if (t < peak - rise || t > peak + fall)
            return 0f;
        if (t <= peak)
            return easeIn(1f - (peak - t) / Math.max(0.01f, rise));
        return (float) Math.pow(1f - (t - peak) / Math.max(0.01f, fall), 1.8);
    }

    static float tuckWindow(float clock, float start, float peak, float end) {
        return smoother((clock - start) / (peak - start)) * smoother((end - clock) / (end - peak));
    }

    // Shared with the flight controller. Hold the compressed bow for the last
    // six ticks and spring free over the first three ticks of the lunge.
    public static float coil(float clock) {
        return smoother((clock + 14f) / 8f) * smoother(1f - clock / 3f);
    }

    static float clawBeat(float time) {
        // Lead the hit by the shoulder spring's response time.
        return smoother((time + 13f) / 7f) * smoother((-time - 1f) / 3f)
                - .38f * smoother((time + 4f) / 3f) * smoother((6f - time) / 6f);
    }

    static float bite(float time) {
        return .61f * tuckWindow(time, -3f, 1.5f, 9f) + .12f * tuckWindow(time, 8f, 11f, 15f);
    }

    // Underdamped lateral inertia, integrated identically at 20 and 60 Hz.
    // The tail crosses its rest line once the turn or strike stops driving it.
    void swingTail(float load, float dt) {
        float d = tailArc - load;
        float e = (float) Math.exp(-.095f * dt), c = (float) Math.cos(.31f * dt), s = (float) Math.sin(.31f * dt);
        tailArc = load + e * (d * c + (tailRate + .095f * d) * s / .31f);
        tailRate = e * (tailRate * c - (.095f * tailRate + (.31f * .31f + .095f * .095f) * d) * s / .31f);
    }

    void hurtTime(int ticks) {
        if (ticks > lastHurtTime && flinchAge >= 8f) {
            flinchAge = 0f;
            flinchSign = -flinchSign;
        }
        lastHurtTime = ticks;
    }

    static Vector3f diff(Vector3f a, Vector3f b) {
        return new Vector3f(a).sub(b);
    }

    // Keep the skull at ring 01 and its seven child joints at their authored
    // sockets even between substeps, when independent position lerps would slip.
    static void bindHead(Vector3f[] p, Quaternionf[] r, Vector3f tmp) {
        int neck = segment[0];
        p[HEAD].set(localPivot[HEAD]).rotate(r[neck]).add(p[neck])
                .sub(tmp.set(localPivot[HEAD]).rotate(r[HEAD]));
        for (int i = 0; i <= 6; i++) {
            p[i].set(localPivot[i]).rotate(r[HEAD]).add(p[HEAD])
                    .sub(tmp.set(localPivot[i]).rotate(r[i]));
        }
    }

    // Re-seat the train after interpolation too. Its tip shares the
    // moving knot on the central shaft, not the centre of the last ring.
    static void bindTrain(Vector3f[] p, Quaternionf[] r, Vector3f tmp) {
        for (int i = TRAIN; i <= TIP; i++) {
            int parent = i == TIP ? TRAIN : segment[LINKS - 1];
            p[i].set(localPivot[i]).rotate(r[parent]).add(p[parent])
                    .sub(tmp.set(localPivot[i]).rotate(r[i]));
        }
    }

    public static org.joml.Vector3fc pivotRef(int part) {
        return localPivot[part];
    }

    public static Vector3f pearlPivotRef() {
        return localPivot[PEARL];
    }

    public static Vector3f joint(RenderPose pose, int parent, int joint) {
        return new Vector3f(localPivot[joint]).rotate(pose.rotation(parent)).mul(pose.meshScale(parent))
                .add(pose.x(parent), pose.y(parent), pose.z(parent));
    }

    public static Vector3f skullForward(RenderPose pose) {
        return new Vector3f(SKULL_FORWARD).rotate(pose.rotation(HEAD)).normalize();
    }

    public static Vector3f skullUp(RenderPose pose) {
        return new Vector3f(SKULL_UP).rotate(pose.rotation(HEAD)).normalize();
    }

    // long.py: 23 units from HINGE, midway between the palate (6.5°)
    // and the animated chin (6.5° + 12.7° before it opens).
    public static Vector3f breathOrigin(RenderPose pose) {
        float reach = 23 * 1.114f * .164f * 5.82f / 16 * HEAD_SIZE * pose.meshScale(HEAD);
        var upper = new Vector3f(SKULL_FORWARD).mul(.99357f).fma(-.11320f, SKULL_UP).rotate(pose.rotation(HEAD));
        var lower = new Vector3f(SKULL_FORWARD).mul(.94438f).fma(-.32887f, SKULL_UP).rotate(pose.rotation(0));
        return joint(pose, HEAD, 0).fma(.5f * reach, upper.add(lower));
    }

    static Vector3f joint(Pose pose, int parent, int joint) {
        return new Vector3f(localPivot[joint]).rotate(pose.r[parent]).mul(pose.meshScale(parent)).add(pose.p[parent]);
    }

    static Vector3f skullForward(Pose pose) {
        return new Vector3f(SKULL_FORWARD).rotate(pose.r[HEAD]).normalize();
    }

    static Vector3f skullUp(Pose pose) {
        return new Vector3f(SKULL_UP).rotate(pose.r[HEAD]).normalize();
    }

    // Reach with the nearer forelimb. Rotate the elbow and shoulder, preserving all bone lengths.
    void bracePalm(Vector3f[] p, Quaternionf[] r, double x, double y, double z) {
        if (footing == null || brace <= 0)
            return;
        Vector3f target = new Vector3f((float) (footing.x - x), (float) (footing.y - y) + .56f,
                (float) (footing.z - z));
        Vector3f foot = new Vector3f(), hinge = new Vector3f(), goal = new Vector3f();
        if (plantedLeg < 0) {
            float a = foot.set(localPivot[8]).rotate(r[8]).add(p[8]).distanceSquared(target);
            float b = foot.set(localPivot[16]).rotate(r[16]).add(p[16]).distanceSquared(target);
            plantedLeg = a < b ? 0 : 2;
        }
        int root = 7 + 4 * plantedLeg, palm = root + 1;
        Quaternionf delta = new Quaternionf();
        for (int step = 0; step < 6; step++) {
            boolean elbow = (step & 1) == 0;
            int joint = elbow ? root + 2 : root;
            hinge.set(elbow ? localPivot[joint] : shoulder[plantedLeg]).rotate(r[joint]).add(p[joint]);
            foot.set(localPivot[palm]).rotate(r[palm]).add(p[palm]).sub(hinge);
            goal.set(target).sub(hinge);
            if (foot.lengthSquared() < 1e-5f || goal.lengthSquared() < 1e-5f)
                break;
            float angle = Math.min(foot.angle(goal), elbow ? .23f : .28f);
            foot.cross(goal);
            if (foot.lengthSquared() < 1e-6f)
                continue;
            delta.rotationAxis(angle * brace, foot.normalize());
            for (int part = elbow ? palm : root; part <= root + 3; part++)
                rotatePartAround(p, r, part, hinge, delta);
        }
    }

    static void rotatePartAround(Vector3f[] pos, Quaternionf[] rot, int idx, Vector3f pivot, Quaternionf q) {
        pos[idx].sub(pivot).rotate(q).add(pivot);
        rot[idx].premul(q).normalize();
    }

    // Flex at the palm socket. The talons keep their spread as the forearm
    // banks. Fade out horizon compensation as the flight path goes vertical.
    // Probe the moving line in its own frame. The forehead, jaw and
    // pearl keep their pose. Only a whisker close to the halo yields.
    static void clearWhiskers(Vector3f[] p, Quaternionf[] r, Vector3f bead) {
        float margin = 10.65f * .164f * ITEM_SCALE / 16;
        Vector3f ray = new Vector3f(), toward = new Vector3f(), near = new Vector3f(), axis = new Vector3f();
        for (int side = 0; side < 2; side++) {
            int i = 5 + side;
            Vector3f base = localPivot[i];
            Vector3f local = diff(bead, p[i]).rotate(new Quaternionf(r[i]).conjugate());
            float best = margin * margin;
            Vector3f a = base;
            for (Vector3f b : WHISKERS[side]) {
                ray.set(b).sub(a);
                float t = Math.clamp(toward.set(local).sub(a).dot(ray) / ray.lengthSquared(), 0f, 1f);
                float d = ray.mul(t).add(a).distanceSquared(local);
                if (d < best) {
                    best = d;
                    near.set(ray);
                }
                a = b;
            }
            if (best >= margin * margin)
                continue;
            ray.set(near).sub(base);
            toward.set(local).sub(base).cross(ray, axis);
            if (axis.lengthSquared() < 1e-9f || ray.lengthSquared() < 1e-6f)
                continue;
            float angle = Math.min(.28f, 1.12f * (margin - (float) Math.sqrt(best)) / ray.length());
            Vector3f fixed = new Vector3f(base).rotate(r[i]).add(p[i]);
            r[i].rotateAxis(angle, axis.normalize()).normalize();
            p[i].set(fixed).sub(ray.set(base).rotate(r[i]));
        }
    }

    static void flexPalm(Vector3f[] p, Quaternionf[] r, int leg, Vector3f back, Vector3f lateral,
            float side, float pitch, float weight,
            Vector3f sUp, Vector3f sSky, Vector3f sZ, Vector3f sCenter, Vector3f sTmp,
            Matrix3f sMat, Quaternionf sPose) {
        int i = 8 + 4 * leg;
        if (weight <= 0)
            return;
        sUp.set(lateral).cross(back).normalize();
        float level = 1f - smooth((Math.abs(back.y) - .72f) / .23f);
        sSky.set(0, 1, 0).fma(-back.y, back);
        if (sSky.lengthSquared() > 1e-5f && sSky.dot(sUp) > 0)
            sUp.lerp(sSky.normalize(), .88f * level * smooth(sUp.y / .5f)).normalize();
        sZ.set(back).cross(sUp).normalize();
        float slope = (float) Math.asin(Math.clamp(back.y, -1f, 1f));
        // During ascent cant the palm medially instead of pitching the
        // hooked ends past the wrist. Ease into the last few degrees.
        float flex = pitch - .94f * level * slope;
        if (flex > .74f)
            flex = .74f + .105f * (float) Math.tanh((flex - .74f) / .105f);
        float cant = .26f + .70f * smooth((-slope + .115f) / .54f);
        // In a nose-down dive, turn the three digits toward the keel.
        // Roll about the knuckle line only as far as the wrist can follow.
        float dive = (leg & 1) == 0 ? smooth((back.y - .27f) / .49f) : 0f;
        sMat.set(back, sUp, sZ);
        sPose.setFromNormalized(sMat).rotateX(side * cant).rotateY(-.082f * side).rotateZ(flex);
        if (dive > 0f) {
            float y = sPose.transformPositiveY(sTmp).y;
            float zTilt = -side * sPose.transformPositiveZ(sTmp).y;
            float roll = Math.min(.84f * dive, Math.max(0f, (float) (Math.atan2(zTilt, y)
                    + Math.acos(Math.min(1., .49 / Math.hypot(y, zTilt))))));
            sPose.rotateX(-side * roll).rotateY(-side * .31f * dive);
        }
        sPose.mul(palmInverse[leg]).normalize();
        sCenter.set(localPivot[i]).rotate(r[i]).add(p[i]);
        r[i].slerp(sPose, weight).normalize();
        p[i].set(sCenter).sub(sTmp.set(localPivot[i]).rotate(r[i]));
    }

    void remember(Vec3 p, Vector3f headFwd) {
        if (count >= 2) {
            Vec3 prevBack = trace[(first + 1) % trace.length].subtract(trace[first]);
            double pb2 = prevBack.lengthSqr();
            if (pb2 > 1e-6) {
                double pbDot = (prevBack.x * headFwd.x + prevBack.y * headFwd.y + prevBack.z * headFwd.z)
                        / Math.sqrt(pb2);
                if (pbDot > 0.70) {
                    // A glance or a tight bank can face the previous sample.
                    // Continue from the actual curved body on a moving reversal.
                    if (duel && now != null && p.distanceToSqr(trace[first]) < 49) {
                        if (p.distanceToSqr(trace[first]) > .04)
                            seedTrail(p);
                        return;
                    }
                    count = 1;
                    travelLength = 0;
                    trace[first] = p;
                    return;
                }
            }
        }
        if (count > 0) {
            Vec3 mv = p.subtract(trace[first]);
            double d2 = mv.lengthSqr();
            if (d2 < .0004)
                return;
            double mvLen = Math.sqrt(d2);
            double mvDot = (mv.x * headFwd.x + mv.y * headFwd.y + mv.z * headFwd.z) / mvLen;
            if (mvDot < -0.18) {
                // Only wipe the breadcrumb history on genuine major reversal/teleport, never transient side-slip.
                if (duel && now != null && d2 <= 49 && mvLen > .65) {
                    seedTrail(p);
                } else if ((mvDot < -0.78 && mvLen > 0.65) || d2 > 49.0) {
                    count = 1;
                    travelLength = 0;
                    trace[first] = p;
                }
                return;
            }
            travelLength = Math.min(arc[LINKS - 1], travelLength + (float) mvLen);
            if (d2 > 0.12 && d2 < 64.0) {
                int steps = Math.min(8, (int) Math.ceil(mvLen / 0.22));
                Vec3 prevP = trace[first];
                for (int s = 1; s < steps; s++) {
                    double f = (double) s / steps;
                    first = (first + trace.length - 1) % trace.length;
                    trace[first] = prevP.lerp(p, f);
                    count = Math.min(count + 1, trace.length);
                }
            }
        }
        first = (first + trace.length - 1) % trace.length;
        trace[first] = p;
        count = Math.min(count + 1, trace.length);
    }

    // Smooth arc-length resampled path tangents with 5-tap binomial smoothing.
    Vector3f[] path() {
        var dirs = bufDirs;
        java.util.Arrays.fill(dirs, null);
        measured = 0;
        if (count < 2)
            return dirs;
        var samples = bufSamples;
        Vec3 base = trace[first];
        samples[0].zero();
        int maxValid = 0;
        int j = 1;
        double start = 0;
        for (int i = 1; i < LINKS && j < count; i++) {
            double target = arc[i] * TRAIL_SCALE;
            while (j < count) {
                var a = trace[(first + j - 1) % trace.length];
                var b = trace[(first + j) % trace.length];
                double len = a.distanceTo(b);
                if (len < 1e-6) {
                    j++;
                    continue;
                }
                if (start + len < target) {
                    start += len;
                    j++;
                    continue;
                }
                double frac = Math.clamp((target - start) / len, 0.0, 1.0);
                samples[i].set(
                        (float) (a.x - base.x + (b.x - a.x) * frac),
                        (float) (a.y - base.y + (b.y - a.y) * frac),
                        (float) (a.z - base.z + (b.z - a.z) * frac));
                maxValid = i;
                if (target <= travelLength)
                    measured = i;
                break;
            }
        }
        if (maxValid < 1)
            return dirs;
        var raw = bufRaw;
        for (int i = 1; i <= maxValid; i++) {
            Vector3f a = samples[Math.max(0, i - 1)];
            Vector3f b = samples[Math.min(maxValid, i + 1)];
            Vector3f d = sDiffTmp.set(b).sub(a);
            if (d.lengthSquared() < 1e-8f)
                d.set(samples[i]).sub(samples[i - 1]);
            if (d.lengthSquared() > 1e-8f)
                raw[i].set(d).normalize();
            else
                raw[i].set(0, 0, 1);
        }
        final float[] w = { 1f, 4f, 6f, 4f, 1f };
        for (int i = 1; i <= maxValid; i++) {
            Vector3f acc = sDiffTmp.zero();
            for (int k = -2; k <= 2; k++) {
                int idx = Math.clamp(i + k, 1, maxValid);
                acc.fma(w[k + 2], raw[idx]);
            }
            if (acc.lengthSquared() > 1e-8f)
                dirs[i] = bufDirPool[i].set(acc).normalize();
        }
        return dirs;
    }

    /** Fair the route over the length of the animal. A tight reversal at the
     * muzzle must not be copied as a hairpin at every joint behind it. */
    void guideCourse(Vector3f back, Vector3f[] path, int tracked, float speed, float dt) {
        course[0].set(back);
        float flowing = smooth((speed - .04f) / .34f);
        float k = 1f - (float) Math.exp(-dt * (.55f + flowing * .85f));
        float propagate = 1f - (float) Math.exp(-dt * (1.3f + flowing * .45f));
        for (int i = 1; i < LINKS; i++) {
            float u = arc[i] / arc[LINKS - 1];
            Vector3f old = course[i], want = courseTarget;
            if (i <= tracked) {
                // Smooth over physical distance, not the number of frames.
                want.set(path[i]).mul(2f).add(path[Math.max(1, i - 6)]).add(path[Math.min(i + 6, tracked)]);
                // The rear clears terrain on a shallower glide than the head.
                want.y *= (.68f + .32f * flowing) * (1f - .52f * smooth((u - .14f) / .55f));
                if (i < 14) {
                    float align = smooth((.35f - want.dot(back)) / .72f) * (1f - smooth((i - 3f) / 11f));
                    want.lerp(back, align);
                }
                if (want.lengthSquared() < 1e-5f)
                    want.set(path[i]);
                want.normalize();
            } else if (now == null) {
                want.set(back).rotateY(.32f * (float) Math.sin(6.28f * u));
            } else {
                want.set(course[i - 1]);
                // During takeoff the untravelled portion has no altitude
                // history. Let the climb flatten gradually beyond the trail
                // instead of projecting a steep ascent all the way to earth.
                if (want.y < 0f) {
                    want.y *= 1f - .085f * smooth((-want.y - .08f) / .4f);
                    want.normalize();
                }
            }
            if (now == null)
                old.set(want);
            else {
                float blend = i <= tracked ? k : propagate;
                if (old.dot(want) < -.75f) {
                    // No normalized interpolation through zero on a reversal.
                    float side = old.z * want.x - old.x * want.z;
                    if (Math.abs(old.y) > .92f)
                        old.rotateX(.095f * dt);
                    else
                        old.rotateY(Math.copySign(.095f * dt, side));
                } else
                    old.lerp(want, blend).normalize();
                // In a tight duel the old trail may cut through the new one.
                // Fair the guide, never the solved joints or their velocities.
                // Leave the six socket links free to aim during lift-off.
                if (duel && i > 6)
                    limitDirection(old, course[i - 1], .997f);
            }
        }
    }

    // Start a new trail along the solved spine after a sweep or grounded break.
    // Replaying the old path backwards would whip the tail across the arena twice.
    void seedTrail(Vec3 origin) {
        first = 0;
        count = LINKS;
        trace[0] = origin;
        for (int i = 1; i < LINKS; i++) {
            course[i].set(now[i]).sub(now[i - 1]).normalize();
            trace[i] = trace[i - 1].add(course[i].x * length[i] * TRAIL_SCALE,
                    course[i].y * length[i] * TRAIL_SCALE, course[i].z * length[i] * TRAIL_SCALE);
        }
        travelLength = arc[LINKS - 1];
    }

    float sweepGather(float clk) {
        float wind = Math.min(windTotal, 38f);
        float gather = Math.min(26f, Math.max(1f, wind - 10f));
        return smoother((clk + wind) / gather);
    }

    // Strike along a wide horizontal arc. The fan releases after the hips.
    void sweepCourse(int i, float u, float clk, float load, Vector3f dir, float yaw) {
        float release = smoother((32f - clk - 5f * (1f - u)) / 23f);
        float weight = load * smooth(u / .17f);
        if (weight <= 0f || release <= 0f)
            return;
        float through = smoother((clk + 11f - 4f * u) / 13f);
        float start = .91f + .39f * through, shoulder = 1.27f + .47f * through;
        float waist = 3.39f + 1.06f * through, tip = 4.07f + .82f * through;
        float target = u < .25f ? start + (shoulder - start) * u * 4
                : u < .65f ? shoulder + (waist - shoulder) * (u - .25f) / .40f
                        : waist + (tip - waist) * (u - .65f) / .35f;
        float a = sweepFrom[i] + weight * (sweepHand * target - sweepFrom[i]);
        float pitch = .09f * (float) Math.cos(6.28f * u) - .165f * smooth((u - .35f) / .5f);
        sweepDir.set((float) Math.sin(a), pitch, -(float) Math.cos(a)).rotateY(-yaw).normalize();
        float blend = release * smooth(weight / .36f);
        dir.lerp(sweepDir, blend);
        if (dir.lengthSquared() < 1e-6f)
            dir.set(sweepDir);
        dir.normalize();
    }

    float smoothClock(float partial) {
        return prevLocalClock + (localClock - prevLocalClock) * Math.clamp(partial, 0f, 1f);
    }

    int tier = 1;
    boolean contact, engaged, ascended;
    final Spring1D engagement = new Spring1D();
    final Spring1D moveYawSpring = new Spring1D();
    final Spring1D combatSpring = new Spring1D();
    float restLid, previousLid;

    public float lid(float partial) {
        return previousLid + (restLid - previousLid) * Math.clamp(partial, 0f, 1f);
    }

    float combatLevel() {
        return combatSpring.val;
    }

    public static void lidTransform(float amount, org.joml.Matrix4f out) {
        // Project the shell onto the plane through the authored upper lashes
        // along skull up. Preserve the width and the spacing of the two eyes.
        float k = 1 - Math.clamp(amount, .01f, 1f);
        float x = SKULL_UP.x, y = SKULL_UP.y, z = SKULL_UP.z;
        float h = k * 32.81726f * .164f * ITEM_SCALE / 16;
        out.set(1 - k * x * x, -k * x * y, -k * x * z, 0,
                -k * y * x, 1 - k * y * y, -k * y * z, 0,
                -k * z * x, -k * z * y, 1 - k * z * z, 0,
                h * x, h * y, h * z, 1);
    }

    void expression(int phase, boolean struck) {
        expression(phase, struck, false, false);
    }

    void expression(int phase, boolean struck, boolean engaged, boolean ascended) {
        tier = phase;
        contact = struck;
        this.engaged = engaged;
        this.ascended = ascended;
    }

    private Vec3 footing;
    float riteClock;
    boolean mutedThunder;
    private int plantedLeg = -1;
    private float brace;

    int descent = -1;
    float descentYaw;

    private <T extends LivingEntity & FlightHost> void updateContext(T d) {
        int arrival = d.arrivalAge();
        // Hand off the actual curved spine to the same travelling transition
        // used for interrupted attacks. The head can bank before the waist.
        if (descent >= Descent.ROAR && arrival < 0 && now != null) {
            captureCourse();
            step.releaseAge = 0;
        }
        descent = arrival;
        descentYaw = d.heading();
        mutedThunder = (d.severedHorns() & CombatMechanics.TEMPEST) != 0;
        BlockPos anchor = d.footing();
        if (anchor.equals(BlockPos.ZERO)) {
            footing = null;
            plantedLeg = -1;
        } else {
            footing = Vec3.atBottomCenterOf(anchor.above()).scale(1.0 / scale);
            brace = smoother((43 - d.clock()) / 14f) * smoother((d.clock() - 13) / 10f);
        }
        expression(d.visualPhase(), d.contact() > 0, d.isEngaged(), d.isAscended());
        floor = (float) ((d.floor() - d.getY()) / scale - RENDER_Y_OFFSET);
        support(d.support());
        duel(d.lastStand());
        lowPass = d.lowPass() && d.deathTime == 0;
        sweepHand = d.sweepHand();
        staggerTicks = d.staggerTicks();
        collapse(d.deathTime);
        if (d.deathTime > 0)
            applyLanding(d.landingData());
        hurtTime(d.hurtTime);
        Level lvl = d.level();
        if (lvl != cachedLevel) {
            cachedLevel = lvl;
            cachedCollider = lvl == null ? null : new FlightCollider.LevelCollider(lvl, scale);
        }
    }

    public <T extends LivingEntity & FlightHost> void stepServer(T d) {
        updateContext(d);
        serverHost = d;
        try {
            stepServerOnly(d.position(), d.heading(), d.tickCount, d.casting(), d.clock(), cachedCollider, d.posture(),
                    d.aim(), d.watchedEye());
        } finally {
            serverHost = null;
        }
    }

    // Continue the falling spine without clearing terrain or assembling the
    // render mesh each tick. Only the final, grounded pose needs its limbs.
    public <T extends LivingEntity & FlightHost> Touchdown settleServer(T d) {
        updateContext(d);
        stepServerOnly(d.position(), d.heading(), d.tickCount, 0, -500, cachedCollider, 2, d.heading(), null);
        return touchdown(cachedCollider);
    }

    public RenderPose restPose() {
        step.compose(poseOrigin, 1f, cachedCollider);
        Pose result = new Pose(vectors(PARTS), rotations(PARTS), scale);
        for (int i = 0; i < PARTS; i++) {
            result.p[i].set(pose.p[i]).mul(scale);
            result.r[i].set(pose.r[i]);
        }
        fitFrame(result, new Vector3f());
        return new RenderPose(result);
    }

    /** Single server substep, without render mesh assembly. */
    void stepServerOnly(Vec3 origin, float heading, int tick, int cast, int clock, FlightCollider.Collider collider, int posture,
            float aim, Vec3 eye) {
        if (now != null && serverSimulatedTick == tick)
            return;
        if (collider instanceof FlightCollider.LevelCollider level)
            level.beginTick();
        watchedEye = eye == null ? null : eye.scale(1.0 / scale);
        aimYaw = aim;
        riteClock = posture == ROARING ? clock : 0;
        if (cast == 0)
            clock = -500;
        origin = origin.scale(1.0 / scale);
        boolean reset = now == null || tick != serverSimulatedTick + 1;
        if (!reset && origin.distanceToSqr(lastServerPos) > 64)
            rebase(origin);
        serverSimulatedTick = tick;
        lastServerPos = origin;
        if (reset) {
            resetSolver(origin, heading, tick, cast, clock);
        }
        subStep(origin, heading, tick, cast, clock, 1f, collider, posture, false);
    }

    // Simulate exactly once per client tick, including while off camera. Never drop time
    // when a render frame spans multiple ticks, or run physics twice for a second view.
    public <T extends LivingEntity & FlightHost> void clientTickFallback(T d) {
        if (shots[3] != null && simulatedTick == d.tickCount)
            return;
        updateContext(d);
        Vec3 endpoint = d.position();
        if (descent >= 0) {
            Vec3 entry = Vec3.atCenterOf(d.stormCenter()).add(Descent.path(descent, descentYaw));
            endpoint = entry.lerp(endpoint, Descent.ramp(descent, Descent.ROAR + 7, Descent.END));
        }
        advanceClient(endpoint, d.heading(), d.tickCount, d.casting(), d.clock(), cachedCollider, d.posture(),
                d.aim(), d.watchedEye());
        if (d.deathTime > 0)
            touchdown(cachedCollider);
    }

    void advanceClient(Vec3 raw, float yaw, int tick, int cast, int clock, FlightCollider.Collider collider, int posture) {
        advanceClient(raw, yaw, tick, cast, clock, collider, posture, yaw);
    }

    void advanceClient(Vec3 raw, float yaw, int tick, int cast, int clock, FlightCollider.Collider collider, int posture, float aim) {
        advanceClient(raw, yaw, tick, cast, clock, collider, posture, aim, null);
    }

    void advanceClient(Vec3 raw, float yaw, int tick, int cast, int clock, FlightCollider.Collider collider, int posture, float aim,
            Vec3 eye) {
        if (shots[3] != null && simulatedTick == tick)
            return;
        watchedEye = eye == null ? null : eye.scale(1.0 / scale);
        aimYaw = aim;
        riteClock = posture == ROARING ? clock : 0;
        if (collider instanceof FlightCollider.LevelCollider level)
            level.beginTick();
        if (cast == 0)
            clock = -500;
        raw = raw.scale(1.0 / scale);
        previousLid = restLid;
        // A client can skip updating a nearby entity for several ticks. Resume
        // from its last solved pose; straightening it here whips the tail across
        // the screen. The normal filters bridge the gap without replaying hits.
        boolean reset = shots[3] == null || tick < simulatedTick || tick - simulatedTick > 20;
        boolean correction = !reset && raw.distanceToSqr(lastSubRawPos) > 64;
        simulatedTick = tick;
        lastRenderResult = null;
        if (reset || correction) {
            visualRoot.reset(raw);
            if (correction) {
                rebase(raw);
            } else {
                visualYaw.reset(yaw);
                resetSolver(raw, yaw, tick, cast, clock);
                subStep(raw, yaw, tick, cast, clock, SUB_DT, collider, posture);
            }
            for (int i = 0; i < shots.length; i++) {
                if (shots[i] == null)
                    shots[i] = new Shot();
                shots[i].capture(poseOrigin, visualYaw.val, localClock, pose, null);
            }
        } else {
            // Keep the previous tick's endpoint, recycle the other three samples.
            Shot spare = shots[0];
            shots[0] = shots[3];
            shots[3] = spare;
            float delta = (float) Math.IEEEremainder(yaw - lastSubRawYaw, 360);
            for (int i = 1; i <= 3; i++) {
                float f = i / 3f;
                visualRoot.step(lastSubRawPos.lerp(raw, f), 1.45, SUB_DT);
                visualYaw.stepAngle(lastSubRawYaw + delta * f, 1.65f, SUB_DT);
                subStep(visualRoot.pos(), visualYaw.val, tick - 1 + f, cast, clock - 1 + f, SUB_DT, collider, posture);
                shots[i].capture(poseOrigin, visualYaw.val, localClock, pose, shots[i - 1]);
                if (i > 1)
                    blendTangents(shots[i - 1], shots[i]);
            }
            for (int i = 1; i <= 3; i++)
                fitMidpoint(shots[i - 1], shots[i]);
        }
        lastSubRawPos = raw;
        lastSubRawYaw = yaw;
    }

    public <T extends LivingEntity & FlightHost> RenderFrame renderFrame(T d, float partialTick) {
        clientTickFallback(d);
        float t = Math.clamp(partialTick, 0f, 1f);
        if (lastRenderResult != null && t == sampledPartial)
            return lastRenderResult;
        sampledPartial = t;
        return lastRenderResult = interpolateClient(d.getPosition(t), t);
    }

    // Fit the interpolated mesh about each real attachment, never about the entity origin.
    static void fitFrame(Pose frame, Vector3f tmp) {
        seat(frame, segment[0], HEAD, tmp);
        for (int child = 0; child <= 6; child++)
            seat(frame, HEAD, child, tmp);
        for (int i = TRAIN; i <= TIP; i++)
            seat(frame, i == TIP ? TRAIN : segment[LINKS - 1], i, tmp);
        for (int leg = 0; leg < 4; leg++) {
            int root = 7 + 4 * leg;
            Vector3f socket = tmp.set(shoulder[leg]).rotate(frame.r[root]).mul(frame.scale).add(frame.p[root]);
            float ratio = frame.meshScale(root) / frame.scale;
            for (int i = root; i < root + 4; i++)
                frame.p[i].sub(socket).mul(ratio).add(socket);
        }
        // Keep the pearl centered as it moves between palm and chin.
        frame.p[PEARL].fma(frame.scale - frame.meshScale(PEARL), tmp.set(localPivot[PEARL]).rotate(frame.r[PEARL]));
    }

    static void seat(Pose frame, int parent, int child, Vector3f tmp) {
        frame.p[child].set(localPivot[child]).rotate(frame.r[parent]).mul(frame.meshScale(parent))
                .add(frame.p[parent]).fma(-frame.meshScale(child), tmp.set(localPivot[child]).rotate(frame.r[child]));
    }

    static float monotone(float prior, float delta) {
        return prior * delta <= 0 ? 0 : 2 * prior * delta / (prior + delta);
    }

    static void blendTangents(Shot knot, Shot next) {
        knot.vx = monotone((float) knot.vx, (float) next.vx);
        knot.vy = monotone((float) knot.vy, (float) next.vy);
        knot.vz = monotone((float) knot.vz, (float) next.vz);
        for (int i = 0; i < PARTS; i++) {
            var v = knot.velocity[i];
            var u = next.velocity[i];
            knot.tangent[i].set(monotone(v.x, u.x), monotone(v.y, u.y), monotone(v.z, u.z));
        }
    }

    // Only adjust the render samples, never the contacts or the hitboxes.
    final Vector3f[] midSpine = vectors(LINKS);

    private boolean folded(int i, Vector3f a, Vector3f b) {
        float span = .77f * (length[i] + length[i - 1]);
        return a.distanceSquared(b) < span * span;
    }

    // A short U can close at the Hermite midpoint even with legal individual
    // joints at both ends. Check the chord across the bend in model space.
    private static float clearance(int i, int j) {
        return switch (i - j) {
            case 4 -> .76f * (arc[i] - arc[j]);
            case 6 -> .58f * (arc[i] - arc[j]);
            case 8 -> Math.max(selfMinDist(j, i), .43f * (arc[i] - arc[j]));
            default -> BODY_RAD[i] + BODY_RAD[j] + .075f;
        };
    }

    // Radii and bind lengths are immutable. Build lazily after rig setup,
    // sharing one triangular table across all dragons and interpolation passes.
    private static final class FoldLimits {
        static final float[][] squared = new float[LINKS][];
        static {
            for (int i = 0; i < LINKS; i++) {
                float[] row = squared[i] = new float[Math.max(0, i - 3)];
                for (int j = 0; j < row.length; j++) {
                    float span = clearance(i, j);
                    row[j] = span * span;
                }
            }
        }
    }

    // A dash can also bring the fan all the way back to the head. Check
    // separated rings at the substep knots as well as between them.
    private boolean intersects(int i, boolean resolve) {
        Vector3f p = midSpine[i];
        float[] limits = FoldLimits.squared[i];
        boolean found = false;
        // Neighbouring rings share a skin. Use chords at four and six
        // links to catch a folded tip without forcing adjacent rings apart.
        for (int j = i - 4; j >= 0; j -= i - j < 8 ? 2 : 1) {
            if (p.distanceSquared(midSpine[j]) < limits[j]) {
                if (!resolve)
                    return true;
                fitSpan(j, i, clearance(i, j));
                found = true;
            }
        }
        return found;
    }

    void fitFold(Vector3f[] centers) {
        boolean refit = false;
        for (int i = 0; i < LINKS; i++) {
            midSpine[i].set(centers[segment[i]]);
            if (!refit && i > 1)
                refit = folded(i, midSpine[i], midSpine[i - 2]) || intersects(i, false);
        }
        if (!refit)
            return;
        fitSpine();
        for (int j = 0; j < LINKS; j++)
            midSpine[j].sub(centers[segment[j]]);
        for (int part = 0; part < PARTS; part++)
            centers[part].add(midSpine[attach[part]]);
    }

    // Fit a compressed Hermite chord once per substep, never per draw.
    private void fitMidpoint(Shot a, Shot b) {
        for (int i = 0; i < LINKS; i++) {
            int j = segment[i];
            var p = midSpine[i].set(a.centers[j]).lerp(b.centers[j], .5f)
                    .fma(.125f, a.tangent[j]).fma(-.125f, b.tangent[j]);
            if (i > 0) {
                float d2 = p.distanceSquared(midSpine[i-1]), l2 = length[i] * length[i];
                if (d2 < .85f * l2 || d2 > 1.16f * l2 || i > 1 && folded(i, p, midSpine[i - 2])
                        || !b.refit && intersects(i, false))
                    b.refit = true;
            }
        }
        if (!b.refit)
            return;
        if (b.midOffset == null)
            b.midOffset = vectors(LINKS);
        for (int i = 0; i < LINKS; i++)
            b.midOffset[i].set(midSpine[i]);
        fitSpine();
        for (int i = 0; i < LINKS; i++)
            b.midOffset[i].sub(midSpine[i]).negate();
    }

    private void fitSpine() {
        for (int pass = 0; pass < 10; pass++) {
            for (int i = 1; i < LINKS; i++) {
                if (i > 1) {
                    float minSpan = .87f * (length[i] + length[i-1]);
                    if (midSpine[i].distanceSquared(midSpine[i-2]) < minSpan * minSpan)
                        fitSpan(i-2, i, minSpan);
                }
                intersects(i, true);
                fitSpan(i-1, i, length[i]);
            }
        }
    }

    private void fitSpan(int from, int to, float span) {
        Vector3f a = midSpine[from], b = midSpine[to];
        Vector3f d = sDelta.set(b).sub(a);
        float distance = d.length();
        if (distance < 1e-6f) {
            d.set(0, 1e-6f, 0);
            distance = 1e-6f;
        }
        d.mul((1 - span / distance) * (from == 0 ? 1 : .5f));
        if (from != 0)
            a.add(d);
        b.sub(d);
    }

    public RenderFrame interpolateClient(Vec3 raw, float t) {
        int k = Math.min(2, (int) (3 * t));
        float f = t * 3 - k;
        Shot a = shots[k], b = shots[k + 1];
        float u = f * f * (3 - 2 * f);
        float start = f * (1 - f) * (1 - f), end = -f * f * (1 - f);
        // Zero correction and zero derivative at both original knots.
        float correction = 16 * f * f * (1 - f) * (1 - f);
        double pivotX = Mth.lerp(u, a.origin.x, b.origin.x) + (start * a.vx + end * b.vx);
        double pivotY = Mth.lerp(u, a.origin.y, b.origin.y) + (start * a.vy + end * b.vy);
        double pivotZ = Mth.lerp(u, a.origin.z, b.origin.z) + (start * a.vz + end * b.vz);
        if (interpolationScratch == null)
            interpolationScratch = new Pose(vectors(PARTS), rotations(PARTS), scale);
        Pose frame = interpolationScratch;
        var p = frame.p;
        var r = frame.r;
        var rotatedPivot = interpPivot;
        for (int i = 0; i < PARTS; i++) {
            Quaternionf from = a.rotations[i], to = b.rotations[i];
            // Tiny substep rotations are nearly collinear. Preserve spherical timing on larger turns.
            Quaternionf rotation = r[i];
            if (Math.abs(from.dot(to)) > .999f)
                from.nlerp(to, f, rotation);
            else
                from.slerp(to, f, rotation);
            if (i <= 6 || i == HEAD || i >= TRAIN && i <= TIP) {
                // Reattached below at the interpolated parent's socket.
                continue;
            }
            a.centers[i].lerp(b.centers[i], u, p[i])
                    .fma(start, a.tangent[i]).fma(end, b.tangent[i])
                    .sub(localPivot[i].rotate(rotation, rotatedPivot));
            if (b.refit)
                p[i].fma(correction, b.midOffset[attach[i]]);
            p[i].mul(scale);
        }
        if (impact != null)
            impact.apply(p, simulatedTick, t, scale);
        if (fadingImpact != null)
            fadingImpact.apply(p, simulatedTick, t, scale);
        // Scaled sockets are seated directly. An unscaled bind here would just be overwritten.
        if (scale == 1) {
            bindHead(p, r, rotatedPivot);
            bindTrain(p, r, rotatedPivot);
        } else {
            fitFrame(frame, rotatedPivot);
        }
        float clk = Math.abs(a.clock - b.clock) > 4 ? b.clock : a.clock + (b.clock - a.clock) * f;
        RenderPose result = new RenderPose(frame, a.silk, b.silk, f);
        return new RenderFrame(result, (float) (pivotX * scale - raw.x), (float) (pivotY * scale - raw.y),
                (float) (pivotZ * scale - raw.z),
                a.yaw + (b.yaw - a.yaw) * f, clk);
    }

    /** Headless entry point kept compatible with FlightTest and Course. */
    void step(Vec3 origin, float heading, int age, int clock, boolean attacking) {
        int castId = attacking ? (clock >= -45 && clock <= 40 ? Move.TAIL.ordinal() + 1 : Move.FROST.ordinal() + 1) : 0;
        step(origin, heading, age, castId, clock, null);
    }

    /** Advances one 20Hz tick as 3 smooth 60Hz sub-steps while maintaining exact tick-level Hermite endpoints. */
    void step(Vec3 origin, float heading, int age, int castId, int serverClock, FlightCollider.Collider collider) {
        step(origin, heading, age, castId, serverClock, collider, 0);
    }

    void step(Vec3 origin, float heading, int age, int castId, int serverClock, FlightCollider.Collider collider, int posture) {
        aimYaw = heading;
        watchedEye = null;
        boolean reset = lastStepOrigin == null || origin.distanceToSqr(lastStepOrigin) > 64.0;
        if (reset) {
            resetSolver(origin, heading, age, castId, serverClock);
            subStep(origin, heading, age, castId, serverClock, 1f, collider, posture);
            lastStepOrigin = origin;
            lastStepHeading = heading;
            return;
        }
        Pose tickStart = pose;
        if (startVelScratch == null)
            startVelScratch = vectors(PARTS);
        Vector3f[] startVel = startVelScratch;
        for (int i = 0; i < PARTS; i++)
            startVel[i].set(velNew[i]);

        Vec3 prevOrigin = lastStepOrigin;
        float prevHeading = lastStepHeading;
        float dYaw = (float) Math.IEEEremainder(heading - prevHeading, 360.0);
        for (int s = 1; s <= 3; s++) {
            float f = s / 3f;
            Vec3 p = prevOrigin.lerp(origin, f);
            float h = prevHeading + dYaw * f;
            subStep(p, h, (age - 1) + f, castId, (float) serverClock - (1f - f), SUB_DT, collider, posture);
        }
        lastStepOrigin = origin;
        lastStepHeading = heading;

        // Restore full-tick Hermite segment [tickStart -> pose] so sample(0f) matches previous tick's sample(1f).
        if (tickStart != null) {
            old = tickStart;
            for (int i = 0; i < PARTS; i++)
                velOld[i].set(startVel[i]);
            updatePoseVel();
        }
    }

    void updatePoseVel() {
        Vector3f d = sDelta;
        for (int i = 0; i < PARTS; i++) {
            d.set(pose.p[i]).sub(old.p[i]);
            float d2 = d.lengthSquared();
            if (d2 > 25f) {
                velOld[i].zero();
                velNew[i].zero();
            } else {
                Vector3f vNext = velNew[i].set(velOld[i]).lerp(d, 0.72f);
                if (vNext.dot(d) <= 0f) {
                    vNext.set(d).mul(0.5f);
                } else {
                    float maxLen = (float) Math.sqrt(d2) * 1.12f;
                    if (vNext.lengthSquared() > maxLen * maxLen && maxLen > 1e-6f)
                        vNext.normalize(maxLen);
                }

            }
        }
    }

    // Local rings, bends and animation phases stay intact. Only the trail is
    // absolute. Never feed a network correction through the velocity filters.
    private void rebase(Vec3 origin) {
        Vec3 shift = origin.subtract(last);
        for (int i = 0; i < count; i++) {
            int slot = (first + i) % trace.length;
            trace[slot] = trace[slot].add(shift);
        }
        last = oldOrigin = poseOrigin = origin;
        smoothVel.zero();
        prevSmoothVel.zero();
        smoothAccel.zero();
        for (Vector3f v : linkVel)
            v.zero();
        updateWorldBounds(origin);
    }

    private void resetSolver(Vec3 origin, float heading, float age, int castId, float serverClock) {
        impact = fadingImpact = null;
        silkFlow = null;
        last = origin;
        oldOrigin = poseOrigin = origin;
        count = 0;
        travelLength = 0;
        driveSpring.reset(0f);
        yawSpring.reset(heading);
        bankSpring.reset(0f);
        pitchSpring.reset(0f);
        castSpring.reset(castId != 0 ? 1f : 0f);
        step.action = step.reach = step.roll = 0f;
        foreLoad.reset(0);
        hindLoad.reset(0);
        limbTuckSpring.reset(0f);
        jawSpring.reset(0f);
        windSpring.reset(0f);
        pearlLag.zero();
        pearlReady = false;
        engagement.reset(0);
        moveYawSpring.reset(0f);
        combatSpring.reset(engaged ? 1f : 0f);
        pearlX.reset(0f);
        pearlY.reset(0f);
        pearlZ.reset(0f);
        staggerSpring.reset(0f);
        neckLowering.reset(0f);
        roarSpring.reset(0f);
        ceremonySpring.reset(0f);
        for (var stride : strides)
            stride.reset(0f);
        tailArc = tailRate = 0f;
        java.util.Arrays.fill(fanFollow, null);
        maneFollow = whiskerFollow = null;
        headClearance = 10f;
        flinchAge = 10f;
        flinchSign = 1f;
        step.lastLook = 0f;
        lookSpring.reset(0f);
        nodSpring.reset(0f);
        tiltSpring.reset(0f);
        body.reset();
        followSpring.reset(0f);
        for (int i = 0; i < LINKS; i++)
            lastRingUp[i].set(0, 1, 0);
        smoothVel.zero();
        prevSmoothVel.zero();
        smoothAccel.zero();
        swimPhase = age * 0.139f;
        quietPhase = ((age % N) + N) % N;
        flutterPhase = age * 0.2f;
        cadence.reset(0);
        lastSwimMul = 1f;
        localClock = prevLocalClock = serverClock;
        lastCastId = castId;
        windTotal = Math.max(12f, -serverClock);
        launchAge = 0;
        transitionAge = 100;
        step.releaseAge = 30;
        sweepRecovering = false;
        bend = null;
        now = null;
        pose = old = null;
        velOld = velNew = null;
        linkVel = newVecArr();
    }

    // Project onto the intersection of the link sphere and the contact half-space.
    // Earlier links are already final. Only the current link is allowed to move.
    static void limitDirection(Vector3f dir, Vector3f normal, float minCos) {
        float c = dir.dot(normal);
        if (c >= minCos)
            return;
        if (minCos >= 1) {
            dir.set(normal);
            return;
        }
        dir.fma(-c, normal);
        if (dir.lengthSquared() < 1e-10f) {
            if (Math.abs(normal.y) < .9f)
                dir.set(0, 1, 0);
            else
                dir.set(1, 0, 0);
            dir.fma(-dir.dot(normal), normal);
        }
        dir.normalize((float) Math.sqrt(Math.max(0, 1 - minCos * minCos))).fma(minCos, normal).normalize();
    }

    private void subStep(Vec3 origin, float heading, float age, int castId, float serverClock, float dt,
            FlightCollider.Collider collider, int posture) {
        subStep(origin, heading, age, castId, serverClock, dt, collider, posture, true);
    }

    private void subStep(Vec3 origin, float heading, float age, int castId, float serverClock, float dt,
            FlightCollider.Collider collider, int posture, boolean renderParts) {
        step.controls(origin, castId, serverClock, dt, posture);
        step.solve(origin, heading, age, dt, collider, renderParts);
        if (renderParts)
            step.compose(origin, dt, collider);
    }

    // Reused by this dragon only. Each stage overwrites its outputs before the next one reads them.
    // Keep the three hot loops small enough for the JVM to compile them independently.
    final FlightContacts contacts = new FlightContacts();
    final FlightSolver step = new FlightSolver(this);

    void captureCourse() {
        for (int i = 1; i < LINKS; i++)
            entryDir[i].set(now[i]).sub(now[i - 1]).normalize();
        transitionAge = 0;
    }


    Pose sample(float alpha) {
        if (pose == null)
            return null;
        float t = Math.clamp(alpha, 0f, 1f);
        float t2 = t * t, t3 = t2 * t;
        float h00 = 2f * t3 - 3f * t2 + 1f;
        float h10 = t3 - 2f * t2 + t;
        float h01 = -2f * t3 + 3f * t2;
        float h11 = t3 - t2;
        var p = new Vector3f[PARTS];
        var r = new Quaternionf[PARTS];
        for (int i = 0; i < PARTS; i++) {
            Vector3f a = old.p[i], b = pose.p[i], va = velOld[i], vb = velNew[i];
            p[i] = new Vector3f(
                    h00 * a.x + h10 * va.x + h01 * b.x + h11 * vb.x,
                    h00 * a.y + h10 * va.y + h01 * b.y + h11 * vb.y,
                    h00 * a.z + h10 * va.z + h01 * b.z + h11 * vb.z);
            r[i] = new Quaternionf(old.r[i]).slerp(pose.r[i], t);
        }
        Vector3f tmp = new Vector3f();
        bindHead(p, r, tmp);
        bindTrain(p, r, tmp);
        return new Pose(p, r);
    }

    void updateWorldBounds(Vec3 origin) {
        solvedRoot = origin = origin.scale(scale);
        if (now == null) {
            cachedBounds = new AABB(origin.x - 3, origin.y, origin.z - 3, origin.x + 3, origin.y + 4, origin.z + 3);
            return;
        }
        double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < LINKS; i++) {
            double x = origin.x + now[i].x * scale, y = origin.y + (RENDER_Y_OFFSET + now[i].y) * scale,
                    z = origin.z + now[i].z * scale;
            if (x < minX)
                minX = x;
            if (x > maxX)
                maxX = x;
            if (y < minY)
                minY = y;
            if (y > maxY)
                maxY = y;
            if (z < minZ)
                minZ = z;
            if (z > maxZ)
                maxZ = z;
        }
        Vec3 snout = worldSnout(origin);
        minX = Math.min(minX, snout.x);
        maxX = Math.max(maxX, snout.x);
        minY = Math.min(minY, snout.y);
        maxY = Math.max(maxY, snout.y);
        minZ = Math.min(minZ, snout.z);
        maxZ = Math.max(maxZ, snout.z);
        cachedBounds = new AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(2.5 * scale);
    }

    public boolean hasPose() {
        return now != null;
    }

    // End of the most recent solved tick. Client motion filtering means this
    // can differ from the network position, especially during a dive.
    public Vec3 solvedOrigin() {
        return solvedRoot;
    }

    public Vec3 sweepContact(Vec3 origin, double ground) {
        if (now == null)
            return null;
        Vec3 lowest = null;
        for (int i = LINKS * 2 / 3; i < LINKS; i++) {
            Vec3 p = worldLink(origin, i);
            if (Math.abs(p.y - ground) <= WORLD_RAD[i] * scale + 1.65
                    && (lowest == null || Math.abs(p.y - ground) < Math.abs(lowest.y - ground)))
                lowest = p;
        }
        return lowest;
    }

    public Vec3 worldLink(Vec3 origin, int link) {
        if (now == null)
            return origin.add(0, RENDER_Y_OFFSET * scale, 0);
        int idx = Math.clamp(link, 0, LINKS - 1);
        return origin.add(now[idx].x * scale, (RENDER_Y_OFFSET + now[idx].y) * scale, now[idx].z * scale);
    }

    private Vec3 headPoint(Vec3 origin, double forward, double up) {
        float size = HEAD_SIZE * scale * (scale == 1 ? 1 : HEAD_FACTOR);
        return worldLink(origin, 0).add(
                size * (forward * lastHeadFwd.x + up * lastHeadUp.x),
                size * (forward * lastHeadFwd.y + up * lastHeadUp.y),
                size * (forward * lastHeadFwd.z + up * lastHeadUp.z));
    }

    public Vec3 worldSnout(Vec3 origin) {
        return headPoint(origin, 1.35, -.22);
    }

    public Vec3 worldSkull(Vec3 origin) {
        // Centre the existing box between brow and cheeks, including both pupils at diagonal yaw.
        return headPoint(origin, .84, .16);
    }

    // long.py: eye_socket(±1) pupil (-1.33, .1, ±2.53), relative to ring_space(0)
    // after head_point and the item export transform, expressed in HEAD_SIZE units.
    public static Vec3 pupil(Vec3 socket, Vec3 forward, Vec3 up, float scale, int side) {
        double size = HEAD_SIZE * scale * (scale == 1 ? 1 : HEAD_FACTOR);
        return socket.add(forward.scale(size * 1.07849)).add(up.scale(size * .24440))
                .add(up.cross(forward).scale(size * (side < 0 ? -.72546 : .73018)));
    }

    public Vec3 worldEye(Vec3 origin, int side) {
        return pupil(worldLink(origin, 0), new Vec3(lastHeadFwd.x, lastHeadFwd.y, lastHeadFwd.z),
                new Vec3(lastHeadUp.x, lastHeadUp.y, lastHeadUp.z), scale, side);
    }

    public Vec3 eyeHit(Vec3 origin, Vec3 from, Vec3 direction, double reach, boolean broken) {
        Vec3 ray = direction.normalize();
        if (ray.lengthSqr() < .99)
            return null;
        Vec3 forward = new Vec3(lastHeadFwd.x, lastHeadFwd.y, lastHeadFwd.z);
        Vec3 lateral = new Vec3(lastHeadUp.x, lastHeadUp.y, lastHeadUp.z).cross(forward);
        double radius = (broken ? .42 : .31) * scale;
        for (int side = -1; side <= 1; side += 2) {
            // The sockets turn 29 degrees towards the nose. Reject shots through the opposite cheek.
            if (.485 * ray.dot(forward) + .875 * side * ray.dot(lateral) >= 0)
                continue;
            Vec3 eye = worldEye(origin, side);
            Vec3 to = eye.subtract(from);
            double distance = ray.dot(to);
            if (distance > 0 && to.distanceToSqr(ray.scale(Math.min(distance, reach))) <= radius * radius)
                return eye;
        }
        return null;
    }

    public Vec3 partCenter(Vec3 origin, int slot) {
        if (now == null)
            return origin.add(0, RENDER_Y_OFFSET * scale, 0);
        int link = PART_SPECS[Math.clamp(slot, 0, PART_COUNT - 1)].link();
        if (link == -1)
            return worldSnout(origin);
        if (link == -2)
            return worldSkull(origin);
        return worldLink(origin, link);
    }

    public AABB worldBounds() {
        return cachedBounds;
    }

    public Vector3f headTerrainPush() {
        return contacts.headPush(scale);
    }

    public Vector3f vertebra(int i) {
        return new Vector3f(now[i]);
    }

    Vector3f neckExit() {
        return new Vector3f(lastNeckExit);
    }

    Vector3f headForward() {
        return new Vector3f(lastHeadFwd);
    }

    Vector3f headUp() {
        return new Vector3f(lastHeadUp);
    }

    Quaternionf ringTurn(int i) {
        return bend != null && i >= 0 && i < bend.length ? new Quaternionf(bend[i]) : new Quaternionf();
    }

    float bankAngle() {
        return bankSpring.val;
    }

    float tailArc() {
        return tailArc;
    }

    float stride(int leg) {
        return strides[leg].val;
    }

    float pitchAngle() {
        return pitchSpring.val;
    }

    float limbTuck() {
        return limbTuckSpring.val;
    }

    Vector3f pearlLag() {
        return new Vector3f(pearlLag);
    }

    Vector3f ringUp(int i) {
        return new Vector3f(lastRingUp[Math.clamp(i, 0, LINKS - 1)]);
    }

    float jawOpen() {
        return jawSpring.val;
    }

    float staggerLevel() {
        return staggerSpring.val;
    }
}
