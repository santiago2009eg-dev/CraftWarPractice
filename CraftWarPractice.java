package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;

public final class CraftWarPractice extends JavaPlugin {

    private LogService logs;
    private Messages messages;
    private ModeManager modes;
    private ArenaManager arenas;
    private RankService ranking;
    private Rewards rewards;
    private DataManager data;
    private Progression progression;
    private LeaderboardService leaderboard;
    private MatchManager matches;
    private QueueManager queue;
    private PartyManager parties;
    private BotManager bots;
    private TrainingService training;
    private HudService hud;
    private DimensionManager dimensions;
    private GateManager gates;
    private CageZoneManager cageZones;
    private ArenaCopier copier;
    private ScoreboardService scoreboards;
    private MapManager maps;
    private BowService bow;
    private EndMenu endMenu;
    private Lang lang;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String f : new String[]{"modes.yml", "bots.yml", "rewards.yml", "messages.yml", "messages_en.yml", "lang-en.yml"}) {
            if (!new File(getDataFolder(), f).exists()) saveResource(f, false);
        }
        logs = new LogService(this);
        lang = new Lang(this);
        lang.load(); // si falla, solo se pierde la traducción; el plugin sigue
        messages = new Messages(this);
        messages.load();
        modes = new ModeManager(this);
        modes.load();
        dimensions = new DimensionManager(this);
        dimensions.loadAll();
        arenas = new ArenaManager(this);
        arenas.load();
        ensureLobbyArena();
        gates = new GateManager(this);
        gates.load();
        cageZones = new CageZoneManager(this);
        cageZones.load();
        copier = new ArenaCopier(this);
        maps = new MapManager(this);
        maps.load();
        bow = new BowService(this);
        ranking = new RankService(this);
        ranking.load();
        rewards = new Rewards(this);
        rewards.load();
        data = new DataManager(this);
        progression = new Progression(this);
        leaderboard = new LeaderboardService(this);
        matches = new MatchManager(this);
        queue = new QueueManager(this);
        parties = new PartyManager(this);
        bots = new BotManager(this);
        training = new TrainingService(this);
        hud = new HudService(this);

        getServer().getPluginManager().registerEvents(new MatchListener(this), this);
        getServer().getPluginManager().registerEvents(new MenuListener(), this);
        getServer().getPluginManager().registerEvents(dimensions, this);
        getServer().getPluginManager().registerEvents(bow, this);
        LobbyItems lobbyItems = new LobbyItems(this);
        getServer().getPluginManager().registerEvents(lobbyItems, this);
        lobbyItems.start();
        scoreboards = new ScoreboardService(this);
        getServer().getPluginManager().registerEvents(scoreboards, this);
        scoreboards.start();
        bow.start();
        AimBlocksService aimBlocks = new AimBlocksService(this);
        getServer().getPluginManager().registerEvents(aimBlocks, this);
        aimBlocks.start();
        endMenu = new EndMenu(this);
        getServer().getPluginManager().registerEvents(endMenu, this);
        PracticeCommand cmd = new PracticeCommand(this);
        getCommand("practice").setExecutor(cmd);
        getCommand("practice").setTabCompleter(cmd);

        matches.startRecovery(); // repara arenas que quedaron sucias por un cierre inesperado
        queue.start();
        parties.start();
        bots.start();
        training.start();
        hud.start();
        leaderboard.start();
        ranking.startTask();

        for (Player p : Bukkit.getOnlinePlayers()) {
            data.get(p);
            matches.recover(p);
            matches.refreshVisibility(p);
        }
        logs.log("CraftWarPractice habilitado");
        getLogger().info("CraftWarPractice habilitado: " + modes.all().size() + " modalidades, " + arenas.all().size()
                + " arenas, bots " + (bots.available() ? "ACTIVOS (" + bots.providerName() + ")" : "DESACTIVADOS (necesita Paper 1.21.9+ o Citizens)"));
    }

    @Override
    public void onDisable() {
        if (scoreboards != null) scoreboards.stop();
        if (queue != null) queue.stop();
        if (matches != null) matches.shutdown();
        if (bots != null) bots.stop();
        if (gates != null) gates.shutdown();
        if (arenas != null) arenas.save();
        if (data != null) data.shutdown();
        if (logs != null) logs.close();
    }

    public void reload() {
        reloadConfig();
        lang.load();
        messages.load();
        modes.load();
        dimensions.loadAll();
        arenas.load();
        ensureLobbyArena();
        maps.load();
        ranking.load();
        rewards.load();
        bots.load();
    }

    private File lobbyFile() { return new File(getDataFolder(), "lobby.yml"); }

    private volatile String lobbyWorldName;

    /** Nombre de la arena que hace de lobby: aquí aparecen los jugadores y solo aquí tienen los menús del inventario. */
    public static final String LOBBY_ARENA = "lobby";

    /** true si el mundo es la dimensión de la arena "lobby". */
    public boolean isLobbyArenaWorld(org.bukkit.World w) {
        return w != null && w.getName().equals(DimensionManager.worldName(LOBBY_ARENA));
    }

    /** Crea la arena "lobby" (y su dimensión) si todavía no existe. */
    public void ensureLobbyArena() {
        if (arenas.get(LOBBY_ARENA) != null) return;
        org.bukkit.World w = dimensions.load(LOBBY_ARENA);
        if (w == null) {
            getLogger().warning("No se pudo crear la dimensión de la arena \"" + LOBBY_ARENA + "\"");
            return;
        }
        DimensionManager.prepareSpawn(w);
        arenas.create(LOBBY_ARENA);
        getLogger().info("Arena \"" + LOBBY_ARENA + "\" creada: es el lobby (/practice arena setspawn " + LOBBY_ARENA + " 1 para su spawn)");
    }

    /** true si el mundo (dimensión) es el lobby: la arena "lobby" o el mundo donde se hizo /practice setlobby. */
    public boolean isLobbyWorld(org.bukkit.World w) {
        if (w == null) return false;
        if (isLobbyArenaWorld(w)) return true;
        String n = lobbyWorldName;
        if (n == null) {
            Location l = lobby();
            n = (l != null && l.getWorld() != null) ? l.getWorld().getName() : "";
            lobbyWorldName = n;
        }
        return n.equals(w.getName());
    }

    public Location lobby() {
        Arena la = arenas != null ? arenas.get(LOBBY_ARENA) : null;
        org.bukkit.World lw = la != null ? Bukkit.getWorld(DimensionManager.worldName(LOBBY_ARENA)) : null;
        if (lw != null) { // los jugadores aparecen en la arena "lobby"
            Location s = la.spawn1 != null && la.spawn1.getWorld() != null ? la.spawn1 : DimensionManager.spawnOf(lw);
            return s.clone();
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(lobbyFile());
        return LocUtil.read(y.getConfigurationSection("lobby"));
    }

    public void setLobby(Location l) {
        YamlConfiguration y = new YamlConfiguration();
        LocUtil.write(y.createSection("lobby"), l);
        lobbyWorldName = (l != null && l.getWorld() != null) ? l.getWorld().getName() : "";
        try {
            getDataFolder().mkdirs();
            y.save(lobbyFile());
        } catch (IOException e) {
            getLogger().severe("No se pudo guardar lobby.yml: " + e.getMessage());
        }
    }

    public LogService logs() { return logs; }
    public Messages messages() { return messages; }
    public Lang lang() { return lang; }
    public ModeManager modes() { return modes; }
    public ArenaManager arenas() { return arenas; }
    public RankService ranking() { return ranking; }
    public Rewards rewards() { return rewards; }
    public DataManager data() { return data; }
    public Progression progression() { return progression; }
    public LeaderboardService leaderboard() { return leaderboard; }
    public MatchManager matches() { return matches; }
    public QueueManager queue() { return queue; }
    public PartyManager parties() { return parties; }
    public BotManager bots() { return bots; }
    public TrainingService training() { return training; }
    public HudService hud() { return hud; }
    public DimensionManager dimensions() { return dimensions; }
    public GateManager gates() { return gates; }
    public ArenaCopier copier() { return copier; }
    public CageZoneManager cageZones() { return cageZones; }
    public MapManager maps() { return maps; }
    public BowService bow() { return bow; }
    public EndMenu endMenu() { return endMenu; }
}
