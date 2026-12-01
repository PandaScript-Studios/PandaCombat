package dev.pandascript.pandacombat.stats;

import dev.pandascript.pandacombat.storage.Storage;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ProfilesTest {

    private final UUID alice = UUID.randomUUID();
    private final UUID bob = UUID.randomUUID();

    private static Profile profile(UUID uuid) {
        return new Profile(new Storage.PlayerRow(uuid, "p", 0, 0, 0, 0, true, false, null));
    }

    @Test
    void aSessionLeavingDuringAnotherLoginHandsOverItsTag() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 1_000, 1_000));
        // The old session quits tagged after the new session's prelogin read "no tag".
        p.leftWhileJoining(alice, new Storage.SavedTag(9_000, bob, "Bob"), 2_000);
        Profiles.Joining j = p.join(alice, 2_000);
        assertNotNull(j.tag());
        assertEquals(9_000, j.tag().remainingMs());
    }

    @Test
    void theTagReadFromTheDatabaseDoesNotReplaceAHandedOverOne() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 1_000, 1_000));
        p.leftWhileJoining(alice, new Storage.SavedTag(9_000, bob, "Bob"), 1_000);
        p.fillTag(alice, new Storage.SavedTag(3_000, bob, "Bob"), 1_100);
        assertEquals(9_000, p.join(alice, 1_000).tag().remainingMs());
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 1_000, 1_000));
        p.fillTag(alice, new Storage.SavedTag(3_000, bob, "Bob"), 1_100);
        assertEquals(3_000, p.join(alice, 1_100).tag().remainingMs());
    }

    @Test
    void theTagKeepsCountingDownUntilTheJoin() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0, 0));
        p.fillTag(alice, new Storage.SavedTag(10_000, bob, "Bob"), 0);
        assertEquals(6_000, p.join(alice, 4_000).tag().remainingMs());
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0, 0));
        p.fillTag(alice, new Storage.SavedTag(10_000, bob, "Bob"), 0);
        assertNull(p.join(alice, 10_000).tag(), "a tag that ran out while logging in is gone");
    }

    @Test
    void aSlowResourcePackDownloadStillJoins() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0, 0));
        assertNotNull(p.join(alice, 10 * 60_000));
        assertNotNull(p.get(alice));
    }

    @Test
    void quittingDoesNotDropAPendingLogin() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 1_000, 1_000));
        p.quit(alice);
        assertNotNull(p.join(alice, 2_000));
    }

    @Test
    void loginDataFromLongAgoIsNotTrusted() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0, 0));
        assertNull(p.join(alice, Profiles.JOINING_TTL_MS + 1));
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0, 0));
        p.loaded(bob, new Profiles.Joining(profile(bob), null, 0, Profiles.JOINING_TTL_MS + 1));
        assertNull(p.join(alice, 1), "abandoned logins are dropped when others load");
    }
}
