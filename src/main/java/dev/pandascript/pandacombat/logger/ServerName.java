package dev.pandascript.pandacombat.logger;

import dev.pandascript.pandacombat.storage.Database;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.util.Sched;

import java.sql.SQLException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * This server's server-name, claimed in the database so two running servers can't use the same one (they would end
 * and apply each other's combat loggers). The name is fixed when the plugin starts. The claim names this installation
 * (plugins/PandaCombat/instance-id) and this run of it, and is kept alive by a heartbeat on the database's clock.
 * While another server holds the name, combat loggers are off here.
 */
public final class ServerName {

    static final long STALE_MS = 20_000;
    private static final long WAIT_MS = STALE_MS + 5_000;
    private static final long HEARTBEAT_SECONDS = 5;

    private final String name;
    private final String instance;
    private final String session = UUID.randomUUID().toString();
    private final Storage storage;
    private final Logger log;
    private volatile boolean held;
    private boolean stopped;
    private Sched.Cancellable timer;

    public ServerName(String name, String instance, Storage storage, Logger log) {
        this.name = name;
        this.instance = instance;
        this.storage = storage;
        this.log = log;
    }

    public String name() {
        return name;
    }

    /** True while this server holds its name; combat loggers only run then. */
    public boolean held() {
        return held;
    }

    /**
     * Claims the name at startup. A holder that went quiet less than 20 seconds ago (this server's own crash, say) is
     * waited out. Returns null once claimed, or why it can't be.
     */
    public String claim() throws SQLException, InterruptedException {
        if (storage.kind() == Database.Kind.SQLITE) {
            // An SQLite file belongs to one server folder; an earlier session's claim can only be this server's own.
            storage.takeServer(name, instance, session, storage.dbNow());
            held = true;
            return null;
        }
        long deadline = System.currentTimeMillis() + WAIT_MS;
        boolean told = false;
        while (true) {
            Storage.Claim claim = storage.claimServer(name, instance, session, storage.dbNow(), STALE_MS);
            if (claim == Storage.Claim.CLAIMED) {
                held = true;
                return null;
            }
            if (System.currentTimeMillis() > deadline) {
                return claim == Storage.Claim.SAME_FOLDER
                        ? "server-name '" + name + "' is in use by another running server started from a copy of this server"
                        + " folder (same plugins/PandaCombat/instance-id). Delete instance-id in the copy and give it its own server-name."
                        : "server-name '" + name + "' is in use by another running server on the same database."
                        + " Give this server its own server-name.";
            }
            if (!told) {
                log.warning("server-name '" + name + "' was in use until moments ago (a crash just now, or another server);"
                        + " waiting up to " + WAIT_MS / 1000 + " seconds for it to free up.");
                told = true;
            }
            Thread.sleep(1000);
        }
    }

    public void start(Sched sched) {
        timer = sched.asyncTimer(HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS, this::tick);
    }

    private synchronized void tick() {
        if (stopped) {
            return;
        }
        try {
            if (held && !storage.heartbeat(name, instance, session, storage.dbNow())) {
                held = false;
                log.severe("Another server took over server-name '" + name + "'. Combat loggers are off here until this server"
                        + " gets the name back: players who log out in combat are killed instead, and killed loggers wait.");
            }
            if (!held && storage.claimServer(name, instance, session, storage.dbNow(), STALE_MS) == Storage.Claim.CLAIMED) {
                held = true;
                log.warning("server-name '" + name + "' is this server's again; combat loggers are back on.");
            }
        } catch (SQLException e) {
            log.log(Level.WARNING, "Could not refresh the server-name claim", e);
        }
    }

    /** Stops the heartbeat and gives the name up; waits for a heartbeat in progress so it can't re-claim afterwards. */
    public synchronized void stop() {
        stopped = true;
        if (timer != null) {
            timer.cancel();
        }
        try {
            storage.releaseServer(name, instance, session);
        } catch (SQLException e) {
            log.log(Level.WARNING, "Could not release server-name '" + name + "'", e);
        }
    }
}
