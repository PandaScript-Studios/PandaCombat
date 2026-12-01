package dev.pandascript.pandacombat.tag;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.config.Settings;
import dev.pandascript.pandacombat.stats.Profile;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;

import java.util.Locale;

/** Shows the combat timer in the action bar and/or a boss bar. Runs on the player's thread. */
final class TimerDisplay {

    private final PandaCombatPlugin plugin;

    TimerDisplay(PandaCombatPlugin plugin) {
        this.plugin = plugin;
    }

    void update(Player player, Tag tag, long now) {
        Settings.Display mode = modeFor(player);
        String seconds = String.valueOf(tag.secondsLeft(now));
        String opponent = tag.opponentName() == null ? "-" : tag.opponentName();
        if (mode == Settings.Display.ACTIONBAR || mode == Settings.Display.BOTH) {
            plugin.msg().actionBar(player, "timer-actionbar", "seconds", seconds, "opponent", opponent);
        }
        boolean wantBar = (mode == Settings.Display.BOSSBAR || mode == Settings.Display.BOTH)
                && plugin.msg().enabled("timer-bossbar");
        if (wantBar) {
            Component title = plugin.msg().get("timer-bossbar", "seconds", seconds, "opponent", opponent);
            if (tag.bar == null) {
                tag.bar = BossBar.bossBar(title, tag.progress(now), color(), BossBar.Overlay.PROGRESS);
                player.showBossBar(tag.bar);
            } else {
                tag.bar.name(title);
                tag.bar.progress(tag.progress(now));
            }
        } else {
            hideBar(player, tag);
        }
    }

    void clear(Player player, Tag tag) {
        hideBar(player, tag);
        Settings.Display mode = modeFor(player);
        if (mode == Settings.Display.ACTIONBAR || mode == Settings.Display.BOTH) {
            player.sendActionBar(Component.empty());
        }
    }

    private void hideBar(Player player, Tag tag) {
        if (tag.bar != null) {
            player.hideBossBar(tag.bar);
            tag.bar = null;
        }
    }

    Settings.Display modeFor(Player player) {
        Profile profile = plugin.profiles().get(player.getUniqueId());
        String own = profile == null ? null : profile.display();
        return own == null ? plugin.settings().display : Settings.Display.valueOf(own.toUpperCase(Locale.ROOT));
    }

    private BossBar.Color color() {
        return BossBar.Color.valueOf(plugin.settings().bossbarColor.toUpperCase(Locale.ROOT));
    }
}
