package dev.jixue.content;

import dev.jixue.Jixue;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;

public final class BossSounds {
    public static final SoundEvent APPROACH = register("music.approach");
    public static final SoundEvent BATTLE = register("music.battle");
    public static final SoundEvent ECLIPSE_HUSH = register("music.eclipse_hush");
    public static final SoundEvent LAST_STAND = register("music.last_stand");
    static {
        register("music_disc.frost_thunder");
        register("music_disc.frost_thunder_hifi");
    }
    public static final SoundEvent PRESSURE = register("sfx.pressure");
    public static final SoundEvent ARRIVAL_CALL = register("sfx.arrival_call");
    public static final SoundEvent BRONZE = register("sfx.bronze");
    public static final SoundEvent JADE_CHIME = register("sfx.jade_chime");
    public static final SoundEvent JADE_CRACK = register("sfx.jade_crack");
    public static final SoundEvent PARRY_CLANG = register("sfx.parry_clang");
    public static final SoundEvent DOUBLE_PARRY = register("sfx.double_parry");
    public static final SoundEvent REVERSAL_CATCH = register("sfx.reversal_catch");
    public static final SoundEvent REVERSAL_RELEASE = register("sfx.reversal_release");
    public static final SoundEvent HORN_BREAK = register("sfx.horn_break");
    static final SoundEvent FROST_SHATTER = register("sfx.frost_shatter");

    private BossSounds() {}

    private static SoundEvent register(String name) {
        var id = Jixue.id(name);
        var event = name.startsWith("sfx.") ? SoundEvent.createFixedRangeEvent(id, 32)
                : SoundEvent.createVariableRangeEvent(id);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, event);
    }

    public static void bootstrap() {}
}
