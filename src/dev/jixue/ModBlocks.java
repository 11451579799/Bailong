package dev.jixue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Interactive blocks and block entities for the Cloudsea Sanctum and White Dragon boss loop:
 * - {@link #FROST_ALTAR}: multi-stage summoning ritual + per-altar trial record board
 * - {@link #STORM_PYLON}: lightning-chargeable obelisk forming Locking Lightning Tethers
 * - {@link #DRAGON_TROPHY}: animated celestial astrolabe & pearl trophy earned in endgame
 */
public final class ModBlocks {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    private static final Map<Level, PylonIndex> LOADED_PYLONS = new WeakHashMap<>();

    // A scheduled tick survives a chunk unload. No item, drops, water or movable permanent walls.
    private static final ResourceKey<Block> ICE_KEY = ResourceKey.create(Registries.BLOCK, Jixue.id("rime_bank"));
    static final Block RIME_BANK = Registry.register(BuiltInRegistries.BLOCK, ICE_KEY,
            new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.PACKED_ICE).setId(ICE_KEY)
                    .noLootTable().strength(.18F).pushReaction(net.minecraft.world.level.material.PushReaction.POPPED)) {
                @Override
                protected void tick(BlockState state, ServerLevel level, BlockPos pos, net.minecraft.util.RandomSource rng) {
                    level.removeBlock(pos, false);
                }
            });

    // One ordinary terrain block. Its carving selects the masonry or a live lightning seal.
    static final net.minecraft.world.level.block.state.properties.IntegerProperty CARVING =
            net.minecraft.world.level.block.state.properties.IntegerProperty.create("carving", 0, 15);
    private static final ResourceKey<Block> RUIN_KEY = ResourceKey.create(Registries.BLOCK, Jixue.id("seal_masonry"));
    static final Block SEAL_MASONRY = Registry.register(BuiltInRegistries.BLOCK, RUIN_KEY,
            new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.DEEPSLATE_TILES).setId(RUIN_KEY)
                    .noLootTable().strength(2.5F, 120F).pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE)
                    .lightLevel(s -> switch (s.getValue(CARVING)) {
                        case RuinLayout.SEAL -> 15;
                        case RuinLayout.LAMP -> 13;
                        case RuinLayout.STUD -> 10;
                        default -> 0;
                    })) {
                @Override
                protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
                    builder.add(CARVING);
                }

                @Override
                protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                        Player player, BlockHitResult hit) {
                    if (state.getValue(CARVING) != RuinLayout.SEAL)
                        return InteractionResult.PASS;
                    if (level instanceof ServerLevel server && player instanceof ServerPlayer sp && !sp.isSpectator()) {
                        WhiteDragon dragon = Jixue.find(server, Vec3.atCenterOf(pos));
                        if (dragon != null)
                            dragon.invokeSeal(server, pos, sp);
                    }
                    return InteractionResult.SUCCESS;
                }
            });

    public static final Block FROST_ALTAR = registerBlock("frost_altar", Blocks.DEEPSLATE_BRICKS,
            props -> new FrostAltarBlock(props.strength(12.0F, 1200.0F)
                    .lightLevel(s -> s.getValue(LIT) ? 15 : 8)),
            Rarity.EPIC);

    public static final Block STORM_PYLON = registerBlock("storm_pylon", Blocks.AMETHYST_BLOCK,
            props -> new StormPylonBlock(props.strength(6.0F, 36.0F)
                    .lightLevel(s -> s.getValue(LIT) ? 15 : 5)),
            Rarity.RARE);

    public static final Block DRAGON_TROPHY = registerBlock("dragon_trophy", Blocks.AMETHYST_BLOCK,
            props -> new DragonTrophyBlock(props.strength(3.0F, 1200.0F)
                    .lightLevel(s -> 12)),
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

    private static <T extends BlockEntity> BlockEntityType<T> registerBE(String name, BlockEntityType<T> type) {
        return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Jixue.id(name), type);
    }

    // Project each pylon into the four 128-block cells whose queries can reach it.
    // Build in set order so a simultaneous snare still consumes the same first pair.
    static final class PylonIndex {
        private final Set<BlockPos> all = ConcurrentHashMap.newKeySet();
        private Map<Long, List<BlockPos>> cells;

        void add(BlockPos pos) {
            if (all.add(pos.immutable()))
                cells = null;
        }

        void remove(BlockPos pos) {
            if (all.remove(pos))
                cells = null;
        }

        private static long key(int x, int z) {
            return ((long) x << 32) | (z & 0xffffffffL);
        }

        Iterable<BlockPos> candidates(Vec3 center, double radius) {
            if (all.size() <= 16 || radius > 64)
                return all;
            if (cells == null) {
                cells = new HashMap<>();
                for (BlockPos pos : all) {
                    int x = (pos.getX() - 64) >> 7, z = (pos.getZ() - 64) >> 7;
                    for (int dx = 0; dx <= 1; dx++)
                        for (int dz = 0; dz <= 1; dz++)
                            cells.computeIfAbsent(key(x + dx, z + dz), k -> new ArrayList<>()).add(pos);
                }
            }
            return cells.getOrDefault(key((int) Math.floor(center.x) >> 7, (int) Math.floor(center.z) >> 7), List.of());
        }
    }

    static synchronized void trackPylon(Level level, BlockPos pos) {
        LOADED_PYLONS.computeIfAbsent(level, k -> new PylonIndex()).add(pos);
    }

    static synchronized void untrackPylon(Level level, BlockPos pos) {
        PylonIndex index = LOADED_PYLONS.get(level);
        if (index != null)
            index.remove(pos);
    }

    static List<PylonEntity> nearbyPylons(ServerLevel level, Vec3 center, double radius) {
        return nearbyPylons(level, center, radius, false);
    }

    static List<PylonEntity> chargedPylons(ServerLevel level, Vec3 center, double radius) {
        return nearbyPylons(level, center, radius, true);
    }

    private static List<PylonEntity> nearbyPylons(ServerLevel level, Vec3 center, double radius, boolean chargedOnly) {
        Iterable<BlockPos> candidates;
        synchronized (ModBlocks.class) {
            PylonIndex index = LOADED_PYLONS.get(level);
            if (index == null)
                return List.of();
            candidates = index.candidates(center, radius);
        }
        double r2 = radius * radius;
        List<PylonEntity> out = List.of();
        List<BlockPos> stale = null;
        for (BlockPos pos : candidates) {
            if (center.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > r2)
                continue;
            if (!level.isLoaded(pos))
                continue;
            if (level.getBlockEntity(pos) instanceof PylonEntity pe && !pe.isRemoved()) {
                if (chargedOnly && !pe.isCharged())
                    continue;
                if (out.isEmpty())
                    out = new ArrayList<>(4);
                out.add(pe);
            } else {
                if (stale == null)
                    stale = new ArrayList<>();
                stale.add(pos);
            }
        }
        if (stale != null)
            stale.forEach(p -> untrackPylon(level, p));
        return out;
    }

    // -------------------------------------------------------------------------
    // 1. Frost Altar (霜天祭坛) — Multi-stage ritual + Trial Records
    // -------------------------------------------------------------------------

    private abstract static class CarvedBlock extends Block implements EntityBlock {
        private final VoxelShape shape;

        CarvedBlock(Properties properties, VoxelShape shape) {
            super(properties.noOcclusion());
            this.shape = shape;
        }

        @Override
        protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
            return shape;
        }
    }

    public static final class FrostAltarBlock extends CarvedBlock {
        FrostAltarBlock(Properties props) {
            super(props, Shapes.or(
                    box(0, 0, 0, 16, 3, 16),
                    box(2, 3, 2, 14, 10, 14),
                    box(0, 10, 0, 16, 13, 16),
                    box(0, 13, 0, 3, 16, 3),
                    box(13, 13, 0, 16, 16, 3),
                    box(0, 13, 13, 3, 16, 16),
                    box(13, 13, 13, 16, 16, 16)));
            registerDefaultState(stateDefinition.any().setValue(LIT, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(LIT);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new AltarEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                BlockEntityType<T> type) {
            if (type != ALTAR_ENTITY)
                return null;
            if (level.isClientSide())
                return (lvl, pos, st, be) -> {
                    AltarEntity altar = (AltarEntity) be;
                    if (altar.ritualTicks > 0)
                        altar.ritualTicks--;
                };
            return (lvl, pos, st, be) -> ((AltarEntity) be).serverTick((ServerLevel) lvl, pos, st);
        }

        @Override
        protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                Player player, InteractionHand hand, BlockHitResult hit) {
            if (!stack.is(ModItems.SEAL) && !stack.is(ModItems.ECLIPSE_EDICT))
                return InteractionResult.TRY_WITH_EMPTY_HAND;
            if (level instanceof ServerLevel sl && player instanceof ServerPlayer sp
                    && level.getBlockEntity(pos) instanceof AltarEntity altar) {
                return altar.startRitual(sl, sp, stack) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            return InteractionResult.SUCCESS;
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                BlockHitResult hit) {
            if (level instanceof ServerLevel && player instanceof ServerPlayer sp
                    && level.getBlockEntity(pos) instanceof AltarEntity altar) {
                altar.reportRecord(sp);
            }
            return InteractionResult.SUCCESS;
        }
    }

    public static final class AltarEntity extends BlockEntity {
        int ritualTicks;
        boolean ascendedRitual;
        long raisedAt = -1;
        private ItemStack offering = ItemStack.EMPTY;
        int bestTicks;
        int bestParries;
        boolean clearedNoHit;
        int totalClears;
        private boolean sanctum, indexed;
        private BlockPos openingPin;

        private void chooseEntry(ServerLevel s, ServerPlayer player, BlockPos pin) {
            openingPin = pin.immutable();
            setChanged();
            LightningBeam.send(s, Vec3.atCenterOf(pin), Vec3.atCenterOf(worldPosition));
            player.sendOverlayMessage(Component.literal("§6碑鸣  §f·  白龙首扑此碑，侧移后追击"));
        }

        void markSanctum() {
            sanctum = true;
            setChanged();
        }

        // Resolve the original four-pylon layout too, including sanctums generated by older saves.
        boolean hasCourt(ServerLevel server) {
            if (sanctum)
                return true;
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos pin = worldPosition.relative(dir, 11).above();
                if (!server.isLoaded(pin) || !server.getBlockState(pin).is(STORM_PYLON))
                    return false;
            }
            return true;
        }

        public AltarEntity(BlockPos pos, BlockState state) {
            super(ALTAR_ENTITY, pos, state);
        }

        public boolean isRitualActive() {
            return ritualTicks > 0;
        }

        public int ritualTicks() {
            return ritualTicks;
        }

        public boolean isAscendedRitual() {
            return ascendedRitual;
        }

        boolean startRitual(ServerLevel level, ServerPlayer player, ItemStack stack) {
            boolean ascended = stack.is(ModItems.ECLIPSE_EDICT);
            if (level.getDifficulty() == Difficulty.PEACEFUL) {
                player.sendSystemMessage(Component.literal("§7和平难度下白龙不会应战。"));
                return false;
            }
            if (RuinCourt.occupied(level, worldPosition)) {
                player.sendSystemMessage(Component.literal("§7镇龙遗址尚未沉降，请稍候。"));
                return false;
            }
            if (ritualTicks > 0) {
                player.sendSystemMessage(Component.literal("§7霜天祭坛正在聚雷唤醒……"));
                return false;
            }
            Vec3 center = Vec3.atCenterOf(worldPosition);
            if (Jixue.find(level, center) != null) {
                player.sendSystemMessage(Component.literal("§7附近已有一条白龙盘踞。"));
                return false;
            }
            if (!player.hasInfiniteMaterials())
                offering = stack.split(1);
            ritualTicks = 100;
            openingPin = null;
            ascendedRitual = ascended;
            level.setBlock(worldPosition, getBlockState().setValue(LIT, true), 3);
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            level.playSound(null, center.x, center.y, center.z, DragonVoice.INHALE, SoundSource.HOSTILE, 1.3F,
                    ascended ? 0.82F : 0.96F);
            player.sendOverlayMessage(Component.literal(hasCourt(level) ? "§b四碑聚雷  §f·  右键任选一碑，引白龙首扑"
                    : ascended ? "§d天劫玉简共鸣  §7·  §f百刻后「天劫真龙」降世" : "§b唤龙玉升空  §7·  §f霜天聚雷，白龙将至"));
            // Pulse nearby Storm Pylons as ceremonial prelude
            for (PylonEntity p : nearbyPylons(level, center, 36.0))
                p.charge(level, 120);
            return true;
        }

        void reportRecord(ServerPlayer player) {
            if (totalClears == 0) {
                player.sendSystemMessage(Component.literal(
                        "§b霜天祭坛 §8· §f手持「唤龙玉」右键唤醒白龙，或以「天劫玉简」开启高阶重战。"));
                return;
            }
            double secs = bestTicks / 20.0;
            String medal = clearedNoHit ? "  §6★ 无伤伏龙" : "";
            player.sendSystemMessage(Component.literal(
                    "§b霜天试炼碑 §8· §f累计讨伐 " + totalClears + " 次  §7|  §f最快 §e"
                            + String.format(java.util.Locale.ROOT, "%.1fs", secs) + "  §7|  §f最高照返/雷返 §b"
                            + bestParries + " 次" + medal));
        }

        public void recordVictory(int durationTicks, int parries, boolean noHit) {
            totalClears++;
            if (bestTicks == 0 || (durationTicks > 0 && durationTicks < bestTicks))
                bestTicks = durationTicks;
            if (parries > bestParries)
                bestParries = parries;
            if (noHit)
                clearedNoHit = true;
            setChanged();
        }

        void serverTick(ServerLevel level, BlockPos pos, BlockState state) {
            if (!indexed && (sanctum || (level.getGameTime() % 40 == 0 && hasCourt(level)))) {
                CloudseaSanctum.remember(level, pos);
                indexed = true;
            }
            if (ritualTicks <= 0)
                return;
            Vec3 c = Vec3.atCenterOf(pos);
            int elapsed = 100 - ritualTicks;
            double progress = elapsed / 100.0;
            // The four cardinal seals answer in sequence, winding towards the offering.
            if (elapsed < 64 && elapsed % 16 == 0) {
                int i = elapsed / 16;
                BlockPos source = pos.offset(i == 0 ? 11 : i == 2 ? -11 : 0, 1, i == 1 ? 11 : i == 3 ? -11 : 0);
                if (level.isLoaded(source) && level.getBlockEntity(source) instanceof PylonEntity pylon) {
                    pylon.charge(level, ritualTicks);
                    Vec3 tip = Vec3.atCenterOf(source).add(0, .7, 0);
                    LightningBeam.send(level, tip, c.add(0, 1 + progress * 3, 0));
                    level.playSound(null, source, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS,
                            1.15F, .60F + i * .16F);
                }
            }
            // Spiral convergence particles rising above the altar
            if (ritualTicks % 2 == 0) {
                double r = 4.6 * (1.0 - 0.65 * progress);
                double a = elapsed * 0.24;
                for (int i = 0; i < 3; i++) {
                    double ang = a + i * (Math.PI * 2.0 / 3.0);
                    double px = c.x + Math.cos(ang) * r;
                    double pz = c.z + Math.sin(ang) * r;
                    double py = c.y + 0.6 + progress * 4.5;
                    level.sendParticles(ascendedRitual ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.SNOWFLAKE,
                            px, py, pz, 2, 0.08, 0.08, 0.08, 0.03);
                }
                level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.2 + progress * 2.5, c.z, 2, 0.25, 0.25, 0.25,
                        0.04);
            }
            if (ritualTicks == 55) {
                level.playSound(null, c.x, c.y, c.z, DragonVoice.TEMPEST, SoundSource.HOSTILE, 1.2F,
                        ascendedRitual ? 0.86F : 1.0F);
            }
            if (ritualTicks == 30 || ritualTicks == 15) {
                double ang = ritualTicks * 0.4;
                spawnVisualBolt(level, c.add(Math.cos(ang) * 7.0, 0, Math.sin(ang) * 7.0));
                level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE, 0.95F,
                        0.72F);
            }
            if (--ritualTicks == 0) {
                if (summon(level, pos, c))
                    offering = ItemStack.EMPTY;
                else
                    refund(level, pos);
                setChanged();
                level.setBlock(pos, state.setValue(LIT, false), 3);
                level.sendBlockUpdated(pos, getBlockState(), getBlockState(), 3);
            }
        }

        private boolean summon(ServerLevel level, BlockPos pos, Vec3 center) {
            // Another altar may have completed during the five-second ritual.
            if (level.getDifficulty() == Difficulty.PEACEFUL || Jixue.find(level, center) != null)
                return false;
            WhiteDragon dragon = ModEntities.DRAGON.create(level, EntitySpawnReason.TRIGGERED);
            if (dragon == null)
                return false;
            dragon.configureEncounter(ascendedRitual, pos);
            boolean court = hasCourt(level);
            boolean high = court && pos.getY() + 57 <= level.getMaxY();
            Vec3 at = center.add(0, high ? 48 : 11, 0);
            dragon.snapTo(at, high ? -109F : 180F, 0F);
            if (high && !level.noCollision(dragon)) {
                high = false;
                at = center.add(0, 11, 0);
                dragon.snapTo(at, 180F, 0F);
            }
            dragon.face(high ? -109F : 180F);
            if (!level.isInWorldBounds(dragon.blockPosition())
                    || !level.getWorldBorder().isWithinBounds(dragon.getBoundingBox())
                    || !level.noCollision(dragon) || !level.addFreshEntity(dragon))
                return false;
            if (court) {
                raisedAt = level.getGameTime();
                RuinCourt.raise(level, pos, dragon.getUUID());
                if (high)
                    dragon.enterCourt(level);
            }
            if (openingPin != null && level.isLoaded(openingPin) && level.getBlockState(openingPin).is(STORM_PYLON))
                dragon.ringPylon(level, openingPin);
            openingPin = null;
            spawnVisualBolt(level, center);
            level.playSound(null, center.x, center.y, center.z, SoundEvents.LIGHTNING_BOLT_THUNDER,
                    SoundSource.HOSTILE, 1.4F, .66F);
            dragon.playSound(DragonVoice.CHALLENGE, 1.3F, ascendedRitual ? .85F : 1F);
            level.sendParticles(ParticleTypes.SNOWFLAKE, at.x, at.y, at.z, 96, 3.8, 2.2, 3.8, .18);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 64, 2.0, 1.4, 2.0, .22);
            return true;
        }

        private void refund(ServerLevel level, BlockPos pos) {
            if (offering.isEmpty())
                return;
            // A refund is not a block drop, even with doTileDrops disabled.
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level,
                    pos.getX() + .5, pos.getY() + 1.1, pos.getZ() + .5, offering));
            offering = ItemStack.EMPTY;
        }

        @Override
        public void preRemoveSideEffects(BlockPos pos, BlockState state) {
            if (level instanceof ServerLevel server && ritualTicks > 0)
                refund(server, worldPosition);
            super.preRemoveSideEffects(pos, state);
        }

        private static void spawnVisualBolt(ServerLevel level, Vec3 at) {
            LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, level);
            bolt.setVisualOnly(true);
            bolt.setSilent(true);
            bolt.setPos(at.x, at.y, at.z);
            level.addFreshEntity(bolt);
        }

        @Override
        protected void saveAdditional(ValueOutput out) {
            super.saveAdditional(out);
            out.putBoolean("Sanctum", sanctum);
            if (raisedAt >= 0)
                out.putLong("CourtStart", raisedAt);
            out.putInt("RitualTicks", ritualTicks);
            if (ritualTicks > 0 && openingPin != null)
                out.putLong("OpeningPin", openingPin.asLong());
            if (!offering.isEmpty())
                out.store("Offering", ItemStack.CODEC, offering);
            out.putBoolean("AscendedRitual", ascendedRitual);
            out.putInt("BestTicks", bestTicks);
            out.putInt("BestParries", bestParries);
            out.putBoolean("NoHit", clearedNoHit);
            out.putInt("TotalClears", totalClears);
        }

        @Override
        protected void loadAdditional(ValueInput in) {
            super.loadAdditional(in);
            sanctum = in.getBooleanOr("Sanctum", false);
            raisedAt = in.getLongOr("CourtStart", -1L);
            ritualTicks = in.getIntOr("RitualTicks", 0);
            openingPin = ritualTicks > 0 ? in.getLong("OpeningPin").map(BlockPos::of).orElse(null) : null;
            offering = ritualTicks > 0 ? in.read("Offering", ItemStack.CODEC).orElse(ItemStack.EMPTY) : ItemStack.EMPTY;
            ascendedRitual = in.getBooleanOr("AscendedRitual", false);
            bestTicks = in.getIntOr("BestTicks", 0);
            bestParries = in.getIntOr("BestParries", 0);
            clearedNoHit = in.getBooleanOr("NoHit", false);
            totalClears = in.getIntOr("TotalClears", 0);
        }

        @Override
        public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }

    // -------------------------------------------------------------------------
    // 2. Storm Pylon (引雷镇龙碑) — Chargeable obelisk forming Locking Tethers
    // -------------------------------------------------------------------------

    public static final class StormPylonBlock extends CarvedBlock {
        StormPylonBlock(Properties props) {
            super(props, Shapes.or(
                    box(1, 0, 1, 15, 3, 15),
                    box(4, 3, 4, 12, 13, 12),
                    box(3, 13, 3, 13, 15, 13),
                    box(5, 15, 5, 11, 16, 11)));
            registerDefaultState(stateDefinition.any().setValue(LIT, false));
        }

        @Override
        protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(LIT);
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new PylonEntity(pos, state);
        }

        @Override
        public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                BlockEntityType<T> type) {
            if (type != PYLON_ENTITY)
                return null;
            if (level.isClientSide())
                return (lvl, pos, st, be) -> {
                    PylonEntity pylon = (PylonEntity) be;
                    if (pylon.chargeTicks > 0)
                        pylon.chargeTicks--;
                };
            return (lvl, pos, st, be) -> ((PylonEntity) be).serverTick((ServerLevel) lvl, pos, st);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                BlockHitResult hit) {
            if (level instanceof ServerLevel server && player instanceof ServerPlayer sp && !sp.isSpectator()
                    && level.getBlockEntity(pos) instanceof PylonEntity pe) {
                for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    BlockPos foot = pos.relative(dir, 11).below();
                    if (server.isLoaded(foot) && server.getBlockEntity(foot) instanceof AltarEntity altar
                            && altar.isRitualActive()) {
                        altar.chooseEntry(server, sp, pos);
                        return InteractionResult.SUCCESS;
                    }
                }
                WhiteDragon dragon = Jixue.find(server, Vec3.atCenterOf(pos));
                if (dragon != null && dragon.usePylon(server, sp, pe))
                    return InteractionResult.SUCCESS;
                sp.sendOverlayMessage(Component.literal(pe.isCharged()
                        ? "§b引雷镇龙碑  §7·  §e已充能（剩余 " + (pe.chargeTicks / 20) + " 秒）— 潜行鸣碑引龙穿过双碑可锁龙！"
                        : "§b引雷镇龙碑  §7·  §f引诱白龙落雷劈中此碑以充能点亮。"));
            }
            return InteractionResult.SUCCESS;
        }
    }

    public static final class PylonEntity extends BlockEntity {
        int chargeTicks;
        private BlockPos linkedTo;

        private final Vec3 tetherTip;

        public PylonEntity(BlockPos pos, BlockState state) {
            super(PYLON_ENTITY, pos, state);
            tetherTip = Vec3.atCenterOf(pos).add(0, .8, 0);
        }

        Vec3 tetherTip() {
            return tetherTip;
        }

        @Override
        public void setLevel(Level level) {
            super.setLevel(level);
            if (!level.isClientSide())
                trackPylon(level, worldPosition);
        }

        @Override
        public void setRemoved() {
            if (level != null && !level.isClientSide())
                untrackPylon(level, worldPosition);
            super.setRemoved();
        }

        public boolean isCharged() {
            return chargeTicks > 0;
        }

        public int chargeTicks() {
            return chargeTicks;
        }

        public void charge(ServerLevel level, int ticks) {
            if (chargeTicks >= ticks)
                return;
            boolean wasOff = chargeTicks <= 0;
            chargeTicks = ticks;
            if (wasOff && getBlockState().hasProperty(LIT) && !getBlockState().getValue(LIT)) {
                level.setBlock(worldPosition, getBlockState().setValue(LIT, true), 3);
            }
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            if (!wasOff)
                return;
            Vec3 c = Vec3.atCenterOf(worldPosition);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y + 1.1, c.z, 28, 0.35, 0.9, 0.35, 0.16);
            level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.5, c.z, 14, 0.25, 1.2, 0.25, 0.08);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.4F, 1.25F);
            level.playSound(null, c.x, c.y, c.z, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.BLOCKS, 0.85F, 1.35F);
        }

        boolean linkedWith(PylonEntity other) {
            return isCharged() && other.isCharged() && worldPosition.equals(other.linkedTo)
                    && other.worldPosition.equals(linkedTo);
        }

        void linkTo(ServerLevel level, BlockPos partner) {
            linkedTo = partner.immutable();
            charge(level, CombatMechanics.PYLON_CHARGE_DURATION);
            setChanged();
        }

        public void discharge(ServerLevel level) {
            linkedTo = null;
            chargeTicks = 0;
            if (getBlockState().hasProperty(LIT) && getBlockState().getValue(LIT)) {
                level.setBlock(worldPosition, getBlockState().setValue(LIT, false), 3);
            }
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }

        public void fadeOut(ServerLevel level, int ticks) {
            if (chargeTicks <= 0)
                return;
            if (ticks <= 0) {
                discharge(level);
                return;
            }
            if (chargeTicks > ticks) {
                chargeTicks = ticks;
                setChanged();
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
            }
        }

        void serverTick(ServerLevel level, BlockPos pos, BlockState state) {
            if (chargeTicks <= 0)
                return;
            if (chargeTicks % 6 == 0) {
                Vec3 c = Vec3.atCenterOf(pos);
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, c.x, c.y + 1.1, c.z, 4, 0.22, 0.85, 0.22, 0.05);
                level.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 2.2, c.z, 2, 0.12, 1.1, 0.12, 0.03);
            }
            if (--chargeTicks == 0)
                discharge(level);
        }

        @Override
        protected void saveAdditional(ValueOutput out) {
            super.saveAdditional(out);
            out.putInt("ChargeTicks", chargeTicks);
            if (linkedTo != null)
                out.putLong("LinkedPylon", linkedTo.asLong());
        }

        @Override
        protected void loadAdditional(ValueInput in) {
            super.loadAdditional(in);
            chargeTicks = in.getIntOr("ChargeTicks", 0);
            linkedTo = chargeTicks > 0 ? in.getLong("LinkedPylon").map(BlockPos::of).orElse(null) : null;
        }

        @Override
        public CompoundTag getUpdateTag(HolderGetter.Provider registries) {
            return saveWithoutMetadata(registries);
        }

        @Override
        public Packet<ClientGamePacketListener> getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }

    // -------------------------------------------------------------------------
    // 3. Dragon Trophy (霁雪星盘奖杯) — Animated celestial trophy display
    // -------------------------------------------------------------------------

    public static final class DragonTrophyBlock extends CarvedBlock {
        DragonTrophyBlock(Properties props) {
            super(props, Shapes.or(
                    box(1, 0, 1, 15, 2, 15),
                    box(3, 2, 3, 13, 4, 13),
                    box(5, 4, 5, 11, 9, 11),
                    box(2, 9, 2, 14, 11, 14)));
        }

        @Override
        public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
            return new TrophyEntity(pos, state);
        }

        @Override
        protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                BlockHitResult hit) {
            if (level instanceof ServerLevel sl) {
                Vec3 c = Vec3.atCenterOf(pos);
                sl.playSound(null, c.x, c.y, c.z, DragonVoice.ALOFT, SoundSource.BLOCKS, 0.62F, 1.15F);
                sl.sendParticles(ParticleTypes.END_ROD, c.x, c.y + 1.2, c.z, 18, 0.4, 0.4, 0.4, 0.06);
                sl.sendParticles(ParticleTypes.SNOWFLAKE, c.x, c.y + 1.0, c.z, 14, 0.5, 0.35, 0.5, 0.04);
            }
            return InteractionResult.SUCCESS;
        }
    }

    public static final class TrophyEntity extends BlockEntity {
        public TrophyEntity(BlockPos pos, BlockState state) {
            super(TROPHY_ENTITY, pos, state);
        }
    }
}
