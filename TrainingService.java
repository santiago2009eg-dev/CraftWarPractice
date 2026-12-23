package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Slime;

import java.util.Random;
import java.util.UUID;

/** Métricas por tick de las modalidades de entrenamiento y objetivos de Aim Training. */
public final class TrainingService {
    private final CraftWarPractice plugin;
    private final Random rnd = new Random();

    public TrainingService(CraftWarPractice plugin) { this.plugin = plugin; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void onStart(Match m) {
        // los objetivos de aim se generan en el primer tick de la partida
    }

    private void tick() {
        for (Match m : plugin.matches().all()) {
            if (m.tracker == null || m.state != Match.State.RUNNING) continue;
            Player human = null;
            Entity botEntity = null;
            for (UUID u : m.alive) {
                if (m.bots.containsKey(u)) botEntity = Bukkit.getEntity(u);
                else if (human == null) human = Bukkit.getPlayer(u);
            }
            if (human == null) continue;
            boolean aim = "aim".equals(m.mode.technique);
            if (aim) {
                Entity t = m.tracker.aimTarget;
                if (t == null || !t.isValid()) spawnTarget(m, human);
                m.tracker.tick(human, m.tracker.aimTarget);
            } else {
                m.tracker.tick(human, botEntity);
            }
        }
    }

    private void spawnTarget(Match m, Player p) {
        Location c = m.arena.spawn1.clone();
        Location loc;
        int tries = 0;
        do {
            loc = c.clone().add((rnd.nextDouble() - 0.5) * 14, 1 + rnd.nextDouble() * 2.5, (rnd.nextDouble() - 0.5) * 14);
            tries++;
        } while (loc.distanceSquared(p.getLocation()) < 16 && tries < 10);
        Slime s = loc.getWorld().spawn(loc, Slime.class, sl -> {
            sl.setSize(2);
            sl.setAI(false);
            sl.setGravity(false);
            sl.setSilent(true);
            sl.setCollidable(false);
            sl.setRemoveWhenFarAway(false);
            sl.setPersistent(false);
        });
        m.tracker.aimTarget = s;
        plugin.matches().registerAim(s.getUniqueId(), m);
        plugin.matches().sync(m, s);
    }

    public void aimHit(Match m, Player p) {
        Entity t = m.tracker.aimTarget;
        if (t != null) {
            plugin.matches().unregisterAim(t.getUniqueId());
            t.getWorld().spawnParticle(org.bukkit.Particle.CRIT, t.getLocation().add(0, 0.5, 0), 20, 0.3, 0.3, 0.3, 0.1);
            t.remove();
            m.tracker.aimTarget = null;
        }
        m.tracker.aimHit();
        p.playSound(p.getLocation(), "entity.experience_orb.pickup", 1f, 1.4f);
    }
}
