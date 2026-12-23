package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Rangos por puntos y temporadas configurables. */
public final class RankService {
    public record Rank(String name, int min, String color) {}

    private final CraftWarPractice plugin;
    private final List<Rank> ranks = new ArrayList<>();
    private int season = 1;
    private long seasonStart = System.currentTimeMillis();

    public RankService(CraftWarPractice plugin) { this.plugin = plugin; }

    private File file() { return new File(plugin.getDataFolder(), "season.yml"); }

    public void load() {
        ranks.clear();
        for (Map<?, ?> m : plugin.getConfig().getMapList("ranking.ranks")) {
            Object n = m.get("name"), mn = m.get("min"), c = m.get("color");
            if (n == null || !(mn instanceof Number)) continue;
            ranks.add(new Rank(String.valueOf(n), ((Number) mn).intValue(), c == null ? "white" : String.valueOf(c)));
        }
        if (ranks.isEmpty()) ranks.add(new Rank("Rookie", 0, "gray"));
        ranks.sort(Comparator.comparingInt(Rank::min));
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file());
        season = Math.max(1, y.getInt("season", 1));
        seasonStart = y.getLong("start", System.currentTimeMillis());
        checkRotation();
    }

    public void startTask() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::checkRotation, 20L * 60, 20L * 3600);
    }

    public int season() { return season; }

    public long seasonEnd() {
        int days = plugin.getConfig().getInt("ranking.season-days", 30);
        return days <= 0 ? -1 : seasonStart + days * 86_400_000L;
    }

    public void checkRotation() {
        long end = seasonEnd();
        if (end > 0 && System.currentTimeMillis() >= end) newSeason();
        else save();
    }

    public void newSeason() {
        season++;
        seasonStart = System.currentTimeMillis();
        save();
        plugin.logs().log("Nueva temporada: " + season);
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) apply(plugin.data().get(p));
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("season", season);
        y.set("start", seasonStart);
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file());
        } catch (IOException e) {
            plugin.getLogger().warning("No se pudo guardar season.yml: " + e.getMessage());
        }
    }

    /** Reinicio suave de puntos al cambiar de temporada. */
    public void apply(PlayerData d) {
        if (d.season == season) return;
        double f = plugin.getConfig().getDouble("ranking.soft-reset-factor", 0.5);
        d.points = (int) (d.points * f);
        d.season = season;
    }

    public int effectivePoints(int points, int playerSeason) {
        if (playerSeason == season) return points;
        return (int) (points * plugin.getConfig().getDouble("ranking.soft-reset-factor", 0.5));
    }

    public Rank of(int points) {
        Rank r = ranks.get(0);
        for (Rank k : ranks) if (points >= k.min()) r = k;
        return r;
    }

    public Rank next(int points) {
        for (Rank k : ranks) if (k.min() > points) return k;
        return null;
    }

    public String tag(int points) {
        Rank r = of(points);
        return "<" + r.color() + ">" + r.name() + "</" + r.color() + ">";
    }

    /** Barra de progreso hacia el siguiente rango. */
    public String bar(int points) {
        Rank cur = of(points), nxt = next(points);
        if (nxt == null) return "<green>■■■■■■■■■■ <gray>(rango máximo)";
        double f = (points - cur.min()) / (double) Math.max(1, nxt.min() - cur.min());
        int filled = (int) Math.round(Math.max(0, Math.min(1, f)) * 10);
        return "<green>" + "■".repeat(filled) + "<dark_gray>" + "■".repeat(10 - filled)
                + " <gray>" + points + "/" + nxt.min();
    }
}
