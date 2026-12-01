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
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 1_000));
        // The old session quits tagged after the new session's prelogin read "no tag".
        p.leftWhileJoining(alice, new Storage.SavedTag(9_000, bob, "Bob"));
        Profiles.Joining j = p.join(alice, 2_000);
        assertNotNull(j.tag());
        assertEquals(9_000, j.tag().remainingMs());
        assertNotNull(p.get(alice));
    }

    @Test
    void quittingDoesNotDropAPendingLogin() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 1_000));
        p.quit(alice);
        assertNotNull(p.join(alice, 2_000));
    }

    @Test
    void loginDataFromLongAgoIsNotTrusted() {
        Profiles p = new Profiles();
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0));
        assertNull(p.join(alice, Profiles.JOINING_TTL_MS + 1));
        p.loaded(alice, new Profiles.Joining(profile(alice), null, 0));
        p.loaded(bob, new Profiles.Joining(profile(bob), null, Profiles.JOINING_TTL_MS + 1));
        assertNull(p.join(alice, 1), "abandoned logins are dropped when others load");
    }
}
