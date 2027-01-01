package dev.jixue.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.jixue.Jixue;
import dev.jixue.config.BossConfig;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.network.StormSignal;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;

/** Server-owned ruins. The ledger outlives the altar and never goes in a block entity update packet. */
public final class RuinCourt extends SavedData {
    private static final SavedDataType<RuinCourt> TYPE = new SavedDataType<>(Jixue.id("ruin_courts"),
            () -> new RuinCourt(List.of()), Site.CODEC.listOf().xmap(RuinCourt::new, c -> c.sites),
            DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private final List<Site> sites;

    private RuinCourt(List<Site> sites) {
        this.sites = new ArrayList<>(sites);
    }

    private static RuinCourt get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TYPE);
    }

    static boolean occupied(ServerLevel level, BlockPos altar) {
        for (Site s : get(level).sites)
            if (s.altar.equals(altar) && !s.waiting)
                return true;
        return false;
    }

    public static boolean active(ServerLevel level, BlockPos altar, UUID guardian) {
        for (Site s : get(level).sites)
            if (s.altar.equals(altar) && s.guardian.equals(guardian) && s.sink < 0)
                return true;
        return false;
    }

    public static boolean owns(ServerLevel level, BlockPos altar, UUID guardian, BlockPos pos) {
        for (Site site : get(level).sites)
            if (site.sink < 0 && site.altar.equals(altar) && site.guardian.equals(guardian))
                return site.owns(pos);
        return false;
    }

    public static void raise(ServerLevel level, BlockPos altar, UUID guardian) {
        RuinCourt data = get(level);
        var site = new Site(altar.immutable(), guardian, level.getGameTime(), -1, 0, -1, -1, true, true,
                new LongArrayList(RuinLayout.cells().length));
        // First cells are due several ticks later. Sort immutable offsets off the server thread.
        site.pending = java.util.concurrent.CompletableFuture.supplyAsync(
                () -> RuinLayout.risePlan(site.altar, site.period));
        data.sites.add(site);
        data.setDirty();
    }

    public static void breakChains(ServerLevel level, BlockPos altar, UUID guardian) {
        collapse(level, altar, guardian, false);
    }

    public static void breakWheel(ServerLevel level, BlockPos altar, UUID guardian) {
        collapse(level, altar, guardian, true);
    }

    private static void collapse(ServerLevel level, BlockPos altar, UUID guardian, boolean wheel) {
        if (!BossConfig.get().ruinDestruction())
            return;
        RuinCourt data = get(level);
        for (Site site : data.sites) {
            if (site.sink < 0 && site.altar.equals(altar) && site.guardian.equals(guardian)) {
                if (wheel && site.rim < 0)
                    site.rim = 0;
                else if (!wheel && site.fracture < 0)
                    site.fracture = 0;
                else
                    return;
                data.setDirty();
                return;
            }
        }
    }

    public static void tick(ServerLevel level) {
        RuinCourt data = get(level);
        if (data.sites.isEmpty())
            return;
        var it = data.sites.iterator();
        while (it.hasNext()) {
            Site s = it.next();
            if (s.sink < 0) {
                // Consult the saved court even outside simulation distance. Never load its chunks.
                if (level.getGameTime() % 30 == 0 && s.missing == 0)
                    StormSignal.broadcast(level, s.altar);
                if (s.cursor >= RuinLayout.cells().length && !s.fracturing() && !s.splitting()
                        && level.getGameTime() - s.start > CloudseaSanctum.RISE_END && level.getGameTime() % 10 != 0)
                    continue;
                if (!level.isLoaded(s.altar))
                    continue;
                if (level.getGameTime() % 10 == 0) {
                    boolean alive = level.getEntity(s.guardian) instanceof WhiteDragon d && d.isAlive()
                            || level.getBlockEntity(s.altar) instanceof AltarEntity altar && altar.awaiting(s.guardian);
                    s.missing = alive ? 0 : s.missing + 10;
                    if (s.missing >= 80 || !level.getBlockState(s.altar).is(ModBlocks.FROST_ALTAR)) {
                        s.sink = level.getGameTime();
                        RuinLayout.groupForRemoval(s.placed);
                        s.owned = null;
                        data.setDirty();
                    }
                }
                if (s.sink < 0) {
                    if (s.build(level))
                        data.setDirty();
                    if (s.cursor >= RuinLayout.cells().length && (s.fracturing() || s.splitting())
                            && BossConfig.get().ruinDestruction()) {
                        s.collapse(level, !s.fracturing());
                        data.setDirty();
                    }
                }
            } else if (!s.waiting || level.getGameTime() % 40 == 0) {
                if (s.retire(level))
                    data.setDirty();
                if (s.placed.isEmpty())
                    it.remove();
            }
        }
    }

    // Rise and retirement visit runs of nearby blocks. Never retain a chunk (or a miss) across ticks.
    private static final class Batch {
        private int x = Integer.MIN_VALUE, z;
        private LevelChunk chunk;

        LevelChunk loaded(ServerLevel level, BlockPos pos) {
            int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
            if (x != cx || z != cz) {
                x = cx;
                z = cz;
                chunk = level.getChunkSource().getChunkNow(cx, cz);
            }
            return chunk;
        }
    }

    private static final class Site {
        static final Codec<Site> CODEC = RecordCodecBuilder.create(b -> b.group(
                BlockPos.CODEC.fieldOf("altar").forGetter(s -> s.altar),
                UUIDUtil.CODEC.fieldOf("guardian").forGetter(s -> s.guardian),
                Codec.LONG.fieldOf("begin").forGetter(s -> s.start),
                Codec.LONG.fieldOf("sink").forGetter(s -> s.sink),
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("cursor").forGetter(s -> s.cursor),
                Codec.INT.optionalFieldOf("fracture", -1).forGetter(s -> s.fracture),
                Codec.INT.optionalFieldOf("rim", -1).forGetter(s -> s.rim),
                // Partially raised courts saved before section scheduling keep their original cursor order.
                Codec.BOOL.optionalFieldOf("section_rise", false).forGetter(s -> s.period > 1),
                Codec.BOOL.optionalFieldOf("wide_rise", false).forGetter(s -> s.period == RuinLayout.RISE_PERIOD),
                Codec.LONG_STREAM.xmap(v -> LongArrayList.wrap(v.toArray()), LongArrayList::longStream)
                        .fieldOf("placed").forGetter(s -> s.placed)).apply(b, Site::new));

        final BlockPos altar;
        final UUID guardian;
        final long start;
        final LongArrayList placed;
        final int period;
        private java.util.concurrent.CompletableFuture<RuinLayout.Cell[]> pending;
        private RuinLayout.Cell[] rise;
        private static final net.minecraft.world.level.entity.EntityTypeTest<net.minecraft.world.entity.Entity, LivingEntity>
                LIVING = net.minecraft.world.level.entity.EntityTypeTest.forClass(LivingEntity.class);
        private final ArrayList<LivingEntity> residents = new ArrayList<>();
        private final ArrayList<AABB> occupied = new ArrayList<>();
        long sink;
        int cursor, missing, skipped, fracture, rim;
        private it.unimi.dsi.fastutil.longs.LongOpenHashSet owned;
        boolean waiting;

        Site(BlockPos altar, UUID guardian, long start, long sink, int cursor, int fracture, int rim,
                boolean sectionRise, boolean wideRise, LongArrayList placed) {
            this.altar = altar;
            this.guardian = guardian;
            this.start = start;
            this.sink = sink;
            this.cursor = cursor;
            this.fracture = fracture;
            this.rim = rim;
            this.period = wideRise ? RuinLayout.RISE_PERIOD : sectionRise ? 4 : 1;
            this.placed = placed;
        }

        boolean fracturing() {
            return fracture >= 0 && fracture < RuinLayout.fracture().length;
        }

        boolean splitting() {
            return rim >= 0 && rim < RuinLayout.brokenRim().length;
        }

        boolean owns(BlockPos pos) {
            if (owned == null)
                owned = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(placed);
            return owned.contains(pos.asLong());
        }

        void collapse(ServerLevel level, boolean wheel) {
            var plan = wheel ? RuinLayout.brokenRim() : RuinLayout.fracture();
            int index = wheel ? rim : fracture;
            int band = wheel ? RuinLayout.TOP - plan[index].offset().getY() : plan[index].fractureOrder();
            int budget = RuinLayout.batchSize(wheel ? 24 : 104, level.getServer().getCurrentSmoothedTickTime());
            int limit = Math.min(index + budget, plan.length);
            int debris = 0;
            var batch = new Batch();
            while (index < limit && (wheel ? RuinLayout.TOP - plan[index].offset().getY()
                    : plan[index].fractureOrder()) == band) {
                RuinLayout.Cell cell = plan[index++];
                BlockPos p = altar.offset(cell.offset());
                if (!owns(p))
                    continue;
                var chunk = batch.loaded(level, p);
                if (chunk == null)
                    continue;
                var state = chunk.getBlockState(p);
                if (!state.is(ModBlocks.ruinBlock(cell.carving())) || !level.removeBlock(p, false))
                    continue;
                if (debris++ % 18 != 0)
                    continue;
                level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, state),
                        p.getX()+.5, p.getY()+.5, p.getZ()+.5, 14, .9, 1, .9, .2);
                level.sendParticles(band < 10 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.CLOUD,
                        p.getX()+.5, p.getY()+.5, p.getZ()+.5, 8, 1.6, 1.8, 1.6, .14);
                if (debris == 1 && band % 5 == 0)
                    level.playSound(null, p, band < 10 ? SoundEvents.ANVIL_LAND : SoundEvents.GENERIC_EXPLODE.value(),
                            SoundSource.BLOCKS, 4.2f, .58f);
            }
            if (wheel)
                rim = index;
            else
                fracture = index;
        }

        private int ready(RuinLayout.Cell cell) {
            return RuinLayout.riseTick(cell, altar, period);
        }

        boolean build(ServerLevel level) {
            long age = level.getGameTime() - start;
            if (age <= CloudseaSanctum.RISE_END)
                rumble(level, age);
            if (cursor >= RuinLayout.cells().length)
                return false;
            if (pending != null) {
                rise = pending.getNow(null);
                if (rise == null)
                    return false;
                pending = null;
            } else if (rise == null)
                rise = period == 1 ? RuinLayout.cells() : RuinLayout.risePlan(altar, period);
            var plan = rise;
            if (ready(plan[cursor]) > age)
                return false;
            // Query only the active vertical slice, not the full tower and the caves beneath it.
            int budget = RuinLayout.batchSize(RuinLayout.BATCH, level.getServer().getCurrentSmoothedTickTime());
            int end = Math.min(cursor + budget, plan.length);
            int limit = cursor;
            int x0 = Integer.MAX_VALUE, y0 = x0, z0 = x0;
            int x1 = Integer.MIN_VALUE, y1 = x1, z1 = x1;
            while (limit < end && ready(plan[limit]) <= age) {
                var p = plan[limit++].offset();
                x0 = Math.min(x0, p.getX());
                y0 = Math.min(y0, p.getY());
                z0 = Math.min(z0, p.getZ());
                x1 = Math.max(x1, p.getX());
                y1 = Math.max(y1, p.getY());
                z1 = Math.max(z1, p.getZ());
            }
            var slice = new AABB(altar.getX()+x0-.18, altar.getY()+y0-.18, altar.getZ()+z0-.18,
                    altar.getX()+x1+1.18, altar.getY()+y1+1.18, altar.getZ()+z1+1.18);
            level.getEntities(LIVING, slice, e -> !e.isSpectator(), residents);
            for (var e : residents)
                occupied.add(e.getBoundingBox().inflate(.18));
            residents.clear();
            var batch = new Batch();
            while (cursor < limit) {
                RuinLayout.Cell c = plan[cursor++];
                BlockPos pos = altar.offset(c.offset());
                if (!level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos))
                    continue;
                var chunk = batch.loaded(level, pos);
                if (chunk == null || !chunk.getBlockState(pos).isAir() || intersects(occupied, pos))
                    continue;
                var state = ModBlocks.ruinState(c.carving());
                if (level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) {
                    placed.add(pos.asLong());
                    if (owned != null)
                        owned.add(pos.asLong());
                }
            }
            occupied.clear();
            if (cursor == plan.length)
                rise = null;
            return true;
        }

        private static boolean intersects(List<AABB> occupied, BlockPos p) {
            for (AABB box : occupied)
                if (box.intersects(p.getX(), p.getY(), p.getZ(), p.getX()+1, p.getY()+1, p.getZ()+1))
                    return true;
            return false;
        }

        // Drain one section at a time. Defer unloaded positions without making chunk tickets.
        boolean retire(ServerLevel level) {
            int before = placed.size();
            if (waiting) {
                skipped = 0;
                waiting = false;
            }
            // Give players actually standing on a retiring bridge or roof a controlled descent.
            for (var player : level.players()) {
                if (!player.onGround() || player.isSpectator() || player.hasEffect(MobEffects.SLOW_FALLING))
                    continue;
                BlockPos foot = player.blockPosition().below();
                if (Math.abs(foot.getX() - altar.getX()) <= 54 && Math.abs(foot.getZ() - altar.getZ()) <= 54
                        && ModBlocks.isRuinBlock(level.getBlockState(foot)))
                    player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING,
                            200 + Math.max(0, foot.getY() - altar.getY()) * 10, 0, false, false, true));
            }
            int budget = RuinLayout.batchSize(RuinLayout.BATCH, level.getServer().getCurrentSmoothedTickTime());
            var batch = new Batch();
            while (skipped < placed.size() && budget-- > 0) {
                int i = placed.size() - 1 - skipped;
                BlockPos p = BlockPos.of(placed.getLong(i));
                var chunk = batch.loaded(level, p);
                if (chunk == null) {
                    skipped++;
                    continue;
                }
                if (ModBlocks.isRuinBlock(chunk.getBlockState(p)))
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                long last = placed.removeLong(placed.size() - 1);
                if (skipped > 0)
                    placed.set(i, last);
            }
            waiting = skipped == placed.size();
            return before != placed.size() || before == 0;
        }

        private void rumble(ServerLevel server, long age) {
            BlockPos pos = altar;
            if (age == RuinLayout.WHEEL_START || age == RuinLayout.WHEEL_CLOSE) {
                boolean closed = age == RuinLayout.WHEEL_CLOSE;
                server.playSound(null, pos, closed ? SoundEvents.BEACON_ACTIVATE : SoundEvents.CONDUIT_ACTIVATE,
                        SoundSource.BLOCKS, 2.2f, closed ? .66f : .52f);
                if (closed)
                    server.playSound(null, pos.above(10), SoundEvents.LIGHTNING_BOLT_THUNDER,
                            SoundSource.BLOCKS, 1.6f, .52f);
            }
            if (age == RuinLayout.CHAIN_START + 18)
                server.playSound(null, pos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 1.5f, .55f);
            for (int i = 0; i < CloudseaSanctum.TOWERS; i++) {
                long t = age - CloudseaSanctum.delay(i);
                if (t < 0 || t > CloudseaSanctum.LIFT)
                    continue;
                double a = i * Math.PI / 4, r = CloudseaSanctum.radius(i);
                double x = pos.getX() + .5 - Math.sin(a) * r, z = pos.getZ() + .5 - Math.cos(a) * r;
                if (t == 1)
                    server.playSound(null, x, pos.getY() + 3, z,
                            SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 3.4F, .69F - .05F * (i & 3));
                if (t == 8 || t == 24 || t == 46 || t == CloudseaSanctum.LIFT) {
                    double dustX = x + 14 * Math.sin(a), dustZ = z + 14 * Math.cos(a);
                    server.sendParticles(ParticleTypes.CLOUD, dustX, pos.getY() + .6, dustZ, 18, 3, .7, 3, .12);
                    server.sendParticles(ParticleTypes.SMALL_GUST, dustX, pos.getY() + .7, dustZ, 3, 3, .2, 3, .08);
                }
            }
        }
    }
}
