package com.craftwar.practice;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Mide la técnica del jugador en las modalidades de entrenamiento y genera el resumen final. */
public final class TechniqueTracker {
    public final String technique;
    public Entity aimTarget;
    private final Deque<Long> clicks = new ArrayDeque<>();
    private int totalClicks, hits, perfect, damageTaken, combo, maxCombo;
    private int strafeTicks, moveTicks, trackTicks, totalTicks, wtaps, staps;
    private int aimHits, bowHits, bowMisses, blockHits;
    private double maxCps;
    private long tick, lastSprintTick = -100, lastBackTick = -100;
    private Location last;

    public TechniqueTracker(String technique) { this.technique = technique; }

    public void click() {
        long now = System.currentTimeMillis();
        clicks.addLast(now);
        totalClicks++;
        purge(now);
        maxCps = Math.max(maxCps, clicks.size());
    }

    private void purge(long now) {
        while (!clicks.isEmpty() && now - clicks.peekFirst() > 1000) clicks.pollFirst();
    }

    public int cps() {
        purge(System.currentTimeMillis());
        return clicks.size();
    }

    public void hit(Player p) {
        hits++;
        combo++;
        maxCombo = Math.max(maxCombo, combo);
        if (p.getAttackCooldown() >= 0.9f) perfect++;
        if (tick - lastSprintTick <= 6) wtaps++;
        if (tick - lastBackTick <= 5) staps++;
    }

    public void taken() {
        combo = 0;
        damageTaken++;
    }

    public void sprintToggled() { lastSprintTick = tick; }

    public void aimHit() { aimHits++; }
    public void bowHit() { bowHits++; }
    public void bowMiss() { bowMisses++; }
    public void blockHit() { blockHits++; }

    public void tick(Player p, Entity target) {
        tick++;
        totalTicks++;
        Location cur = p.getLocation();
        if (last != null && last.getWorld().equals(cur.getWorld()) && target != null) {
            double mx = cur.getX() - last.getX(), mz = cur.getZ() - last.getZ();
            double speed = Math.sqrt(mx * mx + mz * mz);
            if (speed > 0.03) {
                moveTicks++;
                double tx = target.getLocation().getX() - cur.getX(), tz = target.getLocation().getZ() - cur.getZ();
                double tl = Math.sqrt(tx * tx + tz * tz);
                if (tl > 0.1) {
                    tx /= tl;
                    tz /= tl;
                    double along = mx * tx + mz * tz;
                    double perp = Math.abs(mx * -tz + mz * tx);
                    if (perp / speed > 0.6) strafeTicks++;
                    Vector look = cur.getDirection();
                    if (along < -0.05 && look.getX() * tx + look.getZ() * tz > 0.3) lastBackTick = tick;
                }
            }
        }
        last = cur;
        if (target != null) {
            Vector to = target.getLocation().add(0, 1.0, 0).toVector().subtract(p.getEyeLocation().toVector());
            if (to.lengthSquared() > 0.01) {
                to.normalize();
                if (p.getEyeLocation().getDirection().dot(to) > 0.985) trackTicks++;
            }
        }
    }

    private double pct(int a, int b) { return b == 0 ? 0 : a * 100.0 / b; }

    public String actionbar() {
        return switch (technique) {
            case "spam", "semispam" -> "<yellow>CPS <white>" + cps() + " <gray>| <yellow>Máx <white>" + (int) maxCps
                    + " <gray>| <yellow>Golpes <white>" + hits;
            case "trigger", "semitrigger" -> "<yellow>Golpes <white>" + hits + " <gray>| <green>Perfectos <white>"
                    + String.format("%.0f", pct(perfect, hits)) + "% <gray>| <yellow>CPS <white>" + cps();
            case "wtap", "sprintreset" -> "<yellow>Resets <white>" + wtaps + "<gray>/<white>" + hits
                    + " <gray>(" + String.format("%.0f", pct(wtaps, hits)) + "%)";
            case "stap" -> "<yellow>S-Taps <white>" + staps + "<gray>/<white>" + hits;
            case "strafing" -> "<yellow>Strafe <white>" + String.format("%.0f", pct(strafeTicks, Math.max(1, moveTicks))) + "%";
            case "combo" -> "<yellow>Combo <white>" + combo + " <gray>| <yellow>Mejor <white>" + maxCombo;
            case "tracking" -> "<yellow>Seguimiento <white>" + String.format("%.0f", pct(trackTicks, totalTicks)) + "%";
            case "aim" -> "<yellow>Aciertos <white>" + aimHits + " <gray>| <yellow>Precisión <white>"
                    + String.format("%.0f", pct(aimHits, totalClicks)) + "%";
            case "bow" -> "<gold>Puntos <white>" + bowHits + " <gray>| <yellow>Precisión <white>"
                    + String.format("%.0f", pct(bowHits, bowHits + bowMisses)) + "%";
            case "punteria" -> "<green>Bloques eliminados <white>" + blockHits;
            default -> "";
        };
    }

    public List<String> summary() {
        List<String> l = new ArrayList<>();
        double secs = Math.max(1, totalTicks / 20.0);
        l.add("<gold><bold>Resumen de entrenamiento");
        switch (technique) {
            case "spam", "semispam" -> {
                l.add("<yellow>CPS medio: <white>" + String.format("%.1f", totalClicks / secs));
                l.add("<yellow>CPS máximo: <white>" + (int) maxCps);
                l.add("<yellow>Golpes conectados: <white>" + hits + " <gray>(" + String.format("%.0f", pct(hits, totalClicks)) + "% de clicks)");
            }
            case "trigger", "semitrigger" -> {
                l.add("<yellow>Golpes: <white>" + hits);
                l.add("<yellow>Golpes con cooldown completo: <white>" + String.format("%.0f", pct(perfect, hits)) + "%");
                l.add("<yellow>CPS medio: <white>" + String.format("%.1f", totalClicks / secs));
            }
            case "wtap", "sprintreset" -> {
                l.add("<yellow>Golpes: <white>" + hits);
                l.add("<yellow>Resets de sprint: <white>" + wtaps + " <gray>(" + String.format("%.0f", pct(wtaps, hits)) + "%)");
            }
            case "stap" -> {
                l.add("<yellow>Golpes: <white>" + hits);
                l.add("<yellow>S-Taps: <white>" + staps + " <gray>(" + String.format("%.0f", pct(staps, hits)) + "%)");
            }
            case "strafing" -> {
                l.add("<yellow>Tiempo en strafe: <white>" + String.format("%.0f", pct(strafeTicks, Math.max(1, moveTicks))) + "%");
                l.add("<yellow>Golpes: <white>" + hits + " <gray>| <yellow>Golpes recibidos: <white>" + damageTaken);
            }
            case "combo" -> {
                l.add("<yellow>Mejor combo: <white>" + maxCombo);
                l.add("<yellow>Golpes: <white>" + hits);
            }
            case "tracking" -> l.add("<yellow>Precisión de seguimiento: <white>" + String.format("%.0f", pct(trackTicks, totalTicks)) + "%");
            case "aim" -> {
                l.add("<yellow>Objetivos: <white>" + aimHits + " <gray>(" + String.format("%.1f", aimHits / (secs / 60.0)) + "/min)");
                l.add("<yellow>Precisión: <white>" + String.format("%.0f", pct(aimHits, totalClicks)) + "%");
            }
            case "bow" -> {
                l.add("<yellow>Puntos: <white>" + bowHits + " <gray>| <yellow>Fallos: <white>" + bowMisses);
                l.add("<yellow>Precisión: <white>" + String.format("%.0f", pct(bowHits, bowHits + bowMisses)) + "%");
            }
            case "punteria" -> l.add("<yellow>Bloques eliminados: <white>" + blockHits
                    + " <gray>(" + String.format("%.1f", blockHits / (secs / 60.0)) + "/min)");
            default -> l.add("<gray>Sin datos.");
        }
        return l;
    }
}
