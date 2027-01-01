package dev.jixue.entity;

import dev.jixue.combat.AttackCycle;
import dev.jixue.combat.Battle;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StrikeZone;
import dev.jixue.content.BossSounds;
import dev.jixue.flight.Flight;
import dev.jixue.network.LightningBeam;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One server tick per dragon. AttackCycle owns the clock, this class orders motion, effects and hits. */
final class AttackExecutor {
    private final WhiteDragon dragon;
    private final AttackCycle attack;
    private final DragonManeuvers maneuvers;
    private final TargetMotion tracking;
    private final StrikeEffects strikes;
    private final CombatMechanics.ExchangeTracker exchanges;
    boolean heavyFrame, impactPending;

    AttackExecutor(WhiteDragon dragon, AttackCycle attack, DragonManeuvers maneuvers, TargetMotion tracking,
            CombatMechanics.ExchangeTracker exchanges) {
        this.dragon = dragon;
        this.attack = attack;
        this.maneuvers = maneuvers;
        this.tracking = tracking;
        this.exchanges = exchanges;
        strikes = new StrikeEffects(dragon, exchanges);
    }

    void warning(ServerLevel s) {
        strikes.warning(s, attack, maneuvers.launch, maneuvers.axis, maneuvers.goal, maneuvers.marks);
    }

    void tick(ServerLevel s, WhiteDragon.Engagement fight, AttackCycle.Stage stage, int turn, Flight flight) {
        switch (stage) {
        case WINDUP -> tickWindup(s, fight.foe(), fight.foes(), turn);
        case ACTIVE -> tickActive(s, fight, flight);
        case RECOVERY -> dragon.tickRecovery(s, fight.foe());
        case GAP -> dragon.tickGap(s, fight.foe());
        case READY -> dragon.chooseAttack(s, fight);
        }
    }

    private void tickWindup(ServerLevel s, Vec3 foe, List<LivingEntity> foes, int turn) {
        Move cast = attack.move();
        int wind = attack.remaining();
        dragon.sync.clock = attack.clock();
        if (dragon.chain.step() == Battle.Link.HEAVY && (wind == 24 || wind == 14)) {
            if (wind == 24)
                dragon.soundAt(s, maneuvers.launch, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.6f, .65f);
            s.sendParticles(ParticleTypes.ELECTRIC_SPARK, dragon.getX(), dragon.getEyeY(), dragon.getZ(), 9, .8, .45, .8, .09);
        }
        if (cast == Move.ECLIPSE && wind >= 19 && wind <= 39 && (39 - wind) % 4 == 0
                && !Battle.cutRay(dragon.cutChannels(), (39 - wind) / 4)) {
            double a = (39 - wind) / 4 * Math.PI / 3;
            Vec3 point = maneuvers.launch.add(Math.sin(a) * 21, 12, Math.cos(a) * 21);
            dragon.soundAt(s, point, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.85F, .68F + (39 - wind) * .019F);
        }
        if (cast == Move.ECLIPSE && wind > 10)
            winterGale(s, foes, -wind);
        if (cast == Move.WAVE && wind <= 9)
            heavyFrame = wind <= 4;
        maneuvers.windMotion(s, foe, foes, turn);
        if (cast == Move.TAIL && wind == 11)
            dragon.playSound(SoundEvents.BREEZE_SLIDE, 1.35F, .82F);
        if (wind == 8 && cast == Move.DASH)
            attack.lock(foe);
        if (wind == 8 && (Battle.isRush(cast) || cast == Move.WAVE)) {
            dragon.emitCue(Presentation.DIVE_LOCK, dragon.position());
            dragon.playSound(SoundEvents.WARDEN_HEARTBEAT, 1.48F, .74F);
            dragon.soundAt(s, dragon.position(), SoundEvents.ENDER_DRAGON_FLAP, 1.15F, .56F);
        }
        if (cast != Move.THUNDER || !dragon.suppressThunder(-wind))
            warnHeavy(cast, -wind);
        if (wind % 4 == 0 || wind == 1)
            warning(s);
        attack.advanceWindup();
        if (cast == Move.TAIL && attack.stage() == AttackCycle.Stage.ACTIVE)
            maneuvers.sweepStart = dragon.position();
    }

    private void tickActive(ServerLevel s, WhiteDragon.Engagement fight, Flight flight) {
        boolean sample = attack.mayFinish();
        int priorPhase = dragon.phase, range = sample ? dragon.rangeTo(fight.target()) : 0;
        int speed = sample ? tracking.speed() : 0;
        Move cast = attack.move();
        Vec3 foe = fight.foe();
        int age = attack.clock();
        dragon.sync.clock = age;
        warnHeavy(cast, age);
        heavyFrame = cast.heavy(age);
        impactPending = cast.impact(age);
        if (cast == Move.ECLIPSE && age == 30)
            dragon.soundAt(s, maneuvers.launch, SoundEvents.WARDEN_HEARTBEAT, 1.48F, .62F);
        maneuvers.activeMotion(s, age, foe, fight.foes());
        if (cast == Move.TAIL && age == Battle.TAIL_IMPACT) {
            Vec3 contact = flight == null ? null : flight.sweepContact(dragon.position(), maneuvers.sweepPlane());
            if (contact == null)
                maneuvers.clearMarks();
            else
                s.sendParticles(ParticleTypes.SNOWFLAKE, contact.x, contact.y, contact.z, 32, 1, .4, 1, .14);
        }
        if (cast == Move.LANCE && age == Battle.RETURN_LOCK)
            attack.lock(foe);
        boolean skipBolt = cast == Move.TAIL && maneuvers.marks.isEmpty()
                || CombatMechanics.missingBolt(dragon.severedHorns(), cast, age)
                || cast == Move.THUNDER && dragon.suppressThunder(age);
        if (skipBolt) {
            maneuvers.clearMarks();
        } else {
            if (attack.beginPulse())
                strikes.pulseSound(s, cast, age, maneuvers.launch, maneuvers.goal, maneuvers.marks);
            if (cast == Move.THUNDER && (age == 1 || age == Battle.BOLT_INTERVAL + 1))
                maneuvers.aimBolt(foe);
            strike(s, fight.foes(), cast, age, flight);
        }
        // A damage callback can kill or stagger us while resolving a hit.
        if (!dragon.isAlive() || attack.move() != cast)
            return;
        if (cast == Move.ECLIPSE && Battle.columnOpen(age))
            dragon.conductColumn(s, fight.players());
        if (!dragon.breakAfterStrike(s) && attack.advanceActive())
            dragon.finishAttack(fight.target(), Battle.openLane(priorPhase, range, speed,
                    fight.sight(), tracking.circling(), tracking.fleeing()));
    }

    private void warnHeavy(Move cast, int clock) {
        if (Presentation.heavyWarning(cast, dragon.chain.step(), clock))
            dragon.battleCue(BossSounds.JADE_CRACK, .82F, 1.18F);
    }

    // Wind passes horizontally at chest height. A battlement shelters its lee even when the dragon sees over it.
    private void winterGale(ServerLevel s, List<LivingEntity> foes, int clock) {
        if (clock == -30)
            dragon.soundAt(s, maneuvers.launch, SoundEvents.BREEZE_SLIDE, 1.45f, .52f);
        if ((clock & 1) != 0)
            return;
        Vec3 eye = maneuvers.marks.getFirst();
        for (LivingEntity f : foes) {
            Vec3 inward = eye.subtract(f.position()).horizontal();
            double radius = inward.length();
            double wind = Battle.gale(clock, radius) * CombatMechanics.galeStrength(dragon.severedHorns());
            wind *= Battle.channelPower(dragon.cutChannels());
            if (wind <= 0 || exchanges.movementProtected(f.getUUID(), dragon.tickCount)
                    || Math.abs(f.getY() - maneuvers.ground) > 5 || f.isBlocking()
                    || f.onGround() && f.isShiftKeyDown())
                continue;
            Vec3 chest = f.position().add(0, f.getBbHeight() * .65, 0);
            if (s.clip(new ClipContext(chest, chest.add(inward), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, f)).getType() != HitResult.Type.MISS)
                continue;
            f.push(inward.scale(wind / radius));
            if (f instanceof ServerPlayer player)
                player.syncVelocity = true;
        }
    }

    private void drawIn(ServerLevel s, List<LivingEntity> foes) {
        for (LivingEntity f : foes) {
            Vec3 toward = maneuvers.trap.subtract(f.position()).horizontal();
            if (toward.lengthSqr() < 16 || toward.lengthSqr() > 121 || Math.abs(f.getY() - maneuvers.trap.y) > 4
                    || f.isBlocking() || exchanges.movementProtected(f.getUUID(), dragon.tickCount)
                    || !dragon.hasLineOfSight(f))
                continue;
            f.push(toward.normalize().scale(.11));
            if (f instanceof ServerPlayer sp)
                sp.syncVelocity = true;
        }
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4 + dragon.tickCount * .06;
            double r = 11 - attack.clock() * .36;
            s.sendParticles(ParticleTypes.SNOWFLAKE, maneuvers.trap.x + Math.cos(a) * r, maneuvers.trap.y + .65,
                    maneuvers.trap.z + Math.sin(a) * r, 3, .18, .34, .18, .03);
        }
    }

    private void strike(ServerLevel s, List<LivingEntity> foes, Move cast, int age, Flight flight) {
        if (maneuvers.trap != null && !attack.countered()) {
            if (cast == Move.HAIL && age < 5)
                dragon.terrain.iceBanks(s, dragon, maneuvers.marks.getFirst(), maneuvers.marks.getLast(), age);
            if (cast == Move.PETAL && dragon.chain.step() == Battle.Link.FUNNEL && age >= 4 && age <= 18 && age % 3 == 1)
                drawIn(s, foes);
        }
        if (!StrikeZone.resolves(cast, age))
            return;
        StrikeZone zone = maneuvers.strikeZone(cast, age, flight);
        strikes.apply(s, zone, dragon.phase, maneuvers.orbit, maneuvers.castYaw);
        dragon.strikeArena(s, zone);
        for (LivingEntity f : foes) {
            if (!dragon.isAlive() || attack.move() != cast)
                return;
            if (!f.isAlive() || attack.touched(f.getUUID()))
                continue;
            if (cast == Move.REBOUND || cast == Move.CYCLONE) {
                if (!(f instanceof ServerPlayer p) || !p.getUUID().equals(maneuvers.aerialTarget)
                        || cast == Move.CYCLONE && p.onGround())
                    continue;
                LightningBeam.send(s, dragon.getEyePosition(), p.getEyePosition());
            }
            boolean tracked = f instanceof ServerPlayer && dragon.tracks(f);
            StrikeZone.Contact contact = attack.contact(zone, f.getUUID(), f.position());
            if (contact == StrikeZone.Contact.MISS) {
                if (tracked && Battle.isRush(cast) && dragon.hasLineOfSight(f))
                    attack.checkMiss(zone, f.getUUID(), f.position());
                continue;
            }
            if (!dragon.hasLineOfSight(f))
                continue;
            if (contact == StrikeZone.Contact.JUMP_WINDOW) {
                if (f instanceof ServerPlayer p && attack.evadeJump(p.getUUID(), tracked, p.onGround(), p.getY() - zone.origin().y))
                    dragon.resolution.jumpEvade(s, p);
                continue;
            }
            attack.touch(f.getUUID());
            dragon.resolveHit(s, f, cast, age, contact);
        }
    }
}
