package dev.pandascript.pandacombat.tag;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.PlayerCombatTagEvent;
import dev.pandascript.pandacombat.api.PlayerCombatUntagEvent;
import dev.pandascript.pandacombat.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who is in combat and for how long. Methods that take a {@link Player} must run on that player's thread;
 * lookups by UUID work from any thread.
 */
public final class CombatManager {

    private static final long TICK_PERIOD = 5;

    private final PandaCombatPlugin plugin;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();
    private final TimerDisplay display;

    public CombatManager(PandaCombatPlugin plugin) {
        this.plugin = plugin;
        this.display = new TimerDisplay(plugin);
    }

    public Tag get(UUID player) {
        return tags.get(player);
    }

    public boolean isTagged(UUID player) {
        return tags.containsKey(player);
    }

    public Settings.Display displayMode(Player player) {
        return display.modeFor(player);
    }

    /** Tags (or refreshes) a player for the configured duration. */
    public boolean tag(Player player, Player opponent, PlayerCombatTagEvent.Cause cause) {
        return tag(player, opponent, opponent == null ? null : opponent.getName(), cause,
                plugin.settings().tagSeconds * 1000L);
    }

    /**
     * Tags or refreshes a player. Fights (ATTACKER, VICTIM) respect disabled worlds and the bypass permission;
     * admin, API and restored tags don't.
     */
    public boolean tag(Player player, Player opponent, String opponentName, PlayerCombatTagEvent.Cause cause, long durationMs) {
        if (!player.isOnline()) {
            return false;
        }
        boolean fight = cause == PlayerCombatTagEvent.Cause.ATTACKER || cause == PlayerCombatTagEvent.Cause.VICTIM;
        if (fight && (plugin.settings().taggingDisabledIn(player.getWorld().getName())
                || player.hasPermission("pandacombat.bypass"))) {
            return false;
        }
        Tag existing = tags.get(player.getUniqueId());
        int seconds = (int) Math.max(1, (durationMs + 999) / 1000);
        PlayerCombatTagEvent event = new PlayerCombatTagEvent(player, opponent, seconds, cause, existing != null);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return false;
        }
        long ms = event.getDurationSeconds() == seconds ? durationMs : event.getDurationSeconds() * 1000L;
        long now = System.currentTimeMillis();
        UUID opponentId = opponent == null ? null : opponent.getUniqueId();
        if (existing != null) {
            existing.refresh(now, ms, opponentId, opponentName);
            return true;
        }
        Tag tag = new Tag(now, ms, opponentId, opponentName);
        tags.put(player.getUniqueId(), tag);
        String key = cause == PlayerCombatTagEvent.Cause.RESTORED ? "tag-restored" : "tagged";
        plugin.msg().send(player, key, "seconds", String.valueOf(tag.secondsLeft(now)),
                "opponent", opponentName == null ? "-" : opponentName);
        plugin.itemRules().onTagged(player);
        tag.ticker = plugin.sched().entityTimer(player, 1, TICK_PERIOD, () -> tick(player, tag));
        return true;
    }

    /** Ends a player's tag. Returns false if they weren't tagged. */
    public boolean untag(Player player, PlayerCombatUntagEvent.Reason reason) {
        Tag tag = tags.remove(player.getUniqueId());
        if (tag == null) {
            return false;
        }
        stop(player, tag);
        Bukkit.getPluginManager().callEvent(new PlayerCombatUntagEvent(player, reason));
        if (reason != PlayerCombatUntagEvent.Reason.DEATH) {
            plugin.msg().send(player, "untagged");
        }
        return true;
    }

    /** Takes a leaving player's tag out without events or messages, so it can be saved. */
    public Tag detach(Player player) {
        Tag tag = tags.remove(player.getUniqueId());
        if (tag != null) {
            stop(player, tag);
        }
        return tag;
    }

    /** Runs a task for a player on their own thread: now if this thread owns them, otherwise next tick. */
    public void onThreadOf(Player player, Runnable task) {
        if (Bukkit.isOwnedByCurrentRegion(player)) {
            task.run();
        } else {
            plugin.sched().entity(player, task);
        }
    }

    private void tick(Player player, Tag tag) {
        if (tags.get(player.getUniqueId()) != tag) {
            if (tag.ticker != null) {
                tag.ticker.cancel();
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (tag.expired(now)) {
            untag(player, PlayerCombatUntagEvent.Reason.EXPIRED);
            return;
        }
        display.update(player, tag, now);
        plugin.zones().guard(player);
    }

    private void stop(Player player, Tag tag) {
        if (tag.ticker != null) {
            tag.ticker.cancel();
        }
        display.clear(player, tag);
        plugin.zones().clearWall(player);
        plugin.itemRules().clear(player);
    }

    /** Every tag still running, for saving at shutdown. */
    public Map<UUID, Tag> all() {
        return tags;
    }
}
