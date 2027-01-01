package dev.jixue.entity;

import dev.jixue.Jixue;
import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.FrostPattern;
import dev.jixue.combat.Presentation;
import dev.jixue.config.BossConfig;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.content.Setsu;
import dev.jixue.flight.Flight;
import dev.jixue.network.CombatFrame;
import dev.jixue.network.LightningBeam;
import dev.jixue.network.RideSignal;
import dev.jixue.network.StormSignal;
import dev.jixue.world.AltarEntity;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.PylonEntity;
import dev.jixue.world.RuinLayout;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.CommonHooks;

/** Keep package-level combat telemetry out of the shipping mod. */
public final class DuelTrace {
    private DuelTrace() {}

    public static void checkSummons(ServerPlayer player) {
        var level = player.level();
        for (var type : java.util.List.of(FrostPattern.TYPE, CombatFrame.TYPE, LightningBeam.TYPE,
                RideSignal.TYPE, StormSignal.TYPE))
            if (!player.connection.hasChannel(type))
                throw new IllegalStateException("Client channel unavailable: " + type.id());
        if (net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(Jixue.id("maiden")).isPresent())
            throw new IllegalStateException("Legacy maiden registered");

        var hand = InteractionHand.MAIN_HAND;
        var original = player.getItemInHand(hand);
        boolean installed = ModList.get().isLoaded("setsu");
        try {
            player.setItemInHand(hand, new ItemStack(ModItems.HEART));
            var result = ModItems.HEART.use(level, player, hand);
            var summoned = level.getEntities(player, player.getBoundingBox().inflate(6), Setsu::isMaiden);
            if (installed) {
                if (result != InteractionResult.SUCCESS || !player.getMainHandItem().isEmpty()
                        || summoned.size() != 1)
                    throw new IllegalStateException("Setsu summon failed");
                summoned.getFirst().discard();
            } else if (result != InteractionResult.FAIL || !summoned.isEmpty()
                    || !player.getMainHandItem().is(ModItems.HEART) || player.getMainHandItem().getCount() != 1)
                throw new IllegalStateException("Heart consumed without Setsu");
        } finally {
            player.setItemInHand(hand, original);
        }
        System.out.println("SUMMON_PASS setsu=" + installed + " patterns=true");
    }

    public static void checkRuins(ServerLevel level, BlockPos altar,
            String phase) {
        boolean active = !phase.equals("dormant");
        var east = altar.offset(21, 1, 0);
        var state = level.getBlockState(east);
        if (active ? !state.is(ModBlocks.RUIN_SEAL)
                || state.getCollisionShape(level, east).isEmpty() : !state.isAir())
            throw new IllegalStateException("Unexpected eastern seal at " + east + ": " + state);
        if (!level.getBlockState(altar.offset(-21, 1, 0)).is(Blocks.STONE_BRICKS))
            throw new IllegalStateException("Existing stone bricks were overwritten");
        if (phase.equals("wire")) {
            var player = level.players().getFirst();
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(east),
                    Direction.WEST, east, false);
            var a = (PylonEntity) level.getBlockEntity(altar.offset(11, 1, 0));
            var b = (PylonEntity) level.getBlockEntity(altar.offset(-11, 1, 0));
            a.discharge(level);
            b.discharge(level);
            a.charge(level, CombatMechanics.PYLON_CHARGE_DURATION);
            b.charge(level, CombatMechanics.PYLON_CHARGE_DURATION);
            if (a.linkedWith(b))
                throw new IllegalStateException("Natural charges armed a line");
            state.useWithoutItem(level, player, hit);
            if (level.getBlockState(east) != state)
                throw new IllegalStateException("Idle dragon spent an interrupt seal");
            player.setShiftKeyDown(true);
            try {
                state.useWithoutItem(level, player, hit);
                var spent = level.getBlockState(east);
                if (!spent.is(ModBlocks.RUIN_MASK) || !a.linkedWith(b) || !b.linkedWith(a))
                    throw new IllegalStateException("Seal did not link both pylons");
                a.discharge(level);
                a.charge(level, CombatMechanics.PYLON_CHARGE_DURATION);
                if (a.linkedWith(b))
                    throw new IllegalStateException("Recharging restored a spent link");
                a.discharge(level);
                spent.useWithoutItem(level, player, hit);
                if (a.isCharged())
                    throw new IllegalStateException("Seal was reusable");
            } finally {
                player.setShiftKeyDown(false);
            }
            level.setBlock(altar.offset(21, 0, 0), Blocks.BRICKS.defaultBlockState(), 3);
        }
        if (!active && !level.getBlockState(altar.offset(21, 0, 0)).is(Blocks.BRICKS))
            throw new IllegalStateException("Player replacement lost during cleanup");
        long count = java.util.Arrays.stream(RuinLayout.cells())
                .filter(c -> ModBlocks.isRuinBlock(level.getBlockState(altar.offset(c.offset())))).count();
        if (active ? count * 10 < RuinLayout.cells().length * 8 : count != 0)
            throw new IllegalStateException("Unexpected masonry count " + count);
        System.out.println("RUINS_PASS " + phase + " protected=true blocks=" + count);
    }

    private static WhiteDragon dragon(ServerPlayer player, BlockPos altar) {
        var boss = Jixue.find(player.level(), Vec3.atCenterOf(altar));
        if (boss == null)
            throw new IllegalStateException("No living dragon in the sanctum");
        return boss;
    }

    public static void checkForm(ServerPlayer player, BlockPos altar) {
        var boss = dragon(player, altar);
        if (boss.isAscended() != ((AltarEntity) player.level().getBlockEntity(altar)).isAscendedRitual())
            throw new IllegalStateException("Altar and dragon forms disagree");
        float size = boss.isAscended() ? 1.55f : 1.25f;
        if (Math.abs(boss.getBbWidth() - 1.95f * Flight.SIZE * size) > .001
                || Math.abs(boss.getBbHeight() - 2.25f * Flight.SIZE * size) > .001)
            throw new IllegalStateException("Dragon dimensions mismatch");
        var parts = player.level().getEntities(ModEntities.PART, boss.getBoundingBox().inflate(100),
                part -> part.isPartOf(boss));
        if (parts.size() != Flight.PART_COUNT)
            throw new IllegalStateException("Missing hitboxes " + parts.size());
        for (var part : parts) {
            float expected = size * (part.isWeakpoint() ? Flight.HEAD_FACTOR : 1);
            if (Math.abs(part.getBbWidth() - part.spec().width() * expected) > .001
                    || Math.abs(part.getBbHeight() - part.spec().height() * expected) > .001)
                throw new IllegalStateException("Hitbox mismatch " + part.slot());
        }
        System.out.printf("SCALE_PASS ascended=%b width=%.3f height=%.3f%n", boss.isAscended(),
                boss.getBbWidth(), boss.getBbHeight());
    }

    // Reduce the time to reach the phase thresholds. The real AI owns the transition and destruction.
    public static void strike(ServerPlayer player, BlockPos altar, float fraction) {
        var boss = dragon(player, altar);
        if (fraction >= 1) {
            finish(player, boss);
            return;
        }
        boss.setHealth(boss.getHealth() * (1 - fraction));
    }

    private static void finish(ServerPlayer player, WhiteDragon boss) {
        // Death-only fixtures have no combat AI. Use a player-attributed kill source
        // there, never a simulated counter or a fake LastStand flag.
        if (!boss.lastStand()) {
            var level = player.level();
            var kill = new net.minecraft.world.damagesource.DamageSource(level.damageSources().genericKill().typeHolder(), player);
            boss.hurtServer(level, kill, Float.MAX_VALUE);
            if (boss.isAlive())
                throw new IllegalStateException("Fixture kill rejected");
            return;
        }
        boss.setHealth(1);
        if (!damage(player, boss, boss.getMaxHealth()) || boss.isAlive())
            throw new IllegalStateException("Preview finishing blow was rejected");
    }

    // Simulate a projectile contact only while the real eye is open. Never bypass the ward.
    public static void shootWard(ServerPlayer player, WhiteDragon boss) {
        if (!boss.warded() || !Battle.eyeOpen(boss.clock()) || boss.casting() != Battle.Move.ECLIPSE.id)
            return;
        var level = player.level();
        for (var eye : level.getEntities(ModEntities.STORM_EYE, boss.getBoundingBox().inflate(96), e -> e.dragon == boss)) {
            if (boss.pierceEye(level, eye, player, player.getEyePosition(), true)) {
                if (!boss.lastStand() || !boss.isAlive())
                    throw new IllegalStateException("Eye shot failed to enter the final duel");
                System.out.println("DUEL_PASS ward=eye tick=" + boss.tickCount);
                return;
            }
        }
    }

    // Raw health pressure is calibrated to body armor so a complete encounter still fits the capture.
    public static boolean damage(ServerPlayer player, WhiteDragon boss, float budget) {
        float armor = CombatMechanics.armorMultiplier(boss.visualPhase(), false, false);
        return boss.hurtServer(player.level(), player.damageSources().playerAttack(player), budget / (.6F * armor));
    }

    public static void checkBreach(ServerPlayer player, BlockPos altar, boolean broken) {
        var level = player.level();
        var boss = dragon(player, altar);
        if (!boss.isAscended() || player.isCreative() || player.isSpectator() || !player.isAlive())
            throw new IllegalStateException("Expected a survival encounter with the ascended form");
        boolean chain = ModBlocks.isRuinBlock(level.getBlockState(altar.offset(-12, 19, -37)));
        boolean east = ModBlocks.isRuinBlock(level.getBlockState(altar.offset(45, 53, 0)));
        boolean north = ModBlocks.isRuinBlock(level.getBlockState(altar.offset(0, 59, -45)));
        boolean seal = ModBlocks.isRuinBlock(level.getBlockState(altar.offset(21, 1, 0)));
        if (chain == broken || east == broken || !north || !seal)
            throw new IllegalStateException("Breach mismatch broken=" + broken + " chain=" + chain + " east=" + east
                    + " north=" + north + " seal=" + seal + " hp=" + boss.getHealth());
        System.out.println("SCALE_PASS breach=" + broken + " north=true seal=true");
    }

    public static void breakStance(ServerPlayer player, BlockPos altar) {
        dragon(player, altar).onWispBacklash(player.level(), player, 1, 2000);
    }

    // Come in from the cheek, standing on actual terrain. Go through the normal melee and armor paths.
    public static int strikeEye(ServerPlayer player, BlockPos altar, boolean first) {
        var level = player.level();
        var boss = dragon(player, altar);
        if (boss.staggerTicks() == 0 || player.isCreative() || player.isSpectator())
            throw new IllegalStateException("Expected a staggered dragon and survival player");
        var skull = level.getEntities(ModEntities.PART, boss.getBoundingBox().inflate(18),
                p -> p.isPartOf(boss) && p.slot() == 1).getFirst();
        // A cheek can be over a bridge parapet. Sweep the reachable arc from both
        // sides and require real support, headroom and an unobstructed attack ray.
        for (int attempt = 0; attempt < 32; attempt++) {
            int side = attempt % 2 == 0 ? 1 : -1;
            Vec3 eye = boss.pupilPosition(side);
            Vec3 out = eye.subtract(boss.pupilPosition(-side)).multiply(1, 0, 1).normalize();
            double offset = switch (attempt / 2 % 4) {
                case 0 -> .65;
                case 1 -> -.25;
                case 2 -> 1.3;
                default -> 0;
            };
            double reach = switch (attempt / 8) {
                case 0 -> 1.9;
                case 1 -> 1.4;
                case 2 -> 1.05;
                default -> 2.35;
            };
            Vec3 spot = eye.add(out.scale(reach)).add(-out.z * side * offset, 0, out.x * side * offset);
            for (int y = (int) Math.floor(eye.y + 1); y >= eye.y - 4.6; y--) {
                BlockPos feet = BlockPos.containing(spot.x, y, spot.z);
                if (!level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())
                        || level.getBlockState(feet.below()).getCollisionShape(level, feet.below()).isEmpty())
                    continue;
                Vec3 from = new Vec3(spot.x, y + player.getEyeHeight(), spot.z);
                if (from.distanceTo(eye) > player.entityInteractionRange()
                        || skull.getBoundingBox().clip(from, eye).isEmpty()
                        || !level.noCollision(player, player.getBoundingBox().move(
                                spot.x - player.getX(), y - player.getY(), spot.z - player.getZ()))
                        || level.clip(new ClipContext(from, eye,
                                ClipContext.Block.COLLIDER,
                                ClipContext.Fluid.NONE, player)).getType()
                                != net.minecraft.world.phys.HitResult.Type.MISS)
                    continue;
                player.teleportTo(spot.x, y, spot.z);
                player.lookAt(EntityAnchorArgument.Anchor.EYES, eye);
                float hp = boss.getHealth();
                player.attack(skull);
                float dealt = hp - boss.getHealth();
                // Bare hand, skull scale 1, armor 10, toughness 4. Only the first hit of each break is 4.5x.
                float raw = first ? 4.5f : 2.75f;
                float expected = raw * (1 - (10 - raw / 3) / 25);
                if (Math.abs(dealt - expected) > .01f)
                    throw new IllegalStateException("Eye damage " + dealt + ", expected " + expected);
                System.out.printf("SCALE_PASS eye distance=%.2f height=%.2f damage=%.2f stagger=%d side=%d%n",
                        from.distanceTo(eye), eye.y - y, dealt, boss.staggerTicks(), side);
                return side;
            }
        }
        throw new IllegalStateException("No melee approach to either eye at " + boss.position()
                + ", eyes=" + boss.pupilPosition(1) + "/" + boss.pupilPosition(-1)
                + ", stagger=" + boss.staggerTicks() + ", blocked=" + boss.verticalCollision);
    }

    public static void checkHorns(ServerPlayer player, BlockPos altar, int expected) {
        var boss = dragon(player, altar);
        if (boss.severedHorns() != expected)
            throw new IllegalStateException("Expected mask=" + expected + ", got " + boss.severedHorns());
        System.out.println("SCALE_PASS horns mask=" + expected);
    }

    // Only the capture camera tracks the weak point. Blend across the brow when face-on.
    // Only the open-field fixture glances down. Keep the sanctum and cinematic
    // shots on the dragon, and never rotate the camera of a real player.
    public static Vec3 fieldFocus(WhiteDragon d, Vec3 camera) {
        var m = Battle.Move.fromCast(d.casting());
        if (m == null || d.clock() < -m.lead - 3 || d.clock() >= m.duration()
                || d.staggerTicks() > 0 || !d.isAlive())
            return focus(d, camera);
        Vec3 anchor = d.castOrigin();
        Vec3 target = switch (m) {
            case DASH, RING, TAIL, STAR, WAVE -> anchor;
            case LANCE -> d.sigils(0).size() == 4 ? anchor.add(d.sigils(0).get(2)) : anchor;
            case THUNDER, HAIL, PETAL -> d.sigils(0).isEmpty() ? null : anchor.add(d.sigils(0).getFirst());
            default -> null;
        };
        if (target == null)
            return focus(d, camera);
        // Looking exactly down on the player would spin the camera at each retarget.
        var delta = target.subtract(camera).horizontal();
        if (delta.lengthSqr() < 1)
            delta = d.position().subtract(camera).horizontal();
        return camera.add(delta.normalize().scale(Math.clamp(delta.length() * .42, 1.4, 4))).add(0, -1.26, 0);
    }

    public static Vec3 focus(WhiteDragon d, Vec3 camera) {
        Vec3 origin = d.position();
        int remaining = d.staggerTicks();
        if (remaining <= 0 || d.flight == null || !d.flight.hasPose())
            return origin;
        Vec3 left = d.flight.worldEye(origin, -1), right = d.flight.worldEye(origin, 1);
        double side = Math.clamp(.5 + (camera.distanceTo(left) - camera.distanceTo(right)) * .5, 0, 1);
        double blend = Math.clamp(Math.min(Presentation.STAGGER_DURATION - remaining, remaining) / 9., 0, 1);
        return origin.lerp(left.lerp(right, side), blend);
    }

    private static DragonPart part(WhiteDragon boss, int slot) {
        return boss.level().getEntities(ModEntities.PART, boss.getBoundingBox().inflate(80),
                p -> p.isPartOf(boss) && p.slot() == slot).getFirst();
    }

    private static void awaitLanding(MinecraftServer server, ServerPlayer player, WhiteDragon boss)
            throws Exception {
        int start = server.submit(() -> boss.tickCount).get();
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!server.submit(() -> {
            int elapsed = boss.tickCount - start;
            if (elapsed > AttackCycle.MAX_FALL_TICKS + 2 || !boss.isAlive() || !player.isAlive())
                throw new IllegalStateException("No landing window after " + elapsed + " ticks " + move(boss));
            return boss.staggerTicks() > 0 && boss.canMount(player);
        }).get()) {
            if (System.nanoTime() > deadline)
                throw new IllegalStateException("Landing timeout");
            Thread.sleep(25);
        }
    }

    private static void mount(ServerPlayer player, WhiteDragon boss) {
        var part = part(boss, 5);
        var from = part.center().add(2.35, -1, 0);
        useSpine(player, part, from);
    }

    // Start at the parry position. Use ordinary survival movement, vanilla crosshair
    // picking and a right-click packet, with no position changes during the approach.
    private static void runToSpine(int id, BlockPos altar) throws Exception {
        var mc = Minecraft.getInstance();
        class Approach {
            Vec3 start;
            int opened, lastUse = -100, slot = -1;
            double nearest = Double.MAX_VALUE;
            double run;

            boolean step() {
                var player = mc.player;
                var d = (WhiteDragon) mc.level.getEntity(id);
                if (slot >= 0 && d.carryingRider()) {
                    System.out.printf("DUEL_PASS mount slot=%d run=%.2f approachTicks=%d%n",
                            slot, run, lastUse - opened);
                    return true;
                }
                if (!d.lastStand() || d.posture() != 1 && d.staggerTicks() == 0) {
                    if (start != null && d.tickCount - lastUse > 6)
                        throw new IllegalStateException("Missed recovery " + move(d) + " closest=" + nearest
                                + " slot=" + slot + " player=" + player.position());
                    return false;
                }
                if (start == null) {
                    start = player.position();
                    opened = d.tickCount;
                }
                Vec3 eye = player.getEyePosition();
                var target = mc.level.getEntities(ModEntities.PART, d.getBoundingBox().inflate(45),
                        p -> p.isPartOf(d) && p.slot() >= 2 && p.slot() <= 6).stream()
                        .min(java.util.Comparator.comparingDouble(p -> p.getBoundingBox().distanceToSqr(eye)))
                        .orElseThrow();
                Vec3 delta = target.center().subtract(eye);
                nearest = Math.min(nearest, Math.sqrt(target.getBoundingBox().distanceToSqr(eye)));
                player.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
                player.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance())));
                boolean go = delta.horizontalDistance() > 1.8 && d.tickCount - lastUse > 3;
                mc.options.keyUp.setDown(go);
                mc.options.keySprint.setDown(go);
                if (player.onGround() && d.tickCount - lastUse > 3
                        && mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult hit
                        && hit.getEntity() instanceof DragonPart part && part.isPartOf(d) && part.slot() >= 2 && part.slot() <= 9
                        && player.level().getBlockState(player.blockPosition().below())
                                .is(Blocks.SNOW_BLOCK)) {
                    mc.options.keyUp.setDown(false);
                    mc.options.keySprint.setDown(false);
                    slot = part.slot();
                    run = player.position().subtract(start).horizontalDistance();
                    lastUse = d.tickCount;
                    System.out.printf("RIDE ground slot=%d reach=%.2f t=%d feet=%s%n",
                            slot, eye.distanceTo(hit.getLocation()), lastUse - opened, player.position());
                    KeyMapping.click(mc.options.keyUse.getDefaultKey());
                }
                return false;
            }
        }
        var run = new Approach();
        long until = System.nanoTime() + 18_000_000_000L;
        try {
            while (!mc.submit(run::step).get()) {
                if (System.nanoTime() > until)
                    throw new IllegalStateException("No reachable recovery, closest=" + run.nearest);
                Thread.sleep(27);
            }
        } finally {
            mc.submit(() -> {
                mc.options.keyUp.setDown(false);
                mc.options.keySprint.setDown(false);
            }).get();
        }
    }

    private static void useSpine(ServerPlayer player, DragonPart part, Vec3 from) {
        player.teleportTo(from.x, from.y, from.z);
        player.lookAt(EntityAnchorArgument.Anchor.EYES, part.center());
        if (part.getBoundingBox().distanceToSqr(player.getEyePosition()) > Math.pow(player.entityInteractionRange(), 2))
            throw new IllegalStateException("Out of reach");
        var hand = InteractionHand.MAIN_HAND;
        if (CommonHooks.onInteractEntity(player, part, hand, part.center().subtract(part.position()))
                != InteractionResult.SUCCESS)
            throw new IllegalStateException("Mount interaction rejected");
        player.swing(hand, player.getMainHandItem().getInteractAnimation(), true);
    }

    private static void meetClaw(MinecraftServer server, ServerPlayer player, WhiteDragon boss)
            throws Exception {
        var hand = InteractionHand.MAIN_HAND;
        var original = server.submit(() -> {
            var item = player.getItemInHand(hand);
            player.setItemInHand(hand, new ItemStack(net.minecraft.world.item.Items.SHIELD));
            return item;
        }).get();
        var mc = Minecraft.getInstance();
        int id = boss.getId();
        long until = System.nanoTime() + 16_000_000_000L;
        boolean raised = false;
        try {
            while (System.nanoTime() < until) {
                // Respond to the client-visible clock. Keep the actual use binding
                // down so vanilla sends a single press rather than repeated releases.
                if (!raised)
                    raised = mc.submit(() -> {
                        if (!(mc.level.getEntity(id) instanceof WhiteDragon d) || !d.lastStand()
                                || Battle.Move.fromCast(d.casting()) != Battle.Move.DASH || d.clock() < 1)
                            return false;
                        mc.options.keyUse.setDown(true);
                        mc.gameMode.useItem(mc.player, hand);
                        System.out.println("CLAW guard opened " + move(d));
                        return true;
                    }).get();
                boolean guardOpened = raised;
                boolean parried = server.submit(() -> {
                    if (!boss.lastStand())
                        return false;
                    if (guardOpened && boss.staggerTicks() > 0 && player.hasEffect(ModEffects.STORM_RESONANCE))
                        return true;
                    if (Battle.Move.fromCast(boss.casting()) != Battle.Move.DASH)
                        return false;
                    if (boss.clock() >= -6)
                        player.lookAt(EntityAnchorArgument.Anchor.EYES, boss.getEyePosition());
                    if (boss.clock() >= 12)
                        throw new IllegalStateException("Claw was not countered, guard=" + player.getTicksUsingItem()
                                + " distance=" + player.distanceTo(boss));
                    return false;
                }).get();
                if (parried) {
                    server.submit(() -> System.out.printf("DUEL_PASS parry shield=%d stagger=%d%n",
                            player.getTicksUsingItem(), boss.staggerTicks())).get();
                    return;
                }
                Thread.sleep(32);
            }
            throw new IllegalStateException(server.submit(() -> "No shield counter " + move(boss)
                    + " final=" + boss.lastStand() + " posture=" + boss.posture() + " hp=" + boss.getHealth()
                    + " dragon=" + boss.position() + " player=" + player.position()
                    + " guard=" + player.getTicksUsingItem() + " resonance="
                    + player.hasEffect(ModEffects.STORM_RESONANCE)).get());
        } finally {
            mc.submit(() -> {
                mc.options.keyUse.setDown(false);
                if (mc.player.isUsingItem())
                    mc.gameMode.releaseUsingItem(mc.player);
            }).get();
            server.submit(() -> {
                player.stopUsingItem();
                player.setItemInHand(hand, original);
            }).get();
        }
    }

    private static int fallingId, impacts;

    public static void checkLanding(Minecraft mc) {
        if (impacts == 0 && mc.level.getEntity(fallingId) instanceof WhiteDragon d && d.flight != null) {
            var events = d.flight.landings();
            int lastTick = 0, lastLink = -1;
            for (var hit : events) {
                // Final melee can begin its fall already touching the snow.
                if (Math.abs(hit.ground().y - 111) > .02 || hit.tick() <= lastTick || hit.link() <= lastLink)
                    throw new IllegalStateException("False contact " + hit);
                lastTick = hit.tick();
                lastLink = hit.link();
            }
            impacts = events.size();
            System.out.println("DUEL_PASS snow impacts=" + impacts + " ticks=" + events.stream()
                    .map(hit -> hit.link() + "@" + hit.tick()).toList());
        }
    }

    public static void verifyLanding() {
        if (impacts < 5 || impacts > 8)
            throw new IllegalStateException("Incomplete landing sequence, contacts=" + impacts);
    }

    // Feed a reproducible circular route to the live director. Stage HP and horn
    // state separately, then use the regular climbing and execution paths.
    public static void testPressure(MinecraftServer server, ServerPlayer player, BlockPos altar)
            throws Exception {
        var boss = server.submit(() -> {
            var d = dragon(player, altar);
            d.setHealth(d.getMaxHealth() * .60F);
            return d;
        }).get();
        class Lap {
            int start, last, wind, passive;
            Vec3 locked;
            Battle.Move lastMove;
            final StringBuilder moves = new StringBuilder();

            boolean advance() {
                if (!boss.isAlive() || !player.isAlive())
                    throw new IllegalStateException("Lost participant");
                if (boss.visualPhase() != 2 || boss.inRite() || last == boss.tickCount)
                    return false;
                last = boss.tickCount;
                if (start == 0)
                    start = last;
                double a = (last - start) * .022;
                player.teleportTo(boss.home.x + 12 * Math.cos(a), 111, boss.home.z + 12 * Math.sin(a));
                if (boss.canMount())
                    throw new IllegalStateException("Free mount while circling at " + (last - start));
                if (boss.chain.director.passiveOrbit() && passive == 0) {
                    passive = last - start;
                    if (passive < 80)
                        throw new IllegalStateException("Early intercept at " + passive);
                }
                var move = Battle.Move.fromCast(boss.casting());
                if (move != lastMove && move != null)
                    moves.append(last - start).append('/').append(move).append('@')
                            .append(Math.round(player.position().subtract(boss.position()).horizontalDistance())).append(' ');
                lastMove = move;
                if (boss.chain.step() != Battle.Link.INTERCEPT || move != Battle.Move.DASH)
                    return false;
                if (boss.clock() < 0) {
                    Vec3 mark = boss.castOrigin().add(boss.sigils(0).getFirst());
                    if (locked == null)
                        locked = mark;
                    if (locked.distanceToSqr(mark) > .01)
                        throw new IllegalStateException("Lane followed the player after lock");
                    wind = Math.max(wind, -boss.clock());
                    return false;
                }
                if (passive == 0 || wind < 22)
                    throw new IllegalStateException("Unannounced intercept " + wind);
                if (boss.clock() < Battle.DASH_WAKE)
                    return false;
                Vec3 axis = Vec3.directionFromRotation(0, boss.aim());
                double miss = player.position().subtract(locked.subtract(axis.scale(3))).horizontalDistance();
                if (miss > 2.2 || last - start - passive > 300)
                    throw new IllegalStateException("Late or off-route interception " + moves + " miss=" + miss
                            + " passive=" + passive + " wake=" + (last - start));
                System.out.printf("DUEL_PASS orbit passive=%d wake=%d wind=%d miss=%.2f freeMount=false moves=%s%n",
                        passive, last - start, wind, miss, moves);
                boss.sync.horns = CombatMechanics.BOTH_HORNS;
                boss.setHealth(boss.getMaxHealth() * Battle.WARD_FRACTION);
                return true;
            }
        }
        var lap = new Lap();
        long deadline = System.nanoTime() + 70_000_000_000L;
        while (!server.submit(lap::advance).get()) {
            if (System.nanoTime() > deadline)
                throw new IllegalStateException("No intercept, recognition tick=" + lap.passive + " moves=" + lap.moves);
            Thread.sleep(25);
        }
        while (!server.submit(() -> boss.warded() && !boss.inRite()).get()) {
            if (System.nanoTime() > deadline + 25_000_000_000L)
                throw new IllegalStateException("Ward never appeared");
            Thread.sleep(50);
        }
        server.submit(() -> breakStance(player, altar)).get();
        awaitLanding(server, player, boss);
        server.submit(() -> {
            if (!boss.warded() || !boss.canMount(player) || !boss.reverseScale())
                throw new IllegalStateException("No reverse scale window " + move(boss));
            mount(player, boss);
        }).get();
        var mc = Minecraft.getInstance();
        try {
            mc.submit(() -> mc.options.keyUp.setDown(true)).get();
            Thread.sleep(1820);
            if (!server.submit(() -> boss.warded() && boss.carryingRider()).get())
                throw new IllegalStateException("Premature ward bypass or lost rider");
            mc.submit(() -> KeyMapping.click(mc.options.keyAttack.getDefaultKey())).get();
            Thread.sleep(300);
            server.submit(() -> {
                if (!boss.isAlive() || !boss.lastStand() || !boss.reverseScale() || boss.carryingRider() || boss.canMount())
                    throw new IllegalStateException("Reverse scale did not lead into the duel " + move(boss));
                System.out.println("DUEL_PASS ward=reverse_scale freshSwing=true protectedFirstBeat=true");
            }).get();
        } finally {
            mc.submit(() -> mc.options.keyUp.setDown(false)).get();
        }
    }

    public static void testClimb(MinecraftServer server, ServerPlayer player, BlockPos altar)
            throws Exception {
        WhiteDragon boss = server.submit(() -> {
            var d = dragon(player, altar);
            if (d.terrain.allowed(player.level(), d) || player.isCreative() || player.isSpectator())
                throw new IllegalStateException("Expected protected survival trial");
            breakStance(player, altar);
            return d;
        }).get();
        var ids = server.submit(() -> java.util.Arrays.stream(boss.getParts()).mapToInt(DragonPart::getId).toArray()).get();
        Minecraft.getInstance().submit(() -> {
            var level = Minecraft.getInstance().level;
            var client = (WhiteDragon) level.getEntity(boss.getId());
            for (var part : client.getParts()) {
                if (!part.isPickable() || ids[part.slot()] != part.getId() || level.getEntity(part.getId()) != null)
                    throw new IllegalStateException("Mismatched multipart hitbox " + part.slot());
            }
            System.out.println("MULTIPART_PASS slots=" + ids.length);
        }).get();
        awaitLanding(server, player, boss);
        server.submit(() -> {
            mount(player, boss);
            player.setShiftKeyDown(true);
        }).get();
        Thread.sleep(320);
        server.submit(() -> {
            player.setShiftKeyDown(false);
            if (!player.hasEffect(MobEffects.SLOW_FALLING))
                throw new IllegalStateException("No safe dismount");
            player.removeEffect(MobEffects.SLOW_FALLING);
            player.teleportTo(.5, 111, 19.5);
            float max = boss.getMaxHealth();
            if (max != BossConfig.get().scaledMaxHealth(BossConfig.BASE_HEALTH, 1, true))
                throw new IllegalStateException("Capped health " + max);
            System.out.println("CLIMB maxHealth=" + max);
            boss.setHealth(max * Battle.WARD_FRACTION);
        }).get();
        long deadline = System.nanoTime() + 55_000_000_000L;
        while (!server.submit(() -> {
            shootWard(player, boss);
            return boss.lastStand();
        }).get()) {
            if (System.nanoTime() > deadline)
                throw new IllegalStateException("Ward did not open " + move(boss));
            Thread.sleep(50);
        }
        meetClaw(server, player, boss);
        runToSpine(boss.getId(), altar);
        int start = server.submit(() -> boss.tickCount).get();
        var mc = Minecraft.getInstance();
        long until = System.nanoTime() + 6_000_000_000L;
        try {
            while (server.submit(() -> boss.tickCount - start < 38).get()) {
                if (System.nanoTime() > until)
                    throw new IllegalStateException("Climb stalled");
                int age = server.submit(() -> boss.tickCount - start).get();
                mc.submit(() -> {
                    mc.options.keyUp.setDown(age >= 6 && age < 31);
                    mc.options.keyLeft.setDown(age >= 9 && age < 17);
                }).get();
                Thread.sleep(40);
            }
        } finally {
            mc.submit(() -> {
                mc.options.keyUp.setDown(false);
                mc.options.keyLeft.setDown(false);
            }).get();
        }
        server.submit(() -> {
            if (!boss.isAlive())
                throw new IllegalStateException("Executed without a new attack");
            DragonPart skull = part(boss, 1);
            double gap = player.distanceTo(skull);
            System.out.printf("DUEL_PASS ride ticks=%d gap=%.2f height=%.2f%n",
                    boss.tickCount - start, gap, player.getY() - altar.getY());
            if (!boss.carryingRider() || gap > 6 || player.getY() - altar.getY() > 10)
                throw new IllegalStateException("Lost the moving head");
        }).get();
        mc.submit(() -> KeyMapping.click(mc.options.keyAttack.getDefaultKey())).get();
        Thread.sleep(270);
        server.submit(() -> {
            if (boss.isAlive() || !player.hasEffect(MobEffects.SLOW_FALLING)
                    || boss.severedHorns() != CombatMechanics.TEMPEST)
                throw new IllegalStateException("Execution failed hp=" + boss.getHealth());
            for (var part : boss.getParts())
                if (part.isPickable() || part.isAttackable() || part.canBeHitByProjectile())
                    throw new IllegalStateException("Left a live hitbox " + part.slot());
            for (BlockPos tile : BlockPos.betweenClosed(altar.offset(-18, -1, -18), altar.offset(18, -1, 18)))
                if (!player.level().getBlockState(tile).is(Blocks.SNOW_BLOCK))
                    throw new IllegalStateException("Lost protected floor " + tile);
            System.out.println("DUEL_PASS release=true execution=true protected=true hitboxes=0");
            fallingId = boss.getId();
            impacts = 0;
            // A fixed world camera loses the head after a successful parry changes the orbit.
            Vec3 front = Vec3.directionFromRotation(0, boss.heading());
            Vec3 aim = boss.position().with(Direction.Axis.Y, altar.getY() + 4.0)
                    .subtract(front.scale(10));
            Vec3 eye = aim.add(front.scale(10)).add(front.z * 35, 14, -front.x * 35);
            player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
            player.teleportTo(eye.x, eye.y, eye.z);
            player.lookAt(EntityAnchorArgument.Anchor.EYES, aim);
        }).get();
    }

    public static String focusName(WhiteDragon d) {
        var target = d.currentTarget((ServerLevel) d.level());
        return target == null ? "none" : target.getType().toString();
    }

    // No scripted hits, stance breaks or pylons. Check that a grounded melee
    // player gets regular openings even with a closer non-attacking bystander.
    public static void air(ServerPlayer player, BlockPos altar) throws Exception {
        var server = Minecraft.getInstance().getSingleplayerServer();
        var d = server.submit(() -> dragon(player, altar)).get();
        var decoy = server.submit(() -> player.level().getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                player.getBoundingBox().move(0, 28, 0).inflate(1), e -> e != d && d.validTarget(e)).getFirst()).get();
        class Trial {
            int start, last, near, airborne, peak, low, openings, lastPass, longest, run, maxRun, samples, contested;
            double height;
            final StringBuilder moves = new StringBuilder();

            boolean sample() {
                if (last == d.tickCount)
                    return false;
                if (!d.isAlive() || !player.isAlive() || player.isCreative() || d.isAscended())
                    throw new IllegalStateException("Expected unassisted survival versus standard form");
                if (start == 0)
                    start = lastPass = d.tickCount;
                last = d.tickCount;
                traceContact(d);
                if (d.currentTarget(player.level()) != player)
                    throw new IllegalStateException("Lost participant to " + focusName(d) + " at tick " + last);
                if (d.validTarget(decoy) && decoy.distanceToSqr(d) + 220 < player.distanceToSqr(d))
                    contested++;
                samples++;
                Battle.Move cast = Battle.Move.fromCast(d.casting());
                if (cast != null && d.clock() < 0 && cast != previous)
                    moves.append(cast).append(' ');
                previous = cast;
                double h = d.getY() - altar.getY();
                height += h;
                // Phase one casts at nine blocks. Sixteen is the crest of its orbit.
                if (h >= 9)
                    airborne++;
                if (h >= 16)
                    peak++;
                if (h < 8)
                    low++;
                if (d.distanceToSqr(player) < 100) {
                    near++;
                    run++;
                    maxRun = Math.max(maxRun, run);
                } else
                    run = 0;
                if (h < 6 && d.distanceToSqr(player) < 15 * 15) {
                    if (last - lastPass > 45)
                        openings++;
                    lastPass = last;
                }
                longest = Math.max(longest, last - lastPass);
                return last - start >= 860;
            }
            Battle.Move previous;
        }
        var trial = new Trial();
        long until = System.nanoTime() + 68_000_000_000L;
        while (!server.submit(trial::sample).get()) {
            if (System.nanoTime() > until)
                throw new IllegalStateException("Air trial stalled");
            Thread.sleep(28);
        }
        String result = String.format("air samples=%d mean=%.2f high=%d low=%d close=%d maxClose=%d passes=%d longest=%d %s",
                trial.samples, trial.height / trial.samples, trial.airborne, trial.low, trial.near, trial.maxRun,
                trial.openings, trial.longest, trial.moves);
        result += " peak=" + trial.peak + " contested=" + trial.contested;
        if (trial.contested == 0 || trial.peak == 0 || trial.samples < 690 || trial.airborne * 2 < trial.samples || trial.low * 3 > trial.samples
                || trial.openings < 2 || trial.longest > 320 || trial.maxRun > 65)
            throw new IllegalStateException(result);
        System.out.println("DUEL_PASS " + result);
    }

    private record Clearance(int low, int rock, int solid, int raw, boolean aboveCliff) {}

    // The player drops twelve blocks down a narrow shaft between two stone terraces.
    // Compare against the original surface, including holes made during the fight.
    public static void ravine(Minecraft mc, ServerPlayer player, BlockPos altar) throws Exception {
        var server = mc.getSingleplayerServer();
        var boss = server.submit(() -> dragon(player, altar)).get();
        int start = server.submit(() -> boss.tickCount).get();
        int id = boss.getId();
        int samples = 0, worst = 0, under = 0, cliff = 0, overflights = 0;
        int solidFrames = 0, rawFrames = 0, serverFrames = 0;
        boolean returned = false;
        double min = Double.POSITIVE_INFINITY;
        long until = System.nanoTime() + 40_000_000_000L;
        while (System.nanoTime() < until) {
            int tick = server.submit(() -> boss.tickCount - start).get();
            if (tick >= 480)
                break;
            if (tick >= 230 && !returned) {
                server.submit(() -> player.teleportTo(-6.5, 111, 19.5)).get();
                returned = true;
            }
            double head = server.submit(() -> boss.getY() - altar.getY()).get();
            min = Math.min(head, min);
            boolean clipped = server.submit(() -> !boss.level().getEntities(ModEntities.PART,
                    boss.getBoundingBox().inflate(80), p -> p.isPartOf(boss) && boss.level()
                            .getBlockState(BlockPos.containing(p.center())).is(Blocks.STONE))
                    .isEmpty()).get();
            if (clipped)
                serverFrames++;
            boolean trace = cliff < 3 || tick % 10 == 0;
            Clearance sample = mc.submit(() -> {
                if (!(mc.level.getEntity(id) instanceof WhiteDragon d) || d.flight == null || !d.flight.hasPose())
                    throw new IllegalStateException("Missing dragon during ravine run");
                int low = 0, rock = 0, solid = 0, raw = 0;
                boolean over = false;
                Vec3 root = d.flight.solvedOrigin();
                for (int i = 0; i < Flight.LINKS; i++) {
                    Vec3 p = d.flight.worldLink(root, i);
                    Vec3 q = d.flight.worldLink(d.position(), i);
                    if (q.z > -20 && q.z < 62 && (q.x < -12.5 && q.x > -40 || q.x > 18.5 && q.x < 41)
                            && q.y < (q.x < 0 ? 120 : 118))
                        raw++;
                    if (p.y < altar.getY() - .02)
                        low++;
                    if (p.z > -20 && p.z < 62 && (p.x < -12.5 && p.x > -40 || p.x > 18.5 && p.x < 41)) {
                        over = true;
                        if (p.y < (p.x < 0 ? 120 : 118)) {
                            var state = d.level().getBlockState(BlockPos.containing(p));
                            if (!state.isAir())
                                solid++;
                            if (trace && rock == 0)
                                System.out.printf("CLIFF tick=%d link=%d xyz=(%.2f %.2f %.2f) floor=%.2f %s %s%n",
                                        tick, i, p.x, p.y, p.z, d.support(), move(d), state);
                            rock++;
                        }
                    }
                }
                return new Clearance(low, rock, solid, raw, over);
            }).get();
            worst = Math.max(worst, sample.low);
            if (sample.low > 0)
                under++;
            if (sample.aboveCliff)
                overflights++;
            if (sample.rock > 0)
                cliff++;
            if (sample.solid > 0)
                solidFrames++;
            if (sample.raw > 0)
                rawFrames++;
            samples++;
            Thread.sleep(49);
        }
        String result = String.format("ravine samples=%d minHead=%.2f buriedFrames=%d peak=%d cliffFrames=%d/%d",
                samples, min, under, worst, cliff, overflights)
                + " solid=" + solidFrames + " server=" + serverFrames + " raw=" + rawFrames;
        if (samples < 300 || !returned || worst != 0 || min < 0 || overflights < 20 || cliff != 0 || serverFrames != 0)
            throw new IllegalStateException(result);
        System.out.println("DUEL_PASS " + result);
    }

    // Replay observed finishes beyond a turret, above the player and beside the bamboo grove.
    public static void courtFall(ServerPlayer p, BlockPos altar, String trial) {
        var s = p.level();
        var d = ModEntities.DRAGON.create(s, net.minecraft.world.entity.EntitySpawnReason.TRIGGERED);
        boolean rim = trial.equals("RIM_TRIAL"), grove = trial.equals("BAMBOO_FALL_TRIAL");
        Vec3 pos = grove ? new Vec3(-2.206, 112.584, 20.431) :
                rim ? new Vec3(-14.3, 117, 5.13) : new Vec3(-3.75, 112.83, 19.29);
        float yaw = grove ? 134.94f : rim ? -60 : -43;
        d.configureEncounter(true, altar);
        d.snapTo(pos, yaw, 0);
        d.face(yaw);
        d.setNoAi(true);
        if (!s.addFreshEntity(d))
            throw new IllegalStateException("Court spawn was rejected");
        finish(p, d);
    }

    public static void fallenTerrain(ServerPlayer p, BlockPos altar) {
        var level = p.level();
        var bodies = level.getEntities(ModEntities.REMAINS, new net.minecraft.world.phys.AABB(altar).inflate(110),
                body -> !body.released());
        if (bodies.size() != 1 || !bodies.getFirst().isPickable())
            throw new IllegalStateException("Expected one usable body on the terrain, found " + bodies.size());
        var body = bodies.getFirst();
        var pose = body.pose();
        int buried = 0, grounded = 0, suspended = 0;
        double view = 100;
        var center = Vec3.ZERO;
        for (int i = 0; i < Flight.LINKS; i++) {
            int j = Flight.segment[i];
            var link = Flight.joint(pose, j, j);
            Vec3 point = body.position().add(link.x, link.y + Flight.RENDER_Y_OFFSET * pose.scale(), link.z);
            view = Math.min(view, point.distanceTo(p.getEyePosition()) - Flight.WORLD_RAD[i] * pose.scale());
            center = center.add(point);
            var at = BlockPos.containing(point);
            if (!level.getBlockState(at).getCollisionShape(level, at).isEmpty())
                buried++;
            double bottom = point.y - Flight.WORLD_RAD[i] * pose.scale();
            int y = net.minecraft.util.Mth.floor(bottom + .5);
            while (y > level.getMinY() && y > bottom - 9 && level.getBlockState(new BlockPos(at.getX(), y, at.getZ())).isAir())
                y--;
            if (bottom - y - 1 < 1.5) grounded++;
            if (bottom - y - 1 > 5) suspended++;
        }
        String report = "terrain remains grounded=" + grounded + "/" + Flight.LINKS + " high=" + suspended
                + " buried=" + buried + " neck=" + body.knot();
        if (level.getBlockEntity(altar) instanceof AltarEntity a && a.hasCourt(level)) {
            var skull = Flight.joint(pose, Flight.segment[0], Flight.segment[0]);
            var head = body.position().add(skull.x, 0, skull.z);
            double radius = head.subtract(Vec3.atBottomCenterOf(altar)).horizontalDistance();
            double clearance = head.subtract(p.position()).horizontalDistance();
            report += " radius=" + radius + " player=" + clearance + " camera=" + view;
            if (grounded < 65 || suspended > 4 || radius > 9 || !p.isSpectator() && clearance < 5)
                throw new IllegalStateException(report);
        }
        if (buried != 0 || grounded < 32)
            throw new IllegalStateException(report);
        System.out.println("DUEL_PASS " + report);
        if (p.isSpectator()) {
            center = center.scale(1. / Flight.LINKS);
            p.teleportTo(center.x + 18, center.y + 23, center.z - 26);
            p.lookAt(EntityAnchorArgument.Anchor.EYES, center);
        }
    }

    public static boolean plunging(WhiteDragon d) {
        return Battle.Move.fromCast(d.casting()) == Battle.Move.ECLIPSE && d.clock() >= 0;
    }

    public static boolean lastStand(WhiteDragon d) {
        if (!d.lastStand())
            return false;
        var cast = Battle.Move.fromCast(d.casting());
        if (cast != null && d.clock() < cast.duration() && cast != Battle.Move.DASH && cast != Battle.Move.LANCE
                && cast != Battle.Move.WAVE && cast != Battle.Move.TAIL)
            throw new IllegalStateException("Spell during final melee: " + cast);
        return true;
    }

    public static boolean victory(WhiteDragon d) {
        return !d.isAlive() && Presentation.cueKind(d.cuePacked()) == Presentation.DEATH;
    }

    public static int lostRim(WhiteDragon d, BlockPos altar) {
        int count = 0;
        for (var c : RuinLayout.brokenRim())
            if (!ModBlocks.isRuinBlock(d.level().getBlockState(altar.offset(c.offset()))))
                count++;
        return count;
    }

    public static boolean aftershock(WhiteDragon d) {
        return Battle.Move.fromCast(d.casting()) == Battle.Move.ECLIPSE && d.clock() >= Battle.AFTERSHOCK;
    }

    public static void traceContact(WhiteDragon d) {
        var cast = Battle.Move.fromCast(d.casting());
        if (cast == Battle.Move.ECLIPSE && d.clock() == Battle.SLAM
                || cast == Battle.Move.WAVE && d.clock() >= 0 && cast.pulse(d.clock())) {
            Vec3 delta = d.position().subtract(d.castOrigin());
            System.out.printf("CONTACT %s t=%d offset=%.2f above=%.2f collision=%b%n", cast,
                    d.tickCount, delta.horizontalDistance(), delta.y, d.horizontalCollision || d.verticalCollision);
        }
    }

    // Use the original walkable plane, not the bottom of a hole dug by the dragon.
    public static int clearance(java.io.PrintWriter log, WhiteDragon d, BlockPos altar, boolean field, Vec3 eye) {
        Flight pose = d.flight;
        if (pose == null || !pose.hasPose()) {
            log.print(",,,,,,,");
            return 0;
        }
        double lowest = Double.POSITIVE_INFINITY, belly = Double.POSITIVE_INFINITY;
        int buried = 0;
        Vec3 root = pose.solvedOrigin();
        for (int i = 0; i < Flight.LINKS; i++) {
            Vec3 p = pose.worldLink(root, i);
            double dx = p.x - altar.getX() - .5, dz = p.z - altar.getZ() - .5;
            if (!field && dx * dx + dz * dz > 15 * 15)
                continue;
            double height = p.y - altar.getY();
            lowest = Math.min(lowest, height);
            belly = Math.min(belly, height - Flight.WORLD_RAD[i] * d.bodyScale());
            if (height < 0)
                buried++;
        }
        log.print("," + lowest + "," + belly + "," + buried + "," + pose.worldSnout(root).distanceTo(eye)
                + "," + pose.worldSkull(root).distanceTo(eye) + "," + d.posture() + "," + d.tickCount);
        return buried;
    }

    public static int lowerWalls(WhiteDragon d, BlockPos altar) {
        int count = 0;
        for (BlockPos p : RuinLayout.lowerWalls())
            if (ModBlocks.isRuinBlock(d.level().getBlockState(altar.offset(p))))
                count++;
        for (var direction : Direction.Plane.HORIZONTAL) {
            var bridge = altar.relative(direction, 21);
            if (!ModBlocks.isRuinBlock(d.level().getBlockState(bridge.above()))
                    || !ModBlocks.isRuinBlock(d.level().getBlockState(bridge.below())))
                throw new IllegalStateException("Lost seal or bridge at " + bridge);
        }
        return count;
    }

    public static int banks(WhiteDragon d, BlockPos player) {
        if (Battle.Move.fromCast(d.casting()) != Battle.Move.HAIL || d.clock() != 6)
            return 0;
        int count = 0;
        for (var p : BlockPos.betweenClosed(player.offset(-8, -2, -8), player.offset(8, 2, 8)))
            if (d.level().getBlockState(p).is(ModBlocks.RIME_BANK))
                count++;
        return count;
    }

    public static String move(WhiteDragon dragon) {
        Battle.Move cast = Battle.Move.fromCast(dragon.casting());
        return (cast == null ? "-" : cast.name()) + "," + dragon.clock() + "," + dragon.staggerTicks();
    }
}
