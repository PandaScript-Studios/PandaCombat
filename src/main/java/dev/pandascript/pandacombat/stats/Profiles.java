package dev.pandascript.pandacombat.stats;

import dev.pandascript.pandacombat.storage.Storage;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Profiles of online players, plus the data loaded for players who are still logging in. */
public final class Profiles {

    /** Data loaded at prelogin that a join older than this no longer trusts. */
    static final long JOINING_TTL_MS = 5 * 60_000;

    /** What prelogin loaded for a joining player. */
    public record Joining(Profile profile, Storage.SavedTag tag, long loadedAt) {
    }

    private final Map<UUID, Profile> online = new ConcurrentHashMap<>();
    private final Map<UUID, Joining> joining = new ConcurrentHashMap<>();

    public Profile get(UUID uuid) {
        return online.get(uuid);
    }

    /** Keeps prelogin data for the join, and drops data from logins that never finished. */
    public void loaded(UUID uuid, Joining data) {
        joining.values().removeIf(j -> data.loadedAt() - j.loadedAt() > JOINING_TTL_MS);
        joining.put(uuid, data);
    }

    /**
     * A session of this player is leaving while another one is logging in ("logged in from another location"):
     * the leaving session's tag replaces the one prelogin read before it was saved.
     */
    public void leftWhileJoining(UUID uuid, Storage.SavedTag tag) {
        joining.computeIfPresent(uuid, (k, j) -> new Joining(j.profile(), tag, j.loadedAt()));
    }

    /** Makes the prelogin data live; returns it, or null if prelogin didn't load anything recent. */
    public Joining join(UUID uuid, long now) {
        Joining data = joining.remove(uuid);
        if (data == null || now - data.loadedAt() > JOINING_TTL_MS) {
            return null;
        }
        online.put(uuid, data.profile());
        return data;
    }

    public void put(Profile profile) {
        online.put(profile.uuid(), profile);
    }

    /**
     * Forgets a player who left. Data loaded for a login in progress stays: with "logged in from another location"
     * the old session quits after the new one's prelogin.
     */
    public void quit(UUID uuid) {
        online.remove(uuid);
    }
}
