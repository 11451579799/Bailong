package dev.jixue.entity;

import dev.jixue.flight.Flight;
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
    FALL, APPROACH, CLAW, RETURN;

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
        // Keep the wide turning radius on the original and lower ledges.
        // Only search inward if damage closed all eight radial approaches.
        if (this == RETURN) {
            for (int dy = -1; dy >= -depth; dy--) {
                Vec3 target = null;
                double best = Double.POSITIVE_INFINITY;
                for (int x = -7; x <= 7; x++) {
                    for (int z = -7; z <= 7; z++) {
                        int radiusSq = x * x + z * z;
                        if (radiusSq > 7 * 7 || radiusSq < 4 * 4)
                            continue;
                        Vec3 spot = center.add(x, 0, z);
                        double distance = spot.distanceToSqr(projected);
                        if (distance < best && spot.subtract(foe).horizontalDistanceSqr() >= 6.8 * 6.8
                                && supported.test(spot, dy)) {
                            target = spot;
                            best = distance;
                        }
                    }
                }
                if (target != null)
                    return target;
            }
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
        if (this == FALL || this == APPROACH) {
            // Towers and gate roofs can catch the head ten blocks above an otherwise open floor.
            // Search the inner ring through the full descent, allowing the low steps around the dais.
            Vec3 best = null;
            double cost = Double.POSITIVE_INFINITY;
            // Leave a short approach to the cheek, even before the player starts chasing.
            boolean low = this == APPROACH;
            double flank = low ? 2.9 : 3.6 * dragon.bodyScale();
            for (int i = low ? -1 : 0; i < 25; i++) {
                double a = i * Math.PI / 6;
                double radius = i == 24 ? 0 : i < 12 ? 7 : 4;
                Vec3 spot = i < 0 ? projected.with(Direction.Axis.Y, height)
                        : center.add(radius * Math.cos(a), 0, radius * Math.sin(a));
                double distance = spot.subtract(foe).horizontalDistance();
                // A few steps along the paving beat a perch above the gate.
                if (low && distance > 8)
                    continue;
                double score = Math.abs(distance - flank) * 2
                        + projected.subtract(spot).horizontalDistance() * .48;
                if (score >= cost)
                    continue;
                AABB column = size.makeBoundingBox(low ? spot : spot.add(0, 2.5, 0)).inflate(.3, 0, .3)
                        .expandTowards(0, Math.clamp(dragon.getY() - height, 8, 32), 0);
                if (!DragonTerrain.loaded(s, Mth.floor(column.minX), Mth.floor(column.minZ),
                        Mth.floor(column.maxX), Mth.floor(column.maxZ)) || !s.noBlockCollision(dragon, column))
                    continue;
                if (!s.getBlockCollisions(dragon, size.makeBoundingBox(spot).move(0, -4, 0)).iterator().hasNext())
                    continue;
                if (i < 0)
                    return spot;
                cost = score;
                best = spot;
            }
            if (low || best != null)
                return best;
        }
        java.util.function.BiPredicate<Vec3, Integer> supported = (spot, dy) -> {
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
        };
        if (this == RETURN) {
            // A clear snout alone can leave the neck balanced on a broken
            // stele. Prefer a lane with room for the first section of the coil.
            Vec3 free = choose(projected, center, foe, dragon.bodyScale(), (spot, dy) -> {
                if (spot.subtract(foe).horizontalDistanceSqr() < 8.5 * 8.5 || !supported.test(spot, dy))
                    return false;
                Vec3 offset = spot.subtract(center);
                double turn = Math.toRadians(Flight.courtYaw(offset, dragon.heading()));
                Vec3 back = new Vec3(Math.sin(turn), 0, -Math.cos(turn));
                double radius = Flight.WORLD_RAD[8] * dragon.bodyScale();
                for (int i = 1; i <= 2; i++) {
                    Vec3 p = spot.add(back.scale(2 * i * radius)).add(offset.normalize().scale(.8 * i));
                    if (p.subtract(foe).horizontalDistanceSqr() < (radius + 3) * (radius + 3))
                        return false;
                    AABB neck = AABB.ofSize(p.add(0, 4, 0), 2 * radius, 3.5, 2 * radius);
                    if (!DragonTerrain.loaded(s, Mth.floor(neck.minX), Mth.floor(neck.minZ),
                            Mth.floor(neck.maxX), Mth.floor(neck.maxZ)) || !s.noBlockCollision(dragon, neck))
                        return false;
                }
                return true;
            });
            if (free != null)
                return free;
        }
        return choose(projected, center, foe, dragon.bodyScale(), supported);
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
