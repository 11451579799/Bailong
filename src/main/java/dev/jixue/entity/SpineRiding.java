package dev.jixue.entity;

import dev.jixue.math.Easing;
import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Presentation;
import dev.jixue.flight.Flight;
import dev.jixue.flight.PursuitPath;
import dev.jixue.network.LightningBeam;
import dev.jixue.network.RideSignal;
import dev.jixue.world.PylonEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** The rider moves through vanilla collision. The dragon owns attack timing and execution damage. */
final class SpineRiding {
    private final WhiteDragon dragon;
    private final CombatMechanics.ExchangeTracker exchanges;
    private final DragonPart[] parts;
    private int vaultReady;
    private int climb;
    private Vec3 climbPivot;

    SpineRiding(WhiteDragon dragon, CombatMechanics.ExchangeTracker exchanges, DragonPart[] parts) {
        this.dragon = dragon;
        this.exchanges = exchanges;
        this.parts = parts;
    }

    boolean canVault() { return dragon.tickCount >= vaultReady; }
    boolean climbing() { return climb > 0; }
    void cancelClimb() { climb = 0; }

    void startClimb(Vec3 pivot) {
        climbPivot = pivot;
        climb = CombatMechanics.SPINE_RIDE_MAX_TICKS;
    }

    Vec3 climbPath(int orbitHand, boolean free) {
        if (climb > 0 && !exchanges.hasRiders())
            cancelClimb();
        if (climb > 0 && --climb > 0 && free)
            return PursuitPath.ahead(dragon.position(), climbPivot, orbitHand, 10.5, dragon.lastStand() ? 1.6 : 22, false);
        return null;
    }

    void instructRider(ServerPlayer player) {
        player.sendOverlayMessage(Component.translatable("combat.jixue.climb"));
    }

    void vaultFromPylon(ServerLevel s, ServerPlayer p, PylonEntity pin) {
        if (!dragon.valid(p) || p.isPassenger() || p.isShiftKeyDown() || exchanges.spineRide(p.getUUID()) != null
                || exchanges.reversal(p.getUUID()) != null)
            return;
        if (dragon.tickCount < vaultReady) {
            p.sendOverlayMessage(Component.translatable("combat.jixue.vault_cd", (vaultReady - dragon.tickCount + 19) / 20));
            return;
        }
        if (dragon.staggered() || dragon.getY() < p.getY() + 6) {
            p.sendOverlayMessage(Component.translatable("combat.jixue.low"));
            return;
        }
        int slot = -1;
        double best = 52 * 52;
        Vec3 above = p.position().add(0, 4, 0);
        for (int i = 3; i <= 6; i++) {
            if (parts[i] == null || parts[i].isRemoved())
                continue;
            Vec3 target = saddle(parts[i]);
            double distance = target.distanceToSqr(above);
            if (distance < best && target.y > above.y && s.clip(new ClipContext(above, target,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) {
                slot = i;
                best = distance;
            }
        }
        if (slot < 0 || !s.noBlockCollision(p, p.getBoundingBox().deflate(.01).expandTowards(0, 4, 0))) {
            p.sendOverlayMessage(Component.translatable("combat.jixue.blocked"));
            return;
        }
        if (!exchanges.startSpineRide(p.getUUID(), slot))
            return;
        var ride = exchanges.spineRide(p.getUUID());
        ride.reelTicks = 1;
        Vec3 flank = flank(parts[slot], parts[slot - 1]);
        ride.reelSide = flank.dot(p.position().subtract(parts[slot].center())) < 0 ? -1 : 1;
        vaultReady = dragon.tickCount + 280;
        pin.discharge(s);
        startClimb(p.position());
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 140, 0, false, false));
        LightningBeam.send(s, pin.tetherTip(), saddle(parts[slot]));
        dragon.soundAt(s, p.position(), SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), 1.25f, .82f);
        p.sendOverlayMessage(Component.translatable("combat.jixue.vault"));
    }

    void dismount(ServerPlayer p, boolean executed) {
        exchanges.endSpineRide(p.getUUID());
        RideSignal.send(p, false);
        p.setDeltaMovement(p.getLookAngle().horizontal().scale(executed ? -.55 : -.35).add(0, executed ? .72 : .38, 0));
        p.resetFallDistance();
        p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 220, 0, false, false));
        p.syncVelocity = true;
    }

    private static Vec3 saddle(DragonPart part) {
        // The mane and dorsal spines extend above the damage volumes. Leave
        // room for the next simulation step as the neck rises under the rider.
        double crest = part.isWeakpoint() ? .68 : 1.48;
        double rise = Math.clamp(part.moveDelta().y, 0, .75);
        return part.center().add(0, part.getBbHeight() * .5 + crest + rise, 0);
    }

    private static Vec3 flank(DragonPart here, DragonPart next) {
        if (next == null)
            return Vec3.ZERO;
        Vec3 along = next.center().subtract(here.center());
        return new Vec3(along.z, 0, -along.x).normalize();
    }

    boolean followSpine(ServerLevel s, ServerPlayer p, CombatMechanics.SpineRideState ride, Flight serverFlight) {
        if (++ride.ticks > CombatMechanics.SPINE_RIDE_MAX_TICKS || p.isShiftKeyDown()) {
            dismount(p, false);
            return false;
        }
        if (ride.ticks % 10 == 1)
            RideSignal.send(p, true);
        if (ride.ticks == CombatMechanics.SPINE_RIDE_MAX_TICKS - 12) {
            dragon.emitCue(Presentation.BUCK, p.position());
            dragon.soundAt(s, p.position(), DragonVoice.STRAIN, 1.1f, .73f);
        }
        var keys = p.getLastClientInput();
        int priorSide = ride.side;
        double t = ride.reelTicks > 0 ? 0 : ride.advance(dragon.lastStand(), keys.forward(), keys.left(), keys.right());
        DragonPart here = parts[ride.partSlot], next = parts[Math.max(1, ride.partSlot - 1)];
        if (here == null || here.isRemoved() || next == null || next.isRemoved()) {
            dismount(p, false);
            return false;
        }
        Vec3 target = saddle(here).lerp(saddle(next), t);
        if (ride.side != 0 && serverFlight != null && serverFlight.hasPose())
            target = target.add(dragon.pupilPosition(1).subtract(dragon.pupilPosition(-1)).horizontal().normalize().scale(ride.side * .85));
        boolean reel = ride.reelTicks > 0;
        if (reel) {
            // Pass outside the ribs on the nearer flank. Curl inward only
            // once both the camera and feet have cleared the moving back.
            double arc = 4.6 * Easing.smooth((target.y - p.getY() + .6) / 4.5);
            target = target.add(flank(here, next).scale(ride.reelSide * arc));
        }
        Vec3 gap = target.subtract(p.position());
        if (reel && gap.lengthSqr() < 2.25 * 2.25) {
            reel = false;
            ride.reelTicks = ride.ticks = 0;
            instructRider(p);
            dragon.soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_CHIME, .95f, 1.1f);
        }
        Vec3 riderVelocity = gap.lengthSqr() > 4 ? gap.normalize().scale(reel ? 1.86 : 1.55) : gap.scale(.775);
        if (reel && ride.reelTicks++ <= 3)
            riderVelocity = new Vec3(0, 1.46, 0);
        if (ride.reelTicks > 48 || gap.lengthSqr() > (reel ? 60 * 60 : 12 * 12)
                || !s.noBlockCollision(p, p.getBoundingBox().deflate(.01).expandTowards(riderVelocity))) {
            dismount(p, false);
            return false;
        }
        // Use normal player motion, retaining collision and camera control across every joint.
        p.setDeltaMovement(riderVelocity);
        p.resetFallDistance();
        p.syncVelocity = true;
        if (reel) {
            if (ride.reelTicks % 5 == 0)
                LightningBeam.send(s, p.getEyePosition(), target);
            return false;
        }
        boolean ready = ride.ready();
        boolean execute = ride.execute(gap.lengthSqr() < 2.25 * 2.25, p.getCurrentSwing());
        if (!ready && ride.ready() || priorSide != ride.side || ride.ticks % 26 == 0) {
            String choice = dragon.severedHorns() == CombatMechanics.BOTH_HORNS ? "combat.jixue.scale"
                    : ride.side == 0 && dragon.severedHorns() == 0 ? "combat.jixue.choice"
                    : CombatMechanics.exposedHorn(dragon.severedHorns(), ride.side > 0) == CombatMechanics.TEMPEST
                            ? "combat.jixue.left" : "combat.jixue.right";
            p.sendOverlayMessage(Component.translatable(ride.ready() ? "combat.jixue.strike" : "combat.jixue.ride",
                    Component.translatable(choice)));
            if (!ready && ride.ready())
                dragon.soundAt(s, p.position(), SoundEvents.AMETHYST_BLOCK_CHIME, .85F, 1.35F);
        }
        return execute;
    }
}
