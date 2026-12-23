package com.craftwar.practice;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.BoundingBox;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Ciclo de vida completo de las partidas: creación, jaulas, cuenta atrás, combate, fin y limpieza. */
public final class MatchManager {
    private static final Material[] CAGE_COLORS = {
            Material.RED_STAINED_GLASS, Material.BLUE_STAINED_GLASS,
            Material.LIME_STAINED_GLASS, Material.YELLOW_STAINED_GLASS};
    private static final Title.Times TIMES =
            Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(800), Duration.ofMillis(200));

    private final CraftWarPractice plugin;
    private final Map<UUID, Match> byPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, Match> aimTargets = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> crystalOwners = new ConcurrentHashMap<>();
    private final Set<Match> matches = ConcurrentHashMap.newKeySet();
    private final MiniMessage mm = MiniMessage.miniMessage();

    public MatchManager(CraftWarPractice plugin) { this.plugin = plugin; }

    public Match get(Player p) { return byPlayer.get(p.getUniqueId()); }
    public Match get(UUID id) { return byPlayer.get(id); }
    public Collection<Match> all() { return matches; }
    public int activeMatches() { return matches.size(); }

    public void registerAim(UUID entity, Match m) { aimTargets.put(entity, m); }
    public void unregisterAim(UUID entity) { aimTargets.remove(entity); }
    public Match aimMatch(UUID entity) { return aimTargets.get(entity); }

    // ------------------------------------------------------------------ creación

    /** La arena debe haberse reservado antes con ArenaManager#claimFree. */
    public Match create(Mode mode, Arena arena, List<TeamSpec> teams, boolean ranked) {
        List<Player> famous = new ArrayList<>();
        if (!mode.training && plugin.getConfig().getBoolean("famous.choice-enabled", true)) {
            for (TeamSpec ts : teams) for (Player p : ts.players()) {
                if (p.hasPermission("craftwarpractice.famous") && !pendingByPlayer.containsKey(p.getUniqueId())) famous.add(p);
            }
        }
        if (famous.isEmpty()) return createNow(mode, arena, teams, ranked);
        askFamous(mode, arena, teams, ranked, famous);
        return null; // la partida se crea cuando los famosos eligen (o se acaba el tiempo)
    }

    // ------------------------------------------------------------------ famosos: jugar o espectear

    private static final class Pending {
        final Mode mode;
        final Arena arena;
        final List<TeamSpec> teams;
        final boolean ranked;
        final Set<UUID> waiting = new HashSet<>();
        final Set<UUID> spectate = new HashSet<>();
        BukkitTask timeout;
        boolean done;
        Pending(Mode mode, Arena arena, List<TeamSpec> teams, boolean ranked) {
            this.mode = mode; this.arena = arena; this.teams = teams; this.ranked = ranked;
        }
    }

    private final Map<UUID, Pending> pendingByPlayer = new HashMap<>();

    private void askFamous(Mode mode, Arena arena, List<TeamSpec> teams, boolean ranked, List<Player> famous) {
        Pending pd = new Pending(mode, arena, teams, ranked);
        int secs = Math.max(5, plugin.getConfig().getInt("famous.choice-seconds", 15));
        for (Player p : famous) {
            pd.waiting.add(p.getUniqueId());
            pendingByPlayer.put(p.getUniqueId(), pd);
            plugin.messages().send(p, "famous-prompt", "mode", mode.display, "seconds", String.valueOf(secs));
            p.showTitle(Title.title(plugin.messages().plain(p, "famous-title"), plugin.messages().plain(p, "famous-title-sub"),
                    Title.Times.times(java.time.Duration.ofMillis(200), java.time.Duration.ofSeconds(secs), java.time.Duration.ofMillis(300))));
        }
        for (TeamSpec ts : teams) for (Player o : ts.players()) {
            if (!pd.waiting.contains(o.getUniqueId())) plugin.messages().send(o, "famous-waiting");
        }
        pd.timeout = Bukkit.getScheduler().runTaskLater(plugin, () -> resolveFamous(pd), secs * 20L);
    }

    public boolean hasPendingChoice(Player p) { return pendingByPlayer.containsKey(p.getUniqueId()); }

    /** El famoso eligió: true = espectear, false = jugar. */
    public void famousChoose(Player p, boolean spectate) {
        Pending pd = pendingByPlayer.get(p.getUniqueId());
        if (pd == null || pd.done) { plugin.messages().send(p, "famous-none"); return; }
        pendingByPlayer.remove(p.getUniqueId());
        pd.waiting.remove(p.getUniqueId());
        if (spectate) pd.spectate.add(p.getUniqueId());
        p.clearTitle();
        plugin.messages().send(p, spectate ? "famous-spectating" : "famous-playing");
        if (pd.waiting.isEmpty()) resolveFamous(pd);
    }

    /** Si un famoso se desconecta mientras decide, se cuenta como que juega (y se descarta si ya no está). */
    public void famousQuit(Player p) {
        Pending pd = pendingByPlayer.remove(p.getUniqueId());
        if (pd == null || pd.done) return;
        pd.waiting.remove(p.getUniqueId());
        if (pd.waiting.isEmpty()) resolveFamous(pd);
    }

    private void resolveFamous(Pending pd) {
        if (pd.done) return;
        pd.done = true;
        if (pd.timeout != null) pd.timeout.cancel();
        for (UUID u : new ArrayList<>(pd.waiting)) {
            pendingByPlayer.remove(u);
            Player w = Bukkit.getPlayer(u);
            if (w != null) { w.clearTitle(); plugin.messages().send(w, "famous-playing"); } // sin respuesta: juega
        }
        pd.waiting.clear();

        List<TeamSpec> teams = new ArrayList<>();
        List<Player> specs = new ArrayList<>();
        List<Player> everyone = new ArrayList<>();
        for (TeamSpec ts : pd.teams) {
            List<Player> keep = new ArrayList<>();
            for (Player p : ts.players()) {
                if (!p.isOnline()) continue;
                everyone.add(p);
                if (pd.spectate.contains(p.getUniqueId())) specs.add(p); else keep.add(p);
            }
            teams.add(new TeamSpec(keep, new ArrayList<>(ts.bots())));
        }
        boolean anyHuman = false;
        for (TeamSpec t : teams) if (!t.players().isEmpty()) anyHuman = true;
        boolean ranked = pd.ranked;
        boolean ok = anyHuman;
        BotManager bm = plugin.bots();
        if (ok) {
            for (TeamSpec t : teams) {
                if (t.size() > 0) continue;
                // el rival de un famoso que espectea juega contra un bot
                if (bm == null || !bm.available()) { ok = false; break; }
                t.bots().add(bm.randomSpec(bm.randomLevel(), new HashSet<>()));
                ranked = false;
            }
        }
        if (!ok) {
            pd.arena.release();
            for (Player p : everyone) plugin.messages().send(p, "famous-cancelled");
            return;
        }
        try {
            Match m = createNow(pd.mode, pd.arena, teams, ranked);
            for (Player sp : specs) {
                addSpectator(sp, m);
                plugin.messages().send(sp, "spectate-joined");
            }
            for (TeamSpec t : teams) for (Player p : t.players()) plugin.messages().send(p, "match-found");
        } catch (RuntimeException ex) {
            pd.arena.release();
            plugin.getLogger().severe("No se pudo crear la partida: " + ex);
            for (Player p : everyone) plugin.messages().send(p, "match-error");
        }
    }

    private Match createNow(Mode mode, Arena arena, List<TeamSpec> teams, boolean ranked) {
        int radius = Math.max(1, Math.min(2, plugin.getConfig().getInt("match.cage.radius", 1)));
        int height = Math.max(2, Math.min(5, plugin.getConfig().getInt("match.cage.height", 3)));
        for (TeamSpec ts : teams) {
            for (Player p : ts.players()) {
                if (byPlayer.get(p.getUniqueId()) != null) throw new IllegalStateException("already-in-match");
            }
        }
        for (Match o : new ArrayList<>(matches)) { // combates fantasma de esta arena (sin jugadores): se cierran antes de empezar
            if (o.arena == arena && o.state != Match.State.ENDING && !hasLivePlayers(o)) reap(o);
        }
        for (TeamSpec ts : teams) {
            for (Player p : ts.players()) {
                BossBar old = shownBar.remove(p.getUniqueId());
                if (old != null) p.hideBossBar(old);
            }
        }
        for (Match o : new ArrayList<>(matches)) { // un combate ya terminado que aún no limpió: se repara su arena antes de empezar el nuevo
            if (o.arena == arena && o.state == Match.State.ENDING) {
                restoreArena(o);
                o.cageBackup.clear();
            }
        }
        if (!isSharedArena(arena)) sweepVolatile(arena); // y se quitan restos sueltos (telarañas, fuego, agua que fluye)
        Match m = new Match(mode, arena, ranked, height);
        m.countdown = plugin.getConfig().getInt("match.countdown", 5);
        matches.add(m);
        try {
            KitGenerator.Kit kit = KitGenerator.generate(mode); // mismo kit para todos (y en todas las rondas): azar justo
            m.kit = kit;
            boolean shared = isShared(m); // otro combate en curso usa esta arena: se comparte
            if (!shared) plugin.gates().close(arena); // por si quedaron arriba tras una caída
            for (int t = 0; t < teams.size(); t++) {
                boolean gated = plugin.gates().has(arena, t);
                double spacing = gated ? 1 : 2 * radius + 2;
                TeamSpec ts = teams.get(t);
                Set<UUID> ids = new HashSet<>();
                m.teams.add(ids);
                Location base = (t == 0) ? arena.spawn1 : arena.spawn2;
                int i = 0;
                for (Player p : ts.players()) {
                    UUID id = p.getUniqueId();
                    ids.add(id);
                    m.alive.add(id);
                    m.names.put(id, p.getName());
                    PlayerState st = PlayerState.capture(p);
                    m.saved.put(id, st);
                    persistState(id, st);
                    byPlayer.put(id, m);
                    Location spawn = spawnPoint(base, i++, spacing);
                    m.humanSpawn.put(id, spawn);
                    if (!gated && !shared) buildCage(m, spawn, t, radius);
                    prepare(p, kit, mode);
                    sendToArena(m, p, spawn);
                }
                for (BotSpec bs : ts.bots()) {
                    Location spawn = spawnPoint(base, i++, spacing);
                    if (!gated && !shared) buildCage(m, spawn, t, radius);
                    Match.BotSlot slot = new Match.BotSlot(t, bs, spawn);
                    m.botSlots.add(slot);
                    spawnBot(m, slot);
                }
            }
            if (mode.technique != null) m.tracker = new TechniqueTracker(mode.technique);
            if (shared) isolateArena(arena);
            readyHint(m);
            for (UUID id : m.saved.keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) refreshVisibility(p);
            }
            m.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(m), 10L, 20L);
            plugin.logs().log("Partida " + m.id.toString().substring(0, 8) + " iniciada: " + mode.id + " en " + arena.name
                    + " " + m.names.values());
        } catch (RuntimeException ex) {
            plugin.logs().log("ERROR creando partida: " + ex);
            cleanup(m);
            throw ex;
        }
        return m;
    }

    /** Crea (o vuelve a crear, en cada ronda) el bot de una posición. */
    private void spawnBot(Match m, Match.BotSlot s) {
        BotManager bm = plugin.bots();
        if (bm == null || !bm.available()) throw new IllegalStateException("bots-unavailable");
        LivingEntity be = bm.spawn(s.spec, s.spawn);
        if (be == null) throw new IllegalStateException("bot-spawn-failed");
        UUID id = be.getUniqueId();
        s.id = id;
        m.teams.get(s.team).add(id);
        m.alive.add(id);
        m.names.put(id, s.spec.name());
        byPlayer.put(id, m);
        BotController c = new BotController(plugin, m, be, s.spec, bm.profile(s.spec.level()), m.mode.botPassive);
        c.loadKit(m.kit);
        m.bots.put(id, c);
        m.maxBotLevel = Math.max(m.maxBotLevel, s.spec.level());
        m.botMatch = true;
        m.botName = s.spec.name();
        bm.equip(be, m.kit.armor().clone(), c.weapon());
        be.setMaximumNoDamageTicks(m.mode.noHitDelay ? 0 : 20);
        be.setHealth(maxHealth(be));
        if (plugin.getConfig().getBoolean("bots.glow", true)) be.setGlowing(true); // contorno visible desde lejos y a través de bloques
        if (isShared(m)) be.setCollidable(false); // arena compartida: no choca con los de otros combates
        sync(m, be); // solo lo ven los de su combate
    }

    private void removeBot(Match m, Match.BotSlot s) {
        UUID old = s.id;
        if (old == null) return;
        m.bots.remove(old);
        byPlayer.remove(old);
        m.alive.remove(old);
        m.teams.get(s.team).remove(old);
        m.names.remove(old);
        if (plugin.bots() != null) plugin.bots().destroy(old);
        s.id = null;
    }

    private Location spawnPoint(Location base, int index, double spacing) {
        Location spawn = base.clone().add(index * spacing, 0, 0);
        spawn.setX(spawn.getBlockX() + 0.5);
        spawn.setZ(spawn.getBlockZ() + 0.5);
        return spawn;
    }

    /** Barra de tiempo que ve cada jugador: solo la de su combate actual. */
    private final Map<UUID, BossBar> shownBar = new HashMap<>();

    private void showBar(Player p, Match m) {
        BossBar prev = shownBar.put(p.getUniqueId(), m.bar);
        if (prev != null && prev != m.bar) p.hideBossBar(prev);
        p.showBossBar(m.bar);
    }

    private void persistState(UUID id, PlayerState st) {
        try {
            st.save(stateFile(id));
        } catch (Exception e) {
            plugin.getLogger().warning("No se pudo guardar el estado de " + id + ": " + e.getMessage());
        }
    }

    public File stateFile(UUID id) { return new File(plugin.getDataFolder(), "state/" + id + ".yml"); }

    /** Recupera inventarios de jugadores cuyo estado quedó en disco (caída del servidor). */
    public void recover(Player p) {
        File f = stateFile(p.getUniqueId());
        if (!f.exists() || get(p) != null) return;
        try {
            PlayerState.load(f).restore(p, plugin.lobby());
            plugin.logs().log("Inventario restaurado tras caída: " + p.getName());
        } catch (Exception e) {
            plugin.getLogger().severe("No se pudo restaurar el estado de " + p.getName() + ": " + e);
            return;
        }
        f.delete();
    }

    private void buildCage(Match m, Location center, int team, int radius) {
        Material glass = CAGE_COLORS[team % CAGE_COLORS.length];
        Block origin = center.getBlock();
        for (int y = 0; y < m.cageLayers.size(); y++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    Block b = origin.getRelative(dx, y, dz);
                    m.cageBackup.putIfAbsent(b, b.getBlockData());
                    b.setType(glass, false);
                    m.cageLayers.get(y).add(b);
                    m.cageTeam.put(b, team);
                }
            }
        }
    }

    private void prepare(Player p, KitGenerator.Kit kit, Mode mode) {
        p.leaveVehicle();
        p.setGameMode(GameMode.SURVIVAL);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        p.getInventory().clear();
        p.getInventory().setArmorContents(kit.armor().clone());
        if (kit.offhand() != null) p.getInventory().setItemInOffHand(kit.offhand().clone());
        for (int i = 0; i < 36; i++) {
            if (kit.inventory()[i] != null) p.getInventory().setItem(i, kit.inventory()[i].clone());
        }
        p.setHealth(maxHealth(p));
        p.setFoodLevel(20);
        p.setSaturation(20f);
        p.setLevel(0);
        p.setExp(0f);
        p.setFireTicks(0);
        p.setFallDistance(0f);
        p.setAllowFlight(false);
        p.setMaximumNoDamageTicks(mode.noHitDelay ? 0 : 20);
        p.setNoDamageTicks(0);
        p.updateInventory();
    }

    /**
     * Lleva al jugador a su posición en la arena y comprueba que llegó. Si algún menú abierto, otro plugin
     * o el cambio de dimensión lo impidió, se reintenta (antes se quedaba en el lobby con el kit puesto).
     */
    private void sendToArena(Match m, Player p, Location spawn) {
        p.closeInventory();
        p.setFallDistance(0f);
        p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        p.teleport(spawn);
        final UUID id = p.getUniqueId();
        for (long delay : new long[]{2L, 6L, 15L}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player q = Bukkit.getPlayer(id);
                if (q == null || byPlayer.get(id) != m || !m.alive.contains(id)) return;
                if (m.state == Match.State.ENDING || q.getWorld().equals(spawn.getWorld())) return;
                q.closeInventory();
                q.teleport(spawn);
            }, delay);
        }
    }

    /** Red de seguridad durante la cuenta atrás: quien siga fuera de la dimensión de la arena (lobby) es llevado a su sitio. */
    private void fixStrays(Match m) {
        for (Map.Entry<UUID, Location> en : m.humanSpawn.entrySet()) {
            UUID id = en.getKey();
            if (!m.alive.contains(id)) continue;
            Player p = Bukkit.getPlayer(id);
            Location sp = en.getValue();
            if (p == null || sp.getWorld() == null || p.getWorld().equals(sp.getWorld())) continue;
            p.closeInventory();
            p.teleport(sp);
        }
    }

    private double maxHealth(LivingEntity p) {
        return p.getAttribute(Attribute.MAX_HEALTH) != null ? p.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
    }

    /** Práctica contra un bot (o aim training en solitario). level 0 = aleatorio. */
    public boolean startBotMatch(Player p, Mode mode, int level, boolean squack) {
        return startBotMatch(p, mode, level, squack, null);
    }

    /** map = nombre de la arena elegida, o null para una al azar de la modalidad. */
    public boolean startBotMatch(Player p, Mode mode, int level, boolean squack, String map) {
        Messages msg = plugin.messages();
        if (get(p) != null) { msg.send(p, "already-in-match"); return false; }
        BotManager bm = plugin.bots();
        boolean aim = "aim".equals(mode.technique) || "bow".equals(mode.technique)
                || "punteria".equals(mode.technique); // modalidades sin bot
        if (!aim && (bm == null || !bm.available())) { msg.send(p, "bots-unavailable"); return false; }
        Arena a = plugin.maps().claim(mode.id, map);
        if (a == null) { msg.send(p, "arenas-unavailable"); return false; }
        plugin.queue().remove(p.getUniqueId());
        List<TeamSpec> teams = new ArrayList<>();
        teams.add(TeamSpec.of(p));
        if (!aim) {
            int lvl = level <= 0 ? bm.randomLevel() : level;
            BotSpec spec = squack ? bm.craftwarSpec() : bm.randomSpec(lvl, new HashSet<>());
            teams.add(TeamSpec.bots(new ArrayList<>(List.of(spec))));
        }
        try {
            create(mode, a, teams, false);
        } catch (RuntimeException ex) {
            msg.send(p, "match-error");
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------------ ciclo

    private void tick(Match m) {
        try {
            if (m.state != Match.State.ENDING && !hasLivePlayers(m)) { reap(m); return; }
            switch (m.state) {
                case COUNTDOWN -> {
                    fixStrays(m);
                    if (!isShared(m)) {
                        // la valla de quien aún no hizo click sigue abajo toda la cuenta atrás
                        for (int t = 0; t < m.teams.size(); t++) {
                            if (!m.opened.contains(t) && plugin.gates().has(m.arena, t)) plugin.gates().ensureClosed(m.arena, t);
                        }
                    }
                    if (m.countdown > 0) {
                        countdownTitle(m, m.countdown);
                        m.countdown--;
                    } else {
                        open(m);
                    }
                }
                case RUNNING -> {
                    int max = m.mode.maxSeconds;
                    if (max > 0 && (System.currentTimeMillis() - m.startMillis) / 1000 >= max) endRound(m, -1);
                }
                default -> { }
            }
        } catch (Exception ex) {
            plugin.getLogger().severe("Error en la partida " + m.id + ": " + ex);
            plugin.logs().log("ERROR partida " + m.id + ": " + ex);
            end(m, -1);
        }
    }

    public void title(Player p, Component main, Component sub) {
        PlayerData d = plugin.data().cached(p.getUniqueId());
        if (d != null && !d.titlesOn) {
            p.sendMessage(main);
            return;
        }
        p.showTitle(Title.title(main, sub, TIMES));
    }

    private void countdownTitle(Match m, int n) {
        String color = n <= 1 ? "red" : n == 2 ? "gold" : "green";
        for (Player p : players(m)) {
            title(p, mm.deserialize("<" + color + "><bold>" + n), plugin.messages().plain(p, "title-countdown-sub"));
            Sfx.play(plugin, p, "countdown", n <= 1 ? 1.6f : 1.0f);
        }
    }

    /** Abre todas las jaulas de forma sincronizada: capa a capa, de abajo hacia arriba. */
    private void open(Match m) {
        m.state = Match.State.RUNNING;
        m.startMillis = System.currentTimeMillis();
        m.arena.restoringUntil = 0;
        if (!m.fought) {
            m.fought = true;
            m.matchStartMillis = m.startMillis;
        }
        for (Player p : players(m)) {
            Component sub = m.multiRound() ? roundSub(m, p, m.teamOf(p.getUniqueId())) : Component.empty();
            title(p, plugin.messages().plain(p, m.mode.training ? "title-start" : "title-fight"), sub);
            Sfx.play(plugin, p, "fight", 1.2f);
        }
        for (int team = 0; team < m.teams.size(); team++) openTeam(m, team); // los equipos que ya abrieron la suya no se repiten
        if (m.mode.maxSeconds > 0) {
            if (m.bar == null) m.bar = BossBar.bossBar(Component.text(" "), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS);
            for (Player p : players(m)) showBar(p, m);
        }
        plugin.training().onStart(m);
        scheduleExpel(m);
        startTrapWatchdog(m);
    }

    /** Una jaula/valla de un participante (humano o bot). */
    private record CageSlot(String key, int team, Location spawn, boolean gated, java.util.function.Supplier<LivingEntity> who) {}

    /**
     * Al empezar el combate cada jaula/valla se cierra en cuanto su ocupante sale. Pasado expel-seconds, quien siga
     * dentro es sacado y su jaula se cierra. Reglas para que nadie quede encerrado:
     *  - no se toca nada hasta que la jaula/valla termine de abrirse (la valla tarda más que la jaula);
     *  - una valla se considera "superada" cuando la entidad ya cruzó su plano (no por la distancia al spawn);
     *  - no se cierra una jaula ni una valla con alguien tocándola;
     *  - al final, quien siga dentro es sacado a un punto libre ANTES de cerrar.
     */
    private void scheduleExpel(Match m) {
        if (isShared(m) || m.cageLayers.isEmpty()) return; // en arena compartida no hay jaula propia
        final int secs = plugin.getConfig().getInt("match.cage.expel-seconds", 3);
        final int radius = Math.max(1, Math.min(2, plugin.getConfig().getInt("match.cage.radius", 1)));
        final double gateRadius = plugin.getConfig().getDouble("match.cage.gate-radius", 2.5);
        final int round = m.round;
        boolean anyGate = false;
        for (int t = 0; t < m.teams.size(); t++) if (plugin.gates().has(m.arena, t)) anyGate = true;
        // hasta que la jaula/valla termina de abrirse no se toca
        final int openTicks = Math.max(m.cageLayers.size() * 3 + 3, anyGate ? plugin.gates().openTicks() + 5 : 0);
        final int limit = openTicks + (secs > 0 ? secs * 20 : 1200);
        final Set<String> closed = new HashSet<>();
        final Set<Integer> gatesClosed = new HashSet<>();
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 5;
                if (!matches.contains(m) || m.round != round || m.state != Match.State.RUNNING) { cancel(); return; }
                if (ticks < openTicks) return;
                boolean last = secs > 0 && ticks >= limit;
                List<CageSlot> slots = new ArrayList<>();
                for (Map.Entry<UUID, Location> en : m.humanSpawn.entrySet()) {
                    UUID id = en.getKey();
                    int team = m.teamOf(id);
                    if (team < 0 || !m.alive.contains(id)) { closed.add("h" + id); continue; } // ya no está: su jaula se cierra
                    slots.add(new CageSlot("h" + id, team, en.getValue(), plugin.gates().has(m.arena, team), () -> Bukkit.getPlayer(id)));
                }
                for (int i = 0; i < m.botSlots.size(); i++) {
                    Match.BotSlot bs = m.botSlots.get(i);
                    slots.add(new CageSlot("b" + i, bs.team, bs.spawn, plugin.gates().has(m.arena, bs.team), () -> {
                        Entity e = bs.id == null ? null : Bukkit.getEntity(bs.id);
                        return e instanceof LivingEntity le && le.isValid() ? le : null;
                    }));
                }
                for (CageSlot sl : slots) {
                    if (closed.contains(sl.key())) continue;
                    LivingEntity ent = sl.who().get();
                    if (ent == null) { closed.add(sl.key()); continue; }
                    boolean inside = isInsideSlot(m, sl, ent, radius, gateRadius);
                    if (inside) {
                        if (!last) continue;
                        expel(m, sl.team(), sl.spawn(), ent, (sl.gated() ? gateRadius : radius) + 1.5);
                    }
                    if (!sl.gated()) {
                        if (ringOccupied(m, sl.spawn(), radius)) { // alguien toca la pared: cerrar ahora lo dejaría atrapado
                            if (!last) continue;
                            expel(m, sl.team(), sl.spawn(), ent, radius + 1.5);
                        }
                        buildCage(m, sl.spawn(), sl.team(), radius); // la jaula se vuelve a cerrar
                    }
                    closed.add(sl.key());
                }
                // vallas: una por equipo; se bajan cuando todos los de ese equipo ya están fuera y nadie toca la valla
                Set<Integer> gatedTeams = new HashSet<>();
                for (CageSlot sl : slots) if (sl.gated()) gatedTeams.add(sl.team());
                for (int t : gatedTeams) {
                    if (gatesClosed.contains(t)) continue;
                    boolean all = true;
                    for (CageSlot sl : slots) if (sl.team() == t && sl.gated() && !closed.contains(sl.key())) all = false;
                    if (all && !plugin.gates().occupied(m.arena, t)) { plugin.gates().close(m.arena, t); gatesClosed.add(t); }
                }
                boolean done = true;
                for (CageSlot sl : slots) {
                    if (!closed.contains(sl.key())) done = false;
                    else if (sl.gated() && !gatesClosed.contains(sl.team())) done = false;
                }
                // si algo impide cerrar (alguien tocando la valla), se sigue intentando un buen rato; si no se cierra, queda ABIERTA
                if (done || ticks >= limit + 400) cancel();
            }
        }.runTaskTimer(plugin, 5L, 5L);
    }

    /** ¿Sigue la entidad dentro de su jaula/valla (aún no se puede cerrar)? */
    private boolean isInsideSlot(Match m, CageSlot sl, LivingEntity ent, int radius, double gateRadius) {
        if (sl.gated()) {
            double depth = plugin.gates().depth(m.arena, sl.team(), sl.spawn(), ent);
            if (!Double.isNaN(depth)) {
                // dentro hasta que cruza el plano de la valla (con margen); y nunca "fuera" si la está tocando
                return depth < 0.8 || plugin.gates().touching(m.arena, sl.team(), ent, 0.2);
            }
        }
        CageZoneManager.Zone zone = plugin.cageZones().get(m.arena, sl.team());
        double reach = sl.gated() ? gateRadius : radius + 0.5;
        return zone != null && zone.hasBox
                ? zone.contains(ent, 0.3)                       // zona definida con /practice arena jaula
                : !outsideCage(ent, sl.spawn(), reach, m.cageLayers.size());
    }

    /** Saca a la entidad a un punto libre fuera de su jaula/valla. */
    private void expel(Match m, int team, Location spawn, LivingEntity ent, double dist) {
        Location out = exitFor(m, team, spawn, dist, ent);
        ent.setFallDistance(0f);
        ent.teleport(out);
        if (ent instanceof Player pl) plugin.messages().send(pl, "cage-expelled");
        ent.getWorld().playSound(out, Sound.BLOCK_PISTON_CONTRACT, 0.8f, 1.2f);
    }

    /** Punto de salida: el configurado con /practice arena jaula, o uno libre al otro lado de la valla, o hacia el rival. */
    private Location exitFor(Match m, int team, Location spawn, double dist, LivingEntity ent) {
        CageZoneManager.Zone zone = plugin.cageZones().get(m.arena, team);
        if (zone != null && zone.exit != null) return zone.exit.clone();
        if (plugin.gates().has(m.arena, team)) {
            org.bukkit.util.Vector out = plugin.gates().outward(m.arena, team, spawn);
            org.bukkit.util.Vector c = plugin.gates().center(m.arena, team);
            if (out != null && c != null) {
                for (double d = 2.5; d >= 1.5; d -= 0.5) {
                    Location at = new Location(spawn.getWorld(), c.getX() + out.getX() * d, spawn.getY(), c.getZ() + out.getZ() * d,
                            ent.getLocation().getYaw(), ent.getLocation().getPitch());
                    Location free = findFree(at);
                    if (free != null) return free;
                }
            }
        }
        return exitPoint(m, team, spawn, dist, ent);
    }

    /** Busca (cerca en vertical) un sitio donde cabe una persona: pies y cabeza libres y suelo debajo. */
    private Location findFree(Location at) {
        for (int dy : new int[]{0, 1, -1, 2, -2, 3}) {
            Location c = at.clone().add(0, dy, 0);
            Block feet = c.getBlock(), head = feet.getRelative(0, 1, 0), floor = feet.getRelative(0, -1, 0);
            if (feet.isPassable() && head.isPassable() && !feet.isLiquid() && !floor.isPassable()) {
                c.setX(feet.getX() + 0.5);
                c.setZ(feet.getZ() + 0.5);
                return c;
            }
        }
        return null;
    }

    /** ¿Alguien (de cualquier combate) está tocando las paredes de la jaula de este spawn? */
    private boolean ringOccupied(Match m, Location sp, int radius) {
        World w = sp.getWorld();
        if (w == null) return false;
        Block origin = sp.getBlock();
        BoundingBox area = new BoundingBox(origin.getX() - radius - 1, origin.getY() - 1, origin.getZ() - radius - 1,
                origin.getX() + radius + 2, origin.getY() + m.cageLayers.size() + 1, origin.getZ() + radius + 2);
        for (Entity e : w.getNearbyEntities(area, en -> en instanceof LivingEntity)) {
            BoundingBox eb = e.getBoundingBox().expand(0.05);
            for (int y = 0; y < m.cageLayers.size(); y++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                        if (eb.overlaps(new BoundingBox(origin.getX() + dx, origin.getY() + y, origin.getZ() + dz,
                                origin.getX() + dx + 1, origin.getY() + y + 1, origin.getZ() + dz + 1))) return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Red de seguridad al empezar cada ronda: si alguien queda metido dentro de un bloque de valla o de jaula cerrada
     * (por lo que sea), se libera: la pared de jaula se retira y, si es valla, se le lleva a un punto libre.
     */
    private void startTrapWatchdog(Match m) {
        if (isShared(m)) return;
        final int round = m.round;
        final double gateRadius = plugin.getConfig().getDouble("match.cage.gate-radius", 2.5);
        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                ticks += 5;
                if (!matches.contains(m) || m.round != round || m.state != Match.State.RUNNING || ticks > 1200) { cancel(); return; }
                for (Map.Entry<UUID, Location> en : m.humanSpawn.entrySet()) {
                    UUID id = en.getKey();
                    if (!m.alive.contains(id)) continue;
                    Player p = Bukkit.getPlayer(id);
                    if (p != null) freeIfTrapped(m, p, m.teamOf(id), en.getValue(), gateRadius);
                }
                for (Match.BotSlot bs : m.botSlots) {
                    Entity e = bs.id == null ? null : Bukkit.getEntity(bs.id);
                    if (e instanceof LivingEntity le && le.isValid()) freeIfTrapped(m, le, bs.team, bs.spawn, gateRadius);
                }
            }
        }.runTaskTimer(plugin, 10L, 5L);
    }

    private void freeIfTrapped(Match m, LivingEntity ent, int team, Location spawn, double gateRadius) {
        if (team < 0) return;
        for (Block b : new ArrayList<>(m.cageBackup.keySet())) { // pared de jaula cerrada sobre la entidad: se retira
            if (!b.getType().isSolid()) continue;
            if (GateManager.embedded(ent, b)) {
                BlockData original = m.cageBackup.remove(b);
                if (original != null) b.setBlockData(original, false);
            }
        }
        int gate = plugin.gates().stuckTeam(m.arena, ent);
        if (gate < 0) return;
        // solo se le saca de la valla, justo donde está: nunca se le manda a una jaula ni a un punto de salida
        Location gateSpawn = gate == team ? spawn : (gate == 0 ? m.arena.spawn1 : m.arena.spawn2);
        org.bukkit.util.Vector out = plugin.gates().outward(m.arena, gate, gateSpawn);
        if (out == null) return;
        for (double d = 0.5; d <= 2.0; d += 0.5) {
            Location free = findFree(ent.getLocation().add(out.getX() * d, 0, out.getZ() * d));
            if (free != null) {
                plugin.logs().log("Liberado de una valla: " + m.names.getOrDefault(ent.getUniqueId(), ent.getName()));
                ent.setFallDistance(0f);
                ent.teleport(free);
                return;
            }
        }
    }

    /** ¿La entidad ya está claramente fuera de su jaula (con margen para que no quede atrapada en el cristal)? */
    private boolean outsideCage(LivingEntity e, Location sp, double reach, int layers) {
        Location l = e.getLocation();
        if (!l.getWorld().equals(sp.getWorld())) return true;
        if (l.getY() < sp.getY() - 1 || l.getY() > sp.getY() + layers + 1) return true;
        return Math.max(Math.abs(l.getX() - sp.getX()), Math.abs(l.getZ() - sp.getZ())) > reach + 0.4;
    }

    /** Punto libre fuera de la jaula, en dirección al rival. */
    private Location exitPoint(Match m, int team, Location sp, double dist, LivingEntity p) {
        Location other = team == 0 ? m.arena.spawn2 : m.arena.spawn1;
        double dx = other.getX() - sp.getX(), dz = other.getZ() - sp.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.001) { dx = 0; dz = 1; len = 1; }
        dx /= len; dz /= len;
        Location fallback = null;
        for (double d = dist; d >= 1.0; d -= 0.5) {
            for (int up = 0; up <= 3; up++) {
                Location c = new Location(sp.getWorld(), sp.getX() + dx * d, sp.getY() + up, sp.getZ() + dz * d,
                        p.getLocation().getYaw(), p.getLocation().getPitch());
                Block feet = c.getBlock(), head = feet.getRelative(0, 1, 0);
                if (feet.isPassable() && head.isPassable()) {
                    if (fallback == null) fallback = c;
                    if (!feet.getRelative(0, -1, 0).isPassable()) return c; // con suelo debajo
                }
            }
        }
        return fallback != null ? fallback : sp.clone().add(dx * dist, 0, dz * dist);
    }

    /** Abre la valla y la jaula de un solo equipo (capa a capa); sin efecto si ya estaba abierta. */
    private void openTeam(Match m, int team) {
        if (!m.opened.add(team)) return;
        plugin.gates().open(m.arena, team);
        for (int y = 0; y < m.cageLayers.size(); y++) {
            final int layer = y;
            Bukkit.getScheduler().runTaskLater(plugin, () -> openLayer(m, layer, team), y * 3L);
        }
    }

    private void openLayer(Match m, int layer, int team) {
        if (layer >= m.cageLayers.size()) return;
        for (Block b : m.cageLayers.get(layer)) {
            Integer bt = m.cageTeam.get(b);
            if (bt != null && bt != team) continue;
            BlockData original = m.cageBackup.remove(b);
            if (original != null) {
                b.setBlockData(original, false);
                b.getWorld().spawnParticle(Particle.CLOUD, b.getLocation().add(0.5, 0.5, 0.5), 2, 0.2, 0.2, 0.2, 0.01);
            }
        }
    }

    // ------------------------------------------------------------------ eliminación y fin

    public void eliminate(Match m, LivingEntity victim, LivingEntity killer) {
        if (m.state != Match.State.RUNNING) return;
        UUID id = victim.getUniqueId();
        if (!m.alive.remove(id)) return;
        String vname = m.names.getOrDefault(id, victim.getName());

        if (killer != null && !killer.equals(victim)) {
            UUID kid = killer.getUniqueId();
            m.kills.merge(kid, 1, Integer::sum);
            if (m.bots.containsKey(id) && !m.bots.containsKey(kid)) m.botKills.merge(kid, 1, Integer::sum);
            broadcast(m, "kill", "victim", vname, "killer", m.names.getOrDefault(kid, killer.getName()));
        } else {
            broadcast(m, "death", "victim", vname);
        }
        victim.getWorld().spawnParticle(Particle.SMOKE, victim.getLocation().add(0, 1, 0), 30, 0.3, 0.5, 0.3, 0.02);
        victim.getWorld().playSound(victim.getLocation(), "entity.player.death", 1f, 1f);

        if (m.bots.containsKey(id)) {
            m.bots.remove(id);
            byPlayer.remove(id);
            plugin.bots().destroy(id);
        } else if (victim instanceof Player pv) {
            m.spectators.add(id);
            pv.setFireTicks(0);
            pv.setHealth(maxHealth(pv));
            pv.getInventory().clear();
            pv.setGameMode(GameMode.SPECTATOR);
            pv.teleport(m.arena.spectatorSpawn());
            if (!m.multiRound()) {
                title(pv, plugin.messages().plain(pv, "title-defeat"), botSub(m, pv, false));
                plugin.messages().send(pv, "eliminated-options");
            }
        }
        checkEnd(m);
    }

    private String levelName(Match m) {
        return plugin.bots() != null ? plugin.bots().profile(m.maxBotLevel).display : String.valueOf(m.maxBotLevel);
    }

    private Component botSub(Match m, Player p, boolean win) {
        if (!m.botMatch) return Component.empty();
        return plugin.messages().plain(p, win ? "bot-victory-sub" : "bot-defeat-sub",
                "mode", m.mode.display, "level", levelName(m));
    }

    /** Resumen en el chat al terminar contra un bot: resultado, vida que le quedó al bot y botones. */
    private void sendBotSummary(Match m, int winnerTeam) {
        double hp = 0;
        for (UUID id : m.bots.keySet()) {
            Entity be = Bukkit.getEntity(id);
            if (be instanceof LivingEntity le && le.isValid()) hp = Math.max(hp, le.getHealth());
        }
        String hearts = String.format("%.1f", hp / 2.0).replace('.', ',');
        for (UUID u : m.involved()) {
            Player p = Bukkit.getPlayer(u);
            int team = m.teamOf(u);
            if (p == null || team < 0) continue;
            String result = winnerTeam < 0 ? "<yellow><bold>EMPATE" : team == winnerTeam ? "<green><bold>VICTORIA" : "<red><bold>DERROTA";
            p.sendMessage(plugin.messages().plain(p, "bot-summary", "mode", m.mode.display, "modeid", m.mode.id,
                    "level", levelName(m), "levelnum", String.valueOf(m.maxBotLevel), "result", result, "hp", hearts));
        }
    }

    private void checkEnd(Match m) {
        if (m.state == Match.State.ENDING || m.state == Match.State.ROUND_END) return;
        if (m.training) {
            boolean humanAlive = false;
            for (UUID u : m.alive) if (!m.bots.containsKey(u)) { humanAlive = true; break; }
            if (!humanAlive) end(m, -1);
            return;
        }
        Set<Integer> aliveTeams = new HashSet<>();
        for (UUID u : m.alive) aliveTeams.add(m.teamOf(u));
        if (aliveTeams.size() <= 1) {
            int winner = aliveTeams.isEmpty() ? -1 : aliveTeams.iterator().next();
            if (m.state == Match.State.RUNNING) endRound(m, winner); else end(m, winner);
        }
    }

    // ------------------------------------------------------------------ rondas

    /** Subtítulo "Ronda 2/3 | 1 - 0" desde el punto de vista del equipo dado. */
    private Component roundSub(Match m, Player p, int team) {
        int mine = team >= 0 ? m.scoreOf(team) : 0;
        return plugin.messages().plain(p, "title-round-sub", "round", String.valueOf(m.round),
                "total", String.valueOf(m.mode.rounds), "you", String.valueOf(mine),
                "opp", String.valueOf(m.bestOtherScore(team)));
    }

    /** Termina la ronda en curso: suma el punto y decide si hay partida ganada o se juega otra ronda. */
    private void endRound(Match m, int winnerTeam) {
        if (m.state != Match.State.RUNNING) return;
        if (!m.multiRound()) { end(m, winnerTeam); return; }
        if (winnerTeam >= 0) m.score.merge(winnerTeam, 1, Integer::sum);

        int need = m.mode.rounds; // primero en ganar N rondas
        int best = -1, bestScore = -1;
        boolean tie = false;
        for (int t = 0; t < m.teams.size(); t++) {
            int s = m.scoreOf(t);
            if (s > bestScore) { bestScore = s; best = t; tie = false; }
            else if (s == bestScore) tie = true;
        }
        plugin.logs().log("Partida " + m.id.toString().substring(0, 8) + " ronda " + m.round + "/" + m.mode.rounds
                + " ganada por equipo " + winnerTeam + " " + m.score);
        if (bestScore >= need) { // partida decidida: alguien ganó las N rondas
            end(m, tie ? -1 : best);
            return;
        }

        m.state = Match.State.ROUND_END;
        for (UUID u : m.involved()) {
            Player p = Bukkit.getPlayer(u);
            int team = m.teamOf(u);
            if (p == null || team < 0) continue;
            String key = winnerTeam < 0 ? "title-round-draw" : team == winnerTeam ? "title-round-won" : "title-round-lost";
            title(p, plugin.messages().plain(p, key), roundSub(m, p, team));
            if (team == winnerTeam) Sfx.play(plugin, p, "victory", 1f);
        }
        long delay = Math.max(1, plugin.getConfig().getInt("match.round-delay", 4)) * 20L;
        Bukkit.getScheduler().runTaskLater(plugin, () -> startNextRound(m), delay);
    }

    /** Deja la arena, los jugadores y los bots como al principio y arranca la cuenta atrás de la nueva ronda. */
    private void startNextRound(Match m) {
        if (m.state != Match.State.ROUND_END || !matches.contains(m)) return;
        try {
            m.round++;
            restoreArena(m);
            m.cageBackup.clear();
            m.cageTeam.clear();
            m.opened.clear();
            for (List<Block> layer : m.cageLayers) layer.clear();
            m.hits.clear();
            m.pops.clear();
            m.lastDamager.clear();
            m.alive.clear();
            int radius = Math.max(1, Math.min(2, plugin.getConfig().getInt("match.cage.radius", 1)));

            for (Map.Entry<UUID, Location> en : m.humanSpawn.entrySet()) {
                UUID id = en.getKey();
                Player p = Bukkit.getPlayer(id);
                if (p == null || !m.saved.containsKey(id)) continue; // ya salió de la partida
                int team = m.teamOf(id);
                m.spectators.remove(id);
                m.alive.add(id);
                if (!plugin.gates().has(m.arena, team) && !isShared(m)) buildCage(m, en.getValue(), team, radius);
                prepare(p, m.kit, m.mode);
                sendToArena(m, p, en.getValue());
            }
            for (Match.BotSlot s : m.botSlots) {
                removeBot(m, s);
                if (!plugin.gates().has(m.arena, s.team) && !isShared(m)) buildCage(m, s.spawn, s.team, radius);
                spawnBot(m, s);
            }
            m.countdown = Math.max(1, plugin.getConfig().getInt("match.round-countdown", 3));
            m.state = Match.State.COUNTDOWN;
            readyHint(m);
        } catch (RuntimeException ex) {
            plugin.getLogger().severe("Error al preparar la ronda " + m.round + " de " + m.id + ": " + ex);
            plugin.logs().log("ERROR preparando ronda " + m.round + ": " + ex);
            end(m, -1);
        }
    }

    /** ¿Queda alguien (humano presente o bot de la partida) en este equipo? */
    private boolean teamPresent(Match m, int team) {
        for (UUID u : m.teams.get(team)) if (m.saved.containsKey(u) || m.bots.containsKey(u)) return true;
        for (Match.BotSlot s : m.botSlots) if (s.team == team) return true;
        return false;
    }

    public void forceEnd(Match m) { end(m, -1); }

    private void end(Match m, int winnerTeam) {
        if (m.state == Match.State.ENDING) return;
        boolean wasRunning = m.fought; // hubo combate (al menos una ronda empezó)
        m.state = Match.State.ENDING;
        int secs = wasRunning ? (int) ((System.currentTimeMillis() - m.matchStartMillis) / 1000) : 0;
        if (wasRunning && !m.training) plugin.progression().finish(m, winnerTeam, secs);

        // marcador final a pantalla completa ("3-2") y debajo "Gana: <ganador>"
        Component finalMain = null;
        String finalWinners = null;
        if (m.multiRound() && wasRunning && winnerTeam >= 0) {
            finalMain = Component.text(m.scoreOf(winnerTeam) + "-" + m.bestOtherScore(winnerTeam),
                    net.kyori.adventure.text.format.NamedTextColor.WHITE, net.kyori.adventure.text.format.TextDecoration.BOLD);
            finalWinners = winnerNames(m, winnerTeam);
        }

        for (UUID u : m.involved()) {
            Player p = Bukkit.getPlayer(u);
            int team = m.teamOf(u);
            if (p == null || team < 0) continue;
            Component finalSub = finalWinners == null ? null
                    : Component.text(plugin.lang().tr(p, "Gana: "), net.kyori.adventure.text.format.NamedTextColor.GRAY)
                    .append(Component.text(finalWinners, net.kyori.adventure.text.format.NamedTextColor.GOLD,
                            net.kyori.adventure.text.format.TextDecoration.BOLD));
            if (m.training) {
                title(p, plugin.messages().plain(p, "title-draw"), Component.empty());
                if (m.tracker != null && wasRunning) for (String line : m.tracker.summary()) p.sendMessage(mm.deserialize(plugin.lang().tr(p, line)));
            } else if (winnerTeam < 0) {
                title(p, plugin.messages().plain(p, "title-draw"), Component.empty());
            } else if (team == winnerTeam) {
                if (finalMain != null) title(p, finalMain, finalSub);
                else title(p, plugin.messages().plain(p, "title-victory"), botSub(m, p, true));
                Sfx.play(plugin, p, "victory", 1f);
                PlayerData d = plugin.data().cached(u);
                plugin.rewards().playEffect(p, d == null ? "" : d.effect);
            } else if (m.multiRound()) {
                if (finalMain != null) title(p, finalMain, finalSub);
                else title(p, plugin.messages().plain(p, "title-defeat"), botSub(m, p, false));
            }
            if (m.multiRound() && wasRunning) {
                p.sendMessage(plugin.messages().get(p, "rounds-final", "you", String.valueOf(m.scoreOf(team)),
                        "opp", String.valueOf(m.bestOtherScore(team))));
            }
        }
        if (wasRunning && m.botMatch && !m.training) sendBotSummary(m, winnerTeam);
        plugin.logs().log("Partida " + m.id.toString().substring(0, 8) + " terminada (" + m.mode.id + ") ganador equipo "
                + winnerTeam + ", " + secs + "s");
        long delay = Math.max(1, plugin.getConfig().getInt("match.end-delay", 5)) * 20L;
        if (wasRunning && EndMenu.applies(m.mode)) {
            plugin.endMenu().show(m);
            delay = 600L; // 30 s para elegir Repetir o Salir; después sale solo
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> cleanup(m), delay);
    }

    /** Nombres del equipo ganador (jugadores y bots), separados por comas. */
    private String winnerNames(Match m, int team) {
        Set<String> names = new LinkedHashSet<>();
        for (UUID u : m.teams.get(team)) {
            String n = m.names.get(u);
            if (n != null) names.add(n);
        }
        for (Match.BotSlot s : m.botSlots) if (s.team == team) names.add(s.spec.name());
        return String.join(", ", names);
    }

    /** Cierra ya una partida terminada (botones Repetir / Salir). */
    public void finishNow(Match m) {
        if (m.state == Match.State.ENDING) cleanup(m);
    }

    private void cleanup(Match m) {
        if (!matches.remove(m)) return;
        if (m.task != null) m.task.cancel();
        restoreArena(m);
        m.cageBackup.clear();
        if (m.tracker != null && m.tracker.aimTarget != null) {
            unregisterAim(m.tracker.aimTarget.getUniqueId());
            m.tracker.aimTarget.remove();
        }
        for (UUID b : new ArrayList<>(m.bots.keySet())) {
            byPlayer.remove(b);
            plugin.bots().destroy(b);
        }
        m.bots.clear();
        for (UUID id : new ArrayList<>(m.saved.keySet())) restorePlayer(m, id);
        m.arena.release(); // la arena sigue disponible para otros combates (y se queda limpia si era el último)
        if (m.arena.inUse() == 0) {
            flushPending(m.arena);
            m.arena.originals.clear();
            if (!isSharedArena(m.arena)) sweepVolatile(m.arena);
            recoveryDirty = true;
        }
    }

    /** Limpieza de arena: jaulas, bloques colocados/destruidos, entidades y objetos sueltos. Se usa entre rondas y al terminar. */
    private void restoreArena(Match m) {
        for (Map.Entry<Block, BlockData> e : new ArrayList<>(m.cageBackup.entrySet())) {
            e.getKey().setBlockData(e.getValue(), false);
        }
        boolean others = othersIn(m);
        // cada combate repara lo suyo al terminar (ronda o partida), sin tocar lo que otro combate aún tiene en la arena
        List<Player> viewers = new ArrayList<>();
        if (others) {
            for (Match o : matches) if (o != m && o.arena == m.arena) viewers.addAll(players(o));
        }
        // el agua/lava no se propaga mientras se repara (si no, volvería a ensuciar lo ya limpio)
        if (!others) m.arena.restoringUntil = System.currentTimeMillis() + 3000L;
        final Map<Block, BlockData> touched = new LinkedHashMap<>();
        for (Map.Entry<Block, BlockData> e : new ArrayList<>(m.changes.entrySet())) {
            Block b = e.getKey();
            if (others && ownedByOther(m, b)) continue; // lo repara el otro combate con el original verdadero
            b.setBlockData(e.getValue(), false);
            touched.put(b, e.getValue());
            m.arena.originals.remove(b);
            for (Player vp : viewers) vp.sendBlockChange(b.getLocation(), b.getBlockData());
        }
        if (!others) flushPending(m.arena);
        m.changes.clear();
        recoveryDirty = true;
        if (!others) plugin.gates().close(m.arena);
        for (Entity e : m.entities) {
            crystalOwners.remove(e.getUniqueId());
            if (e.isValid()) e.remove();
        }
        m.entities.clear();
        if (!others) {
            purgeLeftovers(m);
            sweepVolatile(m.arena);
            resweep(m.arena, touched);
        }
    }

    /** ¿Algún combate en marcha (no terminado) con jugadores usa esta arena? */
    private boolean isSharedArena(Arena a) {
        for (Match o : matches) {
            if (o.arena == a && o.state != Match.State.ENDING && hasLivePlayers(o)) return true;
        }
        return false;
    }

    /** ¿Algún combate de esta arena tiene ese bloque como suyo (bloque colocado o pared de jaula)? */
    private boolean claimed(Arena a, Block b) {
        for (Match o : matches) {
            if (o.arena == a && o.state != Match.State.ENDING && (o.changes.containsKey(b) || o.cageBackup.containsKey(b))) return true;
        }
        return false;
    }

    /**
     * Segunda y tercera pasada de limpieza: si algo (un tick de agua pendiente, otro plugin...) volvió a cambiar un
     * bloque ya reparado, se deja otra vez como estaba. Se salta lo que ya use un combate nuevo.
     */
    private void resweep(Arena a, Map<Block, BlockData> touched) {
        if (touched.isEmpty()) return;
        for (long delay : new long[]{2L, 20L, 60L}) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (isSharedArena(a)) return;
                for (Map.Entry<Block, BlockData> e : touched.entrySet()) {
                    Block b = e.getKey();
                    if (b.getBlockData().equals(e.getValue()) || claimed(a, b)) continue;
                    b.setBlockData(e.getValue(), false);
                }
            }, delay);
        }
    }

    /**
     * Quita de la zona de la arena los restos sueltos que no son suyos: telarañas, fuego y agua/lava que fluye
     * (match.sweep en config.yml). Solo se llama con la arena libre.
     */
    private void sweepVolatile(Arena a) {
        if (!plugin.getConfig().getBoolean("match.sweep.enabled", true)) return;
        if (!a.ready()) return;
        World w = a.spawn1.getWorld();
        int r = Math.max(8, plugin.getConfig().getInt("match.sweep.radius", 30));
        String liquids = plugin.getConfig().getString("match.sweep.liquids", "flowing").toLowerCase(Locale.ROOT);
        Set<Material> mats = new HashSet<>();
        List<String> names = plugin.getConfig().getStringList("match.sweep.materials");
        if (names.isEmpty()) names = List.of("COBWEB", "FIRE", "SOUL_FIRE");
        for (String n : names) {
            Material mt = Material.matchMaterial(n);
            if (mt != null) mats.add(mt);
        }
        int minX = (int) Math.floor(Math.min(a.spawn1.getX(), a.spawn2.getX())) - r;
        int maxX = (int) Math.floor(Math.max(a.spawn1.getX(), a.spawn2.getX())) + r;
        int minZ = (int) Math.floor(Math.min(a.spawn1.getZ(), a.spawn2.getZ())) - r;
        int maxZ = (int) Math.floor(Math.max(a.spawn1.getZ(), a.spawn2.getZ())) + r;
        int minY = Math.max(w.getMinHeight(), (int) Math.floor(Math.min(a.spawn1.getY(), a.spawn2.getY())) - 8);
        int maxY = Math.min(w.getMaxHeight() - 1, (int) Math.floor(Math.max(a.spawn1.getY(), a.spawn2.getY())) + 40);
        int removed = 0;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                if (!w.isChunkLoaded(cx, cz)) continue;
                ChunkSnapshot snap = w.getChunkAt(cx, cz).getChunkSnapshot(false, false, false);
                for (int lx = 0; lx < 16; lx++) {
                    int x = (cx << 4) + lx;
                    if (x < minX || x > maxX) continue;
                    for (int lz = 0; lz < 16; lz++) {
                        int z = (cz << 4) + lz;
                        if (z < minZ || z > maxZ) continue;
                        for (int y = minY; y <= maxY; y++) {
                            Material t = snap.getBlockType(lx, y, lz);
                            boolean liquid = t == Material.WATER || t == Material.LAVA;
                            if (!liquid && !mats.contains(t)) continue;
                            Block b = w.getBlockAt(x, y, z);
                            if (claimed(a, b)) continue;
                            if (liquid) {
                                if (liquids.equals("off")) continue;
                                boolean source = b.getBlockData() instanceof Levelled lv && lv.getLevel() == 0;
                                if (source && !liquids.equals("all")) continue;
                                b.setType(Material.AIR, true); // con física: lo que quede huérfano se seca solo
                            } else {
                                b.setType(Material.AIR, false);
                            }
                            removed++;
                        }
                    }
                }
            }
        }
        if (removed > 0) plugin.logs().log("Arena " + a.name + ": " + removed + " restos sueltos eliminados");
    }

    /** ¿Se está reparando una arena cerca de aquí? (el agua/lava no debe propagarse) */
    public boolean restoring(Location l) {
        long now = System.currentTimeMillis();
        double r = plugin.getConfig().getDouble("match.arena-radius", 60);
        for (Arena a : plugin.arenas().all()) {
            if (a.restoringUntil <= now || !a.ready() || l.getWorld() == null || !l.getWorld().equals(a.spawn1.getWorld())) continue;
            if (Math.min(a.spawn1.distanceSquared(l), a.spawn2.distanceSquared(l)) <= r * r) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ recuperación tras un cierre inesperado

    private volatile boolean recoveryDirty;

    private File recoveryFile() { return new File(plugin.getDataFolder(), "arena-recovery.yml"); }

    /** Al arrancar repara lo que dejó un cierre/caída del servidor, y a partir de ahí guarda los originales cada 2 s. */
    public void startRecovery() {
        Bukkit.getScheduler().runTask(plugin, this::recoverFromDisk);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> saveRecovery(false), 40L, 40L);
    }

    private void recoverFromDisk() {
        File f = recoveryFile();
        if (!f.exists()) return;
        int n = 0;
        for (String line : YamlConfiguration.loadConfiguration(f).getStringList("blocks")) {
            String[] p = line.split(";", 5);
            if (p.length < 5) continue;
            World w = Bukkit.getWorld(p[0]);
            if (w == null) continue;
            try {
                w.getBlockAt(Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]))
                        .setBlockData(Bukkit.createBlockData(p[4]), false);
                n++;
            } catch (IllegalArgumentException ex) {
                // línea dañada: se ignora
            }
        }
        f.delete();
        if (n > 0) plugin.getLogger().info("Arenas reparadas tras un cierre inesperado: " + n + " bloques");
    }

    public void saveRecovery(boolean force) {
        if (!recoveryDirty && !force) return;
        recoveryDirty = false;
        List<String> lines = new ArrayList<>();
        for (Arena a : plugin.arenas().all()) {
            Map<Block, BlockData> all = new LinkedHashMap<>(a.pendingChanges);
            all.putAll(a.originals);
            for (Map.Entry<Block, BlockData> e : all.entrySet()) {
                Block b = e.getKey();
                lines.add(b.getWorld().getName() + ";" + b.getX() + ";" + b.getY() + ";" + b.getZ() + ";" + e.getValue().getAsString());
            }
        }
        File f = recoveryFile();
        if (lines.isEmpty()) { f.delete(); return; }
        YamlConfiguration y = new YamlConfiguration();
        y.set("blocks", lines);
        try {
            plugin.getDataFolder().mkdirs();
            y.save(f);
        } catch (IOException ex) {
            plugin.getLogger().warning("No se pudo guardar arena-recovery.yml: " + ex.getMessage());
        }
    }

    /** ¿Hay otro combate (distinto de m) usando la misma arena? */
    private boolean othersIn(Match m) { return isShared(m); }

    /** ¿Hay otro combate en curso (no terminado) usando la misma arena que m? */
    public boolean isShared(Match m) {
        for (Match o : matches) {
            if (o != m && o.arena == m.arena && o.state != Match.State.ENDING && hasLivePlayers(o)) return true;
        }
        return false;
    }

    /** ¿Queda algún jugador conectado que de verdad esté en este combate? (si no, es un combate fantasma) */
    private boolean hasLivePlayers(Match o) {
        for (UUID id : o.saved.keySet()) {
            if (o.teamOf(id) >= 0 && byPlayer.get(id) == o && Bukkit.getPlayer(id) != null) return true;
        }
        return false;
    }

    /** Cierra un combate fantasma sin tocar a jugadores que ya pasaron a otro combate. */
    private void reap(Match m) {
        m.saved.keySet().removeIf(id -> byPlayer.get(id) != m);
        plugin.logs().log("Partida " + m.id.toString().substring(0, 8) + " sin jugadores: se cierra");
        m.state = Match.State.ENDING;
        cleanup(m);
    }

    /**
     * Un jugador hizo click en su valla / jaula: se abre solo la de su equipo y puede salir. La de los demás sigue
     * cerrada hasta que hagan click ellos o termine la cuenta atrás. Cuando todos los humanos están listos empieza la pelea.
     */
    public void ready(Match m, Player p) {
        if (m.state != Match.State.COUNTDOWN || !m.alive.contains(p.getUniqueId())) return;
        if (!m.ready.add(p.getUniqueId())) return;
        openTeam(m, m.teamOf(p.getUniqueId()));
        int humans = 0, ok = 0;
        for (UUID u : m.alive) {
            if (m.bots.containsKey(u)) continue;
            humans++;
            if (m.ready.contains(u)) ok++;
        }
        if (humans > 1 && ok < humans) {
            broadcast(m, "player-ready", "player", p.getName());
            return;
        }
        open(m);
    }

    /** Aviso al empezar la cuenta atrás: se puede abrir antes haciendo click en la valla. */
    private void readyHint(Match m) {
        if (isShared(m)) return; // sin valla/jaula propia no se puede abrir antes
        m.ready.clear();
        for (Player p : players(m)) {
            if (m.alive.contains(p.getUniqueId())) plugin.messages().send(p, "click-ready");
        }
    }

    /** Revierte los bloques que dejaron combates ya terminados en una arena compartida. */
    private void flushPending(Arena a) {
        if (a.pendingChanges.isEmpty()) return;
        for (Map.Entry<Block, BlockData> e : new ArrayList<>(a.pendingChanges.entrySet())) {
            e.getKey().setBlockData(e.getValue(), false);
        }
        a.pendingChanges.clear();
    }

    /** Arena compartida: los combates no se empujan entre sí (aunque aparezcan en el mismo sitio). */
    private void isolateArena(Arena a) {
        for (Match o : matches) {
            if (o.arena != a) continue;
            for (UUID u : o.involved()) {
                Player p = Bukkit.getPlayer(u);
                if (p != null) p.setCollidable(false);
            }
            for (UUID b : o.bots.keySet()) {
                if (Bukkit.getEntity(b) instanceof LivingEntity le) le.setCollidable(false);
            }
        }
    }

    private void restorePlayer(Match m, UUID id) {
        PlayerState s = m.saved.remove(id);
        byPlayer.remove(id, m);
        m.alive.remove(id);
        m.spectators.remove(id);
        Player p = Bukkit.getPlayer(id);
        if (p != null) {
            if (m.bar != null) p.hideBossBar(m.bar);
            BossBar sb = shownBar.remove(id);
            if (sb != null) p.hideBossBar(sb);
            if (s != null) {
                s.restore(p, plugin.lobby());
                p.setCollidable(true);
                refreshVisibility(p);
            }
        }
        if (s != null) stateFile(id).delete();
    }

    /** Salir (voluntario o por desconexión). Devuelve true si estaba en una partida. */
    public boolean leave(Player p) {
        UUID id = p.getUniqueId();
        Match m = byPlayer.get(id);
        if (m == null) return false;
        boolean wasAlive = m.alive.contains(id);
        int team = m.teamOf(id);
        boolean quitsRounds = m.multiRound() && m.fought && team >= 0 && m.state != Match.State.ENDING;
        if ((wasAlive && m.state == Match.State.RUNNING && !m.training) || quitsRounds) {
            plugin.progression().forfeit(m, id, (int) ((System.currentTimeMillis() - m.matchStartMillis) / 1000));
        }
        restorePlayer(m, id);
        if (wasAlive && m.state != Match.State.ENDING) {
            broadcast(m, "player-left", "player", p.getName());
        }
        if (m.multiRound() && team >= 0 && m.state != Match.State.ENDING && !teamPresent(m, team)) {
            int winner = -1; // abandono de todo un equipo: gana el otro
            for (int t = 0; t < m.teams.size(); t++) if (t != team && teamPresent(m, t)) { winner = t; break; }
            end(m, winner);
        } else if (wasAlive && m.state != Match.State.ENDING) {
            checkEnd(m);
        }
        // si se fue con /practice leave o se desconectó en la pantalla final, se libera la arena
        if (m.state == Match.State.ENDING && EndMenu.applies(m.mode) && m.saved.isEmpty()) cleanup(m);
        return true;
    }

    public void addSpectator(Player p, Match m) {
        UUID id = p.getUniqueId();
        PlayerState st = PlayerState.capture(p);
        m.saved.put(id, st);
        persistState(id, st);
        byPlayer.put(id, m);
        m.spectators.add(id);
        p.getInventory().clear();
        p.setGameMode(GameMode.SPECTATOR);
        p.teleport(m.arena.spectatorSpawn());
        if (m.bar != null) showBar(p, m);
        refreshVisibility(p);
    }

    public void shutdown() {
        for (Match m : new ArrayList<>(matches)) cleanup(m);
        saveRecovery(true);
    }

    // ------------------------------------------------------------------ utilidades

    /** Registra el bloque original para revertirlo al terminar la partida. */
    public void recordChange(Match m, Block b, BlockData original) {
        // el "original" real es el primero que se registró en la arena, aunque otro combate ya la hubiera tocado
        BlockData truth = m.arena.originals.computeIfAbsent(b, k -> original);
        m.changes.putIfAbsent(b, truth);
        recoveryDirty = true;
        if (isShared(m)) {
            m.hideQueue.add(b);
            if (!m.hideScheduled) {
                m.hideScheduled = true;
                Bukkit.getScheduler().runTask(plugin, () -> hideFromOthers(m));
            }
        }
    }

    /** Arena compartida: los jugadores de los demás combates siguen viendo el bloque original (no ven lo de este combate). */
    private void hideFromOthers(Match m) {
        m.hideScheduled = false;
        List<Block> blocks = new ArrayList<>(m.hideQueue);
        m.hideQueue.clear();
        if (!matches.contains(m)) return;
        for (Match o : matches) {
            if (o == m || o.arena != m.arena) continue;
            for (Player op : players(o)) {
                for (Block b : blocks) {
                    BlockData orig = m.changes.get(b);
                    if (orig == null || o.changes.containsKey(b) || o.cageBackup.containsKey(b)) continue;
                    op.sendBlockChange(b.getLocation(), orig);
                }
            }
        }
    }

    /** ¿Este bloque pertenece a otro combate de la misma arena (bloque colocado/roto o jaula suya)? */
    public boolean ownedByOther(Match m, Block b) {
        for (Match o : matches) {
            if (o == m || o.arena != m.arena || o.state == Match.State.ENDING) continue;
            if (o.changes.containsKey(b) || o.cageBackup.containsKey(b)) return true;
        }
        return false;
    }

    /** Cristales del End: quién los puso (para atribuir las bajas). */
    public void registerCrystal(UUID crystal, UUID owner) { crystalOwners.put(crystal, owner); }

    public UUID crystalOwner(UUID crystal) { return crystalOwners.get(crystal); }

    /** Las telarañas colocadas desaparecen solas pasados unos segundos (y siempre al terminar la partida). */
    public void scheduleWebRemoval(Match m, Block b) {
        long ticks = Math.max(20L, plugin.getConfig().getInt("match.web-seconds", 10) * 20L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (b.getType() == Material.COBWEB && m.changes.containsKey(b)) {
                b.setBlockData(m.changes.remove(b), false);
                if (!ownedByOther(m, b)) m.arena.originals.remove(b);
                recoveryDirty = true;
            }
        }, ticks);
    }

    /** Elimina objetos sueltos, bloques cayendo, cristales y proyectiles que hayan quedado en la arena. */
    private void purgeLeftovers(Match m) {
        Location a = m.arena.spawn1, b = m.arena.spawn2;
        if (a.getWorld() == null) return;
        Location c = new Location(a.getWorld(), (a.getX() + b.getX()) / 2, (a.getY() + b.getY()) / 2, (a.getZ() + b.getZ()) / 2);
        double r = plugin.getConfig().getDouble("match.cleanup-radius", 40);
        for (Entity en : a.getWorld().getNearbyEntities(c, r, r, r)) {
            if (en instanceof org.bukkit.entity.Item || en instanceof org.bukkit.entity.ExperienceOrb
                    || en instanceof org.bukkit.entity.FallingBlock || en instanceof org.bukkit.entity.TNTPrimed
                    || en instanceof org.bukkit.entity.EnderCrystal || en instanceof org.bukkit.entity.Projectile
                    || en instanceof org.bukkit.entity.AreaEffectCloud) {
                crystalOwners.remove(en.getUniqueId());
                en.remove();
            }
        }
    }

    /** Partida cuya arena está cerca de esta ubicación (para registrar cambios y entidades). */
    public Match matchNear(Location l) {
        double r = plugin.getConfig().getDouble("match.arena-radius", 60);
        Match best = null;
        double bd = Double.MAX_VALUE;
        for (Match m : matches) {
            Location a = m.arena.spawn1;
            if (a.getWorld() == null || !a.getWorld().equals(l.getWorld())) continue;
            double d = Math.min(a.distanceSquared(l), m.arena.spawn2.distanceSquared(l));
            if (d <= r * r && d < bd) { bd = d; best = m; }
        }
        return best;
    }

    /** Cada jugador solo ve a los de su mismo contexto (misma partida, o todos en el lobby). */
    public void refreshVisibility(Player p) {
        Match pm = byPlayer.get(p.getUniqueId());
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.equals(p)) continue;
            Match om = byPlayer.get(o.getUniqueId());
            if (pm == om && (pm != null || java.util.Objects.equals(DimensionManager.of(p), DimensionManager.of(o)))) {
                p.showPlayer(plugin, o);
                o.showPlayer(plugin, p);
            } else {
                p.hidePlayer(plugin, o);
                o.hidePlayer(plugin, p);
            }
        }
        // bots, proyectiles, cristales, objetivos...: solo los de su propio combate
        for (Match m2 : matches) {
            for (Entity e : entitiesOf(m2)) setSeen(p, e, pm == null || pm == m2);
        }
    }

    /** Aísla una entidad de un combate: la ven sus participantes (y quien no esté en ningún combate), nadie más. */
    public void sync(Match m, Entity e) {
        if (e == null || matches.size() < 2) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            Match pm = byPlayer.get(p.getUniqueId());
            setSeen(p, e, pm == null || pm == m);
        }
    }

    private void setSeen(Player p, Entity e, boolean seen) {
        if (e == null || !e.isValid() || e.equals(p)) return;
        if (seen) p.showEntity(plugin, e); else p.hideEntity(plugin, e);
    }

    private List<Entity> entitiesOf(Match m) {
        List<Entity> l = new ArrayList<>(m.entities);
        for (UUID b : m.bots.keySet()) {
            Entity be = Bukkit.getEntity(b);
            if (be != null) l.add(be);
        }
        if (m.tracker != null && m.tracker.aimTarget != null) l.add(m.tracker.aimTarget);
        return l;
    }

    public List<Player> players(Match m) {
        List<Player> l = new ArrayList<>();
        for (UUID u : m.involved()) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) l.add(p);
        }
        return l;
    }

    private void broadcast(Match m, String key, String... kv) {
        for (Player p : players(m)) plugin.messages().send(p, key, kv);
    }
}
