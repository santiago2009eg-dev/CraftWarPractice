package com.craftwar.practice;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

/** Cola de matchmaking 1v1 con emparejamiento por nivel (rango que se amplía con la espera) y rival bot de reserva. */
public final class QueueManager {
    private static final class Entry {
        final UUID id;
        final Mode mode;
        final String map;
        final long since = System.currentTimeMillis();
        final BossBar bar;
        long nextBotTry;
        boolean toldNoArena;

        Entry(UUID id, Mode mode, String map) {
            this.map = map;
            this.id = id;
            this.mode = mode;
            this.bar = BossBar.bossBar(MiniMessage.miniMessage().deserialize("<aqua>Buscando partida…"),
                    0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        }
    }

    private final CraftWarPractice plugin;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private final MiniMessage mm = MiniMessage.miniMessage();
    private BukkitTask task;

    public QueueManager(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        long interval = Math.max(5, plugin.getConfig().getInt("queue.tick-interval-ticks", 10));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, interval);
    }

    public void stop() {
        if (task != null) task.cancel();
        for (UUID id : new ArrayList<>(entries.keySet())) remove(id);
    }

    public boolean isQueued(UUID id) { return entries.containsKey(id); }

    /** Jugadores esperando partida en una modalidad. */
    public int waiting(Mode m) {
        int n = 0;
        for (Entry e : entries.values()) if (e.mode.id.equals(m.id)) n++;
        return n;
    }

    public static boolean queueable(Mode m) { return !m.training && m.teamSize == 1; }

    public void join(Player p, Mode mode) { join(p, mode, null); }

    public void join(Player p, Mode mode, String map) {
        Messages msg = plugin.messages();
        if (plugin.matches().get(p) != null) { msg.send(p, "already-in-match"); return; }
        if (isQueued(p.getUniqueId())) { msg.send(p, "already-in-queue"); return; }
        if (!queueable(mode)) { msg.send(p, "queue-unsupported"); return; }
        Entry e = new Entry(p.getUniqueId(), mode, map);
        entries.put(p.getUniqueId(), e);
        p.showBossBar(e.bar);
        msg.send(p, "searching", "mode", mode.display);
        msg.send(p, "searching-compatible");
    }

    /** Sale de la cola avisando al jugador. */
    public boolean leave(UUID id) {
        boolean was = entries.containsKey(id);
        remove(id);
        if (was) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) plugin.messages().send(p, "queue-left");
        }
        return was;
    }

    /** Sale de la cola sin mensajes. */
    public void remove(UUID id) {
        Entry e = entries.remove(id);
        if (e == null) return;
        Player p = Bukkit.getPlayer(id);
        if (p != null) p.hideBossBar(e.bar);
    }

    /** El jugador acepta jugar contra CraftWarBot mientras espera. */
    public void accept(Player p) {
        Entry e = entries.get(p.getUniqueId());
        if (e == null) { plugin.messages().send(p, "not-in-queue"); return; }
        Mode mode = e.mode;
        remove(p.getUniqueId());
        plugin.matches().startBotMatch(p, mode, 0, true, e.map);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        long fb = plugin.getConfig().getInt("queue.bot-after-seconds", 20) * 1000L;

        for (Entry e : new ArrayList<>(entries.values())) {
            Player p = Bukkit.getPlayer(e.id);
            if (p == null) { entries.remove(e.id); continue; }
            long waited = (now - e.since) / 1000;
            e.bar.progress(fb > 0 ? (float) Math.min(1.0, (now - e.since) / (double) fb) : 0f);
            e.bar.name(mm.deserialize(plugin.lang().tr(p, "<aqua>Buscando partida… <white>" + waited + "s <gray>(" + e.mode.display + ")")));
            if (fb > 0 && now - e.since >= fb && now >= e.nextBotTry) {
                e.nextBotTry = now + 10_000L; // si falla (sin arena o sin bots) sigue en cola y reintenta
                BotManager bm = plugin.bots();
                if (bm == null || !bm.available()) plugin.messages().send(p, "bots-unavailable");
                else {
                    plugin.messages().send(p, "queue-bot-auto");
                    plugin.matches().startBotMatch(p, e.mode, 0, true, e.map);
                }
            }
        }

        Map<String, List<Entry>> byMode = new LinkedHashMap<>();
        for (Entry e : entries.values()) byMode.computeIfAbsent(e.mode.id, k -> new ArrayList<>()).add(e);

        for (List<Entry> list : byMode.values()) {
            boolean[] used = new boolean[list.size()];
            for (int i = 0; i < list.size(); i++) {
                if (used[i]) continue;
                for (int j = i + 1; j < list.size(); j++) {
                    if (used[j] || !compatible(list.get(i), list.get(j), now)) continue;
                    String ma = list.get(i).map, mb = list.get(j).map;
                    if (ma != null && mb != null && !ma.equalsIgnoreCase(mb)) continue;
                    Arena arena = plugin.maps().claim(list.get(i).mode.id, ma != null ? ma : mb);
                    if (arena == null) {
                        noArena(list.get(i));
                        noArena(list.get(j));
                        continue;
                    }
                    used[i] = used[j] = true;
                    pair(list.get(i), list.get(j), arena);
                    break;
                }
            }
        }
    }

    private void noArena(Entry e) {
        if (e.toldNoArena) return;
        e.toldNoArena = true;
        Player p = Bukkit.getPlayer(e.id);
        if (p != null) plugin.messages().send(p, "arenas-unavailable");
    }

    private boolean compatible(Entry a, Entry b, long now) {
        if (!plugin.getConfig().getBoolean("queue.skill-matching", true)) return true;
        Player pa = Bukkit.getPlayer(a.id), pb = Bukkit.getPlayer(b.id);
        if (pa == null || pb == null) return false;
        int diff = Math.abs(plugin.data().get(pa).points - plugin.data().get(pb).points);
        long waitSec = Math.max(now - a.since, now - b.since) / 1000;
        int range = plugin.getConfig().getInt("queue.rank-range", 150)
                + plugin.getConfig().getInt("queue.rank-range-expand", 50) * (int) (waitSec / 10);
        return diff <= range;
    }

    private void pair(Entry ea, Entry eb, Arena arena) {
        Player a = Bukkit.getPlayer(ea.id), b = Bukkit.getPlayer(eb.id);
        remove(ea.id);
        remove(eb.id);
        Messages msg = plugin.messages();
        if (a == null || b == null) { arena.release(); return; }
        msg.send(a, "rival-found", "rival", b.getName());
        msg.send(b, "rival-found", "rival", a.getName());
        msg.send(a, "preparing-arena");
        msg.send(b, "preparing-arena");
        try {
            plugin.matches().create(ea.mode, arena, List.of(TeamSpec.of(a), TeamSpec.of(b)), true);
            msg.send(a, "match-found");
            msg.send(b, "match-found");
        } catch (RuntimeException ex) {
            arena.release();
            plugin.getLogger().severe("No se pudo crear la partida: " + ex);
            msg.send(a, "match-error");
            msg.send(b, "match-error");
        }
    }
}
