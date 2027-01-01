package dev.jixue.preview;

import dev.jixue.Jixue;
import dev.jixue.content.ModEntities;
import dev.jixue.world.AltarEntity;
import dev.jixue.world.ModBlocks;
import java.util.function.Consumer;
import net.minecraft.commands.ParseContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Exercise the packaged mod on a physical server, where client classes are unavailable. */
@Mod(value = "jixue_studio", dist = Dist.DEDICATED_SERVER)
public final class ServerTrial {
    private static final Identifier BOSS = Identifier.fromNamespaceAndPath("jixue_studio", "boss");
    private static final ResourceKey<Consumer<GameTestHelper>> FUNCTION = ResourceKey.create(Registries.TEST_FUNCTION, BOSS);

    public ServerTrial(IEventBus bus) {
        bus.addListener((RegisterEvent event) ->
                event.register(Registries.TEST_FUNCTION, BOSS, () -> ServerTrial::checkBoss));
        bus.addListener((RegisterGameTestsEvent event) -> event.registerTest(BOSS,
                new FunctionGameTestInstance(FUNCTION, new TestData<>(event.registerEnvironment(BOSS),
                        Identifier.withDefaultNamespace("empty"), 40, 1, true))));
    }

    private static void checkBoss(GameTestHelper test) {
        var level = test.getLevel();
        var server = level.getServer();
        var command = server.getCommands().parseBox().parse("jixue boss",
                ParseContext.of(server.createCommandSourceStack())).getParseResults();
        test.assertTrue(!command.getReader().canRead() && command.getContext().getCommand() != null,
                "Missing /jixue boss");
        // minecraft:empty is one block wide. Only its own chunk is guaranteed to tick.
        BlockPos altar = BlockPos.ZERO;
        test.setBlock(altar, ModBlocks.FROST_ALTAR);
        test.getBlockEntity(altar, AltarEntity.class);
        var dragon = test.spawn(ModEntities.DRAGON, altar.above(4));
        test.succeedWhen(() -> {
            test.assertTrue(dragon.tickCount >= 3, "Dragon did not enter the server tick loop");
            test.assertTrue(Jixue.find(level, dragon.position()) == dragon, "Spawned dragon not found");
            dragon.discard();
        });
    }
}
