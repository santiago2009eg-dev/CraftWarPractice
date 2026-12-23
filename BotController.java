package com.craftwar.practice;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.WindCharge;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * IA de un bot. Simula a un jugador: percepción retrasada (tiempo de reacción), imprecisión,
 * errores, cambios de estrategia, strafe, w-tap, control de knockback y adaptación al rival.
 * Usa lo que tenga en su kit: manzanas, pociones, tótems, enderpearls, telarañas y, en
 * Crystal PvP, obsidiana + cristales. Siempre con las mismas limitaciones que un humano
 * (alcance ≤ 3, cooldown de ataque, cantidades limitadas por el kit).
 */
public final class BotController {
    private final CraftWarPractice plugin;
    private final Match match;
    private final LivingEntity self;
    private final BotSpec spec;
    private final BotProfile prof;
    private final Random rnd = new Random();
    private final boolean passive;

    private ItemStack weapon;
    private int healPots, gapples, pearls, crystals, obsidian, webs, totems, arrows, tnt;
    private boolean hasBow, drawing;
    private long bowReady, tntReady;
    private final Map<PotionEffectType, PotionEffect> buffs = new LinkedHashMap<>();
    private boolean started;
    private boolean sprinting;

    // Mace PvP (solo si el kit trae mazo): mazo + cargas de viento + elytras + escudo
    private ItemStack maceBreach, maceWind, elytra, shield, chestplate;
    private int windCharges;
    private boolean maceKit;
    private int maceStage;                    // 0 en el suelo, 1 en el aire (ascenso / planeo / caída)
    private long windReady, launchTick, smashReady, shieldReady, shieldUntil, shieldRaisedTick;
    private double fallFromY;
    private boolean gliding, shieldUp;

    private long tick;
    private long noControlUntil, reengageUntil, retreatUntil, wtapUntil, busyUntil, pauseUntil;
    private long nextStrafeChange, nextReactionRoll;
    private long nextAttackMs, lastHitMs;
    private long pearlReady, webReady, crystalReady, crystalAt;
    private int strafeDir = 1;
    private int reactionTicks = 5;
    private boolean jumpAfterHurt;
    private final Location[] ring = new Location[40];
    private int ringPos, ringCount;
    private double prevDist = -1, pressure;
    private long lastAdaptTick;

    // máquina de estados del combo de cristales: 0 libre, 1 obsidiana puesta, 2 cristal puesto
    private int crystalStage;
    private Block crystalAbove;
    private int anchors, glowstone, anchorStage;
    private Block anchorBlock;
    private long anchorReady, anchorAt;
    private EnderCrystal crystal;

    public BotController(CraftWarPractice plugin, Match match, LivingEntity self, BotSpec spec, BotProfile prof, boolean passive) {
        this.plugin = plugin;
        this.match = match;
        this.self = self;
        this.spec = spec;
        this.prof = prof;
        this.passive = passive;
    }

    public UUID id() { return self.getUniqueId(); }
    public BotSpec spec() { return spec; }

    /** Toma del kit el arma principal y todo lo que el bot podrá usar (cantidades limitadas). */
    public void loadKit(KitGenerator.Kit kit) {
        List<ItemStack> all = new ArrayList<>();
        for (ItemStack it : kit.inventory()) if (it != null) all.add(it);
        if (kit.offhand() != null) all.add(kit.offhand());
        for (ItemStack it : all) {
            Material t = it.getType();
            if (weapon == null && Weapons.isWeapon(t)) weapon = it.clone();
            switch (t) {
                case GOLDEN_APPLE, ENCHANTED_GOLDEN_APPLE -> gapples += it.getAmount();
                case ENDER_PEARL -> pearls += it.getAmount();
                case END_CRYSTAL -> crystals += it.getAmount();
                case OBSIDIAN -> obsidian += it.getAmount();
                case RESPAWN_ANCHOR -> anchors += it.getAmount();
                case GLOWSTONE -> glowstone += it.getAmount();
                case COBWEB -> webs += it.getAmount();
                case TOTEM_OF_UNDYING -> totems += it.getAmount();
                case BOW -> hasBow = true;
                case ARROW, SPECTRAL_ARROW -> arrows += it.getAmount();
                case TNT -> tnt += it.getAmount();
                case SPLASH_POTION, POTION -> readPotion(it);
                case MACE -> {
                    if (it.getEnchantmentLevel(Enchantment.WIND_BURST) > 0) { if (maceWind == null) maceWind = it.clone(); }
                    else if (maceBreach == null) maceBreach = it.clone();
                }
                case WIND_CHARGE -> windCharges += it.getAmount();
                case ELYTRA -> { if (elytra == null) elytra = it.clone(); }
                case SHIELD -> { if (shield == null) shield = it.clone(); }
                default -> { }
            }
        }
        if (weapon == null && !all.isEmpty()) weapon = all.get(0).clone();
        maceKit = maceWind != null || maceBreach != null;
        if (maceKit) { // con mazo: el arma principal es el mazo y se guarda la pechera para volver a ponérsela tras planear
            weapon = maceWind != null ? maceWind.clone() : maceBreach.clone();
            if (kit.armor() != null && kit.armor().length > 2 && kit.armor()[2] != null) chestplate = kit.armor()[2].clone();
        } else { // el escudo, las elytras y las cargas de viento solo se usan en la modalidad de mazo
            shield = null;
            elytra = null;
            windCharges = 0;
        }
    }

    private void readPotion(ItemStack it) {
        if (!(it.getItemMeta() instanceof PotionMeta pm)) return;
        PotionType pt = pm.getBasePotionType();
        if (pt == null) return;
        String k = pt.getKey().getKey();
        int amp = k.startsWith("strong") ? 1 : 0;
        int dur = k.startsWith("long") ? 9600 : 3600;
        if (k.contains("healing")) {
            healPots += it.getAmount();
        } else if (k.contains("strength")) {
            buffs.putIfAbsent(PotionEffectType.STRENGTH, new PotionEffect(PotionEffectType.STRENGTH, dur, amp));
        } else if (k.contains("swiftness")) {
            buffs.putIfAbsent(PotionEffectType.SPEED, new PotionEffect(PotionEffectType.SPEED, dur, amp));
        } else if (k.contains("fire_resistance")) {
            buffs.putIfAbsent(PotionEffectType.FIRE_RESISTANCE, new PotionEffect(PotionEffectType.FIRE_RESISTANCE, dur, 0));
        } else if (k.contains("regeneration")) {
            buffs.putIfAbsent(PotionEffectType.REGENERATION, new PotionEffect(PotionEffectType.REGENERATION, 900, amp));
        }
    }

    public ItemStack weapon() { return weapon; }

    public void onHurt() {
        noControlUntil = tick + (rnd.nextDouble() < prof.kbControl ? 3 : 9);
        if (rnd.nextDouble() < prof.kbControl) {
            reengageUntil = noControlUntil + 6;
            jumpAfterHurt = true;
        }
    }

    public void tick() {
        if (!self.isValid() || self.isDead()) return;
        tick++;
        double voidLimit = Math.min(match.arena.spawn1.getY(), match.arena.spawn2.getY()) - match.mode.voidOffset;
        if (self.getLocation().getY() < voidLimit) {
            plugin.matches().eliminate(match, self, null);
            return;
        }
        LivingEntity target = nearestEnemy();
        if (target == null) return;
        if (!started) {
            started = true;
            start();
        }

        Location me = self.getLocation();
        // --- percepción retrasada ---
        ring[ringPos] = target.getLocation().clone();
        ringPos = (ringPos + 1) % ring.length;
        ringCount = Math.min(ringCount + 1, ring.length);
        if (tick >= nextReactionRoll) {
            reactionTicks = (int) Math.max(1, range(prof.reactionMs) / 50.0);
            nextReactionRoll = tick + 40 + rnd.nextInt(60);
        }
        Location seen = perceived();
        double dx = seen.getX() - me.getX(), dz = seen.getZ() - me.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double real = me.getWorld().equals(target.getWorld()) ? me.distance(target.getLocation()) : 99;

        aim(seen, me);
        adapt(dist);

        if (!passive) {
            maybeTotem();
            maybeHeal();
            if (crystals > 0 && anchorStage == 0) crystalTick(target, real);
            if ((anchors > 0 || anchorStage > 0) && crystalStage == 0) anchorTick(target, real);
            maybePearl(target, real);
            maybeWeb(target, real);
            maybeBow(target, real);
            maybeTnt(target, real);
        }

        boolean inAir = maceKit && !passive && maceTick(target, real, dx, dz, dist);

        // --- movimiento ---
        if (!inAir && tick >= noControlUntil) move(dx, dz, dist);

        // --- ataque ---
        if (!inAir && !shieldUp && !passive && tick >= busyUntil && real <= prof.reach && dist <= prof.reach + 0.8) attack(target);
    }

    /** Al empezar la pelea: se bebe las pociones de mejora y se equipa el tótem. */
    private void start() {
        for (PotionEffect pe : buffs.values()) self.addPotionEffect(pe);
        if (!buffs.isEmpty()) self.getWorld().playSound(self.getLocation(), "entity.generic.drink", 1f, 1f);
        equipTotem();
    }

    // ------------------------------------------------------------------ percepción / puntería

    private Location perceived() {
        int idx = ringPos - 1 - Math.min(reactionTicks, Math.max(0, ringCount - 1));
        idx = ((idx % ring.length) + ring.length) % ring.length;
        Location l = ring[idx];
        return l != null ? l : self.getLocation();
    }

    private void aim(Location seen, Location me) {
        Vector dir = seen.toVector().add(new Vector(0, 1.0, 0)).subtract(me.toVector().add(new Vector(0, 1.6, 0)));
        if (dir.lengthSquared() < 1e-4) return;
        Location look = me.clone();
        look.setDirection(dir);
        double noise = (1.0 - prof.accuracy) * 6.0;
        look.setYaw((float) (look.getYaw() + rnd.nextGaussian() * noise));
        look.setPitch((float) (look.getPitch() + rnd.nextGaussian() * noise * 0.5));
        Location lookAt = me.clone().add(0, 1.6, 0).add(look.getDirection().multiply(5));
        plugin.bots().face(self, lookAt);
    }

    private void adapt(double dist) {
        if (prof.adapt <= 0 || tick - lastAdaptTick < 10) return;
        if (prevDist >= 0) {
            double closing = (prevDist - dist) / 10.0; // bloques/tick que el rival se acerca
            pressure = pressure * 0.7 + closing * 0.3;
        }
        prevDist = dist;
        lastAdaptTick = tick;
    }

    // ------------------------------------------------------------------ movimiento

    private void move(double dx, double dz, double dist) {
        double pref = spec.personality().preferredDistance;
        if ((crystals > 0 && obsidian > 0) || (anchors > 0 && glowstone > 0)) pref = Math.max(pref, 3.6); // en Crystal PvP mantiene la distancia
        if (prof.adapt > 0) pref += prof.adapt * Math.max(-1, Math.min(1, pressure * 6)) * 0.8;

        double fwd;
        if (passive) {
            fwd = dist > 3.4 ? 0.6 : dist < 2.2 ? -0.5 : 0;
        } else if (tick < reengageUntil) fwd = 1;
        else if (tick < retreatUntil) fwd = -1;
        else if (tick < wtapUntil) fwd = 0;
        else if (tick < pauseUntil) fwd = 0;
        else if (dist > pref + 0.5) fwd = 1;
        else if (dist < pref - 0.7) fwd = -0.7;
        else fwd = 0.25;

        if (!passive && tick >= pauseUntil && rnd.nextDouble() < prof.mistake * 0.0005) {
            pauseUntil = tick + 4 + rnd.nextInt(10); // pequeño error humano: duda un momento
        }

        if (tick >= nextStrafeChange) {
            double r = rnd.nextDouble();
            strafeDir = r < prof.strafeChance ? (rnd.nextBoolean() ? 1 : -1) : 0;
            if (passive && "tracking".equals(match.mode.technique)) {
                strafeDir = rnd.nextBoolean() ? 1 : -1;
            } else if (passive) {
                strafeDir = 0;
            }
            double ms = "tracking".equals(match.mode.technique) ? 300 + rnd.nextInt(600) : range(prof.strafeChangeMs);
            nextStrafeChange = tick + (long) Math.max(2, ms / 50.0);
        }
        double lat = dist < pref + 2.5 ? strafeDir : 0;

        double fx = dist > 0.01 ? dx / dist : 0, fz = dist > 0.01 ? dz / dist : 0;
        double px = -fz, pz = fx;
        double speed = 0.2806 * prof.speed * spec.personality().speed;
        if (dist < 0.9 && fwd > 0) fwd = 0;

        double vx = (fx * fwd + px * lat * 0.7) * speed;
        double vz = (fz * fwd + pz * lat * 0.7) * speed;
        double vy = self.getVelocity().getY();
        if (self.isOnGround()) {
            boolean jump = rnd.nextDouble() < prof.jump * (fwd > 0.5 ? 1 : 0.2);
            if (jumpAfterHurt) { jump = true; jumpAfterHurt = false; }
            if (jump) vy = 0.42;
        }
        sprinting = fwd > 0.5;
        plugin.bots().move(self, vx, vy, vz);
    }

    // ------------------------------------------------------------------ ataque

    private void attack(LivingEntity target) {
        long now = System.currentTimeMillis();
        if (now < nextAttackMs) return;
        boolean tp = match.mode.totemPop;
        double interval = 1000.0 / Math.max(1.0, range(prof.cps));
        // Totem Pop: golpes lentos, esperando siempre la carga completa
        nextAttackMs = now + (long) (tp ? Weapons.periodMs(weapon) * (1.0 + rnd.nextDouble() * 0.2)
                : interval * (0.8 + rnd.nextDouble() * 0.4));
        self.swingMainHand();
        if (rnd.nextDouble() >= (tp ? Math.max(prof.accuracy, 0.92) : prof.accuracy)) return; // fallo

        double strength = tp ? 1.0 : Math.min(1.0, (now - lastHitMs) / Weapons.periodMs(weapon));
        double dmg = Weapons.damage(weapon) * (0.2 + 0.8 * strength * strength);
        boolean crit = !self.isOnGround() && self.getFallDistance() > 0 && rnd.nextDouble() < prof.crit * 3;
        if (crit) dmg *= 1.5;
        lastHitMs = now;
        boolean sprintHit = sprinting;

        target.damage(dmg, self);

        if (sprintHit && strength > 0.9) {
            Vector kb = target.getLocation().toVector().subtract(self.getLocation().toVector()).setY(0);
            if (kb.lengthSquared() > 1e-4) {
                kb.normalize().multiply(0.3);
                target.setVelocity(target.getVelocity().add(kb).setY(Math.max(0.2, target.getVelocity().getY())));
            }
        }
        // decisiones tras golpear
        if (rnd.nextDouble() < prof.wtap) wtapUntil = tick + 3;
        else if (rnd.nextDouble() < prof.sprintReset) wtapUntil = tick + 2;
        if (rnd.nextDouble() > prof.comboChance && rnd.nextDouble() < spec.personality().retreatAfterHit + 0.15) {
            retreatUntil = tick + 5 + rnd.nextInt(6);
        }
    }

    // ------------------------------------------------------------------ tótem, curación (limitadas por el kit)

    /** Mantiene un tótem en la mano izquierda mientras le queden. */
    private void maybeTotem() {
        if ((match.mode.totemPop || tick % 5 == 0) && !shieldUp) equipTotem(); // Totem Pop: repone el tótem al instante
    }

    private void equipTotem() {
        if (totems <= 0) return;
        EntityEquipment eq = self.getEquipment();
        if (eq == null) return;
        if (eq.getItemInOffHand().getType() != Material.TOTEM_OF_UNDYING) {
            eq.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            totems--;
        }
    }

    private void maybeHeal() {
        if (tick < busyUntil || prof.healThreshold <= 0) return;
        double max = maxHealth();
        double frac = self.getHealth() / max;
        if (frac >= prof.healThreshold) return;
        if (healPots > 0 && rnd.nextDouble() < 0.4) {
            healPots--;
            busyUntil = tick + 8 + rnd.nextInt(4);
            retreatUntil = busyUntil;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!self.isValid() || self.isDead()) return;
                self.setHealth(Math.min(maxHealth(), self.getHealth() + plugin.getConfig().getDouble("bots.heal-amount", 6.0)));
                Location l = self.getLocation().add(0, 1, 0);
                self.getWorld().spawnParticle(Particle.HEART, l, 6, 0.3, 0.4, 0.3);
                self.getWorld().playSound(l, "entity.splash_potion.break", 1f, 1f);
            }, 6L);
        } else if (healPots == 0 && gapples > 0 && frac < 0.45 && rnd.nextDouble() < 0.3) {
            gapples--;
            busyUntil = tick + 32;
            retreatUntil = busyUntil;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!self.isValid() || self.isDead()) return;
                self.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
                self.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
                self.getWorld().playSound(self.getLocation(), "entity.generic.eat", 1f, 1f);
            }, 32L);
        }
    }

    // ------------------------------------------------------------------ enderpearls

    private void maybePearl(LivingEntity target, double real) {
        if (pearls <= 0 || tick < pearlReady || tick < busyUntil || tick < 20 || maceStage != 0 || shieldUp) return;
        double hpFrac = self.getHealth() / maxHealth();
        boolean gap = real > 9 && rnd.nextDouble() < 0.05 + 0.02 * prof.level;          // acortar distancia
        boolean flee = hpFrac < 0.30 && real < 6 && prof.level >= 3 && rnd.nextDouble() < 0.05; // huir
        if (!gap && !flee) return;

        Location to = target.getLocation();
        if (flee) {
            Vector away = self.getLocation().toVector().subtract(target.getLocation().toVector()).setY(0);
            if (away.lengthSquared() < 1e-4) return;
            to = self.getLocation().clone().add(away.normalize().multiply(12));
        }
        Vector v = pearlVelocity(self.getEyeLocation(), to);
        if (v == null) return;
        v.rotateAroundY(rnd.nextGaussian() * (1.0 - prof.accuracy) * 0.05);
        self.launchProjectile(EnderPearl.class, v);
        pearls--;
        pearlReady = tick + 30 + rnd.nextInt(30);
        busyUntil = tick + 6;
        hold(Material.ENDER_PEARL, 6);
        self.swingMainHand();
    }

    private Vector pearlVelocity(Location from, Location to) {
        return ballistic(from, to, 1.5, 0.03, 0.99, 3);
    }

    /** Busca la velocidad vertical con la que un proyectil (con su física real) llega al destino. */
    private Vector ballistic(Location from, Location to, double speed, double gravity, double drag, double minDist) {
        Vector h = to.toVector().subtract(from.toVector());
        double dy = h.getY();
        h.setY(0);
        double dist = h.length();
        if (dist < minDist) return null;
        h.normalize();
        double best = Double.MAX_VALUE, bestVy = 0.3;
        for (double vy = -0.4; vy <= 1.6; vy += 0.03) {
            double x = 0, y = 0, vx = speed, cy = vy * speed / 1.5;
            for (int t = 0; t < 120; t++) {
                x += vx;
                y += cy;
                vx *= drag;
                cy = cy * drag - gravity;
                if (x >= dist) {
                    double err = Math.abs(y - dy);
                    if (err < best) { best = err; bestVy = vy * speed / 1.5; }
                    break;
                }
            }
        }
        Vector v = h.multiply(speed);
        v.setY(bestVy);
        return v;
    }

    /** Velocidad aproximada del rival (bloques/tick) a partir de su historial reciente. */
    private Vector targetVelocity() {
        if (ringCount < 7) return new Vector();
        Location now = ring[((ringPos - 1) % ring.length + ring.length) % ring.length];
        Location old = ring[((ringPos - 7) % ring.length + ring.length) % ring.length];
        if (now == null || old == null) return new Vector();
        return now.toVector().subtract(old.toVector()).multiply(1.0 / 6.0);
    }

    // ------------------------------------------------------------------ arco y TNT

    private void maybeBow(LivingEntity target, double real) {
        if (!hasBow || arrows <= 0 || drawing || tick < bowReady || tick < busyUntil || tick < 20) return;
        if (real < 9 || real > 28 || !self.hasLineOfSight(target)) return;
        if (rnd.nextDouble() > 0.03 + 0.01 * prof.level) return;
        drawing = true;
        final int draw = 18 + rnd.nextInt(5); // ~1 s para cargar el arco por completo
        busyUntil = tick + draw + 2;
        hold(Material.BOW, draw);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            drawing = false;
            if (!self.isValid() || self.isDead() || match.state != Match.State.RUNNING) return;
            LivingEntity t = nearestEnemy();
            if (t == null) return;
            Location eye = self.getEyeLocation();
            double flight = Math.max(1, eye.distance(t.getLocation()) / 3.0);
            Location aimAt = t.getLocation().add(0, 1.0, 0).add(targetVelocity().multiply(flight));
            Vector v = ballistic(eye, aimAt, 3.0, 0.05, 0.99, 3);
            if (v == null) return;
            v.rotateAroundY(rnd.nextGaussian() * (1.0 - prof.accuracy) * 0.04);
            v.setY(v.getY() + rnd.nextGaussian() * (1.0 - prof.accuracy) * 0.03);
            Arrow a = self.launchProjectile(Arrow.class, v);
            a.setCritical(true);
            a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            arrows--;
            bowReady = tick + 40 + rnd.nextInt(40);
            self.swingMainHand();
            self.getWorld().playSound(self.getLocation(), "entity.arrow.shoot", 1f, 1f);
        }, draw);
    }

    private void maybeTnt(LivingEntity target, double real) {
        if (tnt <= 0 || !match.mode.build || tick < tntReady || tick < busyUntil) return;
        if (real < 5 || real > 9 || rnd.nextDouble() > 0.01 + 0.005 * prof.level) return;
        Location l = target.getLocation().add(0, 0.1, 0);
        TNTPrimed t = l.getWorld().spawn(l, TNTPrimed.class, tt -> {
            tt.setFuseTicks(40);
            tt.setSource(self);
        });
        match.entities.add(t);
        plugin.matches().sync(match, t);
        tnt--;
        tntReady = tick + 100;
        busyUntil = tick + 4;
        retreatUntil = tick + 25; // se aleja de su propia explosión
        hold(Material.TNT, 4);
        self.swingMainHand();
    }

    // ------------------------------------------------------------------ telarañas

    private void maybeWeb(LivingEntity target, double real) {
        if (webs <= 0 || tick < webReady || tick < busyUntil) return;
        if (real < 2.5 || real > 6.5) return;
        if (rnd.nextDouble() > 0.02 + 0.01 * prof.level) return;
        Block b = target.getLocation().getBlock();
        if (!b.getType().isAir()) return;
        plugin.matches().recordChange(match, b, b.getBlockData());
        b.setType(Material.COBWEB, false);
        plugin.matches().scheduleWebRemoval(match, b);
        webs--;
        webReady = tick + 60 + rnd.nextInt(60);
        busyUntil = tick + 4;
        hold(Material.COBWEB, 4);
        self.swingMainHand();
        b.getWorld().playSound(b.getLocation(), "block.cobweb.place", 1f, 1f);
    }

    // ------------------------------------------------------------------ Crystal PvP

    private int delay() {
        return (int) Math.max(1, range(prof.reactionMs) / 50.0 * 0.5);
    }

    private void crystalTick(LivingEntity target, double real) {
        if (crystalStage == 0) {
            if (tick < crystalReady || tick < busyUntil || real < 3.5 || real > 8.0 || self.getHealth() < 5) return;
            Vector dir = target.getLocation().toVector().subtract(self.getLocation().toVector()).setY(0);
            if (dir.lengthSquared() < 1e-4) return;
            dir.normalize();
            Block tb = target.getLocation().getBlock();
            // el cristal va junto al rival, por el lado contrario al bot, para que a él le llegue menos daño
            Block floor = tb.getRelative((int) Math.round(dir.getX()), -1, (int) Math.round(dir.getZ()));
            Block above = floor.getRelative(0, 1, 0);
            if (!floor.getType().isSolid()) return;
            if (!above.isPassable() || !above.getRelative(0, 1, 0).isPassable()) return;
            boolean ready = floor.getType() == Material.OBSIDIAN || floor.getType() == Material.BEDROCK;
            if (!ready) {
                if (obsidian <= 0) return;
                plugin.matches().recordChange(match, floor, floor.getBlockData());
                floor.setType(Material.OBSIDIAN, false);
                obsidian--;
                hold(Material.OBSIDIAN, 4);
                self.swingMainHand();
                floor.getWorld().playSound(floor.getLocation(), "block.stone.place", 1f, 1f);
            }
            crystalAbove = above;
            crystalStage = 1;
            crystalAt = tick + delay();
            busyUntil = tick + 3;
            return;
        }
        if (crystalStage == 1) {
            if (tick < crystalAt) return;
            if (crystals <= 0 || crystalAbove == null || !crystalAbove.isPassable()) { crystalStage = 0; return; }
            Location cl = crystalAbove.getLocation().add(0.5, 0, 0.5);
            EnderCrystal c = cl.getWorld().spawn(cl, EnderCrystal.class, cc -> cc.setShowingBottom(false));
            crystals--;
            crystal = c;
            plugin.matches().registerCrystal(c.getUniqueId(), self.getUniqueId());
            match.entities.add(c);
            plugin.matches().sync(match, c);
            hold(Material.END_CRYSTAL, 3);
            self.swingMainHand();
            crystalStage = 2;
            crystalAt = tick + delay();
            return;
        }
        if (tick < crystalAt) return;
        EnderCrystal c = crystal;
        crystalStage = 0;
        crystal = null;
        crystalReady = tick + 25 + rnd.nextInt(30);
        if (c == null || !c.isValid()) return;
        if (c.getLocation().distance(self.getLocation()) < 3.0) return; // demasiado cerca: no se daña a sí mismo
        self.swingMainHand();
        Location boom = c.getLocation();
        c.remove();
        // explota con la potencia de un cristal real (6.0); el bot figura como autor del daño
        boom.getWorld().createExplosion(boom, 6.0f, false, true, self);
    }

    // ------------------------------------------------------------------ Respawn Anchor

    /** Coloca el anchor junto al rival, lo carga con piedra luminosa y lo detona, paso a paso. */
    private void anchorTick(LivingEntity target, double real) {
        if (anchorStage == 0) {
            if (glowstone <= 0 || tick < anchorReady || tick < busyUntil || real < 3.5 || real > 6.0
                    || self.getHealth() < 8) return;
            Vector dir = target.getLocation().toVector().subtract(self.getLocation().toVector()).setY(0);
            if (dir.lengthSquared() < 1e-4) return;
            dir.normalize();
            Block spot = target.getLocation().getBlock()
                    .getRelative((int) Math.round(dir.getX()), 0, (int) Math.round(dir.getZ()));
            double maxY = Math.min(match.arena.spawn1.getY(), match.arena.spawn2.getY()) + match.mode.buildHeight;
            if (!spot.getType().isAir() || !spot.getRelative(0, -1, 0).getType().isSolid() || spot.getY() > maxY) return;
            plugin.matches().recordChange(match, spot, spot.getBlockData());
            spot.setType(Material.RESPAWN_ANCHOR, false);
            anchors--;
            anchorBlock = spot;
            hold(Material.RESPAWN_ANCHOR, 3);
            self.swingMainHand();
            spot.getWorld().playSound(spot.getLocation(), "block.stone.place", 1f, 1f);
            anchorStage = 1;
            anchorAt = tick + delay();
            busyUntil = tick + 3;
            return;
        }
        if (tick < anchorAt) return;
        if (anchorBlock == null || anchorBlock.getType() != Material.RESPAWN_ANCHOR) { anchorStage = 0; return; }
        if (anchorStage == 1) {
            if (anchorBlock.getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor ra) {
                ra.setCharges(1);
                anchorBlock.setBlockData(ra, false);
            }
            glowstone--;
            hold(Material.GLOWSTONE, 3);
            self.swingMainHand();
            anchorBlock.getWorld().playSound(anchorBlock.getLocation(), "block.respawn_anchor.charge", 1f, 1f);
            anchorStage = 2;
            anchorAt = tick + delay();
            return;
        }
        anchorStage = 0;
        anchorReady = tick + 25 + rnd.nextInt(30);
        Location boom = anchorBlock.getLocation().add(0.5, 0.5, 0.5);
        anchorBlock.setType(Material.AIR, false);
        anchorBlock = null;
        self.swingMainHand();
        boom.getWorld().createExplosion(boom, 5.0f, false, true, self); // potencia de un anchor real
    }

    // ------------------------------------------------------------------ Mace PvP

    /**
     * Combo de mazo: se lanza al aire con una carga de viento a sus pies, planea con las elytras si el rival está
     * lejos y cae sobre él con el mazo (golpe smash). Con Ráfaga de viento rebota y repite. Devuelve true mientras
     * está en el aire (entonces no camina ni ataca como en el suelo).
     */
    private boolean maceTick(LivingEntity target, double real, double dx, double dz, double dist) {
        shieldTick(target, real);
        if (maceStage == 0) {
            if (windCharges > 0 && !shieldUp && self.isOnGround() && tick > 30 && tick >= windReady
                    && tick >= busyUntil && tick >= noControlUntil && real >= 3.5 && real <= 22
                    && rnd.nextDouble() < 0.03 + 0.02 * prof.level) {
                launchWithWindCharge();
            }
            return false;
        }
        Location me = self.getLocation();
        Vector vel = self.getVelocity();
        double y = me.getY();
        boolean rising = vel.getY() > 0.05;
        if (rising || gliding) fallFromY = y;
        long air = tick - launchTick;

        if (air == 5 && self.isOnGround() && vel.getY() < 0.1) { // la carga no lo impulsó (zona protegida...): impulso de respaldo
            self.setVelocity(new Vector(0, 1.05, 0));
            return true;
        }
        if ((air > 6 && self.isOnGround()) || air > 160 || self.isInWater()) { // aterrizó
            endAirCombo();
            return false;
        }

        double above = y - target.getLocation().getY();
        if (!gliding && elytra != null && air > 8 && !rising && dist > 9 && above > 3) startGlide();
        if (gliding && (dist < 6.5 || above < 3.5)) stopGlide();

        double fx = dist > 0.01 ? dx / dist : 0, fz = dist > 0.01 ? dz / dist : 0;
        double sp = gliding ? 0.55 : 0.2806 * prof.speed * 1.25;
        if (dist < 1.0) sp = 0;
        double vy = vel.getY();
        if (gliding && vy < -0.25) vy = -0.25; // planea: cae despacio
        if (tick >= noControlUntil) plugin.bots().move(self, fx * sp, vy, fz * sp);

        double fall = fallFromY - y;
        boolean charged = System.currentTimeMillis() - lastHitMs >= 0.85 * Weapons.periodMs(weapon);
        if (!gliding && charged && tick >= smashReady && tick >= noControlUntil && vel.getY() < -0.15
                && fall >= 1.5 && real <= prof.reach) {
            smash(target, fall);
        }
        return true;
    }

    private void launchWithWindCharge() {
        // alterna entre el mazo de Ráfaga de viento (rebota) y el de Brecha (ignora armadura)
        ItemStack pick = (maceWind != null && (maceBreach == null || rnd.nextDouble() < 0.65)) ? maceWind : maceBreach;
        weapon = pick.clone();
        Location feet = self.getLocation();
        throwWindCharge(feet.clone().add(0, 0.05, 0), new Vector(0, -1, 0));
        windCharges--;
        maceStage = 1;
        launchTick = tick;
        fallFromY = feet.getY();
        busyUntil = tick + 3;
        hold(Material.WIND_CHARGE, 5);
        self.swingMainHand();
    }

    private void throwWindCharge(Location at, Vector v) {
        at.getWorld().spawn(at, WindCharge.class, c -> {
            c.setShooter(self);
            c.setVelocity(v);
        });
    }

    /** Golpe smash: el daño crece con la altura de caída (Densidad suma más; Brecha ignora parte de la armadura). */
    private void smash(LivingEntity target, double fall) {
        long now = System.currentTimeMillis();
        smashReady = tick + 10;
        self.swingMainHand();
        if (rnd.nextDouble() >= prof.accuracy) return; // falla el golpe
        int density = weapon.getEnchantmentLevel(Enchantment.DENSITY);
        int breach = weapon.getEnchantmentLevel(Enchantment.BREACH);
        int wind = weapon.getEnchantmentLevel(Enchantment.WIND_BURST);
        double bonus = fall <= 3 ? 4 * fall : fall <= 8 ? 12 + 2 * (fall - 3) : 22 + (fall - 8);
        bonus += 0.5 * density * fall;
        double dmg = Weapons.damage(weapon) + bonus;
        if (breach > 0) dmg = breachAdjust(target, dmg, breach);
        lastHitMs = now;
        target.damage(dmg, self);

        Location tl = target.getLocation();
        tl.getWorld().playSound(tl, "item.mace.smash_ground", 1f, 1f);
        Vector away = tl.toVector().subtract(self.getLocation().toVector()).setY(0);
        if (away.lengthSquared() > 1e-4) {
            target.setVelocity(target.getVelocity().add(away.normalize().multiply(0.45)).setY(Math.max(0.3, target.getVelocity().getY())));
        }
        self.setFallDistance(0f); // el smash anula el daño de caída
        fallFromY = self.getLocation().getY();
        if (wind > 0) { // Ráfaga de viento: rebota hacia arriba y repite el combo
            self.setVelocity(new Vector(0, 0.75 + 0.35 * wind, 0));
            launchTick = tick;
        }
    }

    private double breachAdjust(LivingEntity target, double dmg, int level) {
        double armor = attr(target, Attribute.ARMOR), tough = attr(target, Attribute.ARMOR_TOUGHNESS);
        if (armor <= 0) return dmg;
        double full = 1 - armorReduction(armor, tough, dmg);
        double eff = 1 - armorReduction(armor * Math.max(0, 1 - 0.15 * level), tough, dmg);
        return full > 0.05 ? dmg * eff / full : dmg;
    }

    private static double armorReduction(double armor, double tough, double dmg) {
        return Math.min(20.0, Math.max(armor / 5.0, armor - dmg / (2.0 + tough / 4.0))) / 25.0;
    }

    private static double attr(LivingEntity e, Attribute a) {
        AttributeInstance i = e.getAttribute(a);
        return i != null ? i.getValue() : 0;
    }

    private void startGlide() {
        EntityEquipment eq = self.getEquipment();
        if (eq == null || elytra == null) return;
        eq.setChestplate(elytra.clone());
        gliding = true;
        try { self.setGliding(true); } catch (Throwable ignored) { }
        self.getWorld().playSound(self.getLocation(), "item.armor.equip_elytra", 1f, 1f);
    }

    private void stopGlide() {
        gliding = false;
        try { self.setGliding(false); } catch (Throwable ignored) { }
        EntityEquipment eq = self.getEquipment();
        if (eq != null && chestplate != null) eq.setChestplate(chestplate.clone());
    }

    private void endAirCombo() {
        if (gliding) stopGlide();
        maceStage = 0;
        windReady = tick + 40 + rnd.nextInt(60);
    }

    // --- escudo (en la mano izquierda; mientras está arriba no tiene el tótem en la mano) ---

    private void shieldTick(LivingEntity target, double real) {
        if (shield == null) return;
        double hp = self.getHealth() / maxHealth();
        if (shieldUp) {
            if (tick >= shieldUntil || maceStage == 1 || hp < 0.4) lowerShield(false);
            return;
        }
        if (tick < shieldReady || tick < busyUntil || maceStage == 1 || tick < 20 || hp < 0.5) return;
        boolean diving = target.getLocation().getY() - self.getLocation().getY() > 2
                && target.getVelocity().getY() < -0.2 && real < 9;
        boolean close = real < 3.6 && rnd.nextDouble() < 0.02 + 0.01 * prof.level;
        if ((diving && rnd.nextDouble() < 0.4 + 0.1 * prof.level) || close) raiseShield(diving ? 24 : 14 + rnd.nextInt(10));
    }

    private void raiseShield(int ticks) {
        EntityEquipment eq = self.getEquipment();
        if (eq == null || shield == null) return;
        if (eq.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) totems++; // el tótem vuelve al inventario
        eq.setItemInOffHand(shield.clone());
        shieldUp = true;
        shieldRaisedTick = tick;
        shieldUntil = tick + ticks;
        useItem(true);
    }

    private void lowerShield(boolean disabled) {
        shieldUp = false;
        shieldReady = tick + (disabled ? 100 : 25 + rnd.nextInt(40));
        useItem(false);
        EntityEquipment eq = self.getEquipment();
        if (eq != null) eq.setItemInOffHand(new ItemStack(Material.AIR));
        equipTotem();
    }

    /** Empieza / termina de "usar" el escudo (bloqueo real de vanilla); por reflexión para no depender de la versión de la API. */
    private void useItem(boolean start) {
        try {
            if (start) LivingEntity.class.getMethod("startUsingItem", org.bukkit.inventory.EquipmentSlot.class)
                    .invoke(self, org.bukkit.inventory.EquipmentSlot.OFF_HAND);
            else LivingEntity.class.getMethod("clearActiveItem").invoke(self);
        } catch (Throwable ignored) { }
    }

    /** ¿Bloquea el escudo este golpe? Solo de frente y con el escudo ya levantado; un hacha lo desactiva. */
    public boolean shieldBlocks(LivingEntity attacker) {
        if (!shieldUp || tick - shieldRaisedTick < 4) return false;
        Location me = self.getLocation();
        Vector facing = me.getDirection().setY(0);
        Vector toAttacker = attacker.getLocation().toVector().subtract(me.toVector()).setY(0);
        if (facing.lengthSquared() < 1e-4 || toAttacker.lengthSquared() < 1e-4) return false;
        if (facing.normalize().dot(toAttacker.normalize()) < 0.2) return false;
        EntityEquipment ae = attacker.getEquipment();
        boolean axe = ae != null && ae.getItemInMainHand().getType().name().endsWith("_AXE");
        self.getWorld().playSound(me, axe ? "item.shield.break" : "item.shield.block", 1f, 1f);
        if (axe) lowerShield(true);
        return true;
    }

    // ------------------------------------------------------------------ utilidades

    /** Muestra un objeto en la mano unos ticks (solo visual) y luego vuelve a poner el arma. */
    private void hold(Material m, int ticks) {
        EntityEquipment eq = self.getEquipment();
        if (eq == null) return;
        eq.setItemInMainHand(new ItemStack(m));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!self.isValid()) return;
            EntityEquipment e2 = self.getEquipment();
            if (e2 != null) e2.setItemInMainHand(weapon != null ? weapon.clone() : new ItemStack(Material.AIR));
        }, ticks);
    }

    private double maxHealth() {
        return self.getAttribute(Attribute.MAX_HEALTH) != null ? self.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
    }

    private LivingEntity nearestEnemy() {
        int myTeam = match.teamOf(self.getUniqueId());
        LivingEntity best = null;
        double bestD = Double.MAX_VALUE;
        for (UUID u : match.alive) {
            if (u.equals(self.getUniqueId()) || match.teamOf(u) == myTeam) continue;
            Entity e = Bukkit.getEntity(u);
            if (!(e instanceof LivingEntity le) || !e.getWorld().equals(self.getWorld())) continue;
            double d = e.getLocation().distanceSquared(self.getLocation());
            if (d < bestD) { bestD = d; best = le; }
        }
        return best;
    }

    private double range(double[] r) { return r[0] + rnd.nextDouble() * (r[1] - r[0]); }
}
