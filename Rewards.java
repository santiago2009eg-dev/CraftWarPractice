package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.util.*;

/** Recompensas configurables (rewards.yml). Solo cosméticos y progreso: nada afecta al combate. */
public final class Rewards {
    public record Title(String id, String display, Map<String, Integer> unlock, int price) {}
    public record Effect(String id, String display, int price) {}

    private final CraftWarPractice plugin;
    public int winCoins, winXp, winPoints, lossCoins, lossXp, lossPoints, drawCoins, drawXp;
    public double[] botMult = {0.3, 0.5, 0.8, 1.2, 2.0};
    public final Map<String, Title> titles = new LinkedHashMap<>();
    public final Map<String, Effect> effects = new LinkedHashMap<>();

    public Rewards(CraftWarPractice plugin) { this.plugin = plugin; }

    public void load() {
        File f = new File(plugin.getDataFolder(), "rewards.yml");
        if (!f.exists()) plugin.saveResource("rewards.yml", false);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        winCoins = y.getInt("win.coins", 50);
        winXp = y.getInt("win.xp", 40);
        winPoints = y.getInt("win.points", 25);
        lossCoins = y.getInt("loss.coins", 10);
        lossXp = y.getInt("loss.xp", 10);
        lossPoints = y.getInt("loss.points", -15);
        drawCoins = y.getInt("draw.coins", 15);
        drawXp = y.getInt("draw.xp", 15);
        for (int i = 0; i < 5; i++) botMult[i] = y.getDouble("bot-multiplier." + (i + 1), botMult[i]);

        titles.clear();
        ConfigurationSection ts = y.getConfigurationSection("titles");
        if (ts != null) {
            for (String id : ts.getKeys(false)) {
                ConfigurationSection s = ts.getConfigurationSection(id);
                if (s == null) continue;
                Map<String, Integer> unlock = new HashMap<>();
                ConfigurationSection u = s.getConfigurationSection("unlock");
                if (u != null) for (String k : u.getKeys(false)) unlock.put(k, u.getInt(k));
                titles.put(id, new Title(id, s.getString("display", id), unlock, s.getInt("price", 0)));
            }
        }
        effects.clear();
        ConfigurationSection es = y.getConfigurationSection("effects");
        if (es != null) {
            for (String id : es.getKeys(false)) {
                ConfigurationSection s = es.getConfigurationSection(id);
                if (s == null) continue;
                effects.put(id, new Effect(id, s.getString("display", id), s.getInt("price", 0)));
            }
        }
    }

    /** Efecto de victoria (solo visual). */
    public void playEffect(Player p, String id) {
        Particle particle;
        switch (id == null ? "" : id) {
            case "flames" -> particle = Particle.FLAME;
            case "hearts" -> particle = Particle.HEART;
            case "notes" -> particle = Particle.NOTE;
            case "stars" -> particle = Particle.END_ROD;
            case "soul" -> particle = Particle.SOUL_FIRE_FLAME;
            case "lightning" -> {
                p.getWorld().strikeLightningEffect(p.getLocation());
                return;
            }
            default -> particle = Particle.FIREWORK;
        }
        final Particle fp = particle;
        new BukkitRunnable() {
            int t = 0;
            @Override
            public void run() {
                if (!p.isOnline() || t++ > 30) { cancel(); return; }
                Location l = p.getLocation().add(0, 1, 0);
                double a = t * 0.6;
                for (int i = 0; i < 2; i++) {
                    double ang = a + i * Math.PI;
                    p.getWorld().spawnParticle(fp, l.clone().add(Math.cos(ang), t * 0.04, Math.sin(ang)), 2, 0.05, 0.05, 0.05, 0.01);
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }
}
