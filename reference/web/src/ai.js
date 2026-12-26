// The computer opponent. It plays by the same rules and with the same orders as a person: it knows where the bases and
// stations are, and otherwise only what its team can see. It runs on one device and its orders are sent out like anyone
// else's, so it may use Math.random freely.
import { T, UP, ORBITAL, VEHICLE_NEEDS } from './data.js';
import { around, dist, disc } from './hex.js';

export const LEVEL = { // save = share of energy left unspent, ups = eagerness to upgrade, push = how much stronger it wants to be before attacking
  easy:   { save: 0.4, ups: 0.2, push: 1.7, specials: 0.1, cap: 1, max: 6,  wary: 0, group: 0, focus: 0 },
  normal: { save: 0.1, ups: 0.6, push: 1.2, specials: 0.6, cap: 3, max: 14, wary: 1, group: 1, focus: 0 },
  hard:   { save: 0,   ups: 0.9, push: 1,   specials: 1,   cap: 4, max: 24, wary: 1, group: 1, focus: 1 },
};
/** Extra (or missing) income per level. The lobby says so, nothing is hidden. */
export const BONUS = { easy: -0.4, normal: -0.15, hard: 0, insane: 0.5 };
const D = (a, b) => dist(a.x, a.y, b.x, b.y), rnd = a => a[Math.floor(Math.random() * a.length)];
const value = e => (T[e.t].cost || 300) * (0.4 + 0.6 * e.hp / T[e.t].hp) * (1 + e.up.length * 0.15);

/** Returns one player's orders for this turn. `mem` is kept between turns by the caller. */
export function aiOrders(sim, pid, diff, mem) {
  const L = LEVEL[diff === 'insane' ? 'hard' : diff] || LEVEL.normal, s = sim.s, me = s.players[pid], team = me.team, out = { ups: [], builds: [], units: {} };
  const hq = s.ents.find(e => e.o === pid && e.t === 'hq'); if (!hq || !me.alive) return out;
  const mine = s.ents.filter(e => e.o === pid), units = mine.filter(e => T[e.t].cls !== 's'), factories = mine.filter(e => e.t === 'factory');
  const foes = s.ents.filter(e => sim.teamOf(e) !== team && sim.sees(team, e)), armed = foes.filter(e => T[e.t].w);
  const bases = s.ents.filter(e => e.t === 'hq' && sim.teamOf(e) !== team).sort((a, b) => D(a, hq) - D(b, hq)), foeHq = bases[0]; if (!foeHq) return out;
  const threat = (p, r) => armed.filter(e => D(e, p) <= r).reduce((v, e) => v + value(e), 0), held = s.nodes.filter(n => n.owner === pid), ally = n => n.owner >= 0 && s.players[n.owner].team === team;
  const busy = new Set(), taken = new Set(), aimed = new Set(); let cash = me.energy;
  const ord = e => out.units[e.id] ||= {}, go = (e, x, y) => { const o = ord(e); delete o.t; o.p = [[x, y]]; busy.add(e.id); }, hit = (e, t) => { const o = ord(e); delete o.p; o.t = t.id; busy.add(e.id); };
  const free = (x, y, air) => sim.inside(x, y) && sim.walk(sim.key(x, y), air) && (air || sim.gnd[sim.key(x, y)] !== -1);
  const close = (e, x, y) => { const air = T[e.t].cls === 'a'; for (const [a, b] of disc(x, y, 2).sort((p, q) => dist(p[0], p[1], x, y) - dist(q[0], q[1], x, y))) if (free(a, b, air) && !aimed.has(sim.key(a, b) + (air ? 'a' : 'g'))) { aimed.add(sim.key(a, b) + (air ? 'a' : 'g')); return [a, b]; } return [x, y]; };
  const homeThreat = threat(hq, 6), front = held.slice().sort((a, b) => D(a, foeHq) - D(b, foeHq))[0] || hq;

  // hurt units go and get repaired
  const shop = mine.find(e => e.t === 'repair');
  if (shop) for (const e of units) { const f = e.hp / sim.stats(e).hp; if (e.t !== 'drone' && (f < 0.4 || (f < 0.85 && D(e, shop) <= 2))) { if (D(e, shop) > 2) go(e, ...close(e, shop.x, shop.y)); else busy.add(e.id); } }

  // drones: call a strike, repair the army, or scout
  for (const e of units.filter(u => u.t === 'drone')) {
    const c = sim.orbitalCost(e);
    if (cash >= c && sim.specialReady(e)) {
      let best = null, bv = diff === 'easy' ? 700 : 380;
      for (const f of foes) if (D(e, f) <= ORBITAL.range) { let v = 0; for (const q of s.ents) { const d = D(q, f); if (d <= ORBITAL.radius) v += (sim.teamOf(q) === team ? -1.5 : sim.sees(team, q) ? 1 : 0) * (q.t === 'hq' ? 600 : value(q)) * (1 - d * 0.25) * (T[q.t].speed ? 0.6 : 1); } if (v > bv) { bv = v; best = f; } }
      if (best) { out.units[e.id] = { sp: [best.x, best.y] }; cash -= c; busy.add(e.id); continue; }
    }
    const spots = s.nodes.filter(n => !ally(n)), p = spots.length && Math.random() < 0.8 ? spots.sort((a, b) => D(a, e) - D(b, e))[0] : foeHq;
    if (p === foeHq) { const l = Math.max(1, D(p, hq)); go(e, ...close(e, Math.round(p.x + (hq.x - p.x) / l * 5), Math.round(p.y + (hq.y - p.y) / l * 5))); } else go(e, ...close(e, p.x, p.y));
  }

  // take power stations: enough force for what is known to be there
  const spare = () => units.filter(e => !busy.has(e.id) && !['spider', 'plasma', 'drone'].includes(e.t));
  const goals = s.nodes.filter(n => !ally(n)).map(n => ({ n, th: threat(n, 4), d: D(n, hq) })).sort((a, b) => a.d + a.th / 80 - b.d - b.th / 80).slice(0, L.cap);
  // don't walk into a stronger group alone (the easy level hasn't learned that)
  if (L.wary && homeThreat < 80) for (const e of units) if (!busy.has(e.id) && !T[e.t].arm) {
    const th = threat(e, 5), own = units.filter(q => D(q, e) <= 4).reduce((v, q) => v + value(q), 0) + mine.filter(q => T[q.t].w && T[q.t].cls === 's' && D(q, e) <= 4).reduce((v, q) => v + value(q) * 0.7, 0);
    if (th > own * 1.5 && D(e, hq) > 4) go(e, ...close(e, front.x, front.y));
  }
  // closest units first, so nobody swaps places with a friend halfway
  if (homeThreat < 250) {
    const pairs = []; goals.slice(0, 1 + Math.ceil(s.turn / 3)).forEach(({ n, th }, i) => { for (const e of spare()) pairs.push({ e, n, th, v: D(e, n) / T[e.t].speed + i * 0.35 }); });
    const force = new Map();
    for (const { e, n, th } of pairs.sort((x, y) => x.v - y.v)) {
      const f = force.get(n) || 0; if (busy.has(e.id) || (f > 0 && f > th * 1.2) || (T[e.t].arm && th < 100 && s.turn > 8)) continue;
      const t = th > 0 && armed.filter(q => D(q, n) <= 4 && sim.canHit(sim.stats(e).w, q)).sort((x, y) => D(x, e) - D(y, e))[0];
      if (t && D(e, n) < 6) hit(e, t);
      else { const sp = around(n.x, n.y).filter(([x, y]) => free(x, y, T[e.t].cls === 'a') && !aimed.has(sim.key(x, y) + 'n')).sort((x, y) => dist(x[0], x[1], e.x, e.y) - dist(y[0], y[1], e.x, e.y))[0]; if (!sp) continue; aimed.add(sim.key(...sp) + 'n'); go(e, ...sp); }
      force.set(n, f + value(e));
    }
  }

  // the army: defend, hold a line, or push together
  const army = units.filter(e => !busy.has(e.id) && e.t !== 'drone'), power = army.reduce((v, e) => v + value(e), 0);
  mem.seen = Math.max(armed.filter(e => T[e.t].speed).reduce((v, e) => v + value(e), 0), (mem.seen || 0) * 0.8);
  const need = Math.max(250 + 45 * Math.min(s.turn, 14), mem.seen) * L.push * (s.turn > 16 ? Math.max(0.5, 1 - (s.turn - 16) * 0.03) : 1);
  // agreeing on targets brings them down before they can shoot back
  const picked = new Map(), mark = t => { picked.set(t.id, (picked.get(t.id) || 0) + 1); return t; };
  const pref = e => f => (L.focus ? -Math.min(4, picked.get(f.id) || 0) * 0.9 - (1 - f.hp / T[f.t].hp) * 1.5 : 0) + D(e, f) * (e.t === 'spider' || e.t === 'plasma' ? 0.4 : 1) + (e.t === 'striker' && (f.t === 'spider' || f.t === 'plasma') ? -5 : 0) + (['spider', 'plasma'].includes(e.t) && T[f.t].cls === 's' ? -4 : 0) + (e.t === 'hover' && f.t === 'laser' ? 4 : 0) + (f.t === 'hq' && D(e, f) < 5 ? -6 : 0);
  const best = (e, r) => foes.filter(f => D(e, f) <= r && sim.canHit(sim.stats(e).w, f)).sort((a, b) => pref(e)(a) - pref(e)(b))[0];
  const attack = (e, t) => hit(e, mark(t));
  if (homeThreat > 80) { mem.push = false; for (const e of army) if (D(e, hq) < 13) { const t = armed.filter(f => D(f, hq) <= 7 && sim.canHit(sim.stats(e).w, f)).sort((a, b) => pref(e)(a) - pref(e)(b))[0]; if (t) attack(e, t); else go(e, ...close(e, hq.x, hq.y)); } }
  else if (army.length) {
    if (power > need) mem.push = true; if (power < need * 0.4) mem.push = false;
    if (mem.push) {
      const steps = s.nodes.filter(n => n.owner >= 0 && !ally(n) && D(n, hq) < D(foeHq, hq)).sort((a, b) => D(a, hq) - D(b, hq)), goal = steps.length && power < need * 1.4 && s.turn < 25 ? steps[0] : foeHq;
      const mid = army.reduce((v, e) => v + D(e, goal), 0) / army.length, late = army.filter(e => D(e, hq) < 5 && D(e, goal) > mid + 4), wait = L.group && late.length < army.length && late.reduce((v, e) => v + value(e), 0) < 300;
      for (const e of army) {
        const t = best(e, 6);
        if (wait && late.includes(e)) { if (D(e, front) > 3) go(e, ...close(e, front.x, front.y)); }  // reinforcements leave in groups
        else if (t) attack(e, t);
        else if (mid - D(e, goal) > 3.5) { out.units[e.id] = { p: [] }; }                                // the fast ones wait for the slow ones
        else if (goal === foeHq) hit(e, foeHq); else go(e, ...close(e, goal.x, goal.y));
      }
    } else for (const e of army) { const t = best(e, e.t === 'spider' || e.t === 'plasma' ? 7 : 4); if (t) attack(e, t); else if (D(e, front) > 3) go(e, ...close(e, front.x, front.y)); }
  }
  for (const e of units) if (e.t !== 'drone' && sim.specialReady(e) && Math.random() < L.specials && armed.some(f => D(f, e) <= (e.t === 'spider' ? 7 : 4)) && (e.t !== 'striker' || e.hp < 50)) ord(e).sp = 1;

  // --- spending ---
  const keep = me.energy * L.save, has = t => mine.filter(e => e.t === t).length + out.builds.filter(b => b[0] === t).length;
  const place = (type, near) => { // best free pad for a structure
    if (cash < T[type].cost) return false; let b = null, bs = 1e9;
    for (const k of Object.keys(sim.map.zone)) { const x = k % sim.w, y = (k - x) / sim.w; if (!sim.canPlace(pid, type, x, y, taken)) continue; const q = dist(x, y, near.x, near.y) * 10 + dist(x, y, foeHq.x, foeHq.y) * (type === 'silo' || type === 'repair' || type === 'factory' ? -1 : 1) + Math.random() * 4; if (q < bs) { bs = q; b = [x, y]; } }
    if (!b) return false; taken.add(sim.key(...b)); out.builds.push([type, ...b]); cash -= T[type].cost; return true;
  };
  const up = (e, ids) => { for (const id of ids) { const u = UP[e.t].find(q => q.id === id); if (u && !out.ups.some(q => q[0] === e.id) && sim.canUpgrade(e, id) && cash - u.cost >= keep) { out.ups.push([e.id, id]); cash -= u.cost; return true; } } return false; };
  if (!has('factory')) { place('factory', hq); if (has('factory')) return out; return cash < 300 ? out : out; }
  if (homeThreat > 120 && has('laser') < 3) place('laser', hq);
  const air = foes.filter(f => T[f.t].cls === 'a' && !T[f.t].low).length, total = units.length;
  let arm = mine.some(e => T[e.t].arm) ? 1 : 0;
  // first decide what kind of factory it is going to be
  for (const f of factories) if (s.turn > 4 && !f.up.includes('hangar') && !f.up.includes('arm')) up(f, [factories.indexOf(f) % 2 ? 'hangar' : Math.random() < 0.7 ? 'arm' : 'hangar']);
  for (const f of factories) {
    if (total >= L.max) break; const ups = out.ups.filter(u => u[0] === f.id).map(u => u[1]);
    const w = { tank: s.turn < 8 ? 3 : 1.6, hover: 2, spider: units.filter(e => e.t === 'spider').length < 1 + total / 4 ? 2.4 : 0.3, drone: units.some(e => e.t === 'drone') ? 0.1 : s.turn > 2 ? 2 : 0.5, striker: 2 + air, mech: 9, plasma: 5 };
    const l = Object.keys(w).filter(t => !sim.whyNot(pid, f, t, ups, arm) && cash - T[t].cost >= (s.turn < 5 ? 0 : keep)); if (!l.length) continue;
    // an A.R.M. unit is worth waiting a turn or two for
    if (diff !== 'easy' && !arm && f.up.includes('arm') && cash < 400 && cash > 200 && (mem.wait = (mem.wait || 0) + 1) < 3) continue; mem.wait = 0;
    let r = Math.random() * l.reduce((v, t) => v + w[t], 0), t = l[0]; for (const q of l) { r -= w[q]; if (r <= 0) { t = q; break; } }
    const o = ord(f); o.make = t; o.p = [close({ t: 'tank' }, front.x, front.y)]; cash -= T[t].cost; if (T[t].arm) arm = 1;
  }
  if (s.turn > 3 && has('factory') < 2 + (diff === 'hard' && s.turn > 14 ? 1 : 0) && held.length >= 2 && diff !== 'easy') place('factory', hq);
  if (s.turn > 6 && !has('repair') && held.length >= 2) place('repair', front === hq ? hq : front);
  if (s.turn > 4 && held.length && Math.random() < 0.5 && has('laser') + has('rocket') + has('incend') < Math.min(5, 1 + s.turn / 8)) { const g = held.slice().sort((a, b) => threat(b, 6) - threat(a, 6) || D(a, foeHq) - D(b, foeHq))[0]; place(air > 1 ? 'rocket' : rnd(['laser', 'laser', 'rocket', 'incend']), g); }
  if (s.turn > 12 && has('silo') < 1 + Math.floor(s.turn / 20)) place('silo', hq);
  for (const e of mine.slice().sort((a, b) => T[b.t].cost - T[a.t].cost)) {
    if (Math.random() > L.ups * 0.6 || e.up.length >= 4 || e.hp < sim.stats(e).hp * 0.5) continue;
    up(e, { tank: ['gun', 'plate', 'gun2', 'over', 'servo'], hover: ['shield', 'nap', 'turbo'], spider: ['he', 'barrel', 'plate'], striker: ['twin', 'shield', air ? 'hunt' : 'plate'], drone: s.turn > 8 ? ['mend', 'link'] : [], mech: ['fist', 'shield', 'chest', 'coil'], plasma: ['hot', 'lens', 'shield'],
      laser: ['focus', 'shield', 'cutter', 'lens'], rocket: ['shield', 'n1', 'n2', air ? 'aa' : 'conc'], incend: ['clust', 'nap', 'shield'], repair: ['boost', 'reach'], silo: ['heavy', 'boost'], factory: s.turn > 7 ? ['react'] : [], hq: s.turn > 9 ? ['react', 'shield'] : [] }[e.t] || []);
  }
  void VEHICLE_NEEDS; return out;
}
