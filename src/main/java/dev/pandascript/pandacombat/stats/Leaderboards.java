package dev.pandascript.pandacombat.stats;

import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.util.Sched;

import java.sql.SQLException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** The top 10 of each category, recalculated from the database every few minutes. */
public final class Leaderboards {

    public static final int SIZE = 10;

    private final Storage storage;
    private final Sched sched;
    private final Logger log;
    private volatile Map<Category, List<Storage.TopEntry>> cache = new EnumMap<>(Category.class);
    private Sched.Cancellable timer;

    public Leaderboards(Storage storage, Sched sched, Logger log) {
        this.storage = storage;
        this.sched = sched;
        this.log = log;
    }

    public void start(int refreshSeconds) {
        stop();
        timer = sched.asyncTimer(1, refreshSeconds, TimeUnit.SECONDS, this::refresh);
    }

    public void stop() {
        if (timer != null) {
            timer.cancel();
        }
    }

    /** Recalculates now, on the calling thread (not a game thread). */
    public void refresh() {
        Map<Category, List<Storage.TopEntry>> next = new EnumMap<>(Category.class);
        try {
            for (Category c : Category.values()) {
                next.put(c, List.copyOf(storage.top(c, SIZE)));
            }
        } catch (SQLException e) {
            log.log(Level.WARNING, "Could not update the leaderboards", e);
            return;
        }
        cache = next;
    }

    public List<Storage.TopEntry> get(Category category) {
        return cache.getOrDefault(category, List.of());
    }

    /** The entry at a 1-based position, or null. */
    public Storage.TopEntry at(Category category, int position) {
        List<Storage.TopEntry> list = get(category);
        return position >= 1 && position <= list.size() ? list.get(position - 1) : null;
    }
}
