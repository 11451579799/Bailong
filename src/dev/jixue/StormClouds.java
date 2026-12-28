package dev.jixue;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import static java.lang.Math.*;

/** Wind-sheared cloud banks and airborne rubble, emitted once for the tracked fight. */
final class StormClouds {
    static final Identifier SNOW = Identifier.withDefaultNamespace("textures/block/snow.png");
    private static final Identifier BANK = Jixue.id("textures/entity/storm_bank.png");

    private StormClouds() {}

    static void submit(FrostArt.Cue cue, PoseStack poses, SubmitNodeCollector collector, double cover, StormBanks.Sky sky) {
        if (cover < .16 || cue.tier() < 2 || cue.duel())
            return;
        double power = Presentation.smooth((cover - .16) / .73);
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(BANK),
                (matrix, out) -> draw(cue, matrix, out, power, sky));
        if (power > .04 && sky.release() < 1)
            collector.submitCustomGeometry(poses, RenderTypes.entityTranslucentEmissive(SNOW),
                    (matrix, out) -> currents(cue, matrix, out, power * (1 - sky.release()), sky));
    }

    // A tapered fracture follows each spiral to its innermost slab. Keep the
    // pulse running inwards in the rotating frame, including while the eye locks.
    private static void currents(FrostArt.Cue q, PoseStack.Pose pose, VertexConsumer out,
            double power, StormBanks.Sky sky) {
        boolean thunder = q.move() == Battle.Move.THUNDER && !q.marks().isEmpty()
                && q.time() >= -Presentation.warningLead(Battle.Move.THUNDER) && q.time() <= 30;
        for (int arm = 0; arm < StormBanks.ARMS; arm++) {
            int spoke = sky.spoke(arm);
            if (StormBanks.missing(q.clouds(), arm) || sky.storm() > 0 && Battle.cutRay(q.cut(), spoke))
                continue;
            double leader = sky.storm() > 0 ? Presentation.leader(q.time(), spoke) : 0;
            float x = 0, y = 0, z = 0;
            int last = 0;
            for (int j = 0; j < StormBanks.STEPS; j++) {
                var b = sky.block(arm, j);
                float nx = (float) (b.dx() * b.r()), ny = (float) b.y() - .32f, nz = (float) (b.dz() * b.r());
                double wave = .5 + .5 * cos(q.worldTime() * .16 + j * .83 + arm * 2.1);
                double crest = max(leader, wave * wave * wave);
                double alpha = power * (.22 + .61 * crest + (thunder ? .16 : 0));
                int color = thunder ? 0xffcd68 : q.tier() == 3 ? 0xc6b0ff : 0x65e3fa;
                int next = VoxelDraw.packArgb(color, alpha);
                if (j > 0) {
                    float dx = (float) b.dx(), dz = (float) b.dz();
                    float bend = (float) (b.width() * (.11 + .09 * b.wave()) * ((j + arm) % 2 == 0 ? 1 : -1));
                    float mx = (x + nx) * .5f + bend * dx, mz = (z + nz) * .5f + bend * dz;
                    float my = min(y, ny) - .12f;
                    float w = (float) (.075 + .104 * crest + (thunder ? .045 : 0));
                    float wx = dx * w, wz = dz * w;
                    int joint = VoxelDraw.packArgb(crest > .68 ? 0xdfffff : color, alpha * 1.17);
                    VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT, x+wx, y, z+wz, x-wx, y, z-wz,
                            mx-wx, my, mz-wz, mx+wx, my, mz+wz, last, joint, 0, -1, 0);
                    VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT, mx+wx, my, mz+wz, mx-wx, my, mz-wz,
                            nx-wx, ny, nz-wz, nx+wx, ny, nz+wz, joint, next, 0, -1, 0);
                    if (crest > .32) {
                        float tx = nx + dx*bend*1.85f, tz = nz + dz*bend*1.85f;
                        VoxelDraw.texFace(pose, out, LightCoordsUtil.FULL_BRIGHT, mx+wx, my, mz+wz, mx-wx, my, mz-wz,
                                tx-wx*.15f, ny, tz-wz*.15f, tx+wx*.15f, ny, tz+wz*.15f, joint, color, 0, -1, 0);
                    }
                }
                x = nx;
                y = ny;
                z = nz;
                last = next;
            }
        }
    }

    private static void draw(FrostArt.Cue q, PoseStack.Pose pose, VertexConsumer out, double power, StormBanks.Sky sky) {
        boolean lean = q.shaderMode() || q.camDistSq() > 42 * 42;
        int shade = q.tier() == 3 ? 0x726598 : 0x6789ad;
        int edge = q.tier() == 3 ? 0xd4bde8 : 0xb6e1f0;
        double storm = sky.storm();
        double release = sky.release();
        int tile = StormBanks.tile(q.clouds());
        double age = StormBanks.burstAge(q.clouds(), q.worldTime());
        for (int arm = 0; arm < StormBanks.ARMS; arm++) {
            boolean tearing = tile >= 0 && tile / StormBanks.STEPS == arm && age < 13;
            if (!tearing && StormBanks.missing(q.clouds(), arm))
                continue;
            int spoke = sky.spoke(arm);
            boolean broken = storm > 0 && Battle.cutRay(q.cut(), spoke);
            double pulse = !broken && storm > 0 ? Presentation.leader(q.time(), spoke) : 0;
            for (int j = 0; j < StormBanks.STEPS; j++) {
                var block = sky.block(arm, j);
                double u = (j + .5) / StormBanks.STEPS;
                double alpha = power * (.56 + .28 * sin(PI * u)) * (1 - release * .72);
                double split = tearing ? Presentation.smooth((age - abs(j - tile % StormBanks.STEPS) * .9) / 5.) : 0;
                if (split >= 1)
                    continue;
                alpha *= 1 - split;
                if (broken && !tearing)
                    alpha *= 1 - .87 * storm;
                int base = VoxelDraw.packArgb(VoxelDraw.shadeRgb(shade,
                        (float) (.86 + .21 * block.wave() + pulse * .72 - .16 * storm + 2.5 * split)), alpha);
                int cap = VoxelDraw.packArgb(edge, alpha * .64);
                float dx = (float) block.dx(), dz = (float) block.dz();
                float x = (float) (block.r() * dx), z = (float) (block.r() * dz);
                float y = (float) (block.y() + 4 * split), width = (float) (block.width() * (1 - split));
                VoxelDraw.texturedBox(pose, out, q.lightCoords(), x, y, z, dz, -dx,
                        width, (float) block.height(), 0, base, cap, true);
            }
        }
        if (storm <= .01)
            return;
        // Small, heavy bronze and stone fragments leave the outer ruins, then lose lift
        // on the slam. They never cross the marked dodging lanes or become falling entities.
        int count = lean ? 13 : 28;
        for (int i = 0; i < count; i++) {
            double seed = (i * .61803398875) % 1;
            double u = Presentation.smooth((q.time() + 44 - 17 * seed) / (58 + 12 * seed));
            double a = i * 2.39996 + u * 2.8 + q.time() * .017;
            double r = 39 - 21 * u + 7 * seed + 15 * release;
            double y = 4 + seed * 8 + (22 - 6 * seed) * u - 24 * release * release;
            double opacity = storm * Presentation.smooth(u * 5) * (1 - release);
            if (opacity < .05)
                continue;
            float w = (float) (.32 + .95 * seed * seed);
            int side = VoxelDraw.packArgb(i % 5 == 0 ? 0x9d643f : 0x425064, opacity);
            int cap = VoxelDraw.packArgb(i % 5 == 0 ? 0xffce77 : 0xbdd2df, opacity);
            double spin = a + q.age() * (.06 + .04 * seed);
            VoxelDraw.texturedBox(pose, out, q.lightCoords(), (float) (r * sin(a)), (float) y, (float) (r * cos(a)),
                    (float) sin(spin), (float) cos(spin), w, w * 1.35f, w * .35f, side, cap, true);
        }
    }
}
