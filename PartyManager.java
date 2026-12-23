package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.*;

/** Parties: crear, invitar (con caducidad), aceptar/rechazar, expulsar, transferir, privacidad y comenzar partidas. */
public final class PartyManager {
    private record Invite(UUID partyId, UUID from, long expires) {}

    private final CraftWarPractice plugin;
    private final Map<UUID, Party> byPlayer = new HashMap<>();
    private final Map<UUID, Party> parties = new LinkedHashMap<>();
    private final Map<UUID, List<Invite>> invites = new HashMap<>();

    public PartyManager(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, 40L, 40L);
    }

    private Messages msg() { return plugin.messages(); }

    public Party of(Player p) { return byPlayer.get(p.getUniqueId()); }

    public List<Party> openParties() {
        List<Party> l = new ArrayList<>();
        for (Party p : parties.values()) if (p.open) l.add(p);
        return l;
    }

    private void broadcast(Party party, String key, String... kv) {
        for (UUID u : party.members) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) msg().send(p, key, kv);
        }
    }

    private int max() { return plugin.getConfig().getInt("party.max-members", 8); }

    public void create(Player p) {
        if (byPlayer.containsKey(p.getUniqueId())) { msg().send(p, "party-already"); return; }
        if (plugin.matches().get(p) != null) { msg().send(p, "already-in-match"); return; }
        Party party = new Party(p.getUniqueId());
        PlayerData d = plugin.data().get(p);
        if (plugin.modes().get(d.prefMode) != null && !plugin.modes().get(d.prefMode).training) party.modeId = d.prefMode;
        parties.put(party.id, party);
        byPlayer.put(p.getUniqueId(), party);
        msg().send(p, "party-created");
        p.playSound(p.getLocation(), "entity.ender_dragon.growl", 1f, 1f);
    }

    public void invite(Player leader, Player target) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        if (leader.equals(target)) return;
        if (byPlayer.containsKey(target.getUniqueId())) { msg().send(leader, "party-target-in-party", "player", target.getName()); return; }
        if (party.members.size() >= max()) { msg().send(leader, "party-full"); return; }
        if (!plugin.data().get(target).partyInvites) { msg().send(leader, "party-invites-off", "player", target.getName()); return; }
        List<Invite> list = invites.computeIfAbsent(target.getUniqueId(), k -> new ArrayList<>());
        for (Invite i : list) if (i.partyId().equals(party.id) && i.expires() > System.currentTimeMillis()) {
            msg().send(leader, "party-already-invited", "player", target.getName());
            return;
        }
        long secs = plugin.getConfig().getInt("party.invite-expire-seconds", 60);
        list.add(new Invite(party.id, leader.getUniqueId(), System.currentTimeMillis() + secs * 1000L));
        msg().send(leader, "party-invite-sent", "player", target.getName());
        msg().send(target, "party-invite-received", "player", leader.getName(), "seconds", String.valueOf(secs));
    }

    private Invite findInvite(Player p, String fromName) {
        List<Invite> list = invites.get(p.getUniqueId());
        if (list == null) return null;
        long now = System.currentTimeMillis();
        Invite found = null;
        for (Invite i : list) {
            if (i.expires() < now || !parties.containsKey(i.partyId())) continue;
            Player from = Bukkit.getPlayer(i.from());
            if (fromName != null && (from == null || !from.getName().equalsIgnoreCase(fromName))) continue;
            found = i;
        }
        return found;
    }

    public void accept(Player p, String fromName) {
        if (byPlayer.containsKey(p.getUniqueId())) { msg().send(p, "party-already"); return; }
        Invite inv = findInvite(p, fromName);
        if (inv == null) { msg().send(p, "party-no-invite"); return; }
        invites.remove(p.getUniqueId());
        join(p, parties.get(inv.partyId()));
    }

    public void deny(Player p, String fromName) {
        Invite inv = findInvite(p, fromName);
        if (inv == null) { msg().send(p, "party-no-invite"); return; }
        invites.get(p.getUniqueId()).remove(inv);
        Player from = Bukkit.getPlayer(inv.from());
        msg().send(p, "party-invite-denied");
        if (from != null) msg().send(from, "party-invite-denied-notify", "player", p.getName());
    }

    public void join(Player p, Party party) {
        if (party == null || !parties.containsKey(party.id)) { msg().send(p, "party-none"); return; }
        if (byPlayer.containsKey(p.getUniqueId())) { msg().send(p, "party-already"); return; }
        if (plugin.matches().get(p) != null) { msg().send(p, "already-in-match"); return; }
        if (party.members.size() >= max()) { msg().send(p, "party-full"); return; }
        party.members.add(p.getUniqueId());
        byPlayer.put(p.getUniqueId(), party);
        invites.remove(p.getUniqueId());
        broadcast(party, "party-joined", "player", p.getName());
    }

    public void leave(Player p) {
        Party party = of(p);
        if (party == null) { msg().send(p, "party-none"); return; }
        removeMember(party, p.getUniqueId(), "party-left");
    }

    private void removeMember(Party party, UUID id, String key) {
        party.members.remove(id);
        byPlayer.remove(id);
        Player gone = Bukkit.getPlayer(id);
        String name = gone != null ? gone.getName() : "?";
        if (party.members.isEmpty()) {
            parties.remove(party.id);
            return;
        }
        if (party.leader.equals(id)) {
            party.leader = party.members.iterator().next();
            Player nl = Bukkit.getPlayer(party.leader);
            broadcast(party, "party-new-leader", "player", nl != null ? nl.getName() : "?");
        }
        broadcast(party, key, "player", name);
    }

    public void kick(Player leader, Player target) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        if (!party.members.contains(target.getUniqueId()) || leader.equals(target)) { msg().send(leader, "party-not-member"); return; }
        msg().send(target, "party-you-kicked");
        removeMember(party, target.getUniqueId(), "party-kicked");
    }

    public void transfer(Player leader, Player target) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        if (!party.members.contains(target.getUniqueId()) || leader.equals(target)) { msg().send(leader, "party-not-member"); return; }
        party.leader = target.getUniqueId();
        broadcast(party, "party-new-leader", "player", target.getName());
    }

    public void disband(Player leader) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        broadcast(party, "party-disbanded");
        for (UUID u : party.members) byPlayer.remove(u);
        parties.remove(party.id);
    }

    public void setOpen(Player leader, boolean open) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        party.open = open;
        broadcast(party, open ? "party-open" : "party-closed");
    }

    public void setMode(Player leader, Mode mode) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        party.modeId = mode.id;
        party.map = null;
        broadcast(party, "party-mode-set", "mode", mode.display);
    }

    public void setSize(Player leader, int size) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        if (size != 1 && size != 2 && size != 4) return;
        party.size = size;
        broadcast(party, "party-size-set", "size", size + "v" + size);
    }

    public void onQuit(Player p) {
        Party party = of(p);
        if (party != null) removeMember(party, p.getUniqueId(), "party-left");
        invites.remove(p.getUniqueId());
    }

    /**
     * Comienza la partida de la party. Sin bots: los miembros se dividen en dos equipos (necesita 2×tamaño).
     * Con bots: los miembros (y bots aliados si faltan) contra un equipo de bots.
     */
    public void start(Player leader, boolean bots, int level) {
        Party party = of(leader);
        if (party == null) { msg().send(leader, "party-none"); return; }
        if (!party.leader.equals(leader.getUniqueId())) { msg().send(leader, "party-not-leader"); return; }
        Mode mode = plugin.modes().get(party.modeId);
        if (mode == null || mode.training) { msg().send(leader, "unknown-mode", "mode", party.modeId); return; }
        int n = party.size;

        List<Player> online = new ArrayList<>();
        for (UUID u : party.members) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) continue;
            if (plugin.matches().get(p) != null) { msg().send(leader, "party-member-busy", "player", p.getName()); return; }
            online.add(p);
        }
        List<TeamSpec> teams = new ArrayList<>();
        if (!bots) {
            if (online.size() < 2 * n) { msg().send(leader, "party-need-members", "need", String.valueOf(2 * n)); return; }
            Collections.shuffle(online);
            teams.add(TeamSpec.humans(new ArrayList<>(online.subList(0, n))));
            teams.add(TeamSpec.humans(new ArrayList<>(online.subList(n, 2 * n))));
        } else {
            BotManager bm = plugin.bots();
            if (bm == null || !bm.available()) { msg().send(leader, "bots-unavailable"); return; }
            if (online.size() > n) { msg().send(leader, "party-too-many", "max", String.valueOf(n)); return; }
            int lvl = level <= 0 ? bm.randomLevel() : level;
            Set<String> used = new HashSet<>();
            List<BotSpec> allies = new ArrayList<>(), foes = new ArrayList<>();
            for (int i = online.size(); i < n; i++) allies.add(bm.randomSpec(lvl, used));
            for (int i = 0; i < n; i++) foes.add(bm.randomSpec(lvl, used));
            teams.add(new TeamSpec(new ArrayList<>(online), allies));
            teams.add(TeamSpec.bots(foes));
        }
        Arena arena = plugin.maps().claim(mode.id, party.map);
        if (arena == null) { msg().send(leader, "arenas-unavailable"); return; }
        for (Player p : online) plugin.queue().remove(p.getUniqueId());
        try {
            plugin.matches().create(mode, arena, teams, false);
        } catch (RuntimeException ex) {
            arena.release();
            broadcast(party, "match-error");
        }
    }

    private void sweep() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, List<Invite>> e : new ArrayList<>(invites.entrySet())) {
            Iterator<Invite> it = e.getValue().iterator();
            while (it.hasNext()) {
                Invite i = it.next();
                if (i.expires() < now || !parties.containsKey(i.partyId())) {
                    it.remove();
                    Player target = Bukkit.getPlayer(e.getKey());
                    Player from = Bukkit.getPlayer(i.from());
                    if (target != null && parties.containsKey(i.partyId())) msg().send(target, "party-invite-expired");
                    if (from != null && parties.containsKey(i.partyId()) && target != null) {
                        msg().send(from, "party-invite-expired-notify", "player", target.getName());
                    }
                }
            }
            if (e.getValue().isEmpty()) invites.remove(e.getKey());
        }
    }
}
