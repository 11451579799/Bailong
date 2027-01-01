package dev.jixue.entity;

import dev.jixue.combat.Battle;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.content.ModEntities;
import dev.jixue.world.ModBlocks;
import dev.jixue.world.PylonEntity;
import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A local player's observation and input loop. No server state or damage APIs. */
public final class BalancePlayer {
    private record Skill(int lag, float turn, float spread, double miss) {}
    private record View(Vec3 head, Vec3 velocity, Vec3 neck, Vec3 close, Battle.Move move, int clock, Vec3 mark,
                        boolean jump, boolean open, boolean down, boolean mount, boolean riding, boolean ward, boolean dome,
                        boolean duel, boolean call, BlockPos pylon, boolean charged, boolean linked,
                        boolean secondAct, boolean spark) {}

    private final Skill skill;
    private final String style;
    private final boolean mixed;
    private final boolean strict;
    private final Random random;
    private final BlockPos altar;
    private final ArrayDeque<View> views = new ArrayDeque<>();
    private final Set<KeyMapping> held = new LinkedHashSet<>(), next = new LinkedHashSet<>();
    private KeyMapping click;
    private String action = "wait";
    private int presses;
    private int tick, swing = -100, use = -100, eat = -100, meal = -1, wardTicks, ridingTicks;
    private int lastSeen = -100, hand;
    private int previousCue, caught = -100;
    private Vec3 lastHead, velocity = Vec3.ZERO;
    private float yawError, pitchError;
    private boolean late;
    private int challenge = -100, nextSeal = 480, sealStart, fleeUntil;
    private BlockPos seal, lastSeal;
    private boolean returning;
    private Vec3 shelter;
    private float lastHealth = 20;
    private int flinch;
    private BlockPos calledPin;
    private Zombie pathProbe;
    private BlockPos destination;
    private Vec3 waypoint;
    private int repath;

    public BalancePlayer(String style, String profile, long seed, BlockPos altar) {
        this.style = style;
        mixed = style.equals("mixed") || style.equals("ridefirst");
        strict = style.equals("guardclimb") || style.equals("guardbolt") || style.equals("guardwire");
        this.altar = altar;
        random = new Random(seed);
        hand = (seed & 1) == 0 ? -1 : 1;
        skill = switch (profile) {
            case "regular" -> new Skill(5, 13, 2.3f, .10);
            case "practiced" -> new Skill(3, 20, 1.1f, .04);
            case "slow" -> new Skill(8, 9, 3.8f, .20);
            default -> throw new IllegalArgumentException(profile);
        };
    }

    public String action() { return action; }
    public int presses() { return presses; }

    public void play(ClientGameTestContext context) {
        next.clear();
        click = null;
        context.runOnClient(this::decide);
        var input = context.getInput();
        // TestInput.pressKey waits an extra game tick. Release single clicks on
        // our next iteration so every strategy gets one observation per tick.
        if (click != null)
            next.add(click);
        for (var key : held)
            if (!next.contains(key))
                input.releaseKey(key);
        for (var key : next)
            if (!held.contains(key)) {
                input.holdKey(key);
                presses++;
            }
        held.clear();
        held.addAll(next);
    }

    public void release(ClientGameTestContext context) {
        for (var key : held)
            context.getInput().releaseKey(key);
        held.clear();
    }

    private boolean visible(LocalPlayer p, Vec3 point) {
        Vec3 eye = p.getEyePosition();
        Vec3 delta = point.subtract(eye);
        return (delta.lengthSqr() < 7 || p.getLookAngle().dot(delta.normalize()) > .52)
                && p.level().clip(new ClipContext(eye, point, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    private View observe(Minecraft mc, WhiteDragon d) {
        var p = mc.player;
        Vec3 eye = p.getEyePosition();
        Vec3 head = d.position(), neck = null, close = null;
        double closest = Double.POSITIVE_INFINITY, best = 5.5;
        for (var part : mc.level.getEntities(ModEntities.PART, d.getBoundingBox().inflate(48), a -> a.isPartOf(d))) {
            Vec3 loc = part.getBoundingBox().getCenter();
            double distance = Math.sqrt(part.getBoundingBox().distanceToSqr(eye));
            if (part.slot() == 1)
                head = loc;
            double cost = distance + (part.slot() < 2 ? 0 : 1.35);
            if (cost < best && visible(p, loc)) {
                close = loc;
                best = cost;
            }
            if (CombatMechanics.rideSlot(part.slot()) && d.canMount(p) && distance < closest && visible(p, loc)) {
                neck = loc;
                closest = distance;
            }
        }
        if (d.staggerTicks() > 0)
            head = DuelTrace.focus(d, eye);
        if (visible(p, head)) {
            velocity = tick == lastSeen + 1 ? velocity.lerp(head.subtract(lastHead), .45) : Vec3.ZERO;
            lastHead = head;
            lastSeen = tick;
        } else {
            // A fallen target can disappear behind a low parapet. Remember only
            // the last visible point, never the live position behind cover.
            head = tick - lastSeen < (d.staggerTicks() > 0 ? 30 : 10) ? lastHead : null;
            velocity = velocity.scale(.7);
        }
        // Same warning and wave presentation as BossHud. Do not reveal an unannounced cast.
        var move = Battle.Move.fromCast(d.casting());
        int clock = d.clock();
        if (move != null && clock < -move.lead
                && !(move == Battle.Move.ECLIPSE && Battle.eyeOpen(clock)))
            move = null;
        Vec3 mark = move == null ? null : d.castOrigin();
        boolean jump = false;
        if (move == Battle.Move.WAVE) {
            Vec3 v = p.position().subtract(mark);
            jump = Presentation.clawResponse(clock, v.horizontalDistance(), v.y) == Presentation.Response.JUMP;
        } else if (move == Battle.Move.TAIL || move == Battle.Move.SKYFALL) {
            Vec3 v = p.position().subtract(mark);
            var cue = move == Battle.Move.TAIL
                    ? Presentation.tailResponse(clock, v.horizontalDistance(), v.yRot((float) Math.toRadians(d.aim())).z, v.y)
                    : Presentation.skyfallResponse(clock, v.horizontalDistance(), v.y);
            jump = cue == Presentation.Response.JUMP;
        } else if (move == Battle.Move.ECLIPSE) {
            Vec3 v = p.position().subtract(mark);
            jump = Presentation.eclipseResponse(clock, v.x, v.y, v.z, d.cutChannels()) == Presentation.Response.JUMP;
        }
        BlockPos pin = null;
        boolean charged = false, linked = false;
        if (style.equals("pylon") || mixed || style.equals("guardwire") && d.warded()) {
            for (var dir : Direction.Plane.HORIZONTAL) {
                var pos = altar.relative(dir, 11).above();
                if (!(mc.level.getBlockEntity(pos) instanceof PylonEntity pe))
                    continue;
                linked |= pe.isLinked();
                if (pe.isLinked())
                    continue;
                if (pin == null || pe.isCharged() && !charged || pe.isCharged() == charged
                            && pos.distToCenterSqr(eye) < pin.distToCenterSqr(eye)) {
                    pin = pos;
                    charged = pe.isCharged();
                }
            }
        }
        if (previousCue != d.cuePacked() && Presentation.cueKind(d.cuePacked()) == Presentation.REVERSAL_CATCH)
            caught = tick;
        previousCue = d.cuePacked();
        return new View(head, velocity, neck, close, move, move == null ? 0 : clock, mark, jump,
                d.staggerTicks() > 0 || d.posture() == 1, d.staggerTicks() > 0, d.canMount(p), d.carryingRider(),
                d.warded(), d.underDome(), d.lastStand(), d.canCall() && !d.hasCall() && !d.inRite(), pin, charged,
                linked, d.visualPhase() >= 2, tick - caught < 12);
    }

    private void decide(Minecraft mc) {
        var p = mc.player;
        action = "wait";
        if (p == null || !p.isAlive() || mc.gui.screen() != null)
            return;
        var dragons = mc.level.getEntities(ModEntities.DRAGON, p.getBoundingBox().inflate(96), WhiteDragon::isAlive);
        if (dragons.isEmpty())
            return;
        ++tick;
        views.addLast(observe(mc, dragons.getFirst()));
        if (views.size() <= skill.lag)
            return;
        View v = views.removeFirst();
        if (p.getHealth() < lastHealth - .2)
            flinch = skill.lag / 2;
        lastHealth = p.getHealth();
        if (tick % 10 == 0) {
            yawError = (float) random.nextGaussian() * skill.spread;
            pitchError = (float) random.nextGaussian() * skill.spread;
            late = random.nextDouble() < skill.miss;
        }
        if (flinch > 0 || late && tick % 10 < 4) {
            next.addAll(held);
            action = flinch > 0 ? "flinch" : "late";
            if (flinch > 0)
                flinch--;
            return;
        }
        choose(mc, p, v);
    }

    private void choose(Minecraft mc, LocalPlayer p, View v) {
        var o = mc.options;
        Vec3 pos = p.position(), eye = p.getEyePosition();
        Vec3 inward = Vec3.atBottomCenterOf(altar).subtract(pos).horizontal();
        double radius = inward.length();
        inward = inward.normalize();
        boolean switchOrbit = style.equals("phaseorbit") && v.secondAct;
        boolean steady = switchOrbit || style.equals("orbitsteady") || style.equals("orbitbait")
                || style.equals("orbitguard");
        Vec3 side = new Vec3(inward.z, 0, -inward.x).scale(hand);
        double correction = steady ? Math.clamp((radius - 6.5) * .4, -.65, .65)
                : radius > 8 ? 1 : radius < 5 ? -1 : 0;
        Vec3 run = side.add(inward.scale(correction)).normalize();
        if (radius > 11)
            run = inward;
        // Fixed-hand controls jump at obstacles without swapping direction.
        if (!steady && p.horizontalCollision && tick % 18 == 0)
            hand = -hand;
        boolean orbit = style.startsWith("orbit") || switchOrbit;
        boolean wardClimb = v.ward && style.equals("guardclimb");
        boolean wardWire = v.ward && style.equals("guardwire");
        boolean rider = orbit || mixed || style.equals("ride") || style.equals("pylon") || wardClimb;
        boolean bow = style.equals("bow");
        boolean eyeOpen = v.move == Battle.Move.ECLIPSE && Battle.eyeOpen(v.clock);
        wardTicks = v.ward ? wardTicks + 1 : 0;
        boolean supplement = wardTicks > 300 && !bow && !mixed && !strict
                && !style.equals("melee") && !style.equals("guard");
        boolean shootEye = eyeOpen && (supplement || mixed || bow);
        Vec3 head = v.head;
        double range = head == null ? 200 : head.distanceTo(eye);
        // Matched variants differ only in the choice at a reachable fallen head.
        boolean takeEye = (style.equals("mixed") || style.equals("orbitguard")) && v.down && !v.ward
                && range <= 8.5 && head.y < eye.y + 4.5;
        // Activating a charged pylon during a mount window can also board
        // the dragon. A wire trial must still rely on both connected seals.
        boolean vault = rider && !takeEye && v.mount && v.charged && !v.duel && v.pylon != null
                && v.pylon.closerToCenterThan(pos, 7) && (v.head == null || v.head.y > pos.y + 6);
        var part = mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof DragonPart target ? target : null;
        boolean dash = v.move == Battle.Move.DASH || v.move == Battle.Move.LANCE;
        boolean shield = mixed || style.equals("guard") || style.equals("ride") || strict
                || style.equals("phaseorbit") && !switchOrbit;
        boolean blockable = v.move == Battle.Move.FROST || v.move == Battle.Move.HAIL || v.move == Battle.Move.RING
                || v.move == Battle.Move.THUNDER || v.move == Battle.Move.STAR || v.move == Battle.Move.PETAL;
        boolean defend = !v.open && !v.mount && ((shield || style.equals("orbitguard")) && dash
                && v.clock >= -5 && v.clock <= 7 || shield && blockable && v.clock >= -10 && v.clock <= 0);
        if (dash && !shield && !orbit && head != null && v.clock >= -18 && v.clock < 10) {
            Vec3 dir = head.subtract(pos).horizontal().normalize();
            run = new Vec3(dir.z, 0, -dir.x).scale(hand);
        } else if (dash && shield && !v.open && head != null) {
            run = head.subtract(pos).horizontal().normalize();
        }
        boolean inCover = v.dome && covered(p, eye);
        if (!v.dome || inCover)
            shelter = null;
        else if (shelter == null || tick % 16 == 0)
            shelter = findShelter(p);
        if ((pos.y < altar.getY() - 3.5 && radius > 11) || (radius > 24 && p.onGround()))
            returning = true;
        if ((radius < 9 && pos.y >= altar.getY() - 3) || v.riding)
            returning = false;
        if (style.equals("pylon") || wardWire || seal != null)
            selectSeal(p, v);
        ridingTicks = v.riding ? ridingTicks + 1 : 0;
        if (v.riding) {
            action = "climb";
            next.add(o.keyUp);
            if (ridingTicks < 9)
                next.add(o.keyLeft);
            look(p, head);
            if (slot(mc, 2) && ridingTicks >= 14 && tick - swing >= 9) {
                click = o.keyAttack;
                swing = tick;
                action = "strike";
            }
            return;
        }
        // Release ordinary food for a block or punish. Keep emergency healing.
        if (meal == 5 && (defend || v.open && p.getHealth() >= 6)
                || meal >= 0 && (!p.isUsingItem() && tick - eat > 7 || tick - eat > 40))
            meal = -1;
        if (meal < 0 && tick - eat > 55 && !defend && !shootEye && (!v.open && !v.mount || p.getHealth() < 6)) {
            if (p.getHealth() < 12 && !p.getInventory().getItem(4).isEmpty())
                meal = 4;
            else if (p.getFoodData().getFoodLevel() < 18 && !p.getInventory().getItem(5).isEmpty())
                meal = 5;
            if (meal >= 0)
                eat = tick;
        }
        if (style.equals("guardbolt") && v.ward && !v.down && !returning
                && (meal < 0 || v.spark || v.move == Battle.Move.REBOUND)) {
            // Hold jump for the ward's updraft, then swing on the delayed catch cue.
            // A return stroke has its own telegraph and needs a fresh swing.
            meal = -1;
            boolean rebound = v.move == Battle.Move.REBOUND;
            boolean catchNow = rebound && v.clock >= -skill.lag - 4 && v.clock < 0;
            action = rebound ? "rebound" : "lift";
            look(p, head);
            if (!rebound)
                next.add(o.keyJump);
            if (slot(mc, 2) && !p.onGround() && tick - swing >= 11 && (catchNow || v.spark)) {
                click = o.keyAttack;
                swing = tick;
                action = catchNow ? "catch" : "release";
            }
            return;
        }
        if (shelter != null) {
            action = "shelter";
            meal = -1;
            Vec3 approach = shelterApproach(pos, shelter, altar);
            run = approach == shelter ? route(p, shelter) : approach.subtract(pos).horizontal().normalize();
            look(p, pos.add(run.scale(4)).add(0, 1.6, 0));
        } else if (meal >= 0) {
            action = "eat";
            if (inCover)
                run = Vec3.ZERO;
            look(p, head);
            if (slot(mc, meal))
                next.add(o.keyUse);
        } else if (inCover) {
            action = "shelter";
            look(p, head);
            run = Vec3.ZERO;
        } else if (vault) {
            action = "seekVault";
            Vec3 pin = Vec3.atCenterOf(v.pylon);
            look(p, pin);
            run = pin.distanceTo(eye) > 3.1 ? pin.subtract(pos).horizontal().normalize() : Vec3.ZERO;
            if (slot(mc, 2) && tick - use > 5 && mc.hitResult instanceof BlockHitResult b
                    && b.getBlockPos().equals(v.pylon)) {
                click = o.keyUse;
                use = tick;
                action = "vault";
            }
        } else if (rider && !takeEye && v.mount && (v.neck != null || part != null && CombatMechanics.rideSlot(part.slot()))) {
            action = "approach";
            if (v.neck != null) {
                look(p, v.neck);
                run = v.neck.subtract(pos).horizontal().normalize();
                if (v.neck.subtract(pos).horizontalDistance() < 3.5 && v.neck.y > eye.y + 2.7 && p.onGround())
                    next.add(o.keyJump);
            }
            if (slot(mc, 2) && part != null && CombatMechanics.rideSlot(part.slot()) && tick - use > 4) {
                click = o.keyUse;
                action = "mount";
                use = tick;
            }
            if (tick - use <= 3)
                run = Vec3.ZERO;
        } else if (defend) {
            action = "guard";
            look(p, head);
            if (slot(mc, 3))
                next.add(o.keyUse);
            run = Vec3.ZERO;
        } else if (returning && !shootEye) {
            action = "return";
            run = route(p, Vec3.atBottomCenterOf(altar.south(3)));
            look(p, eye.add(run.scale(4)));
        } else if (seal != null && !v.open && !shootEye) {
            action = "seekSeal";
            Vec3 point = Vec3.atCenterOf(seal);
            Vec3 approach = Vec3.atBottomCenterOf(sealStand(seal));
            run = route(p, approach);
            look(p, point.distanceTo(eye) < 5 ? point : eye.add(run.scale(4)));
            if (point.distanceTo(eye) < 4 && mc.hitResult instanceof BlockHitResult b && b.getBlockPos().equals(seal)) {
                next.add(o.keyShift);
                run = Vec3.ZERO;
                // A severed horn or a recovered arrow can occupy the first free slot.
                int empty = p.getInventory().getFreeSlot();
                if (empty >= 0 && empty < 9 && slot(mc, empty) && p.isShiftKeyDown() && tick - use > 9) {
                    click = o.keyUse;
                    action = "wire";
                    use = tick;
                }
            }
        } else if (v.pylon != null && !v.duel && !v.dome && !v.open && !v.linked && !(wardWire && v.mount)
                && (v.call && !v.charged || v.charged && eyeOpen) && !shootEye
                && tick >= fleeUntil
                && (style.equals("pylon") || v.pylon.closerToCenterThan(pos, 6))) {
            action = "seekPin";
            var pin = Vec3.atCenterOf(v.pylon);
            look(p, pin);
            run = pin.distanceTo(eye) < 5 ? pin.subtract(pos).horizontal().normalize()
                    : route(p, pin.add(inward.scale(2)).add(0, -2.5, 0));
            if (slot(mc, 2) && mc.hitResult instanceof BlockHitResult b && b.getBlockPos().equals(v.pylon)
                    && tick - use >= 10) {
                click = o.keyUse;
                action = "ring";
                use = tick;
                calledPin = v.pylon;
                fleeUntil = tick + (v.charged ? 26 : 140);
            }
        } else if ((style.equals("orbitcall") || style.equals("orbitbait") || style.equals("orbitguard")
                || style.equals("ride") || mixed || switchOrbit || wardClimb || wardWire && v.linked)
                && v.call && !v.open
                && !shootEye && head != null && head.y > eye.y + 7 && p.onGround() && tick - challenge >= 28) {
            action = "challenge";
            next.add(o.keyShift);
            double error = look(p, head);
            if (slot(mc, 2) && p.isShiftKeyDown() && error < 12 && !p.isUsingItem()) {
                click = o.keyAttack;
                challenge = swing = tick;
            }
        } else if (shootEye || (bow || mixed && range > 5 && !v.open) && head != null) {
            action = shootEye ? supplement ? "assist" : "eye" : "draw";
            Vec3 aim = shootEye ? v.mark.add(0, Battle.EYE_HEIGHT, 0) : head;
            double fly = aim.distanceTo(eye) / 2.95;
            if (!shootEye)
                aim = aim.add(v.velocity.scale(Math.min(14, fly + skill.lag)));
            double error = look(p, aim.add(0, .025 * fly * fly, 0));
            if (slot(mc, 1)) {
                if (p.getTicksUsingItem() < 20 || error > 8 && p.getTicksUsingItem() < 32)
                    next.add(o.keyUse);
                else
                    action = shootEye ? supplement ? "assistShot" : "eyeShot" : "shoot";
            }
        } else {
            action = orbit ? "orbit" : "seek";
            Vec3 aim = !orbit && !bow && !takeEye && v.close != null && !v.mount && range > 4 ? v.close : head;
            look(p, aim);
            // Hold the counter lane until the head descends. Orbit probes keep circling.
            if (!orbit && !bow && v.open && aim != null && radius < 15)
                run = Vec3.ZERO;
            if ((!orbit || v.open) && !bow && (v.open || !dash && range < 15 || v.close != null) && aim != null
                    && aim.y < eye.y + 5 && radius < 15 && (v.open || tick >= fleeUntil)) {
                Vec3 gap = aim.subtract(eye);
                run = !orbit && v.down && p.horizontalCollision && gap.horizontalDistance() > 4
                        ? route(p, aim) : gap.horizontalDistance() > 2.1 ? gap.horizontal().normalize() : Vec3.ZERO;
                if (p.onGround() && gap.horizontalDistance() < 4 && gap.y > 2.4)
                    next.add(o.keyJump);
            }
            if (slot(mc, 2) && part != null && !bow && !(strict && v.ward)
                    && (!orbit || v.open && part.slot() <= 1)
                    && tick - swing >= 12 && p.getAttackStrengthScale(0) >= .94) {
                click = o.keyAttack;
                action = "swing";
                swing = tick;
            }
        }
        if (wardWire && v.linked && !defend && !returning)
            run = radius > 3 ? inward : side;
        if (!returning && calledPin != null && tick < fleeUntil && !v.open && !v.mount && !v.dome && !defend) {
            // Circle a few blocks from the called stele so the committed lane misses
            // while the charged block remains within a short run for the vault.
            Vec3 toPin = Vec3.atCenterOf(calledPin).subtract(pos).horizontal();
            double gap = toPin.length();
            Vec3 tangent = new Vec3(toPin.z, 0, -toPin.x).normalize().scale(hand);
            run = gap > 4 ? toPin.normalize() : gap < 2.8 ? toPin.normalize().scale(-1) : tangent;
        }
        walk(o, p, run);
        if (p.onGround() && (p.horizontalCollision && run.lengthSqr() > 0
                || !orbit && v.jump))
            next.add(o.keyJump);
    }

    private BlockPos sealStand(BlockPos target) {
        return target.offset(2 * Integer.signum(altar.getX() - target.getX()), -1,
                2 * Integer.signum(altar.getZ() - target.getZ()));
    }

    private void selectSeal(LocalPlayer p, View view) {
        if (returning || view.duel || view.linked || view.dome || view.riding
                || seal != null && (tick - sealStart > 180 || !p.level().getBlockState(seal).is(ModBlocks.RUIN_SEAL))) {
            if (seal != null) {
                lastSeal = seal;
                seal = null;
                nextSeal = tick + (view.linked ? 430 : 160);
            }
            return;
        }
        if (seal != null || tick < nextSeal || tick < fleeUntil || !p.onGround())
            return;
        int best = Integer.MAX_VALUE;
        // An intact seal may hang over a broken bridge. Choose a walkable
        // approach to the platform, not the closest block through the floor.
        for (var dir : Direction.Plane.HORIZONTAL) {
            var candidate = altar.relative(dir, 21).above();
            if (!p.level().getBlockState(candidate).is(ModBlocks.RUIN_SEAL))
                continue;
            var path = pathTo(p, sealStand(candidate));
            if (path == null || !path.canReach())
                continue;
            int cost = path.getNodeCount() + (candidate.equals(lastSeal) ? 40 : 0);
            if (cost < best) {
                best = cost;
                seal = candidate;
            }
        }
        if (seal == null)
            nextSeal = tick + 120;
        else
            sealStart = tick;
    }

    // Vanilla walking pathfinder on the local collision map. The probe is never
    // added to a level. Only the movement keys can carry the real player there.
    private Path pathTo(LocalPlayer p, BlockPos target) {
        if (pathProbe == null)
            pathProbe = new Zombie(p.level());
        pathProbe.setPos(p.position());
        pathProbe.setOnGround(true);
        return pathProbe.getNavigation().createPath(target, 0, 48);
    }

    private Vec3 route(LocalPlayer p, Vec3 goal) {
        Vec3 pos = p.position(), direct = goal.subtract(pos).horizontal();
        if (direct.length() < 2 && Math.abs(goal.y - pos.y) < 1.5)
            return direct.normalize();
        BlockPos block = BlockPos.containing(goal);
        if (!block.equals(destination) || tick >= repath || waypoint == null
                || waypoint.subtract(pos).horizontalDistance() < .55) {
            var path = pathTo(p, block);
            destination = block;
            repath = tick + 6;
            waypoint = goal;
            if (path != null)
                for (int i = 1; i < path.getNodeCount(); i++) {
                    Vec3 next = Vec3.atBottomCenterOf(path.getNodePos(i));
                    if (next.subtract(pos).horizontalDistance() >= .8) {
                        waypoint = next;
                        break;
                    }
                }
            if (returning && waypoint == goal && (path == null || !path.canReach())) {
                Vec3 sideways = new Vec3(direct.z, 0, -direct.x).normalize().scale(hand);
                waypoint = pos.add(sideways.scale(3)).add(direct.normalize());
            }
        }
        return waypoint.subtract(pos).horizontal().normalize();
    }

    private boolean covered(LocalPlayer p, Vec3 eye) {
        var roof = p.level().clip(new ClipContext(eye, eye.add(0, 64, 0), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p));
        return roof.getType() == HitResult.Type.BLOCK && roof.getLocation().y > eye.y + .35;
    }

    // After a dismount, descend over the open court before walking under the gate.
    // Being directly above its roof cannot satisfy the overhead cover check.
    static Vec3 shelterApproach(Vec3 feet, Vec3 cover, BlockPos altar) {
        return feet.y > cover.y + 2.5 ? Vec3.atBottomCenterOf(altar.north(3)) : cover;
    }

    private Vec3 findShelter(LocalPlayer p) {
        Vec3 eye = p.getEyePosition();
        // A player familiar with the arena can return to the northern moon gate.
        Vec3 gate = Vec3.atBottomCenterOf(altar.offset(0, -1, -8));
        if (covered(p, gate.add(0, 1.62, 0)))
            return gate;
        for (int radius = 1; radius <= 13; radius++) {
            for (int k = 0; k < 16; k++) {
                double a = k * Math.PI / 8;
                Vec3 target = eye.add(radius * Math.cos(a), 0, radius * Math.sin(a));
                if (visible(p, target) && covered(p, target)
                        && p.level().noBlockCollision(null, p.getBoundingBox().move(target.subtract(eye))))
                    return target.add(0, -p.getEyeHeight(), 0);
            }
        }
        return null;
    }

    private boolean slot(Minecraft mc, int slot) {
        if (mc.player.getInventory().getSelectedSlot() == slot)
            return true;
        click = mc.options.keyHotbarSlots[slot];
        return false;
    }

    private double look(LocalPlayer p, Vec3 point) {
        if (point == null) {
            p.setYRot(p.getYRot() + hand * skill.turn * .65f);
            p.setXRot(p.getXRot() + Math.clamp((-30 - p.getXRot()) * .18f, -skill.turn, skill.turn));
            return 180;
        }
        Vec3 vec = point.subtract(p.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-vec.x, vec.z)) + yawError;
        float pitch = (float) -Math.toDegrees(Math.atan2(vec.y, vec.horizontalDistance())) + pitchError;
        float dx = Mth.wrapDegrees(yaw - p.getYRot()), dy = pitch - p.getXRot();
        p.setYRot(p.getYRot() + Math.clamp(dx, -skill.turn, skill.turn));
        p.setXRot(Math.clamp(p.getXRot() + Math.clamp(dy, -skill.turn, skill.turn), -89f, 89f));
        return Math.hypot(dx, dy);
    }

    private void walk(Options o, LocalPlayer p, Vec3 dir) {
        Vec3 facing = Vec3.directionFromRotation(0, p.getYRot());
        double forward = facing.dot(dir), right = facing.x * dir.z - facing.z * dir.x;
        if (forward > .38) {
            next.add(o.keyUp);
            next.add(o.keySprint);
        } else if (forward < -.38)
            next.add(o.keyDown);
        if (right > .38)
            next.add(o.keyRight);
        else if (right < -.38)
            next.add(o.keyLeft);
    }
}
