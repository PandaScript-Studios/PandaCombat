package dev.pandascript.pandacombat.stats;

import java.util.Locale;

/** A leaderboard: /combat top <category> and %pandacombat_top_<category>_<n>_name|value%. */
public enum Category {
    KILLS("kills"),
    DEATHS("deaths"),
    KDR("kills * 1.0 / (CASE WHEN deaths = 0 THEN 1 ELSE deaths END)"),
    STREAK("streak"),
    BEST_STREAK("best_streak");

    private final String orderBy;

    Category(String orderBy) {
        this.orderBy = orderBy;
    }

    /** The SQL expression ranked on, highest first. */
    public String orderBy() {
        return orderBy;
    }

    /** A value as shown to players: K/D with two decimals, the rest as whole numbers. */
    public String format(double value) {
        return this == KDR ? String.format(Locale.ROOT, "%.2f", value) : String.valueOf((long) value);
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** By id ("best_streak", also "beststreak"), or null. */
    public static Category byId(String id) {
        String clean = id.toLowerCase(Locale.ROOT).replace("_", "");
        for (Category c : values()) {
            if (c.id().replace("_", "").equals(clean)) {
                return c;
            }
        }
        return null;
    }
}
