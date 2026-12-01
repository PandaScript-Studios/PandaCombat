package dev.pandascript.pandacombat.rules;

/** The items and moves that config "item-rules" can block or put on a cooldown while a player is tagged. */
public enum ItemRule {
    ENDER_PEARL("ender-pearl", "ender_pearl"),
    CHORUS_FRUIT("chorus-fruit", "chorus_fruit"),
    GOLDEN_APPLE("golden-apple", "golden_apple"),
    ENCHANTED_GOLDEN_APPLE("enchanted-golden-apple", "enchanted_golden_apple"),
    TOTEM("totem", "totem_of_undying"),
    WIND_CHARGE("wind-charge", "wind_charge"),
    MACE("mace", "mace"),
    TRIDENT_RIPTIDE("trident-riptide", "trident"),
    FIREWORK_ROCKET("firework-rocket", "firework_rocket"),
    ELYTRA("elytra", "elytra"),
    BOW("bow", "bow"),
    CROSSBOW("crossbow", "crossbow");

    public enum Mode { ALLOW, BLOCK, COOLDOWN }

    /** A rule's setting: what happens, and the cooldown length for {@link Mode#COOLDOWN}. */
    public record Setting(Mode mode, int seconds) {
        public static final Setting ALLOWED = new Setting(Mode.ALLOW, 0);
    }

    private final String key;
    private final String item;

    ItemRule(String key, String item) {
        this.key = key;
        this.item = item;
    }

    /** The name under item-rules in config.yml. */
    public String key() {
        return key;
    }

    /** The item id whose cooldown shade shows the rule's cooldown. */
    public String item() {
        return item;
    }
}
