package dev.pandascript.pandacombat.rules;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.util.Compat;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerRiptideEvent;
import org.bukkit.inventory.ItemStack;

import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Item rules for tagged players: blocked items can't be used, and items on a cooldown can be used once per cooldown.
 * The cooldown also shows as the normal cooldown shade on the item. All handlers run on the player's thread.
 */
public final class ItemRules implements Listener {

    private static final long MESSAGE_GAP_MS = 1000;

    private final PandaCombatPlugin plugin;
    private final Cooldowns cooldowns = new Cooldowns();
    private final Map<ItemRule, Material> materials = new EnumMap<>(ItemRule.class);
    private final Map<UUID, Long> lastMessage = new ConcurrentHashMap<>();

    public ItemRules(PandaCombatPlugin plugin) {
        this.plugin = plugin;
        for (ItemRule rule : ItemRule.values()) {
            Material m = Compat.material(rule.item());
            if (m != null) {
                materials.put(rule, m);
            }
        }
    }

    /** Rules whose item doesn't exist on this Minecraft version (for /combat doctor). */
    public java.util.List<ItemRule> unavailable() {
        java.util.List<ItemRule> out = new java.util.ArrayList<>();
        for (ItemRule rule : ItemRule.values()) {
            if (!materials.containsKey(rule)) {
                out.add(rule);
            }
        }
        return out;
    }

    /** Called when a player becomes tagged. */
    public void onTagged(Player player) {
        if (player.isGliding() && setting(ItemRule.ELYTRA).mode() == ItemRule.Mode.BLOCK) {
            player.setGliding(false);
        }
    }

    /** Ends the player's cooldowns and their shades (the tag ended or they left). */
    public void clear(Player player) {
        for (ItemRule rule : cooldowns.clear(player.getUniqueId(), System.currentTimeMillis())) {
            Material m = materials.get(rule);
            if (m != null) {
                player.setCooldown(m, 0);
            }
        }
        lastMessage.remove(player.getUniqueId());
    }

    // ---- stopping use

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = e.getItem();
        if (item == null || e.useItemInHand() == Event.Result.DENY || !tagged(e.getPlayer())) {
            return;
        }
        ItemRule rule = useRule(e.getPlayer(), item, e.getAction());
        if (rule == null) {
            return;
        }
        if (!allowed(e.getPlayer(), rule)) {
            e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        if (rule == ItemRule.FIREWORK_ROCKET) {
            startCooldown(e.getPlayer(), rule);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent e) {
        ItemRule rule = consumeRule(e.getItem());
        if (rule != null && tagged(e.getPlayer()) && !allowed(e.getPlayer(), rule)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player player) || e.getBow() == null || !tagged(player)) {
            return;
        }
        ItemRule rule = bowRule(e.getBow());
        if (rule != null && !allowed(player, rule)) {
            e.setCancelled(true);
            plugin.sched().entityLater(player, 1, player::updateInventory);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMace(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player player) || !tagged(player)) {
            return;
        }
        if (isMace(player.getInventory().getItemInMainHand()) && !allowed(player, ItemRule.MACE)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player player && tagged(player) && !allowed(player, ItemRule.ELYTRA)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent e) {
        if (e.getEntity() instanceof Player player && tagged(player) && !allowed(player, ItemRule.TOTEM)) {
            e.setCancelled(true);
        }
    }

    // ---- starting cooldowns after a use went through

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterLaunch(ProjectileLaunchEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player player) || !tagged(player)) {
            return;
        }
        String type = e.getEntity().getType().name();
        if (type.equals("ENDER_PEARL")) {
            startCooldown(player, ItemRule.ENDER_PEARL);
        } else if (type.equals("WIND_CHARGE")) {
            startCooldown(player, ItemRule.WIND_CHARGE);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterConsume(PlayerItemConsumeEvent e) {
        ItemRule rule = consumeRule(e.getItem());
        if (rule != null && tagged(e.getPlayer())) {
            startCooldown(e.getPlayer(), rule);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterShoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player player && e.getBow() != null && tagged(player)) {
            ItemRule rule = bowRule(e.getBow());
            if (rule != null) {
                startCooldown(player, rule);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterMace(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player player && tagged(player) && isMace(player.getInventory().getItemInMainHand())) {
            startCooldown(player, ItemRule.MACE);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void afterGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player player && tagged(player)) {
            startCooldown(player, ItemRule.ELYTRA);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void afterRiptide(PlayerRiptideEvent e) {
        if (tagged(e.getPlayer())) {
            startCooldown(e.getPlayer(), ItemRule.TRIDENT_RIPTIDE);
        }
    }

    // ---- helpers

    private boolean tagged(Player player) {
        return plugin.combat().isTagged(player.getUniqueId());
    }

    private ItemRule.Setting setting(ItemRule rule) {
        return plugin.settings().itemRules.getOrDefault(rule, ItemRule.Setting.ALLOWED);
    }

    /** Checks a rule and tells the player if they can't use the item. */
    private boolean allowed(Player player, ItemRule rule) {
        ItemRule.Setting s = setting(rule);
        if (s.mode() == ItemRule.Mode.ALLOW) {
            return true;
        }
        if (s.mode() == ItemRule.Mode.BLOCK) {
            tell(player, "item-blocked", rule, 0);
            return false;
        }
        long left = cooldowns.remaining(player.getUniqueId(), rule, System.currentTimeMillis());
        if (left > 0) {
            tell(player, "item-cooldown", rule, left);
            return false;
        }
        return true;
    }

    private void startCooldown(Player player, ItemRule rule) {
        ItemRule.Setting s = setting(rule);
        if (s.mode() != ItemRule.Mode.COOLDOWN) {
            return;
        }
        cooldowns.start(player.getUniqueId(), rule, System.currentTimeMillis(), s.seconds() * 1000L);
        Material m = materials.get(rule);
        if (m != null) {
            // A tick later, so the item's own short vanilla cooldown doesn't replace ours.
            plugin.sched().entityLater(player, 1, () -> player.setCooldown(m, s.seconds() * 20));
        }
    }

    private void tell(Player player, String key, ItemRule rule, long leftMs) {
        long now = System.currentTimeMillis();
        Long last = lastMessage.get(player.getUniqueId());
        if (last != null && now - last < MESSAGE_GAP_MS) {
            return;
        }
        lastMessage.put(player.getUniqueId(), now);
        plugin.msg().send(player, key, "item", rule.key().replace('-', ' '), "seconds", String.valueOf((leftMs + 999) / 1000));
    }

    /** The rule for right-clicking with an item, if any. */
    private ItemRule useRule(Player player, ItemStack item, Action action) {
        Material type = item.getType();
        for (ItemRule rule : new ItemRule[]{ItemRule.ENDER_PEARL, ItemRule.CHORUS_FRUIT, ItemRule.GOLDEN_APPLE,
                ItemRule.ENCHANTED_GOLDEN_APPLE, ItemRule.WIND_CHARGE, ItemRule.BOW, ItemRule.CROSSBOW}) {
            if (type == materials.get(rule)) {
                return rule;
            }
        }
        if (type == materials.get(ItemRule.TRIDENT_RIPTIDE) && item.getEnchantmentLevel(Enchantment.RIPTIDE) > 0) {
            return ItemRule.TRIDENT_RIPTIDE;
        }
        if (type == materials.get(ItemRule.FIREWORK_ROCKET) && (player.isGliding() || action == Action.RIGHT_CLICK_BLOCK)) {
            return ItemRule.FIREWORK_ROCKET;
        }
        return null;
    }

    private ItemRule consumeRule(ItemStack item) {
        Material type = item.getType();
        for (ItemRule rule : new ItemRule[]{ItemRule.CHORUS_FRUIT, ItemRule.GOLDEN_APPLE, ItemRule.ENCHANTED_GOLDEN_APPLE}) {
            if (type == materials.get(rule)) {
                return rule;
            }
        }
        return null;
    }

    private ItemRule bowRule(ItemStack bow) {
        if (bow.getType() == materials.get(ItemRule.BOW)) {
            return ItemRule.BOW;
        }
        if (bow.getType() == materials.get(ItemRule.CROSSBOW)) {
            return ItemRule.CROSSBOW;
        }
        return null;
    }

    private boolean isMace(ItemStack item) {
        Material mace = materials.get(ItemRule.MACE);
        return mace != null && item.getType() == mace;
    }
}
