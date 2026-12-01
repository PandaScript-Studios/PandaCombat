package dev.pandascript.pandacombat.zone;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZoneTest {

    @Test
    void cornersInAnyOrderMakeTheSameBoxWithEdgesIncluded() {
        Zone z = Zone.of("Spawn", "world", 10, 80, -5, -10, 60, 5);
        assertEquals("spawn", z.name());
        assertTrue(z.contains("world", -10, 60, -5));
        assertTrue(z.contains("world", 10, 80, 5));
        assertFalse(z.contains("world", 11, 70, 0));
        assertFalse(z.contains("world_nether", 0, 70, 0));
        assertEquals(21L * 21 * 11, z.volume());
    }

    @Test
    void nearCountsDistanceFromTheBox() {
        Zone z = Zone.of("a", "world", 0, 0, 0, 10, 10, 10);
        assertTrue(z.near("world", 15, 5, 5, 5));
        assertFalse(z.near("world", 16, 5, 5, 5));
    }

    @Test
    void wallIsTheZoneEdgeFacingThePlayer() {
        Zone z = Zone.of("a", "world", 0, 0, 0, 10, 20, 10);
        // Player stands 2 blocks west of the zone's west face (x = 0), level with y = 5.
        Set<WallShape.Pos> wall = WallShape.edge(-2, 5, 5, 3, (x, y, zz) -> z.contains("world", x, y, zz));
        assertFalse(wall.isEmpty());
        for (WallShape.Pos p : wall) {
            assertEquals(0, p.x(), "only the west face is within reach: " + p);
            assertTrue(p.y() >= 4 && p.y() <= 8);
        }
        assertTrue(wall.contains(new WallShape.Pos(0, 5, 5)));
        assertFalse(wall.contains(new WallShape.Pos(1, 5, 5)), "blocks inside the zone are not wall");
    }

    @Test
    void noWallFarFromAnyZone() {
        Zone z = Zone.of("a", "world", 0, 0, 0, 10, 20, 10);
        assertTrue(WallShape.edge(-50, 5, 5, 6, (x, y, zz) -> z.contains("world", x, y, zz)).isEmpty());
    }
}
