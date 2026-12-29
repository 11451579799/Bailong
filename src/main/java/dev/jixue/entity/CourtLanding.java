package dev.jixue.entity;

import dev.jixue.flight.PursuitPath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Terrain checks shared by court attacks and the post-battle glide. */
enum CourtLanding {
    FALL, CLAW, RETURN;

    Vec3 choose(Vec3 projected, Vec3 center, Vec3 foe, float scale,
            java.util.function.BiPredicate<Vec3, Integer> supported) {
        // The inner walk steps down from the altar. Prefer the original
        // pavement, then let landingBed settle onto an exposed lower course.
        int depth = this == RETURN ? 4 : 1;
        for (int layer = 1; layer <= depth; layer++) {
            int dy = -layer;
            Vec3 target = PursuitPath.courtLanding(projected, center, foe, scale, spot -> {
                double distance = spot.subtract(foe).horizontalDistanceSqr();
                if (this == CLAW && distance > 15 * 15 || this == RETURN && distance < 6.8 * 6.8)
                    return false;
                return supported.test(spot, dy);
            });
            if (target != null)
                return target;
        }
        return null;
    }

    // Pick the descent lane before publishing any cast coordinates. Check the
    // whole width through the gate eaves as well as the tile under the snout.
    Vec3 find(WhiteDragon dragon, ServerLevel s, BlockPos altarPos, Vec3 projected, Vec3 foe, double height) {
        if (altarPos == null || Math.abs(height - altarPos.getY()) > 1.5)
            return null;
        Vec3 center = Vec3.atBottomCenterOf(altarPos).with(Direction.Axis.Y, height);
        var size = dragon.getDimensions(dragon.getPose());
        return choose(projected, center, foe, dragon.bodyScale(), (spot, dy) -> {
            BlockPos tile = BlockPos.containing(spot.x, altarPos.getY() + dy, spot.z);
            if (!s.isLoaded(tile) || s.getBlockState(tile).getCollisionShape(s, tile).isEmpty())
                return false;
            AABB lane = size.makeBoundingBox(spot).inflate(.24, 0, .24).expandTowards(0, 5, 0);
            if (!DragonTerrain.loaded(s, Mth.floor(lane.minX), Mth.floor(lane.minZ),
                    Mth.floor(lane.maxX), Mth.floor(lane.maxZ)))
                return false;
            if (this != RETURN)
                return s.noBlockCollision(dragon, lane);
            // The adult skull spans six blocks. A stair or mossy ledge beside the
            // centre supports it too. Approach above that ledge, then settle by
            // normal collision. A wall or an overhanging gate still closes the lane.
            double top = spot.y;
            for (VoxelShape shape : s.getBlockCollisions(dragon, lane)) {
                if (shape.isEmpty())
                    continue;
                top = Math.max(top, shape.max(Direction.Axis.Y));
                if (top > spot.y + 2)
                    return false;
            }
            return top == spot.y || s.noBlockCollision(dragon, lane.move(0, top - spot.y, 0));
        });
    }

    // An altar's flight floor or a temporary bridge can be above the final
    // landing site. Let vanilla stop the head on the first real ledge.
    static double landingBed(WhiteDragon dragon, ServerLevel s) {
        double bed = Math.min(dragon.support(), dragon.getY());
        if (dragon.getY() > bed + 2.2)
            return bed;
        var probe = new BlockPos.MutableBlockPos();
        for (int y = Mth.floor(dragon.getY()); y >= Math.max(s.getMinY(), Mth.floor(dragon.getY()) - 12); y--) {
            probe.set(dragon.getBlockX(), y, dragon.getBlockZ());
            BlockState block = s.getBlockState(probe);
            if (!block.getFluidState().isEmpty())
                return bed;
            VoxelShape shape = block.getCollisionShape(s, probe);
            if (!shape.isEmpty())
                return Math.min(dragon.getY(), y + shape.max(Direction.Axis.Y));
        }
        return bed;
    }
}
