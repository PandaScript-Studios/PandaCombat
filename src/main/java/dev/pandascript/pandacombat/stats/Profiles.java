package dev.pandascript.pandacombat.stats;

import dev.pandascript.pandacombat.storage.Storage;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Profiles of online players, plus the data loaded for players who are still logging in. */
public final class Profiles {

    /** What prelogin loaded for a joining player. */
    public record Joining(Profile profile, Storage.SavedTag tag) {
    }

    private final Map<UUID, Profile> online = new ConcurrentHashMap<>();
    private final Map<UUID, Joining> joining = new ConcurrentHashMap<>();

    public Profile get(UUID uuid) {
        return online.get(uuid);
    }

    public void loaded(UUID uuid, Joining data) {
        joining.put(uuid, data);
    }

    /** Makes the prelogin data live; returns it, or null if prelogin didn't load anything. */
    public Joining join(UUID uuid) {
        Joining data = joining.remove(uuid);
        if (data != null) {
            online.put(uuid, data.profile());
        }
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
