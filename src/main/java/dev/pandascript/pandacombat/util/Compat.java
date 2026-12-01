package dev.pandascript.pandacombat.util;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;

/** Lookups whose names or types changed between 1.20.6 and 26.x, done by key so one jar runs on all of them. */
public final class Compat {

    private static final Attribute MAX_HEALTH = attribute("max_health", "generic.max_health");
    private static final boolean MANNEQUIN = classExists("org.bukkit.entity.Mannequin");

    private Compat() {
    }

    public static AttributeInstance maxHealth(LivingEntity e) {
        return MAX_HEALTH == null ? null : e.getAttribute(MAX_HEALTH);
    }

    /** Mannequins (player-shaped NPC entities) exist from Minecraft 1.21.9. */
    public static boolean hasMannequin() {
        return MANNEQUIN;
    }

    /** A material by its id ("ender_pearl"), or null if this server's Minecraft version has no such item. */
    public static Material material(String id) {
        return Material.matchMaterial(id.toLowerCase(Locale.ROOT));
    }

    /** A potion effect by its id ("strength"), or null if unknown. */
    @SuppressWarnings("deprecation")
    public static PotionEffectType effect(String id) {
        NamespacedKey key = NamespacedKey.fromString(id.toLowerCase(Locale.ROOT));
        return key == null ? null : PotionEffectType.getByKey(key);
    }

    private static Attribute attribute(String... keys) {
        for (String k : keys) {
            Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(k));
            if (a != null) {
                return a;
            }
        }
        return null;
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name, false, Compat.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
