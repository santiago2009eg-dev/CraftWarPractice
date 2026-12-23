package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.ArrayList;
import java.util.List;

/** Constructor de ítems para los menús GUI. */
public final class Items {
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Items() {}

    private static Component c(String s) { return MM.deserialize("<!italic>" + s); }

    public static ItemStack make(Material m, String name, String... lore) {
        return make(m, name, false, lore);
    }

    public static ItemStack make(Material m, String name, boolean glow, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(c(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(c(s));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_ENCHANTS);
        if (glow) meta.setEnchantmentGlintOverride(true);
        it.setItemMeta(meta);
        return it;
    }

    public static ItemStack make(Material m, String name, List<String> lore, boolean glow) {
        return make(m, name, glow, lore.toArray(new String[0]));
    }

    public static ItemStack head(OfflinePlayer p, String name, String... lore) {
        ItemStack it = make(Material.PLAYER_HEAD, name, lore);
        SkullMeta sm = (SkullMeta) it.getItemMeta();
        sm.setOwningPlayer(p);
        it.setItemMeta(sm);
        return it;
    }

    /** Panel de fondo de los menús (negro, sin nombre). */
    public static ItemStack filler() { return pane(Material.BLACK_STAINED_GLASS_PANE); }

    /** Panel del marco de los menús (naranja CraftWar). */
    public static ItemStack accent() { return pane(Material.ORANGE_STAINED_GLASS_PANE); }

    private static ItemStack pane(Material m) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(" "));
        it.setItemMeta(meta);
        return it;
    }
}
