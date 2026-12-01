package dev.pandascript.pandacombat.rules;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** Banned potion effects: nobody gets them, from any source, unless they have the effect's bypass permission. */
public final class EffectBans implements Listener {

    private final PandaCombatPlugin plugin;

    public EffectBans(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEffect(EntityPotionEffectEvent e) {
        if (!(e.getEntity() instanceof Player player) || e.getNewEffect() == null) {
            return;
        }
        if (e.getAction() != EntityPotionEffectEvent.Action.ADDED && e.getAction() != EntityPotionEffectEvent.Action.CHANGED) {
            return;
        }
        if (banned(player, e.getNewEffect().getType())) {
            e.setCancelled(true);
        }
    }

    /** Removes banned effects a player already has (on join, and after a config reload). Player's thread. */
    public void strip(Player player) {
        for (PotionEffect effect : player.getActivePotionEffects()) {
            if (banned(player, effect.getType())) {
                player.removePotionEffect(effect.getType());
            }
        }
    }

    private boolean banned(Player player, PotionEffectType type) {
        return plugin.settings().bannedEffects.contains(type)
                && !player.hasPermission("pandacombat.bypass.effect." + type.getKey().getKey());
    }
}
