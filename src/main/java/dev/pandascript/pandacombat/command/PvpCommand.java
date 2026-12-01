package dev.pandascript.pandacombat.command;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.protect.Protection;
import dev.pandascript.pandacombat.stats.Profile;
import dev.pandascript.pandacombat.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * /pvp [on|off|status]. A protected player's /pvp (or /pvp on) ends their newbie protection; otherwise it switches
 * their own PvP.
 */
public final class PvpCommand implements TabExecutor {

    private final PandaCombatPlugin plugin;

    public PvpCommand(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return true;
        }
        Profile profile = plugin.profiles().get(player.getUniqueId());
        if (profile == null) {
            return true;
        }
        String sub = args.length == 0 ? "toggle" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("status")) {
            long left = plugin.protection().secondsLeft(player);
            plugin.msg().send(player, left > 0 ? "pvp-status-protected" : "pvp-status",
                    "state", profile.pvp() ? "on" : "off", "time", Text.duration(left));
            return true;
        }
        if (!sub.equals("toggle") && !sub.equals("on") && !sub.equals("off")) {
            plugin.msg().send(player, "pvp-usage");
            return true;
        }
        if (!sub.equals("off") && plugin.protection().endEarly(player)) {
            plugin.msg().send(player, "pvp-protection-ended");
            if (profile.pvp()) {
                return true;
            }
        }
        boolean target = sub.equals("toggle") ? !profile.pvp() : sub.equals("on");
        Protection.ToggleResult result = plugin.protection().setPvp(player, target);
        switch (result) {
            case DONE -> plugin.msg().send(player, target ? "pvp-on" : "pvp-off");
            case DISABLED -> plugin.msg().send(player, "pvp-toggle-disabled");
            case TAGGED -> plugin.msg().send(player, "pvp-tagged");
            case COOLDOWN -> plugin.msg().send(player, "pvp-cooldown", "seconds", String.valueOf(plugin.protection().cooldownLeft(player)));
            case UNCHANGED -> plugin.msg().send(player, target ? "pvp-already-on" : "pvp-already-off");
            case CANCELLED -> {
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, String @NotNull [] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : List.of("on", "off", "status")) {
                if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    out.add(s);
                }
            }
        }
        return out;
    }
}
