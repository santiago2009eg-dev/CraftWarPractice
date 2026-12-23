package com.craftwar.practice;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.*;

/** Indicadores de vida, estado del combate y temporizador (barra de jefe) durante la partida. */
public final class HudService {
    private final CraftWarPractice plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();

    public HudService(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 5L);
    }

    private void tick() {
        for (Match m : plugin.matches().all()) {
            if (m.state != Match.State.RUNNING) continue;
            try {
                update(m);
            } catch (Exception ignored) { }
        }
    }

    private String hearts(double hp) { return String.format("%.1f", hp / 2.0); }

    private void update(Match m) {
        if (m.bar != null && m.mode.maxSeconds > 0) {
            long left = Math.max(0, m.mode.maxSeconds - (System.currentTimeMillis() - m.startMillis) / 1000);
            m.bar.progress((float) Math.max(0.0, Math.min(1.0, left / (double) m.mode.maxSeconds)));
            m.bar.name(mm.deserialize("<yellow>⌚ " + (left / 60) + ":" + String.format("%02d", left % 60)));
        }
        List<String> remaining = new ArrayList<>();
        for (UUID u : m.alive) remaining.add(m.names.getOrDefault(u, "?"));

        for (UUID u : m.involved()) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            if (!m.alive.contains(u)) {
                p.sendActionBar(mm.deserialize(plugin.lang().tr(p, "<gray>Restantes: <white>" + String.join("<gray>, <white>", remaining) + rounds(m, u))));
                continue;
            }
            String text;
            if (m.tracker != null) {
                text = m.tracker.actionbar();
            } else {
                LivingEntity enemy = nearestEnemy(m, p);
                text = "<red>❤ " + hearts(p.getHealth());
                if (enemy != null) {
                    String en = m.names.getOrDefault(enemy.getUniqueId(), enemy.getName());
                    text += " <dark_gray>| <yellow>" + en + " <red>❤ " + hearts(enemy.getHealth());
                }
                if (m.mode.winHits > 0) {
                    text += " <dark_gray>| <gold>Golpes " + m.hits.getOrDefault(u, 0) + "<gray>/<gold>" + m.mode.winHits;
                }
                if (m.mode.winPops > 0) {
                    text += " <dark_gray>| <gold>Tótems " + m.pops.getOrDefault(u, 0) + "<gray>/<gold>" + m.mode.winPops;
                }
            }
            if (!text.isEmpty()) p.sendActionBar(mm.deserialize(plugin.lang().tr(p, text + rounds(m, u))));
        }
    }

    /** " | Ronda 2/3  1-0" (tu marcador primero). Vacío si la modalidad no tiene rondas. */
    private String rounds(Match m, UUID u) {
        int team = m.teamOf(u);
        if (!m.multiRound() || team < 0) return "";
        return " <dark_gray>| <gold>Ronda " + m.round + "<gray>/<gold>" + m.mode.rounds
                + " <green>" + m.scoreOf(team) + "<gray>-<red>" + m.bestOtherScore(team);
    }

    private LivingEntity nearestEnemy(Match m, Player p) {
        int team = m.teamOf(p.getUniqueId());
        LivingEntity best = null;
        double bd = Double.MAX_VALUE;
        for (UUID u : m.alive) {
            if (m.teamOf(u) == team) continue;
            Entity e = Bukkit.getEntity(u);
            if (!(e instanceof LivingEntity le) || !e.getWorld().equals(p.getWorld())) continue;
            double d = e.getLocation().distanceSquared(p.getLocation());
            if (d < bd) { bd = d; best = le; }
        }
        return best;
    }
}
