package dev.pandascript.pandacombat.rules;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Item-rule cooldowns per player, in wall-clock milliseconds. */
public final class Cooldowns {

    private final Map<UUID, EnumMap<ItemRule, Long>> ends = new ConcurrentHashMap<>();

    public void start(UUID player, ItemRule rule, long now, long durationMs) {
        EnumMap<ItemRule, Long> mine = ends.computeIfAbsent(player, k -> new EnumMap<>(ItemRule.class));
        synchronized (mine) {
            mine.put(rule, now + durationMs);
        }
    }

    /** Milliseconds left, 0 if the rule is not on cooldown. */
    public long remaining(UUID player, ItemRule rule, long now) {
        EnumMap<ItemRule, Long> mine = ends.get(player);
        if (mine == null) {
            return 0;
        }
        synchronized (mine) {
            Long end = mine.get(rule);
            return end == null ? 0 : Math.max(0, end - now);
        }
    }

    /** Forgets the player's cooldowns and returns the rules that were still running. */
    public Set<ItemRule> clear(UUID player, long now) {
        EnumMap<ItemRule, Long> mine = ends.remove(player);
        if (mine == null) {
            return Set.of();
        }
        synchronized (mine) {
            mine.values().removeIf(end -> end <= now);
            return Set.copyOf(mine.keySet());
        }
    }
}
