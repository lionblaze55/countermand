// Bots against bots: match length, how the levels compare, sync between two copies, and speed.
import { newState, Sim } from '../src/sim.js'; import { aiOrders, BONUS } from '../src/ai.js'; import { MAPS } from '../src/maps.js';
export function run(map, diffs, teams, max = 80, sync) {
  const cfg = { map, seed: 1 + Math.floor(Math.random() * 4e9), players: diffs.map((d, i) => ({ name: '', kind: 'ai', team: teams[i], color: i, seat: i, bonus: BONUS[d] || 0 })) };
  const A = new Sim(newState(cfg)), mem = diffs.map(() => ({})), used = {}; let B = sync ? new Sim(Sim.clone(A.s)) : null, bad = 0, worst = 0;
  while (A.s.over === null && A.s.turn < max) {
    const o = {}; diffs.forEach((d, i) => { o[i] = aiOrders(A, i, d, mem[i]); for (const b of o[i].builds) used[b[0]] = (used[b[0]] || 0) + 1; for (const u of Object.values(o[i].units)) { if (u.make) used[u.make] = (used[u.make] || 0) + 1; if (Array.isArray(u.sp)) used.orbital = (used.orbital || 0) + 1; } });
    const j = JSON.stringify(o); A.begin(JSON.parse(j)); B?.begin(JSON.parse(j));
    for (let t = 0; t < A.ticks && A.s.over === null; t++) { const a = performance.now(); A.step(); worst = Math.max(worst, performance.now() - a); B?.step(); }
    A.end(); if (B) { B.end(); if (A.hash() !== B.hash()) bad++; if (A.s.turn % 6 === 0) B = new Sim(Sim.clone(A.s)); }
  }
  return { turns: A.s.turn, over: A.s.over, bad, worst: +worst.toFixed(1), ents: A.s.ents.length, used };
}
if (process.argv[1].endsWith('bal.mjs')) {
  const two = MAPS.filter(m => m.sym === 'r2').map(m => m.id);
  for (const m of MAPS) { const n = m.sym === 'r2' ? 2 : m.sym === 'm4' ? 4 : 6; console.log(m.id, JSON.stringify(run(m.id, Array(n).fill('normal'), Array.from({ length: n }, (_, i) => n === 2 ? i : i % 2), 80, true))); }
  for (const [a, b] of [['hard', 'easy'], ['normal', 'easy'], ['hard', 'normal'], ['normal', 'normal'], ['insane', 'hard']]) { const w = [0, 0, 0], T = []; for (let i = 0; i < 20; i++) { const f = i % 2, r = run(two[i % two.length], f ? [b, a] : [a, b], [0, 1]); w[r.over === null || r.over < 0 ? 2 : r.over ^ f]++; T.push(r.turns); } T.sort((x, y) => x - y); console.log(a, 'v', b, 'win/loss/none', w.join('/'), 'turns median', T[10], 'range', T[0], T[19]); }
}
