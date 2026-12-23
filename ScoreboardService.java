package com.craftwar.practice;

import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** Scoreboard lateral del lobby: fecha, nombre, monedas, partidas ganadas y perdidas. Cada jugador lo activa/desactiva en su configuración. */
public final class ScoreboardService implements Listener {
    private static final int LINES = 10;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final CraftWarPractice plugin;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, String[]> last = new HashMap<>();

    public ScoreboardService(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stop() {
        for (Player p : Bukkit.getOnlinePlayers()) remove(p);
        boards.clear();
        last.clear();
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                if (wants(p)) render(p); else remove(p);
            } catch (Exception ignored) { }
        }
    }

    private boolean wants(Player p) {
        if (!plugin.getConfig().getBoolean("scoreboard.enabled", true)) return false;
        PlayerData d = plugin.data().cached(p.getUniqueId());
        if (d == null || !d.scoreboardOn) return false;
        if (plugin.matches().get(p) != null) return false;
        if (plugin.isLobbyArenaWorld(p.getWorld())) return true;
        if (DimensionManager.of(p) != null) return false;
        Location lobby = plugin.lobby();
        return lobby == null || p.getWorld().equals(lobby.getWorld());
    }

    private Component line(String s) { return mm.deserialize(Messages.fix(s)); }

    private String money(int n) { return String.format(Locale.US, "%,d", n); }

    private Scoreboard create() {
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        String title = plugin.getConfig().getString("scoreboard.title", "<gold><bold>PRACTICE");
        Objective obj = sb.registerNewObjective("practice", Criteria.DUMMY, line(title));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        if (!plugin.getConfig().getBoolean("scoreboard.show-numbers", false)) obj.numberFormat(NumberFormat.blank());
        for (int i = 0; i < LINES; i++) {
            String entry = "\u00a7" + Integer.toHexString(i) + "\u00a7r"; // entrada única e invisible por línea
            Team t = sb.registerNewTeam("l" + i);
            t.addEntry(entry);
            obj.getScore(entry).setScore(LINES - i);
        }
        return sb;
    }

    private void render(Player p) {
        UUID id = p.getUniqueId();
        PlayerData d = plugin.data().cached(id);
        if (d == null) return;
        Scoreboard sb = boards.get(id);
        if (sb == null) {
            sb = create();
            boards.put(id, sb);
            last.remove(id);
        }
        if (p.getScoreboard() != sb) {
            p.setScoreboard(sb);
            last.remove(id);
        }
        String footer = plugin.getConfig().getString("scoreboard.footer", "<yellow>\u2192 craftwarmc.com");
        String[] now = {
                "<gray>\u231a <white>" + LocalDate.now().format(DATE),
                "",
                "<gray>\u2022 <white>Nombre: <aqua>" + p.getName(),
                "",
                "<gray>\u2022 <white>Monedas: <yellow>" + money(d.coins),
                "",
                "<gray>\u2022 <white>Partidas ganadas: <green>" + d.wins,
                "<gray>\u2022 <white>Partidas perdidas: <red>" + d.losses,
                "",
                footer};
        for (int i = 0; i < now.length; i++) now[i] = plugin.lang().tr(p, now[i]);
        String[] old = last.get(id);
        for (int i = 0; i < LINES; i++) {
            if (old != null && old[i].equals(now[i])) continue; // solo se reenvía lo que cambió
            Team t = sb.getTeam("l" + i);
            if (t != null) t.prefix(now[i].isEmpty() ? Component.empty() : line(now[i]));
        }
        last.put(id, now);
    }

    private void remove(Player p) {
        UUID id = p.getUniqueId();
        Scoreboard sb = boards.remove(id);
        last.remove(id);
        if (sb != null && p.getScoreboard() == sb) {
            p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        boards.remove(id);
        last.remove(id);
    }
}
