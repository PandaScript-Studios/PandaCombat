package dev.pandascript.pandacombat.tag;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TagTest {

    @Test
    void countsDownAndRoundsSecondsUp() {
        Tag t = new Tag(0, 15_000, UUID.randomUUID(), "Bob");
        assertEquals(15, t.secondsLeft(0));
        assertEquals(1, t.secondsLeft(14_001));
        assertEquals(0, t.secondsLeft(15_000));
        assertFalse(t.expired(14_999));
        assertTrue(t.expired(15_000));
        assertEquals(0.5f, t.progress(7_500), 0.001);
    }

    @Test
    void refreshRestartsTheTimerAndKeepsTheOpponentWhenNoneIsGiven() {
        UUID bob = UUID.randomUUID();
        Tag t = new Tag(0, 15_000, bob, "Bob");
        t.refresh(10_000, 15_000, null, null);
        assertEquals(15_000, t.remaining(10_000));
        assertEquals(bob, t.opponent());
        assertEquals("Bob", t.opponentName());
        UUID carl = UUID.randomUUID();
        t.refresh(11_000, 15_000, carl, "Carl");
        assertEquals(carl, t.opponent());
    }
}
