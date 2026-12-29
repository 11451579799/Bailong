package dev.jixue;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import dev.jixue.CloudseaSanctum.Placement;

final class FrostPass {
    static final int GATE_X = 16, GATE_Z = 45;

    static void build(Placement site, BlockPos center) {
        for (int x : new int[]{-15, 15})
            for (int z : new int[]{-15, 15}) {
                var pad = center.offset(x, 0, z);
                for (int dx = -1; dx <= 1; dx++)
                    for (int dz = -1; dz <= 1; dz++)
                        site.setBlock(pad.offset(dx, 0, dz), (dx == 0 && dz == 0 ? ModBlocks.WIND_EYE
                                : dx * dz == 0 ? Blocks.CUT_COPPER.waxed().oxidized() : Blocks.DEEPSLATE_TILES).defaultBlockState(), 2);
                for (int y = 1; y <= 3; y++)
                    site.setBlock(pad.below(y), (y == 3 ? Blocks.PACKED_ICE : Blocks.POLISHED_DEEPSLATE).defaultBlockState(), 2);
            }

        // Single-root ownership. Keep the crowns inside the root chunk during terrain generation.
        for (int i = 0; i < 48; i++) {
            double angle = i * Math.PI / 24;
            int radius = 42 + (i * 7 % 12);
            int x = (int)Math.round(Math.sin(angle) * radius), z = (int)Math.round(Math.cos(angle) * radius);
            if (Math.abs(x) < 6 || Math.abs(z) < 6 || z > 37 && Math.abs(x - GATE_X) < 8)
                continue;
            BlockPos root = center.offset(x, 0, z);
            if (site.clip() != null) {
                int u = root.getX() & 15, v = root.getZ() & 15;
                root = root.offset(Math.clamp(u, 2, 13) - u, 0, Math.clamp(v, 2, 13) - v);
            }
            if (!site.contains(root))
                continue;
            int y = site.world().getHeight(site.clip() == null ? Heightmap.Types.WORLD_SURFACE
                    : Heightmap.Types.WORLD_SURFACE_WG, root.getX(), root.getZ());
            if (y < site.world().getMinY() + 1 || y > site.world().getMaxY() - 14)
                continue;
            root = root.atY(y);
            if (i % 5 == 2)
                pillar(site, root);
            else
                spruce(site, root, 6 + i * 3 % 5);
        }
        gate(site, center.offset(GATE_X, -6, GATE_Z));
    }

    private static void spruce(Placement site, BlockPos root, int h) {
        var leaves = Blocks.SPRUCE_LEAVES.defaultBlockState().setValue(BlockStateProperties.PERSISTENT, true);
        for (int dy = 0; dy <= h; dy++) {
            site.setBlock(root.above(dy), (dy >= h - 1 ? Blocks.BLUE_ICE : Blocks.SPRUCE_LOG).defaultBlockState(), 2);
            if (dy < 2)
                continue;
            int r = dy >= h - 1 || dy % 2 == 1 ? 1 : 2;
            for (int x = -r; x <= r; x++)
                for (int z = -r; z <= r; z++) {
                    int d = Math.abs(x) + Math.abs(z);
                    if (d == 0 || d > r + (r == 2 ? 1 : 0))
                        continue;
                    var b = root.offset(x, dy, z);
                    if (site.contains(b) && site.world().getBlockState(b).isAir())
                        site.setBlock(b, d == 1 && dy % 3 == 0 ? Blocks.PACKED_ICE.defaultBlockState()
                                : d > r || dy == h ? Blocks.SNOW_BLOCK.defaultBlockState() : leaves, 2);
                }
        }
        site.setBlock(root.above(h + 1), Blocks.PACKED_ICE.defaultBlockState(), 2);
        site.setBlock(root.above(h + 2), Blocks.SNOW.defaultBlockState(), 2);
    }

    private static void pillar(Placement site, BlockPos root) {
        for (int i = 0; i < 6; i++)
            site.setBlock(root.above(i), (i == 5 ? Blocks.LIGHTNING_ROD.waxed().exposed()
                    : i == 4 ? Blocks.SEA_LANTERN : i == 1 ? Blocks.CUT_COPPER.waxed().oxidized()
                    : Blocks.CHISELED_DEEPSLATE).defaultBlockState(), 2);
        site.setBlock(root.above(3), ModBlocks.WIND_EYE.defaultBlockState(), 2);
    }

    private static void gate(Placement site, BlockPos foot) {
        var stone = Blocks.DEEPSLATE_TILES.defaultBlockState();
        var jade = Blocks.CUT_COPPER.waxed().oxidized().defaultBlockState();
        var gold = Blocks.CUT_COPPER.waxed().exposed().defaultBlockState();
        for (int z = -5; z <= 8; z++)
            for (int x = -6; x <= 6; x++) {
                int w = z > 5 ? 3 : 6;
                if (Math.abs(x) > w)
                    continue;
                var p = foot.offset(x, -Math.max(0, z - 5), z);
                for (int h = 1; h <= 9; h++)
                    site.setBlock(p.above(h), Blocks.AIR.defaultBlockState(), 2);
                site.setBlock(p, Math.abs(x) == w ? jade : x == 0 || Math.abs(x) == 4 && z <= 5 ? gold : stone, 2);
                for (int h = 1; h <= 8 - Math.abs(x); h++) {
                    var b = p.below(h);
                    if (!site.contains(b) || !site.world().getBlockState(b).isAir())
                        break;
                    site.setBlock(b, h == 8 - Math.abs(x) ? Blocks.PACKED_ICE.defaultBlockState() : stone, 2);
                }
            }
        for (int side : new int[]{-1, 1}) {
            var pier = foot.offset(side * 4, 0, 0);
            for (int i = 1; i <= 6; i++)
                site.setBlock(pier.above(i), i == 1 || i == 5 ? gold : i == 6 ? jade : Blocks.CHISELED_DEEPSLATE.defaultBlockState(), 2);
            for (int d : new int[]{-1, 1}) {
                site.setBlock(pier.offset(0, 1, d), stone, 2);
                site.setBlock(pier.offset(0, 2, d), Blocks.SEA_LANTERN.defaultBlockState(), 2);
                site.setBlock(pier.offset(0, 3, d), jade, 2);
            }
        }
        for (int x = -6; x <= 6; x++) {
            int y = Math.abs(x) > 4 ? 8 : 7;
            site.setBlock(foot.offset(x, y - 1, 0), x == 0 ? Blocks.SEA_LANTERN.defaultBlockState() : gold, 2);
            for (int d = -1; d <= 1; d++)
                site.setBlock(foot.offset(x, y, d), d == 0 ? stone : jade, 2);
            site.setBlock(foot.offset(x, y + 1, 0), Blocks.SNOW.defaultBlockState(), 2);
        }
        site.setBlock(foot.north(3), Blocks.CHISELED_POLISHED_BLACKSTONE.defaultBlockState(), 2);
        var spawn = foot.south(2).above();
        if (site.contains(spawn)) {
            var sentinel = ModEntities.SENTINEL.create(site.world().getLevel(), EntitySpawnReason.STRUCTURE);
            sentinel.snapTo(spawn, 0, 0);
            sentinel.guard(foot.north(3));
            site.world().addFreshEntity(sentinel);
        }
    }
}
