// The battle simulation. Every player runs this same code on the same orders and gets the same result, so
// only orders travel over the network. Rules that keep it that way:
//   - no Math.random, Math.sin/cos/atan2 or Date in here (their results can differ between devices);
//     chance comes from the match's own random numbers (roll)
//   - rules use whole tiles; positions between tiles only matter for drawing
//   - damage is collected and applied at the end of each step, so two units can destroy each other
//   - fields starting with _ are caches, rebuilt on load and never sent or hashed
import {
  T, UP, upById, SPECIALS, ORBITAL, TPS, ACTION, START_ENERGY, BASE_INCOME, NODE_INCOME, CAPTURE_TICKS, SIEGE_TURN,
  DODGE, BURN, VEHICLES, VEHICLE_NEEDS,
} from './data.js';
import { buildMap, TILE } from './maps.js';
import { around, planeX, planeY, dist, line, disc } from './hex.js';

export function newState(cfg) {
  const map = buildMap(cfg.mapData || cfg.map);
  const st = {
    v: 2, cfg, turn: 1, tick: 0, nextId: 1, over: null, rng: (cfg.seed >>> 0) || 1,
    players: cfg.players.map(p => ({ energy: START_ENERGY, alive: true, team: p.team, kills: 0, lost: 0, built: 0 })),
    nodes: map.nodes.map(([x, y]) => ({ x, y, owner: -1, cap: 0, by: -1 })),
    ents: [], projs: [], strikes: [], fires: [],
  };
  const sim = new Sim(st);
  cfg.players.forEach((p, i) => sim.spawn('hq', i, ...map.starts[p.seat]));
  sim.refresh();
  return st;
}

export class Sim {
  constructor(state) {
    this.s = state;
    this.map = buildMap(state.cfg.mapData || state.cfg.map);
    this.w = this.map.w; this.h = this.map.h; this.t = this.map.t;
    this.ticks = Math.round((state.cfg.len || ACTION) * TPS); // steps per action phase
    this.ev = [];           // things that happened, for graphics and sound
    this.vcache = new Map(); this.hits = [];
    this.refresh();
  }
  static clone(state) { return JSON.parse(Sim.pack(state)); }
  static pack(state) { return JSON.stringify(state, (k, v) => k[0] === '_' ? undefined : v); }
  refresh() {
    this.byId = new Map();
    for (const e of this.s.ents) { this.byId.set(e.id, e); e._s = null; }
    this.teams = [...new Set(this.s.players.map(p => p.team))];
    this.occupancy(); this.updateVision();
  }
  hash() {
    let h = 2166136261; const add = v => { h ^= v | 0; h = Math.imul(h, 16777619); };
    add(this.s.turn); add(this.s.rng);
    for (const p of this.s.players) { add(p.energy); add(p.alive ? 1 : 0); }
    for (const n of this.s.nodes) add(n.owner + 2);
    for (const e of this.s.ents) { add(e.id); add(e.x * 100 + e.y); add(Math.round(e.hp * 100)); add(Math.round(e.sh * 100)); add(e.up.length); }
    return h >>> 0;
  }
  /** The match's random numbers: 0 to 1, the same on every device. */
  roll() { let r = this.s.rng; r ^= r << 13; r ^= r >>> 17; r ^= r << 5; this.s.rng = r >>> 0; return (r >>> 0) / 4294967296; }

  // --- lookups ---
  key(x, y) { return y * this.w + x; }
  inside(x, y) { return x >= 0 && y >= 0 && y < this.h && x < this.w && this.t[y * this.w + x] !== TILE.OUT; }
  tile(x, y) { return this.inside(x, y) ? this.t[y * this.w + x] : TILE.OUT; }
  teamOf(e) { return this.s.players[e.o].team; }
  walk(k, air) { const c = this.t[k]; return c !== TILE.OUT && c !== TILE.ROCK && (air || c !== TILE.WATER); }
  posX(e) { return e.nx >= 0 ? planeX(e.fx, e.fy) + (planeX(e.nx, e.ny) - planeX(e.fx, e.fy)) * e.pr : planeX(e.x, e.y); }
  posY(e) { return e.nx >= 0 ? planeY(e.fy) + (planeY(e.ny) - planeY(e.fy)) * e.pr : planeY(e.y); }
  dist(a, b) { return dist(a.x, a.y, b.x, b.y); }
  /** Who stands where. Rebuilt every step; a unit on the move holds both tiles. */
  occupancy() {
    const n = this.w * this.h; this.gnd = new Int32Array(n); this.air = new Int32Array(n);
    for (const nd of this.s.nodes) this.gnd[this.key(nd.x, nd.y)] = -1;
    for (const e of this.s.ents) if (!e.dead) { const g = T[e.t].cls === 'a' ? this.air : this.gnd; if (e.nx >= 0) g[this.key(e.nx, e.ny)] = e.id; g[this.key(e.x, e.y)] = e.id; }
  }
  /** Final numbers for a unit after its upgrades. */
  stats(e) {
    if (e._s) return e._s;
    const b = T[e.t], s = { hp: b.hp, shield: b.shield || 0, armor: b.armor, speed: b.speed || 0, sight: b.sight, heal: b.heal || 0, healR: b.healR || 0, w: b.w ? { area: 0, ...b.w } : null, w2: null, f: {} };
    for (const id of e.up) {
      const { fx } = upById(e.t, id); if (fx.f) s.f[fx.f] = 1;
      for (const k of ['hp', 'shield', 'armor', 'sight', 'heal', 'healR', 'speed']) if (fx[k]) s[k] += fx[k];
      if (s.w) { if (fx.dmg) s.w.dmg *= fx.dmg; if (fx.flat) s.w.dmg += fx.flat; if (fx.cd) s.w.cd *= fx.cd; for (const k of ['range', 'area', 'n']) if (fx[k]) s.w[k] = (s.w[k] || 0) + fx[k]; }
    }
    if (s.f.wide) s.w.cone = 0.2;
    if (s.f.chest) s.w2 = { kind: 'shell', dmg: 14, range: 3, cd: 1, hi: 1, lo: 1, area: 0 };
    return e._s = s;
  }

  // --- costs and permissions (the interface asks these too) ---
  income(pid) {
    const p = this.s.players[pid]; if (!p.alive) return 0;
    let v = BASE_INCOME + NODE_INCOME * this.s.nodes.filter(n => n.owner === pid).length;
    for (const e of this.s.ents) if (e.o === pid && e.up.includes('react')) v += e.t === 'hq' ? 75 : 50;
    return Math.round(v * (1 + (this.s.cfg.players[pid].bonus || 0)));
  }
  canUpgrade(e, id, extra = []) {
    const u = UP[e.t] && upById(e.t, id), have = [...e.up, ...extra];
    if (!u || have.includes(id) || (u.req && !have.includes(u.req))) return false;
    return !UP[e.t].some(o => have.includes(o.id) && (o.ex === id || u.ex === o.id));
  }
  /** Structures go on empty pads that belong to a base or power station you hold. */
  canPlace(pid, type, x, y, taken) {
    if (!this.inside(x, y) || T[type]?.cls !== 's' || type === 'hq') return false;
    const k = this.key(x, y), z = this.map.zone[k]; if (!z || this.gnd[k] || (taken && taken.has(k))) return false;
    if (z[0] === 'node') return this.s.nodes[z[1]].owner === pid;
    return this.s.cfg.players[pid].seat === z[1] && this.s.players[pid].alive;
  }
  /** Why a factory can't build this vehicle right now, or ''. `more` counts A.R.M. units already ordered this turn. */
  whyNot(pid, f, type, ups = [], more = 0) {
    if (!f || f.o !== pid || f.t !== 'factory') return 'Needs a Vehicle Factory';
    const need = VEHICLE_NEEDS[type]; if (need && !f.up.includes(need) && !ups.includes(need)) return `Needs ${upById('factory', need).name}`;
    if (T[type].arm && this.s.ents.filter(e => e.o === pid && T[e.t].arm).length + more > 0) return 'Only one A.R.M. unit at a time';
    return '';
  }
  orbitalCost(e) { return ORBITAL.cost - (e.up.includes('link') ? 100 : 0); }
  specialReady(e, extra = []) { const sp = SPECIALS[e.t]; return !!sp && !(e.sc > 0) && (!sp.need || e.up.includes(sp.need) || extra.includes(sp.need)); }
  /** Free tile next to a factory, closest to where its vehicles are meant to go. */
  exit(f, type, rally) {
    const air = T[type].cls === 'a', g = air ? this.air : this.gnd, to = rally || this.enemyHq(f.o) || [f.x, f.y]; let best = null, bs = 1e9;
    for (const [x, y] of disc(f.x, f.y, 2)) { if (!this.inside(x, y)) continue; const k = this.key(x, y); if (g[k] || !this.walk(k, air) || (this.t[k] === TILE.WATER && !air)) continue; if (air) { const o = this.gnd[k], b = o > 0 ? this.byId.get(o) : null; if (o < 0 || (b && T[b.t].cls === 's')) continue; } const s = dist(x, y, f.x, f.y) * 100 + (this.t[k] === TILE.PAD ? 30 : 0) + dist(x, y, to[0], to[1]); if (s < bs) { bs = s; best = [x, y]; } }
    return best;
  }
  enemyHq(pid) { let b = null, d = 1e9; const me = this.s.ents.find(e => e.t === 'hq' && e.o === pid); for (const e of this.s.ents) if (e.t === 'hq' && this.s.players[e.o].team !== this.s.players[pid].team) { const q = me ? this.dist(me, e) : 0; if (q < d) { d = q; b = [e.x, e.y]; } } return b; }

  spawn(t, o, x, y) {
    const e = { id: this.s.nextId++, t, o, x, y, fx: x, fy: y, nx: -1, ny: -1, pr: 0, hp: 0, sh: 0, up: [], cd: 0, cd2: 0, path: [], tgt: 0, rt: [], wt: 0, sp: 0, sc: 0, stun: 0, slow: 0, burn: 0, rev: 0, dead: 0, _s: null };
    e.hp = this.stats(e).hp; e.sh = this.stats(e).shield;
    this.s.ents.push(e); this.byId.set(e.id, e); (T[t].cls === 'a' ? this.air : this.gnd)[this.key(x, y)] = e.id;
    return e;
  }

  // --- turn start: orders ---
  /**
   * bundle[pid] = { ups: [[id, upgrade]], builds: [[type, x, y]], units: { id: { p, t, g, sp, make } } }
   *   p: waypoints (for a factory: its rally path), t: unit to attack, or to follow if it is a friend,
   *   g: tile to fire at, sp: 1 or [x, y] for the special, make: vehicle a factory builds this turn
   */
  begin(bundle) {
    const s = this.s, n = s.players.length; s.tick = 0;
    for (let i = 0; i < n; i++) {
      const pid = (i + s.turn) % n, o = bundle[pid], p = s.players[pid];
      if (!o || !p.alive) continue;
      if (o.quit) { this.eliminate(pid); s.ents = s.ents.filter(e => !e.dead); continue; }
      for (const [id, up] of o.ups || []) {
        const e = this.byId.get(id); if (!e || e.o !== pid || !this.canUpgrade(e, up)) continue;
        const u = upById(e.t, up); if (p.energy < u.cost) continue; p.energy -= u.cost;
        const a = this.stats(e); e.up.push(up); e._s = null; const b = this.stats(e); e.hp += b.hp - a.hp; e.sh += b.shield - a.shield;
        this.ev.push({ k: 'upgrade', id });
      }
      for (const [type, x, y] of o.builds || []) { // only its owner can use a pad, so nobody can be beaten to one
        if (!this.canPlace(pid, type, x, y) || p.energy < T[type].cost) continue;
        p.energy -= T[type].cost; p.built++; this.ev.push({ k: 'build', id: this.spawn(type, pid, x, y).id });
      }
      for (const key of Object.keys(o.units || {}).sort((a, b) => a - b)) {
        const e = this.byId.get(+key), u = o.units[key]; if (!e || e.o !== pid) continue;
        if (u.p) { e.path = u.p.slice(0, 24).filter(q => this.inside(q[0], q[1])).map(q => [q[0], q[1]]); e.rt = []; e.wt = 0; e.tgt = 0; e.g = null; }
        if (u.t !== undefined) { e.tgt = u.t | 0; e.g = null; e.rt = []; if (!u.p) e.path = []; }
        if (u.g && this.inside(u.g[0], u.g[1])) { e.g = [u.g[0], u.g[1]]; e.tgt = 0; e.path = []; e.rt = []; }
        if (u.sp && this.specialReady(e)) this.startSpecial(e, u.sp, p);
        if (u.make && VEHICLES.includes(u.make) && !this.whyNot(pid, e, u.make) && p.energy >= T[u.make].cost) {
          const to = this.exit(e, u.make, e.path[0]);
          if (to) { p.energy -= T[u.make].cost; p.built++; const v = this.spawn(u.make, pid, ...to); v.path = e.path.map(q => [...q]); this.ev.push({ k: 'build', id: v.id, from: e.id }); }
        }
      }
    }
    this.occupancy(); this.updateVision();
  }
  startSpecial(e, sp, p) {
    const d = SPECIALS[e.t];
    if (d.id === 'orbital') {
      const c = this.orbitalCost(e); if (!Array.isArray(sp) || p.energy < c || !this.inside(sp[0], sp[1])) return;
      p.energy -= c; this.s.strikes.push({ x: sp[0], y: sp[1], by: e.id, o: e.o }); this.ev.push({ k: 'paint', x: planeX(sp[0], sp[1]), y: planeY(sp[1]), tx: sp[0], ty: sp[1], id: e.id });
    }
    if (d.id === 'over') { e.sh += 50; this.ev.push({ k: 'over', id: e.id }); }
    e.sp = 1; e.sc = d.cd + 1;
  }

  // --- one step of the action phase ---
  step() {
    const s = this.s; this.ev = []; this.hits = [];
    this.occupancy();
    // who goes first alternates, so nobody always wins the race for a tile
    const order = s.turn % 2 ? s.ents : s.ents.slice().reverse();
    for (const e of order) {
      if (e.rev > 0) e.rev--; if (e.slow > 0) e.slow--;
      if (e.burn > 0) { e.burn--; if (e.burn % 10 === 0) this.hits.push([e, BURN / 2 * (e.hot ? 2 : 1), e.bo, 9]); }
      if (e.stun > 0) { e.stun--; continue; }
      if (T[e.t].speed) this.move(e);
      if (this.stats(e).heal) this.heal(e);
      if (this.stats(e).w) this.fight(e);
      if (e.sp && e.t === 'mech') this.shockwave(e);
    }
    this.projectiles(); this.burning();
    for (const k of s.strikes) this.orbital(k);
    this.applyHits(); this.capture();
    if (s.tick % 3 === 0) this.updateVision();
    s.tick++; return this.ev;
  }
  /** After the last step: income, cooldowns, clean-up. */
  end() {
    const s = this.s; s.players.forEach((p, i) => { p.energy += this.income(i); }); s.strikes = [];
    for (const e of s.ents) {
      const m = this.stats(e).shield; e.sh = Math.min(m, Math.max(0, e.sh) + m * 0.25); // shields recover a quarter each turn
      e.sp = 0; if (e.sc > 0) e.sc--;
      if (e.tgt && !this.byId.has(e.tgt)) e.tgt = 0;
      if (e.g && T[e.t].speed) e.g = null;
    }
    s.turn++; s.tick = 0; this.occupancy(); this.updateVision();
  }

  // --- movement ---
  pace(e) { let v = this.stats(e).speed / (ACTION * TPS); if (e.sp && e.t === 'hover') v *= 1.7; if (e.slow > 0) v *= 0.45; return v; }
  move(e) {
    if (e.nx >= 0) {
      const was = e.pr; e.pr += this.pace(e);
      if (was < 0.5 && e.pr >= 0.5) { e.x = e.nx; e.y = e.ny; } // it counts as being on the next tile from halfway on
      if (e.pr < 1) return;
      const carry = e.pr - 1; e.fx = e.x; e.fy = e.y; e.nx = e.ny = -1; e.pr = 0;
      if (this.t[this.key(e.x, e.y)] === TILE.TELE && e.rt.length && e.rt[0] === this.map.tele[this.key(e.x, e.y)]) this.warp(e);
      if (this.next(e)) e.pr = Math.min(carry, 0.4);
      return;
    }
    this.next(e);
  }
  warp(e) { // step through a teleporter, unless something is standing at the far end
    const k = e.rt[0], g = T[e.t].cls === 'a' ? this.air : this.gnd; if (g[k]) return;
    this.ev.push({ k: 'warp', x: planeX(e.x, e.y), y: planeY(e.y), tx: planeX(k % this.w, (k - k % this.w) / this.w), ty: planeY((k - k % this.w) / this.w), id: e.id, o: e.o });
    e.rt.shift(); e.x = e.fx = k % this.w; e.y = e.fy = (k - e.x) / this.w; g[k] = e.id;
  }
  friend(id, e) { const b = this.byId.get(id); return !!b && T[b.t].cls !== 's' && this.teamOf(b) === this.teamOf(e); }
  /** Picks the next tile. True if the unit is on its way. */
  next(e) {
    const g = T[e.t].cls === 'a' ? this.air : this.gnd; let gx, gy, reach = 0;
    if (e.g) return false;
    if (e.tgt) {
      const t = this.byId.get(e.tgt); if (!t || t.dead) { e.tgt = 0; e.rt = []; return false; }
      const w = this.stats(e).w, own = this.teamOf(t) === this.teamOf(e);
      if (!own && w && this.sees(this.teamOf(e), t) && this.inReach(e, w, t)) { e.rt = []; return this.settle(e, g); }
      gx = t.x; gy = t.y; reach = 1;
      if (own && dist(e.x, e.y, gx, gy) <= 1) { e.rt = []; return this.settle(e, g); }
      if (e.rt.length && (this.s.tick + e.id) % 12 === 0) e.rt = [];
    } else {
      while (e.path.length && e.path[0][0] === e.x && e.path[0][1] === e.y) { e.path.shift(); e.rt = []; }
      if (!e.path.length) return this.settle(e, g);
      [gx, gy] = e.path[0];
      // someone friendly is parked on the last tile: next to them is close enough
      if (e.path.length === 1 && dist(e.x, e.y, gx, gy) === 1) { const b = g[this.key(gx, gy)]; if (b && b !== e.id && (b < 0 || this.friend(b, e) && this.byId.get(b).nx < 0 && !this.byId.get(b).path.length)) { e.path = []; e.rt = []; return this.settle(e, g); } }
    }
    if (!e.rt.length) {
      e.rt = this.route(e, gx, gy, reach, e.wt > 0);
      if (!e.rt.length) { if (!e.tgt && !e.wt) e.path.shift(); e.wt = 0; return false; }
    }
    const k = e.rt[0], here = this.key(e.x, e.y);
    if (this.map.tele[here] === k && this.t[here] === TILE.TELE && dist(e.x, e.y, k % this.w, (k - k % this.w) / this.w) > 1) { this.warp(e); if (e.rt[0] === k) return false; return this.next(e); }
    const nx = k % this.w, ny = (k - nx) / this.w; if (dist(e.x, e.y, nx, ny) !== 1) { e.rt = []; return false; }
    const b = g[k];
    if (b && b !== e.id && !(this.friend(b, e) && (e.rt.length > 1 || this.byId.get(b).nx >= 0))) { // friends step around each other, enemies block
      if (++e.wt > 8) { e.rt = this.route(e, gx, gy, reach, true); e.wt = 1; } return false;
    }
    return this.go(e, nx, ny, g);
  }
  go(e, nx, ny, g) { e.wt = 0; if (e.rt[0] === this.key(nx, ny)) e.rt.shift(); e.fx = e.x; e.fy = e.y; e.nx = nx; e.ny = ny; e.pr = 0; g[this.key(nx, ny)] = e.id; return true; }
  /** Two friends that end up on one tile: the one that can moves to a free tile next to it. */
  settle(e, g) {
    let shared = false;
    for (const q of this.s.ents) if (q !== e && !q.dead && q.x === e.x && q.y === e.y && q.nx < 0 && (T[q.t].cls === 'a') === (T[e.t].cls === 'a') && q.id < e.id) { shared = true; break; }
    if (!shared) return false;
    for (const [x, y] of around(e.x, e.y)) if (this.inside(x, y) && !g[this.key(x, y)] && this.walk(this.key(x, y), T[e.t].cls === 'a')) return this.go(e, x, y, g);
    return false;
  }

  /** Shortest way over the tiles (A*). `crowd` also walks around units standing nearby. Returns tile keys. */
  route(e, gx, gy, reach, crowd) {
    const w = this.w, n = w * this.h, air = T[e.t].cls === 'a', g = air ? this.air : this.gnd, start = this.key(e.x, e.y), team = this.teamOf(e), tele = this.map.tele;
    const cost = new Int32Array(n).fill(1e9), from = new Int32Array(n).fill(-1), done = new Uint8Array(n);
    const hasTele = Object.keys(tele).length > 0, H = (x, y) => hasTele ? 0 : dist(x, y, gx, gy) * 10;
    // among equally short ways, prefer the one closest to a straight line
    const ax = planeX(e.x, e.y), ay = planeY(e.y), bx = planeX(gx, gy) - ax, by = planeY(gy) - ay, bl = Math.sqrt(bx * bx + by * by) || 1, off = (x, y) => Math.min(3, Math.round(Math.abs((planeX(x, y) - ax) * by - (planeY(y) - ay) * bx) / bl));
    const open = [[H(e.x, e.y), start]]; cost[start] = 0; let best = start, bestH = dist(e.x, e.y, gx, gy), goal = -1;
    const push = (f, k) => { open.push([f, k]); let i = open.length - 1; while (i > 0) { const p = (i - 1) >> 1; if (less(open[i], open[p])) { [open[i], open[p]] = [open[p], open[i]]; i = p; } else break; } };
    const pop = () => { const top = open[0], last = open.pop(); if (open.length) { open[0] = last; let i = 0; for (;;) { let c = 2 * i + 1; if (c >= open.length) break; if (c + 1 < open.length && less(open[c + 1], open[c])) c++; if (less(open[c], open[i])) { [open[i], open[c]] = [open[c], open[i]]; i = c; } else break; } } return top; };
    while (open.length) {
      const k = pop()[1]; if (done[k]) continue; done[k] = 1; const x = k % w, y = (k - x) / w, d = dist(x, y, gx, gy);
      if (!g[k] || g[k] === e.id) { if (d < bestH) { bestH = d; best = k; } if (d <= reach) { goal = k; break; } } // can't stop where someone else stands
      const try1 = (a, c) => {
        if (!this.walk(a, air)) return; const o = g[a]; let x2 = 0;
        if (o === -1 && !air) return;
        if (o > 0 && o !== e.id) { const b = this.byId.get(o); if (b && T[b.t].cls === 's') return; const mate = b && this.s.players[b.o].team === team; if (!mate && crowd && dist(e.x, e.y, a % w, (a - a % w) / w) <= 3) return; x2 = mate ? (b.nx < 0 && !b.path.length ? 4 : 1) : 12; }
        const v = cost[k] + c + x2; if (v < cost[a]) { cost[a] = v; from[a] = k; push(v + H(a % w, (a - a % w) / w), a); }
      };
      for (const [a, b] of around(x, y)) if (this.inside(a, b)) try1(this.key(a, b), 10 + off(a, b));
      if (tele[k] !== undefined) try1(tele[k], 6);
    }
    if (goal < 0) goal = best; const out = []; for (let k = goal; k !== start && k >= 0; k = from[k]) out.push(k); return out.reverse();
  }

  // --- sight ---
  /** Clear if either of two lines a hair apart is clear, so A sees B exactly when B sees A. */
  los(x0, y0, x1, y1) {
    if (y0 > y1 || (y0 === y1 && x0 > x1)) { let q = x0; x0 = x1; x1 = q; q = y0; y0 = y1; y1 = q; }
    for (const nudge of [1, -1]) { const l = line(x0, y0, x1, y1, nudge); let ok = true; for (let i = 1; i < l.length - 1; i++) if (this.tile(l[i][0], l[i][1]) === TILE.ROCK) { ok = false; break; } if (ok) return true; }
    return false;
  }
  seenFrom(x, y, r, through) {
    const key = (this.key(x, y) * 32 + r) * 2 + (through ? 1 : 0); let l = this.vcache.get(key); if (l) return l;
    l = disc(x, y, r).filter(([a, b]) => this.inside(a, b) && (through || this.los(x, y, a, b))).map(([a, b]) => this.key(a, b)); this.vcache.set(key, l); return l;
  }
  updateVision() {
    this.vis = {}; for (const t of this.teams) this.vis[t] = new Uint8Array(this.w * this.h);
    for (const e of this.s.ents) if (!e.dead) { const st = this.stats(e), v = this.vis[this.teamOf(e)]; for (const k of this.seenFrom(e.x, e.y, st.sight, st.f.detect || (T[e.t].cls === 'a' && !T[e.t].low))) v[k] = 1; }
    for (const n of this.s.nodes) if (n.owner >= 0) for (const k of this.seenFrom(n.x, n.y, 3, false)) this.vis[this.s.players[n.owner].team][k] = 1;
    const veils = this.s.ents.filter(e => e.t === 'hq' && e.up.includes('veil'));
    for (const e of this.s.ents) { e._hid = T[e.t].cls !== 's' && !T[e.t].arm && ((T[e.t].cls === 'g' && this.t[this.key(e.x, e.y)] === TILE.TREES) || !!this.stats(e).f.cloak || veils.some(q => this.teamOf(q) === this.teamOf(e) && this.dist(q, e) <= (q.up.includes('veil2') ? 5 : 3))); e._spot = {}; }
  }
  /** Can this team see (and shoot at) it? */
  sees(team, e) {
    if (this.teamOf(e) === team) return true;
    if (!this.vis[team] || !this.vis[team][this.key(e.x, e.y)]) return false;
    if (!e._hid || e.rev > 0) return true;
    if (e._spot && e._spot[team] !== undefined) return e._spot[team];
    let r = false; const cloak = this.stats(e).f.cloak;
    for (const q of this.s.ents) if (!q.dead && this.teamOf(q) === team) { const d = this.dist(q, e); if (d <= (cloak ? 1 : 2) || (this.stats(q).f.detect && d <= this.stats(q).sight)) { r = true; break; } }
    if (e._spot) e._spot[team] = r; return r;
  }
  /** Headquarters and A.R.M. units are so big that everyone always knows where they are. */
  shown(team, e) { return e.t === 'hq' || !!T[e.t].arm || this.sees(team, e); }

  // --- combat ---
  canHit(w, t) { return T[t.t].cls === 'a' && !T[t.t].low ? !!w.hi : !!w.lo; }
  inReach(e, w, t) {
    const d = this.dist(e, t); if (d > w.range || d < (w.min || 0)) return false;
    if (d === 0 && T[e.t].cls !== T[t.t].cls) return false; // can't hit what hovers right above, or below
    return !!w.ind || (T[t.t].cls === 'a' && !T[t.t].low) || (T[e.t].cls === 'a' && !T[e.t].low) || this.los(e.x, e.y, t.x, t.y);
  }
  /** The ordered target if possible, otherwise the closest, with a small preference for weak ones. Whole numbers only. */
  pick(e, w, skip) {
    const team = this.teamOf(e);
    if (e.tgt && !skip) { const t = this.byId.get(e.tgt); if (t && !t.dead && this.teamOf(t) !== team && this.canHit(w, t) && this.sees(team, t) && this.inReach(e, w, t)) return t; }
    let best = null, bs = 1e9;
    for (const t of this.s.ents) {
      if (t.dead || this.teamOf(t) === team || !this.canHit(w, t) || !this.inReach(e, w, t) || !this.sees(team, t)) continue;
      let sc = this.dist(e, t) * 100 + Math.round(t.hp / 5) + (T[t.t].cls === 's' && !T[t.t].w ? 150 : 0) + (skip && skip.includes(t.id) ? 400 : 0);
      if (w.kind === 'missile') sc = -T[t.t].cost - (t.t === 'hq' ? 300 : 0);
      if (w.area) for (const q of this.s.ents) if (q !== t && !q.dead && this.dist(q, t) <= w.area) sc += this.teamOf(q) === team ? 0 : -40;
      if (sc < bs) { bs = sc; best = t; }
    }
    return best;
  }
  fight(e) { const st = this.stats(e); this.shoot(e, st.w, 'cd'); if (st.w2) this.shoot(e, st.w2, 'cd2'); if (st.f.inter) this.intercept(e); }
  shoot(e, w, slot) {
    if (e[slot] > 0) { e[slot]--; return; }
    if (T[e.t].still && e.nx >= 0) return;
    let t = null, tx, ty; const once = w.cd >= 90;
    if (e.g && w.ind) { [tx, ty] = e.g; const d = dist(e.x, e.y, tx, ty); if (d > w.range || d < (w.min || 0)) return; }
    else { if ((this.s.tick + e.id) % 2) return; t = this.pick(e, w); if (!t) return; tx = t.x; ty = t.y; }
    e[slot] = once ? this.ticks - this.s.tick : Math.round(w.cd * TPS * (e.sp && e.t === 'spider' ? 0.5 : 1)) - 1; e.rev = 24;
    let dmg = w.dmg; if (e.sp && e.t === 'plasma') { dmg *= 2; e.sp = 0; }
    const f = this.stats(e).f, x = this.posX(e), y = this.posY(e), px = t ? this.posX(t) : planeX(tx, ty), py = t ? this.posY(t) : planeY(ty), D = dist(e.x, e.y, tx, ty);
    const P = (ticks, extra) => this.s.projs.push({ id: this.s.nextId++, o: e.o, by: e.id, k: w.kind, sx: x, sy: y, x: px, y: py, cx: tx, cy: ty, tg: t ? t.id : 0, t: 0, T: Math.max(2, Math.round(ticks)), wait: 0, dmg, area: w.area || 0, ig: f.ignite || w.kind === 'fire' ? (f.nap ? 2 : 1) : 0, ...extra });
    this.ev.push({ k: 'fire', id: e.id, w: w.kind, x: px, y: py, tg: t ? t.id : 0 });
    switch (w.kind) {
      case 'laser': {
        if (f.cutter) { const l = line(e.x, e.y, tx, ty, 1), team = this.teamOf(e); for (const q of this.s.ents) if (!q.dead && this.teamOf(q) !== team && this.canHit(w, q) && l.some(([a, b]) => a === q.x && b === q.y)) this.strike(e, q, dmg); }
        else this.strike(e, t, dmg); break;
      }
      case 'fist': P(5); break;
      case 'shell': P(D * 1.6); break;
      case 'bolt': P(D * 1.3); break;
      case 'arty': P(10 + D * 3); break;
      case 'fire': P(8 + D * 3); break;
      case 'plasma': P(12 + D * 3); break;
      case 'missile': P(18 + D * 3.2, { emp: f.emp ? 1 : 0 }); break;
      case 'rocket': { const seen = []; for (let i = 0; i < w.n; i++) { const q = i ? this.pick(e, w, seen) || t : t; seen.push(q.id); P(6 + this.dist(e, q) * 3, { wait: i * 6, i, tg: q.id, x: this.posX(q), y: this.posY(q), cx: q.x, cy: q.y, conc: f.conc ? 1 : 0, aa: f.aa ? 1 : 0 }); } break; }
      case 'flame': this.flame(e, w, t, x, y, f); break;
    }
  }
  /** A direct hit, unless low cover makes it miss. */
  strike(e, t, d, from) {
    const f = e && !e.dead ? this.stats(e).f : {}; if (f.hunt && T[t.t].cls === 'a') d *= 1.6;
    if (this.dodges(t, from || e)) { this.ev.push({ k: 'miss', id: t.id }); const p = this.s.players[t.o]; p.dod = (p.dod || 0) + 1; return false; }
    this.hits.push([t, d, e ? e.o : -1, 0]); return true;
  }
  dodges(t, from) { return T[t.t].cls === 'g' && this.t[this.key(t.x, t.y)] === TILE.COVER && !(from && dist(from.x, from.y, t.x, t.y) <= 1) && this.roll() < DODGE; }
  flame(e, w, t, x, y, f) {
    const tx = this.posX(t) - x, ty = this.posY(t) - y, l = Math.sqrt(tx * tx + ty * ty) || 1, team = this.teamOf(e);
    for (const q of this.s.ents) {
      if (q.dead || this.teamOf(q) === team || !this.canHit(w, q) || this.dist(e, q) > w.range || !this.sees(team, q) || (q !== t && !this.inReach(e, w, q))) continue;
      const qx = this.posX(q) - x, qy = this.posY(q) - y, m = Math.sqrt(qx * qx + qy * qy) || 1; if (q !== t && (qx * tx + qy * ty) / (m * l) < w.cone) continue;
      this.hits.push([q, w.dmg, e.o, 0]); if (f.nap) this.ignite(q, e.o, 1);
    }
  }
  ignite(q, o, heat) { q.burn = Math.max(q.burn, 60); q.bo = o; q.hot = heat > 1 ? 1 : 0; }
  /** Fires on the ground: anything standing in one catches fire. Flyers are safe. */
  burning() {
    const s = this.s; if (!s.fires.length) return;
    for (const f of s.fires) { f.t--; if (f.t % 10 === 0) for (const e of s.ents) if (!e.dead && e.x === f.x && e.y === f.y && (T[e.t].cls !== 'a' || T[e.t].low)) this.ignite(e, f.o, f.h); }
    s.fires = s.fires.filter(f => f.t > 0);
  }
  setFire(x, y, o, h) { if (!this.inside(x, y) || this.t[this.key(x, y)] === TILE.WATER || this.t[this.key(x, y)] === TILE.ROCK) return; const f = this.s.fires.find(q => q.x === x && q.y === y); if (f) { f.t = 80; f.o = o; f.h = h; } else this.s.fires.push({ x, y, o, h, t: 80 }); }
  intercept(e) {
    if (e.pd > 0) { e.pd--; return; } const team = this.teamOf(e), x = this.posX(e), y = this.posY(e);
    for (const p of this.s.projs) { // rockets only: missiles from a silo are too tough
      if (p.dead || p.k !== 'rocket' || p.wait > 0 || this.s.players[p.o].team === team) continue; const q = p.t / p.T, a = p.sx + (p.x - p.sx) * q - x, b = p.sy + (p.y - p.sy) * q - y; if (a * a + b * b > 12) continue;
      p.dead = 1; e.pd = 12; this.ev.push({ k: 'pd', id: e.id, p: p.id }); return;
    }
  }
  projectiles() {
    const s = this.s;
    for (const p of s.projs) {
      if (p.dead) continue; if (p.wait > 0) { p.wait--; continue; }
      const t = p.tg ? this.byId.get(p.tg) : null, homes = p.k === 'shell' || p.k === 'bolt' || p.k === 'fist' || p.k === 'rocket';
      if (homes && t && !t.dead) { p.x = this.posX(t); p.y = this.posY(t); p.cx = t.x; p.cy = t.y; }
      if (++p.t < p.T) continue; p.dead = 1;
      const e = this.byId.get(p.by), team = s.players[p.o].team;
      this.ev.push({ k: 'hit', w: p.k, x: p.x, y: p.y, tx: p.cx, ty: p.cy, tg: homes ? p.tg : 0, p: p.id });
      if (homes) {
        if (t && !t.dead) { let d = p.dmg; if (p.aa && T[t.t].cls === 'a') d *= 2; const hit = p.k === 'rocket' ? (this.hits.push([t, d, p.o, 0]), true) : this.strike(e, t, d, e); if (hit && p.conc) t.slow = 40; }
        if (p.k === 'rocket') for (const q of s.ents) if (q !== t && !q.dead && s.players[q.o].team !== team && dist(q.x, q.y, p.cx, p.cy) <= p.area) this.hits.push([q, p.dmg * 0.25, p.o, 0]);
        continue;
      }
      for (const q of s.ents) { // lobbed weapons hit a place, not a unit, and everything there equally
        if (q.dead || s.players[q.o].team === team || (T[q.t].cls === 'a' && !T[q.t].low) || dist(q.x, q.y, p.cx, p.cy) > p.area) continue;
        this.hits.push([q, p.k === 'missile' && !(q.x === p.cx && q.y === p.cy) ? p.dmg * 0.5 : p.dmg, p.o, 0]);
        if (p.emp) { q.stun = 40; this.ev.push({ k: 'emp', id: q.id }); } if (p.ig) this.ignite(q, p.o, p.ig);
      }
      if (p.ig) for (const [a, b] of disc(p.cx, p.cy, p.k === 'fire' ? p.area : 0)) this.setFire(a, b, p.o, p.ig);
    }
    if (s.projs.some(p => p.dead)) s.projs = s.projs.filter(p => !p.dead);
  }
  shockwave(e) {
    const team = this.teamOf(e); if (!this.s.ents.some(q => !q.dead && this.teamOf(q) !== team && this.dist(e, q) <= 1 && !(T[q.t].cls === 'a' && !T[q.t].low))) return;
    e.sp = 0; this.ev.push({ k: 'shock', id: e.id });
    for (const q of this.s.ents) { if (q === e || q.dead || (T[q.t].cls === 'a' && !T[q.t].low)) continue; const d = this.dist(e, q); if (d <= 1) this.hits.push([q, this.stats(e).f.coil ? 80 : 40, e.o, 0]); if (d <= 2 && this.teamOf(q) !== team) q.slow = 60; }
  }
  orbital(k) {
    if (k.done) return; const e = this.byId.get(k.by), t = this.s.tick, at = Math.round(this.ticks * ORBITAL.at), held = e && !e.dead && dist(e.x, e.y, k.x, k.y) <= ORBITAL.range, X = planeX(k.x, k.y), Y = planeY(k.y);
    if (t >= 20 && !held) { k.done = 1; this.ev.push({ k: 'lost', x: X, y: Y, o: k.o }); return; }
    if (t === at - 14) this.ev.push({ k: 'beam', x: X, y: Y }); if (t !== at) return;
    k.done = 1; this.ev.push({ k: 'orbital', x: X, y: Y });
    for (const q of this.s.ents) { const d = dist(q.x, q.y, k.x, k.y); if (!q.dead && d <= ORBITAL.radius) this.hits.push([q, d === 0 ? ORBITAL.dmg : d === 1 ? ORBITAL.dmg * 0.75 : ORBITAL.dmg * 0.5, k.o, 0]); } // friend or foe
  }
  heal(e) {
    if ((this.s.tick + e.id) % 5) return; const st = this.stats(e), team = this.teamOf(e);
    for (const q of this.s.ents) {
      if (q.dead || this.teamOf(q) !== team || this.dist(e, q) > st.healR || (q === e && e.t !== 'repair')) continue; const m = this.stats(q).hp; if (q.hp >= m) continue;
      const was = q.hp; q.hp = Math.min(m, q.hp + st.heal / 4 * (q === e ? 2 : 1)); const p = this.s.players[e.o]; p.rep = (p.rep || 0) + q.hp - was; if (this.s.tick % 10 < 5) this.ev.push({ k: 'heal', id: q.id, from: e.id });
    }
  }
  siege() { const n = this.s.turn - SIEGE_TURN; return !this.s.cfg.siege || n <= 0 ? 1 : Math.min(3, 1 + n * 0.07); }
  applyHits() {
    const s = this.s, siege = this.siege();
    for (const [q, raw, by, kind] of this.hits) {
      if (q.dead) continue; let d = kind === 9 ? raw : Math.max(1, raw - this.stats(q).armor); if (T[q.t].cls === 's') d *= siege; // armor takes a flat amount off every hit; fire ignores it
      if (by >= 0 && by !== q.o) { const p = s.players[by]; p.dmg = (p.dmg || 0) + Math.min(d, q.hp + Math.max(0, q.sh)); }
      if (q.sh > 0) { const u = Math.min(q.sh, d); q.sh -= u; d -= u; if (d <= 0) this.ev.push({ k: 'shield', id: q.id }); }
      q.hp -= d; if (kind !== 9) this.ev.push({ k: 'dmg', id: q.id, d: raw }); q.last = by;
      if (q.hp > 0 && kind !== 9) { if (q.t === 'drone' && q.nx < 0 && !q.path.length && !q.sp && !q.tgt && !this.capping(q)) this.flee(q); if (q.t === 'striker' && q.sp && !q.ran) this.flee(q); }
    }
    for (const q of s.ents) if (!q.dead && q.hp <= 0) this.kill(q, q.last ?? -1);
    if (s.ents.some(e => e.dead)) s.ents = s.ents.filter(e => !e.dead);
  }
  capping(q) { return this.s.nodes.some(n => (n.owner < 0 || this.s.players[n.owner].team !== this.teamOf(q)) && dist(q.x, q.y, n.x, n.y) === 1); }
  /** Slips away from whatever is shooting, towards home. */
  flee(q) {
    const hq = this.s.ents.find(e => e.t === 'hq' && e.o === q.o); if (!hq || this.dist(hq, q) < 2) return;
    const l = line(q.x, q.y, hq.x, hq.y, 1), to = l[Math.min(4, l.length - 2)]; if (!this.inside(to[0], to[1])) return; q.path = [[to[0], to[1]]]; q.rt = []; q.tgt = 0; if (q.t === 'striker') q.sp = 0;
  }
  kill(q, by) {
    const s = this.s; q.dead = 1; q.hp = 0; this.byId.delete(q.id); s.players[q.o].lost++; if (by >= 0 && by !== q.o) s.players[by].kills++;
    this.ev.push({ k: 'die', id: q.id, t: q.t, o: q.o, x: this.posX(q), y: this.posY(q), tx: q.x, ty: q.y }); if (q.t === 'hq') this.eliminate(q.o);
  }
  /** A player without an HQ is out: everything they own shuts down. */
  eliminate(pid) {
    const s = this.s; if (!s.players[pid].alive) return; s.players[pid].alive = false; this.ev.push({ k: 'out', o: pid });
    for (const e of s.ents) if (e.o === pid && !e.dead) this.kill(e, -1);
    for (const n of s.nodes) if (n.owner === pid) { n.owner = -1; n.cap = 0; }
    const left = [...new Set(s.players.filter(p => p.alive).map(p => p.team))]; if (left.length <= 1) s.over = left.length ? left[0] : -1;
  }
  /** Any unit next to a station that isn't its team's tries to take it. Enemies next to it hold it up. */
  capture() {
    for (const n of this.s.nodes) {
      let team = -1, who = -1, mixed = false;
      for (const e of this.s.ents) { if (e.dead || T[e.t].cls === 's' || dist(e.x, e.y, n.x, n.y) > 1) continue; const t = this.teamOf(e); if (team === -1) { team = t; who = e.o; } else if (t !== team) mixed = true; }
      const own = n.owner >= 0 ? this.s.players[n.owner].team : -1; if (team < 0 || team === own) { if (n.cap > 0) n.cap--; continue; } if (mixed) continue;
      const X = planeX(n.x, n.y), Y = planeY(n.y); if (n.by !== who) { n.by = who; n.cap = 0; if (n.owner >= 0) this.ev.push({ k: 'capping', x: X, y: Y, o: n.owner }); }
      if (++n.cap >= CAPTURE_TICKS) { n.owner = who; n.cap = 0; n.by = -1; this.ev.push({ k: 'capture', x: X, y: Y, tx: n.x, ty: n.y, o: who }); }
    }
  }
}
const less = (a, b) => a[0] < b[0] || (a[0] === b[0] && a[1] < b[1]);
