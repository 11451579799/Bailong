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
import net.minecraft.util.Mth;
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
    Vec3 goal, axis = new Vec3(0, 0, 1), launch = Vec3.ZERO, sweepStart = Vec3.ZERO, trap;
    UUID aerialTarget;
    float castYaw;
    double ground, orbit;
    int orbitHand = 1, openingBankUntil;
    private int flybyTicks, flybyCooldown;
    boolean breaching, resyncOrbit;
    private Vec3 waveStart = Vec3.ZERO, waveControl1 = Vec3.ZERO, waveControl2 = Vec3.ZERO;
    private Vec3 lanceStart2 = Vec3.ZERO, lanceGoal2 = Vec3.ZERO;
    private float lanceYaw2;
    private double skyfallBearing;
    private Vec3 flybyGoal;
    private boolean gustFired;
    private boolean deflected;
    private double dashReach;
    private static final double DASH_EXIT = 3, LANCE_EXIT = 6.5, RETURN_EXIT = 5.2;
    // The shoulders reach the gate eight blocks short of the marked stone.
    static final int PYLON_APPROACH = 8;
    private static final int PYLON_RUN = 15;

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
        // A broken terrace can be lower than the permanent court. Put the visible wave
        // on the walkable surface, keeping the spine supported by the higher ledge.
        if (cast == Move.TAIL && Math.abs(terrainFoe - ground) <= 3 && Math.abs(terrainFoe - foe.y) <= 2)
            ground = terrainFoe + .17;
        if (answer != null)
            ground = foe.y + .17;
        if (dragon.chain.step() == Battle.Link.LANDING && Math.abs(terrainFoe - foe.y) <= 4)
            ground = terrainFoe + .17;
        // In the duel the general flight plane is the intact court. A broken terrace
        // may put the victim two blocks lower. Sample once, never follow a dodge.
        if (answer == null && Battle.isRush(cast) && fight.target().onGround())
            ground = Math.clamp(fight.target().getY() + .17, ground - 2, ground + 1);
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
            Vec3 glideDir = steering.velocity.horizontalDistanceSqr() > .0025 ? steering.velocity.horizontal().normalize()
                    : Vec3.directionFromRotation(0, dragon.heading());
            double range = toFoeH.length();
            Vec3 toward = range > .01 ? toFoeH.normalize() : glideDir;
            Vec3 side = new Vec3(-toward.z, 0, toward.x);
            if (side.dot(glideDir) < 0)
                side = side.scale(-1);
            // Only the horizontal bearing is needed until preparePass chooses a clear lane.
            if (called)
                launch = foe.subtract(toward.scale(13.5)).add(side.scale(2.4));
            else if (dragon.lastStand() && Battle.isRush(cast))
                launch = foe.subtract(toward.scale(11)).add(side.scale(orbitHand * 2.5));
            else if (dragon.chain.step() == Battle.Link.RETURN)
                launch = dragon.position().add(glideDir.scale(3)).add(side.scale(orbitHand * 3.5));
            else if (cast == Move.TAIL)
                launch = foe.subtract(toward.scale(Math.clamp(range, 8.5, 11.5))).add(side.scale(5.4));
            else if (cast == Move.WAVE && breaching)
                launch = foe;
            else if (cast == Move.WAVE) {
                // The shock travels to the player. Keep both impacts to one
                // side, so the camera can see the front edge approach.
                Vec3 mark = dragon.chain.step() == Battle.Link.LANDING ? foe.add(tracking.lead(9)) : foe;
                launch = mark.subtract(toward.scale(9.6)).add(side.scale(2.5));
                Vec3 clear = CourtLanding.CLAW.find(dragon, s, dragon.altarPos, launch, mark, ground + .32);
                if (clear != null)
                    launch = clear;
            } else {
                double lead = Math.clamp(attack.remaining() * .12, 2.8, 4.4);
                launch = dragon.position().add(side.scale(lead)).add(toward.scale(Math.clamp(range - 8, 0, 4)));
            }
            if (cast == Move.WAVE) {
                waveStart = dragon.position();
                launch = launch.with(Direction.Axis.Y, ground + (dragon.lastStand() ? 2.2 : 11.5));
                launch = steering.safePoint(s, launch, dragon.lastStand() ? .8 : 3.8);
                waveControl1 = steering.safePoint(s, waveStart.add(glideDir.scale(5.2)).add(0, 2.0, 0), 3.2);
            }
        } else if (cast == Move.ECLIPSE) {
            launch = foe;
        } else
            launch = dragon.position();
    }

    private Vec3 aimAttack(ServerLevel s, Move cast, WhiteDragon.Engagement fight, boolean pillar, Vec3 answer) {
        Vec3 foe = fight.foe();
        double leadTicks = CombatMechanics.leadTicks(cast, dragon.phase, dragon.isAscended());
        boolean arcLead = tracking.circling() && (Battle.isRush(cast)
                || cast == Move.HAIL || cast == Move.THUNDER || cast == Move.TAIL);
        if (arcLead && dragon.chain.director.passiveOrbit() && (cast == Move.HAIL || cast == Move.DASH))
            leadTicks += 5;
        boolean intercept = answer == null && dragon.chain.step() == Battle.Link.INTERCEPT
                && dragon.chain.director.passiveOrbit();
        int windup = attack.remaining();
        Vec3 predictedFoe = answer != null ? answer
                : intercept ? tracking.intercept(foe, windup)
                : arcLead ? tracking.leadArc(foe, dragon.position(), leadTicks) : foe.add(tracking.lead(leadTicks));
        Vec3 delta = predictedFoe.subtract(launch).horizontal();
        axis = delta.lengthSqr() < .0001 ? Vec3.directionFromRotation(0, dragon.heading()) : delta.normalize();
        boolean pylon = cast == Move.DASH && dragon.answeringPylon();
        if (Battle.isRush(cast) || cast == Move.TAIL) {
            preparePass(s, cast, predictedFoe, pylon);
            // Turning or getting to the launch point can extend the tell. Recheck
            // the shifted lane against terrain once, before publishing any marks.
            if (intercept && attack.remaining() > windup) {
                predictedFoe = tracking.intercept(foe, attack.remaining());
                preparePass(s, cast, predictedFoe, pylon);
            }
        } else if (cast == Move.WAVE)
            waveControl2 = steering.safePoint(s, launch.subtract(axis.scale(4.2)), 2.5);
        dragon.sync.x = launch.x;
        dragon.sync.z = launch.z;
        castYaw = (float) Math.toDegrees(Math.atan2(-axis.x, axis.z));
        dragon.sync.yaw = castYaw;
        marks.clear();
        trap = null;
        if (Battle.isRush(cast)) {
            double y = ground + (pillar && breaching ? -2.4 : cast == Move.DASH ? .48 : .88);
            goal = predictedFoe.add(axis.scale(cast == Move.DASH ? DASH_EXIT : LANCE_EXIT)).with(Direction.Axis.Y, y);
            marks.add(goal);
            syncSigils();
            return predictedFoe;
        }
        goal = new Vec3(foe.x - axis.x * 2.8, ground + 1.45, foe.z - axis.z * 2.8);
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
            if (dragon.phase >= 2) {
                if (tracking.circling())
                    marks.add(marks.getFirst().add(tracking.hailOffset(predictedFoe, dragon.position(), false)));
                else
                    marks.add(marks.getFirst().add(3.4, 0, 1.65));
            }
            if (dragon.phase == 3 || dragon.isAscended()) {
                if (tracking.circling())
                    marks.add(marks.getFirst().add(tracking.hailOffset(predictedFoe, dragon.position(), true)));
                else
                    marks.add(marks.getFirst().add(-3.4, 0, -1.65));
            }
        } else if (cast == Move.PETAL || cast == Move.STAR)
            trap = predictedFoe;
        syncSigils();
        return predictedFoe;
    }

    // Pick a single immutable attack line before showing the tell. Sample the entire head box,
    // including the exit, so a gate beside an otherwise clear centre ray still diverts the run.
    private void preparePass(ServerLevel s, Move cast, Vec3 mark, boolean pylon) {
        boolean rush = Battle.isRush(cast);
        // Approach the called stone from the dais. The outer side can be
        // completely enclosed by the moon gate and the broken tablets.
        Vec3 radial = pylon && dragon.altarPos != null
                ? mark.subtract(Vec3.atBottomCenterOf(dragon.altarPos)).horizontal() : Vec3.ZERO;
        int run = pylon ? PYLON_RUN : !rush || dragon.lastStand() ? 10 : cast == Move.LANCE ? 11 : 13;
        double height = rush ? ground + (dragon.lastStand() ? 2.6 : 4.2) : sweepPlane() + 2.4;
        int last = !rush ? 0 : run + (int) Math.ceil(cast == Move.LANCE ? LANCE_EXIT : DASH_EXIT);
        Vec3 center = mark.with(Direction.Axis.Y, height);
        axis = radial.lengthSqr() > 0 ? radial.normalize() : clearBearing(s, center, run, last);
        launch = center.subtract(axis.scale(run));
        deflected = false;
        dashReach = 0;
        double turn = Math.abs(Math.IEEEremainder(Math.toDegrees(Math.atan2(-axis.x, axis.z)) - dragon.heading(), 360));
        int flight = (int) Math.ceil(launch.distanceTo(dragon.position()) / 1.45) + 12;
        attack.preparePass(Math.min(54, Math.max(flight, 14 + (int) Math.ceil(turn / 6))));
    }

    private Vec3 clearBearing(ServerLevel s, Vec3 center, int run, int last) {
        double passY = ground + PursuitPath.BITE_HEIGHT;
        Vec3 best = axis;
        double cost = Double.POSITIVE_INFINITY;
        var size = dragon.getDimensions(dragon.getPose());
        for (int i = 0; i < 16; i++) {
            Vec3 d = axis.yRot((float) (i * Math.PI / 8));
            Vec3 start = center.subtract(d.scale(run));
            double score = start.distanceTo(dragon.position()) + 4 * (1 - d.dot(axis));
            if (score >= cost)
                continue;
            int clear = 0;
            for (int k = 0; k <= last; k++) {
                double drop = (passY - center.y) * Math.min(1, k / (run - PursuitPath.BITE_LEAD));
                var box = size.makeBoundingBox(start.x + d.x * k, start.y + drop, start.z + d.z * k)
                        .inflate(.25, .15, .25);
                if (!DragonTerrain.loaded(s, Mth.floor(box.minX), Mth.floor(box.minZ),
                        Mth.floor(box.maxX), Mth.floor(box.maxZ))
                        || !s.noBlockCollision(dragon, box))
                    break;
                clear++;
            }
            // In a sealed court keep the longest approach and brake on actual obstruction.
            score += 5 * (last + 1 - clear);
            if (score < cost) {
                best = d;
                cost = score;
            }
        }
        return best;
    }

    double sweepPlane() {
        return dragon.lastStand() && dragon.altarPos != null ? Math.max(ground, dragon.altarPos.getY() + 1.17) : ground;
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
        Vec3 target = tracking.circling() ? tracking.leadArc(foe, dragon.position(), lead) : foe.add(tracking.lead(lead));
        marks.clear();
        marks.add(target.add(0, .18, 0));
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

    // Aim once at the end of the exchange. Coast into a bank instead of crossing
    // the trailing spine to snap back at a player who has already escaped.
    boolean recoverMiss(ServerLevel s, Move last, int echo) {
        // Keep the initial follow-through, but leave the rest of a short
        // opening for braking and a grounded approach.
        if (echo <= (dragon.closeRecovery() ? 9 : 4) || last == null)
            return false;
        Vec3 side = new Vec3(axis.z, 0, -axis.x);
        switch (last) {
        case DASH, LANCE -> {
            Vec3 coast = steering.velocity.horizontal();
            if (coast.lengthSqr() > .01)
                steering.look(coast, 7, 1.2F);
            steering.drive(coast.scale(.74).add(0, -.09, 0), .19, .36, .05);
        }
        case TAIL -> {
            steering.lookYaw(castYaw + 36 * dragon.sweepHand(), 7, 1.25F);
            steering.steer(goal.subtract(side.scale(2 * dragon.sweepHand())), .78, .14, 3.5);
        }
        case FROST -> {
            steering.steer(goal, .92, .21, 3);
            steering.lookYaw(castYaw + orbitHand * 24, 6, 1.05F);
            if (echo % 3 == 0)
                s.sendParticles(ParticleTypes.SNOWFLAKE, dragon.getX(), dragon.getEyeY(), dragon.getZ(),
                        4, .5, .24, .5, .025);
        }
        case SKYFALL, ECLIPSE -> steering.cruise(goal.add(side.scale(orbitHand * 2)), .84, .21, 3, 7, 1.3F);
        default -> { return false; }
        }
        return true;
    }

    void exposeFlank(ServerLevel s, boolean major) {
        Vec3 offset = goal.subtract(dragon.position()).horizontal();
        Vec3 v = steering.velocity.horizontal();
        double speed = v.length();
        Vec3 wanted = goal.add(0, major ? .15 : .48, 0);
        if (speed > .22 && offset.dot(v) < 0 && offset.lengthSqr() > 4) {
            Vec3 side = new Vec3(-v.z, 0, v.x).scale(orbitHand / speed);
            wanted = wanted.add(side.scale(Math.min(7, speed * 7)));
        }
        steering.cruise(steering.safePoint(s, wanted, major ? .72 : 1.1),
                major ? 1.28 : 1.12, .19, major ? 5.0 : 4.0, 8F, 1.15F);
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
                    if (exchanges.movementProtected(f.getUUID(), dragon.tickCount))
                        continue;
                    exchanges.protectMovement(f.getUUID(), dragon.tickCount);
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
        } else if (Battle.isRush(cast) || cast == Move.TAIL) {
            // Start banking immediately. Keep thrust and angular acceleration bounded through the hold.
            Vec3 delta = launch.subtract(dragon.position());
            if (cast == Move.TAIL) {
                // Counterbalance the winding waist, returning to the marked lane before impact.
                double load = dragon.sweepHand() * Easing.smooth((32 - wind) / 15.) * Easing.smooth(wind / 17.);
                delta = delta.add(axis.z * load, 0, -axis.x * load);
            }
            // A small draw-back on the marked axis keeps the muzzle moving
            // while the forelegs tuck. Leave the locked launch and exit intact.
            if (cast != Move.TAIL && dragon.lastStand() && wind < 18) {
                double pull = Easing.smooth((18 - wind) / 10.) * Easing.smooth(wind / 7.);
                delta = delta.subtract(axis.scale(.86 * pull * Easing.smooth(1 - delta.length() / 3)));
            }
            double distance = delta.length();
            double rate = distance < 1e-4 ? 0 : Math.min(2.45 / distance, 1.0 / Math.max(3, wind - 10));
            double coil = cast == Move.LANCE ? Flight.coil(-wind) * Easing.smooth(1 - distance / 2) : 0;
            double brake = dragon.lastStand() ? .42 * coil : coil;
            steering.drive(delta.scale(rate * (1 - brake)), .36, .45, .04 + .22 * coil);
            steering.lookYaw(castYaw, 13, 2.2F);
        } else if (cast == Move.WAVE) {
            // plunge already steers into the dive. Integrate yaw only once per tick.
            if (wind <= 9) {
                steering.plunge(new Vec3(launch.x, ground + .32, launch.z), wind);
                return;
            }
            double descent = PursuitPath.descentSpeed(dragon.getY() - launch.y, wind);
            if (descent > .55) {
                Vec3 down = launch.subtract(dragon.position()).normalize().scale(descent * 1.2);
                steering.drive(down, .42, .46, .025);
            } else {
                double progress = attack.windupProgress();
                Vec3 target = DragonSteering.bezier(waveStart, waveControl1, waveControl2, launch,
                        Easing.smooth(progress * 1.15 + .12));
                steering.steer(steering.safePoint(s, target, 2.2), .88 + .22 * progress, .105, 3.0);
            }
            if (dragon.lastStand() && wind <= 20)
                steering.lookYaw(castYaw, 10, 1.6F);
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

    private void lanceMotion(ServerLevel s, int age, Vec3 foe, Vec3 right) {
        // Start rolling out of the first bite before locking the return line.
        int bank = Battle.RETURN_LOCK - 2;
        if (age < bank) {
            steering.charge(s, goal, age, Battle.FIRST_PASS, castYaw, LANCE_EXIT);
        } else if (age < Battle.RETURN_BITE) {
            if (age == bank)
                lanceStart2 = goal.add(axis).add(right.scale(4.4 * orbitHand))
                        .add(0, dragon.lastStand() ? 1.1 : 2.8, 0);
            if (age == Battle.RETURN_LOCK) {
                Vec3 delta = foe.subtract(lanceStart2).horizontal();
                Vec3 direction = delta.lengthSqr() < 1e-4 ? axis.scale(-1) : delta.normalize();
                lanceYaw2 = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
                lanceGoal2 = foe.add(direction.scale(RETURN_EXIT)).with(Direction.Axis.Y, ground + .8);
                dragon.sync.yaw = lanceYaw2;
                markBite();
                dragon.playSound(DragonVoice.EXPOSED, .98F, 1F);
            }
            if (age == Battle.RETURN_BITE - 2)
                dragon.emitCue(Presentation.DIVE_LOCK, dragon.position());
            // Brake under power and carry the turn through the outside tangent.
            Vec3 across = steering.safePoint(s, lanceStart2, dragon.lastStand() ? .8 : 2.8)
                    .subtract(dragon.position());
            steering.drive(PursuitPath.returnBank(across, axis, right.scale(orbitHand), age), .46, .54, .055);
            float yaw = age < Battle.RETURN_LOCK ? castYaw - 90 * orbitHand
                    : PursuitPath.bankYaw(dragon.heading(), lanceYaw2, orbitHand);
            steering.lookYaw(yaw, 22, 3.4F);
            return;
        } else {
            steering.charge(s, lanceGoal2, age - Battle.RETURN_BITE, 13, lanceYaw2, RETURN_EXIT);
        }
        if (age == 5 || age == Battle.RETURN_BITE + 5) {
            if (age == 5)
                marks.clear();
            markBite();
        }
    }

    private void markBite() {
        marks.add(new Vec3(dragon.getX(), ground + .18, dragon.getZ()));
        syncSigils();
    }

    /** Dynamic body motion during active multi-tick moves (not frozen in place). */
    void activeMotion(ServerLevel s, int age, Vec3 foe, List<LivingEntity> foes) {
        Move cast = attack.move();
        Vec3 right = new Vec3(axis.z, 0, -axis.x);
        switch (cast) {
        case SKYFALL -> {
            Vec3 center = launch.add(0, 1, 0).add(right.scale(orbitHand * 2.85));
            if (age <= Battle.SKY_IMPACT)
                steering.plunge(center, Battle.SKY_IMPACT - age);
            else
                steering.steer(center.add(right.scale(orbitHand * 2.2)), .47, .18, 2);
        }
        case CYCLONE, REBOUND -> {
            steering.look(marks.getFirst().subtract(dragon.position()), 14, 2.4F);
            steering.drive(Vec3.ZERO, .22, .52, .15);
        }
        case DASH -> {
            Vec3 advance = dragon.position().subtract(launch).horizontal();
            double along = advance.dot(axis);
            if (age > 0 && !deflected)
                dashReach = Math.max(dashReach, along);
            boolean pylon = dragon.answeringPylon();
            boolean atGate = pylon && along >= PYLON_RUN - PYLON_APPROACH && dragon.horizontalCollision;
            if (!deflected && (age == 0 && (Math.abs(Math.IEEEremainder(dragon.heading() - castYaw, 360)) > 24
                    || advance.length() > 4) || age > 0 && dragon.horizontalCollision && !atGate)) {
                deflected = true;
                goal = launch.add(axis.scale(dashReach));
                marks.set(0, goal);
                syncSigils();
                dragon.playSound(SoundEvents.IRON_GOLEM_DAMAGE, 1.2F, .7F);
            }
            if (deflected) {
                steering.drive(axis.scale(-.36).add(0, .86, 0), .68, .6, .14);
                steering.lookYaw(castYaw, 9, 1.6F);
            } else {
                if (age == Battle.DASH_WAKE && dashReach < goal.subtract(launch).horizontalDistance()) {
                    marks.set(0, launch.add(axis.scale(dashReach)));
                    syncSigils();
                }
                // Brake on the court side of the stone. Only the discharge
                // crosses the remaining gap, never the player's damage lane.
                if (atGate)
                    steering.drive(Vec3.ZERO, .48, .46, .07);
                else
                    steering.charge(s, pylon ? goal.subtract(axis.scale(PYLON_APPROACH)) : goal,
                            age, cast.duration(), castYaw, DASH_EXIT);
            }
        }
        case TAIL -> {
            steering.lookYaw(castYaw, 10F, 2.0F);
            double t = (double) age / Math.max(1, cast.duration());
            double whip = Math.sin(Math.PI * Math.pow(t, 0.72));
            Vec3 sway = sweepStart.with(Direction.Axis.Y, sweepPlane() + 2.4 + .35 * whip)
                    .add(right.scale(-.95 * whip * dragon.sweepHand()));
            steering.steer(sway, 0.20 + 0.24 * whip, 0.035 + 0.025 * whip, 1.8);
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
                double scale = dragon.lastStand() ? .22 : 1;
                double lift = PursuitPath.clawVault(age + 1) * scale;
                Vec3 arc = floor.add(right.scale(orbitHand * .29 * lift)).subtract(axis.scale(.21 * lift));
                Vec3 course = arc.subtract(dragon.position()).horizontal().scale(.38);
                if (course.lengthSqr() > 1)
                    course = course.normalize();
                double vy = PursuitPath.clawSpeed(age, dragon.getY() - floor.y, scale);
                steering.vault(course, vy);
                steering.lookYaw(castYaw + orbitHand * (float) (3.2 * lift), 9.5f, 1.65f);
            } else {
                Vec3 exit = floor.add(right.scale(orbitHand * 7.5)).subtract(axis.scale(2.8)).add(0, dragon.lastStand() ? 1.5 : 12.5, 0);
                steering.steer(steering.safePoint(s, exit, dragon.lastStand() ? .7 : 4.0), 1.3, .26, 2.2);
                if (steering.velocity.horizontalDistanceSqr() > 0.01)
                    steering.look(steering.velocity, 10F, 2.0F);
            }
        }
        case LANCE -> lanceMotion(s, age, foe, right);
        case HAIL -> {
            if (flybyTicks > 0)
                flyby(s, foe, foes);
            else
                circleTarget(s, foe, false);
            if (age == Battle.HAIL_LOCK && dragon.phase >= 2) {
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
            Vec3 shoulder = right.scale(orbitHand * 2.95);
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
                Vec3 flank = center.add(shoulder.scale(3)).add(axis.scale(3)).add(0, 4.4, 0);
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
        if (!Battle.isRush(cast))
            return null;
        Vec3 head = dragon.position();
        boolean posed = serverFlight != null && serverFlight.hasPose();
        return new StrikeZone.Rush(posed ? serverFlight.worldSnout(head) : head,
                posed ? serverFlight.worldSkull(head) : head, Battle.rushWidth(cast, dragon.bodyScale()),
                cast == Move.DASH ? Math.min(goal.subtract(launch).horizontalDistance(), dashReach)
                        : goal.subtract(launch).horizontalDistance(), lanceStart2, lanceGoal2);
    }
}
