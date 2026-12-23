package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.*;
import java.util.stream.Collectors;

public final class PracticeCommand implements CommandExecutor, TabCompleter {
    private final CraftWarPractice plugin;

    public PracticeCommand(CraftWarPractice plugin) { this.plugin = plugin; }

    private Messages msg() { return plugin.messages(); }

    private boolean perm(CommandSender s, String node) {
        if (s.hasPermission(node)) return true;
        msg().send(s, "no-permission");
        return false;
    }

    private Player player(CommandSender s) {
        if (s instanceof Player p) return p;
        msg().send(s, "players-only");
        return null;
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String sub = a.length == 0 ? "menu" : a[0].toLowerCase();
        switch (sub) {
            case "menu" -> menu(s);
            case "help" -> help(s);
            case "bot" -> bot(s, a);
            case "queue" -> queue(s, a);
            case "party" -> party(s, a);
            case "stats", "rank" -> stats(s, a);
            case "top" -> top(s, a);
            case "leave" -> leave(s);
            case "spectate" -> spectate(s, a);
            case "famous" -> famous(s, a);
            case "modes" -> msg().send(s, "modes-list", "modes", modeIds());
            case "season" -> season(s, a);
            case "reload" -> {
                if (!perm(s, "craftwarpractice.admin")) return true;
                plugin.reload();
                msg().send(s, "reload-done");
            }
            case "setlobby" -> {
                Player p = player(s);
                if (p == null || !perm(s, "craftwarpractice.admin")) return true;
                plugin.setLobby(p.getLocation());
                msg().send(p, "lobby-set");
            }
            case "mode" -> modeToggle(s, a);
            case "arena" -> arena(s, a);
            case "end" -> end(s, a);
            case "logs" -> logs(s, a);
            case "botinfo" -> botinfo(s);
            default -> help(s);
        }
        return true;
    }

    private String modeIds() {
        return plugin.modes().enabled().stream().map(m -> m.id).collect(Collectors.joining(", "));
    }

    private void help(CommandSender s) {
        s.sendMessage(msg().plain(s, "help-header"));
        String[][] lines = {
                {"/practice menu", "Abrir el menú principal"},
                {"/practice bot [nivel|random] [modalidad]", "Practicar contra un bot"},
                {"/practice queue <modalidad>", "Buscar partida 1v1"},
                {"/practice party <create|invite|accept|deny|kick|leave|transfer|list|disband|open|close|mode|size|start|menu>", "Gestionar tu party"},
                {"/practice stats [jugador]", "Ver estadísticas"},
                {"/practice top [points|wins|kills|streak]", "Ranking global"},
                {"/practice spectate <jugador>", "Observar una partida"},
                {"/practice leave", "Salir de la partida o la cola"},
                {"/practice season", "Información de la temporada"}};
        for (String[] l : lines) s.sendMessage(msg().plain(s, "help-line", "cmd", l[0], "desc", l[1]));
        if (s.hasPermission("craftwarpractice.mod")) {
            s.sendMessage(msg().plain(s, "help-line", "cmd", "/practice end <jugador>", "desc", "Terminar una partida (mod)"));
            s.sendMessage(msg().plain(s, "help-line", "cmd", "/practice logs [n]", "desc", "Ver los últimos registros (mod)"));
        }
        if (s.hasPermission("craftwarpractice.admin")) {
            String[][] admin = {
                    {"/practice arena create|delete <n>", "Gestionar arenas (create abre una dimensión vacía)"},
                    {"/practice arena valla <n> <1|2> <pos1|pos2|probar|borrar>", "Vallas que suben al iniciar"},
                    {"/practice arena modo <arena> <modalidad>", "Asignar/quitar un mapa a una modalidad"},
                    {"/practice arena salir", "Salir de la dimensión de una arena"},
                    {"/practice arena setspawn <n> <1|2>", "Definir spawns"},
                    {"/practice arena list|tp <n>", "Listar / teletransportarse"},
                    {"/practice mode <id> <enable|disable>", "Activar/desactivar modalidades"},
                    {"/practice setlobby", "Definir el lobby"},
                    {"/practice season new", "Iniciar nueva temporada"},
                    {"/practice reload", "Recargar configuración"}};
            for (String[] l : admin) s.sendMessage(msg().plain(s, "help-line", "cmd", l[0], "desc", l[1]));
        }
    }

    // ------------------------------------------------------------------ jugador

    private void menu(CommandSender s) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.play")) return;
        if (plugin.matches().get(p) != null) { msg().send(p, "already-in-match"); return; }
        Menus.openMain(plugin, p);
    }

    private void bot(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.play")) return;
        PlayerData d = plugin.data().get(p);
        int level = d.prefLevel;
        String modeId = d.prefMode;
        for (int i = 1; i < a.length; i++) {
            String x = a[i].toLowerCase();
            if (x.equals("random") || x.equals("aleatorio")) level = 0;
            else if (x.matches("[1-5]")) level = Integer.parseInt(x);
            else modeId = x;
        }
        Mode mode = plugin.modes().get(modeId);
        if (mode == null) { msg().send(p, "unknown-mode", "mode", modeId); return; }
        plugin.matches().startBotMatch(p, mode, level, false);
    }

    private void queue(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.play")) return;
        if (a.length < 2) {
            msg().send(p, "modes-list", "modes", plugin.modes().enabled().stream()
                    .filter(QueueManager::queueable).map(m -> m.id).collect(Collectors.joining(", ")));
            return;
        }
        switch (a[1].toLowerCase()) {
            case "leave" -> { if (!plugin.queue().leave(p.getUniqueId())) msg().send(p, "not-in-queue"); }
            case "accept" -> plugin.queue().accept(p);
            default -> {
                Mode mode = plugin.modes().get(a[1]);
                if (mode == null) { msg().send(p, "unknown-mode", "mode", a[1]); return; }
                plugin.queue().join(p, mode);
            }
        }
    }

    private void party(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.play")) return;
        PartyManager pm = plugin.parties();
        String op = a.length < 2 ? "menu" : a[1].toLowerCase();
        switch (op) {
            case "menu" -> {
                if (pm.of(p) == null) pm.create(p);
                if (pm.of(p) != null) new Menus.PartyMenu(plugin, p).open();
            }
            case "create" -> pm.create(p);
            case "invite" -> {
                Player t = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
                if (t == null) { msg().send(p, "player-not-found"); return; }
                pm.invite(p, t);
            }
            case "accept" -> pm.accept(p, a.length > 2 ? a[2] : null);
            case "deny" -> pm.deny(p, a.length > 2 ? a[2] : null);
            case "kick" -> {
                Player t = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
                if (t == null) { msg().send(p, "player-not-found"); return; }
                pm.kick(p, t);
            }
            case "leave" -> pm.leave(p);
            case "transfer" -> {
                Player t = a.length > 2 ? Bukkit.getPlayerExact(a[2]) : null;
                if (t == null) { msg().send(p, "player-not-found"); return; }
                pm.transfer(p, t);
            }
            case "disband" -> pm.disband(p);
            case "open" -> pm.setOpen(p, true);
            case "close" -> pm.setOpen(p, false);
            case "mode" -> {
                Mode m = a.length > 2 ? plugin.modes().get(a[2]) : null;
                if (m == null || m.training) { msg().send(p, "unknown-mode", "mode", a.length > 2 ? a[2] : "?"); return; }
                pm.setMode(p, m);
            }
            case "size" -> {
                int n = a.length > 2 && a[2].matches("[124]") ? Integer.parseInt(a[2]) : 0;
                if (n == 0) { msg().send(p, "party-size-usage"); return; }
                pm.setSize(p, n);
            }
            case "start" -> {
                boolean bots = a.length > 2 && a[2].equalsIgnoreCase("bots");
                int lvl = bots && a.length > 3 && a[3].matches("[1-5]") ? Integer.parseInt(a[3]) : 0;
                pm.start(p, bots, lvl);
            }
            case "list" -> {
                Party party = pm.of(p);
                if (party == null) { msg().send(p, "party-none"); return; }
                List<String> names = new ArrayList<>();
                for (UUID u : party.members) {
                    Player m = Bukkit.getPlayer(u);
                    String n = m != null ? m.getName() : "?";
                    names.add(u.equals(party.leader) ? "★" + n : n);
                }
                msg().send(p, "party-info", "members", String.join(", ", names), "mode", party.modeId,
                        "size", party.size + "v" + party.size, "privacy", party.open ? "abierta" : "solo invitación");
            }
            default -> help(s);
        }
    }

    private void stats(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.play")) return;
        Player target = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : p;
        if (target == null) { msg().send(p, "player-not-found"); return; }
        new Menus.Stats(plugin, p, plugin.data().get(target), target.getName()).open();
    }

    private void top(CommandSender s, String[] a) {
        if (!perm(s, "craftwarpractice.play")) return;
        String cat = a.length > 1 ? a[1].toLowerCase() : "points";
        if (!List.of("points", "wins", "kills", "streak").contains(cat)) cat = "points";
        List<LeaderboardService.Entry> top = plugin.leaderboard().top(cat, 10);
        if (top.isEmpty()) { msg().send(s, "top-empty"); return; }
        msg().send(s, "top-header", "category", cat);
        int i = 1;
        for (LeaderboardService.Entry e : top) {
            s.sendMessage(msg().plain(s, "top-line", "pos", String.valueOf(i++), "name", e.name(),
                    "value", String.valueOf(LeaderboardService.value(e, cat))));
        }
    }

    private void leave(CommandSender s) {
        Player p = player(s);
        if (p == null) return;
        if (plugin.matches().leave(p)) msg().send(p, "left-match");
        else if (!plugin.queue().leave(p.getUniqueId())) msg().send(p, "not-in-match");
    }

    /** /practice famous <play|spectate>: elección del famoso antes de que empiece la partida. */
    private void famous(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.famous")) return;
        if (a.length < 2 || !(a[1].equalsIgnoreCase("play") || a[1].equalsIgnoreCase("spectate"))) {
            msg().send(p, "famous-usage");
            return;
        }
        plugin.matches().famousChoose(p, a[1].equalsIgnoreCase("spectate"));
    }

    private void spectate(CommandSender s, String[] a) {
        Player p = player(s);
        if (p == null || !perm(s, "craftwarpractice.spectate")) return;
        if (a.length < 2) { msg().send(p, "spectate-usage"); return; }
        if (plugin.matches().get(p) != null) { msg().send(p, "already-in-match"); return; }
        Player target = Bukkit.getPlayerExact(a[1]);
        Match m = target != null ? plugin.matches().get(target) : null;
        if (m == null || m.state == Match.State.ENDING) { msg().send(p, "spectate-no-match"); return; }
        plugin.queue().remove(p.getUniqueId());
        plugin.matches().addSpectator(p, m);
        msg().send(p, "spectate-joined");
    }

    private void season(CommandSender s, String[] a) {
        if (a.length > 1 && a[1].equalsIgnoreCase("new")) {
            if (!perm(s, "craftwarpractice.admin")) return;
            plugin.ranking().newSeason();
            msg().send(s, "season-new", "season", String.valueOf(plugin.ranking().season()));
            return;
        }
        long end = plugin.ranking().seasonEnd();
        String left = end < 0 ? "sin fecha de fin" : "termina en " + Math.max(0, (end - System.currentTimeMillis()) / 86_400_000L) + " días";
        msg().send(s, "season-info", "season", String.valueOf(plugin.ranking().season()), "left", left);
    }

    // ------------------------------------------------------------------ moderación / admin

    private void end(CommandSender s, String[] a) {
        if (!perm(s, "craftwarpractice.mod")) return;
        Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
        Match m = t != null ? plugin.matches().get(t) : null;
        if (m == null) { msg().send(s, "spectate-no-match"); return; }
        plugin.matches().forceEnd(m);
        plugin.logs().log(s.getName() + " forzó el final de la partida de " + t.getName());
        msg().send(s, "match-ended");
    }

    private void botinfo(CommandSender s) {
        if (!perm(s, "craftwarpractice.mod")) return;
        s.sendMessage(msg().mini(s, "<yellow>Motores de bots: <white>" + plugin.bots().providerName()));
        s.sendMessage(msg().mini(s, "<yellow>Servidor: <white>" + Bukkit.getVersion()));
        if (!plugin.bots().available()) {
            s.sendMessage(msg().mini(s, "<red>No hay motor de bots con apariencia de jugador. Necesitas Paper 1.21.9+ o instalar Citizens."));
        }
    }

    private void logs(CommandSender s, String[] a) {
        if (!perm(s, "craftwarpractice.mod")) return;
        int n = a.length > 1 && a[1].matches("\\d{1,2}") ? Integer.parseInt(a[1]) : 10;
        for (String line : plugin.logs().tail(n)) s.sendMessage(msg().mini(s, "<gray>" + line.replace("<", "‹")));
    }

    private void modeToggle(CommandSender s, String[] a) {
        if (!perm(s, "craftwarpractice.admin")) return;
        if (a.length < 3 || !(a[2].equalsIgnoreCase("enable") || a[2].equalsIgnoreCase("disable"))) { help(s); return; }
        boolean on = a[2].equalsIgnoreCase("enable");
        if (plugin.modes().setEnabled(a[1], on)) msg().send(s, on ? "mode-enabled" : "mode-disabled", "mode", a[1]);
        else msg().send(s, "unknown-mode", "mode", a[1]);
    }

    private void arena(CommandSender s, String[] a) {
        if (!perm(s, "craftwarpractice.admin")) return;
        ArenaManager am = plugin.arenas();
        String op = a.length < 2 ? "list" : a[1].toLowerCase();
        switch (op) {
            case "list" -> msg().send(s, "arena-list", "arenas", am.all().isEmpty() ? "-" :
                    am.all().stream().map(x -> x.name + (x.ready() || x.isLobby() ? "" : "*")).collect(Collectors.joining(", ")));
            case "create" -> {
                if (a.length < 3) { help(s); return; }
                if (!a[2].matches("[A-Za-z0-9_-]{1,32}")) { msg().send(s, "arena-invalid-name"); return; }
                if (am.get(a[2]) != null) { msg().send(s, "arena-exists"); return; }
                if (s instanceof Player p && plugin.matches().get(p) != null) { msg().send(s, "already-in-match"); return; }
                msg().send(s, "arena-dimension-creating", "arena", a[2]);
                org.bukkit.World w = plugin.dimensions().load(a[2]);
                if (w == null) { msg().send(s, "arena-dimension-failed"); return; }
                am.create(a[2]);
                msg().send(s, "arena-created", "arena", a[2]);
                if (s instanceof Player p) {
                    plugin.dimensions().send(p, w);
                    msg().send(p, "arena-dimension-entered", "arena", a[2]);
                }
            }
            case "copiar", "copy" -> plugin.copier().command(s, a);
            case "delete" -> {
                if (a.length < 3) { help(s); return; }
                Arena ar = am.get(a[2]);
                if (ar == null) { msg().send(s, "arena-missing"); return; }
                if (ar.busy || ar.inUse() > 0) { msg().send(s, "arena-busy"); return; }
                if (!plugin.dimensions().unload(a[2])) { msg().send(s, "arena-busy"); return; }
                am.delete(a[2]);
                plugin.gates().remove(a[2]);
                plugin.cageZones().remove(a[2]);
                plugin.maps().remove(a[2]);
                msg().send(s, "arena-deleted");
            }
            case "setspawn" -> {
                Player p = player(s);
                if (p == null) return;
                if (a.length < 4 || !(a[3].equals("1") || a[3].equals("2"))) { help(s); return; }
                Arena ar = am.get(a[2]);
                if (ar == null) { msg().send(s, "arena-missing"); return; }
                if (ar.busy || ar.inUse() > 0) { msg().send(s, "arena-busy"); return; }
                am.setSpawn(ar, Integer.parseInt(a[3]), p.getLocation());
                msg().send(s, "arena-spawn-set", "n", a[3], "arena", ar.name);
            }
            case "tp" -> {
                Player p = player(s);
                if (p == null) return;
                Arena ar = a.length > 2 ? am.get(a[2]) : null;
                if (ar == null) { msg().send(s, "arena-missing"); return; }
                if (ar.spawn1 != null) { p.teleport(ar.spawn1); return; }
                org.bukkit.World w = Bukkit.getWorld(DimensionManager.worldName(ar.name));
                if (w == null) { msg().send(s, "arena-missing"); return; }
                plugin.dimensions().send(p, w);
            }
            case "modo" -> plugin.maps().command(s, a);
            case "jaula" -> {
                Player p = player(s);
                if (p != null) plugin.cageZones().command(p, a);
            }
            case "valla" -> {
                Player p = player(s);
                if (p != null) plugin.gates().command(p, a);
            }
            case "salir", "exit" -> {
                Player p = player(s);
                if (p == null) return;
                if (DimensionManager.of(p) == null || plugin.matches().get(p) != null) { msg().send(p, "arena-dimension-not-in"); return; }
                plugin.dimensions().exit(p);
                msg().send(p, "arena-dimension-left");
            }
            default -> help(s);
        }
    }

    // ------------------------------------------------------------------ autocompletado

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(List.of("menu", "bot", "queue", "party", "stats", "top", "leave", "spectate", "famous", "modes", "season", "help"));
            if (s.hasPermission("craftwarpractice.mod")) out.addAll(List.of("end", "logs", "botinfo"));
            if (s.hasPermission("craftwarpractice.admin")) out.addAll(List.of("arena", "mode", "setlobby", "reload"));
        } else if (a.length == 2) {
            switch (a[0].toLowerCase()) {
                case "bot" -> { out.addAll(List.of("1", "2", "3", "4", "5", "random")); plugin.modes().enabled().forEach(m -> out.add(m.id)); }
                case "queue" -> {
                    out.addAll(List.of("leave", "accept"));
                    plugin.modes().enabled().stream().filter(QueueManager::queueable).forEach(m -> out.add(m.id));
                }
                case "party" -> out.addAll(List.of("menu", "create", "invite", "accept", "deny", "kick", "leave", "transfer",
                        "list", "disband", "open", "close", "mode", "size", "start"));
                case "stats", "rank", "spectate", "end" -> Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                case "top" -> out.addAll(List.of("points", "wins", "kills", "streak"));
                case "season" -> out.add("new");
                case "mode" -> plugin.modes().all().forEach(m -> out.add(m.id));
                case "arena" -> out.addAll(List.of("create", "copiar", "delete", "list", "setspawn", "tp", "valla", "jaula", "modo", "salir"));
                default -> { }
            }
        } else if (a.length == 3) {
            switch (a[0].toLowerCase()) {
                case "bot" -> { out.addAll(List.of("1", "2", "3", "4", "5", "random")); plugin.modes().enabled().forEach(m -> out.add(m.id)); }
                case "mode" -> out.addAll(List.of("enable", "disable"));
                case "arena" -> { if (!a[1].equalsIgnoreCase("create")) plugin.arenas().all().forEach(x -> out.add(x.name)); }
                case "party" -> {
                    switch (a[1].toLowerCase()) {
                        case "invite", "kick", "transfer", "accept", "deny" -> Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                        case "mode" -> plugin.modes().enabled().stream().filter(m -> !m.training).forEach(m -> out.add(m.id));
                        case "size" -> out.addAll(List.of("1", "2", "4"));
                        case "start" -> out.add("bots");
                        default -> { }
                    }
                }
                default -> { }
            }
        } else if (a.length == 4) {
            if (a[0].equalsIgnoreCase("arena") && a[1].equalsIgnoreCase("modo")) plugin.modes().enabled().forEach(m -> out.add(m.id));
            if (a[0].equalsIgnoreCase("arena") && (a[1].equalsIgnoreCase("setspawn") || a[1].equalsIgnoreCase("valla") || a[1].equalsIgnoreCase("jaula"))) out.addAll(List.of("1", "2"));
            if (a[0].equalsIgnoreCase("party") && a[1].equalsIgnoreCase("start")) out.addAll(List.of("1", "2", "3", "4", "5"));
        } else if (a.length == 5) {
            if (a[0].equalsIgnoreCase("arena") && a[1].equalsIgnoreCase("valla")) out.addAll(List.of("pos1", "pos2", "probar", "borrar"));
            if (a[0].equalsIgnoreCase("arena") && a[1].equalsIgnoreCase("jaula")) out.addAll(List.of("pos1", "pos2", "salida", "info", "borrar"));
        }
        String last = a[a.length - 1].toLowerCase();
        return out.stream().filter(x -> x.toLowerCase().startsWith(last)).sorted().collect(Collectors.toList());
    }
}
