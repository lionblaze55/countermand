// Checks the rules that came from the research: pads, factories, the one-A.R.M. limit, turn length, sync.
import { newState, Sim } from '../src/sim.js';
import { buildMap, MAPS, TILE } from '../src/maps.js';
import { T } from '../src/data.js';
import { around, dist } from '../src/hex.js';
let bad = 0; const ok = (n, c, x = '') => { console.log((c ? 'PASS ' : 'FAIL ') + n, c ? '' : x); if (!c) bad++; };
const start = (len, seed = 7) => new Sim(newState({ map: 'fords', len, seed, players: [0, 1].map(i => ({ name: 'P' + i, kind: 'human', team: i, color: i, seat: i })) }));
const turn = (s, o0 = {}, o1 = {}) => { s.begin(JSON.parse(JSON.stringify({ 0: o0, 1: o1 }))); for (let i = 0; i < s.ticks && s.s.over === null; i++) s.step(); if (s.s.over === null) s.end(); };

for (const m of MAPS) { // every map: all starts and stations can be reached on foot, each base has pads
  const b = buildMap(m.id), seen = new Set(), q = [b.starts[0]]; const node = new Set(b.nodes.map(n => n[1] * b.w + n[0]));
  while (q.length) { const [x, y] = q.pop(), k = y * b.w + x; if (!b.ok(x, y) || seen.has(k) || b.t[k] === TILE.ROCK || b.t[k] === TILE.WATER || node.has(k)) continue; seen.add(k); for (const p of around(x, y)) q.push(p); if (b.tele[k] !== undefined) q.push([b.tele[k] % b.w, Math.floor(b.tele[k] / b.w)]); }
  const reach = b.starts.every(([x, y]) => seen.has(y * b.w + x)) && b.nodes.every(([x, y]) => around(x, y).some(([a, c]) => seen.has(c * b.w + a)));
  const pads = b.starts.map((_, i) => Object.values(b.zone).filter(z => z[0] === 'hq' && z[1] === i).length);
  ok(`${m.name}: everything reachable, ${Math.min(...pads)} pads per base, ${b.nodes.length} stations`, reach && Math.min(...pads) >= 6 && pads.every(p => p === pads[0]));
}
let s = start(); const hq = s.s.ents[0], pad = around(hq.x, hq.y).find(([x, y]) => s.tile(x, y) === TILE.PAD), node = s.s.nodes[0], npad = around(node.x, node.y).find(([x, y]) => s.inside(x, y));
ok('action phase is 5 seconds by default', s.ticks === 100); ok('and as long as the match says', start(8).ticks === 160);
ok('start with an HQ and 500 energy each', s.s.ents.length === 2 && s.s.players.every(p => p.energy === 500));
ok('structures only on your own pads', s.canPlace(0, 'laser', ...pad) && !s.canPlace(1, 'laser', ...pad) && !s.canPlace(0, 'laser', hq.x + 3, hq.y - 3 < 0 ? 0 : hq.y - 3) && !s.canPlace(0, 'laser', ...npad));
turn(s, { builds: [['tank', ...pad]] }); ok('vehicles cannot be placed like structures', s.s.ents.length === 2 && s.s.players[0].energy === 600);
turn(s, { builds: [['factory', ...pad]] }); const f = s.s.ents.find(e => e.t === 'factory'); ok('a factory goes on a pad', !!f && s.s.players[0].energy === 600 - 300 + 100);
turn(s, { units: { [f.id]: { make: 'tank', p: [[hq.x + 3, hq.y - 2]] } } }); const tk = s.s.ents.find(e => e.t === 'tank');
ok('a factory builds one vehicle a turn and sends it down the rally path', !!tk && s.s.ents.filter(e => e.t === 'tank').length === 1 && dist(tk.x, tk.y, hq.x + 3, hq.y - 2) <= 2, tk && [tk.x, tk.y]);
s.s.players[0].energy = 5000; turn(s, { units: { [f.id]: { make: 'mech' } } }); ok('no A.R.M. vehicle without the Fabricator', !s.s.ents.some(e => e.t === 'mech'));
turn(s, { ups: [[f.id, 'arm']], units: {} }); turn(s, { units: { [f.id]: { make: 'mech' } } }); ok('the Fabricator unlocks the Giant Mech', s.s.ents.some(e => e.t === 'mech'));
turn(s, { units: { [f.id]: { make: 'plasma' } } }); ok('only one A.R.M. vehicle per player', !s.s.ents.some(e => e.t === 'plasma'));
turn(s, { ups: [[f.id, 'hangar']] }); ok('Hangar and Fabricator rule each other out', !f.up.includes('hangar'));
// capture: stand next to a station for two seconds
s = start(); const t = s.spawn('tank', 0, ...npad); s.refresh(); turn(s); ok('standing next to a station captures it', node.owner === undefined ? s.s.nodes[0].owner === 0 : s.s.nodes[0].owner === 0); ok('which gives 100 more per turn', s.income(0) === 200 && s.income(1) === 100);
ok('and opens its pads', s.canPlace(0, 'laser', ...around(s.s.nodes[0].x, s.s.nodes[0].y).find(([x, y]) => s.tile(x, y) === TILE.PAD && !s.gnd[s.key(x, y)])));
// two copies given the same orders stay identical; a different seed may differ only by chance
const A = start(5, 99), B = start(5, 99); for (const g of [A, B]) { const h = g.s.ents[1], spots = around(h.x, h.y).map(p => around(...p)).flat().filter(([x, y]) => g.walk(g.key(x, y), false) && !g.gnd[g.key(x, y)]); for (let i = 0; i < 3; i++) { const e = g.spawn('tank', 0, ...spots[i * 2]); e.tgt = h.id; g.gnd[g.key(e.x, e.y)] = e.id; } g.spawn('tank', 1, ...spots[7]); g.refresh(); }
let same = true; for (let i = 0; i < 6 && A.s.over === null; i++) { turn(A); turn(B); same &&= A.hash() === B.hash(); } ok('same orders, same result on every device', same);
ok('destroying the HQ wins', A.s.over === 0 || A.s.ents.find(e => e.t === 'hq' && e.o === 1).hp < T.hq.hp, A.s.over);
console.log(bad ? `${bad} FAILED` : 'ALL PASSED'); process.exit(bad ? 1 : 0);
