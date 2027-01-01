package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.jixue.Jixue;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StormBanks;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import static java.lang.Math.*;

/** Wind-sheared cloud banks and airborne rubble, emitted once for the tracked fight. */
final class StormClouds {
    static final Identifier SNOW = Identifier.withDefaultNamespace("textures/block/snow.png");
    private static final Identifier BANK = Jixue.id("textures/entity/storm_bank.png");

    // Each arm has the same opacity profile along its spiral.
    private static final double[] OPACITY = new double[StormBanks.STEPS];
    static {
        for (int j = 0; j < OPACITY.length; j++)
            OPACITY[j] = .64 + .31 * sin(PI * ((j + .5) / StormBanks.STEPS));
    }

    private StormClouds() {}

    static void submit(FrostArt.Cue cue, PoseStack poses, SubmitNodeCollector collector, double cover, StormBanks.Sky sky) {
        if (cover < .16 || cue.combat().tier() < 2 || cue.combat().duel())
            return;
        double power = Easing.smooth((cover - .16) / .73);
        collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(BANK),
                (matrix, out) -> draw(cue, matrix, out, power, sky));
        if (sky.storm() > .01 && cue.cast().time() < Battle.SLAM + 15)
            collector.submitCustomGeometry(poses, RenderTypes.entityTranslucent(SNOW),
                    (matrix, out) -> debris(cue, matrix, out, sky));
        if (power > .04 && sky.release() < 1)
            collector.submitCustomGeometry(poses, RenderTypes.entityTranslucentEmissive(SNOW),
                    (matrix, out) -> currents(cue, matrix, out, power * (1 - sky.release()), sky));
    }

    // A tapered fracture follows each spiral to its innermost slab. Keep the
    // pulse running inwards in the rotating frame, including while the eye locks.
    private static void currents(FrostArt.Cue q, PoseStack.Pose pose, VertexConsumer out,
            double power, StormBanks.Sky sky) {
        boolean thunder = q.cast().move() == Battle.Move.THUNDER && !q.cast().marks().isEmpty()
                && q.cast().time() >= -Battle.Move.THUNDER.lead && q.cast().time() <= 30;
        int color = thunder ? 0xffcd68 : q.combat().tier() == 3 ? 0xc6b0ff : 0x65e3fa;
        double phase = q.storm().worldTime() * .16;
        for (int arm = 0; arm < StormBanks.ARMS; arm++) {
            int spoke = sky.spoke(arm);
            if (StormBanks.missing(q.storm().clouds(), arm) || sky.storm() > 0 && Battle.cutRay(q.storm().cut(), spoke))
                continue;
            double leader = sky.storm() > 0 ? Presentation.leader(q.cast().time(), spoke) : 0;
            float x = 0, y = 0, z = 0;
            int last = 0;
            for (int j = 0; j < StormBanks.STEPS; j++) {
                var b = sky.block(arm, j);
                float nx = (float) (b.dx() * b.r()), ny = (float) b.y() - .32f, nz = (float) (b.dz() * b.r());
                double wave = .5 + .5 * cos(phase + j * .83 + arm * 2.1);
                double crest = max(leader, wave * wave * wave);
                double alpha = power * (.22 + .61 * crest + (thunder ? .16 : 0));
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
        int shade = q.combat().tier() == 3 ? 0x465080 : 0x50699a;
        int edge = q.combat().tier() == 3 ? 0xaaa1ee : 0x90d0ff;
        double storm = sky.storm();
        double fade = 1 - sky.release() * .72;
        int tile = StormBanks.tile(q.storm().clouds());
        double age = StormBanks.burstAge(q.storm().clouds(), q.storm().worldTime());
        for (int arm = 0; arm < StormBanks.ARMS; arm++) {
            boolean tearing = age < 13 && tile / StormBanks.STEPS == arm;
            if (!tearing && StormBanks.missing(q.storm().clouds(), arm))
                continue;
            int spoke = sky.spoke(arm);
            boolean broken = storm > 0 && Battle.cutRay(q.storm().cut(), spoke);
            double pulse = !broken && storm > 0 ? Presentation.leader(q.cast().time(), spoke) : 0;
            for (int j = 0; j < StormBanks.STEPS; j++) {
                double split = tearing ? Easing.smooth((age - abs(j - tile % StormBanks.STEPS) * .9) / 5.) : 0;
                if (split >= 1)
                    continue;
                var block = sky.block(arm, j);
                double alpha = power * OPACITY[j] * fade * (1 - split);
                if (broken && !tearing)
                    alpha *= 1 - .87 * storm;
                int base = VoxelDraw.packArgb(VoxelDraw.shadeRgb(shade,
                        (float) (.86 + .21 * block.wave() + pulse * .72 - .16 * storm + 2.5 * split)), alpha);
                int cap = VoxelDraw.packArgb(edge, alpha * .64);
                float dx = (float) block.dx(), dz = (float) block.dz();
                float x = (float) (block.r() * dx), z = (float) (block.r() * dz);
                float y = (float) (block.y() + 4 * split), width = (float) (block.width() * (1 - split));
                VoxelDraw.texturedBox(pose, out, q.frame().lightCoords(), x, y, z, dz, -dx,
                        width, (float) block.height(), 0, base, cap, true);
            }
        }
    }

    // Three staggered helices. Freeze the orbital phase on impact and throw each
    // fragment out along its own tangent before gravity takes over.
    private static void debris(FrostArt.Cue q, PoseStack.Pose pose, VertexConsumer out, StormBanks.Sky sky) {
        // Thin only loose debris. All shootable cloud slabs and telegraphs retain full geometry.
        int count = q.frame().shaderMode() ? 42 : 76;
        double density = 1 - .55 * Easing.smooth((sqrt(q.frame().camDistSq()) - 36) / 40);
        double t = q.cast().time(), lift = min(t, Battle.SLAM);
        double burst = clamp((t - Battle.SLAM) / 15, 0., 1.);
        if (burst >= 1)
            return;
        double visible = count * density;
        for (int i = 0; i < visible; i++) {
            double seed = (i * .61803398875) % 1;
            double u = (seed + (lift + 80) * (.006 + .0008 * (i % 4))) % 1;
            double opacity = sky.storm() * Easing.smooth(min(u, 1 - u) * 9) * (1 - burst * burst);
            opacity *= clamp(visible - i, 0., 1.);
            if (opacity < .05)
                continue;
            double a = i * 2.39996 + lift * .042 + 1.8 * u + burst * .8;
            double r = 26 - 18 * u + 4 * sin(i * 4.2) + (15 + 22 * seed) * burst;
            double y = 4 + 34 * u + (14 * seed - 4) * burst - 16 * burst * burst;
            float w = (float) (.34 + 1.16 * seed * seed);
            int side = switch (i % 4) {
                case 0 -> 0xb8dafa;
                case 1 -> 0x448edf;
                case 2 -> 0x99582b;
                default -> 0x465170;
            };
            int cap = i % 4 == 2 ? 0xffb54b : 0xe2fcff;
            double spin = a + t * (.06 + .04 * seed) + 3 * burst;
            VoxelDraw.texturedBox(pose, out, LightCoordsUtil.FULL_BRIGHT, (float) (r * sin(a)), (float) y,
                    (float) (r * cos(a)), (float) sin(spin), (float) cos(spin), w, w * 1.13f, w * .32f,
                    VoxelDraw.packArgb(side, opacity), VoxelDraw.packArgb(cap, opacity), true);
        }
    }
}
