package dev.jixue.combat;

import dev.jixue.math.Easing;
import dev.jixue.combat.Battle.Move;
import dev.jixue.combat.Battle.Move.Threat;

/** One combat palette independent of the dragon skin, lighting and difficulty. */
public enum Telegraph {
    ICE(0x10385f, 0x1eaade, 0x95f5ff),
    SOLAR_GOLD(0x651a12, 0xfc5412, 0xffb725),
    JADE(0x043e35, 0x00cf7a, 0x48ffc1);

    public final int ink, fill, edge;

    Telegraph(int ink, int fill, int edge) {
        this.ink = ink;
        this.fill = fill;
        this.edge = edge;
    }

    public static Telegraph of(Move move, int phase, boolean ascended, double t, boolean safe) {
        Threat threat = move.threat(phase, ascended, safe);
        if (threat == Threat.JADE)
            return JADE;
        if (move == Move.LANCE && t >= Battle.RETURN_LOCK)
            return SOLAR_GOLD;
        return threat == Threat.ICE ? ICE : SOLAR_GOLD;
    }

    // Reset only when the next footprint is revealed. Every hit ends at exactly 1.
    public static double progress(Move move, double t) {
        int lead = move.lead;
        if (t < 0)
            return charge(t, lead);
        return switch (move) {
            case LANCE -> t < Battle.RETURN_LOCK ? 1 :
                    charge(t - Battle.RETURN_BITE, Battle.RETURN_BITE - Battle.RETURN_LOCK);
            case STAR, PETAL, ECLIPSE -> Presentation.nextBloom(move, t) ? charge(t - Battle.SECOND_BLOOM, lead) : 1;
            case RING -> t < 5 ? 1 : charge(t - Battle.VORTEX_REPEAT, Battle.VORTEX_REPEAT - 5);
            case HAIL -> t < Battle.HAIL_LOCK ? 1 : charge(t - Battle.HAIL_REPEAT, Battle.HAIL_LEAD);
            case THUNDER -> charge(Presentation.thunderBeat(t), 14);
            case DASH -> t < 1 ? 1 : charge(t - Battle.DASH_WAKE, Battle.DASH_WAKE - 1);
            default -> 1;
        };
    }

    static double charge(double beat, double duration) {
        return Easing.smooth(1 + beat / duration);
    }
}
