package com.craftwar.practice;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.*;

/** Datos persistentes de un jugador: estadísticas, economía, cosméticos y ajustes. */
public final class PlayerData {
    public final UUID id;
    public String name = "";
    public int played, wins, losses, draws, kills, streak, bestStreak, botsDefeated, maxBotLevel;
    public int points, season, coins, xp;
    public long combatSeconds;
    public String title = "", effect = "";
    public final Set<String> titles = new LinkedHashSet<>();
    public final Set<String> effects = new LinkedHashSet<>();
    public boolean sounds = true, titlesOn = true, partyInvites = true, scoreboardOn = true;
    public String prefMode = "classic";
    public String lang = ""; // "" = idioma por defecto del servidor; "es" | "en"
    public int prefLevel = 0; // 0 = aleatorio
    public final Map<String, Integer> modePlays = new HashMap<>();
    public final LinkedList<String> history = new LinkedList<>();

    public PlayerData(UUID id) { this.id = id; }

    public static PlayerData from(UUID id, YamlConfiguration y) {
        PlayerData d = new PlayerData(id);
        d.name = y.getString("name", "");
        d.played = y.getInt("stats.played");
        d.wins = y.getInt("stats.wins");
        d.losses = y.getInt("stats.losses");
        d.draws = y.getInt("stats.draws");
        d.kills = y.getInt("stats.kills");
        d.streak = y.getInt("stats.streak");
        d.bestStreak = y.getInt("stats.best-streak");
        d.botsDefeated = y.getInt("stats.bots-defeated");
        d.maxBotLevel = y.getInt("stats.max-bot-level");
        d.combatSeconds = y.getLong("stats.combat-seconds");
        d.points = y.getInt("rank.points");
        d.season = y.getInt("rank.season");
        d.coins = y.getInt("eco.coins");
        d.xp = y.getInt("eco.xp");
        d.title = y.getString("cosmetics.title", "");
        d.effect = y.getString("cosmetics.effect", "");
        d.titles.addAll(y.getStringList("cosmetics.titles"));
        d.effects.addAll(y.getStringList("cosmetics.effects"));
        d.sounds = y.getBoolean("settings.sounds", true);
        d.titlesOn = y.getBoolean("settings.titles", true);
        d.partyInvites = y.getBoolean("settings.party-invites", true);
        d.scoreboardOn = y.getBoolean("settings.scoreboard", true);
        d.prefMode = y.getString("settings.pref-mode", "classic");
        d.prefLevel = y.getInt("settings.pref-level", 0);
        d.lang = y.getString("settings.lang", "");
        ConfigurationSection mp = y.getConfigurationSection("modes");
        if (mp != null) for (String k : mp.getKeys(false)) d.modePlays.put(k, mp.getInt(k));
        d.history.addAll(y.getStringList("history"));
        return d;
    }

    public YamlConfiguration toYaml() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("name", name);
        y.set("stats.played", played);
        y.set("stats.wins", wins);
        y.set("stats.losses", losses);
        y.set("stats.draws", draws);
        y.set("stats.kills", kills);
        y.set("stats.streak", streak);
        y.set("stats.best-streak", bestStreak);
        y.set("stats.bots-defeated", botsDefeated);
        y.set("stats.max-bot-level", maxBotLevel);
        y.set("stats.combat-seconds", combatSeconds);
        y.set("rank.points", points);
        y.set("rank.season", season);
        y.set("eco.coins", coins);
        y.set("eco.xp", xp);
        y.set("cosmetics.title", title);
        y.set("cosmetics.effect", effect);
        y.set("cosmetics.titles", new ArrayList<>(titles));
        y.set("cosmetics.effects", new ArrayList<>(effects));
        y.set("settings.sounds", sounds);
        y.set("settings.titles", titlesOn);
        y.set("settings.party-invites", partyInvites);
        y.set("settings.scoreboard", scoreboardOn);
        y.set("settings.pref-mode", prefMode);
        y.set("settings.pref-level", prefLevel);
        y.set("settings.lang", lang);
        for (Map.Entry<String, Integer> e : modePlays.entrySet()) y.set("modes." + e.getKey(), e.getValue());
        y.set("history", new ArrayList<>(history));
        return y;
    }

    public double winRate() { return played == 0 ? 0 : (wins * 100.0) / played; }

    public String favoriteMode() {
        String best = "-";
        int max = 0;
        for (Map.Entry<String, Integer> e : modePlays.entrySet()) {
            if (e.getValue() > max) { max = e.getValue(); best = e.getKey(); }
        }
        return best;
    }

    public int level() { return 1 + (int) Math.sqrt(xp / 50.0); }
}
