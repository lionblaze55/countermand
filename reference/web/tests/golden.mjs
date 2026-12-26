// Records whole bot matches from the reference rules: every order given and the state's checksum after every turn.
// The Kotlin rules in core/ must reproduce each checksum exactly (core/src/test/.../GoldenTest.kt).
// Also exports every balance table and built-in map as JSON, so the Kotlin side reads the same numbers.
import fs from 'fs';
import * as D from '../src/data.js';
import { MAPS, buildMap } from '../src/maps.js';
import { newState, Sim } from '../src/sim.js';
import { aiOrders, BONUS } from '../src/ai.js';
const out = process.argv[2] || 'port';
fs.mkdirSync(out + '/golden', { recursive: true });
const maps = {}; for (const m of MAPS) { const b = buildMap(m.id); maps[m.id] = { id: b.id, name: b.name, theme: b.theme, w: b.w, h: b.h, sym: m.sym, t: [...b.t], starts: b.starts, nodes: b.nodes, zone: b.zone, tele: b.tele }; }
const { upById, COLORS, ...tables } = D; void upById;
fs.writeFileSync(out + '/data.json', JSON.stringify({ ...tables, COLORS, BONUS, maps }));
let seed = 12345; const rnd = () => { seed = (seed * 1103515245 + 12345) & 0x7fffffff; return seed / 0x7fffffff; }; Math.random = rnd; // so a re-run records the same matches
const match = (name, map, diffs, teams, max, len) => {
  const cfg = { map, seed: 1000 + name.length * 77, len, players: diffs.map((d, i) => ({ name: 'P' + i, kind: 'ai', diff: d, team: teams[i], color: i, seat: i, bonus: BONUS[d] || 0 })) };
  const s = new Sim(newState(JSON.parse(JSON.stringify(cfg)))), mem = diffs.map(() => ({})), turns = [];
  while (s.s.over === null && s.s.turn <= max) {
    const b = {}; diffs.forEach((d, i) => { if (s.s.players[i].alive) b[i] = aiOrders(s, i, d === 'insane' ? 'hard' : d, mem[i]); });
    const bundle = JSON.parse(JSON.stringify(b)); s.begin(JSON.parse(JSON.stringify(bundle)));
    for (let i = 0; i < s.ticks && s.s.over === null; i++) s.step();
    if (s.s.over === null) s.end();
    turns.push({ b: bundle, h: s.hash(), rng: s.s.rng, energy: s.s.players.map(p => p.energy), ents: s.s.ents.map(e => [e.id, e.t, e.x, e.y, Math.round(e.hp * 100), Math.round(e.sh * 100)].join(' ')) });
  }
  fs.writeFileSync(`${out}/golden/${name}.json`, JSON.stringify({ cfg, turns, over: s.s.over }));
  console.log(name, map, 'turns', turns.length, 'over', s.s.over, 'units', s.s.ents.length);
};
match('duel', 'fords', ['hard', 'normal'], [0, 1], 40);
match('teleport', 'isles', ['normal', 'hard'], [0, 1], 40, 8);
match('teams', 'keep', ['hard', 'normal', 'hard', 'easy'], [0, 0, 1, 1], 40);
match('six', 'crown', ['normal', 'hard', 'easy', 'normal', 'insane', 'hard'], [0, 1, 2, 3, 4, 5], 30);
match('lava', 'slag', ['insane', 'hard', 'normal', 'hard'], [0, 1, 0, 1], 40, 3);
