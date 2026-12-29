package dev.jixue.combat;

/** Gains at 20 Hz. Keep the battle transport running through the vacuum. */
public enum ScoreMix {
    APPROACH, BATTLE, ECLIPSE_HUSH, LAST_STAND;

    public static ScoreMix select(boolean farewell, boolean engaged, Battle.Move move, int clock) {
        if (farewell)
            return LAST_STAND;
        if (!engaged)
            return APPROACH;
        return move == Battle.Move.ECLIPSE && clock < Battle.SLAM ? ECLIPSE_HUSH : BATTLE;
    }

    public float step(float gain, ScoreMix target, boolean slam) {
        if (slam && (this == BATTLE || this == ECLIPSE_HUSH))
            return this == BATTLE ? 1 : 0;
        boolean hush = target == ECLIPSE_HUSH;
        float end = this == target ? 1 : hush && this == BATTLE ? .12f : 0;
        float rate = hush ? .22f : target == null ? .025f : .05f;
        return gain < end ? Math.min(end, gain + rate) : Math.max(end, gain - rate);
    }
}
