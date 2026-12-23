package com.craftwar.practice;

/** Estilo de combate de un bot. */
public enum Personality {
    AGGRESSIVE(1.8, 1.05, 0.0),
    COMBO(2.0, 1.0, 0.0),
    SPACER(2.9, 1.0, 0.5),
    DEFENSIVE(3.2, 0.95, 0.7);

    public final double preferredDistance;
    public final double speed;
    /** Probabilidad de retroceder tras golpear. */
    public final double retreatAfterHit;

    Personality(double d, double s, double r) {
        this.preferredDistance = d;
        this.speed = s;
        this.retreatAfterHit = r;
    }

    public static Personality parse(String s) {
        try {
            return valueOf(s.toUpperCase());
        } catch (Exception e) {
            return AGGRESSIVE;
        }
    }
}
