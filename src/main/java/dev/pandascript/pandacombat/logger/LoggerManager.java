package dev.pandascript.pandacombat.logger;

import dev.pandascript.pandacombat.PandaCombatPlugin;
import dev.pandascript.pandacombat.api.CombatLoggerKilledEvent;
import dev.pandascript.pandacombat.api.CombatLoggerSpawnEvent;
import dev.pandascript.pandacombat.storage.Storage;
import dev.pandascript.pandacombat.util.Compat;
import dev.pandascript.pandacombat.util.ItemCodec;
import dev.pandascript.pandacombat.util.Sched;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;

/**
 * Combat-logger NPCs.
 *
 * <p>The player keeps their inventory in their own save file the whole time; the NPC only carries copies. The items
 * leave the player's control at exactly one point, the NPC's death, and the database records that death (state KILLED)
 * before the copies drop. When the owner next joins this server, a KILLED logger clears their inventory, saves the
 * player file, and only then is marked APPLIED. Every other ending (the NPC survives, the owner comes back, the server
 * stops or crashes) drops nothing and leaves the owner's items alone. Each state change goes through one
 * compare-and-set in memory and a guarded UPDATE in the database, so two endings can't both happen. The NPC's death
 * (compare-and-set plus storing KILLED) and the owner's join (compare-and-set plus reading KILLED rows) each hold the
 * logger's lock, so a join can't miss a kill that happened while the owner was still connecting.
 */
public final class LoggerManager implements Listener {

    public static final String ALIVE = "ALIVE";
    public static final String KILLED = "KILLED";
    public static final String APPLIED = "APPLIED";
    public static final String EXPIRED = "EXPIRED";
    public static final String RETURNED = "RETURNED";

    /** What happened when a tagged player logged out. */
    public enum SpawnResult {
        /** An NPC stands in. */
        SPAWNED,
        /** Another plugin cancelled {@link CombatLoggerSpawnEvent}: no NPC and no punishment. */
        CANCELLED,
        /** The NPC couldn't be stored or spawned; the caller falls back to killing the player. */
        FAILED
    }

    private static final long SWEEP_GRACE_MS = 5000;

    private static final class Active {
        final Storage.LoggerRow row;
        final ItemStack[] items;
        final Location spawn;
        final AtomicReference<String> state = new AtomicReference<>(ALIVE);
        volatile LivingEntity entity;

        Active(Storage.LoggerRow row, ItemStack[] items, Location spawn) {
            this.row = row;
            this.items = items;
            this.spawn = spawn;
        }
    }

    private final PandaCombatPlugin plugin;
    private final NamespacedKey key;
    private final Map<String, Active> byId = new ConcurrentHashMap<>();
    private final Map<UUID, Active> byOwner = new ConcurrentHashMap<>();
    private final java.util.Set<String> voided = ConcurrentHashMap.newKeySet();
    /** One void-logger retry at a time: during a database outage each one waits out the connection timeout. */
    private final java.util.concurrent.atomic.AtomicBoolean voidRetry = new java.util.concurrent.atomic.AtomicBoolean();
    private Sched.Cancellable sweeper;

    public LoggerManager(PandaCombatPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "logger");
    }

    private Storage storage() {
        return plugin.storage();
    }

    private String server() {
        return plugin.serverName().name();
    }

    /**
     * At startup, before anyone joins: loggers this server left ALIVE (it stopped or crashed while an NPC stood) end
     * as EXPIRED, so their owners keep their items. Their entities are removed when their chunks load.
     */
    public int recover() throws SQLException {
        int n = 0;
        for (Storage.LoggerRow row : storage().loggers(server(), ALIVE)) {
            if (storage().moveLogger(row.id(), ALIVE, EXPIRED, null)) {
                n++;
            }
        }
        sweeper = plugin.sched().globalTimer(20, 20, this::sweep);
        return n;
    }

    public int alive() {
        return byId.size();
    }

    /** The NPC type this server will use, for /combat doctor and bStats. */
    public String npcType() {
        return !plugin.settings().npcMobOnly && Compat.hasMannequin() ? "mannequin" : fallbackType().getKey().getKey();
    }

    /** True if the configured fallback mob can be used (for /combat doctor). */
    public boolean fallbackValid() {
        EntityType type = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(plugin.settings().npcFallbackMob));
        return type != null && type.isSpawnable() && type.getEntityClass() != null
                && LivingEntity.class.isAssignableFrom(type.getEntityClass()) && type != EntityType.PLAYER;
    }

    private EntityType fallbackType() {
        return fallbackValid() ? Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(plugin.settings().npcFallbackMob)) : EntityType.HUSK;
    }

    // ---- spawning (quit, player's thread)

    /** Puts an NPC in for a tagged player who is logging out. */
    public SpawnResult spawn(Player player) {
        CombatLoggerSpawnEvent event = new CombatLoggerSpawnEvent(player, plugin.settings().npcSeconds);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return SpawnResult.CANCELLED;
        }
        if (!plugin.serverName().held()) {
            plugin.getLogger().warning("No combat logger for " + player.getName() + ": another server holds server-name '"
                    + server() + "'. They are killed instead.");
            return SpawnResult.FAILED;
        }
        if (mobDespawnsIn(player.getWorld())) {
            plugin.getLogger().warning("The combat logger mob (" + npcType() + ") can't stay in the peaceful world "
                    + player.getWorld().getName() + "; " + player.getName() + " is killed instead.");
            return SpawnResult.FAILED;
        }
        int seconds = event.getDurationSeconds();
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getContents();
        ItemStack[] items = new ItemStack[contents.length];
        for (int i = 0; i < contents.length; i++) {
            items[i] = contents[i] == null ? null : contents[i].clone();
        }
        Location at = player.getLocation();
        long now = System.currentTimeMillis();
        Storage.LoggerRow row = new Storage.LoggerRow(UUID.randomUUID().toString(), player.getUniqueId(), player.getName(),
                server(), at.getWorld().getName(), at.getX(), at.getY(), at.getZ(), ItemCodec.encode(items),
                Math.min(player.getLevel() * 7, 100), ALIVE, null, now, now + seconds * 1000L);
        try {
            // On the quit thread: the row must exist before the NPC can be hit.
            storage().insertLogger(row);
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not store a combat logger for " + player.getName()
                    + "; they are killed instead", e);
            return SpawnResult.FAILED;
        }
        LivingEntity npc;
        try {
            npc = spawnEntity(player, at, row.id());
        } catch (RuntimeException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not spawn the combat logger NPC for " + player.getName()
                    + "; they are killed instead", e);
            storage().moveLoggerLater(row.id(), ALIVE, EXPIRED);
            return SpawnResult.FAILED;
        }
        if (npc == null || !npc.isValid()) {
            plugin.getLogger().warning("The combat logger NPC for " + player.getName() + " was not spawned"
                    + " (another plugin or a region flag stopped the spawn); they are killed instead.");
            storage().moveLoggerLater(row.id(), ALIVE, EXPIRED);
            return SpawnResult.FAILED;
        }
        Active a = new Active(row, items, at.clone());
        a.entity = npc;
        byId.put(row.id(), a);
        byOwner.put(row.owner(), a);
        at.getWorld().addPluginChunkTicket(at.getBlockX() >> 4, at.getBlockZ() >> 4, plugin);
        npc.getScheduler().runDelayed(plugin, t -> expire(a), null, seconds * 20L);
        return SpawnResult.SPAWNED;
    }

    /** True if the NPC would be a hostile mob in a peaceful world, where the game removes it at once. */
    public boolean mobDespawnsIn(World world) {
        if (!plugin.settings().npcMobOnly && Compat.hasMannequin()) {
            return false;
        }
        Class<?> type = fallbackType().getEntityClass();
        return world.getDifficulty() == org.bukkit.Difficulty.PEACEFUL && type != null
                && org.bukkit.entity.Enemy.class.isAssignableFrom(type)
                && !org.bukkit.entity.Shulker.class.isAssignableFrom(type); // shulkers stay in peaceful
    }

    private LivingEntity spawnEntity(Player player, Location at, String id) {
        Consumer<LivingEntity> setup = e -> {
            e.customName(Component.text(player.getName()));
            e.setCustomNameVisible(true);
            e.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
            e.setPersistent(true);
            e.setRemoveWhenFarAway(false);
            e.setCanPickupItems(false);
            AttributeInstance max = Compat.maxHealth(e);
            AttributeInstance playerMax = Compat.maxHealth(player);
            if (max != null && playerMax != null) {
                max.setBaseValue(playerMax.getValue());
            }
            e.setHealth(Math.max(1, Math.min(player.getHealth(), max == null ? 20 : max.getValue())));
            EntityEquipment eq = e.getEquipment();
            PlayerInventory inv = player.getInventory();
            if (eq != null) {
                eq.setHelmet(copy(inv.getHelmet()));
                eq.setChestplate(copy(inv.getChestplate()));
                eq.setLeggings(copy(inv.getLeggings()));
                eq.setBoots(copy(inv.getBoots()));
                eq.setItemInMainHand(copy(inv.getItemInMainHand()));
                eq.setItemInOffHand(copy(inv.getItemInOffHand()));
            }
            if (e instanceof Mob mob) {
                mob.setAI(false);
                if (eq != null) {
                    eq.setHelmetDropChance(0f);
                    eq.setChestplateDropChance(0f);
                    eq.setLeggingsDropChance(0f);
                    eq.setBootsDropChance(0f);
                    eq.setItemInMainHandDropChance(0f);
                    eq.setItemInOffHandDropChance(0f);
                }
            }
            if (e instanceof Ageable ageable) {
                ageable.setAdult();
            }
        };
        if (!plugin.settings().npcMobOnly && Compat.hasMannequin()) {
            return MannequinNpc.spawn(at, player, plugin.msg().get("logger-description"), setup);
        }
        @SuppressWarnings("unchecked")
        Class<LivingEntity> type = (Class<LivingEntity>) fallbackType().getEntityClass();
        return at.getWorld().spawn(at, type, false, setup);
    }

    private static ItemStack copy(ItemStack item) {
        return item == null || item.getType() == Material.AIR ? null : item.clone();
    }

    // ---- endings

    /** The NPC died: store KILLED, then let the copies drop. NPC's thread. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent e) {
        String id = e.getEntity().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) {
            return;
        }
        e.getDrops().clear();
        e.setDroppedExp(0);
        Active a = byId.get(id);
        if (a == null) {
            return;
        }
        Player killer = e.getEntity().getKiller();
        synchronized (a) {
            if (!a.state.compareAndSet(ALIVE, KILLED)) {
                return;
            }
            try {
                // On this thread, before anything drops: if the server dies after this line the owner is still punished.
                if (!storage().moveLogger(id, ALIVE, KILLED, killer == null ? null : killer.getName())) {
                    a.state.set(EXPIRED);
                    plugin.getLogger().severe("Combat logger " + id + " of " + a.row.name()
                            + " was no longer ALIVE in the database; nothing dropped.");
                    finish(a);
                    return;
                }
            } catch (SQLException ex) {
                a.state.set(EXPIRED);
                // The write may have gone through with only its reply lost: end the row either way, and until that
                // lands, joins skip this logger (nothing dropped, so nothing may be wiped).
                voided.add(id);
                storage().moveLoggerLater(id, ALIVE, EXPIRED);
                storage().moveLoggerLater(id, KILLED, EXPIRED);
                plugin.getLogger().log(Level.SEVERE, "Could not store the death of " + a.row.name()
                        + "'s combat logger; nothing dropped and they keep their items", ex);
                finish(a);
                return;
            }
        }
        for (ItemStack item : a.items) {
            if (item != null && item.getType() != Material.AIR && item.getAmount() > 0) {
                e.getDrops().add(item);
            }
        }
        e.setDroppedExp(a.row.xp());
        finish(a);
        storage().addDeath(a.row.owner());
        if (killer != null) {
            plugin.stats().kill(killer);
            plugin.msg().send(killer, "logger-killed", "player", a.row.name());
        }
        Bukkit.getPluginManager().callEvent(new CombatLoggerKilledEvent(a.row.owner(), a.row.name(), killer, e.getEntity(), e.getDrops()));
    }

    /** The NPC holds copies of the owner's items, a totem among them: it must not use one. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onResurrect(EntityResurrectEvent e) {
        if (isNpc(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    /** The NPC's time is up. NPC's thread. */
    private void expire(Active a) {
        if (!a.state.compareAndSet(ALIVE, EXPIRED)) {
            return;
        }
        storage().moveLoggerLater(a.row.id(), ALIVE, EXPIRED);
        LivingEntity npc = a.entity;
        if (npc != null && npc.isValid()) {
            npc.remove();
        }
        finish(a);
    }

    /** Ends NPCs whose own timer can't run (their chunk unloaded). Global thread. */
    private void sweep() {
        if (!voided.isEmpty() && voidRetry.compareAndSet(false, true)) {
            plugin.sched().async(() -> {
                try {
                    endVoided();
                } finally {
                    voidRetry.set(false);
                }
            });
        }
        long now = System.currentTimeMillis();
        for (Active a : byId.values()) {
            if (now > a.row.expires() + SWEEP_GRACE_MS && a.state.compareAndSet(ALIVE, EXPIRED)) {
                storage().moveLoggerLater(a.row.id(), ALIVE, EXPIRED);
                removeLater(a);
                finish(a);
            }
        }
    }

    private void removeLater(Active a) {
        LivingEntity npc = a.entity;
        if (npc != null) {
            plugin.sched().entity(npc, npc::remove);
        }
    }

    private void finish(Active a) {
        byId.remove(a.row.id(), a);
        byOwner.remove(a.row.owner(), a);
        World world = a.spawn.getWorld();
        plugin.sched().region(a.spawn, () -> world.removePluginChunkTicket(a.spawn.getBlockX() >> 4, a.spawn.getBlockZ() >> 4, plugin));
    }

    // ---- the owner comes back

    /** What {@link #onJoin} did. */
    public enum JoinResult {
        /** Nothing to punish (a standing NPC may have been removed). */
        NONE,
        /** A killed logger was applied: the player's inventory is gone and they die next tick. */
        PUNISHED,
        /** The database couldn't be read; the player is kicked and nothing was changed. */
        FAILED
    }

    /**
     * On join, player's thread. Applies a killed logger, or removes a still-standing NPC (the player keeps
     * everything). Reads the database on this thread: the answer must reflect a kill that happened a moment ago,
     * while the player was still connecting. The read comes first, so if it fails the NPC is left standing.
     */
    public JoinResult onJoin(Player player) {
        UUID uuid = player.getUniqueId();
        Active a = byOwner.get(uuid);
        boolean held = plugin.serverName().held();
        List<Storage.LoggerRow> killed;
        try {
            if (a != null) {
                synchronized (a) {
                    killed = waiting(uuid);
                    if (!held && !killed.isEmpty()) {
                        return unavailable(player);
                    }
                    if (a.state.compareAndSet(ALIVE, RETURNED)) {
                        storage().moveLoggerLater(a.row.id(), ALIVE, RETURNED);
                        removeLater(a);
                        finish(a);
                        plugin.msg().send(player, "logger-returned");
                    }
                }
            } else {
                killed = waiting(uuid);
                if (!held && !killed.isEmpty()) {
                    return unavailable(player);
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().log(Level.SEVERE, "Could not check " + player.getName() + "'s combat loggers; kicking them so nothing is duplicated", e);
            plugin.pendingKicks().kick(player);
            return JoinResult.FAILED;
        }
        if (killed.isEmpty()) {
            return JoinResult.NONE;
        }
        player.getInventory().clear();
        player.setItemOnCursor(null);
        player.setLevel(0);
        player.setExp(0);
        player.setTotalExperience(0);
        // The emptied inventory must be on disk before the logger is marked applied.
        player.saveData();
        for (Storage.LoggerRow row : killed) {
            try {
                storage().moveLogger(row.id(), KILLED, APPLIED, null);
            } catch (SQLException e) {
                storage().moveLoggerLater(row.id(), KILLED, APPLIED);
                plugin.getLogger().log(Level.SEVERE, "Could not mark combat logger " + row.id() + " as applied right away;"
                        + " it is queued to be marked again", e);
            }
        }
        Storage.LoggerRow last = killed.get(killed.size() - 1);
        plugin.msg().send(player, "logger-punished", "killer", last.killer() == null ? "-" : last.killer());
        plugin.sched().entityLater(player, 1, () -> player.setHealth(0));
        return JoinResult.PUNISHED;
    }

    /** Ends void loggers (KILLED write of unknown outcome, nothing dropped) as EXPIRED. Not on a game thread. */
    private synchronized void endVoided() {
        for (String id : voided) {
            try {
                storage().moveLogger(id, ALIVE, EXPIRED, null);
                storage().moveLogger(id, KILLED, EXPIRED, null);
                voided.remove(id);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Could not end void combat logger " + id + " yet; trying again", e);
            }
        }
    }

    /** The player's KILLED loggers on this server, minus ones this run knows dropped nothing. */
    private List<Storage.LoggerRow> waiting(UUID uuid) throws SQLException {
        // Taken before the query: a logger that endVoided settles meanwhile must still be skipped.
        java.util.Set<String> skip = java.util.Set.copyOf(voided);
        List<Storage.LoggerRow> out = new java.util.ArrayList<>();
        for (Storage.LoggerRow row : storage().loggers(uuid, server(), KILLED)) {
            if (skip.contains(row.id())) {
                storage().moveLoggerLater(row.id(), KILLED, EXPIRED);
            } else {
                out.add(row);
            }
        }
        return out;
    }

    /** A killed logger waits, but another server holds this server-name: applying it could be wrong, so hold the player off. */
    private JoinResult unavailable(Player player) {
        plugin.getLogger().severe(player.getName() + " has a killed combat logger, but another server holds server-name '"
                + server() + "'; kicking them until this server has its name back.");
        plugin.pendingKicks().kick(player);
        return JoinResult.FAILED;
    }

    /**
     * Prelogin (async): true if a killed logger waits for this player while another server holds this server-name.
     * Such logins are refused here; {@link #onJoin} still catches the name being lost between prelogin and join.
     */
    public boolean heldOff(UUID player) throws SQLException {
        return !plugin.serverName().held() && !waiting(player).isEmpty();
    }

    // ---- loaded and stray NPC entities

    /** An NPC entity whose logger is no longer ALIVE (server stop, crash, unloaded chunk) is removed on sight. */
    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        for (Entity entity : e.getEntities()) {
            adopt(entity);
        }
    }

    /** At startup on Paper, for entities already loaded before this plugin was. */
    public void adoptLoaded() {
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                adopt(entity);
            }
        }
    }

    private void adopt(Entity entity) {
        String id = entity.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) {
            return;
        }
        Active a = byId.get(id);
        if (a == null || !ALIVE.equals(a.state.get()) || !(entity instanceof LivingEntity living)) {
            entity.remove();
            plugin.getLogger().info("Removed a combat-logger NPC left from an earlier run at " + entity.getWorld().getName()
                    + " " + entity.getLocation().getBlockX() + " " + entity.getLocation().getBlockY() + " "
                    + entity.getLocation().getBlockZ() + " (its owner kept their items).");
            return;
        }
        a.entity = living;
        long left = a.row.expires() - System.currentTimeMillis();
        living.getScheduler().runDelayed(plugin, t -> expire(a), null, Math.max(1, left / 50));
    }

    public boolean isNpc(Entity entity) {
        return entity.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (isNpc(e.getRightClicked())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onTransform(EntityTransformEvent e) {
        if (isNpc(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPortal(EntityPortalEvent e) {
        if (isNpc(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (isNpc(e.getEntity())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (isNpc(e.getEntity()) && e.getClass() == EntityCombustEvent.class) {
            e.setCancelled(true);
        }
    }

    // ---- shutdown

    /** Ends every standing NPC as EXPIRED (owners keep their items). Runs while the plugin is being disabled. */
    public void shutdown() {
        if (sweeper != null) {
            sweeper.cancel();
        }
        endVoided();
        if (!voided.isEmpty()) {
            plugin.getLogger().severe("Combat logger(s) " + voided + " died without dropping anything but are still KILLED in"
                    + " the database; set their state to EXPIRED in pc_loggers before their owners join.");
        }
        for (Active a : byId.values()) {
            if (!a.state.compareAndSet(ALIVE, EXPIRED)) {
                continue;
            }
            try {
                storage().moveLogger(a.row.id(), ALIVE, EXPIRED, null);
            } catch (SQLException e) {
                plugin.getLogger().log(Level.SEVERE, "Could not end combat logger " + a.row.id()
                        + "; it is ended at the next start instead", e);
            }
            LivingEntity npc = a.entity;
            if (!Sched.isFolia() && npc != null && npc.isValid()) {
                npc.remove();
            }
        }
        byId.clear();
        byOwner.clear();
        if (!Sched.isFolia()) {
            for (World world : Bukkit.getWorlds()) {
                world.removePluginChunkTickets(plugin);
            }
        }
    }
}
