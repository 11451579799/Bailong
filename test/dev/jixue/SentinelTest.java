package dev.jixue;

import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;
import static dev.jixue.SelfTest.check;
import static dev.jixue.SentinelModel.*;

final class SentinelTest {
    private final PoseStack pose = new PoseStack();
    private final Vector3f point = new Vector3f(), rot = new Vector3f(), offset = new Vector3f();
    private final JixueRenderers.SentinelState state = new JixueRenderers.SentinelState();
    private float low, high;
    private int bones, cubes, lights;

    static void run() {
        check(SentinelModel.class.getResource("/assets/jixue/textures/entity/frost_sentinel.png") != null);
        check(LENGTH[SWEEP] > FrostSentinel.SWEEP && LENGTH[SLAM] > FrostSentinel.SLAM
                && LENGTH[STUN] == FrostSentinel.STUN);
        var test = new SentinelTest();
        test.inspect(ROOT);
        check(test.bones == 14 && test.cubes == 50 && test.lights == 4);
        check(glowColor(SWEEP, 15) == glowColor(SLAM, 0));
        check(glowColor(SLAM, 8) == 0xffff9a1f);
        check(glowColor(SLAM, 20) < glowColor(SLAM, 8) && glowColor(SLAM, 20) > glowColor(SLAM, 32));
        check(glowColor(SLAM, FrostSentinel.SLAM) == 0xffff3b08);
        check(glowColor(SLAM, LENGTH[SLAM]) == glowColor(IDLE, 0));
        test.clearance();
    }

    private void inspect(Bone bone) {
        bones++;
        cubes += bone.cubes().length;
        int count = 0;
        for (Cube cube : bone.cubes()) if (cube.glow()) count++;
        lights += count;
        check(count == switch (bone.name()) {
            case "head" -> 2;
            case "core", "weapon" -> 1;
            default -> 0;
        });
        for (Bone child : bone.children()) inspect(child);
    }

    private void clearance() {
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
                    throw new AssertionError("Halberd " + clip + " at " + t + " bounds " + low + ".." + high);
                if (clip == SLAM && t == 24) check(low > 26 && high > 70);
                if (clip == SLAM && t == FrostSentinel.SLAM) check(low < .6F);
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
