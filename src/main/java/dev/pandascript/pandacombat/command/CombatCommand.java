package dev.pandascript.pandacombat.command;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.CombatStats;
import dev.pandascript.pandacombat.api.PlayerCombatTagEvent;
import dev.pandascript.pandacombat.api.PlayerCombatUntagEvent;
import dev.pandascript.pandacombat.config.Settings;
import dev.pandascript.pandacombat.stats.Category;
import dev.pandascript.pandacombat.stats.Leaderboards;
import dev.pandascript.pandacombat.stats.Profile;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.tag.Tag;
import dev.pandascript.pandacombat.zone.Zone;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/** /combat: status, display, stats, top, and the admin tools (tag, untag, zone, reload, doctor). */
public final class CombatCommand implements TabExecutor {

    private static final List<String> DISPLAYS = List.of("actionbar", "bossbar", "both", "none");

    private final PandaCombatPlugin plugin;
    private final Map<UUID, Location[]> selections = new ConcurrentHashMap<>();

    public CombatCommand(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String @NotNull [] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "status" -> status(sender);
            case "display" -> display(sender, args);
            case "stats" -> stats(sender, args);
            case "top" -> top(sender, args);
            case "tag" -> {
                if (admin(sender)) {
                    tag(sender, args);
                }
            }
            case "untag" -> {
                if (admin(sender)) {
                    untag(sender, args);
                }
            }
            case "zone" -> {
                if (admin(sender)) {
                    zone(sender, args);
                }
            }
            case "reload" -> {
                if (admin(sender)) {
                    plugin.reload();
                    plugin.msg().send(sender, "reloaded");
                }
            }
            case "doctor" -> {
                if (admin(sender)) {
                    doctor(sender);
                }
            }
            default -> plugin.msg().send(sender, sender.hasPermission("pandacombat.admin") ? "help-admin" : "help");
        }
        return true;
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission("pandacombat.admin")) {
            return true;
        }
        plugin.msg().send(sender, "no-permission");
        return false;
    }

    private void status(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "help-admin");
            return;
        }
        Tag tag = plugin.combat().get(player.getUniqueId());
        if (tag == null) {
            plugin.msg().send(player, "status-free");
        } else {
            plugin.msg().send(player, "status-tagged", "seconds", String.valueOf(tag.secondsLeft(System.currentTimeMillis())),
                    "opponent", tag.opponentName() == null ? "-" : tag.opponentName());
        }
    }

    private void display(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.msg().send(sender, "players-only");
            return;
        }
        if (!player.hasPermission("pandacombat.display")) {
            plugin.msg().send(player, "no-permission");
            return;
        }
        Profile profile = plugin.profiles().get(player.getUniqueId());
        if (profile == null) {
            return;
        }
        String chosen;
        if (args.length >= 2) {
            chosen = args[1].toLowerCase(Locale.ROOT);
            if (!DISPLAYS.contains(chosen)) {
                plugin.msg().send(player, "display-unknown");
                return;
            }
        } else {
            boolean showing = plugin.combat().displayMode(player) != Settings.Display.NONE;
            Settings.Display def = plugin.settings().display;
            chosen = showing ? "none" : (def == Settings.Display.NONE ? "both" : def.name().toLowerCase(Locale.ROOT));
        }
        String stored = chosen.equals(plugin.settings().display.name().toLowerCase(Locale.ROOT)) ? null : chosen;
        profile.display(stored);
        plugin.storage().setDisplay(player.getUniqueId(), stored);
        plugin.msg().send(player, "display-set", "mode", chosen);
    }

    private void stats(CommandSender sender, String[] args) {
        if (args.length >= 2 && !sender.hasPermission("pandacombat.stats.others")) {
            plugin.msg().send(sender, "no-permission");
            return;
        }
        if (args.length < 2) {
            if (!(sender instanceof Player player)) {
                plugin.msg().send(sender, "players-only");
                return;
            }
            Profile profile = plugin.profiles().get(player.getUniqueId());
            if (profile != null) {
                sendStats(sender, profile.stats());
            }
            return;
        }
        Player online = Bukkit.getPlayerExact(args[1]);
        Profile profile = online == null ? null : plugin.profiles().get(online.getUniqueId());
        if (profile != null) {
            sendStats(sender, profile.stats());
            return;
        }
        String name = args[1];
        plugin.sched().async(() -> {
            try {
                Storage.PlayerRow row = plugin.storage().findPlayer(name);
                if (row == null) {
                    plugin.msg().send(sender, "player-not-found", "player", name);
                } else {
                    sendStats(sender, row.stats());
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Could not look up stats for " + name, e);
                plugin.msg().send(sender, "database-error");
            }
        });
    }

    private void sendStats(CommandSender to, CombatStats s) {
        plugin.msg().send(to, "stats", "player", s.name(), "kills", String.valueOf(s.kills()),
                "deaths", String.valueOf(s.deaths()), "kdr", s.kdrText(), "streak", String.valueOf(s.streak()),
                "best_streak", String.valueOf(s.bestStreak()));
    }

    private void top(CommandSender sender, String[] args) {
        Category category = args.length >= 2 ? Category.byId(args[1]) : Category.KILLS;
        if (category == null) {
            plugin.msg().send(sender, "top-unknown");
            return;
        }
        Leaderboards boards = plugin.leaderboards();
        List<Storage.TopEntry> list = boards.get(category);
        plugin.msg().send(sender, "top-header", "category", category.id().replace('_', ' '));
        if (list.isEmpty()) {
            plugin.msg().send(sender, "top-empty");
        }
        for (int i = 0; i < list.size(); i++) {
            plugin.msg().send(sender, "top-line", "position", String.valueOf(i + 1), "player", list.get(i).name(),
                    "value", category.format(list.get(i).value()));
        }
    }

    private void tag(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.msg().send(sender, "help-admin");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg().send(sender, "player-not-found", "player", args[1]);
            return;
        }
        int seconds = plugin.settings().tagSeconds;
        if (args.length >= 3) {
            try {
                seconds = Integer.parseInt(args[2]);
            } catch (NumberFormatException e) {
                seconds = 0;
            }
            if (seconds <= 0) {
                plugin.msg().send(sender, "bad-number", "value", args[2]);
                return;
            }
        }
        int s = seconds;
        plugin.combat().onThreadOf(target, () -> {
            boolean done = plugin.combat().tag(target, null, null, PlayerCombatTagEvent.Cause.COMMAND, s * 1000L);
            plugin.msg().send(sender, done ? "admin-tagged" : "admin-tag-failed", "player", target.getName(), "seconds", String.valueOf(s));
        });
    }

    private void untag(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.msg().send(sender, "help-admin");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg().send(sender, "player-not-found", "player", args[1]);
            return;
        }
        plugin.combat().onThreadOf(target, () -> {
            boolean done = plugin.combat().untag(target, PlayerCombatUntagEvent.Reason.ADMIN);
            plugin.msg().send(sender, done ? "admin-untagged" : "admin-not-tagged", "player", target.getName());
        });
    }

    private void zone(CommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "list";
        switch (action) {
            case "pos1", "pos2" -> {
                if (!(sender instanceof Player player)) {
                    plugin.msg().send(sender, "players-only");
                    return;
                }
                Location[] sel = selections.computeIfAbsent(player.getUniqueId(), k -> new Location[2]);
                Location at = player.getLocation().toBlockLocation();
                sel[action.equals("pos1") ? 0 : 1] = at;
                plugin.msg().send(player, "zone-pos", "pos", action, "x", String.valueOf(at.getBlockX()),
                        "y", String.valueOf(at.getBlockY()), "z", String.valueOf(at.getBlockZ()));
            }
            case "create" -> {
                if (!(sender instanceof Player player)) {
                    plugin.msg().send(sender, "players-only");
                    return;
                }
                if (args.length < 3 || !args[2].matches("[A-Za-z0-9_-]{1,32}")) {
                    plugin.msg().send(player, "zone-bad-name");
                    return;
                }
                Location[] sel = selections.get(player.getUniqueId());
                if (sel == null || sel[0] == null || sel[1] == null || !sel[0].getWorld().equals(sel[1].getWorld())) {
                    plugin.msg().send(player, "zone-need-pos");
                    return;
                }
                Zone zone = Zone.of(args[2], sel[0].getWorld().getName(), sel[0].getBlockX(), sel[0].getBlockY(),
                        sel[0].getBlockZ(), sel[1].getBlockX(), sel[1].getBlockY(), sel[1].getBlockZ());
                try {
                    plugin.zones().put(zone);
                } catch (IOException e) {
                    plugin.getLogger().log(Level.SEVERE, "Could not save zones.yml", e);
                    plugin.msg().send(player, "zone-save-failed");
                    return;
                }
                selections.remove(player.getUniqueId());
                plugin.msg().send(player, "zone-created", "zone", zone.name(), "blocks", String.valueOf(zone.volume()));
            }
            case "delete" -> {
                if (args.length < 3) {
                    plugin.msg().send(sender, "help-admin");
                    return;
                }
                try {
                    boolean removed = plugin.zones().remove(args[2]);
                    plugin.msg().send(sender, removed ? "zone-deleted" : "zone-unknown", "zone", args[2]);
                } catch (IOException e) {
                    plugin.getLogger().log(Level.SEVERE, "Could not save zones.yml", e);
                    plugin.msg().send(sender, "zone-save-failed");
                }
            }
            default -> {
                List<Zone> zones = plugin.zones().zones();
                if (zones.isEmpty()) {
                    plugin.msg().send(sender, "zone-list-empty");
                    return;
                }
                plugin.msg().send(sender, "zone-list-header", "count", String.valueOf(zones.size()));
                for (Zone z : zones) {
                    plugin.msg().send(sender, "zone-list-line", "zone", z.name(), "world", z.world(),
                            "from", z.minX() + " " + z.minY() + " " + z.minZ(), "to", z.maxX() + " " + z.maxY() + " " + z.maxZ());
                }
            }
        }
    }

    private void doctor(CommandSender sender) {
        // The report is ready after the command has returned, too late for an RCON reply, so non-players get it in the console.
        CommandSender to = sender instanceof Player ? sender : Bukkit.getConsoleSender();
        plugin.sched().async(() -> {
            Doctor.Report report = Doctor.run(plugin);
            plugin.msg().send(to, "doctor-header");
            for (String p : report.problems()) {
                plugin.msg().send(to, "doctor-problem", "text", p);
            }
            for (String n : report.notes()) {
                plugin.msg().send(to, "doctor-note", "text", n);
            }
            plugin.msg().send(to, report.problems().isEmpty() ? "doctor-ok" : "doctor-bad",
                    "count", String.valueOf(report.problems().size()));
        });
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, String @NotNull [] args) {
        boolean admin = sender.hasPermission("pandacombat.admin");
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.addAll(List.of("status", "display", "stats", "top"));
            if (admin) {
                options.addAll(List.of("tag", "untag", "zone", "reload", "doctor"));
            }
        } else if (args.length == 2) {
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "display" -> options.addAll(DISPLAYS);
                case "top" -> Arrays.stream(Category.values()).forEach(c -> options.add(c.id()));
                case "stats", "tag", "untag" -> Bukkit.getOnlinePlayers().forEach(p -> options.add(p.getName()));
                case "zone" -> {
                    if (admin) {
                        options.addAll(List.of("pos1", "pos2", "create", "delete", "list"));
                    }
                }
                default -> {
                }
            }
        } else if (args.length == 3 && admin && args[0].equalsIgnoreCase("zone") && args[1].equalsIgnoreCase("delete")) {
            plugin.zones().zones().forEach(z -> options.add(z.name()));
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.toLowerCase(Locale.ROOT).startsWith(typed));
        return options;
    }
}
