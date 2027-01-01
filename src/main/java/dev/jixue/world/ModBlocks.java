package dev.jixue.world;

import dev.jixue.Jixue;
import dev.jixue.content.Advancements;
import dev.jixue.entity.WhiteDragon;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Interactive blocks and block entities for the Cloudsea Sanctum and White Dragon boss loop:
 * - {@link #FROST_ALTAR}: multi-stage summoning ritual + per-altar trial record board
 * - {@link #STORM_PYLON}: lightning-chargeable obelisk forming Locking Lightning Tethers
 * - {@link #DRAGON_TROPHY}: animated celestial astrolabe & pearl trophy earned in endgame
 */
public final class ModBlocks {
    public static final BooleanProperty BLESSED = BooleanProperty.create("blessed");
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    static final Block JADE_SEAL = registerBlock("jade_seal", Blocks.CHISELED_TUFF_BRICKS,
            props -> new Block(props.noLootTable().strength(3, 120).lightLevel(s -> s.getValue(LIT) ? 9 : 0)) {
                {
                    registerDefaultState(stateDefinition.any().setValue(LIT, false));
                }

                @Override
                protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
                    builder.add(LIT);
                }
            });
    static final Block BROKEN_STELE = registerBlock("broken_stele", Blocks.POLISHED_TUFF,
            props -> new Block(props.noLootTable().noOcclusion().strength(3, 120)) {
                private final VoxelShape profile = Shapes.or(box(0,0,0,16,6,16), box(0,6,0,12,9,16),
                        box(0,9,0,9,12,16), box(0,12,0,5,15,16));

                @Override
                protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
                    return profile;
                }
            });

    public static final Block WIND_EYE = registerBlock("wind_eye", Blocks.SEA_LANTERN,
            props -> new WindEye(props.noLootTable().strength(6, 1200)));

    // A scheduled tick survives a chunk unload. No item, drops, water or movable permanent walls.
    public static final Block RIME_BANK = registerBlock("rime_bank", Blocks.BRITTLE_ICE,
            props -> new RimeBankBlock(props.noLootTable().strength(1.5F, 100.0F)
                    .pushReaction(PushReaction.POPPED)));

    // Declaration order is the carving index used by RuinLayout and the ruin_blocks tag.
    enum Ruin {
        STONE, ASHLAR, TILE, COPPER, GOLD, IVORY, KEY_FRET, TIMBER,
        SEAL, SILK, LANTERN, MASK, SLATE, SNOW_STONE, IRON, STUD;

        final String path = "ruin_" + name().toLowerCase(Locale.ROOT);

        // Layout generation can load the enum without bootstrapping the block registry.
        private Block register() {
            Block base = switch (this) {
                case STONE, TILE -> Blocks.DEEPSLATE_TILES;
                case ASHLAR -> Blocks.STONE_BRICKS;
                case COPPER -> Blocks.CUT_COPPER.waxed().oxidized();
                case GOLD, STUD -> Blocks.GOLD_BLOCK;
                case IVORY -> Blocks.SMOOTH_QUARTZ;
                case KEY_FRET, SEAL, MASK -> Blocks.CHISELED_DEEPSLATE;
                case TIMBER -> Blocks.DARK_OAK_PLANKS;
                case SILK -> Blocks.WOOL.red();
                case LANTERN -> Blocks.SHROOMLIGHT;
                case SLATE -> Blocks.POLISHED_DEEPSLATE;
                case SNOW_STONE -> Blocks.SNOW_BLOCK;
                case IRON -> Blocks.IRON_BLOCK;
            };
            return registerBlock(path, base, props -> switch (this) {
                case SEAL -> new RuinSealBlock(props.lightLevel(s -> 15));
                case LANTERN -> new RuinBlock(props.lightLevel(s -> 13));
                case STUD -> new RuinBlock(props.lightLevel(s -> 10));
                default -> new RuinBlock(props);
            });
        }
    }

    private static final Block[] RUIN_BLOCKS = Arrays.stream(Ruin.values()).map(Ruin::register).toArray(Block[]::new);
    public static final Block RUIN_SEAL = ruinBlock(Ruin.SEAL.ordinal());
    public static final Block RUIN_MASK = ruinBlock(Ruin.MASK.ordinal());

    static Block ruinBlock(int carving) {
        return RUIN_BLOCKS[carving];
    }

    static BlockState ruinState(int carving) {
        return ruinBlock(carving).defaultBlockState();
    }

    public static boolean isRuinBlock(BlockState state) {
        return state.getBlock() instanceof RuinBlock;
    }

    public static final Block FROST_ALTAR = registerBlock("frost_altar", Blocks.DEEPSLATE_BRICKS,
            props -> new FrostAltarBlock(props.strength(12.0F, 1200.0F)
                    .lightLevel(s -> s.getValue(LIT) || s.getValue(BLESSED) ? 15 : 0)));

    public static final Block STORM_PYLON = registerBlock("storm_pylon", Blocks.AMETHYST_BLOCK,
            props -> new StormPylonBlock(props.strength(6.0F, 36.0F)
                    .lightLevel(s -> s.getValue(LIT) ? 15 : 0)));

    public static final Block DRAGON_TROPHY = registerBlock("dragon_trophy", Blocks.AMETHYST_BLOCK,
            props -> new DragonTrophyBlock(props.strength(3.0F, 1200.0F)
                    .lightLevel(s -> s.getValue(BLESSED) ? 15 : 12)));

    // Block entity types create intrusive holders and must wait for their own registry event.
    public static BlockEntityType<AltarEntity> ALTAR_ENTITY;
    public static BlockEntityType<PylonEntity> PYLON_ENTITY;
    public static BlockEntityType<TrophyEntity> TROPHY_ENTITY;

    private ModBlocks() {
    }

    public static void bootstrap() {}

    public static void registerItems() {
        registerItem(FROST_ALTAR, Rarity.EPIC);
        registerItem(STORM_PYLON, Rarity.RARE);
        registerItem(DRAGON_TROPHY, Rarity.EPIC);
    }

    public static void registerBlockEntities() {
        ALTAR_ENTITY = registerEntity(FROST_ALTAR, AltarEntity::new);
        PYLON_ENTITY = registerEntity(STORM_PYLON, PylonEntity::new);
        TROPHY_ENTITY = registerEntity(DRAGON_TROPHY, TrophyEntity::new);
    }

    private static Block registerBlock(String name, Block base, Function<BlockBehaviour.Properties, Block> ctor) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Jixue.id(name));
        return Registry.register(BuiltInRegistries.BLOCK, key,
                ctor.apply(BlockBehaviour.Properties.ofFullCopy(base).setId(key)));
    }

    private static void registerItem(Block block, Rarity rarity) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, BuiltInRegistries.BLOCK.getKey(block));
        Item.Properties props = new Item.Properties().setId(key).useBlockDescriptionPrefix().rarity(rarity);
        Registry.register(BuiltInRegistries.ITEM, key, new BlockItem(block, props));
    }

    private static <T extends BlockEntity> BlockEntityType<T> registerEntity(Block block,
            BlockEntityType.BlockEntitySupplier<T> factory) {
        return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, BuiltInRegistries.BLOCK.getKey(block),
                new BlockEntityType<>(factory, Set.of(block)));
    }

    private static final class RimeBankBlock extends net.minecraft.world.level.block.BrittleIceBlock {
        RimeBankBlock(Properties props) {
            super(props);
        }

        // Vanilla stepOn skips blocks with a pending tick. Ours always has one for expiry.
        // Sample pressure four times in 32 ticks, keeping vanilla eligibility, cracks and propagation.
        @Override
        public void stepOn(Level level, BlockPos pos, BlockState state, net.minecraft.world.entity.Entity entity) {
            if (level instanceof ServerLevel server && (server.getGameTime() & 7) == 0
                    && shouldEntityIncreaseCracking(entity, pos, server) && slightlyMelt(state, server, pos))
                propagateMelting(server, pos, server.getRandom());
        }

        @Override
        protected void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource rng) {
            level.removeBlock(pos, false);
        }
    }

    private static class RuinBlock extends Block {
        RuinBlock(Properties props) {
            super(props.noLootTable().strength(2.5F, 120.0F).pushReaction(PushReaction.IMMOVEABLE));
        }
    }

    private static final class RuinSealBlock extends RuinBlock {
        RuinSealBlock(Properties props) {
            super(props);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                Player player, BlockHitResult hit) {
            if (level instanceof ServerLevel server && player instanceof ServerPlayer sp && !sp.isSpectator()) {
                WhiteDragon dragon = Jixue.find(server, Vec3.atCenterOf(pos));
                if (dragon != null)
                    dragon.invokeSeal(server, pos, sp);
            }
            return InteractionResult.SUCCESS;
        }
    }

    public static List<PylonEntity> nearbyPylons(ServerLevel level, Vec3 center, double radius) {
        return PylonIndex.nearbyPylons(level, center, radius);
    }

    public static List<PylonEntity> chargedPylons(ServerLevel level, Vec3 center, double radius) {
        return PylonIndex.chargedPylons(level, center, radius);
    }

    public static void farewell(ServerPlayer player, BlockPos center) {
        ServerLevel level = player.level();
        Advancements.grant(player, "farewell_cloud");
        player.sendOverlayMessage(Component.translatable("combat.jixue.farewell"));
        int cx = center.getX() >> 4, cz = center.getZ() >> 4;
        for (int x = cx - 3; x <= cx + 3; x++)
            for (int z = cz - 3; z <= cz + 3; z++) {
                var chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null)
                    continue;
                for (BlockPos pos : chunk.getBlockEntitiesPos()) {
                    if (!pos.closerThan(center, 48))
                        continue;
                    BlockState state = level.getBlockState(pos);
                    if (state.is(FROST_ALTAR) || state.is(DRAGON_TROPHY)) {
                        level.setBlock(pos, state.setValue(BLESSED, true), 3);
                        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + .5, pos.getY() + 1.5,
                                pos.getZ() + .5, 30, .6, .45, .6, .065);
                    }
                }
            }
    }
}
