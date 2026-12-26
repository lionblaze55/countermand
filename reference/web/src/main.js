// The app itself: main loop, controls, heads-up display and menus.
import { T, UP, upById, SPECIALS, ORBITAL, STRUCTURES, VEHICLES, VEHICLE_NEEDS, COLORS, ACTION, TPS, SIEGE_TURN, VERSION } from './data.js';
import { MAPS, buildMap, mapById, mapSeats, TILE } from './maps.js';
import { Sim, newState } from './sim.js';
import { aiOrders, BONUS } from './ai.js';
import { Renderer, C } from './render.js';
import { S, wx, fow } from './world.js';
import { ROW, planeX, planeY, dist, disc, line } from './hex.js';
import { Game } from './game.js';
import { CodeRoom, LanHost, LanGuest, makeCode, cleanCode, myId, native, scanLan, relays, LAN_PORT } from './net.js';
import { initAudio, setVolume, sfx, setHeat, suspend } from './audio.js';

const $ = id => document.getElementById(id);
const esc = s => String(s).replace(/[&<>"]/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const hex = i => '#' + COLORS[i].hex.toString(16).padStart(6, '0');
const store = { get(k, d) { try { const v = localStorage.getItem('cm_' + k); return v === null ? d : JSON.parse(v); } catch { return d; } }, set(k, v) { try { localStorage.setItem('cm_' + k, JSON.stringify(v)); } catch { /* storage may be off */ } }, del(k) { try { localStorage.removeItem('cm_' + k); } catch { /* ignore */ } } };
const touch = matchMedia('(pointer: coarse)').matches;
const opt = { quality: touch ? 1 : 2, sfx: 0.8, music: 0.5, shake: true, bars: false, map: false, haptic: true, auto: true, name: '', ...store.get('opt', {}) };
if (!opt.name) opt.name = 'Commander';
const saveOpt = () => store.set('opt', opt);

// mode: which of the three buttons is on (build, up, sp). menuOf: what the list on the right is about.
let R, game = null, demo = null, draft = blank(), sel = new Set(), groups = [[], [], []], mode = null, menuOf = null, aiming = null, boxMode = false, held = null, pingMode = false;
let ticks = 0, acc = 0, tail = 0, focus = null, tut = null, hover = null, plans = new Map(), allied = {}, pings = [], replay = null, thumbs = {}, shownSiege = false, history = [], saved = '', drag = null, speed = 1;
function blank() { return { ups: [], builds: [], units: {} }; }

// ------------------------------------------------------------------ helpers
const sim = () => (replay || game || demo)?.sim;
const my = e => game && e.o === game.me;
const planning = () => game && game.phase === 'plan' && !replay;
const spent = () => { const s = game.sim; let v = 0; for (const [id, u] of draft.ups) v += upById(s.byId.get(id).t, u).cost; for (const b of draft.builds) v += T[b[0]].cost; for (const [id, u] of Object.entries(draft.units)) { if (Array.isArray(u.sp)) v += s.orbitalCost(withUps(s.byId.get(+id))); if (u.make) v += T[u.make].cost; } return v; };
const energy = () => game.sim.s.players[game.me].energy - spent();
const upsOf = id => draft.ups.filter(u => u[0] === id).map(u => u[1]);
const withUps = e => ({ ...e, _s: null, up: [...e.up, ...upsOf(e.id)] });
const taken = () => new Set(draft.builds.map(([, x, y]) => game.sim.key(x, y)));
const units = () => [...sel].map(i => game?.sim.byId.get(i)).filter(e => e && my(e));
const movers = () => units().filter(e => T[e.t].speed);
const P = (x, y) => [planeX(x, y), planeY(y)];
const see = (x, y) => { const s = sim(); if (demo && !game || replay || game?.out) return true; const v = s.vis[game.team]; return x >= 0 && y >= 0 && x < s.w && y < s.h && !!v[y * s.w + x]; };
const all = () => demo && !game || replay || game.out;
const visible = e => all() || game.sim.shown(game.team, e);
const armOrders = () => Object.values(draft.units).filter(u => u.make && T[u.make].arm).length;
function note(t, k) { const d = document.createElement('div'); d.textContent = t; if (k) d.style.setProperty('--k', k); $('toast').append(d); while ($('toast').children.length > 3) $('toast').firstChild.remove(); setTimeout(() => d.remove(), 3600); }
function deny(t) { sfx('deny'); buzz([12, 50, 12]); note(t, 'var(--bad)'); }
/** A short tap in the hand, on devices that have a motor. */
function buzz(ms) { if (opt.haptic) try { navigator.vibrate?.(ms); } catch { /* not allowed here */ } }
const APP_VERSION = '2.0.0';
function sound(name, x, z) { const r = R.rig, dx = (x - r.x) * Math.cos(r.yaw) - (z - r.z) * Math.sin(r.yaw), d = Math.hypot(x - r.x, z - r.z); if (demo && !game) return; sfx(name, dx / (r.dist * 0.7), Math.max(0, 1 - d / (r.dist * 1.5 + 14)) * Math.min(1, 26 / r.dist + 0.25)); }

// ------------------------------------------------------------------ main loop
let prev = performance.now(), hudT = 0;
function loop(now) {
  requestAnimationFrame(loop);
  const raw = Math.min(0.5, (now - prev) / 1000), dt = Math.min(0.05, raw); prev = now;
  frame(dt, raw);
}
function frame(dt, raw = dt) {
  const s = sim(); if (!s) return;
  const running = replay || (demo && !game) || game.phase === 'run' || tail > 0;
  if (replay) advance(replay, dt); else if (demo && !game) demoStep(dt); else if (game.phase === 'run') advance(game, dt);
  const s2 = sim(); if (!s2) return;
  const a = running && ticks < s2.ticks && s2.s.over === null ? Math.min(1, acc * TPS) : 1;
  keysPan(dt); edgePan(dt); R.updateCam(dt);
  const team = game && !replay ? game.team : 0, open = all();
  R.cfg = s2.s.cfg;
  R.world.updateFog(open ? null : s2.vis[team], dt);
  R.units(s2, a, dt, team, open);
  if (running) R.projectiles(s2, a, see); else for (const f of s2.s.fires) R.blaze(f, see(f.x, f.y));
  if (game && !replay) overlays(s2, dt);
  R.effects(dt);
  if (game) R.healthBars(s2, team, sel, opt.bars);
  R.frame(dt); R.adapt(raw);
  if (opt.auto && R.bad > 5 && opt.quality > 0 && !window.__still) { opt.quality--; saveOpt(); remake(); note('Graphics lowered to keep things smooth. Settings can change it back'); }
  if (game) clock();
  if (game && (hudT += dt) > 0.12) { hudT = 0; tickHud(); }
}
/** Runs simulation steps at a steady rate and passes what happened to graphics and sound. */
function advance(g, dt) {
  const s = g.sim;
  if (tail > 0) { tail -= dt; if (tail <= 0) { tail = 0; g.finish(); } return; }
  acc += dt * speed;
  while (acc >= 1 / TPS && tail === 0) {
    acc -= 1 / TPS;
    for (const e of s.s.ents) { e._px = s.posX(e); e._py = s.posY(e); }
    const ev = s.step(); ticks++;
    R.events(ev, s, see, sound); if (g === game) news(ev);
    if (s.s.over !== null) { tail = 3.2; acc = 0; } else if (ticks >= s.ticks) { tail = 0.45; acc = 0; }
  }
}
function startRun(s) { ticks = 0; acc = 0; tail = 0; for (const e of s.s.ents) { e._px = s.posX(e); e._py = s.posY(e); } R.events(s.ev, s, see, sound); s.ev = []; }

// a computer battle plays behind the main menu
function startDemo() {
  game = null; replay = null; const m = MAPS[Math.floor(Math.random() * 3)];
  const st = newState({ map: m.id, seed: 1 + Math.floor(Math.random() * 1e9), players: [0, 1].map(i => ({ name: '', kind: 'ai', team: i, color: i, seat: i })) });
  demo = { sim: new Sim(st), mem: [{}, {}] };
  for (let t = 0; t < 7; t++) { demo.sim.begin({ 0: aiOrders(demo.sim, 0, 'normal', demo.mem[0]), 1: aiOrders(demo.sim, 1, 'normal', demo.mem[1]) }); for (let i = 0; i < demo.sim.ticks; i++) demo.sim.step(); demo.sim.end(); }
  ticks = demo.sim.ticks; acc = 0; tail = 0; R.load(demo.sim); R.look(m.w / 2 - 0.5, m.h / 2 - 0.5, 30); R.jump(); setHeat(0.15);
}
function demoStep(dt) {
  const s = demo.sim; acc += dt;
  R.rig.ty = Math.sin(R.time * 0.05) * 0.6;
  // follow the fighting, shifted so the menu doesn't cover it
  const e = s.s.ents.filter(q => T[q.t].speed), f = e.filter(q => q.rev > 0), l = f.length ? f : e; if (l.length) { const k = 1 - Math.exp(-dt * 0.35), off = innerWidth > 760 ? 6 : 0; R.rig.tx += (wx(l.reduce((v, q) => v + s.posX(q), 0) / l.length) - off - R.rig.tx) * k; R.rig.tz += (wx(l.reduce((v, q) => v + s.posY(q), 0) / l.length) - R.rig.tz) * k; }
  while (acc >= 1 / TPS) {
    acc -= 1 / TPS;
    if (ticks >= s.ticks || s.s.over !== null) { if (s.s.over !== null || s.s.turn > 45) return startDemo(); s.end(); for (const p of s.s.players) p.energy += 60; s.begin({ 0: aiOrders(s, 0, 'normal', demo.mem[0]), 1: aiOrders(s, 1, 'normal', demo.mem[1]) }); R.events(s.ev, s, see, sound); ticks = 0; }
    for (const q of s.s.ents) { q._px = s.posX(q); q._py = s.posY(q); }
    R.events(s.step(), s, see, sound); ticks++;
  }
}

/** Short messages about things that matter to this player. */
let lastWarn = 0;
function news(ev) {
  const s = game.sim, now = performance.now(), warn = (t, x, y) => { if (now - lastWarn < 1500) return; lastWarn = now; sfx('alarm'); note(t, 'var(--bad)'); pings.push({ x, y, t: 3 }); };
  for (const q of ev) {
    if (q.k === 'capture' && q.o === game.me) note('Power station captured', 'var(--en)');
    if (q.k === 'capping' && q.o === game.me) warn('Power station under attack', q.x, q.y);
    if (q.k === 'dmg' && !game.hqWarn) { const e = s.byId.get(q.id); if (e && e.t === 'hq' && my(e)) { game.hqWarn = true; warn('Your HQ is under attack', ...P(e.x, e.y)); } }
    if (q.k === 'lost' && q.o === game.me) { note('Orbital strike lost: the drone was destroyed'); sfx('lost'); }
    if (q.k === 'paint' && see(q.tx, q.ty)) sfx('alarm');
    if (q.k === 'out') note(`${s.s.cfg.players[q.o].name} is out`, hex(s.s.cfg.players[q.o].color));
  }
}

// ------------------------------------------------------------------ planning overlays
const COL = i => R.colors[game.sim.s.cfg.players[i].color];
const RED = C(1, 0.28, 0.2), GRN = C(0.35, 1, 0.6), WHT = C(0.9, 0.96, 1), AMB = C(1, 0.76, 0.29), SKY = C(0.55, 0.85, 1);
/** The route a unit will take and how far it gets this turn. Worked out once per order. For a factory: the rally path. */
function planOf(e, o, pid) {
  const s = game.sim, p = o && o.p !== undefined ? o.p : o && (o.t !== undefined || o.g) ? [] : e.path, tg = o && o.t !== undefined ? o.t : o && o.p ? 0 : e.tgt, g = o ? o.g : e.g;
  const extra = pid === game.me ? upsOf(e.id) : [], key = JSON.stringify([s.s.turn, p, tg, g, extra, o?.sp ? 1 : 0, o?.make]), c = plans.get(e.id); if (c && c.key === key) return c;
  const out = { key, pts: [[e.x, e.y]], stops: [], reach: 0, tg, g }; plans.set(e.id, out);
  const fac = e.t === 'factory'; if (!T[e.t].speed && !fac) return out;
  const q = fac ? { ...e, t: o?.make || 'tank', up: [], _s: null } : withUps(e), st = s.stats(q), w = st.w, go = (x, y, r) => { for (const k of s.route(q, x, y, r, false)) out.pts.push([k % s.w, Math.floor(k / s.w)]); const z = out.pts[out.pts.length - 1]; q.x = z[0]; q.y = z[1]; };
  if (fac) { const x = s.exit(e, q.t, p[0]); if (x) { out.exit = x; out.pts.push(x); [q.x, q.y] = x; } }
  const t = tg && s.byId.get(tg);
  if (t) { go(t.x, t.y, 1); if (w && s.teamOf(t) !== s.teamOf(e)) { const i = out.pts.findIndex(([x, y]) => s.inReach({ ...q, x, y }, w, t)); if (i >= 0) out.pts.length = i + 1; } }
  else for (const [x, y] of p) { go(x, y, 0); out.stops.push(out.pts.length - 1); }
  let left = st.speed * s.ticks / (ACTION * TPS) * (e.t === 'hover' && o?.sp ? 1.7 : 1) + 0.5 + (fac ? 1 : 0); for (let i = 1; i < out.pts.length; i++) { const d = dist(...out.pts[i], ...out.pts[i - 1]) > 1 ? 0 : 1; if (d > left) break; left -= d; out.reach = i; } // halfway into a tile counts
  if (fac && !o?.make) out.reach = 0;
  return out;
}
function drawPlan(e, pl, col, al, on) {
  const p = pl.pts.map(q => P(...q)), reach = pl.reach;
  for (let i = 1; i < p.length; i++) { const in1 = i <= reach, far = dist(...pl.pts[i], ...pl.pts[i - 1]) > 1; if (far) continue; R.line(p[i - 1], p[i], in1 ? 0.3 : 0.17, col, al * (in1 ? 0.95 : 0.7), !in1); if (in1) R.line(p[i - 1], p[i], 0.1, WHT, al * 0.8); }
  if (p.length > 1) { const a = p[reach], z = p[p.length - 1]; if (reach) R.circle(a[0], a[1], 0.3, 0.12, col, al); if (reach < p.length - 1) R.circle(z[0], z[1], 0.2, 0.1, col, al * 0.8); }
  if (on) for (const i of pl.stops) R.circle(p[i][0], p[i][1], 0.24, 0.09, WHT, 0.9, 0.25); // these can be dragged
  const t = pl.tg && game.sim.byId.get(pl.tg), v = t && R.views.get(t.id);
  if (v && visible(t)) { const own = game.sim.teamOf(t) === game.sim.teamOf(e), c = own ? GRN : RED; R.reticle(v.x, v.y + 0.15, v.z, t.t === 'hq' ? 1.7 : 1.15, c, al); if (on) R.line(p[reach], P(t.x, t.y), 0.07, c, al * 0.6, true); }
  if (pl.g) { const g = P(...pl.g); R.reticle(wx(g[0]), 0.15, wx(g[1]), 1.2, RED, al); R.line(P(e.x, e.y), g, 0.07, RED, al * 0.6, true); }
}
const ringOf = e => { const v = R.views.get(e.id); return v && [v.x / S - 0.5, v.z / S - 0.5]; };
const showReach = (x, y, st) => { if (st.w) R.reach(x, y, st.w.range, st.w.min || 0, RED, 0.6, 0.04); if (st.w2) R.reach(x, y, st.w2.range, 0, AMB, 0.6); if (st.healR) R.reach(x, y, st.healR, 0, GRN, 0.7, 0.05); };
/** Units the Upgrade or Special button can be used on. */
const canUp = e => my(e) && UP[e.t]?.some(u => game.sim.canUpgrade(e, u.id, upsOf(e.id)));
const canSp = e => my(e) && !!SPECIALS[e.t] && game.sim.specialReady(e, upsOf(e.id));
const freePads = () => { const s = game.sim, tk = taken(), l = []; for (const k of Object.keys(s.map.zone)) { const x = k % s.w, y = Math.floor(k / s.w); if (s.canPlace(game.me, 'laser', x, y, tk)) l.push([x, y]); } return l; };
function overlays(s, dt) {
  const plan = planning() || game.phase === 'wait', me = game.me; fow.uGrid.value += ((plan ? 1 : 0.35) - fow.uGrid.value) * 0.12;
  for (const e of s.s.ents) if (sel.has(e.id) && visible(e)) { const q = ringOf(e); if (q) R.circle(q[0], q[1], T[e.t].cls === 's' ? 0.6 : 0.46, 0.1, my(e) ? WHT : R.col(e.o), 0.95); }
  if (plan) {
    const pulse = 0.4 + 0.14 * Math.sin(R.time * 5);
    for (const e of s.s.ents) {
      if (my(e)) drawPlan(e, planOf(e, draft.units[e.id], me), COL(me), sel.has(e.id) ? 1 : 0.55, sel.has(e.id));
      else if (allied[e.o]) drawPlan(e, planOf(e, allied[e.o].units[e.id], e.o), COL(e.o), 0.35, false);
    }
    for (const [o, d] of Object.entries(allied)) for (const [t, x, y] of d.builds || []) R.ghost(t, x, y, +o);
    for (const [t, x, y] of draft.builds) R.ghost(t, x, y, me);
    for (const [id, u] of Object.entries(draft.units)) { if (Array.isArray(u.sp)) R.strike(u.sp[0], u.sp[1], COL(me), 0.1); const f = u.make && s.byId.get(+id), pl = f && planOf(f, u, me); if (pl?.exit) R.ghost(u.make, ...pl.exit, me); }
    const u = units(); if (u.length < 5 && !drag) for (const e of u) { const st = s.stats(withUps(e)), pl = planOf(e, draft.units[e.id], me); showReach(...pl.pts[T[e.t].speed ? pl.reach : 0], st); if (e.t === 'drone' && (aiming?.id === e.id)) R.reach(e.x, e.y, ORBITAL.range, 0, SKY, 0.8); }
    if (mode === 'build') { for (const [x, y] of freePads()) R.tile(x, y, GRN, pulse, 0.86); for (const e of s.s.ents) if (my(e) && e.t === 'factory') mark(e, pulse); }
    if (mode === 'up' || mode === 'sp') for (const e of s.s.ents) if ((mode === 'up' ? canUp : canSp)(e)) mark(e, pulse);
    if (menuOf?.k === 'pad') { R.tile(menuOf.x, menuOf.y, WHT, 0.3 + pulse * 0.6, 0.94); if (menuOf.peek) showReach(menuOf.x, menuOf.y, s.stats({ t: menuOf.peek, up: [] })); }
    if (aiming) { const e = s.byId.get(aiming.id); if (e) { R.reach(e.x, e.y, aiming.r, aiming.min || 0, AMB, 0.9, 0.05); if (hover) { if (aiming.k === 'sp') R.strike(hover[0], hover[1], COL(me), 0.2); else R.reach(hover[0], hover[1], s.stats(e).w.area || 0, 0, RED, 0.9, 0.2); } } }
    if (drag) { // the line being drawn right now
      drag.t += dt; if (drag.over && drag.t > 0.8) { drag.t = 0; drag.tile = !drag.tile; sfx('click'); buzz(6); tip(); } // holding still over a unit switches between it and its tile
      const l = drag.pts.map(q => P(...q)); for (let i = 1; i < l.length; i++) R.line(l[i - 1], l[i], 0.22, WHT, 0.85); const z = l[l.length - 1], t = !drag.tile && drag.over && s.byId.get(drag.over);
      if (t) { const c = s.teamOf(t) === game.team ? GRN : RED, v = R.views.get(t.id); R.reticle(v.x, v.y + 0.15, v.z, t.t === 'hq' ? 1.7 : 1.15, c, 1); } else R.tile(...drag.pts[drag.pts.length - 1], WHT, 0.4, 0.9);
      const e = s.byId.get(drag.id); if (z && e && T[e.t].speed) showReach(...drag.pts[drag.pts.length - 1], s.stats(withUps(e)));
    }
  }
  for (const p of pings) { p.t -= dt; const k = (3 - p.t) % 1; R.circle(p.x, p.y, 0.3 + k * 1.6, 0.14, AMB, 1 - k); } pings = pings.filter(p => p.t > 0);
}
function mark(e, a) { R.tile(e.x, e.y, GRN, a, 0.98); const q = ringOf(e); if (q) R.circle(q[0], q[1], 0.62, 0.1, GRN, a * 1.6); }

// ------------------------------------------------------------------ orders
const orderOf = e => draft.units[e.id] || (draft.units[e.id] = {});
let shareT = 0;
/** After any change to the plan: remember it for Undo, show it to allies and refresh the display. */
function changed() {
  for (const [id, u] of Object.entries(draft.units)) if (!Object.keys(u).length) delete draft.units[id];
  const now = JSON.stringify(draft); if (now !== saved) { history.push(saved || JSON.stringify(blank())); saved = now; }
  redraw();
}
function redraw() { clearTimeout(shareT); if (game.room) shareT = setTimeout(() => game.share({ k: 'plan', d: { units: draft.units, builds: draft.builds } }), 500); hudSel(); hudList(); hudButtons(); tickHud(); }
function undo() { if (!planning()) return; if (aiming) { aiming = null; hint(); return redraw(); } if (!history.length) return deny('Nothing to undo'); saved = history.pop(); draft = JSON.parse(saved); sfx('click'); redraw(); }
const standable = (x, y, air) => { const s = game.sim; if (!s.inside(x, y)) return false; const k = s.key(x, y); return s.walk(k, air) && s.gnd[k] !== -1 && !(!air && s.gnd[k] > 0 && T[s.byId.get(s.gnd[k])?.t]?.cls === 's'); };
/** Sends the selection somewhere. `via`: points to pass on the way. A group spreads out instead of queueing for one tile. */
function orderMove(x, y, add, via = [], who) {
  const s = game.sim, list = who || movers(), fac = who ? [] : units().filter(e => e.t === 'factory'); if (!s.inside(x, y) || !(list.length + fac.length)) return;
  if (list.length && !list.some(e => T[e.t].cls === 'a') && [TILE.ROCK, TILE.WATER].includes(s.tile(x, y))) return deny(s.tile(x, y) === TILE.ROCK ? 'The cliff is in the way' : 'Only flyers and hover tanks cross that');
  const used = new Set(), spots = disc(x, y, 5).sort((a, b) => dist(...a, x, y) - dist(...b, x, y));
  for (const e of list.slice().sort((a, b) => dist(a.x, a.y, x, y) - dist(b.x, b.y, x, y))) {
    const air = T[e.t].cls === 'a', p = spots.find(([a, b]) => standable(a, b, air) && !used.has(air + ',' + a + ',' + b)); if (!p) continue; used.add(air + ',' + p);
    const o = orderOf(e), old = add ? (o.p || (o.t === undefined && !o.g ? e.path : [])) : []; o.p = [...old, ...via, p].slice(-24); delete o.t; delete o.g;
  }
  for (const f of fac) { const o = orderOf(f); o.p = [...(add ? o.p || f.path : []), ...via, [x, y]].slice(-24); }
  const q = P(x, y); sfx('order'); buzz(8); R.rings.push({ x: wx(q[0]), y: 0.2, z: wx(q[1]), r: 1.1, to: 0.3, life: 0.3, max: 0.3, col: WHT }); changed();
}
function orderTarget(t, who = units()) {
  const s = game.sim, own = s.teamOf(t) === game.team; let n = 0;
  for (const e of who) { if (e === t) continue; if (own) { if (!T[e.t].speed || !T[t.t].speed) continue; } else { const { w, w2 } = s.stats(withUps(e)); if (!(w && s.canHit(w, t)) && !(w2 && s.canHit(w2, t))) continue; } const o = orderOf(e); delete o.p; delete o.g; o.t = t.id; n++; }
  if (!n) return deny(own ? 'Only moving units can be followed' : 'Nothing selected can hit that'); sfx(own ? 'order' : 'attack'); buzz(own ? 8 : 14); changed();
}
function stopSel() { for (const e of units()) { const o = orderOf(e); delete o.t; delete o.g; delete o.sp; delete o.make; o.p = []; if (!T[e.t].speed && e.t !== 'factory') { delete o.p; o.t = 0; } } sfx('click'); changed(); }
function special(list = units()) {
  const l = list.filter(canSp); if (!l.length) return deny('No special is ready');
  const e = l[0];
  if (e.t === 'drone') { if (Array.isArray(draft.units[e.id]?.sp)) { delete draft.units[e.id].sp; return changed(); } const c = game.sim.orbitalCost(withUps(e)); if (energy() < c) return deny(`An orbital strike costs ${c} energy`); aiming = { id: e.id, k: 'sp', r: ORBITAL.range }; menuOf = null; hint('Pick the tile to strike. It hits friends too.'); hudList(); return; }
  const on = !l.every(q => draft.units[q.id]?.sp); for (const q of l) { if (on) orderOf(q).sp = 1; else delete draft.units[q.id].sp; } sfx(on ? 'buy' : 'click'); changed();
}
function build(type) { // from the list: on the chosen pad, or in the chosen factory
  if (!planning() || !menuOf) return; const s = game.sim;
  if (menuOf.k === 'pad') { const { x, y } = menuOf; if (!s.canPlace(game.me, type, x, y, taken())) return deny('That pad is taken'); if (energy() < T[type].cost) return deny('Not enough energy'); draft.builds.push([type, x, y]); sfx('buy'); buzz(10); menuOf = null; return changed(); }
  const f = s.byId.get(menuOf.id), o = f && orderOf(f); if (!f) return;
  if (o.make === type) { delete o.make; sfx('click'); return changed(); }
  const was = o.make; delete o.make; const why = s.whyNot(game.me, f, type, upsOf(f.id), armOrders()) || (energy() < T[type].cost ? 'Not enough energy' : ''); if (why) { if (was) o.make = was; return deny(why); }
  o.make = type; sfx('buy'); buzz(10); changed();
}
function upgrade(e, id) {
  const i = draft.ups.findIndex(u => u[0] === e.id && u[1] === id);
  if (i >= 0) { const gone = [id]; for (const u of UP[e.t]) if (gone.includes(u.req)) gone.push(u.id); draft.ups = draft.ups.filter(u => u[0] !== e.id || !gone.includes(u[1])); sfx('click'); const o = draft.units[e.id]; if (o?.sp && gone.includes(SPECIALS[e.t]?.need)) delete o.sp; if (o?.make && gone.includes(VEHICLE_NEEDS[o.make])) delete o.make; return changed(); }
  if (!game.sim.canUpgrade(e, id, upsOf(e.id))) return deny('Locked'); if (energy() < upById(e.t, id).cost) return deny('Not enough energy');
  draft.ups.push([e.id, id]); sfx('buy'); buzz(10); changed();
}
function execute() {
  if (replay) return stopReplay();
  if (game.phase === 'wait') { if (game.room && game.unlock()) { hint(); redraw(); } return; }
  if (!planning()) return;
  setMode(null); endDrag(); sfx('execute'); buzz(22); game.lock(draft); if (game.phase === 'wait') syncHud();
}
/** The Build, Upgrade and Special buttons. With nothing fitting selected they light up everything they can be used on. */
function setMode(m) {
  aiming = null; menuOf = null; hint(); if (m && !planning()) m = null; if (m === mode) m = null; mode = m; if (!m) { hudList(); hudButtons(); return; }
  const s = game.sim, u = units(); sfx('click');
  if (m === 'up' && u.length && u.every(e => e.t === u[0].t) && UP[u[0].t]) { mode = null; menuOf = { k: 'up' }; }
  else if (m === 'sp' && u.some(canSp)) { mode = null; special(); }
  else if (m === 'build' && u.length === 1 && u[0].t === 'factory') { mode = null; menuOf = { k: 'veh', id: u[0].id }; }
  else {
    const spots = m === 'build' ? [...freePads(), ...s.s.ents.filter(e => my(e) && e.t === 'factory').map(e => [e.x, e.y])] : s.s.ents.filter(m === 'up' ? canUp : canSp).map(e => [e.x, e.y]);
    if (!spots.length) { mode = null; deny(m === 'build' ? 'No free pads. Capture a power station to get more' : m === 'up' ? 'Nothing left to upgrade' : 'No special is ready'); }
    else { sel.clear(); hint(m === 'build' ? 'Pick a pad for a structure, or a factory for a vehicle' : m === 'up' ? 'Pick what to upgrade' : 'Pick who uses a special'); const cx = R.rig.tx / S - 0.5, cy = R.rig.tz / S - 0.5, d = q => { const p = P(...q); return Math.hypot(p[0] - cx, p[1] - cy); }; R.look(...spots.sort((a, b) => d(a) - d(b))[0]); }
  }
  hudSel(); hudList(); hudButtons();
}

// ------------------------------------------------------------------ selecting and pointing
function pick(sx, sy, only) {
  let best = null, bd = 1e9; const s = game.sim;
  for (const e of s.s.ents) { if (!visible(e) && !R.views.get(e.id)?.memory || (only && !only(e))) continue; const p = R.screen(e); if (!p) continue; const d = Math.hypot(p[0] - sx, p[1] - sy), r = Math.max(p[2], touch ? 25 : 14); if (d < r && d / r < bd) { bd = d / r; best = e; } }
  return best;
}
/** A path point of the selected units near the pointer: [unit, number of the point]. */
function pickStop(sx, sy) { for (const e of units()) { const o = draft.units[e.id], pl = planOf(e, o, game.me), n = (o?.p || e.path).length; for (let i = Math.min(n, pl.stops.length) - 1; i >= 0; i--) { const q = P(...pl.pts[pl.stops[i]]), p = R.project(wx(q[0]), 0.1, wx(q[1])); if (Math.hypot(p[0] - sx, p[1] - sy) < (touch ? 24 : 13)) return [e, i]; } } return null; }
function select(ids, add) {
  if (!add) sel.clear(); for (const i of ids) if (add && sel.has(i) && ids.length === 1) sel.delete(i); else sel.add(i);
  aiming = null; mode = null; menuOf = null; hint(); if (ids.length) { sfx('select'); buzz(5); } const u = units(); if (planning() && u.length === 1 && u[0].t === 'factory') menuOf = { k: 'veh', id: u[0].id }; syncHud();
}
const small = () => innerHeight < 480 || innerWidth < 760;
function tap(x, y, m) { // m: { add, order } — a left click or tap; `order` is a right click
  if (!game || replay) return; const s = game.sim, tl = R.tileAt(x, y), inMap = s.inside(...tl), e = pick(x, y), now = performance.now();
  if (pingMode) { pingMode = false; const q = P(...tl); pings.push({ x: q[0], y: q[1], t: 3 }); game.share({ k: 'ping', x: q[0], y: q[1] }); hint(); return; }
  if (m.order && (mode || aiming)) return setMode(null);
  if (planning() && aiming) {
    const u = s.byId.get(aiming.id), d = u && dist(tl[0], tl[1], u.x, u.y); if (!inMap || !u || d > aiming.r || d < (aiming.min || 0)) return deny('Out of range');
    if (aiming.k === 'sp') orderOf(u).sp = tl; else { const o = orderOf(u); delete o.p; delete o.t; o.g = tl; } sfx('attack'); aiming = null; hint(); return changed();
  }
  const pad = !e && inMap && planning() && s.canPlace(game.me, 'laser', tl[0], tl[1], taken()), openPad = () => { sel.clear(); menuOf = { k: 'pad', x: tl[0], y: tl[1] }; sfx('click'); syncHud(); };
  if (mode === 'build') { if (pad) return openPad(); if (e && my(e) && e.t === 'factory') return select([e.id]); return deny('Structures go on free pads by your base or a station you hold'); }
  if (mode === 'up') { if (e && canUp(e)) { sel.clear(); sel.add(e.id); menuOf = { k: 'up' }; sfx('select'); return syncHud(); } return deny('Nothing to upgrade there'); }
  if (mode === 'sp') { if (e && canSp(e)) { sel.clear(); sel.add(e.id); mode = null; hint(); special([e]); return syncHud(); } return deny('No special there'); }
  const twice = e && focus?.id === e.id && now - focus.t < 380; focus = e ? { id: e.id, t: now } : null;
  if (twice && planning() && my(e)) { sel.clear(); sel.add(e.id); menuOf = e.t === 'factory' && menuOf?.k !== 'veh' ? { k: 'veh', id: e.id } : { k: 'up' }; sfx('click'); return syncHud(); }
  if (planning() && units().length) {
    if (e && s.teamOf(e) !== game.team && visible(e)) return orderTarget(e);
    if (e && m.order) return my(e) && units().includes(e) ? null : orderTarget(e);
    if (!e && inMap && movers().length && (m.order || m.tap || touch)) return orderMove(tl[0], tl[1], m.add);
    if (!e && inMap && m.order) return orderMove(tl[0], tl[1], m.add);
  }
  if (m.order) return;
  const gi = draft.builds.findIndex(b => b[1] === tl[0] && b[2] === tl[1]);
  if (!e && gi >= 0 && planning()) { draft.builds.splice(gi, 1); note('Construction cancelled'); sfx('click'); return changed(); }
  if (e) return select([e.id], (m.add || boxMode || held) && my(e));
  if (pad) return openPad();
  if (!m.add) select([]);
}

/** Turns the tiles a finger passed over into a few path points, dropping the wobble but keeping deliberate detours. */
function smooth(e, pts) {
  const s = game.sim, out = [], q = { ...e }; let a = 0;
  while (a < pts.length - 1) {
    let b = pts.length - 1;
    for (; b > a + 1; b--) { const r = [[q.x, q.y], ...s.route(q, ...pts[b], 0, false).map(k => [k % s.w, Math.floor(k / s.w)])]; if (pts.slice(a, b + 1).every(p => r.some(z => dist(...p, ...z) <= 1)) && r.every(z => pts.some(p => dist(...p, ...z) <= 1))) break; }
    out.push(pts[b]); [q.x, q.y] = pts[b]; a = b;
  }
  return out;
}
const onScreen = e => { const p = R.screen(e); return p && p[0] > 0 && p[1] > 0 && p[0] < R.vw && p[1] < R.vh; };
function endDrag() { drag = null; $('tip').hidden = true; }
/** A label above the finger that says what letting go will do, because the finger hides the spot. */
function tip() {
  const s = game.sim, e = s.byId.get(drag.id), t = !drag.tile && drag.over && s.byId.get(drag.over), tl = drag.pts[drag.pts.length - 1], el = $('tip'); let txt = '', cls = '';
  if (t) { const own = s.teamOf(t) === game.team; txt = (own ? 'Follow ' : 'Attack ') + T[t.t].name; cls = own ? 'pal' : 'hit'; }
  else if (drag.pts.length > 1 && e) { if (e.t === 'factory') txt = 'New vehicles go here'; else if (T[e.t].cls === 'g' && [TILE.ROCK, TILE.WATER].includes(s.tile(...tl))) { txt = 'No way through'; cls = 'bad'; } else txt = drag.stop !== undefined ? 'Move this stop' : 'Move here'; }
  el.hidden = !txt; el.textContent = txt; el.className = cls; el.style.left = Math.min(innerWidth - 90, Math.max(90, drag.sx)) + 'px'; el.style.top = Math.max(44, drag.sy - (drag.touch ? 58 : 22)) + 'px';
}
function dragTo(sx, sy) {
  const s = game.sim, tl = R.tileAt(sx, sy), l = drag.pts, last = l[l.length - 1]; drag.sx = sx; drag.sy = sy;
  const o = pick(sx, sy, q => q.id !== drag.id && (T[q.t].speed || s.teamOf(q) !== game.team)); if ((o?.id || 0) !== drag.over) { drag.over = o?.id || 0; drag.tile = false; drag.t = 0; if (o) buzz(6); }
  if (!s.inside(...tl) || (tl[0] === last[0] && tl[1] === last[1])) return tip(); drag.t = 0; drag.tile = false;
  for (const p of line(...last, ...tl, 1).slice(1)) { const i = l.findIndex(q => q[0] === p[0] && q[1] === p[1]); if (i >= 0) l.length = i + 1; else l.push(p); } // going back over the line shortens it
  tip();
}
function drop() {
  const d = drag, s = game.sim, e = s.byId.get(d.id); endDrag(); if (!e || !planning()) return;
  const t = d.over && !d.tile && s.byId.get(d.over), who = d.stop === undefined && sel.has(e.id) ? units().filter(q => T[q.t].speed) : [e];
  if (t) return orderTarget(t, who.length ? who : [e]);
  if (d.pts.length < 2) return redraw();
  const air = T[e.t].cls === 'a', way = smooth(e.t === 'factory' ? { ...e, t: 'tank', up: [] } : { ...e, x: d.pts[0][0], y: d.pts[0][1] }, d.pts.filter((p, i) => !i || i === d.pts.length - 1 || standable(...p, air))), end = way[way.length - 1];
  if (d.stop !== undefined) { const o = orderOf(e), p = (o.p || e.path).map(q => [...q]); p.splice(d.stop, 1, end); delete o.t; delete o.g; o.p = p; sfx('order'); return changed(); }
  if (e.t === 'factory') { orderOf(e).p = way.slice(-24); sfx('order'); return changed(); }
  if (!T[e.t].speed) return;
  orderMove(...end, false, way.slice(0, -1), who);
}

const ptr = new Map(); let g0 = null, press = null;
function bindInput(cv) {
  cv.addEventListener('contextmenu', e => e.preventDefault());
  cv.addEventListener('pointerdown', e => {
    initAudio(); cv.focus({ preventScroll: true }); try { cv.setPointerCapture(e.pointerId); } catch { /* fine without */ } ptr.set(e.pointerId, { x: e.clientX, y: e.clientY }); g0 = null; if (e.button === 1) e.preventDefault();
    if (ptr.size > 1) { clearTimeout(press?.hold); press = null; endDrag(); return; }
    press = { x: e.clientX, y: e.clientY, b: e.button, type: e.pointerType, moved: false, add: e.shiftKey };
    if (planning() && e.button === 0 && !aiming && !boxMode && held === null && !pingMode && !e.shiftKey) { const st = pickStop(e.clientX, e.clientY); if (st) press.stop = st; else press.unit = pick(e.clientX, e.clientY, q => my(q) && (T[q.t].speed || q.t === 'factory' || T[q.t].w)); }
    // holding a unit picks up every unit of its kind in view; a drag after that sends them all
    const u = press.unit, pr = press; if (u && T[u.t].speed) pr.hold = setTimeout(() => { if (press !== pr || pr.moved || !planning()) return; select(game.sim.s.ents.filter(q => my(q) && q.t === u.t && onScreen(q)).map(q => q.id)); pr.held = true; buzz(16); }, 520);
  });
  cv.addEventListener('pointermove', e => {
    const p = ptr.get(e.pointerId); if (game && planning()) hover = R.tileAt(e.clientX, e.clientY);
    if (!p) return; const dx = e.clientX - p.x, dy = e.clientY - p.y; p.x = e.clientX; p.y = e.clientY;
    if (ptr.size === 2) {
      const [a, b] = [...ptr.values()], d = Math.hypot(a.x - b.x, a.y - b.y), an = Math.atan2(a.y - b.y, a.x - b.x), cx = (a.x + b.x) / 2, cy = (a.y + b.y) / 2;
      let tw = 0, on = false; // the view only starts turning after a clear twist, so pinching doesn't spin it
      if (g0) { R.zoom(g0.d / Math.max(20, d), cx, cy); let q = an - g0.an; if (q > Math.PI) q -= 2 * Math.PI; if (q < -Math.PI) q += 2 * Math.PI; tw = g0.tw + q; on = g0.on; if (on) R.rig.ty += q; else if (Math.abs(tw) > 0.17) on = true; R.pan(cx - g0.cx, cy - g0.cy); } g0 = { d, an, cx, cy, tw, on }; return;
    }
    if (!press || !game && !demo) return;
    if (!press.moved && Math.hypot(e.clientX - press.x, e.clientY - press.y) > (press.type === 'mouse' ? 5 : 11)) {
      press.moved = true; clearTimeout(press.hold);
      if (mode && (press.stop || press.unit)) setMode(null); // drawing a path always works, whatever button is lit
      if (press.stop) { const [u, i] = press.stop, pl = planOf(u, draft.units[u.id], game.me); drag = { id: u.id, stop: i, pts: [pl.pts[i ? pl.stops[i - 1] : 0], pl.pts[pl.stops[i]]].map(q => [...q]), over: 0, t: 0, touch: press.type !== 'mouse' }; buzz(6); }
      else if (press.unit) { const u = press.unit; if (!sel.has(u.id)) select([u.id]); menuOf = null; hudList(); drag = { id: u.id, pts: [[u.x, u.y]], over: 0, t: 0, touch: press.type !== 'mouse' }; buzz(6); }
    }
    if (!press.moved || !game) return;
    if (drag) return dragTo(e.clientX, e.clientY);
    const box = press.b === 0 && (boxMode || held !== null || press.type === 'mouse');
    if (box) { const b = $('box'); b.hidden = false; const x = Math.min(press.x, e.clientX), y = Math.min(press.y, e.clientY); b.style.cssText = `left:${x}px;top:${y}px;width:${Math.abs(press.x - e.clientX)}px;height:${Math.abs(press.y - e.clientY)}px`; press.box = [x, y, x + Math.abs(press.x - e.clientX), y + Math.abs(press.y - e.clientY)]; }
    else R.pan(dx, dy);
  });
  const up = e => {
    ptr.delete(e.pointerId); $('box').hidden = true; g0 = null; const p = press; press = null; clearTimeout(p?.hold); if (e.type === 'pointercancel') return endDrag(); if (!p || !game) return;
    if (drag) return drop();
    if (p.held) return;
    if (p.box) { const [x0, y0, x1, y1] = p.box, l = game.sim.s.ents.filter(q => { if (!my(q)) return false; const s = R.screen(q); return s && s[0] > x0 && s[0] < x1 && s[1] > y0 && s[1] < y1; }), u = l.filter(q => T[q.t].speed); select((u.length ? u : l).map(q => q.id), p.add || held === 'multi'); if (typeof held === 'number') { setGroup(held); heldUsed = true; } if (held === 'multi') heldUsed = true; if (boxMode) { boxMode = false; hudButtons(); } return; }
    if (!p.moved) tap(e.clientX, e.clientY, { add: e.shiftKey, order: p.b === 2, tap: p.type !== 'mouse' });
  };
  cv.addEventListener('pointerup', up); cv.addEventListener('pointercancel', up);
  cv.addEventListener('wheel', e => { e.preventDefault(); R.zoom(Math.exp(Math.sign(e.deltaY) * Math.min(0.25, Math.abs(e.deltaY) * 0.0016)), e.clientX, e.clientY); }, { passive: false });
}
const keys = new Set(); let heldUsed = false;
function keysPan(dt) { if (!game) return; const v = 900 * dt; let x = 0, y = 0; if (keys.has('KeyA') || keys.has('ArrowLeft')) x += v; if (keys.has('KeyD') || keys.has('ArrowRight')) x -= v; if (keys.has('KeyW') || keys.has('ArrowUp')) y += v; if (keys.has('KeyS') || keys.has('ArrowDown')) y -= v; if (x || y) R.pan(x, y); if (keys.has('KeyQ')) R.rig.ty += dt * 1.8; if (keys.has('KeyE')) R.rig.ty -= dt * 1.8; if (keys.has('KeyR')) R.zoom(Math.exp(-dt * 1.6), innerWidth / 2, innerHeight / 2); if (keys.has('KeyF')) R.zoom(Math.exp(dt * 1.6), innerWidth / 2, innerHeight / 2); }
/** While a path is dragged to the edge of the screen, the view follows. */
function edgePan(dt) { if (!drag || drag.sx === undefined) return; const m = 46, v = 620 * dt, x = drag.sx < m ? v : drag.sx > innerWidth - m ? -v : 0, y = drag.sy < m ? v : drag.sy > innerHeight - m ? -v : 0; if (x || y) { R.pan(x, y); dragTo(drag.sx, drag.sy); } }
addEventListener('blur', () => keys.clear());
addEventListener('keyup', e => keys.delete(e.code));
addEventListener('keydown', e => {
  if (/INPUT|SELECT|TEXTAREA/.test(e.target.tagName)) { if (e.key === 'Escape') { e.target.blur(); $('cform').hidden = true; } return; }
  if (e.key === 'Escape') { if (!$('dlg').hidden) { if ($('dlg').dataset.esc) closeDlg(); return; } if (drag) { endDrag(); press = null; return; } if (mode || aiming || pingMode || menuOf) { pingMode = false; mode = null; return setMode(null); } if (sel.size && game) return select([]); if (game) return pauseMenu(); return; }
  if (!game || !$('dlg').hidden) return;
  if (e.ctrlKey && /Digit[1-3]/.test(e.code)) { e.preventDefault(); return setGroup(+e.code.slice(5) - 1); }
  if (e.ctrlKey && e.code === 'KeyZ') { e.preventDefault(); return undo(); }
  if (e.ctrlKey || e.metaKey) return;
  keys.add(e.code); if (/Arrow|Space|Tab|Backspace/.test(e.code)) e.preventDefault(); if (e.repeat) return;
  const k = { Enter: execute, Space: execute, KeyZ: () => setMode('build'), KeyX: () => setMode('up'), KeyC: () => setMode('sp'), Backspace: undo, Delete: () => planning() && stopSel(), KeyH: home, KeyT: openChat, Tab: nextIdle, KeyG: groundAim }[e.code]; if (k) return k();
  if (/^Digit[1-3]$/.test(e.code)) useGroup(+e.code.slice(5) - 1);
});
function home() { const h = game.sim.s.ents.find(e => my(e) && e.t === 'hq'); if (h) R.look(h.x, h.y); }
function nextIdle() { if (!planning()) return; const l = game.sim.s.ents.filter(e => my(e) && T[e.t].speed && !draft.units[e.id] && !e.path.length && !e.tgt); if (!l.length) return note('Every unit has orders'); const i = l.findIndex(e => sel.has(e.id)), e = l[(i + 1) % l.length]; select([e.id]); R.look(e.x, e.y); }
function groundAim() { if (!planning()) return; const e = units().find(q => game.sim.stats(q).w?.ind); if (!e) return; const w = game.sim.stats(withUps(e)).w; menuOf = null; mode = null; aiming = { id: e.id, k: 'g', r: w.range, min: w.min }; hint('Pick the tile to fire at'); hudList(); }
function setGroup(i) { const u = units().filter(e => e.t !== 'factory'); if (!u.length && units().length) return deny('Factories cannot be grouped'); groups[i] = u.map(e => e.id); sfx('buy'); note(u.length ? `Group ${i + 1} set` : `Group ${i + 1} cleared`); hudButtons(); }
function useGroup(i) { const l = groups[i].filter(q => game.sim.byId.get(q)); if (!l.length) { if (units().length) return setGroup(i); return note(`Hold ${i + 1} and drag a box around units to group them`); } const same = l.length === sel.size && l.every(q => sel.has(q)); select(l); if (same) { const e = game.sim.byId.get(l[0]); R.look(e.x, e.y); } }

// ------------------------------------------------------------------ HUD
const IC = {
  x: '<path d="M6 6l12 12M18 6 6 18"/>', stop: '<path d="M7 7h10v10H7z"/>', aim: '<circle cx="12" cy="12" r="7"/><path d="M12 2v6M12 16v6M2 12h6M16 12h6"/>',
  build: '<path d="m4 21 9-10M9 6l5-4 6 6-3 4-3-1-3-3z"/>', up: '<path d="m3 21 8-9M7 7l5-4 5 5-3 4-2-1-3-3z"/><path d="M18 13v8M14 17h8"/>', sp: '<path d="M13 3 5 14h6l-1 7 8-11h-6z"/>',
  undo: '<path d="M8 5 3 10l5 5M4 10h10a5 5 0 0 1 0 10h-4"/>', play: '<path d="M7 4v16l13-8z" fill="currentColor"/>', multi: '<circle cx="12" cy="12" r="9" stroke-dasharray="4 3"/><circle cx="9" cy="10" r="1.8" fill="currentColor"/><circle cx="15.5" cy="11" r="1.8" fill="currentColor"/><circle cx="11" cy="15.5" r="1.8" fill="currentColor"/>',
};
const svg = n => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linejoin="round" stroke-linecap="round">${IC[n]}</svg>`;
function hint(t) { $('hint').hidden = !t; $('hint').textContent = t || ''; }
function syncHud() { $('hud').hidden = !game && !replay; if (!game) return; document.documentElement.style.setProperty('--c', game.me >= 0 ? hex(game.sim.s.cfg.players[game.me].color) : '#8fb4d4'); hudButtons(); hudSel(); hudList(); tickHud(); clock(); }
/** Seconds and hundredths while the action runs, planning time otherwise. */
function clock() {
  const s = sim(), left = game.left(); let a, b;
  if (replay || game.phase === 'run') { const t = Math.max(0, (s.ticks - ticks - (tail ? 0 : acc * TPS)) / TPS); a = String(Math.floor(t)).padStart(2, '0'); b = String(Math.floor(t * 100 % 100)).padStart(2, '0'); }
  else if (left !== null && game.phase !== 'over') { a = Math.floor(left / 60); b = String(left % 60).padStart(2, '0'); } else { a = String(s.s.cfg.len || ACTION).padStart(2, '0'); b = '00'; }
  const h = `${a}<i>${b}</i>`; if ($('clk')._h !== h) { $('clk')._h = h; $('clk').innerHTML = h; $('clk').classList.toggle('low', planning() && left !== null && left <= 10); $('clk').classList.toggle('run', !!replay || game.phase === 'run'); }
  $('prog').style.width = (replay || game.phase === 'run' ? Math.min(100, (ticks + (tail ? 0 : acc * TPS)) / s.ticks * 100) : 0) + '%';
}
function tickHud() {
  if (!game?.sim) return; const s = game.sim, p = s.s.players[game.me], cfg = s.s.cfg, plan = planning();
  if (p) { $('en').textContent = plan ? energy() : p.energy; $('inc').textContent = `+${s.income(game.me)}`; }
  $('trn').textContent = replay ? 'Replay' : `Turn ${s.s.turn}`;
  $('phs').textContent = replay ? 'Last turn again' : game.phase === 'plan' ? 'Planning' : game.phase === 'wait' ? (game.out ? 'Watching' : 'Waiting for others') : game.phase === 'run' ? 'Combat' : 'Battle over';
  if (game.left() === 0 && plan) execute();
  const w = cfg.players.map((q, i) => { const out = !s.s.players[i].alive, ok = q.kind === 'ai' || game.got[i] || game.off.has(i) || (i === game.me && game.phase === 'wait'); return `<span class="${out ? 'out' : ok ? 'ok' : ''}" style="--k:${hex(q.color)}" title="${esc(q.name)}, team ${q.team + 1}"><i></i><b>${esc(q.name)}${game.off.has(i) ? ' (bot)' : ''}</b></span>`; }).join(''); if ($('who').innerHTML !== w) $('who').innerHTML = w;
  const b = $('exec'), lab = replay ? 'Stop replay' : game.phase === 'wait' ? (game.out ? 'Watching' : game.room ? 'Waiting<small>tap to change orders</small>' : 'Waiting') : game.phase === 'run' ? 'Combat' : game.phase === 'over' ? 'Battle over' : 'Execute turn'; if (b.dataset.l !== lab) { b.dataset.l = lab; b.classList.toggle('wait', !plan); b.innerHTML = (plan ? svg('play') : '') + `<span>${lab}</span>`; } b.disabled = !replay && (game.phase === 'run' || game.phase === 'over' || (game.phase === 'wait' && game.out)); b.classList.toggle('ready', plan);
  $('bundo').disabled = !plan || !(history.length || aiming); $('brew').disabled = !replay && (!game.lastTurn || game.phase === 'run'); $('bspd').textContent = speed + 'X';
  for (const [id, m] of [['bbuild', 'build'], ['bup', 'up'], ['bsp', 'sp']]) { $(id).disabled = !plan; $(id).classList.toggle('on', mode === m || (m === 'build' ? menuOf?.k === 'pad' || menuOf?.k === 'veh' : m === 'up' ? menuOf?.k === 'up' : !!aiming && aiming.k === 'sp')); }
  if (sel.size && game.phase === 'run') hudSel(); $('mapw').hidden = !opt.map; if (opt.map) minimap(); if (tut) tutStep();
}
function hudButtons() { const s = game.sim; $('multi').classList.toggle('on', boxMode || held === 'multi'); const h = groups.map((g, i) => { const n = g.filter(q => s.byId.get(q)).length; return `<button class="bt${n && g.every(q => sel.has(q)) ? ' on' : ''}" data-g="${i}" title="Tap to select. Hold and drag a box to fill it (or Ctrl+${i + 1})" aria-label="Group ${i + 1}">${i + 1}${n ? `<small>${n}</small>` : ''}</button>`; }).join(''); if ($('grp')._h !== h) { $('grp')._h = h; $('grp').innerHTML = h; } tickHud(); }
function hudSel() {
  const el = $('sel'), s = game.sim; for (const i of [...sel]) if (!s.byId.get(i)) sel.delete(i); const list = [...sel].map(i => s.byId.get(i));
  if (!list.length || replay) { el.hidden = true; el._h = ''; return; } el.hidden = false;
  const e = list[0], own = units(), st = s.stats(my(e) ? withUps(e) : e), A = [], chip = (k, v) => `<span><i>${k}</i>${v}</span>`, pl = s.s.cfg.players[e.o]; let info;
  if (list.length > 1) { const c = {}; for (const q of list) c[T[q.t].name] = (c[T[q.t].name] || 0) + 1; info = `<h3>${list.length} units</h3><div class="chips">${Object.entries(c).slice(0, 3).map(([n, k]) => `<span>${k} × ${n}</span>`).join('')}</div>`; }
  else { const w = st.w, sp = my(e) && SPECIALS[e.t] && (e.sc > 0 ? `${SPECIALS[e.t].name} in ${e.sc}` : draft.units[e.id]?.sp ? `${SPECIALS[e.t].name} on` : ''), tag = my(e) ? sp : esc(pl.name);
    info = `<h3>${T[e.t].name}${tag ? `<small${my(e) ? '' : ` style="color:${hex(pl.color)}"`}>${tag}</small>` : ''}</h3><div class="hb"><i style="width:${Math.max(0, e.hp / st.hp * 100)}%"></i>${st.shield || e.sh > 0 ? `<i style="width:${Math.min(100, e.sh / Math.max(1, st.shield, e.sh) * 100)}%"></i>` : ''}</div><div class="chips">${chip('HP', Math.ceil(e.hp) + (st.shield || e.sh > 0 ? `<u>+${Math.ceil(e.sh)}</u>` : ''))}${chip('ARM', st.armor)}${w ? chip('DMG', Math.round(w.dmg) + (w.n ? '×' + w.n : '')) + chip('RNG', w.range) : st.heal ? chip('REPAIR', st.heal) : ''}${st.speed ? chip('SPD', st.speed) : ''}</div>`; }
  if (own.length && planning()) {
    const b = (id, ic, tt, on) => A.push(`<button class="bt ic${on ? ' on' : ''}" data-a="${id}" title="${tt}" aria-label="${tt}">${svg(ic)}</button>`);
    if (own.some(q => s.stats(q).w?.ind)) b('aim', 'aim', 'Fire at a tile (G)', aiming?.k === 'g');
    if (own.some(q => draft.units[q.id] || q.path.length || q.tgt || q.g)) b('stop', 'stop', 'Clear orders (Delete)');
  }
  A.push(`<button class="bt ic" data-a="none" title="Deselect (Esc)" aria-label="Deselect">${svg('x')}</button>`);
  const h = `<canvas class="pt" width="116" height="96"></canvas><div class="nm">${info}</div>${A.join('')}`; if (el._h !== h) { el._h = h; el.innerHTML = h; const i = thumb(e.t, pl.color); if (i) el.firstChild.getContext('2d').drawImage(i, 0, 0); }
}
/** The list on the right: structures for a pad, vehicles for a factory, or upgrades. */
function hudList() {
  if (!planning() || (menuOf?.k === 'veh' && !game.sim.byId.get(menuOf.id)) || (menuOf?.k === 'up' && !units().length)) menuOf = null;
  const el = $('draw'), s = game.sim; document.body.classList.toggle('dr', !!menuOf); if (!menuOf) { el.hidden = true; el._h = ''; tickHud(); return; }
  el.hidden = false; const cash = energy(); let h = '', key = menuOf.k;
  if (menuOf.k === 'up') {
    const e = units()[0]; key += e.id; $('dh').textContent = `Upgrade ${T[e.t].name}`; const have = [...e.up, ...upsOf(e.id)];
    for (const u of UP[e.t]) { const own = e.up.includes(u.id), pend = upsOf(e.id).includes(u.id), can = s.canUpgrade(e, u.id, upsOf(e.id)), name = id => UP[e.t].find(q => q.id === id)?.name, block = !own && !pend && UP[e.t].find(o => have.includes(o.id) && (o.ex === u.id || u.ex === o.id)), why = block ? `Not with ${block.name}` : !own && !pend && u.req && !have.includes(u.req) ? `Needs ${name(u.req)}` : u.ex && !own && !pend ? `${u.desc}. Rules out ${name(u.ex)}` : u.desc;
      h += `<button class="cd up ${own ? 'have' : pend ? 'on' : can && cash >= u.cost ? '' : 'no'}" data-u="${u.id}" ${own ? 'disabled' : ''}><span><b>${u.name}</b><small>${pend ? 'Tap to take it back' : why}</small></span><span class="pr">${own ? '✓' : u.cost}</span></button>`; }
  } else {
    const f = menuOf.k === 'veh' && s.byId.get(menuOf.id), made = f && draft.units[f.id]?.make; $('dh').textContent = f ? 'Vehicle Factory' : 'Build here';
    if (f) h += '<p class="sub">One vehicle per turn. Drag from the factory to set where they go.</p>';
    for (const t of f ? VEHICLES : STRUCTURES) { const why = f && t !== made ? s.whyNot(game.me, f, t, upsOf(f.id), armOrders() - (made && T[made].arm ? 1 : 0)) : '', room = cash + (made ? T[made].cost : 0); h += `<button class="cd ${made === t ? 'on' : !why && room >= T[t].cost ? '' : 'no'}" data-b="${t}"><canvas width="116" height="96" data-th="${t}"></canvas><span><b>${T[t].name}</b><small>${made === t ? 'Tap to cancel' : why || T[t].desc}</small></span><span class="pr">${T[t].cost}</span></button>`; }
  }
  if (el._h !== h) { const l = $('list'), y = el._k === key ? l.scrollTop : 0; el._h = h; el._k = key; l.innerHTML = h; l.scrollTop = y; for (const c of l.querySelectorAll('canvas')) { const i = thumb(c.dataset.th); if (i) c.getContext('2d').drawImage(i, 0, 0); } }
  tickHud();
}
/** Small pictures of the real models in the player's colour, drawn once and kept. */
function thumb(t, col = game.sim.s.cfg.players[Math.max(0, game.me)].color) { const k = t + col; if (!thumbs[k]) thumbs[k] = R.portrait(t, col); return thumbs[k]; }

const hexPath = (g, X, Y, r) => { g.beginPath(); for (let i = 0; i < 6; i++) { const a = (i + 0.5) * Math.PI / 3; g.lineTo(X + Math.cos(a) * r, Y + Math.sin(a) * r); } g.closePath(); };
const mapH = m => (m.h - 1) * ROW + 1.155;
let mm = null;
function minimap() {
  const s = game.sim, c = $('map'), { w, h } = s, H0 = mapH(s.map), z = Math.min((small() ? 104 : 168) / w, (small() ? 84 : 130) / H0), dpr = 2; if (mm?.s !== s.map) { const b = document.createElement('canvas'); b.width = w * 12; b.height = Math.round(H0 * 12); drawMap(b, s.map, false); mm = { s: s.map, b }; }
  const W = Math.round(w * z), H = Math.round(H0 * z); if (c.width !== W * dpr || c.height !== H * dpr) { c.width = W * dpr; c.height = H * dpr; c.style.width = W + 'px'; c.style.height = H + 'px'; } const g = c.getContext('2d'), k = z * dpr, X = x => (x + 0.5) * k, Y = y => (y + 0.577) * k; g.clearRect(0, 0, c.width, c.height); g.drawImage(mm.b, 0, 0, c.width, c.height);
  if (!all()) { const v = s.vis[game.team]; g.fillStyle = 'rgba(5,10,16,.55)'; for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) if (!v[y * w + x] && s.map.ok(x, y)) { hexPath(g, X(planeX(x, y)), Y(planeY(y)), k * 0.6); g.fill(); } }
  for (const n of s.s.nodes) { g.fillStyle = n.owner < 0 ? '#c9d4de' : hex(s.s.cfg.players[n.owner].color); hexPath(g, X(planeX(n.x, n.y)), Y(planeY(n.y)), k * 0.8); g.fill(); g.strokeStyle = '#0a0f14'; g.lineWidth = 1.5; g.stroke(); }
  for (const e of s.s.ents) { if (!visible(e) && !R.views.get(e.id)?.memory) continue; g.fillStyle = hex(s.s.cfg.players[e.o].color); const r = (e.t === 'hq' ? 1 : 0.42) * k, x = X(s.posX(e)), y = Y(s.posY(e)); if (T[e.t].cls === 's') g.fillRect(x - r, y - r, 2 * r, 2 * r); else { g.beginPath(); g.arc(x, y, r + 1, 0, 7); g.fill(); } }
  g.strokeStyle = 'rgba(255,255,255,.85)'; g.lineWidth = 2; g.beginPath(); for (const [i, [x, y]] of [[0, 0], [R.vw, 0], [R.vw, R.vh], [0, R.vh]].entries()) { const p = R.ground(x, y); const a = p.x / S * k, b = (p.z / S + 0.077) * k; i ? g.lineTo(a, b) : g.moveTo(a, b); } g.closePath(); g.stroke();
}
function drawMap(c, m, marks = true) {
  const g = c.getContext('2d'), H = mapH(m), k = Math.min(c.width / m.w, c.height / H), ox = (c.width - m.w * k) / 2, oy = (c.height - H * k) / 2, X = (x, y) => ox + (planeX(x, y) + 0.5) * k, Y = y => oy + (planeY(y) + 0.577) * k, D = (x, y, r, col) => { g.fillStyle = col; hexPath(g, X(x, y), Y(y), r * k); g.fill(); };
  const cols = { desert: ['#a9794d', '#6b3f28', '#2d7f8f', '#7f8a4c', '#c79a6c'], ice: ['#b7cbda', '#5a7086', '#1f6fa0', '#4d7a70', '#dfe9f0'], jungle: ['#5c7a3e', '#3c4236', '#2a8a78', '#35591f', '#8f8a62'], lava: ['#4c4244', '#1f1b1e', '#ff6a1c', '#7d4a3a', '#6d6162'], station: ['#5f6a78', '#2f3946', '#0a111c', '#a8763c', '#8a94a0'] }[m.theme]; g.clearRect(0, 0, c.width, c.height);
  for (let y = 0; y < m.h; y++) for (let x = 0; x < m.w; x++) { const q = m.t[y * m.w + x]; if (q === TILE.OUT) continue; D(x, y, 0.59, cols[q] || cols[0]); if (q === TILE.PAD) D(x, y, 0.42, '#b9b6ae'); if (q === TILE.TELE) D(x, y, 0.42, '#58e0ff'); } if (!marks) return;
  for (const [x, y] of m.nodes) D(x, y, 0.75, '#ffc24a'); m.starts.forEach(([x, y], i) => { D(x, y, 1.15, '#fff'); D(x, y, 0.95, hex(i)); });
}
function bindHud() {
  $('exec').onclick = execute; $('bundo').onclick = undo; $('dx').onclick = () => { menuOf = null; hudList(); }; $('bmenu').onclick = pauseMenu; for (const [id, m] of [['bbuild', 'build'], ['bup', 'up'], ['bsp', 'sp']]) { $(id).innerHTML = svg(m) + `<span>${$(id).textContent}</span>`; $(id).setAttribute('aria-label', $(id).textContent); $(id).onclick = () => { if (mode !== m && ((m === 'up' && menuOf?.k === 'up') || (m === 'build' && menuOf && menuOf.k !== 'up'))) { menuOf = null; return hudList(); } setMode(m); }; }
  $('bundo').innerHTML = svg('undo'); $('brew').onclick = () => (replay ? stopReplay() : startReplay()); $('bspd').onclick = () => { speed = { 1: 2, 2: 0.5, 0.5: 1 }[speed]; if (game.room && speed < 1) speed = 1; sfx('click'); tickHud(); };
  $('list').onclick = e => { const b = e.target.closest('button'); if (!b || !planning()) return; if (b.dataset.b) build(b.dataset.b); if (b.dataset.u) { const id = b.dataset.u, l = units(), has = q => draft.ups.some(u => u[0] === q.id && u[1] === id); upgrade(l[0], id); const on = has(l[0]); for (const q of l.slice(1)) if (on !== has(q) && !q.up.includes(id) && (!on || (energy() >= upById(q.t, id).cost && game.sim.canUpgrade(q, id, upsOf(q.id))))) upgrade(q, id); } };
  $('list').addEventListener('pointerover', e => { const t = e.target.closest('[data-b]')?.dataset.b; if (menuOf?.k === 'pad') menuOf.peek = t; });
  $('sel').onclick = e => { const a = e.target.closest('[data-a]')?.dataset.a; if (a) ({ none: () => select([]), stop: stopSel, aim: groundAim })[a](); };
  // multi-select and groups: tap, or hold while dragging a box with another finger
  $('multi').innerHTML = svg('multi'); let t0 = 0; const grab = (k, el, e) => { held = k; heldUsed = false; t0 = performance.now(); try { el.setPointerCapture(e.pointerId); } catch { /* fine without */ } hudButtons(); };
  $('multi').addEventListener('pointerdown', e => grab('multi', $('multi'), e)); $('multi').addEventListener('pointerup', () => { held = null; if (!heldUsed && performance.now() - t0 < 400) { boxMode = !boxMode; sfx('click'); if (boxMode) note('Drag a box around your units'); } hudButtons(); });
  $('grp').addEventListener('pointerdown', e => { const b = e.target.closest('button'); if (b) grab(+b.dataset.g, $('grp'), e); }); $('grp').addEventListener('pointerup', () => { const i = held; held = null; if (typeof i === 'number' && !heldUsed) { if (performance.now() - t0 > 480) setGroup(i); else useGroup(i); } hudButtons(); });
  for (const id of ['multi', 'grp']) { $(id).addEventListener('pointercancel', () => { held = null; hudButtons(); }); $(id).addEventListener('contextmenu', e => e.preventDefault()); }
  const m = $('map'), go = e => { const r = m.getBoundingClientRect(), s = game.sim, y = (e.clientY - r.top) / r.height * mapH(s.map) - 0.577; R.look((e.clientX - r.left) / r.width * s.w - 0.5, y / ROW); }; m.addEventListener('pointerdown', e => { m.setPointerCapture(e.pointerId); go(e); }); m.addEventListener('pointermove', e => { if (e.buttons) go(e); });
  $('bchat').onclick = openChat; $('cform').onsubmit = e => { e.preventDefault(); game?.say($('cin').value.trim()); $('cin').value = ''; $('cform').hidden = true; $('cin').blur(); };
}
function openChat() { if (!game?.room) return; $('cform').hidden = !$('cform').hidden; if (!$('cform').hidden) setTimeout(() => $('cin').focus(), 30); }

// ------------------------------------------------------------------ callbacks from the match
const ui = {
  lobby: () => { if (game.phase === 'lobby') lobbyScreen(); },
  start: () => {
    demo = null; replay = null; sel.clear(); groups = [[], [], []]; plans.clear(); allied = {}; fresh(); shownSiege = false; $('menu').hidden = true; closeDlg(); $('bchat').hidden = !game.room; $('clog').innerHTML = '';
    R.load(game.sim); mm = null; thumbs = {}; const h = game.sim.s.ents.find(e => my(e) && e.t === 'hq') || game.sim.s.ents[0]; R.rig.ty = 0; const m = game.sim.map; R.look(h.x + (m.w / 2 - h.x) * 0.22, h.y + (m.h / 2 - h.y) * 0.22, 38); R.jump(); if (game.sim.s.turn === 1) { R.rig.dist = 66; }
    R.world.updateFog(game.out ? null : game.sim.vis[game.team], 0, true); speed = 1; held = null; boxMode = false;
  },
  resynced: () => { R.views.clear(); plans.clear(); fresh(); note('Back in sync with the host'); },
  turn: next => {
    fresh(); plans.clear(); allied = {}; hint(); game.hqWarn = false; setHeat(0); for (const i of [...sel]) if (!game.sim.byId.get(i)) sel.delete(i);
    if (sel.size) { const u = units(); if (!u.length) sel.clear(); }
    if (!game.room && !game.hotseat && game.phase === 'plan') store.set('save', { s: Sim.pack(game.sim.s), lob: game.lob });
    if (game.hotseat && game.phase === 'plan' && game.locals.length > 1) { sel.clear(); const p = game.sim.s.cfg.players[game.me]; dlg(`<h2>${esc(p.name)}, it is your move</h2><p class="dim">Hand the device over. Nobody else should be looking.</p><div class="row" style="margin-top:16px"><button class="bt main" id="ho">Start planning</button></div>`); R.world.updateFog(new Uint8Array(game.sim.w * game.sim.h), 0, true); R.views.forEach(v => { v.known = false; }); $('ho').onclick = () => { closeDlg(); R.world.updateFog(game.sim.vis[game.team], 0, true); home(); syncHud(); }; }
    else if (!next && opt.quality >= 0) sfx('ready');
    if (game.sim.s.turn === SIEGE_TURN + 1 && game.sim.s.cfg.siege && !shownSiege) { shownSiege = true; note('Siege: buildings now take more damage every turn', 'var(--en)'); }
    syncHud();
  },
  run: () => { closeDlg(); fresh(); hint(); setHeat(1); startRun(game.sim); syncHud(); },
  status: () => { if (game?.sim) tickHud(); if (game?.phase === 'lobby') { const n = $('nst'); if (n) n.textContent = netText(); } },
  over: () => { fresh(); setHeat(0); store.del('save'); overScreen(); syncHud(); },
  chat: (n, x) => { const p = document.createElement('p'); p.innerHTML = `<b>${esc(n)}</b> ${esc(x)}`; if (game.phase === 'lobby') return note(`${n}: ${x}`); $('clog').append(p); while ($('clog').children.length > 5) $('clog').firstChild.remove(); setTimeout(() => p.remove(), 14000); sfx('click'); },
  note: t => note(t), plan: (pid, d) => { allied[pid] = d; for (const id of Object.keys(d.units)) plans.delete(+id); }, ping: (x, y, pid) => { pings.push({ x, y, t: 3 }); sfx('ready'); note(`${game.sim.s.cfg.players[pid]?.name || 'Ally'} marked a spot`); },
  closed: (why, solo) => { const g = game; if (g._end) return; g._end = true; dlg(`<h2>${esc(why)}</h2><div class="row" style="margin-top:14px">${solo ? '<button class="bt main" id="c1">Keep playing with bots</button>' : ''}<button class="bt" id="c2">Main menu</button></div>`); if (solo) $('c1').onclick = () => { closeDlg(); g._end = false; g.goSolo(); }; $('c2').onclick = () => toMenu(); },
};
/** An empty plan, with no buttons or menus open. */
function fresh() { draft = blank(); history = []; saved = ''; mode = menuOf = aiming = drag = null; $('tip').hidden = true; }
function stopReplay() { if (!replay) return; replay = null; tail = 0; ticks = 0; R.views.clear(); R.parts = []; R.world.updateFog(game.out || game.phase === 'over' ? null : game.sim.vis[game.team], 0, true); setHeat(0); syncHud(); if (game.phase === 'over') overScreen(); }
function startReplay() { if (!game?.lastTurn) return note('Nothing to replay yet'); closeDlg(); const s = new Sim(JSON.parse(game.lastTurn.s)); replay = { sim: s, finish: stopReplay }; R.views.clear(); s.begin(JSON.parse(JSON.stringify(game.lastTurn.b))); setHeat(1); startRun(s); syncHud(); }

// ------------------------------------------------------------------ screens
function dlg(h, escape) { const d = $('dlg'); d.innerHTML = `<div class="pn" role="dialog" aria-modal="true">${h}</div>`; d.hidden = false; d.dataset.esc = escape ? '1' : ''; d.scrollTop = 0; return d; }
function closeDlg() { $('dlg').hidden = true; $('dlg').innerHTML = ''; }
function toMenu() { scanLan(null); if (game) { game.close(); game = null; } replay = null; tut = null; $('tut').hidden = true; closeDlg(); $('hud').hidden = true; document.documentElement.style.setProperty('--c', '#2f9bff'); startDemo(); menu(); }
function menu() {
  let sv = store.get('save', null); if (sv && !(sv.lob && /"v":2/.test(sv.s))) sv = null; // saves from older rules can't be continued
   $('menu').hidden = false; $('menu').innerHTML = `<div class="col"><h1>Counter<i>mand</i></h1><p>Everyone plans in secret. Then both plans play out at once.</p>
    ${sv ? '<button class="bt main" id="m0">Continue battle</button>' : ''}<button class="bt ${sv ? '' : 'main'}" id="m1">Play against bots</button><button class="bt" id="m2">Play with others</button><button class="bt" id="m3">${store.get('tut', 0) ? 'Tutorial' : 'Tutorial, start here'}</button><div class="two"><button class="bt" id="m4">How to play</button><button class="bt" id="m5">Settings</button></div>${native()?.quit ? '<button class="bt" id="m6">Quit</button>' : ''}<span class="ver">Version ${APP_VERSION}</span></div>`;
  $('menu').onclick = e => { const b = e.target.closest('button'); if (!b) return; initAudio(); sfx('click'); ({ m0: () => { game = new Game(ui, null, opt.name); game.lob = sv.lob; game.begin(JSON.parse(sv.s)); }, m1: () => { game = null; soloLobby(); }, m2: netScreen, m3: tutorial, m4: help, m5: settings, m6: () => native().quit() })[b.id]?.(); };
}
function soloLobby() { const g = new Game(ui, null, opt.name); lobbyGame = g; g.ui = { ...ui, lobby: lobbyScreen }; g.makeLobby(MAPS.some(m => m.id === store.get('map', '')) ? store.get('map') : 'fords', store.get('mode', 'duel')); }
let lobbyGame = null;
const LG = () => lobbyGame || game;
function netText() { const r = LG()?.room; return !r ? '' : r.state === 'online' ? 'Connected' : r.state === 'connecting' ? 'Connecting…' : 'Connection lost, trying again…'; }
function lobbyScreen() {
  const g = LG(); if (!g) return; const l = g.lob, host = g.host, net = !!g.room, hot = g.wantHot; $('menu').hidden = true; $('hud').hidden = true;
  if (!l) return dlg(`<h2>Joining…</h2><p class="dim" id="nst">${netText()}</p><div class="row" style="margin-top:14px"><button class="bt" id="lx">Cancel</button></div>`).querySelector('#lx').onclick = leaveLobby;
  const y = $('dlg').scrollTop, m = mapById(l.map), n = l.slots.length, modes = [['duel', '1 v 1'], ...(n > 2 ? [['teams', n > 4 ? '3 v 3' : '2 v 2'], ['ffa', 'Free for all']] : []), ['coop', 'Co-op against bots']], me = g.mySlot(), why = g.canStart();
  const head = net ? (g.room.kind === 'code' ? `<div class="row"><div><span class="dim">Room code</span><div class="big">${g.room.code}</div></div><span class="sp"></span><span class="dim" id="nst">${netText()}</span></div>` : `<div class="row"><div><span class="dim">Local game${host ? ', others can join at' : ''}</span>${host ? `<div class="big" style="letter-spacing:.02em;font-size:26px">${(g.room.info?.ips || []).join('<br>') || 'this device'}</div><span class="dim">Phones and computers without the app can open http://${g.room.info?.ips?.[0] || 'address'}:${LAN_PORT} in a browser.</span>` : ''}</div><span class="sp"></span><span class="dim" id="nst">${netText()}</span></div>`) : `<h2>${hot ? 'Pass and play' : 'Play against bots'}</h2>`;
  const slot = (s, i) => {
    const mine = i === me || (hot && s.kind === 'human'), can = host || mine, sw = `<button class="sw" style="--k:${hex(s.color)}" data-col="${i}" ${mine || (host && s.kind === 'ai') ? '' : 'disabled'} aria-label="Colour"></button>`, team = `<select data-team="${i}" ${can ? '' : 'disabled'} aria-label="Team">${Array.from({ length: n }, (_, t) => `<option value="${t}" ${s.team === t ? 'selected' : ''}>Team ${t + 1}</option>`).join('')}</select>`;
    const kinds = [['open', net ? 'Open' : 'Empty'], ...Object.entries(BONUS).map(([k, b]) => [k, `${k[0].toUpperCase() + k.slice(1)} bot${b ? `, ${Math.round(100 + b * 100)}% income` : ''}`]), ...(hot ? [['local', 'Player here']] : [])], cur = s.kind === 'ai' ? s.diff : s.kind === 'human' ? 'local' : 'open';
    const nm = s.kind === 'human' && !(hot && i) ? `<span class="nm">${esc(s.name)}${i === me ? ' <span class="dim">(you)</span>' : net ? ` <span style="color:${s.ready ? 'var(--ok)' : 'var(--dim)'}">${s.ready ? 'ready' : 'not ready'}</span>` : ''}</span>` : host ? `<select data-kind="${i}" aria-label="Seat">${kinds.map(([v, t]) => `<option value="${v}" ${cur === v ? 'selected' : ''}>${t}</option>`).join('')}</select>` : `<span class="nm dim">${s.kind === 'ai' ? `${esc(s.name)}, ${s.diff} bot` : 'Open seat'}</span>`;
    return `<div class="slot">${sw}${nm}${s.kind === 'open' || s.kind === 'closed' ? '<span></span>' : team}${host && net && s.kind === 'human' && i !== me ? `<button class="bt" style="min-height:38px;padding:4px 10px" data-kick="${i}">Remove</button>` : '<span></span>'}</div>`; };
  dlg(`${head}<h4>Players</h4>${host ? `<div class="row" style="margin-bottom:8px">${modes.map(([k, t]) => `<button class="bt ${l.mode === k ? 'on' : ''}" style="min-height:40px;padding:5px 13px" data-mode="${k}">${t}</button>`).join('')}</div>` : ''}${l.slots.map(slot).join('')}
    <h4>Map: ${m.name}</h4><div class="maps">${MAPS.map(q => `<button class="mp ${q.id === l.map ? 'on' : ''}" data-map="${q.id}" ${host ? '' : 'disabled'}><canvas width="244" height="152"></canvas>${q.name}<br><small>up to ${mapSeats(q)} players</small></button>`).join('')}</div>
    ${host ? `<h4>Rules</h4><div class="row">${net ? `<label class="row">Planning time <select id="ltm">${[[0, 'no limit'], [60, '1 minute'], [120, '2 minutes'], [180, '3 minutes'], [300, '5 minutes']].map(([v, t]) => `<option value="${v}" ${l.timer === v ? 'selected' : ''}>${t}</option>`).join('')}</select></label>` : ''}<label class="row">Combat lasts <select id="lln">${[3, 5, 8, 10].map(v => `<option value="${v}" ${l.len === v ? 'selected' : ''}>${v} seconds</option>`).join('')}</select></label><label class="row"><input type="checkbox" id="lsg" ${l.siege ? 'checked' : ''}> Buildings weaken after turn ${SIEGE_TURN}</label></div>` : `<p class="dim" style="margin-top:12px">${l.timer ? `Planning time ${l.timer} seconds. ` : ''}The host picks the map and starts the game.</p>`}
    <div class="row" style="margin-top:18px"><button class="bt" id="lx">${net ? 'Leave' : 'Back'}</button><span class="sp"></span><span class="dim">${host && why ? why : ''}</span>${host ? `<button class="bt main" id="lgo" ${why ? 'disabled' : ''}>Start battle</button>` : `<button class="bt ${l.slots[me]?.ready ? 'on' : 'main'}" id="lrd">${l.slots[me]?.ready ? 'Ready, waiting for the host' : 'I am ready'}</button>`}</div>`);
  const d = $('dlg'); d.scrollTop = y; d.querySelectorAll('.mp canvas').forEach((c, i) => drawMap(c, buildMap(MAPS[i].id)));
  d.onclick = e => { const b = e.target.closest('button'); if (!b || b.disabled) return; const D = b.dataset; sfx('click');
    if (D.mode) { store.set('mode', D.mode); g.setMode(D.mode); } else if (D.map) { l.map = D.map; store.set('map', D.map); g.resizeLobby(); if (mapSeats(mapById(l.map)) < 3 && (l.mode === 'teams' || l.mode === 'ffa')) l.mode = 'duel'; g.setMode(l.mode); if (hot) hotSeats(g); }
    else if (D.col !== undefined) { const i = +D.col, s = l.slots[i]; let c = s.color; for (let k = 0; k < 6; k++) { c = (c + 1) % 6; if (!l.slots.some(q => q !== s && q.color === c && (q.kind === 'human' || q.kind === 'ai'))) break; } if (host) { const o = l.slots.find(q => q !== s && q.color === c); if (o) o.color = s.color; s.color = c; g.changed(); } else g.room.send(null, { k: 'slot', color: c }); }
    else if (D.kick) { const s = l.slots[+D.kick]; g.room.send(s.id, { k: 'kick' }); l.slots[+D.kick] = { kind: 'open', team: s.team, color: s.color }; g.changed(); }
    else if (b.id === 'lx') leaveLobby(); else if (b.id === 'lgo') launch(g); else if (b.id === 'lrd') g.room.send(null, { k: 'slot', ready: !l.slots[me].ready }); };
  d.onchange = e => { const D = e.target.dataset, v = e.target.value; if (D.team !== undefined) { if (host) { l.slots[+D.team].team = +v; l.mode = ''; g.changed(); } else g.room.send(null, { k: 'slot', team: +v }); } if (D.kind !== undefined) { const i = +D.kind, o = l.slots[i]; l.slots[i] = v === 'open' ? { kind: 'open', team: o.team, color: o.color } : v === 'local' ? { kind: 'human', id: 'local' + i, name: 'Player ' + (i + 1), team: o.team, color: o.color, ready: true } : { ...g.bot(i, v), team: o.team, color: o.color, name: o.kind === 'ai' ? o.name : g.bot(i).name }; g.changed(); } if (e.target.id === 'ltm') { l.timer = +v; g.changed(); } if (e.target.id === 'lln') { l.len = +v; g.changed(); } if (e.target.id === 'lsg') { l.siege = e.target.checked; g.changed(); } };
}
function hotSeats(g) { const l = g.lob; if (l.slots[1].kind !== 'human') l.slots[1] = { kind: 'human', id: 'local1', name: 'Player 2', team: l.slots[1].team, color: l.slots[1].color, ready: true }; if (l.mode === 'duel' || !l.mode) l.slots[1].team = 1; l.slots[0].name = 'Player 1'; g.changed(); }
function launch(g) { if (!g.room && !native()) navigator.storage?.persist?.().catch(() => {}); game = g; lobbyGame = null; g.ui = ui; $('dlg').onclick = $('dlg').onchange = null; g.start(g.wantHot); }
function leaveLobby() { const g = LG(); $('dlg').onclick = $('dlg').onchange = null; g?.close(); lobbyGame = null; game = null; closeDlg(); if (!demo) startDemo(); menu(); }

let lanList = [];
function netScreen() {
  const nat = !!native()?.host, tls = location.protocol === 'https:'; lanList = [];
  dlg(`<div class="row"><h2 style="margin:0">Play with others</h2><span class="sp"></span><label class="row dim">Your name <input type="text" id="nn" maxlength="14" value="${esc(opt.name)}" style="width:150px"></label></div>
    <h4>Over the internet</h4><p class="dim">Works between any phones and computers. Nothing to set up.</p><div class="row" style="margin-top:8px"><button class="bt main" id="n1">Create a room</button><span class="dim">or</span><input type="text" id="nc" class="code" maxlength="6" placeholder="CODE" autocomplete="off" autocapitalize="characters" spellcheck="false" aria-label="Room code"><button class="bt" id="n2">Join</button></div>
    <h4>On the same Wi-Fi or network</h4>${nat ? '<div class="row"><button class="bt" id="n3">Host a local game</button></div><div id="nl" style="margin-top:8px"></div>' : `<p class="dim">${tls ? 'A page from the internet is not allowed to reach games on your own network. Type the address shown on the host\'s screen into the browser instead, like http://192.168.1.20:' + LAN_PORT + '.' : 'Hosting needs the Android or Linux app. From here you can join one by address.'}</p>`}${tls && !nat ? '' : '<div class="row" style="margin-top:8px"><input type="text" id="na" placeholder="Address, like 192.168.1.20" style="width:240px" inputmode="url" autocomplete="off"><button class="bt" id="n4">Join by address</button></div>'}
    <h4>On this device</h4><div class="row"><button class="bt" id="n5">Pass and play</button></div><p id="ne" style="color:var(--bad);margin-top:10px" role="alert"></p><div class="row"><button class="bt" id="n0">Back</button></div>`, true);
  const d = $('dlg'), name = () => { opt.name = $('nn').value.trim() || 'Commander'; saveOpt(); }, err = m => { if ($('ne')) $('ne').textContent = m; }, busy = (b, v) => d.querySelectorAll('button').forEach(q => { if (q.id !== 'n0') q.disabled = v; });
  const enter = async (room, label) => { name(); err(''); busy(0, true); $('ne').style.color = 'var(--dim)'; err(label); lobbyGame = null; const g = new Game({ ...ui, lobby: () => { if (g.phase === 'lobby') { lobbyGame = g; lobbyScreen(); } }, start: () => { game = g; lobbyGame = null; g.ui = ui; ui.start(); }, closed: (w, s) => { game = g; ui.closed(w, s); } }, room, opt.name); try { await room.open(opt.name); } catch (e) { room.onMessage = null; g.close(); if ($('ne')) { $('ne').style.color = 'var(--bad)'; busy(0, false); } return err(e.message || 'That did not work.'); } scanLan(null); lobbyGame = g; if (room.host) { g.makeLobby('keep', 'teams'); room.announce?.({ n: opt.name, m: 'waiting for players' }); } else { g.greet(); lobbyScreen(); } };
  $('n1').onclick = () => enter(new CodeRoom(makeCode(), true), 'Opening a room…'); $('n2').onclick = () => { const c = cleanCode($('nc').value); if (c.length !== 6) return err('A room code has six characters.'); enter(new CodeRoom(c, false), 'Looking for the room…'); }; $('nc').onkeydown = e => { if (e.key === 'Enter') $('n2').click(); };
  if (nat) $('n3').onclick = () => enter(new LanHost(), 'Opening the local game…'); if ($('n4')) $('n4').onclick = () => { const a = $('na').value.trim().replace(/^\w+:\/\//, '').replace(/\/.*$/, ''); if (!a) return err('Type the address shown on the host\'s screen.'); store.set('addr', a); enter(new LanGuest(a), 'Connecting…'); }; if ($('na')) $('na').value = store.get('addr', ''); $('n5').onclick = () => { name(); scanLan(null); const g = new Game({ ...ui, lobby: lobbyScreen }, null, opt.name); g.wantHot = true; lobbyGame = g; g.makeLobby('fords', 'duel'); hotSeats(g); }; $('n0').onclick = () => { scanLan(null); closeDlg(); menu(); };
  if (nat) { const draw = () => { const el = $('nl'); if (!el) return; const now = Date.now(); lanList = lanList.filter(l => now - l.at < 6000); el.innerHTML = lanList.map((l, i) => `<div class="lan"><span><b>${esc(l.n)}</b> <span class="dim">${esc(l.ip)}</span></span><button class="bt" data-j="${i}">Join</button></div>`).join('') || '<p class="dim">Looking for local games…</p>'; el.querySelectorAll('[data-j]').forEach(b => { b.onclick = () => enter(new LanGuest(lanList[+b.dataset.j].ip), 'Joining…'); }); }; scanLan((m, ip) => { const l = lanList.find(q => q.ip === ip); if (l) { l.at = Date.now(); l.n = m.n; } else { lanList.push({ ip, n: m.n, at: Date.now() }); draw(); } }); draw(); const iv = setInterval(() => { if (!$('nl')) return clearInterval(iv); draw(); }, 2500); }
}
function pauseMenu() {
  const net = !!game.room, team = net && game.sim.s.players.some((p, i) => i !== game.me && p.team === game.team);
  dlg(`<h2>Turn ${game.sim.s.turn}, ${game.sim.map.name}</h2><table><tr><th>Player</th><th>Team</th><th>Stations</th><th>Kills</th><th>Losses</th></tr>${game.sim.s.players.map((p, i) => { const c = game.sim.s.cfg.players[i]; return `<tr><td><span style="color:${hex(c.color)}">◆</span> ${esc(c.name)}${p.alive ? '' : ' (out)'}</td><td>${p.team + 1}</td><td>${game.sim.s.nodes.filter(n => n.owner === i).length}</td><td>${p.kills}</td><td>${p.lost}</td></tr>`; }).join('')}</table>
    <div class="row" style="margin-top:16px"><button class="bt main" id="p1">Back to the battle</button>${game.lastTurn && game.phase !== 'run' ? '<button class="bt" id="p2">Replay last turn</button>' : ''}${team ? '<button class="bt" id="p6">Mark a spot for allies</button>' : ''}<button class="bt" id="p3">Settings</button><button class="bt" id="p4">How to play</button>${game.phase === 'plan' && !game.out ? '<button class="bt" id="p8">Surrender</button>' : ''}<button class="bt" id="p5">Leave</button></div>`, true);
  $('dlg').onclick = e => { const id = e.target.closest('button')?.id; if (!id) return; sfx('click'); ({ p1: closeDlg, p2: startReplay, p3: () => settings(true), p4: () => help(true), p6: () => { closeDlg(); pingMode = true; hint('Tap the map to mark a spot'); }, p8: () => { if (e.target.dataset.sure) { closeDlg(); draft = { ...blank(), quit: 1 }; game.lock(draft); syncHud(); } else { e.target.dataset.sure = 1; e.target.textContent = 'Tap again to surrender'; } }, p5: () => { $('dlg').onclick = null; toMenu(); } })[id]?.(); };
}
/** Everything the game keeps on this device, as text: the battle in progress, settings, tutorial progress. */
function exportData() { const data = {}; try { for (let i = 0; i < localStorage.length; i++) { const k = localStorage.key(i); if (k.startsWith('cm_')) data[k] = localStorage.getItem(k); } } catch { /* storage is off */ } return JSON.stringify({ app: 'countermand', v: VERSION, saved: new Date().toISOString(), data }); }
/** Puts an exported file back. Returns what went wrong, or ''. */
function importData(text) {
  let j; try { j = JSON.parse(text); } catch { j = null; }
  if (!j || j.app !== 'countermand' || !j.data || typeof j.data !== 'object') return 'That is not a Countermand save file.';
  if (j.v > VERSION) return 'That save comes from a newer version of the game. Update first.';
  try { for (const [k, v] of Object.entries(j.data)) if (/^cm_\w+$/.test(k) && typeof v === 'string' && v.length < 4e6) localStorage.setItem(k, v); } catch { return 'This browser would not store the save.'; }
  return '';
}
function saveFile(name, text) {
  if (native()?.saveText) return native().saveText(name, text);
  const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: 'application/json' })); a.download = name; document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 10000);
}
function settings(inGame) {
  const back = () => { $('dlg').oninput = null; if (inGame === true) pauseMenu(); else { closeDlg(); menu(); } }, web = !native(), full = web && document.fullscreenEnabled;
  dlg(`<h2>Settings</h2><div class="set"><label for="s1">Graphics</label><select id="s1"><option value="0">Low, for older phones</option><option value="1">Medium</option><option value="2">High, with glow</option></select>
    <label for="s8">Lower graphics by itself when the device struggles</label><input type="checkbox" id="s8"><label for="s2">Effects volume</label><input type="range" id="s2" min="0" max="1" step=".05"><label for="s3">Music volume</label><input type="range" id="s3" min="0" max="1" step=".05">
    ${navigator.vibrate ? '<label for="s9">Vibrate on orders</label><input type="checkbox" id="s9">' : ''}<label for="s4">Shake the camera on explosions</label><input type="checkbox" id="s4"><label for="s5">Always show health bars</label><input type="checkbox" id="s5"><label for="s7">Show an overview map</label><input type="checkbox" id="s7">${full ? '<label for="s10">Full screen</label><input type="checkbox" id="s10">' : ''}</div>
    <h4>Saved battle and settings</h4><p class="dim" id="sst">${web ? 'Kept in this browser, on this device.' : 'Kept on this device.'}</p><div class="row" style="margin-top:8px"><button class="bt" id="sex">Export to a file</button><button class="bt" id="sim">Import from a file</button><input type="file" id="sfl" accept=".json,application/json" hidden></div><p id="ser" style="margin-top:8px" role="status"></p>
    <h4>Relay servers for room codes</h4><p class="dim">Everyone in a room needs at least one in common. Leave this alone unless you run your own MQTT relay.</p><input type="text" id="s6" style="width:100%;margin-top:6px" value="${esc(relays().join(', '))}" spellcheck="false" aria-label="Relay servers"><div class="row" style="margin-top:16px"><button class="bt main" id="sx">Done</button></div>`, true);
  $('dlg').onclick = null; $('s1').value = opt.quality; $('s2').value = opt.sfx; $('s3').value = opt.music; $('s4').checked = opt.shake; $('s5').checked = opt.bars; $('s7').checked = opt.map; $('s8').checked = opt.auto; if ($('s9')) $('s9').checked = opt.haptic; if (full) $('s10').checked = !!document.fullscreenElement;
  if (web) navigator.storage?.persisted?.().then(ok => { if ($('sst')) $('sst').textContent = ok ? 'Kept in this browser, on this device. The browser has agreed not to clear it by itself.' : 'Kept in this browser, on this device. Clearing site data removes it, and some browsers clear sites that go unused for a while, so export a copy of anything you want to keep.'; }).catch(() => {});
  $('dlg').oninput = e => { const v = e.target.value, id = e.target.id, on = e.target.checked; if (id === 'sfl') return; if (id === 's2') opt.sfx = +v; if (id === 's3') opt.music = +v; if (id === 's4') opt.shake = on; if (id === 's5') opt.bars = on; if (id === 's7') opt.map = on; if (id === 's8') opt.auto = on; if (id === 's9') { opt.haptic = on; buzz(20); } if (id === 's10') (on ? document.documentElement.requestFullscreen() : document.exitFullscreen()).catch(() => {}); if (id === 's6') try { v.trim() ? localStorage.setItem('cm_relays', v.trim()) : localStorage.removeItem('cm_relays'); } catch { /* ignore */ } setVolume(opt.sfx, opt.music); if (R) R.opts.shake = opt.shake; if (id === 's2') sfx('select'); if (id === 's1' && +v !== opt.quality) { opt.quality = +v; remake(); } saveOpt(); };
  const say = (t, bad) => { $('ser').textContent = t; $('ser').style.color = bad ? 'var(--bad)' : 'var(--ok)'; };
  $('sex').onclick = () => { saveFile(`countermand-save-${new Date().toISOString().slice(0, 10)}.json`, exportData()); say(store.get('save', null) ? 'Exported the battle in progress and your settings.' : 'Exported your settings. There is no battle in progress.'); };
  $('sim').onclick = () => $('sfl').click();
  $('sfl').onchange = async e => { const f = e.target.files[0]; if (!f) return; if (f.size > 6e6) return say('That file is too big to be a save.', true); const why = importData(await f.text()); if (why) return say(why, true); say('Imported. Restarting…'); setTimeout(() => location.reload(), 500); };
  $('sx').onclick = back;
}
function help(inGame) {
  const row = t => `<tr><td>${T[t].name}</td><td>${T[t].cost}</td><td>${T[t].desc}${VEHICLE_NEEDS[t] ? ` Needs the ${upById('factory', VEHICLE_NEEDS[t]).name} upgrade.` : ''}</td></tr>`;
  dlg(`<div class="help"><h2>How to play</h2><p>Destroy the enemy headquarters. Everyone plans at the same time without seeing the other side's orders. Then all orders play out together.</p>
    <h4>Economy</h4><ul><li>You get 100 energy per turn, plus <b>100 for every power station</b> you hold.</li><li>A unit that stands next to a station takes it after two seconds without enemies around. It stays yours when you leave.</li><li>Structures go on the <b>concrete pads</b> around your HQ and the stations you hold.</li><li>Vehicles come from a <b>Vehicle Factory</b>, one per factory and turn. Its rally path tells them where to go.</li></ul>
    <h4>Ground</h4><ul><li><b>Cliffs</b> block walking and sight. Artillery, rockets, fire and missiles go over them.</li><li><b>Water, lava and gaps</b> stop walkers. Flyers and hover tanks cross.</li><li><b>Trees</b> hide ground units until they fire or an enemy is within two tiles.</li><li><b>Rubble</b> gives a 35% chance that a direct shot from further away misses.</li><li>You see the enemy HQ and heavy A.R.M. vehicles from anywhere. Everything else needs someone close by.</li></ul>
    <h4>Units</h4><table><tr><th>Unit</th><th>Cost</th><th>What it does</th></tr>${[...STRUCTURES, ...VEHICLES].map(row).join('')}</table>
    <h4>Specials</h4><table>${Object.entries(SPECIALS).map(([t, s]) => `<tr><td>${T[t].name}</td><td>${s.name}</td><td>${s.desc}${s.need && UP[t].find(u => u.id === s.need) ? '. Needs an upgrade' : ''}</td></tr>`).join('')}</table>
    <h4>Controls</h4><table><tr><th></th><th>Touch</th><th>Mouse and keyboard</th></tr><tr><td>Move</td><td>Drag a path from the unit, or select it and tap</td><td>The same, or right click. Shift adds a stop</td></tr><tr><td>Change a path</td><td colspan="2">Drag one of its round stops</td></tr><tr><td>Attack or follow</td><td colspan="2">End the path on an enemy or a friend. Hold still there to switch between the unit and its tile</td></tr><tr><td>Select several</td><td>Hold the circle button and drag a box, or tap it first</td><td>Drag a box. Shift adds</td></tr><tr><td>Groups</td><td>Hold 1, 2 or 3 and drag a box. Tap to select</td><td>Ctrl+1 to 3, then 1 to 3</td></tr><tr><td>Upgrade</td><td colspan="2">Double tap a unit, or use the Upgrade button</td></tr><tr><td>Camera</td><td>Drag, pinch, twist</td><td>WASD or right drag, wheel or R and F, Q and E to turn</td></tr><tr><td>Keys</td><td></td><td>Z build, X upgrade, C special, Space execute, Backspace undo, G fire at a tile, Delete clear orders, Tab next idle unit, H home</td></tr></table></div><div class="row" style="margin-top:14px"><button class="bt main" id="hx">Done</button></div>`, true);
  $('dlg').onclick = null; $('hx').onclick = () => { if (inGame === true) pauseMenu(); else { closeDlg(); menu(); } };
}
function overScreen() {
  const s = game.sim.s, won = s.over === game.team, watch = game.me < 0 || game.hotseat, net = game.room; sfx(won || watch ? 'win' : 'lose'); if (tut) { tut = null; $('tut').hidden = true; } const names = s.cfg.players.filter(p => p.team === s.over).map(p => p.name).join(' and ');
  dlg(`<h2 style="font-size:34px;color:${s.over < 0 ? 'var(--tx)' : hex(s.cfg.players.find(p => p.team === s.over).color)}">${s.over < 0 ? 'Nobody is left standing' : watch ? `${esc(names)} won` : won ? 'You won' : 'You lost'}</h2><p class="dim">${s.over >= 0 && !watch && !won ? `${esc(names)} took the field on turn ${s.turn}.` : `It took ${s.turn} turns.`}</p><table style="margin-top:12px"><tr><th>Player</th><th>Kills</th><th>Losses</th><th>Built</th></tr>${s.players.map((p, i) => `<tr><td><span style="color:${hex(s.cfg.players[i].color)}">◆</span> ${esc(s.cfg.players[i].name)}</td><td>${p.kills}</td><td>${p.lost}</td><td>${p.built}</td></tr>`).join('')}</table>
    <div class="row" style="margin-top:16px">${net ? (game.host ? '<button class="bt main" id="o1">Back to the room</button>' : '<span class="dim">The host can open the room again.</span>') : '<button class="bt main" id="o1">Play again</button>'}<button class="bt" id="o2">Replay the last turn</button><button class="bt" id="o3">Main menu</button></div>`);
  $('dlg').onclick = e => { const id = e.target.closest('button')?.id; if (!id) return; if (id === 'o2') return startReplay(); $('dlg').onclick = null; if (id === 'o3') return toMenu(); if (net) { game.backToLobby(); lobbyScreen(); } else { const g = game, lob = g.lob, hot = g.hotseat; game = null; startDemo(); const n = new Game({ ...ui, lobby: lobbyScreen }, null, opt.name); n.wantHot = hot; n.lob = lob; const me = lob.slots.find(q => q.kind === 'human'); if (me) me.id = myId; lobbyGame = n; lobbyScreen(); } };
}

// ------------------------------------------------------------------ tutorial
const made = t => game.sim.s.ents.some(e => my(e) && e.t === t);
const TUT = [
  ['Your headquarters', 'Lose this building and you lose the battle. Drag empty ground to move the view, pinch or scroll to zoom.', null],
  ['Build a factory', 'Vehicles come from a factory. Press Build, pick one of the green pads and choose Vehicle Factory.', () => draft.builds.some(b => b[0] === 'factory') || made('factory')],
  ['Execute the turn', 'Everything you plan happens when you press Execute turn. The other side\'s orders play out at the same moment.', () => game.sim.s.turn > 1 || game.phase === 'run'],
  ['Order a tank', 'Select the factory and pick the Walker Tank. A factory makes one vehicle per turn.', () => Object.values(draft.units).some(u => u.make) || made('tank')],
  ['Give it somewhere to go', 'Drag from the factory to a power station, the pylon with the spinning rings. New vehicles follow that path.', () => game.sim.s.ents.some(e => my(e) && (e.t === 'factory' || T[e.t].speed) && (draft.units[e.id]?.p?.length || e.path.length))],
  ['Take the station', 'Keep a tank next to it for two seconds. Drag from a tank to draw its path. The bright part is what it covers this turn.', () => game.sim.s.nodes.some(n => n.owner === game.me)],
  ['More energy, more pads', 'Each station gives 100 energy per turn and opens six pads around it. Now upgrade something: double tap a unit, or press Upgrade.', () => draft.ups.length > 0 || game.sim.s.ents.some(e => my(e) && e.up.length)],
  ['Finish them', 'Take more stations, keep your vehicles together, then end their paths on the enemy HQ. Good luck.', null],
];
function tutorial() { const g = new Game(ui, null, opt.name); game = g; g.makeLobby('fords', 'duel'); g.lob.slots[1].diff = 'easy'; g.start(); tut = { i: 0 }; store.set('tut', 1); tutShow(); }
function tutShow() { const [t, x, c] = TUT[tut.i]; $('tut').hidden = false; $('tut').innerHTML = `<b>${t}</b>${typeof x === 'function' ? x() : x}<div class="row">${c ? '' : `<button class="bt main" id="t1">${tut.i === TUT.length - 1 ? 'Got it' : 'Next'}</button>`}<button class="bt" id="t2">Skip tutorial</button></div>`; if ($('t1')) $('t1').onclick = tutNext; $('t2').onclick = () => { tut = null; $('tut').hidden = true; }; if (tut.i === TUT.length - 1) $('t2').hidden = true; }
function tutNext() { sfx('capture'); if (++tut.i >= TUT.length) { tut = null; $('tut').hidden = true; } else tutShow(); }
function tutStep() { const c = TUT[tut.i][2]; if (c && c()) tutNext(); }

// ------------------------------------------------------------------ start
function make() { let cv = $('cv'); if (R) { const n = cv.cloneNode(); cv.replaceWith(n); R.dispose(); cv = n; } R = new Renderer(cv, { quality: opt.quality, shake: opt.shake }); R.onStep = (k, x, z) => sound(k === 'mech' ? 'step' : 'tick', x, z); bindInput(cv); }
function remake() { const r = R.rig, s = sim(); make(); if (s) { R.load(s); Object.assign(R.rig, r); thumbs = {}; mm = null; } }
addEventListener('resize', () => R?.resize());
document.addEventListener('visibilitychange', () => suspend(document.hidden));
window.__back = () => { // Android back button
  if (!$('dlg').hidden) { if ($('dlg').dataset.esc) { closeDlg(); if (!game) menu(); } else if (lobbyGame) leaveLobby(); return true; } if (mode || aiming || menuOf) { mode = null; setMode(null); return true; } if (sel.size && game) { select([]); return true; } if (game) { pauseMenu(); return true; } return false; };
make(); bindHud(); startDemo(); menu();
if (/^http:$/.test(location.protocol) && location.port === String(LAN_PORT)) { netScreen(); $('na').value = location.host; } // opened from a host's address
if (!window.__still) requestAnimationFrame(loop);
if ('serviceWorker' in navigator && !native() && document.querySelector('link[rel=manifest]')) navigator.serviceWorker.register('sw.js').catch(() => { /* still works without */ });
window.__cmd = { hex: { dist, around: (x, y) => disc(x, y, 1).filter(q => q[0] !== x || q[1] !== y) }, exportData, importData, set speed(v) { speed = v; },  get game() { return game; }, get R() { return R; }, get draft() { return draft; }, get lobby() { return LG(); }, get demo() { return demo; }, get sel() { return sel; }, get menuOf() { return menuOf; }, get mode() { return mode; }, frame, select, setMode, build, upgrade, execute, orderMove, orderTarget, tap, undo, special, opt, mapById, Sim, ai: aiOrders, freePads, hexAt: (x, y) => { const p = R.project(wx(planeX(x, y)), 0, wx(planeY(y))); return [p[0], p[1]]; } };
