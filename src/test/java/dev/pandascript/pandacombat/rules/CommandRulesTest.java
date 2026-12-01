package dev.pandascript.pandacombat.rules;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandRulesTest {

    private static final List<String> LIST = List.of("spawn", "home", "team home");

    @Test
    void blacklistBlocksListedCommandsAndTheirAliases() {
        assertTrue(CommandRules.blocked("spawn", List.of(), LIST, false));
        assertTrue(CommandRules.blocked("SPAWN now", List.of(), LIST, false));
        assertTrue(CommandRules.blocked("essentials:home base", List.of("home", "essentials:home", "homes"), LIST, false));
        // typed an alias of a listed command
        assertTrue(CommandRules.blocked("homes", List.of("home", "homes"), LIST, false));
        assertFalse(CommandRules.blocked("msg Bob hi", List.of("msg", "tell"), LIST, false));
    }

    @Test
    void multiWordEntriesBlockOnlyThatSubcommand() {
        assertTrue(CommandRules.blocked("team home", List.of("team"), LIST, false));
        assertTrue(CommandRules.blocked("t home base", List.of("team", "t"), LIST, false));
        assertFalse(CommandRules.blocked("team chat hello", List.of("team"), LIST, false));
        assertFalse(CommandRules.blocked("team homes", List.of("team"), LIST, false));
    }

    @Test
    void whitelistAllowsOnlyListedCommands() {
        List<String> allowed = List.of("msg", "r");
        assertFalse(CommandRules.blocked("msg Bob hi", List.of("msg", "tell"), allowed, true));
        assertFalse(CommandRules.blocked("tell Bob hi", List.of("msg", "tell"), allowed, true));
        assertTrue(CommandRules.blocked("spawn", List.of("spawn"), allowed, true));
        assertTrue(CommandRules.blocked("unknowncommand", List.of(), allowed, true));
    }

    @Test
    void extraSpacesDontSlipThrough() {
        assertTrue(CommandRules.blocked("team   home", List.of("team"), LIST, false));
        assertTrue(CommandRules.blocked("  spawn", List.of(), LIST, false));
    }
}
