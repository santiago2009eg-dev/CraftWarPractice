package com.craftwar.practice;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

/** Tabla de daño y velocidad de ataque para que los bots peguen igual que un jugador. */
public final class Weapons {
    private Weapons() {}

    public static double damage(ItemStack it) {
        if (it == null) return 1.0;
        double base = switch (it.getType()) {
            case WOODEN_SWORD, GOLDEN_SWORD -> 4;
            case STONE_SWORD -> 5;
            case IRON_SWORD -> 6;
            case DIAMOND_SWORD -> 7;
            case NETHERITE_SWORD -> 8;
            case WOODEN_AXE, GOLDEN_AXE -> 7;
            case STONE_AXE, IRON_AXE, DIAMOND_AXE -> 9;
            case NETHERITE_AXE -> 10;
            case MACE -> 6;
            default -> 1;
        };
        int sharp = it.getEnchantmentLevel(Enchantment.SHARPNESS);
        if (sharp > 0 && base > 1) base += 0.5 * sharp + 0.5;
        return base;
    }

    /** Milisegundos que tarda en recargarse el ataque completo. */
    public static double periodMs(ItemStack it) {
        if (it == null) return 250;
        String n = it.getType().name();
        if (n.equals("MACE")) return 1667; // velocidad de ataque 0,6
        if (n.endsWith("_SWORD")) return 625;
        if (n.endsWith("_AXE")) return n.startsWith("WOODEN") || n.startsWith("STONE") || n.startsWith("GOLDEN") ? 1250
                : n.startsWith("IRON") ? 1111 : 1000;
        return 250;
    }

    public static boolean isWeapon(Material m) {
        String n = m.name();
        return n.endsWith("_SWORD") || n.endsWith("_AXE") || n.equals("MACE");
    }
}
