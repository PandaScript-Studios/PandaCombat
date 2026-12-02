package dev.pandascript.pandacombat.listener;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.PlayerCombatTagEvent;
import dev.pandascript.pandacombat.config.Settings;
import dev.pandascript.pandacombat.logger.LoggerManager;
import dev.pandascript.pandacombat.stats.Profile;
import dev.pandascript.pandacombat.stats.Profiles;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.tag.Tag;
import dev.pandascript.pandacombat.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** Loading players, combat logging on quit, and putting things back on join. */
public final class ConnectionListener implements Listener {

    private record Kick(String cause, String reason) {
    }

    private final PandaCombatPlugin plugin;
    private final Map<UUID, Kick> kicks = new ConcurrentHashMap<>();

    public ConnectionListener(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) {
        if (e.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        try {
            if (plugin.loggers().heldOff(e.getUniqueId())) {
                plugin.getLogger().warning(e.getName() + " has a killed combat logger, but another server holds server-name '"
                        + plugin.serverName().name() + "'; refusing the login until this server has its name back.");
                e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, plugin.msg().get("login-failed"));
                return;
            }
            load(e.getUniqueId(), e.getName());
        } catch (SQLException | IllegalStateException ex) {
            plugin.getLogger().log(Level.SEVERE, "Could not load " + e.getName() + " from the database; refusing the login", ex);
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER, plugin.msg().get("login-failed"));
        }
    }

    /**
     * Loads a player's profile and saved tag. Not on a game thread. The tag is only read here and deleted once the
     * player is in the world, so a login that is refused or abandoned before joining doesn't lose it.
     */
    public void load(UUID uuid, String name) throws SQLException {
        // A quick rejoin must see the writes from the last quit (stats, applied loggers).
        plugin.storage().flush();
        Storage.PlayerRow row = plugin.storage().loadPlayer(uuid, name);
        long now = System.currentTimeMillis();
        // In place before the tag is read: a session of this player that quits from here on hands its tag over.
        plugin.profiles().loaded(uuid, new Profiles.Joining(new Profile(row), null, now, now));
        // One that quit before has its tag write queued; wait for it.
        plugin.storage().flush();
        now = System.currentTimeMillis();
        Storage.SavedTag tag = plugin.storage().readTag(uuid, now);
        if (tag != null) {
            plugin.profiles().fillTag(uuid, tag, now);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent e) {
        joined(e.getPlayer());
    }

    /** Sets up a player who is now in the world. Player's thread. */
    public void joined(Player player) {
        Profiles.Joining data = plugin.profiles().join(player.getUniqueId(), System.currentTimeMillis());
        if (data == null) {
            // Prelogin's data is missing or too old (a very long login): load it now, on this thread.
            try {
                load(player.getUniqueId(), player.getName());
            } catch (SQLException | IllegalStateException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not load " + player.getName() + "; kicking them so nothing is lost", e);
                plugin.pendingKicks().kick(player);
                return;
            }
            data = plugin.profiles().join(player.getUniqueId(), System.currentTimeMillis());
        }
        LoggerManager.JoinResult loggers = plugin.loggers().onJoin(player);
        if (loggers == LoggerManager.JoinResult.FAILED) {
            return;
        }
        Storage.SavedTag saved = data.tag();
        plugin.storage().deleteTag(player.getUniqueId());
        if (loggers == LoggerManager.JoinResult.NONE && saved != null) {
            Player opponent = saved.opponent() == null ? null : Bukkit.getPlayer(saved.opponent());
            plugin.combat().tag(player, opponent, saved.opponentName(), PlayerCombatTagEvent.Cause.RESTORED, saved.remainingMs());
        }
        plugin.protection().start(player);
        plugin.effects().strip(player);
        String newer = plugin.updates() == null ? null : plugin.updates().newer();
        if (newer != null && player.hasPermission("pandacombat.admin")) {
            plugin.msg().send(player, "update-available", "version", newer,
                    "current", plugin.getPluginMeta().getVersion());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKick(PlayerKickEvent e) {
        kicks.put(e.getPlayer().getUniqueId(), new Kick(e.getCause().name(), Text.plain(e.reason()).toLowerCase(Locale.ROOT)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        UUID uuid = player.getUniqueId();
        Kick kick = kicks.remove(uuid);
        boolean beingKicked = plugin.pendingKicks().remove(uuid);
        Tag tag = plugin.combat().get(uuid);
        if (tag != null) {
            // A player PandaCombat itself is kicking isn't combat logging; their tag is still saved.
            Settings.Punishment punishment = beingKicked || Bukkit.isStopping() || exempt(kick, e.getReason())
                    ? Settings.Punishment.NONE : plugin.settings().punishment;
            if (punishment == Settings.Punishment.NPC) {
                LoggerManager.SpawnResult result = plugin.loggers().spawn(player);
                if (result == LoggerManager.SpawnResult.SPAWNED) {
                    Bukkit.getServer().sendMessage(plugin.msg().get("combat-logged-npc", "player", player.getName(),
                            "seconds", String.valueOf(plugin.settings().npcSeconds)));
                } else if (result == LoggerManager.SpawnResult.FAILED) {
                    punishment = Settings.Punishment.KILL;
                }
            }
            if (punishment == Settings.Punishment.KILL) {
                Bukkit.getServer().sendMessage(plugin.msg().get("combat-logged-kill", "player", player.getName()));
                player.setHealth(0);
            }
            Tag left = plugin.combat().detach(player);
            if (left != null) {
                long remaining = left.remaining(System.currentTimeMillis());
                if (remaining > 0) {
                    Storage.SavedTag saved = new Storage.SavedTag(remaining, left.opponent(), left.opponentName());
                    plugin.storage().saveTag(uuid, saved);
                    plugin.profiles().leftWhileJoining(uuid, saved, System.currentTimeMillis());
                }
            }
        }
        plugin.protection().forget(player);
        plugin.zones().forget(player);
        plugin.itemRules().clear(player);
        plugin.profiles().quit(uuid);
    }

    private boolean exempt(Kick kick, PlayerQuitEvent.QuitReason reason) {
        Settings s = plugin.settings();
        boolean timedOut = reason == PlayerQuitEvent.QuitReason.TIMED_OUT || (kick != null && "TIMEOUT".equals(kick.cause()));
        if (timedOut && s.exemptTimeout) {
            return true;
        }
        if (kick == null) {
            return false;
        }
        if (s.exemptKickCauses.contains(kick.cause())) {
            return true;
        }
        for (String text : s.exemptKickReasons) {
            if (kick.reason().contains(text)) {
                return true;
            }
        }
        return false;
    }
}
