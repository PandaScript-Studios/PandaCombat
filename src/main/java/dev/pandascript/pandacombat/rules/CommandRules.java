package dev.pandascript.pandacombat.rules;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/** Decides whether a command is blocked for a tagged player. */
public final class CommandRules {

    private CommandRules() {
    }

    /**
     * @param line    what the player typed, without the leading slash
     * @param names   the command's name and aliases as the server knows them (may be empty for unknown commands)
     * @param entries the configured command list, lower case, without slashes
     * @param whitelist true: only listed commands are allowed; false: listed commands are blocked
     */
    public static boolean blocked(String line, Collection<String> names, List<String> entries, boolean whitelist) {
        String clean = line.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        int space = clean.indexOf(' ');
        String label = space < 0 ? clean : clean.substring(0, space);
        String rest = space < 0 ? "" : clean.substring(space);
        int colon = label.indexOf(':');
        String bare = colon < 0 ? label : label.substring(colon + 1);
        boolean listed = false;
        for (String entry : entries) {
            if (matches(entry, bare, rest, names)) {
                listed = true;
                break;
            }
        }
        return whitelist != listed;
    }

    private static boolean matches(String entry, String label, String rest, Collection<String> names) {
        int space = entry.indexOf(' ');
        if (space < 0) {
            return entry.equals(label) || containsIgnoreCase(names, entry);
        }
        String head = entry.substring(0, space);
        String tail = entry.substring(space);
        if (!head.equals(label) && !containsIgnoreCase(names, head)) {
            return false;
        }
        return rest.equals(tail) || rest.startsWith(tail + " ");
    }

    private static boolean containsIgnoreCase(Collection<String> names, String wanted) {
        for (String n : names) {
            String bare = n.toLowerCase(Locale.ROOT);
            int colon = bare.indexOf(':');
            if (colon >= 0) {
                bare = bare.substring(colon + 1);
            }
            if (bare.equals(wanted)) {
                return true;
            }
        }
        return false;
    }
}
