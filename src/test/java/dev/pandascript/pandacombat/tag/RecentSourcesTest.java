package dev.pandascript.pandacombat.tag;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RecentSourcesTest {

    @Test
    void remembersForAWhileThenForgets() {
        RecentSources<String> s = new RecentSources<>(3_000, 10);
        UUID p = UUID.randomUUID();
        s.put("crystal", p, 1_000);
        assertEquals(p, s.find("crystal"::equals, 3_500));
        assertNull(s.find("crystal"::equals, 4_001));
        assertNull(s.find("other"::equals, 1_000));
    }

    @Test
    void newestMatchWins() {
        RecentSources<Integer> s = new RecentSources<>(10_000, 10);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        s.put(5, first, 0);
        s.put(6, second, 100);
        assertEquals(second, s.find(x -> x >= 5, 200));
    }

    @Test
    void keepsAtMostMaxEntries() {
        RecentSources<Integer> s = new RecentSources<>(10_000, 2);
        s.put(1, UUID.randomUUID(), 0);
        s.put(2, UUID.randomUUID(), 0);
        s.put(3, UUID.randomUUID(), 0);
        assertNull(s.find(x -> x == 1, 0));
    }
}
