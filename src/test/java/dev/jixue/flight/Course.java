package dev.jixue.flight;

import java.io.*;
import java.nio.file.*;
import net.minecraft.world.phys.Vec3;

/** Standalone preview of the mod's client solver. Uses no live player data. */
public final class Course {
    public static void main(String[] args) throws Exception {
        bake(false);
        bake(true);
    }

    private static void bake(boolean pursuit) throws Exception {
        Flight rig = new Flight();
        int period = pursuit ? 160 : 200;
        try (var f = new DataOutputStream(new BufferedOutputStream(
                Files.newOutputStream(Path.of("art/work", pursuit ? "pursuit.bin" : "course.bin"))))) {
            f.writeInt(Flight.PARTS);
            f.writeInt(period);
            f.writeFloat(Flight.SIZE);
            for (int i = -period * 2; i <= period + 24; i++) {
                double a = i * 2 * Math.PI / period;
                // Split the two crossing passes vertically. The previous
                // second harmonic put the chest and returning tail level.
                double dx = Math.cos(a) * 12, dz = Math.cos(2 * a) * 11;
                Vec3 head = new Vec3(12 * Math.sin(a), 1.65 * Math.sin(2 * a + .5) + 7.1 * Math.cos(a),
                        5.5 * Math.sin(2 * a));
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                Vec3 eye = null;
                if (pursuit) {
                    // A full uninterrupted circling pass for inspection, without casts.
                    double radius = 11.4 + 1.3 * Math.sin(2 * a + .4);
                    head = new Vec3(radius * Math.cos(a), 16.5 + 1.5 * Math.sin(2 * a), radius * Math.sin(a));
                    int tick = Math.floorMod(i, period);
                    double turnIn = Math.clamp(Math.min((tick - 30) / 15.0, (136 - tick) / 16.0), 0, 1);
                    yaw = (float) (Math.toDegrees(a) + 35 * turnIn * turnIn * (3 - 2 * turnIn));
                    if (tick >= 30 && tick < 120)
                        eye = new Vec3(1.6 * Math.cos((tick - 30) * Math.PI / 88), 1.62, 0);
                }
                rig.advanceClient(head, yaw, i + 500, 0, -500, null, 0, yaw, eye);
                if (i < 0)
                    continue;
                var render = rig.interpolateClient(head, 1);
                var pose = render.pose();
                head = head.add(render.ox(), render.oy(), render.oz());
                for (int k = 0; k < Flight.PARTS; k++) {
                    var o = pose.position(k);
                    var q = pose.rotation(k);
                    f.writeFloat((float) head.x + o.x);
                    f.writeFloat((float) head.y + o.y);
                    f.writeFloat((float) head.z + o.z);
                    f.writeFloat(q.w);
                    f.writeFloat(q.x);
                    f.writeFloat(q.y);
                    f.writeFloat(q.z);
                }
                if (pursuit) {
                    f.writeFloat(eye == null ? 0 : 1);
                    if (eye == null)
                        eye = Vec3.ZERO;
                    f.writeFloat((float) eye.x);
                    f.writeFloat((float) eye.y - Flight.RENDER_Y_OFFSET);
                    f.writeFloat((float) eye.z);
                }
            }
        }
    }
}
