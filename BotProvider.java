package com.craftwar.practice;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/** Motor que crea y controla el cuerpo de un bot (Mannequin de Paper, o NPC de Citizens como alternativa). */
interface BotProvider {
    String name();
    LivingEntity spawn(String name, Location loc, String skin);
    void equip(UUID id, ItemStack[] armor, ItemStack hand);
    void face(UUID id, Location target);
    void move(UUID id, double vx, double vy, double vz);
    void destroy(UUID id);
    void destroyAll();
}
