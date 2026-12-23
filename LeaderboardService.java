package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;

/** Rankings globales: lee los archivos de jugadores de forma asíncrona y cachea el resultado. */
public final class LeaderboardService {
    public record Entry(UUID id, String name, int points, int wins, int kills, int bestStreak, int played) {
        /** Sin ningún dato: no debe aparecer en el ranking. */
        public boolean empty() { return points == 0 && wins == 0 && kills == 0 && bestStreak == 0 && played == 0; }
    }

    private final CraftWarPractice plugin;
    private volatile List<Entry> entries = List.of();
    private volatile boolean loaded;

    public boolean loaded() { return loaded; }

    public LeaderboardService(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        long period = 20L * 120;
        Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::refresh, 40L, period);
    }

    public void refresh() {
        // Guardar primero los datos en línea para que el ranking incluya lo más reciente.
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) plugin.data().saveAsync(plugin.data().get(p));
        });
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            File[] files = plugin.data().dir().listFiles((d, n) -> n.endsWith(".yml"));
            if (files == null) return;
            List<Entry> list = new ArrayList<>();
            for (File f : files) {
                try {
                    YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                    String name = y.getString("name", "?");
                    int pts = plugin.ranking().effectivePoints(y.getInt("rank.points"), y.getInt("rank.season"));
                    UUID uid = null;
                    try { uid = UUID.fromString(f.getName().substring(0, f.getName().length() - 4)); } catch (Exception ignored) { }
                    list.add(new Entry(uid, name, pts, y.getInt("stats.wins"), y.getInt("stats.kills"),
                            y.getInt("stats.best-streak"), y.getInt("stats.played")));
                } catch (Exception ignored) { }
            }
            entries = list;
            loaded = true;
        });
    }

    public List<Entry> top(String category, int n) {
        Comparator<Entry> c = switch (category) {
            case "wins" -> Comparator.comparingInt(Entry::wins);
            case "kills" -> Comparator.comparingInt(Entry::kills);
            case "streak" -> Comparator.comparingInt(Entry::bestStreak);
            default -> Comparator.comparingInt(Entry::points);
        };
        List<Entry> l = new ArrayList<>();
        for (Entry e : entries) {
            if (e.empty() || "?".equals(e.name()) || value(e, category) <= 0) continue;
            l.add(e);
        }
        l.sort(c.reversed());
        return l.subList(0, Math.min(n, l.size()));
    }

    public static int value(Entry e, String category) {
        return switch (category) {
            case "wins" -> e.wins();
            case "kills" -> e.kills();
            case "streak" -> e.bestStreak();
            default -> e.points();
        };
    }
}
