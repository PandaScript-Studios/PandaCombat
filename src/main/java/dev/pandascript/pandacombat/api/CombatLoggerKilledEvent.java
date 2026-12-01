package dev.pandascript.pandacombat.api;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * A combat-logger NPC died. Fired on the NPC's thread after the kill is stored, so the owner will die when they next
 * join. {@link #getDrops()} is the live drop list of the death: changes to it change what drops.
 */
public final class CombatLoggerKilledEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID owner;
    private final String ownerName;
    private final Player killer;
    private final LivingEntity npc;
    private final List<ItemStack> drops;

    public CombatLoggerKilledEvent(@NotNull UUID owner, @NotNull String ownerName, @Nullable Player killer,
                                   @NotNull LivingEntity npc, @NotNull List<ItemStack> drops) {
        this.owner = owner;
        this.ownerName = ownerName;
        this.killer = killer;
        this.npc = npc;
        this.drops = drops;
    }

    public @NotNull UUID getOwner() {
        return owner;
    }

    public @NotNull String getOwnerName() {
        return ownerName;
    }

    /** The player who killed the NPC; null for deaths with no player killer (lava, void, /kill). */
    public @Nullable Player getKiller() {
        return killer;
    }

    public @NotNull LivingEntity getNpc() {
        return npc;
    }

    public @NotNull List<ItemStack> getDrops() {
        return drops;
    }

    @Override
    public @NotNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
