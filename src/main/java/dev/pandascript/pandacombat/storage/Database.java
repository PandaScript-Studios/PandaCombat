package dev.pandascript.pandacombat.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/** SQLite by default, MySQL or MariaDB through the MariaDB driver. */
public final class Database implements AutoCloseable {

    public enum Kind { SQLITE, MYSQL }

    private final Kind kind;
    private final HikariDataSource pool;

    private Database(Kind kind, HikariDataSource pool) {
        this.kind = kind;
        this.pool = pool;
    }

    public static Database sqlite(File file) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("PandaCombat-SQLite");
        c.setDriverClassName("org.sqlite.JDBC");
        c.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath());
        c.setMaximumPoolSize(1);
        c.setConnectionInitSql("PRAGMA journal_mode=WAL; PRAGMA busy_timeout=5000;");
        return new Database(Kind.SQLITE, new HikariDataSource(c));
    }

    public static Database mysql(String host, int port, String database, String user, String password,
                                 int poolSize, String parameters) {
        HikariConfig c = new HikariConfig();
        c.setPoolName("PandaCombat-MySQL");
        c.setDriverClassName("org.mariadb.jdbc.Driver");
        String params = parameters == null || parameters.isBlank() ? "" : "?" + parameters;
        c.setJdbcUrl("jdbc:mariadb://" + host + ":" + port + "/" + database + params);
        c.setUsername(user);
        c.setPassword(password);
        c.setMaximumPoolSize(Math.max(2, poolSize));
        c.setMinimumIdle(1);
        c.setMaxLifetime(1_500_000);
        // Joins, quits and logger deaths wait for the database on the game thread: fail fast rather than freeze.
        c.setConnectionTimeout(5_000);
        return new Database(Kind.MYSQL, new HikariDataSource(c));
    }

    public Kind kind() {
        return kind;
    }

    public Connection connection() throws SQLException {
        return pool.getConnection();
    }

    public void migrate() throws SQLException {
        String text = kind == Kind.MYSQL ? "MEDIUMTEXT" : "TEXT";
        String[] ddl = {
                "CREATE TABLE IF NOT EXISTS pc_players (uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(16) NOT NULL,"
                        + " kills INT NOT NULL DEFAULT 0, deaths INT NOT NULL DEFAULT 0, streak INT NOT NULL DEFAULT 0,"
                        + " best_streak INT NOT NULL DEFAULT 0, pvp INT NOT NULL DEFAULT 1,"
                        + " protection_ended INT NOT NULL DEFAULT 0, display VARCHAR(10), updated BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pc_tags (uuid VARCHAR(36) PRIMARY KEY, remaining_ms BIGINT NOT NULL,"
                        + " opponent VARCHAR(36), opponent_name VARCHAR(16), saved BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pc_loggers (id VARCHAR(36) PRIMARY KEY, uuid VARCHAR(36) NOT NULL,"
                        + " name VARCHAR(16) NOT NULL, server VARCHAR(32) NOT NULL, world VARCHAR(64) NOT NULL,"
                        + " x DOUBLE NOT NULL, y DOUBLE NOT NULL, z DOUBLE NOT NULL, items " + text + " NOT NULL,"
                        + " xp INT NOT NULL, state VARCHAR(10) NOT NULL, killer VARCHAR(16), created BIGINT NOT NULL,"
                        + " expires BIGINT NOT NULL, updated BIGINT NOT NULL)",
                "CREATE TABLE IF NOT EXISTS pc_server_names (name VARCHAR(32) PRIMARY KEY, instance VARCHAR(36) NOT NULL,"
                        + " session VARCHAR(36) NOT NULL, heartbeat BIGINT NOT NULL)"
        };
        try (Connection c = connection(); Statement st = c.createStatement()) {
            for (String sql : ddl) {
                st.execute(sql);
            }
            createIndex(st, "pc_loggers_owner", "pc_loggers", "uuid, state");
            createIndex(st, "pc_loggers_server", "pc_loggers", "server, state");
            createIndex(st, "pc_players_kills", "pc_players", "kills");
            createIndex(st, "pc_players_name", "pc_players", "name");
        }
    }

    private void createIndex(Statement st, String name, String table, String cols) throws SQLException {
        if (kind == Kind.SQLITE) {
            st.execute("CREATE INDEX IF NOT EXISTS " + name + " ON " + table + " (" + cols + ")");
            return;
        }
        try {
            st.execute("CREATE INDEX " + name + " ON " + table + " (" + cols + ")");
        } catch (SQLException e) {
            if (e.getErrorCode() != 1061) { // duplicate key name: already there
                throw e;
            }
        }
    }

    @Override
    public void close() {
        pool.close();
    }
}
