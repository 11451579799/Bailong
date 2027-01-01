package dev.jixue.entity;

import dev.jixue.combat.CombatMechanics;
import dev.jixue.combat.Battle.Opening;
import dev.jixue.combat.Presentation;
import dev.jixue.flight.Flight;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static dev.jixue.entity.StrikeEffects.BLUE_ICE_SHARD;
import static dev.jixue.entity.StrikeEffects.FROST_SPARK;

/** Resolve a multipart strike exactly once, before vanilla armor and invulnerability frames. */
record DragonDamage(Vec3 eye, boolean projectile, boolean plungeCrit, float armor, float damage, boolean firstEye) {
    static DragonDamage resolve(WhiteDragon dragon, Flight flight, DragonPart part, DamageSource source,
            float amount, int phase, int broken, Opening opening, boolean meleeEyeHit) {
        Entity attacker = source.getEntity();
        boolean projectile = source.is(DamageTypeTags.IS_PROJECTILE);
        boolean plungeCrit = source.getDirectEntity() == attacker && attacker instanceof ServerPlayer sp
                && CombatMechanics.isAerialPlungeCrit(part.isWeakpoint(), sp.onGround(), sp.getDeltaMovement().y,
                        (float) sp.fallDistance);
        Vec3 eye = part.isWeakpoint() ? struckEye(flight, dragon, source, broken > 0) : null;
        float armor = CombatMechanics.armorMultiplier(phase, part.isWeakpoint(), eye != null);
        float impactDamage = projectile
                ? CombatMechanics.projectileDamage(amount, part.isWeakpoint(), eye != null, broken > 0, opening != Opening.NONE)
                : amount * CombatMechanics.hitMultiplier(part.isWeakpoint(), eye != null, opening, meleeEyeHit);
        boolean braced = CombatMechanics.braceForDuel(phase, dragon.lastStand(), broken,
                dragon.getHealth() / dragon.getMaxHealth());
        if (braced)
            impactDamage = amount;
        else if (plungeCrit)
            impactDamage *= CombatMechanics.PLUNGE_DAMAGE_MULTIPLIER;
        boolean first = eye != null && !projectile && broken > 0 && !meleeEyeHit && !braced;
        return new DragonDamage(eye, projectile, plungeCrit, armor, impactDamage * part.spec().damageScale() * armor, first);
    }

    static boolean directMelee(DamageSource source, Entity attacker) {
        return attacker instanceof ServerPlayer && source.getDirectEntity() == attacker
                && (source.is(DamageTypeTags.IS_PLAYER_ATTACK) || source.is(DamageTypeTags.IS_MACE_SMASH))
                && !source.is(DamageTypeTags.IS_PROJECTILE) && !source.is(DamageTypeTags.IS_EXPLOSION);
    }

    // Check the struck part, not the dragon's distant root or the centre
    // of a box that may extend behind a wall.
    static boolean aimedAt(ServerLevel world, ServerPlayer player, DragonPart part) {
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.getLookAngle().scale(player.entityInteractionRange()));
        Vec3 contact = contact(part.getBoundingBox(), eye, end);
        return contact != null && (contact == eye || world.clip(new ClipContext(eye, contact,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS);
    }

    static Vec3 contact(AABB box, Vec3 start, Vec3 end) {
        return box.contains(start) ? start : box.clip(start, end).orElse(null);
    }

    private static Vec3 struckEye(Flight serverFlight, WhiteDragon dragon, DamageSource source, boolean broken) {
        if (serverFlight == null || !serverFlight.hasPose() || source.is(DamageTypeTags.IS_EXPLOSION))
            return null;
        Entity direct = source.getDirectEntity();
        if (direct instanceof Player player && (source.is(DamageTypeTags.IS_PLAYER_ATTACK)
                || source.is(DamageTypeTags.IS_MACE_SMASH)))
            return serverFlight.eyeHit(dragon.position(), player.getEyePosition(), player.getLookAngle(),
                    player.entityInteractionRange(), broken);
        if (direct != null && source.is(DamageTypeTags.IS_PROJECTILE)) {
            // Vanilla stops at the outer box. Continue the incoming segment through the head only.
            Vec3 motion = direct.getDeltaMovement();
            return serverFlight.eyeHit(dragon.position(), direct.position(), motion, motion.length() + 4 * dragon.bodyScale(),
                    broken);
        }
        return null;
    }

    void effects(WhiteDragon dragon, ServerLevel world, DragonPart part, float dealt, int broken, boolean resting) {
        Vec3 hitPos = eye != null ? eye : part.center();
        if (part.isWeakpoint()) {
            if (eye != null) {
                if (dealt > 0)
                    dragon.emitCue(firstEye ? Presentation.FIRST_EYE : Presentation.CRIT_HEAD, eye);
                world.sendParticles(ParticleTypes.ELECTRIC_SPARK, eye.x, eye.y, eye.z, 16, .16, .16, .16, .10);
                dragon.soundAt(world, eye, WhiteDragon.ICE_CRACK, .95F, 1.8F);
            }
            world.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 18 : 10, 0.38, 0.38,
                    0.38, 0.16);
            world.sendParticles(ParticleTypes.END_ROD, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 12 : 5, 0.30, 0.30,
                    0.30, 0.07);
            if (plungeCrit || broken > 0 || resting) {
                world.sendParticles(FROST_SPARK, hitPos.x, hitPos.y, hitPos.z, plungeCrit ? 22 : 12, 0.45, 0.38, 0.45,
                        0.12);
                if (broken < 64) {
                    dragon.soundAt(world, hitPos, SoundEvents.AMETHYST_BLOCK_CHIME, .66F, plungeCrit ? 1.48F : 1.28F);
                    dragon.soundAt(world, hitPos, SoundEvents.PLAYER_ATTACK_CRIT, .85F, plungeCrit ? 1.08F : .88F);
                }
                if (eye == null && (plungeCrit || dealt >= 4F))
                    dragon.emitCue(Presentation.CRIT_HEAD, hitPos);
            }
        } else {
            world.sendParticles(BLUE_ICE_SHARD, hitPos.x, hitPos.y, hitPos.z, 6, 0.35, 0.35, 0.35, 0.09);
            world.sendParticles(ParticleTypes.SNOWFLAKE, hitPos.x, hitPos.y, hitPos.z, 5, 0.30, 0.30, 0.30, 0.04);
        }
    }
}
