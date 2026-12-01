package dev.pandascript.pandacombat.storage;

import dev.pandascript.pandacombat.api.CombatStats;
import dev.pandascript.pandacombat.stats.Category;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * All database access. Writes that may lag go through one writer thread in order ({@link #flush} waits for them);
 * reads and the combat-logger steps that guard inventory run on the calling thread, which must not be a game thread
 * unless the method says otherwise.
 */
public final class Storage implements AutoCloseable {

    public record PlayerRow(UUID uuid, String name, int kills, int deaths, int streak, int bestStreak, boolean pvp,
                            boolean protectionEnded, String display) {
        public CombatStats stats() {
            return new CombatStats(uuid, name, kills, deaths, streak, bestStreak);
        }
    }

    public record SavedTag(long remainingMs, UUID opponent, String opponentName) {
    }

    /** A combat logger. state: ALIVE, KILLED (inventory dropped, owner not yet punished), APPLIED, EXPIRED, RETURNED. */
    public record LoggerRow(String id, UUID owner, String name, String server, String world, double x, double y,
                            double z, String items, int xp, String state, String killer, long created, long expires) {
    }

    public record TopEntry(String name, double value) {
    }

    @FunctionalInterface
    public interface Work {
        void run(Connection c) throws SQLException;
    }

    private final Database db;
    private final Logger log;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "PandaCombat-DB");
        t.setDaemon(true);
        return t;
    });

    public Storage(Database db, Logger log) {
        this.db = db;
        this.log = log;
    }

    public Database.Kind kind() {
        return db.kind();
    }

    /** Queues a write. Failures are logged with what was being written. */
    public void write(String what, Work work) {
        writer.execute(() -> {
            try (Connection c = db.connection()) {
                work.run(c);
            } catch (SQLException e) {
                log.log(Level.SEVERE, "Database write failed: " + what, e);
            }
        });
    }

    /** Waits until every queued write is done. */
    public void flush() {
        try {
            writer.submit(() -> { }).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException("database writes did not finish", e);
        }
    }

    public boolean ping() {
        try (Connection c = db.connection()) {
            return c.isValid(5);
        } catch (SQLException e) {
            return false;
        }
    }

    // ---- players and stats

    /** The player's row, created if missing, with the name brought up to date. */
    public PlayerRow loadPlayer(UUID uuid, String name) throws SQLException {
        String upsert = db.kind() == Database.Kind.MYSQL
                ? "INSERT INTO pc_players (uuid, name, updated) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE name = VALUES(name), updated = VALUES(updated)"
                : "INSERT INTO pc_players (uuid, name, updated) VALUES (?, ?, ?) ON CONFLICT(uuid) DO UPDATE SET name = excluded.name, updated = excluded.updated";
        try (Connection c = db.connection()) {
            try (PreparedStatement ps = c.prepareStatement(upsert)) {
                ps.setString(1, uuid.toString());
                ps.setString(2, name);
                ps.setLong(3, System.currentTimeMillis());
                ps.executeUpdate();
            }
            return findPlayer(c, "uuid = ?", uuid.toString());
        }
    }

    public PlayerRow findPlayer(UUID uuid) throws SQLException {
        try (Connection c = db.connection()) {
            return findPlayer(c, "uuid = ?", uuid.toString());
        }
    }

    /** By name, ignoring case; the most recently seen one if several players used the name. */
    public PlayerRow findPlayer(String name) throws SQLException {
        try (Connection c = db.connection()) {
            return findPlayer(c, "LOWER(name) = LOWER(?) ORDER BY updated DESC", name);
        }
    }

    private PlayerRow findPlayer(Connection c, String where, String arg) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT uuid, name, kills, deaths, streak, best_streak, pvp,"
                + " protection_ended, display FROM pc_players WHERE " + where)) {
            ps.setString(1, arg);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new PlayerRow(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getInt(3), rs.getInt(4),
                        rs.getInt(5), rs.getInt(6), rs.getInt(7) != 0, rs.getInt(8) != 0, rs.getString(9));
            }
        }
    }

    public void addKill(UUID uuid) {
        String best = db.kind() == Database.Kind.MYSQL ? "GREATEST" : "MAX";
        // best_streak first: MySQL evaluates SET left to right with already-updated values.
        update("kill for " + uuid, "UPDATE pc_players SET best_streak = " + best + "(best_streak, streak + 1),"
                + " streak = streak + 1, kills = kills + 1 WHERE uuid = ?", uuid);
    }

    public void addDeath(UUID uuid) {
        update("death for " + uuid, "UPDATE pc_players SET deaths = deaths + 1, streak = 0 WHERE uuid = ?", uuid);
    }

    public void setPvp(UUID uuid, boolean on) {
        write("pvp setting for " + uuid, c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE pc_players SET pvp = ? WHERE uuid = ?")) {
                ps.setInt(1, on ? 1 : 0);
                ps.setString(2, uuid.toString());
                ps.executeUpdate();
            }
        });
    }

    public void endProtection(UUID uuid) {
        update("protection end for " + uuid, "UPDATE pc_players SET protection_ended = 1 WHERE uuid = ?", uuid);
    }

    public void setDisplay(UUID uuid, String display) {
        write("display setting for " + uuid, c -> {
            try (PreparedStatement ps = c.prepareStatement("UPDATE pc_players SET display = ? WHERE uuid = ?")) {
                ps.setString(1, display);
                ps.setString(2, uuid.toString());
                ps.executeUpdate();
            }
        });
    }

    private void update(String what, String sql, UUID uuid) {
        write(what, c -> {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, uuid.toString());
                ps.executeUpdate();
            }
        });
    }

    public List<TopEntry> top(Category category, int limit) throws SQLException {
        List<TopEntry> out = new ArrayList<>();
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("SELECT name, " + category.orderBy() + " AS v FROM pc_players"
                     + " WHERE kills > 0 OR deaths > 0 ORDER BY v DESC, kills DESC, name LIMIT ?")) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new TopEntry(rs.getString(1), rs.getDouble(2)));
                }
            }
        }
        return out;
    }

    // ---- saved combat tags

    public void saveTag(UUID uuid, SavedTag tag) {
        write("combat tag for " + uuid, c -> saveTag(c, uuid, tag));
    }

    /** Saves on the calling thread; for shutdown. */
    public void saveTagNow(UUID uuid, SavedTag tag) throws SQLException {
        try (Connection c = db.connection()) {
            saveTag(c, uuid, tag);
        }
    }

    private void saveTag(Connection c, UUID uuid, SavedTag tag) throws SQLException {
        try (PreparedStatement del = c.prepareStatement("DELETE FROM pc_tags WHERE uuid = ?");
             PreparedStatement ins = c.prepareStatement("INSERT INTO pc_tags (uuid, remaining_ms, opponent, opponent_name, saved)"
                     + " VALUES (?, ?, ?, ?, ?)")) {
            del.setString(1, uuid.toString());
            del.executeUpdate();
            ins.setString(1, uuid.toString());
            ins.setLong(2, tag.remainingMs());
            ins.setString(3, tag.opponent() == null ? null : tag.opponent().toString());
            ins.setString(4, tag.opponentName());
            ins.setLong(5, System.currentTimeMillis());
            ins.executeUpdate();
        }
    }

    /**
     * The player's saved tag with the time spent offline taken off, or null if there is none or it has run out.
     * Doesn't delete it; see {@link #deleteTag}.
     */
    public SavedTag readTag(UUID uuid, long now) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("SELECT remaining_ms, opponent, opponent_name, saved FROM pc_tags WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                long left = rs.getLong(1) - Math.max(0, now - rs.getLong(4));
                if (left <= 0) {
                    return null;
                }
                String opp = rs.getString(2);
                return new SavedTag(left, opp == null ? null : UUID.fromString(opp), rs.getString(3));
            }
        }
    }

    public void deleteTag(UUID uuid) {
        update("delete combat tag of " + uuid, "DELETE FROM pc_tags WHERE uuid = ?", uuid);
    }

    // ---- server names

    /** Outcome of {@link #claimServer}. */
    public enum Claim {
        CLAIMED,
        /** Another server installation holds the name and is alive. */
        OTHER_SERVER,
        /** This installation's instance id is alive in another session: a copied server folder, or a crash moments ago. */
        SAME_FOLDER
    }

    /** The database's clock in milliseconds, so servers with different clocks agree on heartbeat ages. */
    public long dbNow() throws SQLException {
        try (Connection c = db.connection(); PreparedStatement ps = c.prepareStatement(nowSql(db.kind())); ResultSet rs = ps.executeQuery()) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /**
     * The query for the database's clock. On MySQL and MariaDB, UNIX_TIMESTAMP() without an argument: converting
     * NOW() back through the session time zone is an hour off during a daylight-saving fall-back. Whole seconds are
     * enough for heartbeats.
     */
    static String nowSql(Database.Kind kind) {
        return kind == Database.Kind.MYSQL
                ? "SELECT CAST(UNIX_TIMESTAMP() AS SIGNED) * 1000"
                : "SELECT CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)";
    }

    /**
     * Claims {@code name} for this server installation ({@code instance}, kept in the plugin folder) and this run of it
     * ({@code session}, new at every start). Succeeds if nobody holds the name, this run already does, or the holder's
     * last heartbeat is older than {@code staleMs}.
     */
    public Claim claimServer(String name, String instance, String session, long now, long staleMs) throws SQLException {
        try (Connection c = db.connection()) {
            String holder = null;
            String holderSession = null;
            long heartbeat = 0;
            try (PreparedStatement ps = c.prepareStatement("SELECT instance, session, heartbeat FROM pc_server_names WHERE name = ?")) {
                ps.setString(1, name);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        holder = rs.getString(1);
                        holderSession = rs.getString(2);
                        heartbeat = rs.getLong(3);
                    }
                }
            }
            if (holder == null) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO pc_server_names (name, instance, session, heartbeat)"
                        + " VALUES (?, ?, ?, ?)")) {
                    ps.setString(1, name);
                    ps.setString(2, instance);
                    ps.setString(3, session);
                    ps.setLong(4, now);
                    ps.executeUpdate();
                    return Claim.CLAIMED;
                } catch (SQLException e) {
                    return Claim.OTHER_SERVER; // another server inserted it first
                }
            }
            boolean mine = holder.equals(instance) && holderSession.equals(session);
            if (!mine && now - heartbeat <= staleMs) {
                return holder.equals(instance) ? Claim.SAME_FOLDER : Claim.OTHER_SERVER;
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE pc_server_names SET instance = ?, session = ?, heartbeat = ?"
                    + " WHERE name = ? AND instance = ? AND session = ? AND heartbeat = ?")) {
                ps.setString(1, instance);
                ps.setString(2, session);
                ps.setLong(3, now);
                ps.setString(4, name);
                ps.setString(5, holder);
                ps.setString(6, holderSession);
                ps.setLong(7, heartbeat);
                return ps.executeUpdate() == 1 ? Claim.CLAIMED : Claim.OTHER_SERVER;
            }
        }
    }

    /** Takes {@code name} whoever holds it. Only for SQLite, where the database belongs to this server folder. */
    public void takeServer(String name, String instance, String session, long now) throws SQLException {
        try (Connection c = db.connection()) {
            try (PreparedStatement del = c.prepareStatement("DELETE FROM pc_server_names WHERE name = ?")) {
                del.setString(1, name);
                del.executeUpdate();
            }
            try (PreparedStatement ins = c.prepareStatement("INSERT INTO pc_server_names (name, instance, session, heartbeat)"
                    + " VALUES (?, ?, ?, ?)")) {
                ins.setString(1, name);
                ins.setString(2, instance);
                ins.setString(3, session);
                ins.setLong(4, now);
                ins.executeUpdate();
            }
        }
    }

    /** Refreshes this run's claim. False if another server or session has taken the name over. */
    public boolean heartbeat(String name, String instance, String session, long now) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("UPDATE pc_server_names SET heartbeat = ? WHERE name = ? AND instance = ?"
                     + " AND session = ?")) {
            ps.setLong(1, now);
            ps.setString(2, name);
            ps.setString(3, instance);
            ps.setString(4, session);
            return ps.executeUpdate() == 1;
        }
    }

    public void releaseServer(String name, String instance, String session) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("DELETE FROM pc_server_names WHERE name = ? AND instance = ? AND session = ?")) {
            ps.setString(1, name);
            ps.setString(2, instance);
            ps.setString(3, session);
            ps.executeUpdate();
        }
    }

    // ---- combat loggers

    /** Stores a new ALIVE logger. Runs on the calling thread so the row exists before the NPC does. */
    public void insertLogger(LoggerRow row) throws SQLException {
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO pc_loggers (id, uuid, name, server, world, x, y, z, items,"
                     + " xp, state, killer, created, expires, updated) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, row.id());
            ps.setString(2, row.owner().toString());
            ps.setString(3, row.name());
            ps.setString(4, row.server());
            ps.setString(5, row.world());
            ps.setDouble(6, row.x());
            ps.setDouble(7, row.y());
            ps.setDouble(8, row.z());
            ps.setString(9, row.items());
            ps.setInt(10, row.xp());
            ps.setString(11, row.state());
            ps.setString(12, row.killer());
            ps.setLong(13, row.created());
            ps.setLong(14, row.expires());
            ps.setLong(15, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    /**
     * Moves a logger from one state to another on the calling thread. Returns false if it was not in {@code from}
     * (someone else already resolved it).
     */
    public boolean moveLogger(String id, String from, String to, String killer) throws SQLException {
        try (Connection c = db.connection()) {
            return moveLogger(c, id, from, to, killer);
        }
    }

    /** {@link #moveLogger} on the writer thread. */
    public void moveLoggerLater(String id, String from, String to) {
        write("combat logger " + id + " " + from + " -> " + to, c -> moveLogger(c, id, from, to, null));
    }

    private static boolean moveLogger(Connection c, String id, String from, String to, String killer) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("UPDATE pc_loggers SET state = ?, killer = COALESCE(?, killer), updated = ?"
                + " WHERE id = ? AND state = ?")) {
            ps.setString(1, to);
            ps.setString(2, killer);
            ps.setLong(3, System.currentTimeMillis());
            ps.setString(4, id);
            ps.setString(5, from);
            return ps.executeUpdate() == 1;
        }
    }

    /** This server's loggers in a state. */
    public List<LoggerRow> loggers(String server, String state) throws SQLException {
        return queryLoggers("server = ? AND state = ?", server, state);
    }

    /** One player's loggers on this server in a state. */
    public List<LoggerRow> loggers(UUID owner, String server, String state) throws SQLException {
        return queryLoggers("uuid = ? AND server = ? AND state = ?", owner.toString(), server, state);
    }

    private List<LoggerRow> queryLoggers(String where, String... args) throws SQLException {
        List<LoggerRow> out = new ArrayList<>();
        try (Connection c = db.connection();
             PreparedStatement ps = c.prepareStatement("SELECT id, uuid, name, server, world, x, y, z, items, xp, state,"
                     + " killer, created, expires FROM pc_loggers WHERE " + where + " ORDER BY created")) {
            for (int i = 0; i < args.length; i++) {
                ps.setString(i + 1, args[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(new LoggerRow(rs.getString(1), UUID.fromString(rs.getString(2)), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getDouble(6), rs.getDouble(7), rs.getDouble(8),
                            rs.getString(9), rs.getInt(10), rs.getString(11), rs.getString(12), rs.getLong(13),
                            rs.getLong(14)));
                }
            }
        }
        return out;
    }

    @Override
    public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) {
                log.severe("Database writes still running after 30 seconds; closing anyway.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        db.close();
    }
}
