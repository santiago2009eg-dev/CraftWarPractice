package com.craftwar.practice;

import org.bukkit.entity.Player;

/** Sonidos configurables (config.yml → sounds.*). Respeta el ajuste personal. */
public final class Sfx {
    private Sfx() {}

    public static void play(CraftWarPractice plugin, Player p, String key, float pitch) {
        PlayerData d = plugin.data().cached(p.getUniqueId());
        if (d != null && !d.sounds) return;
        String name = plugin.getConfig().getString("sounds." + key, "");
        if (name == null || name.isEmpty()) return;
        p.playSound(p.getLocation(), name, 1f, pitch);
    }
}
