package dev.pandascript.pandacombat.command;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.config.Settings;
import dev.pandascript.pandacombat.rules.ItemRule;
import dev.pandascript.pandacombat.util.Compat;
import dev.pandascript.pandacombat.util.Sched;
import dev.pandascript.pandacombat.zone.Zone;
import org.bukkit.Bukkit;

import java.util.ArrayList;
import java.util.List;

/** /combat doctor: what is wrong with the setup (problems) and what is worth knowing (notes). */
final class Doctor {

    record Report(List<String> problems, List<String> notes) {
    }

    private Doctor() {
    }

    /** Runs the checks. Off the game thread (it pings the database). */
    static Report run(PandaCombatPlugin plugin) {
        Settings s = plugin.settings();
        List<String> problems = new ArrayList<>(s.problems);
        List<String> notes = new ArrayList<>();
        notes.add("Running on " + (Sched.isFolia() ? "Folia" : "Paper") + " " + Bukkit.getMinecraftVersion()
                + ", storage " + s.storageType + ", server-name '" + plugin.serverName().name() + "'.");
        if (!plugin.serverName().held()) {
            problems.add("Another server holds server-name '" + plugin.serverName().name() + "', so combat loggers are off here.");
        }

        if (!plugin.storage().ping()) {
            problems.add("The database doesn't answer.");
        }
        if (s.punishment == Settings.Punishment.NPC) {
            for (org.bukkit.World w : Bukkit.getWorlds()) {
                if (plugin.loggers().mobDespawnsIn(w)) {
                    problems.add("World '" + w.getName() + "' is peaceful, so the " + plugin.loggers().npcType()
                            + " combat logger can't stay there; players who log out in combat there are killed instead.");
                }
            }
        }

        if (s.punishment == Settings.Punishment.NPC) {
            if (s.npcMobOnly || !Compat.hasMannequin()) {
                if (!plugin.loggers().fallbackValid()) {
                    problems.add("combat-log.npc.fallback-mob '" + s.npcFallbackMob + "' is not a mob that can be spawned; husk is used.");
                }
            }
            notes.add("Combat loggers are " + plugin.loggers().npcType() + "s standing " + s.npcSeconds + "s; "
                    + plugin.loggers().alive() + " standing now.");
        } else {
            notes.add("Combat log punishment: " + s.punishment.name().toLowerCase(java.util.Locale.ROOT) + ".");
        }

        for (ItemRule rule : plugin.itemRules().unavailable()) {
            if (s.itemRules.get(rule).mode() != ItemRule.Mode.ALLOW) {
                problems.add("item-rules." + rule.key() + ": this Minecraft version has no " + rule.item() + ".");
            }
        }

        for (String cmd : s.commands) {
            String label = cmd.contains(" ") ? cmd.substring(0, cmd.indexOf(' ')) : cmd;
            if (Bukkit.getCommandMap().getCommand(label) == null) {
                notes.add("command-blocker: no command '" + label + "' on this server (fine if a proxy or later plugin adds it).");
            }
        }

        for (Zone z : plugin.zones().zones()) {
            if (Bukkit.getWorld(z.world()) == null) {
                problems.add("Safe zone '" + z.name() + "' is in world '" + z.world() + "', which isn't loaded.");
            }
        }
        for (String w : s.disabledWorlds) {
            if (Bukkit.getWorlds().stream().noneMatch(world -> world.getName().equalsIgnoreCase(w))) {
                notes.add("tag.disabled-worlds: no loaded world '" + w + "'.");
            }
        }
        for (String w : s.forcedPvpWorlds) {
            if (Bukkit.getWorlds().stream().noneMatch(world -> world.getName().equalsIgnoreCase(w))) {
                notes.add("pvp-toggle.forced-worlds: no loaded world '" + w + "'.");
            }
        }

        boolean wgInstalled = Bukkit.getPluginManager().isPluginEnabled("WorldGuard");
        if (plugin.zones().worldGuardHooked()) {
            notes.add("WorldGuard: " + plugin.zones().worldGuardRegions() + " region(s) with pvp deny are safe zones.");
        } else if (wgInstalled && s.worldGuardZones) {
            problems.add("WorldGuard is installed but couldn't be hooked; see the startup log.");
        }
        notes.add(plugin.zones().zones().size() + " built-in safe zone(s).");
        notes.add("PlaceholderAPI: " + (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI") ? "hooked" : "not installed") + ".");
        return new Report(problems, notes);
    }
}
