package com.craftwar.practice;

import io.papermc.paper.chat.ChatRenderer;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class MatchListener implements Listener {
    private static final String[] CONTAINERS = {"CHEST", "BARREL", "SHULKER_BOX", "FURNACE", "SMOKER", "HOPPER", "DISPENSER",
            "DROPPER", "CRAFTING_TABLE", "ANVIL", "ENCHANTING_TABLE", "BREWING_STAND", "SMITHING_TABLE", "LOOM", "GRINDSTONE",
            "STONECUTTER", "CARTOGRAPHY_TABLE", "BEACON", "LECTERN", "ENDER_CHEST", "CRAFTER"};

    private final CraftWarPractice plugin;
    private final MatchManager matches;

    public MatchListener(CraftWarPractice plugin) {
        this.plugin = plugin;
        this.matches = plugin.matches();
    }

    private LivingEntity resolveAttacker(Entity d) {
        if (d instanceof LivingEntity le1) return le1;
        if (d instanceof Projectile pr && pr.getShooter() instanceof LivingEntity le2) return le2;
        if (d instanceof TNTPrimed tnt && tnt.getSource() instanceof LivingEntity le3) return le3;
        return null;
    }

    private boolean hasTotem(LivingEntity v) {
        EntityEquipment eq = v.getEquipment();
        if (eq == null) return false;
        return eq.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || eq.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING;
    }

    /** En combate se ignora la protección de otros plugins (WorldGuard, etc.). Configurable. */
    private boolean overrideOn() { return plugin.getConfig().getBoolean("match.override-protection", true); }

    private final java.util.Map<UUID, Float> charges = new java.util.HashMap<>();

    /** Carga del golpe, leída antes de que el servidor reinicie el cooldown. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreAttack(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m != null && m.mode.hitDamage > 0) charges.put(p.getUniqueId(), p.getAttackCooldown());
    }

    /** Ajusta el daño base hasta que la vida quitada (tras armadura y absorción) sea la pedida. */
    private static void forceFinalDamage(EntityDamageEvent e, double wanted) {
        double lo = 0, hi = 2000;
        for (int i = 0; i < 30; i++) {
            double mid = (lo + hi) / 2;
            e.setDamage(mid);
            if (e.getFinalDamage() < wanted) lo = mid; else hi = mid;
        }
        e.setDamage(hi);
    }

    // ------------------------------------------------------------------ combate

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        Entity ent = e.getEntity();
        boolean override = overrideOn();
        LivingEntity attacker = null;
        if (e instanceof EntityDamageByEntityEvent be) {
            attacker = resolveAttacker(be.getDamager());
            if (attacker == null && be.getDamager() instanceof EnderCrystal cr) {
                UUID owner = matches.crystalOwner(cr.getUniqueId());
                Entity oe = owner != null ? Bukkit.getEntity(owner) : null;
                if (oe instanceof LivingEntity ol) attacker = ol;
            }
        }
        Match am = attacker != null ? matches.get(attacker.getUniqueId()) : null;

        Match aim = matches.aimMatch(ent.getUniqueId());
        if (aim != null) { // objetivo de Aim Training
            e.setCancelled(true);
            if (attacker instanceof Player ap && am == aim && aim.state == Match.State.RUNNING
                    && aim.alive.contains(ap.getUniqueId())) {
                plugin.training().aimHit(aim, ap);
            }
            return;
        }
        if (ent instanceof EnderCrystal) { // golpear / reventar un cristal durante la partida
            if (am != null) {
                boolean ok = am.state == Match.State.RUNNING && am.alive.contains(attacker.getUniqueId()) && am.mode.build;
                if (ok) { if (override) e.setCancelled(false); } else e.setCancelled(true);
            }
            return;
        }
        Match vm = matches.get(ent.getUniqueId());
        if (vm == null) {
            if (am != null) e.setCancelled(true); // los combatientes no dañan entidades ajenas a la partida
            return;
        }
        if (!(ent instanceof LivingEntity victim)) return;
        UUID vid = victim.getUniqueId();
        if (attacker != null && am != vm) { e.setCancelled(true); return; }
        if (vm.state != Match.State.RUNNING || !vm.alive.contains(vid)) { e.setCancelled(true); return; }

        if (attacker != null && !attacker.equals(victim)) {
            UUID aid = attacker.getUniqueId();
            if (!vm.alive.contains(aid) || vm.teamOf(aid) == vm.teamOf(vid)) { e.setCancelled(true); return; }
            BotController shieldBot = vm.bots.get(vid);
            if (shieldBot != null && (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                    || e.getCause() == EntityDamageEvent.DamageCause.PROJECTILE) && shieldBot.shieldBlocks(attacker)) {
                e.setCancelled(true); // el bot bloquea el golpe con el escudo
                return;
            }
            vm.lastDamager.put(vid, aid);
            if (vm.tracker != null) {
                boolean attackerBot = vm.bots.containsKey(aid), victimBot = vm.bots.containsKey(vid);
                if (!attackerBot && victimBot && attacker instanceof Player ap2) vm.tracker.hit(ap2);
                else if (attackerBot && !victimBot) vm.tracker.taken();
            }
            if (vm.mode.winHits > 0) {
                int h = vm.hits.merge(aid, 1, Integer::sum);
                if (h >= vm.mode.winHits) {
                    e.setCancelled(true);
                    matches.eliminate(vm, victim, attacker);
                    return;
                }
            }
        }
        if (override) e.setCancelled(false); // en combate no rige la protección de la zona
        if (attacker != null && vm.mode.damageMultiplier != 1.0 && !vm.mode.noDamage) {
            e.setDamage(e.getDamage() * vm.mode.damageMultiplier); // p. ej. Totem Pop: golpes muy suaves
        }
        if (vm.mode.hitDamage > 0 && attacker != null && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK) {
            // solo el golpe cargado quita mucha vida; el spam hace daño normal
            Float charge = attacker instanceof Player ? charges.remove(attacker.getUniqueId()) : Float.valueOf(1f);
            if (charge != null && charge >= 0.9f) forceFinalDamage(e, vm.mode.hitDamage);
        }
        if (vm.bots.containsKey(vid)) plugin.bots().onHurt(vm, vid);

        if (vm.mode.noDamage) {
            if (e instanceof EntityDamageByEntityEvent) e.setDamage(0); else e.setCancelled(true);
            return;
        }
        if (!hasTotem(victim) && victim.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
            LivingEntity killer = attacker;
            if (killer == null && vm.lastDamager.get(vid) != null) {
                Entity k = Bukkit.getEntity(vm.lastDamager.get(vid));
                if (k instanceof LivingEntity kl) killer = kl;
            }
            matches.eliminate(vm, victim, killer);
        }
    }

    /** Cuenta los tótems que se gastan; en modalidades con win-pops, el que llega al límite pierde la ronda. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent e) {
        LivingEntity victim = e.getEntity();
        Match vm = matches.get(victim.getUniqueId());
        if (vm == null || vm.state != Match.State.RUNNING || !vm.alive.contains(victim.getUniqueId())) return;
        UUID vid = victim.getUniqueId();
        int n = vm.pops.merge(vid, 1, Integer::sum);
        if (vm.mode.winPops > 0 && n >= vm.mode.winPops) {
            LivingEntity killer = null;
            UUID kid = vm.lastDamager.get(vid);
            if (kid != null && Bukkit.getEntity(kid) instanceof LivingEntity kl) killer = kl;
            final LivingEntity k = killer;
            // un tick después: el tótem aún está aplicando vida y efectos al jugador
            Bukkit.getScheduler().runTask(plugin, () -> matches.eliminate(vm, victim, k));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        Match m = matches.get(p);
        if (m == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        e.setKeepInventory(true);
        e.setKeepLevel(true);
        e.deathMessage(null);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isDead()) p.spigot().respawn();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && matches.get(p) == m) matches.eliminate(m, p, null);
            }, 2L);
        }, 1L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null || !m.alive.contains(p.getUniqueId())) return;
        Location from = e.getFrom(), to = e.getTo();
        if (to == null) return;
        if (m.state == Match.State.COUNTDOWN) {
            if (!matches.isShared(m)) return; // encerrado en su valla/jaula: se puede mover ahí dentro (arena compartida: quieto)
            if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
                e.setTo(new Location(from.getWorld(), from.getX(), from.getY(), from.getZ(), to.getYaw(), to.getPitch()));
            }
        } else if (m.state == Match.State.RUNNING) {
            double limit = Math.min(m.arena.spawn1.getY(), m.arena.spawn2.getY()) - m.mode.voidOffset;
            if (to.getY() < limit) {
                UUID last = m.lastDamager.get(p.getUniqueId());
                Entity k = last != null ? Bukkit.getEntity(last) : null;
                matches.eliminate(m, p, k instanceof LivingEntity kl ? kl : null);
            }
        } else if (m.state == Match.State.ROUND_END) { // entre rondas el daño está anulado: no dejar caer al vacío
            double limit = Math.min(m.arena.spawn1.getY(), m.arena.spawn2.getY()) - m.mode.voidOffset;
            Location sp = m.humanSpawn.get(p.getUniqueId());
            if (to.getY() < limit && sp != null) {
                p.setFallDistance(0f);
                p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
                e.setTo(new Location(sp.getWorld(), sp.getX(), sp.getY(), sp.getZ(), to.getYaw(), to.getPitch()));
            }
        }
    }

    // ------------------------------------------------------------------ entrada / salida

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        plugin.data().get(p);
        matches.recover(p);
        matches.refreshVisibility(p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { // al entrar al servidor se aparece en el lobby
            Location lobby = plugin.lobby();
            if (p.isOnline() && matches.get(p) == null && lobby != null
                    && plugin.getConfig().getBoolean("lobby.teleport-on-join", true)) {
                p.teleport(lobby);
            }
        }, 2L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Location lobby = plugin.lobby();
        if (lobby != null && matches.get(e.getPlayer()) == null && plugin.getConfig().getBoolean("lobby.teleport-on-join", true)) {
            e.setRespawnLocation(lobby);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.matches().famousQuit(e.getPlayer());
        Player p = e.getPlayer();
        plugin.queue().remove(p.getUniqueId());
        matches.leave(p);
        plugin.parties().onQuit(p);
        plugin.data().unload(p.getUniqueId());
    }

    // ------------------------------------------------------------------ chat aislado + formato

    @EventHandler(priority = EventPriority.HIGH)
    public void onChat(AsyncChatEvent e) {
        Match sender = matches.get(e.getPlayer());
        String dim = sender == null ? DimensionManager.of(e.getPlayer()) : null;
        e.viewers().removeIf(a -> {
            if (!(a instanceof Player v)) return false;
            Match vm = matches.get(v);
            if (vm != sender) return true;
            return sender == null && !java.util.Objects.equals(dim, DimensionManager.of(v));
        });
        if (!plugin.getConfig().getBoolean("chat.format", true)) return;
        PlayerData d = plugin.data().cached(e.getPlayer().getUniqueId());
        if (d == null) return;
        final Component prefix = plugin.messages().mini("<dark_gray>[" + plugin.ranking().tag(d.points) + "<dark_gray>] ")
                .append(plugin.progression().titleComponent(d));
        e.renderer(ChatRenderer.viewerUnaware((source, name, msg) ->
                prefix.append(name).append(Component.text(": ", NamedTextColor.GRAY)).append(msg)));
    }

    // ------------------------------------------------------------------ restricciones dentro de la partida

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (matches.get(e.getPlayer()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && matches.get(p) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onArrowPickup(PlayerPickupArrowEvent e) {
        if (matches.get(e.getPlayer()) != null) e.setCancelled(true); // evita duplicar flechas
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player p) {
            if (plugin.isLobbyWorld(p.getWorld()) && e.getFoodLevel() < p.getFoodLevel()) {
                e.setCancelled(true); // en la dimensión del lobby la comida nunca baja
                return;
            }
            Match m = matches.get(p);
            if (m != null && !m.mode.hunger) e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent e) {
        if (e.getEntity() instanceof Player p && e.getRegainReason() == EntityRegainHealthEvent.RegainReason.SATIATED) {
            Match m = matches.get(p);
            if (m != null && !m.mode.naturalRegen) e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        if (matches.get(p) == null || p.hasPermission("craftwarpractice.bypass")) return;
        String cmd = e.getMessage().substring(1).split(" ")[0].toLowerCase();
        if (cmd.contains(":")) cmd = cmd.substring(cmd.indexOf(':') + 1);
        List<String> allowed = plugin.getConfig().getStringList("match.allowed-commands");
        if (!allowed.contains(cmd)) {
            e.setCancelled(true);
            plugin.messages().send(p, "no-permission");
            plugin.logs().log("Comando bloqueado en partida: " + p.getName() + " -> " + e.getMessage());
        }
    }

    /** Click en la valla o en la jaula durante la cuenta atrás: el jugador está listo (se abre antes si todos lo están). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onReadyClick(PlayerInteractEvent e) {
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        Action a = e.getAction();
        boolean air = a == Action.LEFT_CLICK_AIR || a == Action.RIGHT_CLICK_AIR; // vallas/barras: el rayo pasa por el hueco
        if (!air && a != Action.LEFT_CLICK_BLOCK && a != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        Match m = matches.get(p);
        Block b = e.getClickedBlock();
        if (m == null || m.state != Match.State.COUNTDOWN || !m.alive.contains(p.getUniqueId())) return;
        int team = m.teamOf(p.getUniqueId());
        if (b == null) {
            if (!air || !plugin.gates().aimingAt(m.arena, team, p)) return;
        } else {
            Integer cageOf = m.cageTeam.get(b);
            boolean ownCage = cageOf != null && cageOf == team && m.cageBackup.containsKey(b);
            if (!ownCage && !plugin.gates().isGateBlock(m.arena, b, team)) return; // solo la valla/jaula de su propio equipo
        }
        e.setCancelled(true);
        matches.ready(m, p);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null) return;
        Block cb = e.getClickedBlock();
        if (cb != null) {
            String n = cb.getType().name();
            for (String c : CONTAINERS) {
                if (n.contains(c)) {
                    e.setCancelled(true);
                    plugin.logs().log("Intento de abrir contenedor en partida: " + p.getName());
                    return;
                }
            }
        }
        if (!overrideOn() || m.state != Match.State.RUNNING || !m.alive.contains(p.getUniqueId())) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_BLOCK && a != Action.RIGHT_CLICK_AIR) return;
        Material held = e.getItem() == null ? Material.AIR : e.getItem().getType();
        boolean useful = held == Material.END_CRYSTAL || held == Material.COBWEB || held == Material.ENDER_PEARL
                || held == Material.WIND_CHARGE || held == Material.EXPERIENCE_BOTTLE
                || (m.mode.build && (held.isBlock() || held == Material.WATER_BUCKET || held == Material.LAVA_BUCKET
                || held == Material.FLINT_AND_STEEL));
        org.bukkit.block.Block clicked = e.getClickedBlock();
        if (m.mode.build && clicked != null && clicked.getType() == Material.RESPAWN_ANCHOR
                && clicked.getBlockData() instanceof org.bukkit.block.data.type.RespawnAnchor ra) {
            useful = true;
            if (ra.getCharges() > 0 && (held != Material.GLOWSTONE || ra.getCharges() >= ra.getMaximumCharges())) {
                // va a explotar: la baja cuenta para quien lo detona
                for (UUID id : m.alive) {
                    if (m.teamOf(id) != m.teamOf(p.getUniqueId())) m.lastDamager.put(id, p.getUniqueId());
                }
            }
        }
        if (!useful) return;
        e.setUseItemInHand(Event.Result.ALLOW);
        if (a == Action.RIGHT_CLICK_BLOCK) e.setUseInteractedBlock(Event.Result.ALLOW);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent e) {
        if (e.getPlayer() instanceof Player p && matches.get(p) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapOrTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null || e.getTo() == null) return;
        PlayerTeleportEvent.TeleportCause c = e.getCause();
        if (c == PlayerTeleportEvent.TeleportCause.COMMAND) { e.setCancelled(true); return; }
        if (c == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) {
            if (m.state != Match.State.RUNNING || !m.alive.contains(p.getUniqueId())) { e.setCancelled(true); return; }
            if (overrideOn()) e.setCancelled(false);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p) {
            Match m = matches.get(p);
            if (m != null && m.state == Match.State.COUNTDOWN) e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------ técnica (entrenamiento)

    @EventHandler
    public void onSwing(PlayerAnimationEvent e) {
        Match m = matches.get(e.getPlayer());
        if (m != null && m.tracker != null && m.state == Match.State.RUNNING && m.alive.contains(e.getPlayer().getUniqueId())) {
            m.tracker.click();
        }
    }

    @EventHandler
    public void onSprint(PlayerToggleSprintEvent e) {
        Match m = matches.get(e.getPlayer());
        if (m != null && m.tracker != null) m.tracker.sprintToggled();
    }

    // ------------------------------------------------------------------ construcción y limpieza de arena

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlace(BlockPlaceEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null) return;
        Block placed = e.getBlockPlaced();
        boolean web = placed.getType() == Material.COBWEB; // las telarañas se pueden poner en cualquier modalidad
        boolean ok = m.state == Match.State.RUNNING && m.alive.contains(p.getUniqueId()) && (m.mode.build || web);
        if (!ok) { e.setCancelled(true); return; }
        double maxY = Math.min(m.arena.spawn1.getY(), m.arena.spawn2.getY()) + m.mode.buildHeight;
        if (!web && placed.getY() > maxY) {
            e.setCancelled(true);
            plugin.messages().send(p, "build-limit");
            return;
        }
        if (overrideOn()) { e.setCancelled(false); e.setBuild(true); }
        else if (e.isCancelled()) return;
        matches.recordChange(m, placed, e.getBlockReplacedState().getBlockData());
        if (web) matches.scheduleWebRemoval(m, placed);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBreak(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null) return;
        Block b = e.getBlock();
        boolean web = b.getType() == Material.COBWEB;
        // Solo se pueden romper bloques colocados durante esta partida.
        boolean ok = m.state == Match.State.RUNNING && m.alive.contains(p.getUniqueId())
                && (m.mode.build || web) && m.changes.containsKey(b);
        if (!ok) { e.setCancelled(true); return; }
        if (overrideOn()) e.setCancelled(false);
        else if (e.isCancelled()) return;
        e.setDropItems(false);
        e.setExpToDrop(0);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null) return;
        if (!m.mode.build || !m.alive.contains(p.getUniqueId()) || m.state != Match.State.RUNNING) {
            e.setCancelled(true);
            return;
        }
        if (overrideOn()) e.setCancelled(false);
        else if (e.isCancelled()) return;
        matches.recordChange(m, e.getBlock(), e.getBlock().getBlockData());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBucketFill(PlayerBucketFillEvent e) {
        Player p = e.getPlayer();
        Match m = matches.get(p);
        if (m == null) return;
        if (!m.mode.build || !m.alive.contains(p.getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        if (overrideOn()) e.setCancelled(false);
        else if (e.isCancelled()) return;
        matches.recordChange(m, e.getBlockClicked(), e.getBlockClicked().getBlockData());
    }

    /** Mientras se repara una arena el agua/lava no se propaga: así no vuelve a ensuciar lo ya limpio. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFluidFreeze(BlockFromToEvent e) {
        if (e.getBlock().isLiquid() && matches.restoring(e.getToBlock().getLocation())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFluid(BlockFromToEvent e) {
        if (!e.getBlock().isLiquid()) return;
        Match m = matches.matchNear(e.getToBlock().getLocation());
        if (m != null) matches.recordChange(m, e.getToBlock(), e.getToBlock().getBlockData());
    }

    /** Agua + lava (piedra, obsidiana), hielo, nieve...: lo que "se forma" solo también se revierte al reiniciar la arena. */
    @EventHandler(ignoreCancelled = true)
    public void onForm(BlockFormEvent e) {
        Match m = matches.matchNear(e.getBlock().getLocation());
        if (m != null) matches.recordChange(m, e.getBlock(), e.getBlock().getBlockData());
    }

    /** Arena, grava, bloques que caen, etc. */
    @EventHandler(ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (e.getEntity() instanceof Player) return;
        Match m = matches.matchNear(e.getBlock().getLocation());
        if (m != null) matches.recordChange(m, e.getBlock(), e.getBlock().getBlockData());
    }

    /** Los pistones podrían dejar bloques movidos que no se registran: dentro de una arena en partida no funcionan. */
    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (matches.matchNear(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (matches.matchNear(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    private EntityExplodeEvent lastExplode;
    private List<Block> lastExplodeBlocks;

    /** Guarda la lista original de bloques antes de que otros plugins la recorten. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onExplodeCapture(EntityExplodeEvent e) {
        if (matches.matchNear(e.getLocation()) == null) return;
        lastExplode = e;
        lastExplodeBlocks = new ArrayList<>(e.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onExplode(EntityExplodeEvent e) {
        Match m = matchOfEntity(e.getEntity());
        if (m == null) return;
        boolean override = overrideOn();
        if (override && lastExplode == e && lastExplodeBlocks != null) {
            e.blockList().clear();
            e.blockList().addAll(lastExplodeBlocks);
        }
        lastExplode = null;
        lastExplodeBlocks = null;
        if (override) e.setCancelled(false);
        else if (e.isCancelled()) return;
        if (!m.mode.build) {
            e.blockList().clear();
            return;
        }
        e.blockList().removeIf(b -> matches.ownedByOther(m, b)); // no romper lo de otro combate en la misma arena
        for (Block b : e.blockList()) matches.recordChange(m, b, b.getBlockData()); // para regenerar la arena
        e.setYield(0f);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBlockExplode(BlockExplodeEvent e) {
        Match m = matches.matchNear(e.getBlock().getLocation());
        if (m == null) return;
        if (overrideOn()) e.setCancelled(false);
        else if (e.isCancelled()) return;
        if (!m.mode.build) { e.blockList().clear(); return; }
        e.blockList().removeIf(b -> matches.ownedByOther(m, b));
        for (Block b : e.blockList()) matches.recordChange(m, b, b.getBlockData());
        e.setYield(0f);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFire(BlockIgniteEvent e) {
        Match m = matches.matchNear(e.getBlock().getLocation());
        if (m == null) return;
        if (e.getCause() == BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL) {
            matches.recordChange(m, e.getBlock(), e.getBlock().getBlockData()); // el fuego del jugador se apaga al reiniciar la arena
            return;
        }
        e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        if (matches.matchNear(e.getBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpawn(EntitySpawnEvent e) {
        Entity en = e.getEntity();
        if (!(en instanceof Projectile) && en.getType() != EntityType.TNT && en.getType() != EntityType.END_CRYSTAL) return;
        Match m = matchOfEntity(en);
        if (m != null) {
            m.entities.add(en);
            matches.sync(m, en); // arena compartida: solo lo ven los de su combate
        }
    }

    /** Combate al que pertenece una entidad (por quien la lanzó o colocó); si no se sabe, el más cercano. */
    private Match matchOfEntity(Entity en) {
        LivingEntity owner = null;
        if (en instanceof Projectile pr && pr.getShooter() instanceof LivingEntity sh) owner = sh;
        else if (en instanceof org.bukkit.entity.TNTPrimed t && t.getSource() instanceof LivingEntity src) owner = src;
        else if (en instanceof EnderCrystal) {
            UUID o = matches.crystalOwner(en.getUniqueId());
            if (o != null && Bukkit.getEntity(o) instanceof LivingEntity ol) owner = ol;
        }
        if (owner != null) {
            Match m = matches.get(owner.getUniqueId());
            if (m != null) return m;
        }
        return matches.matchNear(en.getLocation());
    }

    /** Un proyectil de un combate atraviesa a los participantes de otro combate de la misma arena. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCrossMatchHit(ProjectileHitEvent e) {
        Entity hit = e.getHitEntity();
        if (hit == null || !(e.getEntity().getShooter() instanceof LivingEntity shooter)) return;
        Match hm = matches.get(hit.getUniqueId());
        Match sm = matches.get(shooter.getUniqueId());
        if (hm != null && sm != null && hm != sm) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ cristales, perlas de bots y spawn de bots

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityPlace(EntityPlaceEvent e) {
        Player p = e.getPlayer();
        if (p == null) return;
        Match m = matches.get(p);
        if (m == null) return;
        boolean ok = m.state == Match.State.RUNNING && m.alive.contains(p.getUniqueId()) && m.mode.build;
        if (!ok) { e.setCancelled(true); return; }
        if (overrideOn()) e.setCancelled(false);
        else if (e.isCancelled()) return;
        Entity en = e.getEntity();
        m.entities.add(en);
        if (en instanceof EnderCrystal) matches.registerCrystal(en.getUniqueId(), p.getUniqueId());
        matches.sync(m, en);
    }

    /** Las perlas de los bots teletransportan al bot (y le hacen 5 de daño, como a un jugador). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPearlHit(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof EnderPearl pearl)) return;
        if (!(pearl.getShooter() instanceof LivingEntity shooter)) return;
        Match m = matches.get(shooter.getUniqueId());
        if (m == null || !m.bots.containsKey(shooter.getUniqueId())) return;
        e.setCancelled(true);
        Location land;
        if (e.getHitEntity() != null) land = e.getHitEntity().getLocation();
        else if (e.getHitBlock() != null && e.getHitBlockFace() != null) {
            land = e.getHitBlock().getRelative(e.getHitBlockFace()).getLocation().add(0.5, 0, 0.5);
        } else land = pearl.getLocation();
        pearl.remove();
        if (m.state != Match.State.RUNNING || !shooter.isValid()) return;
        if (land.getBlock().getType().isSolid()) land.add(0, 1, 0);
        land.setDirection(shooter.getLocation().getDirection());
        shooter.teleport(land);
        if (!m.mode.noDamage) shooter.damage(5.0);
    }

    /** Permite que aparezcan los bots aunque la zona tenga protección contra mobs. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCreatureSpawn(CreatureSpawnEvent e) {
        if (plugin.bots() != null && plugin.bots().isSpawning()) e.setCancelled(false);
    }
}
