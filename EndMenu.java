package com.craftwar.practice;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.UUID;

/** Ítems "Repetir" y "Salir" que aparecen al acabarse el tiempo en arco y puntería. */
public final class EndMenu implements Listener {
    private final CraftWarPractice plugin;
    private final NamespacedKey key;

    public EndMenu(CraftWarPractice plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "end_item");
    }

    public static boolean applies(Mode mode) {
        return "bow".equals(mode.technique) || "punteria".equals(mode.technique);
    }

    public void show(Match m) {
        for (UUID id : m.saved.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || m.teamOf(id) < 0) continue;
            if (p.getGameMode() == GameMode.SPECTATOR) p.teleport(m.arena.spawn1);
            p.setGameMode(GameMode.ADVENTURE);
            p.getInventory().clear();
            p.getInventory().setItem(2, plugin.lang().tr(p, item(Material.LIME_DYE, "<green><bold>Repetir", "repeat")));
            p.getInventory().setItem(6, plugin.lang().tr(p, item(Material.BARRIER, "<red><bold>Salir", "exit")));
            p.getInventory().setHeldItemSlot(4); // mano vacía, para no elegir sin querer
        }
    }

    private ItemStack item(Material mat, String name, String action) {
        ItemStack it = Items.make(mat, name, "<gray>Click derecho");
        ItemMeta meta = it.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, action);
        it.setItemMeta(meta);
        return it;
    }

    private String of(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent e) {
        String action = of(e.getItem());
        if (action == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        Match m = plugin.matches().get(p);
        if (m == null || m.state != Match.State.ENDING) return;
        boolean repeat = action.equals("repeat");
        // en el siguiente tick, fuera del evento
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || plugin.matches().get(p) != m) return;
            Mode mode = m.mode;
            String map = m.arena.name;
            plugin.matches().finishNow(m);
            if (repeat) plugin.matches().startBotMatch(p, mode, 0, false, map);
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (of(e.getCurrentItem()) != null || of(e.getCursor()) != null
                || (e.getHotbarButton() >= 0 && of(e.getWhoClicked().getInventory().getItem(e.getHotbarButton())) != null)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (of(e.getMainHandItem()) != null || of(e.getOffHandItem()) != null) e.setCancelled(true);
    }
}
