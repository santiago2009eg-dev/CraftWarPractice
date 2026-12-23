package com.craftwar.practice;

import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Zona de la jaula y punto de salida de cada equipo de una arena (cagezones.yml).
 * Quien siga dentro de la zona cuando se acaba el tiempo es llevado al punto de salida y la jaula se cierra.
 * Comando: /practice arena jaula [arena] [1|2] [pos1|pos2|salida|info|borrar]
 */
public final class CageZoneManager {
    /** Zona (cuboide de bloques, extremos incluidos) y/o punto de salida. Cualquiera de los dos puede faltar. */
    public static final class Zone {
        String world;
        int x1, y1, z1, x2, y2, z2;
        boolean hasBox;
        Location exit;
        Location pos1;

        /** ¿Está la entidad dentro de la zona (con un margen horizontal extra opcional)? */
        public boolean contains(Entity e, double margin) {
            if (!hasBox) return false;
            Location l = e.getLocation();
            if (l.getWorld() == null || !l.getWorld().getName().equals(world)) return false;
            return l.getX() >= x1 - margin && l.getX() < x2 + 1 + margin
                    && l.getZ() >= z1 - margin && l.getZ() < z2 + 1 + margin
                    && l.getY() >= y1 - 1 && l.getY() < y2 + 2;
        }
    }

    private final CraftWarPractice plugin;
    private final Map<String, Zone> zones = new LinkedHashMap<>();

    public CageZoneManager(CraftWarPractice plugin) { this.plugin = plugin; }

    private static String key(String arena, int n) { return arena.toLowerCase(Locale.ROOT) + ":" + n; }

    private File file() { return new File(plugin.getDataFolder(), "cagezones.yml"); }

    /** Zona del equipo (0 = equipo 1), o null si no hay nada configurado. */
    public Zone get(Arena a, int team) { return zones.get(key(a.name, team + 1)); }

    /** Copia las zonas de jaula y puntos de salida a la arena nueva. */
    public void copy(String from, String to, org.bukkit.World world) {
        for (int n = 1; n <= 2; n++) {
            Zone z = zones.get(key(from, n));
            if (z == null) continue;
            Zone c = new Zone();
            c.world = world.getName();
            c.hasBox = z.hasBox;
            c.x1 = z.x1; c.y1 = z.y1; c.z1 = z.z1; c.x2 = z.x2; c.y2 = z.y2; c.z2 = z.z2;
            if (z.exit != null) {
                c.exit = z.exit.clone();
                c.exit.setWorld(world);
            }
            zones.put(key(to, n), c);
        }
        save();
    }

    public void load() {
        zones.clear();
        ConfigurationSection root = YamlConfiguration.loadConfiguration(file()).getConfigurationSection("zones");
        if (root == null) return;
        for (String k : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(k);
            if (s == null) continue;
            Zone z = new Zone();
            if (s.contains("box")) {
                z.hasBox = true;
                z.world = s.getString("box.world", "");
                z.x1 = s.getInt("box.x1"); z.y1 = s.getInt("box.y1"); z.z1 = s.getInt("box.z1");
                z.x2 = s.getInt("box.x2"); z.y2 = s.getInt("box.y2"); z.z2 = s.getInt("box.z2");
            }
            z.exit = LocUtil.read(s.getConfigurationSection("exit"));
            zones.put(k.replace('/', ':'), z);
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<String, Zone> e : zones.entrySet()) {
            Zone z = e.getValue();
            String base = "zones." + e.getKey().replace(':', '/');
            if (z.hasBox) {
                y.set(base + ".box.world", z.world);
                y.set(base + ".box.x1", z.x1); y.set(base + ".box.y1", z.y1); y.set(base + ".box.z1", z.z1);
                y.set(base + ".box.x2", z.x2); y.set(base + ".box.y2", z.y2); y.set(base + ".box.z2", z.z2);
            }
            if (z.exit != null) LocUtil.write(y.createSection(base + ".exit"), z.exit);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file());
        } catch (IOException ex) {
            plugin.getLogger().severe("No se pudo guardar cagezones.yml: " + ex.getMessage());
        }
    }

    public void remove(String arena) {
        boolean r = zones.remove(key(arena, 1)) != null;
        r |= zones.remove(key(arena, 2)) != null;
        if (r) save();
    }

    /** /practice arena jaula [arena] [1|2] [pos1|pos2|salida|info|borrar] */
    public void command(Player p, String[] a) {
        Messages msg = plugin.messages();
        if (a.length < 5 || !(a[3].equals("1") || a[3].equals("2"))) { msg.send(p, "cage-usage"); return; }
        Arena ar = plugin.arenas().get(a[2]);
        if (ar == null) { msg.send(p, "arena-missing"); return; }
        String k = key(ar.name, Integer.parseInt(a[3]));
        switch (a[4].toLowerCase(Locale.ROOT)) {
            case "pos1" -> {
                Zone z = zones.computeIfAbsent(k, x -> new Zone());
                z.pos1 = p.getLocation().getBlock().getLocation();
                msg.send(p, "cage-pos1", "n", a[3]);
            }
            case "pos2" -> {
                Zone z = zones.computeIfAbsent(k, x -> new Zone());
                Location b = p.getLocation().getBlock().getLocation();
                if (z.pos1 == null || !z.pos1.getWorld().equals(b.getWorld())) { msg.send(p, "cage-need-pos1"); return; }
                z.world = b.getWorld().getName();
                z.x1 = Math.min(z.pos1.getBlockX(), b.getBlockX()); z.x2 = Math.max(z.pos1.getBlockX(), b.getBlockX());
                z.y1 = Math.min(z.pos1.getBlockY(), b.getBlockY()); z.y2 = Math.max(z.pos1.getBlockY(), b.getBlockY());
                z.z1 = Math.min(z.pos1.getBlockZ(), b.getBlockZ()); z.z2 = Math.max(z.pos1.getBlockZ(), b.getBlockZ());
                z.hasBox = true;
                z.pos1 = null;
                save();
                msg.send(p, "cage-zone-saved", "n", a[3], "size", (z.x2 - z.x1 + 1) + "x" + (z.y2 - z.y1 + 1) + "x" + (z.z2 - z.z1 + 1));
            }
            case "salida", "exit" -> {
                Zone z = zones.computeIfAbsent(k, x -> new Zone());
                z.exit = p.getLocation().clone();
                save();
                msg.send(p, "cage-exit-saved", "n", a[3]);
            }
            case "info" -> {
                Zone z = zones.get(k);
                if (z == null) { msg.send(p, "cage-none"); return; }
                msg.send(p, "cage-info", "n", a[3],
                        "zone", z.hasBox ? (z.x1 + "," + z.y1 + "," + z.z1 + " → " + z.x2 + "," + z.y2 + "," + z.z2) : "-",
                        "exit", z.exit != null ? (z.exit.getBlockX() + "," + z.exit.getBlockY() + "," + z.exit.getBlockZ()) : "-");
            }
            case "borrar", "delete" -> {
                if (zones.remove(k) == null) { msg.send(p, "cage-none"); return; }
                save();
                msg.send(p, "cage-deleted", "n", a[3]);
            }
            default -> msg.send(p, "cage-usage");
        }
    }
}
