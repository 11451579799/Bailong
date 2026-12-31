package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.jixue.entity.FrostSentinel;
import dev.jixue.combat.CombatMechanics;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static dev.jixue.client.SentinelModel.*;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class SentinelTest {
    private final PoseStack pose = new PoseStack();
    private final Vector3f point = new Vector3f(), rot = new Vector3f(), offset = new Vector3f();
    private final JixueRenderers.SentinelState state = new JixueRenderers.SentinelState();
    private float low, high;
    private int bones, cubes, lights;

    @Test
    void modelAndGlowTimeline() {
        assertTrue(SentinelModel.class.getResource("/assets/jixue/textures/entity/frost_sentinel.png") != null);
        assertTrue(LENGTH[SWEEP] > FrostSentinel.SWEEP && LENGTH[SLAM] > FrostSentinel.SLAM
                && LENGTH[STUN] == FrostSentinel.STUN);
        inspect(ROOT);
        assertTrue(bones == 14 && cubes == 50 && lights == 4);
        assertTrue(glowColor(SWEEP, 15) == glowColor(SLAM, 0));
        assertTrue(glowColor(SLAM, 8) == 0xffff9a1f);
        assertTrue(glowColor(SLAM, 20) < glowColor(SLAM, 8) && glowColor(SLAM, 20) > glowColor(SLAM, 32));
        assertTrue(glowColor(SLAM, FrostSentinel.SLAM) == 0xffff3b08);
        assertTrue(glowColor(SLAM, LENGTH[SLAM]) == glowColor(IDLE, 0));
    }

    @Test
    void hurtFlashLeavesTheChargeSignalVisible() {
        int normal = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        assertTrue(hurtOverlay(false, false) == normal);
        assertTrue(hurtOverlay(true, false) != normal);
        assertTrue(hurtOverlay(true, true) == normal);
    }

    @Test
    void warningBrightensAtLockAndStopsOnImpactOrParry() {
        for (int sign : new int[]{-1, 1}) {
            int lock = CombatMechanics.sentinelAimLock(sign < 0);
            assertTrue(warningAlpha(sign * lock) > warningAlpha(sign * (lock + 1)));
            assertTrue(warningAlpha(sign) > 0);
        }
        assertTrue(warningAlpha(0) == 0 && warningAlpha(FrostSentinel.STUN) == 0);
    }

    @Test
    void attackWindowsLeaveTimeToDodgeAndFinishTheClip() {
        for (boolean slam : new boolean[]{false, true}) {
            int lock = CombatMechanics.sentinelAimLock(slam);
            int windup = slam ? FrostSentinel.SLAM : FrostSentinel.SWEEP;
            assertTrue(lock >= 9 && lock < windup);
            assertTrue(windup + CombatMechanics.sentinelRecovery(slam) >= LENGTH[slam ? SLAM : SWEEP]);
        }
    }

    @Test
    void labPbrCompanions() throws Exception {
        String base = "/assets/jixue/textures/entity/frost_sentinel";
        var normal = javax.imageio.ImageIO.read(SentinelModel.class.getResource(base + "_n.png"));
        var spec = javax.imageio.ImageIO.read(SentinelModel.class.getResource(base + "_s.png"));
        assertTrue(normal.getWidth() == 128 && normal.getHeight() == 128);
        assertTrue(spec.getWidth() == 128 && spec.getHeight() == 128);
        int copper = 0, iron = 0, relief = 0, glow = 0;
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            int s = spec.getRGB(x, y), n = normal.getRGB(x, y);
            if ((s >> 8 & 255) == 234) copper++;
            if ((s >> 8 & 255) == 230) iron++;
            if ((n >> 8 & 65535) != 0x8080) relief++;
            if ((s >>> 24) != 255) glow++;
        }
        assertTrue(copper > 200 && iron > 300 && relief > 2000 && glow == 74);
        assertTrue((spec.getRGB(72, 0) >>> 24) < 255 && (spec.getRGB(8, 0) >>> 24) == 255);
    }

    private void inspect(Bone bone) {
        bones++;
        cubes += bone.cubes().length;
        int count = 0;
        for (Cube cube : bone.cubes()) if (cube.glow()) count++;
        lights += count;
        assertTrue(count == switch (bone.name()) {
            case "head" -> 2;
            case "core", "weapon" -> 1;
            default -> 0;
        });
        for (Bone child : bone.children()) inspect(child);
    }

    @Test
    void clearance() {
        // Sample between keys too. The tail and blade must both clear the floor and the gate.
        for (int clip = IDLE; clip <= STUN; clip++) {
            for (float t = 0; t <= LENGTH[clip]; t += .25F) {
                state.clip = clip == WALK ? IDLE : clip;
                state.stride = clip == WALK ? 1 : 0;
                state.time = state.frame = state.step = t;
                low = Float.POSITIVE_INFINITY;
                high = Float.NEGATIVE_INFINITY;
                sample(ROOT);
                if (!(low >= 0 && low < high && high < 80))
                    fail("Halberd " + clip + " at " + t + " bounds " + low + ".." + high);
                if (clip == SLAM && t == 24) assertTrue(low > 26 && high > 70);
                if (clip == SLAM && t == FrostSentinel.SLAM) assertTrue(low < .6F);
            }
        }
    }

    private void sample(Bone bone) {
        pose.pushPose();
        bone.transform(pose, state, rot, offset);
        if (bone.name().equals("weapon")) {
            for (Cube cube : bone.cubes()) {
                float[] faces = cube.faces();
                for (int i = 0; i < faces.length; i += 19) {
                    for (int j = i + 7; j < i + 19; j += 3) {
                        pose.last().pose().transformPosition(faces[j], faces[j+1], faces[j+2], point);
                        low = Math.min(low, point.y);
                        high = Math.max(high, point.y);
                    }
                }
            }
        }
        for (Bone child : bone.children()) sample(child);
        pose.popPose();
    }
}
