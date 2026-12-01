package dev.pandascript.pandacombat.hook;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.CombatStats;
import dev.pandascript.pandacombat.stats.Category;
import dev.pandascript.pandacombat.stats.Profile;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.tag.Tag;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;

import java.util.Locale;

/**
 * %pandacombat_tagged%, _time_left, _opponent, _kills, _deaths, _kdr, _streak, _best_streak, _pvp, _protected,
 * _top_<category>_<n>_name and _top_<category>_<n>_value.
 */
public final class Placeholders extends PlaceholderExpansion {

    private final PandaCombatPlugin plugin;

    public Placeholders(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "pandacombat";
    }

    @Override
    public String getAuthor() {
        return "PandaScript";
    }

    @Override
    public String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        String p = params.toLowerCase(Locale.ROOT);
        if (p.startsWith("top_")) {
            return top(p.substring(4));
        }
        if (player == null) {
            return "";
        }
        Tag tag = plugin.combat().get(player.getUniqueId());
        Profile profile = plugin.profiles().get(player.getUniqueId());
        CombatStats stats = profile == null ? null : profile.stats();
        long now = System.currentTimeMillis();
        return switch (p) {
            case "tagged" -> String.valueOf(tag != null);
            case "time_left" -> String.valueOf(tag == null ? 0 : tag.secondsLeft(now));
            case "opponent" -> tag == null || tag.opponentName() == null ? "" : tag.opponentName();
            case "kills" -> stats == null ? "0" : String.valueOf(stats.kills());
            case "deaths" -> stats == null ? "0" : String.valueOf(stats.deaths());
            case "kdr" -> stats == null ? "0.00" : stats.kdrText();
            case "streak" -> stats == null ? "0" : String.valueOf(stats.streak());
            case "best_streak" -> stats == null ? "0" : String.valueOf(stats.bestStreak());
            case "pvp" -> profile == null || profile.pvp() ? "on" : "off";
            case "protected" -> String.valueOf(profile != null && profile.protectedNow());
            default -> null;
        };
    }

    /** "kills_1_name", "best_streak_3_value". */
    private String top(String rest) {
        int last = rest.lastIndexOf('_');
        if (last < 0) {
            return null;
        }
        String field = rest.substring(last + 1);
        String head = rest.substring(0, last);
        int mid = head.lastIndexOf('_');
        if (mid < 0) {
            return null;
        }
        Category category = Category.byId(head.substring(0, mid));
        int position;
        try {
            position = Integer.parseInt(head.substring(mid + 1));
        } catch (NumberFormatException e) {
            return null;
        }
        if (category == null || (!field.equals("name") && !field.equals("value"))) {
            return null;
        }
        Storage.TopEntry entry = plugin.leaderboards().at(category, position);
        if (entry == null) {
            return "";
        }
        return field.equals("name") ? entry.name() : category.format(entry.value());
    }
}
