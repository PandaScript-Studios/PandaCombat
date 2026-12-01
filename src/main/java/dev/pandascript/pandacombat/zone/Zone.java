package dev.pandascript.pandacombat.zone;

import java.util.Locale;

/** A built-in safe zone: a box of blocks in one world, corners included. */
public record Zone(String name, String world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    /** A zone from two opposite corners in any order. */
    public static Zone of(String name, String world, int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Zone(name.toLowerCase(Locale.ROOT), world, Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    public boolean contains(String world, int x, int y, int z) {
        return this.world.equals(world) && x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** True if the block is within {@code distance} blocks of the box (inside counts). */
    public boolean near(String world, int x, int y, int z, int distance) {
        return this.world.equals(world)
                && x >= minX - distance && x <= maxX + distance
                && y >= minY - distance && y <= maxY + distance
                && z >= minZ - distance && z <= maxZ + distance;
    }

    public long volume() {
        return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
    }
}
