package dev.pandascript.pandacombat.config;

import dev.pandascript.pandacombat.util.Text;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** messages.yml in MiniMessage. A message set to an empty string is not sent. */
public final class Messages {

    private final YamlConfiguration own;
    private final YamlConfiguration defaults;

    public Messages(Plugin plugin) {
        File f = new File(plugin.getDataFolder(), "messages.yml");
        if (!f.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        own = YamlConfiguration.loadConfiguration(f);
        defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(
                plugin.getResource("messages.yml"), StandardCharsets.UTF_8));
    }

    public String raw(String key) {
        String v = own.getString(key);
        if (v == null) {
            v = defaults.getString(key);
        }
        if (v == null) {
            throw new IllegalArgumentException("message '" + key + "' is missing from messages.yml");
        }
        return v;
    }

    public Component get(String key, Object... pairs) {
        Object[] all = new Object[pairs.length + 2];
        all[0] = "prefix";
        all[1] = Text.mm(raw("prefix"));
        System.arraycopy(pairs, 0, all, 2, pairs.length);
        return Text.mm(raw(key), all);
    }

    public boolean enabled(String key) {
        return !raw(key).isEmpty();
    }

    public void send(Audience to, String key, Object... pairs) {
        if (enabled(key)) {
            to.sendMessage(get(key, pairs));
        }
    }

    public void actionBar(Audience to, String key, Object... pairs) {
        if (enabled(key)) {
            to.sendActionBar(get(key, pairs));
        }
    }
}
