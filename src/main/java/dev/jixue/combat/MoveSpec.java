package dev.jixue.combat;

import static dev.jixue.combat.MoveSpec.Guard.*;
import static dev.jixue.combat.MoveSpec.Warning.*;

/** Wire order belongs to Battle.Move. Each entry owns its tell, timing and encounter constraints. */
public enum MoveSpec {
    //            tier wind dmg time range   low    tell      lead guard     extra pulse ticks
    TAIL          (1, 45, 11, 19, 3, 15, true,  SWEEP,      12, LATE),
    FROST         (1, 30,  9, 18, 0, 22, false, BREATH,     14, NONE),
    DASH          (1, 32, 12, 14, 4, 24, true,  LANE,       14, ASCENDED, 10),
    HAIL          (1, 36, 10, 16, 0, Integer.MAX_VALUE, false, MARKS,      16, NONE, 12),
    RING          (1, 34, 11, 20, 3, 23, false, VORTEX,     24, NONE, 10),
    WAVE          (1, 34,  8, 45, 0, 22, true,  SHOCKWAVE,  12, ALWAYS, 22),
    STAR          (2, 38,  9, 28, 0, 22, false, RAYS,       16, LATE, 24),
    LANCE         (2, 30, 11, 32, 5, 20, true,  LANE,       14, ASCENDED, 12, 19, 28),
    THUNDER       (2, 34,  8, 33, 0, Integer.MAX_VALUE, false, MARKS,      16, ALWAYS, 15, 30),
    PETAL         (3, 40, 10, 28, 0, Integer.MAX_VALUE, false, BLOOM,      20, LATE, 24),
    ECLIPSE       (3, 46, 11, 82, 0, Integer.MAX_VALUE, false, STORM,      20, ALWAYS, 24, 48, 76),
    SKYFALL       (2, 56, 16, 37, 0, Integer.MAX_VALUE, false, SHOCKWAVE, 56, ALWAYS, 16),
    CYCLONE       (1, 24, 10,  8, 0, Integer.MAX_VALUE, false, VORTEX,    24, ALWAYS),
    REBOUND      (2, 28, 13,  8, 0, Integer.MAX_VALUE, false, MARKS,     28, ALWAYS);

    public enum Warning { SWEEP, BREATH, LANE, MARKS, VORTEX, SHOCKWAVE, RAYS, BLOOM, STORM }
    public enum Threat { ICE, SOLAR_GOLD, JADE }
    enum Guard { NONE, LATE, ASCENDED, ALWAYS }

    public final int tier, wind, damage, duration, lead;
    public final boolean lowPass;
    public final Warning warning;
    private final int minRange, maxRange;
    private final Guard guard;
    private final int[] pulses;

    MoveSpec(int tier, int wind, int damage, int duration, int minRange, int maxRange, boolean lowPass,
            Warning warning, int lead, Guard guard, int... pulses) {
        this.tier = tier;
        this.wind = wind;
        this.damage = damage;
        this.duration = duration;
        this.minRange = minRange;
        this.maxRange = maxRange;
        this.lowPass = lowPass;
        this.warning = warning;
        this.lead = lead;
        this.guard = guard;
        this.pulses = pulses;
    }

    public boolean inRange(int range) {
        return range >= minRange && range <= maxRange;
    }

    public boolean pulse(int age) {
        if (this == TAIL)
            return age == Battle.TAIL_IMPACT;
        if (age == 0)
            return true;
        for (int tick : pulses)
            if (age == tick)
                return true;
        return false;
    }

    public int windup(int phase, boolean ascended) {
        if (this == SKYFALL || this == CYCLONE || this == REBOUND)
            return wind;
        if (warning == STORM)
            return ascended ? 72 : 76;
        int base = warning == SWEEP ? Math.max(28, wind - 5 * (phase - 1))
                : Math.max(16, wind - 4 * (phase - 1));
        return ascended ? Math.max(14, (int) Math.round(base * .85)) : base;
    }

    public boolean breaksGuard(int phase, boolean ascended) {
        return guard == ALWAYS || guard == LATE && phase >= 2 || guard == ASCENDED && ascended;
    }

    public Threat threat(int phase, boolean ascended, boolean safe) {
        return safe ? Threat.JADE : breaksGuard(phase, ascended) ? Threat.SOLAR_GOLD : Threat.ICE;
    }
}
