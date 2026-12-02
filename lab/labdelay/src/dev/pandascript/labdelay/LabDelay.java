package dev.pandascript.labdelay;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Lab only. Holds a login between PandaCombat's prelogin and the join, so the harness can act in that gap
 * (labdelay.txt in the server folder: lines of "<player> <seconds>"), and cancels kicks of players listed in
 * labnokick.txt (one name per line), to keep a player in the state just before a kick.
 */
public final class LabDelay extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPreLogin(AsyncPlayerPreLoginEvent e) throws IOException, InterruptedException {
        Path file = Path.of("labdelay.txt");
        if (!Files.exists(file)) {
            return;
        }
        for (String line : Files.readAllLines(file)) {
            String[] parts = line.trim().split("\\s+");
            if (parts.length == 2 && parts[0].equalsIgnoreCase(e.getName())) {
                getLogger().info("Holding " + e.getName() + "'s login for " + parts[1] + "s");
                Thread.sleep(Long.parseLong(parts[1]) * 1000);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onKick(PlayerKickEvent e) throws IOException {
        Path file = Path.of("labnokick.txt");
        if (Files.exists(file) && Files.readAllLines(file).stream().anyMatch(l -> l.trim().equalsIgnoreCase(e.getPlayer().getName()))) {
            getLogger().info("Cancelled the kick of " + e.getPlayer().getName());
            e.setCancelled(true);
        }
    }
}
