package dev.jixue.client;

import dev.jixue.Jixue;
import dev.jixue.combat.FrostPattern;
import dev.jixue.content.ModEntities;
import dev.jixue.content.ModItems;
import dev.jixue.entity.DragonRemains;
import dev.jixue.entity.StrikeEffects;
import dev.jixue.entity.WhiteDragon;
import dev.jixue.network.CombatFrame;
import dev.jixue.network.LightningBeam;
import dev.jixue.network.RideSignal;
import dev.jixue.network.StormSignal;
import dev.jixue.world.ModBlocks;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.BuiltInClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class JixueClient implements ClientModInitializer {
    private static final Path SKIN_FILE = FabricLoader.getInstance().getConfigDir().resolve("jixue-dragon.json");
    private static DragonPalette preference = DragonPalette.AUTO;
    private static volatile boolean activeJade = true;

    static boolean isJadeActive() {
        return activeJade;
    }

    static DragonPalette preference() {
        return preference;
    }

    static void setActiveJade(boolean jade) {
        activeJade = jade;
    }

    static DragonPalette packPalette() {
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
        ClientTickEvents.END_CLIENT_TICK.register(client -> DragonRig.Rig.sweep(false));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(() -> DragonRig.Rig.sweep(true)));
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> DragonRig.Rig.sweep(true));
        try {
            if (Files.notExists(SKIN_FILE))
                DragonPalette.AUTO.save(SKIN_FILE);
            preference = DragonPalette.load(SKIN_FILE);
        } catch (IOException | IllegalArgumentException e) {
            System.getLogger("jixue").log(System.Logger.Level.WARNING, "Using auto for " + SKIN_FILE, e);
        }
        renderer(ModEntities.DRAGON, DragonRenderer<WhiteDragon>::new);
        renderer(ModEntities.REMAINS, DragonRenderer<DragonRemains>::new);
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
                DragonRenderer.receive(dragon, frame);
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
            } else if (stack.is(ModItems.DISC) || stack.is(ModItems.DISC_HIFI)) {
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
}
