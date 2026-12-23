package com.craftwar.practice;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Base de los menús GUI: cada botón tiene su acción real. */
public abstract class Menu implements InventoryHolder {
    protected final CraftWarPractice plugin;
    protected final Player viewer;
    private final Inventory inv;
    private final int size;
    private final Map<Integer, Consumer<InventoryClickEvent>> actions = new HashMap<>();

    protected Menu(CraftWarPractice plugin, Player viewer, String title, int rows) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.size = rows * 9;
        String plain = plugin.lang().tr(viewer, title.replaceAll("<[^>]*>", ""));
        this.inv = Bukkit.createInventory(this, size,
                MiniMessage.miniMessage().deserialize("<gradient:#F96506:#F44E04><bold>" + plain));
    }

    protected abstract void build();

    public void open() {
        refresh();
        viewer.openInventory(inv);
    }

    protected void refresh() {
        inv.clear();
        actions.clear();
        build();
    }

    protected void fill() {
        for (int i = 0; i < size; i++) {
            boolean edge = i < 9 || i >= size - 9 || i % 9 == 0 || i % 9 == 8;
            inv.setItem(i, edge ? Items.accent() : Items.filler());
        }
    }

    protected void set(int slot, ItemStack it, Consumer<InventoryClickEvent> action) {
        if (slot < 0 || slot >= size) return;
        inv.setItem(slot, plugin.lang().tr(viewer, it));
        if (action != null) actions.put(slot, action);
        else actions.remove(slot);
    }

    public void setPublic(int slot, ItemStack it, Consumer<InventoryClickEvent> action) { set(slot, it, action); }

    public void click(InventoryClickEvent e) {
        Consumer<InventoryClickEvent> c = actions.get(e.getSlot());
        if (c != null) c.accept(e);
    }

    protected void save() {
        plugin.data().saveAsync(plugin.data().get(viewer));
    }

    @Override
    public Inventory getInventory() { return inv; }
}
