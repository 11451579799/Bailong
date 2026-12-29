package dev.jixue.entity;

import dev.jixue.combat.Presentation;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.flight.Flight;
import dev.jixue.flight.RenderPose;
import dev.jixue.world.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.level.storage.*;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A single saved, inert body. Its only pickable volume is the gold scale at the neck. */
public final class DragonRemains extends Entity {
    private static final EntityDataAccessor<String> POSE = SynchedEntityData.defineId(DragonRemains.class,
            EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> FORM = integer(), SOURCE = integer(), HOLDER = integer(), PULL = integer();
    private static final EntityDataAccessor<Long> RELEASE = SynchedEntityData.defineId(DragonRemains.class,
            EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> FALLEN_AT = SynchedEntityData.defineId(DragonRemains.class,
            EntityDataSerializers.LONG);
    static final int DISSOLVE = 86;
    private static final double KNOT_HEIGHT = 2.16;
    private static final int BOW_TICKS = 42;
    private RenderPose rest;
    private double startRadius;
    private int heldTicks, sounded;
    private boolean bow;
    // Local visual selection only. Never persists, consumes a body, or changes drops.
    public boolean markerOnly;
    public boolean passThrough;

    private static EntityDataAccessor<Integer> integer() {
        return SynchedEntityData.defineId(DragonRemains.class, EntityDataSerializers.INT);
    }

    public DragonRemains(EntityType<? extends DragonRemains> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
    }

    static int leave(ServerLevel level, WhiteDragon dragon, RenderPose pose) {
        DragonRemains body = ModEntities.REMAINS.create(level, EntitySpawnReason.TRIGGERED);
        if (body == null)
            return 0;
        Scale scale = findScale(level, dragon.position(), pose);
        body.snapTo(dragon.position().add(scale.offset), dragon.heading(), 0);
        pose = pose.relativeTo(scale.offset);
        body.entityData.set(FORM, dragon.severedHorns() | (dragon.isAscended() ? 4 : 0) | (scale.link << 3));
        body.entityData.set(POSE, pose.encode());
        body.entityData.set(SOURCE, dragon.getId());
        body.entityData.set(FALLEN_AT, level.getGameTime());
        body.rest = pose;
        return level.addFreshEntity(body) ? body.getId() : 0;
    }

    // Rebase the saved pose on a reachable scale beside the actual neck. The
    // skeleton stays put even if a pillar forces the scale onto the other side.
    private record Scale(Vec3 offset, int link) {}

    private static Scale findScale(ServerLevel level, Vec3 origin, RenderPose pose) {
        Scale best = new Scale(Vec3.ZERO, 2);
        double bestScore = Double.NEGATIVE_INFINITY;
        // Compare the approach and the four-block retreat, not just the scale.
        // On a coiled dragon one side can lead straight into the middle of the tail.
        Vec3[] spine = new Vec3[Flight.LINKS];
        for (int i = 10; i < spine.length; i += 3) {
            int part = Flight.segment[i];
            var p = Flight.joint(pose, part, part);
            spine[i] = new Vec3(p.x, 0, p.z);
        }
        for (int link = 2; link <= 8; link += 2) {
            int a = Flight.segment[link], b = Flight.segment[link + 2];
            var root = Flight.joint(pose, a, a);
            var next = Flight.joint(pose, b, b);
            Vec3 side = new Vec3(next.z - root.z, 0, root.x - next.x).normalize();
            for (int sign = 1; sign >= -1; sign -= 2) {
                Vec3 outward = side.scale(sign);
                Vec3 offset = outward.scale(Flight.WORLD_RAD[link] * pose.scale() + 1.04).add(root.x, 0, root.z);
                Vec3 point = origin.add(offset).add(0, KNOT_HEIGHT, 0);
                if (!level.noCollision(AABB.ofSize(point, 1.15, 1.9, 1.15)))
                    continue;
                double clear = 9;
                for (int i = 10; i < spine.length; i += 3) {
                    Vec3 d = spine[i].subtract(offset);
                    double along = Math.clamp(d.dot(outward), 1, 8);
                    clear = Math.min(clear, d.subtract(outward.scale(along)).length() - Flight.WORLD_RAD[i] * pose.scale());
                }
                double score = clear - .6 * link;
                for (int step = 3; step <= 7; step += 2) {
                    Vec3 feet = origin.add(offset).add(outward.scale(step));
                    if (!level.noCollision(AABB.ofSize(feet.add(0, 1, 0), .8, 1.9, .8)))
                        score -= 5;
                    if (level.getBlockState(BlockPos.containing(feet.add(0, -.25, 0))).isAir())
                        score -= 3;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = new Scale(offset, link);
                }
            }
        }
        return best;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        b.define(FORM, 0);
        b.define(POSE, "");
        b.define(SOURCE, -1);
        b.define(HOLDER, -1);
        b.define(PULL, 0);
        b.define(RELEASE, -1L);
        b.define(FALLEN_AT, 0L);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        out.putInt("Form", entityData.get(FORM));
        out.putString("RestPose", entityData.get(POSE));
        out.putLong("Release", entityData.get(RELEASE));
        out.putLong("FallenAt", fallenAt());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        entityData.set(FORM, in.getIntOr("Form", 0) & 127);
        entityData.set(POSE, in.getStringOr("RestPose", ""));
        entityData.set(RELEASE, in.getLongOr("Release", -1));
        entityData.set(FALLEN_AT, in.getLongOr("FallenAt", 0));
        // Numeric entity IDs are session-local. Interrupted pulls are free to retry.
        rest = null;
    }

    public RenderPose pose() {
        if (rest == null)
            rest = RenderPose.decode(entityData.get(POSE), Flight.encounterScale(ascended()));
        return rest;
    }

    public boolean ascended() { return (entityData.get(FORM) & 4) != 0; }
    public int severed() { return entityData.get(FORM) & 3; }
    public int neckLink() { return Math.clamp(entityData.get(FORM) >> 3, 2, 8); }
    public int holder() { return entityData.get(HOLDER); }
    public long fallenAt() { return entityData.get(FALLEN_AT); }
    public int pull() { return entityData.get(PULL); }
    public boolean released() { return entityData.get(RELEASE) >= 0; }
    public double releaseTicks(float partial) {
        return released() ? Math.max(0, level().getGameTime() - entityData.get(RELEASE) + partial) : 0;
    }
    public double fade(float partial) {
        return Math.min(1, releaseTicks(partial) / DISSOLVE);
    }

    public boolean waiting() {
        int id = entityData.get(SOURCE);
        return id >= 0 && level().getEntity(id) instanceof WhiteDragon d && !d.isAlive() && !d.isRemoved();
    }

    public Vec3 knot() { return position().add(0, KNOT_HEIGHT, 0); }

    @Override public boolean isPickable() { return !passThrough && !released(); }
    @Override public boolean isAttackable() { return false; }
    @Override public boolean canBeHitByProjectile() { return false; }
    @Override public boolean hurtServer(ServerLevel s, DamageSource damage, float amount) { return false; }
    @Override public boolean isIgnoringBlockTriggers() { return true; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE_ENTITY; }

    @Override
    public InteractionResult interact(Player who, InteractionHand hand, Vec3 hit) {
        if (hand != InteractionHand.MAIN_HAND || !isPickable() || who.isSpectator())
            return InteractionResult.PASS;
        if (!(who instanceof ServerPlayer player))
            return InteractionResult.SUCCESS;
        if (!player.getMainHandItem().isEmpty()) {
            player.sendOverlayMessage(Component.translatable("combat.jixue.grip"));
            return InteractionResult.SUCCESS;
        }
        if (holder() >= 0) {
            if (holder() != player.getId())
                player.sendOverlayMessage(Component.translatable("combat.jixue.occupied"));
            return InteractionResult.SUCCESS;
        }
        if (player.level() != level() || !player.isAlive() || !canReach(player))
            return InteractionResult.FAIL;
        entityData.set(HOLDER, player.getId());
        bow = player.isShiftKeyDown();
        entityData.set(PULL, bow ? -1 : 0);
        startRadius = radius(player);
        heldTicks = sounded = 0;
        chime(player.level(), .68F);
        return InteractionResult.SUCCESS;
    }

    private boolean canReach(ServerPlayer p) {
        return getBoundingBox().distanceToSqr(p.getEyePosition()) <= Math.pow(p.entityInteractionRange() + .2, 2)
                && clearLine(p);
    }

    private boolean clearLine(ServerPlayer p) {
        Vec3 eye = p.getEyePosition();
        return clearRay(p, eye, knot()) || clearRay(p, eye, position().add(0, 1.2, 0));
    }

    private boolean clearRay(ServerPlayer p, Vec3 from, Vec3 to) {
        return level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    private double radius(Player p) {
        return Math.hypot(p.getX() - getX(), p.getZ() - getZ());
    }

    private void chime(ServerLevel s, float pitch) {
        s.playSound(null, getX(), getY() + 1, getZ(), SoundEvents.AMETHYST_BLOCK_RESONATE,
                SoundSource.NEUTRAL, 1.1F, pitch);
    }

    private void stop() {
        entityData.set(HOLDER, -1);
        entityData.set(PULL, 0);
        heldTicks = 0;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel s))
            return;
        if (pose() == null) {
            discard();
            return;
        }
        if (released()) {
            // Retain the endpoint for the short, visible recoil. The body has
            // already been spent and can never start a second interaction.
            if (holder() >= 0 && releaseTicks(0) >= Presentation.RECOIL_TICKS)
                stop();
            if (releaseTicks(0) >= DISSOLVE)
                discard();
            return;
        }
        if (!waiting() && entityData.get(SOURCE) >= 0)
            entityData.set(SOURCE, -1);
        if (holder() < 0)
            return;
        Entity actor = s.getEntity(holder());
        if (!(actor instanceof ServerPlayer p) || !p.isAlive() || p.isSpectator() || !p.getMainHandItem().isEmpty()
                || p.isShiftKeyDown() != bow || ++heldTicks > 260 || p.distanceToSqr(this) > 12 * 12
                || (bow ? !canReach(p) : !clearLine(p))) {
            stop();
            if (actor instanceof ServerPlayer sp)
                sp.sendOverlayMessage(Component.translatable("combat.jixue.released"));
            return;
        }
        int progress = bow ? -100 * heldTicks / BOW_TICKS : Presentation.sinewPull(radius(p) - startRadius, heldTicks);
        entityData.set(PULL, progress);
        int stage = Presentation.sinewStage(Math.abs(progress));
        if (stage > sounded && stage < 3) {
            sounded = stage;
            if (bow)
                chime(s, .85f + stage * .18f);
            else
                s.playSound(null, getX(), getY() + KNOT_HEIGHT, getZ(), DragonVoice.STRAIN,
                        SoundSource.NEUTRAL, .83f, stage == 1 ? .83f : 1.12f);
        }
        if (Math.abs(progress) >= 100) {
            // Commit the one-way state before inventory or sound callbacks.
            entityData.set(RELEASE, s.getGameTime());
            if (!bow) {
                ItemStack prize = new ItemStack(ModItems.DRAGON_SINEW);
                if (!p.getInventory().add(prize))
                    p.spawnAtLocation(s, prize);
                p.sendOverlayMessage(Component.translatable("combat.jixue.leap"));
            } else {
                stop();
                ModBlocks.farewell(p, blockPosition());
            }
            s.sendParticles(ParticleTypes.END_ROD, getX(), getY() + KNOT_HEIGHT, getZ(), bow ? 26 : 12,
                    .42, .42, .42, .07);
            s.playSound(null, getX(), getY() + KNOT_HEIGHT, getZ(),
                    bow ? SoundEvents.AMETHYST_BLOCK_CHIME : DragonVoice.UNBIND,
                    SoundSource.NEUTRAL, 1.25F, bow ? .8F : .95F);
        }
    }
}
