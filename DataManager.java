package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

/** Caché + guardado seguro (escritura atómica y asíncrona) de los datos de jugador. */
public final class DataManager {
    private final CraftWarPractice plugin;
    private final File dir;
    private final Map<UUID, PlayerData> cache = new ConcurrentHashMap<>();
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "CraftWarPractice-IO");
        t.setDaemon(true);
        return t;
    });

    public DataManager(CraftWarPractice plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "playerdata");
        dir.mkdirs();
        Bukkit.getScheduler().runTaskTimer(plugin, this::saveDirty, 20L * 300, 20L * 300);
    }

    public File dir() { return dir; }

    public PlayerData get(Player p) {
        return cache.computeIfAbsent(p.getUniqueId(), id -> load(id, p.getName()));
    }

    public PlayerData cached(UUID id) { return cache.get(id); }

    private PlayerData load(UUID id, String name) {
        File f = new File(dir, id + ".yml");
        PlayerData d;
        try {
            d = f.exists() ? PlayerData.from(id, YamlConfiguration.loadConfiguration(f)) : new PlayerData(id);
        } catch (Exception ex) {
            plugin.getLogger().severe("Datos corruptos de " + id + ", se usan datos nuevos: " + ex);
            plugin.logs().log("ERROR datos corruptos " + id + ": " + ex);
            d = new PlayerData(id);
        }
        d.name = name;
        plugin.ranking().apply(d);
        return d;
    }

    public void unload(UUID id) {
        PlayerData d = cache.remove(id);
        if (d != null) saveAsync(d);
    }

    public void saveAsync(PlayerData d) {
        final String content = d.toYaml().saveToString();
        final File f = new File(dir, d.id + ".yml");
        io.execute(() -> write(f, content));
    }

    private void saveDirty() {
        for (PlayerData d : cache.values()) saveAsync(d);
    }

    private void write(File f, String content) {
        try {
            Path tmp = f.toPath().resolveSibling(f.getName() + ".tmp");
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmp, f.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            plugin.getLogger().severe("No se pudo guardar " + f.getName() + ": " + e.getMessage());
        }
    }

    public void shutdown() {
        for (PlayerData d : cache.values()) saveAsync(d);
        io.shutdown();
        try {
            io.awaitTermination(10, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
