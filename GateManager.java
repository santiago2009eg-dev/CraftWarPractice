package com.craftwar.practice;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.BlockVector;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Vallas (rejas) que suben al terminar la cuenta regresiva. Se guardan en gates.yml.
 * La subida es fluida: los bloques se sustituyen por entidades BlockDisplay que el cliente
 * interpola de forma continua (sin saltos de bloque en bloque) y al final se colocan los bloques reales.
 */
public final class GateManager {
    private static final int MAX_VOLUME = 4000;

    private record Gate(String world, int lift, Map<BlockVector, String> blocks, Set<BlockVector> free) {}

    private final CraftWarPractice plugin;
    private final Map<String, Gate> gates = new LinkedHashMap<>();
    /** Animación en curso: tareas programadas y entidades que se están moviendo. */
    private record Active(List<BukkitTask> tasks, List<BlockDisplay> displays) {}

    private final Map<String, Active> running = new HashMap<>();
    /** Vallas que están arriba (o subiendo): subir una valla que ya está arriba la hacía "cerrarse y volver a subir". */
    private final Set<String> raised = new HashSet<>();
    private final Map<UUID, Location> pos1 = new HashMap<>();

    public GateManager(CraftWarPractice plugin) { this.plugin = plugin; }

    private static String key(String arena, int n) { return arena.toLowerCase(Locale.ROOT) + ":" + n; }

    private File file() { return new File(plugin.getDataFolder(), "gates.yml"); }

    private static boolean isGate(Material m) {
        return Tag.FENCES.isTagged(m) || Tag.FENCE_GATES.isTagged(m) || m == Material.IRON_BARS;
    }

    /** ¿Este bloque forma parte de una valla (cerrada) de la arena? */
    public boolean isGateBlock(Arena a, Block b, int team) {
        Gate g = gates.get(key(a.name, team + 1));
        return g != null && g.world().equals(b.getWorld().getName())
                && g.blocks().containsKey(new BlockVector(b.getX(), b.getY(), b.getZ()));
    }

    /** ¿El jugador apunta (con margen) a su propia valla cerrada? Las vallas y barras son finas y el rayo suele pasar por el hueco. */
    public boolean aimingAt(Arena a, int team, Player p) {
        Gate g = gates.get(key(a.name, team + 1));
        if (g == null || !g.world().equals(p.getWorld().getName())) return false;
        Location eye = p.getEyeLocation();
        org.bukkit.util.Vector dir = eye.getDirection().normalize();
        for (BlockVector v : g.blocks().keySet()) {
            double dx = v.getBlockX() + 0.5 - eye.getX(), dy = v.getBlockY() + 0.5 - eye.getY(), dz = v.getBlockZ() + 0.5 - eye.getZ();
            double t = dx * dir.getX() + dy * dir.getY() + dz * dir.getZ();
            if (t < 0 || t > 5) continue;
            double px = dx - dir.getX() * t, py = dy - dir.getY() * t, pz = dz - dir.getZ() * t;
            if (px * px + py * py + pz * pz <= 0.8 * 0.8) return true;
        }
        return false;
    }

    public boolean has(Arena a, int team) { return gates.containsKey(key(a.name, team + 1)); }

    /** Ticks que necesita la valla para quedar del todo arriba (animación + colocación final). Nada debe cerrarla antes. */
    public int openTicks() { return raiseTicks() + 5; }

    private static BoundingBox cell(BlockVector v) {
        return new BoundingBox(v.getBlockX(), v.getBlockY(), v.getBlockZ(), v.getBlockX() + 1, v.getBlockY() + 1, v.getBlockZ() + 1);
    }

    /** Centro de la valla (cerrada) del equipo, o null si no hay valla. */
    public org.bukkit.util.Vector center(Arena a, int team) {
        Gate g = gates.get(key(a.name, team + 1));
        if (g == null || g.blocks().isEmpty()) return null;
        double x = 0, y = 0, z = 0;
        for (BlockVector v : g.blocks().keySet()) { x += v.getBlockX() + 0.5; y += v.getBlockY(); z += v.getBlockZ() + 0.5; }
        int n = g.blocks().size();
        return new org.bukkit.util.Vector(x / n, y / n, z / n);
    }

    /**
     * Dirección (±X o ±Z, unitaria) en la que se sale por la valla: la valla es un plano fino, su lado delgado es el
     * eje de salida y el spawn queda detrás. Null si no hay valla.
     */
    public org.bukkit.util.Vector outward(Arena a, int team, Location spawn) {
        Gate g = gates.get(key(a.name, team + 1));
        if (g == null || g.blocks().isEmpty()) return null;
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockVector v : g.blocks().keySet()) {
            minX = Math.min(minX, v.getBlockX()); maxX = Math.max(maxX, v.getBlockX());
            minZ = Math.min(minZ, v.getBlockZ()); maxZ = Math.max(maxZ, v.getBlockZ());
        }
        org.bukkit.util.Vector c = center(a, team);
        double dx = c.getX() - spawn.getX(), dz = c.getZ() - spawn.getZ();
        int ex = maxX - minX + 1, ez = maxZ - minZ + 1;
        boolean alongX = ex < ez || (ex == ez && Math.abs(dx) >= Math.abs(dz)); // eje fino = eje de salida
        double d = alongX ? dx : dz;
        double sign = d >= 0 ? 1 : -1;
        return alongX ? new org.bukkit.util.Vector(sign, 0, 0) : new org.bukkit.util.Vector(0, 0, sign);
    }

    /**
     * Cuánto ha cruzado la entidad el plano de la valla hacia fuera (bloques; negativo = aún detrás de ella).
     * NaN si no se puede calcular (no hay valla).
     */
    public double depth(Arena a, int team, Location spawn, Entity e) {
        org.bukkit.util.Vector out = outward(a, team, spawn);
        if (out == null) return Double.NaN;
        org.bukkit.util.Vector c = center(a, team);
        Location l = e.getLocation();
        return (l.getX() - c.getX()) * out.getX() + (l.getZ() - c.getZ()) * out.getZ();
    }

    /** ¿La entidad toca algún hueco de la valla del equipo en su posición cerrada? (con ella ahí no se puede cerrar) */
    public boolean touching(Arena a, int team, Entity e, double margin) {
        Gate g = gates.get(key(a.name, team + 1));
        if (g == null || !g.world().equals(e.getWorld().getName())) return false;
        BoundingBox eb = e.getBoundingBox().expand(margin);
        for (BlockVector v : g.blocks().keySet()) if (eb.overlaps(cell(v))) return true;
        return false;
    }

    /** ¿Hay alguna entidad viva tocando la valla de este equipo? Mientras sea así no se baja. */
    public boolean occupied(Arena a, int team) {
        Gate g = gates.get(key(a.name, team + 1));
        if (g == null || g.blocks().isEmpty()) return false;
        World w = Bukkit.getWorld(g.world());
        if (w == null) return false;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockVector v : g.blocks().keySet()) {
            minX = Math.min(minX, v.getBlockX()); maxX = Math.max(maxX, v.getBlockX());
            minY = Math.min(minY, v.getBlockY()); maxY = Math.max(maxY, v.getBlockY());
            minZ = Math.min(minZ, v.getBlockZ()); maxZ = Math.max(maxZ, v.getBlockZ());
        }
        BoundingBox area = new BoundingBox(minX - 1, minY - 1, minZ - 1, maxX + 2, maxY + 2, maxZ + 2);
        for (Entity e : w.getNearbyEntities(area, en -> en instanceof LivingEntity)) {
            if (touching(a, team, e, 0.1)) return true;
        }
        return false;
    }

    /**
     * Equipo de la valla en la que la entidad está metida de verdad, o -1. Se compara con la forma real del bloque
     * (una valla o un panel no ocupan todo el cubo): acercarse o apoyarse en ella no cuenta.
     */
    public int stuckTeam(Arena a, Entity e) {
        World w = e.getWorld();
        for (int team = 0; team < 2; team++) {
            Gate g = gates.get(key(a.name, team + 1));
            if (g == null || !g.world().equals(w.getName())) continue;
            for (BlockVector v : g.blocks().keySet()) {
                org.bukkit.block.Block b = w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ());
                if (isGate(b.getType()) && embedded(e, b)) return team;
            }
        }
        return -1;
    }

    /** ¿El cuerpo de la entidad se solapa con la colisión real del bloque? (tocar la cara no cuenta) */
    static boolean embedded(Entity e, org.bukkit.block.Block b) {
        BoundingBox body = e.getBoundingBox().expand(-0.05);
        for (BoundingBox part : b.getCollisionShape().getBoundingBoxes()) {
            if (body.overlaps(part.clone().shift(b.getX(), b.getY(), b.getZ()))) return true;
        }
        return false;
    }

    /** Copia las vallas de una arena a otra (mismas posiciones, en el mundo nuevo). */
    public void copy(String from, String to, String world) {
        for (int n = 1; n <= 2; n++) {
            Gate g = gates.get(key(from, n));
            if (g != null) gates.put(key(to, n), new Gate(world, g.lift, new LinkedHashMap<>(g.blocks), new HashSet<>(g.free)));
        }
        save();
    }

    public void load() {
        gates.clear();
        ConfigurationSection root = YamlConfiguration.loadConfiguration(file()).getConfigurationSection("gates");
        if (root == null) return;
        for (String k : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(k);
            if (s == null) continue;
            Map<BlockVector, String> blocks = new LinkedHashMap<>();
            for (String line : s.getStringList("blocks")) {
                String[] p = line.split(";", 2);
                blocks.put(vec(p[0]), p[1]);
            }
            Set<BlockVector> free = new HashSet<>();
            for (String line : s.getStringList("free")) free.add(vec(line));
            gates.put(k.replace('/', ':'), new Gate(s.getString("world", ""), s.getInt("lift"), blocks, free));
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<String, Gate> e : gates.entrySet()) {
            ConfigurationSection s = y.createSection("gates." + e.getKey().replace(':', '/'));
            Gate g = e.getValue();
            s.set("world", g.world);
            s.set("lift", g.lift);
            List<String> b = new ArrayList<>();
            g.blocks.forEach((v, data) -> b.add(str(v) + ";" + data));
            s.set("blocks", b);
            s.set("free", g.free.stream().map(GateManager::str).toList());
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file());
        } catch (IOException e) {
            plugin.getLogger().severe("No se pudo guardar gates.yml: " + e.getMessage());
        }
    }

    private static String str(BlockVector v) { return v.getBlockX() + "," + v.getBlockY() + "," + v.getBlockZ(); }

    private static BlockVector vec(String s) {
        String[] p = s.split(",");
        return new BlockVector(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    }

    public void command(Player p, String[] a) {
        Messages msg = plugin.messages();
        if (a.length < 5 || !(a[3].equals("1") || a[3].equals("2"))) { msg.send(p, "gate-usage"); return; }
        Arena ar = plugin.arenas().get(a[2]);
        if (ar == null) { msg.send(p, "arena-missing"); return; }
        if (ar.busy || ar.inUse() > 0) { msg.send(p, "arena-busy"); return; }
        int n = Integer.parseInt(a[3]);
        String k = key(ar.name, n);
        if (running.containsKey(k)) { msg.send(p, "arena-busy"); return; }
        switch (a[4].toLowerCase(Locale.ROOT)) {
            case "pos1", "pos2" -> {
                Block b = p.getTargetBlockExact(10);
                if (b == null) { msg.send(p, "gate-look"); return; }
                if (a[4].equalsIgnoreCase("pos1")) {
                    pos1.put(p.getUniqueId(), b.getLocation());
                    msg.send(p, "gate-pos1");
                    return;
                }
                Location first = pos1.get(p.getUniqueId());
                if (first == null || !b.getWorld().equals(first.getWorld())) { msg.send(p, "gate-need-pos1"); return; }
                Gate g = capture(first.getBlock(), b);
                if (g == null) { msg.send(p, "gate-empty"); return; }
                gates.put(k, g);
                pos1.remove(p.getUniqueId());
                save();
                msg.send(p, "gate-saved", "n", a[3], "count", String.valueOf(g.blocks.size()));
            }
            case "probar" -> {
                if (!gates.containsKey(k)) { msg.send(p, "gate-none"); return; }
                ar.busy = true; // que no empiece una partida aquí durante la prueba
                raise(k);
                Bukkit.getScheduler().runTaskLater(plugin, () -> { reset(k); ar.busy = false; },
                        raiseTicks() + 60L);
            }
            case "borrar" -> {
                if (gates.remove(k) == null) { msg.send(p, "gate-none"); return; }
                save();
                msg.send(p, "gate-deleted");
            }
            default -> msg.send(p, "gate-usage");
        }
    }

    private Gate capture(Block c1, Block c2) {
        int x1 = Math.min(c1.getX(), c2.getX()), x2 = Math.max(c1.getX(), c2.getX());
        int y1 = Math.min(c1.getY(), c2.getY()), y2 = Math.max(c1.getY(), c2.getY());
        int z1 = Math.min(c1.getZ(), c2.getZ()), z2 = Math.max(c1.getZ(), c2.getZ());
        if ((long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1) > MAX_VOLUME) return null;
        World w = c1.getWorld();
        Map<BlockVector, String> blocks = new LinkedHashMap<>();
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int x = x1; x <= x2; x++) for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) {
            Block b = w.getBlockAt(x, y, z);
            if (!isGate(b.getType())) continue;
            blocks.put(new BlockVector(x, y, z), b.getBlockData().getAsString());
            low = Math.min(low, y);
            high = Math.max(high, y);
        }
        if (blocks.isEmpty()) return null;
        int lift = high - low + 1;
        // Posiciones por donde la valla puede verse al subir; el resto se "mete" en la pared o el techo.
        Set<BlockVector> free = new HashSet<>();
        for (BlockVector v : blocks.keySet()) {
            for (int s = 1; s <= lift; s++) {
                BlockVector t = new BlockVector(v.getBlockX(), v.getBlockY() + s, v.getBlockZ());
                if (blocks.containsKey(t) || w.getBlockAt(t.getBlockX(), t.getBlockY(), t.getBlockZ()).getType().isAir()) free.add(t);
            }
        }
        return new Gate(w.getName(), lift, blocks, free);
    }

    private void frame(Gate g, World w, int step) {
        Set<BlockVector> clear = new HashSet<>(g.free);
        clear.addAll(g.blocks.keySet());
        for (BlockVector v : clear) w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ()).setType(Material.AIR, false);
        for (Map.Entry<BlockVector, String> e : g.blocks.entrySet()) {
            BlockVector t = new BlockVector(e.getKey().getBlockX(), e.getKey().getBlockY() + step, e.getKey().getBlockZ());
            if (step > 0 && !g.free.contains(t)) continue;
            BlockData data = Bukkit.createBlockData(e.getValue());
            w.getBlockAt(t.getBlockX(), t.getBlockY(), t.getBlockZ()).setBlockData(data, false);
        }
    }

    private int raiseTicks() { return Math.max(6, plugin.getConfig().getInt("gates.raise-ticks", 30)); }

    private void sound(World w, Location at, String key, String def, float vol, float pitch) {
        String name = plugin.getConfig().getString("gates." + key, def);
        if (name == null || name.isEmpty()) return;
        w.playSound(at, name, vol, pitch);
    }

    private void raise(String k) {
        Gate g = gates.get(k);
        if (g == null || running.containsKey(k) || raised.contains(k)) return;
        World w = Bukkit.getWorld(g.world);
        if (w == null) return;
        raised.add(k);
        final int dur = raiseTicks();

        // 1) quitar los bloques reales y poner en su lugar entidades que se pueden mover con suavidad
        List<BlockDisplay> displays = new ArrayList<>();
        double cx = 0, cy = 0, cz = 0;
        for (Map.Entry<BlockVector, String> e : g.blocks.entrySet()) {
            BlockVector v = e.getKey();
            w.getBlockAt(v.getBlockX(), v.getBlockY(), v.getBlockZ()).setType(Material.AIR, false);
            cx += v.getBlockX() + 0.5;
            cy += v.getBlockY() + 0.5;
            cz += v.getBlockZ() + 0.5;
        }
        final Location center = new Location(w, cx / g.blocks.size(), cy / g.blocks.size(), cz / g.blocks.size());
        final Transformation start = new Transformation(new Vector3f(0, 0, 0), new AxisAngle4f(), new Vector3f(1, 1, 1), new AxisAngle4f());
        for (Map.Entry<BlockVector, String> e : g.blocks.entrySet()) {
            BlockVector v = e.getKey();
            BlockData data = Bukkit.createBlockData(e.getValue());
            try {
                displays.add(w.spawn(new Location(w, v.getBlockX(), v.getBlockY(), v.getBlockZ()), BlockDisplay.class, d -> {
                    d.setBlock(data);
                    d.setPersistent(false);
                    d.setGravity(false);
                    d.setInvulnerable(true);
                    d.setViewRange(2.0f);
                    d.setTransformation(start);
                    d.setInterpolationDuration(dur);
                }));
            } catch (Throwable t) {
                plugin.getLogger().warning("No se pudo crear la valla animada: " + t);
            }
        }

        List<BukkitTask> tasks = new ArrayList<>();
        Active active = new Active(tasks, displays);
        running.put(k, active);

        // 2) un par de ticks después (ya vistas por el cliente) se ordena el movimiento continuo hacia arriba
        final Transformation end = new Transformation(new Vector3f(0, g.lift, 0), new AxisAngle4f(), new Vector3f(1, 1, 1), new AxisAngle4f());
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (BlockDisplay d : displays) {
                if (!d.isValid()) continue;
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(dur);
                d.setTransformation(end);
            }
            sound(w, center, "sound-start", "block.piston.extend", 1.0f, 0.5f);
        }, 2L));

        // 3) mientras sube: sonido de mecanismo cada pocos ticks
        tasks.add(new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t += 4;
                if (t >= dur) { cancel(); return; }
                sound(w, center, "sound-move", "block.piston.extend", 0.6f, 0.5f + 0.3f * t / dur);
            }
        }.runTaskTimer(plugin, 6L, 4L));

        // 4) al terminar: bloques reales en su sitio final, se quitan las entidades y suena el golpe final
        tasks.add(Bukkit.getScheduler().runTaskLater(plugin, () -> {
            frame(g, w, g.lift);
            for (BlockDisplay d : displays) if (d.isValid()) d.remove();
            sound(w, center, "sound-end", "block.piston.contract", 1.0f, 0.6f);
            running.remove(k);
        }, dur + 3L));
    }

    private void cancelActive(Active a) {
        for (BukkitTask t : a.tasks()) t.cancel();
        for (BlockDisplay d : a.displays()) if (d.isValid()) d.remove();
    }

    private void reset(String k) {
        raised.remove(k);
        Active a = running.remove(k);
        if (a != null) cancelActive(a);
        Gate g = gates.get(k);
        if (g == null) return;
        World w = Bukkit.getWorld(g.world);
        if (w != null) frame(g, w, 0);
    }

    /** Al apagar el plugin: no dejar entidades de animación sueltas. */
    public void shutdown() {
        for (Active a : new ArrayList<>(running.values())) cancelActive(a);
        running.clear();
    }

    /** Sube solo la valla de un equipo (0 = equipo 1). */
    public void open(Arena a, int team) {
        raise(key(a.name, team + 1));
    }

    public void open(Arena a) {
        raise(key(a.name, 1));
        raise(key(a.name, 2));
    }

    /** Si la valla del equipo está arriba o subiendo, la baja de golpe. Si ya está abajo no hace nada. */
    public void ensureClosed(Arena a, int team) {
        String k = key(a.name, team + 1);
        if (raised.contains(k) || running.containsKey(k)) reset(k);
    }

    /** Baja solo la valla de un equipo (0 = equipo 1). */
    public void close(Arena a, int team) {
        reset(key(a.name, team + 1));
    }

    public void close(Arena a) {
        reset(key(a.name, 1));
        reset(key(a.name, 2));
    }

    public void remove(String arena) {
        boolean r = gates.remove(key(arena, 1)) != null;
        r |= gates.remove(key(arena, 2)) != null;
        if (r) save();
    }
}
