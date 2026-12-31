package dev.jixue.entity;

import dev.jixue.Jixue;
import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.combat.StormBanks;
import dev.jixue.content.ModEntities;
import dev.jixue.flight.Flight;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.PylonEntity;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Isolated client playthrough. Stage health and reset the approach between
 * trials, but use vanilla clicks, movement and a real bow for each response. */
public final class InitiativeTrial {
    private final BlockPos pin;
    private WhiteDragon dragon;
    private int tick = -1, locked, phaseTwo, phaseThree, takeoff, eclipse, shot, lastUse = -100, cuts;
    private boolean rang, ready, hit, grounded, disrupted, staged;
    private double liftOrigin;
    private double high, columnRise;
    private double innerRange = -1, outerRange = -1;
    private float stormHealth;
    private float preColumn;
    private int columnSwing;
    private int releaseCue, releases;
    private Vec3 challengeMark;
    private int flankTick, headSwing;
    private float flankHealth;
    private ItemStack offering;
    private double diveHeight = Double.POSITIVE_INFINITY;
    private int drawStart, loose, shots, calledAt;
    private int interrupt;
    private int secondOpen, cloudDraw, cloudLoose, cloudArm = -1, cloudHit;
    private boolean muted, secondBolt;
    private float cloudHp;
    private Vec3 stormWind;

    public InitiativeTrial(BlockPos altar) {
        pin = altar == null ? null : altar.offset(0, 1, -11);
    }

    private void resetApproach(ServerPlayer p) {
        p.teleportTo(pin.getX() + .5, pin.getY() - 1, pin.getZ() + 3.4);
        p.setDeltaMovement(Vec3.ZERO);
        p.resetFallDistance();
        p.syncVelocity = true;
    }

    public boolean inspect(ServerPlayer p) {
        var level = p.level();
        if (dragon == null)
            dragon = Jixue.find(level, p.position());
        if (dragon == null || dragon.tickCount == tick)
            return false;
        tick = dragon.tickCount;
        if (!p.isAlive() || !dragon.isAlive())
            throw new IllegalStateException("Initiative trial interrupted");
        var move = Battle.Move.fromCast(dragon.casting());
        int age = dragon.clock();
        if (pin == null)
            return inspectChallenge(p, move, age);
        var pillar = (PylonEntity) level.getBlockEntity(pin);
        if (locked == 0) {
            if (move == null && tick < 360)
                return false;
            if (move != Battle.Move.DASH || !rang || age > -33)
                throw new IllegalStateException("Ritual call lost " + DuelTrace.move(dragon) + " rang=" + rang);
            Vec3 mark = dragon.castOrigin().add(dragon.sigils(0).getFirst())
                    .subtract(Vec3.directionFromRotation(0, dragon.aim()).scale(3));
            double offset = mark.subtract(Vec3.atCenterOf(pin)).horizontalDistance();
            if (offset > .1 || p.distanceToSqr(mark) < 4 * 4)
                throw new IllegalStateException("Tracked player instead of pin " + mark + " player=" + p.position());
            // Isolate one pylon from automatic two-pylon snares.
            for (var other : ModBlocks.chargedPylons(level, Vec3.atCenterOf(pin), 30))
                other.discharge(level);
            System.out.printf("DUEL_PASS entry tick=%d offset=%.3f separation=%.2f%n", tick, offset, p.distanceToSqr(mark) > 0 ? Math.sqrt(p.distanceToSqr(mark)) : 0);
            locked = tick;
        } else if (phaseTwo == 0) {
            if (move == Battle.Move.DASH && (age == 0 || age == 10))
                System.out.printf("Lure age=%d root=%s origin=%s lane=%.2f wall=%b pin=%s%n", age,
                        dragon.position(), dragon.castOrigin(), dragon.sigils(0).getFirst().horizontalDistance(),
                        dragon.horizontalCollision, pin);
            if (move == Battle.Move.DASH && age >= 0 && age < Battle.Move.DASH.duration())
                for (var skull : level.getEntities(ModEntities.PART, dragon.getBoundingBox().inflate(18),
                        a -> a.isPartOf(dragon) && a.slot() == 1))
                    diveHeight = Math.min(diveHeight, skull.center().y - (pin.getY() - 1));
            if (tick - locked > 120 || flankTick != 0 && dragon.posture() != 1)
                throw new IllegalStateException("No melee after lure " + DuelTrace.move(dragon) + " charged=" + pillar.isCharged()
                        + " height=" + diveHeight + " dragon=" + dragon.position() + " player=" + p.position() + " swing=" + headSwing);
            if (flankTick == 0) {
                if (!dragon.canMount() || dragon.posture() != 1 || !pillar.isCharged())
                    return false;
                if (diveHeight > 4)
                    throw new IllegalStateException("High pylon pass " + diveHeight);
                Vec3 across = Vec3.directionFromRotation(0, dragon.aim()).yRot((float) Math.PI / 2);
                if (Math.abs(p.position().subtract(Vec3.atCenterOf(pin)).dot(across)) < 3)
                    throw new IllegalStateException("Did not dodge the pylon lane");
                flankTick = tick;
                flankHealth = dragon.getHealth();
                offering = p.getMainHandItem().copy();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            }
            if (headSwing == 0 || dragon.getHealth() >= flankHealth)
                return false;
            p.setItemInHand(InteractionHand.MAIN_HAND, offering);
            System.out.printf("DUEL_PASS pylon melee tick=%d skullHeight=%.2f damage=%.2f player=%s%n",
                    tick - flankTick, diveHeight, flankHealth - dragon.getHealth(), p.position());
            phaseTwo = tick;
            System.out.println("DUEL_PASS pylon-charged=true opening=true tick=" + tick);
            dragon.setHealth(dragon.getMaxHealth() * .60f);
        } else if (phaseThree == 0) {
            if (tick - phaseTwo > Battle.DOME_TICKS + 430)
                throw new IllegalStateException("Vault failed ready=" + ready + " launch=" + takeoff + " rise=" + high
                        + " charged=" + pillar.isCharged() + " stance=" + dragon.staggerTicks() + " player=" + p.position()
                        + " move=" + DuelTrace.move(dragon));
            if (!disrupted && dragon.visualPhase() == 2 && !dragon.inRite()) {
                dragon.chain.script(Battle.Move.THUNDER);
                if (move == Battle.Move.THUNDER && age < -5) {
                    resetApproach(p);
                    pillar.charge(level, CombatMechanics.PYLON_CHARGE_DURATION);
                    if (dragon.canMount() || !dragon.usePylon(level, p, pillar) || !pillar.isCharged() || dragon.carryingRider())
                        throw new IllegalStateException("Vault outside a punish window");
                    dragon.onOrbRicochetHit(level, p, 7F, dragon.getEyePosition());
                    disrupted = true;
                }
            }
            if (!ready && disrupted && dragon.canVault() && dragon.getY() > pin.getY() + 8) {
                resetApproach(p);
                liftOrigin = p.getY();
                ready = true;
            }
            if (ready && takeoff == 0 && dragon.carryingRider() && p.getY() > liftOrigin + .8)
                takeoff = tick;
            if (takeoff == 0)
                return false;
            high = Math.max(high, p.getY() - pin.getY() + 1);
            if (dragon.severedHorns() == 0) {
                if (tick > takeoff + 4 && !dragon.carryingRider())
                    throw new IllegalStateException("Lost vault after " + (tick - takeoff) + " ticks, at " + p.position()
                            + " high=" + high + " charged=" + pillar.isCharged() + " dragon=" + dragon.position()
                            + " blocks=" + p.level().getBlockStates(p.getBoundingBox().inflate(1, 1.5, 1))
                            .filter(state -> !state.isAir()).distinct().limit(5).toList());
                return false;
            }
            if (dragon.severedHorns() != CombatMechanics.GALE || high < 8 || pillar.isCharged())
                throw new IllegalStateException("Wrong horn or no flight mask=" + dragon.severedHorns() + " rise=" + high);
            phaseThree = tick;
            dragon.chain.script(null);
            System.out.printf("DUEL_PASS vault tick=%d duration=%d rise=%.2f right=true%n", tick, tick - takeoff, high);
            dragon.setHealth(dragon.getMaxHealth() * .29f);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            p.getInventory().add(new ItemStack(Items.ARROW, 8));
        } else {
            if (eclipse == 0 ? tick - phaseThree > Battle.DOME_TICKS + 300 : tick - eclipse > 210)
                throw new IllegalStateException("Eclipse timeout " + DuelTrace.move(dragon));
            if (!staged && tick >= phaseThree + 27) {
                staged = true;
                // Stage a level lane for the timed out-and-back, independent of the earlier impact.
                for (var block : BlockPos.betweenClosed(pin.offset(0, -2, 2), pin.offset(6, 0, 3)))
                    level.setBlockAndUpdate(block, (block.getY() == pin.getY() - 2 ? Blocks.SNOW_BLOCK : Blocks.AIR)
                            .defaultBlockState());
                resetApproach(p);
            }
            if (eclipse == 0 && move == Battle.Move.ECLIPSE) {
                eclipse = tick;
                resetApproach(p);
                // Let the inner ring itself charge this pylon.
                pillar.discharge(level);
                p.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
                stormHealth = p.getHealth();
            }
            if (eclipse == 0)
                return false;
            if (move == Battle.Move.ECLIPSE && age >= 0 && (innerRange < 0 || age >= 24 && outerRange < 0)) {
                Vec3 center = dragon.castOrigin().add(dragon.sigils(0).getFirst());
                double range = p.position().subtract(center).horizontalDistance();
                if (age < 24)
                    innerRange = range;
                else
                    outerRange = range;
                if (age < 24 && !pillar.isCharged())
                    throw new IllegalStateException("Inner ring did not charge the nearby pylon");
                System.out.printf("INITIATIVE ring age=%d radius=%.2f hp=%.1f%n", age, range, p.getHealth());
            }
            if (p.getHealth() < stormHealth) {
                System.out.printf("INITIATIVE hurt age=%d hp=%.1f player=%s%n", age, p.getHealth(), p.position());
                stormHealth = p.getHealth();
            }
            if (move == Battle.Move.ECLIPSE && age >= 34 && preColumn == 0) {
                preColumn = dragon.getHealth();
                System.out.println("INITIATIVE dive mark=" + dragon.castOrigin() + " player=" + p.position());
            }
            if (preColumn > 0) {
                columnRise = Math.max(columnRise, p.getY() - dragon.castOrigin().y);
                int cue = dragon.cuePacked();
                if (Presentation.cueKind(cue) == Presentation.REVERSAL_RELEASE && cue != releaseCue) {
                    releaseCue = cue;
                    releases++;
                }
            }
            if (cuts != dragon.cutChannels()) {
                cuts = dragon.cutChannels();
                if (shot > 0 && tick - shot >= 8 && lastUse < eclipse) {
                    if (!StormBanks.missing(dragon.cloudState(), cloudArm) || StormBanks.stored(dragon.cloudState()) != 0
                            || cuts != (1 << (cloudSpoke % 3)))
                        throw new IllegalStateException("Wrong cloud arm=" + cloudArm + " spoke=" + cloudSpoke + " cuts=" + cuts);
                    System.out.printf("DUEL_PASS bank eclipse=true arm=%d spoke=%d cuts=%d%n", cloudArm, cloudSpoke, cuts);
                    hit = true;
                }
                // The outer ring can immediately recharge a spent pylon.
                if (hit && lastUse >= eclipse && Integer.bitCount(cuts) == 2)
                    grounded = true;
                System.out.printf("INITIATIVE eye tick=%d age=%d channels=%d arrow=%b pin=%b%n", tick, age, cuts, hit, grounded);
            }
            if (move == Battle.Move.ECLIPSE && age < Battle.AFTERSHOCK)
                return false;
            boolean orphan = !level.getEntities(ModEntities.STORM_EYE, p.getBoundingBox().inflate(96), e -> true).isEmpty();
            if (!hit || !grounded || Integer.bitCount(cuts) != 2 || orphan)
                throw new IllegalStateException("Storm eye arrow=" + hit + " pin=" + grounded + " mask=" + cuts
                        + " shot=" + shot + " lastUse=" + lastUse + " orphan=" + orphan + " pos=" + p.position());
            System.out.println("DUEL_PASS eye arrow=true pylon=true channels=" + cuts + " orphan=false");
            if (innerRange <= Battle.INNER || outerRange < 0 || outerRange > Battle.INNER || stormHealth < p.getMaxHealth())
                throw new IllegalStateException("Missed ring dodges inner=" + innerRange + " outer=" + outerRange);
            System.out.printf("DUEL_PASS rings out=%.2f in=%.2f hp=%.1f%n", innerRange, outerRange, stormHealth);
            float damage = preColumn - dragon.getHealth();
            // The release uses ordinary player damage, including armor and toughness.
            if (columnRise < 4 || columnSwing == 0 || releases != 1 || damage < 1
                    || damage > CombatMechanics.REVERSAL_RELEASE_DAMAGE + .05)
                throw new IllegalStateException("Missed column rise=" + columnRise + " pressed=" + columnSwing
                        + " releases=" + releases + " damage=" + damage + " player=" + p.position());
            System.out.printf("DUEL_PASS column rise=%.2f freshSwing=%d damage=%.2f%n", columnRise, columnSwing, damage);
            // Exercise the same environmental strike with a dark pylon in reach.
            pillar.discharge(level);
            Vec3 strike = dragon.groundStorm(level, Vec3.atCenterOf(pin).add(0, 0, 3));
            if (!pillar.isCharged() || !pillar.tetherTip().equals(strike))
                throw new IllegalStateException("Storm missed the nearest dark pylon " + strike);
            System.out.println("DUEL_PASS storm pylon=true");
            return true;
        }
        return false;
    }

    private boolean inspectChallenge(ServerPlayer p, Battle.Move move, int age) {
        // The two frost domes each lock combat for a full scripted transition.
        if (tick > 800 + 2 * Battle.DOME_TICKS)
            throw new IllegalStateException("Challenge timeout " + DuelTrace.move(dragon));
        if (interrupt > 0) {
            // Give the interrupted dive time to settle. Trigger a field strike
            // without a pylon, walk to its real position, and jump to borrow it.
            if (tick < interrupt + 21)
                return false;
            if (stormWind == null) {
                stormWind = dragon.groundStorm(p.level(), p.position());
                if (stormWind == null || stormWind.subtract(p.position()).horizontalDistance() > 9)
                    throw new IllegalStateException("Inaccessible ground storm " + stormWind);
                preColumn = dragon.getHealth();
            }
            columnRise = Math.max(columnRise, p.getY() - stormWind.y);
            if (Presentation.cueKind(dragon.cuePacked()) == Presentation.REVERSAL_RELEASE
                    && columnSwing > 0 && preColumn > dragon.getHealth() + 1) {
                System.out.printf("DUEL_PASS storm wind=true rise=%.2f damage=%.2f%n", columnRise,
                        preColumn - dragon.getHealth());
                return true;
            }
            if (tick - interrupt > 118)
                throw new IllegalStateException("Wind lost " + stormWind + " pos=" + p.position()
                        + " rise=" + columnRise + " attack=" + columnSwing + " health=" + dragon.getHealth());
            return false;
        }
        if (locked == 0) {
            if (move == null)
                return false;
            if (move != Battle.Move.DASH || calledAt == 0 || age > -32)
                throw new IllegalStateException("Ground call lost " + DuelTrace.move(dragon) + " call=" + calledAt);
            Vec3 mark = dragon.castOrigin().add(dragon.sigils(0).getFirst())
                    .subtract(Vec3.directionFromRotation(0, dragon.aim()).scale(3));
            double offset = mark.subtract(challengeMark).horizontalDistance();
            if (offset > .3)
                throw new IllegalStateException("Moving call mark " + offset);
            locked = tick;
            System.out.printf("DUEL_PASS challenge tick=%d called=%d offset=%.2f%n", tick, calledAt, offset);
        } else if (phaseTwo == 0) {
            if (headSwing > 0 && dragon.getHealth() < flankHealth) {
                System.out.printf("DUEL_PASS challenge melee tick=%d skullHeight=%.2f damage=%.2f%n",
                        tick - flankTick, diveHeight, flankHealth - dragon.getHealth());
                phaseTwo = tick;
                dragon.setHealth(dragon.getMaxHealth() * .60f);
                cloudHp = dragon.getHealth();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
                p.getInventory().add(new ItemStack(Items.ARROW, 8));
                return false;
            }
            if (tick - locked > 110 || flankTick != 0 && dragon.posture() != 1)
                throw new IllegalStateException("No melee after challenge " + DuelTrace.move(dragon)
                        + " swing=" + headSwing);
            if (move == Battle.Move.DASH && age >= 0 && dragon.posture() == 0)
                for (var skull : p.level().getEntities(ModEntities.PART, dragon.getBoundingBox().inflate(18),
                        a -> a.isPartOf(dragon) && a.slot() == 1))
                    if (skull.center().subtract(challengeMark).horizontalDistance() < 3)
                        diveHeight = Math.min(diveHeight, skull.center().y - challengeMark.y);
            if (dragon.posture() != 1 || flankTick != 0)
                return false;
            if (diveHeight > 4)
                throw new IllegalStateException("High pass over call mark " + diveHeight);
            double gap = p.position().subtract(challengeMark).horizontalDistance();
            if (gap < 4)
                throw new IllegalStateException("Challenge not dodged " + gap);
            flankTick = tick;
            flankHealth = dragon.getHealth();
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            System.out.printf("DUEL_PASS sidestep gap=%.2f opportunity=true%n", gap);
        } else if (phaseThree == 0) {
            if (secondOpen == 0 && dragon.visualPhase() == 2 && !dragon.inRite())
                secondOpen = tick;
            int state = dragon.cloudState();
            if (cloudHit == 0 && (state & 63) != 0) {
                cloudHit = tick;
                if (cloudLoose == 0 || tick - cloudLoose < 10 || !StormBanks.missing(state, cloudArm)
                        || StormBanks.stored(state) != 1 || dragon.getHealth() >= cloudHp)
                    throw new IllegalStateException("Cloud miss state=" + state + " arm=" + cloudArm + " health=" + dragon.getHealth());
                if (dragon.inRite() || dragon.posture() != 1)
                    throw new IllegalStateException("Cloud hit missed phase boundary, elapsed=" + (tick - phaseTwo));
                // Exercise the stored counter on the next thunder cast without waiting for a random pick.
                dragon.chain.script(Battle.Move.THUNDER);
                System.out.printf("DUEL_PASS cloud tick=%d arm=%d flight=%d damage=%.2f recovery=true%n",
                        tick, cloudArm, tick - cloudLoose, cloudHp - dragon.getHealth());
            }
            if (secondOpen == 0 && tick - phaseTwo > Battle.DOME_TICKS + 110
                    || secondOpen > 0 && tick - secondOpen > 270
                    || cloudLoose > 0 && tick - cloudLoose > 46 && cloudHit == 0)
                throw new IllegalStateException("No cloud counter shot=" + cloudLoose + " hit=" + cloudHit
                        + " state=" + state + " move=" + move + " clock=" + age + " tick=" + tick);
            if (move != Battle.Move.THUNDER)
                return false;
            if (age < -3 && cloudHit != 0)
                p.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
            if (age >= 0 && !muted) {
                if (age > 2 || !StormBanks.quiet(state, 0) || StormBanks.stored(state) != 0
                        || !dragon.sigils(0).isEmpty() || p.getHealth() < p.getMaxHealth()
                        || p.hasEffect(net.minecraft.world.effect.MobEffects.RESISTANCE))
                    throw new IllegalStateException("First bolt not suppressed age=" + age + " state=" + state + " hp=" + p.getHealth());
                muted = true;
                System.out.printf("DUEL_PASS cloud quiet=true hp=%.1f resistance=false%n", p.getHealth());
            }
            if (age > 3 && age < 14 && !dragon.sigils(0).isEmpty())
                secondBolt = true;
            if (age >= 16 && muted && secondBolt) {
                if (p.getHealth() >= p.getMaxHealth())
                    throw new IllegalStateException("Second bolt should still land");
                System.out.printf("DUEL_PASS cloud followup=true hp=%.1f%n", p.getHealth());
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE,
                        1000, 4, false, false));
                dragon.chain.script(null);
                phaseThree = tick;
                dragon.setHealth(dragon.getMaxHealth() * .29f);
            }
        } else if (move == Battle.Move.ECLIPSE) {
            if (eclipse == 0) {
                eclipse = tick;
                p.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
                stormHealth = p.getHealth();
            }
            if (p.getHealth() < stormHealth)
                throw new IllegalStateException("Missed a ring while drawing, age=" + age + " hp=" + p.getHealth());
            if (age >= 0 && (innerRange < 0 || age >= 24 && outerRange < 0)) {
                double gap = p.position().subtract(dragon.castOrigin().add(dragon.sigils(0).getFirst())).horizontalDistance();
                if (age < 24)
                    innerRange = gap;
                else
                    outerRange = gap;
                System.out.printf("CHALLENGE ring age=%d radius=%.2f hp=%.1f%n", age, gap, p.getHealth());
            }
            if (cuts != dragon.cutChannels()) {
                cuts = dragon.cutChannels();
                System.out.printf("CHALLENGE tick=%d age=%d channels=%d shot=%d%n", tick, age, cuts, shots);
            }
            if (age >= Battle.CLOSE_EYE)
                throw new IllegalStateException("Eye still casting " + shots + " shots, mask=" + cuts);
        } else if (eclipse > 0 && tick - eclipse > 2 && dragon.staggerTicks() > 0) {
            var ghosts = p.level().getEntities(ModEntities.STORM_EYE, p.getBoundingBox().inflate(96), e -> true);
            if (dragon.cutChannels() != Battle.ALL_CHANNELS || !ghosts.isEmpty() || shots != 3)
                throw new IllegalStateException("Incomplete dispel mask=" + dragon.cutChannels() + " eyes=" + ghosts.size());
            if (innerRange <= Battle.INNER || outerRange > Battle.INNER || p.getHealth() < stormHealth)
                throw new IllegalStateException("Failed moving bow trial " + innerRange + " " + outerRange);
            System.out.printf("DUEL_PASS interrupt shots=%d ticks=%d stagger=%d orphan=false%n", shots, tick - eclipse, dragon.staggerTicks());
            interrupt = tick;
        }
        return false;
    }

    private void strikeHead(Minecraft mc, WhiteDragon d) {
        var eye = mc.player.getEyePosition();
        var head = mc.level.getEntities(ModEntities.PART, d.getBoundingBox().inflate(18),
                a -> a.isPartOf(d) && a.isWeakpoint()).stream()
                .min(java.util.Comparator.comparingDouble(a -> a.getBoundingBox().distanceToSqr(eye)));
        head.ifPresent(a -> look(mc, a.center()));
        if (tick - flankTick >= 13 && tick - headSwing >= 13 && mc.hitResult instanceof EntityHitResult h
                && h.getEntity() instanceof DragonPart part && part.isPartOf(d) && part.isWeakpoint()) {
            headSwing = tick;
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
        }
    }

    private void challengeFrame(Minecraft mc, WhiteDragon d) {
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        // Dodge against the recovery turn. No movement assistance once the pass ends.
        mc.options.keyLeft.setDown(locked != 0 && flankTick == 0 && tick - locked < 29);
        if (flankTick != 0 && phaseTwo == 0) {
            strikeHead(mc, d);
            return;
        }
        if (phaseTwo != 0 && phaseThree == 0 && d.visualPhase() == 2) {
            mc.options.keyRight.setDown(false);
            if (cloudDraw == 0) {
                // Skyfall only exposes the head on a miss. Run beyond the last
                // shockwave while its centre is locked, then draw from the flank.
                if (Battle.Move.fromCast(d.casting()) == Battle.Move.SKYFALL && d.clock() < Battle.SKY_IMPACT) {
                    Vec3 lane = d.castOrigin().subtract(Vec3.atCenterOf(d.stormCenter())).horizontal();
                    if (lane.lengthSqr() < 1)
                        lane = new Vec3(1, 0, 0);
                    look(mc, mc.player.getEyePosition().add(lane));
                    mc.options.keyUp.setDown(true);
                    mc.options.keySprint.setDown(true);
                    return;
                }
                mc.options.keySprint.setDown(false);
                // Clouds are interactive after the dome. Time the arrow so it reaches
                // the bank in the recovery following the opening skyfall.
                look(mc, d.getEyePosition());
                if (secondOpen == 0 || Battle.Move.fromCast(d.casting()) != Battle.Move.SKYFALL
                        || d.clock() < Battle.SKY_IMPACT)
                    return;
                cloudDraw = tick;
            }
            var sky = StormBanks.Sky.at(mc.level.getGameTime() + 21, false, 0);
            Vec3 center = Vec3.atCenterOf(d.stormCenter());
            if (cloudArm < 0) {
                double best = Double.NEGATIVE_INFINITY;
                for (int i = 0; i < 6; i++) {
                    Vec3 aim = center.add(sky.block(i, 1).base());
                    double score = d.distanceToSqr(aim) - 1.35 * mc.player.distanceToSqr(aim);
                    if (score > best) {
                        best = score;
                        cloudArm = i;
                    }
                }
            }
            if (cloudHit > 0 && tick - cloudHit > 14) {
                look(mc, d.getEyePosition());
                return;
            }
            Vec3 mark = center.add(sky.block(cloudArm, 1).base());
            look(mc, mark.add(0, cloudLoose == 0 ? 10 : 1, 0));
            boolean drawing = tick - cloudDraw < 21;
            mc.options.keyUse.setDown(drawing);
            if (!drawing && cloudLoose == 0)
                cloudLoose = tick;
            return;
        }
        if (stormWind != null) {
            double gap = mc.player.position().subtract(stormWind).horizontalDistance();
            boolean walk = gap > 1.65 && columnRise < 2;
            mc.options.keyUp.setDown(walk);
            mc.options.keyJump.setDown(!walk && columnSwing == 0);
            look(mc, walk ? stormWind.add(0, 1.2, 0) : d.getEyePosition());
            if (columnRise >= 4.6 && columnSwing == 0) {
                columnSwing = tick;
                KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            }
            return;
        }
        if (eclipse > 0 && d.casting() == Battle.Move.ECLIPSE.ordinal() + 1) {
            look(mc, d.castOrigin().add(0, Battle.EYE_HEIGHT, 0));
            double range = mc.player.position().subtract(d.castOrigin()).horizontalDistance();
            mc.options.keyDown.setDown(d.clock() < 0 && range < 4.55);
            mc.options.keyUp.setDown(d.clock() >= 0 && range > 1.7);
            if (d.clock() < Battle.OPEN_EYE + 10)
                return;
            if (shots < 3 && tick - loose >= 3) {
                if (drawStart == 0)
                    drawStart = tick;
                if (tick - drawStart < 20) {
                    mc.options.keyUse.setDown(true);
                } else {
                    mc.options.keyUse.setDown(false);
                    loose = tick;
                    shots++;
                    drawStart = 0;
                }
            }
            return;
        }
        look(mc, d.getEyePosition());
        boolean aim = locked == 0 && (calledAt == 0 || tick - calledAt <= 4);
        mc.options.keyShift.setDown(aim);
        if (aim && calledAt == 0 && mc.player.isShiftKeyDown() && d.getY() > mc.player.getY() + 11) {
            calledAt = tick;
            challengeMark = mc.player.position();
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
        }
    }

    private int cloudSpoke;

    private void aimAtBank(Minecraft mc, WhiteDragon d) {
        // The bow is released after 22 ticks. Lead the converging cloud rather
        // than aiming down the centre at the eye, 20+ blocks away from this ray.
        int ahead = 22 - (tick - eclipse) + 18;
        var sky = StormBanks.Sky.at(mc.level.getGameTime() + ahead, true, d.clock() + ahead);
        Vec3 center = d.castOrigin();
        if (cloudArm == -1) {
            double best = -1;
            for (int i = 0; i < StormBanks.ARMS; i++) {
                Vec3 target = center.add(sky.block(i, 2).base());
                if (sky.spoke(i) % 3 == 0 || d.distanceToSqr(target) < best
                        || mc.level.clip(new ClipContext(mc.player.getEyePosition(), target.add(0, 8, 0),
                                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() != HitResult.Type.MISS)
                    continue;
                cloudArm = i;
                cloudSpoke = sky.spoke(i);
                best = d.distanceToSqr(target);
            }
        }
        if (cloudArm < 0)
            throw new IllegalStateException("No visible cloud bank from " + mc.player.position());
        look(mc, center.add(sky.block(cloudArm, 2).base()).add(0, 8, 0));
    }

    private void look(Minecraft mc, Vec3 point) {
        Vec3 v = point.subtract(mc.player.getEyePosition());
        mc.player.setYRot((float) Math.toDegrees(Math.atan2(-v.x, v.z)));
        mc.player.setXRot((float) -Math.toDegrees(Math.atan2(v.y, v.horizontalDistance())));
    }

    private void ring(Minecraft mc) {
        look(mc, Vec3.atCenterOf(pin));
        if (tick - lastUse >= 9 && mc.hitResult instanceof BlockHitResult block && block.getBlockPos().equals(pin)) {
            lastUse = tick;
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            rang = true;
        }
    }

    public void frame(Minecraft mc, long elapsed) {
        if (pin == null) {
            if (dragon != null && mc.level.getEntity(dragon.getId()) instanceof WhiteDragon d)
                challengeFrame(mc, d);
            return;
        }
        boolean retreat = elapsed > 2_100_000_000L && elapsed < 3_600_000_000L;
        mc.options.keyDown.setDown(retreat);
        if (elapsed < 2_000_000_000L && !rang && elapsed > 700_000_000L)
            ring(mc);
        if (dragon == null || !(mc.level.getEntity(dragon.getId()) instanceof WhiteDragon d))
            return;
        if (locked != 0 && phaseTwo == 0) {
            mc.options.keyRight.setDown(tick - locked < 21);
            if (flankTick != 0)
                strikeHead(mc, d);
            else
                mc.player.setYRot(d.aim());
            return;
        }
        boolean riding = takeoff > 0 && phaseThree == 0;
        mc.options.keyUp.setDown(riding);
        mc.options.keyRight.setDown(riding);
        if (riding) {
            look(mc, d.getEyePosition());
            if (tick - takeoff > 29 && tick - lastUse >= 6 && mc.player.distanceToSqr(d) < 8 * 8) {
                lastUse = tick;
                KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            }
        } else if (ready && takeoff == 0) {
            ring(mc);
        } else if (eclipse > 0 && shot == 0) {
            aimAtBank(mc, d);
            if (tick - eclipse < 22)
                mc.options.keyUse.setDown(true);
            else {
                mc.options.keyUse.setDown(false);
                shot = tick;
            }
        } else if (shot > 0 && d.clock() < 0 && tick - shot >= 4) {
            // Walk east after the arrow leaves. Return only after the inner pulse.
            boolean go = mc.player.getX() - d.castOrigin().x < 4.55;
            mc.options.keyUp.setDown(go);
            look(mc, go ? d.castOrigin().add(8, 1, 0) : d.castOrigin().add(0, .45, 0));
        } else if (shot > 0 && d.clock() >= 0 && d.clock() < 22 && mc.player.getX() - d.castOrigin().x > 1.1) {
            mc.options.keyUp.setDown(true);
            look(mc, d.castOrigin().add(0, 1.5, 0));
        } else if (hit && !grounded && d.clock() >= 0) {
            ring(mc);
        } else if (shot > 0 && d.clock() >= 25) {
            look(mc, d.getEyePosition());
            mc.options.keyJump.setDown(d.clock() >= Battle.SLAM - 6 && d.clock() < Battle.SLAM + 17);
            if (columnSwing == 0 && columnRise > 4.8) {
                columnSwing = tick;
                KeyMapping.click(mc.options.keyAttack.getDefaultKey());
            }
        } else {
            look(mc, d.getEyePosition());
        }
    }

    public void reset(Minecraft mc) {
        mc.options.keySprint.setDown(false);
        mc.options.keyLeft.setDown(false);
        mc.options.keyShift.setDown(false);
        mc.options.keyJump.setDown(false);
        mc.options.keyUp.setDown(false);
        mc.options.keyDown.setDown(false);
        mc.options.keyRight.setDown(false);
        mc.options.keyUse.setDown(false);
    }
}
