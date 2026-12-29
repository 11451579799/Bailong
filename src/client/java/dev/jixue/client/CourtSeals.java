package dev.jixue.client;

import dev.jixue.entity.WhiteDragon;
import dev.jixue.world.ModBlocks;
import java.lang.ref.WeakReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Extraction-only cache. Deferred geometry receives an immutable world mask and its own interpolated origin. */
final class CourtSeals {
    private static final Direction[] SIDES = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    private final BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
    private WeakReference<Object> owner = new WeakReference<>(null);
    private BlockPos center;
    private int tick;
    private int mask;

    record Snapshot(BlockPos center, Vec3 origin, int mask) {
        static final Snapshot NONE = new Snapshot(BlockPos.ZERO, Vec3.ZERO, 0);

        Vec3 position(int side) {
            Direction dir = SIDES[side];
            return new Vec3(center.getX() + dir.getStepX() * 21 + .5 - origin.x,
                    center.getY() + 1.5 - origin.y + .55,
                    center.getZ() + dir.getStepZ() * 21 + .5 - origin.z);
        }
    }

    Snapshot capture(WhiteDragon dragon, Vec3 origin) {
        if (!dragon.sealReady()) {
            invalidate();
            return Snapshot.NONE;
        }
        BlockPos pos = dragon.stormCenter();
        if (!matches(dragon, dragon.tickCount, pos)) {
            int bits = 0;
            for (int i = 0; i < SIDES.length; i++) {
                Direction dir = SIDES[i];
                probe.set(pos.getX() + dir.getStepX() * 21, pos.getY() + 1, pos.getZ() + dir.getStepZ() * 21);
                if (dragon.level().getBlockState(probe).is(ModBlocks.RUIN_SEAL))
                    bits |= 1 << i;
            }
            remember(dragon, dragon.tickCount, pos, bits);
        }
        return snapshot(origin);
    }

    Snapshot snapshot(Vec3 origin) {
        return mask == 0 ? Snapshot.NONE : new Snapshot(center, origin, mask);
    }

    boolean matches(Object entity, int age, BlockPos pos) {
        return owner.refersTo(entity) && tick == age && pos.equals(center);
    }

    void remember(Object entity, int age, BlockPos pos, int bits) {
        if (!owner.refersTo(entity))
            owner = new WeakReference<>(entity);
        center = pos.immutable();
        tick = age;
        mask = bits;
    }

    void invalidate() {
        owner.clear();
        mask = 0;
    }
}
