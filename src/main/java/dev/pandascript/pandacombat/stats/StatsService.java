package dev.pandascript.pandacombat.stats;

import dev.pandascript.pandacombat.storage.Storage;
import org.bukkit.entity.Player;

/** Kills, deaths and streaks: kept on the online profile for display and added to the database as increments. */
public final class StatsService {

    private final Profiles profiles;
    private final Storage storage;

    public StatsService(Profiles profiles, Storage storage) {
        this.profiles = profiles;
        this.storage = storage;
    }

    public void kill(Player killer) {
        Profile p = profiles.get(killer.getUniqueId());
        if (p != null) {
            p.addKill();
        }
        storage.addKill(killer.getUniqueId());
    }

    public void death(Player victim) {
        Profile p = profiles.get(victim.getUniqueId());
        if (p != null) {
            p.addDeath();
        }
        storage.addDeath(victim.getUniqueId());
    }
}
