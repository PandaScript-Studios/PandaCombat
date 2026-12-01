package dev.pandascript.pandacombat.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A player is about to be tagged, or have their tag refreshed. Fired on the thread that owns the player
 * (on Folia, the player's region thread). Cancel it to leave the player as they were.
 */
public final class PlayerCombatTagEvent extends PlayerEvent implements Cancellable {

    public enum Cause {
        /** The player hurt another player. */
        ATTACKER,
        /** Another player hurt the player. */
        VICTIM,
        /** The player rejoined with time left on a tag saved when they left. */
        RESTORED,
        /** An admin used /combat tag. */
        COMMAND,
        /** Another plugin, through {@link PandaCombatApi#tag}. */
        API
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Player opponent;
    private final Cause cause;
    private final boolean refresh;
    private int seconds;
    private boolean cancelled;

    public PlayerCombatTagEvent(@NotNull Player player, @Nullable Player opponent, int seconds, @NotNull Cause cause,
                                boolean refresh) {
        super(player);
        this.opponent = opponent;
        this.seconds = seconds;
        this.cause = cause;
        this.refresh = refresh;
    }

    /** The other player in the fight, if known and online. */
    public @Nullable Player getOpponent() {
        return opponent;
    }

    public @NotNull Cause getCause() {
        return cause;
    }

    /** True if the player was already tagged and this refreshes the timer. */
    public boolean isRefresh() {
        return refresh;
    }

    /** How long the tag lasts from now. */
    public int getDurationSeconds() {
        return seconds;
    }

    public void setDurationSeconds(int seconds) {
        if (seconds <= 0) {
            throw new IllegalArgumentException("duration must be above 0; cancel the event instead");
        }
        this.seconds = seconds;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
