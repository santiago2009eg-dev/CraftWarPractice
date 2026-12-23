package com.craftwar.practice;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/** Práctica de arco: objetivos flotantes con un punto rojo al que hay que darle. */
public final class BowService implements Listener {
    public enum Level {
        NOVATO("Nivel Novato", Material.WOODEN_SWORD, "green", 12, 0.0, 0.3, 0.0, 0.040, 0.34, "Casi quietos, solo flotan. Punto grande."),
        PRINCIPIANTE("Nivel Principiante", Material.STONE_SWORD, "yellow", 15, 2.0, 0.5, 0.0, 0.045, 0.29, "Se mueven despacio de lado a lado."),
        APRENDIZ("Nivel Aprendiz", Material.IRON_SWORD, "gold", 19, 3.5, 1.2, 0.0, 0.065, 0.24, "De lado y arriba/abajo, a velocidad media."),
        MAESTRO("Nivel Maestro", Material.DIAMOND_SWORD, "red", 23, 5.0, 1.8, 1.5, 0.090, 0.20, "Rápidos, lejos y en 3 direcciones."),
        EXPERTO("Nivel Experto", Material.NETHERITE_SWORD, "dark_red", 28, 6.5, 2.4, 3.0, 0.125, 0.16, "Muy rápidos, muy lejos. Punto pequeño.");

        final String display, color, description;
        final Material icon;
        final double distance, side, up, depth, speed, radius;

        Level(String display, Material icon, String color, double distance, double side, double up,
              double depth, double speed, double radius, String description) {
            this.display = display; this.icon = icon; this.color = color; this.distance = distance;
            this.side = side; this.up = up; this.depth = depth; this.speed = speed; this.radius = radius;
            this.description = description;
        }
    }

    private static final Material[] SKINS = {Material.SKELETON_SKULL, Material.ZOMBIE_HEAD, Material.TARGET,
            Material.ZOMBIE_HEAD, Material.SKELETON_SKULL};

    private static final class Target {
        ItemDisplay body, dot;
        Vector home, center, point;
        double phase, ox, oy;
    }

    private static final class Session {
        Level level;
        World world;
        Vector forward, right;
        long tick;
        final List<Target> targets = new ArrayList<>();
        final Map<AbstractArrow, Vector> arrows = new HashMap<>();
    }

    private final CraftWarPractice plugin;
    private final Map<UUID, Level> chosen = new HashMap<>();
    private final Map<Match, Session> sessions = new HashMap<>();
    private final Random rnd = new Random();

    public BowService(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void choose(Player p, Level level) { chosen.put(p.getUniqueId(), level); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !(e.getProjectile() instanceof AbstractArrow a)) return;
        Match m = plugin.matches().get(p);
        Session s = m == null ? null : sessions.get(m);
        if (s != null) s.arrows.put(a, p.getEyeLocation().toVector());
    }

    private void tick() {
        Collection<Match> active = plugin.matches().all();
        sessions.entrySet().removeIf(en -> {
            if (active.contains(en.getKey()) && en.getKey().state == Match.State.RUNNING) return false;
            for (Target t : en.getValue().targets) { t.body.remove(); t.dot.remove(); }
            return true;
        });
        for (Match m : active) {
            if (m.state != Match.State.RUNNING || !"bow".equals(m.mode.technique)) continue;
            Player p = null;
            for (UUID u : m.alive) if ((p = Bukkit.getPlayer(u)) != null) break;
            if (p == null) continue;
            final Player player = p;
            Session s = sessions.computeIfAbsent(m, k -> create(k, player));
            update(m, s, player);
        }
    }

    private Session create(Match m, Player p) {
        Session s = new Session();
        s.level = chosen.getOrDefault(p.getUniqueId(), Level.NOVATO);
        Location base = m.arena.spawn1;
        s.world = base.getWorld();
        double yaw = Math.toRadians(base.getYaw());
        s.forward = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        s.right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
        for (int i = 0; i < SKINS.length; i++) {
            Target t = new Target();
            t.home = base.toVector()
                    .add(s.forward.clone().multiply(s.level.distance + (i % 2) * 2.5))
                    .add(s.right.clone().multiply((i - 2) * 3.0))
                    .add(new Vector(0, 3.0 + (i % 3) * 1.3, 0));
            t.center = t.home.clone();
            t.phase = rnd.nextDouble() * Math.PI * 2;
            newSpot(t);
            t.point = dotPosition(s, t);
            t.body = display(s.world, t.center, SKINS[i], SKINS[i] == Material.TARGET ? 1.2f : 2.4f, base.getYaw(), false);
            t.dot = display(s.world, t.point, Material.RED_CONCRETE, (float) (s.level.radius * 1.5), base.getYaw(), true);
            m.entities.add(t.body);
            m.entities.add(t.dot);
            plugin.matches().sync(m, t.body);
            plugin.matches().sync(m, t.dot);
            s.targets.add(t);
        }
        return s;
    }

    private ItemDisplay display(World w, Vector at, Material mat, float scale, float yaw, boolean glow) {
        Location l = new Location(w, at.getX(), at.getY(), at.getZ(), yaw + 180f, 0f);
        return w.spawn(l, ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(mat));
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                    new Vector3f(scale, scale, scale), new Quaternionf()));
            d.setTeleportDuration(2);
            d.setPersistent(false);
            d.setBrightness(new Display.Brightness(15, 15));
            if (glow) {
                d.setGlowing(true);
                d.setGlowColorOverride(Color.RED);
            }
        });
    }

    private void newSpot(Target t) {
        t.ox = (rnd.nextDouble() - 0.5) * 0.7;
        t.oy = (rnd.nextDouble() - 0.5) * 0.7;
    }

    private Vector dotPosition(Session s, Target t) {
        return t.center.clone()
                .add(s.forward.clone().multiply(-0.75))
                .add(s.right.clone().multiply(t.ox))
                .add(new Vector(0, t.oy, 0));
    }

    private void update(Match m, Session s, Player p) {
        s.tick++;
        Level lv = s.level;
        for (Target t : s.targets) {
            double a = s.tick * lv.speed + t.phase;
            t.center = t.home.clone()
                    .add(s.right.clone().multiply(lv.side * Math.sin(a)))
                    .add(new Vector(0, lv.up * Math.sin(a * 1.3 + 1), 0))
                    .add(s.forward.clone().multiply(lv.depth * Math.sin(a * 0.7 + 2)));
            t.point = dotPosition(s, t);
            move(t.body, t.center);
            move(t.dot, t.point);
        }
        Iterator<Map.Entry<AbstractArrow, Vector>> it = s.arrows.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<AbstractArrow, Vector> en = it.next();
            AbstractArrow arrow = en.getKey();
            if (!arrow.isValid()) { it.remove(); continue; }
            Vector from = en.getValue(), to = arrow.getLocation().toVector();
            Target scored = null, blocked = null;
            for (Target t : s.targets) {
                if (dist(from, to, t.point) <= lv.radius + 0.1) { scored = t; break; }
                if (blocked == null && dist(from, to, t.center) <= 0.6) blocked = t;
            }
            if (scored != null) {
                if (m.tracker != null) m.tracker.bowHit();
                s.world.spawnParticle(Particle.CRIT, scored.point.getX(), scored.point.getY(), scored.point.getZ(), 25, 0.2, 0.2, 0.2, 0.1);
                p.playSound(p.getLocation(), "entity.experience_orb.pickup", 1f, 1.4f);
                newSpot(scored);
            } else if (blocked != null || arrow.isInBlock()) {
                if (m.tracker != null) m.tracker.bowMiss();
                p.playSound(p.getLocation(), "block.note_block.bass", 0.7f, 0.8f);
            } else {
                en.setValue(to);
                continue;
            }
            arrow.remove();
            it.remove();
        }
    }

    private void move(ItemDisplay d, Vector to) {
        Location l = d.getLocation();
        l.setX(to.getX());
        l.setY(to.getY());
        l.setZ(to.getZ());
        d.teleport(l);
    }

    private double dist(Vector a, Vector b, Vector p) {
        return BowMath.distToSegment(a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ(), p.getX(), p.getY(), p.getZ());
    }
}
