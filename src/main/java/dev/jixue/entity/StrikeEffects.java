package dev.jixue.entity;

import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.FrostPattern.Shape;
import dev.jixue.combat.FrostPattern;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StrikeZone;
import dev.jixue.network.LightningBeam;
import dev.jixue.world.ModBlocks;
import java.util.List;
import net.minecraft.core.particles.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Server effects and arena interactions emitted once per strike frame, independent of the target count. */
public final class StrikeEffects {
    public static final BlockParticleOption BLUE_ICE_SHARD = new BlockParticleOption(ParticleTypes.BLOCK,
            Blocks.BLUE_ICE.defaultBlockState());
    static final BlockParticleOption ICE_PILLAR = new BlockParticleOption(ParticleTypes.DUST_PILLAR,
            Blocks.PACKED_ICE.defaultBlockState());
    public static final DustColorTransitionOptions FROST_SPARK = new DustColorTransitionOptions(0x7AFFEE, 0xFFBD56,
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
        case SKYFALL -> {
            if (age == Battle.SKY_IMPACT) {
                dragon.emitCue(Presentation.SLAM_ECLIPSE, start);
                dragon.soundAt(s, start, DragonVoice.SLAM, 1.65F, .74F);
                stormBolt(s, start);
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    s.sendParticles(BLUE_ICE_SHARD, start.x + 3.5 * Math.cos(a), start.y + .2,
                            start.z + 3.5 * Math.sin(a), 5, .35, .25, .35, .23);
                }
                chargeNearbyPylons(s, start, 14);
            }
            if (age % 2 == 0)
                FrostPattern.emit(s, Shape.SLAM, start, Battle.wave(age - Battle.SKY_IMPACT));
        }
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

    public static void skyBolt(ServerLevel s, Vec3 pos) {
        LightningBolt bolt = new LightningBolt(EntityTypes.LIGHTNING_BOLT, s);
        bolt.setVisualOnly(true);
        bolt.setSilent(true); // Four bolts in a ring share one local strike sound.
        bolt.setPos(pos.x, pos.y, pos.z);
        s.addFreshEntity(bolt);
    }

    // An in-fight stroke has an exact ground contact. Send it once rather
    // than spawning a sky-high flashing lightning entity on every contact.
    static void stormBolt(ServerLevel s, Vec3 pos) {
        FrostPattern.emit(s, Shape.BOLT, pos, 32);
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
        if (age == Battle.DASH_WAKE) {
            if (!dragon.lastStand() && zone.rush().length() >= 5)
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
        if (Battle.biting(age)) {
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, head.x, dragon.getEyeY() - 0.2, head.z, 5, .6, .35, .6, .05);
            if (age % 3 == 0)
                s.sendParticles(ParticleTypes.SMALL_GUST, head.x, head.y + 0.6, head.z, 1, .25, .15, .25, .02);
        }
        if (age == Battle.FIRST_WAKE || age == Battle.RETURN_WAKE)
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
            s.sendParticles(BLUE_ICE_SHARD, v.x, v.y + .25, v.z, 7, .86, .18, .86, .08);
            s.sendParticles(ParticleTypes.SNOWFLAKE, v.x, v.y + .28, v.z, 6, .84, .25, .84, .06);
        }
    }

    private void thunder(ServerLevel s, int age, List<Vec3> marks, int phase, double orbit) {
        stormBolt(s, marks.getFirst());
        for (Vec3 v : marks) {
            chargeNearbyPylons(s, v, 6.5);
            if (age == Battle.BOLT_INTERVAL * 2)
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
        if (phase >= 2 && age == Battle.TAIL_IMPACT + 2 && !dragon.lastStand())
            exchanges.spawnUpdraft(start.x + axis.x * 7.0, start.y, start.z + axis.z * 7.0);
        for (int j = -16; j <= 16; j += 4) {
            Vec3 ray = axis.yRot((float) (Battle.SWEEP * j / 16));
            Vec3 m = start.add(ray.scale(Battle.tailFront(age)));
            s.sendParticles(BLUE_ICE_SHARD, m.x, m.y + .3, m.z, 3, .5, .25, .5, .12);
        }
    }

    private void ring(ServerLevel s, int age, Vec3 start) {
        if (age == Battle.VORTEX_REPEAT && !dragon.lastStand())
            exchanges.spawnUpdraft(start.x, start.y, start.z);
        FrostPattern.emit(s, Shape.VORTEX, start, 12);
        s.sendParticles(ParticleTypes.END_ROD, start.x, start.y + 1.2, start.z, 12, 4.0, 0.8, 4.0, .05);
    }

    private void wave(ServerLevel s, StrikeZone zone, int phase, float castYaw) {
        Vec3 start = zone.origin(), axis = zone.axis();
        int age = zone.age();
        if (Battle.Move.WAVE.pulse(age)) {
            if (age == Battle.SECOND_CLAW && !dragon.lastStand())
                exchanges.spawnUpdraft(start.x + axis.x * 4.5, start.y, start.z + axis.z * 4.5);
            s.sendParticles(ICE_PILLAR, start.x, start.y + 0.2, start.z, 14, 1.5, .2, 1.5, .18);
            s.sendParticles(BLUE_ICE_SHARD, start.x, start.y + 0.4, start.z, 18, 1.6, .5, 1.6, .18);
            s.sendParticles(ParticleTypes.SMALL_GUST, start.x, start.y + 0.7, start.z, 2, .8, .2, .8, .05);
            if (age == Battle.SECOND_CLAW && (phase == 3 || dragon.isAscended())) {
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

    // The client draws the moving stream from its interpolated jaw. Only the
    // drifting powder at contact needs to outlive that geometry.
    private static void frost(ServerLevel s, Vec3 beamDir, Vec3 start) {
        for (int i = 4; i <= 16; i += 4) {
            Vec3 mid = start.add(beamDir.scale(i));
            s.sendParticles(ParticleTypes.SNOWFLAKE, mid.x, mid.y + .28, mid.z, 3, .32, .2, .32, .045);
        }
    }

    private static void star(ServerLevel s, int age, Vec3 start, Vec3 axis) {
        chargeNearbyPylons(s, start, 17.5);
        for (int i = 0; i < 6; i++) {
            double a = Battle.ray(i, age >= Battle.SECOND_BLOOM);
            Vec3 ray = axis.yRot((float) a);
            for (int d = 7; d <= Battle.STAR_REACH; d += 9) {
                Vec3 m = start.add(ray.scale(d));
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
            stormBolt(s, center);
            chargeNearbyPylons(s, center, 7.0);
            s.sendParticles(BLUE_ICE_SHARD, center.x, center.y + 0.4, center.z, 14, 1.5, .5, 1.5, .16);
            s.sendParticles(ParticleTypes.SMALL_GUST, center.x, center.y + 0.8, center.z, 2, .5, .2, .5, .04);
        } else if (age == Battle.SECOND_BLOOM) {
            for (int i = 0; i < 4; i++) {
                double a = i * Math.PI / 2;
                Vec3 bp = center.add(7.5 * Math.cos(a), 0, 7.5 * Math.sin(a));
                stormBolt(s, bp);
                chargeNearbyPylons(s, bp, 6.0);
            }
            FrostPattern.emit(s, Shape.ICE, center, 7.5);
        } else if (cast == Move.ECLIPSE && age == Battle.SLAM) {
            stormBolt(s, start);
            chargeNearbyPylons(s, start, 12.0);
            // The central column follows the cast itself and vanishes on interruption.
            s.sendParticles(ParticleTypes.SONIC_BOOM, start.x, start.y + 9, start.z, 1, 0, 0, 0, 0);
            for (int i = 0; i < 6; i++) {
                if (Battle.cutRay(zone.cut(), i))
                    continue;
                double a = Battle.ray(i, false);
                s.sendParticles((i & 1) == 0 ? ICE_PILLAR : BLUE_ICE_SHARD,
                        start.x + 3.2 * Math.sin(a), start.y + .36, start.z + 3.2 * Math.cos(a), 5, .48, .3, .48, .15);
            }
        } else if (age == Battle.AFTERSHOCK) {
            for (int i = 0; i < 6; i++) {
                if (Battle.cutRay(zone.cut(), i))
                    continue;
                double a = Battle.ray(i, false);
                for (int r = 3; r <= Battle.FAULT_END; r += 3) {
                    Vec3 v = start.add(r * Math.sin(a), .25, r * Math.cos(a));
                    s.sendParticles(ParticleTypes.ELECTRIC_SPARK, v.x, v.y, v.z, 4, .42, .38, .42, .09);
                }
            }
        } else if (wave && age == Battle.FAULT_WARNING) {
            dragon.soundAt(s, start, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.35F, .66F);
        } else if (wave && zone.cut() == 0 && age % 2 == 0) {
            FrostPattern.emit(s, Shape.SLAM, start, Battle.wave(age - Battle.SLAM));
        }
    }

    // One attack accent per pulse. Ground attacks originate at the danger zone, even during ascent.
    void pulseSound(ServerLevel s, Move cast, int age, Vec3 launch, Vec3 goal, List<Vec3> marks) {
        switch (cast) {
        case DASH, LANCE -> {
            if (age == 0 || age == Battle.RETURN_BITE)
                dragon.playSound(age == 0 ? DragonVoice.FANG : DragonVoice.RETURN, .94F, 1F);
            else {
                Vec3 wake = cast == Move.DASH ? launch.lerp(marks.getFirst(), .65)
                        : age == Battle.RETURN_WAKE ? marks.getLast() : marks.getFirst();
                dragon.soundAt(s, wake, SoundEvents.LIGHTNING_BOLT_IMPACT, age == Battle.FIRST_WAKE ? .48F : .85F, 1.12F);
            }
        }
        case TAIL -> dragon.playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 1.62F, .56F);
        case FROST -> dragon.playSound(SoundEvents.BREEZE_SHOOT, 1.55F, .55F);
        case WAVE -> {
            dragon.soundAt(s, launch, SoundEvents.DRAGON_FIREBALL_EXPLODE, 1.35F, age == 0 ? .88F : .66F);
            dragon.soundAt(s, launch, SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), .95F, .56F);
            dragon.emitCue(Presentation.SLAM_WAVE, launch);
        }
        case RING -> dragon.playSound(SoundEvents.BREEZE_SLIDE, 1.42F, age == 0 ? .67F : 1.04F);
        case STAR -> dragon.playSound(SoundEvents.CONDUIT_ATTACK_TARGET, 1.6F, age == 0 ? .76F : 1.11F);
        case HAIL -> dragon.soundAt(s, marks.getFirst(), WhiteDragon.ICE_CRACK, 1.2F, age == 0 ? .71F : .95F);
        case THUNDER -> dragon.soundAt(s, marks.getFirst(), age == Battle.BOLT_INTERVAL * 2 ? SoundEvents.LIGHTNING_BOLT_THUNDER
                : SoundEvents.LIGHTNING_BOLT_IMPACT, 1.22F, age == Battle.BOLT_INTERVAL ? 1.14F : .84F);
        case PETAL, ECLIPSE -> {
            if (age == Battle.SLAM) {
                dragon.soundAt(s, launch, DragonVoice.SLAM, 1F, 1F);
                dragon.soundAt(s, launch, SoundEvents.WARDEN_SONIC_BOOM, .62F, .58F);
                dragon.emitCue(Presentation.SLAM_ECLIPSE, launch);
            } else if (age == Battle.AFTERSHOCK) {
                dragon.soundAt(s, launch, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.46F, .79F);
                dragon.emitCue(Presentation.AFTERSHOCK, launch);
            } else
                dragon.soundAt(s, marks.getFirst(), SoundEvents.LIGHTNING_BOLT_IMPACT, 1.24F, age == 0 ? 1.08F : .72F);
        }
        }
    }

    void warning(ServerLevel s, AttackCycle attack, Vec3 launch, Vec3 axis, Vec3 goal, List<Vec3> marks) {
        Move cast = attack.move();
        if (attack.remaining() > cast.lead)
            return;
        Vec3 start = dragon.castOrigin();
        boolean electric = attack.remaining() < 11;
        s.sendParticles(ParticleTypes.END_ROD, dragon.getX(), dragon.getEyeY(), dragon.getZ(), 3, .55, .45, .55, .02);
        s.sendParticles(ParticleTypes.ENCHANT, dragon.getX(), dragon.getEyeY() + 0.4, dragon.getZ(), 5, .8, .5, .8, .15);
        if (cast == Move.CYCLONE || cast == Move.REBOUND)
            return;
        switch (cast.warning) {
        case LANE -> new FrostPattern(Shape.LANE, start, Battle.rushWidth(cast, dragon.bodyScale()), electric,
                axis, goal.subtract(launch).horizontalDistance()).send(s);
        case BREATH -> new FrostPattern(Shape.BREATH, start, Battle.FROST_REACH, electric, axis, 0).send(s);
        case SWEEP -> new FrostPattern(Shape.SWEEP, start, 15, electric, axis, 0).send(s);
        case VORTEX -> new FrostPattern(Shape.RING, start, 12, electric, Vec3.ZERO, 0).send(s);
        case MARKS -> {
            for (Vec3 v : marks)
                new FrostPattern(Shape.MARK, v, cast == Move.HAIL ? Battle.HAIL_RADIUS : Battle.THUNDER_RADIUS, electric, Vec3.ZERO, 0).send(s);
        }
        }
    }
}
