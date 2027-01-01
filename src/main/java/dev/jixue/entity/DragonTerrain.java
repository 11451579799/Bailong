package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.config.BossConfig;
import dev.jixue.flight.Flight;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.RuinCourt;
import dev.jixue.world.RuinLayout;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import org.joml.Vector3f;

/** One budget per dragon, shared by pre-move collision clearing and articulated contacts. */
public final class DragonTerrain {
    /** Collision probes never request tickets for surrounding chunks. */
    static boolean loaded(ServerLevel level, int x0, int z0, int x1, int z1) {
        var chunks = level.getChunkSource();
        for (int x = x0 >> 4; x <= (x1 >> 4); x++)
            for (int z = z0 >> 4; z <= (z1 >> 4); z++)
                if (chunks.getChunkNow(x, z) == null)
                    return false;
        return true;
    }

    static final int MAX_EDITS = 32, MAX_PROBES = 720;
    static final long MAX_NANOS = 1_000_000;

    static final class Budget {
        int tick = -1, probes, edits, breaks;
        long spent;
        private LevelChunk lastChunk;
        private final LongOpenHashSet denied = new LongOpenHashSet();

        // Swept faces visit many consecutive cells in the same chunk. Read live states
        // so a breach is visible to the next segment even within this tick.
        LevelChunk chunkAt(ServerLevel level, int x, int z) {
            int cx = x >> 4, cz = z >> 4;
            if (lastChunk == null || lastChunk.getPos().x() != cx || lastChunk.getPos().z() != cz)
                lastChunk = level.getChunkSource().getChunkNow(cx, cz);
            return lastChunk;
        }

        void begin(int now) {
            if (tick == now)
                return;
            tick = now;
            lastChunk = null;
            denied.clear();
            probes = edits = breaks = 0;
            spent = 0;
        }

        boolean available() {
            return available(1f);
        }

        boolean available(float share) {
            return probes < MAX_PROBES * share && edits < MAX_EDITS * share && spent < MAX_NANOS * share;
        }
    }

    private final Budget budget = new Budget();
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private record Crack(int due, BlockPos offset) {}
    private final java.util.PriorityQueue<Crack> cracks =
            new java.util.PriorityQueue<>(java.util.Comparator.comparingInt(Crack::due));
    private BlockPos epicenter, ridgeCourt;
    boolean shapedArena;
    private int firstPart, firstLink, rumbleTick = -10;
    private long start;

    private int permissionTick = -1;
    private boolean worldAllowed;

    // The flight solver and contact sweeps share one permission query per dragon tick.
    // Keep both server settings as hard limits even if an event listener grants permission.
    boolean allowed(ServerLevel level, WhiteDragon dragon) {
        if (permissionTick != dragon.tickCount) {
            permissionTick = dragon.tickCount;
            worldAllowed = BossConfig.get().allowWorld(level.getGameRules().get(GameRules.MOB_GRIEFING))
                    && EventHooks.canEntityGrief(level, dragon);
        }
        return worldAllowed;
    }

    boolean canBreach(ServerLevel level, WhiteDragon dragon) {
        return allowed(level, dragon) || dragon.combatAltar() != null && BossConfig.get().ruinDestruction();
    }

    private boolean canBreak(ServerLevel level, WhiteDragon dragon, BlockPos pos, BlockState state) {
        // Neighbouring links can sweep the same wall many times. Only cache refusals for this tick.
        if (budget.denied.contains(pos.asLong()))
            return false;
        if (state.canEntityDestroy(level, pos, dragon) && EventHooks.onEntityDestroyBlock(dragon, pos, state)
                && level.getBlockState(pos) == state)
            return true;
        budget.denied.add(pos.asLong());
        return false;
    }

    // Fire before writing. A listener may cancel the placement or replace its target.
    static boolean place(ServerLevel level, WhiteDragon dragon, BlockPos pos, BlockState state) {
        var before = BlockSnapshot.create(level.dimension(), level, pos);
        return !EventHooks.onBlockPlace(dragon, before, Direction.UP)
                && level.getBlockState(pos) == before.getState() && level.setBlockAndUpdate(pos, state);
    }

    static boolean strong(boolean heavy, double speedSquared) {
        return heavy || speedSquared >= 1.35 * 1.35;
    }

    static boolean eligible(boolean immune, boolean entity, float hardness, float resistance) {
        return !immune && !entity && hardness >= 0 && hardness < 20 && resistance < 100;
    }

    private boolean active() {
        return active(1f);
    }

    private boolean active(float share) {
        long now = System.nanoTime();
        budget.spent += now - start;
        start = now;
        return budget.available(share);
    }

    // Only sample actual contacts. A narrow wall is a breach target, but a
    // deeply supported ledge must keep its upper surface for the next link.
    private boolean backed(ServerLevel level, int x, int y, int z) {
        budget.probes++;
        var chunk = budget.chunkAt(level, x, z);
        return chunk == null || !chunk.getBlockState(probe.set(x, y, z)).getCollisionShape(level, probe).isEmpty();
    }

    static boolean terrace(boolean base, boolean east, boolean west, boolean north, boolean south) {
        return base && (east || west) && (north || south);
    }

    private boolean terrace(ServerLevel level, int x, int y, int z) {
        if (budget.probes > MAX_PROBES - 5)
            return true;
        return terrace(backed(level, x, y - 2, z),
                backed(level, x + 2, y, z), backed(level, x - 2, y, z),
                backed(level, x, y, z - 2), backed(level, x, y, z + 2));
    }

    // A physical strike only samples base resistance. There is no Explosion for NeoForge's contextual hook.
    @SuppressWarnings("deprecation")
    private void strike(ServerLevel level, WhiteDragon dragon, int x, int y, int z, boolean strong, boolean impact) {
        budget.probes++;
        if (belowSupport(y, dragon.support(), impact, epicenter != null) || dragon.supportsCourt(x, y, z, impact))
            return;
        cursor.set(x, y, z);
        if (!level.isInsideBuildHeight(y))
            return;
        var chunk = budget.chunkAt(level, x, z);
        if (chunk == null)
            return;
        var state = chunk.getBlockState(cursor);
        if (state.isAir())
            return;
        Block block = state.getBlock();
        if (block instanceof LiquidBlock || block == Blocks.BEDROCK || block == Blocks.OBSIDIAN ||
                block == Blocks.BEACON || block == Blocks.END_PORTAL_FRAME || state.is(BlockTags.PORTALS))
            return;
        boolean masonry = ModBlocks.isRuinBlock(state);
        if (masonry) {
            BlockPos altar = dragon.combatAltar();
            if (strong && altar != null && RuinLayout.fragileWall(x - altar.getX(), y - altar.getY(), z - altar.getZ()))
                breakMasonry(level, dragon, altar, cursor, state);
            return;
        } else if (!allowed(level, dragon) || !eligible(state.is(BlockTags.DRAGON_IMMUNE), state.hasBlockEntity(),
                state.getDestroySpeed(level, cursor), block.getExplosionResistance()))
            return;
        if (!impact && dragon.combatAltar() == null && terrace(level, x, y, z))
            return;
        // Sample the expensive break burst and vibration once per sweep batch.
        // All writes still restore fluids and notify clients and neighbours immediately.
        BlockPos pos = cursor.immutable();
        if (!canBreak(level, dragon, pos, state))
            return;
        boolean removed = (budget.breaks & 7) == 0 ? level.destroyBlock(pos, false, dragon)
                : level.setBlock(pos, state.getFluidState().createLegacyBlock(), Block.UPDATE_ALL);
        if (!removed)
            return;
        budget.breaks++;
        budget.edits++;
        if (impact && budget.edits <= 3)
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), x + .5, y + 1, z + .5, 12, .45,
                    .27, .45, .2);
        if (strong && dragon.tickCount - rumbleTick >= 8) {
            dragon.playSound(SoundEvents.GENERIC_EXPLODE.value(), .75f, .56f);
            rumbleTick = dragon.tickCount;
        }
    }

    private void breakMasonry(ServerLevel level, WhiteDragon dragon, BlockPos altar, BlockPos pos,
            BlockState state) {
        if (!BossConfig.get().ruinDestruction() || !RuinCourt.owns(level, altar, dragon.getUUID(), pos))
            return;
        pos = pos.immutable();
        if (!canBreak(level, dragon, pos, state) || !level.removeBlock(pos, false))
            return;
        budget.edits++;
        if (budget.edits % 4 == 1)
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), pos.getX()+.5,
                    pos.getY()+.6, pos.getZ()+.5, 16, .6, .4, .6, .28);
        if (dragon.tickCount - rumbleTick >= 6) {
            rumbleTick = dragon.tickCount;
            level.playSound(null, pos, SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.BLOCKS,
                    2.6f, .62f);
            level.sendParticles(ParticleTypes.CLOUD, pos.getX()+.5, pos.getY()+.5, pos.getZ()+.5,
                    14, 1.4, .7, 1.4, .12);
        }
    }

    // Schedule from the immutable layout. Read the world only as the front reaches each block.
    private void shock(BlockPos altar, Vec3 impact, int tick, boolean eclipse, int cut) {
        int x = Mth.floor(impact.x) - altar.getX(), y = Mth.floor(impact.y) - altar.getY();
        int z = Mth.floor(impact.z) - altar.getZ();
        for (BlockPos offset : RuinLayout.lowerWalls()) {
            if (eclipse && Battle.shelter(cut, offset.getX() - x, offset.getZ() - z))
                continue;
            int delay = RuinLayout.shockDelay(offset, x, y, z, eclipse);
            if (delay >= 0)
                cracks.add(new Crack(tick + delay, offset));
        }
    }

    private void advanceShock(ServerLevel level, WhiteDragon dragon, BlockPos altar) {
        int limit = Math.min(MAX_EDITS, budget.edits + 14);
        while (!cracks.isEmpty() && cracks.peek().due <= dragon.tickCount && budget.edits < limit && active()) {
            Crack crack = cracks.remove();
            if (dragon.tickCount - crack.due > 30)
                continue;
            budget.probes++;
            BlockPos pos = altar.offset(crack.offset);
            var chunk = budget.chunkAt(level, pos.getX(), pos.getZ());
            if (chunk == null)
                continue;
            var state = chunk.getBlockState(pos);
            if (ModBlocks.isRuinBlock(state))
                breakMasonry(level, dragon, altar, pos, state);
        }
    }

    static int firstLayer(double edge, double delta, boolean preMove) {
        int sign = delta > 0 ? 1 : -1;
        int first = (int) Math.floor(edge - delta) + sign;
        int last = (int) Math.floor(edge);
        return !preMove && (last - first) * sign < 0 ? last : first;
    }

    /** Sample the newly entered voxel layers in travel order, including thin walls between ticks. */
    private void face(ServerLevel level, WhiteDragon dragon, AABB box, Vec3 delta, int axis, boolean strong,
            boolean preMove) {
        float share = preMove ? .35f : 1f;
        double d = axis == 0 ? delta.x : axis == 1 ? delta.y : delta.z;
        double edge = axis == 0 ? (d > 0 ? box.maxX : box.minX)
                : axis == 1 ? (d > 0 ? box.maxY : box.minY) : (d > 0 ? box.maxZ : box.minZ);
        int sign = d > 0 ? 1 : -1;
        edge -= sign * 1e-6;
        int last = Mth.floor(edge);
        int first = firstLayer(edge, d, preMove);
        for (int layer = first; (last - layer) * sign >= 0 && active(share); layer += sign) {
            double back = Math.clamp((edge - (layer + (sign > 0 ? 0 : 1))) / d, 0, 1);
            AABB b = box.move(-delta.x * back, -delta.y * back, -delta.z * back);
            int u0 = Mth.floor(axis == 0 ? b.minZ : b.minX), u1 = Mth.ceil(axis == 0 ? b.maxZ : b.maxX);
            int v0 = Mth.floor(axis == 1 ? b.minZ : b.minY), v1 = Mth.ceil(axis == 1 ? b.maxZ : b.maxY);
            for (int v = v0; v < v1; v++)
                for (int u = u0; u < u1; u++) {
                    if (!budget.available(share))
                        return;
                    int before = budget.edits;
                    strike(level, dragon, axis == 0 ? layer : u, axis == 1 ? layer : v,
                            axis == 2 ? layer : axis == 0 ? u : v, strong, false);
                    if (budget.edits != before && !active(share))
                        return;
                }
        }
    }

    static boolean belowSupport(int y, float floor, boolean impact, boolean eclipse) {
        if (!Float.isFinite(floor))
            return true;
        int depth = !impact ? 0 : eclipse ? 2 : 1;
        return y < Mth.floor(floor) - depth;
    }

    void breach(ServerLevel level, WhiteDragon dragon, Vec3 velocity, boolean heavy) {
        if (!canBreach(level, dragon) || velocity.lengthSqr() < 1e-6)
            return;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        AABB target = dragon.getBoundingBox().move(velocity);
        boolean hard = strong(heavy, velocity.lengthSqr());
        if (velocity.x != 0)
            face(level, dragon, target, velocity, 0, hard, true);
        if (velocity.y > 0)
            face(level, dragon, target, velocity, 1, hard, true);
        if (velocity.z != 0)
            face(level, dragon, target, velocity, 2, hard, true);
        active();
    }

    // WORLD_SURFACE includes thin obstacles and foliage. Read the live height
    // after earlier links have cleared a column, even in the same tick.
    private boolean sweepColumn(ServerLevel level, WhiteDragon dragon, LevelChunk chunk, int x, int z,
            int y0, int y1, double y, double verticalSq, boolean hard) {
        int top = Math.min(y1, chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z));
        for (int by = y0; by <= top; by++) {
            double dy = y - Math.clamp(y, by, by + 1);
            if (dy * dy >= verticalSq)
                continue;
            int edits = budget.edits;
            strike(level, dragon, x, by, z, hard, false);
            // Check the clock on every write and once per link for cheap reads.
            if (edits != budget.edits || !budget.available(.80f)) {
                if (!active(.80f))
                    return false;
            }
        }
        return true;
    }

    // Test the moving spine before terrain constraints push its links away.
    // Rotate the starting link so a wall touching the head cannot starve the tail.
    boolean clearSpine(ServerLevel level, WhiteDragon dragon, Vec3 origin, Vector3f[] next, Vector3f[] previous,
            Vector3f travel) {
        if (!canBreach(level, dragon))
            return false;
        float support = dragon.support();
        if (!Float.isFinite(support))
            return false;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        float scale = dragon.bodyScale();
        int floor = Math.max(level.getMinY(), Mth.floor(support));
        int before = budget.edits;
        for (int n = 0; n < Flight.LINKS && active(.80f); n++) {
            int i = firstLink;
            firstLink = (firstLink + 13) % Flight.LINKS;
            Vector3f p = next[i], old = previous[i];
            float dx = p.x - old.x + travel.x, dy = p.y - old.y + travel.y, dz = p.z - old.z + travel.z;
            float speed = (dx * dx + dy * dy + dz * dz) * scale * scale;
            if (speed < .000004f || speed > 64f)
                continue;
            double x = origin.x + p.x * scale, y = origin.y + (Flight.RENDER_Y_OFFSET + p.y) * scale,
                    z = origin.z + p.z * scale;
            double r = Flight.WORLD_RAD[i] * scale, rr = r * r;
            int y0 = Math.max(floor, Mth.floor(y - r)), y1 = Math.min(level.getMaxY(), Mth.floor(y + r));
            if (y0 > y1)
                continue;
            int x0 = Mth.floor(x - r), x1 = Mth.floor(x + r);
            int z0 = Mth.floor(z - r), z1 = Mth.floor(z + r);
            boolean hard = strong(false, speed);
            // Start on a section boundary: isYSpaceEmpty advances in 16-block strides.
            for (int ax = x0; ax <= x1; ax = (ax | 15) + 1) {
                for (int az = z0; az <= z1; az = (az | 15) + 1) {
                    var chunk = budget.chunkAt(level, ax, az);
                    if (chunk == null || chunk.isYSpaceEmpty(y0 & ~15, y1))
                        continue;
                    int endX = Math.min(x1, ax | 15), endZ = Math.min(z1, az | 15);
                    for (int bx = ax; bx <= endX; bx++) {
                        double sx = x - Math.clamp(x, bx, bx + 1);
                        for (int bz = az; bz <= endZ; bz++) {
                            double sz = z - Math.clamp(z, bz, bz + 1);
                            double verticalSq = rr - sx * sx - sz * sz;
                            if (verticalSq > 0 && !sweepColumn(level, dragon, chunk, bx, bz, y0, y1, y, verticalSq, hard))
                                return budget.edits > before;
                        }
                    }
                }
            }
        }
        active();
        return budget.edits > before;
    }

    // Cut each radius once. Do not catch up after a slow tick or dig beyond the inner arena.
    static int fractureRadius(int tick) {
        if (tick < 0)
            return -1;
        int radius = (int) Battle.wave(tick);
        return radius > 9 || tick > 0 && radius == (int) Battle.wave(tick - 1) ? -1 : radius;
    }

    // Mirror the six rays exactly on the block grid, including half-block ties.
    public static int fractureX(int ray, int r) {
        int x = (int) Math.round(r * Math.sqrt(3) / 2);
        return ray == 0 || ray == 3 ? 0 : ray < 3 ? x : -x;
    }

    public static int fractureZ(int ray, int r) {
        return switch (ray) {
        case 0 -> r;
        case 3 -> -r;
        case 1, 5 -> r / 2;
        default -> -(r / 2);
        };
    }

    // Never tunnel under a covered surface. Count the exposure probe against the same tick budget.
    private void fracture(ServerLevel level, WhiteDragon dragon, int x, int y, int z) {
        if (!active() || !level.isInsideBuildHeight(y))
            return;
        budget.probes++;
        var chunk = budget.chunkAt(level, x, z);
        if (chunk != null && chunk.getBlockState(cursor.set(x, y + 1, z)).isAir() && active())
            strike(level, dragon, x, y, z, true, true);
    }

    private void craterRing(ServerLevel level, WhiteDragon dragon, int x, int y, int z, int radius) {
        for (int i = -radius; i <= radius; i++)
            for (int j = -radius; j <= radius; j++) {
                if (Math.max(Math.abs(i), Math.abs(j)) != radius || i * i + j * j > 5)
                    continue;
                if (epicenter != null)
                    fracture(level, dragon, x + i, y, z + j);
                else if (active())
                    strike(level, dragon, x + i, y, z + j, true, true);
                else
                    return;
            }
    }

    // One low shoulder beside a stepped crest. Leave half the rays open for melee.
    static int ridgeHeight(int radius, int offset) {
        if (offset == 1)
            return switch (radius) {
            case 6, 9 -> 1;
            case 7 -> 2;
            case 8 -> 3;
            default -> 0;
            };
        if (offset == -1)
            return radius == 7 ? 2 : radius == 6 || radius == 8 ? 1 : 0;
        return radius == 7 || radius == 8 && offset == 2 ? 1 : 0;
    }

    static int ridgeX(int ray, int radius, int side) {
        return fractureX(ray, radius) + (ray == 0 ? side : 0);
    }

    static int ridgeZ(int ray, int radius, int side) {
        return fractureZ(ray, radius) + (ray == 0 ? 0 : side);
    }

    // Keep the altar's four radial lanes and outer walkway open.
    static boolean ridgeSite(int dx, int dy, int dz) {
        return dy >= -3 && dy <= -1 && dx != 0 && dz != 0 && Math.abs(dx) < 15 && Math.abs(dz) < 15
                && dx * dx + dz * dz <= 14 * 14;
    }

    // A column follows the passing wave. Never lift an entity, fill a sheltered space,
    // force a chunk load or replace an existing block. A skipped column stays skipped.
    private void raise(ServerLevel level, WhiteDragon dragon, int x, int y, int z, int height) {
        if (!active() || !level.isInsideBuildHeight(y) || !level.isInsideBuildHeight(y + height + 2))
            return;
        var chunk = budget.chunkAt(level, x, z);
        if (chunk == null || budget.probes + height + 3 > MAX_PROBES)
            return;
        budget.probes += height + 3;
        boolean terrace = ridgeCourt != null && y < ridgeCourt.getY() && y >= ridgeCourt.getY() - 3;
        if (terrace) {
            // Outer paving can be two steps below the impact. Use the loaded column's live surface.
            y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            if (!ridgeSite(x - ridgeCourt.getX(), y - ridgeCourt.getY(), z - ridgeCourt.getZ())
                    || !level.isInsideBuildHeight(y + height + 2))
                return;
        }
        var floor = chunk.getBlockState(cursor.set(x, y, z));
        if (floor.hasBlockEntity() || floor.is(BlockTags.DRAGON_IMMUNE) || !floor.getFluidState().isEmpty()
                || !(floor.is(BlockTags.BASE_STONE_OVERWORLD) || floor.is(BlockTags.BASE_STONE_NETHER)
                || floor.is(BlockTags.DIRT) || floor.is(BlockTags.SAND) || floor.is(Blocks.GRAVEL)
                || floor.is(Blocks.SANDSTONE) || floor.is(Blocks.END_STONE) || floor.is(Blocks.SNOW_BLOCK)
                || floor.is(Blocks.ICE) || terrace && (floor.is(Blocks.DEEPSLATE_TILES)
                || floor.is(Blocks.POLISHED_DEEPSLATE) || floor.is(Blocks.SMOOTH_QUARTZ)
                || floor.is(Blocks.TUFF_BRICKS) || floor.is(Blocks.POLISHED_TUFF) || floor.is(Blocks.STONE_BRICKS)
                || floor.is(Blocks.CRACKED_STONE_BRICKS) || floor.is(Blocks.MOSSY_STONE_BRICKS)))
                || !floor.isCollisionShapeFullBlock(level, cursor))
            return;
        if (!level.canSeeSky(cursor.set(x, y + 1, z)))
            return;
        for (int dy = 1; dy <= height + 2; dy++)
            if (!chunk.getBlockState(cursor.set(x, y + dy, z)).isAir())
                return;
        int top = height == 3 ? height + 1 : height;
        var box = new AABB(x, y + 1, z, x + 1, y + top + 1, z + 1).inflate(.1);
        if (!level.getEntities((net.minecraft.world.entity.Entity) null, box).isEmpty())
            return;
        for (int dy = 1; dy <= top && active(); dy++) {
            cursor.set(x, y + dy, z);
            var state = ridgeBlock(height, dy).defaultBlockState();
            if (!chunk.getBlockState(cursor).isAir() || !state.canSurvive(level, cursor)
                    || !place(level, dragon, cursor.immutable(), state))
                break;
            budget.edits++;
        }
    }

    // Fragile footholds flank the solid spine. Crystal tips grow only on the tallest packed ice.
    static Block ridgeBlock(int height, int dy) {
        if (height == 1)
            return Blocks.BRITTLE_ICE;
        return dy > height ? Blocks.ICE_CRYSTAL : Blocks.PACKED_ICE;
    }

    // A sparse wake behind the head. Use vanilla thaw scheduling, never replace flowing water or structures.
    void frostWake(ServerLevel level, WhiteDragon dragon) {
        if (!allowed(level, dragon))
            return;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        int x = dragon.getBlockX(), z = dragon.getBlockZ();
        for (int i = -1; i <= 1 && active(); i++) {
            int bx = x + 2 * i, bz = z + ((dragon.tickCount / 4 + i) % 3) - 1;
            var chunk = budget.chunkAt(level, bx, bz);
            if (chunk == null)
                continue;
            int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz) + 1;
            if (y < dragon.getY() - 25 || y > dragon.getY() + 1 || !level.isInsideBuildHeight(y))
                continue;
            BlockPos top = new BlockPos(bx, y, bz);
            BlockPos below = top.below();
            var floor = chunk.getBlockState(below);
            budget.probes += 2;
            if (!chunk.getBlockState(top).isAir() || floor.hasBlockEntity())
                continue;
            if (floor.is(Blocks.WATER) && floor.getFluidState().isSource()
                    && level.getEntities((net.minecraft.world.entity.Entity) null, new AABB(below)).isEmpty()) {
                if (place(level, dragon, below, Blocks.FROSTED_ICE.defaultBlockState())) {
                    level.scheduleTick(below, Blocks.FROSTED_ICE, 90 + dragon.tickCount % 60);
                    budget.edits++;
                }
            } else if ((floor.is(BlockTags.LEAVES) || floor.is(BlockTags.DIRT)
                    || floor.is(BlockTags.BASE_STONE_OVERWORLD) || floor.is(Blocks.POLISHED_DEEPSLATE))
                    && Blocks.SNOW.defaultBlockState().canSurvive(level, top)
                    && place(level, dragon, top, Blocks.SNOW.defaultBlockState()))
                budget.edits++;
        }
    }

    // Grow one opposing pair per tick from the middle out. A slow chunk update cannot starve both ends.
    void iceBanks(ServerLevel level, WhiteDragon dragon, Vec3 left, Vec3 right, int age) {
        if (!allowed(level, dragon))
            return;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        Vec3 across = left.subtract(right).normalize();
        Vec3 along = new Vec3(across.z, 0, -across.x);
        int i = (age & 1) == 0 ? age / 2 : -(age + 1) / 2;
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 bank = sign == 1 ? left : right;
            if (!active() || budget.probes + 4 > MAX_PROBES)
                return;
            BlockPos foot = BlockPos.containing(bank.add(along.scale(i)).subtract(across.scale(
                    sign * Math.abs(i) * .35)));
            budget.probes += 4;
            if (!level.isLoaded(foot) || !level.isInWorldBounds(foot.above()) || !level.canSeeSky(foot)
                    || !level.getBlockState(foot.below()).isCollisionShapeFullBlock(level, foot.below())
                    || !level.isEmptyBlock(foot) || !level.isEmptyBlock(foot.above())
                    || !level.getEntities((net.minecraft.world.entity.Entity) null,
                            new AABB(foot).expandTowards(0, 1, 0).inflate(.12)).isEmpty())
                continue;
            for (int y = 0; y < (Math.abs(i) == 2 ? 1 : 2) && active(); y++) {
                BlockPos pos = foot.above(y);
                if (!level.isEmptyBlock(pos) || !place(level, dragon, pos, ModBlocks.RIME_BANK.defaultBlockState()))
                    break;
                level.scheduleTick(pos, ModBlocks.RIME_BANK, 60 - y * 4 - age);
                budget.edits++;
            }
        }
    }

    private void uplift(ServerLevel level, WhiteDragon dragon, int radius, int cut) {
        int x = epicenter.getX(), y = epicenter.getY(), z = epicenter.getZ();
        for (int ray = 0; ray < 6 && active(); ray += 2) {
            if (Battle.cutRay(cut, ray))
                continue;
            for (int side = -2; side <= 2; side++) {
                if (side == 0)
                    continue;
                int height = ridgeHeight(radius, side);
                if (height > 0)
                    raise(level, dragon, x + ridgeX(ray, radius, side), y, z + ridgeZ(ray, radius, side), height);
            }
        }
    }

    private void spread(ServerLevel level, WhiteDragon dragon, int radius) {
        int x = epicenter.getX(), y = epicenter.getY(), z = epicenter.getZ();
        if (radius <= 2) {
            // Spread the original shallow crater over three ticks. Only its centre goes one block deeper.
            craterRing(level, dragon, x, y, z, radius);
            if (radius == 1)
                fracture(level, dragon, x, y - 1, z);
        } else {
            for (int ray = 0; ray < 6; ray++)
                if (!Battle.cutRay(dragon.cutChannels(), ray))
                    fracture(level, dragon, x + fractureX(ray, radius), y, z + fractureZ(ray, radius));
        }
    }

    void tick(ServerLevel level, WhiteDragon dragon, DragonPart[] parts, boolean heavy, Vec3 impact, int eclipseTick) {
        if (!canBreach(level, dragon)) {
            epicenter = null;
            cracks.clear();
            return;
        }
        BlockPos altar = dragon.combatAltar();
        if (altar == null || !BossConfig.get().ruinDestruction())
            cracks.clear();
        else if (impact != null)
            shock(altar, impact, dragon.tickCount, eclipseTick == 0, dragon.cutChannels());
        if (!allowed(level, dragon) || eclipseTick <= 0 || eclipseTick > 14)
            epicenter = null;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        if (impact != null && allowed(level, dragon)) {
            level.sendParticles(ParticleTypes.CLOUD, impact.x, impact.y, impact.z, 21, 2.1, .1, 2.1, .10);
            int x = Mth.floor(impact.x), y = Mth.floor(impact.y - .25), z = Mth.floor(impact.z);
            if (eclipseTick == 0 && !shapedArena) {
                // Only the server-confirmed contact can start a travelling fracture.
                epicenter = new BlockPos(x, y, z);
                ridgeCourt = dragon.sanctumAltar(level);
                shapedArena = true;
            } else
                for (int r = 0; r <= 2 && budget.available(); r++)
                    craterRing(level, dragon, x, y, z, r);
        }
        if (epicenter != null) {
            // Only the small contact crater opens immediately. At the spokes the hit
            // passes first, so a new trench cannot grant immunity to this same wave.
            int radius = fractureRadius(eclipseTick);
            if (radius >= 0 && radius <= 2)
                spread(level, dragon, radius);
            int trench = fractureRadius(eclipseTick - 2);
            if (trench >= 3)
                spread(level, dragon, trench);
            int shelf = fractureRadius(eclipseTick - 3);
            if (shelf >= 6)
                uplift(level, dragon, shelf, dragon.cutChannels());
        }
        if (!cracks.isEmpty())
            advanceShock(level, dragon, altar);
        for (int n = 0; n < parts.length && active(); n++) {
            DragonPart part = parts[firstPart];
            firstPart = (firstPart + 1) % parts.length;
            if (!part.isAlive())
                continue;
            Vec3 delta = part.moveDelta();
            double speed = delta.lengthSqr();
            if (speed < .000004 || speed > 64)
                continue; // ignore stationary poses and teleport discontinuities
            double x = Math.abs(delta.x), z = Math.abs(delta.z);
            AABB box = part.getBoundingBox();
            boolean hard = strong(heavy, speed);
            if (x > .002)
                face(level, dragon, box, delta, 0, hard, false);
            if (delta.y > .002)
                face(level, dragon, box, delta, 1, hard, false);
            if (z > .002)
                face(level, dragon, box, delta, 2, hard, false);
        }
        active();
    }
}
