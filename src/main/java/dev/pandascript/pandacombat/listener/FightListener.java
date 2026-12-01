package dev.pandascript.pandacombat.listener;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.PlayerCombatTagEvent;
import dev.pandascript.pandacombat.api.PlayerCombatUntagEvent;
import dev.pandascript.pandacombat.tag.Attribution;
import dev.pandascript.pandacombat.tag.Tag;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Tags players who hurt each other, and handles PvP deaths: stats, kill recap, untag. */
public final class FightListener implements Listener {

    private final PandaCombatPlugin plugin;
    private final Attribution attribution;

    public FightListener(PandaCombatPlugin plugin, Attribution attribution) {
        this.plugin = plugin;
        this.attribution = attribution;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = attribution.attacker(e);
        if (attacker == null || attacker.equals(victim) || Attribution.isNpc(victim) || Attribution.isNpc(attacker)) {
            return;
        }
        if (plugin.settings().tagVictim) {
            plugin.combat().tag(victim, attacker, PlayerCombatTagEvent.Cause.VICTIM);
        }
        if (plugin.settings().tagAttacker) {
            plugin.combat().onThreadOf(attacker, () -> plugin.combat().tag(attacker, victim, PlayerCombatTagEvent.Cause.ATTACKER));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Tag tag = plugin.combat().get(victim.getUniqueId());
        Player killer = victim.getKiller();
        if (killer == null && tag != null && tag.opponent() != null) {
            killer = Bukkit.getPlayer(tag.opponent());
        }
        if (killer != null && (killer.equals(victim) || Attribution.isNpc(killer))) {
            killer = null;
        }
        if (killer != null || tag != null) {
            plugin.stats().death(victim);
        }
        if (killer != null) {
            Player k = killer;
            plugin.combat().onThreadOf(k, () -> {
                plugin.stats().kill(k);
                if (plugin.settings().killRecap) {
                    recap(k, victim);
                }
            });
        }
        plugin.combat().untag(victim, PlayerCombatUntagEvent.Reason.DEATH);
    }

    /** Tells the victim how their killer stood. Killer's thread. */
    private void recap(Player killer, Player victim) {
        ItemStack weapon = killer.getInventory().getItemInMainHand();
        Component weaponName = weapon.getType() == Material.AIR ? plugin.msg().get("recap-fist") : name(weapon);
        List<Component> armour = new ArrayList<>();
        for (ItemStack piece : killer.getInventory().getArmorContents()) {
            if (piece != null && piece.getType() != Material.AIR) {
                armour.add(name(piece));
            }
        }
        Component armourText = armour.isEmpty() ? plugin.msg().get("recap-no-armour")
                : Component.join(net.kyori.adventure.text.JoinConfiguration.commas(true), armour);
        String hearts = String.format(Locale.ROOT, "%.1f", killer.getHealth() / 2);
        plugin.msg().send(victim, "recap", "killer", killer.getName(), "hearts", hearts, "weapon", weaponName, "armour", armourText);
    }

    private static Component name(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.displayName() != null) {
            return meta.displayName();
        }
        return Component.translatable(item.getType().translationKey());
    }
}
