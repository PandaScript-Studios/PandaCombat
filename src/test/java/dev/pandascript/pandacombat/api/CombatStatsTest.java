package dev.pandascript.pandacombat.api;

import dev.pandascript.pandacombat.stats.Category;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CombatStatsTest {

    @Test
    void kdrWithAndWithoutDeaths() {
        assertEquals("1.50", new CombatStats(UUID.randomUUID(), "a", 3, 2, 0, 0).kdrText());
        assertEquals("4.00", new CombatStats(UUID.randomUUID(), "a", 4, 0, 0, 0).kdrText());
        assertEquals("0.00", new CombatStats(UUID.randomUUID(), "a", 0, 7, 0, 0).kdrText());
        assertEquals("0.33", new CombatStats(UUID.randomUUID(), "a", 1, 3, 0, 0).kdrText());
    }

    @Test
    void categoriesByIdAndFormatting() {
        assertEquals(Category.BEST_STREAK, Category.byId("best_streak"));
        assertEquals(Category.BEST_STREAK, Category.byId("BestStreak"));
        assertEquals(Category.KDR, Category.byId("kdr"));
        assertNull(Category.byId("elo"));
        assertEquals("2.50", Category.KDR.format(2.5));
        assertEquals("7", Category.KILLS.format(7.0));
    }
}
