package dev.pandascript.pandacombat.protect;

/** Newbie protection time, from the vanilla play-time statistic (counted in ticks). */
public final class ProtectionClock {

    private ProtectionClock() {
    }

    /** Seconds of protection left for a player who has played {@code playTicks} ticks. */
    public static long secondsLeft(long playTicks, int protectionMinutes, boolean endedEarly) {
        if (endedEarly) {
            return 0;
        }
        return Math.max(0, protectionMinutes * 60L - playTicks / 20);
    }

    /** Seconds left of a toggle cooldown that started at {@code lastToggle} (0 = never toggled). */
    public static long toggleCooldownLeft(long lastToggle, int cooldownSeconds, long now) {
        if (lastToggle == 0) {
            return 0;
        }
        long left = lastToggle + cooldownSeconds * 1000L - now;
        return left <= 0 ? 0 : (left + 999) / 1000;
    }
}
