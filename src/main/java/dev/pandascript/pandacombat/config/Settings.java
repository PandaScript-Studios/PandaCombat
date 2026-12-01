package dev.pandascript.pandacombat.config;

import dev.pandascript.pandacombat.rules.ItemRule;
import dev.pandascript.pandacombat.util.Compat;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** config.yml, read once. Values that can't be used are replaced by the default and listed in {@link #problems}. */
public final class Settings {

    public enum Punishment { NPC, KILL, NONE }

    public enum Display { ACTIONBAR, BOSSBAR, BOTH, NONE }

    public final List<String> problems = new ArrayList<>();

    public final String storageType;
    public final String mysqlHost;
    public final int mysqlPort;
    public final String mysqlDatabase;
    public final String mysqlUser;
    public final String mysqlPassword;
    public final int mysqlPool;
    public final String mysqlParameters;
    public final String serverName;
    public final boolean updateChecker;

    public final int tagSeconds;
    public final Set<String> disabledWorlds;
    public final boolean tagAttacker;
    public final boolean tagVictim;
    public final boolean tagTnt;
    public final boolean tagCrystal;
    public final boolean tagAnchor;

    public final Display display;
    public final String bossbarColor;

    public final Punishment punishment;
    public final int npcSeconds;
    public final boolean npcMobOnly;
    public final String npcFallbackMob;
    public final Set<String> exemptKickCauses;
    public final List<String> exemptKickReasons;
    public final boolean exemptTimeout;

    public final boolean commandWhitelist;
    public final List<String> commands;

    public final Map<ItemRule, ItemRule.Setting> itemRules;
    public final Set<PotionEffectType> bannedEffects;

    public final boolean worldGuardZones;
    public final boolean wall;
    public final Material wallBlock;
    public final int wallRadius;

    public final boolean protection;
    public final int protectionMinutes;
    public final boolean protectionBossbar;

    public final boolean pvpToggle;
    public final int pvpToggleCooldown;
    public final Set<String> forcedPvpWorlds;

    public final int leaderboardRefresh;
    public final boolean killRecap;

    public Settings(FileConfiguration c) {
        storageType = choice(c, "storage.type", "sqlite", "sqlite", "mysql");
        mysqlHost = c.getString("storage.mysql.host", "localhost");
        mysqlPort = c.getInt("storage.mysql.port", 3306);
        mysqlDatabase = c.getString("storage.mysql.database", "pandacombat");
        mysqlUser = c.getString("storage.mysql.username", "root");
        mysqlPassword = c.getString("storage.mysql.password", "");
        mysqlPool = c.getInt("storage.mysql.pool-size", 4);
        mysqlParameters = c.getString("storage.mysql.parameters", "");
        String server = c.getString("server-name", "default");
        if (server == null || server.isBlank() || server.length() > 32) {
            problems.add("server-name must be 1 to 32 characters; using 'default'");
            server = "default";
        }
        serverName = server;
        updateChecker = c.getBoolean("update-checker", true);

        tagSeconds = positive(c, "tag.duration", 15);
        disabledWorlds = lowerSet(c.getStringList("tag.disabled-worlds"));
        tagAttacker = c.getBoolean("tag.tag-attacker", true);
        tagVictim = c.getBoolean("tag.tag-victim", true);
        tagTnt = c.getBoolean("tag.explosions.tnt", true);
        tagCrystal = c.getBoolean("tag.explosions.end-crystal", true);
        tagAnchor = c.getBoolean("tag.explosions.respawn-anchor", true);

        display = Display.valueOf(choice(c, "display.mode", "both", "actionbar", "bossbar", "both", "none").toUpperCase(Locale.ROOT));
        bossbarColor = choice(c, "display.bossbar-color", "red", "pink", "blue", "red", "green", "yellow", "purple", "white");

        punishment = Punishment.valueOf(choice(c, "combat-log.punishment", "npc", "npc", "kill", "none").toUpperCase(Locale.ROOT));
        npcSeconds = positive(c, "combat-log.npc.duration", 10);
        npcMobOnly = "mob".equals(choice(c, "combat-log.npc.entity", "auto", "auto", "mob"));
        npcFallbackMob = c.getString("combat-log.npc.fallback-mob", "husk").toLowerCase(Locale.ROOT);
        exemptKickCauses = new LinkedHashSet<>();
        for (String s : c.getStringList("combat-log.exempt-kick-causes")) {
            exemptKickCauses.add(s.toUpperCase(Locale.ROOT));
        }
        exemptKickReasons = new ArrayList<>();
        for (String s : c.getStringList("combat-log.exempt-kick-reasons")) {
            if (!s.isBlank()) {
                exemptKickReasons.add(s.toLowerCase(Locale.ROOT));
            }
        }
        exemptTimeout = c.getBoolean("combat-log.exempt-timeout", false);

        commandWhitelist = "whitelist".equals(choice(c, "command-blocker.mode", "blacklist", "blacklist", "whitelist"));
        List<String> cmds = new ArrayList<>();
        for (String s : c.getStringList("command-blocker.commands")) {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (t.startsWith("/")) {
                t = t.substring(1);
            }
            if (!t.isEmpty()) {
                cmds.add(t);
            }
        }
        commands = Collections.unmodifiableList(cmds);

        Map<ItemRule, ItemRule.Setting> rules = new EnumMap<>(ItemRule.class);
        for (ItemRule rule : ItemRule.values()) {
            rules.put(rule, itemRule(c, rule));
        }
        itemRules = Collections.unmodifiableMap(rules);

        Set<PotionEffectType> effects = new LinkedHashSet<>();
        for (String s : c.getStringList("banned-effects")) {
            PotionEffectType type = Compat.effect(s);
            if (type == null) {
                problems.add("banned-effects: unknown effect '" + s + "'");
            } else {
                effects.add(type);
            }
        }
        bannedEffects = Collections.unmodifiableSet(effects);

        worldGuardZones = c.getBoolean("safe-zones.worldguard", true);
        wall = c.getBoolean("safe-zones.wall.enabled", true);
        String blockName = c.getString("safe-zones.wall.block", "red_stained_glass");
        Material block = Compat.material(blockName);
        if (block == null || !block.isBlock()) {
            problems.add("safe-zones.wall.block: '" + blockName + "' is not a block; using red_stained_glass");
            block = Material.RED_STAINED_GLASS;
        }
        wallBlock = block;
        int radius = c.getInt("safe-zones.wall.radius", 6);
        if (radius < 1 || radius > 12) {
            problems.add("safe-zones.wall.radius must be 1 to 12; using 6");
            radius = 6;
        }
        wallRadius = radius;

        protection = c.getBoolean("newbie-protection.enabled", true);
        protectionMinutes = positive(c, "newbie-protection.minutes", 60);
        protectionBossbar = c.getBoolean("newbie-protection.bossbar", true);

        pvpToggle = c.getBoolean("pvp-toggle.enabled", true);
        int cooldown = c.getInt("pvp-toggle.cooldown", 30);
        if (cooldown < 0) {
            problems.add("pvp-toggle.cooldown can't be negative; using 30");
            cooldown = 30;
        }
        pvpToggleCooldown = cooldown;
        forcedPvpWorlds = lowerSet(c.getStringList("pvp-toggle.forced-worlds"));

        leaderboardRefresh = Math.max(30, positive(c, "leaderboards.refresh-seconds", 300));
        killRecap = c.getBoolean("kill-recap", true);
    }

    private ItemRule.Setting itemRule(FileConfiguration c, ItemRule rule) {
        String path = "item-rules." + rule.key();
        ConfigurationSection s = c.getConfigurationSection(path);
        if (s == null) {
            return ItemRule.Setting.ALLOWED;
        }
        String mode = s.getString("mode", "allow").toLowerCase(Locale.ROOT);
        int seconds = s.getInt("seconds", 0);
        switch (mode) {
            case "allow":
                return ItemRule.Setting.ALLOWED;
            case "block":
                return new ItemRule.Setting(ItemRule.Mode.BLOCK, 0);
            case "cooldown":
                if (rule == ItemRule.TOTEM) {
                    problems.add(path + ": totems can only be allowed or blocked; allowing them");
                    return ItemRule.Setting.ALLOWED;
                }
                if (seconds <= 0) {
                    problems.add(path + ": a cooldown needs seconds above 0; allowing it");
                    return ItemRule.Setting.ALLOWED;
                }
                return new ItemRule.Setting(ItemRule.Mode.COOLDOWN, seconds);
            default:
                problems.add(path + ".mode must be allow, block or cooldown; allowing it");
                return ItemRule.Setting.ALLOWED;
        }
    }

    private String choice(FileConfiguration c, String path, String def, String... allowed) {
        String v = c.getString(path, def).toLowerCase(Locale.ROOT);
        for (String a : allowed) {
            if (a.equals(v)) {
                return v;
            }
        }
        problems.add(path + " must be one of " + String.join(", ", allowed) + "; using " + def);
        return def;
    }

    private int positive(FileConfiguration c, String path, int def) {
        int v = c.getInt(path, def);
        if (v <= 0) {
            problems.add(path + " must be above 0; using " + def);
            return def;
        }
        return v;
    }

    private static Set<String> lowerSet(List<String> list) {
        Set<String> out = new LinkedHashSet<>();
        for (String s : list) {
            out.add(s.toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * Why this storage setup can't run, or null. Servers sharing MySQL resolve combat loggers by server-name, so
     * the default name there would let one server end or apply another's loggers.
     */
    public static String storageProblem(String storageType, String serverName) {
        if ("mysql".equals(storageType) && "default".equals(serverName)) {
            return "storage.type is mysql but server-name is still 'default'. Give every server that shares the database"
                    + " its own server-name.";
        }
        return null;
    }

    public boolean taggingDisabledIn(String world) {
        return disabledWorlds.contains(world.toLowerCase(Locale.ROOT));
    }

    public boolean pvpForcedIn(String world) {
        return forcedPvpWorlds.contains(world.toLowerCase(Locale.ROOT));
    }
}
