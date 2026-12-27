package dev.jixue;

import dev.jixue.Battle.Move;
import dev.jixue.FrostPattern.Shape;
import java.util.List;
import net.minecraft.core.particles.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Server effects and arena interactions emitted once per strike frame, independent of the target count. */
final class StrikeEffects {
    static final BlockParticleOption BLUE_ICE_SHARD = new BlockParticleOption(ParticleTypes.BLOCK,
            Blocks.BLUE_ICE.defaultBlockState());
    static final BlockParticleOption ICE_PILLAR = new BlockParticleOption(ParticleTypes.DUST_PILLAR,
            Blocks.PACKED_ICE.defaultBlockState());
    static final DustColorTransitionOptions FROST_SPARK = new DustColorTransitionOptions(0x7AFFEE, 0xFFBD56,
            1.15F);

    private final WhiteDragon dragon;
    private final CombatMechanics.ExchangeTracker exchanges;

    StrikeEffects(WhiteDragon dragon, CombatMechanics.ExchangeTracker exchanges) {
        this.dragon = dragon;
        this.exchanges = exchanges;
    }

    void apply(ServerLevel s, StrikeZone zone, int phase, double orbit, float castYaw) {
        int age = zone.age();
        Vec3 start = zone.origin();
        switch (zone.move()) {
        case DASH -> dash(s, zone);
        case LANCE -> lance(s, zone);
        case HAIL -> hail(s, zone.marks());
        case THUNDER -> thunder(s, age, zone.marks(), phase, orbit);
        case TAIL -> tail(s, zone, phase);
        case RING -> ring(s, age, start);
        case WAVE -> wave(s, zone, phase, castYaw);
        case FROST -> frost(s, zone.axis(), start);
        case STAR -> star(s, age, start, zone.axis());
        case PETAL, ECLIPSE -> storm(s, zone);
        }
    }

    static void skyBolt(ServerLevel s, Vec3 pos) {
        LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, s);
        bolt.setVisualOnly(true);
        bolt.setSilent(true); // Four bolts in a ring share one local strike sound.
        bolt.setPos(pos.x, pos.y, pos.z);
        s.addFreshEntity(bolt);
    }

    static void dot(ServerLevel s, Vec3 v, ParticleOptions particle) {
        s.sendParticles(particle, v.x, v.y, v.z, 1, 0, .012, 0, 0);
    }

    /** Charges any Storm Pylon near an active dragon lightning strike. */
    static void chargeNearbyPylons(ServerLevel s, Vec3 strikePos, double radius) {
        for (var py : ModBlocks.nearbyPylons(s, strikePos, radius))
            py.charge(s, CombatMechanics.PYLON_CHARGE_DURATION);
    }

    private void dash(ServerLevel s, StrikeZone zone) {
        Vec3 start = zone.origin(), axis = zone.axis(), head = zone.head();
        int age = zone.age();
        s.sendParticles(ParticleTypes.SNOWFLAKE, head.x, dragon.getEyeY(), head.z, 5, .85, .45, .85, .07);
        s.sendParticles(ParticleTypes.ELECTRIC_SPARK, head.x, start.y + 0.6, head.z, 6, .6, .3, .6, .05);
        if (age % 3 == 0)
            s.sendParticles(ParticleTypes.SMALL_GUST, head.x, head.y + 0.8, head.z, 1, .3, .2, .3, .02);
        if (age == 10) {
            exchanges.spawnUpdraft(start.x + axis.x * 5.0, start.y, start.z + axis.z * 5.0);
            double size = zone.rush().length();
            for (double u = 1; u <= size; u += 3.0) {
                Vec3 mid = start.add(axis.scale(u));
                s.sendParticles(BLUE_ICE_SHARD, mid.x, mid.y + 0.3, mid.z, 8, .5, .3, .5, .12);
                s.sendParticles(ParticleTypes.GUST, mid.x, mid.y + 0.6, mid.z, 1, .2, .1, .2, .02);
            }
        }
    }

    private void lance(ServerLevel s, StrikeZone zone) {
        Vec3 head = zone.head();
        int age = zone.age();
        List<Vec3> marks = zone.marks();
        if (age < 14 || age >= Battle.RETURN_BITE) {
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, head.x, dragon.getEyeY() - 0.2, head.z, 5, .6, .35, .6, .05);
            if (age % 3 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, head.x, head.y + 0.6, head.z, 1, .25, .15, .25, .02);
        }
        if (age == 12 || age == 28)
            for (int i = 0; i < marks.size(); i++) {
                if (Battle.lanceWakeTick(i) != age)
                    continue;
                Vec3 v = marks.get(i);
                s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + 0.3, v.z, 8, .8, .4, .8, .15);
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y + 0.6, v.z, 8, .7, .6, .7, .08);
            }
    }

    private static void hail(ServerLevel s, List<Vec3> marks) {
        for (Vec3 v : marks) {
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y + .8, v.z, 4, .54, .9, .54, .13);
            s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + .4, v.z, 12, 1.2, .6, 1.2, .16);
            s.sendParticles(ParticleTypes.SNOWFLAKE, v.x, v.y + .6, v.z, 14, 1.3, .7, 1.3, .10);
            s.sendParticles(ParticleTypes.END_ROD, v.x, v.y + .35, v.z, 2, .6, .3, .6, .02);
        }
    }

    private void thunder(ServerLevel s, int age, List<Vec3> marks, int phase, double orbit) {
        skyBolt(s, marks.getFirst());
        for (Vec3 v : marks) {
            chargeNearbyPylons(s, v, 6.5);
            if (age == 30)
                dragon.conductStorm(s, v);
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y + .8, v.z, 6, .62, .95, .62, .15);
            s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + .3, v.z, 10, .95, .45, .95, .16);
            s.sendParticles(ParticleTypes.SMALL_GUST, v.x, v.y + .7, v.z, 1, .2, .1, .2, .02);
            if (phase >= 2 || dragon.isAscended()) {
                // Twin cross-bolts radiate from the strike point, charging adjacent pylons & intensifying storm presence.
                double ang = age * 0.17 + orbit;
                Vec3 armA = v.add(Math.cos(ang) * 3.6, 0.3, Math.sin(ang) * 3.6);
                Vec3 armB = v.add(-Math.cos(ang) * 3.6, 0.3, -Math.sin(ang) * 3.6);
                LightningBeam.send(s, v.add(0, 0.5, 0), armA);
                LightningBeam.send(s, v.add(0, 0.5, 0), armB);
                chargeNearbyPylons(s, armA, 4.5);
                chargeNearbyPylons(s, armB, 4.5);
            }
        }
    }

    private void tail(ServerLevel s, StrikeZone zone, int phase) {
        Vec3 start = zone.origin(), axis = zone.axis();
        int age = zone.age();
        if (phase >= 2 && age == 0)
            exchanges.spawnUpdraft(start.x + axis.x * 7.0, start.y, start.z + axis.z * 7.0);
        for (int j = -16; j <= 16; j += 2) {
            Vec3 ray = axis.yRot((float) (Battle.SWEEP * j / 16));
            Vec3 m = start.add(ray.scale(9.5));
            s.sendParticles(BLUE_ICE_SHARD, m.x, m.y + .3, m.z, 4, .5, .25, .5, .12);
            s.sendParticles(ParticleTypes.SNOWFLAKE, m.x, m.y + .3, m.z, 3, .4, .2, .4, .08);
            if (j % 4 == 0)
                s.sendParticles(ParticleTypes.SWEEP_ATTACK, m.x, m.y + .7, m.z, 1, 0, 0, 0, 0);
            if (j % 6 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, m.x, m.y + .5, m.z, 1, .2, .1, .2, .02);
        }
    }

    private void ring(ServerLevel s, int age, Vec3 start) {
        if (age == 10)
            exchanges.spawnUpdraft(start.x, start.y, start.z);
        FrostPattern.emit(s, Shape.VORTEX, start, 12);
        s.sendParticles(ParticleTypes.END_ROD, start.x, start.y + 1.2, start.z, 12, 4.0, 0.8, 4.0, .05);
    }

    private void wave(ServerLevel s, StrikeZone zone, int phase, float castYaw) {
        Vec3 start = zone.origin(), axis = zone.axis();
        int age = zone.age();
        if (age == 0 || age == 22) {
            if (age == 22)
                exchanges.spawnUpdraft(start.x + axis.x * 4.5, start.y, start.z + axis.z * 4.5);
            s.sendParticles(ICE_PILLAR, start.x, start.y + 0.2, start.z, 14, 1.5, .2, 1.5, .18);
            s.sendParticles(BLUE_ICE_SHARD, start.x, start.y + 0.4, start.z, 18, 1.6, .5, 1.6, .18);
            s.sendParticles(ParticleTypes.SMALL_GUST, start.x, start.y + 0.7, start.z, 2, .8, .2, .8, .05);
            if (age == 22 && (phase == 3 || dragon.isAscended())) {
                // Phase 3 / Ascended second claw slam fractures 4 cardinal lightning fissures outward.
                for (int k = 0; k < 4; k++) {
                    double a = k * Math.PI * 0.5 + Math.toRadians(castYaw);
                    Vec3 tip = start.add(Math.cos(a) * 6.5, 0.35, Math.sin(a) * 6.5);
                    LightningBeam.send(s, start.add(0, 0.35, 0), tip);
                    chargeNearbyPylons(s, tip, 4.0);
                }
            }
        }
        if (age % 2 == 0)
            FrostPattern.emit(s, Shape.WAVE, start, Battle.wave(Battle.waveTick(age)));
    }

    private void frost(ServerLevel s, Vec3 beamDir, Vec3 start) {
        Vec3 mouth = dragon.getEyePosition();
        for (int i = 2; i <= 17; i += 2) {
            Vec3 mid = mouth.lerp(start.add(0, .85, 0), Math.min(1, i / 8.)).add(beamDir.scale(i));
            s.sendParticles(ParticleTypes.SNOWFLAKE, mid.x, mid.y, mid.z, 5, .45, .35, .45, .05);
            s.sendParticles(FROST_SPARK, mid.x, mid.y, mid.z, 3, .35, .25, .35, .02);
            if (i % 4 == 0)
                s.sendParticles(BLUE_ICE_SHARD, mid.x, start.y + 0.3, mid.z, 4, .4, .2, .4, .10);
        }
    }

    private static void star(ServerLevel s, int age, Vec3 start, Vec3 axis) {
        chargeNearbyPylons(s, start, 17.5);
        for (int i = 0; i < 6; i++) {
            double a = Battle.ray(i, age >= 24);
            Vec3 ray = axis.yRot((float) a);
            for (int d = 3; d <= 16; d += 3) {
                Vec3 m = start.add(ray.scale(d));
                s.sendParticles(ParticleTypes.END_ROD, m.x, m.y + 0.5, m.z, 2, .2, .3, .2, .03);
                s.sendParticles(ParticleTypes.ELECTRIC_SPARK, m.x, m.y + 0.4, m.z, 3, .3, .2, .3, .04);
            }
        }
    }

    private void storm(ServerLevel s, StrikeZone zone) {
        Vec3 start = zone.origin();
        List<Vec3> marks = zone.marks();
        int age = zone.age();
        Move cast = zone.move();
        boolean wave = StrikeZone.wave(cast, age);
        Vec3 center = marks.isEmpty() ? start : marks.getFirst();
        if (age == 0) {
            skyBolt(s, center);
            chargeNearbyPylons(s, center, 7.0);
            s.sendParticles(BLUE_ICE_SHARD, center.x, center.y + 0.4, center.z, 14, 1.5, .5, 1.5, .16);
            s.sendParticles(ParticleTypes.SMALL_GUST, center.x, center.y + 0.8, center.z, 2, .5, .2, .5, .04);
        } else if (age == 24) {
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2;
                Vec3 bp = center.add(7.5 * Math.cos(a), 0, 7.5 * Math.sin(a));
                skyBolt(s, bp);
                chargeNearbyPylons(s, bp, 6.0);
            }
            FrostPattern.emit(s, Shape.ICE, center, 7.5);
        } else if (cast == Move.ECLIPSE && age == Battle.SLAM) {
            skyBolt(s, start);
            chargeNearbyPylons(s, start, 12.0);
            exchanges.spawnUpdraft(start.x + 5.5, start.y, start.z);
            s.sendParticles(ParticleTypes.SONIC_BOOM, start.x, start.y + 1.2, start.z, 1, 0, 0, 0, 0);
            s.sendParticles(ICE_PILLAR, start.x, start.y + 0.2, start.z, 20, 2.2, .2, 2.2, .22);
            s.sendParticles(BLUE_ICE_SHARD, start.x, start.y + 0.5, start.z, 24, 2.2, .6, 2.2, .20);
            s.sendParticles(ParticleTypes.SMALL_GUST, start.x, start.y + 0.9, start.z, 3, 1.2, .3, 1.2, .05);
        } else if (age == Battle.AFTERSHOCK) {
            for (int i = 0; i < 6; i++) {
                double a = Battle.ray(i, false);
                for (int r = 3; r <= Battle.FAULT_END; r += 3) {
                    Vec3 v = start.add(r * Math.sin(a), .25, r * Math.cos(a));
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 4, .42, .38, .42, .09);
                }
            }
        } else if (wave && age == Battle.FAULT_WARNING) {
            dragon.soundAt(s, start, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.35F, .66F);
        } else if (wave && age % 2 == 0) {
            FrostPattern.emit(s, Shape.SLAM, start, Battle.wave(age - Battle.SLAM));
        }
    }
}
