package dev.pandascript.pandacombat.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;

/** A player is turning their PvP on or off with /pvp. Fired on the player's thread. */
public final class PvpToggleEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final boolean enabled;
    private boolean cancelled;

    public PvpToggleEvent(@NotNull Player player, boolean enabled) {
        super(player);
        this.enabled = enabled;
    }

    /** The new setting: true turns PvP on. */
    public boolean isEnabled() {
        return enabled;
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
