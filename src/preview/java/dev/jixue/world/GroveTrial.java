package dev.jixue.world;

import dev.jixue.Jixue;
import dev.jixue.content.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

public final class GroveTrial {
    public static BlockPos locate(ServerLevel level) {
        var key = ResourceKey.create(Registries.STRUCTURE, Jixue.id("cloudsea_sanctum"));
        var structure = level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(key).orElseThrow();
        var hit = level.getChunkSource().getGenerator().findNearestMapStructure(level,
                HolderSet.direct(structure), BlockPos.ZERO, 100, false);
        if (hit == null)
            throw new IllegalStateException("Cannot locate bamboo sanctuary");
        var pos = hit.getFirst();
        System.out.println("GROVE located " + pos);
        for (var p : level.getChunkAt(pos).getBlockEntitiesPos()) {
            if (p.getX() == pos.getX() && p.getZ() == pos.getZ() && level.getBlockState(p).is(ModBlocks.FROST_ALTAR)) {
                if (!level.getBiome(p).is(Biomes.BAMBOO_JUNGLE))
                    throw new IllegalStateException("Wrong biome at " + p);
                for (var dir : Direction.Plane.HORIZONTAL) {
                    if (!level.getBlockState(p.relative(dir, 11).above()).is(ModBlocks.STORM_PYLON))
                        throw new IllegalStateException("Missing " + dir + " pylon");
                    var seal = level.getBlockState(p.relative(dir, 3).below());
                    if (!seal.is(ModBlocks.JADE_SEAL) || seal.getValue(ModBlocks.LIT))
                        throw new IllegalStateException("Expected dormant seal at " + dir);
                }
                if (!(level.getBlockEntity(p.north(14)) instanceof ChestBlockEntity chest)
                        || !chest.getItem(4).is(ModItems.SEAL) || !level.getBlockState(p.north(14).above()).isAir())
                    throw new IllegalStateException("Missing or blocked offerings");
                System.out.println("RELIC_PASS bamboo_jungle " + p + " pylons=4 chest=true");
                return p.immutable();
            }
        }
        throw new IllegalStateException("No altar at " + pos);
    }

    public static void dormant(ServerLevel level, BlockPos altar) {
        if (RuinCourt.occupied(level, altar) || !level.getBlockState(altar).is(ModBlocks.FROST_ALTAR))
            throw new IllegalStateException("Court did not retire");
        for (var c : RuinLayout.cells())
            if (ModBlocks.isRuinBlock(level.getBlockState(altar.offset(c.offset()))))
                throw new IllegalStateException("Unclaimed masonry at " + c.offset());
        if (!(level.getBlockEntity(altar) instanceof AltarEntity a) || a.totalClears != 1)
            throw new IllegalStateException("Missing victory record");
        for (var dir : Direction.Plane.HORIZONTAL) {
            var state = level.getBlockState(altar.relative(dir, 3).below());
            if (!state.is(ModBlocks.JADE_SEAL) || !state.getValue(ModBlocks.LIT))
                throw new IllegalStateException("Missing frost on " + dir + " inscription");
        }
        System.out.println("RUINS_PASS grove retired=true remaining=0 victory=1 frost=4");
    }

    public static void check(ServerLevel level, BlockPos altar) {
        for (var pos : BlockPos.betweenClosed(altar.offset(-8,1,-10), altar.offset(8,24,8))) {
            var state = level.getBlockState(pos);
            if (state.is(net.minecraft.tags.BlockTags.LOGS) || state.is(net.minecraft.world.level.block.Blocks.BAMBOO))
                throw new IllegalStateException("Obstructed altar: " + pos + " " + state);
        }
        var dragon = Jixue.find(level, net.minecraft.world.phys.Vec3.atCenterOf(altar));
        if (dragon == null || !RuinCourt.active(level, altar, dragon.getUUID()))
            throw new IllegalStateException("Grove awakening failed");
        for (var dir : Direction.Plane.HORIZONTAL)
            if (!level.getBlockState(altar.relative(dir, 21).above()).is(ModBlocks.RUIN_SEAL))
                throw new IllegalStateException("Blocked bridge seal " + dir);
        System.out.println("RUINS_PASS grove dragon=true seals=4");
    }
}
