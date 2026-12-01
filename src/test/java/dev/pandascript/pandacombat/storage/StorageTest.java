package dev.pandascript.pandacombat.storage;

import dev.pandascript.pandacombat.logger.LoggerManager;
import dev.pandascript.pandacombat.stats.Category;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Against a real SQLite file, the same way the plugin uses it. */
class StorageTest {

    @TempDir
    File dir;
    private Storage storage;
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    @BeforeEach
    void open() throws Exception {
        Database db = Database.sqlite(new File(dir, "data.db"));
        db.migrate();
        db.migrate(); // a second start must not fail on existing tables and indexes
        storage = new Storage(db, Logger.getLogger("test"));
    }

    @AfterEach
    void close() {
        storage.close();
    }

    @Test
    void killsDeathsAndStreaks() throws Exception {
        storage.loadPlayer(alice, "Alice");
        storage.loadPlayer(bob, "Bob");
        storage.addKill(alice);
        storage.addKill(alice);
        storage.addKill(alice);
        storage.addDeath(alice);
        storage.addKill(alice);
        storage.addDeath(bob);
        storage.flush();
        Storage.PlayerRow a = storage.findPlayer(alice);
        assertEquals(4, a.kills());
        assertEquals(1, a.deaths());
        assertEquals(1, a.streak());
        assertEquals(3, a.bestStreak());
        assertEquals("Alice", storage.findPlayer("alice").name());
        assertEquals(1, storage.findPlayer(bob).deaths());
    }

    @Test
    void loadingAgainKeepsStatsAndUpdatesTheName() throws Exception {
        storage.loadPlayer(alice, "Alice");
        storage.addKill(alice);
        storage.setPvp(alice, false);
        storage.endProtection(alice);
        storage.setDisplay(alice, "none");
        storage.flush();
        Storage.PlayerRow row = storage.loadPlayer(alice, "Alice2");
        assertEquals("Alice2", row.name());
        assertEquals(1, row.kills());
        assertFalse(row.pvp());
        assertTrue(row.protectionEnded());
        assertEquals("none", row.display());
    }

    @Test
    void leaderboardsRankHighestFirst() throws Exception {
        storage.loadPlayer(alice, "Alice");
        storage.loadPlayer(bob, "Bob");
        UUID carl = UUID.randomUUID();
        storage.loadPlayer(carl, "Carl"); // no fights: left off the boards
        storage.addKill(alice);
        storage.addKill(bob);
        storage.addKill(bob);
        storage.addDeath(bob);
        storage.addDeath(bob);
        storage.addDeath(bob);
        storage.flush();
        List<Storage.TopEntry> kills = storage.top(Category.KILLS, 10);
        assertEquals(2, kills.size());
        assertEquals("Bob", kills.get(0).name());
        List<Storage.TopEntry> kdr = storage.top(Category.KDR, 10);
        assertEquals("Alice", kdr.get(0).name());
        assertEquals(1.0, kdr.get(0).value(), 0.0001);
        assertEquals(2.0 / 3, kdr.get(1).value(), 0.0001);
    }

    @Test
    void savedTagIsTakenOnce() throws Exception {
        storage.saveTag(alice, new Storage.SavedTag(9_000, bob, "Bob"));
        storage.saveTag(alice, new Storage.SavedTag(7_000, bob, "Bob"));
        storage.flush();
        Storage.SavedTag tag = storage.takeTag(alice);
        assertEquals(7_000, tag.remainingMs());
        assertEquals(bob, tag.opponent());
        assertNull(storage.takeTag(alice));
    }

    private Storage.LoggerRow logger(String server) {
        long now = System.currentTimeMillis();
        return new Storage.LoggerRow(UUID.randomUUID().toString(), alice, "Alice", server, "world", 1, 64, 1,
                "items", 35, LoggerManager.ALIVE, null, now, now + 10_000);
    }

    @Test
    void aKilledLoggerCanOnlyBeKilledOnceAndAppliedOnce() throws Exception {
        Storage.LoggerRow row = logger("lobby");
        storage.insertLogger(row);
        assertTrue(storage.moveLogger(row.id(), LoggerManager.ALIVE, LoggerManager.KILLED, "Bob"));
        // A second ending of the same logger (expiry racing the kill) must not go through.
        assertFalse(storage.moveLogger(row.id(), LoggerManager.ALIVE, LoggerManager.EXPIRED, null));
        assertFalse(storage.moveLogger(row.id(), LoggerManager.ALIVE, LoggerManager.KILLED, "Carl"));
        List<Storage.LoggerRow> waiting = storage.loggers(alice, "lobby", LoggerManager.KILLED);
        assertEquals(1, waiting.size());
        assertEquals("Bob", waiting.get(0).killer());
        assertEquals("items", waiting.get(0).items());
        assertEquals(35, waiting.get(0).xp());
        storage.moveLoggerLater(row.id(), LoggerManager.KILLED, LoggerManager.APPLIED);
        storage.flush();
        assertTrue(storage.loggers(alice, "lobby", LoggerManager.KILLED).isEmpty());
        assertFalse(storage.moveLogger(row.id(), LoggerManager.KILLED, LoggerManager.APPLIED, null));
    }

    @Test
    void killedLoggersOnlyPunishOnTheirOwnServer() throws Exception {
        Storage.LoggerRow row = logger("survival");
        storage.insertLogger(row);
        storage.moveLogger(row.id(), LoggerManager.ALIVE, LoggerManager.KILLED, "Bob");
        assertTrue(storage.loggers(alice, "lobby", LoggerManager.KILLED).isEmpty());
        assertEquals(1, storage.loggers(alice, "survival", LoggerManager.KILLED).size());
    }

    @Test
    void aliveLoggersFromACrashAreFoundPerServer() throws Exception {
        storage.insertLogger(logger("lobby"));
        storage.insertLogger(logger("lobby"));
        storage.insertLogger(logger("survival"));
        assertEquals(2, storage.loggers("lobby", LoggerManager.ALIVE).size());
        for (Storage.LoggerRow r : storage.loggers("lobby", LoggerManager.ALIVE)) {
            assertTrue(storage.moveLogger(r.id(), LoggerManager.ALIVE, LoggerManager.EXPIRED, null));
        }
        assertTrue(storage.loggers("lobby", LoggerManager.ALIVE).isEmpty());
        assertEquals(1, storage.loggers("survival", LoggerManager.ALIVE).size());
    }
}
