package com.craftwar.practice;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.profile.PlayerTextures;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Bots con la entidad Mannequin de Paper (1.21.9+): modelo de jugador con skin, equipo,
 * vida real, knockback, animación de golpe y de caminar. No usa NMS ni plugins externos.
 */
final class MannequinHook implements BotProvider {
    /** Personajes por defecto de Minecraft; el valor indica si usan el modelo de brazos finos (slim). */
    private static final Map<String, Boolean> DEFAULT_SKINS = Map.of(
            "steve", false, "alex", true, "ari", false, "efe", true, "kai", false,
            "makena", true, "noor", true, "sunny", false, "zuri", false);

    private final Map<UUID, Mannequin> bots = new HashMap<>();
    private final boolean defaultSkins;

    MannequinHook(boolean defaultSkins) {
        this.defaultSkins = defaultSkins;
        // Si la API no existe (servidor antiguo) esto lanza un error y el plugin usa otra opción.
        Mannequin.class.getName();
        ResolvableProfile.class.getName();
    }

    @Override
    public String name() { return "Mannequin (Paper)"; }

    @Override
    public LivingEntity spawn(String name, Location loc, String skin) {
        try {
            final String key = skin == null ? null : skin.toLowerCase();
            final Boolean slim = (defaultSkins && key != null) ? DEFAULT_SKINS.get(key) : null;
            final String skinName = (skin != null && skin.matches("[!-~]{1,16}")) ? skin
                    : (name.matches("[!-~]{1,16}") ? name : null);
            Mannequin mq = loc.getWorld().spawn(loc, Mannequin.class, m -> {
                m.setPersistent(false);
                m.setRemoveWhenFarAway(false);
                m.setImmovable(false);
                m.setInvulnerable(false);
                m.setCanPickupItems(false);
                m.setDescription(null);
                m.customName(Component.text(name));
                m.setCustomNameVisible(true);
                AttributeInstance hp = m.getAttribute(Attribute.MAX_HEALTH);
                if (hp != null) hp.setBaseValue(20.0);
                m.setHealth(20.0);
                try {
                    ResolvableProfile.Builder pb = ResolvableProfile.resolvableProfile();
                    if (slim != null) {
                        final boolean sl = slim;
                        pb.skinPatch(sp -> sp.body(Key.key("minecraft", "entity/player/" + (sl ? "slim" : "wide") + "/" + key))
                                .model(sl ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC));
                    } else if (skinName != null) {
                        pb.name(skinName);
                    }
                    m.setProfile(pb.build());
                } catch (Throwable ignored) { }
            });
            bots.put(mq.getUniqueId(), mq);
            return mq;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void equip(UUID id, ItemStack[] armor, ItemStack hand) {
        Mannequin m = bots.get(id);
        if (m == null) return;
        EntityEquipment eq = m.getEquipment();
        if (eq == null) return;
        if (armor != null) {
            eq.setBoots(armor[0]);
            eq.setLeggings(armor[1]);
            eq.setChestplate(armor[2]);
            eq.setHelmet(armor[3]);
        }
        if (hand != null) eq.setItemInMainHand(hand);
    }

    @Override
    public void face(UUID id, Location target) {
        Mannequin m = bots.get(id);
        if (m == null || !m.isValid()) return;
        Location eye = m.getLocation().add(0, 1.62, 0);
        Vector d = target.toVector().subtract(eye.toVector());
        if (d.lengthSquared() < 1e-6) return;
        eye.setDirection(d);
        m.setRotation(eye.getYaw(), eye.getPitch());
        m.setBodyYaw(eye.getYaw());
    }

    @Override
    public void move(UUID id, double vx, double vy, double vz) {
        Mannequin m = bots.get(id);
        if (m == null || !m.isValid()) return;
        m.setVelocity(new Vector(vx, vy, vz));
    }

    @Override
    public void destroy(UUID id) {
        Mannequin m = bots.remove(id);
        if (m != null && m.isValid()) m.remove();
    }

    @Override
    public void destroyAll() {
        for (Mannequin m : bots.values()) {
            if (m.isValid()) m.remove();
        }
        bots.clear();
    }
}
