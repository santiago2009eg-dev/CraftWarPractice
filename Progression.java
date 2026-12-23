package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.*;

/** Aplica el resultado de una partida: estadísticas, puntos, recompensas, títulos e historial. */
public final class Progression {
    public enum Result { WIN, LOSS, DRAW }

    private final CraftWarPractice plugin;

    public Progression(CraftWarPractice plugin) { this.plugin = plugin; }

    public void finish(Match m, int winnerTeam, int seconds) {
        if (m.training) return;
        for (int t = 0; t < m.teams.size(); t++) {
            for (UUID id : m.teams.get(t)) {
                if (m.bots.containsKey(id) || m.settled.contains(id)) continue;
                Result r = winnerTeam < 0 ? Result.DRAW : (t == winnerTeam ? Result.WIN : Result.LOSS);
                apply(m, id, t, r, seconds);
            }
        }
    }

    /** Abandonar una partida en curso cuenta como derrota. */
    public void forfeit(Match m, UUID id, int seconds) {
        if (m.training || m.settled.contains(id) || m.bots.containsKey(id)) return;
        m.settled.add(id);
        apply(m, id, m.teamOf(id), Result.LOSS, seconds);
    }

    private void apply(Match m, UUID id, int team, Result r, int seconds) {
        PlayerData d = plugin.data().cached(id);
        if (d == null || !plugin.getConfig().getBoolean("stats.enabled", true)) return;
        Rewards rw = plugin.rewards();

        boolean botOpp = false;
        for (int t = 0; t < m.teams.size(); t++) {
            if (t == team) continue;
            for (UUID o : m.teams.get(t)) if (m.bots.containsKey(o)) botOpp = true;
        }
        double mult = 1.0;
        if (botOpp) mult = rw.botMult[Math.max(1, Math.min(5, m.maxBotLevel)) - 1];

        int pts = 0;
        if (m.ranked) pts = r == Result.WIN ? rw.winPoints : r == Result.LOSS ? rw.lossPoints : 0;
        int before = d.points;
        d.points = Math.max(0, d.points + pts);
        int delta = d.points - before;

        int coins = (int) Math.round((r == Result.WIN ? rw.winCoins : r == Result.LOSS ? rw.lossCoins : rw.drawCoins) * mult);
        int xp = (int) Math.round((r == Result.WIN ? rw.winXp : r == Result.LOSS ? rw.lossXp : rw.drawXp) * mult);
        d.coins += coins;
        d.xp += xp;

        d.played++;
        switch (r) {
            case WIN -> {
                d.wins++;
                d.streak++;
                d.bestStreak = Math.max(d.bestStreak, d.streak);
            }
            case LOSS -> { d.losses++; d.streak = 0; }
            case DRAW -> d.draws++;
        }
        d.combatSeconds += seconds;
        d.modePlays.merge(m.mode.id, 1, Integer::sum);
        d.kills += m.kills.getOrDefault(id, 0);
        d.botsDefeated += m.botKills.getOrDefault(id, 0);
        if (r == Result.WIN && botOpp) d.maxBotLevel = Math.max(d.maxBotLevel, m.maxBotLevel);

        StringBuilder opp = new StringBuilder();
        for (int t = 0; t < m.teams.size(); t++) {
            if (t == team) continue;
            for (UUID o : m.teams.get(t)) {
                if (opp.length() > 0) opp.append(",");
                opp.append(m.names.getOrDefault(o, "?"));
            }
        }
        d.history.addFirst(System.currentTimeMillis() + ";" + m.mode.id + ";" + opp + ";" + r.name() + ";" + seconds + ";" + delta);
        while (d.history.size() > plugin.getConfig().getInt("stats.history-size", 15)) d.history.removeLast();

        List<String> unlocked = checkTitles(d);
        plugin.data().saveAsync(d);

        Player p = plugin.getServer().getPlayer(id);
        if (p != null) {
            String pts2 = m.ranked ? " <gray>| <yellow>" + (delta >= 0 ? "+" : "") + delta + " " + plugin.lang().tr(p, "puntos") : "";
            p.sendMessage(plugin.messages().get(p, "result-summary",
                    "coins", String.valueOf(coins), "xp", String.valueOf(xp), "points", pts2,
                    "rank", plugin.ranking().tag(d.points)));
            for (String u : unlocked) plugin.messages().send(p, "title-unlocked", "title", u);
        }
    }

    private List<String> checkTitles(PlayerData d) {
        List<String> res = new ArrayList<>();
        for (Rewards.Title t : plugin.rewards().titles.values()) {
            if (d.titles.contains(t.id()) || t.unlock().isEmpty()) continue;
            boolean ok = true;
            for (Map.Entry<String, Integer> e : t.unlock().entrySet()) {
                int v = switch (e.getKey()) {
                    case "wins" -> d.wins;
                    case "kills" -> d.kills;
                    case "best-streak" -> d.bestStreak;
                    case "bots-defeated" -> d.botsDefeated;
                    case "played" -> d.played;
                    case "points" -> d.points;
                    default -> 0;
                };
                if (v < e.getValue()) { ok = false; break; }
            }
            if (ok) {
                d.titles.add(t.id());
                if (d.title.isEmpty()) d.title = t.id();
                res.add(t.display());
            }
        }
        return res;
    }

    public Component titleComponent(PlayerData d) {
        Rewards.Title t = plugin.rewards().titles.get(d.title);
        return t == null ? Component.empty() : plugin.messages().mini(t.display() + " ");
    }
}
