// Maps are described once for one base and copied around by symmetry, so every start is equal.
// Tile codes: 0 open, 1 cliff (blocks walking and sight), 2 water/lava/void (only flyers and hover tanks cross),
// 3 soft cover: trees that hide ground units, 4 low cover: rubble that makes shots miss,
// 5 building pad, 6 teleporter, 9 not part of the map.
import { around, dist, disc, line, turn } from './hex.js';

export const TILE = { OPEN: 0, ROCK: 1, WATER: 2, TREES: 3, COVER: 4, PAD: 5, TELE: 6, OUT: 9 };
// Features: ['r', code, column, row, width, height], ['o', code, column, row, radius], ['l', code, c0, r0, c1, r1], ['t', code, c, r].
// sym: r2 = half turn, m4 = mirrored both ways, h6 = six-way turn on a hexagonal board, h3 = three-way.
export const MAPS = [
  { id: 'fords', name: 'Twin Fords', theme: 'jungle', w: 20, h: 15, sym: 'r2', starts: [[2, 11]],
    nodes: [[3, 4], [7, 9]], pads: [[1, 9], [3, 13], [6, 12], [7, 13], [7, 5]],
    f: [['r', 2, 9, 0, 2, 15], ['r', 0, 8, 3, 4, 2], ['l', 1, 1, 7, 2, 7], ['l', 3, 5, 6, 6, 7], ['o', 3, 5, 1, 1], ['t', 4, 8, 11], ['t', 4, 6, 3], ['t', 4, 4, 7], ['t', 4, 8, 7], ['l', 3, 0, 5, 0, 6], ['t', 1, 4, 14]] },
  { id: 'gulch', name: 'Copper Gulch', theme: 'desert', w: 21, h: 13, sym: 'r2', starts: [[2, 6]],
    nodes: [[5, 1], [5, 11], [10, 6]], pads: [[4, 5], [4, 7], [8, 3]],
    f: [['l', 1, 7, 6, 7, 8], ['l', 1, 8, 1, 10, 1], ['t', 1, 7, 3], ['t', 4, 8, 5], ['t', 4, 5, 6], ['t', 4, 9, 9], ['o', 3, 3, 3, 1], ['l', 3, 8, 11, 9, 11], ['t', 4, 7, 10], ['t', 1, 1, 0], ['t', 1, 0, 1]] },
  { id: 'saddle', name: 'Snowline', theme: 'ice', w: 19, h: 17, sym: 'r2', starts: [[2, 2]],
    nodes: [[3, 9], [10, 3]], pads: [[4, 1], [2, 5], [7, 6], [6, 11]],
    f: [['l', 1, 6, 3, 6, 5], ['l', 1, 0, 6, 2, 7], ['o', 3, 6, 8, 1], ['l', 3, 6, 0, 7, 1], ['t', 4, 5, 6], ['t', 4, 8, 5], ['t', 4, 4, 12], ['l', 2, 9, 8, 9, 8], ['l', 2, 8, 9, 9, 9], ['t', 1, 13, 1], ['l', 3, 0, 12, 1, 13], ['t', 4, 7, 10]] },
  { id: 'isles', name: 'Shoalwater', theme: 'ice', w: 24, h: 15, sym: 'r2', starts: [[3, 7]], water: 1,
    nodes: [[4, 2], [4, 12], [11, 7]], pads: [[5, 6], [5, 8], [10, 4]], tele: [[6, 1], [12, 4]],
    f: [['r', 2, 0, 0, 24, 15], ['o', 0, 3, 7, 3], ['o', 0, 4, 2, 2], ['o', 0, 4, 12, 2], ['o', 0, 11, 7, 3], ['l', 0, 6, 8, 9, 8], ['l', 0, 3, 4, 3, 4], ['l', 0, 7, 12, 10, 10], ['l', 0, 6, 12, 8, 12], ['t', 0, 6, 1], ['t', 3, 1, 6], ['t', 3, 1, 8], ['t', 4, 7, 8], ['t', 4, 9, 11], ['t', 3, 9, 6], ['t', 3, 2, 12]] },
  { id: 'keep', name: 'Drydock Nine', theme: 'station', w: 25, h: 19, sym: 'm4', starts: [[2, 2]],
    nodes: [[8, 2], [2, 9], [12, 6]], pads: [[4, 3], [3, 5], [9, 9]], tele: [[5, 9], [12, 1]],
    f: [['l', 1, 6, 4, 9, 4], ['l', 1, 6, 5, 5, 7], ['o', 2, 8, 7, 1], ['t', 4, 5, 2], ['t', 4, 2, 6], ['l', 1, 11, 2, 11, 3], ['t', 3, 10, 5], ['t', 3, 5, 5], ['t', 4, 7, 9], ['t', 3, 11, 9], ['t', 4, 12, 4]] },
  { id: 'slag', name: 'Slag Fields', theme: 'lava', w: 27, h: 21, sym: 'm4', starts: [[3, 3]],
    nodes: [[9, 4], [4, 10], [13, 10]], pads: [[5, 4], [4, 6], [10, 8]],
    f: [['o', 2, 8, 8, 1], ['l', 2, 13, 0, 13, 4], ['l', 1, 6, 6, 7, 6], ['t', 4, 6, 3], ['t', 4, 5, 7], ['l', 3, 1, 6, 1, 7], ['l', 1, 11, 6, 11, 6], ['t', 4, 11, 9], ['t', 3, 10, 7], ['l', 1, 8, 10, 8, 10], ['t', 3, 11, 2], ['l', 3, 6, 10, 6, 10]] },
  { id: 'crown', name: 'Broken Crown', theme: 'desert', w: 27, h: 27, sym: 'h6', hexR: 13, starts: [[3, 13]],
    nodes: [[7, 9], [9, 13], [13, 13]], pads: [[5, 12], [5, 14]],
    f: [['t', 1, 6, 12], ['t', 1, 6, 14], ['t', 4, 7, 13], ['t', 3, 4, 10], ['t', 3, 3, 10], ['l', 1, 9, 10, 10, 10], ['t', 4, 11, 12], ['t', 3, 11, 11], ['t', 4, 2, 11]] },
];
export const mapById = id => MAPS.find(m => m.id === id) || MAPS[0];
export const mapSeats = m => m.starts.length * ({ r2: 2, m4: 4, h6: 6, h3: 3 }[m.sym] || 1);

const cache = {};
/** Expands a map: tiles, starts, power stations, pads (with the base or station each belongs to) and teleporters. */
export function buildMap(id) {
  if (typeof id !== 'string') return buildRaw(id);
  if (cache[id]) return cache[id];
  const m = mapById(id), { w, h } = m, cc = (w - 1) / 2, cr = (h - 1) / 2, hexa = m.sym[0] === 'h';
  const half = (x, y) => [w - 1 - x - (y & 1), h - 1 - y], flipX = (x, y) => [w - 1 - x - (y & 1), y], flipY = (x, y) => [x, h - 1 - y];
  const turns = hexa ? Array.from({ length: +m.sym[1] }, (_, i) => (x, y) => turn(x, y, cc, cr, i * 6 / +m.sym[1])) : { r2: [(x, y) => [x, y], half], m4: [(x, y) => [x, y], half, flipX, flipY] }[m.sym];
  const t = new Uint8Array(w * h), ok = (x, y) => x >= 0 && y >= 0 && x < w - (y & 1) && y < h && (!hexa || dist(x, y, cc, cr) <= m.hexR);
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) if (!ok(x, y)) t[y * w + x] = TILE.OUT;
  const set = (x, y, c) => { for (const s of turns) { const [a, b] = s(x, y); if (ok(a, b)) t[b * w + a] = c; } };
  for (const [k, c, ...a] of m.f) {
    if (k === 'r') for (let y = a[1]; y < a[1] + a[3]; y++) for (let x = a[0]; x < a[0] + a[2]; x++) set(x, y, c);
    if (k === 'o') for (const [x, y] of disc(a[0], a[1], a[2])) set(x, y, c);
    if (k === 'l') for (const [x, y] of line(a[0], a[1], a[2], a[3], 0)) set(x, y, c);
    if (k === 't') set(a[0], a[1], c);
  }
  const uniq = list => { const out = []; for (const s of turns) for (const [x, y] of list) { const p = s(x, y); if (!out.some(q => q[0] === p[0] && q[1] === p[1])) out.push(p); } return out; };
  const starts = uniq(m.starts), nodes = uniq(m.nodes), pads = uniq(m.pads || []);
  for (const [x, y] of [...starts, ...nodes]) { t[y * w + x] = TILE.OPEN; for (const [a, b] of around(x, y)) if (ok(a, b)) t[b * w + a] = TILE.PAD; }
  for (const [x, y] of pads) if (ok(x, y)) t[y * w + x] = TILE.PAD;
  // teleporters come in pairs: each one leads to its partner's copy on the same side
  const tele = {};
  if (m.tele) for (const s of turns) { const a = s(...m.tele[0]), b = s(...m.tele[1]), ka = a[1] * w + a[0], kb = b[1] * w + b[0]; if (tele[ka] === undefined && tele[kb] === undefined) { tele[ka] = kb; tele[kb] = ka; t[ka] = t[kb] = TILE.TELE; } }
  // whoever holds the closest base or station may build on a pad
  const zone = {};
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) if (t[y * w + x] === TILE.PAD) {
    let best = 1e9, z = null;
    starts.forEach(([a, b], i) => { const d = dist(x, y, a, b); if (d < best) { best = d; z = ['hq', i]; } });
    nodes.forEach(([a, b], i) => { const d = dist(x, y, a, b); if (d < best) { best = d; z = ['node', i]; } });
    zone[y * w + x] = z;
  }
  return cache[id] = { id, name: m.name, theme: m.theme, w, h, t, starts, nodes, zone, tele, ok };
}

// --- custom maps ---
// A custom map is plain data, so it can be saved, exported and sent to other players:
// { id, name, theme, w, h, t: [tile code per tile, row by row], starts: [[x, y]], nodes: [[x, y]], tele: [[tileA, tileB]] }
const pads = (t, w, starts, nodes) => { // whoever holds the closest base or station may build on a pad
  const zone = {};
  for (let k = 0; k < t.length; k++) if (t[k] === TILE.PAD) {
    const x = k % w, y = (k - x) / w; let best = 1e9, z = null;
    starts.forEach(([a, b], i) => { const d = dist(x, y, a, b); if (d < best) { best = d; z = ['hq', i]; } });
    nodes.forEach(([a, b], i) => { const d = dist(x, y, a, b); if (d < best) { best = d; z = ['node', i]; } });
    if (z) zone[k] = z;
  }
  return zone;
};
function buildRaw(m) {
  const key = JSON.stringify(m); if (cache[key]) return cache[key];
  const { w, h } = m, t = Uint8Array.from(m.t), ok = (x, y) => x >= 0 && y >= 0 && x < w && y < h && t[y * w + x] !== TILE.OUT;
  for (const [x, y] of [...m.starts, ...m.nodes]) t[y * w + x] = TILE.OPEN;
  const tele = {}; for (const [a, b] of m.tele || []) if (t[a] === TILE.TELE && t[b] === TILE.TELE) { tele[a] = b; tele[b] = a; }
  for (let k = 0; k < t.length; k++) if (t[k] === TILE.TELE && tele[k] === undefined) t[k] = TILE.OPEN; // a teleporter without a partner is just ground
  return cache[key] = { id: m.id, name: m.name, theme: m.theme, w, h, t, starts: m.starts.map(q => [...q]), nodes: m.nodes.map(q => [...q]), zone: pads(t, w, m.starts, m.nodes), tele, ok, custom: true };
}
/** A built-in map as editable data. */
export function rawFrom(id) {
  const b = buildMap(id), seen = new Set(), tele = [];
  for (const [a, c] of Object.entries(b.tele)) if (!seen.has(+a)) { seen.add(+a); seen.add(c); tele.push([+a, c]); }
  return { id: '', name: b.name + ' (edited)', theme: b.theme, w: b.w, h: b.h, t: [...b.t], starts: b.starts.map(q => [...q]), nodes: b.nodes.map(q => [...q]), tele };
}
/** An empty map: open ground with the ragged hex edge. */
export function blankMap(w, h, theme) { const t = new Array(w * h).fill(TILE.OPEN); for (let y = 1; y < h; y += 2) t[y * w + w - 1] = TILE.OUT; return { id: '', name: 'My map', theme, w, h, t, starts: [], nodes: [], tele: [] }; }
/** What stops a custom map from being playable, in plain words. Empty when it is fine. */
export function checkMap(m) {
  const out = [], { w, h } = m; if (m.starts.length < 2) out.push('Place at least two bases'); if (m.starts.length > 6) out.push('Six bases at most');
  if (!m.nodes.length) out.push('Place at least one power station'); if (out.length) return out;
  const b = buildRaw(m), walk = k => b.t[k] !== TILE.OUT && b.t[k] !== TILE.ROCK && b.t[k] !== TILE.WATER, node = new Set(m.nodes.map(([x, y]) => y * w + x)), seen = new Set(), q = [m.starts[0]];
  while (q.length) { const [x, y] = q.pop(), k = y * w + x; if (x < 0 || y < 0 || x >= w || y >= h || seen.has(k) || !walk(k) || node.has(k)) continue; seen.add(k); for (const p of around(x, y)) q.push(p); if (b.tele[k] !== undefined) q.push([b.tele[k] % w, Math.floor(b.tele[k] / w)]); }
  m.starts.forEach(([x, y], i) => { if (!seen.has(y * w + x)) out.push(`Base ${i + 1} cannot be reached on foot from base 1`); if (Object.values(b.zone).filter(z => z[0] === 'hq' && z[1] === i).length < 2) out.push(`Base ${i + 1} needs at least two pads next to it`); });
  m.nodes.forEach(([x, y], i) => { if (!around(x, y).some(([a, c]) => seen.has(c * w + a))) out.push(`Power station ${i + 1} cannot be reached on foot`); });
  const spots = [...m.starts, ...m.nodes]; if (spots.some(([x, y], i) => spots.some(([a, c], j) => j > i && dist(x, y, a, c) < 2))) out.push('Bases and stations need at least one tile between them');
  if ((m.tele || []).some(([a, c]) => b.tele[a] !== c)) out.push('A teleporter has lost its partner');
  return out;
}
