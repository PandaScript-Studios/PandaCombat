package dev.pandascript.pandacombat.rules;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CooldownsTest {

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @Test
    void cooldownCountsDownPerPlayerAndRule() {
        Cooldowns c = new Cooldowns();
        c.start(alice, ItemRule.ENDER_PEARL, 1_000, 15_000);
        assertEquals(15_000, c.remaining(alice, ItemRule.ENDER_PEARL, 1_000));
        assertEquals(5_000, c.remaining(alice, ItemRule.ENDER_PEARL, 11_000));
        assertEquals(0, c.remaining(alice, ItemRule.ENDER_PEARL, 16_000));
        assertEquals(0, c.remaining(alice, ItemRule.CHORUS_FRUIT, 1_000));
        assertEquals(0, c.remaining(bob, ItemRule.ENDER_PEARL, 1_000));
    }

    @Test
    void restartingReplacesTheEnd() {
        Cooldowns c = new Cooldowns();
        c.start(alice, ItemRule.MACE, 0, 10_000);
        c.start(alice, ItemRule.MACE, 5_000, 10_000);
        assertEquals(10_000, c.remaining(alice, ItemRule.MACE, 5_000));
    }

    @Test
    void clearReturnsOnlyRunningCooldowns() {
        Cooldowns c = new Cooldowns();
        c.start(alice, ItemRule.ENDER_PEARL, 0, 10_000);
        c.start(alice, ItemRule.GOLDEN_APPLE, 0, 1_000);
        assertEquals(Set.of(ItemRule.ENDER_PEARL), c.clear(alice, 5_000));
        assertEquals(0, c.remaining(alice, ItemRule.ENDER_PEARL, 5_000));
        assertEquals(Set.of(), c.clear(alice, 5_000));
    }
}
