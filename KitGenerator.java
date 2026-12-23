package com.craftwar.practice;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.List;
import java.util.Map;
import java.util.Random;

/** Genera un kit aleatorio según las probabilidades de la modalidad. */
public final class KitGenerator {
    private KitGenerator() {}

    public record Kit(ItemStack[] armor, ItemStack[] inventory, ItemStack offhand) {}

    private static final Random RNG = new Random();
    private static final String[] PIECES = {"BOOTS", "LEGGINGS", "CHESTPLATE", "HELMET"};

    public static Kit generate(Mode mode) {
        ItemStack[] armor = new ItemStack[4];
        ItemStack[] inv = new ItemStack[36];
        ConfigurationSection k = mode.kit;
        if (k == null) return new Kit(armor, inv, null);

        ConfigurationSection a = k.getConfigurationSection("armor");
        if (a != null && a.getBoolean("enabled", true)) {
            String tier = weighted(a.getConfigurationSection("tiers"));
            if (tier != null) {
                int min = a.getInt("protection.min", 0);
                int max = Math.max(min, a.getInt("protection.max", 0));
                int prot = min + RNG.nextInt(max - min + 1);
                int dura = a.getInt("durability-percent", 100);
                for (int i = 0; i < 4; i++) {
                    Material m = Material.matchMaterial(tier + "_" + PIECES[i]);
                    if (m == null) continue;
                    ItemStack it = new ItemStack(m);
                    Enchantment p = enchant("protection");
                    if (prot > 0 && p != null) it.addUnsafeEnchantment(p, prot);
                    addEnchants(it, a.getConfigurationSection("enchants"));          // todas las piezas (opcional)
                    if (i == 0) addEnchants(it, a.getConfigurationSection("boots")); // solo las botas (opcional)
                    addEnchants(it, a.getConfigurationSection("per-piece." + PIECES[i].toLowerCase())); // por pieza (opcional)
                    applyDurability(it, dura);
                    armor[i] = it;
                }
            }
        }

        int idx = 0;
        for (Map<?, ?> m : k.getMapList("items")) {
            ItemStack it = build(m);
            if (it != null && idx < 36) inv[idx++] = it;
        }
        for (Map<?, ?> m : k.getMapList("random")) {
            double chance = num(m.get("chance"), 1.0);
            if (RNG.nextDouble() > chance) continue;
            ItemStack it = build(m);
            if (it != null && idx < 36) inv[idx++] = it;
        }
        ConfigurationSection fill = k.getConfigurationSection("fill");
        if (fill != null) {
            Map<String, Object> fm = fill.getValues(false);
            for (int i = 0; i < 36; i++) {
                if (inv[i] == null) {
                    ItemStack it = build(fm);
                    if (it != null) inv[i] = it;
                }
            }
        }
        ItemStack offhand = null;
        ConfigurationSection oh = k.getConfigurationSection("offhand");
        if (oh != null) offhand = build(oh.getValues(false));
        return new Kit(armor, inv, offhand);
    }

    private static ItemStack build(Map<?, ?> m) {
        Object matObj = m.get("material");
        if (matObj == null) return null;
        Material mat = Material.matchMaterial(String.valueOf(matObj));
        if (mat == null) return null;
        int amount;
        if (m.containsKey("min") || m.containsKey("max")) {
            int mn = (int) num(m.get("min"), 1), mx = (int) Math.max(mn, num(m.get("max"), mn));
            amount = mn + RNG.nextInt(mx - mn + 1);
        } else {
            amount = (int) num(m.get("amount"), 1);
        }
        ItemStack it = new ItemStack(mat, Math.max(1, Math.min(amount, mat.getMaxStackSize())));

        Map<?, ?> ench = asMap(m.get("enchants"));
        if (ench != null) {
            for (Map.Entry<?, ?> e : ench.entrySet()) {
                Enchantment en = enchant(String.valueOf(e.getKey()));
                if (en != null) it.addUnsafeEnchantment(en, (int) num(e.getValue(), 1));
            }
        }
        if (Boolean.TRUE.equals(m.get("unbreakable"))) { // irrompibilidad infinita: nunca se gasta ni se rompe
            ItemMeta um = it.getItemMeta();
            if (um != null) {
                um.setUnbreakable(true);
                it.setItemMeta(um);
            }
        }
        Object pot = m.get("potion");
        if (pot != null && it.getItemMeta() instanceof PotionMeta pm) {
            PotionType type = Registry.POTION.get(NamespacedKey.minecraft(String.valueOf(pot).toLowerCase()));
            if (type != null) {
                pm.setBasePotionType(type);
                it.setItemMeta(pm);
            }
        }
        if (m.containsKey("durability-percent")) applyDurability(it, (int) num(m.get("durability-percent"), 100));
        return it;
    }

    private static void addEnchants(ItemStack it, ConfigurationSection sec) {
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            Enchantment en = enchant(key);
            if (en != null) it.addUnsafeEnchantment(en, Math.max(1, sec.getInt(key, 1)));
        }
    }

    private static void applyDurability(ItemStack it, int percent) {
        if (percent >= 100) return;
        ItemMeta meta = it.getItemMeta();
        if (meta instanceof Damageable d) {
            int max = it.getType().getMaxDurability();
            if (max > 0) {
                d.setDamage((int) (max * (100 - Math.max(1, percent)) / 100.0));
                it.setItemMeta(meta);
            }
        }
    }

    private static Enchantment enchant(String name) {
        return Registry.ENCHANTMENT.get(NamespacedKey.minecraft(name.toLowerCase()));
    }

    private static String weighted(ConfigurationSection s) {
        if (s == null) return null;
        int total = 0;
        for (String key : s.getKeys(false)) total += Math.max(0, s.getInt(key));
        if (total <= 0) return null;
        int r = RNG.nextInt(total);
        for (String key : s.getKeys(false)) {
            r -= Math.max(0, s.getInt(key));
            if (r < 0) return key.toUpperCase();
        }
        return null;
    }

    private static Map<?, ?> asMap(Object o) {
        if (o instanceof Map<?, ?> m) return m;
        if (o instanceof ConfigurationSection cs) return cs.getValues(false);
        return null;
    }

    private static double num(Object o, double def) {
        return o instanceof Number n ? n.doubleValue() : def;
    }
}
