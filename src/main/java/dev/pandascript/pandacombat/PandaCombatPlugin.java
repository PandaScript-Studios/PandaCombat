package dev.pandascript.pandacombat;

import dev.pandascript.pandacombat.api.PandaCombatApi;
import dev.pandascript.pandacombat.command.CombatCommand;
import dev.pandascript.pandacombat.command.PvpCommand;
import dev.pandascript.pandacombat.config.Messages;
import dev.pandascript.pandacombat.config.Settings;
import dev.pandascript.pandacombat.hook.Placeholders;
import dev.pandascript.pandacombat.listener.ConnectionListener;
import dev.pandascript.pandacombat.listener.FightListener;
import dev.pandascript.pandacombat.listener.PendingKicks;
import dev.pandascript.pandacombat.logger.LoggerManager;
import dev.pandascript.pandacombat.logger.ServerName;
import dev.pandascript.pandacombat.protect.Protection;
import dev.pandascript.pandacombat.rules.CommandBlocker;
import dev.pandascript.pandacombat.rules.EffectBans;
import dev.pandascript.pandacombat.rules.ItemRules;
import dev.pandascript.pandacombat.stats.Leaderboards;
import dev.pandascript.pandacombat.stats.Profiles;
import dev.pandascript.pandacombat.stats.StatsService;
import dev.pandascript.pandacombat.storage.Database;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.tag.Attribution;
import dev.pandascript.pandacombat.tag.CombatManager;
import dev.pandascript.pandacombat.tag.Tag;
import dev.pandascript.pandacombat.update.UpdateChecker;
import dev.pandascript.pandacombat.util.Sched;
import dev.pandascript.pandacombat.zone.SafeZones;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.SQLException;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

public final class PandaCombatPlugin extends JavaPlugin {

    private static final int BSTATS_ID = 35823;

    private Sched sched;
    private volatile Settings settings;
    private volatile Messages msg;
    private Storage storage;
    private Profiles profiles;
    private StatsService stats;
    private Leaderboards leaderboards;
    private CombatManager combat;
    private LoggerManager loggers;
    private SafeZones zones;
    private Protection protection;
    private ItemRules itemRules;
    private EffectBans effects;
    private UpdateChecker updates;
    private ServerName serverName;
    private PendingKicks pendingKicks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        sched = new Sched(this);
        settings = new Settings(getConfig());
        msg = new Messages(this);
        for (String problem : settings.problems) {
            getLogger().warning("config.yml: " + problem);
        }
        String storageProblem = Settings.storageProblem(settings.storageType, settings.serverName);
        if (storageProblem != null) {
            getLogger().severe(storageProblem + " PandaCombat is turning itself off.");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        try {
            Database db = "mysql".equals(settings.storageType)
                    ? Database.mysql(settings.mysqlHost, settings.mysqlPort, settings.mysqlDatabase, settings.mysqlUser,
                    settings.mysqlPassword, settings.mysqlPool, settings.mysqlParameters)
                    : Database.sqlite(new File(getDataFolder(), "data.db"));
            db.migrate();
            storage = new Storage(db, getLogger());
            ServerName name = new ServerName(settings.serverName, instanceId(), storage, getLogger());
            String refused = name.claim();
            if (refused != null) {
                getLogger().severe(refused + " PandaCombat is turning itself off.");
                Bukkit.getPluginManager().disablePlugin(this);
                return;
            }
            serverName = name;
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Storage could not start, PandaCombat is turning itself off", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }
        serverName.start(sched);

        profiles = new Profiles();
        stats = new StatsService(profiles, storage);
        leaderboards = new Leaderboards(storage, sched, getLogger());
        combat = new CombatManager(this);
        loggers = new LoggerManager(this);
        zones = new SafeZones(this);
        zones.load();
        zones.hookWorldGuard();
        itemRules = new ItemRules(this);
        effects = new EffectBans(this);
        Attribution attribution = new Attribution(this);
        protection = new Protection(this, attribution);

        try {
            int recovered = loggers.recover();
            if (recovered > 0) {
                getLogger().info(recovered + " combat logger(s) were still standing when the server last stopped;"
                        + " their owners keep their items.");
            }
        } catch (SQLException e) {
            getLogger().log(Level.SEVERE, "Could not resolve combat loggers left from the last run, PandaCombat is turning itself off", e);
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        ConnectionListener connections = new ConnectionListener(this);
        pendingKicks = new PendingKicks(this);
        listen(pendingKicks, connections, attribution, protection, new FightListener(this, attribution), loggers, zones, itemRules,
                effects, new CommandBlocker(this));
        command("combat", new CombatCommand(this));
        command("pvp", new PvpCommand(this));

        if (!Sched.isFolia()) {
            loggers.adoptLoaded();
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                connections.load(p.getUniqueId(), p.getName());
            } catch (SQLException | IllegalStateException e) {
                getLogger().log(Level.SEVERE, "Could not load " + p.getName(), e);
                continue;
            }
            sched.entity(p, () -> connections.joined(p));
        }

        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            new Placeholders(this).register();
            getLogger().info("PlaceholderAPI found: %pandacombat_...% placeholders are on.");
        }
        getServer().getServicesManager().register(PandaCombatApi.class, new PandaCombatApi(this), this, ServicePriority.Normal);
        leaderboards.start(settings.leaderboardRefresh);
        startMetrics();
        if (settings.updateChecker) {
            updates = new UpdateChecker(sched, getLogger(), getPluginMeta().getVersion());
            updates.start();
        }
        getLogger().info("PandaCombat " + getPluginMeta().getVersion() + " ready on " + (Sched.isFolia() ? "Folia" : "Paper")
                + ": storage " + settings.storageType + ", combat log punishment "
                + settings.punishment.name().toLowerCase(Locale.ROOT)
                + (settings.punishment == Settings.Punishment.NPC ? " (" + loggers.npcType() + ")" : "")
                + ", " + zones.zones().size() + " safe zone(s).");
    }

    /** A random id for this server folder, kept in instance-id, so a restart reclaims its own server-name at once. */
    private String instanceId() throws java.io.IOException {
        java.nio.file.Path file = getDataFolder().toPath().resolve("instance-id");
        if (java.nio.file.Files.exists(file)) {
            return java.nio.file.Files.readString(file).trim();
        }
        String id = UUID.randomUUID().toString();
        java.nio.file.Files.writeString(file, id);
        return id;
    }

    private void startMetrics() {
        Metrics metrics = new Metrics(this, BSTATS_ID);
        metrics.addCustomChart(new SimplePie("storage_type", () -> settings.storageType));
        metrics.addCustomChart(new SimplePie("punishment", () -> settings.punishment.name().toLowerCase(Locale.ROOT)));
        metrics.addCustomChart(new SimplePie("timer_display", () -> settings.display.name().toLowerCase(Locale.ROOT)));
        metrics.addCustomChart(new SimplePie("worldguard", () -> zones.worldGuardHooked() ? "Hooked" : "Not used"));
        metrics.addCustomChart(new SimplePie("newbie_protection", () -> settings.protection ? "On" : "Off"));
    }

    @Override
    public void onDisable() {
        if (updates != null) {
            updates.stop();
        }
        if (leaderboards != null) {
            leaderboards.stop();
        }
        if (storage == null) {
            return;
        }
        if (loggers != null) {
            loggers.shutdown();
        }
        if (combat != null) {
            long now = System.currentTimeMillis();
            for (Map.Entry<UUID, Tag> e : combat.all().entrySet()) {
                Tag tag = e.getValue();
                try {
                    storage.saveTagNow(e.getKey(), new Storage.SavedTag(tag.remaining(now), tag.opponent(), tag.opponentName()));
                } catch (SQLException ex) {
                    getLogger().log(Level.SEVERE, "Could not save the combat tag of " + e.getKey(), ex);
                }
            }
        }
        if (serverName != null) {
            serverName.stop();
        }
        storage.close();
    }

    /** Re-reads config.yml, messages.yml and zones.yml. Storage settings need a restart. */
    public void reload() {
        reloadConfig();
        Settings next = new Settings(getConfig());
        for (String problem : next.problems) {
            getLogger().warning("config.yml: " + problem);
        }
        if (!next.serverName.equals(serverName.name())) {
            getLogger().warning("server-name changed to '" + next.serverName + "' in config.yml; that needs a restart."
                    + " This server keeps using '" + serverName.name() + "' until then.");
        }
        settings = next;
        msg = new Messages(this);
        zones.load();
        zones.hookWorldGuard();
        leaderboards.start(next.leaderboardRefresh);
        for (Player p : Bukkit.getOnlinePlayers()) {
            sched.entity(p, () -> effects.strip(p));
        }
    }

    private void listen(Listener... listeners) {
        for (Listener l : listeners) {
            getServer().getPluginManager().registerEvents(l, this);
        }
    }

    private void command(String name, TabExecutor executor) {
        PluginCommand c = getCommand(name);
        if (c == null) {
            throw new IllegalStateException("command " + name + " is missing from plugin.yml");
        }
        c.setExecutor(executor);
        c.setTabCompleter(executor);
    }

    public PendingKicks pendingKicks() {
        return pendingKicks;
    }

    /** This server's server-name, fixed at startup. */
    public ServerName serverName() {
        return serverName;
    }

    public Sched sched() {
        return sched;
    }

    public Settings settings() {
        return settings;
    }

    public Messages msg() {
        return msg;
    }

    public Storage storage() {
        return storage;
    }

    public Profiles profiles() {
        return profiles;
    }

    public StatsService stats() {
        return stats;
    }

    public Leaderboards leaderboards() {
        return leaderboards;
    }

    public CombatManager combat() {
        return combat;
    }

    public LoggerManager loggers() {
        return loggers;
    }

    public SafeZones zones() {
        return zones;
    }

    public Protection protection() {
        return protection;
    }

    public ItemRules itemRules() {
        return itemRules;
    }

    public EffectBans effects() {
        return effects;
    }

    public UpdateChecker updates() {
        return updates;
    }
}
