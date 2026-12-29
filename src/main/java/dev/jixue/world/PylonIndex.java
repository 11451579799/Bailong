package dev.jixue.world;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class PylonIndex {
    private static final Map<Level, PylonIndex> LOADED_PYLONS = new WeakHashMap<>();
    private final Set<BlockPos> all = ConcurrentHashMap.newKeySet();
    private Long2ObjectOpenHashMap<List<BlockPos>> cells;

    void add(BlockPos pos) {
        if (all.add(pos.immutable()))
            cells = null;
    }

    void remove(BlockPos pos) {
        if (all.remove(pos))
            cells = null;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xffffffffL);
    }

    // Preserve set iteration order when two pylons can trigger a snare together.
    // Project into each of the four 128-block cells reachable by a 64-block query.
    Iterable<BlockPos> candidates(Vec3 center, double radius) {
        if (all.size() <= 16 || radius > 64)
            return all;
        if (cells == null) {
            cells = new Long2ObjectOpenHashMap<>();
            for (BlockPos pos : all) {
                int x = (pos.getX() - 64) >> 7, z = (pos.getZ() - 64) >> 7;
                for (int dx = 0; dx <= 1; dx++)
                    for (int dz = 0; dz <= 1; dz++)
                        cells.computeIfAbsent(key(x + dx, z + dz), k -> new ArrayList<>()).add(pos);
            }
        }
        return cells.getOrDefault(key((int) Math.floor(center.x) >> 7, (int) Math.floor(center.z) >> 7), List.of());
    }

    static synchronized void trackPylon(Level level, BlockPos pos) {
        LOADED_PYLONS.computeIfAbsent(level, k -> new PylonIndex()).add(pos);
    }

    static synchronized void untrackPylon(Level level, BlockPos pos) {
        PylonIndex index = LOADED_PYLONS.get(level);
        if (index != null)
            index.remove(pos);
    }

    static List<PylonEntity> nearbyPylons(ServerLevel level, Vec3 center, double radius) {
        return nearbyPylons(level, center, radius, false);
    }

    static List<PylonEntity> chargedPylons(ServerLevel level, Vec3 center, double radius) {
        return nearbyPylons(level, center, radius, true);
    }

    private static List<PylonEntity> nearbyPylons(ServerLevel level, Vec3 center, double radius, boolean chargedOnly) {
        Iterable<BlockPos> candidates;
        synchronized (PylonIndex.class) {
            PylonIndex index = LOADED_PYLONS.get(level);
            if (index == null)
                return List.of();
            candidates = index.candidates(center, radius);
        }
        double r2 = radius * radius;
        List<PylonEntity> out = List.of();
        List<BlockPos> stale = null;
        for (BlockPos pos : candidates) {
            if (center.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > r2)
                continue;
            if (!level.isLoaded(pos))
                continue;
            if (level.getBlockEntity(pos) instanceof PylonEntity pe && !pe.isRemoved()) {
                if (chargedOnly && !pe.isCharged())
                    continue;
                if (out.isEmpty())
                    out = new ArrayList<>(4);
                out.add(pe);
            } else {
                if (stale == null)
                    stale = new ArrayList<>();
                stale.add(pos);
            }
        }
        if (stale != null)
            stale.forEach(p -> untrackPylon(level, p));
        return out;
    }
}
