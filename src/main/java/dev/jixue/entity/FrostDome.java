package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StrikeZone;
import dev.jixue.config.BossConfig;
import dev.jixue.network.LightningBeam;
import dev.jixue.world.ModBlocks;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Intermission hazard. A roof or a wall blocking the muzzle is sufficient. */
public final class FrostDome {
    private final List<BlockPos> ice = new ArrayList<>();
    private boolean safeFallback;

    void begin(ServerLevel s, WhiteDragon dragon, Vec3 center, boolean court) {
        safeFallback = false;
        if (court)
            return;
        if (!dragon.terrain.allowed(s, dragon)) {
            safeFallback = true;
            return;
        }
        int built = 0;
        for (int i = 0; i < 12 && built < (dragon.phase == 2 ? 3 : 2); i++) {
            double a = i * 2 * Math.PI / 3 + (i / 3) * Math.PI / 6;
            BlockPos p = BlockPos.containing(center.add(8 * Math.cos(a), 0, 8 * Math.sin(a)));
            if (!DragonTerrain.loaded(s, p.getX() - 2, p.getZ() - 2, p.getX() + 2, p.getZ() + 2))
                continue;
            p = s.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p);
            if (Math.abs(p.getY() - center.y) > 4 || p.getY() + 4 >= s.getMaxY()
                    || !s.getBlockState(p.below()).isSolidRender()
                    || !s.noBlockCollision(null, new AABB(p).inflate(1, 0, 1).expandTowards(0, 3, 0)))
                continue;
            int roof = 0;
            for (int y = 3; y >= 0; y--)
                for (int x = -1; x <= 1; x++)
                    for (int z = -1; z <= (y == 3 ? 1 : -1); z++) {
                        BlockPos tile = p.offset(x, y, z);
                        if (!s.isEmptyBlock(tile) || !s.getEntities(null, new AABB(tile)).isEmpty()
                                || !DragonTerrain.place(s, dragon, tile, ModBlocks.RIME_BANK.defaultBlockState()))
                            continue;
                        ice.add(tile);
                        s.scheduleTick(tile, ModBlocks.RIME_BANK, Battle.DOME_TICKS + 20);
                        if (y == 3)
                            roof++;
                    }
            if (roof >= 5)
                built++;
        }
        safeFallback = built < 2;
    }

    void melt(ServerLevel s) {
        for (BlockPos pos : ice)
            if (s.isLoaded(pos) && s.getBlockState(pos).is(ModBlocks.RIME_BANK))
                s.removeBlock(pos, false);
        ice.clear();
    }

    public static boolean exposed(boolean roof, boolean wall, boolean fallback) {
        return !roof && !wall && !fallback;
    }

    private static HitResult ray(ServerLevel s, ServerPlayer p, Vec3 from, Vec3 to) {
        return s.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
    }

    boolean tick(ServerLevel s, WhiteDragon dragon, List<ServerPlayer> players, Vec3 center, int left, int phase) {
        boolean rain = left <= Battle.DOME_RAIN;
        Vec3 head = dragon.getEyePosition();
        if (left % (rain ? 3 : 12) == 0) {
            double a = left * 2.4;
            Vec3 point = center.add(18 * Math.sin(a), 0, 18 * Math.cos(a));
            if (rain)
                StrikeEffects.stormBolt(s, point);
            else
                LightningBeam.send(s, point.add(0, 42, 0), head);
        }
        if (left == Battle.DOME_RAIN) {
            dragon.emitCue(Presentation.ROAR_BLAST, head);
            dragon.soundAt(s, center, DragonVoice.TEMPEST, 3, .72F);
        }
        if (!rain && left % 20 == 0)
            dragon.soundAt(s, center, SoundEvents.AMETHYST_BLOCK_RESONATE, 2, 1.6F - left * .004F);
        if (rain ? left % 10 != 0 : left % 20 != 0 && left != Battle.DOME_TICKS)
            return false;

        boolean hit = false;
        for (ServerPlayer p : players) {
            if (StrikeZone.horizontalSq(p.position(), center) > 48 * 48)
                continue;
            Vec3 eye = p.getEyePosition();
            HitResult roof = ray(s, p, eye, eye.add(0, 64, 0));
            HitResult wall = ray(s, p, head, eye);
            boolean open = exposed(roof.getType() != HitResult.Type.MISS, wall.getType() != HitResult.Type.MISS, safeFallback);
            p.sendOverlayMessage(Component.translatable(open ? "combat.jixue.dome" : "combat.jixue.cover"));
            if (!rain)
                continue;
            Vec3 at = roof.getType() != HitResult.Type.MISS ? roof.getLocation().add(0, 1.1, 0) : wall.getLocation();
            LightningBeam.send(s, head, at);
            s.sendParticles(StrikeEffects.BLUE_ICE_SHARD, at.x, at.y, at.z, 28, .7, .5, .7, .23);
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, 26, .9, .5, .9, .24);
            if (open)
                hit |= p.hurtServer(s, dragon.damageSources().freeze(),
                        BossConfig.get().scaledDamage(phase == 3 ? 16 : 12, dragon.isAscended()));
        }
        return hit;
    }
}
