package dev.pandascript.pandacombat.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every {@link StorageTest} again on MySQL/MariaDB. Runs when PANDACOMBAT_TEST_MYSQL is
 * "host:port:database:user:password" (the database is emptied of PandaCombat's tables first).
 */
@EnabledIfEnvironmentVariable(named = "PANDACOMBAT_TEST_MYSQL", matches = ".+")
class MysqlStorageTest extends StorageTest {

    private Database db;

    @Override
    protected Database database() throws Exception {
        String[] p = System.getenv("PANDACOMBAT_TEST_MYSQL").split(":", 5);
        db = Database.mysql(p[0], Integer.parseInt(p[1]), p[2], p[3], p[4], 2, "");
        try (Connection c = db.connection(); Statement st = c.createStatement()) {
            for (String table : new String[]{"pc_players", "pc_tags", "pc_loggers", "pc_server_names"}) {
                st.execute("DROP TABLE IF EXISTS " + table);
            }
        }
        return db;
    }

    @Test
    void clockIsRightDuringADaylightSavingFallBack() throws Exception {
        // 2025-10-26 01:30:00 UTC is 01:30 GMT, an hour London's clocks show twice.
        long instant = 1_761_442_200_000L;
        try (Connection c = db.connection(); Statement st = c.createStatement()) {
            st.execute("SET time_zone = 'Europe/London'");
            st.execute("SET timestamp = " + instant / 1000);
            try (ResultSet rs = st.executeQuery(Storage.nowSql(Database.Kind.MYSQL))) {
                rs.next();
                assertEquals(instant, rs.getLong(1));
            }
            st.execute("SET timestamp = DEFAULT");
        }
    }
}
