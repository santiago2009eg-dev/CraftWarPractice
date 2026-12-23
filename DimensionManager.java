package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.generator.ChunkGenerator;

import java.io.File;

/** Mundos vacíos para las arenas, aislados del resto del servidor. */
public final class DimensionManager implements Listener {
    public static final String PREFIX = "squack_arena_";
    private static final int Y = 100;
    private final CraftWarPractice plugin;

    public DimensionManager(CraftWarPractice plugin) { this.plugin = plugin; }

    public static String worldName(String arena) { return PREFIX + arena.toLowerCase(java.util.Locale.ROOT); }

    /** Nombre de la dimensión en la que está el jugador, o null si está en un mundo normal. */
    public static String of(Player p) { return of(p.getWorld()); }

    private static String of(World w) {
        String n = w.getName();
        return n.startsWith(PREFIX) ? n : null;
    }

    /** Debe llamarse ANTES de cargar arenas.yml: sin el mundo cargado, los spawns se leerían como null. */
    public void loadAll() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "arenas.yml"));
        ConfigurationSection root = y.getConfigurationSection("arenas");
        if (root == null) return;
        for (String name : root.getKeys(false)) {
            String w = worldName(name);
            if (new File(Bukkit.getWorldContainer(), w).isDirectory() && load(name) == null) {
                plugin.getLogger().severe("No se pudo cargar la dimensión " + w);
            }
        }
    }

    public World load(String arena) {
        String name = worldName(arena);
        World w = Bukkit.getWorld(name);
        if (w == null) {
            w = new WorldCreator(name)
                    .generator(new ChunkGenerator() {})
                    .generateStructures(false)
                    .createWorld();
        }
        if (w == null) return null;
        w.setGameRule(GameRule.DO_MOB_SPAWNING, false);
        w.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
        w.setGameRule(GameRule.DO_WEATHER_CYCLE, false);
        w.setGameRule(GameRule.ANNOUNCE_ADVANCEMENTS, false);
        w.setTime(6000);
        w.setSpawnLocation(0, Y, 0);
        return w;
    }

    /** Punto de aparición por defecto de una dimensión vacía. */
    public static Location spawnOf(World w) { return new Location(w, 0.5, Y, 0.5); }

    /** Pone el bloque de bedrock bajo el spawn por defecto, si no hay nada. */
    public static void prepareSpawn(World w) {
        if (w.getBlockAt(0, Y - 1, 0).getType().isAir()) w.getBlockAt(0, Y - 1, 0).setType(Material.BEDROCK);
    }

    public void send(Player p, World w) {
        prepareSpawn(w);
        p.setFallDistance(0);
        p.teleport(spawnOf(w));
    }

    public void exit(Player p) {
        Location to = plugin.lobby();
        // el lobby puede estar en la arena "lobby"; cualquier otra dimensión de arena no vale como destino
        if (to == null || (of(to.getWorld()) != null && !plugin.isLobbyArenaWorld(to.getWorld()))) {
            to = Bukkit.getWorlds().get(0).getSpawnLocation();
        }
        p.setFallDistance(0);
        p.teleport(to);
    }

    /** Saca a todos y descarga el mundo. La carpeta se conserva en disco. */
    public boolean unload(String arena) {
        World w = Bukkit.getWorld(worldName(arena));
        if (w == null) return true;
        for (Player p : w.getPlayers()) {
            if (plugin.isLobbyArenaWorld(w)) { // el lobby está en este mundo: se les saca al mundo principal
                p.setFallDistance(0);
                p.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
            } else {
                exit(p);
            }
        }
        return Bukkit.unloadWorld(w, true);
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        plugin.matches().refreshVisibility(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent e) {
        Component m = e.joinMessage();
        if (m == null) return;
        e.joinMessage(null);
        announce(of(e.getPlayer()), m);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent e) {
        Component m = e.quitMessage();
        if (m == null) return;
        e.quitMessage(null);
        announce(of(e.getPlayer()), m);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Component m = e.deathMessage();
        if (m == null) return;
        e.deathMessage(null);
        announce(of(e.getEntity()), m);
    }

    private void announce(String dim, Component m) {
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (java.util.Objects.equals(dim, of(o))) o.sendMessage(m);
        }
        Bukkit.getConsoleSender().sendMessage(m);
    }
}
