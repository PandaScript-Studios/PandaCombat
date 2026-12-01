package dev.pandascript.pandacombat.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Runs work on the right thread. On Folia every task goes to the scheduler that owns the thing it touches;
 * on Paper the region and entity schedulers run on the main thread, so the same calls work on both.
 * While the plugin is disabled nothing can be scheduled and calls do nothing.
 */
public final class Sched {

    private static final boolean FOLIA = classExists("io.papermc.paper.threadedregions.RegionizedServer");

    private final Plugin plugin;

    public Sched(Plugin plugin) {
        this.plugin = plugin;
    }

    public static boolean isFolia() {
        return FOLIA;
    }

    /** Work that touches one entity. Skipped if the entity is gone (logged out, removed) before it runs. */
    public void entity(Entity entity, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        entity.getScheduler().run(plugin, t -> safe(task), null);
    }

    public void entityLater(Entity entity, long ticks, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        entity.getScheduler().runDelayed(plugin, t -> safe(task), null, Math.max(1, ticks));
    }

    public Cancellable entityTimer(Entity entity, long delayTicks, long periodTicks, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = entity.getScheduler().runAtFixedRate(plugin, t -> safe(task), null,
                Math.max(1, delayTicks), Math.max(1, periodTicks));
        return handle == null ? () -> { } : handle::cancel;
    }

    /** Blocks and entities at a location. */
    public void region(Location location, Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getRegionScheduler().run(plugin, location, t -> safe(task));
    }

    /** State that belongs to no world or region. */
    public void global(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getGlobalRegionScheduler().run(plugin, t -> safe(task));
    }

    public Cancellable globalTimer(long delayTicks, long periodTicks, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, t -> safe(task),
                Math.max(1, delayTicks), Math.max(1, periodTicks));
        return handle::cancel;
    }

    /** Files and HTTP. Never touch the world from here. */
    public void async(Runnable task) {
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getAsyncScheduler().runNow(plugin, t -> safe(task));
    }

    public Cancellable asyncTimer(long delay, long period, TimeUnit unit, Runnable task) {
        if (!plugin.isEnabled()) {
            return () -> { };
        }
        var handle = Bukkit.getAsyncScheduler().runAtFixedRate(plugin, t -> safe(task), delay, period, unit);
        return handle::cancel;
    }

    public interface Cancellable {
        void cancel();
    }

    private void safe(Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            plugin.getLogger().log(Level.SEVERE, "A PandaCombat task failed", t);
        }
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
