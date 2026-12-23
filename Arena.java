package com.craftwar.practice;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

public final class Arena {
    public final String name;
    public Location spawn1;
    public Location spawn2;
    /** Bloqueo administrativo (prueba de vallas...). Las partidas ya no bloquean la arena: ver inUse. */
    public volatile boolean busy;
    /** Combates simultáneos que usan esta arena (las arenas son compartidas: no hay límite). */
    private final AtomicInteger inUse = new AtomicInteger();
    /** Cambios de bloques de partidas ya terminadas mientras otro combate sigue en la arena; se revierten al salir el último. */
    public final Map<Block, BlockData> pendingChanges = new LinkedHashMap<>();
    /** Bloque original (antes de cualquier combate) de cada bloque modificado; con él cada combate repara lo suyo. */
    public final Map<Block, BlockData> originals = new java.util.concurrent.ConcurrentHashMap<>();
    /** Mientras se repara la arena (hasta esta hora, en ms) el agua/lava no se propaga: así no quedan restos tras reiniciarla. */
    public volatile long restoringUntil;

    public Arena(String name) { this.name = name; }

    public void acquire() { inUse.incrementAndGet(); }

    public void release() { inUse.updateAndGet(n -> Math.max(0, n - 1)); }

    public int inUse() { return inUse.get(); }

    /** La arena llamada "lobby" es el lobby de los jugadores: nunca se usa para partidas. */
    public boolean isLobby() { return CraftWarPractice.LOBBY_ARENA.equalsIgnoreCase(name); }

    public boolean ready() {
        return !isLobby() && spawn1 != null && spawn2 != null && spawn1.getWorld() != null
                && spawn1.getWorld().equals(spawn2.getWorld());
    }

    public Location spectatorSpawn() {
        Location mid = spawn1.clone().add(spawn2).multiply(0.5);
        mid.setWorld(spawn1.getWorld());
        mid.setY(Math.max(spawn1.getY(), spawn2.getY()) + 6);
        return mid;
    }
}
