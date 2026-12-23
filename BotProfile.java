package com.craftwar.practice;

import org.bukkit.configuration.ConfigurationSection;

import java.util.List;

/** Parámetros de habilidad de un nivel de bot (bots.yml). La dificultad sale de aquí, nunca de ventajas injustas. */
public final class BotProfile {
    public final int level;
    public final String display;
    public final String color;
    public final double[] reactionMs, cps, strafeChangeMs;
    public final double accuracy, reach, comboChance, strafeChance, wtap, sprintReset, kbControl;
    public final double mistake, healThreshold, speed, jump, adapt, crit;

    public BotProfile(int level, ConfigurationSection s) {
        this.level = level;
        this.display = s.getString("name", "Nivel " + level);
        this.color = s.getString("color", "white");
        this.reactionMs = pair(s.getDoubleList("reaction-ms"), 300, 500);
        this.cps = pair(s.getDoubleList("cps"), 4, 6);
        this.strafeChangeMs = pair(s.getDoubleList("strafe-change-ms"), 1200, 2400);
        this.accuracy = s.getDouble("accuracy", 0.5);
        this.reach = Math.min(3.0, s.getDouble("reach", 2.8)); // alcance legítimo, máx. 3.0
        this.comboChance = s.getDouble("combo-chance", 0.3);
        this.strafeChance = s.getDouble("strafe-chance", 0.3);
        this.wtap = s.getDouble("wtap", 0);
        this.sprintReset = s.getDouble("sprint-reset", 0);
        this.kbControl = s.getDouble("knockback-control", 0);
        this.mistake = s.getDouble("mistake", 0.2);
        this.healThreshold = s.getDouble("heal-threshold", 0.3);
        this.speed = s.getDouble("speed", 0.9);
        this.jump = s.getDouble("jump", 0.03);
        this.adapt = s.getDouble("adapt", 0);
        this.crit = s.getDouble("crit", 0.1);
    }

    private static double[] pair(List<Double> l, double a, double b) {
        if (l.size() >= 2) return new double[]{Math.min(l.get(0), l.get(1)), Math.max(l.get(0), l.get(1))};
        return new double[]{a, b};
    }
}
