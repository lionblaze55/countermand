// The scenery models: trees, stones, the building pads and what stands around a map. Like the units in
// models.js they are written as code; bake.mjs turns them into the triangles the game loads. Each one is made
// once per theme, since most of them take their colours (and some their shape) from it.
import * as THREE from 'three';
import { Geo } from './models.js';

// The colours of each theme. The game has its own copy for the ground it builds itself (core/gfx/Terrain.kt):
// change a colour in both, or the scenery stops matching the ground it stands on.
export const THEMES = {
  desert:  { sky: 0xd9b48a, fog: 0xc99a6c, sun: 0xfff0d2, sunI: 3.1, amb: 0x9db4d8, gnd: 0x8a5a34, a: 0xa87a50, b: 0x946542, c: 0xbf9466, rock: 0x8d5238, top: 0xb58258, water: 0x2d7f8f, bed: 0x6b4a30, hard: 0 },
  ice:     { sky: 0xb5cde0, fog: 0xa6c2d8, sun: 0xfff4e2, sunI: 2.7, amb: 0xa8c8f0, gnd: 0x708aa8, a: 0xa9bfd0, b: 0x8fabc2, c: 0xc6d6e2, rock: 0x60778f, top: 0xcfdde8, water: 0x1f6fa0, bed: 0x476a86, hard: 0 },
  jungle:  { sky: 0x9fc0a8, fog: 0x7fa58c, sun: 0xffefc6, sunI: 2.8, amb: 0x9fc8c0, gnd: 0x3f5a36, a: 0x5c7a3e, b: 0x4b6a37, c: 0x7a8f4c, rock: 0x59604f, top: 0x64823f, water: 0x3fa593, bed: 0x3d4a30, hard: 0 },
  lava:    { sky: 0x3a2320, fog: 0x3b201b, sun: 0xffd9b8, sunI: 3.4, amb: 0xb096a4, gnd: 0x6a3528, a: 0x6f6162, b: 0x5b4f52, c: 0x84706b, rock: 0x4a4248, top: 0x7a6a6a, water: 0xff5a14, bed: 0x5a1c0a, hard: 0 },
  station: { sky: 0x0d1420, fog: 0x101a29, sun: 0xe8f1ff, sunI: 2.8, amb: 0x7f9cc8, gnd: 0x2a3548, a: 0x66717f, b: 0x5b6573, c: 0x73808f, rock: 0x4a5564, top: 0x7c8a9a, water: 0x050a14, bed: 0x080c16, hard: 1 },
};

const G = () => new Geo();
export const PROPS = {
  tree0: (t) => t === 'jungle' ? G().cyl(0.09, 0.06, 0.9, 5, { y: 0.45, c: 0x5b4630 }).cyl(0.62, 0.3, 0.34, 7, { y: 1.02, c: 0x47702f }).cyl(0.5, 0.1, 0.4, 7, { y: 1.34, x: 0.06, c: 0x5c8a38 }).cyl(0.34, 0.08, 0.24, 6, { y: 0.84, x: 0.36, z: 0.2, c: 0x3d6429 }).done()
    : t === 'ice' ? G().cyl(0.07, 0.05, 0.4, 5, { y: 0.2, c: 0x54463a }).cyl(0.5, 0.2, 0.5, 6, { y: 0.55, c: 0x3f6660 }).cyl(0.4, 0.14, 0.45, 6, { y: 0.92, c: 0x4d7a70 }).cyl(0.27, 0, 0.5, 6, { y: 1.34, c: 0xdfeaf0 }).cyl(0.52, 0.42, 0.06, 6, { y: 0.44, c: 0xdfeaf0 }).done()
    : t === 'lava' ? G().cyl(0.2, 0, 1.5, 5, { y: 0.7, c: 0x3b3238, rx: 0.12 }).cyl(0.14, 0, 1.0, 5, { y: 0.45, x: 0.24, c: 0x4a3c42, rz: -0.35 }).cyl(0.12, 0, 0.8, 5, { y: 0.35, x: -0.2, z: 0.14, c: 0xb8431c, rz: 0.4 }).done()
    : G().cyl(0.13, 0.1, 1.1, 6, { y: 0.55, c: 0x6f8450 }).box(0.42, 0.14, 0.14, { x: 0.24, y: 0.62, c: 0x64784a, ch: 0.05 }).box(0.13, 0.42, 0.13, { x: 0.4, y: 0.82, c: 0x6f8450, ch: 0.05 }).cyl(0.42, 0.1, 0.3, 6, { y: 0.15, z: 0.32, c: 0x9a8248 }).done(),
  tree1: (t) => t === 'jungle' ? G().cyl(0.07, 0.05, 1.1, 5, { y: 0.5, rx: 0.14, c: 0x6a5236 }).box(0.9, 0.04, 0.2, { y: 1.08, z: 0.1, c: 0x6d9a3c, ch: 0.01, rz: 0.12 }).box(0.9, 0.04, 0.2, { y: 1.1, z: 0.1, ry: 1.05, c: 0x5c8a38, ch: 0.01, rz: -0.12 }).box(0.9, 0.04, 0.2, { y: 1.12, z: 0.1, ry: 2.1, c: 0x7aa646, ch: 0.01, rz: 0.1 }).done()
    : t === 'ice' ? G().cyl(0.24, 0, 1.0, 5, { y: 0.45, c: 0x8fc4e4, rx: 0.1 }).cyl(0.16, 0, 0.7, 5, { y: 0.3, x: 0.24, c: 0xb2dcf2, rz: -0.35 }).cyl(0.13, 0, 0.55, 5, { y: 0.24, x: -0.2, c: 0x7ab4d8, rz: 0.4 }).done()
    : t === 'lava' ? PROPS.tree0('lava') : G().cyl(0.46, 0.16, 0.36, 7, { y: 0.18, c: 0xa08a4c }).cyl(0.3, 0.05, 0.3, 6, { y: 0.4, x: 0.1, c: 0xb39c5a }).cyl(0.03, 0.02, 0.7, 4, { y: 0.55, x: -0.18, rz: 0.3, c: 0x6d5638 }).done(),
  stone: (t, th) => G().box(0.4, 0.26, 0.34, { y: 0.09, c: th.rock, ch: 0.1, tw: 0.6, td: 0.7 }).box(0.2, 0.16, 0.2, { x: 0.26, y: 0.05, z: 0.12, c: th.rock, ch: 0.05, tw: 0.6, ry: 0.6 }).done(),
  tuft: (t, th) => { const c = { desert: 0x9c8a4e, ice: 0xe8f2f8, jungle: 0x6f9440, lava: 0x6a3a2c }[t] || 0x888888, g = G(); for (let i = 0; i < 5; i++) g.cyl(0.03, 0, 0.26, 3, { y: 0.1, x: Math.sin(i * 1.3) * 0.08, z: Math.cos(i * 1.3) * 0.08, rx: Math.cos(i * 1.3) * 0.5, rz: -Math.sin(i * 1.3) * 0.5, c }); return g.done(); },
  // a hex slab of worn concrete with marker lights: building pad
  pad: (t) => { const c = { desert: 0xa09a90, ice: 0x9aa6b0, jungle: 0x94978e, lava: 0x807a7a, station: 0x8a95a2 }[t], g = G().cyl(1.4, 1.34, 0.1, 6, { y: 0.03, c }).cyl(1.16, 1.12, 0.03, 6, { y: 0.09, c: new THREE.Color(c).multiplyScalar(0.86).getHex() }); for (let i = 0; i < 6; i++) { const a = i * Math.PI / 3 + Math.PI / 6; g.box(0.16, 0.05, 0.16, { x: Math.cos(a) * 1.2, z: Math.sin(a) * 1.2, y: 0.1, ry: -a, c: 0xd08a2c, ch: 0.02 }); } return g.done(); },
  tele: () => { const g = G().cyl(1.35, 1.2, 0.16, 6, { y: 0.06, c: 0x39424d }).cyl(0.95, 0.9, 0.05, 12, { y: 0.16, c: 0x58e0ff }); for (let i = 0; i < 6; i++) { const a = i * Math.PI / 3; g.box(0.2, 0.5, 0.26, { x: Math.cos(a) * 1.08, z: Math.sin(a) * 1.08, y: 0.32, ry: -a, c: 0x8d9aa8, tw: 0.6, ch: 0.04 }); } return g.done(); },
  rubble: (t, th) => { const g = G(), c = new THREE.Color(th.rock).lerp(new THREE.Color(th.c), 0.35).getHex(); for (let i = 0; i < 13; i++) { const a = i * 2.4, d = 0.12 + (i % 5) * 0.17, s = 0.52 - d * 0.32; g.box(s, s * 0.75, s * 0.9, { x: Math.cos(a) * d, z: Math.sin(a) * d, y: 0.34 - d * 0.36, ry: a * 1.7, rx: 0.3 * Math.sin(a * 3), rz: 0.3 * Math.cos(a * 5), c, ch: s * 0.24, tw: 0.75, td: 0.75 }); } return g.done(); },
  barrier: () => { const g = G(); for (let i = 0; i < 3; i++) { const a = i * 2.0944; g.box(1.15, 0.5, 0.26, { x: Math.sin(a) * 0.55, z: Math.cos(a) * 0.55, y: 0.24, ry: a, c: 0x7a8796, ch: 0.07, td: 0.55 }).box(1.0, 0.08, 0.2, { x: Math.sin(a) * 0.55, z: Math.cos(a) * 0.55, y: 0.5, ry: a, c: 0xe0a030, ch: 0.02 }); } return g.done(); },
  crate: () => G().box(0.62, 0.62, 0.62, { y: 0.31, c: 0x7f8b63, ch: 0.05 }).box(0.66, 0.08, 0.66, { y: 0.2, c: 0x39424d }).box(0.66, 0.08, 0.66, { y: 0.46, c: 0x39424d }).box(0.44, 0.4, 0.44, { y: 0.82, x: 0.05, ry: 0.4, c: 0xa8763c, ch: 0.04 }).done(),
  tank: () => G().cyl(0.3, 0.3, 1.0, 10, { y: 0.55, c: 0x8c99a8 }).cyl(0.33, 0.33, 0.08, 10, { y: 0.25, c: 0x39424d }).cyl(0.33, 0.33, 0.08, 10, { y: 0.85, c: 0xe0a030 }).cyl(0.3, 0.16, 0.14, 10, { y: 1.12, c: 0x6f7c8a }).done(),
};
