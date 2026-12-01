package dev.pandascript.pandacombat.protect;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProtectionClockTest {

    @Test
    void protectionLastsUntilEnoughPlayTime() {
        assertEquals(3600, ProtectionClock.secondsLeft(0, 60, false));
        assertEquals(3600 - 600, ProtectionClock.secondsLeft(600 * 20, 60, false));
        assertEquals(0, ProtectionClock.secondsLeft(3600 * 20, 60, false));
        assertEquals(0, ProtectionClock.secondsLeft(999_999 * 20L, 60, false));
    }

    @Test
    void endingEarlyMeansNoProtection() {
        assertEquals(0, ProtectionClock.secondsLeft(0, 60, true));
    }

    @Test
    void toggleCooldown() {
        assertEquals(0, ProtectionClock.toggleCooldownLeft(0, 30, 5_000));
        assertEquals(30, ProtectionClock.toggleCooldownLeft(1_000, 30, 1_000));
        assertEquals(1, ProtectionClock.toggleCooldownLeft(1_000, 30, 30_500));
        assertEquals(0, ProtectionClock.toggleCooldownLeft(1_000, 30, 31_000));
    }
}
