package dev.pandascript.pandacombat.zone;

import java.util.HashSet;
import java.util.Set;

/** Which blocks form the edge of the safe area around a player, so they can be shown as a wall. */
public final class WallShape {

    /** A block position. */
    public record Pos(int x, int y, int z) {
    }

    @FunctionalInterface
    public interface Test {
        boolean at(int x, int y, int z);
    }

    /** Layers shown below and above the player's feet. */
    static final int BELOW = 1;
    static final int ABOVE = 3;

    private WallShape() {
    }

    /**
     * The safe blocks within {@code radius} (horizontally, as a circle) of the player's feet that touch an unsafe block
     * on one of their four sides.
     */
    public static Set<Pos> edge(int cx, int cy, int cz, int radius, Test safe) {
        Set<Pos> out = new HashSet<>();
        int r2 = radius * radius;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > r2) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                for (int y = cy - BELOW; y <= cy + ABOVE; y++) {
                    if (safe.at(x, y, z) && (!safe.at(x + 1, y, z) || !safe.at(x - 1, y, z)
                            || !safe.at(x, y, z + 1) || !safe.at(x, y, z - 1))) {
                        out.add(new Pos(x, y, z));
                    }
                }
            }
        }
        return out;
    }
}
