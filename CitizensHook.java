package com.craftwar.practice;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Única clase que habla con Citizens. Usa reflexión: el plugin compila SIN Citizens
 * y solo lo necesita en el servidor para que funcionen los bots.
 */
final class CitizensHook implements BotProvider {
    private final Object registry;
    private final Class<?> slotClass;
    private final Method createNPC, deregisterAll, setProtected, spawn, getEntity, destroy, faceLocation, isSpawned;
    private final Method getOrAddTrait, setSkinName, eqSet;
    private final Class<?> skinClass, equipmentClass;
    private final Map<UUID, Object> npcs = new HashMap<>();

    CitizensHook() throws Exception {
        Class<?> api = Class.forName("net.citizensnpcs.api.CitizensAPI");
        Class<?> storeClass = Class.forName("net.citizensnpcs.api.npc.NPCDataStore");
        Class<?> memStore = Class.forName("net.citizensnpcs.api.npc.MemoryNPCDataStore");
        Class<?> registryClass = Class.forName("net.citizensnpcs.api.npc.NPCRegistry");
        Class<?> npcClass = Class.forName("net.citizensnpcs.api.npc.NPC");
        Object store = memStore.getDeclaredConstructor().newInstance();
        Object reg;
        try {
            reg = api.getMethod("createAnonymousNPCRegistry", storeClass).invoke(null, store);
        } catch (NoSuchMethodException e) {
            reg = api.getMethod("createNamedNPCRegistry", String.class, storeClass).invoke(null, "craftwarpractice", store);
        }
        registry = reg;
        createNPC = registryClass.getMethod("createNPC", EntityType.class, String.class);
        deregisterAll = registryClass.getMethod("deregisterAll");
        setProtected = npcClass.getMethod("setProtected", boolean.class);
        spawn = npcClass.getMethod("spawn", Location.class);
        getEntity = npcClass.getMethod("getEntity");
        destroy = npcClass.getMethod("destroy");
        faceLocation = npcClass.getMethod("faceLocation", Location.class);
        isSpawned = npcClass.getMethod("isSpawned");
        getOrAddTrait = npcClass.getMethod("getOrAddTrait", Class.class);
        skinClass = Class.forName("net.citizensnpcs.trait.SkinTrait");
        setSkinName = skinClass.getMethod("setSkinName", String.class);
        equipmentClass = Class.forName("net.citizensnpcs.api.trait.trait.Equipment");
        slotClass = Class.forName("net.citizensnpcs.api.trait.trait.Equipment$EquipmentSlot");
        eqSet = equipmentClass.getMethod("set", slotClass, ItemStack.class);
    }

    @Override
    public String name() { return "Citizens"; }

    @Override
    public LivingEntity spawn(String name, Location loc, String skin) {
        try {
            Object npc = createNPC.invoke(registry, EntityType.PLAYER, name);
            setProtected.invoke(npc, false);
            if (skin != null && !skin.isEmpty()) {
                try {
                    Object trait = getOrAddTrait.invoke(npc, skinClass);
                    setSkinName.invoke(trait, skin);
                } catch (Throwable ignored) { }
            }
            spawn.invoke(npc, loc);
            Object e = getEntity.invoke(npc);
            if (!(e instanceof Player p)) {
                destroy.invoke(npc);
                return null;
            }
            npcs.put(((Entity) e).getUniqueId(), npc);
            return p;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void equipSlot(Object eq, String slot, ItemStack item) throws Exception {
        if (item != null) eqSet.invoke(eq, Enum.valueOf((Class) slotClass, slot), item);
    }

    @Override
    public void equip(UUID id, ItemStack[] armor, ItemStack hand) {
        Object npc = npcs.get(id);
        if (npc == null) return;
        try {
            Object eq = getOrAddTrait.invoke(npc, equipmentClass);
            if (armor != null) {
                equipSlot(eq, "BOOTS", armor[0]);
                equipSlot(eq, "LEGGINGS", armor[1]);
                equipSlot(eq, "CHESTPLATE", armor[2]);
                equipSlot(eq, "HELMET", armor[3]);
            }
            equipSlot(eq, "HAND", hand);
        } catch (Throwable ignored) { }
    }

    @Override
    public void face(UUID id, Location target) {
        Object npc = npcs.get(id);
        if (npc == null) return;
        try {
            if ((Boolean) isSpawned.invoke(npc)) faceLocation.invoke(npc, target);
        } catch (Throwable ignored) { }
    }

    @Override
    public void move(UUID id, double vx, double vy, double vz) {
        Object npc = npcs.get(id);
        if (npc == null) return;
        try {
            if (!(Boolean) isSpawned.invoke(npc)) return;
            ((Entity) getEntity.invoke(npc)).setVelocity(new Vector(vx, vy, vz));
        } catch (Throwable ignored) { }
    }

    @Override
    public void destroy(UUID id) {
        Object npc = npcs.remove(id);
        if (npc == null) return;
        try {
            destroy.invoke(npc);
        } catch (Throwable ignored) { }
    }

    @Override
    public void destroyAll() {
        for (Object npc : npcs.values()) {
            try {
                destroy.invoke(npc);
            } catch (Throwable ignored) { }
        }
        npcs.clear();
        try {
            deregisterAll.invoke(registry);
        } catch (Throwable ignored) { }
    }
}
