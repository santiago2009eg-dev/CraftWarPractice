package com.craftwar.practice;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Husk;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Motor de reserva que funciona en cualquier versión de Paper y sin plugins extra:
 * el cuerpo del bot es un Husk (humanoide, no se quema al sol) con la IA vanilla apagada
 * (setAware(false)). Lo movemos y lo hacemos pelear nosotros; recibe daño y knockback reales.
 * No tiene skin de jugador, pero lleva el equipo del kit.
 */
final class MobBodyHook implements BotProvider {
    private final Map<UUID, Husk> bots = new HashMap<>();

    @Override
    public String name() { return "Cuerpo de mob (Husk)"; }

    @Override
    public LivingEntity spawn(String name, Location loc, String skin) {
        try {
            Husk h = loc.getWorld().spawn(loc, Husk.class, z -> {
                z.setPersistent(false);
                z.setRemoveWhenFarAway(false);
                z.setAdult();
                z.setCanPickupItems(false);
                z.setShouldBurnInDay(false);
                z.setCanBreakDoors(false);
                z.setAware(false);
                z.setSilent(true);
                z.customName(Component.text(name));
                z.setCustomNameVisible(true);
                AttributeInstance hp = z.getAttribute(Attribute.MAX_HEALTH);
                if (hp != null) hp.setBaseValue(20.0);
                z.setHealth(20.0);
                AttributeInstance kr = z.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
                if (kr != null) kr.setBaseValue(0.0);
            });
            bots.put(h.getUniqueId(), h);
            return h;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void equip(UUID id, ItemStack[] armor, ItemStack hand) {
        Husk h = bots.get(id);
        if (h == null) return;
        EntityEquipment eq = h.getEquipment();
        if (eq == null) return;
        if (armor != null) {
            eq.setBoots(armor[0]);
            eq.setLeggings(armor[1]);
            eq.setChestplate(armor[2]);
            eq.setHelmet(armor[3]);
        }
        if (hand != null) eq.setItemInMainHand(hand);
        eq.setHelmetDropChance(0f);
        eq.setChestplateDropChance(0f);
        eq.setLeggingsDropChance(0f);
        eq.setBootsDropChance(0f);
        eq.setItemInMainHandDropChance(0f);
    }

    @Override
    public void face(UUID id, Location target) {
        Husk h = bots.get(id);
        if (h == null || !h.isValid()) return;
        try {
            Location eye = h.getLocation().add(0, 1.62, 0);
            Vector d = target.toVector().subtract(eye.toVector());
            if (d.lengthSquared() < 1e-6) return;
            eye.setDirection(d);
            h.setRotation(eye.getYaw(), eye.getPitch());
            try {
                h.setBodyYaw(eye.getYaw());
            } catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
    }

    @Override
    public void move(UUID id, double vx, double vy, double vz) {
        Husk h = bots.get(id);
        if (h == null || !h.isValid()) return;
        h.setVelocity(new Vector(vx, vy, vz));
    }

    @Override
    public void destroy(UUID id) {
        Husk h = bots.remove(id);
        if (h != null && h.isValid()) h.remove();
    }

    @Override
    public void destroyAll() {
        for (Husk h : bots.values()) {
            if (h.isValid()) h.remove();
        }
        bots.clear();
    }
}
