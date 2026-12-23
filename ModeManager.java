package com.craftwar.practice;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.*;

public final class ModeManager {
    private final CraftWarPractice plugin;
    private final Map<String, Mode> modes = new LinkedHashMap<>();

    public ModeManager(CraftWarPractice plugin) { this.plugin = plugin; }

    public void load() {
        modes.clear();
        File f = new File(plugin.getDataFolder(), "modes.yml");
        if (!f.exists()) plugin.saveResource("modes.yml", false);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        ConfigurationSection root = y.getConfigurationSection("modes");
        if (root == null) return;
        // El antiguo "Aim Training" (técnica aim) se eliminó: "Puntería" pasó a llamarse Aim Training
        boolean oldAim = "aim".equals(root.getString("aim.technique"));
        boolean oldName = "Puntería".equals(root.getString("punteria.display"));
        if (oldAim || oldName) {
            if (oldAim) y.set("modes.aim", null);
            if (oldName) y.set("modes.punteria.display", "Aim Training");
            try {
                y.save(f);
            } catch (java.io.IOException e) {
                plugin.getLogger().warning("No se pudo actualizar modes.yml: " + e.getMessage());
            }
            y = YamlConfiguration.loadConfiguration(f);
            root = y.getConfigurationSection("modes");
            if (root == null) return;
        }
        for (String extra : List.of("arco", "punteria", "mace", "totempop", "crystalkit", "anchor")) if (!root.contains(extra)) {
            // modes.yml de una versión anterior: se toma la modalidad nueva del jar
            java.io.InputStream in = plugin.getResource("modes.yml");
            if (in != null) {
                ConfigurationSection bundled = YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
                        .getConfigurationSection("modes." + extra);
                if (bundled != null) {
                    y.set("modes." + extra, bundled);
                    try {
                        y.save(f);
                    } catch (java.io.IOException e) {
                        plugin.getLogger().warning("No se pudo agregar la modalidad " + extra + ": " + e.getMessage());
                    }
                    y = YamlConfiguration.loadConfiguration(f);
                    root = y.getConfigurationSection("modes");
                }
            }
        }
        // 1.3.7: Totem Pop pasa a golpes lentos y muy fuertes, y Crystal PvP agrupa sus variantes
        boolean oldPop = root.contains("totempop") && !root.contains("totempop.hit-damage");
        boolean noGroup = root.contains("crystal") && !root.contains("crystal.group");
        if (oldPop || noGroup) {
            if (noGroup) y.set("modes.crystal.group", "crystal");
            java.io.InputStream in = plugin.getResource("modes.yml");
            if (oldPop && in != null) {
                ConfigurationSection pop = YamlConfiguration.loadConfiguration(
                        new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
                        .getConfigurationSection("modes.totempop");
                if (pop != null) {
                    boolean on = root.getBoolean("totempop.enabled", true);
                    y.set("modes.totempop", pop);
                    y.set("modes.totempop.enabled", on);
                }
            }
            try {
                y.save(f);
            } catch (java.io.IOException e) {
                plugin.getLogger().warning("No se pudo actualizar modes.yml: " + e.getMessage());
            }
            y = YamlConfiguration.loadConfiguration(f);
            root = y.getConfigurationSection("modes");
            if (root == null) return;
        }
        ConfigurationSection defaults = plugin.getConfig().getConfigurationSection("match");
        if (defaults == null) defaults = new YamlConfiguration();
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            try {
                modes.put(id.toLowerCase(), new Mode(id.toLowerCase(), s, defaults));
            } catch (Exception ex) {
                plugin.getLogger().warning("Modalidad inválida '" + id + "': " + ex.getMessage());
            }
        }
    }

    public Mode get(String id) {
        Mode m = id == null ? null : modes.get(id.toLowerCase());
        return (m != null && m.enabled) ? m : null;
    }

    public Collection<Mode> all() { return modes.values(); }

    /** Activa/desactiva una modalidad y lo guarda en modes.yml (los comentarios del archivo se pierden). */
    public boolean setEnabled(String id, boolean enabled) {
        if (!modes.containsKey(id.toLowerCase())) return false;
        File f = new File(plugin.getDataFolder(), "modes.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        y.set("modes." + id.toLowerCase() + ".enabled", enabled);
        try {
            y.save(f);
        } catch (java.io.IOException e) {
            plugin.getLogger().warning("No se pudo guardar modes.yml: " + e.getMessage());
            return false;
        }
        load();
        return true;
    }

    public List<Mode> enabled() {
        List<Mode> l = new ArrayList<>();
        for (Mode m : modes.values()) if (m.enabled) l.add(m);
        return l;
    }
}
