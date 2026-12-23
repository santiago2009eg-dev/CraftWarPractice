package com.craftwar.practice;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class ArenaManager {
    private final CraftWarPractice plugin;
    private final Map<String, Arena> arenas = new LinkedHashMap<>();

    public ArenaManager(CraftWarPractice plugin) { this.plugin = plugin; }

    private File file() { return new File(plugin.getDataFolder(), "arenas.yml"); }

    public void load() {
        arenas.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file());
        ConfigurationSection root = y.getConfigurationSection("arenas");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(name);
            if (s == null) continue;
            Arena a = new Arena(name);
            a.spawn1 = LocUtil.read(s.getConfigurationSection("spawn1"));
            a.spawn2 = LocUtil.read(s.getConfigurationSection("spawn2"));
            arenas.put(name.toLowerCase(), a);
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Arena a : arenas.values()) {
            String base = "arenas." + a.name;
            if (a.spawn1 != null) LocUtil.write(y.createSection(base + ".spawn1"), a.spawn1);
            if (a.spawn2 != null) LocUtil.write(y.createSection(base + ".spawn2"), a.spawn2);
            if (a.spawn1 == null && a.spawn2 == null) y.createSection(base);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file());
        } catch (IOException e) {
            plugin.getLogger().severe("No se pudo guardar arenas.yml: " + e.getMessage());
        }
    }

    public Arena get(String name) { return arenas.get(name.toLowerCase()); }

    public boolean create(String name) {
        if (arenas.containsKey(name.toLowerCase())) return false;
        arenas.put(name.toLowerCase(), new Arena(name));
        save();
        return true;
    }

    public boolean delete(String name) {
        boolean r = arenas.remove(name.toLowerCase()) != null;
        if (r) save();
        return r;
    }

    public void setSpawn(Arena a, int n, Location l) {
        if (n == 1) a.spawn1 = l.clone(); else a.spawn2 = l.clone();
        save();
    }

    public Collection<Arena> all() { return arenas.values(); }

    public synchronized Arena claimFree() {
        List<Arena> free = new ArrayList<>();
        int least = Integer.MAX_VALUE;
        for (Arena a : arenas.values()) {
            if (!a.ready() || a.busy || a.inUse() > 0) continue;
            if (a.inUse() < least) { least = a.inUse(); free.clear(); }
            if (a.inUse() == least) free.add(a);
        }
        if (free.isEmpty()) return null;
        Arena a = free.get(new Random().nextInt(free.size()));
        a.acquire(); // las arenas son compartidas: no se bloquean
        return a;
    }
}
