package dev.pandascript.pandacombat.api;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.stats.Profile;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.tag.Tag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * PandaCombat for other plugins. Get it from the services manager:
 * <pre>{@code
 * PandaCombatApi combat = Bukkit.getServicesManager().load(PandaCombatApi.class);
 * }</pre>
 *
 * <p>Thread rules: lookups by UUID ({@link #isTagged}, {@link #secondsLeft}, {@link #opponent}, {@link #isProtected},
 * {@link #hasPvpOn}, {@link #stats}) are safe from any thread. Methods that take a {@link Player} must run on the
 * thread that owns that player (the main thread on Paper; the player's region thread or
 * {@code player.getScheduler()} on Folia). {@link #isSafeZone} must run on the thread that owns the location.
 */
public final class PandaCombatApi {

    private final PandaCombatPlugin plugin;

    public PandaCombatApi(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isTagged(@NotNull UUID player) {
        return plugin.combat().isTagged(player);
    }

    /** Seconds left on the player's tag, rounded up; 0 if not tagged. */
    public int secondsLeft(@NotNull UUID player) {
        Tag tag = plugin.combat().get(player);
        return tag == null ? 0 : tag.secondsLeft(System.currentTimeMillis());
    }

    /** The last player who fought this player during their current tag, or null. */
    public @Nullable UUID opponent(@NotNull UUID player) {
        Tag tag = plugin.combat().get(player);
        return tag == null ? null : tag.opponent();
    }

    /**
     * Tags or refreshes a player for {@code seconds}, firing {@link PlayerCombatTagEvent} with cause API.
     * Returns false if the event was cancelled or the player is offline.
     */
    public boolean tag(@NotNull Player player, @Nullable Player opponent, int seconds) {
        if (seconds <= 0) {
            throw new IllegalArgumentException("seconds must be above 0");
        }
        return plugin.combat().tag(player, opponent, opponent == null ? null : opponent.getName(),
                PlayerCombatTagEvent.Cause.API, seconds * 1000L);
    }

    /** Ends a player's tag, firing {@link PlayerCombatUntagEvent} with reason API. False if they weren't tagged. */
    public boolean untag(@NotNull Player player) {
        return plugin.combat().untag(player, PlayerCombatUntagEvent.Reason.API);
    }

    /** True while an online player has newbie protection. */
    public boolean isProtected(@NotNull UUID player) {
        Profile p = plugin.profiles().get(player);
        return p != null && p.protectedNow();
    }

    /** The online player's own PvP switch (/pvp). Forced-PvP worlds ignore it. */
    public boolean hasPvpOn(@NotNull UUID player) {
        Profile p = plugin.profiles().get(player);
        return p == null || p.pvp();
    }

    /** True if the location is in a built-in safe zone or a WorldGuard region with pvp deny. */
    public boolean isSafeZone(@NotNull Location location) {
        return plugin.zones().isSafe(location);
    }

    /** A player's stats, online or not; completes with null for a player PandaCombat has never seen. */
    public @NotNull CompletableFuture<CombatStats> stats(@NotNull UUID player) {
        Profile online = plugin.profiles().get(player);
        if (online != null) {
            return CompletableFuture.completedFuture(online.stats());
        }
        CompletableFuture<CombatStats> out = new CompletableFuture<>();
        Bukkit.getAsyncScheduler().runNow(plugin, t -> {
            try {
                Storage.PlayerRow row = plugin.storage().findPlayer(player);
                out.complete(row == null ? null : row.stats());
            } catch (Exception e) {
                out.completeExceptionally(e);
            }
        });
        return out;
    }
}
