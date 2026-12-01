package dev.pandascript.pandacombat.tag;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;

import java.util.UUID;

/** Works out which player is behind a hit: melee, projectiles, potions, and explosions players set off. */
public final class Attribution implements Listener {

    private record Spot(UUID world, int x, int y, int z) {
    }

    private static final long REMEMBER_MS = 3000;
    private static final int ANCHOR_REACH = 12;

    private final PandaCombatPlugin plugin;
    private final RecentSources<UUID> crystals = new RecentSources<>(REMEMBER_MS, 256);
    private final RecentSources<Spot> anchors = new RecentSources<>(REMEMBER_MS, 256);

    public Attribution(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    /** Citizens-style NPCs are Player objects with "NPC" metadata; they are never tagged or protected. */
    public static boolean isNpc(Player player) {
        return player.hasMetadata("NPC");
    }

    /** The player responsible for this damage, or null. */
    public Player attacker(EntityDamageEvent e) {
        long now = System.currentTimeMillis();
        if (e instanceof EntityDamageByEntityEvent by) {
            Entity damager = by.getDamager();
            if (damager instanceof Player p) {
                return p;
            }
            if (damager instanceof Projectile projectile) {
                return projectile.getShooter() instanceof Player p ? p : null;
            }
            if (damager instanceof AreaEffectCloud cloud) {
                return cloud.getSource() instanceof Player p ? p : null;
            }
            if (damager instanceof TNTPrimed tnt) {
                return plugin.settings().tagTnt && tnt.getSource() instanceof Player p ? p : null;
            }
            if (damager instanceof EnderCrystal crystal && plugin.settings().tagCrystal) {
                return online(crystals.find(crystal.getUniqueId()::equals, now));
            }
            return null;
        }
        if (e instanceof EntityDamageByBlockEvent && e.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION
                && plugin.settings().tagAnchor) {
            Location at = e.getEntity().getLocation();
            UUID world = at.getWorld().getUID();
            return online(anchors.find(s -> s.world().equals(world)
                    && Math.abs(s.x() - at.getBlockX()) <= ANCHOR_REACH
                    && Math.abs(s.y() - at.getBlockY()) <= ANCHOR_REACH
                    && Math.abs(s.z() - at.getBlockZ()) <= ANCHOR_REACH, now));
        }
        return null;
    }

    /** Remembers who hit an end crystal, since the crystal then explodes on its own. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalHit(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof EnderCrystal crystal) {
            Player p = attacker(e);
            if (p != null) {
                crystals.put(crystal.getUniqueId(), p.getUniqueId(), System.currentTimeMillis());
            }
        }
    }

    /** Remembers who used a respawn anchor where anchors explode (outside the nether). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onAnchor(PlayerInteractEvent e) {
        Block block = e.getClickedBlock();
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || block == null || block.getType() != Material.RESPAWN_ANCHOR
                || e.useInteractedBlock() == Event.Result.DENY || block.getWorld().getEnvironment() == World.Environment.NETHER) {
            return;
        }
        anchors.put(new Spot(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ()),
                e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    private static Player online(UUID uuid) {
        return uuid == null ? null : Bukkit.getPlayer(uuid);
    }
}
