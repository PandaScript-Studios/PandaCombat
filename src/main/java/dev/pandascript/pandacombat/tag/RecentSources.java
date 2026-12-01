package dev.pandascript.pandacombat.tag;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.UUID;
import java.util.function.Predicate;

/** Remembers, for a few seconds, which player set something off (an end crystal, a respawn anchor). */
public final class RecentSources<T> {

    private record Entry<T>(T what, UUID player, long at) {
    }

    private final long keepMs;
    private final int max;
    private final Deque<Entry<T>> entries = new ArrayDeque<>();

    public RecentSources(long keepMs, int max) {
        this.keepMs = keepMs;
        this.max = max;
    }

    public synchronized void put(T what, UUID player, long now) {
        prune(now);
        entries.addFirst(new Entry<>(what, player, now));
        while (entries.size() > max) {
            entries.removeLast();
        }
    }

    /** The player behind the most recent matching entry still remembered, or null. */
    public synchronized UUID find(Predicate<T> match, long now) {
        prune(now);
        for (Entry<T> e : entries) {
            if (match.test(e.what())) {
                return e.player();
            }
        }
        return null;
    }

    private void prune(long now) {
        Iterator<Entry<T>> it = entries.descendingIterator();
        while (it.hasNext()) {
            if (now - it.next().at() > keepMs) {
                it.remove();
            } else {
                break;
            }
        }
    }
}
