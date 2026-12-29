package dev.jixue;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.command.v2.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.*;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.joml.Quaternionf;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public final class JixueClient implements ClientModInitializer {
    private static final Path SKIN_FILE = FabricLoader.getInstance().getConfigDir().resolve("jixue-dragon.properties");
    private static DragonPalette preference = DragonPalette.AUTO;
    private static volatile boolean activeJade = true;

    static boolean isJadeActive() {
        return activeJade;
    }

    private static DragonPalette packPalette() {
        var resource = Minecraft.getInstance().getResourceManager().getResource(Jixue.id("dragon_palette.txt"));
        if (resource.isPresent()) {
            try (var r = resource.get().openAsReader()) {
                String line = r.readLine();
                if (line != null)
                    return DragonPalette.parse(line);
            } catch (IOException | IllegalArgumentException e) {
                System.getLogger("jixue").log(System.Logger.Level.WARNING,
                        "Invalid dragon palette in " + resource.get().sourcePackId(), e);
            }
        }
        return DragonPalette.AUTO;
    }

    private static int skin(FabricClientCommandSource source, DragonPalette choice, boolean reload) {
        try {
            if (reload)
                preference = DragonPalette.load(SKIN_FILE);
            if (choice != null) {
                choice.save(SKIN_FILE);
                preference = choice;
            }
        } catch (IOException | IllegalArgumentException e) {
            source.sendError(Component.translatable("tip.jixue.palette_error", SKIN_FILE.toString()));
            return 0;
        }
        var current = preference.resolve(packPalette());
        activeJade = current == DragonPalette.JADE;
        source.sendFeedback(Component.translatable(preference == DragonPalette.AUTO ? "tip.jixue.pack" : "tip.jixue.override",
                Component.translatable(current.title)));
        return 1;
    }

    private static <T extends Entity> void renderer(EntityType<T> type, EntityRendererProvider<T> provider) {
        Registry.register(BuiltInClientRegistries.ENTITY_RENDERER, BuiltInRegistries.ENTITY_TYPE.getKey(type),
                provider);
    }

    private static <T extends BlockEntity, S extends BlockEntityRenderState> void blockRenderer(
            BlockEntityType<T> type, BlockEntityRendererProvider<T, S> provider) {
        Registry.register(BuiltInClientRegistries.BLOCK_ENTITY_RENDERER,
                BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type), provider);
    }

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> Rig.sweep(false));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> Rig.sweep(true)));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Rig.sweep(true));
        try {
            if (Files.notExists(SKIN_FILE))
                DragonPalette.AUTO.save(SKIN_FILE);
            preference = DragonPalette.load(SKIN_FILE);
        } catch (IOException | IllegalArgumentException e) {
            System.getLogger("jixue").log(System.Logger.Level.WARNING, "Using auto for " + SKIN_FILE, e);
        }
        renderer(ModEntities.DRAGON, Portrait<WhiteDragon>::new);
        renderer(ModEntities.REMAINS, Portrait<DragonRemains>::new);
        renderer(ModEntities.PART, NoopRenderer::new);
        renderer(ModEntities.STORM_EYE, NoopRenderer::new);
        renderer(ModEntities.SKY_PEARL, ctx -> new JixueRenderers.OrbRenderer<>(ctx, false));
        renderer(ModEntities.SENTINEL, JixueRenderers.SentinelRenderer::new);
        renderer(ModEntities.STORM_WISP, ctx -> new JixueRenderers.OrbRenderer<>(ctx, true));
        blockRenderer(ModBlocks.ALTAR_ENTITY, JixueRenderers.AltarRenderer::new);
        blockRenderer(ModBlocks.PYLON_ENTITY, JixueRenderers.PylonRenderer::new);
        blockRenderer(ModBlocks.TROPHY_ENTITY, JixueRenderers.TrophyRenderer::new);
        ClientCommandRegistrationCallback.EVENT.register((d, registry) -> {
            var command = ClientCommands.literal("jixueskin").executes(c -> skin(c.getSource(), null, false))
                    .then(ClientCommands.literal("reload").executes(c -> skin(c.getSource(), null, true)));
            for (var palette : DragonPalette.values()) {
                command.then(ClientCommands.literal(palette.key()).executes(c -> skin(c.getSource(), palette, false)));
            }
            d.register(command);
        });
        BossHud.init();
        HudElementRegistry.attachElementAfter(VanillaHudElements.BOSS_BAR, Jixue.id("boss_hud"), BossHud.ELEMENT);
        ClientPlayNetworking.registerGlobalReceiver(CombatFrame.TYPE, (frame, context) -> {
            if (context.player().level().getEntity(frame.entity()) instanceof WhiteDragon dragon)
                receive(dragon, frame);
        });
        ClientPlayNetworking.registerGlobalReceiver(FrostPattern.TYPE, (pattern, context) -> {
            var player = context.player();
            var level = player.level();
            if (pattern.shape() == FrostPattern.Shape.WHIP)
                StormHorizon.lash(pattern, level.getGameTime());
            if (pattern.shape() == FrostPattern.Shape.BOLT)
                BossAtmosphere.strike(pattern.center(), level.getGameTime());
            var random = level.getRandom();
            pattern.draw(player.blockPosition(), (style, point) -> {
                ParticleOptions particle = switch (style) {
                case FROST -> StrikeEffects.FROST_SPARK;
                case SPARK -> ParticleTypes.ELECTRIC_SPARK;
                case ICE -> StrikeEffects.BLUE_ICE_SHARD;
                case GUST -> ParticleTypes.SMALL_GUST;
                case SNOW -> ParticleTypes.SNOWFLAKE;
                };
                level.addParticle(particle, point.x, point.y + random.nextGaussian() * .012f, point.z, 0, 0, 0);
            });
        });
        StormHorizon.register();
        ClientPlayNetworking.registerGlobalReceiver(StormSignal.TYPE, (signal, ctx) ->
                BossAtmosphere.locate(signal.center(), ctx.player()));
        ClientPlayNetworking.registerGlobalReceiver(RideSignal.TYPE, (signal, ctx) ->
                CameraImpulse.mount(signal.active()));
        ClientPlayNetworking.registerGlobalReceiver(LightningBeam.TYPE, (beam, context) -> {
            var player = context.player();
            var level = player.level();
            var random = level.getRandom();
            beam.draw(player.blockPosition(), (type, p, count, jitter, speed) -> {
                for (int i = 0; i < count; i++) {
                    level.addParticle(type, p.x + random.nextGaussian() * jitter, p.y + random.nextGaussian() * jitter,
                            p.z + random.nextGaussian() * jitter, random.nextGaussian() * speed,
                            random.nextGaussian() * speed, random.nextGaussian() * speed);
                }
            });
        });
        ItemTooltipCallback.EVENT.register((stack, ctx, flag, lines) -> {
            if (stack.is(ModItems.FROST_TEMPLATE) || stack.is(ModItems.PARRY_JADE)
                    || stack.is(ModItems.GALE_PLUME) || stack.is(ModItems.THUNDER_SEAL)) {
                lines.add(Component.translatable("tip.jixue." + BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath()));
                if (stack.is(ModItems.FROST_TEMPLATE))
                    lines.add(Component.translatable("tip.jixue.copy"));
            } else if (stack.is(ModItems.SEAL)) {
                lines.add(Component.translatable("tip.jixue.seal"));
                lines.add(Component.translatable("tip.jixue.seal_use"));
            } else if (stack.is(ModItems.HEART)) {
                lines.add(Component.translatable("tip.jixue.heart"));
                lines.add(Component.translatable("tip.jixue.heart_use"));
            } else if (stack.is(ModItems.ECLIPSE_EDICT)) {
                lines.add(Component.translatable("tip.jixue.edict"));
                lines.add(Component.translatable("tip.jixue.edict_use"));
            } else if (stack.is(ModItems.ASTROLABE)) {
                lines.add(Component.translatable("tip.jixue.astrolabe"));
                lines.add(Component.translatable("tip.jixue.astrolabe_use"));
            } else if (stack.is(ModItems.DRAGON_SINEW)) {
                lines.add(Component.translatable("tip.jixue.sinew.aim").withStyle(net.minecraft.ChatFormatting.GOLD));
                lines.add(Component.translatable("tip.jixue.sinew.glide").withStyle(net.minecraft.ChatFormatting.DARK_AQUA));
            } else if (stack.is(ModItems.DISC)) {
                lines.add(Component.translatable("tip.jixue.disc"));
            } else if (stack.is(ModItems.FROST_SCALE)) {
                lines.add(Component.translatable("tip.jixue.scale"));
            } else if (stack.is(ModItems.THUNDER_HORN)) {
                lines.add(Component.translatable("tip.jixue.horn"));
            } else if (stack.is(ModItems.CLOUD_CLEAVER)) {
                lines.add(Component.translatable("tip.jixue.cleaver"));
                lines.add(Component.translatable("tip.jixue.cleaver_use"));
            } else if (stack.is(ModItems.SKY_PEARL)) {
                lines.add(Component.translatable("tip.jixue.pearl"));
                lines.add(Component.translatable("tip.jixue.pearl_use"));
            } else if (stack.is(ModItems.MIRROR_AEGIS)) {
                lines.add(Component.translatable("tip.jixue.aegis"));
                lines.add(Component.translatable("tip.jixue.aegis_use"));
            } else if (stack.is(ModBlocks.FROST_ALTAR.asItem())) {
                lines.add(Component.translatable("tip.jixue.altar"));
            } else if (stack.is(ModBlocks.STORM_PYLON.asItem())) {
                lines.add(Component.translatable("tip.jixue.pylon"));
            } else if (stack.is(ModBlocks.DRAGON_TROPHY.asItem())) {
                lines.add(Component.translatable("tip.jixue.trophy"));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            BossHud.tick(client);
        });
    }

    private record Reaction(int tick, boolean buck, float force) {}
    private static final java.util.Map<WhiteDragon, Reaction> reactions = new java.util.WeakHashMap<>();

    private static void receive(WhiteDragon dragon, CombatFrame frame) {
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

    static int celestialLight(int packedLight, int minSky, int minBlock) {
        int block = Math.max(LightCoordsUtil.block(packedLight), minBlock);
        int sky = Math.max(LightCoordsUtil.sky(packedLight), minSky);
        return LightCoordsUtil.pack(block, sky);
    }

    // Closed voxel solids only. Cache the actual rotated face planes, not the nearest cardinal normal.
    private static final boolean CULL_SOLIDS = !Boolean.getBoolean("jixue.disableFaceCulling");

    // CPU submission remains available for unsupported passes, damage overlays and troubleshooting.
    private static final class Rig implements SubmitNodeCollector.CustomGeometryRenderer {
        private static final boolean ENABLED = !Boolean.getBoolean("jixue.disableGpuRig");
        private static boolean failed;
        private static int tick;
        private static final Map<PartQuads, List<Mesh>> cache = new IdentityHashMap<>();
        private final RenderType type;
        private final List<Bone> bones = new ArrayList<>(Flight.LINKS);
        private SubmitNodeCollector.CustomGeometryRenderer body;

        private static final class Mesh {
            final GpuBuffer buffer;
            final int indices, light;
            int used = tick;

            Mesh(PartQuads part, RenderType type, QuadInstance qi, int light, RigidBatch scratch) {
                this.light = light;
                // Use the active Iris builder so tangents, entity attributes and UV seams match CPU draws.
                try (var storage = new ByteBufferBuilder(65536)) {
                    var builder = new BufferBuilder(storage, type.primitiveTopology(), type.format());
                    part.emit(new PoseStack.Pose(), builder, qi, null, scratch, 0);
                    try (var data = builder.buildOrThrow()) {
                        indices = data.drawState().indexCount();
                        buffer = RenderSystem.getDevice().createBuffer(() -> "Jixue ring",
                                GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
                    }
                }
            }
        }

        // Evict inactive palettes, reload generations and old light variants between frames.
        static void sweep(boolean all) {
            tick++;
            if (!all && (tick & 15) != 0)
                return;
            var entries = cache.values().iterator();
            while (entries.hasNext()) {
                var variants = entries.next();
                variants.removeIf(mesh -> {
                    if (!all && tick - mesh.used <= 40)
                        return false;
                    mesh.buffer.close();
                    return true;
                });
                if (variants.isEmpty())
                    entries.remove();
            }
        }

        private record Bone(PreparedRenderType state, Mesh mesh) {}

        Rig(RenderType type) {
            this.type = type;
        }

        @Override
        public void render(PoseStack.Pose pose, VertexConsumer consumer) {
            bones.clear();
            body.render(pose, consumer);
        }

        boolean add(PartQuads part, PoseStack.Pose pose, QuadInstance qi, int light, RigidBatch scratch) {
            if (failed)
                return false;
            var variants = cache.computeIfAbsent(part, ignored -> new ArrayList<>(2));
            Mesh mesh = null;
            for (var candidate : variants)
                if (candidate.light == light) {
                    mesh = candidate;
                    break;
                }
            if (mesh == null) {
                // Bound memory during rapid lighting changes. Never retire an in-flight draw here.
                if (variants.size() >= 2)
                    return false;
                try {
                    mesh = new Mesh(part, type, qi, light, scratch);
                    variants.add(mesh);
                } catch (RuntimeException ex) {
                    failed = true;
                    System.getLogger("jixue").log(System.Logger.Level.WARNING, "Using CPU dragon meshes", ex);
                    return false;
                }
            }
            mesh.used = tick;
            RenderSystem.getSequentialBuffer(type.primitiveTopology()).requestIndexCount(mesh.indices);
            var stack = RenderSystem.getModelViewStack();
            stack.pushMatrix();
            try {
                stack.mul(pose.pose());
                bones.add(new Bone(type.prepare(), mesh));
            } finally {
                stack.popMatrix();
            }
            return true;
        }

        void draw(OitStage stage, RenderPass pass) {
            var topology = type.primitiveTopology();
            var indices = RenderSystem.getSequentialBuffer(topology);
            for (var bone : bones) {
                var info = new StagedVertexBuffer.ExecuteInfo(bone.mesh.buffer, null, indices.type(),
                        0, 0, bone.mesh.indices, topology);
                if (stage == null)
                    bone.state.drawFromBuffer(info, pass);
                else
                    bone.state.drawFromBufferOit(info, stage, pass);
            }
        }
    }

    public static void executeRig(List<?> nodes, OitStage stage, RenderPass pass) {
        for (Object node : nodes)
            if (node instanceof CustomFeatureRenderer.Submit sub && sub.customGeometryRenderer() instanceof Rig rig)
                rig.draw(stage, pass);
    }

    private record PartQuads(BakedQuad[] quads, Matrix4f localTransform, float[] planes, float[] silk, float[] vertices, float[] areas) {
        PartQuads(int part, BakedQuad[] quads, Matrix4f transform) {
            this(quads, transform, new float[quads.length * 4],
                    part >= 3 && part <= 6 ? bindSilk(part, quads, transform) : null,
                    new float[quads.length * 20], part >= 0 && part < Flight.PARTS
                            && Flight.segment[Flight.attach[part]] == part && part != Flight.HEAD
                            ? new float[quads.length] : null);
            var u = new org.joml.Vector3f();
            var v = new org.joml.Vector3f();
            for (int i = 0; i < quads.length; i++) {
                BakedQuad q = quads[i];
                // XYZ + UV in submission order. Keep seams and the Iris quad boundary intact.
                for (int j = 0, k = i * 20; j < 4; j++) {
                    var point = q.position(j);
                    long uv = q.packedUV(j);
                    vertices[k++] = point.x();
                    vertices[k++] = point.y();
                    vertices[k++] = point.z();
                    vertices[k++] = UVPair.unpackU(uv);
                    vertices[k++] = UVPair.unpackV(uv);
                }
                var a = q.position0();
                u.set(q.position1()).sub(a).cross(v.set(q.position3()).sub(a));
                if (u.lengthSquared() < 1e-16f)
                    continue;
                if (areas != null)
                    areas[i] = u.length();
                u.normalize();
                planes[i * 4] = u.x;
                planes[i * 4 + 1] = u.y;
                planes[i * 4 + 2] = u.z;
                planes[i * 4 + 3] = u.dot(a) - .0001f;
            }
        }

        // Bake bind coordinates and material weights only once per resource reload.
        private static float[] bindSilk(int part, BakedQuad[] quads, Matrix4f transform) {
            float[] bind = new float[16 * quads.length];
            var point = new org.joml.Vector3f();
            int k = 0;
            for (BakedQuad quad : quads) {
                for (int j = 0; j < 4; j++) {
                    point.set(quad.position(j));
                    if (transform != null)
                        transform.transformPosition(point);
                    point.mul(Flight.ITEM_SCALE);
                    bind[k++] = point.x;
                    bind[k++] = point.y;
                    bind[k++] = point.z;
                    bind[k++] = SilkFlow.weight(part, point);
                }
            }
            return bind;
        }

        // Bend in the same batch. Recompute the normal and culling plane
        // from the actual corners so the silhouette also works under Iris.
        void emitSilk(int part, float[] shape, PoseStack.Pose pose, VertexConsumer out,
                QuadInstance instance, Matrix4f inverse, org.joml.Vector3f[] scratch) {
            var normal = scratch[4];
            var edge = scratch[5];
            if (inverse != null)
                pose.pose().invertAffine(inverse);
            int k = 0;
            for (BakedQuad quad : quads) {
                for (int j = 0; j < 4; j++) {
                    var point = scratch[j];
                    point.set(silk[k], silk[k+1], silk[k+2]);
                    SilkFlow.deform(shape, part, silk[k+3], point);
                    k += 4;
                }
                normal.set(scratch[1]).sub(scratch[0]).cross(edge.set(scratch[3]).sub(scratch[0]));
                if (normal.lengthSquared() < 1e-16f)
                    continue;
                normal.normalize();
                if (inverse != null && normal.dot(inverse.m30(), inverse.m31(), inverse.m32()) < normal.dot(scratch[0]) - .0001f)
                    continue;
                pose.transformNormal(normal, normal);
                int light = instance.getLightCoordsWithEmission(0, quad.materialInfo().lightEmission());
                for (int j = 0; j < 4; j++) {
                    var point = pose.pose().transformPosition(scratch[j]);
                    long uv = quad.packedUV(j);
                    out.addVertex(point.x, point.y, point.z, instance.getColor(), UVPair.unpackU(uv), UVPair.unpackV(uv),
                            instance.overlayCoords(), light, normal.x, normal.y, normal.z);
                }
            }
        }

        // Cull in local space before either the vanilla or Iris vertex consumer expands the quad.
        void emit(PoseStack.Pose pose, VertexConsumer out, QuadInstance instance, Matrix4f inverse,
                RigidBatch batch, float focalPixels) {
            var matrix = pose.pose();
            float x = 0, y = 0, z = 0, cutoff = 0;
            if (inverse != null) {
                matrix.invertAffine(inverse);
                x = inverse.m30();
                y = inverse.m31();
                z = inverse.m32();
                if (areas != null && focalPixels > 0) {
                    // Uniform scale cancels in local space. Approximate projected area
                    // as area * facingDistance * focalPixels^2 / distance^3.
                    float r2 = x*x + y*y + z*z;
                    float focal2 = focalPixels * focalPixels;
                    if (r2 > focal2 / 6400f)
                        cutoff = .65f * (r2 - focal2 / 6400f) * (float)Math.sqrt(r2) / focal2;
                }
            }
            int color = instance.getColor(), overlay = instance.overlayCoords();
            int baseLight = instance.getLightCoordsWithEmission(0, 0);
            int ready = 0;
            var point = batch.point;
            for (int i = 0, k = 0; i < quads.length; i++, k += 4) {
                if (inverse != null) {
                    float facing = planes[k] * x + planes[k + 1] * y + planes[k + 2] * z - planes[k + 3];
                    if (facing < 0 || cutoff > 0 && areas[i] * facing < cutoff)
                        continue;
                }
                BakedQuad q = quads[i];
                int dir = q.direction().ordinal();
                var normal = batch.normals[dir];
                if ((ready & (1 << dir)) == 0) {
                    pose.transformNormal(q.direction().getUnitVec3f(), normal);
                    ready |= 1 << dir;
                }
                int emission = q.materialInfo().lightEmission();
                int light = emission == 0 ? baseLight : instance.getLightCoordsWithEmission(0, emission);
                for (int j = i * 20, end = j + 20; j < end; j += 5) {
                    matrix.transformPosition(vertices[j], vertices[j+1], vertices[j+2], point);
                    out.addVertex(point.x, point.y, point.z, color, vertices[j+3], vertices[j+4],
                            overlay, light, normal.x, normal.y, normal.z);
                }
            }
        }
    }

    // Scratch belongs to one deferred draw. Each rigid pose resets the direction mask.
    private static final class RigidBatch {
        final Vector3f point = new Vector3f();
        final Vector3f[] normals = new Vector3f[6];

        RigidBatch() {
            for (int i = 0; i < normals.length; i++)
                normals[i] = new Vector3f();
        }
    }

    // One octagonal strip per pair of rings in the light pass. Transport
    // the radial axis along the interpolated curve to avoid twisting at vertical dives.
    private static final class BodyShadow {
        private static final int SIDES = 8;
        private static final float D = .70710678f;
        private static final float[] COS = {1, D, 0, -D, -1, -D, 0, D};
        private static final ThreadLocal<BodyShadow> LOCAL = ThreadLocal.withInitial(BodyShadow::new);
        private final Vector3f[] rings = new Vector3f[2 * SIDES];
        private final Vector3f center = new Vector3f(), prior = new Vector3f(), next = new Vector3f();
        private final Vector3f axis = new Vector3f(), radial = new Vector3f(), up = new Vector3f();
        private final Vector3f normal = new Vector3f(), edge = new Vector3f();
        private final Quaternionf rotation = new Quaternionf();

        BodyShadow() {
            java.util.Arrays.setAll(rings, i -> new Vector3f());
        }

        private void joint(Flight.RenderPose pose, int link, Vector3f dst) {
            int part = Flight.segment[link];
            dst.set(Flight.pivotRef(part)).rotate(pose.rotation(part, rotation)).mul(pose.meshScale(part))
                    .add(pose.x(part), pose.y(part), pose.z(part));
        }

        void emit(Frame frame, PoseStack.Pose base, VertexConsumer out, BakedQuad material) {
            var pose = frame.spine;
            radial.set(1, 0, 0);
            joint(pose, 0, next);
            center.set(next);
            int from = SIDES, to = 0;
            for (int i = 0; i < Flight.LINKS; i++) {
                prior.set(center);
                center.set(next);
                if (i + 1 < Flight.LINKS)
                    joint(pose, i + 1, next);
                axis.set(next).sub(prior);
                if (axis.lengthSquared() < 1e-8f)
                    axis.set(0, 0, 1);
                axis.normalize();
                if (Math.abs(axis.dot(radial)) > .98f) {
                    if (Math.abs(axis.y) < .9f) radial.set(0, 1, 0);
                    else radial.set(1, 0, 0);
                }
                up.set(axis).cross(radial).normalize();
                radial.set(up).cross(axis);
                float radius = Flight.BODY_RAD[Math.max(i, 1)] * pose.scale() * 1.035f
                        * frame.remaining(Flight.segment[i], true);
                for (int j = 0; j < SIDES; j++) {
                    var v = rings[to + j].set(center).fma(radius * COS[j], radial)
                            .fma(radius * COS[(j + 6) & 7], up);
                    base.pose().transformPosition(v);
                }
                if (i > 0) {
                    for (int j = 0; j < SIDES; j++) {
                        int k = (j + 1) & 7;
                        var a = rings[from + j];
                        var b = rings[from + k];
                        var c = rings[to + k];
                        var d = rings[to + j];
                        normal.set(b).sub(a).cross(edge.set(d).sub(a));
                        if (normal.lengthSquared() < 1e-12f)
                            continue;
                        normal.normalize();
                        vertex(out, a, material.packedUV(0), frame);
                        vertex(out, b, material.packedUV(1), frame);
                        vertex(out, c, material.packedUV(2), frame);
                        vertex(out, d, material.packedUV(3), frame);
                    }
                }
                from = to;
                to ^= SIDES;
            }
        }

        private void vertex(VertexConsumer out, Vector3f v, long uv, Frame f) {
            out.addVertex(v.x, v.y, v.z, -1, UVPair.unpackU(uv), UVPair.unpackV(uv),
                    f.overlay, f.bodyLight, normal.x, normal.y, normal.z);
        }
    }

    private record BakedLayer(RenderType type, PartQuads[] parts, int[] main, int[] shadow) {
        BakedLayer(RenderType type, PartQuads[] parts) {
            this(type, parts, indices(parts, false), indices(parts, true));
        }

        // Preserve submission order, including layers containing only the eyelids.
        private static int[] indices(PartQuads[] parts, boolean shadow) {
            return java.util.stream.IntStream.range(0, Flight.PARTS)
                    .filter(i -> parts[i] != null || i == Flight.HEAD && (!shadow && parts[Flight.PARTS] != null
                            || parts[Flight.PARTS + 1] != null || parts[Flight.PARTS + 2] != null))
                    .filter(i -> !shadow || IrisCompat.shouldDrawPartInShadow(i)).toArray();
        }
    }

    /** Captures baked item quads and local transforms once on resource reload for single-batch submission. */
    private static final class QuadCapture implements SubmitNodeCollector {
        final List<RenderType> order = new ArrayList<>(2);
        final Map<RenderType, List<BakedQuad>> byType = new IdentityHashMap<>(2);
        Matrix4f transform;
        boolean unsupported;

        void reset() {
            byType.clear();
            transform = null;
            unsupported = false;
        }

        private void push(RenderType rt, BakedQuad q) {
            List<BakedQuad> list = byType.get(rt);
            if (list == null) {
                list = new ArrayList<>(16);
                byType.put(rt, list);
                if (!order.contains(rt))
                    order.add(rt);
            }
            list.add(q);
        }

        @Override
        public OrderedSubmitNodeCollector order(int order) {
            return this;
        }

        @Override
        public void submitItem(PoseStack poseStack, ItemDisplayContext ctx, int light, int overlay, int outline,
                int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
            if (foil != ItemStackRenderState.FoilType.NONE || (tints != null && tints.length > 0)) {
                unsupported = true;
                return;
            }
            Matrix4f m = poseStack.last().pose();
            boolean identity = (m.properties() & Matrix4f.PROPERTY_IDENTITY) != 0;
            if (byType.isEmpty()) {
                transform = identity ? null : new Matrix4f(m);
            } else if (transform == null ? !identity : !transform.equals(m, 1e-5f)) {
                unsupported = true;
                return;
            }
            for (BakedQuad q : quads.all()) {
                RenderType rt = q.materialInfo().itemRenderType();
                if (rt == null) {
                    unsupported = true;
                    return;
                }
                push(rt, q);
            }
        }

        @Override
        public void submitShadow(PoseStack pose, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        }

        @Override
        public void submitNameTag(PoseStack pose, Vec3 pos, int yOff, Component text, boolean seeThrough, int light,
                CameraRenderState cam) {
        }

        @Override
        public void submitText(PoseStack pose, float x, float y, FormattedCharSequence text, boolean dropShadow,
                Font.DisplayMode mode, int light, int color, int bgColor, int outline) {
        }

        @Override
        public void submitTextBackground(PoseStack pose, float x, float y, float w, float h, int color,
                Font.DisplayMode mode, int light) {
        }

        @Override
        public void submitFlame(PoseStack pose, EntityRenderState state, Quaternionf rotation) {
        }

        @Override
        public void submitLeash(PoseStack pose, EntityRenderState.LeashState state) {
        }

        @Override
        public <S> void submitModel(Model<? super S> model, S state, PoseStack pose, RenderType type, int light,
                int overlay, int tintedColor, UvMapping uv, int outline) {
            unsupported = true;
        }

        @Override
        public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack pose, RenderType type,
                int light, int overlay, int tintedColor, ModelFeatureRenderer.CrumblingOverlay crumbling) {
            unsupported = true;
        }

        @Override
        public void submitMovingBlock(PoseStack pose, MovingBlockRenderState state, int outline) {
            unsupported = true;
        }

        @Override
        public void submitBlockModel(PoseStack pose, RenderType type, List<BlockStateModelPart> parts, int[] tints,
                int light, int overlay, int outline) {
            unsupported = true;
        }

        @Override
        public void submitBreakingBlockModel(PoseStack pose, List<BlockStateModelPart> parts, int light,
                boolean glowing) {
            unsupported = true;
        }

        @Override
        public void submitShapeOutline(PoseStack pose, VoxelShape shape, RenderType type, int color, float width,
                boolean depthTest) {
            unsupported = true;
        }

        @Override
        public void submitCustomGeometry(PoseStack pose, RenderType type, SubmitNodeCollector.CustomGeometryRenderer r) {
            unsupported = true;
        }

        @Override
        public void submitQuadParticleGroup(QuadParticleRenderState state) {
        }

        @Override
        public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState cam,
                boolean alwaysOnTop) {
        }
    }

    // Resolve a handful of the rigid paper model overrides per altar tick.
    // Publish one complete cache only, shared by the dragon and its remains.
    private static final class MeshBake {
        private final DragonPalette palette;
        private final String suffix;
        private final ItemStack skin = new ItemStack(Items.PAPER);
        private final QuadCapture capture = new QuadCapture();
        private final PoseStack identity = new PoseStack();
        private final Map<RenderType, PartQuads[]> layers = new IdentityHashMap<>();
        private final ItemStackRenderState[] parts = new ItemStackRenderState[Flight.PARTS];
        private final ItemStackRenderState[] horns = new ItemStackRenderState[2];
        private final float[] reach = new float[parts.length];
        private ItemStackRenderState lids;
        private int index;
        private boolean fallback;

        MeshBake(DragonPalette palette) {
            this.palette = palette;
            suffix = palette == DragonPalette.JADE ? "_jade" : "";
            skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_parts" + suffix));
        }

        boolean advance(ItemModelResolver items, Entity context, int budget) {
            while (index < parts.length + 3 && budget-- > 0) {
                int i = index++;
                var part = new ItemStackRenderState();
                if (i < parts.length) {
                    skin.set(DataComponents.CUSTOM_MODEL_DATA,
                            new CustomModelData(List.of((float)i), List.of(), List.of(), List.of()));
                    parts[i] = part;
                } else if (i == parts.length) {
                    skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_lids" + suffix));
                    lids = part;
                } else {
                    int side = i - parts.length - 1;
                    skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_horn_" + side + suffix));
                    horns[side] = part;
                }
                items.updateForNonLiving(part, skin, ItemDisplayContext.NONE, context);
                if (i < parts.length)
                    reach[i] = partReachOf(part);
                if (fallback)
                    continue;
                capture.reset();
                identity.setIdentity();
                part.submit(identity, capture, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
                fallback = capture.unsupported;
                for (var entry : capture.byType.entrySet()) {
                    var layer = layers.computeIfAbsent(entry.getKey(), rt -> new PartQuads[parts.length + 3]);
                    layer[i] = new PartQuads(i, entry.getValue().toArray(BakedQuad[]::new), capture.transform);
                }
            }
            return index == parts.length + 3;
        }

        BakedLayer[] finish() {
            return fallback || layers.isEmpty() ? null
                    : capture.order.stream().map(type -> new BakedLayer(type, layers.get(type))).toArray(BakedLayer[]::new);
        }
    }

    static final class Frame extends EntityRenderState {
        Flight.RenderPose spine;
        float[] partReach;
        ItemStackRenderState[] parts;
        ItemStackRenderState lids;
        final Matrix4f lidTransform = new Matrix4f();
        ItemStackRenderState[] horns;
        int severed;
        BakedLayer[] batch;
        float lid, death, ox, oy, oz, pearlScale, whiskerFlex, arrival;
        int bodyLight, faceLight;

        int lightFor(int part) {
            if (part == Flight.PEARL)
                return LightCoordsUtil.FULL_BRIGHT;
            return part == Flight.HEAD || part <= 6 ? faceLight : bodyLight;
        }

        private float[] clearance;
        private boolean closeView;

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

    private static float partReachOf(ItemStackRenderState part) {
        AABB b = part.getModelBoundingBox();
        var c = b.getCenter().scale(Flight.ITEM_SCALE);
        double dx = b.getXsize(), dy = b.getYsize(), dz = b.getZsize();
        double r = Math.sqrt(dx * dx + dy * dy + dz * dz) * (.5 * Flight.ITEM_SCALE) + .35;
        double reach = Math.sqrt(c.x * c.x + c.y * c.y + c.z * c.z) + r;
        return Double.isFinite(reach) ? (float) reach : 6.0f;
    }

    // The living dragon and its remains share the same immutable geometry for
    // one resource reload. The hand-off must not rebuild all the quad batches.
    private static final class DragonMeshes {
        private ItemStackRenderState[] cachedParts;
        private ItemStackRenderState cachedLids;
        private ItemStackRenderState[] cachedHorns;
        private BakedLayer[] cachedBatch;
        private float[] cachedReach;
        private DragonPalette pack, rendered;

        private MeshBake pending;

        private ItemStackRenderState[] resolveParts(ItemModelResolver items, Entity context, int budget) {
            if (pack == null)
                pack = packPalette();
            DragonPalette selected = preference.resolve(pack);
            if (cachedParts != null && rendered == selected)
                return cachedParts;
            if (pending == null || pending.palette != selected)
                pending = new MeshBake(selected);
            if (!pending.advance(items, context, budget))
                return null;
            cachedParts = pending.parts;
            cachedLids = pending.lids;
            cachedHorns = pending.horns;
            cachedReach = pending.reach;
            cachedBatch = pending.finish();
            rendered = selected;
            activeJade = selected == DragonPalette.JADE;
            pending = null;
            return cachedParts;
        }
    }

    private static java.lang.ref.WeakReference<Portrait<?>> current = new java.lang.ref.WeakReference<>(null);

    // flight.bin is immutable, independent of the world and render resources.
    // Only its decode runs in the background. Model baking stays on the client.
    private static final class RigLoad {
        static final java.util.concurrent.CompletableFuture<Integer> PARTS =
                java.util.concurrent.CompletableFuture.supplyAsync(() -> Flight.PARTS);
    }

    static void prepareDragon(Entity context) {
        if (!RigLoad.PARTS.isDone())
            return;
        var renderer = current.get();
        if (renderer != null)
            renderer.meshes.resolveParts(renderer.items, context, 4);
    }

    static final class Portrait<T extends Entity> extends EntityRenderer<T, Frame> {
        private static final Map<EntityRendererProvider.Context, DragonMeshes> CACHE = new java.util.WeakHashMap<>();
        private final DragonMeshes meshes;
        private final ItemModelResolver items;
        private final float[] bMinX = new float[CULL_BUCKETS], bMinY = new float[CULL_BUCKETS], bMinZ = new float[CULL_BUCKETS];
        private final float[] bMaxX = new float[CULL_BUCKETS], bMaxY = new float[CULL_BUCKETS], bMaxZ = new float[CULL_BUCKETS];

        Portrait(EntityRendererProvider.Context c) {
            super(c);
            items = c.getItemModelResolver();
            meshes = CACHE.computeIfAbsent(c, ignored -> new DragonMeshes());
            current = new java.lang.ref.WeakReference<>(this);
        }

        @Override
        public Frame createRenderState() {
            return new Frame();
        }

        @Override
        protected AABB getBoundingBoxForCulling(T entity, float tick) {
            if (entity instanceof DragonRemains body && body.markerOnly)
                return entity.getBoundingBox().inflate(2);
            float size = entity instanceof WhiteDragon d ? d.bodyScale() : Flight.ASCENDED;
            return entity.getBoundingBox().inflate(31 * Flight.SIZE * size);
        }

        @Override
        public void extractRenderState(T entity, Frame f, float tick) {
            super.extractRenderState(entity, f, tick);
            f.whiskerFlex = 0;
            f.arrival = -1;
            f.closeView = false;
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
                float t = (float) Presentation.smooth((dragon.deathTime + tick - Presentation.REST_TICK) / 45.);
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
            f.fx = f.arrival >= 0 && (f.arrival < 238 || f.arrival > 263) ? null : FrostArt.cue(dragon, tick, rf.smoothYaw(), rf.smoothClock(), f.ox, f.oy, f.oz, f.spine,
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
                f.lid = Math.max(f.lid, (float) Presentation.smooth((f.fx.aftermath().fade() - .045) / .105));
            if (f.lid > .015f)
                Flight.lidTransform(f.lid, f.lidTransform);
        }

        @Override
        public void submit(Frame f, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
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
                    boolean resident = Rig.ENABLED && !Rig.failed && !shadowPass && CULL_SOLIDS
                            && overlay == OverlayTexture.NO_OVERLAY && f.arrival <= 0
                            && IrisCompat.isShaderPackInUse();
                    for (BakedLayer layer : f.batch) {
                        int[] indices = shadowPass ? layer.shadow : layer.main;
                        if (indices.length == 0)
                            continue;
                        PartQuads lidPq = layer.parts[Flight.PARTS];
                        Rig rig = resident ? new Rig(layer.type) : null;
                        SubmitNodeCollector.CustomGeometryRenderer body = (basePose, out) -> {
                            Quaternionf rotation = new Quaternionf();
                            PoseStack.Pose partPose = new PoseStack.Pose();
                            Matrix4f inverse = CULL_SOLIDS && !shadowPass ? new Matrix4f() : null;
                            RigidBatch batch = new RigidBatch();
                            QuadInstance qi = new QuadInstance();
                            qi.setOverlayCoords(overlay);
                            org.joml.Vector3f[] silkScratch = null;
                            for (int i : indices) {
                                if (!shadowPass && !drawPart(i, visible, false, farOrnaments))
                                    continue;
                                PartQuads pq = layer.parts[i];
                                if (pq == null && i != Flight.HEAD)
                                    continue;
                                if (shadowPass && i == Flight.segment[0]) {
                                    BodyShadow.LOCAL.get().emit(f, basePose, out, pq.quads[0]);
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
                                    PoseStack.Pose lidPose = new PoseStack.Pose();
                                    lidPose.set(partPose);
                                    lidPose.mulPose(f.lidTransform);
                                    lidPose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                                    if (lidPq.localTransform != null)
                                        lidPose.mulPose(lidPq.localTransform);
                                    for (BakedQuad q : lidPq.quads)
                                        out.putBakedQuad(lidPose, q, qi);
                                }
                                if (pq != null && pq.silk != null && f.spine.silk() != null) {
                                    if (silkScratch == null) {
                                        silkScratch = new org.joml.Vector3f[6];
                                        for (int j = 0; j < silkScratch.length; j++)
                                            silkScratch[j] = new org.joml.Vector3f();
                                    }
                                    pq.emitSilk(i, f.spine.silk(), partPose, out, qi, inverse, silkScratch);
                                    continue;
                                }
                                partPose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                                if (i == Flight.HEAD) {
                                    for (int side = 0; side < 2; side++) {
                                        PartQuads branch = layer.parts[Flight.PARTS + 1 + side];
                                        if (branch == null || (f.severed & (1 << side)) != 0)
                                            continue;
                                        PoseStack.Pose joint = partPose;
                                        if (branch.localTransform != null) {
                                            joint = new PoseStack.Pose();
                                            joint.set(partPose);
                                            joint.mulPose(branch.localTransform);
                                        }
                                        branch.emit(joint, out, qi, inverse, batch, 0);
                                    }
                                }
                                if (pq != null) {
                                    if (pq.localTransform != null)
                                        partPose.mulPose(pq.localTransform);
                                    if (rig == null || pq.areas == null || !rig.add(pq, partPose, qi, f.bodyLight, batch))
                                        pq.emit(partPose, out, qi, inverse, batch, (float)pixelsPerBlock);
                                }
                            }
                        };
                        if (rig != null)
                            rig.body = body;
                        collector.submitCustomGeometry(pose, layer.type, rig == null ? body : rig);
                    }
                } else {
                    Quaternionf rotation = new Quaternionf();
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
}
