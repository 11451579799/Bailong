package dev.jixue.entity;

import static dev.jixue.entity.TargetMotion.HOME_RANGE;
import static dev.jixue.entity.TargetMotion.TRACK_RANGE;
import static java.lang.Math.*;

import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.FrostPattern.Shape;
import dev.jixue.combat.FrostPattern;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StormBanks;
import dev.jixue.combat.StrikeZone;
import dev.jixue.config.BossConfig;
import dev.jixue.content.Advancements;
import dev.jixue.content.BossSounds;
import dev.jixue.content.Charms;
import dev.jixue.content.MirrorAegisItem;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.content.Setsu;
import dev.jixue.flight.Descent;
import dev.jixue.flight.Flight;
import dev.jixue.flight.FlightHost;
import dev.jixue.flight.PursuitPath;
import dev.jixue.flight.SpineImpact;
import dev.jixue.network.CombatFrame;
import dev.jixue.network.CombatSync;
import dev.jixue.network.LightningBeam;
import dev.jixue.network.StormSignal;
import dev.jixue.world.AltarEntity;
import dev.jixue.world.CloudseaSanctum;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.PylonEntity;
import dev.jixue.world.RuinCourt;
import dev.jixue.world.RuinLayout;
import dev.jixue.world.WindEye;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.*;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.*;
import net.minecraft.sounds.*;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.*;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.entity.StrikeEffects.BLUE_ICE_SHARD;
import static dev.jixue.entity.StrikeEffects.FROST_SPARK;
import static dev.jixue.entity.StrikeEffects.ICE_PILLAR;
import static dev.jixue.entity.StrikeEffects.dot;
import static dev.jixue.entity.StrikeEffects.stormBolt;

/** Position and collision box represent the head. All attacks are resolved by the logical server. */
public final class WhiteDragon extends Monster implements FlightHost {
    private static <T> EntityDataAccessor<T> key(EntityDataSerializer<T> serializer) {
        return SynchedEntityData.defineId(WhiteDragon.class, serializer);
    }

    private static final EntityDataAccessor<Float> YAW = key(EntityDataSerializers.FLOAT);
    private static final int CAN_CALL = 1, CALLED = 2, CAN_MOUNT = 4, IN_RITE = 8, RIDING = 16, SEAL_READY = 32;
    private static final EntityDataAccessor<Float> SUPPORT = key(EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Long> ARRIVAL = key(EntityDataSerializers.LONG);
    private static final EntityDataAccessor<BlockPos> FOOTING = key(EntityDataSerializers.BLOCK_POS);
    // Only the visible player's entity id is needed. AIM stays locked to the telegraph.
    private static final EntityDataAccessor<Integer> MOUNT_PRIORITY = key(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> WATCH = key(EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> PARTS_ACTIVE = key(EntityDataSerializers.BOOLEAN);
    // -1 dissolves normally, 0 awaits a settled body, positive IDs hand off to the saved remains.
    private static final EntityDataAccessor<Integer> REMAINS = key(EntityDataSerializers.INT);
    private static final EntityDataAccessor<String> LANDING = key(EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> IMPACT = key(EntityDataSerializers.INT);
    public final CombatSync sync = new CombatSync();
    private static final EntityDataAccessor<Boolean> ASCENDED = key(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> ENGAGED = key(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> LAST_STAND = key(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<BlockPos> STORM_CENTER = key(EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Boolean> REVERSE_SWEEP = key(EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> LOW_PASS = key(EntityDataSerializers.BOOLEAN);

    @Override
    public boolean lowPass() {
        return entityData.get(LOW_PASS);
    }

    @Override
    public int sweepHand() {
        return entityData.get(REVERSE_SWEEP) ? -1 : 1;
    }

    public int contact() {
        return sync.contact;
    }

    public int stanceMeter() {
        return sync.stance;
    }

    public int staggerTicks() {
        return sync.stagger;
    }

    public int cuePacked() {
        return sync.cue.packed();
    }

    public Vec3 cueOffset() {
        return sync.cue.offset();
    }

    public boolean isAscended() {
        return entityData.get(ASCENDED);
    }

    public float bodyScale() {
        return Flight.encounterScale(isAscended());
    }

    @Override
    protected EntityDimensions getDefaultDimensions(Pose pose) {
        return super.getDefaultDimensions(pose).scale(entityData == null ? Flight.STANDARD : bodyScale());
    }

    public boolean isEngaged() {
        return entityData.get(ENGAGED);
    }

    public boolean lastStand() {
        return entityData.get(LAST_STAND);
    }

    public boolean warded() {
        return !lastStand() && visualPhase() == 3 && isAlive()
                && getHealth() <= getMaxHealth() * Battle.WARD_FRACTION;
    }

    public boolean reverseScale() {
        return severedHorns() == CombatMechanics.BOTH_HORNS;
    }

    // Keep beat zero across the breach, fall, windup and pass. Saving or
    // losing the target mid-pass must replay the opener on re-engagement.
    boolean awaitingDuelPass() {
        return lastStand() && duelBeat == 0;
    }

    public boolean bracingForDuel() {
        return CombatMechanics.braceForDuel(visualPhase(), lastStand(), staggerTicks(), getHealth() / getMaxHealth());
    }

    public BlockPos stormCenter() {
        return entityData.get(STORM_CENTER);
    }

    public Vec3 castOrigin() {
        return new Vec3(sync.x, floor(), sync.z);
    }

    public int clock() {
        return sync.clock;
    }

    public int flash() {
        return sync.flash;
    }

    public float floor() {
        return sync.floor;
    }

    public float support() {
        return entityData.get(SUPPORT);
    }

    public int posture() {
        return sync.posture;
    }

    public int severedHorns() {
        return sync.horns;
    }

    public int visualPhase() {
        // The server commits after the current strike and punish window.
        return sync.phase;
    }

    public float aim() {
        return sync.yaw;
    }

    public Vec3 watchedEye() {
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

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key == IMPACT && flight != null && level().isClientSide())
            flight.impact(entityData.get(IMPACT));
        if (key == ASCENDED) {
            refreshDimensions();
            flight = serverFlight = null;
        }
    }

    public List<Vec3> sigils(float yaw) {
        return sync.sigils(yaw);
    }

    private final DragonLoot loot = new DragonLoot();
    private final AttackCycle attack = new AttackCycle();
    private final StormBanks clouds = new StormBanks();
    private static final EntityTypeTest<Entity, AbstractArrow> ARROWS = EntityTypeTest.forClass(AbstractArrow.class);
    private final List<AbstractArrow> cloudArrows = new ArrayList<>();
    private int stance, broken, cueSeq, scaledParty = 1;
    private boolean meleeEyeHit;
    private float breakLoss;
    private int recoilUntil, cycloneReady;
    private boolean phaseOpener;
    private boolean stormOffered;
    private int stormCooldown, duelBeat;
    private boolean climbUsed;
    private long lastCueTime = Long.MIN_VALUE;
    private BossConfig scaledConfig;
    private boolean scaledAscended;
    private int battleTicks, parryCount, wispCooldown = 140, lastStancePressureTick, watchHoldTicks;
    private int meleePressureUntil;
    private boolean anyPlayerDamaged, bonusHornDropped;
    private int thunderHits, galeHits;
    BlockPos altarPos;
    final Battle.Chain chain = new Battle.Chain();
    private final CombatMechanics.ExchangeTracker exchanges = new CombatMechanics.ExchangeTracker();
    final StrikeResolution resolution = new StrikeResolution(this, exchanges, attack);
    final DragonTerrain terrain = new DragonTerrain();
    private int shieldTicks, ambientStormTick;
    private boolean introduced, crashPending, leavingTether;
    private Vec3 impact;
    private static final String[] TITLES = { "", "combat.jixue.awakening", "combat.jixue.winter", "combat.jixue.eternal" };
    private static final BossEvent.BossBarColor[] COLORS = { null, BossEvent.BossBarColor.WHITE,
            BossEvent.BossBarColor.BLUE, BossEvent.BossBarColor.PURPLE };
    static final String STANDARD_PREFIX = "bar.jixue.normal", ASCENDED_PREFIX = "bar.jixue.ascended";
    private int barPhase, barStance;
    private String barCue;
    private boolean barAscended;
    private final ServerBossEvent bar = new ServerBossEvent(UUID.randomUUID(), Component.translatable("combat.jixue.dragon"), COLORS[1],
            BossEvent.BossBarOverlay.NOTCHED_10);
    private final Object2IntOpenHashMap<UUID> lastRescue = new Object2IntOpenHashMap<>();
    private final DragonContacts contacts = new DragonContacts(this, attack, exchanges);
    Vec3 home;
    int phase = 1;
    private int turn;
    private final DragonSteering steering = new DragonSteering(this, attack);

    boolean staggered() { return broken > 0; }
    double attackFloor() { return maneuvers.ground; }
    void setSupport(float support) { entityData.set(SUPPORT, support); }

    private boolean deathImpact;
    private Vec3 lastGlide;
    private float bankYaw;
    private final TargetMotion tracking = new TargetMotion();
    private final DragonManeuvers maneuvers = new DragonManeuvers(this, attack, steering, tracking, exchanges);
    private final DragonRite ritual = new DragonRite(this, steering, maneuvers);
    private final AttackExecutor executor = new AttackExecutor(this, attack, maneuvers, tracking, exchanges);
    private int tetherReady;
    private float incoming;
    private double idlePhase, idleBearing;
    private int idle;
    private boolean watchingFoe;
    private UUID quarry;
    private UUID lastAttackerId;
    private int lastAttackedTick = -1000;
    static final EntityTypeTest<Entity, LivingEntity> LIVING = EntityTypeTest.forClass(LivingEntity.class);
    private final List<LivingEntity> cachedFoes = new ArrayList<>();
    final List<ServerPlayer> nearbyPlayers = new ArrayList<>(4);

    // Client-side interpolated heading state for silky 60-240fps rendering.
    private float renderPrevHeading, renderCurHeading;
    private boolean headingInit;

    // Server-side 16-part articulated hitboxes & self-physics proxy.
    private final DragonPart[] parts = new DragonPart[Flight.PART_COUNT];
    private final SpineRiding riding = new SpineRiding(this, exchanges, parts);
    private StormEye stormEye;
    private int nextEyeHit;
    private record Call(Vec3 point, BlockPos pin, int caller, BlockPos wire) {
        boolean valid(ServerLevel s) {
            if (pin != null)
                return s.isLoaded(pin) && s.getBlockState(pin).is(ModBlocks.STORM_PYLON);
            return wire == null || s.isLoaded(wire) && s.getBlockEntity(wire) instanceof PylonEntity p && p.isLinked();
        }
    }
    private Call called, answering;
    private int callReady, callWait;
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
        return Monster.createMonsterAttributes().add(Attributes.MAX_HEALTH, BossConfig.BASE_HEALTH)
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
        b.define(YAW, 0F);
        b.define(SUPPORT, Float.NEGATIVE_INFINITY);
        b.define(FOOTING, BlockPos.ZERO);
        b.define(WATCH, -1);
        b.define(MOUNT_PRIORITY, -1);
        b.define(PARTS_ACTIVE, false);
        b.define(REMAINS, -1);
        b.define(LANDING, "");
        b.define(ASCENDED, false);
        b.define(ENGAGED, false);
        b.define(LAST_STAND, false);
        b.define(STORM_CENTER, BlockPos.ZERO);
        b.define(ARRIVAL, -1L);
        b.define(IMPACT, 0);
        b.define(REVERSE_SWEEP, false);
        b.define(LOW_PASS, false);
    }

    BlockPos combatAltar() {
        return ritual.remaining == 0 && quarry != null ? altarPos : null;
    }

    BlockPos sanctumAltar(ServerLevel level) {
        return altarPos != null && level.isLoaded(altarPos)
                && level.getBlockEntity(altarPos) instanceof AltarEntity altar && altar.hasCourt(level)
                ? altarPos : null;
    }

    boolean supportsCourt(int x, int y, int z, boolean impact) {
        return altarPos != null && CloudseaSanctum.loadBearing(x - altarPos.getX(), y - altarPos.getY(),
                z - altarPos.getZ(), impact);
    }

    /** Configures standard vs. Ascended Eclipse encounter scaling and optional Altar link. */
    public void configureEncounter(boolean ascended, BlockPos altar) {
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

    // Vanilla clamps the computed attribute to 1024. Its synced base still carries
    // the full encounter budget, including party scaling, on both logical sides.
    @Override
    public double getAttributeValue(net.minecraft.core.Holder<Attribute> key) {
        double value = super.getAttributeValue(key);
        return key == Attributes.MAX_HEALTH && value == 1024
                ? max(value, getAttributeBaseValue(key)) : value;
    }

    private void applyEncounterScaling(int partyCount) {
        BossConfig config = BossConfig.get();
        boolean ascended = isAscended();
        if (partyCount <= scaledParty && scaledConfig == config && scaledAscended == ascended)
            return;
        scaledConfig = config;
        scaledAscended = ascended;
        scaledParty = max(scaledParty, partyCount);
        float targetMax = config.scaledMaxHealth(BossConfig.BASE_HEALTH, scaledParty, ascended);
        var attr = getAttribute(Attributes.MAX_HEALTH);
        if (attr != null && abs(attr.getBaseValue() - targetMax) > 0.5) {
            boolean locked = warded();
            float ratio = clamp(getHealth() / getMaxHealth(), 0F, 1F);
            attr.setBaseValue(targetMax);
            setHealth(getMaxHealth() * (locked ? Battle.WARD_FRACTION : ratio));
        }
    }

    private int stanceThreshold() {
        return BossConfig.get().scaledStanceThreshold(scaledParty, isAscended());
    }

    void emitCue(int kind, Vec3 worldPos) {
        // Entity data sends only the last value per tick. Keep the most important impact and its position together.
        long now = level().getGameTime();
        if (lastCueTime == now
                && Presentation.cuePriority(kind) < Presentation.cuePriority(Presentation.cueKind(cuePacked())))
            return;
        lastCueTime = now;
        Vec3 rel = worldPos == null ? Vec3.ZERO : worldPos.subtract(position());
        sync.cue = new CombatFrame.Cue(Presentation.packCue(++cueSeq, kind), rel);
    }

    public void face(float yaw) {
        entityData.set(YAW, yaw);
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    public Flight flight;

    public int remainsId() {
        return entityData.get(REMAINS);
    }

    public String landingData() {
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

    // A temporary bridge can disappear before the spine settles. Coast back
    // over the permanent court, choosing the nearer tangent for the neck.
    private void planReturn(ServerLevel s) {
        if (sanctumAltar(s) == null)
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
            double dist = player.position().subtract(center).horizontalDistanceSqr();
            if (dist < nearest && player.isAlive() && !player.isSpectator()) {
                nearest = dist;
                witness = player.position();
            }
        }
        lastGlide = CourtLanding.RETURN.find(this, s, altarPos, center.add(radial), witness, center.y);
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
        // A low kill can touch down before the neck has aligned with its
        // landing arc. Finish the same gradual turn as the shoulders settle.
        if (lastGlide != null && deathTime <= 50)
            face(heading() + clamp(Mth.wrapDegrees(bankYaw - heading()), -7f, 7f));
        if (!deathImpact || remainsId() == 0 && (steering.velocity.y < 0 || deathTime % 6 == 0)) {
            double drop = max(-2.1, steering.velocity.y * .95 - .13);
            double bed = CourtLanding.landingBed(this, s);
            boolean coast = false;
            Vec3 drift = steering.velocity.horizontal().scale(.88);
            if (!deathImpact && lastGlide != null && deathTime <= 50) {
                Vec3 delta = lastGlide.subtract(position()).horizontal();
                double distance = delta.length();
                drift = delta.scale(min(.34, 1.45 / max(.01, distance)));
                if (distance > .65) {
                    // Keep enough altitude to clear broken parapets. Vanilla
                    // collision still stops the head on player-built walls.
                    double clearance = min(7, .67 * (distance - .65));
                    if (horizontalCollision)
                        clearance = 10;
                    drop = max(drop, min(.78, lastGlide.y + clearance - getY()));
                    coast = true;
                }
            }
            if (!coast && bed < support() - .01)
                entityData.set(SUPPORT, (float) bed);
            steering.velocity = drift.add(0, max(drop, min(0, bed - getY())), 0);
            move(MoverType.SELF, steering.velocity);
            if (!coast && (getY() <= bed + .02 || verticalCollision && drop < 0)) {
                steering.velocity = Vec3.ZERO;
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
                if (s.getGameTime() % 30 == 0 && (altarPos == null || !RuinCourt.active(s, altarPos, getUUID())))
                    StormSignal.broadcast(s, altarPos == null ? blockPosition() : altarPos);
            } else {
                discardParts();
                if (deathTime > 0 && !isRemoved())
                    descend(s);
            }
            sync.publish(this);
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

    public float heading() {
        return entityData.get(YAW);
    }

    float heading(float partial) {
        if (!headingInit)
            return heading();
        float delta = (float) IEEEremainder(renderCurHeading - renderPrevHeading, 360F);
        return renderPrevHeading + delta * clamp(partial, 0F, 1F);
    }

    public int casting() {
        return sync.cast;
    }

    @Override
    public void startSeenByPlayer(ServerPlayer p) {
        super.startSeenByPlayer(p);
        sync.resync();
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
        if (level() instanceof ServerLevel s)
            ritual.melt(s);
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
            int age = arrivalAge();
            if (age >= 0) {
                setPos(Vec3.atCenterOf(altarPos).add(Descent.path(age, heading())));
                setDeltaMovement(Vec3.ZERO);
                return;
            }
            steering.guardFlight(s, altarPos, executor.heavyFrame);
            // Vanilla collision must see the cleared leading edge on this very tick.
            if (ritual.remaining == 0)
                terrain.breach(s, this, steering.velocity, executor.heavyFrame);
            setDeltaMovement(steering.velocity);
            move(MoverType.SELF, steering.velocity);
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
        loot.save(v);
        v.putInt("Turn", turn);
        v.putInt("CloudPhase", phase);
        v.putBoolean("Awakened", introduced);
        v.putBoolean("ShapedArena", terrain.shapedArena);
        v.putBoolean("StormOffered", stormOffered);
        v.putInt("StormCooldown", stormCooldown);
        v.putInt("DuelBeat", duelBeat);
        v.putBoolean("LastStand", lastStand());
        v.putBoolean("FinalClimb", climbUsed);
        v.putBoolean("LureTaught", chain.taughtLure());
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
        loot.load(v);
        // /summon can deserialize before it applies the requested position.
        // Only restore an explicit nest. Otherwise initialize it on first AI tick.
        double nx = v.getDoubleOr("NestX", Double.NaN), ny = v.getDoubleOr("NestY", Double.NaN),
                nz = v.getDoubleOr("NestZ", Double.NaN);
        home = Double.isFinite(nx) && Double.isFinite(ny) && Double.isFinite(nz) ? new Vec3(nx, ny, nz) : null;
        float f = v.getFloatOr("FacingCloud", getYRot());
        face(f);
        sync.yaw = f;
        turn = v.getIntOr("Turn", 0);
        phase = clamp(v.getIntOr("CloudPhase", 1), 1, 3);
        sync.phase = phase;
        introduced = v.getBooleanOr("Awakened", turn > 0);
        terrain.shapedArena = v.getBooleanOr("ShapedArena", false);
        stormOffered = v.getBooleanOr("StormOffered", terrain.shapedArena);
        stormCooldown = clamp(v.getIntOr("StormCooldown", 0), 0, Battle.STORM_INTERVAL);
        duelBeat = max(0, v.getIntOr("DuelBeat", 0));
        entityData.set(LAST_STAND, v.getBooleanOr("LastStand", false));
        climbUsed = v.getBooleanOr("FinalClimb", false);
        chain.taughtLure(v.getBooleanOr("LureTaught", false));
        sync.horns = v.getIntOr("Severed", 0) & CombatMechanics.BOTH_HORNS;
        thunderHits = clamp(v.getIntOr("ThunderHits", 0), 0, CombatMechanics.HORN_HITS);
        galeHits = clamp(v.getIntOr("GaleHits", 0), 0, CombatMechanics.HORN_HITS);
        bonusHornDropped = v.getBooleanOr("HornReward", false);
        if (getHealth() <= 0) {
            if (v.getBooleanOr("BodyPlaced", false)) {
                deathTime = Presentation.DEATH_TICKS - 1;
            } else if (v.getBooleanOr("LeaveRemains", false)) {
                entityData.set(REMAINS, 0);
                sync.posture = 2;
                entityData.set(SUPPORT, v.getFloatOr("FallenFloor", (float) getY()));
                entityData.set(LANDING, v.getStringOr("Landing", ""));
                deathImpact = v.getBooleanOr("FallenImpact", false);
            }
        }
        entityData.set(ASCENDED, v.getBooleanOr("Ascended", false));
        scaledParty = max(1, v.getIntOr("ScaledParty", 1));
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
            if (src.getEntity() instanceof ServerPlayer player)
                loot.credit(player.getUUID());
            loot.award(level, this, broken > 0);
        }
    }

    boolean isHostileLiving(Entity e) {
        if (!(e instanceof LivingEntity le) || !le.isAlive() || le.isRemoved() || le.isSpectator()
                || !le.isAttackable())
            return false;
        if (le instanceof WhiteDragon || le instanceof StormWispEntity || le instanceof FrostSentinel || le instanceof ArmorStand
                || Setsu.isMaiden(le))
            return false;
        return !(le instanceof Player p && p.isCreative());
    }

    boolean validTarget(LivingEntity e) {
        if (home == null || e.level() != level() || !isHostileLiving(e))
            return false;
        if (!(e instanceof Player) && e.getType() != EntityTypes.VILLAGER && e.getType().getCategory() != MobCategory.MONSTER)
            return false;
        return StrikeZone.horizontalSq(home, e.position()) < HOME_RANGE * HOME_RANGE
                && StrikeZone.horizontalSq(position(), e.position()) < TRACK_RANGE * TRACK_RANGE
                && abs(e.getY() - getY()) < TRACK_RANGE;
    }

    LivingEntity currentTarget(ServerLevel level) {
        if (quarry == null)
            return null;
        Entity e = level.getEntity(quarry);
        return e instanceof LivingEntity le && validTarget(le) ? le : null;
    }

    @Override
    protected void actuallyHurt(ServerLevel level, DamageSource source, float amount) {
        float before = getHealth();
        super.actuallyHurt(level, source, amount);
        float hp = min(before, Battle.wardHealth(getHealth(), getMaxHealth(), lastStand(), duelBeat));
        if (hp > getHealth() && !source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)) {
            setHealth(hp);
            if (before > hp)
                barPhase = -1;
        }
        if (broken > 0 && isAlive() && !lastStand() && before > getHealth()) {
            breakLoss += before - getHealth();
            if (CombatMechanics.repulse(breakLoss, getMaxHealth()))
                repulse(level);
        }
        if (before > getHealth() && source.getEntity() instanceof ServerPlayer player) {
            loot.credit(player.getUUID());
            if (player.getUUID().equals(quarry))
                chain.director.hit(source.is(DamageTypeTags.IS_PROJECTILE), rangeTo(player) <= 7);
        }
    }

    @Override
    public boolean hurtServer(ServerLevel world, DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker instanceof ServerPlayer rider && source.getDirectEntity() == rider
                && exchanges.spineRide(rider.getUUID()) != null)
            return false; // The new swing at the skull is settled exactly once by followSpine.
        if (attacker == this || (attacker instanceof DragonPart dp && dp.isPartOf(this)))
            return false;
        float before = getHealth();
        // Unlocated damage (including area hits) has no precision bonus.
        float armor = CombatMechanics.armorMultiplier(phase, false, false);
        float multiplier = source.is(DamageTypeTags.IS_PROJECTILE)
                || CombatMechanics.braceForDuel(phase, lastStand(), broken, getHealth() / getMaxHealth()) ? 1F
                : CombatMechanics.hitMultiplier(false, false, attack.opening(), false);
        float damage = amount * .60F * armor * multiplier;
        boolean took = super.hurtServer(world, source, damage);
        if (took) {
            incoming += max(0, before - getHealth());
            updateBarProgress();
        }
        if (took && isHostileLiving(attacker) && isAlive()) {
            lastAttackerId = attacker.getUUID();
            lastAttackedTick = tickCount;
            if (broken == 0 && tickCount >= recoilUntil) {
                stance += round(min(22, (before - getHealth()) / armor * (attack.stage() == AttackCycle.Stage.WINDUP ? 1.55F : 0.92F)) * attack.opening().pressure);
                lastStancePressureTick = tickCount;
                if (stance >= stanceThreshold() && ritual.remaining == 0)
                    shatter(world, attacker);
            }
        }
        return took;
    }

    Vec3 pupilPosition(int side) {
        return serverFlight.worldEye(position(), side);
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
            player.sendOverlayMessage(Component.translatable(thunder ? "combat.jixue.left_crack" : "combat.jixue.right_crack",
                    hits, CombatMechanics.HORN_HITS));
            return;
        }
        sync.horns = mask | horn;
        resonate(world);
        soundAt(world, at, BossSounds.HORN_BREAK, 1.25F, 1F);
        world.sendParticles(BLUE_ICE_SHARD, at.x, at.y + .6, at.z, 26, .5, .45, .5, .14);
        world.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + .6, at.z, 18, .36, .4, .36, .17);
        if (execution && lastStand())
            return;
        Component message = Component.translatable(thunder ? "combat.jixue.left_broken" : "combat.jixue.right_broken");
        for (ServerPlayer watcher : bar.getPlayers())
            watcher.sendOverlayMessage(message);
    }

    boolean hurtPart(ServerLevel world, DragonPart part, DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker instanceof ServerPlayer rider && source.getDirectEntity() == rider
                && exchanges.spineRide(rider.getUUID()) != null)
            return false; // The new swing at the skull is settled exactly once by followSpine.
        if (attacker == this || (attacker instanceof DragonPart dp && dp.isPartOf(this)))
            return false;
        Flight.PartSpec spec = part.spec();
        var hit = DragonDamage.resolve(this, serverFlight, part, source, amount, phase, broken,
                attack.opening(), meleeEyeHit);
        Vec3 eye = hit.eye();
        boolean projectile = hit.projectile(), plungeCrit = hit.plungeCrit();
        float armor = hit.armor();
        boolean hornStrike = attacker instanceof ServerPlayer && part.isWeakpoint()
                && (eye != null || (broken > 0 || vulnerableRest()) && hit.damage() / armor >= 3)
                && !source.is(DamageTypeTags.IS_EXPLOSION) && serverFlight != null && serverFlight.hasPose()
                && severedHorns() != CombatMechanics.BOTH_HORNS;
        // Crossing 14% only raises the ward. A new, accepted head strike
        // must meet the server's reach and sight checks while it is open.
        boolean breach = warded() && part.isWeakpoint() && attack.canStrikeWard(amount)
                && !exchanges.hasRiders() && attacker instanceof ServerPlayer player
                && !player.isPassenger() && valid(player) && DragonDamage.directMelee(source, player)
                && DragonDamage.aimedAt(world, player, part);
        float before = getHealth();
        boolean took = super.hurtServer(world, source, hit.damage());
        if (!took)
            return false;
        if (breach && warded()) {
            loot.credit(attacker.getUUID());
            breakWard(world, Breach.STRIKE);
            return true;
        }
        float dealt = max(0F, before - getHealth());
        if (eye != null && !projectile && broken > 0 && dealt > 0)
            meleeEyeHit = true;
        incoming += dealt;
        updateBarProgress();
        Vec3 hitPos = eye != null ? eye : part.center();
        if (dealt > 0 && isAlive() && spec.link() > 0) {
            Entity direct = source.getDirectEntity();
            Vec3 direction = projectile && direct != null ? direct.getDeltaMovement()
                    : attacker != null ? hitPos.subtract(attacker.getEyePosition()) : new Vec3(0, -.5, 0);
            entityData.set(IMPACT, SpineImpact.pack(entityData.get(IMPACT), part.slot(), direction, dealt));
        }
        if (isAlive() && hornStrike && attacker instanceof ServerPlayer sp && dealt > 0
                && (eye != null || dealt / armor >= 3))
            chipHorn(world, sp, eye != null ? eye : sp.getEyePosition(), false);
        if (isHostileLiving(attacker) && isAlive()) {
            lastAttackerId = attacker.getUUID();
            lastAttackedTick = tickCount;
            if (broken == 0 && tickCount >= recoilUntil) {
                // Final-phase scales protect health without locking out stance breaks or counters.
                float pressure = dealt / armor;
                float rawStance = round(pressure * (attack.stage() == AttackCycle.Stage.WINDUP ? 1.55F : 0.92F)) * spec.stanceScale();
                float gain = clamp(rawStance, 1F, 22F) * attack.opening().pressure;
                if (tickCount != lastStanceTick || !attacker.getUUID().equals(lastStanceAttacker)) {
                    lastStanceTick = tickCount;
                    lastStanceAttacker = attacker.getUUID();
                    lastStanceGain = 0F;
                }
                if (gain > lastStanceGain) {
                    stance += round(gain - lastStanceGain);
                    lastStanceGain = gain;
                }
                lastStancePressureTick = tickCount;
                if (part.isWeakpoint() && pressure >= 3 && DragonDamage.directMelee(source, attacker)
                        && attacker.getUUID().equals(quarry))
                    meleePressureUntil = tickCount + CombatMechanics.meleePressureTicks(phase);
                if (plungeCrit)
                    stance += round(CombatMechanics.PLUNGE_BONUS_STANCE * attack.opening().pressure);
                if (attack.stage() == AttackCycle.Stage.ACTIVE
                        && Battle.breaksReturn(attack.move(), clock(), part.isWeakpoint(), pressure)) {
                    stance = stanceThreshold();
                }
                if (attack.tryDisrupt(part.isWeakpoint(), pressure)) {
                    if (attacker instanceof ServerPlayer)
                        attack.credit(attacker.getId());
                    stance += CombatMechanics.PEARL_DISRUPT_STANCE;
                    sync.flash = 20;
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
                if (stance >= stanceThreshold() && ritual.remaining == 0)
                    shatter(world, attacker);
            }
        }
        hit.effects(this, world, part, dealt, broken, vulnerableRest());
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

    public int cutChannels() { return sync.cut; }
    public int cloudState() { return sync.clouds; }

    public boolean canCall() { return (sync.options & CAN_CALL) != 0; }
    public boolean hasCall() { return (sync.options & CALLED) != 0; }
    public boolean canMount() { return (sync.options & CAN_MOUNT) != 0; }
    public boolean canMount(Player viewer) {
        int priority = entityData.get(MOUNT_PRIORITY);
        return canMount() && (priority < 0 || viewer != null && viewer.getId() == priority);
    }
    public boolean canVault() { return canMount() && !lastStand() && staggerTicks() == 0; }
    public boolean underDome() { return inRite() && visualPhase() >= 2; }
    public boolean inRite() { return (sync.options & IN_RITE) != 0; }
    public boolean sealReady() { return (sync.options & SEAL_READY) != 0; }
    public boolean carryingRider() { return (sync.options & RIDING) != 0; }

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
            exchanges.vary(p.getUUID());
            arrow.discard();
            LightningBeam.send(s, to, getEyePosition());
            soundAt(s, p.position(), ICE_CRACK, 1.1f, .66f);
            if (cut) {
                double a = StormBanks.STEP * sky.spoke(tile / StormBanks.STEPS);
                pierceEye(s, stormEye, p, maneuvers.launch.add(sin(a) * 10, 0, cos(a) * 10), true);
            } else {
                resonate(s);
                p.sendOverlayMessage(Component.translatable("combat.jixue.cloud", StormBanks.stored(clouds.state())));
            }
            onWispBacklash(s, p, 9F, 14);
            if (!isAlive() || attack.move() != Move.ECLIPSE && eclipse)
                break;
        }
        cloudArrows.clear();
    }

    boolean suppressThunder(int age) {
        if (!clouds.suppress(age, severedHorns()))
            return false;
        maneuvers.clearMarks();
        return true;
    }

    private void updateEye(ServerLevel s) {
        if (attack.move() != Move.ECLIPSE || !Battle.eyeOpen(clock())) {
            closeEye();
            return;
        }
        if (stormEye != null && !stormEye.isRemoved())
            return;
        var eye = ModEntities.STORM_EYE.create(s, EntitySpawnReason.TRIGGERED);
        if (eye == null)
            return;
        eye.dragon = this;
        eye.snapTo(maneuvers.launch.x, maneuvers.ground + Battle.EYE_HEIGHT - .5 * eye.getBbHeight(), maneuvers.launch.z, 0, 0);
        if (!s.isLoaded(eye.blockPosition()) || !s.addFreshEntity(eye))
            return;
        stormEye = eye;
        nextEyeHit = tickCount;
        for (ServerPlayer p : nearbyPlayers)
            p.sendOverlayMessage(Component.translatable("combat.jixue.eye"));
    }

    boolean pierceEye(ServerLevel s, StormEye eye, ServerPlayer p, Vec3 source, boolean shot) {
        if (eye == null || eye != stormEye || eye.isRemoved() || !isAlive() || p.isSpectator() || !p.isAlive()
                || p.level() != s || attack.move() != Move.ECLIPSE || !Battle.eyeOpen(clock()) || tickCount < nextEyeHit)
            return false;
        exchanges.vary(p.getUUID());
        nextEyeHit = tickCount + 8;
        int before = cutChannels();
        int cut = Battle.cutChannel(before, source.x - maneuvers.launch.x, source.z - maneuvers.launch.z);
        sync.cut = cut;
        loot.credit(p.getUUID());
        Vec3 pupil = eye.getBoundingBox().getCenter();
        int ray = Integer.numberOfTrailingZeros(cut ^ before);
        double a = Battle.ray(ray, false);
        for (int side = -1; side <= 1; side += 2) {
            Vec3 end = new Vec3(maneuvers.launch.x + side * sin(a) * 12, maneuvers.ground + .2, maneuvers.launch.z + side * cos(a) * 12);
            LightningBeam.send(s, pupil, end);
            s.sendParticles(ParticleTypes.END_ROD, end.x, end.y, end.z, 12, .6, .4, .6, .08);
        }
        soundAt(s, p.position(), ICE_CRACK, 1.1f, .8f + Integer.bitCount(cut) * .23f);
        if (shot)
            resonate(s);
        boolean breach = warded() && shot;
        if (cut == Battle.ALL_CHANNELS || breach) {
            LightningBeam.send(s, pupil, getEyePosition());
            shatter(s, p);
            if (breach)
                breakWard(s, Breach.SHOT);
            else
                p.sendOverlayMessage(Component.translatable("combat.jixue.blind"));
        } else {
            p.sendOverlayMessage(Component.translatable("combat.jixue.cut", Integer.bitCount(cut)));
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
            steering.velocity = steering.velocity.add(push.x * 0.25, max(0.0, push.y * 0.30), push.z * 0.25);
        }
        ensureParts(s);
        updateEye(s);
        for (int i = 0; i < Flight.PART_COUNT; i++) {
            if (parts[i] != null && !parts[i].isRemoved()) {
                parts[i].syncToCenter(serverFlight.partCenter(position(), i));
            }
        }
        boolean fighting = quarry != null && ritual.remaining == 0 && !isNoAi();
        if (broken > 0 && !crashPending && tickCount % 4 == 0) {
            for (int side = -1; side <= 1; side += 2) {
                dot(s, pupilPosition(side), ParticleTypes.END_ROD);
            }
        }
        if (fighting) {
            if (executor.impactPending) {
                // Never excavate remote ground if a protected roof stopped the dive.
                if (abs(getY() - maneuvers.ground) < 3.8 && position().subtract(maneuvers.launch).horizontalDistance() < 3.5)
                    impact = new Vec3(maneuvers.launch.x, maneuvers.ground, maneuvers.launch.z);
                executor.impactPending = false;
            }
            if (crashPending && maneuvers.goal != null && (getY() <= maneuvers.goal.y + .45
                    || verticalCollision && steering.velocity.y < 0 && getY() <= maneuvers.goal.y + 3)) {
                // The broad body can touch a parapet before the center reaches the predicted floor.
                impact = new Vec3(getX(), max(maneuvers.goal.y - .35, getY() - .65), getZ());
                crashPending = false;
                attack.touchDown();
                emitCue(Presentation.CRASH, impact);
                soundAt(s, impact, DragonVoice.SLAM, .72F, .86F);
                s.sendParticles(ICE_PILLAR, impact.x, impact.y + .2, impact.z, 24, 1.6, .2, 1.6, .16);
                s.sendParticles(BLUE_ICE_SHARD, impact.x, impact.y + .4, impact.z, 28, 1.8, .5, 1.8, .18);
                s.sendParticles(ParticleTypes.SMALL_GUST, impact.x, impact.y + .8, impact.z, 3, 1.0, .2, 1.0, .04);
            }
        }
        int eclipseTick = fighting && attack.move() == Move.ECLIPSE
                && attack.stage() == AttackCycle.Stage.ACTIVE ? clock() - Battle.SLAM : -1;
        if (ritual.remaining == 0)
            terrain.tick(s, this, parts, executor.heavyFrame, fighting ? impact : null, eclipseTick);
        if (fighting && !lastStand() && phase >= 2 && (tickCount & 3) == 0 && steering.velocity.horizontalDistanceSqr() > .12)
            terrain.frostWake(s, this);
        contacts.resolve(s, serverFlight, parts);
    }

    @Override
    public boolean clearMovingSpine(org.joml.Vector3f[] next, org.joml.Vector3f[] previous,
            org.joml.Vector3f travel) {
        return ritual.remaining == 0 && level() instanceof ServerLevel s && terrain.clearSpine(s, this, position(), next, previous, travel);
    }

    @Override
    public void die(DamageSource source) {
        discardParts();
        if (level() instanceof ServerLevel s && isAliveOrDying()) {
            ritual.melt(s);
            if (!Float.isFinite(support()))
                entityData.set(SUPPORT, (float) steering.terrainTop(s, getX(), getZ(), getY()));
            steering.velocity = steering.velocity.horizontal().scale(.82).add(0, min(.15, steering.velocity.y), 0);
            sync.cast = 0;
            watch(-1);
            sync.posture = 2;
            setFooting(BlockPos.ZERO);
            sync.flash = 0;
            sync.contact = 0;
            entityData.set(ENGAGED, false);
            emitCue(Presentation.FALLING, getEyePosition());
            s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 22, 2.4, 1.5, 2.4, .13);
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getEyeY(), getZ(), 40, 2.6, 2.2, 2.6, .16);
            bar.setProgress(0);
            for (var py : ModBlocks.nearbyPylons(s, position(), 56.0))
                py.fadeOut(s, 14);
            boolean noHit = !anyPlayerDamaged && battleTicks > 60;
            if (altarPos != null && s.isLoaded(altarPos)
                    && s.getBlockEntity(altarPos) instanceof AltarEntity altar) {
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
    public void onOrbRicochetHit(ServerLevel level, ServerPlayer player, float damage, Vec3 hitPos) {
        if (!isAlive())
            return;
        super.hurtServer(level, damageSources().playerAttack(player), damage);
        updateBarProgress();
        if (broken > 0)
            return;
        stance += 18;
        lastStancePressureTick = tickCount;
        if (attack.tryDisrupt(true, damage)) {
            attack.credit(player.getId());
            stance += CombatMechanics.PEARL_DISRUPT_STANCE;
            emitCue(Presentation.ORB_BREAK, hitPos);
            Advancements.grant(player, "pearl_disrupt");
        }
        if (stance >= stanceThreshold() && ritual.remaining == 0 && broken == 0)
            shatter(level, player);
    }

    /** Called when a player shatters or deflects a Storm Wisp in Ascended Eclipse mode. */
    void onWispBacklash(ServerLevel level, ServerPlayer player, float damage, int stanceGain) {
        if (!isAlive())
            return;
        var src = player != null ? damageSources().playerAttack(player) : damageSources().lightningBolt();
        super.hurtServer(level, src, damage);
        updateBarProgress();
        if (broken == 0) {
            stance += stanceGain;
            lastStancePressureTick = tickCount;
        }
        sync.flash = 16;
        emitCue(Presentation.ORB_BREAK, getEyePosition());
        if (stance >= stanceThreshold() && ritual.remaining == 0 && broken == 0)
            shatter(level, player);
    }

    private boolean vulnerableRest() {
        return attack.opening() != Battle.Opening.NONE;
    }

    boolean closeRecovery() {
        return attack.closeRecovery() || lastStand() && attack.opening() == Battle.Opening.MAJOR;
    }

    boolean boardingOpen(ServerPlayer player) {
        return boardingOpen() && attack.canBoard(player.getId());
    }

    private boolean boardingOpen() {
        return ritual.remaining == 0 && attack.canBoard() && !exchanges.hasRiders() && (!lastStand() || duelBeat > 0);
    }

    void commitRide(ServerPlayer p) {
        attack.board();
        exchanges.vary(p.getUUID());
    }

    /** Attempts to mount the dragon's moving 16-part spine for a Horn Sever Execution (乘风登龙). */
    public boolean tryMountSpine(ServerPlayer player, int slot) {
        if (!isAlive() || home == null || !valid(player) || slot < 0 || slot >= parts.length || parts[slot] == null
                || parts[slot].isRemoved() || parts[slot].getBoundingBox().distanceToSqr(player.getEyePosition())
                        > pow(player.entityInteractionRange() + .5, 2))
            return false;
        if (!boardingOpen(player) || player.isPassenger() || !exchanges.startSpineRide(player.getUUID(), slot))
            return false;
        commitRide(player);
        if (lastStand() && !climbUsed) {
            climbUsed = true;
            riding.startClimb(new Vec3(player.getX(), max(support(), maneuvers.ground), player.getZ()));
        }
        riding.instructRider(player);
        playSound(SoundEvents.BREEZE_SLIDE, 1.0F, 1.35F);
        return true;
    }

    private boolean isAliveOrDying() {
        return deathTime == 0 && !isRemoved();
    }

    private void say(String line) {
        for (ServerPlayer p : bar.getPlayers())
            p.sendOverlayMessage(Component.translatable(line));
    }

    public static String phaseTitle(int phase) {
        return TITLES[phase];
    }

    private String phaseLabel() {
        return lastStand() ? "combat.jixue.duel" : warded() ? "hud.jixue.ward" : TITLES[phase];
    }

    public Component description() {
        Move cast = attack.move();
        String move = cast == null ? (vulnerableRest() ? "combat.jixue.recover" : "combat.jixue.cruise") : cast.title;
        return Component.translatable("combat.jixue.status", Component.translatable(phaseLabel()),
                round(getHealth()), round(getMaxHealth()), turn, Component.translatable(move));
    }

    private Vec3 fallGoal(ServerLevel s) {
        Vec3 landing = position().add(PursuitPath.drift(steering.velocity).scale(sqrt(bodyScale())));
        if (quarry != null && s.getEntity(quarry) instanceof LivingEntity foe && foe.isAlive()) {
            landing = PursuitPath.fallTarget(landing, foe.position(), heading(), bodyScale());
            if (altarPos != null) {
                Vec3 clear = CourtLanding.FALL.find(this, s, altarPos, landing, foe.position(), altarPos.getY() + .52);
                if (clear != null)
                    return clear;
            }
        }
        double floorY = max(support(), steering.terrainTop(s, landing.x, landing.z, getY()));
        return new Vec3(landing.x, floorY + .52, landing.z);
    }

    private void repulse(ServerLevel s) {
        cancelSequence();
        recoilUntil = tickCount + 22;
        attack.delay(22);
        stance = sync.stagger = 0;
        sync.flash = 22;
        steering.velocity = steering.velocity.horizontal().scale(.3).add(0, 1.24, 0);
        playSound(DragonVoice.CHALLENGE, 1.5F, .82F);
        emitCue(Presentation.ROAR_BLAST, position());
        FrostPattern.emit(s, Shape.ROAR, position(), 10);
        s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), getEyeY(), getZ(), 100, 3, 1, 3, .38);
        for (ServerPlayer p : nearbyPlayers) {
            if (!valid(p))
                continue;
            if (exchanges.spineRide(p.getUUID()) != null)
                riding.dismount(p, false);
            if (distanceToSqr(p) > 12 * 12)
                continue;
            Vec3 out = p.position().subtract(position()).horizontal();
            if (out.lengthSqr() < .01)
                out = Vec3.directionFromRotation(0, heading());
            if (p.hurtServer(s, damageSources().mobAttack(this), 4))
                anyPlayerDamaged = true;
            contacts.record(p);
            p.setDeltaMovement(out.normalize().scale(1.65).add(0, .58, 0));
            p.syncVelocity = true;
            p.sendOverlayMessage(Component.translatable("combat.jixue.repulse"));
        }
    }

    private void shatter(ServerLevel s) {
        shatter(s, null);
    }

    private void shatter(ServerLevel s, Entity source) {
        shatter(s, Presentation.STAGGER_DURATION, source);
    }

    private void shatter(ServerLevel s, int duration, Entity source) {
        if (!isAlive() || tickCount < recoilUntil || broken > 0 || ritual.remaining > 0)
            return;
        if (awaitingDuelPass()) {
            stance = min(stance, stanceThreshold() - 1);
            return;
        }
        // A stagger earned in this opening upgrades the same opportunity.
        boolean spent = attack.resting() && attack.boarded() || exchanges.hasRiders();
        int creator = attack.move() != null ? attack.creator() : attack.priority();
        cancelSequence();
        attack.credit(creator);
        if (source instanceof ServerPlayer)
            attack.credit(source.getId());
        breakLoss = 0;
        meleePressureUntil = 0;
        broken = duration;
        meleeEyeHit = false;
        attack.beginFall(broken);
        if (spent)
            attack.board();
        attack.delay(lastStand() ? 5 : 16);
        crashPending = true;
        leavingTether = tetherReady <= tickCount + broken;
        stance = 0;
        sync.cast = 0;
        sync.flash = 32;
        // Interrupt the attack immediately, but let the head carry momentum into the fall.
        maneuvers.goal = fallGoal(s);
        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getEyeY(), getZ(), 52, 1.2, 1.1, 1.2, .18);
        s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY(), getZ(), 10, 1.0, .8, 1.0, .09);
        s.sendParticles(FROST_SPARK, getX(), getEyeY(), getZ(), 18, 1.1, .9, 1.1, .10);
        playSound(DragonVoice.SHATTER, 1F, 1F);
        soundAt(s, getEyePosition(), SoundEvents.WARDEN_SONIC_BOOM, .52F, .64F);
        soundAt(s, getEyePosition(), ICE_CRACK, 1.35F, .58F);
        emitCue(Presentation.SHATTER, getEyePosition());
        say("combat.jixue.respect");
    }

    private boolean deflect(ServerLevel s, ServerPlayer p) {
        ItemStack use = p.getUseItem();
        boolean isMirror = use.is(ModItems.MIRROR_AEGIS);
        if (!Charms.parry(p, this, isMirror ? 10 : 8))
            return false;
        if (awaitingDuelPass() && attack.move() == Move.DASH)
            duelBeat = 1; // The successful counter itself can deal the killing blow.
        CombatMechanics.ParryOutcome outcome = exchanges.recordParry(p.getUUID(), tickCount);
        parryCount++;
        loot.credit(p.getUUID());
        if (isMirror)
            MirrorAegisItem.addCharge(use, 45);
        soundAt(s, p.position(), outcome.chained() ? BossSounds.DOUBLE_PARRY : BossSounds.PARRY_CLANG, 1F, 1F);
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
        sync.flash = outcome.chained() ? 22 : 17;
        emitCue(Presentation.PARRY, pos);
        return true;
    }

    private void updateBarProgress() {
        bar.setProgress(clamp(getHealth() / getMaxHealth(), 0F, 1F));
    }

    private void tickTimers() {
        if (stormCooldown > 0)
            stormCooldown--;
        if (flash() > 0)
            sync.flash = flash() - 1;
        if (contact() > 0)
            sync.contact = contact() - 1;
        if (broken > 0 && !attack.falling())
            broken--;
        if (attack.echo() > 0) {
            sync.clock = clock() + 1;
            attack.advanceEcho();
            if (attack.echo() == 0)
                sync.cast = 0;
        }
    }

    private void hud(ServerLevel s) {
        if (tickCount % 10 == 1) {
            for (ServerPlayer p : s.players()) {
                if (distanceToSqr(p) < 84 * 84)
                    bar.addPlayer(p);
                else
                    bar.removePlayer(p);
            }
        }
        updateBarProgress();
        // Sync changes of availability only, never a per-tick cooldown.
        int options = called != null ? CALLED : tickCount >= callReady && !lastStand() ? CAN_CALL : 0;
        if (ritual.remaining > 0)
            options |= IN_RITE;
        else if (boardingOpen())
            options |= CAN_MOUNT;
        if (exchanges.hasRiders())
            options |= RIDING;
        if (!lastStand() && altarPos != null && ritual.remaining == 0 && broken == 0 && tickCount >= tetherReady
                && CombatMechanics.sealWindow(attack.move()) && RuinCourt.active(s, altarPos, getUUID()))
            options |= SEAL_READY;
        int priority = attack.priority();
        if (priority >= 0 && (!(s.getEntity(priority) instanceof ServerPlayer first) || !valid(first)))
            attack.releasePriority();
        entityData.set(MOUNT_PRIORITY, (options & CAN_MOUNT) == 0 ? -1 : attack.priority());
        sync.options = options;
        sync.clouds = clouds.state();
        int pState = ritual.remaining > 0 && (!ritual.entering() || ritual.remaining <= (arrivalAge() >= 0 ? Descent.END - Descent.ROAR : 42)) ? Flight.ROARING : broken > 0 ? 2
                : vulnerableRest() && !riding.climbing() ? 1 : 0;
        sync.posture = pState;
        entityData.set(LOW_PASS, answeringLowPass() && (attack.move() == Move.DASH && attack.clock() >= -10
                || pState == 1 && attack.last() == Move.DASH && !attack.lastHit()));
        int clampedStance = clamp(round(stance * 100F / max(1, stanceThreshold())), 0, 100);
        sync.stance = clampedStance;
        sync.stagger = broken;
        Move cast = attack.move();
        int age = attack.clock();
        String cue = bracingForDuel() ? "combat.jixue.brace"
                : Battle.exposed(cast, age) ? "combat.jixue.weak"
                : cast == Move.ECLIPSE && age >= Battle.FAULT_WARNING && age < Battle.AFTERSHOCK ? "combat.jixue.aftershock" : "";
        boolean ascended = isAscended();
        if (barPhase != phase || barStance != clampedStance || barAscended != ascended || !cue.equals(barCue)) {
            barPhase = phase;
            barStance = clampedStance;
            barAscended = ascended;
            barCue = cue;
            String prefix = ascended ? ASCENDED_PREFIX : STANDARD_PREFIX;
            bar.setName(Component.translatable(prefix, Component.translatable(phaseLabel()),
                    clampedStance, cue.isEmpty() ? Component.empty() : Component.translatable(cue)));
        }
    }

    boolean valid(ServerPlayer p) {
        return validTarget(p);
    }

    // Server players report inputs indirectly. Sample actual displacement, including changes of mind.
    int rangeTo(LivingEntity focus) {
        double dx = focus.getX() - getX(), dz = focus.getZ() - getZ();
        return (int) round(sqrt(dx * dx + dz * dz));
    }

    private Battle.State snapshot(LivingEntity focus, List<LivingEntity> foes) {
        return new Battle.State(phase, round(getHealth() * 100 / getMaxHealth()),
                round(focus.getHealth() * 100 / max(1F, focus.getMaxHealth())),
                rangeTo(focus), foes.size(), focus.isBlocking(), tracking.speed(),
                round(incoming), attack.last(), attack.lastHit());
    }

    private void cancelSequence() {
        if (level() instanceof ServerLevel s)
            ritual.melt(s);
        maneuvers.cancel();
        closeEye();
        answering = null;
        chain.resetLinks();
        tracking.invalidate();
        attack.cancel();
        broken = ritual.remaining = 0;
        phaseOpener = false;
        impact = null;
        executor.heavyFrame = executor.impactPending = crashPending = leavingTether = false;
        sync.cast = 0;
        sync.posture = 0;
        setFooting(BlockPos.ZERO);
    }

    public void descend(ServerLevel level, float yaw) {
        introduced = true;
        phase = sync.phase = 1;
        ritual.start(Descent.END - Descent.SPAWN);
        sync.clock = ritual.remaining;
        face(yaw);
        entityData.set(STORM_CENTER, altarPos);
        entityData.set(ENGAGED, true);
        entityData.set(ARRIVAL, level.getGameTime() - Descent.SPAWN);
        bar.setVisible(false);
    }

    private int arrivalOffset = Integer.MIN_VALUE;

    public int arrivalAge() {
        long start = entityData.get(ARRIVAL);
        if (start < 0)
            return -1;
        if (!level().isClientSide())
            return (int)(level().getGameTime() - start);
        // Seed once for late tracking. Time sync packets may repeat or skip
        // world ticks, whereas each local animation tick must advance once.
        if (arrivalOffset == Integer.MIN_VALUE)
            arrivalOffset = (int)(level().getGameTime() - start) - tickCount;
        return tickCount + arrivalOffset;
    }

    public void enterCourt(ServerLevel level) {
        beginRite(level, 1);
        entityData.set(STORM_CENTER, altarPos);
        entityData.set(ENGAGED, true);
        ritual.start(PursuitPath.ENTRY_TICKS);
        sync.posture = 0;
        sync.clock = ritual.remaining;
    }

    void watch(int id) { entityData.set(WATCH, id); }
    void setFooting(BlockPos pos) { entityData.set(FOOTING, pos); }
    void endArrival() { entityData.set(ARRIVAL, -1L); }
    void showBar() { bar.setVisible(true); }
    void markPlayerHit() { anyPlayerDamaged = true; }

    void checkStance(ServerLevel level) {
        if (stance >= stanceThreshold())
            shatter(level);
    }

    void endDome(ServerLevel level) {
        tracking.invalidate();
        chain.reset();
        ritual.melt(level);
        if (isAscended())
            spawnStormWisps(level, 2);
        checkStance(level);
    }

    public BlockPos footing() {
        return entityData.get(FOOTING);
    }

    // The roar resists stagger, never damage. A break earned during it is paid immediately afterwards.
    private void beginRite(ServerLevel s, int next) {
        cancelSequence();
        boolean opening = !introduced && next == 1;
        phase = next;
        introduced = true;
        ritual.start(opening ? 64 : Battle.DOME_TICKS);
        sync.phase = next;
        if (!opening) {
            battleCue(BossSounds.JADE_CHIME, .75F, next == 2 ? .82F : 1F);
            exchanges.clearStorm();
            for (ServerPlayer p : nearbyPlayers)
                if (exchanges.spineRide(p.getUUID()) != null)
                    riding.dismount(p, false);
        }
        phaseOpener = !opening;
        bar.setColor(COLORS[phase]);
        bar.setDarkenScreen(phase >= 2 || isAscended());
        watch(-1);
        sync.posture = Flight.ROARING;
        playSound(DragonVoice.INHALE, .90F, .88F);
        soundAt(s, getEyePosition(), SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .52F);
        emitCue(opening ? Presentation.OPENING : phase == 2 ? Presentation.PHASE2 : Presentation.PHASE3,
                getEyePosition());
    }

    private void spawnStormWisps(ServerLevel level, int count) {
        int cap = isAscended() && phase == 3 ? 3 : 2;
        int existing = level.getEntities(ModEntities.STORM_WISP, getBoundingBox().inflate(88),
                w -> w.isAlive() && w.distanceToSqr(this) < 56 * 56)
                .size();
        for (int i = 0; i < count && existing + i < cap; i++) {
            StormWispEntity wisp = ModEntities.STORM_WISP.create(level, EntitySpawnReason.TRIGGERED);
            if (wisp == null)
                continue;
            double ang = i * PI + random.nextDouble();
            wisp.setPos(getX() + cos(ang) * 5.0, getEyeY(), getZ() + sin(ang) * 5.0);
            wisp.bindOwner(this, ang);
            level.addFreshEntity(wisp);
        }
    }

    // Store a world position, not an entity: sidestepping after a call must
    // never drag the promised lane back onto the caller.
    boolean answeringPylon() {
        return answering != null && answering.pin != null;
    }

    boolean answeringLowPass() {
        return answering != null && answering.wire == null;
    }

    public void ringPylon(ServerLevel s, BlockPos pin, int caller) {
        Vec3 mark = Vec3.atBottomCenterOf(pin.below());
        called = new Call(mark, pin.immutable(), caller, null);
        callWait = 0;
        soundAt(s, mark, SoundEvents.ANVIL_LAND, .96f, .68f);
        LightningBeam.send(s, mark.add(0, 2.2, 0), getEyePosition());
    }

    public boolean usePylon(ServerLevel s, ServerPlayer p, PylonEntity pin) {
        if (!isAlive() || !p.isAlive() || p.isSpectator() || p.level() != s || !pin.getBlockPos().closerToCenterThan(p.position(), 7)
                || position().distanceToSqr(pin.tetherTip()) > 68 * 68)
            return false;
        if (attack.move() == Move.ECLIPSE) {
            if (pin.isCharged() && stormEye != null && pierceEye(s, stormEye, p, pin.tetherTip(), false)) {
                LightningBeam.send(s, pin.tetherTip(), new Vec3(maneuvers.launch.x, maneuvers.ground + Battle.EYE_HEIGHT, maneuvers.launch.z));
                pin.discharge(s);
            } else {
                p.sendOverlayMessage(Component.translatable(!pin.isCharged() ? "combat.jixue.empty"
                        : "combat.jixue.closed"));
            }
            return true;
        }
        if (!lastStand() && pin.isCharged() && ritual.remaining == 0 && !p.isShiftKeyDown()) {
            riding.vaultFromPylon(s, p, pin);
            return true;
        }
        if (tickCount < callReady || called != null || lastStand()) {
            p.sendOverlayMessage(called != null ? Component.translatable("combat.jixue.heard") : lastStand()
                    ? Component.translatable("combat.jixue.stand")
                    : Component.translatable("combat.jixue.call_cd", (callReady - tickCount + 19) / 20));
            return true;
        }
        exchanges.vary(p.getUUID());
        ringPylon(s, pin.getBlockPos(), p.getId());
        p.sendOverlayMessage(Component.translatable("combat.jixue.lure"));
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
        called = new Call(p.position(), null, p.getId(), null);
        callWait = 0;
        LightningBeam.send(s, p.getEyePosition(), getEyePosition());
        soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_RESONATE, 1.2f, .71f);
        p.sendOverlayMessage(Component.translatable("combat.jixue.challenge"));
    }

    private void markCall(ServerLevel s) {
        if (called == null)
            return;
        // The opening rite and a committed eclipse can each outlast the
        // ordinary search timeout. Count only ticks available for responding.
        boolean waiting = ritual.remaining == 0 && attack.move() == null && !attack.resting();
        if (waiting && ++callWait > 200 || !called.valid(s)) {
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
        p.setDeltaMovement(mv.x, max(mv.y, lift), mv.z);
        p.resetFallDistance();
        p.syncVelocity = true;
    }

    // The impact is still dangerous. Jump the leading edge, then hold jump
    // inside the hollow column to draw a single counter before the return stroke.
    void conductColumn(ServerLevel s, List<ServerPlayer> party) {
        for (ServerPlayer p : party) {
            double height = p.getY() - maneuvers.ground;
            if (!CombatMechanics.UpdraftColumn.inside(p.getX() - maneuvers.launch.x, height, p.getZ() - maneuvers.launch.z)
                    || WindEye.heavy(p) || p.isPassenger() || exchanges.spineRide(p.getUUID()) != null || !p.isAlive())
                continue;
            double lift = CombatMechanics.UpdraftColumn.liftAt(height, p.getLastClientInput().jump(),
                    p.isShiftKeyDown(), false);
            if (lift <= 0)
                continue;
            liftPlayer(p, lift);
            if (height < CombatMechanics.BORROW_HEIGHT || p.onGround() || exchanges.reversal(p.getUUID()) != null
                    || !attack.borrowLightning(p.getUUID()))
                continue;
            resolution.catchLightning(s, p, Move.ECLIPSE, true, false);
        }
    }

    private boolean galeActive() {
        return CombatMechanics.galeActive(getY() - support(), broken > 0, vulnerableRest(),
                ritual.remaining > 0 || riding.climbing() || exchanges.hasRiders() || Battle.exposed(attack.move(), attack.clock()), lastStand());
    }

    private void airPressure(ServerLevel s, List<ServerPlayer> party) {
        if (lastStand() || ritual.remaining > 0)
            return;
        boolean gale = galeActive();
        if (gale && tickCount % 4 == 0)
            for (int i = 0; i < parts.length; i += 3) {
                DragonPart part = parts[i];
                if (part == null)
                    continue;
                Vec3 c = part.center();
                double a = tickCount * .35 + i;
                s.sendParticles(ParticleTypes.SNOWFLAKE, c.x + 3 * sin(a), c.y, c.z + 3 * cos(a),
                        5, .6, .7, .6, .09);
            }
        for (ServerPlayer p : party) {
            UUID id = p.getUUID();
            boolean flying = !p.onGround() && !p.isPassenger() && !p.isInWater() && !WindEye.heavy(p)
                    && exchanges.spineRide(id) == null && exchanges.reversal(id) == null;
            boolean punish = exchanges.aloft(id, tickCount, flying, WindEye.launched(p));
            if (punish && tickCount >= cycloneReady && tickCount >= recoilUntil && attack.canChangePhase()
                    && !warded() && called == null && !exchanges.hasRiders() && hasLineOfSight(p)) {
                cycloneReady = tickCount + 130;
                startAerial(s, p, Move.CYCLONE);
            }
            if (!gale || !flying || p.getY() < support() + 5 || (tickCount & 1) != 0)
                continue;
            DragonPart close = null;
            double best = 3.5 * 3.5;
            for (DragonPart part : parts) {
                if (part == null)
                    continue;
                double d = part.getBoundingBox().distanceToSqr(p.getEyePosition());
                if (d < best) {
                    close = part;
                    best = d;
                }
            }
            if (close == null || !hasLineOfSight(p))
                continue;
            Vec3 out = p.getEyePosition().subtract(close.center()).horizontal().normalize();
            if (!exchanges.movementProtected(id, tickCount)) {
                contacts.record(p);
                p.push(out.scale(.46).add(0, -.11, 0));
                p.syncVelocity = true;
            }
            if (tickCount % 10 == 0) {
                if (p.hurtServer(s, damageSources().freeze(), 1.5F))
                    anyPlayerDamaged = true;
                p.sendOverlayMessage(Component.translatable("combat.jixue.gale"));
            }
        }
    }

    private void startAerial(ServerLevel s, ServerPlayer p, Move move) {
        cancelSequence();
        attack.start(chain.special(move, phase), move.wind);
        maneuvers.aimAerial(p);
        announceAttack(s, move, maneuvers.launch, nearbyPlayers);
        p.sendOverlayMessage(Component.translatable(move == Move.REBOUND ? "combat.jixue.rebound" : "combat.jixue.cyclone"));
    }

    private void releaseLightning(ServerLevel s, ServerPlayer p, CombatMechanics.ReversalState rev) {
        UUID id = p.getUUID();
        Vec3 from = p.getEyePosition();
        LightningBeam.send(s, from, getEyePosition());
        soundAt(s, from, BossSounds.REVERSAL_RELEASE, 1.25F, 1F);
        var result = exchanges.release(id, tickCount, phase, warded(), rev.returned);
        if (result == CombatMechanics.Return.REPEL) {
            LightningBeam.send(s, getEyePosition(), from);
            WindEye.slam(p);
            p.sendOverlayMessage(Component.translatable("combat.jixue.read"));
            return;
        }
        parryCount++;
        loot.credit(id);
        Advancements.grant(p, "lightning_reversal");
        lastStancePressureTick = tickCount;
        boolean doubled = result == CombatMechanics.Return.DOUBLE;
        boolean half = result == CombatMechanics.Return.HALF || result == CombatMechanics.Return.CHALLENGE;
        if (half) {
            stance = min(stanceThreshold() - 1, stance + stanceThreshold() / 2);
            if (result == CombatMechanics.Return.CHALLENGE && attack.move() != Move.REBOUND && broken == 0) {
                startAerial(s, p, Move.REBOUND);
                p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 52, 0, false, false));
                p.setDeltaMovement(p.getDeltaMovement().horizontal().add(0, .58, 0));
                p.syncVelocity = true;
                soundAt(s, from, BossSounds.REVERSAL_CATCH, 1.4F, .68F);
            } else
                p.sendOverlayMessage(Component.translatable("combat.jixue.half"));
            return;
        }
        boolean breach = doubled && warded();
        super.hurtServer(s, damageSources().playerAttack(p), rev.releaseDamage() * (doubled ? 2 : 1));
        updateBarProgress();
        if (!isAlive())
            return;
        ModEffects.triggerFrostShatter(s, this, p, 9F);
        if (breach)
            breakWard(s, Breach.REVERSAL);
        else {
            shatter(s, doubled ? Presentation.STAGGER_DURATION + 24 : Presentation.STAGGER_DURATION, p);
            emitCue(doubled ? Presentation.DOUBLE_RETURN : Presentation.REVERSAL_RELEASE, from);
        }
        if (doubled) {
            soundAt(s, from, BossSounds.DOUBLE_PARRY, 1.4F, .87F);
            for (int i = 0; i < 6; i++)
                stormBolt(s, p.position().add(7 * cos(i * PI / 3), 0, 7 * sin(i * PI / 3)));
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, from.x, from.y, from.z, 100, 3, 2, 3, .3);
        }
        if (!breach)
            p.sendOverlayMessage(Component.translatable(doubled ? "combat.jixue.double" : "combat.jixue.reversal"));
    }

    /** Ticks Mid-Air Lightning Reversal windows, Spine Ride executions, Updraft columns, and Storm Pylon tethers. */
    private void tickArenaMechanics(ServerLevel s, List<ServerPlayer> party) {
        // 1. Arena Updraft Columns (寒风上升气流柱)
        for (var col : exchanges.tickUpdrafts()) {
            if ((tickCount & 1) == 0) {
                double a = tickCount * 0.45;
                s.sendParticles(col.charged ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SNOWFLAKE,
                        col.x + cos(a) * 1.4, col.y + 0.8 + (tickCount % 8),
                        col.z + sin(a) * 1.4, 3, 0.35, 0.4, 0.35, 0.08);
                if (col.charged && (tickCount & 3) == 0) {
                    // Leave the vertical sight line to the storm eye clear when standing in the lift.
                    double rim = CombatMechanics.UPDRAFT_RADIUS - .35;
                    s.sendParticles(ParticleTypes.END_ROD, col.x + rim * cos(a), col.y + CombatMechanics.BORROW_HEIGHT,
                            col.z + rim * sin(a), 1, .12, .14, .12, .012);
                }
                if ((tickCount & 7) == 0)
                    s.sendParticles(ParticleTypes.SMALL_GUST, col.x, col.y + 1.5, col.z, 1, 0.6, 0.6, 0.6, 0.03);
            }
            for (ServerPlayer p : party) {
                if (WindEye.heavy(p) || attack.move() == Move.REBOUND && p.getUUID().equals(maneuvers.aerialTarget)
                        || !col.contains(p.getX(), p.getY(), p.getZ()) || exchanges.spineRide(p.getUUID()) != null
                        || p.isPassenger() || !p.isAlive())
                    continue;
                if (col.charged && p.onGround() && (tickCount & 15) == 0 && !lastStand())
                    p.sendOverlayMessage(Component.translatable("combat.jixue.updraft"));
                double lift = col.lift(p.getY(), p.getLastClientInput().jump(), p.isShiftKeyDown(), lastStand());
                if (lift <= 0)
                    continue;
                liftPlayer(p, lift);
                if (col.charged && !lastStand() && p.getY() - col.y >= CombatMechanics.BORROW_HEIGHT
                        && resolution.catchLightning(s, p, Move.THUNDER, true, false))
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
                    releaseLightning(s, p, rev);
                } else if (p.onGround() || --rev.remainingTicks <= 0) {
                    exchanges.consumeReversal(p.getUUID());
                    if (!rev.borrowed && p.hurtServer(s, damageSources().lightningBolt(), CombatMechanics.REVERSAL_BACKFIRE_DAMAGE))
                        anyPlayerDamaged = true;
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, p.getX(), p.getEyeY(), p.getZ(), 24, 0.4, 0.5, 0.4,
                            0.18);
                    p.sendOverlayMessage(Component.translatable(rev.borrowed ? "combat.jixue.dissipated" : "combat.jixue.backfire"));
                }
            }

            if (!isAlive())
                return;
            var ride = exchanges.spineRide(p.getUUID());
            if (ride != null && riding.followSpine(s, p, ride, serverFlight)) {
                riding.dismount(p, true);
                if (lastStand() || severedHorns() == CombatMechanics.BOTH_HORNS)
                    p.sendOverlayMessage(Component.empty());
                Vec3 skull = parts[ride.partSlot].center();
                boolean duringBreak = broken > 0;
                int priorSevered = severedHorns();
                // Once both horns are gone the same climb reaches the reverse scale.
                // Only an execution begun against an existing ward can pierce it.
                boolean breach = warded();
                boolean horn = priorSevered != CombatMechanics.BOTH_HORNS;
                if (horn)
                    chipHorn(s, p, ride.side == 0 ? p.getEyePosition() : pupilPosition(ride.side), true);
                super.hurtServer(s, damageSources().playerAttack(p),
                        CombatMechanics.executionDamage(getMaxHealth(), phase, priorSevered, lastStand(), duelBeat));
                updateBarProgress();
                stance = CombatMechanics.afterExecution(stance, stanceThreshold(), priorSevered, lastStand(), duringBreak);
                lastStancePressureTick = tickCount;
                if (isAlive()) {
                    sync.flash = 30;
                    emitCue(Presentation.EXECUTION, skull);
                    soundAt(s, skull, DragonVoice.SHATTER, 1.1F, 1.12F);
                    soundAt(s, skull, SoundEvents.ANVIL_LAND, 1.0F, 0.92F);
                    soundAt(s, skull, SoundEvents.WARDEN_SONIC_BOOM, 0.72F, 0.85F);
                }
                s.sendParticles(ParticleTypes.CRIT, skull.x, skull.y, skull.z, 48, 0.9, 0.8, 0.9, 0.35);
                s.sendParticles(ParticleTypes.END_ROD, skull.x, skull.y, skull.z, 36, 0.8, 0.8, 0.8, 0.22);
                if (horn && !bonusHornDropped) {
                    bonusHornDropped = true;
                    spawnAtLocation(s, new ItemStack(ModItems.THUNDER_HORN));
                }
                if (breach)
                    breakWard(s, Breach.RIDE);
                if (horn)
                    Advancements.grant(p, "horn_sever");
                if (!isAlive())
                    return;
                if (stance >= stanceThreshold() && ritual.remaining == 0 && broken == 0)
                    shatter(s);
            }
        }

        // 3. Storm Pylon Locking Tethers (引雷镇龙碑 · 锁龙雷链)
        boolean passing = CombatMechanics.sealWindow(attack.move()) && attack.clock() >= 0;
        if (!lastStand() && (passing || tickCount % 3 == 0) && broken == 0 && ritual.remaining == 0 && tickCount >= tetherReady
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
                    if (abs(getY() - (midY + 1.5)) < 5.0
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
                        for (ServerPlayer sp : party) {
                            exchanges.vary(sp.getUUID());
                            Advancements.grant(sp, "pylon_snare");
                        }
                        resonate(s);
                        shatter(s);
                        if (warded())
                            breakWard(s, Breach.WIRE);
                        return;
                    }
                }
            }
            leavingTether = false;
        }
    }

    /** Spend a single physical seal, either to break a charge or to wire a pair of inner pylons. */
    public void invokeSeal(ServerLevel s, BlockPos pos, ServerPlayer player) {
        if (altarPos == null || !isAlive() || !RuinCourt.active(s, altarPos, getUUID()))
            return;
        BlockPos rel = pos.subtract(altarPos);
        int index = RuinLayout.sealIndex(rel.getX(), rel.getY(), rel.getZ());
        BlockState seal = s.getBlockState(pos);
        if (index < 0 || !seal.is(ModBlocks.RUIN_SEAL))
            return;
        if (lastStand() || ritual.remaining > 0 || broken > 0 || tickCount < tetherReady) {
            player.sendOverlayMessage(Component.translatable("combat.jixue.unstable"));
            return;
        }
        boolean wire = player.isShiftKeyDown();
        Vec3 from = Vec3.atCenterOf(pos);
        if (wire) {
            int x = Integer.signum(rel.getX()) * 11, z = Integer.signum(rel.getZ()) * 11;
            BlockPos a = altarPos.offset(x, 1, z), b = altarPos.offset(-x, 1, -z);
            if (!s.isLoaded(a) || !s.isLoaded(b)
                    || !(s.getBlockEntity(a) instanceof PylonEntity first)
                    || !(s.getBlockEntity(b) instanceof PylonEntity second)
                    || first.linkedWith(second)) {
                player.sendOverlayMessage(Component.translatable("combat.jixue.missing"));
                return;
            }
            exchanges.vary(player.getUUID());
            first.linkTo(s, b);
            second.linkTo(s, a);
            LightningBeam.send(s, from, Vec3.atCenterOf(a));
            LightningBeam.send(s, Vec3.atCenterOf(a), Vec3.atCenterOf(b));
            // Queue the normal warned low pass through the middle, never redirect a committed attack.
            boolean lure = called == null && tickCount >= callReady;
            if (lure) {
                called = new Call(Vec3.atBottomCenterOf(altarPos), null, player.getId(), a);
                callWait = 0;
            }
            player.sendOverlayMessage(Component.translatable(lure ? "combat.jixue.link_lure" : "combat.jixue.link"));
        } else {
            if (!CombatMechanics.sealWindow(attack.move())) {
                player.sendOverlayMessage(Component.translatable("combat.jixue.seal"));
                return;
            }
            LightningBeam.send(s, from, getEyePosition());
            emitCue(Presentation.PYLON_SNARE, getEyePosition());
            tetherReady = tickCount + Presentation.STAGGER_DURATION + 125;
            shatter(s, player);
            player.sendOverlayMessage(Component.translatable("combat.jixue.stagger"));
        }
        s.setBlock(pos, ModBlocks.RUIN_MASK.defaultBlockState(), 3);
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

    @Override
    protected void customServerAiStep(ServerLevel s) {
        super.customServerAiStep(s);
        beginServerTick(s);
        nearbyPlayers.clear();
        if (ritual.entering()) {
            // The scripted descent only chooses a witness once. Keep the
            // original circuit's target list for its area attack.
            int arrival = arrivalAge();
            var targets = arrival < 0 || arrival == Descent.STOP - 12 ? nearbyFoes(s) : List.<LivingEntity>of();
            ritual.tick(s, targets, Vec3.atCenterOf(altarPos));
            if (ritual.remaining == 0)
                attack.delay(14);
            return;
        }
        List<LivingEntity> foes = nearbyFoes(s);
        if (foes.isEmpty()) {
            patrol(s);
            return;
        }
        Engagement fight = engage(s, foes);
        if (fight == null)
            return;
        if (ritual.remaining > 0 && phase >= 2) {
            ritual.tick(s, foes, fight.foe());
            return;
        }
        tickArenaMechanics(s, fight.players());
        if (isAlive())
            tickClouds(s);
        if (!isAlive() || tickRite(s, fight))
            return;
        tickBattlePressure(s, fight);
        airPressure(s, fight.players());
        var stage = attack.stage();
        Vec3 arc = riding.climbPath(maneuvers.orbitHand, broken == 0 && attack.move() == null);
        if (arc != null) {
            if (attack.resting() || stage == AttackCycle.Stage.GAP)
                attack.advanceCooldown();
            steering.cruise(steering.safePoint(s, arc, lastStand() ? .8 : 4.0), .64, .12, 2.6, 7.5F, 1.25F);
            return;
        }
        executor.tick(s, fight, stage, turn, serverFlight);
    }

    private void beginServerTick(ServerLevel s) {
        markCall(s);
        executor.heavyFrame = executor.impactPending = false;
        impact = null;
        maneuvers.tickCooldown();
        if ((tickCount & 63) == 0) {
            exchanges.prune(tickCount);
            lastRescue.values().removeIf((int tick) -> tickCount - tick >= 240);
        }
        if (home == null)
            home = position();
        if (tickCount == 1) {
            if (heading() == 0)
                face(getYRot());
            sync.yaw = heading();
            maneuvers.ground = steering.terrainTop(s, getX(), getZ(), getY()) + .17;
            sync.floor = (float) maneuvers.ground;
        }
        if (attack.move() == null && attack.echo() == 0 && tickCount % 4 == 0) {
            maneuvers.ground = steering.terrainTop(s, getX(), getZ(), getY()) + 0.17;
            sync.floor = (float) maneuvers.ground;
        }
        tickTimers();
        if (steering.velocity.horizontalDistanceSqr() > 0.06 && steering.groundClearance < 4.4 && tickCount % 2 == 0) {
            s.sendParticles(ParticleTypes.SNOWFLAKE, getX(), maneuvers.ground + 0.35, getZ(), 3, 0.95, 0.25, 0.95, 0.05);
            if (tickCount % 6 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, getX(), maneuvers.ground + 0.45, getZ(), 1, 0.5, 0.1, 0.5, 0.02);
        }
    }

    private List<LivingEntity> nearbyFoes(ServerLevel s) {
        if ((tickCount & 1) == 0 || cachedFoes.isEmpty()) {
            cachedFoes.clear();
            AABB box = TargetMotion.searchBox(getBoundingBox(), home);
            if (box != null)
                s.getEntities(LIVING, box, this::validTarget, cachedFoes);
        } else {
            cachedFoes.removeIf(e -> !validTarget(e));
        }
        return cachedFoes;
    }

    private void patrol(ServerLevel s) {
        watchingFoe = false;
        watch(-1);
        if (entityData.get(ENGAGED))
            entityData.set(ENGAGED, false);
        if (quarry != null) {
            cancelSequence();
            attack.delay(20);
            called = null;
            quarry = null;
            chain.reset();
            exchanges.clear();
            bar.setDarkenScreen(false);
            shieldTicks = 0;
        }
        if (++idle > 400 && idle % 20 == 0 && getHealth() < getMaxHealth()) {
            heal(2);
            if (getHealth() >= getMaxHealth())
                loot.reset();
            if (!Battle.lastStand(getHealth() / getMaxHealth()) && lastStand()) {
                entityData.set(LAST_STAND, false);
                barPhase = -1;
            }
            phase = Battle.phase(getHealth() / getMaxHealth());
            sync.phase = phase;
            if (phase < 3)
                stormOffered = false;
            bar.setColor(COLORS[phase]);
        }
        double priorPhase = idlePhase;
        idlePhase = PursuitPath.nextPatrolPhase(idlePhase);
        if ((int) (priorPhase / PI) != (int) (idlePhase / PI))
            playSound(DragonVoice.ALOFT, .83F, .96F + .08F * random.nextFloat());
        if (idle == 1)
            idleBearing = toRadians(heading()) + PursuitPath.ENTRY_ANGLE;
        Vec3 course = PursuitPath.patrolOffset(idlePhase, idleBearing);
        double room = sqrt(bodyScale());
        course = course.multiply(room, 1, room);
        double x = home.x + course.x, z = home.z + course.z;
        double baseGround = steering.bilinearTerrain(s, home.x, home.z, home.y);
        double surface = steering.bilinearTerrain(s, x, z, min(getY(), baseGround + 6));
        // Don't follow the void downward when crossing the edge of an island.
        double y = max(baseGround - 1, surface) + course.y;
        Vec3 targetPos = steering.safePoint(s, new Vec3(x, min(s.getMaxY() - 6, y), z), 3.0);
        // Keep a small speed reserve for catching the moving waypoint.
        steering.cruise(targetPos, PursuitPath.PATROL_SPEED * room + .05, .052, 3.6, 9.5f, 2f);
    }

    record Engagement(LivingEntity target, Vec3 foe, List<LivingEntity> foes,
            List<ServerPlayer> players, boolean sight) {}

    // Compare scores within each group only. A nearby attacker cannot displace a player.
    static LivingEntity selectTarget(Entity hunter, List<LivingEntity> foes, UUID current, UUID attacker) {
        LivingEntity best = null;
        double lowest = Double.POSITIVE_INFINITY;
        for (LivingEntity candidate : foes) {
            boolean player = candidate instanceof Player;
            if (!player && best instanceof Player)
                continue;
            UUID id = candidate.getUUID();
            double score = CombatMechanics.targetPriorityScore(hunter.distanceToSqr(candidate),
                    id.equals(current), id.equals(attacker), candidate.getMaxHealth());
            if (best == null || (player && !(best instanceof Player)) || score < lowest) {
                best = candidate;
                lowest = score;
            }
        }
        return best;
    }

    private Engagement engage(ServerLevel s, List<LivingEntity> foes) {
        for (LivingEntity e : foes)
            if (e instanceof ServerPlayer sp)
                nearbyPlayers.add(sp);
        LivingEntity target = selectTarget(this, foes, quarry, tickCount - lastAttackedTick < 140 ? lastAttackerId : null);
        if (target == null)
            return null;
        if (!entityData.get(ENGAGED)) {
            entityData.set(STORM_CENTER, altarPos == null ? target.blockPosition() : altarPos);
            entityData.set(ENGAGED, true);
        }
        Vec3 foe = target.position();
        if (lastStand())
            foe = foe.with(Direction.Axis.Y, altarPos == null ? steering.terrainTop(s, foe.x, foe.z, foe.y)
                    : altarPos.getY() + 1);
        Vec3 toFoeH = foe.subtract(position()).horizontal();
        boolean sight = hasLineOfSight(target);
        trackGaze(target, toFoeH, sight);
        boolean changed = !target.getUUID().equals(quarry);
        tracking.observe(foe, toFoeH, home, changed, tickCount);
        if (changed)
            chain.director.retarget();
        if (tracking.sampled(tickCount))
            chain.director.sample(target.isBlocking(), tracking.circling(), tracking.fleeing(),
                    foe.y > support() + 6, tracking.sustainedOrbit() && !warded() && !lastStand()
                            && ritual.remaining == 0 && broken == 0 && !exchanges.hasRiders());
        if (changed) {
            meleePressureUntil = 0;
            if (quarry != null) {
                chain.resetLinks();
                attack.retarget();
                maneuvers.trap = null;
            }
            shieldTicks = 0;
            maneuvers.cancelFlyby();
            bar.setDarkenScreen(!lastStand() && (phase >= 2 || isAscended()));
            maneuvers.orbitHand = PursuitPath.direction(position().subtract(foe), steering.velocity, heading());
            maneuvers.orbit = atan2(getZ() - foe.z, getX() - foe.x);
        }
        idle = 0;
        idlePhase = 0;
        quarry = target.getUUID();
        battleTicks++;
        applyEncounterScaling(max(1, nearbyPlayers.size()));
        if (battleTicks == 1) {
            for (ServerPlayer sp : nearbyPlayers) {
                Advancements.grant(sp, "awaken");
                if (called == null)
                    sp.sendOverlayMessage(Component.translatable("combat.jixue.taunt"));
            }
        }
        return new Engagement(target, foe, foes, nearbyPlayers, sight);
    }

    private void trackGaze(LivingEntity target, Vec3 toFoeH, boolean sight) {
        Move cast = attack.move();
        int wind = attack.stage() == AttackCycle.Stage.WINDUP ? attack.remaining() : 0;
        Vec3 velH = steering.velocity.horizontal();
        double fwdDot = (toFoeH.lengthSqr() > 4.0 && velH.lengthSqr() > 0.01) ? toFoeH.normalize().dot(velH.normalize())
                : 0.2;
        // Release gaze cleanly when the foe slips behind the shoulder; lock only on forward/flank arcs & windups.
        watchingFoe = watchingFoe ? (fwdDot > -0.10) : (fwdDot > 0.12);
        boolean directionalWindup = cast != null && Battle.needsFacing(cast) && wind > 0 && wind <= 16;
        boolean naturalAhead = cast == null && !attack.resting() && watchingFoe;
        boolean spellWatch = cast != null && cast != Move.TAIL && wind > 0 && wind <= 22;
        boolean wantWatch = ritual.remaining == 0 && broken == 0 && attack.echo() == 0 && (directionalWindup || naturalAhead || spellWatch)
                && sight;
        if (wantWatch)
            watchHoldTicks = 6;
        else if (watchHoldTicks > 0)
            watchHoldTicks--;
        boolean visible = ritual.remaining == 0 && broken == 0 && (wantWatch || watchHoldTicks > 0);
        entityData.set(WATCH, visible ? target.getId() : -1);
    }

    private boolean tickRite(ServerLevel s, Engagement fight) {
        LivingEntity target = fight.target();
        shieldTicks = target.isBlocking() ? min(80, shieldTicks + 1) : 0;
        int next = Battle.nextPhase(phase, getHealth() / getMaxHealth());
        if (ritual.remaining == 0 && attack.canChangePhase() && !exchanges.hasRiders() && broken == 0 && (!introduced || next > phase))
            beginRite(s, next);
        if (ritual.remaining == 0)
            return false;
        ritual.tick(s, fight.foes(), fight.foe());
        return true;
    }

    private void resonate(ServerLevel s) {
        for (var player : nearbyPlayers)
            if (player.level() == s && player.isAlive() && player.distanceToSqr(this) <= 52 * 52)
                ModEffects.applyStormResonance(player, 70, 0);
        Vec3 eye = getEyePosition();
        s.sendParticles(ParticleTypes.END_ROD, eye.x, eye.y, eye.z, 12, .6, .4, .6, .05);
    }

    enum Breach { STRIKE, SHOT, REVERSAL, RIDE, WIRE }
    Breach breachMethod;

    private void breakWard(ServerLevel s, Breach method) {
        breachMethod = method;
        if (broken == 0)
            shatter(s);
        var target = currentTarget(s);
        s.sendParticles(BLUE_ICE_SHARD, getX(), getEyeY(), getZ(), 96, 2.8, 1.7, 2.8, .24);
        soundAt(s, position(), BossSounds.HORN_BREAK, 1.4F, .76F);
        startDuel(s, target == null ? position() : target.position());
    }

    private void startDuel(ServerLevel s, Vec3 foe) {
        called = null;
        entityData.set(LAST_STAND, true);
        exchanges.clearStorm();
        stance = 0;
        riding.cancelClimb();
        bar.setColor(COLORS[1]);
        barPhase = -1;
        bar.setDarkenScreen(false);
        maneuvers.cancelFlyby();
        duelBeat = 0;
        climbUsed = false;
        chain.resetLinks();
        say("combat.jixue.last");
        emitCue(Presentation.LAST_STAND, position());
        battleCue(BossSounds.JADE_CHIME, .8F, 1.2F);
        soundAt(s, position(), DragonVoice.INHALE, 1F, .70F);
        soundAt(s, foe, SoundEvents.WARDEN_HEARTBEAT, 1F, .65F);
    }

    private int wardPulse;

    // The pivot can pass directly overhead while both weak points are still out of reach.
    private boolean headInReach(ServerPlayer player) {
        for (int slot = 0; slot < 2; slot++) {
            DragonPart part = parts[slot];
            if (part != null && player.isWithinEntityInteractionRange(part, 0))
                return true;
        }
        return false;
    }

    private void tickBattlePressure(ServerLevel s, Engagement fight) {
        Vec3 foe = fight.foe();
        Move cast = attack.move();
        if (!lastStand() && nearbyPlayers.size() > 1 && tickCount % 6 == 0) {
            double a = tickCount * .16;
            for (int i = 0; i < 4; i++, a += PI / 2)
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, foe.x + .75 * cos(a),
                        foe.y + .09, foe.z + .75 * sin(a), 1, 0, 0, 0, .01);
        }
        if (warded() && broken == 0 && cast != Move.REBOUND) {
            // Renewable, equipment-free counter even away from a sanctum or after both horns fell.
            if (--wardPulse <= 0) {
                wardPulse = 120;
                for (ServerPlayer player : nearbyPlayers)
                    exchanges.spawnUpdraft(player.getX(), player.getY(), player.getZ(), true);
                say(reverseScale() ? "combat.jixue.ward_scale" : "combat.jixue.ward");
            }
        }
        if (!lastStand() && isAscended() && phase == 3 && cast == null && broken == 0 && --wispCooldown <= 0) {
            wispCooldown = 190;
            spawnStormWisps(s, 1);
        }
        if (stance > 0) {
            int next = CombatMechanics.applyPostureDecay(stance, tickCount - lastStancePressureTick, phase,
                    isAscended(), attack.resting(), Battle.exposed(cast, attack.clock()));
            boolean held = next != stance && fight.target() instanceof ServerPlayer player
                    && CombatMechanics.keepMeleePressure(meleePressureUntil - tickCount,
                            StrikeZone.horizontalSq(position(), foe), chain.director.passiveOrbit(), headInReach(player));
            if (!held)
                stance = next;
        }
        if (phase == 3 && !lastStand() && !warded() && broken == 0 && ++ambientStormTick >= 126
                && (cast == null || cast != Move.ECLIPSE && attack.clock() < -18)) {
            ambientStormTick = 0;
            groundStorm(s, foe);
        }
    }

    // This bolt has no damage telegraph. It replenishes a resource and cannot
    // hit players. Prefer a dark pylon near the quarry, otherwise find walkable
    // ground on their side of the arena. Never fetch an unloaded chunk.
    Vec3 groundStorm(ServerLevel s, Vec3 foe) {
        PylonEntity nearest = null;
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
            double initial = atan2(toDragon.x, toDragon.z) + maneuvers.orbitHand * .68;
            for (int i = 0; i < 6; i++) {
                double a = initial + i * PI / 3;
                double x = foe.x + sin(a) * 8, z = foe.z + cos(a) * 8;
                if (!s.isLoaded(BlockPos.containing(x, foe.y, z)))
                    continue;
                double y = steering.terrainTop(s, x, z, foe.y);
                if (abs(y - foe.y) > 2.5 || s.getBlockState(BlockPos.containing(x, y - .1, z)).isAir()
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

    void tickRecovery(ServerLevel s, Vec3 foe) {
        if (broken > 0 && !crashPending && broken <= PursuitPath.STAGGER_RISE_TICKS) {
            // Keep the normal recovery clock. The next move inherits the push-off.
            steering.pushOff(broken);
        } else if (broken > 0) {
            executor.heavyFrame = crashPending && steering.velocity.y < -.15;
            // Fall under gravity, then damp the impact so the remaining break is usable on foot.
            Vec3 remaining = maneuvers.goal.subtract(position());
            double height = max(0, -remaining.y);
            steering.descend(s, remaining, crashPending);
            if (crashPending && height > 3 && steering.velocity.horizontalDistanceSqr() > .04)
                steering.look(steering.velocity, 5F, 1.15F);
            else {
                steering.yawVel *= .77F;
                if (abs(steering.yawVel) > .05F)
                    face(heading() + steering.yawVel);
            }
        } else if (answeringPylon() && vulnerableRest() && !attack.lastHit() && maneuvers.goal != null) {
            // The broad shoulders cannot turn inside the gate. Bleed off the
            // approach on the centreline and bring the cheek around instead.
            Vec3 drift = maneuvers.goal.subtract(position()).scale(.18);
            if (drift.lengthSqr() > .55 * .55)
                drift = drift.normalize().scale(.55);
            steering.drive(drift, .22, .36, .06);
            Vec3 watch = level().getEntity(answering.caller) instanceof ServerPlayer caller ? caller.position() : foe;
            steering.look(watch.subtract(position()).horizontal(), 9, 1.4f);
        } else if (answering != null && vulnerableRest() && !attack.lastHit() && maneuvers.goal != null) {
            steering.steer(steering.safePoint(s, maneuvers.goal, .62), 1.15, .26, 2.7);
            steering.look(foe.subtract(position()).horizontal().add(maneuvers.axis.z * 2.8, 0, -maneuvers.axis.x * 2.8), 9, 1.4f);
        } else if (vulnerableRest() && maneuvers.goal != null && !attack.lastHit()
                && maneuvers.recoverMiss(s, attack.last(), attack.echo())) {
            maneuvers.resyncOrbit = true;
        } else if ((lastStand() || attack.closeRecovery()) && maneuvers.goal != null) {
            // Keep the leading shoulder low for a ground approach. The trailing
            // body still follows the bank and the head remains a melee target.
            if (closeRecovery())
                steering.drive(PursuitPath.arrive(maneuvers.goal.subtract(position())), .36, .5, .025);
            else
                steering.steer(steering.safePoint(s, maneuvers.goal, .58), 1.18, .25, 3.2);
            Vec3 across = new Vec3(maneuvers.orbitHand * maneuvers.axis.z, 0, -maneuvers.orbitHand * maneuvers.axis.x);
            steering.look(foe.subtract(position()).horizontal().add(across.scale(3.2)), 10.5F, 1.85F);
        } else if (vulnerableRest() && maneuvers.goal != null) {
            maneuvers.alignOrbit(foe);
            maneuvers.exposeFlank(s, attack.opening() == Battle.Opening.MAJOR);
        } else {
            maneuvers.alignOrbit(foe);
            maneuvers.encircle(s, foe);
        }
        if (attack.remaining() % 9 == 0)
            s.sendParticles(ParticleTypes.END_ROD, getX(), getEyeY() + .6, getZ(), 6, .54, .3, .54, .01);
        attack.advanceCooldown();
        if (!attack.resting())
            crashPending = false;
    }

    void tickGap(ServerLevel s, Vec3 foe) {
        maneuvers.alignOrbit(foe);
        if (tickCount < recoilUntil) {
            steering.steer(position().add(0, 12, 0), 1.12, .23, 2);
            steering.look(foe.subtract(position()), 9, 1.6F);
        } else if (attack.echo() > 0 && maneuvers.goal != null) {
            steering.steer(steering.safePoint(s, maneuvers.goal, lastStand() ? .65 : 2.5), 1.05, .14, 2.6);
            steering.look(steering.velocity, 9, 1.5F);
        } else if (lastStand()) {
            Vec3 bank = PursuitPath.ahead(position(), foe, maneuvers.orbitHand, 9, 1.8, true);
            steering.cruise(steering.safePoint(s, bank, .8), 1.46, .27, 3, 9.5f, 1.8f);
        } else
            maneuvers.encircle(s, foe);
        attack.advanceCooldown();
    }

    void chooseAttack(ServerLevel s, Engagement fight) {
        Battle.State state = snapshot(fight.target(), fight.foes());
        Vec3 foe = fight.foe();
        maneuvers.alignOrbit(foe);
        // Only close very large gaps before locking an attack, sweeping in from high altitude.
        boolean closing = lastStand()
                ? PursuitPath.closingForDuel(state.range(), fight.sight(), horizontalCollision)
                : state.range() > 24 || phase == 1 && state.range() > 23 && state.last() == Move.HAIL;
        if (closing) {
            Vec3 approach = lastStand() && horizontalCollision
                    ? position().add(foe.subtract(position()).horizontal().normalize().scale(3)).add(0, 6, 0)
                    : foe.add(0, lastStand() ? 1.8 : maneuvers.stormHeight() - 6, 0);
            steering.steer(steering.safePoint(s, approach, lastStand() ? .8 : 5.0), 1.75, .22, 4.0);
            steering.look(steering.velocity, 10, 1.6F);
            return;
        }
        boolean obstacle = !fight.sight(), pillar = onPillar(s, fight.target());
        boolean shielding = shieldTicks >= 14;
        boolean challenge = phase == 3 && !lastStand() && !obstacle
                && (!stormOffered || warded() && called == null && state.last() != Move.ECLIPSE);
        // Let an announced attack resolve, including the first eclipse. A
        // queued call then takes the next decision away from the normal AI.
        answering = !challenge && !lastStand() && called != null
                && StrikeZone.horizontalSq(position(), called.point) <= 38 * 38 ? called : null;
        if (answering != null) {
            called = null;
            callReady = tickCount + 280;
            obstacle = pillar = false;
        }
        chain.difficulty(isAscended());
        Move cast = answering != null ? chain.lure(phase) : lastStand() ? chain.duel(state, duelBeat) : challenge ? chain.challenge()
                : chain.next(state, turn, null, phaseOpener, obstacle, pillar, shielding,
                        tracking.circling(), tracking.fleeing());
        if (lastStand() && duelBeat > 0)
            duelBeat++;
        if (cast == Move.ECLIPSE) {
            stormOffered = true;
            stormCooldown = Battle.STORM_INTERVAL;
        }
        attack.start(cast, chain.windup(isAscended()));
        clouds.begin();
        sync.cut = 0;
        phaseOpener = false;
        maneuvers.breaching = (obstacle || pillar) && DragonTerrain.canBreach(s, this);
        turn++;
        incoming = 0;
        Vec3 predictedFoe = maneuvers.plan(s, cast, fight, pillar, answering == null ? null : answering.point);
        if (cast == Move.THUNDER)
            suppressThunder(attack.clock());
        announceAttack(s, cast, predictedFoe, fight.players());
    }

    private void announceAttack(ServerLevel s, Move cast, Vec3 predictedFoe, List<ServerPlayer> nearbyPlayers) {
        // The sweep sector is symmetric. Commit once so late trackers see the
        // same wind-up and follow-through as the authoritative collision rig.
        if (cast == Move.TAIL)
            entityData.set(REVERSE_SWEEP, lastStand() && PursuitPath.reverseSweep(heading(), sync.yaw));
        sync.clock = attack.clock();
        sync.cast = cast.id;
        if (answering != null) {
            soundAt(s, predictedFoe, DragonVoice.CHALLENGE, 1.1f, 1.2f);
            for (ServerPlayer p : nearbyPlayers)
                p.sendOverlayMessage(Component.translatable("combat.jixue.answer"));
        }
        boolean leadToPylon = cast == Move.THUNDER && altarPos != null && RuinCourt.active(s, altarPos, getUUID())
                && (StormBanks.stored(clouds.state()) < 2 || (severedHorns() & CombatMechanics.TEMPEST) == 0);
        if (chain.step() == Battle.Link.HEAVY || leadToPylon) {
            Component hint = chain.step() == Battle.Link.HEAVY
                    ? Component.translatable(leadToPylon ? "combat.jixue.triple_pylon" : "combat.jixue.triple",
                            Component.translatable(cast.title))
                    : Component.translatable("combat.jixue.final");
            for (ServerPlayer player : nearbyPlayers)
                player.sendOverlayMessage(hint);
        }
        switch (cast) {
        case SKYFALL -> soundAt(s, maneuvers.launch, DragonVoice.INHALE, 1.6F, .68F);
        case DASH, LANCE, FROST -> playSound(DragonVoice.INHALE, .90F, cast == Move.FROST ? .88F : 1F);
        case TAIL, RING, WAVE -> playSound(SoundEvents.BREEZE_SLIDE, 1.52F, .66F);
        case ECLIPSE -> playSound(DragonVoice.TEMPEST, .98F, 1F);
        case THUNDER -> soundAt(s, predictedFoe, SoundEvents.LIGHTNING_BOLT_THUNDER, .8F, .56F);
        default -> playSound(SoundEvents.AMETHYST_BLOCK_RESONATE, 1.65F, .78F + .09F * phase);
        }
        executor.warning(s);
    }

    void finishAttack(LivingEntity target, boolean openLane) {
        Move last = attack.move();
        if (awaitingDuelPass() && last == Move.DASH)
            duelBeat = 1;
        boolean escaped = last == Move.WAVE ? !hasLineOfSight(target) || rangeTo(target) > 21
                : maneuvers.trap != null && StrikeZone.horizontalSq(maneuvers.trap, target.position()) > switch (last) {
        case STAR -> 8 * 8;
        case PETAL -> 11 * 11;
        default -> 4.5 * 4.5;
        };
        if (attack.doubleJump()) {
            stance += 12;
            lastStancePressureTick = tickCount;
            if (stance >= stanceThreshold() && level() instanceof ServerLevel server) {
                shatter(server, target);
                return;
            }
        }
        if (answering != null && !chain.taughtLure())
            attack.credit(answering.caller());
        if (lastStand())
            attack.credit(target.getId());
        attack.finish(chain, target.hasEffect(ModEffects.FROST_MARK), escaped, isAscended(), openLane,
                stormCooldown <= 0 && !lastStand());
        if (last == Move.ECLIPSE && warded())
            attack.offerWard(chain);
        else
            attack.offerFlank(rangeTo(target), hasLineOfSight(target), chain,
                    last == Move.ECLIPSE && altarPos != null && altarPos.closerToCenterThan(target.position(), 12));
        if (attack.resting() && (last.lowPass() || last == Move.ECLIPSE))
            attack.delay(lastStand() ? 5 : 16);
        maneuvers.resyncOrbit = Battle.isRush(last);
        // Leave on the open side of the right-hand sweep, clear of the flank.
        if (last == Move.TAIL)
            maneuvers.orbitHand = -1;
        if (answering != null && vulnerableRest() && !attack.lastHit()) {
            maneuvers.goal = answering.point.add(maneuvers.axis.scale(3.6)).with(Direction.Axis.Y, maneuvers.ground + .75);
            // Commit to the marked line until the last hit check. Only then
            // bank toward the exposed cheek, without chasing a retreating caller.
            if (answeringPylon()) {
                Vec3 caller = level().getEntity(answering.caller) instanceof ServerPlayer player
                        ? player.position() : target.position();
                double back = clamp(answering.point.subtract(caller).dot(maneuvers.axis), 7.8, 10);
                maneuvers.goal = answering.point.subtract(maneuvers.axis.scale(back))
                        .with(Direction.Axis.Y, maneuvers.ground + .95);
            } else if (answeringLowPass() && level().getEntity(answering.caller) instanceof ServerPlayer caller) {
                Vec3 step = caller.position().subtract(answering.point).horizontal();
                Vec3 side = new Vec3(maneuvers.axis.z, 0, -maneuvers.axis.x);
                double slip = clamp(step.dot(side) * .5, -3.2, 3.2);
                maneuvers.goal = answering.point.add(maneuvers.axis.scale(.75)).add(side.scale(slip))
                        .with(Direction.Axis.Y, maneuvers.ground + .42);
            }
            exchanges.spawnUpdraft(answering.point.x, maneuvers.ground, answering.point.z);
        } else if ((lastStand() && attack.resting()) || vulnerableRest() || attack.closeRecovery()) {
            boolean close = closeRecovery();
            // Keep the exposed cheek on the inside of the court, clear of the parapet.
            boolean inward = close && altarPos != null;
            Vec3 from = inward ? Vec3.atBottomCenterOf(altarPos) : position();
            maneuvers.goal = PursuitPath.recoveryLanding(from, target.position(), maneuvers.orbitHand,
                    lastStand() || inward ? support() : maneuvers.ground, close);
            if (close && level() instanceof ServerLevel server) {
                // Check the full width once. Cruise lookahead beyond a stationary
                // target can otherwise lift the cheek onto a tower behind it.
                Vec3 low = CourtLanding.APPROACH.find(this, server, altarPos, maneuvers.goal, target.position(),
                        support() + 1.2);
                maneuvers.goal = low != null ? low : steering.safePoint(server, maneuvers.goal, .58);
                attack.allowApproach(position().distanceTo(maneuvers.goal));
            }
        } else if (maneuvers.resyncOrbit) {
            Vec3 ahead = steering.velocity.horizontalDistanceSqr() > .01 ? steering.velocity.horizontal().normalize() : maneuvers.axis;
            Vec3 right = new Vec3(ahead.z, 0, -ahead.x);
            // Keep a missed pass on the outgoing tangent during the echo.
            maneuvers.goal = position().add(ahead.scale(5.5)).add(right.scale(maneuvers.orbitHand * 5.2))
                    .with(Direction.Axis.Y, maneuvers.ground + 11.5);
        } else
            maneuvers.goal = null;
        // Steering and aerodynamic drag dissipate the remaining momentum on following ticks.
    }

    // Send once per participant. A high dive can start beyond positional sound range.
    void battleCue(SoundEvent sound, float volume, float pitch) {
        if (isSilent())
            return;
        for (ServerPlayer p : nearbyPlayers)
            if (p.level() == level() && p.isAlive() && !p.isSpectator())
                p.connection.send(new ClientboundSoundPacket(Holder.direct(sound), getSoundSource(),
                        p.getX(), p.getEyeY(), p.getZ(), volume, pitch, tickCount));
    }

    static final SoundEvent ICE_CRACK = SoundEvents.GLASS.breakSound()
            .map(sound -> sound.value()).orElse(SoundEvents.AMETHYST_BLOCK_CHIME);

    void soundAt(ServerLevel s, Vec3 at, SoundEvent sound, float volume, float pitch) {
        if (!isSilent())
            s.playSound(null, at.x, at.y, at.z, sound, getSoundSource(), volume, pitch);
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
            if (s.isLoaded(near) && s.isLoaded(far) && s.getBlockEntity(near) instanceof PylonEntity
                    && s.getBlockEntity(far) instanceof PylonEntity other) {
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

    boolean tracks(LivingEntity target) { return target.getUUID().equals(quarry); }

    boolean breakAfterStrike(ServerLevel level) {
        if (stance < stanceThreshold() || awaitingDuelPass())
            return false;
        shatter(level);
        return true;
    }

    void strikeArena(ServerLevel s, StrikeZone zone) {
        // The gate can stop the shoulders before the stone. Require a real
        // low pass across the inner approach and a clear path for the arc.
        if (answeringPylon() && zone.dashWake(answering.point.subtract(maneuvers.axis.scale(DragonManeuvers.PYLON_APPROACH)))
                && s.isLoaded(answering.pin) && s.getBlockEntity(answering.pin) instanceof PylonEntity pin
                && position().distanceToSqr(pin.tetherTip()) <= 9 * 9
                && s.clip(new ClipContext(getEyePosition(), pin.tetherTip(), ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS) {
            pin.charge(s, CombatMechanics.PYLON_CHARGE_DURATION);
            LightningBeam.send(s, getEyePosition(), pin.tetherTip());
        }
        // The released sky strike splits this guardian's wheel even if a parapet
        // catches the dive. Only physical contact above can deform the floor.
        if (zone.move() == Move.ECLIPSE && zone.age() == Battle.SLAM && altarPos != null)
            RuinCourt.breakWheel(s, altarPos, getUUID());
    }

    void resolveHit(ServerLevel s, LivingEntity f, Move cast, int age, StrikeZone.Contact contact) {
        Vec3 gap = f.position().subtract(maneuvers.launch).horizontal();
        boolean disrupted = attack.disrupted();
        boolean guardBroken = false;
        if (f instanceof ServerPlayer p) {
            if (resolution.catchLightning(s, p, cast, false, p.getUUID().equals(quarry))) {
                exchanges.reversal(p.getUUID()).returned = cast == Move.REBOUND;
                return;
            }
            if (deflect(s, p)) {
                if (p.getUUID().equals(quarry)) {
                    attack.credit(p.getId());
                    attack.counter();
                }
                contacts.record(p);
                if (contact == StrikeZone.Contact.FIRST_BITE || lastStand() && cast == Move.DASH) {
                    attack.credit(p.getId());
                    stance = stanceThreshold();
                }
                return;
            }
            guardBroken = resolution.breakGuard(s, p, cast);
        }
        if (!resolution.hurt(s, f, cast, disrupted, guardBroken))
            return;
        if (f instanceof ServerPlayer p) {
            anyPlayerDamaged = true;
            if (cast == Move.CYCLONE)
                WindEye.slam(p);
        }
        if (executor.heavyFrame && contact() == 0)
            sync.contact = 3;
        if (attack.move() == cast && f.getUUID().equals(quarry))
            attack.land();
        resolution.applyElements(s, f, cast);
        if (!exchanges.movementProtected(f.getUUID(), tickCount) && cast != Move.CYCLONE)
            StrikeResolution.knockBackTarget(f, gap, cast, age);
        contacts.record(f);
    }

}
