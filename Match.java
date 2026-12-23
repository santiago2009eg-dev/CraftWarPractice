package com.craftwar.practice;

import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

public final class Match {
    public enum State { COUNTDOWN, RUNNING, ROUND_END, ENDING }

    /** Posición inicial de un bot: se vuelve a crear en cada ronda. */
    public static final class BotSlot {
        public final int team;
        public final BotSpec spec;
        public final Location spawn;
        public UUID id;
        public BotSlot(int team, BotSpec spec, Location spawn) { this.team = team; this.spec = spec; this.spawn = spawn; }
    }

    public final UUID id = UUID.randomUUID();
    public final Mode mode;
    public final Arena arena;
    public final boolean ranked;
    public final boolean training;
    public final List<Set<UUID>> teams = new ArrayList<>();
    public final Set<UUID> alive = new HashSet<>();
    public final Set<UUID> spectators = new HashSet<>();
    public final Set<UUID> settled = new HashSet<>();
    public final Set<UUID> ready = new HashSet<>();
    public final Set<Integer> opened = new HashSet<>();            // equipos cuya valla/jaula ya está abierta
    public final Map<Block, Integer> cageTeam = new HashMap<>();   // bloque de jaula -> equipo   // humanos que ya hicieron click en la valla (cuenta atrás)
    public final Map<UUID, PlayerState> saved = new HashMap<>();
    public final Map<UUID, BotController> bots = new HashMap<>();
    public final Map<UUID, String> names = new HashMap<>();
    public final Map<UUID, Integer> hits = new HashMap<>();
    public final Map<UUID, Integer> pops = new HashMap<>();   // tótems que ha gastado cada combatiente en la ronda
    public final Map<UUID, Integer> kills = new HashMap<>();
    public final Map<UUID, Integer> botKills = new HashMap<>();
    public final Map<UUID, UUID> lastDamager = new HashMap<>();
    public final Map<Block, BlockData> cageBackup = new LinkedHashMap<>();
    public final List<List<Block>> cageLayers = new ArrayList<>();
    public final Map<Block, BlockData> changes = new LinkedHashMap<>();
    public final Set<Entity> entities = new HashSet<>();
    public final Set<Block> hideQueue = new HashSet<>();   // arena compartida: bloques por ocultar a otros combates
    public boolean hideScheduled;
    // rondas
    public final Map<UUID, Location> humanSpawn = new HashMap<>();
    public final List<BotSlot> botSlots = new ArrayList<>();
    public final Map<Integer, Integer> score = new HashMap<>();   // equipo -> rondas ganadas
    public KitGenerator.Kit kit;
    public int round = 1;
    public boolean fought;          // ya empezó la primera ronda (cuenta como partida jugada)
    public long matchStartMillis;   // inicio de la primera ronda

    public volatile State state = State.COUNTDOWN;
    public int countdown;
    public int maxBotLevel = 1;
    public boolean botMatch;
    public String botName = "";
    public long startMillis;
    public BukkitTask task;
    public TechniqueTracker tracker;
    public BossBar bar;

    public Match(Mode mode, Arena arena, boolean ranked, int cageHeight) {
        this.mode = mode;
        this.arena = arena;
        this.ranked = ranked && mode.ranked;
        this.training = mode.training;
        for (int i = 0; i < Math.max(1, cageHeight); i++) cageLayers.add(new ArrayList<>());
    }

    public int teamOf(UUID id) {
        for (int i = 0; i < teams.size(); i++) if (teams.get(i).contains(id)) return i;
        return -1;
    }

    public boolean isBot(UUID id) { return bots.containsKey(id); }

    public boolean multiRound() { return !training && mode.rounds > 1; }

    public int scoreOf(int team) { return score.getOrDefault(team, 0); }

    /** Mayor puntuación entre los demás equipos. */
    public int bestOtherScore(int team) {
        int best = 0;
        for (int t = 0; t < teams.size(); t++) if (t != team) best = Math.max(best, scoreOf(t));
        return best;
    }

    /** Humanos presentes en la partida (jugando o espectando). */
    public Set<UUID> involved() {
        Set<UUID> all = new HashSet<>(saved.keySet());
        all.addAll(spectators);
        return all;
    }
}
