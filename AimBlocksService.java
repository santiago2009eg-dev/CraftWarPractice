package com.craftwar.practice;

import org.bukkit.*;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/** Puntería: el jugador está fijo y elimina bloques verdes en movimiento con doble click. */
public final class AimBlocksService implements Listener {
    private static final int COUNT = 5;
    private static final float SIZE = 0.9f;
    private static final long DOUBLE_CLICK_MS = 800;

    private static final class Target {
        ItemDisplay display;
        Vector home, center;
        double phase, speed, side, up;
        long firstClick;
    }

    private static final class Session {
        World world;
        Vector forward, right;
        long tick;
        final List<Target> targets = new ArrayList<>();
    }

    private final CraftWarPractice plugin;
    private final Map<Match, Session> sessions = new HashMap<>();
    private final Random rnd = new Random();

    public AimBlocksService(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        Collection<Match> active = plugin.matches().all();
        sessions.entrySet().removeIf(en -> {
            if (active.contains(en.getKey()) && en.getKey().state == Match.State.RUNNING) return false;
            for (Target t : en.getValue().targets) t.display.remove();
            return true;
        });
        for (Match m : active) {
            if (m.state != Match.State.RUNNING || !"punteria".equals(m.mode.technique)) continue;
            Session s = sessions.computeIfAbsent(m, this::create);
            s.tick++;
            for (Target t : s.targets) {
                double a = s.tick * t.speed + t.phase;
                t.center = t.home.clone()
                        .add(s.right.clone().multiply(t.side * Math.sin(a)))
                        .add(new Vector(0, t.up * Math.sin(a * 1.4 + 1), 0));
                Location l = t.display.getLocation();
                l.setX(t.center.getX());
                l.setY(t.center.getY());
                l.setZ(t.center.getZ());
                t.display.teleport(l);
                if (t.firstClick > 0 && System.currentTimeMillis() - t.firstClick > DOUBLE_CLICK_MS) {
                    t.firstClick = 0;
                    t.display.setGlowing(false);
                }
            }
        }
    }

    private Session create(Match m) {
        Session s = new Session();
        Location base = m.arena.spawn1;
        s.world = base.getWorld();
        double yaw = Math.toRadians(base.getYaw());
        s.forward = new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
        s.right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
        for (int i = 0; i < COUNT; i++) {
            Target t = new Target();
            place(s, base, t);
            t.center = t.home.clone();
            Location l = new Location(s.world, t.home.getX(), t.home.getY(), t.home.getZ());
            t.display = s.world.spawn(l, ItemDisplay.class, d -> {
                d.setItemStack(new ItemStack(Material.LIME_CONCRETE));
                d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                        new Vector3f(SIZE, SIZE, SIZE), new Quaternionf()));
                d.setTeleportDuration(2);
                d.setPersistent(false);
                d.setGlowColorOverride(Color.YELLOW);
            });
            m.entities.add(t.display);
            plugin.matches().sync(m, t.display); // arena compartida: solo lo ve su combate
            s.targets.add(t);
        }
        return s;
    }

    private void place(Session s, Location base, Target t) {
        t.home = base.toVector()
                .add(s.forward.clone().multiply(7 + rnd.nextDouble() * 5))
                .add(s.right.clone().multiply((rnd.nextDouble() - 0.5) * 10))
                .add(new Vector(0, 2 + rnd.nextDouble() * 3, 0));
        t.phase = rnd.nextDouble() * Math.PI * 2;
        t.speed = 0.04 + rnd.nextDouble() * 0.05;
        t.side = 1.5 + rnd.nextDouble() * 2.5;
        t.up = 0.5 + rnd.nextDouble();
        t.firstClick = 0;
    }

    @EventHandler
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player p = e.getPlayer();
        Match m = plugin.matches().get(p);
        Session s = m == null ? null : sessions.get(m);
        if (s == null || m.state != Match.State.RUNNING || !m.alive.contains(p.getUniqueId())) return;

        Location eye = p.getEyeLocation();
        Target best = null;
        double bestDist = Double.MAX_VALUE;
        double h = SIZE / 2 + 0.1; // un poco de margen por el retraso de red
        for (Target t : s.targets) {
            BoundingBox box = BoundingBox.of(t.center, h, h, h);
            RayTraceResult hit = box.rayTrace(eye.toVector(), eye.getDirection(), 40);
            if (hit == null) continue;
            double dist = hit.getHitPosition().distanceSquared(eye.toVector());
            if (dist < bestDist) { bestDist = dist; best = t; }
        }
        if (best == null) return;

        long now = System.currentTimeMillis();
        if (best.firstClick == 0 || now - best.firstClick > DOUBLE_CLICK_MS) {
            best.firstClick = now;
            best.display.setGlowing(true);
            p.playSound(p.getLocation(), "block.note_block.hat", 1f, 1.5f);
            return;
        }
        if (now - best.firstClick < 40) return; // el mismo click duplicado
        if (m.tracker != null) m.tracker.blockHit();
        s.world.spawnParticle(Particle.HAPPY_VILLAGER, best.center.getX(), best.center.getY(), best.center.getZ(), 25, 0.4, 0.4, 0.4, 0);
        p.playSound(p.getLocation(), "entity.experience_orb.pickup", 1f, 1.4f);
        best.display.setGlowing(false);
        place(s, m.arena.spawn1, best);
    }

    /** Jugador fijo en su lugar: puede girar la cámara, no desplazarse ni saltar. */
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Match m = plugin.matches().get(e.getPlayer());
        if (m == null || !"punteria".equals(m.mode.technique) || !m.alive.contains(e.getPlayer().getUniqueId())) return;
        if (m.state == Match.State.ENDING) return;
        Location from = e.getFrom(), to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ() && to.getY() <= from.getY()) return;
        e.setTo(new Location(from.getWorld(), from.getX(), Math.min(from.getY(), to.getY()), from.getZ(), to.getYaw(), to.getPitch()));
    }
}
