package dev.jixue.combat;

import dev.jixue.combat.Battle.Move;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** Geometry shared by all targets of one server frame. No world queries or damage side effects. */
public record StrikeZone(Move move, int age, Vec3 origin, Vec3 axis, Vec3 head, List<Vec3> marks, Rush rush, int cut) {
    public enum Contact { MISS, JUMP_WINDOW, HIT, FIRST_BITE }

    public record Rush(Vec3 snout, Vec3 skull, double width, double length, Vec3 returnStart, Vec3 returnEnd) {
        boolean inReturnLane(Vec3 pos) {
            return Battle.inBiteLane(returnEnd.x - returnStart.x, returnEnd.z - returnStart.z,
                    pos.x - returnStart.x, pos.z - returnStart.z, width);
        }
    }

    private static final double FROST_COS = Math.cos(Math.toRadians(Battle.FROST_HALF));

    public StrikeZone {
        // Both the rendered sweep and the hit cone follow this frame's direction.
        if (move == Move.FROST)
            axis = axis.yRot((float) Battle.breathAngle(age));
    }

    public static boolean wave(Move move, int age) {
        return move == Move.WAVE || move == Move.ECLIPSE && age >= Battle.SLAM && age < Battle.SLAM + 20;
    }

    public static boolean resolves(Move move, int age) {
        if (move == Move.TAIL)
            return age >= Battle.TAIL_IMPACT && age <= Battle.TAIL_END;
        if (move == Move.SKYFALL)
            return age >= Battle.SKY_IMPACT;
        return move.pulse(age) || wave(move, age) || move == Move.FROST || Battle.isRush(move);
    }

    public Contact contact(Vec3 pos) {
        double dx = pos.x - origin.x, dz = pos.z - origin.z;
        double dy = pos.y - origin.y;
        double radius = Math.sqrt(dx * dx + dz * dz);
        double across = dx * axis.z - dz * axis.x, along = dx * axis.x + dz * axis.z;
        double height = Math.min(Math.abs(dy), Math.abs(pos.y - head.y));
        return switch (move) {
        case SKYFALL -> {
            int t = age - Battle.SKY_IMPACT;
            if (t < 0 || age >= move.duration())
                yield Contact.MISS;
            if (t == 0 && radius <= Battle.SKY_CORE && Math.abs(dy) < 12)
                yield Contact.HIT;
            boolean overlaps = Math.abs(radius - Battle.wave(t)) <= Battle.SKY_WAVE_HALF;
            yield ground(overlaps && Math.abs(dy) < .65, overlaps);
        }
        case CYCLONE, REBOUND -> hit(pos.distanceToSqr(marks.getFirst()) < 5 * 5);
        case TAIL -> Math.abs(radius - Battle.tailFront(age)) <= Battle.TAIL_HALF
                ? ground(Battle.tail(radius, along, dy), Battle.tail(radius, along, 0)) : Contact.MISS;
        case WAVE -> shockwave(radius, Battle.waveTick(age), dy, Battle.WAVE_HALF, 1.10);
        case STAR -> hit(Battle.crossing(across, along, age >= Battle.SECOND_BLOOM) && height < 4.2);
        case LANCE -> lance(pos);
        case THUNDER -> hit(height < 6.5 && horizontalSq(marks.getFirst(), pos) <= Battle.THUNDER_RADIUS * Battle.THUNDER_RADIUS);
        case PETAL, ECLIPSE -> {
            if (move == Move.ECLIPSE && age >= Battle.SLAM && Battle.shelter(cut, dx, dz))
                yield Contact.MISS;
            if (age == Battle.AFTERSHOCK)
                yield ground(Battle.faultHit(dx, dz, dy), Battle.faultHit(dx, dz, 0));
            if (wave(move, age))
                yield shockwave(radius, age - Battle.SLAM, dy, Battle.SLAM_HALF, 1.15);
            double d2 = horizontalSq(marks.getFirst(), pos);
            yield hit(Battle.petalHit(d2, age != 0) && height < 4.5);
        }
        case DASH -> hit(rush.length > 0 && along >= 0 && along <= rush.length
                && (inWake(across, height) || Math.abs(across) <= rush.width
                    && Math.abs(pos.y - head.y) < 3.6 && nearHead(pos, rush.width + .2)));
        case RING -> hit(Battle.ring(radius) && height < 3.4);
        case FROST -> hit(radius >= Battle.FROST_INNER && radius <= Battle.FROST_REACH && height < 4.0
                && axis.dot(new Vec3(dx, 0, dz).normalize()) >= FROST_COS);
        case HAIL -> hit(hail(pos));
        };
    }

    public boolean dashWake(Vec3 point) {
        if (move != Move.DASH || rush.length <= 0)
            return false;
        double dx = point.x - origin.x, dz = point.z - origin.z;
        double along = dx * axis.x + dz * axis.z;
        return along >= 0 && along <= rush.length && inWake(dx * axis.z - dz * axis.x,
                Math.min(Math.abs(point.y - origin.y), Math.abs(point.y - head.y)));
    }

    private boolean inWake(double across, double height) {
        return age == Battle.DASH_WAKE && height < 3.5 && Math.abs(across) <= 2.2;
    }

    // The same live muzzle or lane must threaten the locked position, but miss the new one.
    boolean slippedPastOnMiss(Vec3 locked, Vec3 now) {
        if (rush == null || Math.abs(now.y - origin.y) > 3.5)
            return false;
        if (move == Move.DASH ? contact(locked) != Contact.HIT
                : move != Move.LANCE || age < Battle.RETURN_BITE || !rush.inReturnLane(locked)
                        || !nearHead(locked, rush.width) || Math.abs(locked.y - head.y) >= 3.4)
            return false;
        Vec3 dir = move == Move.DASH ? axis : rush.returnEnd.subtract(rush.returnStart).horizontal().normalize();
        double lateral = Math.abs((now.x - locked.x) * dir.z - (now.z - locked.z) * dir.x);
        return lateral >= .65 && nearHead(now, rush.width + 2.5);
    }

    public boolean wakeHits(Vec3 pos) {
        if (move == Move.DASH)
            return dashWake(pos);
        if (move != Move.LANCE)
            return false;
        for (int i = 0; i < marks.size(); i++)
            if (Battle.lanceWakeTick(i) == age
                    && Battle.lanceWakeHits(i, age, Math.sqrt(horizontalSq(marks.get(i), pos)), pos.y - origin.y))
                return true;
        return false;
    }

    private Contact lance(Vec3 pos) {
        if (Battle.biting(age) && Math.abs(pos.y - head.y) < 3.4 && nearHead(pos, rush.width)) {
            if (age < Battle.FIRST_PASS)
                return Contact.FIRST_BITE;
            if (rush.inReturnLane(pos))
                return Contact.HIT;
        }
        return hit(wakeHits(pos));
    }

    private boolean nearHead(Vec3 pos, double width) {
        double distance = Math.min(horizontalSq(head, pos),
                Math.min(horizontalSq(rush.snout, pos), horizontalSq(rush.skull, pos)));
        return Math.sqrt(distance) <= width;
    }

    private boolean hail(Vec3 pos) {
        for (Vec3 mark : marks)
            if (Math.min(Math.abs(pos.y - mark.y), Math.abs(pos.y - head.y)) < 4.5
                      && horizontalSq(mark, pos) <= Battle.HAIL_RADIUS * Battle.HAIL_RADIUS)
                return true;
        return false;
    }

    private static Contact shockwave(double radius, double step, double dy, double width, double jumpWidth) {
        double distance = Math.abs(radius - Battle.wave(step));
        return ground(distance < width && Math.abs(dy) < .65, distance < jumpWidth);
    }

    private static Contact ground(boolean hit, boolean horizontalThreat) {
        return hit ? Contact.HIT : horizontalThreat ? Contact.JUMP_WINDOW : Contact.MISS;
    }

    private static Contact hit(boolean hit) {
        return hit ? Contact.HIT : Contact.MISS;
    }

    public static double horizontalSq(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }
}
