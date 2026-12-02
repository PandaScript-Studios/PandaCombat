// PandaCombat end-to-end checks against a lab server, with mineflayer bots and RCON.
// Usage: node lab/harness.js <steps|all|boot>
//   steps: setup, tag, blocker, items, effects, protection, toggle, stats, display, zone, explosions,
//          npckill, npcexpire, npcreturn, kick, restart, crash1, crash2
// The harness starts the server itself (lab/start.sh) and stops it at the end. RUN=run (Paper 1.21.11),
// run-folia (Folia 1.21.11), run-1206 (Paper 1.20.6), run-26 (Paper 26.3).
// Needs mineflayer: "npm install" in lab/ once, or MINEFLAYER=<another node_modules folder>.
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');
const MODULES = process.env.MINEFLAYER || path.join(__dirname, 'node_modules');
const mineflayer = require(path.join(MODULES, 'mineflayer'));
const { Vec3 } = require(path.join(MODULES, 'vec3'));

const HOST = '127.0.0.1', PORT = 25571;
const RUN_NAME = process.env.RUN || 'run';
const RUN = path.join(__dirname, RUN_NAME);
const VERSION = process.env.VERSION || ({ 'run-1206': '1.20.6' }[RUN_NAME] || '1.21.11');
const PAPI = RUN_NAME === 'run';
const MANNEQUIN = RUN_NAME !== 'run-1206';
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const log = (...a) => console.log(new Date().toISOString().slice(11, 19), ...a);
const rcon = (...cmds) => execFileSync('python3', [path.join(__dirname, 'rcon.py'), ...cmds]).toString().replace(/§./g, '').trim();
const results = [];
const check = (name, ok, detail) => { results.push({ name, ok: !!ok }); log(ok ? 'PASS' : 'FAIL', name, detail === undefined ? '' : detail); };
// MYSQL=1: the server uses the lab MariaDB container (lab/.mysql), and checks query it.
const MYSQL = process.env.MYSQL === '1';
const mysqlConf = () => Object.fromEntries(fs.readFileSync(path.join(__dirname, '.mysql'), 'utf8').split('\n').filter((l) => l.includes('=')).map((l) => l.split('=')));
const sql = (q) => (MYSQL
  ? execFileSync('docker', ['exec', 'pandacombat-mariadb', 'mariadb', '-N', '-uroot', `-p${mysqlConf().MYSQL_PASS}`, mysqlConf().MYSQL_DB, '-e', q])
  : execFileSync('sqlite3', [path.join(RUN, 'plugins/PandaCombat/data.db'), q])).toString().trim();
const papi = (player, ph) => rcon(`papi parse ${player} %pandacombat_${ph}%`);

// ---- server control

function serverLog() {
  try { return fs.readFileSync(path.join(RUN, 'latest-run.log'), 'utf8'); } catch (e) { return ''; }
}
function pid() {
  try { return Number(fs.readFileSync(path.join(RUN, 'server.pid'), 'utf8').trim()); } catch (e) { return 0; }
}
function alive(p) { try { process.kill(p, 0); return true; } catch (e) { return false; } }
const logErrors = [];
/** Keeps PandaCombat errors from a server run before its log is replaced. */
let started = false;
function collectErrors() {
  if (!started) return; // the log on disk is from an earlier harness run
  // The takeover scenario causes these on purpose.
  logErrors.push(...serverLog().split('\n').filter((l) => /(ERROR|SEVERE)/.test(l) && /PandaCombat|pandacombat/i.test(l)
    && !/Another server took over server-name 'lab'|has a killed combat logger, but another server holds/.test(l)));
}
async function startServer() {
  collectErrors();
  started = true;
  execFileSync(path.join(__dirname, 'start.sh'), { env: { ...process.env, RUN: RUN_NAME } });
  const ok = await waitFor(() => /PandaCombat \S+ ready on/.test(serverLog()) && /Done \(/.test(serverLog()), 240000, 1000);
  if (!ok) throw new Error('server did not start; see ' + path.join(RUN, 'latest-run.log'));
  await waitFor(() => { try { rcon('list'); return true; } catch (e) { return false; } }, 30000, 1000);
}
async function stopServer() {
  const p = pid();
  if (!p || !alive(p)) return;
  try { rcon('stop'); } catch (e) { /* already going */ }
  await waitFor(() => !alive(p), 60000, 500);
}
async function crashServer() {
  const p = pid();
  process.kill(p, 'SIGKILL');
  await waitFor(() => !alive(p), 10000, 200);
}

// ---- bots

const bots = {};
function join(name, onBot) {
  return new Promise((resolve, reject) => {
    const bot = mineflayer.createBot({ host: HOST, port: PORT, username: name, version: VERSION, auth: 'offline', hideErrors: true });
    if (onBot) onBot(bot);
    bot.chatLog = [];
    bot.barLog = [];
    bot.deaths = 0;
    bot.on('message', (m, position) => { if (position === 'game_info') bot.barLog.push(m.toString()); else bot.chatLog.push(m.toString()); });
    bot.on('actionBar', (m) => bot.barLog.push(m.toString()));
    bot._client.on('action_bar', (d) => bot.barLog.push(JSON.stringify(d)));
    bot.on('death', () => { bot.deaths++; });
    bot.totemPops = 0;
    bot._client.on('entity_status', (d) => { if (d.entityStatus === 35) bot.totemPops++; });
    const t = setTimeout(() => reject(new Error(name + ' join timeout')), 40000);
    bot.once('spawn', () => { clearTimeout(t); bots[name] = bot; setTimeout(() => resolve(bot), 1500); });
    bot.once('kicked', (r) => { clearTimeout(t); reject(new Error(name + ' kicked: ' + JSON.stringify(r))); });
    bot.once('error', (e) => { clearTimeout(t); reject(e); });
  });
}
const quit = (bot) => new Promise((r) => {
  if (!bot || bot._client.ended) return r();
  delete bots[bot.username];
  bot.once('end', r); bot.quit(); setTimeout(r, 3000);
});
async function waitFor(fn, ms, step = 200) {
  const end = Date.now() + ms;
  while (Date.now() < end) { try { if (await fn()) return true; } catch (e) { /* retry */ } await sleep(step); }
  return false;
}
const chatHas = (bot, re, from = 0) => bot.chatLog.slice(from).some((l) => re.test(l));
const count = (bot, name) => bot.inventory.items().filter((i) => i.name === name).reduce((n, i) => n + i.count, 0)
  + [bot.inventory.slots[5], bot.inventory.slots[6], bot.inventory.slots[7], bot.inventory.slots[8], bot.inventory.slots[45]].filter((i) => i && i.name === name).reduce((n, i) => n + i.count, 0);
const items = (bot) => bot.inventory.slots.filter(Boolean).map((i) => `${i.name}x${i.count}`).join(',');
const hit = (victim, attacker, amount = 1) => rcon(`minecraft:damage ${victim} ${amount} minecraft:player_attack by ${attacker}`);
const npcNear = (bot) => Object.values(bot.entities).find((e) => e.name === (MANNEQUIN ? 'mannequin' : 'husk'));
const groundItems = (bot, near, r = 8) => Object.values(bot.entities).filter((e) => e.name === 'item' && e.position.distanceTo(near) < r);
/** Waits for an item to arrive and puts it in the bot's hand (or another slot). Folia has no /item command. */
async function hold(bot, name, dest = 'hand') {
  await waitFor(() => bot.inventory.items().some((i) => i.name === name), 4000);
  const item = bot.inventory.items().find((i) => i.name === name);
  if (item) await bot.equip(item, dest);
  await sleep(400);
}

/** Bravo walks up to the NPC and hits it until it dies. */
async function killNpc(B) {
  for (let i = 0; i < 12; i++) {
    const npc = npcNear(B);
    if (!npc) return true;
    rcon(`minecraft:tp Bravo ${npc.position.x.toFixed(2)} -60 ${(npc.position.z - 1.6).toFixed(2)}`);
    await sleep(350);
    await B.lookAt(npc.position.offset(0, 1.2, 0), true);
    B.attack(npc);
    await sleep(700);
  }
  return !npcNear(B);
}
const loggerStates = (name) => sql(`SELECT state FROM pc_loggers WHERE name='${name}' ORDER BY created`).split('\n').filter(Boolean);

/** Puts bots at fixed spots, clears them, ends their newbie protection and tags. */
async function ready(...names) {
  const out = [];
  for (const n of names) {
    const b = bots[n] || await join(n);
    if (!b.pvpReady) { b.chat('/pvp on'); await sleep(500); b.pvpReady = true; }
    rcon(`combat untag ${n}`, `minecraft:clear ${n}`, `minecraft:effect clear ${n}`, `minecraft:gamemode survival ${n}`, `minecraft:xp set ${n} 0 levels`);
    out.push(b);
  }
  await sleep(800);
  return out;
}
const place = (name, x, z, yaw = 0) => rcon(`minecraft:tp ${name} ${x} -60 ${z} ${yaw} 0`);

// ---- scenarios

async function setup() {
  rcon('minecraft:time set day', 'minecraft:weather clear', 'minecraft:setworldspawn 0 -60 0',
    'minecraft:forceload add -32 -32 48 48', 'minecraft:fill -10 -61 -20 40 -61 30 minecraft:stone', 'minecraft:fill -10 -60 -20 40 -50 30 minecraft:air');
  // Game rule names changed in 1.21.11; the server answers the unknown spelling with an error message.
  rcon('minecraft:gamerule keepInventory false', 'minecraft:gamerule doImmediateRespawn true', 'minecraft:gamerule doMobSpawning false',
    'minecraft:gamerule keep_inventory false', 'minecraft:gamerule immediate_respawn true', 'minecraft:gamerule spawn_mobs false',
    'minecraft:gamerule spawn_monsters false', 'minecraft:kill @e[type=!minecraft:player]');
  const admin = await join('Admin');
  rcon('minecraft:op Admin', 'minecraft:gamemode creative Admin');
  await sleep(500);
  const say = async (c) => { admin.chat(c); await sleep(700); };
  place('Admin', 20, -5); await sleep(1000); await say('/combat zone pos1');
  rcon('minecraft:setblock 30 -56 5 minecraft:stone', 'minecraft:tp Admin 30.5 -55 5.5'); await sleep(1000); await say('/combat zone pos2');
  rcon('minecraft:setblock 30 -56 5 minecraft:air');
  await say('/combat zone create spawnzone');
  check('setup: zone saved, 11 x 6 x 11 blocks', chatHas(admin, /Safe zone spawnzone saved \(726 blocks\)/), admin.chatLog.slice(-2).join(' | '));
  admin.chatLog = [];
  await say('/combat doctor'); await sleep(1500);
  log('doctor:', admin.chatLog.join(' | '));
  check('setup: doctor finds no problems', chatHas(admin, /No problems found/), admin.chatLog.join(' | '));
  rcon('minecraft:tp Admin 5 -50 -15');
}

async function tag() {
  const [A, B] = await ready('Alpha', 'Bravo');
  place('Alpha', 0, 0); place('Bravo', 2, 0); await sleep(3000);
  const a0 = A.chatLog.length, b0 = B.chatLog.length;
  A.barLog = [];
  const t0 = Date.now();
  hit('Bravo', 'Alpha');
  check('tag: victim told they are in combat with the attacker', await waitFor(() => chatHas(B, /in combat with Alpha/, b0), 3000), B.chatLog.slice(b0).join(' | '));
  check('tag: attacker tagged too', await waitFor(() => chatHas(A, /in combat with Bravo/, a0), 3000));
  check('tag: action bar timer shown', await waitFor(() => A.barLog.some((l) => /In combat/.test(l)), 3000), A.barLog.slice(-2).join(' | '));
  B.chat('/combat'); await sleep(800);
  check('tag: /combat shows the opponent and time', chatHas(B, /in combat with Alpha for \d+s/, b0), B.chatLog.slice(-1)[0]);
  if (PAPI) {
    check('tag: %pandacombat_tagged% true', papi('Bravo', 'tagged') === 'true', papi('Bravo', 'tagged'));
    check('tag: %pandacombat_opponent%', papi('Bravo', 'opponent') === 'Alpha', papi('Bravo', 'opponent'));
    const left = Number(papi('Bravo', 'time_left'));
    check('tag: %pandacombat_time_left% counts down from 8', left > 0 && left <= 8, left);
  }
  await sleep(Math.max(0, t0 + 5000 - Date.now()));
  hit('Bravo', 'Alpha');
  await sleep(Math.max(0, t0 + 10000 - Date.now()));
  check('tag: a new hit refreshed the timer (still tagged 10s after the first hit)', !chatHas(B, /no longer in combat/, b0));
  check('tag: expires after the duration', await waitFor(() => chatHas(B, /no longer in combat/, b0) && chatHas(A, /no longer in combat/, a0), 6000));
  if (PAPI) check('tag: %pandacombat_tagged% false afterwards', papi('Bravo', 'tagged') === 'false');
  rcon('minecraft:effect give Bravo minecraft:instant_health 1 5', 'minecraft:effect give Alpha minecraft:instant_health 1 5');
}

async function blocker() {
  const [A, B] = await ready('Alpha', 'Bravo');
  rcon('combat tag Alpha 30'); await sleep(800);
  const a0 = A.chatLog.length, b0 = B.chatLog.length;
  A.chat('/me waves while tagged'); await sleep(800);
  check('blocker: /me blocked while tagged', chatHas(A, /can't use \/me in combat/, a0) && !chatHas(B, /waves while tagged/, b0), A.chatLog.slice(a0).join(' | '));
  A.chat('/minecraft:me waves again'); await sleep(800);
  check('blocker: namespaced /minecraft:me blocked too', !chatHas(B, /waves again/, b0));
  A.chat('/combat'); await sleep(600);
  check('blocker: unlisted commands still work', chatHas(A, /in combat/, a0));
  rcon('combat untag Alpha'); await sleep(600);
  A.chat('/me waves when free'); await sleep(800);
  check('blocker: /me works once untagged', chatHas(B, /waves when free/, b0), B.chatLog.slice(b0).join(' | '));
}

async function items_() {
  const [A] = await ready('Alpha');
  place('Alpha', 0, 0); await sleep(1500);
  rcon('minecraft:give Alpha minecraft:ender_pearl 4', 'combat tag Alpha 30');
  await hold(A, 'ender_pearl');
  A.look(0, 0.3, true); await sleep(300);
  A.activateItem(); await sleep(100); A.deactivateItem(); await sleep(800);
  check('items: first pearl throws', count(A, 'ender_pearl') === 3, items(A));
  const a0 = A.chatLog.length;
  A.activateItem(); await sleep(100); A.deactivateItem(); await sleep(800);
  check('items: second pearl refused while on cooldown', count(A, 'ender_pearl') === 3, items(A));
  check('items: player told how long the cooldown lasts', chatHas(A, /ender pearl again in \d+s/, a0), A.chatLog.slice(a0).join(' | '));
  rcon('combat untag Alpha'); await sleep(800);
  A.activateItem(); await sleep(100); A.deactivateItem(); await sleep(800);
  check('items: cooldown gone once untagged', count(A, 'ender_pearl') === 2, items(A));

  rcon('minecraft:clear Alpha', 'minecraft:give Alpha minecraft:enchanted_golden_apple 2', 'combat tag Alpha 30');
  await hold(A, 'enchanted_golden_apple');
  const a1 = A.chatLog.length;
  await Promise.race([A.consume().catch(() => {}), sleep(3500)]);
  A.deactivateItem(); await sleep(500);
  check('items: blocked enchanted golden apple not eaten', count(A, 'enchanted_golden_apple') === 2, items(A));
  check('items: told it is blocked', chatHas(A, /can't use enchanted golden apple/, a1), A.chatLog.slice(a1).join(' | '));

  rcon('minecraft:clear Alpha', 'minecraft:give Alpha minecraft:totem_of_undying', 'combat tag Alpha 30');
  await hold(A, 'totem_of_undying', 'off-hand');
  const d0 = A.deaths;
  rcon('minecraft:damage Alpha 100 minecraft:generic');
  check('items: blocked totem does not save a tagged player', await waitFor(() => A.deaths > d0, 4000), `deaths ${A.deaths}`);
  await waitFor(() => A.health > 0, 5000);
  await sleep(1000);
  rcon('combat untag Alpha', 'minecraft:clear Alpha', 'minecraft:give Alpha minecraft:totem_of_undying');
  await hold(A, 'totem_of_undying', 'off-hand');
  const d1 = A.deaths;
  rcon('minecraft:damage Alpha 100 minecraft:generic'); await sleep(1500);
  check('items: totem works when not tagged', A.deaths === d1 && count(A, 'totem_of_undying') === 0, `deaths ${A.deaths} ${items(A)}`);
}

async function effects() {
  const [A] = await ready('Alpha');
  rcon('minecraft:effect give Alpha minecraft:strength 30 1', 'minecraft:effect give Alpha minecraft:speed 30 1');
  await sleep(1200);
  const ids = Object.keys(A.entity.effects).map(Number);
  const strength = A.registry.effectsByName.Strength.id, speed = A.registry.effectsByName.Speed.id;
  check('effects: banned strength never applied', !ids.includes(strength), JSON.stringify(ids));
  check('effects: other effects still work (speed)', ids.includes(speed), JSON.stringify(ids));
}

async function protection() {
  const [A] = await ready('Alpha');
  const N = await join('Newbie');
  rcon('minecraft:clear Newbie');
  check('protection: new player told they are protected', chatHas(N, /PvP protection for/));
  if (PAPI) check('protection: %pandacombat_protected% true', papi('Newbie', 'protected') === 'true');
  place('Alpha', 0, 0); place('Newbie', 2, 0); await sleep(3000);
  const a0 = A.chatLog.length;
  hit('Newbie', 'Alpha', 4); await sleep(800);
  check('protection: protected player takes no PvP damage', N.health === 20, N.health);
  check('protection: attacker told why', chatHas(A, /Newbie has newbie protection/, a0), A.chatLog.slice(a0).join(' | '));
  N.chat('/pvp'); await sleep(800);
  check('protection: /pvp ends it early', chatHas(N, /ended your PvP protection/));
  hit('Newbie', 'Alpha', 4); await sleep(800);
  check('protection: damage lands afterwards', N.health < 20, N.health);
  check('protection: and tags', chatHas(N, /in combat with Alpha/));
  await quit(N);
  rcon('combat untag Alpha');
}

async function toggle() {
  const [A, B] = await ready('Alpha', 'Bravo');
  place('Alpha', 0, 0); place('Bravo', 2, 0); await sleep(3000);
  rcon('minecraft:effect give Bravo minecraft:instant_health 1 5'); await sleep(500);
  await sleep(3200); // the toggle cooldown from /pvp on in ready()
  B.chat('/pvp off'); await sleep(800);
  check('toggle: /pvp off', chatHas(B, /PvP is now off/), B.chatLog.slice(-1)[0]);
  if (PAPI) check('toggle: %pandacombat_pvp% off', papi('Bravo', 'pvp') === 'off');
  const a0 = A.chatLog.length;
  hit('Bravo', 'Alpha', 4); await sleep(800);
  check('toggle: no damage to a player with PvP off', B.health === 20, B.health);
  check('toggle: attacker told', chatHas(A, /Bravo has PvP turned off/, a0));
  B.chat('/pvp on'); await sleep(800);
  check('toggle: cooldown between switches', chatHas(B, /change your PvP again in/), B.chatLog.slice(-1)[0]);
  await sleep(3200);
  B.chat('/pvp on'); await sleep(800);
  check('toggle: /pvp on after the cooldown', chatHas(B, /PvP is now on/));
  const a1 = A.chatLog.length;
  hit('Bravo', 'Alpha', 4); await sleep(800);
  check('toggle: damage lands again', B.health < 20, `${B.health} ${A.chatLog.slice(a1).join(' | ')} / ${B.chatLog.slice(-4).join(' | ')}`);
  await sleep(3200);
  B.chat('/pvp off'); await sleep(800);
  check('toggle: can\'t turn PvP off while tagged', chatHas(B, /can't turn PvP off in combat/));
  rcon('combat untag Alpha', 'combat untag Bravo', 'minecraft:effect give Bravo minecraft:instant_health 1 5');
}

async function stats() {
  const [A, B] = await ready('Alpha', 'Bravo');
  rcon('minecraft:give Alpha minecraft:diamond_sword', 'minecraft:give Alpha minecraft:iron_chestplate');
  await hold(A, 'iron_chestplate', 'torso'); await hold(A, 'diamond_sword');
  place('Alpha', 0, 0); place('Bravo', 2, 0); await sleep(3000);
  const kills = (n) => Number(sql(`SELECT kills FROM pc_players WHERE name='${n}'`) || 0);
  const deaths = (n) => Number(sql(`SELECT deaths FROM pc_players WHERE name='${n}'`) || 0);
  const k0 = kills('Alpha'), d0 = deaths('Bravo');
  const b0 = B.chatLog.length;
  hit('Bravo', 'Alpha', 2); await sleep(300);
  hit('Bravo', 'Alpha', 100);
  await waitFor(() => B.deaths > 0, 4000);
  await sleep(1500);
  check('stats: kill stored for Alpha', kills('Alpha') === k0 + 1, `${k0} -> ${kills('Alpha')}`);
  check('stats: death stored for Bravo', deaths('Bravo') === d0 + 1);
  check('stats: kill recap names killer, weapon and armour', chatHas(B, /Alpha killed you with Diamond Sword, on [\d.]+❤\. Armour: Iron Chestplate/, b0), B.chatLog.slice(b0).join(' | '));
  check('stats: victim untagged by death', !(PAPI && papi('Bravo', 'tagged') === 'true'));
  A.chat('/combat stats'); await sleep(800);
  check('stats: /combat stats', chatHas(A, new RegExp(`Alpha kills ${k0 + 1}, deaths \\d+, K/D [\\d.]+, streak \\d+`)), A.chatLog.slice(-1)[0]);
  if (PAPI) check('stats: %pandacombat_kills%', papi('Alpha', 'kills') === String(k0 + 1));
  rcon('combat reload'); await sleep(2500);
  A.chat('/combat top kills'); await sleep(800);
  check('stats: /combat top kills lists Alpha', chatHas(A, /1\. Alpha - \d+/), A.chatLog.slice(-3).join(' | '));
  if (PAPI) check('stats: %pandacombat_top_kills_1_name%', papi('Alpha', 'top_kills_1_name') === 'Alpha', papi('Alpha', 'top_kills_1_name'));
  rcon('combat untag Alpha');
}

async function display() {
  const [A, B] = await ready('Alpha', 'Bravo');
  A.chat('/combat display none'); await sleep(600);
  check('display: /combat display none', chatHas(A, /display: none/));
  rcon('combat tag Alpha 10'); await sleep(500);
  A.barLog = []; await sleep(2000);
  check('display: no action bar with display none', !A.barLog.some((l) => /In combat/.test(l)), A.barLog.join(' | '));
  A.chat('/combat display'); await sleep(600);
  check('display: /combat display switches back', chatHas(A, /display: both/));
  A.barLog = []; await sleep(1500);
  check('display: action bar back', A.barLog.some((l) => /In combat/.test(l)));
  rcon('combat untag Alpha');
}

async function zone() {
  const [A, B] = await ready('Alpha', 'Bravo');
  place('Alpha', 16, 0, -90); place('Bravo', 12, 0); await sleep(3000);
  rcon('combat tag Alpha 30'); await sleep(1500);
  const glass = () => { const b = A.blockAt(new Vec3(20, -59, 0)); return b && b.name; };
  check('zone: tagged player sees a wall at the zone edge', await waitFor(() => glass() === 'red_stained_glass', 3000), glass());
  const real = B.blockAt(new Vec3(20, -59, 0));
  check('zone: the wall is not a real block (other players see air)', real && real.name === 'air', real && real.name);
  A.setControlState('forward', true); await sleep(3000); A.setControlState('forward', false); await sleep(500);
  check('zone: walking in is stopped', A.entity.position.x < 20, A.entity.position);
  rcon('minecraft:tp Alpha 25 -60 0'); await sleep(2000);
  check('zone: put back out when moved inside', A.entity.position.x < 20, A.entity.position);
  rcon('combat untag Alpha'); await sleep(1500);
  check('zone: wall gone after the tag ends', glass() === 'air', glass());
  rcon('minecraft:tp Bravo 25 -60 0', 'minecraft:tp Alpha 22 -60 0'); await sleep(3000);
  const a0 = A.chatLog.length;
  hit('Bravo', 'Alpha', 4); await sleep(800);
  check('zone: no PvP inside a safe zone', B.health === 20, B.health);
  check('zone: attacker told PvP is off here', chatHas(A, /PvP is off here/, a0));
  check('zone: and nobody was tagged', !(PAPI && papi('Bravo', 'tagged') === 'true'));
}

async function explosions() {
  const [A, B] = await ready('Alpha', 'Bravo');
  const tagged = async (from) => waitFor(() => chatHas(B, /in combat with Alpha/, from), 8000);
  // Keep the bots alive through the blasts: a player who just respawned is briefly immune, which would skip the next check.
  const tough = () => rcon('minecraft:effect give Alpha minecraft:resistance 120 2', 'minecraft:effect give Bravo minecraft:resistance 120 2',
    'minecraft:effect give Alpha minecraft:health_boost 120 4', 'minecraft:effect give Bravo minecraft:health_boost 120 4',
    'minecraft:effect give Alpha minecraft:instant_health 1 10', 'minecraft:effect give Bravo minecraft:instant_health 1 10');
  tough(); await sleep(1000);
  // TNT lit by Alpha
  rcon('minecraft:setblock 4 -60 8 minecraft:tnt', 'minecraft:give Alpha minecraft:flint_and_steel');
  await hold(A, 'flint_and_steel');
  place('Alpha', 4, 11, 180); place('Bravo', 4, 6); await sleep(3000);
  let b0 = B.chatLog.length;
  await A.lookAt(new Vec3(4.5, -59.5, 8.5), true);
  try { await A.activateBlock(A.blockAt(new Vec3(4, -60, 8))); } catch (e) { log('tnt activate:', e.message); }
  check('explosions: TNT lit by a player tags the victim', await tagged(b0), B.chatLog.slice(b0).join(' | '));
  rcon('combat untag Alpha', 'combat untag Bravo', 'minecraft:effect give Bravo minecraft:instant_health 1 5', 'minecraft:effect give Alpha minecraft:instant_health 1 5',
    'minecraft:fill -10 -61 -20 40 -61 30 minecraft:stone');
  await sleep(1000);
  // End crystal hit by Alpha (Bravo must be alive and healed after the TNT)
  await waitFor(() => B.health >= 19 && A.health >= 19, 8000);
  if (A.deaths + B.deaths > 0) await sleep(4000);
  tough(); await sleep(1000);
  rcon('minecraft:setblock 4 -61 14 minecraft:obsidian', 'minecraft:summon minecraft:end_crystal 4.5 -60 14.5 {ShowBottom:0b}');
  place('Alpha', 4, 17, 180); place('Bravo', 4, 12); await sleep(3000);
  await waitFor(() => Object.values(A.entities).some((e) => e.name === 'end_crystal'), 4000);
  b0 = B.chatLog.length;
  const crystal = Object.values(A.entities).find((e) => e.name === 'end_crystal');
  if (crystal) A.attack(crystal); else log('no crystal seen');
  check('explosions: end crystal hit by a player tags the victim', await tagged(b0), B.chatLog.slice(b0).join(' | '));
  rcon('combat untag Alpha', 'combat untag Bravo', 'minecraft:effect give Bravo minecraft:instant_health 1 5', 'minecraft:effect give Alpha minecraft:instant_health 1 5',
    'minecraft:fill -10 -61 -20 40 -61 30 minecraft:stone', 'minecraft:clear Alpha');
  await sleep(1000);
  // Respawn anchor used by Alpha in the overworld (both alive and healed after the crystal)
  await waitFor(() => B.health >= 19 && A.health >= 19, 8000);
  if (A.deaths + B.deaths > 0) await sleep(4000);
  tough(); await sleep(1000);
  rcon('minecraft:setblock 4 -60 20 minecraft:respawn_anchor[charges=1]');
  place('Alpha', 4, 23, 180); place('Bravo', 4, 18); await sleep(3000);
  b0 = B.chatLog.length;
  await A.lookAt(new Vec3(4.5, -59.5, 20.5), true);
  try { await A.activateBlock(A.blockAt(new Vec3(4, -60, 20))); } catch (e) { log('anchor activate:', e.message); }
  check('explosions: respawn anchor set off by a player tags the victim', await tagged(b0), B.chatLog.slice(b0).join(' | '));
  rcon('combat untag Alpha', 'combat untag Bravo', 'minecraft:fill -10 -61 -20 40 -61 30 minecraft:stone', 'minecraft:fill -10 -60 -20 40 -50 30 minecraft:air');
  await sleep(1000);
}

/** Gives Alpha a known kit and tags them; returns the bots. */
async function loggerKit(extra = []) {
  const [A, B] = await ready('Alpha', 'Bravo');
  rcon('minecraft:give Alpha minecraft:iron_chestplate', 'minecraft:give Alpha minecraft:stone_sword',
    'minecraft:give Alpha minecraft:diamond 10', 'minecraft:give Alpha minecraft:golden_apple 3', 'minecraft:xp set Alpha 10 levels', ...extra);
  await hold(A, 'iron_chestplate', 'torso'); await hold(A, 'stone_sword');
  place('Alpha', 0, 8); place('Bravo', 0, 6, 0); await sleep(3000);
  hit('Alpha', 'Bravo', 1);
  await waitFor(() => chatHas(A, /in combat with Bravo/), 3000);
  await sleep(500);
  return [A, B];
}
const kitIntact = (A) => count(A, 'diamond') === 10 && count(A, 'golden_apple') === 3 && count(A, 'iron_chestplate') === 1 && count(A, 'stone_sword') === 1;

async function npckill() {
  let [A, B] = await loggerKit();
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  const states0 = loggerStates('Alpha').length;
  const b0 = B.chatLog.length;
  await quit(A);
  check('npckill: logging out in combat is announced', await waitFor(() => chatHas(B, /Alpha logged out in combat/, b0), 3000));
  check('npckill: an NPC stands in', await waitFor(() => !!npcNear(B), 3000), Object.values(B.entities).map((e) => e.name).join(','));
  const npc = npcNear(B);
  check('npckill: logger stored as ALIVE before anything else', loggerStates('Alpha')[states0] === 'ALIVE', loggerStates('Alpha').join(','));
  check('npckill: NPC carries the name', npc && JSON.stringify(npc.metadata || []).includes('Alpha'));
  check('npckill: NPC killed by Bravo', await killNpc(B));
  await sleep(1500);
  check('npckill: stored as KILLED by Bravo', sql(`SELECT state || ':' || IFNULL(killer,'') FROM pc_loggers WHERE name='Alpha' ORDER BY created DESC LIMIT 1`) === 'KILLED:Bravo');
  check('npckill: killer told', chatHas(B, /killed Alpha's combat logger/, b0));
  const where = new Vec3(0, -60, 8);
  const dropped = groundItems(B, where).length;
  const picked = ['diamond', 'golden_apple', 'iron_chestplate', 'stone_sword'].filter((n) => count(B, n) > 0).length;
  check('npckill: the inventory dropped (on the ground or already picked up by Bravo)', dropped + picked >= 4, `ground stacks ${dropped}, Bravo ${items(B)}`);
  A = await join('Alpha');
  check('npckill: owner told on return', await waitFor(() => chatHas(A, /killed your stand-in/), 4000), A.chatLog.join(' | '));
  check('npckill: owner dies on return', await waitFor(() => A.deaths > 0, 4000));
  await sleep(1500);
  check('npckill: owner has none of the items (no dupe)', count(A, 'diamond') === 0 && count(A, 'golden_apple') === 0 && count(A, 'iron_chestplate') === 0, items(A));
  check('npckill: punishment marked APPLIED', loggerStates('Alpha').slice(-1)[0] === 'APPLIED', loggerStates('Alpha').join(','));
  // Bravo picks up everything: 10 diamonds in total exist, not 20.
  for (const e of groundItems(B, where, 12)) { rcon(`minecraft:tp Bravo ${e.position.x} -60 ${e.position.z}`); await sleep(1200); }
  await sleep(1000);
  // Folia's /clear always reports one match, so the server-side count is only used on Paper.
  const found = RUN_NAME === 'run-folia' ? String(count(B, 'diamond'))
    : (rcon('minecraft:clear Bravo minecraft:diamond 0').match(/(\d+)/) || [])[1] || '0';
  const groundDiamonds = groundItems(B, where, 16).filter((e) => { const it = e.getDroppedItem && e.getDroppedItem(); return it && it.name === 'diamond'; }).length;
  check('npckill: exactly 10 diamonds exist afterwards (all picked up by Bravo)', found === '10' && count(B, 'diamond') === 10 && groundDiamonds === 0,
    `Bravo has ${found} (bot sees ${count(B, 'diamond')}); diamond stacks on the ground ${groundDiamonds}`);
  rcon('minecraft:kill @e[type=minecraft:item]');
}

async function npcexpire() {
  let [A, B] = await loggerKit();
  await quit(A);
  check('npcexpire: NPC stands in', await waitFor(() => !!npcNear(B), 3000));
  check('npcexpire: NPC gone after its 8 seconds', await waitFor(() => !npcNear(B), 12000));
  await sleep(800);
  check('npcexpire: stored as EXPIRED', loggerStates('Alpha').slice(-1)[0] === 'EXPIRED', loggerStates('Alpha').join(','));
  check('npcexpire: nothing dropped', groundItems(B, new Vec3(0, -60, 8)).length === 0);
  A = await join('Alpha'); await sleep(1500);
  check('npcexpire: owner keeps everything and lives', kitIntact(A) && A.deaths === 0, items(A));
}

async function npcreturn() {
  let [A, B] = await loggerKit();
  await quit(A);
  check('npcreturn: NPC stands in', await waitFor(() => !!npcNear(B), 3000));
  await sleep(1000);
  A = await join('Alpha');
  check('npcreturn: owner told they came back in time', await waitFor(() => chatHas(A, /came back in time/), 3000), A.chatLog.join(' | '));
  check('npcreturn: NPC removed', await waitFor(() => !npcNear(B), 3000));
  check('npcreturn: stored as RETURNED', loggerStates('Alpha').slice(-1)[0] === 'RETURNED');
  check('npcreturn: owner keeps everything', kitIntact(A) && A.deaths === 0, items(A));
  check('npcreturn: the saved tag came back', chatHas(A, /still in combat for \d+s/), A.chatLog.join(' | '));
  rcon('combat untag Alpha');
}

async function kick() {
  let [A, B] = await loggerKit();
  const n0 = loggerStates('Alpha').length;
  rcon('minecraft:kick Alpha lab exempt'); await sleep(2000);
  check('kick: a kick with an exempt reason spawns no NPC', !npcNear(B) && loggerStates('Alpha').length === n0);
  A = await join('Alpha');
  check('kick: the tag is restored on return', await waitFor(() => chatHas(A, /still in combat/), 3000));
  await sleep(500);
  rcon('minecraft:kick Alpha'); await sleep(2000);
  delete bots.Alpha;
  check('kick: an ordinary kick is punished (NPC)', !!npcNear(B) && loggerStates('Alpha').length === n0 + 1, loggerStates('Alpha').join(','));
  await waitFor(() => !npcNear(B), 12000);
  A = await join('Alpha'); await sleep(1000);
  rcon('combat untag Alpha');
}

/** Graceful restart with a tagged player online and another one's NPC standing. */
async function restart() {
  const [A] = await ready('Alpha');
  const C = await join('Charlie');
  rcon('minecraft:clear Charlie', 'minecraft:give Charlie minecraft:diamond 5');
  place('Charlie', 3, 3); place('Alpha', 0, 0); await sleep(2500);
  rcon('combat tag Charlie 60'); await sleep(800);
  await quit(C);
  check('restart: Charlie\'s NPC stands before the stop', await waitFor(() => !!npcNear(A), 3000) && loggerStates('Charlie').slice(-1)[0] === 'ALIVE');
  rcon('combat tag Alpha 120'); await sleep(1000);
  for (const b of Object.values(bots)) await quit(b);
  await stopServer();
  check('restart: the NPC ends as EXPIRED when the server stops', loggerStates('Charlie').slice(-1)[0] === 'EXPIRED', loggerStates('Charlie').join(','));
  await startServer();
  const A2 = await join('Alpha');
  check('restart: tag survives a restart', await waitFor(() => chatHas(A2, /still in combat for \d+s/), 3000), A2.chatLog.join(' | '));
  place('Alpha', 0, 0); await sleep(4000);
  check('restart: no NPC left standing after the restart', !npcNear(A2), Object.values(A2.entities).map((e) => e.name).filter((n) => n !== 'slime').join(','));
  if (/Removed a combat-logger NPC left from an earlier run/.test(serverLog())) log('restart: a saved NPC was removed when its chunk loaded');
  const C2 = await join('Charlie'); await sleep(1500);
  check('restart: Charlie keeps the 5 diamonds and lives', count(C2, 'diamond') === 5 && C2.deaths === 0, items(C2));
  await quit(C2);
  rcon('combat untag Alpha');
}

/** Kill -9 while an NPC stands: on restart the owner keeps everything and the stray NPC is removed. */
async function crash1() {
  let [A, B] = await loggerKit();
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  rcon('save-all flush'); await sleep(1500); // put the NPC entity on disk, so the restart has a stray to clean up
  check('crash1: NPC standing and ALIVE when the server is killed', !!npcNear(B) && loggerStates('Alpha').slice(-1)[0] === 'ALIVE');
  for (const b of Object.values(bots)) { b._client.end(); delete bots[b.username]; }
  await crashServer();
  check('crash1: logger still ALIVE on disk after kill -9', loggerStates('Alpha').slice(-1)[0] === 'ALIVE');
  const onDisk = Number(execFileSync('python3', [path.join(__dirname, 'npcs_on_disk.py'), path.join(RUN, 'world')]).toString().trim());
  log('crash1: logger NPCs saved in the world files:', onDisk);
  await startServer();
  check('crash1: startup ends it as EXPIRED', loggerStates('Alpha').slice(-1)[0] === 'EXPIRED', loggerStates('Alpha').join(','));
  B = await join('Bravo'); place('Bravo', 0, 5); await sleep(4000);
  check('crash1: the stray NPC is removed', !npcNear(B), Object.values(B.entities).map((e) => e.name).join(','));
  if (onDisk > 0) check('crash1: the NPC saved on disk was removed when its chunk loaded', /Removed a combat-logger NPC left from an earlier run/.test(serverLog()));
  else log('crash1: the server did not save the NPC before the kill, so there was no leftover entity to remove');
  check('crash1: nothing dropped', groundItems(B, new Vec3(0, -60, 8)).length === 0);
  A = await join('Alpha'); await sleep(1500);
  check('crash1: owner keeps everything and lives', kitIntact(A) && A.deaths === 0, items(A));
  B.pvpReady = false; A.pvpReady = false;
}

/** Kill -9 right after the NPC dies: on restart the owner is still punished, so the items can't exist twice. */
async function crash2() {
  let [A, B] = await loggerKit();
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  check('crash2: NPC killed', await killNpc(B));
  for (const b of Object.values(bots)) { b._client.end(); delete bots[b.username]; }
  await crashServer();
  check('crash2: KILLED is on disk after kill -9', loggerStates('Alpha').slice(-1)[0] === 'KILLED', loggerStates('Alpha').join(','));
  await startServer();
  A = await join('Alpha');
  check('crash2: owner is punished after the crash', await waitFor(() => chatHas(A, /killed your stand-in/), 4000) && await waitFor(() => A.deaths > 0, 4000));
  await sleep(1000);
  check('crash2: owner has none of the items', count(A, 'diamond') === 0 && count(A, 'iron_chestplate') === 0, items(A));
  check('crash2: marked APPLIED', loggerStates('Alpha').slice(-1)[0] === 'APPLIED');
}

/** Start, doctor, stop: for the oldest and newest supported versions. Uses RCON only (no bot can join 26.x). */
async function boot() {
  rcon('combat doctor');
  await waitFor(() => /No problems found|problem\(s\) found/.test(serverLog()), 10000);
  const doctor = serverLog().split('\n').filter((l) => /Doctor:|✖|•|No problems found|problem\(s\) found/.test(l));
  log('doctor:', doctor.map((l) => l.replace(/^\[[^\]]*\]:? ?/, '')).join(' | '));
  check('boot: doctor finds no problems', doctor.some((l) => /No problems found/.test(l)));
  check('boot: NPC type for this version', doctor.some((l) => (MANNEQUIN ? /mannequins standing/ : /husks standing/).test(l)));
  const errors = serverLog().split('\n').filter((l) => /(ERROR|SEVERE|Exception)/.test(l) && /PandaCombat|pandacombat/i.test(l));
  check('boot: no PandaCombat errors in the log', errors.length === 0, errors.slice(0, 3).join(' / '));
}

/** Holds a player's next login in prelogin for some seconds (lab/labdelay). */
const holdLogin = (name, seconds) => fs.writeFileSync(path.join(RUN, 'labdelay.txt'), `${name} ${seconds}\n`);
const releaseLogins = () => fs.rmSync(path.join(RUN, 'labdelay.txt'), { force: true });
const runConfig = path.join(RUN, 'plugins/PandaCombat/config.yml');

/** Review #1: the NPC is killed while its owner is between prelogin and join. The items must exist once. */
async function joinrace() {
  let [A, B] = await loggerKit();
  await hold(B, 'stone_sword');
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  await quit(A);
  check('joinrace: NPC stands in', await waitFor(() => !!npcNear(B), 3000));
  holdLogin('Alpha', 6);
  const joining = join('Alpha');
  await sleep(1500); // Alpha's prelogin has run and is being held
  check('joinrace: NPC killed while the owner is still logging in', await killNpc(B));
  A = await joining;
  releaseLogins();
  check('joinrace: owner punished on join', await waitFor(() => chatHas(A, /killed your stand-in/), 4000) && await waitFor(() => A.deaths > 0, 4000), A.chatLog.join(' | '));
  await sleep(1500);
  const where = new Vec3(0, -60, 8);
  for (const e of groundItems(B, where, 16)) { rcon(`minecraft:tp Bravo ${e.position.x} -60 ${e.position.z}`); await sleep(1200); }
  await sleep(800);
  check('joinrace: exactly 10 diamonds exist (Bravo 10, owner 0)', count(B, 'diamond') === 10 && count(A, 'diamond') === 0,
    `Bravo ${count(B, 'diamond')}, Alpha ${count(A, 'diamond')}`);
  check('joinrace: marked APPLIED', loggerStates('Alpha').slice(-1)[0] === 'APPLIED', loggerStates('Alpha').join(','));
}

/** Review #2: a login abandoned before joining must not use up the saved tag. */
async function tagabort() {
  let [A, B] = await ready('Alpha', 'Bravo');
  rcon('combat tag Alpha 60'); await sleep(800);
  await quit(A);
  holdLogin('Alpha', 5);
  let first = null;
  join('Alpha', (b) => { first = b; }).catch(() => {});
  await sleep(1500);
  first._client.end();
  await sleep(5000);
  releaseLogins();
  A = await join('Alpha');
  check('tagabort: tag still restored after an abandoned login', await waitFor(() => chatHas(A, /still in combat for \d+s/), 3000), A.chatLog.join(' | '));
  rcon('combat untag Alpha');
}

/** Review #3: a nether portal whose exit is in a safe zone is refused while tagged. */
async function portal() {
  const [A] = await ready('Alpha');
  fs.writeFileSync(path.join(RUN, 'plugins/PandaCombat/zones.yml'), fs.readFileSync(path.join(RUN, 'plugins/PandaCombat/zones.yml'), 'utf8')
    + '  netherzone:\n    world: world_nether\n    min: [-128, 0, -128]\n    max: [128, 255, 128]\n');
  rcon('combat reload'); await sleep(1000);
  rcon('minecraft:fill -9 -61 -16 -6 -57 -16 minecraft:obsidian', 'minecraft:fill -8 -60 -16 -7 -58 -16 minecraft:nether_portal[axis=x]');
  const inNether = () => /nether/.test(String(A.game.dimension));
  place('Alpha', -9, -12); await sleep(1500);
  rcon('combat tag Alpha 60'); await sleep(800);
  const a0 = A.chatLog.length;
  let worldChanges = 0;
  const onRespawn = () => { worldChanges++; };
  A.on('respawn', onRespawn);
  rcon('minecraft:tp Alpha -7 -60 -16'); await sleep(7000);
  A.removeListener('respawn', onRespawn);
  if (RUN_NAME === 'run-folia') {
    // Folia fires no PlayerPortalEvent; the zone guard sends the player straight back instead.
    check('portal: tagged player taking a portal into a safe zone is sent back (Folia)', !inNether(), `${A.game.dimension}, world changes ${worldChanges}`);
  } else {
    check('portal: tagged player can\'t take a portal into a safe zone (never left the overworld)', !inNether() && worldChanges === 0, `${A.game.dimension}, world changes ${worldChanges}`);
  }
  check('portal: told why', chatHas(A, /can't enter a safe zone/, a0), A.chatLog.slice(a0).join(' | '));
  rcon('combat untag Alpha', 'minecraft:tp Alpha -9 -60 -12'); await sleep(1500);
  rcon('minecraft:tp Alpha -7 -60 -16');
  check('portal: the same portal works when not tagged', await waitFor(inNether, 10000), A.game.dimension);
  await sleep(2000);
  rcon('minecraft:kill Alpha'); // back to the overworld spawn without /execute (Folia lacks some commands)
  await waitFor(() => !inNether(), 10000); await sleep(1500);
  place('Alpha', 0, -3); await sleep(1500);
  rcon('combat tag Alpha 60'); await sleep(1500);
  const r = rcon('minecraft:execute in minecraft:the_nether run tp Alpha 0 70 0');
  if (/Unknown or incomplete/.test(r)) {
    log('portal: this server has no /execute, so the cross-world push-back is not checked here');
  } else {
    check('portal: tagged player put into a safe zone in another world is moved back out', await waitFor(() => !inNether(), 6000), A.game.dimension);
  }
  rcon('combat untag Alpha'); await sleep(500);
  if (inNether()) { rcon('minecraft:kill Alpha'); await waitFor(() => !inNether(), 10000); }
  rcon('minecraft:fill -9 -61 -16 -6 -57 -16 minecraft:air');
  await sleep(1500);
}

/** Review #4: the NPC must not use a totem copy to survive. */
async function npctotem() {
  let [A, B] = await loggerKit(['minecraft:give Alpha minecraft:totem_of_undying']);
  await hold(A, 'totem_of_undying', 'off-hand');
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  const pops = B.totemPops;
  check('npctotem: NPC killed', await killNpc(B));
  check('npctotem: no totem used by the NPC', B.totemPops === pops, `pops ${B.totemPops - pops}`);
  check('npctotem: stored as KILLED', loggerStates('Alpha').slice(-1)[0] === 'KILLED');
  A = await join('Alpha'); await waitFor(() => A.deaths > 0, 4000); await sleep(1500);
  check('npctotem: owner has no totem afterwards', count(A, 'totem_of_undying') === 0, items(A));
}

/** "Logged in from another location" must neither kick the new session nor end a tag (second review #1). */
async function duplogin() {
  const first = await join('Delta');
  if (!first.pvpReady) { first.chat('/pvp on'); await sleep(500); }
  rcon('combat tag Delta 60'); await sleep(1000);
  let kicked = null;
  const second = await join('Delta');
  second.on('kicked', (r) => { kicked = r; });
  await sleep(3000);
  check('duplogin: the new session stays online', !second._client.ended && !kicked, JSON.stringify(kicked));
  check('duplogin: the old session was replaced', first._client.ended);
  const d0 = second.chatLog.length;
  second.chat('/combat'); await sleep(800);
  check('duplogin: the new session is still tagged', chatHas(second, /You are in combat/, d0), second.chatLog.slice(d0).join(' | '));
  bots.Delta = second;
  rcon('combat untag Delta');
  await quit(second);
}

/** Review #8: if the NPC can't exist (mob fallback in a peaceful world), the logout is punished with a kill. */
async function peaceful() {
  const original = fs.readFileSync(runConfig, 'utf8');
  // A slime is hostile but not a Monster: it must count as a mob that vanishes in peaceful too (second review #10).
  fs.writeFileSync(runConfig, original.replace('entity: auto', 'entity: mob').replace('fallback-mob: husk', 'fallback-mob: slime'));
  rcon('combat reload', 'minecraft:difficulty peaceful'); await sleep(1000);
  let [A, B] = await loggerKit();
  await quit(A);
  await sleep(2000);
  check('peaceful: no NPC', !npcNear(B));
  check('peaceful: the logout is punished by death (drops on the ground)', groundItems(B, new Vec3(0, -60, 8)).length > 0 || count(B, 'diamond') > 0);
  check('peaceful: warned in the console', /\(slime\) can't stay in the peaceful world world; Alpha is killed instead/.test(serverLog()));
  fs.writeFileSync(runConfig, original);
  rcon('minecraft:difficulty easy', 'combat reload', 'minecraft:kill @e[type=minecraft:item]'); await sleep(1000);
  A = await join('Alpha'); await sleep(1500);
  check('peaceful: owner has nothing left', count(A, 'diamond') === 0, items(A));
  // Third review #7: shulkers are hostile but stay in peaceful, so they are allowed as the stand-in there.
  fs.writeFileSync(runConfig, original.replace('entity: auto', 'entity: mob').replace('fallback-mob: husk', 'fallback-mob: shulker'));
  rcon('combat reload', 'minecraft:difficulty peaceful'); await sleep(1000);
  [A, B] = await loggerKit();
  const n0 = loggerStates('Alpha').length;
  await quit(A);
  await sleep(2000);
  check('peaceful: a shulker stand-in is used in peaceful', loggerStates('Alpha').length === n0 + 1 && loggerStates('Alpha').slice(-1)[0] === 'ALIVE'
    && Object.values(B.entities).some((e) => e.name === 'shulker'), loggerStates('Alpha').join(','));
  await waitFor(() => loggerStates('Alpha').slice(-1)[0] !== 'ALIVE', 12000);
  fs.writeFileSync(runConfig, original);
  rcon('minecraft:difficulty easy', 'combat reload');
  A = await join('Alpha'); await sleep(1000);
  check('peaceful: shulker stand-in expired, owner keeps everything', kitIntact(A), items(A));
}

/** WorldGuard region with pvp deny as a safe zone (RUN=run with WG=1). */
async function worldguard() {
  const admin = bots.Admin || await join('Admin');
  rcon('minecraft:op Admin', 'minecraft:gamemode creative Admin');
  const say = async (c) => { admin.chat(c); await sleep(800); };
  rcon('minecraft:tp Admin -20 -60 -20'); await sleep(1000); await say('//pos1');
  rcon('minecraft:setblock -10 -56 -10 minecraft:stone', 'minecraft:tp Admin -9.5 -55 -9.5'); await sleep(1000); await say('//pos2');
  rcon('minecraft:setblock -10 -56 -10 minecraft:air');
  await say('/rg define wgzone'); await say('/rg flag wgzone pvp deny');
  log('worldguard setup:', admin.chatLog.slice(-4).join(' | '));
  const [A, B] = await ready('Alpha', 'Bravo');
  place('Alpha', -24, -15, -90); place('Bravo', -28, -15); await sleep(3000);
  rcon('combat tag Alpha 30'); await sleep(1500);
  const wall = () => { const b = A.blockAt(new Vec3(-20, -59, -15)); return b && b.name; };
  check('worldguard: wall at the region edge', await waitFor(() => wall() === 'red_stained_glass', 3000), wall());
  A.setControlState('forward', true); await sleep(3000); A.setControlState('forward', false); await sleep(500);
  check('worldguard: tagged player can\'t walk into the region', A.entity.position.x < -20, A.entity.position);
  rcon('minecraft:tp Alpha -15 -60 -15'); await sleep(2000);
  check('worldguard: pushed back out when moved inside', A.entity.position.x < -20, A.entity.position);
  rcon('combat untag Alpha'); await sleep(1500);
  check('worldguard: wall gone after the tag', wall() === 'air', wall());
  admin.chatLog = []; await say('/combat doctor'); await sleep(1500);
  check('worldguard: doctor counts the region', chatHas(admin, /WorldGuard: 1 region\(s\) with pvp deny/), admin.chatLog.join(' | '));
}

const dbNow = () => Number(sql(MYSQL ? 'SELECT CAST(UNIX_TIMESTAMP() AS SIGNED) * 1000' : "SELECT CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"));

/** server-name changes need a restart; /combat reload keeps the old one (second review #6). */
async function rename() {
  const original = fs.readFileSync(runConfig, 'utf8');
  fs.writeFileSync(runConfig, original.replace('server-name: lab', 'server-name: renamed'));
  rcon('combat reload'); await sleep(1000);
  check('rename: reload says the new name needs a restart', /server-name changed to 'renamed'.*needs a restart/.test(serverLog()));
  let [A, B] = await loggerKit();
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  check('rename: loggers still use the name the server started with',
    sql("SELECT server FROM pc_loggers WHERE name='Alpha' ORDER BY created DESC LIMIT 1") === 'lab');
  fs.writeFileSync(runConfig, original);
  rcon('combat reload');
  await waitFor(() => !npcNear(B), 12000);
  check('rename: no false takeover logged', !/took over server-name/.test(serverLog()));
  A = await join('Alpha'); await sleep(1000);
}

/** Another server takes the name over: loggers stop until it is back (second review #7). */
async function takeover() {
  // A killed logger is waiting for Alpha before the name is lost.
  let [A, B] = await loggerKit();
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  check('takeover: Alpha\'s logger killed', await killNpc(B));
  sql(`UPDATE pc_server_names SET session='intruder', heartbeat=${dbNow() + 600000} WHERE name='lab'`);
  check('takeover: noticed within a heartbeat', await waitFor(() => /Another server took over server-name 'lab'/.test(serverLog()), 12000));
  // Third review #1: the owner of a killed logger can't slip in with full inventory while the name is elsewhere.
  let refused = null;
  try { const a = await join('Alpha'); await quit(a); } catch (e) { refused = e.message; }
  // Refused at prelogin; older clients see that as a closed connection rather than a kick.
  check('takeover: the owner of a killed logger is held off while another server holds the name',
    refused && /Alpha has a killed combat logger, but another server holds server-name 'lab'; refusing the login/.test(serverLog()), refused);
  // No NPC either: someone else's logout while the name is elsewhere is punished by death.
  const C = await join('Charlie');
  rcon('minecraft:clear Charlie', 'minecraft:give Charlie minecraft:diamond 3');
  place('Charlie', 0, 3); await sleep(2500);
  rcon('combat tag Charlie 30'); await sleep(800);
  const n0 = loggerStates('Charlie').length;
  await quit(C);
  await sleep(2000);
  check('takeover: no NPC while the name is held elsewhere; the player is killed instead',
    !npcNear(B) && loggerStates('Charlie').length === n0 && /another server holds server-name 'lab'. They are killed instead/.test(serverLog()));
  sql("UPDATE pc_server_names SET heartbeat=0 WHERE name='lab'");
  check('takeover: the name comes back once the other holder goes quiet', await waitFor(() => /is this server's again/.test(serverLog()), 12000));
  A = await join('Alpha');
  check('takeover: with the name back, the killed logger is applied', await waitFor(() => chatHas(A, /killed your stand-in/), 4000) && await waitFor(() => A.deaths > 0, 4000));
  await sleep(1500);
  check('takeover: owner has none of the items', count(A, 'diamond') === 0, items(A));
  rcon('minecraft:kill @e[type=minecraft:item]');
}

/**
 * Final review #1: the name is lost while Alpha is between prelogin and join, so the join has to kick them with a
 * killed logger unapplied. On Folia the kick waits a tick and their packets come first: the bot drops its held
 * stack the moment it lands in the world. The 10 diamonds must still exist exactly once.
 */
async function kickrace() {
  let [A, B] = await loggerKit();
  await hold(A, 'diamond');
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  check('kickrace: Alpha\'s logger killed', await killNpc(B));
  const where = new Vec3(0, -60, 8);
  for (const e of groundItems(B, where, 16)) { rcon(`minecraft:tp Bravo ${e.position.x} -60 ${e.position.z}`); await sleep(1200); }
  check('kickrace: Bravo picked up the logger\'s 10 diamonds', await waitFor(() => count(B, 'diamond') === 10, 3000), count(B, 'diamond'));
  rcon('minecraft:tp Bravo 6 -60 8');
  const occurrences = (re) => (serverLog().match(re) || []).length;
  const lost0 = occurrences(/Another server took over server-name 'lab'/g);
  const kicks0 = occurrences(/has a killed combat logger, but another server holds server-name 'lab'; kicking/g);
  const back0 = occurrences(/is this server's again/g);
  holdLogin('Alpha', 10);
  let dropper = null;
  const joining = join('Alpha', (b) => {
    dropper = b;
    b._client.on('login', () => {
      try { b._client.write('player_loaded', {}); } catch (e) { /* older version */ }
      for (let i = 0; i < 400; i++) {
        setTimeout(() => {
          try { b._client.write('block_dig', { status: 3, location: { x: 0, y: 0, z: 0 }, face: 0, sequence: 0 }); } catch (e) { /* gone */ }
        }, i * 2);
      }
      b.on('heldItemChanged', (it) => { b.heldLog = (b.heldLog || []).concat(it ? it.name : 'empty'); });
    });
  }).catch(() => {});
  await sleep(1500); // Alpha's prelogin has passed and is being held
  sql(`UPDATE pc_server_names SET session='intruder', heartbeat=${dbNow() + 600000} WHERE name='lab'`);
  check('kickrace: name lost while Alpha is logging in', await waitFor(() => occurrences(/Another server took over server-name 'lab'/g) > lost0, 9000));
  await joining;
  await waitFor(() => dropper && dropper._client.ended, 15000);
  releaseLogins();
  log('kickrace: held item seen by the kicked client:', JSON.stringify(dropper && dropper.heldLog));
  check('kickrace: Alpha kicked at join', occurrences(/has a killed combat logger, but another server holds server-name 'lab'; kicking/g) > kicks0);
  sql("UPDATE pc_server_names SET heartbeat=0 WHERE name='lab'");
  await waitFor(() => occurrences(/is this server's again/g) > back0, 12000);
  A = await join('Alpha');
  check('kickrace: punished once the name is back', await waitFor(() => chatHas(A, /killed your stand-in/), 4000) && await waitFor(() => A.deaths > 0, 4000));
  await sleep(1500);
  for (const e of groundItems(B, where, 20)) { rcon(`minecraft:tp Bravo ${e.position.x} -60 ${e.position.z}`); await sleep(1200); }
  await sleep(800);
  check('kickrace: exactly 10 diamonds exist (Bravo 10, Alpha 0, none dropped while being kicked)', count(B, 'diamond') === 10 && count(A, 'diamond') === 0,
    `Bravo ${count(B, 'diamond')}, Alpha ${count(A, 'diamond')}`);
  rcon('minecraft:kill @e[type=minecraft:item]');
}

/**
 * Final review #2/#3 (Folia): a player PandaCombat is kicking stays in its pending state (LabDelay cancels the kick
 * here, as any plugin could). They must not move items: not onto an armor stand, not by dropping, and they take no
 * damage. When they finally leave, no combat-log punishment runs; the killed logger applies on their next join.
 */
async function pending() {
  if (RUN_NAME !== 'run-folia') { log('pending: Folia only (Paper kicks at once, so there is no pending state)'); return; }
  let [A, B] = await loggerKit(['minecraft:give Alpha minecraft:golden_helmet']);
  await hold(A, 'golden_helmet');
  rcon('minecraft:give Bravo minecraft:netherite_sword[enchantments={sharpness:5}]');
  await hold(B, 'netherite_sword');
  await quit(A);
  await waitFor(() => !!npcNear(B), 3000);
  check('pending: Alpha\'s logger killed', await killNpc(B));
  const where = new Vec3(0, -60, 8);
  for (const e of groundItems(B, where, 16)) { rcon(`minecraft:tp Bravo ${e.position.x} -60 ${e.position.z}`); await sleep(1200); }
  await waitFor(() => count(B, 'diamond') === 10, 3000);
  rcon('minecraft:tp Bravo 4 -60 2');
  const occurrences = (re) => (serverLog().match(re) || []).length;
  const lost0 = occurrences(/Another server took over server-name 'lab'/g);
  const back0 = occurrences(/is this server's again/g);
  fs.writeFileSync(path.join(RUN, 'labnokick.txt'), 'Alpha\n');
  holdLogin('Alpha', 10);
  const joining = join('Alpha');
  await sleep(1500);
  sql(`UPDATE pc_server_names SET session='intruder', heartbeat=${dbNow() + 600000} WHERE name='lab'`);
  await waitFor(() => occurrences(/Another server took over server-name 'lab'/g) > lost0, 9000);
  A = await joining;
  releaseLogins();
  await sleep(1500);
  check('pending: Alpha is in the world, kick cancelled', !A._client.ended && /Cancelled the kick of Alpha/.test(serverLog()));
  const at = A.entity.position;
  rcon(`minecraft:summon minecraft:armor_stand ${at.x.toFixed(1)} -60 ${(at.z + 2).toFixed(1)}`);
  const stand = await (async () => { await waitFor(() => Object.values(A.entities).some((e) => e.name === 'armor_stand'), 4000); return Object.values(A.entities).find((e) => e.name === 'armor_stand'); })();
  await hold(A, 'golden_helmet');
  await A.lookAt(stand.position.offset(0, 1.6, 0), true);
  try { await A.activateEntityAt(stand, stand.position.offset(0, 1.7, 0)); } catch (e) { log('activateEntityAt:', e.message); }
  try { await A.activateEntity(stand); } catch (e) { log('activateEntity:', e.message); }
  await sleep(1500);
  const standGear = Object.values(B.entities).find((e) => e.name === 'armor_stand');
  const worn = standGear ? (standGear.equipment || []).filter(Boolean).map((i) => i.name) : ['?'];
  check('pending: no item goes onto an armor stand', worn.length === 0 && count(A, 'golden_helmet') === 1, `stand ${worn.join(',')}; Alpha ${items(A)}`);
  A._client.write('block_dig', { status: 3, location: { x: 0, y: 0, z: 0 }, face: 0, sequence: 0 });
  await sleep(1000);
  check('pending: dropping does nothing', count(A, 'golden_helmet') === 1, items(A));
  const h0 = A.health;
  rcon('minecraft:damage Alpha 4 minecraft:generic'); await sleep(1000);
  check('pending: no damage of any cause', A.health === h0, `${h0} -> ${A.health}`);
  // Let the kick through and give the name back.
  fs.rmSync(path.join(RUN, 'labnokick.txt'), { force: true });
  sql("UPDATE pc_server_names SET heartbeat=0 WHERE name='lab'");
  await waitFor(() => occurrences(/is this server's again/g) > back0, 12000);
  const n0 = loggerStates('Alpha').length;
  rcon('minecraft:kick Alpha'); await sleep(2000);
  delete bots.Alpha;
  check('pending: leaving while being kicked is not combat logging (no new NPC)', loggerStates('Alpha').length === n0 && !npcNear(B));
  A = await join('Alpha');
  check('pending: the killed logger applies on the next join', await waitFor(() => chatHas(A, /killed your stand-in/), 4000) && await waitFor(() => A.deaths > 0, 4000));
  await sleep(1500);
  for (const e of groundItems(B, where, 20)) { rcon(`minecraft:tp Bravo ${e.position.x} -60 ${e.position.z}`); await sleep(1200); }
  check('pending: exactly 10 diamonds and no helmet copy', count(B, 'diamond') === 10 && count(A, 'diamond') === 0 && count(A, 'golden_helmet') === 0,
    `Bravo ${count(B, 'diamond')} diamonds, ${count(B, 'golden_helmet')} helmets; Alpha ${items(A)}`);
  rcon('minecraft:kill @e[type=minecraft:item]', 'minecraft:kill @e[type=minecraft:armor_stand]');
}

/** A crash that loses instance-id: the restart waits for the old claim to go stale instead of refusing (second review #8). */
async function claimretry() {
  for (const b of Object.values(bots)) { b._client.end(); delete bots[b.username]; }
  await crashServer();
  fs.rmSync(path.join(RUN, 'plugins/PandaCombat/instance-id'), { force: true });
  const t0 = Date.now();
  await startServer();
  if (MYSQL) {
    check('claimretry: the restart waited for the old claim instead of turning itself off',
      /waiting up to \d+ seconds/.test(serverLog()) && !/turning itself off/.test(serverLog()));
  } else {
    // Third review #7: an SQLite file belongs to this folder, so the restart takes its name back at once.
    check('claimretry: on SQLite the restart takes its name back without waiting',
      !/waiting up to/.test(serverLog()) && !/turning itself off/.test(serverLog()), `${Math.round((Date.now() - t0) / 1000)}s`);
  }
}

/** A copy of the server folder on the same database must not run as the same server (second review #2). */
async function clone() {
  if (!MYSQL) { log('clone: needs MYSQL=1 (a copied folder on SQLite has its own database file)'); return; }
  const CL = path.join(__dirname, RUN_NAME + '-clone');
  fs.rmSync(CL, { recursive: true, force: true });
  fs.mkdirSync(path.join(CL, 'plugins'), { recursive: true });
  for (const d of ['libraries', 'cache', 'versions']) if (fs.existsSync(path.join(RUN, d))) fs.symlinkSync(path.join(RUN, d), path.join(CL, d));
  fs.symlinkSync(path.join(RUN, 'pandacombat-server.jar'), path.join(CL, 'pandacombat-server.jar'));
  fs.writeFileSync(path.join(CL, 'eula.txt'), 'eula=true\n');
  fs.writeFileSync(path.join(CL, 'server.properties'), fs.readFileSync(path.join(RUN, 'server.properties'), 'utf8')
    .replace('server-port=25571', 'server-port=25581').replace('rcon.port=25671', 'rcon.port=25681'));
  fs.copyFileSync(path.join(RUN, 'plugins/PandaCombat.jar'), path.join(CL, 'plugins/PandaCombat.jar'));
  // A copy of the plugin folder: same database settings, server-name and instance-id.
  fs.cpSync(path.join(RUN, 'plugins/PandaCombat'), path.join(CL, 'plugins/PandaCombat'), { recursive: true });
  const java = path.join(execFileSync('brew', ['--prefix', 'openjdk@25']).toString().trim(), 'bin/java');
  const out = fs.openSync(path.join(CL, 'latest-run.log'), 'w');
  const child = require('child_process').spawn(java, ['-Xms512M', '-Xmx1G', '-jar', 'pandacombat-server.jar', '--nogui'], { cwd: CL, stdio: ['ignore', out, out], detached: true });
  const cloneLog = () => fs.readFileSync(path.join(CL, 'latest-run.log'), 'utf8');
  await waitFor(() => /turning itself off|PandaCombat \S+ ready on/.test(cloneLog()), 180000, 1000);
  check('clone: the copied server refuses the name', /started from a copy of this server folder.*turning itself off/.test(cloneLog()),
    (cloneLog().match(/.*PandaCombat.*(ready on|turning itself off).*/) || [''])[0]);
  check('clone: the original keeps its name', !/took over server-name/.test(serverLog()));
  process.kill(child.pid, 'SIGKILL');
  fs.rmSync(CL, { recursive: true, force: true });
}

const steps = { setup, tag, blocker, items: items_, effects, protection, toggle, stats, display, zone, explosions,
  npckill, npcexpire, npcreturn, kick, restart, crash1, crash2, boot, joinrace, tagabort, portal, npctotem, duplogin, peaceful, worldguard, rename, takeover, claimretry, clone, kickrace, pending };
const ALL = ['setup', 'tag', 'blocker', 'items', 'effects', 'protection', 'toggle', 'stats', 'display', 'zone', 'explosions',
  'npckill', 'npcexpire', 'npcreturn', 'kick', 'joinrace', 'tagabort', 'npctotem', 'duplogin', 'peaceful', 'portal', 'rename', 'takeover', 'kickrace', 'pending', 'restart', 'crash1', 'crash2', 'claimretry'];

(async () => {
  const which = process.argv[2] || 'all';
  const list = which === 'all' ? ALL : which.split(',');
  if (fs.existsSync(path.join(RUN, 'world')) && process.env.KEEP_WORLD !== '1') {
    for (const d of ['world', 'world_nether', 'world_the_end', 'plugins/PandaCombat/data.db', 'plugins/PandaCombat/data.db-wal',
      'plugins/PandaCombat/data.db-shm', 'plugins/PandaCombat/zones.yml']) {
      fs.rmSync(path.join(RUN, d), { recursive: true, force: true });
    }
  }
  if (MYSQL) sql('DROP TABLE IF EXISTS pc_players, pc_tags, pc_loggers, pc_server_names');
  await startServer();
  for (const s of list) {
    log('=== ' + s);
    try { await steps[s](); } catch (e) { check(s + ' threw', false, e.stack); }
  }
  if (process.env.NOSTOP === '1') { log('NOSTOP: leaving the server and bots running'); return; }
  for (const b of Object.values(bots)) await quit(b);
  await stopServer();
  collectErrors();
  check('server log: no PandaCombat errors', logErrors.length === 0, logErrors.slice(0, 5).join(' / '));
  const failed = results.filter((r) => !r.ok);
  log(`${results.length - failed.length}/${results.length} passed on ${RUN_NAME}`);
  process.exit(failed.length ? 1 : 0);
})();
