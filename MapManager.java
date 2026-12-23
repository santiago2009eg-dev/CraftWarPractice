package com.craftwar.practice;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Qué mapas (arenas) pertenecen a cada modalidad. Se guarda en maps.yml: arena -> [modalidades]. */
public final class MapManager {
    private final CraftWarPractice plugin;
    private final Map<String, Set<String>> tags = new HashMap<>();
    private final Random rnd = new Random();

    public MapManager(CraftWarPractice plugin) { this.plugin = plugin; }

    private File file() { return new File(plugin.getDataFolder(), "maps.yml"); }

    private static String k(String s) { return s.toLowerCase(Locale.ROOT); }

    public void load() {
        tags.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file());
        for (String arena : y.getKeys(false)) tags.put(k(arena), new LinkedHashSet<>(y.getStringList(arena)));
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        tags.forEach((a, m) -> y.set(a, new ArrayList<>(m)));
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file());
        } catch (IOException e) {
            plugin.getLogger().severe("No se pudo guardar maps.yml: " + e.getMessage());
        }
    }

    /** Mapas de la modalidad. Si no tiene ninguno asignado, se usan las arenas sin modalidad. */
    public List<Arena> forMode(String modeId) {
        List<Arena> own = new ArrayList<>(), general = new ArrayList<>();
        for (Arena a : plugin.arenas().all()) {
            if (!a.ready()) continue;
            Set<String> t = tags.get(k(a.name));
            if (t == null || t.isEmpty()) general.add(a);
            else if (t.contains(k(modeId))) own.add(a);
        }
        if (!own.isEmpty()) return own;
        Mode m = plugin.modes().get(modeId);
        if (m != null && m.group != null && !m.group.equalsIgnoreCase(modeId)) return forMode(m.group);
        return general;
    }

    /** Reserva el mapa pedido, o uno libre al azar si preferred es null. */
    public synchronized Arena claim(String modeId, String preferred) {
        List<Arena> free = new ArrayList<>();
        int least = Integer.MAX_VALUE;
        for (Arena a : forMode(modeId)) {
            if (a.busy || a.inUse() > 0 || (preferred != null && !a.name.equalsIgnoreCase(preferred))) continue;
            if (a.inUse() < least) { least = a.inUse(); free.clear(); }
            if (a.inUse() == least) free.add(a);
        }
        if (free.isEmpty()) return null;
        Arena a = free.get(rnd.nextInt(free.size()));
        a.acquire(); // las arenas son compartidas: no se bloquean
        return a;
    }

    /** La arena copiada admite las mismas modalidades que el original. */
    public void copy(String from, String to) {
        Set<String> t = tags.get(k(from));
        if (t == null || t.isEmpty()) return;
        tags.put(k(to), new LinkedHashSet<>(t));
        save();
    }

    public void remove(String arena) {
        if (tags.remove(k(arena)) != null) save();
    }

    public void command(org.bukkit.command.CommandSender s, String[] a) {
        Messages msg = plugin.messages();
        if (a.length < 4) { msg.send(s, "map-usage"); return; }
        Arena ar = plugin.arenas().get(a[2]);
        if (ar == null) { msg.send(s, "arena-missing"); return; }
        Mode mode = plugin.modes().get(a[3]);
        if (mode == null) { msg.send(s, "unknown-mode", "mode", a[3]); return; }
        Set<String> t = tags.computeIfAbsent(k(ar.name), x -> new LinkedHashSet<>());
        boolean added = t.add(mode.id);
        if (!added) t.remove(mode.id);
        if (t.isEmpty()) tags.remove(k(ar.name));
        save();
        msg.send(s, added ? "map-added" : "map-removed", "arena", ar.name, "mode", mode.display);
    }
}
