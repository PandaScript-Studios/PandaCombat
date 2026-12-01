package dev.pandascript.pandacombat.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;

/**
 * A tagged player is logging out and a combat-logger NPC is about to stand in for them. Fired on the player's thread
 * during their quit. Cancel it and no NPC is spawned: the player keeps everything and is not punished.
 */
public final class CombatLoggerSpawnEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private int seconds;
    private boolean cancelled;

    public CombatLoggerSpawnEvent(@NotNull Player player, int seconds) {
        super(player);
        this.seconds = seconds;
    }

    /** How long the NPC stands before it disappears. */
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
