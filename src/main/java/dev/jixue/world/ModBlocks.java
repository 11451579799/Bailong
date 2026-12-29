package dev.jixue.world;

import dev.jixue.Jixue;
import dev.jixue.content.Advancements;
import dev.jixue.entity.WhiteDragon;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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

    static final Block JADE_SEAL = registerTechnicalBlock("jade_seal", Blocks.CHISELED_TUFF_BRICKS,
            props -> new Block(props.noLootTable().strength(3, 120).lightLevel(s -> s.getValue(LIT) ? 9 : 0)) {
                {
                    registerDefaultState(stateDefinition.any().setValue(LIT, false));
                }

                @Override
                protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
                    builder.add(LIT);
                }
            });
    static final Block BROKEN_STELE = registerTechnicalBlock("broken_stele", Blocks.POLISHED_TUFF,
            props -> new Block(props.noLootTable().noOcclusion().strength(3, 120)) {
                private final VoxelShape profile = Shapes.or(box(0,0,0,16,6,16), box(0,6,0,12,9,16),
                        box(0,9,0,9,12,16), box(0,12,0,5,15,16));

                @Override
                protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
                    return profile;
                }
            });

    public static final Block WIND_EYE = registerTechnicalBlock("wind_eye", Blocks.SEA_LANTERN,
            props -> new WindEye(props.noLootTable().strength(6, 1200)));

    // A scheduled tick survives a chunk unload. No item, drops, water or movable permanent walls.
    public static final Block RIME_BANK = registerTechnicalBlock("rime_bank", Blocks.BRITTLE_ICE,
            props -> new RimeBankBlock(props.noLootTable().strength(1.5F, 100.0F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.POPPED)));

    static final Block RUIN_STONE = registerRuinBlock("ruin_stone", Blocks.DEEPSLATE_TILES, 0);
    static final Block RUIN_ASHLAR = registerRuinBlock("ruin_ashlar", Blocks.STONE_BRICKS, 0);
    static final Block RUIN_TILE = registerRuinBlock("ruin_tile", Blocks.DEEPSLATE_TILES, 0);
    static final Block RUIN_COPPER = registerRuinBlock("ruin_copper", Blocks.CUT_COPPER.waxed().oxidized(), 0);
    static final Block RUIN_GOLD = registerRuinBlock("ruin_gold", Blocks.GOLD_BLOCK, 0);
    static final Block RUIN_IVORY = registerRuinBlock("ruin_ivory", Blocks.SMOOTH_QUARTZ, 0);
    static final Block RUIN_KEY_FRET = registerRuinBlock("ruin_key_fret", Blocks.CHISELED_DEEPSLATE, 0);
    static final Block RUIN_TIMBER = registerRuinBlock("ruin_timber", Blocks.DARK_OAK_PLANKS, 0);
    public static final Block RUIN_SEAL = registerTechnicalBlock("ruin_seal", Blocks.CHISELED_DEEPSLATE,
            props -> new RuinSealBlock(props.noLootTable().strength(2.5F, 120.0F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE)
                    .lightLevel(s -> 15)));
    static final Block RUIN_SILK = registerRuinBlock("ruin_silk", Blocks.WOOL.red(), 0);
    static final Block RUIN_LANTERN = registerRuinBlock("ruin_lantern", Blocks.SHROOMLIGHT, 13);
    public static final Block RUIN_MASK = registerRuinBlock("ruin_mask", Blocks.CHISELED_DEEPSLATE, 0);
    static final Block RUIN_SLATE = registerRuinBlock("ruin_slate", Blocks.POLISHED_DEEPSLATE, 0);
    static final Block RUIN_SNOW_STONE = registerRuinBlock("ruin_snow_stone", Blocks.SNOW_BLOCK, 0);
    static final Block RUIN_IRON = registerRuinBlock("ruin_iron", Blocks.IRON_BLOCK, 0);
    static final Block RUIN_STUD = registerRuinBlock("ruin_stud", Blocks.GOLD_BLOCK, 10);

    private static final Block[] RUIN_BLOCKS = {
            RUIN_STONE, RUIN_ASHLAR, RUIN_TILE, RUIN_COPPER,
            RUIN_GOLD, RUIN_IVORY, RUIN_KEY_FRET, RUIN_TIMBER,
            RUIN_SEAL, RUIN_SILK, RUIN_LANTERN, RUIN_MASK,
            RUIN_SLATE, RUIN_SNOW_STONE, RUIN_IRON, RUIN_STUD
    };
    private static final Set<Block> RUIN_BLOCK_SET = Set.of(RUIN_BLOCKS);

    static Block ruinBlock(int carving) {
        return RUIN_BLOCKS[carving];
    }

    static BlockState ruinState(int carving) {
        return RUIN_BLOCKS[carving].defaultBlockState();
    }

    public static boolean isRuinBlock(BlockState state) {
        return RUIN_BLOCK_SET.contains(state.getBlock());
    }

    public static final Block FROST_ALTAR = registerBlock("frost_altar", Blocks.DEEPSLATE_BRICKS,
            props -> new FrostAltarBlock(props.strength(12.0F, 1200.0F)
                    .lightLevel(s -> s.getValue(LIT) || s.getValue(BLESSED) ? 15 : 0)),
            Rarity.EPIC);

    public static final Block STORM_PYLON = registerBlock("storm_pylon", Blocks.AMETHYST_BLOCK,
            props -> new StormPylonBlock(props.strength(6.0F, 36.0F)
                    .lightLevel(s -> s.getValue(LIT) ? 15 : 0)),
            Rarity.RARE);

    public static final Block DRAGON_TROPHY = registerBlock("dragon_trophy", Blocks.AMETHYST_BLOCK,
            props -> new DragonTrophyBlock(props.strength(3.0F, 1200.0F)
                    .lightLevel(s -> s.getValue(BLESSED) ? 15 : 12)),
            Rarity.EPIC);

    public static final BlockEntityType<AltarEntity> ALTAR_ENTITY = registerBE("frost_altar",
            new BlockEntityType<>(AltarEntity::new, Set.of(FROST_ALTAR)));
    public static final BlockEntityType<PylonEntity> PYLON_ENTITY = registerBE("storm_pylon",
            new BlockEntityType<>(PylonEntity::new, Set.of(STORM_PYLON)));
    public static final BlockEntityType<TrophyEntity> TROPHY_ENTITY = registerBE("dragon_trophy",
            new BlockEntityType<>(TrophyEntity::new, Set.of(DRAGON_TROPHY)));

    private ModBlocks() {
    }

    public static void bootstrap() {
        // Ensures static initializers register all blocks, items, and block entity types.
    }

    private static Block registerRuinBlock(String name, Block baseSoundCopy, int light) {
        return registerTechnicalBlock(name, baseSoundCopy, props -> {
            BlockBehaviour.Properties p = props.noLootTable().strength(2.5F, 120.0F)
                    .pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE);
            if (light > 0)
                p = p.lightLevel(s -> light);
            return new Block(p);
        });
    }

    private static Block registerTechnicalBlock(String name, Block baseSoundCopy,
            java.util.function.Function<BlockBehaviour.Properties, Block> ctor) {
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, Jixue.id(name));
        return Registry.register(BuiltInRegistries.BLOCK, key,
                ctor.apply(BlockBehaviour.Properties.ofFullCopy(baseSoundCopy).setId(key)));
    }

    private static Block registerBlock(String name, Block baseSoundCopy,
            java.util.function.Function<BlockBehaviour.Properties, Block> ctor, Rarity rarity) {
        Identifier id = Jixue.id(name);
        ResourceKey<Block> bKey = ResourceKey.create(Registries.BLOCK, id);
        Block block = Registry.register(BuiltInRegistries.BLOCK, bKey,
                ctor.apply(BlockBehaviour.Properties.ofFullCopy(baseSoundCopy).setId(bKey)));
        ResourceKey<Item> iKey = ResourceKey.create(Registries.ITEM, id);
        Item.Properties iProps = new Item.Properties().setId(iKey).useBlockDescriptionPrefix().rarity(rarity);
        Registry.register(BuiltInRegistries.ITEM, iKey, new BlockItem(block, iProps));
        return block;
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

    private static final class RuinSealBlock extends Block {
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

    private static <T extends BlockEntity> BlockEntityType<T> registerBE(String name, BlockEntityType<T> type) {
        return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Jixue.id(name), type);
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
