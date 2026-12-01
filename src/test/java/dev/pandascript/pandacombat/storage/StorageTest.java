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
    protected Storage storage;
    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    /** The database under test; {@link MysqlStorageTest} runs the same tests on MySQL/MariaDB. */
    protected Database database() throws Exception {
        return Database.sqlite(new File(dir, "data.db"));
    }

    @BeforeEach
    void open() throws Exception {
        Database db = database();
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
    void savedTagIsReadWithoutDeletingUntilDeleted() throws Exception {
        storage.saveTag(alice, new Storage.SavedTag(9_000, bob, "Bob"));
        storage.saveTag(alice, new Storage.SavedTag(7_000, bob, "Bob"));
        storage.flush();
        long now = System.currentTimeMillis();
        Storage.SavedTag tag = storage.readTag(alice, now);
        assertEquals(bob, tag.opponent());
        assertTrue(tag.remainingMs() > 6_000 && tag.remainingMs() <= 7_000, String.valueOf(tag.remainingMs()));
        // A login that never reaches the world must not lose the tag.
        assertTrue(storage.readTag(alice, now) != null);
        storage.deleteTag(alice);
        storage.flush();
        assertNull(storage.readTag(alice, now));
    }

    @Test
    void savedTagCountsDownWhileOfflineAndExpires() throws Exception {
        storage.saveTag(alice, new Storage.SavedTag(10_000, bob, "Bob"));
        storage.flush();
        long now = System.currentTimeMillis();
        Storage.SavedTag later = storage.readTag(alice, now + 4_000);
        assertTrue(later.remainingMs() <= 6_000 && later.remainingMs() > 5_000, String.valueOf(later.remainingMs()));
        assertNull(storage.readTag(alice, now + 10_500), "a tag saved long ago must not come back at an unrelated login");
    }

    @Test
    void serverNameCanOnlyBeHeldByOneLiveRun() throws Exception {
        long now = 1_000_000;
        assertEquals(Storage.Claim.CLAIMED, storage.claimServer("survival", "install-a", "run-1", now, 20_000));
        assertEquals(Storage.Claim.CLAIMED, storage.claimServer("survival", "install-a", "run-1", now + 1_000, 20_000));
        assertEquals(Storage.Claim.OTHER_SERVER, storage.claimServer("survival", "install-b", "run-9", now + 2_000, 20_000));
        // A copied server folder has the same instance id but its own run: refused while the original is alive.
        assertEquals(Storage.Claim.SAME_FOLDER, storage.claimServer("survival", "install-a", "run-2", now + 3_000, 20_000));
        assertTrue(storage.heartbeat("survival", "install-a", "run-1", now + 10_000));
        assertFalse(storage.heartbeat("survival", "install-a", "run-2", now + 10_000), "the copy can't heartbeat the original's claim");
        // After a crash the old run's heartbeat goes stale and the restart takes the name.
        assertEquals(Storage.Claim.CLAIMED, storage.claimServer("survival", "install-a", "run-2", now + 31_000, 20_000));
        assertFalse(storage.heartbeat("survival", "install-a", "run-1", now + 31_000), "the old run learns it lost the name");
        storage.releaseServer("survival", "install-a", "run-2");
        assertEquals(Storage.Claim.CLAIMED, storage.claimServer("survival", "install-b", "run-9", now + 31_001, 20_000));
    }

    @Test
    void takingANameReplacesAnyHolder() throws Exception {
        long now = 1_000_000;
        assertEquals(Storage.Claim.CLAIMED, storage.claimServer("lab", "install-a", "run-1", now, 20_000));
        storage.takeServer("lab", "install-a", "run-2", now + 1_000);
        assertFalse(storage.heartbeat("lab", "install-a", "run-1", now + 2_000));
        assertTrue(storage.heartbeat("lab", "install-a", "run-2", now + 2_000));
    }

    @Test
    void databaseClockIsUsable() throws Exception {
        assertTrue(Math.abs(storage.dbNow() - System.currentTimeMillis()) < 5_000);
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
