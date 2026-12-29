package dev.jixue;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;

final class BossSounds {
    static final SoundEvent APPROACH = register("music.approach");
    static final SoundEvent BATTLE = register("music.battle");
    static final SoundEvent ECLIPSE_HUSH = register("music.eclipse_hush");
    static final SoundEvent LAST_STAND = register("music.last_stand");
    static final SoundEvent DISC_FROST_THUNDER = register("music_disc.frost_thunder");
    static final SoundEvent PRESSURE = register("sfx.pressure");
    static final SoundEvent ARRIVAL_CALL = register("sfx.arrival_call");
    static final SoundEvent BRONZE = register("sfx.bronze");
    static final SoundEvent PARRY_CLANG = register("sfx.parry_clang");
    static final SoundEvent DOUBLE_PARRY = register("sfx.double_parry");
    static final SoundEvent REVERSAL_CATCH = register("sfx.reversal_catch");
    static final SoundEvent REVERSAL_RELEASE = register("sfx.reversal_release");
    static final SoundEvent HORN_BREAK = register("sfx.horn_break");
    static final SoundEvent FROST_SHATTER = register("sfx.frost_shatter");

    private BossSounds() {}

    private static SoundEvent register(String name) {
        var id = Jixue.id(name);
        var event = name.startsWith("sfx.") ? SoundEvent.createFixedRangeEvent(id, 32)
                : SoundEvent.createVariableRangeEvent(id);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, event);
    }

    static void bootstrap() {}
}
