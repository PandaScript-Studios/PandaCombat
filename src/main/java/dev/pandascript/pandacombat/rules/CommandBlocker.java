package dev.pandascript.pandacombat.rules;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import java.util.ArrayList;
import java.util.List;

/** Blocks configured commands while a player is tagged. */
public final class CommandBlocker implements Listener {

    private final PandaCombatPlugin plugin;

    public CommandBlocker(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        Player player = e.getPlayer();
        if (!plugin.combat().isTagged(player.getUniqueId()) || player.hasPermission("pandacombat.bypass.commands")) {
            return;
        }
        String line = e.getMessage().startsWith("/") ? e.getMessage().substring(1) : e.getMessage();
        int space = line.indexOf(' ');
        String label = space < 0 ? line : line.substring(0, space);
        List<String> names = new ArrayList<>();
        Command command = Bukkit.getCommandMap().getCommand(label.toLowerCase(java.util.Locale.ROOT));
        if (command != null) {
            names.add(command.getName());
            names.add(command.getLabel());
            names.addAll(command.getAliases());
        }
        if (CommandRules.blocked(line, names, plugin.settings().commands, plugin.settings().commandWhitelist)) {
            e.setCancelled(true);
            plugin.msg().send(player, "command-blocked", "command", "/" + label);
        }
    }
}
