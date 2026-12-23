package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.*;

/**
 * Perfiles, nombres, motores de bots y ciclo de IA.
 * Motores, en orden: Mannequin (Paper 1.21.9+, modelo de jugador) → Citizens (si está instalado)
 * → cuerpo de mob (funciona siempre). Si uno falla al crear un bot, se prueba el siguiente.
 */
public final class BotManager {
    private final CraftWarPractice plugin;
    private final Map<Integer, BotProfile> profiles = new LinkedHashMap<>();
    private final Map<String, Personality> names = new LinkedHashMap<>();
    private final Map<String, String> skins = new HashMap<>();
    private static final String[] DEFAULT_SKINS = {"steve", "alex", "ari", "efe", "kai", "makena", "noor", "sunny", "zuri"};
    private volatile boolean spawning;
    private final Random rnd = new Random();
    private final List<BotProvider> chain = new ArrayList<>();
    private final Map<UUID, BotProvider> owner = new HashMap<>();
    private BukkitTask task;

    public BotManager(CraftWarPractice plugin) {
        this.plugin = plugin;
        load();
        String pref = plugin.getConfig().getString("bots.provider", "auto").toLowerCase();
        boolean auto = pref.equals("auto");
        if (auto || pref.equals("mannequin")) addIfPresent(tryMannequin());
        if (auto || pref.equals("citizens")) addIfPresent(tryCitizens());
        // El cuerpo de mob (zombi) NO es un jugador: solo se usa si se activa a propósito.
        if (pref.equals("mob") || (auto && plugin.getConfig().getBoolean("bots.allow-mob-fallback", false))) {
            chain.add(new MobBodyHook());
        }
        if (chain.isEmpty()) {
            plugin.getLogger().warning("Bots con apariencia de jugador DESACTIVADOS: este servidor necesita Paper 1.21.9+ "
                    + "(entidad Mannequin) o el plugin Citizens instalado.");
        }
    }

    private void addIfPresent(BotProvider p) {
        if (p != null) chain.add(p);
    }

    private BotProvider tryMannequin() {
        try {
            Class.forName("org.bukkit.entity.Mannequin");
            return new MannequinHook(plugin.getConfig().getBoolean("bots.default-skins", true));
        } catch (Throwable t) {
            return null;
        }
    }

    private BotProvider tryCitizens() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Citizens")) return null;
        try {
            return new CitizensHook();
        } catch (Throwable t) {
            plugin.getLogger().warning("Citizens detectado pero no se pudo inicializar: " + t);
            return null;
        }
    }

    public void load() {
        File f = new File(plugin.getDataFolder(), "bots.yml");
        if (!f.exists()) plugin.saveResource("bots.yml", false);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        profiles.clear();
        ConfigurationSection lv = y.getConfigurationSection("levels");
        if (lv != null) {
            for (String k : lv.getKeys(false)) {
                try {
                    int level = Integer.parseInt(k);
                    ConfigurationSection s = lv.getConfigurationSection(k);
                    if (s != null) profiles.put(level, new BotProfile(level, s));
                } catch (NumberFormatException ignored) { }
            }
        }
        names.clear();
        skins.clear();
        ConfigurationSection ns = y.getConfigurationSection("names");
        if (ns != null) {
            for (String n : ns.getKeys(false)) {
                ConfigurationSection sec = ns.getConfigurationSection(n);
                if (sec != null) {
                    names.put(n, Personality.parse(sec.getString("style", "AGGRESSIVE")));
                    String sk = sec.getString("skin", "");
                    if (sk != null && !sk.isBlank()) skins.put(n, sk.trim());
                } else {
                    names.put(n, Personality.parse(ns.getString(n, "AGGRESSIVE")));
                }
            }
        }
        if (names.isEmpty()) names.put("AlexPvP", Personality.AGGRESSIVE);
    }

    public boolean available() { return !chain.isEmpty(); }

    public String providerName() {
        if (chain.isEmpty()) return "ninguno";
        StringBuilder sb = new StringBuilder();
        for (BotProvider p : chain) {
            if (sb.length() > 0) sb.append(" → ");
            sb.append(p.name());
        }
        return sb.toString();
    }

    public void start() {
        if (chain.isEmpty()) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickAll, 1L, 1L);
    }

    public void stop() {
        if (task != null) task.cancel();
        for (BotProvider p : chain) p.destroyAll();
        owner.clear();
    }

    public BotProfile profile(int level) {
        BotProfile p = profiles.get(level);
        return p != null ? p : profiles.values().iterator().next();
    }

    public Collection<BotProfile> profiles() { return profiles.values(); }

    public int randomLevel() { return 1 + rnd.nextInt(Math.max(1, profiles.size())); }

    public int craftwarLevel() { return plugin.getConfig().getInt("bots.craftwarbot-level", plugin.getConfig().getInt("bots.squackbot-level", 3)); }

    public BotSpec randomSpec(int level, Set<String> used) {
        List<String> pool = new ArrayList<>(names.keySet());
        pool.removeAll(used);
        if (pool.isEmpty()) pool = new ArrayList<>(names.keySet());
        String n = pool.get(rnd.nextInt(pool.size()));
        used.add(n);
        return new BotSpec(n, level, names.get(n), skinFor(n));
    }

    private String skinFor(String name) {
        String s = skins.get(name);
        if (s != null) return s;
        return DEFAULT_SKINS[Math.abs(name.hashCode()) % DEFAULT_SKINS.length];
    }

    /** True mientras se crea un bot (permite saltarse protecciones de spawn de otros plugins). */
    public boolean isSpawning() { return spawning; }

    public BotSpec craftwarSpec() {
        return new BotSpec("CraftWarBot", craftwarLevel(), Personality.SPACER,
                plugin.getConfig().getString("bots.craftwarbot-skin", plugin.getConfig().getString("bots.squackbot-skin", "steve")));
    }

    public LivingEntity spawn(BotSpec spec, Location loc) {
        String skin = plugin.getConfig().getBoolean("bots.use-skins", true) ? spec.skin() : null;
        for (BotProvider p : chain) {
            LivingEntity e;
            spawning = true;
            try {
                e = p.spawn(spec.name(), loc, skin);
            } finally {
                spawning = false;
            }
            if (e != null) {
                owner.put(e.getUniqueId(), p);
                return e;
            }
            plugin.getLogger().warning("El motor de bots '" + p.name() + "' no pudo crear a " + spec.name() + "; probando el siguiente.");
        }
        return null;
    }

    public void equip(LivingEntity bot, ItemStack[] armor, ItemStack hand) {
        BotProvider p = owner.get(bot.getUniqueId());
        if (p != null) p.equip(bot.getUniqueId(), armor, hand);
    }

    public void face(LivingEntity bot, Location target) {
        BotProvider p = owner.get(bot.getUniqueId());
        if (p != null) p.face(bot.getUniqueId(), target);
    }

    public void move(LivingEntity bot, double vx, double vy, double vz) {
        BotProvider p = owner.get(bot.getUniqueId());
        if (p != null) p.move(bot.getUniqueId(), vx, vy, vz);
    }

    public void destroy(UUID id) {
        BotProvider p = owner.remove(id);
        if (p != null) p.destroy(id);
    }

    public void onHurt(Match m, UUID botId) {
        BotController c = m.bots.get(botId);
        if (c != null) c.onHurt();
    }

    private void tickAll() {
        for (Match m : plugin.matches().all()) {
            if (m.state != Match.State.RUNNING) continue;
            for (BotController c : new ArrayList<>(m.bots.values())) {
                try {
                    c.tick();
                } catch (Exception ex) {
                    plugin.logs().log("ERROR IA bot: " + ex);
                }
            }
        }
    }
}
