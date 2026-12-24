package dev.jixue;

import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.level.ServerPlayer;

/** Safe server-side helper for awarding Jixue combat and progression advancements. */
final class Advancements {
    private Advancements() {
    }

    static void grant(ServerPlayer player, String key) {
        if (player == null || player.level().getServer() == null)
            return;
        AdvancementHolder holder = player.level().getServer().getAdvancements().get(Jixue.id(key));
        if (holder != null)
            player.getAdvancements().award(holder, "done");
    }
}
