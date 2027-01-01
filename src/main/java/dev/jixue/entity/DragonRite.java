package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.combat.FrostPattern;
import dev.jixue.combat.FrostPattern.Shape;
import dev.jixue.combat.Presentation;
import dev.jixue.content.BossSounds;
import dev.jixue.flight.Descent;
import dev.jixue.flight.PursuitPath;
import dev.jixue.network.LightningBeam;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.RuinCourt;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.entity.StrikeEffects.chargeNearbyPylons;
import static dev.jixue.entity.StrikeEffects.stormBolt;

/** Server-side descent, entrance circuit and phase transition. */
final class DragonRite {
    private final WhiteDragon dragon;
    private final DragonSteering steering;
    private final DragonManeuvers maneuvers;
    private final FrostDome dome = new FrostDome();
    private Vec3 center;
    private double bearing;
    private int hand, duration;
    int remaining;

    DragonRite(WhiteDragon dragon, DragonSteering steering, DragonManeuvers maneuvers) {
        this.dragon = dragon;
        this.steering = steering;
        this.maneuvers = maneuvers;
    }

    void start(int ticks) { remaining = duration = ticks; }
    void melt(ServerLevel level) { dome.melt(level); }

    boolean entering() {
        return dragon.phase == 1 && remaining > 0 && (duration == PursuitPath.ENTRY_TICKS || dragon.arrivalAge() >= 0);
    }

    private void circuit(ServerLevel level, Vec3 center, int age) {
        Vec3 path = center.add(PursuitPath.entrance(age));
        Vec3 aim = center.add(PursuitPath.entrance(age + 2));
        Vec3 desired = aim.subtract(path).scale(.5).add(path.subtract(dragon.position()).scale(.22));
        if (desired.lengthSqr() > 4.84)
            desired = desired.normalize().scale(2.2);
        steering.drive(desired, .23, .52, .008);
        steering.look(steering.velocity, 11f, 2.1f);
        if (age == 26 || age == 95 || age == 165)
            dragon.soundAt(level, dragon.position(), SoundEvents.ENDER_DRAGON_FLAP, 2.5f, .55f);
        if (age == 177) {
            BlockPos roof = dragon.altarPos.offset(24, 31, 24);
            if (level.isLoaded(roof) && ModBlocks.isRuinBlock(level.getBlockState(roof)))
                dragon.setFooting(roof);
        }
        BlockPos roof = dragon.footing();
        if (!roof.equals(BlockPos.ZERO)) {
            if (age >= 207 || !level.isLoaded(roof) || !ModBlocks.isRuinBlock(level.getBlockState(roof))) {
                dragon.setFooting(BlockPos.ZERO);
            } else if (age >= 191 && age <= 198) {
                Vec3 top = Vec3.atBottomCenterOf(roof.above());
                if (age == 191)
                    dragon.soundAt(level, top, SoundEvents.ANVIL_LAND, 2.8f, .6f);
                if (age % 3 == 2)
                    LightningBeam.send(level, top, dragon.getEyePosition());
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, top.x, top.y, top.z, 8, 1, .55, 1, .2);
            }
        }
    }

    private void frostDome(ServerLevel s, Vec3 foe, int age) {
        if (age == 0) {
            boolean court = dragon.altarPos != null && RuinCourt.active(s, dragon.altarPos, dragon.getUUID());
            center = court ? Vec3.atCenterOf(dragon.altarPos)
                    : new Vec3(foe.x, steering.terrainTop(s, foe.x, foe.z, foe.y), foe.z);
            bearing = Math.atan2(dragon.getZ() - center.z, dragon.getX() - center.x);
            // Join the spiral on the tangent we are already travelling along.
            hand = steering.velocity.horizontalDistanceSqr() > .09
                    ? PursuitPath.direction(dragon.position().subtract(center), steering.velocity, dragon.heading())
                    : maneuvers.orbitHand;
            maneuvers.resyncOrbit = true;
            if (dragon.phase == 3 && court)
                RuinCourt.breakChains(s, dragon.altarPos, dragon.getUUID());
            dome.begin(s, center, court, dragon.phase);
        }
        Vec3 waypoint = center.add(PursuitPath.riteOffset(dragon.phase, remaining, bearing, hand));
        Vec3 ahead = center.add(PursuitPath.riteOffset(dragon.phase, Math.max(0, remaining - 4), bearing, hand));
        steering.followSpiral(steering.safePoint(s, waypoint, 5), ahead.subtract(waypoint).scale(.25));
        steering.look(remaining <= Battle.DOME_RAIN + 20 ? center.subtract(dragon.position()) : steering.velocity, 10, 1.8F);
        if (dome.tick(s, dragon, dragon.nearbyPlayers, center, remaining, dragon.phase))
            dragon.markPlayerHit();
        if (--remaining == 0) {
            // Taking cover during the dome isn't circling. Start the new
            // phase with fresh movement, repetition and recovery history.
            dragon.endDome(s);
        }
    }

    void tick(ServerLevel s, List<LivingEntity> foes, Vec3 foe) {
        int age = duration - remaining;
        dragon.sync.clock = remaining;
        int arrival = dragon.arrivalAge();
        if (arrival >= 0) {
            arrive(foes, arrival);
            return;
        }
        if (entering())
            circuit(s, foe, age);
        else if (dragon.phase >= 2) {
            frostDome(s, foe, age);
            return;
        } else if (remaining > 24) {
            Vec3 above = PursuitPath.ahead(dragon.position(), foe, maneuvers.orbitHand, 16.5, 18.5, false);
            steering.cruise(steering.safePoint(s, above, 6.0), 1.25, .14, 3.0, 9.5F, 1.8F);
        }
        if (remaining <= 24)
            roar(s, foes, foe);
        if (age % 3 == 0)
            s.sendParticles(ParticleTypes.SNOWFLAKE, dragon.getX(), dragon.getEyeY(), dragon.getZ(), 8, 2.7, 1.7, 2.7, .14);
        if (--remaining == 0)
            dragon.checkStance(s);
    }

    private void arrive(List<LivingEntity> foes, int arrival) {
        steering.velocity = Vec3.ZERO;
        if (arrival == Descent.STOP - 12) {
            double closest = Double.POSITIVE_INFINITY;
            for (LivingEntity foeEntity : foes) {
                if (foeEntity instanceof ServerPlayer player && player.distanceToSqr(dragon) < closest) {
                    closest = player.distanceToSqr(dragon);
                    dragon.watch(player.getId());
                }
            }
        }
        if (arrival == Descent.ROAR) {
            dragon.showBar();
            dragon.emitCue(Presentation.ROAR_BLAST, dragon.getEyePosition());
            dragon.playSound(BossSounds.ARRIVAL_CALL, 1.45F, .91F);
        }
        if (arrival >= Descent.END) {
            steering.velocity = Descent.exitVelocity(dragon.heading());
            maneuvers.openingBankUntil = dragon.tickCount + Descent.BANK_TICKS;
            steering.accel = Vec3.ZERO;
            remaining = 0;
            dragon.showBar();
            dragon.endArrival();
            dragon.watch(-1);
        } else
            dragon.sync.clock = remaining = Descent.END - arrival;
    }

    private void roar(ServerLevel s, List<LivingEntity> foes, Vec3 foe) {
        if (remaining == 24) {
            dragon.sync.flash = 24;
            dragon.playSound(DragonVoice.CHALLENGE, 1.15F, 1.05F - .06F * dragon.phase);
            dragon.soundAt(s, dragon.getEyePosition(), SoundEvents.WARDEN_SONIC_BOOM, .72F, .52F);
            dragon.soundAt(s, dragon.getEyePosition(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.35F, .46F);
            dragon.emitCue(Presentation.ROAR_BLAST, dragon.getEyePosition());
            s.sendParticles(ParticleTypes.GUST, dragon.getX(), dragon.getEyeY(), dragon.getZ(), 6, 2.2, 1.1, 2.2, .12);
            s.sendParticles(ParticleTypes.END_ROD, dragon.getX(), dragon.getEyeY(), dragon.getZ(), 20, 2.0, 1.4, 2.0, .20);
            // Sovereign Thunder Crown: symmetrical perimeter sky-bolts that announce authority & charge pylons.
            int crownBolts = dragon.isAscended() ? 6 : 3;
            for (int b = 0; b < crownBolts; b++) {
                double a = maneuvers.orbit + b * (Math.PI * 2.0 / crownBolts);
                Vec3 bolt = foe.add(13.0 * Math.sin(a), 0, 13.0 * Math.cos(a));
                stormBolt(s, bolt);
                chargeNearbyPylons(s, bolt, 6.5);
            }
            dragon.soundAt(s, foe, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.45F, .70F);
            if (dragon.isAscended()) {
                for (LivingEntity f : foes) {
                    Vec3 away = f.position().subtract(dragon.position()).horizontal();
                    if (away.lengthSqr() > 28 * 28 || away.lengthSqr() < 1e-4 || !dragon.hasLineOfSight(f))
                        continue;
                    f.push(away.normalize().scale(.68).add(0, .26, 0));
                    if (f instanceof ServerPlayer sp)
                        sp.syncVelocity = true;
                }
            }
        }
        double radius = (25 - remaining) * .98;
        if (remaining % 3 == 0)
            FrostPattern.emit(s, Shape.ROAR, new Vec3(dragon.getX(), foe.y + .65, dragon.getZ()), radius);
        // Sweeping high-altitude predatory glide under the roar crest (velocity-aligned, zero spine fold).
        if (!entering()) {
            Vec3 descent = PursuitPath.ahead(dragon.position(), foe, maneuvers.orbitHand, 19, 22, false);
            steering.cruise(steering.safePoint(s, descent, 5.0), .76, .10, 2.8, 8.5F, 1.5F);
        }
    }
}
