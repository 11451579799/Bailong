package dev.jixue.client;

import dev.jixue.combat.Battle;
import dev.jixue.combat.ScoreMix;
import dev.jixue.content.BossSounds;
import dev.jixue.entity.DragonRemains;
import dev.jixue.entity.WhiteDragon;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;

/** One relative, streamed voice per stem, mixed together once per unpaused client tick. */
public final class BossMusic {
    private static final ScoreMix[] STEMS = ScoreMix.values();
    private static final Loop[] voices = new Loop[STEMS.length];
    private static final Set<SoundInstance> records = new HashSet<>();
    private static ScoreMix previous;
    private static boolean listening;

    private static final class Loop extends AbstractTickableSoundInstance {
        Loop(SoundEvent event, float gain) {
            super(event, SoundSource.MUSIC, SoundInstance.createUnseededRandom());
            volume = gain;
            looping = relative = true;
            attenuation = SoundInstance.Attenuation.NONE;
        }

        void gain(float gain) { volume = gain; }
        @Override public void tick() {} // The mixer drives all voices on the same clock.
    }

    static void reset() {
        var sounds = Minecraft.getInstance().getSoundManager();
        for (int i = 0; i < voices.length; i++) {
            if (voices[i] != null)
                sounds.stop(voices[i]);
            voices[i] = null;
        }
        previous = null;
        records.clear();
    }

    private static SoundEvent event(ScoreMix stem) {
        return switch (stem) {
            case APPROACH -> BossSounds.APPROACH;
            case BATTLE -> BossSounds.BATTLE;
            case ECLIPSE_HUSH -> BossSounds.ECLIPSE_HUSH;
            case LAST_STAND -> BossSounds.LAST_STAND;
        };
    }

    public static boolean active(Minecraft mc, ScoreMix stem) {
        Loop voice = voices[stem.ordinal()];
        return voice != null && mc.getSoundManager().isActive(voice);
    }

    public static float gain(ScoreMix stem) {
        Loop voice = voices[stem.ordinal()];
        return voice == null ? 0 : voice.getVolume();
    }

    static void tick(Minecraft mc, List<WhiteDragon> dragons, List<DragonRemains> remains) {
        var sounds = mc.getSoundManager();
        if (!listening) {
            sounds.addListener((sound, event, range, audible) -> {
                if (sound.getSource() == SoundSource.RECORDS && !sound.isRelative())
                    records.add(sound);
            });
            listening = true;
        }
        if (!records.isEmpty())
            records.removeIf(sound -> !sounds.isActive(sound));
        ScoreMix target = null;
        double range = 100 * 100;
        for (WhiteDragon dragon : dragons) {
            double d = dragon.distanceToSqr(mc.player);
            if (dragon.level() != mc.level || dragon.isRemoved() || d >= range)
                continue;
            range = d;
            target = dragon.underDome() && dragon.isAlive() ? ScoreMix.ECLIPSE_HUSH
                    : ScoreMix.select(dragon.lastStand() || !dragon.isAlive(), dragon.isEngaged(),
                    Battle.Move.fromCast(dragon.casting()), dragon.clock());
        }
        if (target == null)
            for (DragonRemains body : remains)
                if (!body.isRemoved() && body.level() == mc.level && body.distanceToSqr(mc.player) < 64 * 64) {
                    target = ScoreMix.LAST_STAND;
                    break;
                }
        boolean mute = mc.options.getFinalSoundSourceVolume(SoundSource.MUSIC) <= 0;
        boolean record = !records.isEmpty() && mc.options.getFinalSoundSourceVolume(SoundSource.RECORDS) > 0;
        if (RainCourt.hushed()) {
            if (mc.getMusicManager().getCurrentMusicTranslationKey() != null)
                mc.getMusicManager().stopPlaying();
            target = null;
        }
        if (mute || record)
            target = null;
        if (target != null && mc.getMusicManager().getCurrentMusicTranslationKey() != null)
            mc.getMusicManager().stopPlaying();
        boolean slam = previous == ScoreMix.ECLIPSE_HUSH && target == ScoreMix.BATTLE;
        previous = target;
        for (ScoreMix stem : STEMS) {
            int i = stem.ordinal();
            Loop voice = voices[i];
            if (voice != null && !active(mc, stem))
                voice = voices[i] = null;
            float next = mute ? 0 : stem.step(gain(stem), target, slam);
            if (record)
                next = Math.max(0, next - .20f);
            if (next == 0) {
                if (voice != null)
                    sounds.stop(voice);
                voices[i] = null;
            } else if (voice == null) {
                voices[i] = new Loop(event(stem), next);
                sounds.play(voices[i]);
            } else {
                voice.gain(next);
            }
        }
    }
}
