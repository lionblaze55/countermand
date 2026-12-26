// Hex grid maths. Tiles are stored as column and row; odd rows sit half a tile to the right ("odd-r").
// "Plane" coordinates are real positions where neighbouring tiles are exactly 1 apart.
// Only + - * / and rounding are used, so every device gets the same answers.
export const ROW = 0.8660254037844386;
const EVEN = [[1, 0], [0, 1], [-1, 1], [-1, 0], [-1, -1], [0, -1]], ODD = [[1, 0], [1, 1], [0, 1], [-1, 0], [0, -1], [1, -1]];
/** The six neighbours, clockwise from the right. */
export const around = (c, r) => (r & 1 ? ODD : EVEN).map(([a, b]) => [c + a, r + b]);
export const planeX = (c, r) => c + (r & 1) * 0.5;
export const planeY = r => r * ROW;
const axial = (c, r) => c - (r - (r & 1)) / 2;
/** Distance in tiles. */
export function dist(c0, r0, c1, r1) {
  const q = axial(c0, r0) - axial(c1, r1), r = r0 - r1;
  return Math.max(Math.abs(q), Math.abs(r), Math.abs(q + r));
}
function round(q, r) {
  let a = Math.round(q), b = Math.round(r); const s = -q - r, c = Math.round(s), da = Math.abs(a - q), db = Math.abs(b - r), dc = Math.abs(c - s);
  if (da > db && da > dc) a = -b - c; else if (db > dc) b = -a - c;
  return [a + (b - (b & 1)) / 2, b];
}
/** Tile under a plane position. */
export const fromPlane = (x, y) => { const r = y / ROW; return round(x - r / 2, r); };
/** Tiles on a straight line, both ends included. `nudge` shifts the line a hair to one side. */
export function line(c0, r0, c1, r1, nudge) {
  const n = dist(c0, r0, c1, r1), a = axial(c0, r0), b = axial(c1, r1), out = [];
  for (let i = 0; i <= n; i++) { const t = n ? i / n : 0; out.push(round(a + (b - a) * t + nudge * 1e-4, r0 + (r1 - r0) * t + nudge * 2e-4)); }
  return out;
}
/** Every tile within a distance. */
export function disc(c, r, R) {
  const out = [];
  for (let b = r - R; b <= r + R; b++) for (let a = c - R - 1; a <= c + R + 1; a++) if (dist(c, r, a, b) <= R) out.push([a, b]);
  return out;
}
/** Turns a tile around a centre by 60 degrees, n times. */
export function turn(c, r, cc, cr, n) {
  let q = axial(c, r) - axial(cc, cr), s = r - cr;
  for (let i = 0; i < n; i++) { const t = -s; s = q + s; q = t; }
  q += axial(cc, cr); s += cr; return [q + (s - (s & 1)) / 2, s];
}
