package dev.pandascript.pandacombat.api;

import org.bukkit.entity.Player;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;

/**
 * A player's tag has ended. Fired on the thread that owns the player. Not fired when a tagged player logs out:
 * their tag is saved and comes back when they join.
 */
public final class PlayerCombatUntagEvent extends PlayerEvent {

    public enum Reason {
        /** The timer ran out. */
        EXPIRED,
        /** The player died. */
        DEATH,
        /** An admin used /combat untag. */
        ADMIN,
        /** Another plugin, through {@link PandaCombatApi#untag}. */
        API
    }

    private static final HandlerList HANDLERS = new HandlerList();

    private final Reason reason;

    public PlayerCombatUntagEvent(@NotNull Player player, @NotNull Reason reason) {
        super(player);
        this.reason = reason;
    }

    public @NotNull Reason getReason() {
        return reason;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
