package dev.pandascript.pandacombat.tag;

import dev.pandascript.pandacombat.util.Sched;
import net.kyori.adventure.bossbar.BossBar;

import java.util.UUID;

/** One player's combat tag. Timer fields are volatile; the ticker and boss bar belong to the player's thread. */
public final class Tag {

    private volatile long expiresAt;
    private volatile long durationMs;
    private volatile UUID opponent;
    private volatile String opponentName;
    Sched.Cancellable ticker;
    BossBar bar;

    public Tag(long now, long durationMs, UUID opponent, String opponentName) {
        refresh(now, durationMs, opponent, opponentName);
    }

    /** Restarts the timer. A null opponent keeps the one already known. */
    public void refresh(long now, long durationMs, UUID opponent, String opponentName) {
        this.durationMs = durationMs;
        this.expiresAt = now + durationMs;
        if (opponent != null) {
            this.opponent = opponent;
            this.opponentName = opponentName;
        }
    }

    public long remaining(long now) {
        return Math.max(0, expiresAt - now);
    }

    public boolean expired(long now) {
        return now >= expiresAt;
    }

    /** Whole seconds left, rounded up, so a timer shows 1 until it ends. */
    public int secondsLeft(long now) {
        return (int) ((remaining(now) + 999) / 1000);
    }

    /** Share of the tag left, 0 to 1. */
    public float progress(long now) {
        return durationMs <= 0 ? 0f : Math.min(1f, (float) remaining(now) / durationMs);
    }

    public UUID opponent() {
        return opponent;
    }

    public String opponentName() {
        return opponentName;
    }
}
