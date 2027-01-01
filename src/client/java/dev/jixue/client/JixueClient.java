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
import net.minecraft.client.Minecraft;
import net.minecraft.client.core.registries.ClientRegistries;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.*;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterHudLayersEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.client.gui.VanillaHudLayers;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

@Mod(value = Jixue.MOD_ID, dist = Dist.CLIENT)
public final class JixueClient {
    private static final Path SKIN_FILE = FMLPaths.CONFIGDIR.get().resolve("jixue-dragon.json");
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

    private static int skin(CommandSourceStack source, DragonPalette choice, boolean reload) {
        try {
            if (reload)
                preference = DragonPalette.load(SKIN_FILE);
            if (choice != null) {
                choice.save(SKIN_FILE);
                preference = choice;
            }
        } catch (IOException | IllegalArgumentException e) {
            source.sendFailure(Component.translatable("tip.jixue.palette_error", SKIN_FILE.toString()));
            return 0;
        }
        var current = preference.resolve(packPalette());
        activeJade = current == DragonPalette.JADE;
        source.sendSuccess(() -> Component.translatable(preference == DragonPalette.AUTO ? "tip.jixue.pack" : "tip.jixue.override",
                Component.translatable(current.title)), false);
        return 1;
    }

    public JixueClient(IEventBus modBus) {
        modBus.addListener(JixueClient::registerRenderers);
        modBus.addListener(JixueClient::registerPayloads);
        modBus.addListener((RegisterHudLayersEvent event) ->
                event.registerAbove(VanillaHudLayers.BOSS_OVERLAY, Jixue.id("boss_hud"), BossHud::render));

        var bus = NeoForge.EVENT_BUS;
        bus.addListener(JixueClient::registerCommands);
        bus.addListener(JixueClient::tooltip);
        bus.addListener((ClientTickEvent.Post event) -> {
            DragonRig.Rig.sweep(false);
            BossHud.tick(Minecraft.getInstance());
        });
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            BossHud.disconnect();
            DragonRig.Rig.sweep(true);
        });
        bus.addListener((ClientStoppingEvent event) -> DragonRig.Rig.sweep(true));
        BossHud.init(bus);
        bus.addListener(StormHorizon::extract);
        bus.addListener(StormHorizon::submit);

        try {
            if (Files.notExists(SKIN_FILE))
                DragonPalette.AUTO.save(SKIN_FILE);
            preference = DragonPalette.load(SKIN_FILE);
        } catch (IOException | IllegalArgumentException e) {
            System.getLogger("jixue").log(System.Logger.Level.WARNING, "Using auto for " + SKIN_FILE, e);
        }
    }

    private static <T extends Entity> void renderer(RegisterEvent.RegisterHelper<EntityRendererProvider<?>> registry,
            EntityType<T> type, EntityRendererProvider<T> provider) {
        registry.register(BuiltInRegistries.ENTITY_TYPE.getKey(type), provider);
    }

    private static <T extends BlockEntity, S extends BlockEntityRenderState> void blockRenderer(
            RegisterEvent.RegisterHelper<BlockEntityRendererProvider<?, ?>> registry,
            BlockEntityType<T> type, BlockEntityRendererProvider<T, S> provider) {
        registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type), provider);
    }

    private static void registerRenderers(RegisterEvent event) {
        event.register(ClientRegistries.ENTITY_RENDERER, registry -> {
            renderer(registry, ModEntities.DRAGON, DragonRenderer<WhiteDragon>::new);
            renderer(registry, ModEntities.REMAINS, DragonRenderer<DragonRemains>::new);
            renderer(registry, ModEntities.PART, NoopRenderer::new);
            renderer(registry, ModEntities.STORM_EYE, NoopRenderer::new);
            renderer(registry, ModEntities.SKY_PEARL, ctx -> new JixueRenderers.OrbRenderer<>(ctx, false));
            renderer(registry, ModEntities.SENTINEL, JixueRenderers.SentinelRenderer::new);
            renderer(registry, ModEntities.STORM_WISP, ctx -> new JixueRenderers.OrbRenderer<>(ctx, true));
        });
        event.register(ClientRegistries.BLOCK_ENTITY_RENDERER, registry -> {
            blockRenderer(registry, ModBlocks.ALTAR_ENTITY, JixueRenderers.AltarRenderer::new);
            blockRenderer(registry, ModBlocks.PYLON_ENTITY, JixueRenderers.PylonRenderer::new);
            blockRenderer(registry, ModBlocks.TROPHY_ENTITY, JixueRenderers.TrophyRenderer::new);
        });
    }

    private static void registerCommands(RegisterClientCommandsEvent event) {
        var command = Commands.literal("jixueskin").executes(c -> skin(c.getSource(), null, false))
                .then(Commands.literal("reload").executes(c -> skin(c.getSource(), null, true)));
        for (var palette : DragonPalette.values()) {
            command.then(Commands.literal(palette.key()).executes(c -> skin(c.getSource(), palette, false)));
        }
        event.getDispatcher().register(command);
    }

    private static void registerPayloads(RegisterClientPayloadHandlersEvent event) {
        event.register(CombatFrame.TYPE, (frame, context) -> {
            if (context.player().level().getEntity(frame.entity()) instanceof WhiteDragon dragon)
                DragonRenderer.receive(dragon, frame);
        });
        event.register(FrostPattern.TYPE, (pattern, context) -> {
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
        event.register(StormSignal.TYPE, (signal, ctx) ->
                BossAtmosphere.locate(signal.center(), ctx.player()));
        event.register(RideSignal.TYPE, (signal, ctx) ->
                CameraImpulse.mount(signal.active()));
        event.register(LightningBeam.TYPE, (beam, context) -> {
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
    }

    private static void tooltip(ItemTooltipEvent event) {
        var stack = event.getItemStack();
        var lines = event.getToolTip();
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
    }
}
