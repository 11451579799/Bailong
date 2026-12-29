package dev.jixue.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.jixue.combat.Presentation;
import dev.jixue.flight.Descent;
import dev.jixue.flight.Flight;
import dev.jixue.flight.RenderPose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.*;
import net.minecraft.util.LightCoordsUtil;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

final class DragonFrame extends EntityRenderState {
    RenderPose spine;
    float[] partReach;
    ItemStackRenderState[] parts;
    ItemStackRenderState lids;
    final Matrix4f lidTransform = new Matrix4f();
    ItemStackRenderState[] horns;
    int severed;
    DragonRig.BakedLayer[] batch;
    float lid, death, ox, oy, oz, pearlScale, whiskerFlex, arrival;
    int bodyLight, faceLight;

    int lightFor(int part) {
        if (part == Flight.PEARL)
            return LightCoordsUtil.FULL_BRIGHT;
        return part == Flight.HEAD || part <= 6 ? faceLight : bodyLight;
    }

    private float[] clearance;
    private boolean closeView;

    void reset() {
        whiskerFlex = 0;
        arrival = -1;
        closeView = false;
        fx = null;
    }

    void clearView(boolean riding) {
        if (clearance == null)
            clearance = new float[Flight.LINKS];
        var camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        spine.clearView(clearance, camera.x - x - ox,
                camera.y - y - oy - Flight.RENDER_Y_OFFSET * spine.scale(), camera.z - z - oz, riding);
        closeView = true;
    }

    float remaining(int part, boolean shadow) {
        if (part == Flight.PEARL && arrival >= 0)
            return (float)Descent.ramp(arrival, Descent.ROAR + 10, Descent.END);
        if (death <= .24f && (!closeView || shadow))
            return 1;
        int link = part == Flight.HEAD || part == Flight.PEARL ? 0 : Flight.attach[part];
        float remnant = Presentation.remnant(link, Flight.LINKS, death);
        return closeView && !shadow && link >= 0 && link < Flight.LINKS
                ? Math.min(remnant, clearance[link]) : remnant;
    }

    void flexWhisker(PoseStack.Pose pose, int part, Quaternionf rotation) {
        var root = Flight.pivotRef(part);
        pose.translate(root.x(), root.y(), root.z());
        pose.rotate(rotation.rotationXYZ(whiskerFlex, (part == 5 ? 1 : -1) * whiskerFlex * .55f, 0));
        pose.translate(-root.x(), -root.y(), -root.z());
    }

    int overlay;
    FrostArt.Cue fx;
}
