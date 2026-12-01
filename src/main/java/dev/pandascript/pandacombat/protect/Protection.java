package dev.pandascript.pandacombat.protect;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.PvpToggleEvent;
import dev.pandascript.pandacombat.stats.Profile;
import dev.pandascript.pandacombat.tag.Attribution;
import dev.pandascript.pandacombat.util.Sched;
import dev.pandascript.pandacombat.util.Text;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Statistic;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Newbie protection, the per-player PvP switch, and PvP inside built-in safe zones. Stops player-caused damage
 * between players when any of them says no.
 */
public final class Protection implements Listener {

    private static final long MESSAGE_GAP_MS = 1000;

    private static final class Watch {
        Sched.Cancellable timer;
        BossBar bar;
    }

    private final PandaCombatPlugin plugin;
    private final Attribution attribution;
    private final Map<UUID, Watch> watches = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastMessage = new ConcurrentHashMap<>();

    public Protection(PandaCombatPlugin plugin, Attribution attribution) {
        this.plugin = plugin;
        this.attribution = attribution;
    }

    // ---- newbie protection (player's thread)

    public long secondsLeft(Player player) {
        Profile profile = plugin.profiles().get(player.getUniqueId());
        if (!plugin.settings().protection || profile == null) {
            return 0;
        }
        return ProtectionClock.secondsLeft(player.getStatistic(Statistic.PLAY_ONE_MINUTE),
                plugin.settings().protectionMinutes, profile.protectionEnded());
    }

    /** Starts watching a joining player's protection: boss bar and the end of it. */
    public void start(Player player) {
        stop(player);
        Profile profile = plugin.profiles().get(player.getUniqueId());
        if (profile == null) {
            return;
        }
        long left = secondsLeft(player);
        profile.protectedNow(left > 0);
        if (left <= 0) {
            return;
        }
        plugin.msg().send(player, "protection-start", "time", Text.duration(left));
        Watch w = new Watch();
        watches.put(player.getUniqueId(), w);
        w.timer = plugin.sched().entityTimer(player, 1, 20, () -> tick(player, w));
    }

    private void tick(Player player, Watch w) {
        Profile profile = plugin.profiles().get(player.getUniqueId());
        long left = secondsLeft(player);
        if (profile == null || left <= 0) {
            boolean naturally = profile != null && !profile.protectionEnded();
            stop(player);
            if (profile != null) {
                profile.protectedNow(false);
            }
            if (naturally) {
                plugin.msg().send(player, "protection-over");
            }
            return;
        }
        profile.protectedNow(true);
        if (!plugin.settings().protectionBossbar || !plugin.msg().enabled("protection-bossbar")) {
            return;
        }
        float progress = Math.min(1f, (float) left / (plugin.settings().protectionMinutes * 60f));
        var title = plugin.msg().get("protection-bossbar", "time", Text.duration(left));
        if (w.bar == null) {
            w.bar = BossBar.bossBar(title, progress, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
            player.showBossBar(w.bar);
        } else {
            w.bar.name(title);
            w.bar.progress(progress);
        }
    }

    public void stop(Player player) {
        Watch w = watches.remove(player.getUniqueId());
        if (w == null) {
            return;
        }
        if (w.timer != null) {
            w.timer.cancel();
        }
        if (w.bar != null) {
            player.hideBossBar(w.bar);
        }
    }

    /** Ends a player's protection for good (/pvp). Returns false if they weren't protected. */
    public boolean endEarly(Player player) {
        Profile profile = plugin.profiles().get(player.getUniqueId());
        if (profile == null || secondsLeft(player) <= 0) {
            return false;
        }
        profile.endProtection();
        plugin.storage().endProtection(player.getUniqueId());
        stop(player);
        return true;
    }

    // ---- PvP switch (player's thread)

    public enum ToggleResult { DONE, DISABLED, TAGGED, COOLDOWN, CANCELLED, UNCHANGED }

    public ToggleResult setPvp(Player player, boolean on) {
        Profile profile = plugin.profiles().get(player.getUniqueId());
        if (!plugin.settings().pvpToggle || profile == null) {
            return ToggleResult.DISABLED;
        }
        if (profile.pvp() == on) {
            return ToggleResult.UNCHANGED;
        }
        if (!on && plugin.combat().isTagged(player.getUniqueId())) {
            return ToggleResult.TAGGED;
        }
        if (cooldownLeft(player) > 0) {
            return ToggleResult.COOLDOWN;
        }
        PvpToggleEvent event = new PvpToggleEvent(player, on);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return ToggleResult.CANCELLED;
        }
        profile.pvp(on);
        plugin.storage().setPvp(player.getUniqueId(), on);
        return ToggleResult.DONE;
    }

    public long cooldownLeft(Player player) {
        Profile profile = plugin.profiles().get(player.getUniqueId());
        return profile == null ? 0 : ProtectionClock.toggleCooldownLeft(profile.lastPvpToggle(),
                plugin.settings().pvpToggleCooldown, System.currentTimeMillis());
    }

    // ---- stopping damage

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = attribution.attacker(e);
        if (attacker == null || attacker.equals(victim) || Attribution.isNpc(victim) || Attribution.isNpc(attacker)) {
            return;
        }
        String reason = blockReason(attacker, victim);
        if (reason != null) {
            e.setCancelled(true);
            long now = System.currentTimeMillis();
            Long last = lastMessage.get(attacker.getUniqueId());
            if (last == null || now - last >= MESSAGE_GAP_MS) {
                lastMessage.put(attacker.getUniqueId(), now);
                plugin.msg().send(attacker, reason, "player", victim.getName());
            }
        }
    }

    /** The message key explaining why this hit is not allowed, or null if it is. Victim's thread. */
    private String blockReason(Player attacker, Player victim) {
        if (plugin.zones().builtInAt(victim.getLocation()) != null) {
            return "pvp-blocked-zone";
        }
        if (Bukkit.isOwnedByCurrentRegion(attacker)) {
            Location at = attacker.getLocation();
            if (plugin.zones().builtInAt(at) != null) {
                return "pvp-blocked-zone";
            }
        }
        if (plugin.settings().pvpForcedIn(victim.getWorld().getName())) {
            return null;
        }
        Profile a = plugin.profiles().get(attacker.getUniqueId());
        Profile v = plugin.profiles().get(victim.getUniqueId());
        if (a != null && a.protectedNow()) {
            return "pvp-blocked-self-protected";
        }
        if (v != null && v.protectedNow()) {
            return "pvp-blocked-protected";
        }
        if (a != null && !a.pvp()) {
            return "pvp-blocked-self-off";
        }
        if (v != null && !v.pvp()) {
            return "pvp-blocked-off";
        }
        return null;
    }

    public void forget(Player player) {
        stop(player);
        lastMessage.remove(player.getUniqueId());
    }
}
