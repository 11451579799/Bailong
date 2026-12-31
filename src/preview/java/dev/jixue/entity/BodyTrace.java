package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.content.ModEntities;
import dev.jixue.flight.Flight;
import dev.jixue.flight.RenderPose;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

/** Preview only. Sample the same mesh pivots used by the renderer, even when outside the camera. */
public final class BodyTrace {
    private record Sample(int tick, int half, Battle.Move move, int clock, float scale,
                          float x, float y, float z, RenderPose pose, net.minecraft.world.phys.Vec3 raw, float heading, int arrival) {}
    private final ArrayList<Sample> samples = new ArrayList<>();
    private float maxSpacing;
    private int last = -1;

    // Server thread only. Inspect just the face in contact, after movement.
    public void contacts(net.minecraft.server.level.ServerLevel level, net.minecraft.server.level.ServerPlayer player) {
        for (var d : level.getEntities(ModEntities.DRAGON, player.getBoundingBox().inflate(100), WhiteDragon::isAlive)) {
            if (!d.horizontalCollision)
                continue;
            var box = d.getBoundingBox().inflate(.001);
            var types = new java.util.LinkedHashSet<String>();
            for (var p : net.minecraft.core.BlockPos.betweenClosed(box)) {
                var state = level.getBlockState(p);
                if (state.isAir()) continue;
                var shape = state.getCollisionShape(level, p);
                if (!shape.isEmpty() && shape.bounds().move(p).intersects(box))
                    types.add(state.getBlock().toString());
            }
            System.out.println("HEAD_CONTACT tick=" + d.tickCount + " pos=" + d.position() + " blocks=" + types);
        }
    }

    public void sample(WhiteDragon d) {
        var flight = d.flight;
        if (flight == null || !flight.hasPose() || d.tickCount == last)
            return;
        last = d.tickCount;
        var previous = flight.vertebra(0);
        for (int i = 1; i < Flight.LINKS; i++) {
            var point = flight.vertebra(i);
            maxSpacing = Math.max(maxSpacing, Math.abs(previous.distance(point) - Flight.length[i]));
            previous = point;
        }
        for (int half = 1; half <= 2; half++) {
            float t = half * .5f;
            var raw = d.getPosition(t);
            var f = flight.interpolateClient(raw, t);
            samples.add(new Sample(last, half, Battle.Move.fromCast(d.casting()), d.clock(), d.bodyScale(),
                    (float)raw.x + f.ox(), (float)raw.y + f.oy() + Flight.RENDER_Y_OFFSET * d.bodyScale(),
                    (float)raw.z + f.oz(), f.pose(), raw, d.heading(), d.arrivalAge()));
        }
    }

    // After capture, exercise the real damage + entity-data path without
    // introducing a synthetic hit into the movie or its frame timings.
    public static void checkImpact(net.minecraft.client.Minecraft mc) throws Exception {
        var server = mc.getSingleplayerServer();
        int ring = 45;
        int id = server.submit(() -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            var world = player.level();
            var part = world.getEntities(ModEntities.PART, player.getBoundingBox().inflate(112),
                    p -> p.spec().link() == ring).getFirst();
            if (!part.hurtServer(world, world.damageSources().playerAttack(player), 18))
                throw new IllegalStateException("Waist hit rejected");
            return world.getEntities(ModEntities.DRAGON, player.getBoundingBox().inflate(112),
                    d -> part.isPartOf(d)).getFirst().getId();
        }).get();
        float peak = 0, last = 0;
        long deadline = System.nanoTime() + 1_100_000_000L;
        while (System.nanoTime() < deadline) {
            last = mc.submit(() -> {
                var dragon = (WhiteDragon)mc.level.getEntity(id);
                var rig = dragon.flight;
                var pose = rig.interpolateClient(dragon.position(), 1f).pose();
                int part = Flight.segment[ring];
                return Flight.joint(pose, part, part).distance(rig.vertebra(ring).mul(dragon.bodyScale()));
            }).get();
            peak = Math.max(peak, last);
            Thread.sleep(20);
        }
        if (!(peak > .04f && peak < .32f && last < .01f))
            throw new IllegalStateException("Waist feedback peak=" + peak + " last=" + last);
        System.out.println("IMPACT_PASS ring=" + ring + " peak=" + peak + " last=" + last);
    }

    public void write(String name) throws IOException {
        if (samples.isEmpty() || !Float.isFinite(maxSpacing))
            throw new IllegalStateException("Missing or invalid body motion");
        try (var out = Files.newBufferedWriter(Path.of(name + "-body.csv"))) {
            out.write("tick,half,move,clock,link,rest,x,y,z,qx,qy,qz,qw\n");
            for (var s : samples) {
                for (int i = 0; i < Flight.LINKS; i++) {
                    int part = Flight.segment[i];
                    var p = Flight.joint(s.pose, part, part).add(s.x, s.y, s.z);
                    var q = s.pose.rotation(part);
                    if (!p.isFinite() || !q.isFinite())
                        throw new IllegalStateException("Invalid pose tick=" + s.tick + " link=" + i);
                    out.write(s.tick + "," + s.half + "," + s.move + "," + s.clock + "," + i + ","
                            + Flight.length[i] * s.scale + "," + p.x + "," + p.y + "," + p.z + ","
                            + q.x + "," + q.y + "," + q.z + "," + q.w + "\n");
                }
            }
        }
        try (var out = Files.newBufferedWriter(Path.of(name + "-head.csv"))) {
            out.write("tick,arrival,move,clock,heading,rawX,rawY,rawZ,neckX,neckY,neckZ,skullX,skullY,skullZ,mouthX,mouthY,mouthZ,yaw,pitch\n");
            for (var s : samples) {
                var f = Flight.skullForward(s.pose);
                var u = Flight.skullUp(s.pose);
                float size = Flight.HEAD_SIZE * s.pose.meshScale(Flight.HEAD);
                var neck = Flight.joint(s.pose, Flight.HEAD, Flight.HEAD).add(s.x, s.y, s.z);
                var skull = new org.joml.Vector3f(neck).fma(.84f * size, f).fma(.16f * size, u);
                var mouth = Flight.breathOrigin(s.pose).add(s.x, s.y, s.z);
                out.write((s.tick - 1 + .5 * s.half) + "," + s.arrival + "," + s.move + "," + s.clock
                        + "," + s.heading + "," + s.raw.x + "," + s.raw.y + "," + s.raw.z
                        + "," + neck.x + "," + neck.y + "," + neck.z
                        + "," + skull.x + "," + skull.y + "," + skull.z
                        + "," + mouth.x + "," + mouth.y + "," + mouth.z
                        + "," + Math.toDegrees(Math.atan2(-f.x, f.z)) + "," + Math.toDegrees(Math.asin(f.y)) + "\n");
            }
        }
        System.out.println("DUEL_PASS body samples=" + samples.size() + " links=" + Flight.LINKS
                + " maxSolverSpacingError=" + maxSpacing);
    }
}
