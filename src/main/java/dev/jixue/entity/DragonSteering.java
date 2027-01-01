package dev.jixue.entity;

import dev.jixue.math.Easing;
import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.flight.FlightCollider;
import dev.jixue.flight.PursuitPath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Per-dragon momentum and terrain probes. Only travel() moves the live entity. */
final class DragonSteering {
    private final WhiteDragon dragon;
    private final AttackCycle attack;
    private final double[] supportSamples = new double[5];
    private double smoothTerrainY;
    private boolean terrainInit;
    double groundClearance = 4.0;
    Vec3 velocity = Vec3.ZERO, accel = Vec3.ZERO;
    float yawVel;
    private int lastPush = -20;

    DragonSteering(WhiteDragon dragon, AttackCycle attack) {
        this.dragon = dragon;
        this.attack = attack;
    }

    void drive(Vec3 desired, double thrust, double response, double drag) {
        integrate(desired, thrust, response, drag, true, 0);
    }

    // A clear landing column does not guarantee that the broad skull
    // can cross the gate leading into it. Check only the swept underside.
    void descend(ServerLevel level, Vec3 remaining, boolean airborne) {
        velocity = PursuitPath.fallStep(velocity, remaining, airborne);
        accel = Vec3.ZERO;
        if (!airborne || dragon.altarPos == null)
            return;
        AABB path = descentPath(dragon.getBoundingBox(), velocity, remaining);
        if (path == null || !DragonTerrain.loaded(level, Mth.floor(path.minX), Mth.floor(path.minZ),
                Mth.floor(path.maxX), Mth.floor(path.maxZ)))
            return;
        double drop = Shapes.collide(Direction.Axis.Y, path,
                level.getBlockCollisions(dragon, path.expandTowards(0, velocity.y, 0)), velocity.y);
        if (drop > velocity.y)
            velocity = velocity.with(Direction.Axis.Y, drop);
    }

    static AABB descentPath(AABB box, Vec3 step, Vec3 remaining) {
        double height = -remaining.y;
        if (step.y >= 0 || height <= 1.8 || height > 16 || step.horizontalDistanceSqr() < .04)
            return null;
        // The head can drop below the lintel while still turning. Probe along
        // the fixed landing bearing for up to eight ticks of full-speed glide.
        double reach = Math.min(1, 8 * 1.8 / remaining.horizontalDistance());
        return new AABB(box.minX, box.minY, box.minZ, box.maxX, box.minY + .05, box.maxZ)
                .expandTowards(remaining.x * reach, 0, remaining.z * reach);
    }

    void pushOff(int remaining) {
        lastPush = dragon.tickCount;
        drive(PursuitPath.pushOff(dragon.heading(), remaining), .15, .46, .018);
        look(velocity, 5F, 1.15F);
    }

    void followSpiral(Vec3 point, Vec3 tangent) {
        Vec3 desired = PursuitPath.spiralVelocity(point.subtract(dragon.position()), tangent);
        integrate(desired, .26, .28, 0, false, 1.62);
    }

    /** Cruise and attack share one momentum update, including drag and lift. */
    private void integrate(Vec3 desired, double thrust, double response, double drag, boolean powered,
            double cruiseSpeed) {
        int sincePush = dragon.tickCount - lastPush;
        boolean clear = !dragon.horizontalCollision && !dragon.verticalCollision;
        boolean gliding = !powered && clear && attack.move() == null && !dragon.staggered();
        if (!powered && clear && sincePush < 10)
            desired = PursuitPath.leaveGround(velocity, desired, sincePush);
        Vec3 force = desired.subtract(velocity);
        double mag = force.length();
        if (mag > thrust)
            force = force.scale(thrust / mag);
        accel = accel.lerp(force, response);
        Vec3 next = velocity.add(accel);
        double speed = velocity.length();
        if (speed > 1e-3) {
            Vec3 direction = velocity.scale(1.0 / speed);
            Vec3 forward = Vec3.directionFromRotation(0, dragon.heading()).scale(.55).add(direction.scale(.45)).normalize();
            Vec3 along = forward.scale(velocity.dot(forward));
            Vec3 side = velocity.subtract(along);
            double dragAlong = drag + (gliding ? .030 : powered ? .032 : .042) * along.length();
            double dragSide = powered ? .07 + .26 * side.length() : .11 + .34 * side.length();
            double gravity = PursuitPath.slopeDrag(direction.y, speed, gliding ? .040 : powered ? .018 : .022);
            next = next.subtract(along.scale(dragAlong)).subtract(side.scale(dragSide)).subtract(direction.scale(gravity));
        }
        if (!powered) {
            if (desired.y >= -.05 && speed > .12 && groundClearance < 3.6)
                next = next.add(0, .0075 * Easing.smooth((3.6 - groundClearance) / 2.2)
                        * Easing.smooth((speed - .10) / .20), 0);
            double cap = Math.max(cruiseSpeed * 1.38, speed * .92);
            if (next.lengthSqr() > cap * cap)
                next = next.scale(cap / next.length());
        }
        // Keep contact timing on committed attacks, let the heavier body coast in free flight.
        double inertia = 1 + (dragon.bodyScale() - 1) * (powered ? .16 : .80);
        next = PursuitPath.brake(velocity, next, powered || dragon.staggered(), inertia);
        velocity = gliding ? PursuitPath.bank(velocity, next, inertia) : next;
    }

    void charge(ServerLevel s, Vec3 end, int step, int duration, float yaw, double followThrough) {
        Vec3 to = end.subtract(dragon.position());
        Vec3 forward = Vec3.directionFromRotation(0, yaw);
        double along = to.dot(forward);
        boolean low = dragon.answeringLowPass();
        Vec3 desired;
        if (along < 0) {
            desired = forward.scale(.78).add(0, low ? 0 : .46, 0);
        } else {
            double left = to.length(), time = Math.max(1, duration - step);
            double speed = Math.min(3.15, Math.min(1.05 + step, Math.max(.55, left / time * 1.72)));
            double lift = low ? 0 : Easing.smooth((step - duration + 4) / 4.);
            double rate = left < 1e-4 ? 0 : speed / left;
            double floor = dragon.attackFloor();
            double vy = end.y < floor ? to.y * rate - .15 * (1 - lift)
                    : PursuitPath.biteVelocity(dragon.getY() - floor, along - followThrough, speed,
                            low ? end.y - floor : PursuitPath.BITE_HEIGHT);
            desired = new Vec3(to.x * rate, vy + .58 * lift, to.z * rate);
        }
        if (!dragon.terrain.canBreach(s, dragon)) {
            double floor = bilinearTerrain(s, dragon.getX() + desired.x, dragon.getZ() + desired.z, dragon.getY());
            desired = desired.with(Direction.Axis.Y, Math.max(desired.y, Math.min(.74, floor + .45 - dragon.getY())));
        }
        drive(desired, step < 3 ? 0.68 : 0.48, 0.46, 0.024);
        // At the end of the bank the lateral momentum still points across the lane.
        if (attack.move() == Move.LANCE && attack.clock() >= Battle.RETURN_BITE)
            lookYaw(yaw, 19F, 2.8F);
        else if (velocity.horizontalDistanceSqr() > .004)
            look(velocity, 11F, 1.9F);
        else
            lookYaw(yaw, 9F, 1.6F);
    }

    void vault(Vec3 course, double vy) {
        double previous = velocity.y;
        drive(course.add(0, vy, 0), .62, .72, .03);
        // Support the vertical stroke against drag without snapping to a height.
        double assisted = velocity.y + .72 * (vy - velocity.y);
        velocity = velocity.with(Direction.Axis.Y, Math.clamp(assisted, previous - .56, previous + .56));
    }

    void plunge(Vec3 center, int remaining) {
        Vec3 delta = center.subtract(dragon.position());
        boolean diving = attack.move() == Move.ECLIPSE || attack.move() == Move.SKYFALL;
        double limit = diving ? 3.65 : 2.95;
        double speed = Math.clamp(delta.length() / Math.max(1, remaining) * 1.62, .35, limit);
        drive(delta.normalize().scale(speed), diving ? .94 : .62, .46, .034);
        velocity = PursuitPath.diveStep(velocity, delta, remaining, limit);
        if (velocity.horizontalDistanceSqr() > .02)
            look(velocity, 8.5F, 1.5F);
    }

    static Vec3 bezier(Vec3 p0, Vec3 p1, Vec3 p2, Vec3 p3, double t) {
        double u = 1.0 - t;
        return p0.scale(u * u * u).add(p1.scale(3 * u * u * t)).add(p2.scale(3 * u * t * t)).add(p3.scale(t * t * t));
    }

    void look(Vec3 dir, float maxSpeed, float maxAccel) {
        if (dir.horizontalDistanceSqr() < .0001)
            return;
        lookYaw((float) Math.toDegrees(Math.atan2(-dir.x, dir.z)), maxSpeed, maxAccel);
    }

    void lookYaw(float wanted, float maxSpeed, float maxAccel) {
        float delta = (float) Math.IEEEremainder(wanted - dragon.heading(), 360F);
        double spd = velocity.horizontalDistance();
        float turnLoad = (float) Math.sqrt(dragon.bodyScale());
        maxAccel /= turnLoad;
        float aeroMax = (float) (maxSpeed / (turnLoad * (1.0 + 0.65 * spd)));
        float desiredVel = Math.clamp(delta * 0.17F, -aeroMax, aeroMax);
        yawVel *= 0.92F;
        float dv = Math.clamp(desiredVel - yawVel, -maxAccel, maxAccel);
        yawVel += dv;
        if (Math.abs(delta) < 0.10F && Math.abs(yawVel) < 0.15F) {
            yawVel = 0F;
            dragon.face(wanted);
            return;
        }
        dragon.face(dragon.heading() + yawVel);
    }

    // Allow a free pass to coast after a power stroke. Keep the original
    // stopping authority at obstacles, on reversals and near the waypoint.
    void cruise(Vec3 dst, double speed, double maxAccel, double slowRadius, float yawLimit, float yawAccel) {
        Vec3 path = dst.subtract(dragon.position());
        double coast = PursuitPath.coast(path, velocity, speed, slowRadius);
        steer(dst, coast, maxAccel / Math.sqrt(dragon.bodyScale()), slowRadius * Math.sqrt(dragon.bodyScale()));
        if (velocity.horizontalDistanceSqr() < .003) {
            yawVel *= .75f;
            return;
        }
        // Look a few ticks into the bend, with bounded lead through reversals.
        Vec3 nose = PursuitPath.lead(velocity, path);
        look(nose, yawLimit, yawAccel);
    }

    /** Aerodynamic flight steering: finite-jerk thrust, anisotropic quadratic drag, PE<->KE exchange, and ground-effect cushion. */
    void steer(Vec3 dst, double maxSpeed, double maxAccel, double slowRadius) {
        Vec3 d = dst.subtract(dragon.position());
        double dist = d.length();
        Vec3 desired;
        if (dist < 0.015) {
            desired = Vec3.ZERO;
        } else {
            double ramp = dist >= slowRadius ? 1.0 : Easing.smooth(dist / Math.max(0.5, slowRadius));
            desired = d.scale((maxSpeed * ramp) / dist);
        }
        integrate(desired, maxAccel, .28, 0, false, maxSpeed);
    }

    double terrainTop(ServerLevel s, double x, double z, double refY) {
        int bx = Mth.floor(x), bz = Mth.floor(z);
        // Cruise altitude is above the local cave probe. Resolve open sky
        // against the surface, never against a fictitious floor six blocks down.
        var chunk = s.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        if (chunk == null)
            return refY - 6.0;
        int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) + 1;
        if (surface > s.getMinY() && surface < refY - 11)
            return surface;
        int top = Math.min(chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz), Mth.floor(refY) + 4);
        int bot = Math.max(s.getMinY(), Mth.floor(refY) - 12);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = top; y >= bot; y--) {
            BlockState st = chunk.getBlockState(pos.set(bx, y, bz));
            if (st.isAir())
                continue;
            VoxelShape shape = st.getCollisionShape(s, pos);
            if (!shape.isEmpty())
                return y + shape.max(Direction.Axis.Y);
        }
        return refY - 6.0;
    }

    double bilinearTerrain(ServerLevel s, double x, double z, double refY) {
        double gx = x - 0.5, gz = z - 0.5;
        int x0 = Mth.floor(gx), z0 = Mth.floor(gz);
        double fx = gx - x0, fz = gz - z0;
        double h00 = terrainTop(s, x0 + 0.5, z0 + 0.5, refY);
        double h10 = terrainTop(s, x0 + 1.5, z0 + 0.5, refY);
        double h01 = terrainTop(s, x0 + 0.5, z0 + 1.5, refY);
        double h11 = terrainTop(s, x0 + 1.5, z0 + 1.5, refY);
        return FlightCollider.groundHeight(h00, h10, h01, h11, fx, fz);
    }

    /** Keeps flight waypoints safely above bilinear terrain with forward lookahead so climbs/dives are silky smooth. */
    Vec3 safePoint(ServerLevel s, Vec3 target, double minClearance) {
        double here = bilinearTerrain(s, target.x, target.z, target.y);
        Vec3 hVel = velocity.horizontal();
        double sampleY = here;
        if (hVel.lengthSqr() > 0.0025) {
            Vec3 ahead = target.add(hVel.normalize().scale(5.0));
            double front = bilinearTerrain(s, ahead.x, ahead.z, target.y);
            sampleY = Math.max(here, here * 0.45 + front * 0.55);
        }
        if (!terrainInit) {
            smoothTerrainY = sampleY;
            terrainInit = true;
        } else {
            double dy = Math.clamp(sampleY - smoothTerrainY, -0.6, 0.6);
            smoothTerrainY += dy * 0.28;
        }
        double floorY = Math.max(here, smoothTerrainY);
        groundClearance = Math.max(0.0, dragon.getY() - floorY);
        double y = Math.max(target.y, floorY + minClearance);
        int bx = Mth.floor(target.x), bz = Mth.floor(target.z);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        var chunk = s.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
        int roof = chunk == null ? Integer.MIN_VALUE : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, bx, bz);
        for (int cy = Mth.floor(y) + 2; cy <= Math.min(roof, Mth.floor(y) + 5); cy++) {
            BlockState st = chunk.getBlockState(pos.set(bx, cy, bz));
            if (!st.isAir() && !st.getCollisionShape(s, pos).isEmpty()) {
                y = Math.min(y, cy - 3.6);
                y = Math.max(y, floorY + 1.4);
                break;
            }
        }
        double ceiling = s.getMaxY() - 6;
        Vec3 out = new Vec3(target.x, Math.min(y, ceiling), target.z);
        AABB box = dragon.getDimensions(dragon.getPose()).makeBoundingBox(out);
        if (!s.noBlockCollision(dragon, box)) {
            for (double lift = 1.5; lift <= 6.0 && out.y + lift <= ceiling; lift += 1.5) {
                Vec3 higher = out.add(0, lift, 0);
                if (s.noBlockCollision(dragon, dragon.getDimensions(dragon.getPose()).makeBoundingBox(higher)))
                    return higher;
            }
        }
        return out;
    }

    void guardFlight(ServerLevel level, BlockPos altarPos, boolean heavyFrame) {
        float support = dragon.support();
        if (altarPos != null) {
            support = altarPos.getY();
        } else if (!Float.isFinite(support) || (dragon.tickCount & 3) == 0) {
            // Use the shoulders of the flight path. Probing the strike target follows a
            // falling player into a trench, while a heightmap alone mistakes roofs for floors.
            double x = dragon.getX() + 1.5 * velocity.x, z = dragon.getZ() + 1.5 * velocity.z, y = dragon.getY();
            supportSamples[0] = terrainTop(level, x, z, y);
            supportSamples[1] = terrainTop(level, x + 4, z, y);
            supportSamples[2] = terrainTop(level, x - 4, z, y);
            supportSamples[3] = terrainTop(level, x, z + 4, y);
            supportSamples[4] = terrainTop(level, x, z - 4, y);
            support = PursuitPath.support(supportSamples, support);
        }
        if (support != dragon.support())
            dragon.setSupport(support);
        Move move = attack.move();
        boolean slam = move == Move.WAVE || move == Move.ECLIPSE && dragon.clock() <= Battle.SLAM + 1;
        boolean contact = dragon.staggered() || slam || heavyFrame;
        double minimum = dragon.staggered() ? .48 : slam ? (move == Move.ECLIPSE ? 1.1 : .38) : heavyFrame ? .64
                : dragon.lastStand() || attack.closeRecovery()
                        || dragon.answeringLowPass() && attack.resting() && !attack.lastHit() ? .58
                : attack.resting() || move == Move.TAIL ? 1.65 : 3.35;
        double vy = PursuitPath.vertical(velocity.y, dragon.getY() - support, minimum, contact);
        if (vy > velocity.y) {
            velocity = velocity.with(Direction.Axis.Y, vy);
            if (accel.y < 0)
                accel = accel.with(Direction.Axis.Y, 0);
        }
    }
}
