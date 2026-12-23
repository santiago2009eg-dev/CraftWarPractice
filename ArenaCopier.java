package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Hanging;

import java.io.File;
import java.util.*;

/** /practice arena copiar <origen> <nueva>: copia el mapa y toda su configuración a una arena nueva. */
public final class ArenaCopier {
    private final CraftWarPractice plugin;
    private boolean working;

    public ArenaCopier(CraftWarPractice plugin) { this.plugin = plugin; }

    public void command(CommandSender s, String[] a) {
        Messages msg = plugin.messages();
        if (a.length < 4) { msg.send(s, "arena-copy-usage"); return; }
        Arena src = plugin.arenas().get(a[2]);
        String name = a[3];
        if (src == null || src.isLobby() || !src.ready()) { msg.send(s, "arena-missing"); return; }
        if (!name.matches("[A-Za-z0-9_-]{1,32}") || name.equalsIgnoreCase(CraftWarPractice.LOBBY_ARENA)) {
            msg.send(s, "arena-invalid-name");
            return;
        }
        if (plugin.arenas().get(name) != null
                || new File(Bukkit.getWorldContainer(), DimensionManager.worldName(name)).exists()
                || Bukkit.getWorld(DimensionManager.worldName(name)) != null) {
            msg.send(s, "arena-exists");
            return;
        }
        if (working || src.busy || src.inUse() > 0) { msg.send(s, "arena-busy"); return; }
        int radius = 8; // chunks alrededor de los spawns; se puede indicar como cuarto argumento
        if (a.length > 4 && a[4].matches("\\d{1,2}")) radius = Math.max(1, Math.min(24, Integer.parseInt(a[4])));

        World from = src.spawn1.getWorld();
        World to = plugin.dimensions().load(name);
        if (to == null) { msg.send(s, "arena-dimension-failed"); return; }
        working = true;
        src.busy = true; // nadie juega en el original mientras se copia
        msg.send(s, "arena-copy-start", "arena", name);

        int x1 = Math.min(src.spawn1.getBlockX(), src.spawn2.getBlockX()) >> 4;
        int x2 = Math.max(src.spawn1.getBlockX(), src.spawn2.getBlockX()) >> 4;
        int z1 = Math.min(src.spawn1.getBlockZ(), src.spawn2.getBlockZ()) >> 4;
        int z2 = Math.max(src.spawn1.getBlockZ(), src.spawn2.getBlockZ()) >> 4;
        Deque<int[]> chunks = new ArrayDeque<>();
        for (int x = x1 - radius; x <= x2 + radius; x++) {
            for (int z = z1 - radius; z <= z2 + radius; z++) chunks.add(new int[]{x, z});
        }

        new org.bukkit.scheduler.BukkitRunnable() {
            @Override
            public void run() {
                try {
                    long until = System.nanoTime() + 12_000_000L; // poco a poco, para no dar lag
                    while (!chunks.isEmpty() && System.nanoTime() < until) {
                        int[] c = chunks.poll();
                        copyChunk(from, to, c[0], c[1]);
                    }
                    if (!chunks.isEmpty()) return;
                    cancel();
                    finish(src, name, to);
                    msg.send(s, "arena-copy-done", "arena", name);
                } catch (RuntimeException ex) {
                    cancel();
                    plugin.getLogger().severe("Error al copiar la arena " + src.name + ": " + ex);
                    msg.send(s, "arena-dimension-failed");
                }
                src.busy = false;
                working = false;
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Registra la arena nueva con los spawns, vallas, jaulas y modalidades del original. */
    private void finish(Arena src, String name, World to) {
        plugin.arenas().create(name);
        Arena copy = plugin.arenas().get(name);
        plugin.arenas().setSpawn(copy, 1, move(src.spawn1, to));
        plugin.arenas().setSpawn(copy, 2, move(src.spawn2, to));
        plugin.gates().copy(src.name, name, to.getName());
        plugin.cageZones().copy(src.name, name, to);
        plugin.maps().copy(src.name, name);
        to.save();
    }

    private static Location move(Location l, World w) {
        Location c = l.clone();
        c.setWorld(w);
        return c;
    }

    private void copyChunk(World from, World to, int cx, int cz) {
        Chunk chunk = from.getChunkAt(cx, cz);
        ChunkSnapshot s = chunk.getChunkSnapshot(false, false, false);
        int min = from.getMinHeight();
        for (int y = min; y < from.getMaxHeight(); y++) {
            if (s.isSectionEmpty((y - min) >> 4)) { y += 15; continue; }
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    BlockData d = s.getBlockData(x, y, z);
                    if (!d.getMaterial().isAir()) to.getBlockAt((cx << 4) + x, y, (cz << 4) + z).setBlockData(d, false);
                }
            }
        }
        // carteles, estandartes, cabezas, cofres...
        for (BlockState st : chunk.getTileEntities()) st.copy(move(st.getLocation(), to)).update(true, false);
        // decoración: soportes de armadura, cuadros, marcos y displays
        to.getChunkAt(cx, cz);
        for (Entity e : chunk.getEntities()) {
            if (!e.isPersistent() || !(e instanceof ArmorStand || e instanceof Hanging || e instanceof Display)) continue;
            try {
                e.copy(move(e.getLocation(), to));
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("No se pudo copiar " + e.getType() + ": " + ex.getMessage());
            }
        }
    }
}
