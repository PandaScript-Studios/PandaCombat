package dev.pandascript.pandacombat.api;

import java.util.Locale;
import java.util.UUID;

/** A player's PvP record. Deaths count PvP deaths and deaths while tagged. */
public record CombatStats(UUID uuid, String name, int kills, int deaths, int streak, int bestStreak) {

    /** Kills per death; with no deaths, the kill count. */
    public double kdr() {
        return deaths == 0 ? kills : (double) kills / deaths;
    }

    /** {@link #kdr()} with two decimals, e.g. "1.50". */
    public String kdrText() {
        return String.format(Locale.ROOT, "%.2f", kdr());
    }
}
