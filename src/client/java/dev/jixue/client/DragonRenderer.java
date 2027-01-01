package dev.jixue.client;

import dev.jixue.math.Easing;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import dev.jixue.combat.Presentation;
import dev.jixue.entity.DragonRemains;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.flight.Descent;
import dev.jixue.flight.Flight;
import dev.jixue.network.CombatFrame;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.item.*;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

final class DragonRenderer<T extends Entity> extends EntityRenderer<T, DragonFrame> {
    private record Reaction(int tick, boolean buck, float force) {}
    private static final java.util.Map<WhiteDragon, Reaction> reactions = new java.util.WeakHashMap<>();

    static void receive(WhiteDragon dragon, CombatFrame frame) {
        int prior = dragon.cuePacked(), horns = dragon.severedHorns();
        if (!dragon.sync.accept(frame) || dragon.tickCount < 2)
            return;
        boolean sever = (dragon.severedHorns() & ~horns) != 0;
        int kind = prior == dragon.cuePacked() ? 0 : Presentation.cueKind(dragon.cuePacked());
        if (sever || kind == Presentation.CRIT_HEAD || kind == Presentation.ORB_BREAK
                || kind == Presentation.FIRST_EYE || kind == Presentation.BUCK)
            reactions.put(dragon, new Reaction(dragon.tickCount, kind == Presentation.BUCK,
                    sever ? 1.28f : kind == Presentation.CRIT_HEAD ? .72f : 1f));
    }

    private static int celestialLight(int packedLight, int minSky, int minBlock) {
        int block = Math.max(LightCoordsUtil.block(packedLight), minBlock);
        int sky = Math.max(LightCoordsUtil.sky(packedLight), minSky);
        return LightCoordsUtil.pack(block, sky);
    }

    // Coarse 16-region frustum culling along the 88-link spine (replaces 117 per-part AABB allocations/frame).
    private static final int CULL_BUCKETS = 16;

    private static int cullBucket(int partIdx) {
        int link = Flight.attach[partIdx];
        return Math.min(CULL_BUCKETS - 1, (link * CULL_BUCKETS) / Flight.LINKS);
    }

    private static boolean drawPart(int i, int visible, boolean shadow, boolean farOrnaments) {
        if (shadow)
            return IrisCompat.shouldDrawPartInShadow(i);
        if (i == Flight.HEAD || i == Flight.PEARL)
            return true;
        return !(farOrnaments && (i == 1 || i == 2)) && (visible & (1 << cullBucket(i))) != 0;
    }

    private static final Map<EntityRendererProvider.Context, DragonRig.DragonMeshes> CACHE = new java.util.WeakHashMap<>();
    private final DragonRig.DragonMeshes meshes;
    private final ItemModelResolver items;
    private final CourtSeals seals = new CourtSeals();
    private final float[] bMinX = new float[CULL_BUCKETS], bMinY = new float[CULL_BUCKETS], bMinZ = new float[CULL_BUCKETS];
    private final float[] bMaxX = new float[CULL_BUCKETS], bMaxY = new float[CULL_BUCKETS], bMaxZ = new float[CULL_BUCKETS];

    DragonRenderer(EntityRendererProvider.Context c) {
        super(c);
        items = c.getItemModelResolver();
        meshes = CACHE.computeIfAbsent(c, ignored -> new DragonRig.DragonMeshes());
        DragonRig.current = new java.lang.ref.WeakReference<>(this);
    }

    private int lastPreparation = -1;

    void resolveParts(Entity context, int budget) {
        // Multiple altars and high frame rates still share one per-tick bake budget.
        if (lastPreparation != context.tickCount) {
            lastPreparation = context.tickCount;
            meshes.resolveParts(items, context, budget);
        }
    }

    @Override
    public DragonFrame createRenderState() {
        return new DragonFrame();
    }

    @Override
    protected AABB getBoundingBoxForCulling(T entity, float tick) {
        if (entity instanceof DragonRemains body && body.markerOnly)
            return entity.getBoundingBox().inflate(2);
        float size = entity instanceof WhiteDragon d ? d.bodyScale() : Flight.ASCENDED;
        return entity.getBoundingBox().inflate(31 * Flight.SIZE * size);
    }

    @Override
    public void extractRenderState(T entity, DragonFrame f, float tick) {
        super.extractRenderState(entity, f, tick);
        f.reset();
        if (entity instanceof DragonRemains body && (body.waiting() || body.markerOnly)) {
            f.spine = null;
            f.fx = body.markerOnly && f.distanceToCameraSq < 24 * 24 ? FrostArt.marker(body, tick) : null;
            return;
        }
        f.parts = meshes.resolveParts(items, entity, Integer.MAX_VALUE);
        f.partReach = meshes.cachedReach;
        f.batch = meshes.cachedBatch;
        f.lids = meshes.cachedLids;
        f.horns = meshes.cachedHorns;
        if (entity instanceof DragonRemains body) {
            f.spine = body.pose();
            if (f.spine == null)
                return;
            f.ox = f.oy = f.oz = 0;
            f.severed = body.severed();
            f.lid = 1;
            Flight.lidTransform(f.lid, f.lidTransform);
            f.overlay = OverlayTexture.NO_OVERLAY;
            f.pearlScale = body.ascended() ? .94f : .90f;
            int sky = body.ascended() ? 12 : 10, block = body.ascended() ? 9 : 8;
            f.faceLight = celestialLight(f.lightCoords, sky, block + 2);
            f.bodyLight = celestialLight(f.lightCoords, sky, block);
            f.fx = FrostArt.remains(body, tick, f.spine, meshes.rendered == DragonPalette.JADE, f.bodyLight,
                    IrisCompat.isShaderPackInUse(), f.distanceToCameraSq);
            if (body.pull() > 0) {
                var line = f.fx.aftermath().offering();
                f.whiskerFlex = (float) (body.released()
                        ? .096 * Math.sin(line.recoil() * 13) * (1 - line.recoil())
                        : .036 * line.pull() * Math.sin(f.fx.frame().age() * 1.23));
            }
            f.death = (float) f.fx.aftermath().fade();
            f.clearView(false);
            return;
        }
        WhiteDragon dragon = (WhiteDragon) entity;
        if (dragon.flight == null)
            dragon.flight = new Flight(dragon.bodyScale());
        Flight.RenderFrame rf = dragon.flight.renderFrame(dragon, tick);
        f.spine = rf.pose();
        f.ox = rf.ox();
        f.oy = rf.oy();
        f.oz = rf.oz();
        // Settle into the saved spine before the living entity is untracked.
        if (dragon.remainsId() > 0 && dragon.level().getEntity(dragon.remainsId()) instanceof DragonRemains body
                && body.pose() != null) {
            float t = (float) Easing.smooth((dragon.deathTime + tick - Presentation.REST_TICK) / 45.);
            f.spine = f.spine.settle(body.pose(), t);
            f.ox += ((float) (body.getX() - dragon.getX()) - f.ox) * t;
            f.oy += ((float) (body.getY() - dragon.getY()) - f.oy) * t;
            f.oz += ((float) (body.getZ() - dragon.getZ()) - f.oz) * t;
        }
        var reaction = reactions.get(dragon);
        if (reaction != null && dragon.isAlive()) {
            double t = (dragon.tickCount + tick - reaction.tick) / 12.;
            if (t >= 1)
                reactions.remove(dragon);
            else if (reaction.buck)
                f.spine.react(0, (float) (1.55 * Math.sin(Math.PI * t)));
            else
                f.spine.react((float) (reaction.force * Math.sin(6.28 * t) * Math.exp(-2.9 * t) * 1.85), 0);
        }
        f.severed = dragon.severedHorns();
        f.lid = dragon.flight.lid(tick) * .19f;
        boolean engaged = dragon.isEngaged();
        boolean ascended = dragon.isAscended();
        boolean surging = dragon.flash() > 0 || dragon.posture() == Flight.ROARING
                || (dragon.casting() != 0 && dragon.clock() < 0);
        int minSky = surging ? 15 : (engaged || ascended) ? 12 : 10;
        // Keep a cool, readable silhouette at night without flattening daylight shading.
        int minBlock = surging ? 11 : (engaged || ascended) ? 9 : 8;
        f.faceLight = celestialLight(f.lightCoords, minSky, minBlock + 2);
        f.bodyLight = celestialLight(f.lightCoords, minSky, minBlock);
        if (dragon.arrivalAge() >= 0) {
            f.arrival = dragon.arrivalAge() + tick;
            float reveal = (float) Descent.ramp(f.arrival, 170, 201);
            float glint = (float) RainCourt.flash(f.arrival);
            f.faceLight = f.bodyLight = celestialLight(0, Math.min(15, 6 + Math.round(9*reveal+5*glint)),
                    3 + Math.round(6*reveal+3*glint));
        }
        f.fx = f.arrival >= 0 && (f.arrival < 238 || f.arrival > 263) ? null : FrostArt.cue(dragon, seals, tick, rf.smoothYaw(), rf.smoothClock(), f.ox, f.oy, f.oz, f.spine,
                meshes.rendered == DragonPalette.JADE, f.bodyLight, IrisCompat.isShaderPackInUse(), f.distanceToCameraSq);
        double pulse = Math.sin((dragon.tickCount + tick) * (engaged ? 0.22 : 0.14));
        f.pearlScale = 0.90f + (engaged ? 0.055f : 0.035f) * (float) pulse
                + (surging ? 0.075f : engaged ? 0.035f : 0f) + (ascended ? 0.04f : 0f);
        // A brief white impact keeps ivory scales and amber weak points readable under rapid hits.
        f.overlay = dragon.hurtTime > 6 && dragon.isAlive()
                ? OverlayTexture.pack((dragon.hurtTime - 6) * .095f, false) : OverlayTexture.NO_OVERLAY;
        f.death = dragon.remainsId() >= 0 || f.fx == null ? 0 : (float) f.fx.aftermath().fade();
        if (dragon.deathTime > 0 || dragon.carryingRider())
            f.clearView(dragon.deathTime == 0);
        if (f.fx != null && f.fx.aftermath().fade() > 0)
            f.lid = Math.max(f.lid, (float) Easing.smooth((f.fx.aftermath().fade() - .045) / .105));
        if (f.lid > .015f)
            Flight.lidTransform(f.lid, f.lidTransform);
    }

    @Override
    public void submit(DragonFrame f, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (f.spine == null) {
            if (f.fx != null && !IrisCompat.isRenderingShadowPass())
                FrostArt.submit(f.fx, pose, collector);
            return;
        }
        boolean shadowPass = IrisCompat.isRenderingShadowPass();
        pose.pushPose();
        pose.translate(f.ox, Flight.RENDER_Y_OFFSET * f.spine.scale() + f.oy, f.oz);
        int overlay = f.overlay;
        if (f.death < .84f) {
            // Capture visibility by value. Deferred draws may run after other dragons submit.
            final int visible;
            var frustum = camera.cullFrustum;
            if (!shadowPass && frustum != null) {
                for (int b = 0; b < CULL_BUCKETS; b++) {
                    bMinX[b] = bMinY[b] = bMinZ[b] = Float.POSITIVE_INFINITY;
                    bMaxX[b] = bMaxY[b] = bMaxZ[b] = Float.NEGATIVE_INFINITY;
                }
                double baseX = f.x + f.ox, baseY = f.y + f.oy + Flight.RENDER_Y_OFFSET * f.spine.scale(), baseZ = f.z + f.oz;
                for (int i = 0; i < f.parts.length; i++) {
                    if (i == Flight.HEAD || i == Flight.PEARL)
                        continue;
                    int b = cullBucket(i);
                    float r = f.partReach[i] * f.spine.meshScale(i);
                    float cx = f.spine.x(i), cy = f.spine.y(i), cz = f.spine.z(i);
                    if (cx - r < bMinX[b])
                        bMinX[b] = cx - r;
                    if (cx + r > bMaxX[b])
                        bMaxX[b] = cx + r;
                    if (cy - r < bMinY[b])
                        bMinY[b] = cy - r;
                    if (cy + r > bMaxY[b])
                        bMaxY[b] = cy + r;
                    if (cz - r < bMinZ[b])
                        bMinZ[b] = cz - r;
                    if (cz + r > bMaxZ[b])
                        bMaxZ[b] = cz + r;
                }
                int mask = 0;
                for (int b = 0; b < CULL_BUCKETS; b++) {
                    if (bMinX[b] <= bMaxX[b] && frustum.isVisible(new AABB(
                            baseX + bMinX[b], baseY + bMinY[b], baseZ + bMinZ[b],
                            baseX + bMaxX[b], baseY + bMaxY[b], baseZ + bMaxZ[b])))
                        mask |= 1 << b;
                }
                visible = mask;
            } else {
                visible = -1;
            }
            // Project the head at the actual render resolution and FOV. Keep all body rings continuous.
            double pixelsPerBlock = .5 * Minecraft.getInstance().getWindow().getHeight()
                    * camera.projectionMatrix.m11();
            double detailRange = pixelsPerBlock * f.spine.scale() / 12.;
            boolean farOrnaments = !shadowPass && f.distanceToCameraSq > detailRange * detailRange;
            boolean drawLids = !shadowPass && f.lid > .015f && f.distanceToCameraSq < detailRange * detailRange;
            if (f.outlineColor == 0 && f.batch != null) {
                boolean bulk = DragonVertices.enabled();
                boolean resident = DragonRig.Rig.available(meshes.generation) && !shadowPass && DragonRig.CULL_SOLIDS
                        && f.arrival <= 0
                        && IrisCompat.isShaderPackInUse();
                for (DragonRig.BakedLayer layer : f.batch) {
                    int[] indices = shadowPass ? layer.shadow() : layer.main();
                    if (indices.length == 0)
                        continue;
                    DragonRig.PartQuads lidPq = layer.parts()[Flight.PARTS];
                    DragonRig.Rig rig = resident ? new DragonRig.Rig(layer.type(), meshes.generation) : null;
                    SubmitNodeCollector.CustomGeometryRenderer body = (basePose, out) -> {
                        var scratch = DragonRig.RenderScratch.get();
                        Quaternionf rotation = scratch.rotation;
                        PoseStack.Pose partPose = scratch.partPose;
                        Matrix4f inverse = DragonRig.CULL_SOLIDS && !shadowPass ? scratch.inverse : null;
                        DragonRig.RigidBatch batch = scratch.batch;
                        QuadInstance qi = scratch.qi;
                        qi.setOverlayCoords(overlay);
                        var silkScratch = scratch.silk;
                        DragonVertices stream = scratch.stream;
                        stream.begin(out, bulk);
                        for (int i : indices) {
                            if (!shadowPass && !drawPart(i, visible, false, farOrnaments))
                                continue;
                            DragonRig.PartQuads pq = layer.parts()[i];
                            if (pq == null && i != Flight.HEAD)
                                continue;
                            if (shadowPass && i == Flight.segment[0]) {
                                DragonRig.BodyShadow.LOCAL.get().emit(f, basePose, stream, pq.quads()[0]);
                                continue;
                            }
                            float remnant = f.remaining(i, shadowPass);
                            if (remnant < .01f)
                                continue;
                            qi.setLightCoords(f.lightFor(i));
                            partPose.set(basePose);
                            partPose.translate(f.spine.x(i), f.spine.y(i), f.spine.z(i));
                            partPose.rotate(f.spine.rotation(i, rotation));
                            float size = f.spine.meshScale(i);
                            partPose.scale(size, size, size);
                            if ((i == 5 || i == 6) && f.whiskerFlex != 0)
                                f.flexWhisker(partPose, i, rotation);
                            if (remnant < 1) {
                                var pivot = Flight.pivotRef(i);
                                float k = 1 - remnant;
                                partPose.translate(pivot.x() * k, pivot.y() * k, pivot.z() * k);
                                partPose.scale(remnant, remnant, remnant);
                            }
                            if (i == Flight.PEARL) {
                                var pivot = Flight.pearlPivotRef();
                                partPose.translate(pivot.x, pivot.y, pivot.z);
                                partPose.scale(f.pearlScale, f.pearlScale, f.pearlScale);
                                partPose.translate(-pivot.x, -pivot.y, -pivot.z);
                            }
                            if (i == Flight.HEAD && drawLids && lidPq != null) {
                                stream.flush();
                                PoseStack.Pose lidPose = scratch.lidPose;
                                lidPose.set(partPose);
                                lidPose.mulPose(f.lidTransform);
                                lidPose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                                if (lidPq.localTransform() != null)
                                    lidPose.mulPose(lidPq.localTransform());
                                for (BakedQuad q : lidPq.quads())
                                    out.putBakedQuad(lidPose, q, qi);
                            }
                            if (pq != null && pq.silk() != null && f.spine.hasSilk()) {
                                pq.emitSilk(i, f.spine, partPose, stream, qi, inverse, silkScratch);
                                continue;
                            }
                            partPose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                            if (i == Flight.HEAD) {
                                for (int side = 0; side < 2; side++) {
                                    DragonRig.PartQuads branch = layer.parts()[Flight.PARTS + 1 + side];
                                    if (branch == null || (f.severed & (1 << side)) != 0)
                                        continue;
                                    PoseStack.Pose joint = partPose;
                                    if (branch.localTransform() != null) {
                                        joint = scratch.jointPose;
                                        joint.set(partPose);
                                        joint.mulPose(branch.localTransform());
                                    }
                                    branch.emit(joint, stream, qi, inverse, batch, 0);
                                }
                            }
                            if (pq != null) {
                                if (pq.localTransform() != null)
                                    partPose.mulPose(pq.localTransform());
                                // Small limbs share one upload and descriptor binding on Vulkan.
                                if (rig == null || stream.batching() && pq.quads().length <= 96
                                        || !rig.add(pq, partPose, qi, f.lightFor(i), batch))
                                    pq.emit(partPose, stream, qi, inverse, batch, (float)pixelsPerBlock);
                            }
                        }
                        stream.end();
                    };
                    if (rig != null)
                        rig.body = body;
                    collector.submitCustomGeometry(pose, layer.type(), rig == null ? body : rig);
                }
            } else {
                Quaternionf rotation = DragonRig.RenderScratch.get().rotation;
                for (int i = 0; i < f.parts.length; i++) {
                    if (!drawPart(i, visible, shadowPass, farOrnaments))
                        continue;
                    float remnant = f.remaining(i, shadowPass);
                    if (remnant < .01f)
                        continue;
                    pose.pushPose();
                    pose.translate(f.spine.x(i), f.spine.y(i), f.spine.z(i));
                    pose.rotate(f.spine.rotation(i, rotation));
                    float size = f.spine.meshScale(i);
                    pose.scale(size, size, size);
                    if ((i == 5 || i == 6) && f.whiskerFlex != 0)
                        f.flexWhisker(pose.last(), i, rotation);
                    if (remnant < 1) {
                        var pivot = Flight.pivotRef(i);
                        float k = 1 - remnant;
                        pose.translate(pivot.x() * k, pivot.y() * k, pivot.z() * k);
                        pose.scale(remnant, remnant, remnant);
                    }
                    if (i == Flight.PEARL) {
                        var pivot = Flight.pearlPivotRef();
                        pose.translate(pivot.x, pivot.y, pivot.z);
                        pose.scale(f.pearlScale, f.pearlScale, f.pearlScale);
                        pose.translate(-pivot.x, -pivot.y, -pivot.z);
                    }
                    int partLight = f.lightFor(i);
                    if (i == Flight.HEAD && drawLids) {
                        pose.pushPose();
                        pose.last().mulPose(f.lidTransform);
                        pose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                        f.lids.submit(pose, collector, partLight, overlay, f.outlineColor);
                        pose.popPose();
                    }
                    pose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                    f.parts[i].submit(pose, collector, partLight, overlay, f.outlineColor);
                    if (i == Flight.HEAD)
                        for (int side = 0; side < 2; side++)
                            if ((f.severed & (1 << side)) == 0)
                                f.horns[side].submit(pose, collector, partLight, overlay, f.outlineColor);
                    pose.popPose();
                }
            }
        }
        pose.popPose();
        if (f.fx != null && !shadowPass) {
            if (f.arrival >= 0)
                RainCourt.eyes(f.fx, f.arrival, pose, collector);
            else
                FrostArt.submit(f.fx, pose, collector);
        }
        super.submit(f, pose, collector, camera);
    }
}
