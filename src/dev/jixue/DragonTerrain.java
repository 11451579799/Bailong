package dev.jixue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** One budget per dragon, shared by pre-move collision clearing and articulated contacts. */
final class DragonTerrain {
    static final int MAX_EDITS = 32, MAX_PROBES = 720;
    static final long MAX_NANOS = 1_000_000;

    static final class Budget {
        int tick = -1, probes, edits;
        long spent;

        void begin(int now) {
            if (tick == now)
                return;
            tick = now;
            probes = edits = 0;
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
    private BlockPos epicenter;
    boolean shapedArena;
    private int firstPart, firstLink, rumbleTick = -10;
    private long start;

    boolean allowed(ServerLevel level) {
        return BossConfig.get().terrainDestruction && level.getGameRules().get(GameRules.MOB_GRIEFING);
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

    private void strike(ServerLevel level, WhiteDragon dragon, int x, int y, int z, boolean strong, boolean impact) {
        budget.probes++;
        cursor.set(x, y, z);
        if (!level.isInsideBuildHeight(y))
            return;
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null)
            return;
        var state = chunk.getBlockState(cursor);
        if (state.isAir())
            return;
        Block block = state.getBlock();
        if (block instanceof LiquidBlock || block == Blocks.BEDROCK || block == Blocks.OBSIDIAN ||
                block == Blocks.BEACON || block == Blocks.END_PORTAL_FRAME || state.is(BlockTags.PORTALS))
            return;
        if (!eligible(state.is(BlockTags.DRAGON_IMMUNE), state.hasBlockEntity(),
                state.getDestroySpeed(level, cursor), block.getExplosionResistance()))
            return;
        // Vanilla destruction already emits the matching break particles and updates neighbors.
        if (!level.destroyBlock(cursor.immutable(), false, dragon))
            return;
        budget.edits++;
        if (impact && budget.edits <= 3)
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, state), x + .5, y + 1, z + .5, 12, .45,
                    .27, .45, .2);
        if (strong && dragon.tickCount - rumbleTick >= 8) {
            dragon.playSound(SoundEvents.GENERIC_EXPLODE.value(), .75f, .56f);
            rumbleTick = dragon.tickCount;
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

    void breach(ServerLevel level, WhiteDragon dragon, Vec3 velocity, boolean heavy) {
        if (!allowed(level) || velocity.lengthSqr() < 1e-6)
            return;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        AABB target = dragon.getBoundingBox().move(velocity);
        boolean hard = strong(heavy, velocity.lengthSqr());
        if (velocity.x != 0)
            face(level, dragon, target, velocity, 0, hard, true);
        if (velocity.y != 0)
            face(level, dragon, target, velocity, 1, hard, true);
        if (velocity.z != 0)
            face(level, dragon, target, velocity, 2, hard, true);
        active();
    }

    // Test the moving spine before terrain constraints push its links away.
    // Rotate the starting link so a wall touching the head cannot starve the tail.
    boolean clearSpine(ServerLevel level, WhiteDragon dragon, Vec3 origin, Vector3f[] next, Vector3f[] previous,
            Vector3f travel) {
        if (!allowed(level))
            return false;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        int before = budget.edits;
        for (int n = 0; n < Flight.LINKS && active(.80f); n++) {
            int i = firstLink;
            firstLink = (firstLink + 13) % Flight.LINKS;
            Vector3f p = next[i], old = previous[i];
            float dx = p.x - old.x + travel.x, dy = p.y - old.y + travel.y, dz = p.z - old.z + travel.z;
            float speed = dx * dx + dy * dy + dz * dz;
            if (speed < .000004f || speed > 64f)
                continue;
            double x = origin.x + p.x, y = origin.y + Flight.RENDER_Y_OFFSET + p.y, z = origin.z + p.z;
            double r = Flight.WORLD_RAD[i], rr = r * r;
            for (int bx = Mth.floor(x - r); bx <= Mth.floor(x + r) && budget.available(.80f); bx++) {
                for (int by = Mth.floor(y - r); by <= Mth.floor(y + r) && budget.available(.80f); by++) {
                    for (int bz = Mth.floor(z - r); bz <= Mth.floor(z + r) && budget.available(.80f); bz++) {
                        double sx = x - Math.clamp(x, bx, bx + 1), sy = y - Math.clamp(y, by, by + 1),
                                sz = z - Math.clamp(z, bz, bz + 1);
                        if (sx * sx + sy * sy + sz * sz >= rr)
                            continue;
                        strike(level, dragon, bx, by, bz, strong(false, speed), false);
                        if (!active(.80f))
                            break;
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
    static int fractureX(int ray, int r) {
        int x = (int) Math.round(r * Math.sqrt(3) / 2);
        return ray == 0 || ray == 3 ? 0 : ray < 3 ? x : -x;
    }

    static int fractureZ(int ray, int r) {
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
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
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

    // A column follows the passing wave. Never lift an entity, fill a sheltered space,
    // force a chunk load or replace an existing block. A skipped column stays skipped.
    private void raise(ServerLevel level, int x, int y, int z, int height) {
        if (!active() || !level.isInsideBuildHeight(y) || !level.isInsideBuildHeight(y + height + 2))
            return;
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || budget.probes + height + 3 > MAX_PROBES)
            return;
        budget.probes += height + 3;
        var floor = chunk.getBlockState(cursor.set(x, y, z));
        if (floor.hasBlockEntity() || floor.is(BlockTags.DRAGON_IMMUNE) || !floor.getFluidState().isEmpty()
                || !(floor.is(BlockTags.BASE_STONE_OVERWORLD) || floor.is(BlockTags.BASE_STONE_NETHER)
                || floor.is(BlockTags.DIRT) || floor.is(BlockTags.SAND) || floor.is(Blocks.GRAVEL)
                || floor.is(Blocks.SANDSTONE) || floor.is(Blocks.END_STONE) || floor.is(Blocks.SNOW_BLOCK)
                || floor.is(Blocks.ICE)) || !floor.isCollisionShapeFullBlock(level, cursor))
            return;
        if (!level.canSeeSky(cursor.set(x, y + 1, z)))
            return;
        for (int dy = 1; dy <= height + 2; dy++)
            if (!chunk.getBlockState(cursor.set(x, y + dy, z)).isAir())
                return;
        var box = new AABB(x, y + 1, z, x + 1, y + height + 1, z + 1).inflate(.1);
        if (!level.getEntities((net.minecraft.world.entity.Entity) null, box).isEmpty())
            return;
        for (int dy = 1; dy <= height && active(); dy++) {
            cursor.set(x, y + dy, z);
            if (!chunk.getBlockState(cursor).isAir())
                break;
            if (!level.setBlockAndUpdate(cursor.immutable(), Blocks.PACKED_ICE.defaultBlockState()))
                break;
            budget.edits++;
        }
    }

    private void uplift(ServerLevel level, int radius) {
        int x = epicenter.getX(), y = epicenter.getY(), z = epicenter.getZ();
        for (int ray = 0; ray < 6 && active(); ray += 2) {
            for (int side = -2; side <= 2; side++) {
                if (side == 0)
                    continue;
                int height = ridgeHeight(radius, side);
                if (height > 0)
                    raise(level, x + ridgeX(ray, radius, side), y, z + ridgeZ(ray, radius, side), height);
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
                fracture(level, dragon, x + fractureX(ray, radius), y, z + fractureZ(ray, radius));
        }
    }

    void tick(ServerLevel level, WhiteDragon dragon, DragonPart[] parts, boolean heavy, Vec3 impact, int eclipseTick) {
        if (!allowed(level)) {
            epicenter = null;
            return;
        }
        if (eclipseTick <= 0 || eclipseTick > 14)
            epicenter = null;
        budget.begin(dragon.tickCount);
        start = System.nanoTime();
        if (impact != null) {
            level.sendParticles(ParticleTypes.CLOUD, impact.x, impact.y, impact.z, 40, 1.65, .1, 1.65, .16);
            int x = Mth.floor(impact.x), y = Mth.floor(impact.y - .25), z = Mth.floor(impact.z);
            if (eclipseTick == 0 && !shapedArena) {
                // Only the server-confirmed contact can start a travelling fracture.
                epicenter = new BlockPos(x, y, z);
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
                uplift(level, shelf);
        }
        for (int n = 0; n < parts.length && active(); n++) {
            DragonPart part = parts[firstPart];
            firstPart = (firstPart + 1) % parts.length;
            if (part == null || part.isRemoved())
                continue;
            Vec3 delta = part.moveDelta();
            double speed = delta.lengthSqr();
            if (speed < .000004 || speed > 64)
                continue; // ignore stationary poses and teleport discontinuities
            double x = Math.abs(delta.x), y = Math.abs(delta.y), z = Math.abs(delta.z);
            AABB box = part.getBoundingBox();
            boolean hard = strong(heavy, speed);
            if (x > .002)
                face(level, dragon, box, delta, 0, hard, false);
            if (y > .002)
                face(level, dragon, box, delta, 1, hard, false);
            if (z > .002)
                face(level, dragon, box, delta, 2, hard, false);
        }
        active();
    }
}
