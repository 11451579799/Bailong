package dev.jixue;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.item.*;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import dev.jixue.Battle.Move;
import static dev.jixue.StrikeEffects.BLUE_ICE_SHARD;
import static dev.jixue.StrikeEffects.FROST_SPARK;
import static dev.jixue.StrikeEffects.ICE_PILLAR;
import static dev.jixue.StrikeEffects.chargeNearbyPylons;
import dev.jixue.FrostPattern.Shape;
import static dev.jixue.StrikeEffects.dot;
import static dev.jixue.StrikeEffects.stormBolt;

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
    private static final EntityDataAccessor<Integer> SEVERED = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CUT_CHANNELS = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CLOUDS = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> INITIATIVE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final int CAN_CALL = 1, CALLED = 2, CAN_VAULT = 4, IN_RITE = 8, RIDING = 16;
    private static final EntityDataAccessor<Integer> RITE_PHASE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> FLOOR = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SUPPORT = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<BlockPos> FOOTING = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> POSTURE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    // Only the visible player's entity id is needed. AIM stays locked to the telegraph.
    private static final EntityDataAccessor<Integer> WATCH = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> POINTS = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PARTS_ACTIVE = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BOOLEAN);
    // -1 dissolves normally, 0 awaits a settled body, positive IDs hand off to the saved remains.
    private static final EntityDataAccessor<Integer> REMAINS = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LANDING = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.STRING);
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
    private static final EntityDataAccessor<Boolean> LAST_STAND = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<BlockPos> STORM_CENTER = SynchedEntityData.defineId(WhiteDragon.class,
            EntityDataSerializers.BLOCK_POS);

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

    float bodyScale() {
        return Flight.encounterScale(isAscended());
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        return super.getDefaultDimensions(pose).scale(entityData == null ? Flight.STANDARD : bodyScale());
    }

    boolean isEngaged() {
        return entityData.get(ENGAGED);
    }

    boolean lastStand() {
        return entityData.get(LAST_STAND);
    }

    boolean bracingForDuel() {
        return CombatMechanics.braceForDuel(visualPhase(), lastStand(), staggerTicks(), getHealth() / getMaxHealth());
    }

    BlockPos stormCenter() {
        return entityData.get(STORM_CENTER);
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

    float support() {
        return entityData.get(SUPPORT);
    }

    int posture() {
        return entityData.get(POSTURE);
    }

    int severedHorns() {
        return entityData.get(SEVERED);
    }

    int visualPhase() {
        // The server commits after the current strike and punish window.
        return entityData.get(RITE_PHASE);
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
        if (key == ASCENDED) {
            refreshDimensions();
            flight = serverFlight = null;
        }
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
        boolean route = attack.move() == Move.LANCE && attack.stage() == AttackCycle.Stage.ACTIVE && marks.size() == 2;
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

    private final AttackCycle attack = new AttackCycle();
    private final StormBanks clouds = new StormBanks();
    private static final EntityTypeTest<Entity, AbstractArrow> ARROWS = EntityTypeTest.forClass(AbstractArrow.class);
    private final List<AbstractArrow> cloudArrows = new ArrayList<>();
    private int stance, broken, cueSeq, scaledParty = 1;
    private boolean meleeEyeHit;
    private boolean phaseOpener;
    private boolean stormOffered;
    private int stormCooldown, duelBeat;
    private int climb;
    private Vec3 climbPivot;
    private boolean climbUsed;
    private long lastCueTime = Long.MIN_VALUE;
    private BossConfig scaledConfig;
    private boolean scaledAscended;
    private int battleTicks, parryCount, wispCooldown = 140, lastStancePressureTick, watchHoldTicks;
    private boolean anyPlayerDamaged, bonusHornDropped;
    private int thunderHits, galeHits;
    private BlockPos altarPos;
    private final Battle.Chain chain = new Battle.Chain();
    private final CombatMechanics.ExchangeTracker exchanges = new CombatMechanics.ExchangeTracker();
    private final StrikeEffects strikes = new StrikeEffects(this, exchanges);
    private final DragonTerrain terrain = new DragonTerrain();
    private int rite, riteLength, shieldTicks, flybyCooldown, ambientStormTick;
    private Vec3 riteCenter;
    private double riteBearing;
    private int riteHand;
    private boolean introduced, breaching, heavyFrame, impactPending, crashPending, leavingTether;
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
    private final Map<UUID, Integer> lastRescue = new HashMap<>();
    private final Map<UUID, Integer> lastContact = new HashMap<>();
    private final List<Vec3> marks = new ArrayList<>();
    private Vec3 home, goal, axis = new Vec3(0, 0, 1), launch = Vec3.ZERO, dashStart = Vec3.ZERO, dashP0 = Vec3.ZERO,
            dashP1 = Vec3.ZERO, dashP2 = Vec3.ZERO, lanceStart2 = Vec3.ZERO, lanceGoal2 = Vec3.ZERO,
            velocity = Vec3.ZERO, accel = Vec3.ZERO;
    private int phase = 1, turn;
    private double ground, smoothTerrainY, groundClearance = 4.0;
    private final double[] supportSamples = new double[5];
    private boolean terrainInit;
    private boolean assisted, deathImpact;
    private Vec3 lastGlide;
    private float bankYaw;
    private Vec3 sample, drift = Vec3.ZERO, trap;
    private int sampleTick, orbitBias, retreatTicks, tetherReady;
    private float incoming;
    private float yawVel, castYaw, lanceYaw2;
    private double orbit, idlePhase, idleBearing;
    private int orbitHand = 1;
    private int idle;
    private boolean watchingFoe, resyncOrbit;
    private UUID quarry;
    private UUID lastAttackerId;
    private int lastAttackedTick = -1000;
    private static final EntityTypeTest<Entity, LivingEntity> LIVING = EntityTypeTest.forClass(LivingEntity.class);
    private final List<LivingEntity> cachedFoes = new ArrayList<>();
    private final List<LivingEntity> contacts = new ArrayList<>();
    private final List<ServerPlayer> nearbyPlayers = new ArrayList<>(4);

    // Client-side interpolated heading state for silky 60-240fps rendering.
    private float renderPrevHeading, renderCurHeading;
    private boolean headingInit;

    // Server-side 16-part articulated hitboxes & self-physics proxy.
    private final DragonPart[] parts = new DragonPart[Flight.PART_COUNT];
    private StormEye stormEye;
    private int nextEyeHit;
    private record Call(Vec3 point, BlockPos pin) {}
    private Call called, answering;
    private int callReady, vaultReady, callWait;
    private Flight serverFlight;
    private int lastStanceTick = -1;
    private UUID lastStanceAttacker;
    private float lastStanceGain;

    public WhiteDragon(EntityType<? extends WhiteDragon> type, Level world) {
        super(type, world);
        refreshDimensions();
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
        b.define(SEVERED, 0);
        b.define(CUT_CHANNELS, 0);
        b.define(CLOUDS, 0);
        b.define(INITIATIVE, 0);
        b.define(RITE_PHASE, 1);
        b.define(FLOOR, 0F);
        b.define(SUPPORT, Float.NEGATIVE_INFINITY);
        b.define(FOOTING, BlockPos.ZERO);
        b.define(POSTURE, 0);
        b.define(POINTS, 0);
        b.define(WATCH, -1);
        b.define(PARTS_ACTIVE, false);
        b.define(REMAINS, -1);
        b.define(LANDING, "");
        b.define(CONTACT, 0);
        b.define(STANCE_SYNC, 0);
        b.define(STAGGER_SYNC, 0);
        b.define(CUE, 0);
        b.define(CUE_OFFSET, new org.joml.Vector3f());
        b.define(ASCENDED, false);
        b.define(ENGAGED, false);
        b.define(LAST_STAND, false);
        b.define(STORM_CENTER, BlockPos.ZERO);
        for (var key : STAMPS)
            b.define(key, new org.joml.Vector3f());
    }

    BlockPos combatAltar() {
        return rite == 0 && quarry != null ? altarPos : null;
    }

    boolean supportsCourt(int x, int y, int z, boolean impact) {
        return altarPos != null && CloudseaSanctum.loadBearing(x - altarPos.getX(), y - altarPos.getY(),
                z - altarPos.getZ(), impact);
    }

    /** Configures standard vs. Ascended Eclipse encounter scaling and optional Altar link. */
    void configureEncounter(boolean ascended, BlockPos altar) {
        entityData.set(ASCENDED, ascended);
        this.altarPos = altar == null ? null : altar.immutable();
        if (altar != null)
            home = Vec3.atCenterOf(altar).add(0, 11, 0);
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

    int remainsId() {
        return entityData.get(REMAINS);
    }

    String landingData() {
        return entityData.get(LANDING);
    }

    @Override
    public boolean isPickable() {
        return isAlive() && !entityData.get(PARTS_ACTIVE);
    }

    @Override
    protected void tickDeath() {
        // Loot and advancements already ran in die(). Let vanilla perform the final removal once.
        if (deathTime < Presentation.DEATH_TICKS - 1)
            deathTime++;
        else
            super.tickDeath();
    }

    // An altar's flight floor or a temporary bridge can be above the final
    // landing site. Let vanilla stop the head on the first real ledge.
    private double landingBed(ServerLevel s) {
        double bed = Math.min(support(), getY());
        if (getY() > bed + 2.2)
            return bed;
        var probe = new BlockPos.MutableBlockPos();
        for (int y = Mth.floor(getY()); y >= Math.max(s.getMinY(), Mth.floor(getY()) - 12); y--) {
            probe.set(getBlockX(), y, getBlockZ());
            BlockState block = s.getBlockState(probe);
            if (!block.getFluidState().isEmpty())
                return bed;
            VoxelShape shape = block.getCollisionShape(s, probe);
            if (!shape.isEmpty())
                return Math.min(getY(), y + shape.max(Direction.Axis.Y));
        }
        return bed;
    }

    // A temporary bridge can disappear before the spine settles. Coast back
    // over the permanent court, choosing the nearer tangent for the neck.
    private void planReturn(ServerLevel s) {
        if (altarPos == null || !s.isLoaded(altarPos)
                || !(s.getBlockEntity(altarPos) instanceof ModBlocks.AltarEntity altar) || !altar.hasCourt(s))
            return;
        Vec3 center = Vec3.atBottomCenterOf(altarPos);
        Vec3 radial = position().subtract(center).horizontal();
        if (radial.lengthSqr() > 64 * 64)
            return;
        if (radial.lengthSqr() > 7 * 7)
            radial = radial.normalize().scale(7);
        // Keep the winning player's camera and the drops clear of the snout.
        Vec3 witness = center;
        double nearest = 24 * 24;
        for (ServerPlayer player : s.players()) {
            double dist = player.distanceToSqr(this);
            if (dist < nearest && player.isAlive() && !player.isSpectator()) {
                nearest = dist;
                witness = player.position();
            }
        }
        lastGlide = courtLanding(s, center.add(radial), witness, center.y, false);
        if (lastGlide == null)
            return;
        entityData.set(SUPPORT, (float) center.y);
        Vec3 offset = lastGlide.subtract(center);
        bankYaw = Flight.courtYaw(offset, heading());
        if (serverFlight == null)
            serverFlight = new Flight(bodyScale());
        serverFlight.courtCourse(offset, bankYaw, witness.subtract(center));
        entityData.set(LANDING, serverFlight.landingData());
    }

    private void descend(ServerLevel s) {
        if (!deathImpact && (deathTime == 1 || serverFlight == null) && remainsId() == 0)
            planReturn(s);
        if (!deathImpact || remainsId() == 0 && (velocity.y < 0 || deathTime % 6 == 0)) {
            double drop = Math.max(-2.1, velocity.y * .95 - .13);
            double bed = landingBed(s);
            boolean coast = false;
            Vec3 drift = velocity.horizontal().scale(.88);
            if (!deathImpact && lastGlide != null && deathTime <= 50) {
                Vec3 delta = lastGlide.subtract(position()).horizontal();
                double distance = delta.length();
                face(heading() + Math.clamp(Mth.wrapDegrees(bankYaw - heading()), -7f, 7f));
                drift = delta.scale(Math.min(.34, 1.45 / Math.max(.01, distance)));
                if (distance > .65) {
                    // Keep enough altitude to clear broken parapets. Vanilla
                    // collision still stops the head on player-built walls.
                    double clearance = Math.min(7, .67 * (distance - .65));
                    if (horizontalCollision)
                        clearance = 10;
                    drop = Math.max(drop, Math.min(.78, lastGlide.y + clearance - getY()));
                    coast = true;
                }
            }
            if (!coast && bed < support() - .01)
                entityData.set(SUPPORT, (float) bed);
            velocity = drift.add(0, Math.max(drop, Math.min(0, bed - getY())), 0);
            move(MoverType.SELF, velocity);
            if (!coast && (getY() <= bed + .02 || verticalCollision && drop < 0)) {
                velocity = Vec3.ZERO;
                if (!deathImpact) {
                    deathImpact = true;
                    soundAt(s, position(), DragonVoice.SLAM, 1.25F, .74F);
                    emitCue(Presentation.CRASH, position());
                    FrostPattern.emit(s, Shape.FALL, position(), 4.5);
                    s.sendParticles(ParticleTypes.CLOUD, getX(), getY() + .25, getZ(), 16, 3, .2, 3, .08);
                }
            }
        }
        if (remainsId() == 0) {
            if (serverFlight == null)
                serverFlight = new Flight(bodyScale());
            Flight.Touchdown hit = serverFlight.settleServer(this);
            if (hit != null && (hit.link() == 9 || hit.link() == 32 || hit.link() == 58 || hit.link() == 83)) {
                float along = hit.link() / (float) Flight.LINKS;
                soundAt(s, hit.ground(), DragonVoice.BODY_FALL, 1.08f - .45f * along, .74f + .48f * along);
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 edge = hit.ground().add(hit.side().scale(side * (hit.radius() + .5)));
                    s.sendParticles(ParticleTypes.CLOUD, edge.x, edge.y + .45, edge.z, 5, .7, .3, .7, .06);
                }
            }
            if (landingData().isEmpty())
                entityData.set(LANDING, serverFlight.landingData());
            if (deathTime >= Presentation.REST_TICK) {
                int id = DragonRemains.leave(s, this, serverFlight.restPose());
                if (id != 0)
                    entityData.set(REMAINS, id);
            }
        }
        if (deathTime == 110 || deathTime == 152)
            soundAt(s, position(), SoundEvents.AMETHYST_BLOCK_RESONATE, 1.6F, .65F + deathTime / 220F);
        if (deathTime == Presentation.VICTORY_TICK) {
            emitCue(Presentation.DEATH, position());
            soundAt(s, position(), SoundEvents.AMETHYST_BLOCK_CHIME, 1.8F, .88F);
            s.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 2, getZ(), 24, 2.0, 1.1, 2.0, .11);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level() instanceof ServerLevel s) {
            if (isAlive()) {
                // Publish the result of this tick, including the last frame of
                // recovery. The right-click prompt must agree with tryMountSpine.
                if (!isNoAi())
                    hud(s);
                updateServerPhysics(s);
            } else {
                discardParts();
                if (deathTime > 0 && !isRemoved())
                    descend(s);
            }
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
            flight = new Flight(bodyScale());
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
        // Keep contact timing on committed attacks, let the heavier body coast in free flight.
        double inertia = 1 + (bodyScale() - 1) * (powered ? .16 : .80);
        velocity = PursuitPath.brake(velocity, next, powered || broken > 0, inertia);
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
        if (!DragonTerrain.allowed(s)) {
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
        boolean diving = attack.move() == Move.ECLIPSE;
        double limit = diving ? 3.65 : 2.95;
        double speed = Math.clamp(delta.length() / Math.max(1, remaining) * 1.62, .35, limit);
        drive(delta.normalize().scale(speed), diving ? .94 : .62, .46, .034);
        velocity = PursuitPath.diveStep(velocity, delta, remaining, limit);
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
        float turnLoad = (float) Math.sqrt(bodyScale());
        maxAccel /= turnLoad;
        float aeroMax = (float) (maxSpeed / (turnLoad * (1.0 + 0.65 * spd)));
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
        steer(dst, coast, maxAccel / Math.sqrt(bodyScale()), slowRadius * Math.sqrt(bodyScale()));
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
        double ceiling = s.getMaxY() - 6;
        Vec3 out = new Vec3(target.x, Math.min(y, ceiling), target.z);
        AABB box = getDimensions(getPose()).makeBoundingBox(out);
        if (!s.noBlockCollision(this, box)) {
            for (double lift = 1.5; lift <= 6.0 && out.y + lift <= ceiling; lift += 1.5) {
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
        if (isAlive() && distanceToSqr(p) < 64 * 64)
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

    private void guardFlight(ServerLevel level) {
        float support = support();
        if (altarPos != null) {
            support = altarPos.getY();
        } else if (!Float.isFinite(support) || (tickCount & 3) == 0) {
            // Use the shoulders of the flight path. Probing the strike target follows a
            // falling player into a trench, while a heightmap alone mistakes roofs for floors.
            double x = getX() + 1.5 * velocity.x, z = getZ() + 1.5 * velocity.z, y = getY();
            supportSamples[0] = terrainTop(level, x, z, y);
            supportSamples[1] = terrainTop(level, x + 4, z, y);
            supportSamples[2] = terrainTop(level, x - 4, z, y);
            supportSamples[3] = terrainTop(level, x, z + 4, y);
            supportSamples[4] = terrainTop(level, x, z - 4, y);
            support = PursuitPath.support(supportSamples, support);
        }
        if (support != support())
            entityData.set(SUPPORT, support);
        Move move = attack.move();
        boolean slam = move == Move.WAVE || move == Move.ECLIPSE && clock() <= Battle.SLAM + 1;
        boolean contact = broken > 0 || slam || heavyFrame;
        double minimum = broken > 0 ? .48 : slam ? (move == Move.ECLIPSE ? 1.1 : .38) : heavyFrame ? .64
                : lastStand() && attack.resting() ? .58
                : attack.resting() || move == Move.TAIL ? 1.65 : 3.35;
        double vy = PursuitPath.vertical(velocity.y, getY() - support, minimum, contact);
        if (vy > velocity.y) {
            velocity = velocity.with(Direction.Axis.Y, vy);
            if (accel.y < 0)
                accel = accel.with(Direction.Axis.Y, 0);
        }
    }

    @Override
    public void travel(Vec3 ignored) {
        if (level() instanceof ServerLevel s && isAlive() && !isNoAi()) {
            guardFlight(s);
            // Vanilla collision must see the cleared leading edge on this very tick.
            if (!entering())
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
        v.putBoolean("StormOffered", stormOffered);
        v.putInt("StormCooldown", stormCooldown);
        v.putInt("DuelBeat", duelBeat);
        v.putBoolean("LastStand", lastStand());
        v.putBoolean("FinalClimb", climbUsed);
        v.putInt("Severed", severedHorns());
        v.putInt("ThunderHits", thunderHits);
        v.putInt("GaleHits", galeHits);
        v.putBoolean("HornReward", bonusHornDropped);
        v.putBoolean("LeaveRemains", remainsId() == 0);
        v.putBoolean("BodyPlaced", remainsId() > 0);
        if (remainsId() == 0) {
            v.putFloat("FallenFloor", support());
            v.putString("Landing", landingData());
            v.putBoolean("FallenImpact", deathImpact);
        }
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
        entityData.set(RITE_PHASE, phase);
        introduced = v.getBooleanOr("Awakened", turn > 0);
        terrain.shapedArena = v.getBooleanOr("ShapedArena", false);
        stormOffered = v.getBooleanOr("StormOffered", terrain.shapedArena);
        stormCooldown = Math.clamp(v.getIntOr("StormCooldown", 0), 0, Battle.STORM_INTERVAL);
        duelBeat = Math.max(0, v.getIntOr("DuelBeat", 0));
        entityData.set(LAST_STAND, v.getBooleanOr("LastStand", false));
        climbUsed = v.getBooleanOr("FinalClimb", false);
        entityData.set(SEVERED, v.getIntOr("Severed", 0) & CombatMechanics.BOTH_HORNS);
        thunderHits = Math.clamp(v.getIntOr("ThunderHits", 0), 0, CombatMechanics.HORN_HITS);
        galeHits = Math.clamp(v.getIntOr("GaleHits", 0), 0, CombatMechanics.HORN_HITS);
        bonusHornDropped = v.getBooleanOr("HornReward", false);
        if (getHealth() <= 0) {
            if (v.getBooleanOr("BodyPlaced", false)) {
                deathTime = Presentation.DEATH_TICKS - 1;
            } else if (v.getBooleanOr("LeaveRemains", false)) {
                entityData.set(REMAINS, 0);
                entityData.set(POSTURE, 2);
                entityData.set(SUPPORT, v.getFloatOr("FallenFloor", (float) getY()));
                entityData.set(LANDING, v.getStringOr("Landing", ""));
                deathImpact = v.getBooleanOr("FallenImpact", false);
            }
        }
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
            entityData.set(REMAINS, 0);
            boolean asc = isAscended();
            spawnAtLocation(level, new ItemStack(ModItems.HEART));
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
                || Setsu.isMaiden(le))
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
        // Unlocated damage (including area hits) has no precision bonus.
        float armor = CombatMechanics.armorMultiplier(phase, false, false);
        float multiplier = source.is(DamageTypeTags.IS_PROJECTILE)
                || CombatMechanics.braceForDuel(phase, lastStand(), broken, getHealth() / getMaxHealth()) ? 1F
                : CombatMechanics.hitMultiplier(false, false, broken > 0, attack.resting());
        boolean took = super.hurtServer(world, source, amount * .60F * armor * multiplier);
        if (took) {
            incoming += Math.max(0, before - getHealth());
            updateBarProgress();
        }
        if (took && isHostileLiving(attacker) && isAlive()) {
            lastAttackerId = attacker.getUUID();
            lastAttackedTick = tickCount;
            if (broken == 0) {
                stance += Math.min(22, Math.round((before - getHealth()) / armor * (attack.stage() == AttackCycle.Stage.WINDUP ? 1.55F : 0.92F)));
                lastStancePressureTick = tickCount;
                if (stance >= stanceThreshold() && rite == 0)
                    shatter(world);
            }
        }
        return took;
    }

    Vec3 pupilPosition(int side) {
        return serverFlight.worldEye(position(), side);
    }

    private Vec3 struckEye(DamageSource source) {
        if (serverFlight == null || !serverFlight.hasPose() || source.is(DamageTypeTags.IS_EXPLOSION))
            return null;
        Entity direct = source.getDirectEntity();
        if (direct instanceof Player player && (source.is(DamageTypeTags.IS_PLAYER_ATTACK)
                || source.is(DamageTypeTags.IS_MACE_SMASH)))
            return serverFlight.eyeHit(position(), player.getEyePosition(), player.getLookAngle(),
                    player.entityInteractionRange(), broken > 0);
        if (direct != null && source.is(DamageTypeTags.IS_PROJECTILE)) {
            // Vanilla stops at the outer box. Continue the incoming segment through the head only.
            Vec3 motion = direct.getDeltaMovement();
            return serverFlight.eyeHit(position(), direct.position(), motion, motion.length() + 4 * bodyScale(),
                    broken > 0);
        }
        return null;
    }

    // Use the actual skull axes, including bank. Either cheek can finish the last horn.
    private void chipHorn(ServerLevel world, ServerPlayer player, Vec3 from, boolean execution) {
        int mask = severedHorns();
        if (mask == CombatMechanics.BOTH_HORNS || serverFlight == null || !serverFlight.hasPose())
            return;
        Vec3 left = pupilPosition(1), right = pupilPosition(-1);
        int horn = CombatMechanics.exposedHorn(mask, from.distanceToSqr(left) <= from.distanceToSqr(right));
        boolean thunder = horn == CombatMechanics.TEMPEST;
        int hits = execution ? CombatMechanics.HORN_HITS : thunder ? ++thunderHits : ++galeHits;
        Vec3 at = thunder ? left : right;
        if (hits < CombatMechanics.HORN_HITS) {
            soundAt(world, at, ICE_CRACK, .8f, 1.3f - hits * .2f);
            player.sendOverlayMessage(Component.literal((thunder ? "§b左角" : "§b右角")
                    + "裂痕  §f" + hits + "/" + CombatMechanics.HORN_HITS));
            return;
        }
        entityData.set(SEVERED, mask | horn);
        soundAt(world, at, ICE_CRACK, 2.0F, .55F);
        world.sendParticles(BLUE_ICE_SHARD, at.x, at.y + .6, at.z, 26, .5, .45, .5, .14);
        world.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + .6, at.z, 18, .36, .4, .36, .17);
        if (execution && lastStand())
            return;
        Component message = Component.literal(thunder ? "§6左角已断  §f召雷只剩首尾两击" : "§6右角已断  §f天劫风压减半");
        for (ServerPlayer watcher : bar.getPlayers())
            watcher.sendOverlayMessage(message);
    }

    boolean hurtPart(ServerLevel world, DragonPart part, DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker == this || (attacker instanceof DragonPart dp && dp.isPartOf(this)))
            return false;
        Flight.PartSpec spec = part.spec();
        boolean projectile = source.is(DamageTypeTags.IS_PROJECTILE);
        boolean plungeCrit = source.getDirectEntity() == attacker && attacker instanceof ServerPlayer sp
                && CombatMechanics.isAerialPlungeCrit(part.isWeakpoint(), sp.onGround(), sp.getDeltaMovement().y,
                        (float) sp.fallDistance);
        Vec3 eye = part.isWeakpoint() ? struckEye(source) : null;
        float armor = CombatMechanics.armorMultiplier(phase, part.isWeakpoint(), eye != null);
        float impactDamage = projectile
                ? CombatMechanics.projectileDamage(amount, part.isWeakpoint(), eye != null, broken > 0, attack.resting())
                : amount * CombatMechanics.hitMultiplier(part.isWeakpoint(), eye != null, broken > 0, attack.resting(), meleeEyeHit);
        if (CombatMechanics.braceForDuel(phase, lastStand(), broken, getHealth() / getMaxHealth()))
            impactDamage = amount;
        else if (plungeCrit)
            impactDamage *= CombatMechanics.PLUNGE_DAMAGE_MULTIPLIER;
        float before = getHealth();
        boolean took = super.hurtServer(world, source, impactDamage * spec.damageScale() * armor);
        if (!took)
            return false;
        float dealt = Math.max(0F, before - getHealth());
        if (eye != null && !projectile && broken > 0 && dealt > 0)
            meleeEyeHit = true;
        incoming += dealt;
        updateBarProgress();
        Vec3 hitPos = eye != null ? eye : part.center();
        if (isAlive() && attacker instanceof ServerPlayer sp && part.isWeakpoint() && dealt > 0
                && (eye != null || (broken > 0 || attack.resting()) && dealt / armor >= 3)
                && !source.is(DamageTypeTags.IS_EXPLOSION))
            chipHorn(world, sp, eye != null ? eye : sp.getEyePosition(), false);
        if (isHostileLiving(attacker) && isAlive()) {
            lastAttackerId = attacker.getUUID();
            lastAttackedTick = tickCount;
            if (broken == 0) {
                // Final-phase scales protect health without locking out stance breaks or counters.
                float pressure = dealt / armor;
                float rawStance = Math.round(pressure * (attack.stage() == AttackCycle.Stage.WINDUP ? 1.55F : 0.92F)) * spec.stanceScale();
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
                if (attack.stage() == AttackCycle.Stage.ACTIVE
                        && Battle.breaksReturn(attack.move(), clock(), part.isWeakpoint(), pressure))
                    stance = stanceThreshold();
                if (attack.tryDisrupt(part.isWeakpoint(), pressure)) {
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
            if (eye != null) {
                world.sendParticles(ParticleTypes.ELECTRIC_SPARK, eye.x, eye.y, eye.z, 16, .16, .16, .16, .10);
                soundAt(world, eye, ICE_CRACK, .95F, 1.8F);
            }
            world.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 18 : 10, 0.38, 0.38,
                    0.38, 0.16);
            world.sendParticles(ParticleTypes.END_ROD, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 12 : 5, 0.30, 0.30,
                    0.30, 0.07);
            if (plungeCrit || broken > 0 || attack.resting()) {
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
                part = new DragonPart(ModEntities.PART, s);
                part.attach(this, i);
                Vec3 c = serverFlight != null ? serverFlight.partCenter(position(), i)
                        : position().add(0, Flight.RENDER_Y_OFFSET * bodyScale(), 0);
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

    int cutChannels() { return entityData.get(CUT_CHANNELS); }
    int cloudState() { return entityData.get(CLOUDS); }

    boolean canCall() { return (entityData.get(INITIATIVE) & CAN_CALL) != 0; }
    boolean hasCall() { return (entityData.get(INITIATIVE) & CALLED) != 0; }
    boolean canVault() { return (entityData.get(INITIATIVE) & CAN_VAULT) != 0; }
    boolean inRite() { return (entityData.get(INITIATIVE) & IN_RITE) != 0; }
    boolean carryingRider() { return (entityData.get(INITIATIVE) & RIDING) != 0; }

    private void closeEye() {
        if (stormEye != null) {
            stormEye.discard();
            stormEye = null;
        }
    }

    private void tickClouds(ServerLevel s) {
        clouds.tick(tickCount);
        if (visualPhase() < 2 || lastStand() || nearbyPlayers.isEmpty() || (clouds.state() & 63) == 63)
            return;
        boolean eclipse = attack.move() == Move.ECLIPSE;
        Vec3 center = Vec3.atCenterOf(stormCenter());
        if (eclipse)
            center = center.lerp(castOrigin(), Presentation.cyclone(clock()));
        // Limit the query to the altitude of the banks, even in a dense court.
        // Only ordinary and spectral arrows are consumed. Never take a trident.
        AABB band = new AABB(center.x - 80, center.y + 25, center.z - 80,
                center.x + 80, center.y + 61, center.z + 80);
        cloudArrows.clear();
        s.getEntities(ARROWS, band, a -> !a.isRemoved() && a.getDeltaMovement().y > .02
                && (a.getType() == EntityTypes.ARROW || a.getType() == EntityTypes.SPECTRAL_ARROW), cloudArrows, 32);
        if (cloudArrows.isEmpty())
            return;
        var sky = StormBanks.Sky.at(s.getGameTime(), eclipse, clock());
        for (AbstractArrow arrow : cloudArrows) {
            if (!(arrow.getOwner() instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator()
                    || !nearbyPlayers.contains(p) || p.distanceToSqr(this) >= 58 * 58)
                continue;
            Vec3 from = arrow.oldPosition(), to = arrow.position();
            if (to.y <= from.y || to.distanceToSqr(from) > 16 * 16)
                continue;
            int tile = sky.hitTile(from.subtract(center), to.subtract(center), clouds.state(), eclipse ? cutChannels() : 0);
            if (tile < 0)
                continue;
            boolean cut = eclipse && stormEye != null && Battle.eyeOpen(clock()) && tickCount >= nextEyeHit;
            if (!clouds.breakArm(tile, tickCount, s.getGameTime(), cut))
                continue;
            arrow.discard();
            LightningBeam.send(s, to, getEyePosition());
            soundAt(s, p.position(), ICE_CRACK, 1.1f, .66f);
            if (cut) {
                double a = StormBanks.STEP * sky.spoke(tile / StormBanks.STEPS);
                pierceEye(s, stormEye, p, launch.add(Math.sin(a) * 10, 0, Math.cos(a) * 10));
            } else {
                p.sendOverlayMessage(Component.literal("§b破云反雷  §f·  召雷将少 " + StormBanks.stored(clouds.state()) + " 道"));
            }
            onWispBacklash(s, p, 9F, 14);
            if (!isAlive() || attack.move() != Move.ECLIPSE && eclipse)
                break;
        }
        cloudArrows.clear();
    }

    private boolean suppressThunder(int age) {
        if (!clouds.suppress(age, severedHorns()))
            return false;
        if (!marks.isEmpty()) {
            marks.clear();
            syncSigils();
        }
        return true;
    }

    private void updateEye(ServerLevel s) {
        if (attack.move() != Move.ECLIPSE || !Battle.eyeOpen(clock())) {
            closeEye();
            return;
        }
        if (stormEye != null)
            return;
        var eye = ModEntities.STORM_EYE.create(s, EntitySpawnReason.TRIGGERED);
        if (eye == null)
            return;
        eye.dragon = this;
        eye.snapTo(launch.x, ground + Battle.EYE_HEIGHT - .5 * eye.getBbHeight(), launch.z, 0, 0);
        if (!s.isLoaded(eye.blockPosition()) || !s.addFreshEntity(eye))
            return;
        stormEye = eye;
        nextEyeHit = tickCount;
        for (ServerPlayer p : nearbyPlayers)
            p.sendOverlayMessage(Component.literal("§6天眼开  §f·  射中金瞳，或右键亮碑截雷"));
    }

    boolean pierceEye(ServerLevel s, StormEye eye, ServerPlayer p, Vec3 source) {
        if (eye == null || eye != stormEye || eye.isRemoved() || !isAlive() || p.isSpectator() || !p.isAlive()
                || p.level() != s || attack.move() != Move.ECLIPSE || !Battle.eyeOpen(clock()) || tickCount < nextEyeHit)
            return false;
        nextEyeHit = tickCount + 8;
        int before = cutChannels();
        int cut = Battle.cutChannel(before, source.x - launch.x, source.z - launch.z);
        entityData.set(CUT_CHANNELS, cut);
        Vec3 pupil = eye.getBoundingBox().getCenter();
        int ray = Integer.numberOfTrailingZeros(cut ^ before);
        double a = Battle.ray(ray, false);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 end = new Vec3(launch.x + side * Math.sin(a) * 12, ground + .2, launch.z + side * Math.cos(a) * 12);
            LightningBeam.send(s, pupil, end);
            s.sendParticles(ParticleTypes.END_ROD, end.x, end.y, end.z, 12, .6, .4, .6, .08);
        }
        soundAt(s, p.position(), ICE_CRACK, 1.1f, .8f + Integer.bitCount(cut) * .23f);
        if (cut == Battle.ALL_CHANNELS) {
            LightningBeam.send(s, pupil, getEyePosition());
            shatter(s);
            p.sendOverlayMessage(Component.literal("§6云眼已破  §f·  天劫中断，追击龙首"));
        } else {
            p.sendOverlayMessage(Component.literal("§b断雷 " + Integer.bitCount(cut)
                    + "/3  §f·  雷环过后，青线内免震波与回雷"));
        }
        return true;
    }

    private void discardParts() {
        closeEye();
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
            serverFlight = new Flight(bodyScale());
        serverFlight.stepServer(this);
        org.joml.Vector3f push = serverFlight.headTerrainPush();
        if (push.lengthSquared() > 1e-4f) {
            velocity = velocity.add(push.x * 0.25, Math.max(0.0, push.y * 0.30), push.z * 0.25);
        }
        ensureParts(s);
        updateEye(s);
        for (int i = 0; i < Flight.PART_COUNT; i++) {
            if (parts[i] != null && !parts[i].isRemoved()) {
                parts[i].syncToCenter(serverFlight.partCenter(position(), i));
            }
        }
        boolean fighting = quarry != null && rite == 0 && !isNoAi();
        if (broken > 0 && !crashPending && tickCount % 4 == 0) {
            for (int side = -1; side <= 1; side += 2) {
                dot(s, pupilPosition(side), ParticleTypes.END_ROD);
            }
        }
        if (fighting) {
            if (impactPending) {
                // Never excavate remote ground if a protected roof stopped the dive.
                if (Math.abs(getY() - ground) < 3.8 && position().subtract(launch).horizontalDistance() < 3.5)
                    impact = new Vec3(launch.x, ground, launch.z);
                impactPending = false;
            }
            if (crashPending && goal != null && (getY() <= goal.y + .45 || verticalCollision && velocity.y < 0)) {
                // The broad body can touch a parapet before the center reaches the predicted floor.
                impact = new Vec3(getX(), Math.max(goal.y - .35, getY() - .65), getZ());
                crashPending = false;
                emitCue(Presentation.CRASH, impact);
                soundAt(s, impact, DragonVoice.SLAM, .72F, .86F);
                s.sendParticles(ICE_PILLAR, impact.x, impact.y + .2, impact.z, 24, 1.6, .2, 1.6, .16);
                s.sendParticles(BLUE_ICE_SHARD, impact.x, impact.y + .4, impact.z, 28, 1.8, .5, 1.8, .18);
                s.sendParticles(ParticleTypes.SMALL_GUST, impact.x, impact.y + .8, impact.z, 3, 1.0, .2, 1.0, .04);
            }
        }
        int eclipseTick = fighting && attack.move() == Move.ECLIPSE
                && attack.stage() == AttackCycle.Stage.ACTIVE ? clock() - Battle.SLAM : -1;
        if (!entering())
            terrain.tick(s, this, parts, heavyFrame, fighting ? impact : null, eclipseTick);
        if (fighting && phase >= 2 && (tickCount & 3) == 0 && velocity.horizontalDistanceSqr() > .12)
            terrain.frostWake(s, this);
        resolveBodyPhysics(s);
    }

    boolean clearMovingSpine(Vec3 origin, org.joml.Vector3f[] next, org.joml.Vector3f[] previous,
            org.joml.Vector3f travel) {
        return !entering() && level() instanceof ServerLevel s && terrain.clearSpine(s, this, origin, next, previous, travel);
    }

    private void resolveBodyPhysics(ServerLevel s) {
        if (serverFlight == null || !serverFlight.hasPose())
            return;
        if ((tickCount & 31) == 0)
            lastContact.values().removeIf(t -> tickCount - t >= 8);
        // Contacts use the current spine bounds and must include new arrivals between AI scans.
        s.getEntities(LIVING, serverFlight.worldBounds(), this::isHostileLiving, contacts);
        for (LivingEntity e : contacts) {
            // One contact, one impulse. Do not carry a player through sixteen consecutive boxes.
            if (tickCount - lastContact.getOrDefault(e.getUUID(), -8) < 8 || exchanges.spineRide(e.getUUID()) != null)
                continue;
            AABB eb = e.getBoundingBox();
            double x0 = eb.minX - .12, y0 = eb.minY - .12, z0 = eb.minZ - .12;
            double x1 = eb.maxX + .12, y1 = eb.maxY + .12, z1 = eb.maxZ + .12;
            DragonPart best = null;
            double bestD2 = Double.POSITIVE_INFINITY;
            Vec3 ec = eb.getCenter();
            for (DragonPart part : parts) {
                if (part == null || part.isRemoved())
                    continue;
                if (!part.getBoundingBox().intersects(x0, y0, z0, x1, y1, z1))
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
            double strength = attack.resting() ? .08 : best.isWeakpoint() ? .30 : .21;
            Vec3 impulse = new Vec3(nx * strength + pVel.x * .14, 0, nz * strength + pVel.z * .14);
            double cap = attack.resting() ? .1 : .42;
            if (impulse.lengthSqr() > cap * cap)
                impulse = impulse.normalize().scale(cap);
            double py = ec.y >= pc.y - .3 && e.onGround() && !attack.resting() ? .1 : 0;
            e.push(impulse.x, py, impulse.z);
            if (e instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
        contacts.clear();
    }

    @Override
    public void die(DamageSource source) {
        discardParts();
        if (level() instanceof ServerLevel s && isAliveOrDying()) {
            if (!Float.isFinite(support()))
                entityData.set(SUPPORT, (float) terrainTop(s, getX(), getZ(), getY()));
            velocity = velocity.horizontal().scale(.82).add(0, Math.min(.15, velocity.y), 0);
            entityData.set(CAST, 0);
            entityData.set(WATCH, -1);
            entityData.set(POSTURE, 2);
            entityData.set(FOOTING, BlockPos.ZERO);
            entityData.set(FLASH, 0);
            entityData.set(CONTACT, 0);
            entityData.set(ENGAGED, false);
            emitCue(Presentation.FALLING, getEyePosition());
            s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 22, 2.4, 1.5, 2.4, .13);
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getEyeY(), getZ(), 40, 2.6, 2.2, 2.6, .16);
            bar.setProgress(0);
            for (var py : ModBlocks.nearbyPylons(s, position(), 56.0))
                py.fadeOut(s, 14);
            boolean noHit = !anyPlayerDamaged && battleTicks > 60;
            if (altarPos != null && s.isLoaded(altarPos)
                    && s.getBlockEntity(altarPos) instanceof ModBlocks.AltarEntity altar) {
                altar.recordVictory(battleTicks, parryCount, noHit);
            }
            for (ServerPlayer sp : bar.getPlayers()) {
                if (exchanges.spineRide(sp.getUUID()) != null) {
                    sp.resetFallDistance();
                    sp.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 220, 0, false, false));
                }
                Advancements.grant(sp, "slay_dragon");
                if (isAscended())
                    Advancements.grant(sp, "slay_ascended");
                if (noHit)
                    Advancements.grant(sp, "no_hit");
            }
            bar.removeAllPlayers();
            exchanges.clear();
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
        if (attack.tryDisrupt(true, damage)) {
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
        if (!isAlive() || home == null || !valid(player) || slot < 0 || slot >= parts.length || parts[slot] == null
                || parts[slot].isRemoved() || parts[slot].getBoundingBox().distanceToSqr(player.getEyePosition())
                        > Math.pow(player.entityInteractionRange() + .5, 2))
            return false;
        if (broken == 0 && !attack.resting() && player.onGround())
            return false;
        if (!exchanges.startSpineRide(player.getUUID(), slot))
            return false;
        if (lastStand() && attack.resting() && broken == 0 && !climbUsed) {
            climbUsed = true;
            climbPivot = new Vec3(player.getX(), Math.max(support(), ground), player.getZ());
            climb = CombatMechanics.SPINE_RIDE_MAX_TICKS;
        }
        instructRider(player);
        playSound(SoundEvents.BREEZE_SLIDE, 1.0F, 1.35F);
        return true;
    }

    private void instructRider(ServerPlayer player) {
        player.sendOverlayMessage(Component.literal("§6按前进奔向龙首  §f·  左右选角，潜行脱离"));
    }

    private void vaultFromPylon(ServerLevel s, ServerPlayer p, ModBlocks.PylonEntity pin) {
        if (!valid(p) || p.isPassenger() || p.isShiftKeyDown() || exchanges.spineRide(p.getUUID()) != null
                || exchanges.reversal(p.getUUID()) != null)
            return;
        if (tickCount < vaultReady) {
            p.sendOverlayMessage(Component.literal("§b雷路回稳中  §f·  " + ((vaultReady - tickCount + 19) / 20) + " 秒后可再登龙"));
            return;
        }
        if (broken > 0 || getY() < p.getY() + 6) {
            p.sendOverlayMessage(Component.literal("§6低飞时可近身登龙  §f·  升空后右键亮碑借雷"));
            return;
        }
        int slot = -1;
        double best = 52 * 52;
        Vec3 above = p.position().add(0, 4, 0);
        for (int i = 3; i <= 6; i++) {
            if (parts[i] == null || parts[i].isRemoved())
                continue;
            Vec3 target = saddle(parts[i]);
            double distance = target.distanceToSqr(above);
            if (distance < best && target.y > above.y && s.clip(new ClipContext(above, target,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) {
                slot = i;
                best = distance;
            }
        }
        if (slot < 0 || !s.noBlockCollision(p, p.getBoundingBox().deflate(.01).expandTowards(0, 4, 0))) {
            p.sendOverlayMessage(Component.literal("§7龙背太远或上方受阻，蓄雷已保留"));
            return;
        }
        if (!exchanges.startSpineRide(p.getUUID(), slot))
            return;
        var ride = exchanges.spineRide(p.getUUID());
        ride.reelTicks = 1;
        Vec3 flank = flank(parts[slot], parts[slot - 1]);
        ride.reelSide = flank.dot(p.position().subtract(parts[slot].center())) < 0 ? -1 : 1;
        vaultReady = tickCount + 280;
        pin.discharge(s);
        climbPivot = p.position();
        climb = CombatMechanics.SPINE_RIDE_MAX_TICKS;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 140, 0, false, false));
        LightningBeam.send(s, pin.tetherTip(), saddle(parts[slot]));
        soundAt(s, p.position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.25f, .82f);
        p.sendOverlayMessage(Component.literal("§b借雷登龙  §f·  按前进攀背，潜行可脱离"));
    }

    private void dismount(ServerPlayer p, boolean executed) {
        exchanges.endSpineRide(p.getUUID());
        p.setDeltaMovement(p.getLookAngle().horizontal().scale(executed ? -.55 : -.35).add(0, executed ? .72 : .38, 0));
        p.resetFallDistance();
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 220, 0, false, false));
        p.syncVelocity = true;
    }

    private static Vec3 saddle(DragonPart part) {
        // The mane and dorsal spines extend above the damage volumes. Leave
        // room for the next simulation step as the neck rises under the rider.
        double crest = part.isWeakpoint() ? .68 : 1.48;
        double rise = Math.clamp(part.moveDelta().y, 0, .75);
        return part.center().add(0, part.getBbHeight() * .5 + crest + rise, 0);
    }

    private static Vec3 flank(DragonPart here, DragonPart next) {
        if (next == null)
            return Vec3.ZERO;
        Vec3 along = next.center().subtract(here.center());
        return new Vec3(along.z, 0, -along.x).normalize();
    }

    private boolean followSpine(ServerLevel s, ServerPlayer p, CombatMechanics.SpineRideState ride) {
        if (++ride.ticks > CombatMechanics.SPINE_RIDE_MAX_TICKS || p.isShiftKeyDown()) {
            dismount(p, false);
            return false;
        }
        var keys = p.getLastClientInput();
        int priorSide = ride.side;
        double t = ride.reelTicks > 0 ? 0 : ride.advance(lastStand(), keys.forward(), keys.left(), keys.right());
        DragonPart here = parts[ride.partSlot], next = parts[Math.max(1, ride.partSlot - 1)];
        if (here == null || here.isRemoved() || next == null || next.isRemoved()) {
            dismount(p, false);
            return false;
        }
        Vec3 target = saddle(here).lerp(saddle(next), t);
        if (ride.side != 0 && serverFlight != null && serverFlight.hasPose())
            target = target.add(pupilPosition(1).subtract(pupilPosition(-1)).horizontal().normalize().scale(ride.side * .85));
        boolean reel = ride.reelTicks > 0;
        if (reel) {
            // Pass outside the ribs on the nearer flank. Curl inward only
            // once both the camera and feet have cleared the moving back.
            double arc = 4.6 * smoothstep((target.y - p.getY() + .6) / 4.5);
            target = target.add(flank(here, next).scale(ride.reelSide * arc));
        }
        Vec3 gap = target.subtract(p.position());
        if (reel && gap.lengthSqr() < 2.25 * 2.25) {
            reel = false;
            ride.reelTicks = ride.ticks = 0;
            instructRider(p);
            soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_CHIME, .95f, 1.1f);
        }
        Vec3 velocity = gap.lengthSqr() > 4 ? gap.normalize().scale(reel ? 1.86 : 1.55) : gap.scale(.775);
        if (reel && ride.reelTicks++ <= 3)
            velocity = new Vec3(0, 1.46, 0);
        if (ride.reelTicks > 48 || gap.lengthSqr() > (reel ? 60 * 60 : 12 * 12)
                || !s.noBlockCollision(p, p.getBoundingBox().deflate(.01).expandTowards(velocity))) {
            dismount(p, false);
            return false;
        }
        // Use normal player motion, retaining collision and camera control across every joint.
        p.setDeltaMovement(velocity);
        p.resetFallDistance();
        p.syncVelocity = true;
        if (reel) {
            if (ride.reelTicks % 5 == 0)
                LightningBeam.send(s, p.getEyePosition(), target);
            return false;
        }
        boolean ready = ride.ready();
        boolean execute = ride.execute(gap.lengthSqr() < 2.25 * 2.25, p.getCurrentSwing());
        if (!ready && ride.ready() || priorSide != ride.side || ride.ticks % 26 == 0) {
            String choice = severedHorns() == CombatMechanics.BOTH_HORNS ? "逆鳞"
                    : ride.side == 0 && severedHorns() == 0 ? "左断雷 · 右削风"
                    : CombatMechanics.exposedHorn(severedHorns(), ride.side > 0) == CombatMechanics.TEMPEST
                            ? "左角 · 断召雷" : "右角 · 削风压";
            p.sendOverlayMessage(Component.literal(ride.ready() ? "§6" + choice + "  §f·  现在挥击"
                    : "§6按前进攀背  §f·  " + choice + "  §7潜行脱离"));
            if (!ready && ride.ready())
                soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_CHIME, .85F, 1.35F);
        }
        return execute;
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
        Move cast = attack.move();
        String move = cast == null ? (attack.resting() ? "破绽" : "游弋") : cast.title;
        return "霁雪 · " + (lastStand() ? "长风止息" : TITLES[phase]) + "  " + Math.round(getHealth()) + "/" + Math.round(getMaxHealth())
                + "  第" + turn + "式  " + move + "  " + (assisted ? "GPT 战术" : "本地战术");
    }

    // Pick the descent lane before publishing any cast coordinates. Check the
    // whole width through the gate eaves as well as the tile under the snout.
    private Vec3 courtLanding(ServerLevel s, Vec3 projected, Vec3 foe, double height, boolean claw) {
        if (altarPos == null || Math.abs(height - altarPos.getY()) > 1.5)
            return null;
        Vec3 center = Vec3.atBottomCenterOf(altarPos).with(Direction.Axis.Y, height);
        var size = getDimensions(getPose());
        return PursuitPath.courtLanding(projected, center, foe, bodyScale(), spot -> {
            if (claw && spot.subtract(foe).horizontalDistanceSqr() > 15 * 15)
                return false;
            if (deathTime > 0 && spot.subtract(foe).horizontalDistanceSqr() < 6.8 * 6.8)
                return false;
            BlockPos tile = BlockPos.containing(spot.x, altarPos.getY() - 1, spot.z);
            return s.isLoaded(tile) && !s.getBlockState(tile).getCollisionShape(s, tile).isEmpty()
                    && s.noBlockCollision(this, size.makeBoundingBox(spot).inflate(.24, 0, .24).expandTowards(0, 5, 0));
        });
    }

    private Vec3 fallGoal(ServerLevel s) {
        Vec3 landing = position().add(PursuitPath.drift(velocity).scale(Math.sqrt(bodyScale())));
        if (quarry != null && s.getEntity(quarry) instanceof LivingEntity foe && foe.isAlive()) {
            landing = PursuitPath.fallTarget(landing, foe.position(), heading(), bodyScale());
            if (altarPos != null) {
                Vec3 clear = courtLanding(s, landing, foe.position(), altarPos.getY() + .52, false);
                if (clear != null)
                    return clear;
            }
        }
        double floorY = Math.max(support(), terrainTop(s, landing.x, landing.z, getY()));
        return new Vec3(landing.x, floorY + .52, landing.z);
    }

    private void shatter(ServerLevel s) {
        if (!isAlive())
            return;
        cancelSequence();
        broken = Presentation.STAGGER_DURATION;
        meleeEyeHit = false;
        attack.recover(broken);
        attack.delay(lastStand() ? 24 : 16);
        crashPending = true;
        leavingTether = tetherReady <= tickCount + broken;
        stance = 0;
        entityData.set(CAST, 0);
        entityData.set(FLASH, 32);
        // Interrupt the attack immediately, but let the head carry momentum into the fall.
        goal = fallGoal(s);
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

    private void tickTimers() {
        if (stormCooldown > 0)
            stormCooldown--;
        if (flash() > 0)
            entityData.set(FLASH, flash() - 1);
        if (contact() > 0)
            entityData.set(CONTACT, contact() - 1);
        if (broken > 0)
            broken--;
        if (attack.echo() > 0) {
            entityData.set(CLOCK, clock() + 1);
            attack.advanceEcho();
            if (attack.echo() == 0)
                entityData.set(CAST, 0);
        }
    }

    private void hud(ServerLevel s) {
        if (tickCount % 10 == 1) {
            for (ServerPlayer p : s.players()) {
                if (distanceToSqr(p) < 64 * 64)
                    bar.addPlayer(p);
                else
                    bar.removePlayer(p);
            }
        }
        updateBarProgress();
        // Sync changes of availability only, never a per-tick cooldown.
        int options = called != null ? CALLED : tickCount >= callReady && !lastStand() ? CAN_CALL : 0;
        if (rite > 0)
            options |= IN_RITE;
        else if (tickCount >= vaultReady && broken == 0)
            options |= CAN_VAULT;
        if (exchanges.hasRiders())
            options |= RIDING;
        if (entityData.get(INITIATIVE) != options)
            entityData.set(INITIATIVE, options);
        if (cloudState() != clouds.state())
            entityData.set(CLOUDS, clouds.state());
        int pState = rite > 0 && (!entering() || rite <= 42) ? Flight.ROARING : broken > 0 ? 2
                : attack.resting() && climb == 0 ? 1 : 0;
        if (entityData.get(POSTURE) != pState)
            entityData.set(POSTURE, pState);
        int clampedStance = Math.clamp(Math.round(stance * 100F / Math.max(1, stanceThreshold())), 0, 100);
        if (entityData.get(STANCE_SYNC) != clampedStance)
            entityData.set(STANCE_SYNC, clampedStance);
        if (entityData.get(STAGGER_SYNC) != broken)
            entityData.set(STAGGER_SYNC, broken);
        Move cast = attack.move();
        int age = attack.clock();
        String cue = bracingForDuel() ? "  §6收鳞 · 迎爪"
                : Battle.exposed(cast, age) ? "  §6逆鳞显露"
                : cast == Move.ECLIPSE && age >= Battle.FAULT_WARNING && age < Battle.AFTERSHOCK ? "  §b裂地回雷" : "";
        boolean ascended = isAscended();
        if (barPhase != phase || barStance != clampedStance || barAscended != ascended || !cue.equals(barCue)) {
            barPhase = phase;
            barStance = clampedStance;
            barAscended = ascended;
            barCue = cue;
            String prefix = ascended ? ASCENDED_PREFIX : STANDARD_PREFIX;
            bar.setName(Component.literal(prefix + (lastStand() ? "长风止息" : TITLES[phase]) + "  §6◇ " + clampedStance + "%" + cue));
        }
    }

    private boolean valid(ServerPlayer p) {
        return validTarget(p);
    }

    // Server players report inputs indirectly. Sample actual displacement, including changes of mind.
    private void observe(Vec3 foe, Vec3 radial, boolean changed) {
        int dt = tickCount - sampleTick;
        if (changed || sample == null || dt > 12) {
            drift = Vec3.ZERO;
            orbitBias = retreatTicks = 0;
        } else if (dt < 4) {
            return;
        } else {
            Vec3 v = foe.subtract(sample).horizontal().scale(1.0 / dt);
            if (v.lengthSqr() > .36)
                v = Vec3.ZERO;
            drift = drift.lerp(v, .58);
            Vec3 dir = radial.normalize();
            double cross = dir.x * v.z - dir.z * v.x;
            orbitBias = Math.abs(cross) < .11 ? orbitBias / 2
                    : Math.clamp(orbitBias + (cross > 0 ? dt : -dt), -32, 32);
            retreatTicks = v.dot(dir) > .14 ? Math.min(32, retreatTicks + dt) : retreatTicks / 2;
        }
        sample = foe;
        sampleTick = tickCount;
    }

    private Vec3 lead(double ticks) {
        double horizon = Math.min(Math.abs(orbitBias) >= 12 ? ticks + 4 : ticks, 14);
        return drift.scale(Math.min(horizon, 3.8 / Math.max(.001, drift.length())));
    }

    private int rangeTo(LivingEntity focus) {
        double dx = focus.getX() - getX(), dz = focus.getZ() - getZ();
        return (int) Math.round(Math.sqrt(dx * dx + dz * dz));
    }

    private Battle.State snapshot(LivingEntity focus, List<LivingEntity> foes) {
        return new Battle.State(phase, Math.round(getHealth() * 100 / getMaxHealth()),
                Math.round(focus.getHealth() * 100 / Math.max(1F, focus.getMaxHealth())),
                rangeTo(focus), foes.size(),
                focus.isBlocking(),
                (int) Math.min(200, Math.round(drift.length() * 200)),
                Math.round(incoming), attack.last(), attack.lastHit());
    }

    /** Dynamic body motion during active multi-tick moves (not frozen in place). */
    private void activeMotion(ServerLevel s, int age, Vec3 foe, List<LivingEntity> foes) {
        Move cast = attack.move();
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
            double t = (double) age / Math.max(1, cast.duration());
            double sweepRad = Battle.breathAngle(age);
            lookYaw(castYaw - (float) Math.toDegrees(sweepRad), 14F, 3.0F);
            Vec3 glide = launch.add(right.scale(orbitHand * (6.0 * t - 2))).add(0, 2.2 * t, 0);
            steer(safePoint(s, glide, 8), .76, .135, 2.0);
        }
        case RING -> {
            double u = (double) age / Math.max(1, cast.duration());
            Vec3 ringPos = PursuitPath.ahead(position(), launch, orbitHand, 10.5,
                    3.5 * u - 2.5 * Math.sin(Math.PI * u), false);
            cruise(safePoint(s, ringPos, 9), 1.16, .21, 2.4, 10.5F, 1.9F);
        }
        case WAVE -> {
            Vec3 floor = new Vec3(launch.x, ground + .32, launch.z);
            if (age < 2 || age >= Battle.SECOND_CLAW && age <= Battle.SECOND_CLAW + 2) {
                plunge(floor, 0);
            } else if (age < Battle.SECOND_CLAW) {
                if (age == Battle.SECOND_CLAW - 7) {
                    emitCue(Presentation.DIVE_LOCK, position());
                    playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.15F, 0.62F);
                }
                // Follow the beat directly. Cruise braking consumed most of
                // the short ascent and left the jaw on the ground for both hits.
                double lift = PursuitPath.clawVault(age + 1);
                Vec3 arc = floor.add(right.scale(orbitHand * .29 * lift)).subtract(axis.scale(.21 * lift));
                Vec3 course = arc.subtract(position()).horizontal().scale(.38);
                if (course.lengthSqr() > 1)
                    course = course.normalize();
                drive(course.add(0, lift + floor.y - getY(), 0), .62, .72, .03);
                double vy = Math.clamp(floor.y + lift - getY(), -1.9, 1.9);
                velocity = velocity.with(Direction.Axis.Y, vy);
                lookYaw(castYaw + orbitHand * (float) (3.2 * lift), 9.5f, 1.65f);
            } else {
                Vec3 exit = floor.add(right.scale(orbitHand * 7.5)).subtract(axis.scale(2.8)).add(0, 12.5, 0);
                steer(safePoint(s, exit, 4.0), 1.3, .26, 2.2);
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
            if (flybyTicks > 0)
                flyby(s, foe, foes);
            else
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
            Vec3 perch = new Vec3(launch.x + 15.5 * Math.cos(orbit), ground + stormHeight() + 2.5 * Math.sin(age * 0.14),
                    launch.z + 15.5 * Math.sin(orbit));
            cruise(safePoint(s, perch, 6.0), 1.05, 0.155, 2.8, 8.5F, 1.6F);
        }
        case THUNDER -> {
            orbit += 0.046 * orbitHand;
            double beatLift = 1.6 * Math.cos(age * Math.PI * 2 / 15);
            Vec3 perch = new Vec3(foe.x + 15.0 * Math.cos(orbit), ground + stormHeight() + 2 + beatLift,
                    foe.z + 15.0 * Math.sin(orbit));
            cruise(safePoint(s, perch, 6.5), 1.12, 0.17, 3.0, 9.0F, 1.7F);
        }
        case PETAL -> {
            orbit += 0.052 * orbitHand;
            Vec3 perch = new Vec3(launch.x + 14.2 * Math.cos(orbit), ground + stormHeight() - 4 + 2.2 * Math.sin(age * 0.16),
                    launch.z + 14.2 * Math.sin(orbit));
            cruise(safePoint(s, perch, 5.0), 1.02, 0.15, 2.6, 9.0F, 1.7F);
        }
        case ECLIPSE -> {
            Vec3 center = new Vec3(launch.x, ground + 1.02, launch.z);
            // Put a claw on the mark, not the entire skull over the player's camera.
            Vec3 shoulder = right.scale(orbitHand * 2.05);
            if (age < 29) {
                // Bank at cloud height and pitch over ahead of the slam.
                Vec3 spiral = PursuitPath.ahead(position(), center, orbitHand, 12.0 - 8.0 * smoothstep(age / 30.),
                        Math.min(32, stormHeight()) - 3 + 7 * smoothstep(age / 23.), false);
                steer(safePoint(s, spiral, 5.0), 1.36, 0.21, 2.8);
                if (velocity.horizontalDistanceSqr() > .005)
                    look(velocity, 11, 2.1F);
            } else if (age <= 33) {
                // Begin the pitch-over before the dive cue so inertia carries the head to the ground on impact.
                Vec3 descent = center.add(shoulder).subtract(position()).normalize().scale((age - 28) * .51);
                drive(descent, .64, .64, .05);
            } else if (age <= 49) {
                if (age == 36) {
                    emitCue(Presentation.DIVE_LOCK, position());
                    playSound(DragonVoice.FANG, 1.05F, .72F);
                    soundAt(s, position(), SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .48F);
                    soundAt(s, position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.15F, .50F);
                }
                plunge(center.add(shoulder), Battle.SLAM - age);
            } else {
                // Bank away across the rim before the six return strokes light up.
                Vec3 flank = center.add(shoulder.scale(4.3)).add(axis.scale(3)).add(0, 4.4, 0);
                steer(safePoint(s, flank, 1.4), 1.05, .21, 2.2);
                if (age > Battle.SLAM + 14)
                    look(foe.subtract(position()), 10F, 1.6F);
                else if (velocity.horizontalDistanceSqr() > 0.01)
                    look(velocity, 10F, 1.8F);
            }
        }
        }
    }

    private double stormHeight() {
        return PursuitPath.orbitHeight(phase, isAscended(), 1);
    }

    private void circleTarget(ServerLevel s, Vec3 foe, boolean low) {
        double swell = Math.sin(orbit * 1.15 + .5);
        orbit += low ? .022 : .028 + .0030 * phase;
        double radius = (low ? 11.5 + 1.2 * swell : (phase == 3 ? 17.5 : 19.5) + 2.8 * Math.sin(orbit * 0.95))
                + (bodyScale() - 1) * 5;
        double height = low ? 2.4 + .6 * swell + (bodyScale() - 1) * 1.8 : PursuitPath.orbitHeight(phase, isAscended(), swell);
        Vec3 wanted = PursuitPath.ahead(position(), foe, orbitHand, radius, height, low);
        if (wanted.distanceToSqr(home) > 54 * 54)
            wanted = wanted.lerp(home, .22);
        double diveBoost = smoothstep((getY() - wanted.y) / 5.0);
        double climbDrag = smoothstep((wanted.y - getY()) / 6.0);
        double speed = low
                ? .32 + .08 * smoothstep((distanceToSqr(foe) - 25) / 80)
                : .86 + .06 * phase + (isAscended() ? .08 : 0.0) + .16 * diveBoost - .05 * climbDrag;
        double maxAcc = low ? .038 : .135 + .018 * diveBoost;
        cruise(safePoint(s, wanted, low ? 1.6 : 5.5), speed, maxAcc, low ? 2.0 : 4.0, low ? 6.0f : 8.2f,
                low ? .95f : 1.35f);
    }

    private void cancelSequence() {
        closeEye();
        answering = null;
        chain.reset();
        trap = sample = null;
        attack.cancel();
        broken = flybyTicks = rite = 0;
        phaseOpener = false;
        goal = flybyGoal = impact = null;
        heavyFrame = impactPending = crashPending = breaching = leavingTether = false;
        assisted = false;
        entityData.set(CAST, 0);
        entityData.set(POSTURE, 0);
        entityData.set(FOOTING, BlockPos.ZERO);
    }

    void enterCourt(ServerLevel level) {
        beginRite(level, 1);
        entityData.set(STORM_CENTER, altarPos);
        entityData.set(ENGAGED, true);
        rite = riteLength = PursuitPath.ENTRY_TICKS;
        entityData.set(POSTURE, 0);
        entityData.set(CLOCK, rite);
    }

    private boolean entering() {
        return rite > 0 && riteLength == PursuitPath.ENTRY_TICKS;
    }

    BlockPos footing() {
        return entityData.get(FOOTING);
    }

    private void circuit(ServerLevel level, Vec3 center, int age) {
        Vec3 path = center.add(PursuitPath.entrance(age));
        Vec3 aim = center.add(PursuitPath.entrance(age + 2));
        Vec3 desired = aim.subtract(path).scale(.5).add(path.subtract(position()).scale(.22));
        if (desired.lengthSqr() > 4.84)
            desired = desired.normalize().scale(2.2);
        drive(desired, .23, .52, .008);
        look(velocity, 11f, 2.1f);
        if (age == 26 || age == 95 || age == 165)
            soundAt(level, position(), SoundEvents.ENDER_DRAGON_FLAP, 2.5f, .55f);
        if (age == 177) {
            BlockPos roof = altarPos.offset(24, 31, 24);
            if (level.isLoaded(roof) && level.getBlockState(roof).is(ModBlocks.SEAL_MASONRY))
                entityData.set(FOOTING, roof);
        }
        BlockPos roof = footing();
        if (!roof.equals(BlockPos.ZERO)) {
            if (age >= 207 || !level.isLoaded(roof) || !level.getBlockState(roof).is(ModBlocks.SEAL_MASONRY)) {
                entityData.set(FOOTING, BlockPos.ZERO);
            } else if (age >= 191 && age <= 198) {
                Vec3 top = Vec3.atBottomCenterOf(roof.above());
                if (age == 191)
                    soundAt(level, top, SoundEvents.ANVIL_LAND, 2.8f, .6f);
                if (age % 3 == 2)
                    LightningBeam.send(level, top, getEyePosition());
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, top.x, top.y, top.z, 8, 1, .55, 1, .2);
            }
        }
    }

    // The roar resists stagger, never damage. A break earned during it is paid immediately afterwards.
    private void beginRite(ServerLevel s, int next) {
        cancelSequence();
        boolean opening = !introduced && next == 1;
        phase = next;
        introduced = true;
        rite = riteLength = opening ? 64 : next == 2 ? PursuitPath.BREAK_FREE_TICKS : PursuitPath.ASCENT_TICKS;
        entityData.set(RITE_PHASE, next);
        if (next >= 2 && (clouds.state() & 63) == 0)
            for (ServerPlayer p : nearbyPlayers)
                p.sendOverlayMessage(Component.literal("§b破云  §f·  朝旋转的深色云块射箭，让雷反劈白龙"));
        phaseOpener = !opening;
        bar.setColor(COLORS[phase]);
        bar.setDarkenScreen(phase >= 2 || isAscended());
        entityData.set(WATCH, -1);
        entityData.set(POSTURE, Flight.ROARING);
        playSound(DragonVoice.INHALE, .90F, .88F);
        soundAt(s, getEyePosition(), SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .52F);
        emitCue(opening ? Presentation.OPENING : phase == 2 ? Presentation.PHASE2 : Presentation.PHASE3,
                getEyePosition());
    }

    private void breakFree(ServerLevel s, Vec3 foe, int age) {
        if (age == 0) {
            riteCenter = altarPos != null && altarPos.closerToCenterThan(foe, 32)
                    ? Vec3.atCenterOf(altarPos) : foe;
            riteBearing = Math.atan2(getZ() - riteCenter.z, getX() - riteCenter.x);
            riteHand = orbitHand;
            resyncOrbit = true;
        }
        Vec3 waypoint = riteCenter.add(PursuitPath.riteOffset(phase, rite, riteBearing, riteHand));
        steer(safePoint(s, waypoint, phase == 2 ? 3.0 : 6.0), rite <= 24 ? 1.45 : 1.28, .23, 4.5);
        if (rite > 18 && rite <= 46)
            look(foe.subtract(position()), 9.5f, 1.65f);
        else
            look(velocity, 10f, 1.75f);
        if (phase == 2 && (rite == 38 || rite == 32 || rite == 26)) {
            soundAt(s, position(), SoundEvents.ANVIL_LAND, .72f, .57f + .025f * (38 - rite));
            if (altarPos != null) {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos p = altarPos.relative(d, 11).above();
                    if (s.isLoaded(p) && s.getBlockEntity(p) instanceof ModBlocks.PylonEntity)
                        LightningBeam.send(s, Vec3.atCenterOf(p), getEyePosition());
                }
            }
        } else if (phase == 3 && rite == 43) {
            playSound(DragonVoice.TEMPEST, .95f, .78f);
        }
    }

    private void riteMotion(ServerLevel s, List<LivingEntity> foes, Vec3 foe) {
        int age = riteLength - rite;
        entityData.set(CLOCK, rite);
        if (entering())
            circuit(s, foe, age);
        else if (phase >= 2)
            breakFree(s, foe, age);
        else if (rite > 24) {
            Vec3 above = PursuitPath.ahead(position(), foe, orbitHand, 16.5, 18.5, false);
            cruise(safePoint(s, above, 6.0), 1.25, .14, 3.0, 9.5F, 1.8F);
        }
        if (rite <= 24) {
            if (rite == 24) {
                if (phase == 3 && isAscended() && altarPos != null)
                    RuinCourt.breakChains(s, altarPos, getUUID());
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
                    stormBolt(s, bolt);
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
                stormBolt(s, bolt);
                chargeNearbyPylons(s, bolt, 6.0);
                if (rite == 16)
                    soundAt(s, bolt, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.38F, .74F);
            }
            double radius = (25 - rite) * .98;
            if (rite % 3 == 0)
                FrostPattern.emit(s, Shape.ROAR, new Vec3(getX(), foe.y + .65, getZ()), radius);
            // Sweeping high-altitude predatory glide under the roar crest (velocity-aligned, zero spine fold).
            if (phase == 1 && !entering()) {
                Vec3 descent = PursuitPath.ahead(position(), foe, orbitHand, 19, 22, false);
                cruise(safePoint(s, descent, 5.0), .76, .10, 2.8, 8.5F, 1.5F);
            }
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

    // Store a world position, not an entity: sidestepping after a call must
    // never drag the promised lane back onto the caller.
    void ringPylon(ServerLevel s, BlockPos pin) {
        Vec3 mark = Vec3.atBottomCenterOf(pin.below());
        called = new Call(mark, pin.immutable());
        callWait = 0;
        soundAt(s, mark, SoundEvents.ANVIL_LAND, .96f, .68f);
        LightningBeam.send(s, mark.add(0, 2.2, 0), getEyePosition());
    }

    boolean usePylon(ServerLevel s, ServerPlayer p, ModBlocks.PylonEntity pin) {
        if (!isAlive() || !p.isAlive() || p.isSpectator() || p.level() != s || !pin.getBlockPos().closerToCenterThan(p.position(), 7)
                || position().distanceToSqr(pin.tetherTip()) > 68 * 68)
            return false;
        if (attack.move() == Move.ECLIPSE) {
            if (pin.isCharged() && stormEye != null && pierceEye(s, stormEye, p, pin.tetherTip())) {
                LightningBeam.send(s, pin.tetherTip(), new Vec3(launch.x, ground + Battle.EYE_HEIGHT, launch.z));
                pin.discharge(s);
            } else {
                p.sendOverlayMessage(Component.literal(!pin.isCharged() ? "§7碑中无雷  §f·  可射击金瞳"
                        : "§7金瞳未开或正在回震，蓄雷已保留"));
            }
            return true;
        }
        if (pin.isCharged() && !entering() && rite == 0 && !p.isShiftKeyDown()) {
            vaultFromPylon(s, p, pin);
            return true;
        }
        if (tickCount < callReady || called != null || lastStand()) {
            p.sendOverlayMessage(Component.literal(called != null ? "§b白龙已听见叫阵" : lastStand()
                    ? "§6长风止息  §f·  迎爪弹反或登龙" : "§7再等 " + ((callReady - tickCount + 19) / 20) + " 秒即可叫阵"));
            return true;
        }
        ringPylon(s, pin.getBlockPos());
        p.sendOverlayMessage(Component.literal("§6鸣碑引龙  §f·  下次扑向此碑，离开白线后反击"));
        return true;
    }

    private void callFromGround(ServerLevel s, ServerPlayer p) {
        if (called != null || tickCount < callReady || lastStand() || broken > 0 || !p.isShiftKeyDown()
                || !p.onGround() || p.isUsingItem() || !p.isSwinging() || p.isPassenger()
                || exchanges.spineRide(p.getUUID()) != null || exchanges.reversal(p.getUUID()) != null)
            return;
        Vec3 gaze = p.getLookAngle(), delta = getEyePosition().subtract(p.getEyePosition());
        if (delta.y < 7 || delta.lengthSqr() > 52 * 52 || gaze.dot(delta.normalize()) < .935 || !hasLineOfSight(p))
            return;
        called = new Call(p.position(), null);
        callWait = 0;
        LightningBeam.send(s, p.getEyePosition(), getEyePosition());
        soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_RESONATE, 1.2f, .71f);
        p.sendOverlayMessage(Component.literal("§6叫阵  §f·  白龙将扑向此处，侧移绕到脸侧"));
    }

    private void markCall(ServerLevel s) {
        if (called == null)
            return;
        // The opening rite and a committed eclipse can each outlast the
        // ordinary search timeout. Count only ticks available for responding.
        boolean waiting = rite == 0 && attack.move() == null && !attack.resting();
        if (waiting && ++callWait > 200 || called.pin != null
                && (!s.isLoaded(called.pin) || !s.getBlockState(called.pin).is(ModBlocks.STORM_PYLON))) {
            called = null;
            return;
        }
        if ((tickCount & 3) == 0) {
            Vec3 at = called.point;
            s.sendParticles(ParticleTypes.END_ROD, at.x, at.y + 2, at.z, 5, .25, 1.1, .25, .06);
        }
    }

    private static void liftPlayer(ServerPlayer p, double lift) {
        Vec3 mv = p.getDeltaMovement();
        p.setDeltaMovement(mv.x, Math.max(mv.y, lift), mv.z);
        p.resetFallDistance();
        p.syncVelocity = true;
    }

    // The impact is still dangerous. Jump the leading edge, then hold jump
    // inside the hollow column to draw a single counter before the return stroke.
    private void conductColumn(ServerLevel s, List<ServerPlayer> party) {
        for (ServerPlayer p : party) {
            double height = p.getY() - ground;
            if (!CombatMechanics.UpdraftColumn.inside(p.getX() - launch.x, height, p.getZ() - launch.z)
                    || p.isPassenger() || exchanges.spineRide(p.getUUID()) != null || !p.isAlive())
                continue;
            double lift = CombatMechanics.UpdraftColumn.liftAt(height, p.getLastClientInput().jump(),
                    p.isShiftKeyDown(), false);
            if (lift <= 0)
                continue;
            liftPlayer(p, lift);
            if (height < CombatMechanics.BORROW_HEIGHT || p.onGround() || exchanges.reversal(p.getUUID()) != null
                    || !attack.borrowLightning(p.getUUID()))
                continue;
            catchLightning(s, p, Move.ECLIPSE, true);
        }
    }

    /** Ticks Mid-Air Lightning Reversal windows, Spine Ride executions, Updraft columns, and Storm Pylon tethers. */
    private void tickArenaMechanics(ServerLevel s, List<ServerPlayer> party) {
        // 1. Arena Updraft Columns (寒风上升气流柱)
        for (var col : exchanges.tickUpdrafts()) {
            if ((tickCount & 1) == 0) {
                double a = tickCount * 0.45;
                s.sendParticles(col.charged ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SNOWFLAKE,
                        col.x + Math.cos(a) * 1.4, col.y + 0.8 + (tickCount % 8),
                        col.z + Math.sin(a) * 1.4, 3, 0.35, 0.4, 0.35, 0.08);
                if (col.charged && (tickCount & 3) == 0)
                    s.sendParticles(ParticleTypes.END_ROD, col.x, col.y + CombatMechanics.BORROW_HEIGHT,
                            col.z, 3, .24, .26, .24, .036);
                if ((tickCount & 7) == 0)
                    s.sendParticles(ParticleTypes.SMALL_GUST, col.x, col.y + 1.5, col.z, 1, 0.6, 0.6, 0.6, 0.03);
            }
            for (ServerPlayer p : party) {
                if (!col.contains(p.getX(), p.getY(), p.getZ()) || exchanges.spineRide(p.getUUID()) != null
                        || p.isPassenger() || !p.isAlive())
                    continue;
                if (col.charged && p.onGround() && (tickCount & 15) == 0 && !lastStand())
                    p.sendOverlayMessage(Component.literal("§b雷风  §f·  按住跳跃借雷，升空后挥击"));
                double lift = col.lift(p.getY(), p.getLastClientInput().jump(), p.isShiftKeyDown(), lastStand());
                if (lift <= 0)
                    continue;
                liftPlayer(p, lift);
                if (col.charged && !lastStand() && p.getY() - col.y >= CombatMechanics.BORROW_HEIGHT
                        && catchLightning(s, p, Move.THUNDER, true))
                    col.charged = false;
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
            if (altarPos != null && tickCount % 20 == 0 && broken == 0 && tickCount >= tetherReady)
                hintSeal(s, p);
            callFromGround(s, p);
            // The sanctum can catch a missed landing once per 12s. No invisible wall or teleport.
            if (altarPos != null && !p.onGround() && !p.isShiftKeyDown() && p.fallDistance > .3
                    && p.getY() < altarPos.getY() - .55 && p.getY() > altarPos.getY() - 4
                    && tickCount - lastRescue.getOrDefault(p.getUUID(), -240) >= 240) {
                Vec3 inward = Vec3.atCenterOf(altarPos).subtract(p.position()).horizontal();
                if (inward.lengthSqr() >= 14 * 14 && inward.lengthSqr() <= 23 * 23
                        && ModBlocks.nearbyPylons(s, Vec3.atCenterOf(altarPos), 13).size() >= 2) {
                    lastRescue.put(p.getUUID(), tickCount);
                    p.setDeltaMovement(inward.normalize().scale(.92).add(0, .93, 0));
                    p.resetFallDistance();
                    p.syncVelocity = true;
                    soundAt(s, p.position(), SoundEvents.BREEZE_SLIDE, 1.2F, .65F);
                    s.sendParticles(ParticleTypes.GUST, p.getX(), p.getY(), p.getZ(), 3, .7, .25, .7, .06);
                }
            }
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
                    if (rev.borrowed && attack.move() != null && p.getUUID().equals(quarry))
                        attack.counter();
                    updateBarProgress();
                    ModEffects.triggerFrostShatter(s, this, p, 9.0F);
                    stance += CombatMechanics.REVERSAL_RELEASE_STANCE;
                    lastStancePressureTick = tickCount;
                    entityData.set(FLASH, 26);
                    emitCue(Presentation.REVERSAL_RELEASE, from);
                    Advancements.grant(p, "lightning_reversal");
                    p.sendOverlayMessage(Component.literal("§6⚡ 凌空雷返命中！"));
                    if (stance >= stanceThreshold() && rite == 0 && broken == 0)
                        shatter(s);
                } else if (p.onGround() || --rev.remainingTicks <= 0) {
                    exchanges.consumeReversal(p.getUUID());
                    if (!rev.borrowed && p.hurtServer(s, damageSources().lightningBolt(), CombatMechanics.REVERSAL_BACKFIRE_DAMAGE))
                        anyPlayerDamaged = true;
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY(), p.getZ(), 24, 0.4, 0.5, 0.4,
                            0.18);
                    p.sendOverlayMessage(Component.literal(rev.borrowed ? "§b风柱借雷已散" : "§c雷返未发，天雷反噬！"));
                }
            }

            if (!isAlive())
                return;
            var ride = exchanges.spineRide(p.getUUID());
            if (ride != null && followSpine(s, p, ride)) {
                dismount(p, true);
                if (lastStand() || severedHorns() == CombatMechanics.BOTH_HORNS)
                    p.sendOverlayMessage(Component.empty());
                Vec3 skull = parts[ride.partSlot].center();
                chipHorn(s, p, ride.side == 0 ? p.getEyePosition() : pupilPosition(ride.side), true);
                super.hurtServer(s, damageSources().playerAttack(p),
                        lastStand() ? Math.max(CombatMechanics.EXECUTION_DAMAGE, getMaxHealth() * .16F)
                                : CombatMechanics.EXECUTION_DAMAGE);
                updateBarProgress();
                stance += CombatMechanics.EXECUTION_STANCE;
                lastStancePressureTick = tickCount;
                if (isAlive()) {
                    entityData.set(FLASH, 30);
                    emitCue(Presentation.EXECUTION, skull);
                    soundAt(s, skull, DragonVoice.SHATTER, 1.1F, 1.12F);
                    soundAt(s, skull, SoundEvents.ANVIL_LAND, 1.0F, 0.92F);
                    soundAt(s, skull, SoundEvents.WARDEN_SONIC_BOOM, 0.72F, 0.85F);
                }
                s.sendParticles(ParticleTypes.CRIT, skull.x, skull.y, skull.z, 48, 0.9, 0.8, 0.9, 0.35);
                s.sendParticles(ParticleTypes.END_ROD, skull.x, skull.y, skull.z, 36, 0.8, 0.8, 0.8, 0.22);
                if (!bonusHornDropped) {
                    bonusHornDropped = true;
                    spawnAtLocation(s, new ItemStack(ModItems.THUNDER_HORN));
                }
                Advancements.grant(p, "horn_sever");
                if (!isAlive())
                    return;
                if (stance >= stanceThreshold() && rite == 0 && broken == 0)
                    shatter(s);
            }
        }

        // 3. Storm Pylon Locking Tethers (引雷镇龙碑 · 锁龙雷链)
        if (tickCount % 3 == 0 && broken == 0 && rite == 0 && tickCount >= tetherReady
                && CombatMechanics.tetherAvailable(attack.move(), attack.clock())) {
            var pylons = ModBlocks.chargedPylons(s, position(), 40.0);
            for (int i = 0; i + 1 < pylons.size(); i++) {
                var first = pylons.get(i);
                Vec3 a = first.tetherTip();
                for (int j = i + 1; j < pylons.size(); j++) {
                    var second = pylons.get(j);
                    boolean calledEndpoint = answering != null && answering.pin != null
                            && (answering.pin.equals(first.getBlockPos()) || answering.pin.equals(second.getBlockPos()));
                    if (!CombatMechanics.canSnare(first.linkedWith(second), calledEndpoint, attack.move(), attack.clock()))
                        continue;
                    Vec3 b = second.tetherTip();
                    if (!CombatMechanics.validTetherSpan(a.x - b.x, a.z - b.z)
                            || a.distanceToSqr(b) > CombatMechanics.PYLON_TETHER_MAX_SPAN * CombatMechanics.PYLON_TETHER_MAX_SPAN)
                        continue;
                    if (tickCount % 6 == 0)
                        LightningBeam.send(s, a, b);
                    double midY = (a.y + b.y) * 0.5;
                    // The glowing line only catches a low pass. Charging a tower below a high orbit is safe.
                    if (Math.abs(getY() - (midY + 1.5)) < 5.0
                            && CombatMechanics.tetherIntercepts(a.x, a.z, b.x, b.z, getX(), getZ(),
                                    CombatMechanics.PYLON_SNARE_RADIUS)) {
                        // Lying on a charged line is not a second crossing. Keep its charge for the next pass.
                        if (leavingTether)
                            return;
                        tetherReady = tickCount + Presentation.STAGGER_DURATION + 125;
                        first.discharge(s);
                        second.discharge(s);
                        stormBolt(s, a);
                        stormBolt(s, b);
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
            leavingTether = false;
        }
    }

    private static final String SEAL_HINT = "§b冲锋时右键截龙  §7·  §f潜行空手右键连通双碑";

    private void hintSeal(ServerLevel level, ServerPlayer player) {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos pos = altarPos.relative(dir, 21).above();
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 25 || !level.isLoaded(pos))
                continue;
            BlockState state = level.getBlockState(pos);
            if (state.is(ModBlocks.SEAL_MASONRY) && state.getValue(ModBlocks.CARVING) == RuinLayout.SEAL)
                player.sendOverlayMessage(Component.literal(CombatMechanics.sealWindow(attack.move())
                        ? "§6右键亮印，截断冲锋！" : SEAL_HINT));
            return;
        }
    }

    /** Spend a single physical seal, either to break a charge or to wire a pair of inner pylons. */
    void invokeSeal(ServerLevel s, BlockPos pos, ServerPlayer player) {
        if (altarPos == null || !isAlive() || !RuinCourt.active(s, altarPos, getUUID()))
            return;
        BlockPos rel = pos.subtract(altarPos);
        int index = RuinLayout.sealIndex(rel.getX(), rel.getY(), rel.getZ());
        BlockState seal = s.getBlockState(pos);
        if (index < 0 || !seal.is(ModBlocks.SEAL_MASONRY) || seal.getValue(ModBlocks.CARVING) != RuinLayout.SEAL)
            return;
        if (rite > 0 || broken > 0 || tickCount < tetherReady) {
            player.sendOverlayMessage(Component.literal("§7雷链尚未平息，符印已保留。"));
            return;
        }
        boolean wire = player.isShiftKeyDown();
        Vec3 from = Vec3.atCenterOf(pos);
        if (wire) {
            int x = Integer.signum(rel.getX()) * 11, z = Integer.signum(rel.getZ()) * 11;
            BlockPos a = altarPos.offset(x, 1, z), b = altarPos.offset(-x, 1, -z);
            if (!s.isLoaded(a) || !s.isLoaded(b)
                    || !(s.getBlockEntity(a) instanceof ModBlocks.PylonEntity first)
                    || !(s.getBlockEntity(b) instanceof ModBlocks.PylonEntity second)
                    || first.linkedWith(second)) {
                player.sendOverlayMessage(Component.literal("§7这对镇龙碑缺失或已连线，符印已保留。"));
                return;
            }
            first.linkTo(s, b);
            second.linkTo(s, a);
            LightningBeam.send(s, from, Vec3.atCenterOf(a));
            LightningBeam.send(s, Vec3.atCenterOf(a), Vec3.atCenterOf(b));
            player.sendOverlayMessage(Component.literal("§b双碑引雷  §f诱使白龙低飞穿过雷链"));
        } else {
            if (!CombatMechanics.sealWindow(attack.move())) {
                player.sendOverlayMessage(Component.literal(SEAL_HINT));
                return;
            }
            LightningBeam.send(s, from, getEyePosition());
            emitCue(Presentation.PYLON_SNARE, getEyePosition());
            tetherReady = tickCount + Presentation.STAGGER_DURATION + 125;
            shatter(s);
            player.sendOverlayMessage(Component.literal("§6镇龙印破势  §f瞄准龙眼！"));
        }
        s.setBlock(pos, seal.setValue(ModBlocks.CARVING, RuinLayout.MASK), 3);
        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, from.x, from.y, from.z, 32, .65, .65, .65, .16);
        soundAt(s, from, SoundEvents.ANVIL_LAND, 1.25F, .65F);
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
        orbit += (0.044 + 0.008 * phase + (isAscended() ? 0.008 : 0.0)) * orbitHand;
        double swell = Math.sin(orbit * 1.15);
        double verticalWave = Math.sin(orbit * 0.70 + 0.5);
        double radius = 19.2 + 5 * (bodyScale() - 1) - .4 * (phase - 1) + 2.2 * swell;
        double height = PursuitPath.orbitHeight(phase, isAscended(), verticalWave);
        double speed = 0.96 + 0.065 * phase + (isAscended() ? 0.09 : 0.0);
        Vec3 ahead = PursuitPath.ahead(position(), foe, orbitHand, radius, height, false);
        boolean rising = ahead.y - getY() > 8;
        cruise(safePoint(s, ahead, 6), rising ? 1.52 : speed, rising ? .27 : .15, 2.6, 9.2F, 1.8F);
    }

    /** High-to-low predatory sky-dive pass: screams down from the clouds, drops an updraft, then rockets back skyward. */
    private void flyby(ServerLevel s, Vec3 foe, List<LivingEntity> foes) {
        if (flybyTicks == 0) {
            Vec3 line = foe.subtract(position()).horizontal();
            Vec3 dirH = line.lengthSqr() > 1e-4 ? line.normalize() : Vec3.directionFromRotation(0, heading());
            flybyGoal = foe.add(dirH.scale(16)).add(0, 24, 0);
            flybyTicks = 32;
            gustFired = false;
            emitCue(Presentation.DIVE_LOCK, position());
            playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .55F);
            playSound(SoundEvents.BREEZE_SLIDE, 1.65F, .58F);
        }
        // A single overhead pass during hail. Reserve shoulder-height passes for melee.
        double clearance = 9.5 + (bodyScale() - 1) * 3;
        Vec3 waypoint = flybyTicks > 15 ? foe.add(0, clearance, 0) : flybyGoal;
        steer(safePoint(s, waypoint, 8.5), isAscended() ? 1.48 : 1.36, 0.14, 3.0);
        if (velocity.horizontalDistanceSqr() > 0.006)
            look(velocity, 9.5F, 1.6F);
        if (!gustFired && position().subtract(foe).horizontalDistanceSqr() < 6.0 * 6.0
                && Math.abs(getY() - foe.y - clearance) < 4.5) {
            gustFired = true;
            playSound(DragonVoice.FANG, .95F, .82F);
            soundAt(s, position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.25F, .52F);
            emitCue(Presentation.FLYBY_GUST, position());
            exchanges.spawnUpdraft(getX(), ground, getZ());
            s.sendParticles(ParticleTypes.GUST, getX(), getY() - .6, getZ(), 6, 2.1, .6, 2.1, .10);
            Vec3 gustDir = velocity.horizontalDistanceSqr() > 1e-4 ? velocity.horizontal().normalize() : axis;
            for (LivingEntity f : foes)
                if (StrikeZone.horizontalSq(position(), f.position()) < 6 * 6
                        && Math.abs(f.getY() - foe.y) < 4 && hasLineOfSight(f)) {
                    f.push(gustDir.scale(.34).add(0, .12, 0));
                    if (f instanceof ServerPlayer sp)
                        sp.syncVelocity = true;
                }
        }
        if (--flybyTicks == 0 || (flybyTicks < 14 && distanceToSqr(flybyGoal) < 4.0)) {
            flybyTicks = 0;
            flybyCooldown = isAscended() ? 220 : 260;
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel s) {
        super.customServerAiStep(s);
        beginServerTick(s);
        nearbyPlayers.clear();
        List<LivingEntity> foes = nearbyFoes(s);
        if (entering()) {
            riteMotion(s, foes, Vec3.atCenterOf(altarPos));
            if (rite == 0)
                attack.delay(14);
            return;
        }
        if (foes.isEmpty()) {
            patrol(s);
            return;
        }
        Engagement fight = engage(foes);
        if (fight == null)
            return;
        tickArenaMechanics(s, fight.players());
        if (isAlive())
            tickClouds(s);
        if (!isAlive() || tickRite(s, fight))
            return;
        tickBattlePressure(s, fight.foe());
        // The advisor observes every stage. Local decisions only sample before strikes and selection.
        var stage = attack.stage();
        if (climb > 0 && !exchanges.hasRiders())
            climb = 0;
        if (climb > 0 && --climb > 0 && broken == 0 && attack.move() == null) {
            Vec3 arc = PursuitPath.ahead(position(), climbPivot, orbitHand, 10.5, lastStand() ? 15 : 22, false);
            cruise(safePoint(s, arc, 4.0), .64, .12, 2.6, 7.5F, 1.25F);
            return;
        }
        boolean advising = Tactics.advisor != null && !lastStand();
        Battle.State state = advising || stage == AttackCycle.Stage.ACTIVE || stage == AttackCycle.Stage.READY
                ? snapshot(fight.target(), foes) : null;
        if (advising)
            Tactics.request(s.getServer(), getUUID(), state);
        switch (stage) {
        case WINDUP -> tickWindup(s, fight.foe(), foes);
        case ACTIVE -> tickActive(s, fight, state);
        case RECOVERY -> tickRecovery(s, fight.foe());
        case GAP -> tickGap(s, fight.foe());
        case READY -> chooseAttack(s, fight, state);
        }
    }

    private void beginServerTick(ServerLevel s) {
        markCall(s);
        heavyFrame = impactPending = false;
        impact = null;
        if (flybyCooldown > 0)
            flybyCooldown--;
        if ((tickCount & 63) == 0) {
            exchanges.prune(tickCount);
            lastRescue.values().removeIf(tick -> tickCount - tick >= 240);
        }
        if (home == null)
            home = position();
        if (tickCount == 1) {
            if (heading() == 0)
                face(getYRot());
            entityData.set(AIM, heading());
            ground = terrainTop(s, getX(), getZ(), getY()) + .17;
            entityData.set(FLOOR, (float) ground);
        }
        if (attack.move() == null && attack.echo() == 0 && tickCount % 4 == 0) {
            ground = terrainTop(s, getX(), getZ(), getY()) + 0.17;
            entityData.set(FLOOR, (float) ground);
        }
        tickTimers();
        if (velocity.horizontalDistanceSqr() > 0.06 && groundClearance < 4.4 && tickCount % 2 == 0) {
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), ground + 0.35, getZ(), 3, 0.95, 0.25, 0.95, 0.05);
            if (tickCount % 6 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, getX(), ground + 0.45, getZ(), 1, 0.5, 0.1, 0.5, 0.02);
        }
    }

    private List<LivingEntity> nearbyFoes(ServerLevel s) {
        if ((tickCount & 1) == 0 || cachedFoes.isEmpty()) {
            cachedFoes.clear();
            s.getEntities(LIVING, getBoundingBox().inflate(56), this::validTarget, cachedFoes);
        } else {
            cachedFoes.removeIf(e -> !validTarget(e));
        }
        return cachedFoes;
    }

    private void patrol(ServerLevel s) {
        watchingFoe = false;
        entityData.set(WATCH, -1);
        if (entityData.get(ENGAGED))
            entityData.set(ENGAGED, false);
        if (quarry != null) {
            cancelSequence();
            attack.delay(20);
            called = null;
            quarry = null;
            exchanges.clear();
            bar.setDarkenScreen(false);
            shieldTicks = 0;
        }
        if (++idle > 400 && idle % 20 == 0 && getHealth() < getMaxHealth()) {
            heal(2);
            if (!Battle.lastStand(getHealth() / getMaxHealth()) && lastStand()) {
                entityData.set(LAST_STAND, false);
                barPhase = -1;
            }
            phase = Battle.phase(getHealth() / getMaxHealth());
            entityData.set(RITE_PHASE, phase);
            if (phase < 3)
                stormOffered = false;
            bar.setColor(COLORS[phase]);
        }
        double priorPhase = idlePhase;
        idlePhase = PursuitPath.nextPatrolPhase(idlePhase);
        if ((int) (priorPhase / Math.PI) != (int) (idlePhase / Math.PI))
            playSound(DragonVoice.ALOFT, .83F, .96F + .08F * random.nextFloat());
        if (idle == 1)
            idleBearing = Math.toRadians(heading()) + PursuitPath.ENTRY_ANGLE;
        Vec3 course = PursuitPath.patrolOffset(idlePhase, idleBearing);
        double room = Math.sqrt(bodyScale());
        course = course.multiply(room, 1, room);
        double x = home.x + course.x, z = home.z + course.z;
        double baseGround = bilinearTerrain(s, home.x, home.z, home.y);
        double surface = bilinearTerrain(s, x, z, Math.min(getY(), baseGround + 6));
        // Don't follow the void downward when crossing the edge of an island.
        double y = Math.max(baseGround - 1, surface) + course.y;
        Vec3 targetPos = safePoint(s, new Vec3(x, Math.min(s.getMaxY() - 6, y), z), 3.0);
        // Keep a small speed reserve for catching the moving waypoint.
        cruise(targetPos, PursuitPath.PATROL_SPEED * room + .05, .052, 3.6, 9.5f, 2f);
    }

    private record Engagement(LivingEntity target, Vec3 foe, List<LivingEntity> foes,
            List<ServerPlayer> players, boolean sight) {}

    private Engagement engage(List<LivingEntity> foes) {
        boolean recentAttackValid = lastAttackerId != null && tickCount - lastAttackedTick < 140;
        LivingEntity target = null;
        double bestScore = Double.POSITIVE_INFINITY;
        boolean fighting = false;
        for (LivingEntity e : foes) {
            if (e instanceof ServerPlayer sp)
                nearbyPlayers.add(sp);
            // A high bank can put a bystander on a tower much closer than the
            // player on the floor. Keep bystanders as fallback targets only.
            boolean attacker = recentAttackValid && e.getUUID().equals(lastAttackerId);
            boolean participant = e instanceof Player || attacker;
            if (fighting && !participant)
                continue;
            double score = CombatMechanics.targetPriorityScore(distanceToSqr(e), e.getUUID().equals(quarry),
                    attacker, e instanceof Player, e.getMaxHealth());
            if (participant != fighting || score < bestScore) {
                fighting = participant;
                bestScore = score;
                target = e;
            }
        }
        if (target == null)
            return null;
        if (!entityData.get(ENGAGED)) {
            entityData.set(STORM_CENTER, altarPos == null ? target.blockPosition() : altarPos);
            entityData.set(ENGAGED, true);
        }
        Vec3 foe = target.position();
        Vec3 toFoeH = foe.subtract(position()).horizontal();
        boolean sight = hasLineOfSight(target);
        trackGaze(target, toFoeH, sight);
        boolean changed = !target.getUUID().equals(quarry);
        observe(foe, toFoeH, changed);
        if (changed) {
            if (quarry != null) {
                chain.reset();
                attack.retarget();
                trap = null;
            }
            shieldTicks = 0;
            flybyTicks = 0;
            bar.setDarkenScreen(!lastStand() && (phase >= 2 || isAscended()));
            orbitHand = PursuitPath.direction(position().subtract(foe), velocity, heading());
            orbit = Math.atan2(getZ() - foe.z, getX() - foe.x);
        }
        idle = 0;
        idlePhase = 0;
        quarry = target.getUUID();
        battleTicks++;
        applyEncounterScaling(Math.max(1, nearbyPlayers.size()));
        if (battleTicks == 1) {
            for (ServerPlayer sp : nearbyPlayers) {
                Advancements.grant(sp, "awaken");
                if (called == null)
                    sp.sendOverlayMessage(Component.literal("§6叫阵  §f·  潜行仰望龙首挥击，引它扑向脚下"));
            }
        }
        return new Engagement(target, foe, foes, nearbyPlayers, sight);
    }

    private void trackGaze(LivingEntity target, Vec3 toFoeH, boolean sight) {
        Move cast = attack.move();
        int wind = attack.stage() == AttackCycle.Stage.WINDUP ? attack.remaining() : 0;
        Vec3 velH = velocity.horizontal();
        double fwdDot = (toFoeH.lengthSqr() > 4.0 && velH.lengthSqr() > 0.01) ? toFoeH.normalize().dot(velH.normalize())
                : 0.2;
        // Release gaze cleanly when the foe slips behind the shoulder; lock only on forward/flank arcs & windups.
        watchingFoe = watchingFoe ? (fwdDot > -0.10) : (fwdDot > 0.12);
        boolean directionalWindup = cast != null && Battle.needsFacing(cast) && wind > 0 && wind <= 16;
        boolean naturalAhead = cast == null && !attack.resting() && watchingFoe;
        boolean spellWatch = cast != null && cast != Move.TAIL && wind > 0 && wind <= 22;
        boolean wantWatch = rite == 0 && broken == 0 && attack.echo() == 0 && (directionalWindup || naturalAhead || spellWatch)
                && sight;
        if (wantWatch)
            watchHoldTicks = 6;
        else if (watchHoldTicks > 0)
            watchHoldTicks--;
        boolean visible = rite == 0 && broken == 0 && (wantWatch || watchHoldTicks > 0);
        entityData.set(WATCH, visible ? target.getId() : -1);
    }

    private boolean tickRite(ServerLevel s, Engagement fight) {
        LivingEntity target = fight.target();
        shieldTicks = target.isBlocking() ? Math.min(80, shieldTicks + 1) : 0;
        int next = Battle.phase(getHealth() / getMaxHealth());
        if (rite == 0 && attack.canChangePhase() && broken == 0 && (!introduced || next > phase)) {
            beginRite(s, next);
            if (isAscended() && next >= 2)
                spawnStormWisps(s, 2);
        }
        if (rite == 0)
            return false;
        riteMotion(s, fight.foes(), fight.foe());
        return true;
    }

    private void tickBattlePressure(ServerLevel s, Vec3 foe) {
        Move cast = attack.move();
        // Honour any committed telegraph and its punish window. Never clamp or restore HP.
        if (phase == 3 && !lastStand() && attack.canChangePhase()
                && Battle.lastStand(getHealth() / getMaxHealth())) {
            called = null;
            entityData.set(LAST_STAND, true);
            barPhase = -1;
            bar.setDarkenScreen(false);
            flybyTicks = 0;
            duelBeat = 0;
            climbUsed = false;
            chain.reset();
            say("§6长风止息  §f·  迎击龙首，或趁收招登龙");
            emitCue(Presentation.LAST_STAND, position());
            soundAt(s, position(), DragonVoice.INHALE, 1F, .70F);
            soundAt(s, foe, SoundEvents.WARDEN_HEARTBEAT, 1F, .65F);
        }
        if (!lastStand() && isAscended() && phase == 3 && cast == null && broken == 0 && --wispCooldown <= 0) {
            wispCooldown = 190;
            spawnStormWisps(s, 1);
        }
        if (stance > 0)
            stance = CombatMechanics.applyPostureDecay(stance, tickCount - lastStancePressureTick, phase,
                    isAscended(), attack.resting(), Battle.exposed(cast, attack.clock()));
        if (phase == 3 && !lastStand() && broken == 0 && ++ambientStormTick >= 126
                && (cast == null || cast != Move.ECLIPSE && attack.clock() < -18)) {
            ambientStormTick = 0;
            groundStorm(s, foe);
        }
    }

    // This bolt has no damage telegraph. It replenishes a resource and cannot
    // hit players. Prefer a dark pylon near the quarry, otherwise find walkable
    // ground on their side of the arena. Never fetch an unloaded chunk.
    Vec3 groundStorm(ServerLevel s, Vec3 foe) {
        ModBlocks.PylonEntity nearest = null;
        double best = 24 * 24;
        for (var pin : ModBlocks.nearbyPylons(s, foe, 24)) {
            double d2 = pin.tetherTip().distanceToSqr(foe);
            if (!pin.isCharged() && d2 < best) {
                nearest = pin;
                best = d2;
            }
        }
        Vec3 at = null;
        if (nearest != null) {
            nearest.charge(s, CombatMechanics.PYLON_CHARGE_DURATION);
            at = nearest.tetherTip();
        } else {
            Vec3 toDragon = position().subtract(foe);
            double initial = Math.atan2(toDragon.x, toDragon.z) + orbitHand * .68;
            for (int i = 0; i < 6; i++) {
                double a = initial + i * Math.PI / 3;
                double x = foe.x + Math.sin(a) * 8, z = foe.z + Math.cos(a) * 8;
                if (!s.isLoaded(BlockPos.containing(x, foe.y, z)))
                    continue;
                double y = terrainTop(s, x, z, foe.y);
                if (Math.abs(y - foe.y) > 2.5 || s.getBlockState(BlockPos.containing(x, y - .1, z)).isAir()
                        || !s.noBlockCollision(this, new AABB(x - .5, y + .04, z - .5, x + .5, y + 6, z + .5)))
                    continue;
                at = new Vec3(x, y, z);
                exchanges.spawnUpdraft(x, y, z, true);
                break;
            }
        }
        if (at == null)
            return null;
        LightningBeam.send(s, foe.add(0, 35, 0), at.add(0, 17, 0));
        LightningBeam.send(s, at.add(0, 17, 0), at);
        s.sendParticles(ParticleTypes.GUST, at.x, at.y + .8, at.z, 2, .5, .15, .5, .04);
        soundAt(s, at, SoundEvents.LIGHTNING_BOLT_THUNDER, .52F, .66F);
        return at;
    }

    private void tickWindup(ServerLevel s, Vec3 foe, List<LivingEntity> foes) {
        Move cast = attack.move();
        int wind = attack.remaining();
        entityData.set(CLOCK, attack.clock());
        if (chain.step() == Battle.Link.HEAVY && (wind == 24 || wind == 14)) {
            soundAt(s, launch, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.6f, wind == 24 ? .65f : 1.1f);
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getEyeY(), getZ(), 9, .8, .45, .8, .09);
        }
        if (cast == Move.ECLIPSE && wind >= 19 && wind <= 39 && (39 - wind) % 4 == 0
                && !Battle.cutRay(cutChannels(), (39 - wind) / 4)) {
            double a = (39 - wind) / 4 * Math.PI / 3;
            Vec3 point = launch.add(Math.sin(a) * 21, 12, Math.cos(a) * 21);
            soundAt(s, point, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.85F, .68F + (39 - wind) * .019F);
        }
        if (cast == Move.ECLIPSE && wind > 10)
            winterGale(s, foes, -wind);
        windMotion(s, foe, foes);
        if (cast == Move.TAIL && wind == 11)
            playSound(SoundEvents.BREEZE_SLIDE, 1.35F, .82F);
        if (wind == 8 && (cast == Move.LANCE || cast == Move.DASH || cast == Move.WAVE)) {
            emitCue(Presentation.DIVE_LOCK, position());
            playSound(SoundEvents.WARDEN_HEARTBEAT, 1.48F, .74F);
            soundAt(s, position(), SoundEvents.ENDER_DRAGON_FLAP, 1.15F, .56F);
        }
        if (cast == Move.THUNDER)
            suppressThunder(-wind);
        if (wind % 4 == 0 || wind == 1)
            warning(s);
        attack.advanceWindup();
        if (attack.stage() == AttackCycle.Stage.ACTIVE)
            dashStart = position();
    }

    private void tickActive(ServerLevel s, Engagement fight, Battle.State state) {
        Move cast = attack.move();
        Vec3 foe = fight.foe();
        int age = attack.clock();
        entityData.set(CLOCK, age);
        heavyFrame = switch (cast) {
        case DASH -> true;
        case LANCE -> age < 14 || age >= Battle.RETURN_BITE;
        case TAIL -> age <= 12;
        case WAVE -> age <= 3 || age >= 17 && age <= 24;
        case ECLIPSE -> age >= 36 && age <= 49;
        default -> false;
        };
        impactPending = cast == Move.WAVE && cast.pulse(age) || cast == Move.ECLIPSE && age == Battle.SLAM;
        if (cast == Move.ECLIPSE && age == 30)
            soundAt(s, launch, SoundEvents.WARDEN_HEARTBEAT, 1.48F, .62F);
        activeMotion(s, age, foe, fight.foes());
        if (answering != null && answering.pin != null && age == 10 && s.isLoaded(answering.pin)
                && answering.pin.closerToCenterThan(position(), 8)
                && s.getBlockEntity(answering.pin) instanceof ModBlocks.PylonEntity pin) {
            pin.charge(s, CombatMechanics.PYLON_CHARGE_DURATION);
            LightningBeam.send(s, getEyePosition(), pin.tetherTip());
        }
        boolean skipBolt = CombatMechanics.missingBolt(severedHorns(), cast, age)
                || cast == Move.THUNDER && suppressThunder(age);
        if (!skipBolt && attack.beginPulse())
            pulseSound(s, age);
        if (skipBolt && !marks.isEmpty()) {
            marks.clear();
            syncSigils();
        } else if (!skipBolt && cast == Move.THUNDER && (age == 1 || age == 16)) {
            marks.clear();
            Vec3 led = foe.add(lead(CombatMechanics.leadTicks(Move.THUNDER, phase, isAscended())));
            marks.add(led.add(0, .18, 0));
            syncSigils();
        }
        if (!skipBolt)
            strike(s, fight.foes(), cast, age);
        // A damage callback can kill or stagger us while resolving a hit.
        if (!isAlive() || attack.move() != cast)
            return;
        if (cast == Move.ECLIPSE && Battle.columnOpen(age))
            conductColumn(s, fight.players());
        if (stance >= stanceThreshold())
            shatter(s);
        else if (attack.advanceActive())
            finishAttack(fight.target(), state.openLane(fight.sight(), Math.abs(orbitBias) >= 12, retreatTicks >= 12));
    }

    private void tickRecovery(ServerLevel s, Vec3 foe) {
        if (broken > 0) {
            heavyFrame = crashPending && velocity.y < -.15;
            // Fall under gravity, then damp the impact so the remaining break is usable on foot.
            double height = Math.max(0, getY() - goal.y);
            Vec3 drift = goal.subtract(position()).horizontal().scale(.16);
            double speed = crashPending ? 1.4 : .45;
            if (drift.lengthSqr() > speed * speed)
                drift = drift.normalize().scale(speed);
            double fall = Math.max(-Math.min(height * .45, 2.6), velocity.y - .24);
            velocity = velocity.horizontal().lerp(drift, .24).add(0, fall, 0);
            accel = Vec3.ZERO;
            if (crashPending && height > 3)
                look(foe.subtract(position()).yRot(.48f * orbitHand), 10F, 1.8F);
            else {
                yawVel *= .77F;
                if (Math.abs(yawVel) > .05F)
                    face(heading() + yawVel);
            }
        } else if (answering != null && !attack.lastHit() && goal != null) {
            steer(safePoint(s, goal, .62), 1.15, .26, 2.7);
            look(foe.subtract(position()).horizontal().add(axis.z * 2.8, 0, -axis.x * 2.8), 9, 1.4f);
        } else if (lastStand() && goal != null) {
            // Keep the leading shoulder low for a ground approach. The trailing
            // body still follows the bank and the head remains a melee target.
            steer(safePoint(s, goal, .58), 1.18, .25, 3.2);
            Vec3 across = new Vec3(orbitHand * axis.z, 0, -orbitHand * axis.x);
            look(foe.subtract(position()).horizontal().add(across.scale(3.2)), 10.5F, 1.85F);
        } else if (attack.echo() > 0 && goal != null) {
            steer(safePoint(s, goal, .55), .58, .105, 2.2);
            look(velocity, 7, 1.1F);
        } else if (attack.last() != null && !attack.last().lowPass() && attack.last() != Move.ECLIPSE) {
            // Ranged recovery leaves a punish window without an unrelated landing.
            alignOrbit(foe);
            encircle(s, foe);
        } else {
            alignOrbit(foe);
            circleTarget(s, foe, true);
        }
        if (attack.remaining() % 9 == 0)
            s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY() + .6, getZ(), 6, .54, .3, .54, .01);
        attack.advanceCooldown();
        if (!attack.resting())
            crashPending = false;
    }

    private void tickGap(ServerLevel s, Vec3 foe) {
        alignOrbit(foe);
        if (attack.echo() > 0 && goal != null) {
            steer(safePoint(s, goal, 2.5), 1.05, .14, 2.6);
            look(velocity, 9, 1.5F);
        } else if (lastStand()) {
            Vec3 bank = PursuitPath.ahead(position(), foe, orbitHand, 14, 15, false);
            cruise(safePoint(s, bank, 6), 1.46, .27, 3, 9.5f, 1.8f);
        } else
            encircle(s, foe);
        attack.advanceCooldown();
    }

    private void chooseAttack(ServerLevel s, Engagement fight, Battle.State state) {
        Vec3 foe = fight.foe();
        alignOrbit(foe);
        // Only close very large gaps before locking an attack, sweeping in from high altitude.
        if (state.range() > 25 || lastStand() && fight.sight() && state.range() > 15) {
            steer(safePoint(s, foe.add(0, lastStand() ? 14 : stormHeight() - 6, 0), 5.0), 1.75, .22, 4.0);
            look(velocity, 10, 1.6F);
            return;
        }
        boolean obstacle = !fight.sight(), pillar = onPillar(s, fight.target());
        boolean shielding = shieldTicks >= 14;
        boolean challenge = phase == 3 && !stormOffered && !obstacle && !lastStand();
        // Let an announced attack resolve, including the first eclipse. A
        // queued call then takes the next decision away from the normal AI.
        answering = !challenge && !lastStand() && called != null
                && StrikeZone.horizontalSq(position(), called.point) <= 38 * 38 ? called : null;
        if (answering != null) {
            called = null;
            callReady = tickCount + 280;
            foe = answering.point;
            obstacle = pillar = false;
        }
        boolean freeChoice = answering == null && !challenge && !lastStand() && !phaseOpener && !chain.pending() && !obstacle && !pillar
                && state.range() <= 21 && !shielding;
        Move suggestion = freeChoice ? Tactics.take(s.getServer(), getUUID(), state) : null;
        Move cast = answering != null ? chain.lure(phase) : lastStand() ? chain.duel(state, duelBeat++) : challenge ? chain.challenge()
                : chain.next(state, turn, suggestion, phaseOpener, obstacle, pillar, shielding,
                        Math.abs(orbitBias) >= 12, retreatTicks >= 12);
        if (cast == Move.ECLIPSE) {
            stormOffered = true;
            stormCooldown = Battle.STORM_INTERVAL;
        }
        attack.start(cast, chain.windup(isAscended()));
        clouds.begin();
        entityData.set(CUT_CHANNELS, 0);
        phaseOpener = false;
        assisted = chain.assisted();
        breaching = (obstacle || pillar) && DragonTerrain.allowed(s);
        if (flybyTicks > 0) {
            flybyTicks = 0;
            flybyCooldown = isAscended() ? 220 : 260;
        }
        turn++;
        double terrainFoe = terrainTop(s, foe.x, foe.z, foe.y);
        ground = (Math.abs(foe.y - terrainFoe) < 2.5 ? terrainFoe : foe.y) + .17;
        if (answering != null)
            ground = foe.y + .17;
        if (chain.step() == Battle.Link.LANDING && Math.abs(terrainFoe - foe.y) <= 4)
            ground = terrainFoe + .17;
        incoming = 0;
        planLaunch(s, cast, foe);
        Vec3 predictedFoe = aimAttack(s, cast, fight, pillar);
        if (cast == Move.THUNDER)
            suppressThunder(attack.clock());
        announceAttack(s, cast, predictedFoe, fight.players());
    }

    private void planLaunch(ServerLevel s, Move cast, Vec3 foe) {
        if (cast == Move.FROST || cast == Move.RING) {
            launch = PursuitPath.spellAnchor(position(), foe, heading(), ground, cast == Move.FROST, phase, isAscended());
        } else if (cast.lowPass()) {
            Vec3 toFoeH = foe.subtract(position()).horizontal();
            Vec3 velH = velocity.horizontal();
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
            case DASH, LANCE -> lastStand() ? 4.2 : breaching ? 5.6 : 10.5;
            default -> throw new IllegalStateException("Missing pass height for " + cast);
            };
            dashP0 = position();
            Vec3 raw = dashP0.add(side.scale(Math.clamp(attack.remaining() * .12, 2.8, 4.4))).add(toward.scale(inward));
            if (cast == Move.WAVE && breaching)
                raw = foe;
            if (cast == Move.TAIL) {
                // Enter on a tangent and leave enough space for the sweeping arc.
                raw = foe.subtract(toward.scale(Math.clamp(range, 8.5, 11.5))).add(side.scale(5.4));
            }
            if (cast == Move.WAVE && !breaching) {
                // The shock travels to the player. Keep both impacts to one
                // side, so the camera can see the front edge approach.
                Vec3 mark = chain.step() == Battle.Link.LANDING ? foe.add(lead(9)) : foe;
                raw = mark.subtract(toward.scale(9.6)).add(side.scale(2.5));
                Vec3 clear = courtLanding(s, raw, mark, ground + .32, true);
                if (clear != null)
                    raw = clear;
            }
            if (chain.step() == Battle.Link.RETURN)
                raw = position().add(glideDir.scale(3)).add(side.scale(orbitHand * 3.5));
            if (lastStand() && (cast == Move.DASH || cast == Move.LANCE))
                raw = foe.subtract(toward.scale(11)).add(side.scale(orbitHand * 2.5));
            if (answering != null)
                raw = foe.subtract(toward.scale(13.5)).add(side.scale(2.4));
            launch = safePoint(s, new Vec3(raw.x, targetY, raw.z), cast == Move.TAIL ? 2.2 : 3.8);
            dashP1 = safePoint(s, dashP0.add(glideDir.scale(5.2)).add(0, 2.0, 0), 3.2);
        } else if (cast == Move.ECLIPSE) {
            launch = foe;
        } else
            launch = position();
        entityData.set(CAST_X, Double.doubleToRawLongBits(launch.x));
        entityData.set(CAST_Z, Double.doubleToRawLongBits(launch.z));
    }

    private Vec3 aimAttack(ServerLevel s, Move cast, Engagement fight, boolean pillar) {
        Vec3 foe = fight.foe();
        double leadTicks = CombatMechanics.leadTicks(cast, phase, isAscended());
        Vec3 predictedFoe = answering == null ? foe.add(lead(leadTicks)) : answering.point;
        Vec3 delta = predictedFoe.subtract(launch).horizontal();
        axis = delta.lengthSqr() < .0001 ? Vec3.directionFromRotation(0, heading()) : delta.normalize();
        if (cast == Move.DASH)
            dashP2 = safePoint(s, launch.subtract(axis.scale(2.8)), 2.6);
        else if (cast == Move.TAIL)
            dashP2 = launch.add(dashP0.subtract(launch).horizontal().scale(.42)).add(0, 1.6, 0);
        else if (cast.lowPass())
            dashP2 = safePoint(s, launch.subtract(axis.scale(4.2)), 2.5);
        castYaw = (float) Math.toDegrees(Math.atan2(-axis.x, axis.z));
        entityData.set(AIM, castYaw);
        goal = new Vec3(foe.x - axis.x * 2.8, ground + 1.45, foe.z - axis.z * 2.8);
        marks.clear();
        trap = null;
        marks.add(predictedFoe.add(0, .18, 0));
        if (chain.step() == Battle.Link.FENCE) {
            // Both sigils are real impact zones. Leave an open channel between the ice banks.
            trap = predictedFoe;
            Vec3 along = drift.lengthSqr() > .012 ? drift.normalize() : axis;
            Vec3 side = new Vec3(along.z, 0, -along.x).scale(3.55);
            marks.clear();
            marks.add(trap.add(side));
            marks.add(trap.subtract(side));
        } else if (cast == Move.HAIL) {
            for (LivingEntity f : fight.foes())
                if (f != fight.target() && marks.size() < 4 && hasLineOfSight(f))
                    marks.add(f.position().add(f.getDeltaMovement().horizontal().scale(leadTicks * .7)).add(0, .18, 0));
            if (phase >= 2)
                marks.add(marks.getFirst().add(3.4, 0, 1.65));
            if (phase == 3 || isAscended())
                marks.add(marks.getFirst().add(-3.4, 0, -1.65));
        } else if (cast == Move.PETAL || cast == Move.STAR)
            trap = predictedFoe;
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
        return predictedFoe;
    }

    private void announceAttack(ServerLevel s, Move cast, Vec3 predictedFoe, List<ServerPlayer> nearbyPlayers) {
        entityData.set(CLOCK, attack.clock());
        entityData.set(CAST, cast.ordinal() + 1);
        if (answering != null) {
            soundAt(s, predictedFoe, DragonVoice.CHALLENGE, 1.1f, 1.2f);
            for (ServerPlayer p : nearbyPlayers)
                p.sendOverlayMessage(Component.literal("§6应战  §f·  侧移让它扑空，抢攻龙眼"));
        }
        boolean leadToPylon = cast == Move.THUNDER && altarPos != null && RuinCourt.active(s, altarPos, getUUID())
                && (StormBanks.stored(clouds.state()) < 2 || (severedHorns() & CombatMechanics.TEMPEST) == 0);
        if (chain.step() == Battle.Link.HEAVY || leadToPylon) {
            String text = chain.step() == Battle.Link.HEAVY ? "§6苍雷三叠  §f" + cast.title : "";
            if (leadToPylon)
                text += text.isEmpty() ? "§b引最后一道雷落在碑旁  §f·  连通对面镇龙碑" : "  §b末雷引至碑旁";
            Component hint = Component.literal(text);
            for (ServerPlayer player : nearbyPlayers)
                player.sendOverlayMessage(hint);
        }
        switch (cast) {
        case DASH, LANCE, FROST -> playSound(DragonVoice.INHALE, .90F, cast == Move.FROST ? .88F : 1F);
        case TAIL, RING, WAVE -> playSound(SoundEvents.BREEZE_SLIDE, 1.52F, .66F);
        case ECLIPSE -> playSound(DragonVoice.TEMPEST, .98F, 1F);
        case THUNDER -> soundAt(s, predictedFoe, SoundEvents.LIGHTNING_BOLT_THUNDER, .8F, .56F);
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
        Move cast = attack.move();
        int wind = attack.remaining();
        boolean lunge = cast == Move.DASH || cast == Move.LANCE;
        if (cast == Move.FROST) {
            // Strafe across the mouth of the fan. Keep the warned footprint fixed.
            Vec3 side = new Vec3(axis.z, 0, -axis.x);
            Vec3 perch = launch.add(side.scale(-orbitHand * 2.5));
            steer(safePoint(s, perch, 8), 1.42, .235, 3.0);
            if (wind < 15)
                lookYaw(castYaw, 12, 2.2F);
            else if (velocity.horizontalDistanceSqr() > .005)
                look(velocity, 9, 1.6F);
        } else if (cast == Move.RING) {
            Vec3 perch = PursuitPath.ahead(position(), launch, orbitHand, 10.5, 0, false);
            cruise(safePoint(s, perch, 9), 1.48, .255, 2.8, 10F, 1.7F);
        } else if (cast.lowPass()) {
            double progress = attack.windupProgress();
            double bow = lunge ? Flight.coil(-wind) : 0;
            Vec3 target = bezier(dashP0, dashP1, dashP2, launch, smoothstep(
                    progress * (lunge ? 1.52 : cast == Move.TAIL ? 1 : 1.15) + (cast == Move.TAIL ? .035 : .12)));
            if (cast == Move.WAVE && wind <= 9) {
                heavyFrame = wind <= 4;
                plunge(new Vec3(launch.x, ground + .32, launch.z), wind);
            } else if (lunge && wind <= 14) {
                Vec3 tension = launch.subtract(position()).scale(.25);
                double mag = tension.length();
                if (mag > .62)
                    tension = tension.scale(.62 / mag);
                drive(tension.scale(1. - bow), .32, .64, .08 + .22 * bow);
            } else {
                double descent = PursuitPath.descentSpeed(getY() - launch.y, wind - (lunge ? 11 : 0));
                if (descent > .55) {
                    // Gain speed in the dive, then hand control back to the normal aiming curve.
                    Vec3 down = launch.subtract(position()).normalize().scale(descent * 1.2);
                    drive(down, .42, .46, .025);
                } else
                    steer(safePoint(s, target, cast == Move.TAIL ? 1.2 : 2.2), .88 + .22 * progress, .105, 3.0);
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
            double alt = stormHeight() - (cast == Move.ECLIPSE ? 2 : 0);
            Vec3 perch = PursuitPath.ahead(position(), foe, orbitHand, 15.0, alt, false);
            cruise(safePoint(s, perch, 6.0), 1.18, 0.18, 2.8, 8.5F, 1.6F);
        } else if (cast == Move.HAIL && (flybyTicks > 0 || turn % 3 == 1 && flybyCooldown == 0
                && attack.windupProgress() == 0 && wind >= 20 && getY() > foe.y + 19)) {
            flyby(s, foe, foes);
        } else if (cast == Move.PETAL || cast == Move.HAIL)
            encircle(s, foe);
        else
            circleTarget(s, foe, false);
    }

    private void finishAttack(LivingEntity target, boolean openLane) {
        Move last = attack.move();
        boolean escaped = last == Move.WAVE ? !hasLineOfSight(target) || rangeTo(target) > 21
                : trap != null && StrikeZone.horizontalSq(trap, target.position()) > switch (last) {
        case STAR -> 8 * 8;
        case PETAL -> 11 * 11;
        default -> 4.5 * 4.5;
        };
        attack.finish(chain, target.hasEffect(ModEffects.FROST_MARK), escaped, isAscended(), openLane,
                stormCooldown <= 0 && !lastStand());
        if (attack.resting() && (last.lowPass() || last == Move.ECLIPSE))
            attack.delay(lastStand() ? 24 : 16);
        if (lastStand() && last == Move.DASH) {
            exchanges.spawnUpdraft(target.getX(), Math.max(support(), ground), target.getZ());
            say("§6踏风登龙  §f·  按住跳跃借风，右键颈背");
        }
        resyncOrbit = last == Move.DASH || last == Move.LANCE;
        // Leave on the open side of the right-hand sweep, clear of the flank.
        if (last == Move.TAIL)
            orbitHand = -1;
        if (answering != null && !attack.lastHit()) {
            goal = answering.point.add(axis.scale(3.6)).with(Direction.Axis.Y, ground + .75);
            exchanges.spawnUpdraft(answering.point.x, ground, answering.point.z);
        } else if (lastStand() && attack.resting()) {
            goal = PursuitPath.duelLanding(position(), target.position(), orbitHand, support());
        } else if (resyncOrbit) {
            Vec3 ahead = velocity.horizontalDistanceSqr() > .01 ? velocity.horizontal().normalize() : axis;
            Vec3 right = new Vec3(ahead.z, 0, -ahead.x);
            // Pull back skyward after diving passes unless entering a brief rest punish window.
            goal = position().add(ahead.scale(5.5)).add(right.scale(orbitHand * 5.2))
                    .with(Direction.Axis.Y, ground + (attack.resting() ? 2.8 : 11.5));
        } else
            goal = null;
        // Steering and aerodynamic drag dissipate the remaining momentum on following ticks.
    }

    private static final SoundEvent ICE_CRACK = SoundEvents.GLASS.breakSound()
            .map(sound -> sound.value()).orElse(SoundEvents.AMETHYST_BLOCK_CHIME);

    void soundAt(ServerLevel s, Vec3 at, SoundEvent sound, float volume, float pitch) {
        if (!isSilent())
            s.playSound(null, at.x, at.y, at.z, sound, getSoundSource(), volume, pitch);
    }

    // One attack accent per pulse. Ground attacks originate at the danger zone, even during ascent.
    private void pulseSound(ServerLevel s, int age) {
        Move cast = attack.move();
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

    private void warning(ServerLevel s) {
        Move cast = attack.move();
        if (attack.remaining() > Presentation.warningLead(cast))
            return;
        Vec3 start = new Vec3(launch.x, ground, launch.z);
        boolean electric = attack.remaining() < 11;
        s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 3, .55, .45, .55, .02);
        s.sendParticles(ParticleTypes.ENCHANT, getX(), getEyeY() + 0.4, getZ(), 5, .8, .5, .8, .15);
        switch (cast) {
        case DASH, LANCE -> new FrostPattern(Shape.LANE, start, Battle.rushWidth(cast, bodyScale()), electric,
                axis, goal.subtract(launch).horizontalDistance()).send(s);
        case FROST -> new FrostPattern(Shape.BREATH, start, Battle.FROST_REACH, electric, axis, 0).send(s);
        case TAIL -> new FrostPattern(Shape.SWEEP, start, 15, electric, axis, 0).send(s);
        case RING -> new FrostPattern(Shape.RING, start, 12, electric, Vec3.ZERO, 0).send(s);
        case HAIL, THUNDER -> {
            for (Vec3 v : marks)
                new FrostPattern(Shape.MARK, v, cast == Move.HAIL ? Battle.HAIL_RADIUS : Battle.THUNDER_RADIUS, electric, Vec3.ZERO, 0).send(s);
        }
        }
    }

    // Wind passes horizontally at chest height. A battlement shelters its lee even when the dragon sees over it.
    private void winterGale(ServerLevel s, List<LivingEntity> foes, int clock) {
        if (clock == -30)
            soundAt(s, launch, SoundEvents.BREEZE_SLIDE, 1.45f, .52f);
        if ((clock & 1) != 0)
            return;
        Vec3 eye = marks.getFirst();
        for (LivingEntity f : foes) {
            Vec3 inward = eye.subtract(f.position()).horizontal();
            double radius = inward.length();
            double wind = Battle.gale(clock, radius) * CombatMechanics.galeStrength(severedHorns());
            wind *= Battle.channelPower(cutChannels());
            if (wind <= 0 || Math.abs(f.getY() - ground) > 5 || f.isBlocking()
                    || f.onGround() && f.isShiftKeyDown())
                continue;
            Vec3 chest = f.position().add(0, f.getBbHeight() * .65, 0);
            if (s.clip(new ClipContext(chest, chest.add(inward), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, f)).getType() != HitResult.Type.MISS)
                continue;
            f.push(inward.scale(wind / radius));
            if (f instanceof ServerPlayer player)
                player.syncVelocity = true;
        }
    }

    // Leading the third thunderbolt to a cardinal pylon energizes its partner across the court.
    void conductStorm(ServerLevel s, Vec3 strike) {
        if (altarPos == null || !RuinCourt.active(s, altarPos, getUUID()))
            return;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos near = altarPos.relative(d, 11).above();
            if (!near.closerToCenterThan(strike, 6.5))
                continue;
            BlockPos far = altarPos.relative(d.getOpposite(), 11).above();
            if (s.isLoaded(near) && s.isLoaded(far) && s.getBlockEntity(near) instanceof ModBlocks.PylonEntity
                    && s.getBlockEntity(far) instanceof ModBlocks.PylonEntity other) {
                other.charge(s, CombatMechanics.PYLON_CHARGE_DURATION);
                Vec3 a = Vec3.atCenterOf(near), b = Vec3.atCenterOf(far);
                LightningBeam.send(s, strike, a);
                LightningBeam.send(s, a, b);
                soundAt(s, a, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.6f, .63f);
                soundAt(s, b, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.6f, .94f);
            }
            return;
        }
    }

    private void drawIn(ServerLevel s, List<LivingEntity> foes) {
        for (LivingEntity f : foes) {
            Vec3 toward = trap.subtract(f.position()).horizontal();
            if (toward.lengthSqr() < 16 || toward.lengthSqr() > 121 || Math.abs(f.getY() - trap.y) > 4
                    || f.isBlocking() || !hasLineOfSight(f))
                continue;
            f.push(toward.normalize().scale(.11));
            if (f instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + tickCount * .06;
            double r = 11 - attack.clock() * .36;
            s.sendParticles(ParticleTypes.SNOWFLAKE, trap.x + Math.cos(a) * r, trap.y + .65,
                    trap.z + Math.sin(a) * r, 3, .18, .34, .18, .03);
        }
    }

    private void strike(ServerLevel s, List<LivingEntity> foes, Move cast, int age) {
        if (trap != null && !attack.countered()) {
            if (cast == Move.HAIL && age < 5)
                terrain.iceBanks(s, this, marks.getFirst(), marks.getLast(), age);
            if (cast == Move.PETAL && chain.step() == Battle.Link.FUNNEL && age >= 4 && age <= 18 && age % 3 == 1)
                drawIn(s, foes);
        }
        if (!StrikeZone.resolves(cast, age))
            return;
        Vec3 origin = new Vec3(launch.x, ground, launch.z);
        StrikeZone zone = new StrikeZone(cast, age, origin, axis, position(), marks, rushShape(cast), cutChannels());
        strikes.apply(s, zone, phase, orbit, castYaw);
        // The released sky strike splits this guardian's wheel even if a parapet
        // catches the dive. Only physical contact above can deform the floor.
        if (cast == Move.ECLIPSE && age == Battle.SLAM && altarPos != null && !terrain.shapedArena)
            RuinCourt.breakWheel(s, altarPos, getUUID());
        for (LivingEntity f : foes) {
            if (!isAlive() || attack.move() != cast)
                return;
            if (!f.isAlive() || attack.touched(f.getUUID()))
                continue;
            StrikeZone.Contact contact = zone.contact(f.position());
            if (contact == StrikeZone.Contact.MISS || !hasLineOfSight(f))
                continue;
            if (contact == StrikeZone.Contact.JUMP_WINDOW) {
                if (f instanceof ServerPlayer p)
                    jumpEvade(s, p);
                continue;
            }
            attack.touch(f.getUUID());
            resolveHit(s, f, cast, age, contact);
        }
    }

    private StrikeZone.Rush rushShape(Move cast) {
        if (cast != Move.DASH && cast != Move.LANCE)
            return null;
        Vec3 head = position();
        boolean posed = serverFlight != null && serverFlight.hasPose();
        return new StrikeZone.Rush(posed ? serverFlight.worldSnout(head) : head,
                posed ? serverFlight.worldSkull(head) : head, Battle.rushWidth(cast, bodyScale()),
                goal.subtract(launch).horizontalDistance(), lanceStart2, lanceGoal2);
    }

    private void jumpEvade(ServerLevel s, ServerPlayer p) {
        if (!CombatMechanics.isPerfectWaveJump(p.onGround(), p.getY() - ground)
                || !exchanges.tryJumpEvade(p.getUUID(), tickCount))
            return;
        p.addEffect(new MobEffectInstance(MobEffects.SPEED, 32, 0, false, false, true));
        soundAt(s, p.position(), SoundEvents.BREEZE_SLIDE, .78F, 1.55F);
        s.sendParticles(ParticleTypes.SMALL_GUST, p.getX(), p.getY() + .15, p.getZ(), 2, .25, .08, .25,
                .02);
        s.sendParticles(ParticleTypes.END_ROD, p.getX(), p.getY() + .25, p.getZ(), 10, .35, .15, .35,
                .07);
        emitCue(Presentation.EVADE, p.position());
    }

    private void resolveHit(ServerLevel s, LivingEntity f, Move cast, int age, StrikeZone.Contact contact) {
        Vec3 gap = f.position().subtract(launch).horizontal();
        boolean disrupted = attack.disrupted();
        boolean guardBroken = false;
        if (f instanceof ServerPlayer p) {
            if (catchLightning(s, p, cast, false))
                return;
            if (deflect(s, p)) {
                if (p.getUUID().equals(quarry))
                    attack.counter();
                lastContact.put(p.getUUID(), tickCount);
                if (contact == StrikeZone.Contact.FIRST_BITE || lastStand() && cast == Move.DASH)
                    stance = stanceThreshold();
                return;
            }
            guardBroken = breakGuard(s, p, cast);
        }
        float baseDmg = BossConfig.get().scaledDamage(cast.damage + 1.5F + (phase - 1) * 2.0F, isAscended());
        float damage = baseDmg * (disrupted ? CombatMechanics.PEARL_DISRUPTED_DAMAGE_SCALE : 1.0F);
        if (guardBroken)
            damage *= .52F;
        DamageSource source = damageSources().mobAttack(this);
        boolean pressured = f instanceof ServerPlayer && !guardBroken && !disrupted && !f.isBlocking();
        boolean consuming = false;
        float bonus = 0F;
        if (pressured) {
            ItemUseAnimation use = f.getUseItem().getUseAnimation();
            consuming = use == ItemUseAnimation.EAT || use == ItemUseAnimation.DRINK;
            float afterArmor = CombatRules.getDamageAfterAbsorb(f, damage, source,
                    f.getArmorValue(), (float) f.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            float protectedDamage = CombatRules.getDamageAfterMagicAbsorb(afterArmor,
                    EnchantmentHelper.getDamageProtection(s, f, source));
            bonus = CombatMechanics.pressureBonus(damage, protectedDamage,
                    CombatMechanics.elementalPierceFloor(cast, phase, isAscended(), false),
                    consuming, exchanges.underPressure(f.getUUID(), tickCount), (float) BossConfig.get().damageScale);
        }
        if (!f.hurtServer(s, source, damage + bonus))
            return;
        if (f instanceof ServerPlayer p) {
            anyPlayerDamaged = true;
            if (pressured)
                exchanges.struck(p.getUUID(), tickCount);
            if (consuming && bonus > 0)
                p.sendOverlayMessage(Component.literal("§6补给时受击加重  §f·  借掩体或等收招再补给"));
        }
        if (heavyFrame && contact() == 0)
            entityData.set(CONTACT, 3);
        if (attack.move() == cast && f.getUUID().equals(quarry))
            attack.land();
        applyElements(s, f, cast);
        lastContact.put(f.getUUID(), tickCount);
        knockBackTarget(f, gap, cast, age);
    }

    private boolean catchLightning(ServerLevel s, ServerPlayer p, Move cast, boolean borrowed) {
        boolean holdingMirror = p.getMainHandItem().is(ModItems.MIRROR_AEGIS)
                || p.getOffhandItem().is(ModItems.MIRROR_AEGIS);
        boolean catching = borrowed || p.isSwinging() || p.getUseItem().is(ModItems.MIRROR_AEGIS);
        if (!CombatMechanics.canCatchLightningReversal(cast, p.onGround(), catching)
                || !exchanges.startReversal(p.getUUID(), holdingMirror, p.getCurrentSwing()))
            return false;
        exchanges.reversal(p.getUUID()).borrowed = borrowed;
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, borrowed ? 110 : holdingMirror ? 38 : 26, 0, false, false,
                true));
        ModEffects.applyStormResonance(p, 80, 0);
        p.setDeltaMovement(p.getDeltaMovement().x, Math.max(p.getDeltaMovement().y, 0.20),
                p.getDeltaMovement().z);
        p.syncVelocity = true;
        soundAt(s, p.position(), SoundEvents.LIGHTNING_BOLT_IMPACT, 1.1F, 1.52F);
        soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_RESONATE, 1.25F, 1.68F);
        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY(), p.getZ(), 32, 0.45, 0.55, 0.45,
                0.18);
        if (!borrowed && p.getUUID().equals(quarry))
            attack.counter();
        emitCue(Presentation.REVERSAL_CATCH, p.getEyePosition());
        p.sendOverlayMessage(Component.literal(borrowed ? "§6风柱借雷  §f·  现在挥击，反劈龙首"
                : "§e⚡ 凌空接雷！落地前左键挥击反劈！"));
        return true;
    }

    private boolean breakGuard(ServerLevel s, ServerPlayer p, Move cast) {
        if (!p.isBlocking() || !CombatMechanics.breaksPassiveShield(cast, phase, isAscended()))
            return false;
        ItemStack held = p.getUseItem();
        if (!held.isEmpty())
            p.getCooldowns().addCooldown(held,
                    CombatMechanics.guardBreakCooldownTicks(cast, phase, isAscended()));
        p.stopUsingItem();
        soundAt(s, p.position(), SoundEvents.SHIELD_BREAK.value(), 1.05F, 0.85F);
        soundAt(s, p.position(), ICE_CRACK, 1.10F, 1.15F);
        s.sendParticles(BLUE_ICE_SHARD, p.getX(), p.getEyeY(), p.getZ(), 18, 0.35, 0.35, 0.35, 0.16);
        p.sendOverlayMessage(Component.literal("§c重击破盾！ §7· §e精准弹反或凌空雷返可完破此招"));
        return true;
    }

    private void applyElements(ServerLevel s, LivingEntity f, Move cast) {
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
    }

    private void knockBackTarget(LivingEntity f, Vec3 gap, Move cast, int age) {
        // Vanilla already applies knockback. Keep the target in reach of the next exchange.
        boolean slam = cast == Move.TAIL || cast == Move.WAVE || cast == Move.ECLIPSE && age == Battle.SLAM;
        if (gap.lengthSqr() > 1e-4) {
            if (cast == Move.TAIL) {
                f.push(gap.normalize().scale(.23).add(0, .54, 0));
                f.resetFallDistance();
            } else
                f.push(gap.normalize().scale(slam ? .40 : .20).add(0, slam ? .16 : .08, 0));
            if (f instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
    }
}
