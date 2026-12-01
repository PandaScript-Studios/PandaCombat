package dev.pandascript.pandacombat.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.List;

public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Text() {
    }

    /**
     * Fills a MiniMessage template. Pairs are name, value. String values are escaped and put in as text, also inside
     * click commands; Component values are inserted as components.
     */
    public static Component mm(String template, Object... pairs) {
        String t = template;
        List<TagResolver> resolvers = new ArrayList<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String key = String.valueOf(pairs[i]);
            Object v = pairs[i + 1];
            if (v instanceof Component c) {
                resolvers.add(Placeholder.component(key, c));
            } else {
                t = t.replace("<" + key + ">", MM.escapeTags(String.valueOf(v)));
            }
        }
        return MM.deserialize(t, TagResolver.resolver(resolvers));
    }

    public static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

    public static String duration(long seconds) {
        long m = seconds / 60;
        long s = seconds % 60;
        return m > 0 ? m + "m " + s + "s" : s + "s";
    }
}
