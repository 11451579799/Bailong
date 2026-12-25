package dev.jixue;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import dev.jixue.Battle.Move;

/** Position and collision box represent the head. All attacks are resolved by the logical server. */
public final class WhiteDragon extends Monster {
    private static final EntityDataAccessor<Float> YAW = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> AIM = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> CAST = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CLOCK = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FLASH = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> FLOOR = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> POSTURE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    // Only the visible player's entity id is needed. AIM stays locked to the telegraph.
    private static final EntityDataAccessor<Integer> WATCH = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> POINTS = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PARTS_ACTIVE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BOOLEAN);
    private static final List<EntityDataAccessor<org.joml.Vector3fc>> STAMPS = java.util.stream.IntStream.range(0, 6)
            .mapToObj(i -> SynchedEntityData.defineId(WhiteDragon.class, EntityDataSerializers.VECTOR3)).toList();

    // Preserve sub-block accuracy even near the world border.
    private static final EntityDataAccessor<Long> CAST_X = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> CAST_Z = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.LONG);
    // A successful blow arrests the decorative motion only. The attack clock
    // and player physics continue on the server's normal ticks.
    private static final EntityDataAccessor<Integer> CONTACT = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STANCE_SYNC = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> STAGGER_SYNC = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CUE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<org.joml.Vector3fc> CUE_OFFSET = SynchedEntityData.defineId(
            WhiteDragon.class, EntityDataSerializers.VECTOR3);
    private static final EntityDataAccessor<Boolean> ASCENDED = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> ENGAGED = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BOOLEAN);

    int contact() {
        return entityData.get(CONTACT);
    }

    int stanceMeter() {
        return entityData.get(STANCE_SYNC);
    }

    int staggerTicks() {
        return entityData.get(STAGGER_SYNC);
    }

    int cuePacked() {
        return entityData.get(CUE);
    }

    Vec3 cueOffset() {
        var v = entityData.get(CUE_OFFSET);
        return new Vec3(v.x(), v.y(), v.z());
    }

    boolean isAscended() {
        return entityData.get(ASCENDED);
    }

    boolean isEngaged() {
        return entityData.get(ENGAGED);
    }

    Vec3 castOrigin() {
        return new Vec3(Double.longBitsToDouble(entityData.get(CAST_X)), floor(),
                Double.longBitsToDouble(entityData.get(CAST_Z)));
    }

    int clock() {
        return entityData.get(CLOCK);
    }

    int flash() {
        return entityData.get(FLASH);
    }

    float floor() {
        return entityData.get(FLOOR);
    }

    int posture() {
        return entityData.get(POSTURE);
    }

    float aim() {
        return entityData.get(AIM);
    }

    Vec3 watchedEye() {
        int id = entityData.get(WATCH);
        if (id < 0)
            return null;
        Entity e = level().getEntity(id);
        if (!(e instanceof LivingEntity le) || !le.isAlive() || le.isSpectator())
            return null;
        if (le instanceof Player p && p.isCreative())
            return null;
        return le.getEyePosition();
    }

    // A submitted frame may outlive the next update. Replace snapshots instead of mutating them.
    private List<Vec3> sigilSnapshot;
    private float sigilYaw;

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == POINTS || (sigilSnapshot != null && STAMPS.contains(key)))
            sigilSnapshot = null;
    }

    List<Vec3> sigils(float yaw) {
        if (sigilSnapshot != null && sigilYaw == yaw)
            return sigilSnapshot;
        int count = entityData.get(POINTS);
        if (count == 0)
            return List.of();
        List<Vec3> r = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            var v = entityData.get(STAMPS.get(i));
            Vec3 point = new Vec3(v.x(), v.y(), v.z());
            r.add(yaw == 0 ? point : point.yRot(yaw));
        }
        sigilYaw = yaw;
        sigilSnapshot = List.copyOf(r);
        return sigilSnapshot;
    }

    private void syncSigils() {
        entityData.set(FLOOR, (float) ground);
        // The two endpoints are visual data only, never candidates for wake damage.
        boolean route = cast == Move.LANCE && active > 0 && marks.size() == 2;
        entityData.set(POINTS, marks.size() + (route ? 2 : 0));
        for (int i = 0; i < marks.size(); i++)
            syncPoint(i, marks.get(i));
        if (route) {
            syncPoint(2, lanceStart2);
            syncPoint(3, lanceGoal2);
        }
    }

    private void syncPoint(int index, Vec3 point) {
        entityData.set(STAMPS.get(index), new org.joml.Vector3f((float) (point.x - launch.x),
                (float) (point.y - ground), (float) (point.z - launch.z)));
    }

    private int echo, stance, broken, openUntil, cueSeq, scaledParty = 1;
    private long lastCueTime = Long.MIN_VALUE;
    private BossConfig scaledConfig;
    private boolean scaledAscended;
    private int battleTicks, parryCount, wispCooldown = 140, lastStancePressureTick, watchHoldTicks;
    private boolean anyPlayerDamaged, bonusHornDropped;
    private BlockPos altarPos;
    private final Battle.Chain chain = new Battle.Chain();
    private final CombatMechanics.ExchangeTracker exchanges = new CombatMechanics.ExchangeTracker();
    private final DragonTerrain terrain = new DragonTerrain();
    private int rite, riteLength, shieldTicks, flybyCooldown, ambientStormTick;
    private boolean introduced, breaching, heavyFrame, impactPending, crashPending, pearlDisrupted;
    private Vec3 flybyGoal, impact;
    private int flybyTicks;
    private boolean gustFired;
    private static final String[] TITLES = { "", "云海初醒", "寒潮覆野", "霜天无极" };
    private static final BossEvent.BossBarColor[] COLORS = { null, BossEvent.BossBarColor.WHITE,
            BossEvent.BossBarColor.BLUE, BossEvent.BossBarColor.PURPLE };
    static final String STANDARD_PREFIX = "§f霁雪 §7· §b", ASCENDED_PREFIX = "§d天劫真龙 · 霁雪 §7· §d";
    private int barPhase, barStance;
    private String barCue;
    private boolean barAscended;
    private final ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.literal("霁雪 · 白龙"), COLORS[1],
            BossEvent.BossBarOverlay.NOTCHED_10);
    private final Set<UUID> touched = new HashSet<>();
    private final Map<UUID, Integer> lastContact = new HashMap<>();
    private final List<Vec3> marks = new ArrayList<>();
    private Vec3 home, goal, axis = new Vec3(0, 0, 1), launch = Vec3.ZERO, dashStart = Vec3.ZERO, dashP0 = Vec3.ZERO,
            dashP1 = Vec3.ZERO, dashP2 = Vec3.ZERO, lanceStart2 = Vec3.ZERO, lanceGoal2 = Vec3.ZERO,
            velocity = Vec3.ZERO, accel = Vec3.ZERO;
    private int phase = 1, turn, wind, windTotal = 40, active, rest, wait = 16;
    private double ground, smoothTerrainY, groundClearance = 4.0;
    private boolean terrainInit;
    private Move cast, last;
    private boolean lastHit, landed, assisted;
    private float incoming;
    private float yawVel, castYaw, lanceYaw2;
    private static final BlockParticleOption BLUE_ICE_SHARD = new BlockParticleOption(ParticleTypes.BLOCK,
            Blocks.BLUE_ICE.defaultBlockState());
    private static final BlockParticleOption ICE_PILLAR = new BlockParticleOption(ParticleTypes.DUST_PILLAR,
            Blocks.PACKED_ICE.defaultBlockState());
    private static final DustColorTransitionOptions FROST_SPARK = new DustColorTransitionOptions(0x7AFFEE, 0xFFBD56,
            1.15F);
    private double orbit, idlePhase, idleBearing;
    private int orbitHand = 1;
    private int idle;
    private boolean watchingFoe, resyncOrbit;
    private UUID quarry;
    private UUID lastAttackerId;
    private int lastAttackedTick = -1000;
    private List<LivingEntity> cachedFoes = List.of();

    // Client-side interpolated heading state for silky 60-240fps rendering.
    private float renderPrevHeading, renderCurHeading;
    private boolean headingInit;

    // Server-side 16-part articulated hitboxes & self-physics proxy.
    private final DragonPart[] parts = new DragonPart[Flight.PART_COUNT];
    private Flight serverFlight;
    private int lastStanceTick = -1;
    private UUID lastStanceAttacker;
    private float lastStanceGain;

    public WhiteDragon(EntityType<? extends WhiteDragon> type, Level world) {
        super(type, world);
        setNoGravity(true);
        setPersistenceRequired();
        xpReward = 140;
    }

    public static AttributeSupplier.Builder attributes() {
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, 480)
                .add(Attributes.ARMOR, 10).add(Attributes.ARMOR_TOUGHNESS, 4.0).add(Attributes.ATTACK_DAMAGE, 12)
                .add(Attributes.FOLLOW_RANGE, 56).add(Attributes.MOVEMENT_SPEED, .30)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1);
    }

    /** Small 2-tick interpolation buffer prevents periodic 400-tick sync jumps while C2 springs absorb phase beats. */
    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return SteppedInterpolationHandler.create(this, 2);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(CAST_X, 0L);
        b.define(CAST_Z, 0L);
        b.define(YAW, 0F);
        b.define(AIM, 0F);
        b.define(CAST, 0);
        b.define(CLOCK, 0);
        b.define(FLASH, 0);
        b.define(FLOOR, 0F);
        b.define(POSTURE, 0);
        b.define(POINTS, 0);
        b.define(WATCH, -1);
        b.define(PARTS_ACTIVE, false);
        b.define(CONTACT, 0);
        b.define(STANCE_SYNC, 0);
        b.define(STAGGER_SYNC, 0);
        b.define(CUE, 0);
        b.define(CUE_OFFSET, new org.joml.Vector3f());
        b.define(ASCENDED, false);
        b.define(ENGAGED, false);
        for (var key : STAMPS)
            b.define(key, new org.joml.Vector3f());
    }

    /** Configures standard vs. Ascended Eclipse encounter scaling and optional Altar link. */
    void configureEncounter(boolean ascended, BlockPos altar) {
        entityData.set(ASCENDED, ascended);
        this.altarPos = altar == null ? null : altar.immutable();
        applyEncounterScaling(1);
        setHealth(getMaxHealth());
        bar.setProgress(1F);
        if (ascended)
            bar.setColor(BossEvent.BossBarColor.PURPLE);
    }

    private void applyEncounterScaling(int partyCount) {
        BossConfig config = BossConfig.get();
        boolean ascended = isAscended();
        if (partyCount <= scaledParty && scaledConfig == config && scaledAscended == ascended)
            return;
        scaledConfig = config;
        scaledAscended = ascended;
        scaledParty = Math.max(scaledParty, partyCount);
        float targetMax = config.scaledMaxHealth(480F, scaledParty, ascended);
        var attr = getAttribute(Attributes.MAX_HEALTH);
        if (attr != null && Math.abs(attr.getBaseValue() - targetMax) > 0.5) {
            float ratio = Math.clamp(getHealth() / Math.max(1F, getMaxHealth()), 0F, 1F);
            attr.setBaseValue(targetMax);
            setHealth(getMaxHealth() * ratio);
        }
    }

    private int stanceThreshold() {
        return BossConfig.get().scaledStanceThreshold(scaledParty, isAscended());
    }

    private void emitCue(int kind, Vec3 worldPos) {
        // Entity data sends only the last value per tick. Keep the most important impact and its position together.
        long now = level().getGameTime();
        if (lastCueTime == now
                && Presentation.cuePriority(kind) < Presentation.cuePriority(Presentation.cueKind(cuePacked())))
            return;
        lastCueTime = now;
        Vec3 rel = worldPos == null ? Vec3.ZERO : worldPos.subtract(position());
        entityData.set(CUE_OFFSET, new org.joml.Vector3f((float) rel.x, (float) rel.y, (float) rel.z));
        entityData.set(CUE, Presentation.packCue(++cueSeq, kind));
    }

    void face(float yaw) {
        entityData.set(YAW, yaw);
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    Flight flight;

    @Override
    public boolean isPickable() {
        return !entityData.get(PARTS_ACTIVE);
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel s) {
            if (isAlive())
                updateServerPhysics(s);
            else
                discardParts();
            return;
        }
        float h = heading();
        if (!headingInit) {
            renderPrevHeading = renderCurHeading = h;
            headingInit = true;
        } else {
            renderPrevHeading = renderCurHeading;
            renderCurHeading = h;
        }
        if (flight == null)
            flight = new Flight();
        flight.clientTickFallback(this);
    }

    float heading() {
        return entityData.get(YAW);
    }

    float heading(float partial) {
        if (!headingInit)
            return heading();
        float delta = (float) Math.IEEEremainder(renderCurHeading - renderPrevHeading, 360F);
        return renderPrevHeading + delta * Math.clamp(partial, 0F, 1F);
    }

    int casting() {
        return entityData.get(CAST);
    }

    private static double smoothstep(double x) {
        x = Math.clamp(x, 0.0, 1.0);
        return x * x * (3.0 - 2.0 * x);
    }

    private void drive(Vec3 desired, double thrust, double response, double drag) {
        integrate(desired, thrust, response, drag, true, 0);
    }

    /** Cruise and attack share one momentum update, including drag and lift. */
    private void integrate(Vec3 desired, double thrust, double response, double drag, boolean powered,
            double cruiseSpeed) {
        Vec3 force = desired.subtract(velocity);
        double mag = force.length();
        if (mag > thrust)
            force = force.scale(thrust / mag);
        accel = accel.lerp(force, response);
        Vec3 next = velocity.add(accel);
        double speed = velocity.length();
        if (speed > 1e-3) {
            Vec3 direction = velocity.scale(1.0 / speed);
            Vec3 forward = Vec3.directionFromRotation(0, heading()).scale(.55).add(direction.scale(.45)).normalize();
            Vec3 along = forward.scale(velocity.dot(forward));
            Vec3 side = velocity.subtract(along);
            double dragAlong = drag + (powered ? .032 : .042) * along.length();
            double dragSide = powered ? .07 + .26 * side.length() : .11 + .34 * side.length();
            double gravity = (powered ? .018 : .022) * (direction.y < 0 ? 1 : .62)
                    * direction.y * smoothstep((speed - .08) / .20);
            next = next.subtract(along.scale(dragAlong)).subtract(side.scale(dragSide)).subtract(direction.scale(gravity));
        }
        if (!powered) {
            if (desired.y >= -.05 && speed > .12 && groundClearance < 3.6)
                next = next.add(0, .0075 * smoothstep((3.6 - groundClearance) / 2.2)
                        * smoothstep((speed - .10) / .20), 0);
            double cap = Math.max(cruiseSpeed * 1.38, speed * .92);
            if (next.lengthSqr() > cap * cap)
                next = next.scale(cap / next.length());
        }
        velocity = PursuitPath.brake(velocity, next, powered || broken > 0);
    }

    private void charge(ServerLevel s, Vec3 end, int step, int duration, float yaw) {
        Vec3 to = end.subtract(position());
        double left = to.length(), time = Math.max(1, duration - step);
        // Steep sky-to-earth dive, blast through the bite zone, then pull sharply back up into the clouds.
        double speed = Math.min(3.15, Math.min(1.05 + step, Math.max(.55, left / time * 1.72)));
        double lift = smoothstep((step - duration + 4) / 4.);
        Vec3 desired = to.normalize().scale(speed).add(0, .58 * lift - .15 * (1 - lift), 0);
        if (to.horizontal().dot(Vec3.directionFromRotation(0, yaw)) < 0)
            desired = Vec3.directionFromRotation(0, yaw).scale(.78).add(0, .46, 0);
        if (!terrain.allowed(s)) {
            double floor = bilinearTerrain(s, getX() + desired.x, getZ() + desired.z, getY());
            desired = desired.with(Direction.Axis.Y, Math.max(desired.y, Math.min(.74, floor + .45 - getY())));
        }
        drive(desired, step < 3 ? 0.68 : 0.48, 0.46, 0.024);
        if (velocity.horizontalDistanceSqr() > .004)
            look(velocity, 11F, 1.9F);
        else
            lookYaw(yaw, 9F, 1.6F);
    }

    private void plunge(Vec3 center, int remaining) {
        Vec3 delta = center.subtract(position());
        double speed = Math.clamp(delta.length() / Math.max(1, remaining) * 1.62, .35, 2.95);
        drive(delta.normalize().scale(speed), 0.62, 0.46, 0.034);
        if (velocity.horizontalDistanceSqr() > .02)
            look(velocity, 8.5F, 1.5F);
    }

    private static Vec3 bezier(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double u = 1.0 - t;
        return p0.scale(u * u * u).add(p1.scale(3 * u * u * t)).add(p2.scale(3 * u * t * t)).add(p3.scale(t * t * t));
    }

    private void look(Vec3 dir, float maxSpeed, float maxAccel) {
        if (dir.horizontalDistanceSqr() < .0001)
            return;
        lookYaw((float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), maxSpeed, maxAccel);
    }

    private void lookYaw(float wanted, float maxSpeed, float maxAccel) {
        float delta = (float) Math.IEEEremainder(wanted - heading(), 360F);
        double spd = velocity.horizontalDistance();
        float aeroMax = (float) (maxSpeed / (1.0 + 0.65 * spd));
        float desiredVel = Math.clamp(delta * 0.17F, -aeroMax, aeroMax);
        yawVel *= 0.92F;
        float dv = Math.clamp(desiredVel - yawVel, -maxAccel, maxAccel);
        yawVel += dv;
        if (Math.abs(delta) < 0.10F && Math.abs(yawVel) < 0.15F) {
            yawVel = 0F;
            face(wanted);
            return;
        }
        face(heading() + yawVel);
    }

    // Allow a free pass to coast after a power stroke. Keep the original
    // stopping authority at obstacles, on reversals and near the waypoint.
    private void cruise(Vec3 dst, double speed, double maxAccel, double slowRadius, float yawLimit, float yawAccel) {
        Vec3 path = dst.subtract(position());
        double coast = PursuitPath.coast(path, velocity, speed, slowRadius);
        steer(dst, coast, maxAccel, slowRadius);
        if (velocity.horizontalDistanceSqr() < .003) {
            yawVel *= .75f;
            return;
        }
        // Look a few ticks into the bend, with bounded lead through reversals.
        Vec3 nose = PursuitPath.lead(velocity, path);
        look(nose, yawLimit, yawAccel);
    }

    /** Aerodynamic flight steering: finite-jerk thrust, anisotropic quadratic drag, PE<->KE exchange, and ground-effect cushion. */
    private void steer(Vec3 dst, double maxSpeed, double maxAccel, double slowRadius) {
        Vec3 d = dst.subtract(position());
        double dist = d.length();
        Vec3 desired;
        if (dist < 0.015) {
            desired = Vec3.ZERO;
        } else {
            double ramp = dist >= slowRadius ? 1.0 : smoothstep(dist / Math.max(0.5, slowRadius));
            desired = d.scale((maxSpeed * ramp) / dist);
        }
        integrate(desired, maxAccel, .28, 0, false, maxSpeed);
    }

    private double terrainTop(ServerLevel s, double x, double z, double refY) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        // Cruise altitude is above the local cave probe. Resolve open sky
        // against the surface, never against a fictitious floor six blocks down.
        int surface = s.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        if (surface > s.getMinY() && surface < refY - 11)
            return surface;
        int top = Math.min(s.getMaxY() - 1, Mth.floor(refY) + 4);
        int bot = Math.max(s.getMinY(), Mth.floor(refY) - 12);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = top; y >= bot; y--) {
            BlockState st = s.getBlockState(pos.set(bx, y, bz));
            if (st.isAir())
                continue;
            VoxelShape shape = st.getCollisionShape(s, pos);
            if (!shape.isEmpty())
                return y + shape.max(Direction.Axis.Y);
        }
        return refY - 6.0;
    }

    private double bilinearTerrain(ServerLevel s, double x, double z, double refY) {
        double gx = x - 0.5, gz = z - 0.5;
        int x0 = Mth.floor(gx), z0 = Mth.floor(gz);
        double fx = gx - x0, fz = gz - z0;
        double h00 = terrainTop(s, x0 + 0.5, z0 + 0.5, refY);
        double h10 = terrainTop(s, x0 + 1.5, z0 + 0.5, refY);
        double h01 = terrainTop(s, x0 + 0.5, z0 + 1.5, refY);
        double h11 = terrainTop(s, x0 + 1.5, z0 + 1.5, refY);
        double base = Math.min(Math.min(h00, h10), Math.min(h01, h11));
        h00 = Math.min(h00, base + 2.5);
        h10 = Math.min(h10, base + 2.5);
        h01 = Math.min(h01, base + 2.5);
        h11 = Math.min(h11, base + 2.5);
        double hx0 = h00 + (h10 - h00) * fx;
        double hx1 = h01 + (h11 - h01) * fx;
        return hx0 + (hx1 - hx0) * fz;
    }

    /** Keeps flight waypoints safely above bilinear terrain with forward lookahead so climbs/dives are silky smooth. */
    private Vec3 safePoint(ServerLevel s, Vec3 target, double minClearance) {
        double here = bilinearTerrain(s, target.x, target.z, target.y);
        Vec3 hVel = velocity.horizontal();
        double sampleY = here;
        if (hVel.lengthSqr() > 0.0025) {
            Vec3 ahead = target.add(hVel.normalize().scale(5.0));
            double front = bilinearTerrain(s, ahead.x, ahead.z, target.y);
            sampleY = Math.max(here, here * 0.45 + front * 0.55);
        }
        if (!terrainInit) {
            smoothTerrainY = sampleY;
            terrainInit = true;
        } else {
            double dy = Math.clamp(sampleY - smoothTerrainY, -0.6, 0.6);
            smoothTerrainY += dy * 0.28;
        }
        double floorY = Math.max(here, smoothTerrainY);
        groundClearance = Math.max(0.0, getY() - floorY);
        double y = Math.max(target.y, floorY + minClearance);
        int bx = Mth.floor(target.x), bz = Mth.floor(target.z);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dy = 2; dy <= 5; dy++) {
            int cy = Mth.floor(y) + dy;
            if (cy >= s.getMaxY())
                break;
            BlockState st = s.getBlockState(pos.set(bx, cy, bz));
            if (!st.isAir() && !st.getCollisionShape(s, pos).isEmpty()) {
                y = Math.min(y, cy - 3.6);
                y = Math.max(y, floorY + 1.4);
                break;
            }
        }
        Vec3 out = new Vec3(target.x, y, target.z);
        AABB box = getDimensions(getPose()).makeBoundingBox(out);
        if (!s.noBlockCollision(this, box)) {
            for (double lift = 1.5; lift <= 6.0; lift += 1.5) {
                Vec3 higher = out.add(0, lift, 0);
                if (s.noBlockCollision(this, getDimensions(getPose()).makeBoundingBox(higher)))
                    return higher;
            }
        }
        return out;
    }

    @Override
    public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        if (distanceToSqr(p) < 64 * 64)
            bar.addPlayer(p);
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer p) {
        super.stopSeenByPlayer(p);
        bar.removePlayer(p);
    }

    @Override
    public void onRemoval(Entity.RemovalReason why) {
        discardParts();
        bar.removeAllPlayers();
        super.onRemoval(why);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean causeFallDamage(double f, float m, DamageSource d) {
        return false;
    }

    @Override
    public void travel(Vec3 ignored) {
        if (level() instanceof ServerLevel s && isAlive() && !isNoAi()) {
            // Vanilla collision must see the cleared leading edge on this very tick.
            terrain.breach(s, this, velocity, heavyFrame);
            setDeltaMovement(velocity);
            move(MoverType.SELF, velocity);
            setDeltaMovement(Vec3.ZERO);
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput v) {
        super.addAdditionalSaveData(v);
        Vec3 h = home == null ? position() : home;
        v.putDouble("NestX", h.x);
        v.putDouble("NestY", h.y);
        v.putDouble("NestZ", h.z);
        v.putFloat("FacingCloud", heading());
        v.putInt("Turn", turn);
        v.putInt("CloudPhase", phase);
        v.putBoolean("Awakened", introduced);
        v.putBoolean("ShapedArena", terrain.shapedArena);
        v.putBoolean("Ascended", isAscended());
        v.putInt("ScaledParty", scaledParty);
        if (altarPos != null) {
            v.putInt("AltarX", altarPos.getX());
            v.putInt("AltarY", altarPos.getY());
            v.putInt("AltarZ", altarPos.getZ());
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput v) {
        super.readAdditionalSaveData(v);
        // /summon can deserialize before it applies the requested position.
        // Only restore an explicit nest. Otherwise initialize it on first AI tick.
        double nx = v.getDoubleOr("NestX", Double.NaN), ny = v.getDoubleOr("NestY", Double.NaN),
                nz = v.getDoubleOr("NestZ", Double.NaN);
        home = Double.isFinite(nx) && Double.isFinite(ny) && Double.isFinite(nz) ? new Vec3(nx, ny, nz) : null;
        float f = v.getFloatOr("FacingCloud", getYRot());
        face(f);
        entityData.set(AIM, f);
        turn = v.getIntOr("Turn", 0);
        phase = Math.clamp(v.getIntOr("CloudPhase", 1), 1, 3);
        introduced = v.getBooleanOr("Awakened", turn > 0);
        terrain.shapedArena = v.getBooleanOr("ShapedArena", false);
        entityData.set(ASCENDED, v.getBooleanOr("Ascended", false));
        scaledParty = Math.max(1, v.getIntOr("ScaledParty", 1));
        scaledConfig = null;
        int ax = v.getIntOr("AltarX", Integer.MIN_VALUE);
        if (ax != Integer.MIN_VALUE)
            altarPos = new BlockPos(ax, v.getIntOr("AltarY", 0), v.getIntOr("AltarZ", 0));
        bar.setColor(COLORS[phase]);
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource d) {
        return DragonVoice.HURT;
    }

    @Override
    protected SoundEvent getDeathSound() {
        return DragonVoice.DEATH;
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource src, boolean playerKill) {
        super.dropCustomDeathLoot(level, src, playerKill);
        if (playerKill) {
            boolean asc = isAscended();
            spawnAtLocation(level, new ItemStack(Jixue.HEART));
            spawnAtLocation(level, new ItemStack(ModItems.FROST_SCALE, (asc ? 7 : 5) + random.nextInt(3)));
            spawnAtLocation(level, new ItemStack(ModItems.THUNDER_HORN, (asc ? 2 : 1) + (broken > 0 ? 1 : 0)));
            spawnAtLocation(level, new ItemStack(Items.PRISMARINE_CRYSTALS, 6 + random.nextInt(5)));
            if (asc)
                spawnAtLocation(level, new ItemStack(ModBlocks.DRAGON_TROPHY));
        }
    }

    private boolean isHostileLiving(Entity e) {
        if (!(e instanceof LivingEntity le) || le == this || !le.isAlive() || le.isRemoved() || le.isSpectator()
                || !le.isAttackable())
            return false;
        if (le instanceof WhiteDragon || le instanceof StormWispEntity || le instanceof ArmorStand
                || Regent.isMaiden(le))
            return false;
        return !(le instanceof Player p && (p.isCreative() || p.isSpectator()));
    }

    boolean validTarget(LivingEntity e) {
        return isHostileLiving(e) && home != null && e.distanceToSqr(home) < 54 * 54 && distanceToSqr(e) < 56 * 56;
    }

    LivingEntity currentTarget(ServerLevel level) {
        if (quarry == null)
            return null;
        Entity e = level.getEntity(quarry);
        return e instanceof LivingEntity le && validTarget(le) ? le : null;
    }

    @Override
    public boolean hurtServer(ServerLevel world, DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker == this || (attacker instanceof DragonPart dp && dp.isPartOf(this)))
            return false;
        float before = getHealth();
        boolean took = super.hurtServer(world, source, amount * (broken > 0 ? 1.8F : rest > 0 ? 1.35F : 1F));
        if (took) {
            incoming += Math.max(0, before - getHealth());
            updateBarProgress();
        }
        if (took && isHostileLiving(attacker) && isAlive()) {
            lastAttackerId = attacker.getUUID();
            lastAttackedTick = tickCount;
            if (broken == 0) {
                stance += Math.min(22, Math.round((before - getHealth()) * (wind > 0 ? 1.55F : 0.92F)));
                lastStancePressureTick = tickCount;
                if (stance >= stanceThreshold() && rite == 0)
                    shatter(world);
            }
        }
        return took;
    }

    boolean hurtPart(ServerLevel world, DragonPart part, DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker == this || (attacker instanceof DragonPart dp && dp.isPartOf(this)))
            return false;
        Flight.PartSpec spec = part.spec();
        boolean plungeCrit = attacker instanceof ServerPlayer sp
                && CombatMechanics.isAerialPlungeCrit(part.isWeakpoint(), sp.onGround(), sp.getDeltaMovement().y,
                        (float) sp.fallDistance);
        float postureMult = part.isWeakpoint()
                ? (broken > 0 ? 1.8F : rest > 0 ? 1.35F : 1.0F)
                : (broken > 0 ? 1.35F : rest > 0 ? 1.15F : 1.0F);
        if (plungeCrit)
            postureMult *= CombatMechanics.PLUNGE_DAMAGE_MULTIPLIER;
        float before = getHealth();
        boolean took = super.hurtServer(world, source, amount * spec.damageScale() * postureMult);
        if (!took)
            return false;
        float dealt = Math.max(0F, before - getHealth());
        incoming += dealt;
        updateBarProgress();
        Vec3 hitPos = part.center();
        if (isHostileLiving(attacker) && isAlive()) {
            lastAttackerId = attacker.getUUID();
            lastAttackedTick = tickCount;
            if (broken == 0) {
                float rawStance = Math.round(dealt * (wind > 0 ? 1.55F : 0.92F)) * spec.stanceScale();
                float gain = Math.clamp(rawStance, 1F, 22F);
                if (tickCount != lastStanceTick || !attacker.getUUID().equals(lastStanceAttacker)) {
                    lastStanceTick = tickCount;
                    lastStanceAttacker = attacker.getUUID();
                    lastStanceGain = 0F;
                }
                if (gain > lastStanceGain) {
                    stance += Math.round(gain - lastStanceGain);
                    lastStanceGain = gain;
                }
                lastStancePressureTick = tickCount;
                if (plungeCrit)
                    stance += CombatMechanics.PLUNGE_BONUS_STANCE;
                int age = active > 0 ? cast.duration() - active : -1;
                if (active > 0 && Battle.breaksReturn(cast, clock(), part.isWeakpoint(), dealt))
                    stance = stanceThreshold();
                if (CombatMechanics.triggersPearlDisruption(cast, wind, active, age, pearlDisrupted, part.isWeakpoint(),
                        dealt)) {
                    pearlDisrupted = true;
                    stance += CombatMechanics.PEARL_DISRUPT_STANCE;
                    entityData.set(FLASH, 20);
                    emitCue(Presentation.ORB_BREAK, hitPos);
                    if (attacker instanceof ServerPlayer sp)
                        Advancements.grant(sp, "pearl_disrupt");
                    soundAt(world, hitPos, DragonVoice.EXPOSED, 1.05F, 1.18F);
                    soundAt(world, hitPos, ICE_CRACK, 1.4F, 1.45F);
                    world.sendParticles(ParticleTypes.ELECTRIC_SPARK, hitPos.x, hitPos.y, hitPos.z, 36, .7, .7, .7,
                            .22);
                    world.sendParticles(ParticleTypes.END_ROD, hitPos.x, hitPos.y, hitPos.z, 24, .55, .55, .55, .14);
                    world.sendParticles(FROST_SPARK, hitPos.x, hitPos.y, hitPos.z, 28, .65, .65, .65, .12);
                }
                if (stance >= stanceThreshold() && rite == 0)
                    shatter(world);
            }
        }
        if (part.isWeakpoint()) {
            world.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 18 : 10, 0.38, 0.38,
                    0.38, 0.16);
            world.sendParticles(ParticleTypes.END_ROD, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 12 : 5, 0.30, 0.30,
                    0.30, 0.07);
            if (plungeCrit || broken > 0 || rest > 0) {
                world.sendParticles(FROST_SPARK, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 22 : 12, 0.45, 0.38, 0.45,
                        0.12);
                if (broken < 64) {
                    soundAt(world, hitPos, SoundEvents.AMETHYST_BLOCK_CHIME, .66F, plungeCrit ? 1.48F : 1.28F);
                    soundAt(world, hitPos, SoundEvents.PLAYER_ATTACK_CRIT, .85F, plungeCrit ? 1.08F : .88F);
                }
                if (plungeCrit || dealt >= 4F)
                    emitCue(Presentation.CRIT_HEAD, hitPos);
            }
        } else {
            world.sendParticles(BLUE_ICE_SHARD, hitPos.x, hitPos.y, hitPos.z, 6, 0.35, 0.35, 0.35, 0.09);
            world.sendParticles(ParticleTypes.SNOWFLAKE, hitPos.x, hitPos.y, hitPos.z, 5, 0.30, 0.30, 0.30, 0.04);
        }
        return true;
    }

    private void ensureParts(ServerLevel s) {
        boolean ready = true;
        for (int i = 0; i < Flight.PART_COUNT; i++) {
            DragonPart part = parts[i];
            if (part == null || part.isRemoved()) {
                part = new DragonPart(Jixue.PART, s);
                part.attach(this, i);
                Vec3 c = serverFlight != null ? serverFlight.partCenter(position(), i)
                        : position().add(0, Flight.RENDER_Y_OFFSET, 0);
                part.syncToCenter(c);
                part.setOldPosAndRot();
                if (s.addFreshEntity(part))
                    parts[i] = part;
                else {
                    parts[i] = null;
                    ready = false;
                }
            }
        }
        if (entityData.get(PARTS_ACTIVE) != ready)
            entityData.set(PARTS_ACTIVE, ready);
    }

    private void discardParts() {
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] != null && !parts[i].isRemoved())
                parts[i].discard();
            parts[i] = null;
        }
        if (!level().isClientSide() && entityData.get(PARTS_ACTIVE))
            entityData.set(PARTS_ACTIVE, false);
    }

    private void updateServerPhysics(ServerLevel s) {
        if (serverFlight == null)
            serverFlight = new Flight();
        serverFlight.stepServer(this);
        org.joml.Vector3f push = serverFlight.headTerrainPush();
        if (push.lengthSquared() > 1e-4f) {
            velocity = velocity.add(push.x * 0.25, Math.max(0.0, push.y * 0.30), push.z * 0.25);
        }
        ensureParts(s);
        for (int i = 0; i < Flight.PART_COUNT; i++) {
            if (parts[i] != null && !parts[i].isRemoved()) {
                parts[i].syncToCenter(serverFlight.partCenter(position(), i));
            }
        }
        boolean fighting = quarry != null && rite == 0 && !isNoAi();
        if (fighting) {
            if (impactPending) {
                // Never excavate remote ground if a protected roof stopped the dive.
                if (Math.abs(getY() - ground) < 3.8 && position().subtract(launch).horizontalDistance() < 3.5)
                    impact = new Vec3(launch.x, ground, launch.z);
                impactPending = false;
            }
            if (crashPending && goal != null && getY() <= goal.y + .45) {
                impact = new Vec3(getX(), goal.y - .35, getZ());
                crashPending = false;
                emitCue(Presentation.CRASH, impact);
                soundAt(s, impact, DragonVoice.SLAM, .72F, .86F);
                s.sendParticles(ICE_PILLAR, impact.x, impact.y + .2, impact.z, 24, 1.6, .2, 1.6, .16);
                s.sendParticles(BLUE_ICE_SHARD, impact.x, impact.y + .4, impact.z, 28, 1.8, .5, 1.8, .18);
                s.sendParticles(ParticleTypes.SMALL_GUST, impact.x, impact.y + .8, impact.z, 3, 1.0, .2, 1.0, .04);
            }
        }
        int eclipseTick = fighting && cast == Move.ECLIPSE && active > 0 ? clock() - Battle.SLAM : -1;
        terrain.tick(s, this, parts, heavyFrame, fighting ? impact : null, eclipseTick);
        resolveBodyPhysics(s);
    }

    boolean clearMovingSpine(Vec3 origin, org.joml.Vector3f[] next, org.joml.Vector3f[] previous,
            org.joml.Vector3f travel) {
        return level() instanceof ServerLevel s && terrain.clearSpine(s, this, origin, next, previous, travel);
    }

    private void resolveBodyPhysics(ServerLevel s) {
        if (serverFlight == null || !serverFlight.hasPose())
            return;
        if ((tickCount & 31) == 0)
            lastContact.values().removeIf(t -> tickCount - t >= 8);
        AABB bounds = serverFlight.worldBounds();
        for (LivingEntity e : s.getEntitiesOfClass(LivingEntity.class, bounds, this::isHostileLiving)) {
            // One contact, one impulse. Do not carry a player through sixteen consecutive boxes.
            if (tickCount - lastContact.getOrDefault(e.getUUID(), -8) < 8)
                continue;
            AABB eb = e.getBoundingBox();
            AABB contactBox = eb.inflate(0.12);
            DragonPart best = null;
            double bestD2 = Double.POSITIVE_INFINITY;
            Vec3 ec = eb.getCenter();
            for (DragonPart part : parts) {
                if (part == null || part.isRemoved())
                    continue;
                if (!part.getBoundingBox().intersects(contactBox))
                    continue;
                double d2 = part.center().distanceToSqr(ec);
                if (d2 < bestD2) {
                    bestD2 = d2;
                    best = part;
                }
            }
            if (best == null)
                continue;
            Vec3 pc = best.center();
            Vec3 pVel = best.moveDelta();
            double dx = ec.x - pc.x, dz = ec.z - pc.z;
            double hLen = Math.hypot(dx, dz);
            double nx, nz;
            if (hLen > 1e-4) {
                nx = dx / hLen;
                nz = dz / hLen;
            } else {
                double pLen = pVel.horizontalDistance();
                if (pLen > 1e-4) {
                    nx = -pVel.z / pLen;
                    nz = pVel.x / pLen;
                } else {
                    nx = 1.0;
                    nz = 0.0;
                }
            }
            lastContact.put(e.getUUID(), tickCount);
            double strength = rest > 0 ? .08 : best.isWeakpoint() ? .30 : .21;
            Vec3 impulse = new Vec3(nx * strength + pVel.x * .14, 0, nz * strength + pVel.z * .14);
            double cap = rest > 0 ? .1 : .42;
            if (impulse.lengthSqr() > cap * cap)
                impulse = impulse.normalize().scale(cap);
            double py = ec.y >= pc.y - .3 && e.onGround() && rest == 0 ? .1 : 0;
            e.push(impulse.x, py, impulse.z);
            if (e instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
    }

    @Override
    public void die(DamageSource source) {
        discardParts();
        if (level() instanceof ServerLevel s && isAliveOrDying()) {
            emitCue(Presentation.DEATH, getEyePosition());
            soundAt(s, position(), SoundEvents.LIGHTNING_BOLT_THUNDER, 1.25F, .62F);
            s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 60, 2.4, 1.5, 2.4, .13);
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getEyeY(), getZ(), 150, 2.6, 2.2, 2.6, .24);
            s.sendParticles(FROST_SPARK, getX(), getEyeY(), getZ(), 64, 2.0, 1.6, 2.0, .14);
            bar.setProgress(0);
            for (var py : ModBlocks.nearbyPylons(s, position(), 56.0))
                py.fadeOut(s, 14);
            boolean noHit = !anyPlayerDamaged && battleTicks > 60;
            if (altarPos != null && s.isLoaded(altarPos)
                    && s.getBlockEntity(altarPos) instanceof ModBlocks.AltarEntity altar) {
                altar.recordVictory(battleTicks, parryCount, noHit);
            }
            for (ServerPlayer sp : bar.getPlayers()) {
                Advancements.grant(sp, "slay_dragon");
                if (isAscended())
                    Advancements.grant(sp, "slay_ascended");
                if (noHit)
                    Advancements.grant(sp, "no_hit");
            }
        }
        super.die(source);
    }

    /** Called by SkyPearlEntity / MirrorAegis retribution beam hits. */
    void onOrbRicochetHit(ServerLevel level, ServerPlayer player, float damage, Vec3 hitPos) {
        if (!isAlive())
            return;
        super.hurtServer(level, damageSources().playerAttack(player), damage);
        updateBarProgress();
        stance += 18;
        lastStancePressureTick = tickCount;
        int age = active > 0 ? cast.duration() - active : -1;
        if (CombatMechanics.triggersPearlDisruption(cast, wind, active, age, pearlDisrupted, true, damage)) {
            pearlDisrupted = true;
            stance += CombatMechanics.PEARL_DISRUPT_STANCE;
            emitCue(Presentation.ORB_BREAK, hitPos);
            Advancements.grant(player, "pearl_disrupt");
        }
        if (stance >= stanceThreshold() && rite == 0 && broken == 0)
            shatter(level);
    }

    /** Called when a player shatters or deflects a Storm Wisp in Ascended Eclipse mode. */
    void onWispBacklash(ServerLevel level, ServerPlayer player, float damage, int stanceGain) {
        if (!isAlive())
            return;
        var src = player != null ? damageSources().playerAttack(player) : damageSources().lightningBolt();
        super.hurtServer(level, src, damage);
        updateBarProgress();
        stance += stanceGain;
        lastStancePressureTick = tickCount;
        entityData.set(FLASH, 16);
        emitCue(Presentation.ORB_BREAK, getEyePosition());
        if (stance >= stanceThreshold() && rite == 0 && broken == 0)
            shatter(level);
    }

    /** Attempts to mount the dragon's moving 16-part spine for a Horn Sever Execution (乘风登龙). */
    boolean tryMountSpine(ServerPlayer player, int slot) {
        if (!isAlive() || home == null || !valid(player))
            return false;
        if (broken == 0 && rest == 0 && player.onGround())
            return false;
        if (!exchanges.startSpineRide(player.getUUID(), slot))
            return false;
        player.sendOverlayMessage(Component.literal("§6踏鳞登背！  §7·  §f直冲龙首逆鳞，挥击触发「天坠断角」！"));
        playSound(SoundEvents.BREEZE_SLIDE, 1.0F, 1.35F);
        return true;
    }

    private boolean isAliveOrDying() {
        return deathTime == 0 && !isRemoved();
    }

    private void say(String line) {
        for (ServerPlayer p : bar.getPlayers())
            p.sendOverlayMessage(Component.literal(line));
    }

    static String phaseTitle(int phase) {
        return TITLES[phase];
    }

    String description() {
        String move = cast == null ? (rest > 0 ? "破绽" : "游弋") : cast.title;
        return "霁雪 · " + TITLES[phase] + "  " + Math.round(getHealth()) + "/" + Math.round(getMaxHealth())
                + "  第" + turn + "式  " + move + "  " + (assisted ? "GPT 战术" : "本地战术");
    }

    private void shatter(ServerLevel s) {
        if (!isAlive())
            return;
        cancelSequence();
        broken = rest = Presentation.STAGGER_DURATION;
        stance = 0;
        wait = 0;
        crashPending = true;
        entityData.set(CAST, 0);
        entityData.set(FLASH, 32);
        // Interrupt the attack immediately, but let the head carry momentum into the fall.
        Vec3 landing = position().add(PursuitPath.drift(velocity));
        double floorY = terrainTop(s, landing.x, landing.z, getY());
        goal = new Vec3(landing.x, floorY + .52, landing.z);
        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getEyeY(), getZ(), 52, 1.2, 1.1, 1.2, .18);
        s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 10, 1.0, .8, 1.0, .09);
        s.sendParticles(FROST_SPARK, getX(), getEyeY(), getZ(), 18, 1.1, .9, 1.1, .10);
        playSound(DragonVoice.SHATTER, 1F, 1F);
        soundAt(s, getEyePosition(), SoundEvents.WARDEN_SONIC_BOOM, .52F, .64F);
        soundAt(s, getEyePosition(), ICE_CRACK, 1.35F, .58F);
        emitCue(Presentation.SHATTER, getEyePosition());
        say("§6霁雪  §f……好。");
    }

    private boolean deflect(ServerLevel s, ServerPlayer p) {
        ItemStack use = p.getUseItem();
        boolean isMirror = use.is(ModItems.MIRROR_AEGIS);
        int window = isMirror ? 10 : 8;
        if (!p.isUsingItem() || (!use.is(Items.SHIELD) && !isMirror) || p.getTicksUsingItem() > window)
            return false;
        if (p.getLookAngle().normalize().dot(getEyePosition().subtract(p.getEyePosition()).normalize()) < .22)
            return false;
        CombatMechanics.ParryOutcome outcome = exchanges.recordParry(p.getUUID(), tickCount);
        parryCount++;
        if (isMirror)
            MirrorAegisItem.addCharge(use, 45);
        soundAt(s, p.position(), SoundEvents.ANVIL_LAND, .75F, outcome.chained() ? 1.48F : 1.34F);
        soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_CHIME, 1.1F, outcome.chained() ? 1.85F : 1.68F);
        soundAt(s, p.position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), .72F, .66F);
        Vec3 pos = p.getEyePosition().add(p.getLookAngle().scale(1.4));
        s.sendParticles(ParticleTypes.CRIT, pos.x, pos.y, pos.z, outcome.chained() ? 72 : 56, .24, .20, .24, .44);
        s.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y, pos.z, 40, .36, .28, .36, .20);
        s.sendParticles(FROST_SPARK, pos.x, pos.y, pos.z, 30, .32, .26, .32, .18);
        // Lightning Reversal (雷返共鸣): Storm Resonance buff + golden-frost counter-arc back to dragon's skull.
        ModEffects.applyStormResonance(p, 80, outcome.chained() ? 1 : 0);
        Vec3 head = getEyePosition();
        for (int i = 1; i <= 8; i++) {
            Vec3 arcPt = pos.lerp(head, i / 8.0);
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, arcPt.x, arcPt.y, arcPt.z, 3, .14, .14, .14, .04);
            if (i % 2 == 0)
                s.sendParticles(FROST_SPARK, arcPt.x, arcPt.y, arcPt.z, 2, .12, .12, .12, .02);
        }
        if (isAlive()) {
            super.hurtServer(s, damageSources().playerAttack(p), outcome.riposteDamage());
            updateBarProgress();
        }
        if (outcome.chained())
            Advancements.grant(p, "double_parry");
        stance += 42 + outcome.bonusStance();
        lastStancePressureTick = tickCount;
        entityData.set(FLASH, outcome.chained() ? 22 : 17);
        emitCue(Presentation.PARRY, pos);
        return true;
    }

    private void updateBarProgress() {
        bar.setProgress(Math.clamp(getHealth() / getMaxHealth(), 0F, 1F));
    }

    private void hud(ServerLevel s) {
        if (flash() > 0)
            entityData.set(FLASH, flash() - 1);
        if (contact() > 0)
            entityData.set(CONTACT, contact() - 1);
        if (broken > 0)
            broken--;
        if (echo > 0 && cast == null) {
            entityData.set(CLOCK, clock() + 1);
            if (--echo == 0)
                entityData.set(CAST, 0);
        }
        if (tickCount % 10 == 1) {
            for (ServerPlayer p : s.players()) {
                if (distanceToSqr(p) < 64 * 64)
                    bar.addPlayer(p);
                else
                    bar.removePlayer(p);
            }
        }
        updateBarProgress();
        int pState = rite > 0 ? Flight.ROARING : broken > 0 ? 2 : rest > 0 ? 1 : 0;
        if (entityData.get(POSTURE) != pState)
            entityData.set(POSTURE, pState);
        int clampedStance = Math.clamp(Math.round(stance * 100F / Math.max(1, stanceThreshold())), 0, 100);
        if (entityData.get(STANCE_SYNC) != clampedStance)
            entityData.set(STANCE_SYNC, clampedStance);
        if (entityData.get(STAGGER_SYNC) != broken)
            entityData.set(STAGGER_SYNC, broken);
        int age = active > 0 ? cast.duration() - active : -1;
        String cue = Battle.exposed(cast, age) ? "  §6逆鳞显露"
                : cast == Move.ECLIPSE && age >= Battle.FAULT_WARNING && age < Battle.AFTERSHOCK ? "  §b裂地回雷" : "";
        boolean ascended = isAscended();
        if (barPhase != phase || barStance != clampedStance || barAscended != ascended || !cue.equals(barCue)) {
            barPhase = phase;
            barStance = clampedStance;
            barAscended = ascended;
            barCue = cue;
            String prefix = ascended ? ASCENDED_PREFIX : STANDARD_PREFIX;
            bar.setName(Component.literal(prefix + TITLES[phase] + "  §6◇ " + clampedStance + "%" + cue));
        }
    }

    private boolean valid(ServerPlayer p) {
        return validTarget(p);
    }

    private Battle.State snapshot(LivingEntity focus, List<LivingEntity> foes) {
        return new Battle.State(phase, Math.round(getHealth() * 100 / getMaxHealth()),
                Math.round(focus.getHealth() * 100 / Math.max(1F, focus.getMaxHealth())),
                (int) Math.round(focus.position().subtract(position()).horizontalDistance()), foes.size(),
                focus.isBlocking(),
                (int) Math.min(200, Math.round(focus.getDeltaMovement().horizontalDistance() * 200)),
                Math.round(incoming), last, lastHit);
    }

    private static boolean isSwoopMove(Move m) {
        return m == Move.DASH || m == Move.TAIL || m == Move.FROST || m == Move.WAVE || m == Move.RING
                || m == Move.LANCE;
    }

    /** Dynamic body motion during active multi-tick moves (not frozen in place). */
    private void activeMotion(ServerLevel s, int age, Vec3 foe) {
        Vec3 originPos = dashStart != null ? dashStart : launch;
        double safeY = Math.max(originPos.y, ground + 2.4);
        Vec3 anchor = new Vec3(originPos.x, safeY, originPos.z);
        Vec3 right = new Vec3(axis.z, 0, -axis.x);
        switch (cast) {
        case DASH -> charge(s, goal, age, cast.duration(), castYaw);
        case TAIL -> {
            lookYaw(castYaw, 10F, 2.0F);
            double t = (double) age / Math.max(1, cast.duration());
            double whip = Math.sin(Math.PI * Math.pow(t, 0.72));
            Vec3 sway = new Vec3(anchor.x, ground + 2.4, anchor.z).add(right.scale(-0.95 * whip)).add(0, 0.35 * whip,
                    0);
            steer(safePoint(s, sway, 1.9), 0.20 + 0.24 * whip, 0.035 + 0.025 * whip, 1.8);
        }
        case FROST -> {
            // Elevated strafing dragon-breath arc: rain cryogenic fury down from 8 blocks overhead.
            double t = (double) age / Math.max(1, cast.duration());
            double sweepRad = Battle.breathAngle(age);
            lookYaw(castYaw - (float) Math.toDegrees(sweepRad), 14F, 3.0F);
            Vec3 glide = new Vec3(anchor.x, ground + 8.0 + 0.9 * Math.sin(Math.PI * t), anchor.z)
                    .add(right.scale(Math.sin(Math.PI * t) * 1.8));
            steer(safePoint(s, glide, 4.5), 0.28, 0.036, 2.2);
        }
        case RING -> {
            // High-energy funnel vortex: dive-coil from mid-air and spiral sharply back skyward, velocity-aligned.
            double u = (double) age / Math.max(1, cast.duration());
            double spinEnv = Math.sin(Math.PI * Math.pow(u, 0.78));
            orbit += (0.20 + 0.30 * spinEnv) * orbitHand;
            double funnelY = ground + 5.2 + 4.4 * (1.0 - spinEnv);
            Vec3 ringPos = new Vec3(launch.x + 7.6 * Math.cos(orbit), funnelY, launch.z + 7.6 * Math.sin(orbit));
            steer(safePoint(s, ringPos, 3.2), 0.56 + 0.52 * spinEnv, 0.075 + 0.060 * spinEnv, 1.4);
            if (velocity.horizontalDistanceSqr() > 0.004)
                look(velocity, 15F, 3.2F);
        }
        case WAVE -> {
            Vec3 floor = new Vec3(launch.x, ground + .32, launch.z);
            if (age < 4 || age >= 15 && age <= 24) {
                if (age == 15) {
                    emitCue(Presentation.DIVE_LOCK, position());
                    playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.15F, 0.62F);
                }
                plunge(floor, age < 4 ? 1 : 22 - age);
            } else if (age < 15) {
                // Vault dramatically back up 12 blocks skyward along a clean climbing curve (never crab-walk).
                Vec3 apex = floor.add(right.scale(4.2 * orbitHand)).add(axis.scale(-3.0)).add(0, 12.2, 0);
                steer(safePoint(s, apex, 4.0), 1.15, 0.19, 2.8);
                if (velocity.horizontalDistanceSqr() > 0.01)
                    look(velocity, 9.0F, 1.6F);
            } else {
                // Pull cleanly back up into the sky after the second slam.
                Vec3 exit = floor.add(axis.scale(5.5)).add(0, 9.5, 0);
                steer(safePoint(s, exit, 3.0), .78, .14, 2.2);
                if (velocity.horizontalDistanceSqr() > 0.01)
                    look(velocity, 10F, 2.0F);
            }
        }
        case LANCE -> {
            if (age < 14) {
                charge(s, goal, age, 14, castYaw);
                if (age == 5) {
                    marks.clear();
                    marks.add(new Vec3(getX(), ground + 0.18, getZ()));
                    syncSigils();
                } else if (age == Battle.RETURN_LOCK) {
                    marks.add(new Vec3(getX(), ground + .18, getZ()));
                    // High aerial Immelmann / wingover turnaround before diving for pass #2.
                    lanceStart2 = goal.add(right.scale(6.2 * orbitHand)).add(0, 7.8, 0);
                    Vec3 d2 = foe.subtract(lanceStart2).horizontal();
                    Vec3 ax2 = d2.lengthSqr() < 1e-4 ? axis.scale(-1) : d2.normalize();
                    lanceYaw2 = (float) Math.toDegrees(Math.atan2(-ax2.x, ax2.z));
                    lanceGoal2 = new Vec3(foe.x + ax2.x * 5.2, ground + .8, foe.z + ax2.z * 5.2);
                    syncSigils();
                    playSound(DragonVoice.EXPOSED, .98F, 1F);
                }
            } else if (age < Battle.RETURN_BITE) {
                if (age == Battle.RETURN_BITE - 2)
                    emitCue(Presentation.DIVE_LOCK, position());
                steer(safePoint(s, lanceStart2, 4.5), 0.98, 0.18, 2.2);
                if (age < Battle.RETURN_BITE - 2 && velocity.horizontalDistanceSqr() > 0.01)
                    look(velocity, 12F, 2.2F);
                else
                    lookYaw(lanceYaw2, 14F, 2.6F);
            } else {
                charge(s, lanceGoal2, age - Battle.RETURN_BITE, 13, lanceYaw2);
                if (age == 24) {
                    marks.add(new Vec3(getX(), ground + .18, getZ()));
                    syncSigils();
                }
            }
        }
        case HAIL -> {
            circleTarget(s, foe, false);
            if (age == 1 && phase >= 2) {
                marks.clear();
                Vec3 pred = foe.add(0, 0.18, 0);
                marks.add(pred);
                marks.add(pred.add(3.2, 0, 1.8));
                marks.add(pred.add(-3.2, 0, -1.8));
                if (phase == 3 || isAscended())
                    marks.add(pred.add(1.8, 0, -3.2));
                syncSigils();
            }
        }
        case STAR -> {
            // High-altitude sovereign constellation wheel (velocity-aligned flight; skull gazes down via WATCH).
            orbit += (0.044 + 0.010 * phase) * orbitHand;
            Vec3 perch = new Vec3(launch.x + 15.5 * Math.cos(orbit), ground + 16.5 + 2.5 * Math.sin(age * 0.14),
                    launch.z + 15.5 * Math.sin(orbit));
            cruise(safePoint(s, perch, 6.0), 0.78, 0.095, 2.8, 8.5F, 1.6F);
        }
        case THUNDER -> {
            // Dominate the storm ceiling 18-22 blocks above the battlefield (zero sideways crab-walking).
            orbit += 0.046 * orbitHand;
            double beatLift = (age == 0 || age == 15 || age == 30) ? 2.6 : 0.0;
            Vec3 perch = new Vec3(foe.x + 15.0 * Math.cos(orbit), ground + 18.0 + beatLift,
                    foe.z + 15.0 * Math.sin(orbit));
            cruise(safePoint(s, perch, 6.5), 0.84, 0.105, 3.0, 9.0F, 1.7F);
        }
        case PETAL -> {
            orbit += 0.052 * orbitHand;
            Vec3 perch = new Vec3(launch.x + 14.2 * Math.cos(orbit), ground + 14.5 + 2.2 * Math.sin(age * 0.16),
                    launch.z + 14.2 * Math.sin(orbit));
            cruise(safePoint(s, perch, 5.0), 0.82, 0.10, 2.6, 9.0F, 1.7F);
        }
        case ECLIPSE -> {
            Vec3 center = new Vec3(launch.x, ground + .32, launch.z);
            if (age < 31) {
                // Towering ascending helix climbs all the way to 25 blocks overhead before the meteor dive.
                Vec3 spiral = PursuitPath.ahead(position(), center, orbitHand, 12.0 - 8.0 * smoothstep(age / 30.),
                        15.0 + 10.5 * smoothstep(age / 26.), false);
                steer(safePoint(s, spiral, 5.0), 1.15, 0.14, 2.8);
                if (velocity.horizontalDistanceSqr() > .005)
                    look(velocity, 11, 2.1F);
            } else if (age <= 35) {
                // Ominous high-sky hang right above the storm zenith.
                drive(center.add(0, 24.5, 0).subtract(position()).normalize().scale(.26), .36, .6, .14);
            } else if (age <= 49) {
                if (age == 36) {
                    emitCue(Presentation.DIVE_LOCK, position());
                    playSound(DragonVoice.FANG, 1.05F, .72F);
                    soundAt(s, position(), SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .48F);
                    soundAt(s, position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.15F, .50F);
                }
                plunge(center, Battle.SLAM - age);
            } else {
                // Vault back upward cleanly after impact aftershock setup.
                steer(safePoint(s, center.add(axis.scale(4.0)).add(0, 3.2, 0), 1.4), .55, .11, 1.8);
                if (velocity.horizontalDistanceSqr() > 0.01)
                    look(velocity, 9F, 1.6F);
            }
        }
        }
    }

    private void circleTarget(ServerLevel s, Vec3 foe, boolean low) {
        double swell = Math.sin(orbit * 1.15 + .5);
        orbit += low ? .022 : .028 + .0030 * phase;
        double radius = low ? 11.5 + 1.2 * swell : (phase == 3 ? 17.5 : 19.5) + 2.8 * Math.sin(orbit * 0.95);
        // True aerial dominance: soar 15..23 blocks above the arena when high; stay clear of terrain bumps when low.
        double height = low ? 2.4 + .6 * swell : 16.5 + 6.5 * swell;
        Vec3 wanted = PursuitPath.ahead(position(), foe, orbitHand, radius, height, low);
        if (wanted.distanceToSqr(home) > 54 * 54)
            wanted = wanted.lerp(home, .22);
        double diveBoost = smoothstep((getY() - wanted.y) / 5.0);
        double climbDrag = smoothstep((wanted.y - getY()) / 6.0);
        double speed = low
                ? .32 + .08 * smoothstep((distanceToSqr(foe) - 25) / 80)
                : .62 + .06 * phase + (isAscended() ? .08 : 0.0) + .16 * diveBoost - .05 * climbDrag;
        double maxAcc = low ? .038 : .072 + .018 * diveBoost;
        cruise(safePoint(s, wanted, low ? 1.6 : 5.5), speed, maxAcc, low ? 2.0 : 4.0, low ? 6.0f : 8.2f,
                low ? .95f : 1.35f);
    }

    private void cancelSequence() {
        chain.reset();
        wind = active = rest = wait = broken = echo = openUntil = flybyTicks = rite = 0;
        cast = null;
        goal = flybyGoal = impact = null;
        heavyFrame = impactPending = crashPending = breaching = pearlDisrupted = false;
        assisted = false;
        entityData.set(CAST, 0);
        entityData.set(POSTURE, 0);
    }

    // The roar resists stagger, never damage. A break earned during it is paid immediately afterwards.
    private void beginRite(ServerLevel s, int next) {
        cancelSequence();
        boolean opening = !introduced && next == 1;
        phase = next;
        introduced = true;
        rite = riteLength = opening ? 64 : 46;
        openUntil = opening ? 0 : phase;
        bar.setColor(COLORS[phase]);
        bar.setDarkenScreen(phase >= 2 || isAscended());
        entityData.set(WATCH, -1);
        entityData.set(POSTURE, Flight.ROARING);
        playSound(DragonVoice.INHALE, .90F, .88F);
        soundAt(s, getEyePosition(), SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .52F);
        emitCue(opening ? Presentation.OPENING : phase == 2 ? Presentation.PHASE2 : Presentation.PHASE3,
                getEyePosition());
    }

    private void riteMotion(ServerLevel s, List<LivingEntity> foes, Vec3 foe) {
        int age = riteLength - rite;
        entityData.set(CLOCK, rite);
        Vec3 above = PursuitPath.ahead(position(), foe, orbitHand, 16.5, phase == 1 ? 18.5 : 21.5, false);
        if (rite > 24) {
            // Sweeping high climb along velocity vector (never crab-walk).
            cruise(safePoint(s, above, 6.0), 1.25, .14, 3.0, 9.5F, 1.8F);
        } else {
            if (rite == 24) {
                entityData.set(FLASH, 24);
                playSound(DragonVoice.CHALLENGE, 1.15F, 1.05F - .06F * phase);
                soundAt(s, getEyePosition(), SoundEvents.WARDEN_SONIC_BOOM, .72F, .52F);
                soundAt(s, getEyePosition(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.35F, .46F);
                emitCue(Presentation.ROAR_BLAST, getEyePosition());
                s.sendParticles(ParticleTypes.GUST, getX(), getEyeY(), getZ(), 6, 2.2, 1.1, 2.2, .12);
                s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 20, 2.0, 1.4, 2.0, .20);
                // Sovereign Thunder Crown: symmetrical perimeter sky-bolts that announce authority & charge pylons.
                int crownBolts = isAscended() || phase == 3 ? 6 : phase == 2 ? 4 : 3;
                for (int b = 0; b < crownBolts; b++) {
                    double a = orbit + b * (Math.PI * 2.0 / crownBolts);
                    Vec3 bolt = foe.add(13.0 * Math.sin(a), 0, 13.0 * Math.cos(a));
                    skyBolt(s, bolt);
                    chargeNearbyPylons(s, bolt, 6.5);
                }
                soundAt(s, foe, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.45F, .70F);
                if (phase > 1 || isAscended()) {
                    for (LivingEntity f : foes) {
                        Vec3 away = f.position().subtract(position()).horizontal();
                        if (away.lengthSqr() > 28 * 28 || away.lengthSqr() < 1e-4 || !hasLineOfSight(f))
                            continue;
                        f.push(away.normalize().scale(.68).add(0, .26, 0));
                        if (f instanceof ServerPlayer sp)
                            sp.syncVelocity = true;
                    }
                }
            }
            if (phase > 1 && (rite == 16 || (phase == 3 || isAscended()) && rite == 8)) {
                double angle = orbit + rite * .31;
                Vec3 bolt = foe.add(11.5 * Math.sin(angle), 0, 11.5 * Math.cos(angle));
                skyBolt(s, bolt);
                chargeNearbyPylons(s, bolt, 6.0);
                if (rite == 16)
                    soundAt(s, bolt, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.38F, .74F);
            }
            double radius = (25 - rite) * .98;
            if (rite % 3 == 0)
                circle(s, new Vec3(getX(), foe.y + .65, getZ()), radius, 22, ParticleTypes.SNOWFLAKE);
            // Sweeping high-altitude predatory glide under the roar crest (velocity-aligned, zero spine fold).
            Vec3 descent = PursuitPath.ahead(position(), foe, orbitHand, 14.5, 14.0, false);
            cruise(safePoint(s, descent, 5.0), .76, .10, 2.8, 8.5F, 1.5F);
        }
        if (age % 3 == 0)
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getEyeY(), getZ(), 8, 2.7, 1.7, 2.7, .14);
        if (--rite == 0 && stance >= stanceThreshold())
            shatter(s);
    }

    private void spawnStormWisps(ServerLevel level, int count) {
        int cap = isAscended() && phase == 3 ? 3 : 2;
        int existing = level.getEntities(ModEntities.STORM_WISP, getBoundingBox().inflate(56),
                w -> w.isAlive() && w.distanceToSqr(this) < 56 * 56)
                .size();
        for (int i = 0; i < count && existing + i < cap; i++) {
            StormWispEntity wisp = ModEntities.STORM_WISP.create(level, EntitySpawnReason.TRIGGERED);
            if (wisp == null)
                continue;
            double ang = i * Math.PI + random.nextDouble();
            wisp.setPos(getX() + Math.cos(ang) * 5.0, getEyeY(), getZ() + Math.sin(ang) * 5.0);
            wisp.bindOwner(this, ang);
            level.addFreshEntity(wisp);
        }
    }

    /** Ticks Mid-Air Lightning Reversal windows, Spine Ride executions, Updraft columns, and Storm Pylon tethers. */
    private void tickArenaMechanics(ServerLevel s, List<ServerPlayer> party) {
        // 1. Arena Updraft Columns (寒风上升气流柱)
        for (var col : exchanges.tickUpdrafts()) {
            if ((tickCount & 1) == 0) {
                double a = tickCount * 0.45;
                s.sendParticles(ParticleTypes.SNOWFLAKE, col.x + Math.cos(a) * 1.4, col.y + 0.8 + (tickCount % 8),
                        col.z + Math.sin(a) * 1.4, 3, 0.35, 0.4, 0.35, 0.08);
                if ((tickCount & 7) == 0)
                    s.sendParticles(ParticleTypes.SMALL_GUST, col.x, col.y + 1.5, col.z, 1, 0.6, 0.6, 0.6, 0.03);
            }
            for (ServerPlayer p : party) {
                if (col.contains(p.getX(), p.getY(), p.getZ())) {
                    Vec3 mv = p.getDeltaMovement();
                    p.setDeltaMovement(mv.x, Math.max(mv.y, 0.56), mv.z);
                    p.resetFallDistance();
                    p.syncVelocity = true;
                }
            }
        }

        // 2. Per-player Mid-Air Lightning Reversal & Spine Ride Execution
        exchanges.removeAbsentPlayers(id -> {
            for (ServerPlayer p : party)
                if (id.equals(p.getUUID()))
                    return false;
            return true;
        });
        for (ServerPlayer p : party) {
            var rev = exchanges.reversal(p.getUUID());
            if (rev != null) {
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY() - 0.3, p.getZ(), 5, 0.35, 0.4,
                        0.35, 0.08);
                if (rev.canRelease(p.onGround(), p.getCurrentSwing())) {
                    exchanges.consumeReversal(p.getUUID());
                    parryCount++;
                    Vec3 from = p.getEyePosition();
                    Vec3 to = getEyePosition();
                    LightningBeam.send(s, from, to);
                    soundAt(s, from, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.25F, 1.28F);
                    soundAt(s, to, SoundEvents.WARDEN_SONIC_BOOM, 0.65F, 1.15F);
                    super.hurtServer(s, damageSources().playerAttack(p), rev.releaseDamage());
                    updateBarProgress();
                    ModEffects.triggerFrostShatter(s, this, p, 9.0F);
                    stance += CombatMechanics.REVERSAL_RELEASE_STANCE;
                    entityData.set(FLASH, 26);
                    emitCue(Presentation.REVERSAL_RELEASE, from);
                    Advancements.grant(p, "lightning_reversal");
                    p.sendOverlayMessage(Component.literal("§6⚡ 凌空雷返命中！"));
                    if (stance >= stanceThreshold() && rite == 0 && broken == 0)
                        shatter(s);
                } else if (p.onGround() || --rev.remainingTicks <= 0) {
                    exchanges.consumeReversal(p.getUUID());
                    if (p.hurtServer(s, damageSources().lightningBolt(), CombatMechanics.REVERSAL_BACKFIRE_DAMAGE))
                        anyPlayerDamaged = true;
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY(), p.getZ(), 24, 0.4, 0.5, 0.4,
                            0.18);
                    p.sendOverlayMessage(Component.literal("§c雷返未发，天雷反噬！"));
                }
            }

            if (!isAlive())
                return;
            var ride = exchanges.spineRide(p.getUUID());
            if (ride != null) {
                ride.ticks++;
                if (p.isShiftKeyDown() || ride.ticks > CombatMechanics.SPINE_RIDE_MAX_TICKS) {
                    exchanges.endSpineRide(p.getUUID());
                    p.setDeltaMovement(p.getLookAngle().horizontal().scale(-0.35).add(0, 0.48, 0));
                    p.resetFallDistance();
                    p.syncVelocity = true;
                    continue;
                }
                if (ride.ticks % 6 == 0 && ride.partSlot > 0)
                    ride.partSlot--;
                DragonPart mount = parts[ride.partSlot];
                if (mount != null && !mount.isRemoved()) {
                    Vec3 anchor = mount.center().add(0, 1.45, 0);
                    p.teleportTo(anchor.x, anchor.y, anchor.z);
                    p.resetFallDistance();
                    if (ride.atSkull() && p.isSwinging()) {
                        exchanges.endSpineRide(p.getUUID());
                        Vec3 skull = mount.center();
                        super.hurtServer(s, damageSources().playerAttack(p), CombatMechanics.EXECUTION_DAMAGE);
                        updateBarProgress();
                        stance += CombatMechanics.EXECUTION_STANCE;
                        entityData.set(FLASH, 30);
                        emitCue(Presentation.EXECUTION, skull);
                        soundAt(s, skull, DragonVoice.SHATTER, 1.1F, 1.12F);
                        soundAt(s, skull, SoundEvents.ANVIL_LAND, 1.0F, 0.92F);
                        soundAt(s, skull, SoundEvents.WARDEN_SONIC_BOOM, 0.72F, 0.85F);
                        s.sendParticles(ParticleTypes.CRIT, skull.x, skull.y, skull.z, 48, 0.9, 0.8, 0.9, 0.35);
                        s.sendParticles(ParticleTypes.END_ROD, skull.x, skull.y, skull.z, 36, 0.8, 0.8, 0.8, 0.22);
                        if (!bonusHornDropped) {
                            bonusHornDropped = true;
                            spawnAtLocation(s, new ItemStack(ModItems.THUNDER_HORN));
                        }
                        Advancements.grant(p, "horn_sever");
                        p.setDeltaMovement(p.getLookAngle().horizontal().scale(-0.55).add(0, 0.72, 0));
                        p.resetFallDistance();
                        p.syncVelocity = true;
                        if (!isAlive())
                            return;
                        if (stance >= stanceThreshold() && rite == 0 && broken == 0)
                            shatter(s);
                    }
                }
            }
        }

        // 3. Storm Pylon Locking Tethers (引雷镇龙碑 · 锁龙雷链)
        if (tickCount % 3 == 0 && broken == 0 && rite == 0) {
            var pylons = ModBlocks.nearbyPylons(s, position(), 40.0);
            for (int i = 0; i < pylons.size(); i++) {
                if (!pylons.get(i).isCharged())
                    continue;
                Vec3 a = Vec3.atCenterOf(pylons.get(i).getBlockPos()).add(0, 0.8, 0);
                for (int j = i + 1; j < pylons.size(); j++) {
                    if (!pylons.get(j).isCharged())
                        continue;
                    Vec3 b = Vec3.atCenterOf(pylons.get(j).getBlockPos()).add(0, 0.8, 0);
                    if (!CombatMechanics.validTetherSpan(a.x - b.x, a.z - b.z)
                            || a.distanceToSqr(b) > CombatMechanics.PYLON_TETHER_MAX_SPAN * CombatMechanics.PYLON_TETHER_MAX_SPAN)
                        continue;
                    if (tickCount % 6 == 0)
                        LightningBeam.send(s, a, b);
                    double midY = (a.y + b.y) * 0.5;
                    if (Math.abs(getY() - (midY + 3.0)) < 8.5
                            && CombatMechanics.tetherIntercepts(a.x, a.z, b.x, b.z, getX(), getZ(),
                                    CombatMechanics.PYLON_SNARE_RADIUS)) {
                        pylons.get(i).discharge(s);
                        pylons.get(j).discharge(s);
                        skyBolt(s, a);
                        skyBolt(s, b);
                        LightningBeam.send(s, a, getEyePosition());
                        LightningBeam.send(s, b, getEyePosition());
                        emitCue(Presentation.PYLON_SNARE, getEyePosition());
                        soundAt(s, position(), SoundEvents.LIGHTNING_BOLT_THUNDER, 1.5F, 0.72F);
                        soundAt(s, position(), SoundEvents.ANVIL_LAND, 1.2F, 0.65F);
                        for (ServerPlayer sp : party)
                            Advancements.grant(sp, "pylon_snare");
                        shatter(s);
                        return;
                    }
                }
            }
        }
    }

    /** Charges any Storm Pylon near an active dragon lightning strike. */
    private void chargeNearbyPylons(ServerLevel s, Vec3 strikePos, double radius) {
        for (var py : ModBlocks.nearbyPylons(s, strikePos, radius))
            py.charge(s, CombatMechanics.PYLON_CHARGE_DURATION);
    }

    private boolean onPillar(ServerLevel s, LivingEntity target) {
        if (!target.onGround())
            return false;
        BlockPos feet = target.blockPosition();
        int open = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos beside = feet.relative(d);
            if (s.getBlockState(beside.below()).isAir() && s.getBlockState(beside.below(2)).isAir()
                    && s.getBlockState(beside.below(3)).isAir())
                open++;
        }
        return open >= 3;
    }

    private void encircle(ServerLevel s, Vec3 foe) {
        // High-altitude predatory sky-prowl: dominate the airspace 11..21 blocks up, velocity-aligned, zero ground-scrape.
        orbit += (0.044 + 0.008 * phase + (isAscended() ? 0.008 : 0.0)) * orbitHand;
        double swell = Math.sin(orbit * 1.15);
        double verticalWave = Math.sin(orbit * 0.70 + 0.5);
        double radius = (15.8 - 0.7 * (phase - 1)) + 2.4 * swell;
        double height = 12.8 + 1.6 * (phase - 1) + 4.4 * verticalWave;
        double speed = 0.80 + 0.065 * phase + (isAscended() ? 0.09 : 0.0);
        Vec3 ahead = PursuitPath.ahead(position(), foe, orbitHand, radius, height, false);
        cruise(safePoint(s, ahead, 5.5), speed, .115, 2.6, 9.2F, 1.8F);
    }

    /** High-to-low predatory sky-dive pass: screams down from the clouds, drops an updraft, then rockets back skyward. */
    private void flyby(ServerLevel s, Vec3 foe, List<LivingEntity> foes) {
        if (flybyTicks == 0) {
            Vec3 line = foe.subtract(position()).horizontal();
            Vec3 dirH = line.lengthSqr() > 1e-4 ? line.normalize() : Vec3.directionFromRotation(0, heading());
            flybyGoal = foe.add(dirH.scale(13.5)).add(0, 13.5, 0);
            flybyTicks = 32;
            gustFired = false;
            emitCue(Presentation.DIVE_LOCK, position());
            playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .55F);
            playSound(SoundEvents.BREEZE_SLIDE, 1.65F, .58F);
        }
        // First half dives straight through foe.y + 4.2; second half pulls steeply back up to the storm ceiling.
        Vec3 waypoint = flybyTicks > 15 ? foe.add(0, 4.2, 0) : flybyGoal;
        steer(safePoint(s, waypoint, 3.2), isAscended() ? 1.48 : 1.36, 0.14, 3.0);
        if (velocity.horizontalDistanceSqr() > 0.006)
            look(velocity, 9.5F, 1.6F);
        if (!gustFired && position().subtract(foe).horizontalDistanceSqr() < 6.0 * 6.0
                && Math.abs(getY() - foe.y - 4.5) < 4.5) {
            gustFired = true;
            playSound(DragonVoice.FANG, .95F, .82F);
            soundAt(s, position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.25F, .52F);
            emitCue(Presentation.FLYBY_GUST, position());
            exchanges.spawnUpdraft(getX(), ground, getZ());
            s.sendParticles(ParticleTypes.GUST, getX(), getY() - .6, getZ(), 6, 2.1, .6, 2.1, .10);
            Vec3 gustDir = velocity.horizontalDistanceSqr() > 1e-4 ? velocity.horizontal().normalize() : axis;
            for (LivingEntity f : foes)
                if (distanceToSqr(f) < 9.5 * 9.5 && hasLineOfSight(f)) {
                    f.push(gustDir.scale(.34).add(0, .12, 0));
                    if (f instanceof ServerPlayer sp)
                        sp.syncVelocity = true;
                }
        }
        if (--flybyTicks == 0 || (flybyTicks < 14 && distanceToSqr(flybyGoal) < 4.0)) {
            flybyTicks = 0;
            flybyCooldown = isAscended() ? 65 : (phase >= 2 ? 78 : 92);
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel s) {
        super.customServerAiStep(s);
        heavyFrame = impactPending = false;
        impact = null;
        if (flybyCooldown > 0)
            flybyCooldown--;
        if ((tickCount & 63) == 0)
            exchanges.prune(tickCount);
        if (home == null)
            home = position();
        if (tickCount == 1) {
            if (heading() == 0)
                face(getYRot());
            entityData.set(AIM, heading());
            ground = terrainTop(s, getX(), getZ(), getY()) + .17;
            entityData.set(FLOOR, (float) ground);
        }
        if (cast == null && echo == 0 && tickCount % 4 == 0) {
            ground = terrainTop(s, getX(), getZ(), getY()) + 0.17;
            entityData.set(FLOOR, (float) ground);
        }
        hud(s);
        if (velocity.horizontalDistanceSqr() > 0.06 && groundClearance < 4.4 && tickCount % 2 == 0) {
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), ground + 0.35, getZ(), 3, 0.95, 0.25, 0.95, 0.05);
            if (tickCount % 6 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, getX(), ground + 0.45, getZ(), 1, 0.5, 0.1, 0.5, 0.02);
        }
        if ((tickCount & 1) == 0 || cachedFoes.isEmpty()) {
            cachedFoes = s.getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(56), this::validTarget);
        } else {
            cachedFoes.removeIf(e -> !validTarget(e));
        }
        List<LivingEntity> foes = cachedFoes;
        if (foes.isEmpty()) {
            watchingFoe = false;
            entityData.set(WATCH, -1);
            if (entityData.get(ENGAGED))
                entityData.set(ENGAGED, false);
            if (quarry != null) {
                cancelSequence();
                wait = 20;
                quarry = null;
                exchanges.clear();
                bar.setDarkenScreen(false);
                shieldTicks = 0;
            }
            if (++idle > 400 && idle % 20 == 0 && getHealth() < getMaxHealth()) {
                heal(2);
                phase = Battle.phase(getHealth() / getMaxHealth());
                bar.setColor(COLORS[phase]);
            }
            double priorPhase = idlePhase;
            idlePhase = PursuitPath.nextPatrolPhase(idlePhase);
            if ((int) (priorPhase / Math.PI) != (int) (idlePhase / Math.PI))
                playSound(DragonVoice.ALOFT, .83F, .96F + .08F * random.nextFloat());
            if (idle == 1)
                idleBearing = Math.toRadians(heading()) + PursuitPath.ENTRY_ANGLE;
            Vec3 course = PursuitPath.patrolOffset(idlePhase, idleBearing);
            double x = home.x + course.x, z = home.z + course.z;
            double baseGround = bilinearTerrain(s, home.x, home.z, home.y);
            double surface = bilinearTerrain(s, x, z, Math.min(getY(), baseGround + 6));
            // Don't follow the void downward when crossing the edge of an island.
            double y = Math.max(baseGround - 1, surface) + course.y;
            Vec3 targetPos = safePoint(s, new Vec3(x, Math.min(s.getMaxY() - 6, y), z), 3.0);
            // Keep a small speed reserve for catching the moving waypoint.
            cruise(targetPos, PursuitPath.PATROL_SPEED + .05, .052, 3.6, 9.5f, 2f);
            return;
        }
        List<ServerPlayer> nearbyPlayers = List.of();
        boolean recentAttackValid = lastAttackerId != null && tickCount - lastAttackedTick < 140;
        LivingEntity target = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (LivingEntity e : foes) {
            if (e instanceof ServerPlayer sp) {
                if (nearbyPlayers.isEmpty())
                    nearbyPlayers = new ArrayList<>(4);
                nearbyPlayers.add(sp);
            }
            double score = CombatMechanics.targetPriorityScore(
                    distanceToSqr(e),
                    e.getUUID().equals(quarry),
                    recentAttackValid && e.getUUID().equals(lastAttackerId),
                    e instanceof Player,
                    e.getMaxHealth());
            if (score < bestScore) {
                bestScore = score;
                target = e;
            }
        }
        if (target == null)
            return;
        if (!entityData.get(ENGAGED))
            entityData.set(ENGAGED, true);
        Vec3 foe = target.position();
        Vec3 toFoeH = foe.subtract(position()).horizontal();
        Vec3 velH = velocity.horizontal();
        double fwdDot = (toFoeH.lengthSqr() > 4.0 && velH.lengthSqr() > 0.01) ? toFoeH.normalize().dot(velH.normalize())
                : 0.2;
        // Release gaze cleanly when the foe slips behind the shoulder; lock only on forward/flank arcs & windups.
        watchingFoe = watchingFoe ? (fwdDot > -0.10) : (fwdDot > 0.12);
        boolean directionalWindup = cast != null && Battle.needsFacing(cast) && wind > 0 && wind <= 16;
        boolean naturalAhead = cast == null && rest == 0 && watchingFoe;
        boolean sight = hasLineOfSight(target);
        boolean spellWatch = cast != null && cast != Move.TAIL && wind > 0 && wind <= 22;
        boolean wantWatch = rite == 0 && broken == 0 && echo == 0 && (directionalWindup || naturalAhead || spellWatch)
                && sight;
        if (wantWatch)
            watchHoldTicks = 6;
        else if (watchHoldTicks > 0)
            watchHoldTicks--;
        boolean visible = rite == 0 && broken == 0 && (wantWatch || watchHoldTicks > 0);
        entityData.set(WATCH, visible ? target.getId() : -1);
        if (!target.getUUID().equals(quarry)) {
            shieldTicks = 0;
            flybyTicks = 0;
            bar.setDarkenScreen(phase >= 2 || isAscended());
            orbitHand = PursuitPath.direction(position().subtract(foe), velocity, heading());
            orbit = Math.atan2(getZ() - foe.z, getX() - foe.x);
        }
        idle = 0;
        idlePhase = 0;
        quarry = target.getUUID();
        battleTicks++;
        applyEncounterScaling(Math.max(1, nearbyPlayers.size()));
        if (battleTicks == 1) {
            for (ServerPlayer sp : nearbyPlayers)
                Advancements.grant(sp, "awaken");
        }
        tickArenaMechanics(s, nearbyPlayers);
        if (!isAlive())
            return;
        shieldTicks = target.isBlocking() ? Math.min(80, shieldTicks + 1) : 0;
        int next = Battle.phase(getHealth() / getMaxHealth());
        if (rite == 0 && rest == 0 && broken == 0 && (!introduced || next > phase)) {
            beginRite(s, next);
            if (isAscended() && next >= 2)
                spawnStormWisps(s, 2);
        }
        if (rite > 0) {
            riteMotion(s, foes, foe);
            return;
        }
        if (isAscended() && phase == 3 && cast == null && broken == 0 && --wispCooldown <= 0) {
            wispCooldown = 190;
            spawnStormWisps(s, 1);
        }
        // Sekiro-style gradual posture recovery when foes retreat and stop applying pressure.
        if (tickCount % 20 == 0 && stance > 0 && rite == 0) {
            int curAge = active > 0 ? cast.duration() - active : -1;
            stance = CombatMechanics.applyPostureDecay(stance, tickCount - lastStancePressureTick, phase,
                    isAscended(), broken > 0, Battle.exposed(cast, curAge));
        }
        // Ambient Phase 3 storm theatrics: distant visual sky-lightning on the arena perimeter (zero damage).
        if (phase == 3 && cast == null && broken == 0 && ++ambientStormTick >= 92) {
            ambientStormTick = 0;
            double a = random.nextDouble() * Math.PI * 2.;
            double dist = 20. + random.nextDouble() * 8.;
            double bx = foe.x + Math.sin(a) * dist, bz = foe.z + Math.cos(a) * dist;
            double by = terrainTop(s, bx, bz, foe.y);
            Vec3 boltPos = new Vec3(bx, by, bz);
            skyBolt(s, boltPos);
            soundAt(s, boltPos, SoundEvents.LIGHTNING_BOLT_THUNDER, .42F, .56F + .08F * random.nextFloat());
        }
        Battle.State state = snapshot(target, foes);
        Tactics.request(s.getServer(), getUUID(), state);
        if (cast != null) {
            if (wind > 0) {
                entityData.set(CLOCK, -wind);
                windMotion(s, foe, foes);
                if (cast == Move.TAIL && wind == 11)
                    playSound(SoundEvents.BREEZE_SLIDE, 1.35F, .82F);
                if (wind == 8 && (cast == Move.LANCE || cast == Move.DASH || cast == Move.WAVE)) {
                    emitCue(Presentation.DIVE_LOCK, position());
                    playSound(SoundEvents.WARDEN_HEARTBEAT, 1.48F, .74F);
                    soundAt(s, position(), SoundEvents.ENDER_DRAGON_FLAP, 1.15F, .56F);
                }
                if (wind % 4 == 0 || wind == 1)
                    warning(s);
                if (--wind == 0) {
                    active = cast.duration();
                    dashStart = position();
                }
            } else if (active > 0) {
                int age = cast.duration() - active;
                entityData.set(CLOCK, age);
                heavyFrame = switch (cast) {
                case DASH -> true;
                case LANCE -> age < 14 || age >= Battle.RETURN_BITE;
                case TAIL -> age <= 12;
                case WAVE -> age <= 3 || age >= 17 && age <= 24;
                case ECLIPSE -> age >= 36 && age <= 49;
                default -> false;
                };
                impactPending = cast == Move.WAVE && (age == 0 || age == 22) || cast == Move.ECLIPSE && age == Battle.SLAM;
                activeMotion(s, age, foe);
                if (cast.pulse(age)) {
                    touched.clear();
                    pulseSound(s, age);
                }
                if (cast == Move.THUNDER && (age == 1 || age == 16)) {
                    marks.clear();
                    Vec3 led = foe.add(target.getDeltaMovement().horizontal()
                            .scale(CombatMechanics.leadTicks(Move.THUNDER, phase, isAscended())));
                    marks.add(led.add(0, .18, 0));
                    syncSigils();
                }
                strike(s, foes);
                if (!isAlive())
                    return;
                if (stance >= stanceThreshold()) {
                    shatter(s);
                    return;
                }
                if (--active == 0)
                    end();
            }
            return;
        }
        if (rest > 0) {
            if (broken > 0) {
                heavyFrame = crashPending && velocity.y < -.15;
                steer(goal, .94, .18, 2.3);
                yawVel *= .77F;
                if (Math.abs(yawVel) > .05F)
                    face(heading() + yawVel);
            } else if (echo > 0 && goal != null) {
                steer(safePoint(s, goal, .55), .58, .105, 2.2);
                look(velocity, 7, 1.1F);
            } else {
                alignOrbit(foe);
                circleTarget(s, foe, true);
            }
            if (rest % 9 == 0)
                s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY() + .6, getZ(), 6, .54, .3, .54, .01);
            if (--rest == 0)
                crashPending = false;
            return;
        }
        alignOrbit(foe);
        if (wait > 0) {
            boolean pass = flybyCooldown == 0 && echo < 12 && turn % 2 == 1 && state.range() >= 6 && state.range() <= 20
                    && sight;
            if (flybyTicks > 0 || pass)
                flyby(s, foe, foes);
            else if (echo > 0 && goal != null) {
                steer(safePoint(s, goal, 2.5), 1.05, .14, 2.6);
                look(velocity, 9, 1.5F);
            } else
                encircle(s, foe);
            wait--;
            return;
        }
        // Only close very large gaps before locking an attack, sweeping in from high altitude.
        if (state.range() > 25) {
            steer(safePoint(s, foe.add(0, 14, 0), 5.0), 1.75, .22, 4.0);
            look(velocity, 10, 1.6F);
            return;
        }
        boolean obstacle = !sight, pillar = onPillar(s, target);
        boolean far = state.range() > 21, shielding = shieldTicks >= 14;
        boolean freeChoice = openUntil == 0 && !chain.pending() && !obstacle && !pillar && !far && !shielding;
        Move suggestion = freeChoice ? Tactics.take(s.getServer(), getUUID(), state) : null;
        cast = chain.next(state, turn, suggestion, openUntil != 0, obstacle, pillar, shielding, far);
        chain.pressAdvantage(isAscended(), target.hasEffect(ModEffects.FROST_MARK));
        assisted = chain.assisted();
        openUntil = 0;
        breaching = (obstacle || pillar) && terrain.allowed(s);
        if (flybyTicks > 0) {
            flybyTicks = 0;
            flybyCooldown = isAscended() ? 72 : 90;
        }
        turn++;
        double terrainFoe = terrainTop(s, foe.x, foe.z, foe.y);
        ground = (Math.abs(foe.y - terrainFoe) < 2.5 ? terrainFoe : foe.y) + .17;
        wind = Battle.windupTicks(cast, phase, isAscended());
        windTotal = wind;
        active = 0;
        landed = false;
        pearlDisrupted = false;
        incoming = 0;
        if (isSwoopMove(cast)) {
            Vec3 glideDir = velocity.horizontalDistanceSqr() > .0025 ? velH.normalize()
                    : Vec3.directionFromRotation(0, heading());
            double range = toFoeH.length();
            Vec3 toward = range > .01 ? toFoeH.normalize() : glideDir;
            Vec3 side = new Vec3(-toward.z, 0, toward.x);
            if (side.dot(glideDir) < 0)
                side = side.scale(-1);
            double inward = Math.clamp(range - 8, 0, cast == Move.WAVE ? 10 : 4);
            double targetY = ground + switch (cast) {
            case TAIL -> 4.6;
            case WAVE -> 11.5;
            case DASH, LANCE -> breaching ? 5.6 : 10.5;
            case FROST -> 8.2;
            default -> 7.2;
            };
            dashP0 = position();
            Vec3 raw = dashP0.add(side.scale(Math.clamp(wind * .12, 2.8, 4.4))).add(toward.scale(inward));
            if (cast == Move.WAVE && breaching)
                raw = foe;
            if (cast == Move.TAIL) {
                // Enter on a tangent and leave enough space for the sweeping arc.
                raw = foe.subtract(toward.scale(Math.clamp(range, 8.5, 11.5))).add(side.scale(5.4));
            }
            launch = safePoint(s, new Vec3(raw.x, targetY, raw.z), cast == Move.TAIL ? 2.2 : 3.8);
            dashP1 = safePoint(s, dashP0.add(glideDir.scale(5.2)).add(0, 2.0, 0), 3.2);
        } else if (cast == Move.ECLIPSE) {
            launch = foe;
        } else
            launch = position();
        entityData.set(CAST_X, Double.doubleToRawLongBits(launch.x));
        entityData.set(CAST_Z, Double.doubleToRawLongBits(launch.z));
        Vec3 delta = foe.subtract(launch).horizontal();
        axis = delta.lengthSqr() < .0001 ? Vec3.directionFromRotation(0, heading()) : delta.normalize();
        if (cast == Move.DASH)
            dashP2 = safePoint(s, launch.subtract(axis.scale(2.8)), 2.6);
        else if (cast == Move.TAIL)
            dashP2 = launch.add(dashP0.subtract(launch).horizontal().scale(.42)).add(0, 1.6, 0);
        else if (isSwoopMove(cast))
            dashP2 = safePoint(s, launch.subtract(axis.scale(4.2)), cast == Move.TAIL ? 1.9 : 2.5);
        castYaw = (float) Math.toDegrees(Math.atan2(-axis.x, axis.z));
        entityData.set(AIM, castYaw);
        goal = new Vec3(foe.x - axis.x * 2.8, ground + 1.45, foe.z - axis.z * 2.8);
        marks.clear();
        touched.clear();
        double lead = CombatMechanics.leadTicks(cast, phase, isAscended());
        Vec3 predictedFoe = foe.add(target.getDeltaMovement().horizontal().scale(lead));
        marks.add(predictedFoe.add(0, .18, 0));
        if (cast == Move.HAIL)
            for (LivingEntity f : foes) {
                if (f != target && marks.size() < 4 && hasLineOfSight(f))
                    marks.add(f.position().add(f.getDeltaMovement().horizontal().scale(lead * 0.7)).add(0, .18, 0));
            }
        if (cast == Move.HAIL && phase >= 2)
            marks.add(marks.getFirst().add(3.4, 0, 1.65));
        if (cast == Move.HAIL && (phase == 3 || isAscended()))
            marks.add(marks.getFirst().add(-3.4, 0, -1.65));
        if (cast == Move.DASH)
            goal = new Vec3(predictedFoe.x + axis.x * 3.0, ground + (pillar && breaching ? -2.4 : .48),
                    predictedFoe.z + axis.z * 3.0);
        if (cast == Move.LANCE)
            goal = new Vec3(predictedFoe.x + axis.x * 6.5 + axis.z * 1.1, ground + (pillar && breaching ? -2.4 : .88),
                    predictedFoe.z + axis.z * 6.5 - axis.x * 1.1);
        if (cast == Move.DASH || cast == Move.LANCE) {
            marks.clear();
            marks.add(goal);
        }
        syncSigils();
        echo = 0;
        entityData.set(CLOCK, -wind);
        entityData.set(CAST, cast.ordinal() + 1);
        switch (cast) {
        case DASH, LANCE, FROST -> playSound(DragonVoice.INHALE, .90F, cast == Move.FROST ? .88F : 1F);
        case TAIL, RING, WAVE -> playSound(SoundEvents.BREEZE_SLIDE, 1.52F, .66F);
        case ECLIPSE -> playSound(DragonVoice.TEMPEST, .98F, 1F);
        default -> playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.65F, .78F + .09F * phase);
        }
        warning(s);
    }

    private void alignOrbit(Vec3 foe) {
        if (!resyncOrbit)
            return;
        orbitHand = PursuitPath.direction(position().subtract(foe), velocity, heading());
        orbit = Math.atan2(getZ() - foe.z, getX() - foe.x);
        resyncOrbit = false;
    }

    private void windMotion(ServerLevel s, Vec3 foe, List<LivingEntity> foes) {
        boolean lunge = cast == Move.DASH || cast == Move.LANCE;
        if (isSwoopMove(cast)) {
            double progress = 1. - (double) wind / windTotal;
            double bow = lunge ? Flight.coil(-wind) : 0;
            Vec3 target = bezier(dashP0, dashP1, dashP2, launch, smoothstep(
                    progress * (lunge ? 1.52 : cast == Move.TAIL ? 1 : 1.15) + (cast == Move.TAIL ? .035 : .12)));
            if (cast == Move.WAVE && wind <= 7) {
                heavyFrame = wind <= 4;
                plunge(new Vec3(launch.x, ground + .36, launch.z), wind);
            } else if (lunge && wind <= 14) {
                Vec3 tension = launch.subtract(position()).scale(.25);
                double mag = tension.length();
                if (mag > .62)
                    tension = tension.scale(.62 / mag);
                drive(tension.scale(1. - bow), .32, .64, .08 + .22 * bow);
            } else {
                steer(safePoint(s, target, cast == Move.TAIL ? 1.2 : 2.2), 0.88 + 0.22 * progress, 0.105, 3.0);
            }
            if (cast == Move.TAIL && wind <= 26)
                lookYaw(castYaw, 8, 1.35F);
            else if (Battle.needsFacing(cast) && wind <= 12)
                lookYaw(castYaw, 12, 2.2F);
            else if (velocity.horizontalDistance() > .04)
                look(velocity, 8, 1.3F);
            else
                yawVel *= .75F;
        } else if (cast == Move.THUNDER || cast == Move.ECLIPSE || cast == Move.STAR) {
            // High-altitude sweeping storm coil (always velocity-aligned to prevent crab-walk spine folds).
            double alt = cast == Move.ECLIPSE ? 18.5 : 16.0;
            Vec3 perch = PursuitPath.ahead(position(), foe, orbitHand, 15.0, alt, false);
            cruise(safePoint(s, perch, 6.0), 0.76, 0.095, 2.8, 8.5F, 1.6F);
        } else if (cast == Move.HAIL && (turn % 3 == 1 && flybyCooldown == 0 || flybyTicks > 0)) {
            flyby(s, foe, foes);
        } else if (cast == Move.PETAL)
            encircle(s, foe);
        else
            circleTarget(s, foe, false);
    }

    private void end() {
        last = cast;
        lastHit = landed;
        rest = chain.rest(isAscended());
        wait = chain.gap(landed, isAscended());
        wind = active = 0;
        cast = null;
        echo = 14;
        resyncOrbit = last == Move.DASH || last == Move.LANCE;
        // Leave on the open side of the right-hand sweep, clear of the flank.
        if (last == Move.TAIL)
            orbitHand = -1;
        if (resyncOrbit) {
            Vec3 ahead = velocity.horizontalDistanceSqr() > .01 ? velocity.horizontal().normalize() : axis;
            Vec3 right = new Vec3(ahead.z, 0, -ahead.x);
            // Pull back skyward after diving passes unless entering a brief rest punish window.
            goal = position().add(ahead.scale(5.5)).add(right.scale(orbitHand * 5.2))
                    .with(Direction.Axis.Y, ground + (rest > 0 ? 2.8 : 11.5));
        } else
            goal = null;
        // Steering and aerodynamic drag dissipate the remaining momentum on following ticks.
    }

    private static final SoundEvent ICE_CRACK = SoundEvents.GLASS.breakSound()
            .map(sound -> sound.value()).orElse(SoundEvents.AMETHYST_BLOCK_CHIME);

    private void soundAt(ServerLevel s, Vec3 at, SoundEvent sound, float volume, float pitch) {
        if (!isSilent())
            s.playSound(null, at.x, at.y, at.z, sound, getSoundSource(), volume, pitch);
    }

    // One attack accent per pulse. Ground attacks originate at the danger zone, even during ascent.
    private void pulseSound(ServerLevel s, int age) {
        switch (cast) {
        case DASH, LANCE -> {
            if (age == 0 || age == Battle.RETURN_BITE)
                playSound(age == 0 ? DragonVoice.FANG : DragonVoice.RETURN, .94F, 1F);
            else {
                Vec3 wake = cast == Move.DASH ? launch.lerp(goal, .65)
                        : age == 28 ? marks.getLast() : marks.getFirst();
                soundAt(s, wake, SoundEvents.LIGHTNING_BOLT_IMPACT, age == 12 ? .48F : .85F, 1.12F);
            }
        }
        case TAIL -> playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.62F, .56F);
        case FROST -> playSound(SoundEvents.BREEZE_SHOOT, 1.55F, .55F);
        case WAVE -> {
            soundAt(s, launch, SoundEvents.DRAGON_FIREBALL_EXPLODE, 1.35F, age == 0 ? .88F : .66F);
            soundAt(s, launch, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), .95F, .56F);
            emitCue(Presentation.SLAM_WAVE, launch);
        }
        case RING -> playSound(SoundEvents.BREEZE_SLIDE, 1.42F, age == 0 ? .67F : 1.04F);
        case STAR -> playSound(SoundEvents.CONDUIT_ATTACK_TARGET, 1.6F, age == 0 ? .76F : 1.11F);
        case HAIL -> soundAt(s, marks.getFirst(), ICE_CRACK, 1.2F, age == 0 ? .71F : .95F);
        case THUNDER -> soundAt(s, marks.getFirst(), age == 30 ? SoundEvents.LIGHTNING_BOLT_THUNDER
                : SoundEvents.LIGHTNING_BOLT_IMPACT, 1.22F, age == 15 ? 1.14F : .84F);
        case PETAL, ECLIPSE -> {
            if (age == Battle.SLAM) {
                soundAt(s, launch, DragonVoice.SLAM, 1F, 1F);
                soundAt(s, launch, SoundEvents.WARDEN_SONIC_BOOM, .62F, .58F);
                emitCue(Presentation.SLAM_ECLIPSE, launch);
            } else if (age == Battle.AFTERSHOCK) {
                soundAt(s, launch, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.46F, .79F);
                emitCue(Presentation.AFTERSHOCK, launch);
            } else
                soundAt(s, marks.getFirst(), SoundEvents.LIGHTNING_BOLT_IMPACT, 1.24F, age == 0 ? 1.08F : .72F);
        }
        }
    }

    private void skyBolt(ServerLevel s, Vec3 pos) {
        LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, s);
        bolt.setVisualOnly(true);
        bolt.setSilent(true); // Four bolts in a ring share one local strike sound.
        bolt.setPos(pos.x, pos.y, pos.z);
        s.addFreshEntity(bolt);
    }

    private static double horizontalSq(Vec3 mark, Entity f) {
        double dx = mark.x - f.getX(), dz = mark.z - f.getZ();
        return dx * dx + dz * dz;
    }

    private boolean hailHit(LivingEntity f) {
        for (Vec3 mark : marks) {
            if (Math.min(Math.abs(f.getY() - mark.y), Math.abs(f.getY() - getY())) < 4.5
                    && horizontalSq(mark, f) <= 2.85 * 2.85)
                return true;
        }
        return false;
    }

    private void dot(ServerLevel s, Vec3 v, ParticleOptions particle) {
        s.sendParticles(particle, v.x, v.y, v.z, 1, 0, .012, 0, 0);
    }

    private void circle(ServerLevel s, Vec3 center, double radius, int n, ParticleOptions type) {
        for (int i = 0; i < n; i++) {
            double a = i * 2 * Math.PI / n;
            dot(s, center.add(radius * Math.cos(a), 0, radius * Math.sin(a)), type);
        }
    }

    private void warning(ServerLevel s) {
        Vec3 start = new Vec3(launch.x, ground, launch.z);
        ParticleOptions p = wind < 11 ? ParticleTypes.ELECTRIC_SPARK : FROST_SPARK;
        s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 3, .55, .45, .55, .02);
        s.sendParticles(ParticleTypes.ENCHANT, getX(), getEyeY() + 0.4, getZ(), 5, .8, .5, .8, .15);
        switch (cast) {
        case DASH, LANCE -> {
            Vec3 side = new Vec3(axis.z, 0, -axis.x).scale(cast == Move.DASH ? 2.45 : Battle.BITE_RADIUS);
            double size = goal.subtract(launch).horizontalDistance();
            for (double u = 0; u <= size; u += 1.4) {
                Vec3 mid = start.add(axis.scale(u));
                dot(s, mid.add(side), p);
                dot(s, mid.subtract(side), p);
            }
        }
        case FROST -> {
            for (int sign : new int[] { -1, 1 }) {
                Vec3 ray = axis.yRot((float) Math.toRadians(sign * Battle.FROST_EDGE));
                for (int j = 2; j <= 17; j += 2)
                    dot(s, start.add(ray.scale(j)), p);
            }
            for (int i = -35; i <= 35; i += 5)
                dot(s, start.add(axis.yRot((float) Math.toRadians(i)).scale(Battle.FROST_REACH)), p);
        }
        case TAIL -> {
            for (int j = -16; j <= 16; j += 2) {
                Vec3 ray = axis.yRot((float) (Battle.SWEEP * j / 16));
                dot(s, start.add(ray.scale(15)), p);
                if (j % 4 == 0)
                    dot(s, start.add(ray.scale(3)), p);
            }
        }
        case RING -> {
            circle(s, start, 3.25, 14, p);
            circle(s, start, 12, 36, p);
        }
        case HAIL, THUNDER -> {
            for (Vec3 v : marks)
                circle(s, v, cast == Move.HAIL ? 2.85 : 2.62, 14, p);
        }
        }
    }

    private double headMinDist(Vec3 pos) {
        double best = pos.subtract(position()).horizontalDistance();
        if (serverFlight != null && serverFlight.hasPose()) {
            best = Math.min(best, pos.subtract(serverFlight.worldSnout(position())).horizontalDistance());
            best = Math.min(best, pos.subtract(serverFlight.worldSkull(position())).horizontalDistance());
        }
        return best;
    }

    private boolean inReturnLane(Vec3 pos) {
        Vec3 lane = lanceGoal2.subtract(lanceStart2).horizontal();
        Vec3 offset = pos.subtract(lanceStart2).horizontal();
        return Battle.inBiteLane(lane.x, lane.z, offset.x, offset.z);
    }

    private boolean hitsLanceWake(Vec3 pos, int age) {
        if (age != 12 && age != 28)
            return false;
        for (int i = 0; i < marks.size(); i++)
            if (Battle.lanceWakeHits(i, age, marks.get(i).subtract(pos).horizontalDistance(), pos.y - ground))
                return true;
        return false;
    }

    private void strike(ServerLevel s, List<LivingEntity> foes) {
        int age = cast.duration() - active;
        boolean wave = cast == Move.WAVE || cast == Move.ECLIPSE && age >= Battle.SLAM && age < Battle.SLAM + 20;
        boolean sweep = cast == Move.FROST || cast == Move.LANCE;
        if (!wave && !sweep && cast != Move.DASH && !cast.pulse(age))
            return;
        Vec3 start = new Vec3(launch.x, ground, launch.z);
        switch (cast) {
        case DASH -> {
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getEyeY(), getZ(), 5, .85, .45, .85, .07);
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), ground + 0.6, getZ(), 6, .6, .3, .6, .05);
            if (age % 3 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, getX(), getY() + 0.8, getZ(), 1, .3, .2, .3, .02);
            if (age == 10) {
                exchanges.spawnUpdraft(start.x + axis.x * 5.0, ground, start.z + axis.z * 5.0);
                double size = goal.subtract(launch).horizontalDistance();
                for (double u = 1; u <= size; u += 3.0) {
                    Vec3 mid = start.add(axis.scale(u));
                    s.sendParticles(BLUE_ICE_SHARD, mid.x, mid.y + 0.3, mid.z, 8, .5, .3, .5, .12);
                    s.sendParticles(ParticleTypes.GUST, mid.x, mid.y + 0.6, mid.z, 1, .2, .1, .2, .02);
                }
            }
        }
        case LANCE -> {
            if (age < 14 || age >= Battle.RETURN_BITE) {
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getEyeY() - 0.2, getZ(), 5, .6, .35, .6, .05);
                if (age % 3 == 0)
                    s.sendParticles(ParticleTypes.SMALL_GUST, getX(), getY() + 0.6, getZ(), 1, .25, .15, .25, .02);
            }
            if (age == 12 || age == 28)
                for (int i = 0; i < marks.size(); i++) {
                    if (Battle.lanceWakeTick(i) != age)
                        continue;
                    Vec3 v = marks.get(i);
                    s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + 0.3, v.z, 8, .8, .4, .8, .15);
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y + 0.6, v.z, 8, .7, .6, .7, .08);
                }
        }
        case HAIL -> {
            for (Vec3 v : marks) {
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y + .8, v.z, 4, .54, .9, .54, .13);
                s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + .4, v.z, 12, 1.2, .6, 1.2, .16);
                s.sendParticles(ParticleTypes.SNOWFLAKE, v.x, v.y + .6, v.z, 14, 1.3, .7, 1.3, .10);
                s.sendParticles(ParticleTypes.END_ROD, v.x, v.y + .35, v.z, 2, .6, .3, .6, .02);
            }
        }
        case THUNDER -> {
            for (Vec3 v : marks) {
                chargeNearbyPylons(s, v, 6.5);
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y + .8, v.z, 6, .62, .95, .62, .15);
                s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + .3, v.z, 10, .95, .45, .95, .16);
                s.sendParticles(ParticleTypes.SMALL_GUST, v.x, v.y + .7, v.z, 1, .2, .1, .2, .02);
                if (phase >= 2 || isAscended()) {
                    // Twin cross-bolts radiate from the strike point, charging adjacent pylons & intensifying storm presence.
                    double ang = age * 0.17 + orbit;
                    Vec3 armA = v.add(Math.cos(ang) * 3.6, 0.3, Math.sin(ang) * 3.6);
                    Vec3 armB = v.add(-Math.cos(ang) * 3.6, 0.3, -Math.sin(ang) * 3.6);
                    LightningBeam.send(s, v.add(0, 0.5, 0), armA);
                    LightningBeam.send(s, v.add(0, 0.5, 0), armB);
                    chargeNearbyPylons(s, armA, 4.5);
                    chargeNearbyPylons(s, armB, 4.5);
                }
            }
        }
        case TAIL -> {
            if (phase >= 2 && age == 0)
                exchanges.spawnUpdraft(start.x + axis.x * 7.0, ground, start.z + axis.z * 7.0);
            for (int j = -16; j <= 16; j += 2) {
                Vec3 ray = axis.yRot((float) (Battle.SWEEP * j / 16));
                Vec3 m = start.add(ray.scale(9.5));
                s.sendParticles(BLUE_ICE_SHARD, m.x, m.y + .3, m.z, 4, .5, .25, .5, .12);
                s.sendParticles(ParticleTypes.SNOWFLAKE, m.x, m.y + .3, m.z, 3, .4, .2, .4, .08);
                if (j % 4 == 0)
                    s.sendParticles(ParticleTypes.SWEEP_ATTACK, m.x, m.y + .7, m.z, 1, 0, 0, 0, 0);
                if (j % 6 == 0)
                    s.sendParticles(ParticleTypes.SMALL_GUST, m.x, m.y + .5, m.z, 1, .2, .1, .2, .02);
            }
        }
        case RING -> {
            if (age == 10)
                exchanges.spawnUpdraft(start.x, ground, start.z);
            for (int r = 4; r <= 12; r += 4) {
                circle(s, start.add(0, 0.4, 0), r, 10, BLUE_ICE_SHARD);
                circle(s, start.add(0, 0.6, 0), r, 8, ParticleTypes.ELECTRIC_SPARK);
                circle(s, start.add(0, 0.8, 0), r, 4, ParticleTypes.SMALL_GUST);
            }
            s.sendParticles(ParticleTypes.END_ROD, start.x, start.y + 1.2, start.z, 12, 4.0, 0.8, 4.0, .05);
        }
        case WAVE -> {
            if (age == 0 || age == 22) {
                if (age == 22)
                    exchanges.spawnUpdraft(start.x + axis.x * 4.5, ground, start.z + axis.z * 4.5);
                s.sendParticles(ICE_PILLAR, start.x, start.y + 0.2, start.z, 14, 1.5, .2, 1.5, .18);
                s.sendParticles(BLUE_ICE_SHARD, start.x, start.y + 0.4, start.z, 18, 1.6, .5, 1.6, .18);
                s.sendParticles(ParticleTypes.SMALL_GUST, start.x, start.y + 0.7, start.z, 2, .8, .2, .8, .05);
                if (age == 22 && (phase == 3 || isAscended())) {
                    // Phase 3 / Ascended second claw slam fractures 4 cardinal lightning fissures outward.
                    for (int k = 0; k < 4; k++) {
                        double a = k * Math.PI * 0.5 + Math.toRadians(castYaw);
                        Vec3 tip = start.add(Math.cos(a) * 6.5, 0.35, Math.sin(a) * 6.5);
                        LightningBeam.send(s, start.add(0, 0.35, 0), tip);
                        chargeNearbyPylons(s, tip, 4.0);
                    }
                }
            }
            if (age % 2 == 0) {
                double rWave = Battle.wave(Battle.waveTick(age));
                circle(s, start.add(0, 0.25, 0), rWave, 18, BLUE_ICE_SHARD);
                circle(s, start.add(0, 0.45, 0), rWave, 12, ParticleTypes.ELECTRIC_SPARK);
            }
        }
        case FROST -> {
            Vec3 mouth = getEyePosition();
            Vec3 beamDir = axis.yRot((float) Battle.breathAngle(age));
            for (int i = 2; i <= 17; i += 2) {
                Vec3 mid = mouth.lerp(start.add(0, .85, 0), Math.min(1, i / 8.)).add(beamDir.scale(i));
                s.sendParticles(ParticleTypes.SNOWFLAKE, mid.x, mid.y, mid.z, 5, .45, .35, .45, .05);
                s.sendParticles(FROST_SPARK, mid.x, mid.y, mid.z, 3, .35, .25, .35, .02);
                if (i % 4 == 0)
                    s.sendParticles(BLUE_ICE_SHARD, mid.x, ground + 0.3, mid.z, 4, .4, .2, .4, .10);
            }
        }
        case STAR -> {
            chargeNearbyPylons(s, start, 17.5);
            for (int i = 0; i < 6; i++) {
                double a = Battle.ray(i, age >= 24);
                Vec3 ray = axis.yRot((float) a);
                for (int d = 3; d <= 16; d += 3) {
                    Vec3 m = start.add(ray.scale(d));
                    s.sendParticles(ParticleTypes.END_ROD, m.x, m.y + 0.5, m.z, 2, .2, .3, .2, .03);
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, m.x, m.y + 0.4, m.z, 3, .3, .2, .3, .04);
                }
            }
        }
        case PETAL, ECLIPSE -> {
            Vec3 center = marks.isEmpty() ? start : marks.getFirst();
            if (age == 0) {
                skyBolt(s, center);
                chargeNearbyPylons(s, center, 7.0);
                s.sendParticles(BLUE_ICE_SHARD, center.x, center.y + 0.4, center.z, 14, 1.5, .5, 1.5, .16);
                s.sendParticles(ParticleTypes.SMALL_GUST, center.x, center.y + 0.8, center.z, 2, .5, .2, .5, .04);
            } else if (age == 24) {
                for (int i = 0; i < 4; i++) {
                    double a = i * Math.PI / 2;
                    Vec3 bp = center.add(7.5 * Math.cos(a), 0, 7.5 * Math.sin(a));
                    skyBolt(s, bp);
                    chargeNearbyPylons(s, bp, 6.0);
                }
                circle(s, center.add(0, 0.4, 0), 7.5, 14, BLUE_ICE_SHARD);
            } else if (cast == Move.ECLIPSE && age == Battle.SLAM) {
                skyBolt(s, start);
                chargeNearbyPylons(s, start, 12.0);
                exchanges.spawnUpdraft(start.x + 5.5, ground, start.z);
                s.sendParticles(ParticleTypes.SONIC_BOOM, start.x, start.y + 1.2, start.z, 1, 0, 0, 0, 0);
                s.sendParticles(ICE_PILLAR, start.x, start.y + 0.2, start.z, 20, 2.2, .2, 2.2, .22);
                s.sendParticles(BLUE_ICE_SHARD, start.x, start.y + 0.5, start.z, 24, 2.2, .6, 2.2, .20);
                s.sendParticles(ParticleTypes.SMALL_GUST, start.x, start.y + 0.9, start.z, 3, 1.2, .3, 1.2, .05);
            } else if (age == Battle.AFTERSHOCK) {
                for (int i = 0; i < 6; i++) {
                    double a = Battle.ray(i, false);
                    for (int r = 3; r <= Battle.FAULT_END; r += 3) {
                        Vec3 v = start.add(r * Math.sin(a), .25, r * Math.cos(a));
                        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 4, .42, .38, .42, .09);
                    }
                }
            } else if (wave && age == Battle.FAULT_WARNING) {
                soundAt(s, start, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.35F, .66F);
            } else if (wave && age % 2 == 0) {
                double rWave = Battle.wave(age - Battle.SLAM);
                circle(s, start.add(0, 0.25, 0), rWave, 20, BLUE_ICE_SHARD);
            }
        }
        }
        for (LivingEntity f : foes) {
            if (!isAlive())
                return;
            if (!f.isAlive() || touched.contains(f.getUUID()) || !hasLineOfSight(f))
                continue;
            Vec3 gap = f.position().subtract(launch).horizontal();
            double r = gap.length();
            double x = gap.x * axis.z - gap.z * axis.x, z = gap.dot(axis);

            double vertGround = Math.abs(f.getY() - ground);
            double vertBest = Math.min(vertGround, Math.abs(f.getY() - getY()));
            boolean bite = cast == Move.LANCE && (age < 14 || age >= Battle.RETURN_BITE)
                    && Math.abs(f.getY() - getY()) < 3.4 && headMinDist(f.position()) <= Battle.BITE_RADIUS
                    && (age < 14 || inReturnLane(f.position()));
            boolean hit = switch (cast) {
            case TAIL -> Battle.tail(r, z, f.getY() - ground);
            case WAVE -> Math.abs(r - Battle.wave(Battle.waveTick(age))) < .88 && vertGround < .65;
            case STAR -> Battle.crossing(x, z, age >= 24) && vertBest < 4.2;
            case LANCE -> bite || hitsLanceWake(f.position(), age);
            case THUNDER -> vertBest < 6.5 && horizontalSq(marks.getFirst(), f) <= 2.62 * 2.62;
            case PETAL, ECLIPSE -> {
                if (age == Battle.AFTERSHOCK)
                    yield Battle.faultHit(gap.x, gap.z, f.getY() - ground);
                if (wave)
                    yield Math.abs(r - Battle.wave(age - Battle.SLAM)) < .94 && vertGround < .65;
                double d2 = horizontalSq(marks.getFirst(), f);
                yield (age == 0 ? d2 <= 3.95 * 3.95 : d2 > 3.95 * 3.95 && d2 < 11.3 * 11.3) && vertBest < 4.5;
            }
            case DASH -> (Math.abs(x) <= 2.45 && z >= 0 && z <= goal.subtract(launch).horizontalDistance()
                    && headMinDist(f.position()) <= 2.65 && Math.abs(f.getY() - getY()) < 3.6)
                    || (age == 10 && Math.abs(x) <= 2.2 && z >= 0 && z <= goal.subtract(launch).horizontalDistance()
                            && vertBest < 3.5);
            case RING -> Battle.ring(r) && vertBest < 3.4;
            case FROST -> r >= 1.5 && r <= Battle.FROST_REACH
                    && axis.yRot((float) Battle.breathAngle(age)).dot(gap.normalize()) >= Math.cos(Math.toRadians(11.0))
                    && vertBest < 4.0;
            case HAIL -> hailHit(f);
            };
            if (!hit) {
                // Perfect Jump-Evade (凌波闪避): cleanly leaping over ground tail-sweep or shockwaves
                if (f instanceof ServerPlayer p) {
                    double dy = p.getY() - ground;
                    boolean horizWave = switch (cast) {
                    case TAIL -> Battle.tail(r, z, 0.);
                    case WAVE -> Math.abs(r - Battle.wave(Battle.waveTick(age))) < 1.10;
                    case ECLIPSE -> (age == Battle.AFTERSHOCK && Battle.faultHit(gap.x, gap.z, 0.))
                            || (wave && Math.abs(r - Battle.wave(age - Battle.SLAM)) < 1.15);
                    default -> false;
                    };
                    if (CombatMechanics.isPerfectWaveJump(horizWave, p.onGround(), dy)
                            && exchanges.tryJumpEvade(p.getUUID(), tickCount)) {
                        p.addEffect(new MobEffectInstance(MobEffects.SPEED, 32, 0, false, false, true));
                        soundAt(s, p.position(), SoundEvents.BREEZE_SLIDE, .78F, 1.55F);
                        s.sendParticles(ParticleTypes.SMALL_GUST, p.getX(), p.getY() + .15, p.getZ(), 2, .25, .08, .25,
                                .02);
                        s.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + .25, p.getZ(), 10, .35, .15, .35,
                                .07);
                        emitCue(Presentation.EVADE, p.position());
                    }
                }
                continue;
            }
            touched.add(f.getUUID());
            boolean guardBroken = false;
            float baseDmg = BossConfig.get().scaledDamage(cast.damage + 1.5F + (phase - 1) * 2.0F, isAscended());
            float damage = baseDmg * (pearlDisrupted ? CombatMechanics.PEARL_DISRUPTED_DAMAGE_SCALE : 1.0F);
            if (f instanceof ServerPlayer p) {
                // Mid-Air Lightning Reversal (凌空雷返 - Sekiro style): catch incoming lightning while airborne!
                boolean holdingMirror = p.getMainHandItem().is(ModItems.MIRROR_AEGIS)
                        || p.getOffhandItem().is(ModItems.MIRROR_AEGIS);
                boolean catching = p.isSwinging() || p.getUseItem().is(ModItems.MIRROR_AEGIS);
                if (CombatMechanics.canCatchLightningReversal(cast, p.onGround(), catching)
                        && exchanges.startReversal(p.getUUID(), holdingMirror, p.getCurrentSwing())) {
                    p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, holdingMirror ? 38 : 26, 0, false, false,
                            true));
                    ModEffects.applyStormResonance(p, 80, 0);
                    p.setDeltaMovement(p.getDeltaMovement().x, Math.max(p.getDeltaMovement().y, 0.20),
                            p.getDeltaMovement().z);
                    p.syncVelocity = true;
                    soundAt(s, p.position(), SoundEvents.LIGHTNING_BOLT_IMPACT, 1.1F, 1.52F);
                    soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_RESONATE, 1.25F, 1.68F);
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY(), p.getZ(), 32, 0.45, 0.55, 0.45,
                            0.18);
                    emitCue(Presentation.REVERSAL_CATCH, p.getEyePosition());
                    p.sendOverlayMessage(Component.literal("§e⚡ 凌空接雷！落地前左键挥击反劈！"));
                    continue;
                }
                if (deflect(s, p)) {
                    lastContact.put(p.getUUID(), tickCount);
                    if (bite && age < 14)
                        stance = stanceThreshold();
                    continue;
                }
                // Passive shield camping gets shattered by heavy slams & storms (encouraging timed Perfect Deflect / Reversal).
                if (p.isBlocking() && CombatMechanics.breaksPassiveShield(cast, phase, isAscended())) {
                    ItemStack held = p.getUseItem();
                    if (!held.isEmpty())
                        p.getCooldowns().addCooldown(held,
                                CombatMechanics.guardBreakCooldownTicks(cast, phase, isAscended()));
                    p.stopUsingItem();
                    guardBroken = true;
                    damage *= 0.52F;
                    soundAt(s, p.position(), SoundEvents.SHIELD_BREAK.value(), 1.05F, 0.85F);
                    soundAt(s, p.position(), ICE_CRACK, 1.10F, 1.15F);
                    s.sendParticles(BLUE_ICE_SHARD, p.getX(), p.getEyeY(), p.getZ(), 18, 0.35, 0.35, 0.35, 0.16);
                    p.sendOverlayMessage(Component.literal("§c重击破盾！ §7· §e精准弹反或凌空雷返可完破此招"));
                }
            }
            float hpBefore = f.getHealth();
            if (f.hurtServer(s, damageSources().mobAttack(this), damage)) {
                if (f instanceof ServerPlayer)
                    anyPlayerDamaged = true;
                if (heavyFrame && contact() == 0)
                    entityData.set(CONTACT, 3);
                landed = true;
                // Elemental frost-lightning pressure floor against heavily armored players & bosses.
                float dealtHp = Math.max(0F, hpBefore - f.getHealth());
                float pierceFloor = CombatMechanics.elementalPierceFloor(cast, phase, isAscended(), pearlDisrupted)
                        * (guardBroken ? 0.65F : 1.0F);
                float residual = pierceFloor - dealtHp;
                if (residual >= 0.75F && f.isAlive()) {
                    f.setInvulnerableTime(0);
                    f.hurtServer(s, CombatMechanics.isFrostAspect(cast) ? damageSources().freeze()
                            : damageSources().magic(), residual);
                }
                if (CombatMechanics.isFrostAspect(cast)) {
                    ModEffects.applyFrostMark(f, 120, 2);
                    f.setTicksFrozen(Math.min(130, f.getTicksFrozen() + 65));
                } else if (CombatMechanics.isLightningAspect(cast) || cast == Move.DASH) {
                    ModEffects.triggerFrostShatter(s, f, this, isAscended() ? 6.5F : 5.0F);
                    if (f.getTicksFrozen() > 20) {
                        f.setTicksFrozen(0);
                        s.sendParticles(ParticleTypes.SNOWFLAKE, f.getX(), f.getEyeY(), f.getZ(), 14, .45, .45,
                                .45, .10);
                    }
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, f.getX(), f.getEyeY(), f.getZ(), 16, .4, .5, .4,
                            .08);
                }
                lastContact.put(f.getUUID(), tickCount);
                // Vanilla already applies knockback. Keep the target in reach of the next exchange.
                boolean slam = cast == Move.TAIL || cast == Move.WAVE || cast == Move.ECLIPSE && age == Battle.SLAM;
                if (gap.lengthSqr() > 1e-4) {
                    f.push(gap.normalize().scale(slam ? .46 : .28).add(0, slam ? .16 : .08, 0));
                    if (f instanceof ServerPlayer sp)
                        sp.syncVelocity = true;
                }
            }
        }
    }
}
