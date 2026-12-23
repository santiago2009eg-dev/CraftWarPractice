package com.craftwar.practice;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;

/** Estado del jugador antes de entrar a una partida (se guarda en disco para sobrevivir a caídas del servidor). */
public final class PlayerState {
    private ItemStack[] contents;
    private double health;
    private int food;
    private float saturation;
    private int level;
    private float exp;
    private GameMode gameMode;
    private Location location;
    private Collection<PotionEffect> effects;
    private boolean allowFlight;

    public static PlayerState capture(Player p) {
        PlayerState s = new PlayerState();
        s.contents = p.getInventory().getContents().clone();
        s.health = p.getHealth();
        s.food = p.getFoodLevel();
        s.saturation = p.getSaturation();
        s.level = p.getLevel();
        s.exp = p.getExp();
        s.gameMode = p.getGameMode();
        s.location = p.getLocation().clone();
        s.effects = new ArrayList<>(p.getActivePotionEffects());
        s.allowFlight = p.getAllowFlight();
        return s;
    }

    public void restore(Player p, Location override) {
        p.setFireTicks(0);
        p.setFallDistance(0);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        p.getInventory().clear();
        p.getInventory().setContents(contents);
        for (PotionEffect e : effects) p.addPotionEffect(e);
        double max = p.getAttribute(Attribute.MAX_HEALTH) != null
                ? p.getAttribute(Attribute.MAX_HEALTH).getValue() : 20.0;
        p.setHealth(Math.max(1.0, Math.min(health, max)));
        p.setFoodLevel(food);
        p.setSaturation(saturation);
        p.setLevel(level);
        p.setExp(exp);
        p.setGameMode(gameMode);
        p.setAllowFlight(allowFlight);
        p.setMaximumNoDamageTicks(20);
        p.teleport(override != null ? override : location);
        p.updateInventory();
    }

    public void save(File f) throws IOException {
        YamlConfiguration y = new YamlConfiguration();
        y.set("contents", Base64.getEncoder().encodeToString(ItemStack.serializeItemsAsBytes(contents)));
        y.set("health", health);
        y.set("food", food);
        y.set("saturation", (double) saturation);
        y.set("level", level);
        y.set("exp", (double) exp);
        y.set("gamemode", gameMode.name());
        y.set("location", location);
        y.set("effects", new ArrayList<>(effects));
        y.set("flight", allowFlight);
        f.getParentFile().mkdirs();
        y.save(f);
    }

    public static PlayerState load(File f) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        PlayerState s = new PlayerState();
        s.contents = ItemStack.deserializeItemsFromBytes(Base64.getDecoder().decode(y.getString("contents", "")));
        s.health = y.getDouble("health", 20);
        s.food = y.getInt("food", 20);
        s.saturation = (float) y.getDouble("saturation", 5);
        s.level = y.getInt("level");
        s.exp = (float) y.getDouble("exp");
        try {
            s.gameMode = GameMode.valueOf(y.getString("gamemode", "SURVIVAL"));
        } catch (IllegalArgumentException e) {
            s.gameMode = GameMode.SURVIVAL;
        }
        s.location = y.getLocation("location");
        List<PotionEffect> fx = new ArrayList<>();
        List<?> raw = y.getList("effects");
        if (raw != null) for (Object o : raw) if (o instanceof PotionEffect pe) fx.add(pe);
        s.effects = fx;
        s.allowFlight = y.getBoolean("flight");
        return s;
    }
}
