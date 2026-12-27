// Bakes the models into the file the game loads (core/src/main/resources/countermand/models.bin.gz).
//
//   cd reference/web && npm install        (once: three.js)
//   node tools/models/bake.mjs             (from the repo root)
//
// The models are written as code in reference/web/src/models.js (units, structures) and world.js (scenery),
// with three.js doing the maths. The game itself has no three.js, so this runs them once and stores the
// triangles: for every mesh its name, then per corner the position (16-bit, 1/4096 of a unit), the normal and
// the colour (8-bit each, colour as sRGB) and two flags (how much team colour, how much glow).
import { writeFileSync, readFileSync, mkdtempSync } from 'node:fs';
import { gzipSync } from 'node:zlib';
import { pathToFileURL } from 'node:url';
import { join, resolve } from 'node:path';

const src = resolve('reference/web/src');
const { PARTS } = await import(pathToFileURL(join(src, 'models.js')));
// world.js keeps its scenery list to itself: load a copy that hands it out
const tmp = join(src, '.bake-world.mjs');
writeFileSync(tmp, readFileSync(join(src, 'world.js'), 'utf8') + '\nexport { PROPS };\n');
const { PROPS, THEMES } = await import(pathToFileURL(tmp));
(await import('node:fs')).unlinkSync(tmp);

const meshes = [];
for (const [k, f] of Object.entries(PARTS)) meshes.push([k, f().done()]);
for (const theme of Object.keys(THEMES)) for (const [k, f] of Object.entries(PROPS)) meshes.push([`${k}@${theme}`, f(theme, THEMES[theme])]);

const srgb = v => Math.round(255 * (v <= 0.0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - 0.055));
const chunks = []; let tris = 0;
const head = Buffer.alloc(8); head.write('CMDL'); head.writeUInt32LE(meshes.length, 4); chunks.push(head);
for (const [name, g] of meshes) {
  const p = g.attributes.position.array, n = g.attributes.normal.array, c = g.attributes.color.array, k = g.attributes.kind?.array, N = p.length / 3;
  const nb = Buffer.from(name, 'utf8'), h = Buffer.alloc(1 + nb.length + 4); h.writeUInt8(nb.length, 0); nb.copy(h, 1); h.writeUInt32LE(N, 1 + nb.length); chunks.push(h);
  const b = Buffer.alloc(N * 14);
  for (let i = 0; i < N; i++) {
    for (let a = 0; a < 3; a++) { const v = Math.round(p[i * 3 + a] * 4096); if (Math.abs(v) > 32767) throw new Error(name + ' is too big to store'); b.writeInt16LE(v, i * 14 + a * 2); b.writeInt8(Math.round(n[i * 3 + a] * 127), i * 14 + 6 + a); b.writeUInt8(srgb(c[i * 3 + a]), i * 14 + 9 + a); }
    b.writeUInt8(Math.round((k ? k[i * 2] : 0) * 255), i * 14 + 12); b.writeUInt8(Math.round((k ? k[i * 2 + 1] : 0) * 255), i * 14 + 13);
  }
  chunks.push(b); tris += N / 3;
}
const raw = Buffer.concat(chunks), out = gzipSync(raw, { level: 9 });
writeFileSync('core/src/main/resources/countermand/models.bin.gz', out);
console.log(`${meshes.length} meshes, ${tris} triangles, ${raw.length} bytes, ${out.length} zipped`);
