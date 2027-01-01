package dev.jixue.entity;

import dev.jixue.Jixue;
import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.content.ModEffects;
import dev.jixue.content.ModEntities;
import dev.jixue.flight.Flight;
import dev.jixue.flight.FlightCollider;
import dev.jixue.world.AltarEntity;
import dev.jixue.world.ModBlocks;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrackingIceBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.joml.Vector3f;

/** Stage the next legal opener. The dragon still chooses, aims and executes each move. */
public final class IceTrial {
    private final boolean bloom;
    private volatile boolean star;
    private boolean petal;
    private WhiteDragon dragon;
    private volatile boolean breath;
    private boolean hail;
    private boolean sideView;
    private int tick = -1;

    public IceTrial(boolean bloom) {
        this.bloom = bloom;
    }

    private static void checkCollision(ServerLevel level, BlockPos pos) {
        var collider = new FlightCollider.LevelCollider(level, 1);
        var push = new org.joml.Vector3f();
        double x = pos.getX() + .5, y = pos.getY(), z = pos.getZ() + .5;
        collider.beginTick();
        if (collider.resolve(x, y + .6, z, .2f, push))
            throw new IllegalStateException("Unexpected sky contact");
        level.setBlockAndUpdate(pos, Blocks.STONE_SLAB.defaultBlockState());
        collider.beginTick();
        if (!collider.resolve(x, y + .6, z, .2f, push) || Math.abs(push.y - .1) > .001)
            throw new IllegalStateException("Missed slab " + push);
        // Probe the slab from the adjacent negative-X chunk, outside the smoothed floor.
        if (!collider.resolve(x - 1.1, y + .25, z, .7f, push) || Math.abs(push.x + .1) > .001)
            throw new IllegalStateException("Missed cross-chunk side " + push);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        collider.beginTick();
        if (collider.resolve(x, y + .6, z, .2f, push))
            throw new IllegalStateException("Stale collision after removal");
        level.setBlockAndUpdate(pos.below(), Blocks.DIRT.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.BAMBOO.defaultBlockState());
        collider.beginTick();
        if (!collider.resolve(x, y + 1.15, z, .55f, push))
            throw new IllegalStateException("Lost live bamboo collision");
        collider.beginTick(true);
        if (collider.resolve(x, y + 1.15, z, .55f, push)
                || !collider.resolve(x, y + .8, z, .55f, push) || push.y != 0 || push.lengthSquared() == 0
                || !level.getBlockState(pos).is(Blocks.BAMBOO))
            throw new IllegalStateException("Falling coil perched on or destroyed bamboo");
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
        System.out.println("DUEL_PASS collision sky=true slab=true cross_chunk=true removal=true");
    }

    // Time only the sweep. Wall construction and the independent count stay outside it.
    private static void checkBreach(ServerLevel level, BlockPos wall) {
        var boss = ModEntities.DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        boss.configureEncounter(true, null);
        boss.setSupport(wall.getY() - 4);
        var terrain = new DragonTerrain();
        var links = new Vector3f[Flight.LINKS];
        for (int i = 0; i < links.length; i++)
            links[i] = new Vector3f(0, -Flight.RENDER_Y_OFFSET, i * .48f);
        var travel = new Vector3f(1, 0, 0);
        Vec3 origin = Vec3.atCenterOf(wall);
        var cells = BlockPos.betweenClosed(wall.offset(0, -1, -1), wall.offset(0, 1, 3));
        var guard = wall.west();
        level.setBlockAndUpdate(guard, Blocks.OBSIDIAN.defaultBlockState());
        long[] nanos = new long[64];
        int edits = 0;
        for (int i = -32; i < nanos.length; i++) {
            for (var pos : cells)
                level.setBlockAndUpdate(pos.immutable(), Blocks.STONE.defaultBlockState());
            boss.tickCount++;
            long start = System.nanoTime();
            boolean changed = terrain.clearSpine(level, boss, origin, links, links, travel);
            long elapsed = System.nanoTime() - start;
            int removed = 0;
            for (var pos : cells)
                if (level.isEmptyBlock(pos))
                    removed++;
            if (changed != (removed > 0) || !level.getBlockState(guard).is(Blocks.OBSIDIAN))
                throw new IllegalStateException("Invalid breach or protected block removed");
            if (i >= 0) {
                nanos[i] = elapsed;
                edits += removed;
            }
        }
        if (edits == 0)
            throw new IllegalStateException("Moving spine never reached the wall");
        java.util.Arrays.sort(nanos);
        System.out.printf("DUEL_PASS breach edits=%d median_us=%d p95_us=%d%n", edits, nanos[32]/1000, nanos[60]/1000);
        for (var pos : cells)
            level.setBlockAndUpdate(pos.immutable(), Blocks.STONE.defaultBlockState());
        checkProtection(level, boss, origin, links, travel, wall);
        boss.tickCount++;
        if (!boss.terrain.clearSpine(level, boss, origin, links, links, travel))
            throw new IllegalStateException("Veto persisted after tick and listener removal");
    }

    private static void checkProtection(ServerLevel level, WhiteDragon boss, Vec3 origin, Vector3f[] links,
            Vector3f travel, BlockPos wall) {
        class Counts { int rules, places; }
        var events = new Counts();
        var denied = new java.util.HashSet<BlockPos>();
        Consumer<EntityMobGriefingEvent> rule = event -> {
            if (event.getEntity() == boss)
                event.setCanGrief(++events.rules > 1);
        };
        Consumer<LivingDestroyBlockEvent> stopBreak = event -> {
            if (event.getEntity() == boss) {
                if (!denied.add(event.getPos().immutable()))
                    throw new IllegalStateException("Duplicate veto for " + event.getPos());
                event.setCanceled(true);
            }
        };
        Consumer<BlockEvent.EntityPlaceEvent> stopPlace = event -> {
            if (event.getEntity() == boss) {
                events.places++;
                event.setCanceled(true);
            }
        };
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(EntityMobGriefingEvent.class, rule);
        bus.addListener(LivingDestroyBlockEvent.class, stopBreak);
        bus.addListener(BlockEvent.EntityPlaceEvent.class, stopPlace);
        try {
            boss.tickCount++;
            var terrain = boss.terrain;
            if (terrain.clearSpine(level, boss, origin, links, links, travel)
                    || terrain.allowed(level, boss) || events.rules != 1 || !denied.isEmpty())
                throw new IllegalStateException("Griefing veto was ignored or queried twice");
            boss.tickCount++;
            if (!terrain.allowed(level, boss) || terrain.clearSpine(level, boss, origin, links, links, travel)
                    || events.rules != 2 || denied.isEmpty() || !level.getBlockState(wall).is(Blocks.STONE))
                throw new IllegalStateException("Block veto failed or permission leaked across ticks");
            var sky = wall.above(2);
            if (DragonTerrain.place(level, boss, sky, Blocks.ICE.defaultBlockState())
                    || events.places != 1 || !level.isEmptyBlock(sky))
                throw new IllegalStateException("Placement veto failed");
            System.out.printf("DUEL_PASS protection queries=%d cancelled_breaks=%d cancelled_places=%d%n",
                    events.rules, denied.size(), events.places);
        } finally {
            bus.unregister(stopPlace);
            bus.unregister(stopBreak);
            bus.unregister(rule);
        }
    }

    static void checkMechanics(ServerLevel level, BlockPos center, String beat) {
        if (beat.equals("ICE_BREACH")) {
            checkBreach(level, center.above(20));
            return;
        }
        if (beat.equals("ICE_START"))
            checkCollision(level, center.above(6));
        BlockPos left = center.west(3), right = center.east(3);
        if (beat.equals("ICE_RIDGE")) {
            if (!(level.getBlockEntity(center) instanceof AltarEntity))
                throw new IllegalStateException("Ridge fixture missing its altar at " + center);
            var boss = ModEntities.DRAGON.create(level, EntitySpawnReason.TRIGGERED);
            boss.configureEncounter(false, center);
            var terrain = new DragonTerrain();
            var parts = new DragonPart[0];
            for (int tick = 0; tick <= 14; tick++) {
                boss.tickCount = tick;
                terrain.tick(level, boss, parts, true, tick == 0 ? Vec3.atBottomCenterOf(center) : null, tick);
            }
            int brittle = 0, crystals = 0, lower = 0;
            for (var pos : BlockPos.betweenClosed(center.offset(-10, -2, -10), center.offset(10, 3, 10))) {
                var state = level.getBlockState(pos);
                if (!state.is(Blocks.BRITTLE_ICE) && !state.is(Blocks.ICE_CRYSTAL) && !state.is(Blocks.PACKED_ICE))
                    continue;
                if (pos.getX() == center.getX() || pos.getZ() == center.getZ())
                    throw new IllegalStateException("Blocked lightning lane " + pos);
                if (pos.getY() < center.getY())
                    lower++;
                if (level.isEmptyBlock(pos.below()))
                    throw new IllegalStateException("Floating ice ridge " + pos);
                if (state.is(Blocks.BRITTLE_ICE))
                    brittle++;
                if (state.is(Blocks.ICE_CRYSTAL))
                    crystals++;
            }
            if (brittle == 0 || crystals == 0 || lower == 0)
                throw new IllegalStateException("Ridge incomplete: brittle=" + brittle + " crystals=" + crystals + " lower=" + lower);
            System.out.println("DUEL_PASS ridge brittle=" + brittle + " crystals=" + crystals + " lower=" + lower + " lanes=true");
            return;
        }
        if (beat.equals("ICE_CRACK")) {
            if (!level.isEmptyBlock(left.above()) || !level.getBlockState(left).is(ModBlocks.RIME_BANK)
                    || level.getBlockState(left).getValue(CrackingIceBlock.AGE) == 0
                    || !level.getBlockState(right.above()).is(ModBlocks.RIME_BANK))
                throw new IllegalStateException("Footing failed: " + level.getBlockState(left.above())
                        + " below=" + level.getBlockState(left) + " control=" + level.getBlockState(right.above()));
            return;
        }
        if (beat.equals("ICE_THAW")) {
            if (!level.isEmptyBlock(left) || !level.isEmptyBlock(right) || !level.isEmptyBlock(right.above()))
                throw new IllegalStateException("Banks did not expire");
            System.out.println("DUEL_PASS pressure=true propagation=true expiry=true");
            return;
        }
        var d = ModEntities.DRAGON.create(level, EntitySpawnReason.TRIGGERED);
        if (d.canFreeze() || d.addEffect(new MobEffectInstance(MobEffects.FREEZING, 60)))
            throw new IllegalStateException("Dragon missing freeze immunity");
        var hit = new StrikeResolution(d, new CombatMechanics.ExchangeTracker(), new AttackCycle());
        var target = EntityTypes.RAVAGER.create(level, EntitySpawnReason.TRIGGERED);
        hit.applyElements(level, target, Battle.Move.FROST);
        if (target.getEffect(MobEffects.FREEZING).getDuration() != 110)
            throw new IllegalStateException("Frost breath duration");
        target.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.LEATHER_BOOTS));
        target.freezeForTicks(30);
        if (target.getTicksFrozen() != 0)
            throw new IllegalStateException("Leather protection");
        target.setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY);
        target.addEffect(new MobEffectInstance(MobEffects.FREEZING, 400));
        target.freezeForTicks(30);
        hit.applyElements(level, target, Battle.Move.HAIL);
        if (target.getEffect(ModEffects.FROST_MARK).getAmplifier() != 1
                || !hit.hurt(level, target, Battle.Move.THUNDER, false, false))
            throw new IllegalStateException("Frost combo");
        hit.applyElements(level, target, Battle.Move.THUNDER);
        if (target.hasEffect(ModEffects.FROST_MARK) || target.getTicksFrozen() != 30
                || target.getEffect(MobEffects.FREEZING).getDuration() != 400)
            throw new IllegalStateException("Lightning consumed vanilla freezing");
        ModEffects.thaw(target);
        target.addEffect(new MobEffectInstance(ModEffects.LEGACY, 600));
        hit.applyElements(level, target, Battle.Move.HAIL);
        if (target.getTicksFrozen() != 0 || target.hasEffect(MobEffects.FREEZING) || !target.hasEffect(ModEffects.FROST_MARK))
            throw new IllegalStateException("Blessing should prevent freezing only");
        if (DragonTerrain.ridgeBlock(1, 1) != Blocks.BRITTLE_ICE || DragonTerrain.ridgeBlock(3, 3) != Blocks.PACKED_ICE
                || DragonTerrain.ridgeBlock(3, 4) != Blocks.ICE_CRYSTAL)
            throw new IllegalStateException("Ridge materials");
        System.out.println("DUEL_PASS immunity=true leather=true shatter=true legacy=true");
        // Isolate step physics from the dragon's time-limited placement budget.
        for (BlockPos foot : new BlockPos[]{right, left}) {
            for (int y = 0; y < 2; ++y) {
                var pos = foot.above(y);
                level.setBlockAndUpdate(pos, ModBlocks.RIME_BANK.defaultBlockState());
                level.scheduleTick(pos, ModBlocks.RIME_BANK, 60 - y * 4);
            }
        }
    }

    public int start(ServerPlayer p) {
        if (!Jixue.summonDragon(p, true))
            throw new IllegalStateException("Cannot start ice trial");
        dragon = Jixue.find(p.level(), p.position());
        if (bloom)
            dragon.setHealth(.29f * dragon.getMaxHealth());
        dragon.chain.script(bloom ? Battle.Move.STAR : Battle.Move.FROST);
        return dragon.getId();
    }

    public boolean inspect(ServerPlayer p, long elapsed) {
        if (!p.isAlive() || !dragon.isAlive() || elapsed > 85_000_000_000L)
            throw new IllegalStateException("Incomplete: breath=" + breath + " hail=" + hail + " star=" + star + " petal=" + petal);
        if (tick == dragon.tickCount)
            return false;
        tick = dragon.tickCount;
        dragon.chain.script(bloom ? (star ? Battle.Move.PETAL : Battle.Move.STAR)
                : (breath ? Battle.Move.HAIL : Battle.Move.FROST));
        var move = Battle.Move.fromCast(dragon.casting());
        if (bloom) {
            if (move == null)
                return false;
            int t = dragon.clock();
            // Step out after lock so the wide view includes both sides of the ring.
            if (!sideView && move == Battle.Move.PETAL && t < 0) {
                Vec3 side = Vec3.directionFromRotation(0, dragon.aim() + 90);
                p.teleportTo(p.getX() + 6 * side.x, p.getY(), p.getZ() + 6 * side.z);
                sideView = true;
            }
            if (t == -move.lead || t == 0 || t == Battle.SECOND_BLOOM)
                System.out.printf("BLOOM %s age=%d seconds=%.2f%n", move, t, elapsed / 1e9);
            if (t == Battle.SECOND_BLOOM) {
                star |= move == Battle.Move.STAR;
                petal |= move == Battle.Move.PETAL;
            }
            if (star && petal)
                System.out.println("DUEL_PASS bloom star=true petal=true");
            return star && petal;
        }
        if (move != Battle.Move.FROST && move != Battle.Move.HAIL)
            return false;
        int clock = dragon.clock();
        // Stage the camera off the centreline after targeting so both ends
        // of the stream are visible. The spell still runs on the server.
        if (!sideView && move == Battle.Move.FROST && clock < 0) {
            Vec3 side = Vec3.directionFromRotation(0, dragon.aim() + 90);
            p.teleportTo(p.getX() + 22 * side.x, p.getY(), p.getZ() + 22 * side.z);
            sideView = true;
        }
        if (clock == -move.lead || clock == 0 || clock == 12)
            System.out.printf("ICE %s age=%d seconds=%.2f%n", move, clock, elapsed / 1e9);
        if (clock >= move.duration() - 2) {
            breath |= move == Battle.Move.FROST;
            hail |= move == Battle.Move.HAIL;
        }
        if (breath && hail)
            System.out.println("DUEL_PASS ice breath=true hail=true");
        return breath && hail;
    }

    public Vec3 focus(WhiteDragon d, Vec3 camera) {
        var move = Battle.Move.fromCast(d.casting());
        if (bloom && move != null && !d.sigils(0).isEmpty()) {
            if (move == Battle.Move.STAR || move == Battle.Move.RING || move == Battle.Move.WAVE)
                return d.castOrigin();
            if (move == Battle.Move.PETAL || move == Battle.Move.THUNDER)
                return d.castOrigin().add(d.sigils(0).getFirst()).add(0, .2, 0);
        }
        if (move == Battle.Move.FROST) {
            Vec3 centre = d.castOrigin().add(Vec3.directionFromRotation(0, d.aim()).scale(10));
            return centre.lerp(d.position(), .34);
        }
        if (move == Battle.Move.HAIL && !d.sigils(0).isEmpty()) {
            var mark = d.castOrigin().add(d.sigils(0).getLast());
            return mark.add(0, .45, 0);
        }
        return DuelTrace.focus(d, camera);
    }

    public void stop(MinecraftServer server) {
        dragon.chain.script(null);
    }
}
