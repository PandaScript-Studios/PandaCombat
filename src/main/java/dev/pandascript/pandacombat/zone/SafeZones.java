package dev.pandascript.pandacombat.zone;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Safe zones (built-in boxes from zones.yml, plus WorldGuard regions with pvp deny) and keeping tagged players out
 * of them: moves into a zone are undone, pearls and chorus fruit into one are cancelled, and a wall that exists only
 * on the player's screen marks the edge. Player methods run on the player's thread.
 */
public final class SafeZones implements Listener {

    private static final Set<String> BLOCKED_TELEPORTS = Set.of("ENDER_PEARL", "CHORUS_FRUIT", "CONSUMABLE_EFFECT");
    private static final long MESSAGE_GAP_MS = 2000;

    private static final class Guard {
        Location lastOutside;
        Set<WallShape.Pos> wall = Set.of();
        World wallWorld;
        long lastMessage;
    }

    private final PandaCombatPlugin plugin;
    private final File file;
    private volatile List<Zone> zones = List.of();
    private volatile WorldGuardHook worldGuard;
    private final Map<UUID, Guard> guards = new ConcurrentHashMap<>();

    public SafeZones(PandaCombatPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "zones.yml");
    }

    // ---- zones

    public void load() {
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yml.getConfigurationSection("zones");
        List<Zone> loaded = new ArrayList<>();
        if (root != null) {
            for (String name : root.getKeys(false)) {
                ConfigurationSection z = root.getConfigurationSection(name);
                List<Integer> min = z == null ? List.of() : z.getIntegerList("min");
                List<Integer> max = z == null ? List.of() : z.getIntegerList("max");
                String world = z == null ? null : z.getString("world");
                if (world == null || min.size() != 3 || max.size() != 3) {
                    plugin.getLogger().warning("zones.yml: zone '" + name + "' needs world, min: [x, y, z] and max: [x, y, z]; skipped");
                    continue;
                }
                loaded.add(Zone.of(name, world, min.get(0), min.get(1), min.get(2), max.get(0), max.get(1), max.get(2)));
            }
        }
        zones = List.copyOf(loaded);
    }

    private void save() throws IOException {
        YamlConfiguration yml = new YamlConfiguration();
        for (Zone z : zones) {
            String p = "zones." + z.name();
            yml.set(p + ".world", z.world());
            yml.set(p + ".min", List.of(z.minX(), z.minY(), z.minZ()));
            yml.set(p + ".max", List.of(z.maxX(), z.maxY(), z.maxZ()));
        }
        yml.save(file);
    }

    public List<Zone> zones() {
        return zones;
    }

    public Zone zone(String name) {
        for (Zone z : zones) {
            if (z.name().equalsIgnoreCase(name)) {
                return z;
            }
        }
        return null;
    }

    /** Adds or replaces a zone and writes zones.yml. */
    public synchronized void put(Zone zone) throws IOException {
        List<Zone> next = new ArrayList<>(zones);
        next.removeIf(z -> z.name().equals(zone.name()));
        next.add(zone);
        zones = List.copyOf(next);
        save();
    }

    public synchronized boolean remove(String name) throws IOException {
        List<Zone> next = new ArrayList<>(zones);
        boolean removed = next.removeIf(z -> z.name().equalsIgnoreCase(name));
        if (removed) {
            zones = List.copyOf(next);
            save();
        }
        return removed;
    }

    // ---- WorldGuard

    /** Hooks WorldGuard if it is installed and safe-zones.worldguard is on. */
    public void hookWorldGuard() {
        worldGuard = null;
        if (!plugin.settings().worldGuardZones || !Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            return;
        }
        try {
            worldGuard = new WorldGuardHook();
            plugin.getLogger().info("WorldGuard found: regions with pvp deny are safe zones.");
        } catch (LinkageError e) {
            plugin.getLogger().log(Level.WARNING, "WorldGuard is installed but its API doesn't match; its regions are not used as safe zones", e);
        }
    }

    public boolean worldGuardHooked() {
        return worldGuard != null;
    }

    /** Regions with pvp deny, or -1 without WorldGuard. */
    public int worldGuardRegions() {
        WorldGuardHook wg = worldGuard;
        return wg == null ? -1 : wg.deniedRegions();
    }

    // ---- queries (on the thread that owns the location)

    public Zone builtInAt(Location loc) {
        String world = loc.getWorld().getName();
        for (Zone z : zones) {
            if (z.contains(world, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())) {
                return z;
            }
        }
        return null;
    }

    public boolean isSafe(Location loc) {
        if (builtInAt(loc) != null) {
            return true;
        }
        WorldGuardHook wg = worldGuard;
        return wg != null && wg.pvpDenied(loc);
    }

    private boolean safeColumn(Location loc) {
        World world = loc.getWorld();
        Location probe = loc.clone();
        for (int y = world.getMinHeight(); y < world.getMaxHeight(); y += 8) {
            probe.setY(y);
            if (isSafe(probe)) {
                return true;
            }
        }
        return false;
    }

    private boolean nearAny(Location loc, int distance) {
        String world = loc.getWorld().getName();
        for (Zone z : zones) {
            if (z.near(world, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), distance)) {
                return true;
            }
        }
        WorldGuardHook wg = worldGuard;
        return wg != null && wg.anyNear(loc, distance);
    }

    // ---- keeping tagged players out

    /** Called a few times a second for each tagged player: catches arrivals the move and teleport checks missed. */
    public void guard(Player player) {
        Guard g = guards.computeIfAbsent(player.getUniqueId(), k -> new Guard());
        Location loc = player.getLocation();
        if (isSafe(loc)) {
            if (g.lastOutside != null) {
                player.teleportAsync(g.lastOutside);
                tell(player, g);
            }
        } else {
            g.lastOutside = loc;
        }
        updateWall(player, g, loc);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedBlock() || !plugin.combat().isTagged(e.getPlayer().getUniqueId())) {
            return;
        }
        Player player = e.getPlayer();
        Guard g = guards.computeIfAbsent(player.getUniqueId(), k -> new Guard());
        Location from = e.getFrom();
        Location to = e.getTo();
        if (isSafe(to) && !isSafe(from)) {
            Location back = from.clone();
            back.setYaw(to.getYaw());
            back.setPitch(to.getPitch());
            e.setTo(back);
            Vector away = from.toVector().subtract(to.toVector()).setY(0);
            if (away.lengthSquared() > 0) {
                player.setVelocity(away.normalize().multiply(0.5).setY(0.25));
            }
            g.lastOutside = back;
            tell(player, g);
            return;
        }
        if (!isSafe(to)) {
            g.lastOutside = to;
        }
        updateWall(player, g, to);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        if (!BLOCKED_TELEPORTS.contains(e.getCause().name()) || !plugin.combat().isTagged(e.getPlayer().getUniqueId())) {
            return;
        }
        if (isSafe(e.getTo()) && !isSafe(e.getFrom())) {
            e.setCancelled(true);
            tell(e.getPlayer(), guards.computeIfAbsent(e.getPlayer().getUniqueId(), k -> new Guard()));
        }
    }

    /**
     * A portal whose exit is in a safe zone is refused while tagged. The event's destination is only the spot where
     * the exit will be searched for (its height is the entry's), so any safe block in that column counts.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (e.getTo() != null && plugin.combat().isTagged(e.getPlayer().getUniqueId()) && safeColumn(e.getTo())) {
            e.setCancelled(true);
            tell(e.getPlayer(), guards.computeIfAbsent(e.getPlayer().getUniqueId(), k -> new Guard()));
        }
    }

    /** Puts the real blocks back on the player's screen and forgets where they were. */
    public void clearWall(Player player) {
        Guard g = guards.get(player.getUniqueId());
        if (g == null) {
            return;
        }
        showWall(player, g, g.wallWorld, Set.of());
        g.lastOutside = null;
    }

    public void forget(Player player) {
        guards.remove(player.getUniqueId());
    }

    private void tell(Player player, Guard g) {
        long now = System.currentTimeMillis();
        if (now - g.lastMessage >= MESSAGE_GAP_MS) {
            g.lastMessage = now;
            plugin.msg().send(player, "zone-blocked");
        }
    }

    private void updateWall(Player player, Guard g, Location at) {
        if (!plugin.settings().wall) {
            return;
        }
        int radius = plugin.settings().wallRadius;
        World world = at.getWorld();
        Set<WallShape.Pos> next = Set.of();
        if (nearAny(at, radius + 1)) {
            Map<WallShape.Pos, Boolean> memo = new HashMap<>();
            Set<WallShape.Pos> edge = WallShape.edge(at.getBlockX(), at.getBlockY(), at.getBlockZ(), radius,
                    (x, y, z) -> memo.computeIfAbsent(new WallShape.Pos(x, y, z),
                            p -> isSafe(new Location(world, x + 0.5, y, z + 0.5))));
            Set<WallShape.Pos> open = new HashSet<>();
            for (WallShape.Pos p : edge) {
                if (Bukkit.isOwnedByCurrentRegion(world, p.x() >> 4, p.z() >> 4)
                        && world.getBlockAt(p.x(), p.y(), p.z()).isPassable()) {
                    open.add(p);
                }
            }
            next = open;
        }
        if (g.wallWorld != null && !g.wallWorld.equals(world)) {
            g.wall = Set.of();
        }
        showWall(player, g, world, next);
    }

    private void showWall(Player player, Guard g, World world, Set<WallShape.Pos> next) {
        if (world != null) {
            for (WallShape.Pos p : g.wall) {
                if (!next.contains(p) && Bukkit.isOwnedByCurrentRegion(world, p.x() >> 4, p.z() >> 4)) {
                    Block real = world.getBlockAt(p.x(), p.y(), p.z());
                    player.sendBlockChange(real.getLocation(), real.getBlockData());
                }
            }
            BlockData wallBlock = plugin.settings().wallBlock.createBlockData();
            for (WallShape.Pos p : next) {
                if (!g.wall.contains(p)) {
                    player.sendBlockChange(new Location(world, p.x(), p.y(), p.z()), wallBlock);
                }
            }
        }
        g.wall = next;
        g.wallWorld = world;
    }
}
