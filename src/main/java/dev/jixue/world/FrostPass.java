package dev.jixue.world;

import dev.jixue.content.ModEntities;
import dev.jixue.world.CloudseaSanctum.Placement;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static net.minecraft.world.level.block.Blocks.*;

public final class FrostPass {
    public static final int GATE_X = 16, GATE_Z = 45;

    static void build(Placement site, BlockPos center, int gateY) {
        var foot = center.offset(GATE_X, gateY - center.getY(), GATE_Z);
        // A smaller, ruined outer gate on its own ground sample. Keep the launch shaft open.
        for (int z = -7; z <= 8; z++)
            for (int x = -8; x <= 8; x++) {
                var p = foot.offset(x,0,z);
                if (!site.contains(p))
                    continue;
                double r = Math.hypot(x, z * .93);
                int n = Math.floorMod(13*x + 7*z + 23*x*z, 31);
                if (r > 7.2 + n * .04)
                    continue;
                int ground = BambooGrove.ground(site.world(), p, site.clip() != null);
                int slope = Math.clamp(ground - gateY, -6, 6);
                int h = (int)Math.round(slope * Math.clamp((r - 5.2) / 3, 0, 1));
                boolean path = Math.abs(x) < 2 || r < 4.8 || Math.abs(z) <= 1 && Math.abs(x) <= 5;
                var stone = !path ? MOSS_BLOCK : n < 9 ? CRACKED_STONE_BRICKS : n < 17 ? MOSSY_STONE_BRICKS
                        : Math.abs(x) == 1 ? POLISHED_TUFF : TUFF_BRICKS;
                BambooGrove.grade(site, p.above(h), ground, stone);
                if (!path && n < 6)
                    BambooGrove.bamboo(site,p.above(h), 8 + n);
                else if (!path && n < 16 || path && n < 4 && Math.abs(x) > 1)
                    site.setBlock(p.above(h + 1), (!path ? FERN : MOSS_CARPET).defaultBlockState(), 2);
            }
        for (int side : new int[]{-1, 1}) {
            var pier = foot.offset(side * 4, 0, 0);
            for (int y = 1; y <= 6; y++)
                site.setBlock(pier.above(y), (y == 1 || y == 5 ? CHISELED_TUFF_BRICKS
                        : y == 3 ? ModBlocks.JADE_SEAL : POLISHED_TUFF).defaultBlockState(), 2);
            for (int d : new int[]{-1, 1}) {
                site.setBlock(pier.offset(0, 1, d), MOSSY_STONE_BRICKS.defaultBlockState(), 2);
                site.setBlock(pier.offset(0, 2, d), TUFF_BRICK_SLAB.defaultBlockState(), 2);
                site.setBlock(pier.offset(0, 6, d), CHISELED_TUFF.defaultBlockState(), 2);
            }
        }
        for (int x = -6; x <= 5; x++) {
            int h = Math.abs(x) >= 5 ? 8 : 7;
            site.setBlock(foot.offset(x,h-1,0), (x == 0 ? ModBlocks.JADE_SEAL
                    : Math.abs(x) == 3 ? CHISELED_TUFF_BRICKS : TUFF_BRICKS).defaultBlockState(), 2);
            for (int z = -1; z <= 1; z++)
                site.setBlock(foot.offset(x,h,z), (z == 0 ? MOSSY_STONE_BRICKS : DEEPSLATE_TILE_SLAB).defaultBlockState(), 2);
            site.setBlock(foot.offset(x,h+1,0), (x == -6 ? ModBlocks.BROKEN_STELE
                    : x < 2 ? MOSS_CARPET : TUFF_SLAB).defaultBlockState(), 2);
            if (x == -3 || x == 2 || x == -1)
                for (int i = 0; i < (x == -3 ? 4 : 2); i++)
                    site.setBlock(foot.offset(x,6-i,1), VINE.defaultBlockState()
                            .setValue(BlockStateProperties.NORTH,true), 2);
        }
        site.setBlock(foot.north(3), CHISELED_POLISHED_BLACKSTONE.defaultBlockState(), 2);
        var spawn = foot.south(2).above();
        if (site.contains(spawn)) {
            var sentinel = ModEntities.SENTINEL.create(site.world().getLevel(), EntitySpawnReason.STRUCTURE);
            sentinel.snapTo(spawn, 0, 0);
            sentinel.guard(foot.north(3));
            site.world().addFreshEntity(sentinel);
        }
    }
}
