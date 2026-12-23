package com.craftwar.practice;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

/** Menú principal dividido en ítems de la barra inferior, solo en la arena "lobby". */
public final class LobbyItems implements Listener {
    private enum Button {
        BOTS(0, Material.ZOMBIE_HEAD, "<green><bold>Practicar contra bots", "Click derecho para elegir modalidad."),
        QUEUE(1, Material.IRON_SWORD, "<aqua><bold>Buscar partida", "Click derecho para entrar a la cola."),
        PARTY(3, Material.DRAGON_EGG, "<light_purple><bold>Crear party", "Click derecho para crear o ver tu party."),
        COSMETICS(4, Material.FIREWORK_STAR, "<light_purple><bold>Cosméticos", "Click derecho para ver cosméticos y títulos."),
        STATS(5, Material.BOOK, "<yellow><bold>Estadísticas", "Click derecho para ver tus estadísticas."),
        RANKING(7, Material.NETHER_STAR, "<gold><bold>Ranking global", "Click derecho para ver a los mejores."),
        SETTINGS(8, Material.COMPARATOR, "<white><bold>Configuración personal", "Click derecho para abrir.");

        final int slot;
        final Material icon;
        final String name, lore;

        Button(int slot, Material icon, String name, String lore) {
            this.slot = slot; this.icon = icon; this.name = name; this.lore = lore;
        }
    }

    private final CraftWarPractice plugin;
    private final NamespacedKey key, langKey;
    private final Map<UUID, Long> lastUse = new HashMap<>();

    public LobbyItems(CraftWarPractice plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "lobby_item");
        this.langKey = new NamespacedKey(plugin, "lobby_lang");
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            boolean nv = plugin.getConfig().getBoolean("lobby.night-vision", true);
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (eligible(p)) give(p); else clear(p);
                if (nv) nightVision(p);
            }
        }, 20L, 10L);
    }

    /** Visión nocturna infinita y sin partículas para todos (se repone sola si una partida la quita). */
    private void nightVision(Player p) {
        PotionEffect cur = p.getPotionEffect(PotionEffectType.NIGHT_VISION);
        if (cur != null && cur.getDuration() == PotionEffect.INFINITE_DURATION) return;
        p.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, PotionEffect.INFINITE_DURATION, 0, false, false, false));
    }

    private boolean eligible(Player p) {
        if (!plugin.getConfig().getBoolean("hotbar.enabled", true) || p.isDead()) return false;
        if (!plugin.isLobbyArenaWorld(p.getWorld())) return false; // los menús solo existen en la arena "lobby"
        if (plugin.matches().get(p) != null) return false;
        if (!p.hasPermission("craftwarpractice.play")) return false;
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    private Button of(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        String id = it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) return null;
        for (Button b : Button.values()) if (b.name().equals(id)) return b;
        return null;
    }

    private String langOf(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(langKey, PersistentDataType.STRING);
    }

    private void give(Player p) {
        PlayerInventory inv = p.getInventory();
        String lg = plugin.lang().of(p);
        for (int i = 0; i < 36; i++) { // quita ítems del menú que quedaron en un hueco antiguo
            Button old = of(inv.getItem(i));
            if (old != null && old.slot != i) inv.setItem(i, null);
        }
        for (Button b : Button.values()) {
            ItemStack cur = inv.getItem(b.slot);
            if (of(cur) == b && lg.equals(langOf(cur))) continue;
            if (cur != null && !cur.getType().isAir() && of(cur) == null) {
                // hay un objeto del jugador: se mueve a un hueco libre; si no hay, no se toca
                int free = -1;
                for (int i = 9; i < 36 && free < 0; i++) {
                    ItemStack x = inv.getItem(i);
                    if (x == null || x.getType().isAir()) free = i;
                }
                if (free < 0) continue;
                inv.setItem(free, cur);
            }
            ItemStack it = plugin.lang().tr(p, Items.make(b.icon, b.name, "<gray>" + b.lore));
            ItemMeta meta = it.getItemMeta();
            meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, b.name());
            meta.getPersistentDataContainer().set(langKey, PersistentDataType.STRING, lg);
            it.setItemMeta(meta);
            inv.setItem(b.slot, it);
        }
    }

    private void clear(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (of(inv.getItem(i)) != null) inv.setItem(i, null);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        Button b = of(e.getItem());
        if (b == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        if (now - lastUse.getOrDefault(p.getUniqueId(), 0L) < 500) return;
        lastUse.put(p.getUniqueId(), now);
        if (plugin.matches().get(p) != null) return;
        switch (b) {
            case QUEUE -> {
                if (plugin.queue().isQueued(p.getUniqueId())) plugin.queue().leave(p.getUniqueId());
                else new Menus.ModeSelect(plugin, p, Menus.Flow.QUEUE).open();
            }
            case BOTS -> new Menus.ModeSelect(plugin, p, Menus.Flow.BOT).open();
            case PARTY -> {
                if (plugin.parties().of(p) == null) plugin.parties().create(p);
                if (plugin.parties().of(p) != null) new Menus.PartyMenu(plugin, p).open();
            }
            case COSMETICS -> new Menus.Cosmetics(plugin, p).open();
            case STATS -> new Menus.Stats(plugin, p, plugin.data().get(p), p.getName()).open();
            case SETTINGS -> new Menus.Settings(plugin, p).open();
            case RANKING -> new Menus.Leaderboard(plugin, p, "points").open();
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (of(e.getItemDrop().getItemStack()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (of(e.getItemInHand()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntity(PlayerInteractEntityEvent e) {
        if (of(e.getPlayer().getInventory().getItem(e.getHand())) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (of(e.getMainHandItem()) != null || of(e.getOffHandItem()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        boolean ours = of(e.getCurrentItem()) != null || of(e.getCursor()) != null;
        if (e.getHotbarButton() >= 0 && of(p.getInventory().getItem(e.getHotbarButton())) != null) ours = true;
        if (e.getClick() == ClickType.SWAP_OFFHAND && of(p.getInventory().getItemInOffHand()) != null) ours = true;
        if (ours) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (of(e.getOldCursor()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().removeIf(it -> of(it) != null);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastUse.remove(e.getPlayer().getUniqueId());
    }
}
