# PandaCombat

Combat tagging for Paper, Purpur and Folia, with combat-logger NPCs, safe zones, newbie protection and PvP stats. Free and open source under the MIT licence.

Minecraft 1.20.6 to 26.x · Java 21 · Paper API only, no NMS

Docs: https://docs.pandascript.dev/pandacombat/ · Download: [BuiltByBit](https://builtbybit.com/resources/142727/), [GitHub releases](https://github.com/PandaScript-Studios/PandaCombat/releases/latest)

## Features

- **Combat tag.** Hitting a player, shooting one, or hurting one with TNT, an end crystal or a respawn anchor you set off puts both of you in combat for 15 seconds. Each new hit restarts the timer. The tag ends on death, when it runs out, or by admin command or API.
- **Visible timer** in the action bar, a boss bar, both or neither. Each player can switch theirs off with `/combat display`.
- **Combat-logger NPC.** A tagged player who logs out leaves a stand-in with their name, skin (on 1.21.9+), armour and held item for 10 seconds. If it is killed, it drops their inventory and XP and they die when they next join. If it survives, it disappears and they keep everything. On 1.20.6 to 1.21.8 the stand-in is a mob you choose (a husk by default). Punishment can also be `kill` or `none`. If the stand-in can't be spawned (a region flag blocks it, or the fallback mob in a peaceful world), the player is killed instead. The stand-in never uses a totem.
- **Crash-safe loggers.** Logger state is in the database and NPCs carry a marker. A crash or restart can't duplicate items, and leftover NPCs are removed when their chunk loads. This is tested with `kill -9` (see "Testing").
- **Tag survives restarts.** The time left is saved when a tagged player leaves and comes back when they rejoin; the timer keeps running while they are offline.
- **Command blocker** while tagged, as a blacklist or whitelist. Aliases and namespaced forms (`/essentials:home`) are matched, and entries like `team home` block one subcommand.
- **Item rules** while tagged: block or put on a cooldown ender pearls, chorus fruit, golden and enchanted golden apples, wind charges, maces, riptide tridents, firework rockets, elytra gliding, bows and crossbows; block totems. Cooldowns show the normal cooldown shade on the item.
- **Potion effect bans** for the whole server, from any source, with a bypass permission per effect.
- **Safe zones** without WorldGuard (`/combat zone`), plus WorldGuard regions with `pvp deny` when WorldGuard is installed. Tagged players can't walk, pearl, chorus or take a portal into them. They see a wall at the edge that exists only on their screen, and the server pushes them back if a modified client walks through it.
- **Newbie protection** for the first 60 minutes of play time, with a boss bar countdown. `/pvp` ends it early.
- **PvP toggle** (`/pvp on|off`) with a cooldown. Worlds can force PvP on.
- **Stats:** kills, deaths, K/D, streak and best streak, with cached leaderboards.
- **Kill recap:** the victim sees their killer's health, weapon and armour.
- **PlaceholderAPI** placeholders, Bukkit events and a small API.
- **`/combat doctor`** checks the config, database and hooks and says what is wrong.

## Install

1. Put `PandaCombat-1.0.0.jar` in `plugins/` on a Paper, Purpur or Folia server running Minecraft 1.20.6 or newer.
2. Restart the server. `plugins/PandaCombat/config.yml` and `messages.yml` are created.
3. Run `/combat doctor`.

Optional: [PlaceholderAPI](https://www.spigotmc.org/resources/placeholderapi.6245/) for placeholders, [WorldGuard](https://enginehub.org/worldguard) for region safe zones (WorldGuard doesn't run on Folia). Storage is SQLite by default; MySQL and MariaDB work too.

## Commands

| Command | What it does | Permission |
|---|---|---|
| `/combat` | Your combat status | `pandacombat.use` |
| `/combat display [actionbar\|bossbar\|both\|none]` | How your timer is shown; no argument switches it off and on | `pandacombat.display` |
| `/combat stats [player]` | Kills, deaths, K/D, streak, best streak | `pandacombat.use`, `pandacombat.stats.others` for others |
| `/combat top [kills\|deaths\|kdr\|streak\|best_streak]` | Top 10 | `pandacombat.use` |
| `/combat tag <player> [seconds]` | Put a player in combat | `pandacombat.admin` |
| `/combat untag <player>` | End a player's combat | `pandacombat.admin` |
| `/combat zone pos1\|pos2` | Mark the corners of a safe zone where you stand | `pandacombat.admin` |
| `/combat zone create <name>` / `delete <name>` / `list` | Manage built-in safe zones | `pandacombat.admin` |
| `/combat reload` | Re-read config.yml, messages.yml and zones.yml | `pandacombat.admin` |
| `/combat doctor` | Check the setup | `pandacombat.admin` |
| `/pvp [on\|off\|status]` | Your PvP switch; ends newbie protection if you have it | `pandacombat.pvp` |

Aliases: `/pandacombat`, `/ct`.

## Permissions

| Permission | Default | Effect |
|---|---|---|
| `pandacombat.use` | everyone | `/combat`, stats, top |
| `pandacombat.display` | everyone | `/combat display` |
| `pandacombat.stats.others` | everyone | `/combat stats <player>` |
| `pandacombat.pvp` | everyone | `/pvp` |
| `pandacombat.bypass` | nobody | Never tagged |
| `pandacombat.bypass.commands` | nobody | Any command while tagged |
| `pandacombat.bypass.effect.<effect>` | nobody | Keep a banned effect, e.g. `pandacombat.bypass.effect.strength` |
| `pandacombat.admin` | op | Admin commands and update notices |

## Placeholders

| Placeholder | Value |
|---|---|
| `%pandacombat_tagged%` | `true` or `false` |
| `%pandacombat_time_left%` | Seconds left on the tag, `0` if not tagged |
| `%pandacombat_opponent%` | Name of the last player fought during this tag |
| `%pandacombat_kills%`, `_deaths%`, `_kdr%`, `_streak%`, `_best_streak%` | Stats (K/D with two decimals) |
| `%pandacombat_pvp%` | `on` or `off` |
| `%pandacombat_protected%` | `true` while the player has newbie protection |
| `%pandacombat_top_<category>_<n>_name%` / `_value%` | Leaderboard entry `n` (1 to 10); category `kills`, `deaths`, `kdr`, `streak` or `best_streak` |

## Configuration

`config.yml` is commented. The main settings:

| Key | Default | Meaning |
|---|---|---|
| `storage.type` | `sqlite` | `sqlite` or `mysql` |
| `server-name` | `default` | Unique per server when several share one MySQL database. With MySQL, `default` is refused. A name held by another running server (or by a copy of this server folder) stops the plugin. Changing it needs a restart. |
| `tag.duration` | `15` | Seconds a tag lasts |
| `tag.disabled-worlds` | `[]` | Worlds where nobody is tagged |
| `tag.explosions.tnt` / `end-crystal` / `respawn-anchor` | `true` | Tag players hurt by explosions another player set off |
| `display.mode` | `both` | `actionbar`, `bossbar`, `both` or `none` |
| `combat-log.punishment` | `npc` | `npc`, `kill` or `none` |
| `combat-log.npc.duration` | `10` | Seconds the NPC stands |
| `combat-log.npc.entity` | `auto` | `auto` (mannequin on 1.21.9+) or `mob` |
| `combat-log.npc.fallback-mob` | `husk` | Mob used when mannequins aren't available |
| `combat-log.exempt-kick-causes` | `[RESTART_COMMAND]` | Kick causes that aren't punished |
| `combat-log.exempt-kick-reasons` | `[]` | Kick reason texts that aren't punished |
| `combat-log.exempt-timeout` | `false` | Don't punish timeouts |
| `command-blocker.mode` / `commands` | `blacklist` / spawn, home, warp, ... | Commands blocked (or allowed) while tagged |
| `item-rules.<item>` | see file | `{mode: allow\|block\|cooldown, seconds: N}` |
| `banned-effects` | `[]` | Effect ids, e.g. `[strength, invisibility]` |
| `safe-zones.worldguard` | `true` | Use WorldGuard `pvp deny` regions |
| `safe-zones.wall.enabled` / `block` / `radius` | `true` / `red_stained_glass` / `6` | The client-only wall |
| `newbie-protection.enabled` / `minutes` / `bossbar` | `true` / `60` / `true` | Protection by play time |
| `pvp-toggle.enabled` / `cooldown` / `forced-worlds` | `true` / `30` / `[]` | `/pvp` switch |
| `leaderboards.refresh-seconds` | `300` | How often leaderboards are recalculated |
| `kill-recap` | `true` | Send the kill recap |

Every message is in `messages.yml` in [MiniMessage](https://docs.advntr.dev/minimessage/format.html). Set a message to `''` to turn it off.

## API

Get the API from the services manager and listen to the events in `dev.pandascript.pandacombat.api`:

```java
PandaCombatApi combat = Bukkit.getServicesManager().load(PandaCombatApi.class);
if (combat != null && combat.isTagged(player.getUniqueId())) {
    player.sendMessage("You can't do that in combat (" + combat.secondsLeft(player.getUniqueId()) + "s left).");
}

@EventHandler
public void onTag(PlayerCombatTagEvent event) {
    if (event.getPlayer().getWorld().getName().equals("arena")) {
        event.setDurationSeconds(30);
    }
}
```

| Event | Cancellable | When |
|---|---|---|
| `PlayerCombatTagEvent` | yes, duration editable | A player is tagged or their tag refreshed (cause: ATTACKER, VICTIM, RESTORED, COMMAND, API) |
| `PlayerCombatUntagEvent` | no | A tag ended (reason: EXPIRED, DEATH, ADMIN, API) |
| `CombatLoggerSpawnEvent` | yes, duration editable | A tagged player is logging out and an NPC is about to stand in |
| `CombatLoggerKilledEvent` | no, drops editable | A logger NPC died; the owner will die on their next join |
| `PvpToggleEvent` | yes | A player switches their PvP with `/pvp` |

Thread rules (they matter on Folia): lookups by UUID are safe from any thread; methods that take a `Player` must run on that player's thread; events fire on the thread that owns the player (or the NPC). Add `softdepend: [PandaCombat]` to your `plugin.yml` and `dev.pandascript:PandaCombat:1.0.0` as a `provided` dependency built from this repo.

## FAQ

**Does the NPC duplicate items if the server crashes?** No. The player keeps their own items in their save file; the NPC only carries copies. The database records the NPC's death before the copies drop, and the owner's inventory is cleared and saved before the punishment is marked done. If the server stops or crashes while an NPC stands, the owner keeps everything and the NPC is removed at the next start.

**Can a crash lose items?** If the server dies in the instant after a stand-in is killed, the database already says KILLED but the dropped items may not have been saved with the chunk. The items are then lost, never duplicated. The `items` column of `pc_loggers` keeps a copy of what the stand-in carried, so an admin can give them back.

**What about items on the cursor or in the crafting grid?** Minecraft drops them on the ground when the player disconnects, so they aren't part of the stand-in.

**What happens on a network?** With all servers on one MySQL database, stats and PvP settings follow the player. Each server needs its own `server-name`: PandaCombat refuses to start on MySQL with `default`, and stops if another running server already holds the name. A combat logger belongs to the server it was spawned on, and a killed logger is applied when the player next joins that server. Tags don't follow a `/server` switch: switching servers while tagged is logging out, and the stand-in on the old server is the punishment. The command blocker can't see proxy commands such as `/server`. Inventory-sync plugins (HuskSync and similar) aren't supported with the `npc` punishment; use `kill` on those networks.

**Does it collect statistics?** Anonymous usage numbers go to [bStats](https://bstats.org/plugin/bukkit/PandaCombat/35823). Turn them off for all plugins in `plugins/bStats/config.yml`.

**Do I need WorldGuard?** No. `/combat zone` makes safe zones on its own. If WorldGuard is installed, its `pvp deny` regions are safe zones too.

**Why do players with 60+ minutes of play time not get protection when I install the plugin?** Protection uses the vanilla play-time statistic, so it only covers players who are actually new.

**Does it work with Citizens NPCs?** Players with the `NPC` metadata are never tagged or protected.

## Building and testing

```
JAVA_HOME=$(brew --prefix openjdk@25) mvn -B package     # jar in target/, unit tests included
```

`lab/` holds a mineflayer bot harness (`node lab/harness.js all`) that starts a real server with `lab/start.sh` and checks tagging, the command blocker, item rules, effects, protection, the PvP toggle, stats, the timer display, safe zones, explosions, every combat-logger ending, kicks, restarts, and two `kill -9` crashes. `RUN=run-folia` runs it on Folia.

## Licence

MIT. See [LICENSE](LICENSE).
