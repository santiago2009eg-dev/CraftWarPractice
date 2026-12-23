package com.craftwar.practice;

/** Geometría pura de la práctica de arco (sin Bukkit). */
final class BowMath {
    private BowMath() {}

    /** Distancia del punto p al segmento a-b. Las flechas avanzan varios bloques por tick. */
    static double distToSegment(double ax, double ay, double az, double bx, double by, double bz,
                                double px, double py, double pz) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double len2 = dx * dx + dy * dy + dz * dz;
        double t = len2 < 1e-12 ? 0 : ((px - ax) * dx + (py - ay) * dy + (pz - az) * dz) / len2;
        t = Math.max(0, Math.min(1, t));
        double x = ax + t * dx - px, y = ay + t * dy - py, z = az + t * dz - pz;
        return Math.sqrt(x * x + y * y + z * z);
    }
}
