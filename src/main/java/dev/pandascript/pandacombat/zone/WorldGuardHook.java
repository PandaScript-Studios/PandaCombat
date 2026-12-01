package dev.pandascript.pandacombat.zone;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.association.RegionAssociable;
import com.sk89q.worldguard.protection.flags.Flags;
import com.sk89q.worldguard.protection.flags.StateFlag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedCuboidRegion;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;

/** WorldGuard regions with "pvp deny". Loaded only when WorldGuard is installed, so its classes are never touched otherwise. */
final class WorldGuardHook {

    private final RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();

    boolean pvpDenied(Location location) {
        return container.createQuery().queryValue(BukkitAdapter.adapt(location), (RegionAssociable) null, Flags.PVP)
                == StateFlag.State.DENY;
    }

    /** True if a region with pvp deny might be within {@code distance} blocks. */
    boolean anyNear(Location location, int distance) {
        RegionManager regions = container.get(BukkitAdapter.adapt(location.getWorld()));
        if (regions == null) {
            return false;
        }
        ProtectedRegion global = regions.getRegion("__global__");
        if (global != null && global.getFlag(Flags.PVP) == StateFlag.State.DENY) {
            return true;
        }
        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        ProtectedCuboidRegion probe = new ProtectedCuboidRegion("pandacombat-probe",
                BlockVector3.at(x - distance, y - distance, z - distance), BlockVector3.at(x + distance, y + distance, z + distance));
        ApplicableRegionSet near = regions.getApplicableRegions(probe);
        for (ProtectedRegion region : near) {
            if (region.getFlag(Flags.PVP) == StateFlag.State.DENY) {
                return true;
            }
        }
        return false;
    }

    /** How many regions on the server deny PvP, for /combat doctor. */
    int deniedRegions() {
        int n = 0;
        for (World world : Bukkit.getWorlds()) {
            RegionManager regions = container.get(BukkitAdapter.adapt(world));
            if (regions == null) {
                continue;
            }
            for (ProtectedRegion region : regions.getRegions().values()) {
                if (region.getFlag(Flags.PVP) == StateFlag.State.DENY) {
                    n++;
                }
            }
        }
        return n;
    }
}
