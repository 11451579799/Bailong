package dev.jixue.content;

import dev.jixue.world.WindEye;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

public final class Charms {
    private Charms() {}

    static boolean wears(ServerPlayer p, Item charm) {
        if (p.getOffhandItem().is(charm))
            return true;
        for (int i = 0; i < 9; i++)
            if (p.getInventory().getItem(i).is(charm))
                return true;
        return false;
    }

    public static boolean parry(ServerPlayer p, LivingEntity enemy, int ticks) {
        var use = p.getUseItem();
        if (!use.is(Items.SHIELD) && !use.is(ModItems.MIRROR_AEGIS))
            return false;
        boolean jade = wears(p, ModItems.PARRY_JADE);
        if (p.getTicksUsingItem() > ticks + (jade ? 2 : 0)
                || p.getLookAngle().dot(enemy.getEyePosition().subtract(p.getEyePosition()).normalize()) < .22)
            return false;
        if (jade)
            p.heal(1.5F);
        return true;
    }

    public static float damage(float amount, DamageSource source) {
        if (source.getEntity() instanceof ServerPlayer p && !p.onGround() && !p.isInLiquid() && !p.isPassenger()
                && (source.is(DamageTypes.PLAYER_ATTACK) || source.is(DamageTypeTags.IS_PROJECTILE))
                && wears(p, ModItems.GALE_PLUME))
            return amount * 1.12F;
        return amount;
    }

    public static void tick(ServerLevel level) {
        for (ServerPlayer p : level.players()) {
            WindEye.ride(p);
            if (p.hasEffect(ModEffects.LEGACY))
                ModEffects.thaw(p);
            if (p.fallDistance > 1 && p.getLastClientInput().jump() && !p.isFallFlying()
                    && wears(p, ModItems.GALE_PLUME))
                p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 12, 0, false, false, false));
        }
    }
}
