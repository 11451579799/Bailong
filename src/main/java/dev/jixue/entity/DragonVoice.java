package dev.jixue.entity;

import dev.jixue.Jixue;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.sounds.SoundEvent;

/** The same ranges are used by the mono samples in sounds.json for positional attenuation. */
public final class DragonVoice {
    public static final SoundEvent ALOFT = voice("aloft", 48);
    public static final SoundEvent FAR = voice("aloft_far", 48);
    public static final SoundEvent CHALLENGE = voice("challenge", 48);
    public static final SoundEvent INHALE = voice("inhale", 32);
    static final SoundEvent FANG = voice("fang", 32);
    static final SoundEvent RETURN = voice("return", 32);
    static final SoundEvent EXPOSED = voice("exposed", 32);
    static final SoundEvent HURT = voice("hurt", 32);
    static final SoundEvent SHATTER = voice("shatter", 32);
    public static final SoundEvent TEMPEST = voice("tempest", 48);
    static final SoundEvent SLAM = voice("slam", 32);
    static final SoundEvent DEATH = voice("death", 48);
    static final SoundEvent BODY_FALL = voice("body_fall", 32);
    static final SoundEvent STRAIN = voice("strain", 16);
    static final SoundEvent UNBIND = voice("unbind", 32);

    private DragonVoice() {}

    private static SoundEvent voice(String key, float range) {
        var id = Jixue.id("entity.white_dragon." + key);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createFixedRangeEvent(id, range));
    }

    public static void bootstrap() {
        // Class initialization registers all calls before the registries freeze.
    }
}
