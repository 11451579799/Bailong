package dev.jixue;

import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraft.network.chat.Component;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.item.*;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.phys.AABB;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class JixueClient implements ClientModInitializer {
    private static boolean open;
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
            source.sendError(Component.literal("无法更新白龙配色，请检查 " + SKIN_FILE + " 和 palette 设置。"));
            return 0;
        }
        var current = preference.resolve(packPalette());
        activeJade = current == DragonPalette.JADE;
        source.sendFeedback(Component.literal("霁雪  ·  " + current.title +
                (preference == DragonPalette.AUTO ? "（跟随资源包）" : "（本地指定）")));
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
        try {
            if (Files.notExists(SKIN_FILE))
                DragonPalette.AUTO.save(SKIN_FILE);
            preference = DragonPalette.load(SKIN_FILE);
        } catch (IOException | IllegalArgumentException e) {
            System.getLogger("jixue").log(System.Logger.Level.WARNING, "Using auto for " + SKIN_FILE, e);
        }
        renderer(ModEntities.DRAGON, Portrait::new);
        renderer(ModEntities.MAIDEN, NoopRenderer::new);
        renderer(ModEntities.PART, NoopRenderer::new);
        renderer(ModEntities.SKY_PEARL, ctx -> new JixueRenderers.OrbRenderer<>(ctx, false));
        renderer(ModEntities.STORM_WISP, ctx -> new JixueRenderers.OrbRenderer<>(ctx, true));
        blockRenderer(ModBlocks.ALTAR_ENTITY, JixueRenderers.AltarRenderer::new);
        blockRenderer(ModBlocks.PYLON_ENTITY, JixueRenderers.PylonRenderer::new);
        blockRenderer(ModBlocks.TROPHY_ENTITY, JixueRenderers.TrophyRenderer::new);
        ClientCommandRegistrationCallback.EVENT.register((d, registry) -> d.register(
                ClientCommands.literal("jixueai").executes(c -> {
                    open = true;
                    return 1;
                })));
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
            if (stack.is(ModItems.SEAL)) {
                lines.add(Component.literal("§7寒玉刻星，叩之云开。"));
                lines.add(Component.literal("§3于霜天祭坛或开阔地右键唤起白龙降世。"));
            } else if (stack.is(ModItems.HEART)) {
                lines.add(Component.literal("§7白龙遗魄所凝，犹存霜雷余温。"));
                lines.add(Component.literal("§b与独立模组「霁雪」同装时，右键可召龙娘。"));
            } else if (stack.is(ModItems.ECLIPSE_EDICT)) {
                lines.add(Component.literal("§7紫金天劫敕令，唯伏龙者可启。"));
                lines.add(Component.literal("§d对霜天祭坛右键，唤醒「天劫真龙」。"));
            } else if (stack.is(ModItems.ASTROLABE)) {
                lines.add(Component.literal("§7观星测脉，循霜赴阙。"));
                lines.add(Component.literal("§3右键放出星芒，指引最近的「云海霜天台」。"));
            } else if (stack.is(ModItems.FROST_SCALE)) {
                lines.add(Component.literal("§7白龙逆鳞寒片，锻造霜雷神兵之基。"));
            } else if (stack.is(ModItems.THUNDER_HORN)) {
                lines.add(Component.literal("§7古龙天雷玉角，踏鳞断角可额外斩落。"));
            } else if (stack.is(ModItems.CLOUD_CLEAVER)) {
                lines.add(Component.literal("§7潜行+右键切换 §b太刀 §7⇄ §d七格龙脊雷鞭 §7并触发变形斩。"));
                lines.add(Component.literal("§3太刀叠寒霜印记+缩地斩 · 雷鞭大范围连锁引爆霜雷。"));
            } else if (stack.is(ModItems.SKY_PEARL)) {
                lines.add(Component.literal("§7短按右键掷出悬空龙珠：§e刀箭击中即折射三道追踪雷链！"));
                lines.add(Component.literal("§3长按右键唤起上升气流柱，借风升空十格。"));
            } else if (stack.is(ModItems.MIRROR_AEGIS)) {
                lines.add(Component.literal("§7抬镜 10 刻内精准照返：寸劲定身并积蓄雷能。"));
                lines.add(Component.literal("§6满蓄潜行右键释放「镜界返照」 · 滞空雷返威力倍增。"));
            } else if (stack.is(ModBlocks.FROST_ALTAR.asItem())) {
                lines.add(Component.literal("§7供奉唤龙玉/天劫玉简的霜天祭坛，铭刻试炼战绩。"));
            } else if (stack.is(ModBlocks.STORM_PYLON.asItem())) {
                lines.add(Component.literal("§7引白龙落雷劈中以充能，双碑之间拉起「锁龙雷链」。"));
            } else if (stack.is(ModBlocks.DRAGON_TROPHY.asItem())) {
                lines.add(Component.literal("§6天劫真龙讨伐印记，置地呈现星盘浮珠奇景。"));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            BossHud.tick(client);
            if (open) {
                open = false;
                client.gui.setScreen(new PlanScreen());
            }
        });
    }

    private static final int FULL_BRIGHT = 0x00F000F0;

    static int celestialLight(int packedLight, int minSky, int minBlock) {
        int block = Math.max((packedLight >> 4) & 0xF, minBlock);
        int sky = Math.max((packedLight >> 20) & 0xF, minSky);
        return (sky << 20) | (block << 4);
    }

    static final class Frame extends EntityRenderState {
        Flight.Pose spine;
        Bounds[] bounds;
        ItemStackRenderState[] parts;
        ItemStackRenderState lids;
        float lid, fade, ox, oy, oz, pearlScale;
        int bodyLight, headLight;
        boolean hurt;
        FrostArt.Cue fx;
    }

    // Baked model extents are already relative to the item origin. Cache a sphere
    // enclosing each rigid part, so rolling the dragon cannot clip fins at the edge.
    private record Bounds(float x, float y, float z, double radius) {
        static Bounds of(ItemStackRenderState part) {
            AABB b = part.getModelBoundingBox();
            var c = b.getCenter().scale(Flight.ITEM_SCALE);
            double dx = b.getXsize(), dy = b.getYsize(), dz = b.getZsize();
            double r = Math.sqrt(dx * dx + dy * dy + dz * dz) * (.5 * Flight.ITEM_SCALE) + .35;
            return new Bounds((float) c.x, (float) c.y, (float) c.z, r);
        }

        boolean visible(Frame f, CameraRenderState camera, int i, org.joml.Vector3f scratch) {
            if (camera.cullFrustum == null || i == Flight.HEAD || i == Flight.PEARL || !Double.isFinite(radius))
                return true;
            scratch.set(x, y, z).rotate(f.spine.r()[i]).add(f.spine.p()[i]).mul(f.fade);
            double cx = f.x + f.ox + scratch.x, cy = f.y + f.oy + Flight.RENDER_Y_OFFSET + scratch.y;
            double cz = f.z + f.oz + scratch.z;
            return camera.cullFrustum.isVisible(new AABB(cx - radius, cy - radius, cz - radius,
                    cx + radius, cy + radius, cz + radius));
        }
    }

    static final class Portrait extends EntityRenderer<WhiteDragon, Frame> {
        private final ItemModelResolver items;
        // The renderer is re-created on resource reload. Share only the immutable
        // submeshes. Light, damage overlay and transforms remain per draw.
        private ItemStackRenderState[] cachedParts;
        private ItemStackRenderState cachedLids;
        private Bounds[] cachedBounds;
        private DragonPalette pack, rendered;

        private ItemStackRenderState[] resolveParts(WhiteDragon dragon) {
            if (pack == null)
                pack = packPalette();
            DragonPalette selected = preference.resolve(pack);
            if (cachedParts != null && rendered == selected)
                return cachedParts;
            var parts = new ItemStackRenderState[Flight.PARTS];
            var skin = new ItemStack(Items.PAPER);
            String suffix = selected == DragonPalette.JADE ? "_jade" : "";
            skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_parts" + suffix));
            for (int i = 0; i < parts.length; i++) {
                skin.set(DataComponents.CUSTOM_MODEL_DATA,
                        new CustomModelData(List.of((float) i), List.of(), List.of(), List.of()));
                parts[i] = new ItemStackRenderState();
                items.updateForNonLiving(parts[i], skin, ItemDisplayContext.NONE, dragon);
            }
            skin.set(DataComponents.ITEM_MODEL, Jixue.id("dragon_lids" + suffix));
            cachedLids = new ItemStackRenderState();
            items.updateForNonLiving(cachedLids, skin, ItemDisplayContext.NONE, dragon);
            rendered = selected;
            activeJade = selected == DragonPalette.JADE;
            cachedBounds = new Bounds[parts.length];
            for (int i = 0; i < parts.length; i++)
                cachedBounds[i] = Bounds.of(parts[i]);
            cachedParts = parts;
            return parts;
        }

        Portrait(EntityRendererProvider.Context c) {
            super(c);
            items = c.getItemModelResolver();
        }

        @Override
        public Frame createRenderState() {
            return new Frame();
        }

        @Override
        protected AABB getBoundingBoxForCulling(WhiteDragon dragon, float tick) {
            return dragon.getBoundingBox().inflate(29 * Flight.SIZE);
        }

        @Override
        public void extractRenderState(WhiteDragon dragon, Frame f, float tick) {
            super.extractRenderState(dragon, f, tick);
            f.parts = resolveParts(dragon);
            f.bounds = cachedBounds;
            if (dragon.flight == null)
                dragon.flight = new Flight();
            Flight.RenderFrame rf = dragon.flight.renderFrame(dragon, tick);
            f.spine = rf.pose();
            f.ox = rf.ox();
            f.oy = rf.oy();
            f.oz = rf.oz();
            f.lids = cachedLids;
            f.lid = dragon.flight.lid(tick);
            f.fx = FrostArt.cue(dragon, tick, rf.smoothYaw(), rf.smoothClock(), f.ox, f.oy, f.oz, f.spine,
                    rendered == DragonPalette.JADE);
            int phase = f.fx.tier();
            boolean surging = dragon.flash() > 0 || dragon.posture() == Flight.ROARING
                    || (dragon.casting() != 0 && dragon.clock() < 0);
            int minBlock = surging ? 13 : phase == 3 ? 10 : phase == 2 ? 8 : 7;
            f.bodyLight = celestialLight(f.lightCoords, 7, minBlock);
            f.headLight = celestialLight(f.lightCoords, 9, Math.max(minBlock + 2, 11));
            double pulse = Math.sin((dragon.tickCount + tick) * 0.14);
            f.pearlScale = 0.90f + 0.035f * (float) pulse + (surging ? 0.06f : 0f);
            f.hurt = dragon.hurtTime > 0;
            f.fade = dragon.deathTime > 0 ? Math.max(.01F, 1 - (dragon.deathTime + tick) / 20F) : 1;
        }

        @Override
        public void submit(Frame f, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
            pose.pushPose();
            pose.translate(f.ox, Flight.RENDER_Y_OFFSET + f.oy, f.oz);
            pose.scale(f.fade, f.fade, f.fade);
            int overlay = f.hurt ? OverlayTexture.pack(0, true) : OverlayTexture.NO_OVERLAY;
            if (f.spine != null) {
                var scratch = new org.joml.Vector3f();
                for (int i = 0; i < f.parts.length; i++) {
                    if (!f.bounds[i].visible(f, camera, i, scratch))
                        continue;
                    pose.pushPose();
                    var p = f.spine.p()[i];
                    pose.translate(p.x, p.y, p.z);
                    pose.rotate(f.spine.r()[i]);
                    if (i == Flight.PEARL) {
                        // Scale about the bead's centre so its orbit and lightning stay aligned.
                        var pivot = Flight.pearlPivot();
                        pose.translate(pivot.x, pivot.y, pivot.z);
                        pose.scale(f.pearlScale, f.pearlScale, f.pearlScale);
                        pose.translate(-pivot.x, -pivot.y, -pivot.z);
                    }
                    int partLight = i == Flight.PEARL ? FULL_BRIGHT : i == Flight.HEAD ? f.headLight : f.bodyLight;
                    if (i == Flight.HEAD && f.lid > .015f) {
                        var down = Flight.lidShift(f.lid);
                        pose.pushPose();
                        pose.translate(down.x, down.y, down.z);
                        pose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                        f.lids.submit(pose, collector, partLight, overlay, f.outlineColor);
                        pose.popPose();
                    }
                    pose.scale(Flight.ITEM_SCALE, Flight.ITEM_SCALE, Flight.ITEM_SCALE);
                    f.parts[i].submit(pose, collector, partLight, overlay, f.outlineColor);
                    pose.popPose();
                }
            }
            pose.popPose();
            if (f.fx != null)
                FrostArt.submit(f.fx, pose, collector);
            super.submit(f, pose, collector, camera);
        }
    }
}
