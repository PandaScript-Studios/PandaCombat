package dev.pandascript.pandacombat.util;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.util.Base64;

/** Items as text for YAML and the database. Uses Paper's own byte format, which carries data across Minecraft versions. */
public final class ItemCodec {

    private ItemCodec() {
    }

    public static String encode(ItemStack[] items) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < items.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            ItemStack item = items[i];
            if (item != null && item.getType() != Material.AIR && item.getAmount() > 0) {
                out.append(Base64.getEncoder().encodeToString(item.serializeAsBytes()));
            }
        }
        return out.toString();
    }

    /** @param size the array length to return, or 0 for exactly as many as were stored. */
    public static ItemStack[] decode(String text, int size) {
        if (text == null || text.isEmpty()) {
            return new ItemStack[Math.max(0, size)];
        }
        String[] parts = text.split(",", -1);
        ItemStack[] items = new ItemStack[size <= 0 ? parts.length : size];
        for (int i = 0; i < parts.length && i < items.length; i++) {
            if (!parts[i].isEmpty()) {
                items[i] = ItemStack.deserializeBytes(Base64.getDecoder().decode(parts[i]));
            }
        }
        return items;
    }

    public static String encodeOne(ItemStack item) {
        return encode(new ItemStack[]{item});
    }

    public static ItemStack decodeOne(String text) {
        return decode(text, 1)[0];
    }
}
