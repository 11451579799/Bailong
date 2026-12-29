package dev.jixue.entity;

import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StrikeZone;
import dev.jixue.flight.Descent;
import dev.jixue.flight.Flight;
import dev.jixue.flight.PursuitPath;
import dev.jixue.math.Easing;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Plans the strike footprint and flies the same path through windup and contact. */
final class DragonManeuvers {
    private final WhiteDragon dragon;
    private final AttackCycle attack;
    private final DragonSteering steering;
    private final TargetMotion tracking;
    private final CombatMechanics.ExchangeTracker exchanges;

    final List<Vec3> marks = new ArrayList<>(6);
    Vec3 goal, axis = new Vec3(0, 0, 1), launch = Vec3.ZERO, dashStart = Vec3.ZERO, trap;
    UUID aerialTarget;
    float castYaw;
    double ground, orbit;
    int orbitHand = 1, openingBankUntil;
    private int flybyTicks, flybyCooldown;
    boolean breaching, resyncOrbit;
    private Vec3 dashP0 = Vec3.ZERO, dashP1 = Vec3.ZERO, dashP2 = Vec3.ZERO;
    private Vec3 lanceStart2 = Vec3.ZERO, lanceGoal2 = Vec3.ZERO;
    private float lanceYaw2;
    private double skyfallBearing;
    private Vec3 flybyGoal;
    private boolean gustFired;

    DragonManeuvers(WhiteDragon dragon, AttackCycle attack, DragonSteering steering, TargetMotion tracking,
            CombatMechanics.ExchangeTracker exchanges) {
        this.dragon = dragon;
        this.attack = attack;
        this.steering = steering;
        this.tracking = tracking;
        this.exchanges = exchanges;
    }

    void cancel() {
        aerialTarget = null;
        trap = goal = null;
        cancelFlyby();
        breaching = false;
    }

    void cancelFlyby() {
        flybyTicks = 0;
        flybyGoal = null;
    }

    void tickCooldown() {
        if (flybyCooldown > 0)
            flybyCooldown--;
    }

    Vec3 plan(ServerLevel s, Move cast, WhiteDragon.Engagement fight, boolean pillar, Vec3 answer) {
        // A call fixes the launch lane at the challenge point, even if the player dodges.
        Vec3 foe = answer == null ? fight.foe() : answer;
        if (flybyTicks > 0) {
            flybyTicks = 0;
            flybyCooldown = dragon.isAscended() ? 220 : 260;
        }
        double terrainFoe = steering.terrainTop(s, foe.x, foe.z, foe.y);
        ground = (Math.abs(foe.y - terrainFoe) < 2.5 ? terrainFoe : foe.y) + .17;
        if (dragon.lastStand())
            ground = (dragon.altarPos == null ? terrainFoe : dragon.altarPos.getY() + 1) + .17;
        if (answer != null)
            ground = foe.y + .17;
        if (dragon.chain.step() == Battle.Link.LANDING && Math.abs(terrainFoe - foe.y) <= 4)
            ground = terrainFoe + .17;
        planLaunch(s, cast, foe, answer != null);
        return aimAttack(s, cast, fight, pillar, answer);
    }

    private void planLaunch(ServerLevel s, Move cast, Vec3 foe, boolean called) {
        if (cast == Move.SKYFALL) {
            ground = steering.terrainTop(s, foe.x, foe.z, foe.y) + .17;
            launch = new Vec3(foe.x, ground, foe.z);
            skyfallBearing = Math.atan2(dragon.getZ() - foe.z, dragon.getX() - foe.x);
        } else if (cast == Move.FROST || cast == Move.RING) {
            launch = PursuitPath.spellAnchor(dragon.position(), foe, dragon.heading(), ground, cast == Move.FROST, dragon.phase, dragon.isAscended());
        } else if (cast.lowPass()) {
            Vec3 toFoeH = foe.subtract(dragon.position()).horizontal();
            Vec3 velH = steering.velocity.horizontal();
            Vec3 glideDir = steering.velocity.horizontalDistanceSqr() > .0025 ? velH.normalize()
                    : Vec3.directionFromRotation(0, dragon.heading());
            double range = toFoeH.length();
            Vec3 toward = range > .01 ? toFoeH.normalize() : glideDir;
            Vec3 side = new Vec3(-toward.z, 0, toward.x);
            if (side.dot(glideDir) < 0)
                side = side.scale(-1);
            double inward = Math.clamp(range - 8, 0, cast == Move.WAVE ? 10 : 4);
            double targetY = ground + (dragon.lastStand() ? 2.2 : switch (cast) {
            case TAIL -> 4.6;
            case WAVE -> 11.5;
            case DASH, LANCE -> breaching ? 5.6 : 10.5;
            default -> throw new IllegalStateException("Missing pass height for " + cast);
            });
            dashP0 = dragon.position();
            Vec3 raw = dashP0.add(side.scale(Math.clamp(attack.remaining() * .12, 2.8, 4.4))).add(toward.scale(inward));
            if (cast == Move.WAVE && breaching)
                raw = foe;
            if (cast == Move.TAIL) {
                // Enter on a tangent and leave enough space for the sweeping arc.
                raw = foe.subtract(toward.scale(Math.clamp(range, 8.5, 11.5))).add(side.scale(5.4));
            }
            if (cast == Move.WAVE && !breaching) {
                // The shock travels to the player. Keep both impacts to one
                // side, so the camera can see the front edge approach.
                Vec3 mark = dragon.chain.step() == Battle.Link.LANDING ? foe.add(tracking.lead(9)) : foe;
                raw = mark.subtract(toward.scale(9.6)).add(side.scale(2.5));
                Vec3 clear = CourtLanding.CLAW.find(dragon, s, dragon.altarPos, raw, mark, ground + .32);
                if (clear != null)
                    raw = clear;
            }
            if (dragon.chain.step() == Battle.Link.RETURN)
                raw = dragon.position().add(glideDir.scale(3)).add(side.scale(orbitHand * 3.5));
            if (dragon.lastStand() && (cast == Move.DASH || cast == Move.LANCE))
                raw = foe.subtract(toward.scale(11)).add(side.scale(orbitHand * 2.5));
            if (called)
                raw = foe.subtract(toward.scale(13.5)).add(side.scale(2.4));
            launch = steering.safePoint(s, new Vec3(raw.x, targetY, raw.z), dragon.lastStand() ? .8 : cast == Move.TAIL ? 2.2 : 3.8);
            dashP1 = steering.safePoint(s, dashP0.add(glideDir.scale(5.2)).add(0, 2.0, 0), 3.2);
        } else if (cast == Move.ECLIPSE) {
            launch = foe;
        } else
            launch = dragon.position();
        dragon.sync.x = launch.x;
        dragon.sync.z = launch.z;
    }

    private Vec3 aimAttack(ServerLevel s, Move cast, WhiteDragon.Engagement fight, boolean pillar, Vec3 answer) {
        Vec3 foe = fight.foe();
        double leadTicks = CombatMechanics.leadTicks(cast, dragon.phase, dragon.isAscended());
        Vec3 predictedFoe = answer == null ? foe.add(tracking.lead(leadTicks)) : answer;
        Vec3 delta = predictedFoe.subtract(launch).horizontal();
        axis = delta.lengthSqr() < .0001 ? Vec3.directionFromRotation(0, dragon.heading()) : delta.normalize();
        if (cast == Move.DASH)
            dashP2 = steering.safePoint(s, launch.subtract(axis.scale(2.8)), 2.6);
        else if (cast == Move.TAIL)
            dashP2 = launch.add(dashP0.subtract(launch).horizontal().scale(.42)).add(0, 1.6, 0);
        else if (cast.lowPass())
            dashP2 = steering.safePoint(s, launch.subtract(axis.scale(4.2)), 2.5);
        castYaw = (float) Math.toDegrees(Math.atan2(-axis.x, axis.z));
        dragon.sync.yaw = castYaw;
        goal = new Vec3(foe.x - axis.x * 2.8, ground + 1.45, foe.z - axis.z * 2.8);
        marks.clear();
        trap = null;
        marks.add(predictedFoe.add(0, .18, 0));
        if (dragon.chain.step() == Battle.Link.FENCE) {
            // Both sigils are real impact zones. Leave an open channel between the ice banks.
            trap = predictedFoe;
            Vec3 along = tracking.drift().lengthSqr() > .012 ? tracking.drift().normalize() : axis;
            Vec3 side = new Vec3(along.z, 0, -along.x).scale(3.55);
            marks.clear();
            marks.add(trap.add(side));
            marks.add(trap.subtract(side));
        } else if (cast == Move.HAIL) {
            for (LivingEntity f : fight.foes())
                if (f != fight.target() && marks.size() < 4 && dragon.hasLineOfSight(f))
                    marks.add(f.position().add(f.getDeltaMovement().horizontal().scale(leadTicks * .7)).add(0, .18, 0));
            if (dragon.phase >= 2)
                marks.add(marks.getFirst().add(3.4, 0, 1.65));
            if (dragon.phase == 3 || dragon.isAscended())
                marks.add(marks.getFirst().add(-3.4, 0, -1.65));
        } else if (cast == Move.PETAL || cast == Move.STAR)
            trap = predictedFoe;
        if (cast == Move.DASH)
            goal = new Vec3(predictedFoe.x + axis.x * 3.0, ground + (pillar && breaching ? -2.4 : .48),
                    predictedFoe.z + axis.z * 3.0);
        if (cast == Move.LANCE)
            goal = new Vec3(predictedFoe.x + axis.x * 6.5 + axis.z * 1.1, ground + (pillar && breaching ? -2.4 : .88),
                    predictedFoe.z + axis.z * 6.5 - axis.x * 1.1);
        if (cast == Move.DASH || cast == Move.LANCE) {
            marks.clear();
            marks.add(goal);
        }
        syncSigils();
        return predictedFoe;
    }

    void aimAerial(ServerPlayer target) {
        aerialTarget = target.getUUID();
        launch = target.position();
        ground = launch.y;
        dragon.sync.x = launch.x;
        dragon.sync.z = launch.z;
        dragon.sync.yaw = 0;
        marks.clear();
        marks.add(launch);
        syncSigils();
    }

    void aimBolt(Vec3 foe) {
        double lead = CombatMechanics.leadTicks(Move.THUNDER, dragon.phase, dragon.isAscended());
        marks.clear();
        marks.add(foe.add(tracking.lead(lead)).add(0, .18, 0));
        syncSigils();
    }

    void clearMarks() {
        if (!marks.isEmpty()) {
            marks.clear();
            syncSigils();
        }
    }

    private void syncSigils() {
        boolean lance = attack.move() == Move.LANCE && attack.stage() == AttackCycle.Stage.ACTIVE && marks.size() == 2;
        dragon.sync.updateSigils(marks, launch, ground, lance, lanceStart2, lanceGoal2);
    }

    void alignOrbit(Vec3 foe) {
        if (!resyncOrbit)
            return;
        orbitHand = PursuitPath.direction(dragon.position().subtract(foe), steering.velocity, dragon.heading());
        orbit = Math.atan2(dragon.getZ() - foe.z, dragon.getX() - foe.x);
        resyncOrbit = false;
    }

    double stormHeight() {
        return PursuitPath.orbitHeight(dragon.phase, dragon.isAscended(), 1);
    }

    private double openingHeight(Vec3 foe, double normal) {
        if (dragon.tickCount >= openingBankUntil)
            return normal;
        int age = Descent.BANK_TICKS - (openingBankUntil - dragon.tickCount);
        double base = dragon.altarPos.getY() + .5 - foe.y;
        return base + Descent.bankHeight(age, normal - base);
    }

    void circleTarget(ServerLevel s, Vec3 foe, boolean low) {
        double swell = Math.sin(orbit * 1.15 + .5);
        orbit += low ? .022 : .028 + .0030 * dragon.phase;
        double radius = (low ? 11.5 + 1.2 * swell : (dragon.phase == 3 ? 17.5 : 19.5) + 2.8 * Math.sin(orbit * 0.95))
                + (dragon.bodyScale() - 1) * 5;
        double height = low ? 2.4 + .6 * swell + (dragon.bodyScale() - 1) * 1.8 : PursuitPath.orbitHeight(dragon.phase, dragon.isAscended(), swell);
        if (!low)
            height = openingHeight(foe, height);
        Vec3 wanted = PursuitPath.ahead(dragon.position(), foe, orbitHand, radius, height, low);
        if (wanted.distanceToSqr(dragon.home) > 54 * 54)
            wanted = wanted.lerp(dragon.home, .22);
        double diveBoost = Easing.smooth((dragon.getY() - wanted.y) / 5.0);
        double climbDrag = Easing.smooth((wanted.y - dragon.getY()) / 6.0);
        double speed = low
                ? .32 + .08 * Easing.smooth((dragon.distanceToSqr(foe) - 25) / 80)
                : .86 + .06 * dragon.phase + (dragon.isAscended() ? .08 : 0.0) + .16 * diveBoost - .05 * climbDrag;
        double maxAcc = low ? .038 : .135 + .018 * diveBoost;
        steering.cruise(steering.safePoint(s, wanted, low ? 1.6 : 5.5), speed, maxAcc, low ? 2.0 : 4.0, low ? 6.0f : 8.2f,
                low ? .95f : 1.35f);
    }

    void encircle(ServerLevel s, Vec3 foe) {
        orbit += (0.044 + 0.008 * dragon.phase + (dragon.isAscended() ? 0.008 : 0.0)) * orbitHand;
        double swell = Math.sin(orbit * 1.15);
        double verticalWave = Math.sin(orbit * 0.70 + 0.5);
        double radius = 19.2 + 5 * (dragon.bodyScale() - 1) - .4 * (dragon.phase - 1) + 2.2 * swell;
        double height = PursuitPath.orbitHeight(dragon.phase, dragon.isAscended(), verticalWave);
        height = openingHeight(foe, height);
        double speed = 0.96 + 0.065 * dragon.phase + (dragon.isAscended() ? 0.09 : 0.0);
        Vec3 ahead = PursuitPath.ahead(dragon.position(), foe, orbitHand, radius, height, false);
        boolean rising = ahead.y - dragon.getY() > 8;
        steering.cruise(steering.safePoint(s, ahead, 6), rising ? 1.52 : speed, rising ? .27 : .15, 2.6, 9.2F, 1.8F);
    }

    /** High-to-low predatory sky-dive pass: screams down from the clouds, drops an updraft, then rockets back skyward. */
    private void flyby(ServerLevel s, Vec3 foe, List<LivingEntity> foes) {
        if (flybyTicks == 0) {
            Vec3 line = foe.subtract(dragon.position()).horizontal();
            Vec3 dirH = line.lengthSqr() > 1e-4 ? line.normalize() : Vec3.directionFromRotation(0, dragon.heading());
            flybyGoal = foe.add(dirH.scale(16)).add(0, 24, 0);
            flybyTicks = 32;
            gustFired = false;
            dragon.emitCue(Presentation.DIVE_LOCK, dragon.position());
            dragon.playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .55F);
            dragon.playSound(SoundEvents.BREEZE_SLIDE, 1.65F, .58F);
        }
        // A single overhead pass during hail. Reserve shoulder-height passes for melee.
        double clearance = 9.5 + (dragon.bodyScale() - 1) * 3;
        Vec3 waypoint = flybyTicks > 15 ? foe.add(0, clearance, 0) : flybyGoal;
        steering.steer(steering.safePoint(s, waypoint, 8.5), dragon.isAscended() ? 1.48 : 1.36, 0.14, 3.0);
        if (steering.velocity.horizontalDistanceSqr() > 0.006)
            steering.look(steering.velocity, 9.5F, 1.6F);
        if (!gustFired && dragon.position().subtract(foe).horizontalDistanceSqr() < 6.0 * 6.0
                && Math.abs(dragon.getY() - foe.y - clearance) < 4.5) {
            gustFired = true;
            dragon.playSound(DragonVoice.FANG, .95F, .82F);
            dragon.soundAt(s, dragon.position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.25F, .52F);
            dragon.emitCue(Presentation.FLYBY_GUST, dragon.position());
            exchanges.spawnUpdraft(dragon.getX(), ground, dragon.getZ());
            s.sendParticles(ParticleTypes.GUST, dragon.getX(), dragon.getY() - .6, dragon.getZ(), 6, 2.1, .6, 2.1, .10);
            Vec3 gustDir = steering.velocity.horizontalDistanceSqr() > 1e-4 ? steering.velocity.horizontal().normalize() : axis;
            for (LivingEntity f : foes)
                if (StrikeZone.horizontalSq(dragon.position(), f.position()) < 6 * 6
                        && Math.abs(f.getY() - foe.y) < 4 && dragon.hasLineOfSight(f)) {
                    f.push(gustDir.scale(.34).add(0, .12, 0));
                    if (f instanceof ServerPlayer sp)
                        sp.syncVelocity = true;
                }
        }
        if (--flybyTicks == 0 || (flybyTicks < 14 && dragon.distanceToSqr(flybyGoal) < 4.0)) {
            flybyTicks = 0;
            flybyCooldown = dragon.isAscended() ? 220 : 260;
        }
    }

    void windMotion(ServerLevel s, Vec3 foe, List<LivingEntity> foes, int turn) {
        Move cast = attack.move();
        int wind = attack.remaining();
        boolean lunge = cast == Move.DASH || cast == Move.LANCE;
        if (cast == Move.SKYFALL) {
            Vec3 perch = launch.add(PursuitPath.skyfallOffset(attack.windupProgress(), skyfallBearing, orbitHand));
            steering.steer(steering.safePoint(s, perch, 4), 1.87, .32, 2);
            steering.look(wind < 10 ? launch.subtract(dragon.position()) : steering.velocity, 12, 2.2F);
            if (wind == 6)
                dragon.emitCue(Presentation.DIVE_LOCK, launch);
        } else if (cast == Move.CYCLONE || cast == Move.REBOUND) {
            if (s.getEntity(aerialTarget) instanceof ServerPlayer p && dragon.valid(p)
                    && (cast == Move.REBOUND || wind > 4)) {
                marks.set(0, p.position());
                syncSigils();
            }
            Vec3 delta = marks.getFirst().subtract(dragon.position()).horizontal();
            steering.look(delta, 13, 2.4F);
            steering.drive(delta.normalize().scale(cast == Move.CYCLONE ? .48 : .04), .24, .54, .15);
        } else if (cast == Move.FROST) {
            // Strafe across the mouth of the fan. Keep the warned footprint fixed.
            Vec3 side = new Vec3(axis.z, 0, -axis.x);
            Vec3 perch = launch.add(side.scale(-orbitHand * 2.5));
            steering.steer(steering.safePoint(s, perch, 8), 1.42, .235, 3.0);
            if (wind < 15)
                steering.lookYaw(castYaw, 12, 2.2F);
            else if (steering.velocity.horizontalDistanceSqr() > .005)
                steering.look(steering.velocity, 9, 1.6F);
        } else if (cast == Move.RING) {
            Vec3 perch = PursuitPath.ahead(dragon.position(), launch, orbitHand, 10.5, 0, false);
            steering.cruise(steering.safePoint(s, perch, 9), 1.48, .255, 2.8, 10F, 1.7F);
        } else if (cast.lowPass()) {
            double progress = attack.windupProgress();
            double bow = lunge ? Flight.coil(-wind) : 0;
            Vec3 target = DragonSteering.bezier(dashP0, dashP1, dashP2, launch, Easing.smooth(
                    progress * (lunge ? 1.52 : cast == Move.TAIL ? 1 : 1.15) + (cast == Move.TAIL ? .035 : .12)));
            if (cast == Move.WAVE && wind <= 9) {
                steering.plunge(new Vec3(launch.x, ground + .32, launch.z), wind);
            } else if (lunge && wind <= 14) {
                Vec3 tension = launch.subtract(dragon.position()).scale(.25);
                double mag = tension.length();
                if (mag > .62)
                    tension = tension.scale(.62 / mag);
                steering.drive(tension.scale(1. - bow), .32, .64, .08 + .22 * bow);
            } else {
                double descent = PursuitPath.descentSpeed(dragon.getY() - launch.y, wind - (lunge ? 11 : 0));
                if (descent > .55) {
                    // Gain speed in the dive, then hand control back to the normal aiming curve.
                    Vec3 down = launch.subtract(dragon.position()).normalize().scale(descent * 1.2);
                    steering.drive(down, .42, .46, .025);
                } else
                    steering.steer(steering.safePoint(s, target, cast == Move.TAIL ? 1.2 : 2.2), .88 + .22 * progress, .105, 3.0);
            }
            if (cast == Move.TAIL && wind <= 26)
                steering.lookYaw(castYaw, 8, 1.35F);
            else if (Battle.needsFacing(cast) && wind <= 12)
                steering.lookYaw(castYaw, 12, 2.2F);
            else if (steering.velocity.horizontalDistance() > .04)
                steering.look(steering.velocity, 8, 1.3F);
            else
                steering.yawVel *= .75F;
        } else if (cast == Move.THUNDER || cast == Move.ECLIPSE || cast == Move.STAR) {
            // High-altitude sweeping storm coil (always velocity-aligned to prevent crab-walk spine folds).
            double alt = stormHeight() - (cast == Move.ECLIPSE ? 2 : 0);
            Vec3 perch = PursuitPath.ahead(dragon.position(), foe, orbitHand, 15.0, alt, false);
            steering.cruise(steering.safePoint(s, perch, 6.0), 1.18, 0.18, 2.8, 8.5F, 1.6F);
        } else if (cast == Move.HAIL && (flybyTicks > 0 || turn % 3 == 1 && flybyCooldown == 0
                && attack.windupProgress() == 0 && wind >= 20 && dragon.getY() > foe.y + 19)) {
            flyby(s, foe, foes);
        } else if (cast == Move.PETAL || cast == Move.HAIL)
            encircle(s, foe);
        else
            circleTarget(s, foe, false);
    }

    /** Dynamic body motion during active multi-tick moves (not frozen in place). */
    void activeMotion(ServerLevel s, int age, Vec3 foe, List<LivingEntity> foes) {
        Move cast = attack.move();
        Vec3 originPos = dashStart != null ? dashStart : launch;
        double safeY = Math.max(originPos.y, ground + 2.4);
        Vec3 anchor = new Vec3(originPos.x, safeY, originPos.z);
        Vec3 right = new Vec3(axis.z, 0, -axis.x);
        switch (cast) {
        case SKYFALL -> {
            Vec3 center = launch.add(0, 1, 0);
            if (age <= Battle.SKY_IMPACT)
                steering.plunge(center, Battle.SKY_IMPACT - age);
            else
                steering.steer(center.add(right.scale(4)), .47, .18, 2);
        }
        case CYCLONE, REBOUND -> {
            steering.look(marks.getFirst().subtract(dragon.position()), 14, 2.4F);
            steering.drive(Vec3.ZERO, .22, .52, .15);
        }
        case DASH -> steering.charge(s, goal, age, cast.duration(), castYaw);
        case TAIL -> {
            steering.lookYaw(castYaw, 10F, 2.0F);
            double t = (double) age / Math.max(1, cast.duration());
            double whip = Math.sin(Math.PI * Math.pow(t, 0.72));
            Vec3 sway = new Vec3(anchor.x, ground + 2.4, anchor.z).add(right.scale(-0.95 * whip)).add(0, 0.35 * whip,
                    0);
            steering.steer(steering.safePoint(s, sway, 1.9), 0.20 + 0.24 * whip, 0.035 + 0.025 * whip, 1.8);
        }
        case FROST -> {
            double t = (double) age / Math.max(1, cast.duration());
            double sweepRad = Battle.breathAngle(age);
            steering.lookYaw(castYaw - (float) Math.toDegrees(sweepRad), 14F, 3.0F);
            Vec3 glide = launch.add(right.scale(orbitHand * (6.0 * t - 2))).add(0, 2.2 * t, 0);
            steering.steer(steering.safePoint(s, glide, 8), .76, .135, 2.0);
        }
        case RING -> {
            double u = (double) age / Math.max(1, cast.duration());
            Vec3 ringPos = PursuitPath.ahead(dragon.position(), launch, orbitHand, 10.5,
                    3.5 * u - 2.5 * Math.sin(Math.PI * u), false);
            steering.cruise(steering.safePoint(s, ringPos, 9), 1.16, .21, 2.4, 10.5F, 1.9F);
        }
        case WAVE -> {
            Vec3 floor = new Vec3(launch.x, ground + .32, launch.z);
            if (age < 2 || age >= Battle.SECOND_CLAW && age <= Battle.SECOND_CLAW + 2) {
                steering.plunge(floor, 0);
            } else if (age < Battle.SECOND_CLAW) {
                if (age == Battle.SECOND_CLAW - 7) {
                    dragon.emitCue(Presentation.DIVE_LOCK, dragon.position());
                    dragon.playSound(SoundEvents.ENDER_DRAGON_FLAP, 1.15F, 0.62F);
                }
                // Follow the beat directly. Cruise braking consumed most of
                // the short ascent and left the jaw on the ground for both hits.
                double lift = PursuitPath.clawVault(age + 1) * (dragon.lastStand() ? .22 : 1);
                Vec3 arc = floor.add(right.scale(orbitHand * .29 * lift)).subtract(axis.scale(.21 * lift));
                Vec3 course = arc.subtract(dragon.position()).horizontal().scale(.38);
                if (course.lengthSqr() > 1)
                    course = course.normalize();
                steering.drive(course.add(0, lift + floor.y - dragon.getY(), 0), .62, .72, .03);
                double vy = Math.clamp(floor.y + lift - dragon.getY(), -1.9, 1.9);
                steering.velocity = steering.velocity.with(Direction.Axis.Y, vy);
                steering.lookYaw(castYaw + orbitHand * (float) (3.2 * lift), 9.5f, 1.65f);
            } else {
                Vec3 exit = floor.add(right.scale(orbitHand * 7.5)).subtract(axis.scale(2.8)).add(0, dragon.lastStand() ? 1.5 : 12.5, 0);
                steering.steer(steering.safePoint(s, exit, dragon.lastStand() ? .7 : 4.0), 1.3, .26, 2.2);
                if (steering.velocity.horizontalDistanceSqr() > 0.01)
                    steering.look(steering.velocity, 10F, 2.0F);
            }
        }
        case LANCE -> {
            if (age < 14) {
                steering.charge(s, goal, age, 14, castYaw);
                if (age == 5) {
                    marks.clear();
                    marks.add(new Vec3(dragon.getX(), ground + 0.18, dragon.getZ()));
                    syncSigils();
                } else if (age == Battle.RETURN_LOCK) {
                    marks.add(new Vec3(dragon.getX(), ground + .18, dragon.getZ()));
                    // High aerial Immelmann / wingover turnaround before diving for pass #2.
                    lanceStart2 = goal.add(right.scale(6.2 * orbitHand)).add(0, dragon.lastStand() ? 1.1 : 7.8, 0);
                    Vec3 d2 = foe.subtract(lanceStart2).horizontal();
                    Vec3 ax2 = d2.lengthSqr() < 1e-4 ? axis.scale(-1) : d2.normalize();
                    lanceYaw2 = (float) Math.toDegrees(Math.atan2(-ax2.x, ax2.z));
                    lanceGoal2 = new Vec3(foe.x + ax2.x * 5.2, ground + .8, foe.z + ax2.z * 5.2);
                    syncSigils();
                    dragon.playSound(DragonVoice.EXPOSED, .98F, 1F);
                }
            } else if (age < Battle.RETURN_BITE) {
                if (age == Battle.RETURN_BITE - 2)
                    dragon.emitCue(Presentation.DIVE_LOCK, dragon.position());
                steering.steer(steering.safePoint(s, lanceStart2, dragon.lastStand() ? .8 : 4.5), 0.98, 0.18, 2.2);
                if (age < Battle.RETURN_BITE - 2 && steering.velocity.horizontalDistanceSqr() > 0.01)
                    steering.look(steering.velocity, 12F, 2.2F);
                else
                    steering.lookYaw(lanceYaw2, 14F, 2.6F);
            } else {
                steering.charge(s, lanceGoal2, age - Battle.RETURN_BITE, 13, lanceYaw2);
                if (age == 24) {
                    marks.add(new Vec3(dragon.getX(), ground + .18, dragon.getZ()));
                    syncSigils();
                }
            }
        }
        case HAIL -> {
            if (flybyTicks > 0)
                flyby(s, foe, foes);
            else
                circleTarget(s, foe, false);
            if (age == 1 && dragon.phase >= 2) {
                marks.clear();
                Vec3 pred = foe.add(0, 0.18, 0);
                marks.add(pred);
                marks.add(pred.add(3.2, 0, 1.8));
                marks.add(pred.add(-3.2, 0, -1.8));
                if (dragon.phase == 3 || dragon.isAscended())
                    marks.add(pred.add(1.8, 0, -3.2));
                syncSigils();
            }
        }
        case STAR -> {
            // High-altitude sovereign constellation wheel (velocity-aligned flight; skull gazes down via WATCH).
            orbit += (0.044 + 0.010 * dragon.phase) * orbitHand;
            Vec3 perch = new Vec3(launch.x + 15.5 * Math.cos(orbit), ground + stormHeight() + 2.5 * Math.sin(age * 0.14),
                    launch.z + 15.5 * Math.sin(orbit));
            steering.cruise(steering.safePoint(s, perch, 6.0), 1.05, 0.155, 2.8, 8.5F, 1.6F);
        }
        case THUNDER -> {
            orbit += 0.046 * orbitHand;
            double beatLift = 1.6 * Math.cos(age * Math.PI * 2 / 15);
            Vec3 perch = new Vec3(foe.x + 15.0 * Math.cos(orbit), ground + stormHeight() + 2 + beatLift,
                    foe.z + 15.0 * Math.sin(orbit));
            steering.cruise(steering.safePoint(s, perch, 6.5), 1.12, 0.17, 3.0, 9.0F, 1.7F);
        }
        case PETAL -> {
            orbit += 0.052 * orbitHand;
            Vec3 perch = new Vec3(launch.x + 14.2 * Math.cos(orbit), ground + stormHeight() - 4 + 2.2 * Math.sin(age * 0.16),
                    launch.z + 14.2 * Math.sin(orbit));
            steering.cruise(steering.safePoint(s, perch, 5.0), 1.02, 0.15, 2.6, 9.0F, 1.7F);
        }
        case ECLIPSE -> {
            Vec3 center = new Vec3(launch.x, ground + 1.02, launch.z);
            // Put a claw on the mark, not the entire skull over the player's camera.
            Vec3 shoulder = right.scale(orbitHand * 2.05);
            if (age < 29) {
                // Bank at cloud height and pitch over ahead of the slam.
                Vec3 spiral = PursuitPath.ahead(dragon.position(), center, orbitHand, 12.0 - 8.0 * Easing.smooth(age / 30.),
                        Math.min(32, stormHeight()) - 3 + 7 * Easing.smooth(age / 23.), false);
                steering.steer(steering.safePoint(s, spiral, 5.0), 1.36, 0.21, 2.8);
                if (steering.velocity.horizontalDistanceSqr() > .005)
                    steering.look(steering.velocity, 11, 2.1F);
            } else if (age <= 33) {
                // Begin the pitch-over before the dive cue so inertia carries the head to the ground on impact.
                Vec3 descent = center.add(shoulder).subtract(dragon.position()).normalize().scale((age - 28) * .51);
                steering.drive(descent, .64, .64, .05);
            } else if (age <= 49) {
                if (age == 36) {
                    dragon.emitCue(Presentation.DIVE_LOCK, dragon.position());
                    dragon.playSound(DragonVoice.FANG, 1.05F, .72F);
                    dragon.soundAt(s, dragon.position(), SoundEvents.ENDER_DRAGON_FLAP, 1.35F, .48F);
                    dragon.soundAt(s, dragon.position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.15F, .50F);
                }
                steering.plunge(center.add(shoulder), Battle.SLAM - age);
            } else {
                // Bank away across the rim before the six return strokes light up.
                Vec3 flank = center.add(shoulder.scale(4.3)).add(axis.scale(3)).add(0, 4.4, 0);
                steering.steer(steering.safePoint(s, flank, 1.4), 1.05, .21, 2.2);
                if (age > Battle.SLAM + 14)
                    steering.look(foe.subtract(dragon.position()), 10F, 1.6F);
                else if (steering.velocity.horizontalDistanceSqr() > 0.01)
                    steering.look(steering.velocity, 10F, 1.8F);
            }
        }
        }
    }

    StrikeZone strikeZone(Move cast, int age, Flight serverFlight) {
        Vec3 origin = new Vec3(launch.x, ground, launch.z);
        return new StrikeZone(cast, age, origin, axis, dragon.position(), marks, rushShape(cast, serverFlight),
                dragon.cutChannels());
    }

    private StrikeZone.Rush rushShape(Move cast, Flight serverFlight) {
        if (cast != Move.DASH && cast != Move.LANCE)
            return null;
        Vec3 head = dragon.position();
        boolean posed = serverFlight != null && serverFlight.hasPose();
        return new StrikeZone.Rush(posed ? serverFlight.worldSnout(head) : head,
                posed ? serverFlight.worldSkull(head) : head, Battle.rushWidth(cast, dragon.bodyScale()),
                goal.subtract(launch).horizontalDistance(), lanceStart2, lanceGoal2);
    }
}
