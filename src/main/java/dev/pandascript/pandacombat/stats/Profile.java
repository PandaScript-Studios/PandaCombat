package dev.pandascript.pandacombat.stats;

import dev.pandascript.pandacombat.api.CombatStats;
import dev.pandascript.pandacombat.storage.Storage;

import java.util.UUID;

/**
 * An online player's settings and stats. Read and written from several threads (on Folia a kill is recorded on the
 * victim's thread), so stats are synchronized and settings are volatile.
 */
public final class Profile {

    private final UUID uuid;
    private final String name;
    private int kills;
    private int deaths;
    private int streak;
    private int bestStreak;
    private volatile boolean pvp;
    private volatile boolean protectionEnded;
    private volatile String display;
    private volatile long lastPvpToggle;
    private volatile boolean protectedNow;

    public Profile(Storage.PlayerRow row) {
        this.uuid = row.uuid();
        this.name = row.name();
        this.kills = row.kills();
        this.deaths = row.deaths();
        this.streak = row.streak();
        this.bestStreak = row.bestStreak();
        this.pvp = row.pvp();
        this.protectionEnded = row.protectionEnded();
        this.display = row.display();
    }

    public UUID uuid() {
        return uuid;
    }

    public synchronized void addKill() {
        kills++;
        streak++;
        bestStreak = Math.max(bestStreak, streak);
    }

    public synchronized void addDeath() {
        deaths++;
        streak = 0;
    }

    public synchronized CombatStats stats() {
        return new CombatStats(uuid, name, kills, deaths, streak, bestStreak);
    }

    public boolean pvp() {
        return pvp;
    }

    public void pvp(boolean on) {
        this.pvp = on;
        this.lastPvpToggle = System.currentTimeMillis();
    }

    public long lastPvpToggle() {
        return lastPvpToggle;
    }

    public boolean protectionEnded() {
        return protectionEnded;
    }

    public void endProtection() {
        this.protectionEnded = true;
        this.protectedNow = false;
    }

    /** Newbie protection as of the last check on the player's thread. */
    public boolean protectedNow() {
        return protectedNow;
    }

    public void protectedNow(boolean on) {
        this.protectedNow = on;
    }

    /** The player's own timer display ("actionbar", "bossbar", "both", "none"), or null for the server default. */
    public String display() {
        return display;
    }

    public void display(String display) {
        this.display = display;
    }
}
