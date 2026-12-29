// Unit and building models, built from code. Every model is a handful of named parts; each part is drawn with
// instancing, so a whole army costs one draw call per part. Forward is +z, up is +y, one tile is 2 units.
import * as THREE from 'three';

const M = 0x8f9cab, L = 0xc3ccd6, D = 0x48525f, K = 0x262c35, B = 0x161a20, O = 0xb9874a; // metals, dark to light, and copper

/** Collects triangles for one part. Colour options: c = base colour, t = how much team colour, e = glow. */
class Geo {
  constructor() { this.p = []; this.n = []; this.c = []; this.k = []; }
  tri(a, b, c, mid, o) {
    const ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
    let nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
    const l = Math.hypot(nx, ny, nz); if (l < 1e-9) return;
    nx /= l; ny /= l; nz /= l;
    if (nx * (a[0] - mid[0]) + ny * (a[1] - mid[1]) + nz * (a[2] - mid[2]) < 0) { const q = b; b = c; c = q; nx = -nx; ny = -ny; nz = -nz; }
    const col = new THREE.Color(o.c ?? M);
    for (const v of [a, b, c]) { this.p.push(...v); this.n.push(nx, ny, nz); this.c.push(col.r, col.g, col.b); this.k.push(o.t || 0, o.e || 0); }
  }
  /** Adds a convex shape given as faces, moved and turned by the options. */
  add(faces, o) {
    const m = new THREE.Matrix4().compose(new THREE.Vector3(o.x || 0, o.y || 0, o.z || 0),
      new THREE.Quaternion().setFromEuler(new THREE.Euler(o.rx || 0, o.ry || 0, o.rz || 0, 'YXZ')), new THREE.Vector3(1, 1, 1));
    const v = new THREE.Vector3(), mid = [0, 0, 0]; let n = 0;
    const F = faces.map(f => f.map(p => { v.set(...p).applyMatrix4(m); mid[0] += v.x; mid[1] += v.y; mid[2] += v.z; n++; return [v.x, v.y, v.z]; }));
    mid[0] /= n; mid[1] /= n; mid[2] /= n;
    for (const f of F) for (let i = 1; i < f.length - 1; i++) this.tri(f[0], f[i], f[i + 1], mid, o);
    if (o.mx) this.add(faces, { ...o, mx: 0, x: -(o.x || 0), ry: -(o.ry || 0), rz: -(o.rz || 0), sk: o.sk }); // mirrored copy
    return this;
  }
  /** Bevelled box. ch = bevel, tw/td = size of the top relative to the bottom, sz = top shifted forward. */
  box(w, h, d, o = {}) {
    const c = Math.min(o.ch ?? 0.04, w / 2.2, h / 2.2, d / 2.2), W = w / 2, H = h / 2, Z = d / 2, tw = o.tw ?? 1, td = o.td ?? 1, sz = o.sz || 0;
    const f = (x, y, z) => { const q = (y + H) / h; return [x * (1 + (tw - 1) * q), y, z * (1 + (td - 1) * q) + sz * q]; };
    const X = (a, b, e) => f(a * W, b * (H - c), e * (Z - c)), Y = (a, b, e) => f(a * (W - c), b * H, e * (Z - c)), Q = (a, b, e) => f(a * (W - c), b * (H - c), e * Z);
    const F = [];
    for (const s of [1, -1]) {
      F.push([X(s, 1, 1), X(s, 1, -1), X(s, -1, -1), X(s, -1, 1)], [Y(1, s, 1), Y(1, s, -1), Y(-1, s, -1), Y(-1, s, 1)], [Q(1, 1, s), Q(1, -1, s), Q(-1, -1, s), Q(-1, 1, s)]);
      for (const r of [1, -1]) {
        F.push([X(s, r, 1), X(s, r, -1), Y(s, r, -1), Y(s, r, 1)], [X(s, 1, r), X(s, -1, r), Q(s, -1, r), Q(s, 1, r)], [Y(1, s, r), Y(-1, s, r), Q(-1, s, r), Q(1, s, r)]);
        for (const q of [1, -1]) F.push([X(s, r, q), Y(s, r, q), Q(s, r, q)]);
      }
    }
    return this.add(F, o);
  }
  /** Cylinder or cone frustum. ax = 'y' (default), 'z' or 'x'. */
  cyl(r1, r2, h, n, o = {}) {
    const F = [[], []], P = (i, r, y) => { const a = (i + (o.ph ?? 0.5)) / n * Math.PI * 2, u = Math.cos(a) * r, v = Math.sin(a) * r; return o.ax === 'z' ? [u, v, y] : o.ax === 'x' ? [y, u, v] : [u, y, v]; };
    for (let i = 0; i < n; i++) {
      F.push([P(i, r1, -h / 2), P(i + 1, r1, -h / 2), P(i + 1, r2, h / 2), P(i, r2, h / 2)]);
      F[0].push(P(i, r1, -h / 2)); F[1].push(P(i, r2, h / 2));
    }
    return this.add(F, o);
  }
  /** Side profile [[z, y], ...] (convex) pulled out to a width, with bevelled edges. */
  prof(pts, w, o = {}) {
    const c = o.ch ?? 0.05, W = w / 2; let cz = 0, cy = 0;
    for (const p of pts) { cz += p[0] / pts.length; cy += p[1] / pts.length; }
    const ins = pts.map(([z, y]) => { const l = Math.hypot(z - cz, y - cy); return [z - (z - cz) / l * c, y - (y - cy) / l * c]; });
    const F = [ins.map(([z, y]) => [W, y, z]), ins.map(([z, y]) => [-W, y, z])];
    pts.forEach((p, i) => {
      const j = (i + 1) % pts.length, q = pts[j], a = ins[i], b = ins[j];
      F.push([[W - c, p[1], p[0]], [W - c, q[1], q[0]], [-W + c, q[1], q[0]], [-W + c, p[1], p[0]]],
        [[W, a[1], a[0]], [W, b[1], b[0]], [W - c, q[1], q[0]], [W - c, p[1], p[0]]], [[-W, a[1], a[0]], [-W, b[1], b[0]], [-W + c, q[1], q[0]], [-W + c, p[1], p[0]]]);
    });
    return this.add(F, o);
  }
  ring(r, th, h, n, o = {}) { // ring of boxes, for rotors and energy hoops
    for (let i = 0; i < n; i++) {
      const a = i / n * Math.PI * 2, s = 2 * r * Math.tan(Math.PI / n) * (o.gap ?? 1.02);
      this.box(s, h, th, { ch: o.ch ?? 0.01, ...o, x: (o.x || 0) + Math.sin(a) * r, z: (o.z || 0) + Math.cos(a) * r, ry: a });
    }
    return this;
  }
  done() {
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(this.p, 3));
    g.setAttribute('normal', new THREE.Float32BufferAttribute(this.n, 3));
    g.setAttribute('color', new THREE.Float32BufferAttribute(this.c, 3));
    g.setAttribute('kind', new THREE.Float32BufferAttribute(this.k, 2));
    return g;
  }
}
const G = () => new Geo();
const TEAM = { c: 0xffffff, t: 1 }, GLOW = { c: 0x101010, t: 0, e: 1 };
export { Geo };

export const PARTS = {
  // --- Walker Tank: low hull on four stout legs, long gun ---
  tank_hull: () => G()
    .prof([[0.62, 0.02], [0.72, 0.14], [0.5, 0.3], [-0.52, 0.32], [-0.66, 0.16], [-0.56, -0.06], [0.4, -0.08]], 0.74, { c: M })
    .prof([[0.5, 0.06], [0.56, 0.15], [0.42, 0.25], [-0.44, 0.27], [-0.5, 0.14], [-0.4, 0.02]], 0.96, { ...TEAM })
    .box(0.5, 0.06, 0.3, { y: 0.33, z: -0.34, c: K }).box(0.42, 0.05, 0.05, { y: 0.36, z: -0.28, c: B }).box(0.42, 0.05, 0.05, { y: 0.36, z: -0.4, c: B })
    .box(0.3, 0.05, 0.04, { y: 0.13, z: 0.69, ...GLOW }).cyl(0.09, 0.09, 0.14, 8, { ax: 'z', x: 0.2, y: 0.14, z: -0.68, c: K, mx: 1 }).cyl(0.055, 0.055, 0.02, 8, { ax: 'z', x: 0.2, y: 0.14, z: -0.76, ...GLOW, mx: 1 }),
  tank_turret: () => G()
    .cyl(0.32, 0.29, 0.1, 10, { y: 0.03, c: K })
    .prof([[0.42, 0.1], [0.34, 0.27], [-0.1, 0.36], [-0.44, 0.3], [-0.5, 0.12], [-0.3, 0.06], [0.3, 0.06]], 0.52, { c: L })
    .box(0.12, 0.17, 0.52, { x: 0.32, y: 0.19, z: -0.06, ...TEAM, mx: 1, ch: 0.05 })
    .box(0.18, 0.06, 0.18, { y: 0.37, z: -0.16, c: D }).cyl(0.012, 0.006, 0.5, 5, { x: 0.18, y: 0.6, z: -0.36, c: K }).box(0.2, 0.05, 0.05, { y: 0.27, z: 0.26, ...GLOW }),
  tank_gun: () => G()
    .box(0.2, 0.18, 0.24, { z: 0.06, c: D }).cyl(0.07, 0.065, 0.3, 8, { ax: 'z', z: 0.3, c: M }).cyl(0.048, 0.042, 0.62, 8, { ax: 'z', z: 0.66, c: D })
    .box(0.13, 0.12, 0.18, { z: 1.0, c: K, ch: 0.03 }).cyl(0.035, 0.035, 0.02, 8, { ax: 'z', z: 1.095, c: B }),
  leg_hip: () => G().cyl(0.13, 0.13, 0.16, 8, { ax: 'x', c: K }).cyl(0.08, 0.08, 0.2, 8, { ax: 'x', ...TEAM }),
  // leg segments run from the origin along +z with length 1 and get stretched to fit
  leg_thigh: () => G().box(0.17, 0.2, 0.92, { z: 0.48, c: M, ch: 0.05 }).box(0.19, 0.1, 0.5, { z: 0.44, y: 0.08, ...TEAM, ch: 0.03 }).cyl(0.11, 0.11, 0.2, 8, { ax: 'x', z: 1, c: K }),
  leg_shin: () => G().box(0.12, 0.15, 0.86, { z: 0.45, c: D, ch: 0.04 }).box(0.15, 0.09, 0.4, { z: 0.34, y: 0.06, c: L, ch: 0.03 }).cyl(0.03, 0.03, 0.6, 6, { ax: 'z', y: -0.1, z: 0.4, c: O }),
  leg_foot: () => G().box(0.26, 0.09, 0.34, { y: 0.045, z: 0.03, c: K, tw: 0.7, td: 0.7 }).box(0.13, 0.12, 0.14, { y: 0.11, c: D }),

  // --- Spider Artillery: small body slung under a very long howitzer, six thin legs ---
  spider_hull: () => G()
    .prof([[0.5, 0.05], [0.42, 0.24], [-0.1, 0.32], [-0.56, 0.24], [-0.66, 0.04], [-0.4, -0.12], [0.3, -0.1]], 0.5, { c: M })
    .prof([[0.3, 0.08], [0.24, 0.2], [-0.46, 0.22], [-0.52, 0.06]], 0.66, { ...TEAM })
    .cyl(0.17, 0.12, 0.24, 8, { ax: 'z', z: 0.55, y: 0.05, c: K }).cyl(0.045, 0.045, 0.02, 8, { ax: 'z', z: 0.68, y: 0.08, x: 0.06, ...GLOW, mx: 1 }).cyl(0.03, 0.03, 0.02, 6, { ax: 'z', z: 0.68, y: 0.0, x: 0.03, ...GLOW, mx: 1 })
    .box(0.36, 0.24, 0.3, { z: -0.62, y: 0.2, c: D, ch: 0.06 }).box(0.2, 0.05, 0.02, { z: -0.78, y: 0.24, ...GLOW }),
  spider_mount: () => G().cyl(0.24, 0.2, 0.14, 10, { y: 0.02, c: K }).box(0.09, 0.36, 0.34, { x: 0.2, y: 0.2, c: L, mx: 1, td: 0.6, ch: 0.04 }).cyl(0.07, 0.07, 0.5, 8, { ax: 'x', y: 0.32, c: D }),
  spider_gun: () => G()
    .box(0.24, 0.24, 0.6, { z: -0.14, c: M, ch: 0.06 }).box(0.27, 0.1, 0.36, { z: -0.12, y: 0.06, ...TEAM, ch: 0.03 }).cyl(0.1, 0.09, 0.5, 8, { ax: 'z', z: 0.36, c: D })
    .cyl(0.065, 0.055, 0.9, 8, { ax: 'z', z: 1.0, c: M }).box(0.06, 0.05, 1.0, { z: 0.6, y: 0.12, c: K }).cyl(0.1, 0.1, 0.16, 8, { ax: 'z', z: 1.46, c: K }).cyl(0.06, 0.06, 0.02, 8, { ax: 'z', z: 1.55, ...GLOW })
    .cyl(0.045, 0.045, 0.4, 6, { ax: 'z', z: 0.3, y: -0.13, c: O }),
  sleg_a: () => G().box(0.1, 0.13, 0.96, { z: 0.48, c: M, ch: 0.035 }).box(0.12, 0.06, 0.46, { z: 0.5, y: 0.055, ...TEAM, ch: 0.02 }).cyl(0.075, 0.075, 0.13, 8, { ax: 'x', z: 1, c: K }).cyl(0.08, 0.08, 0.14, 8, { ax: 'x', c: K }),
  sleg_b: () => G().box(0.085, 0.11, 0.5, { z: 0.24, c: D, ch: 0.03 }).box(0.06, 0.08, 0.56, { z: 0.7, c: L, ch: 0.02, tw: 1 }).cyl(0.045, 0.01, 0.14, 6, { ax: 'z', z: 1.0, c: K }),

  // --- Giant Mech: broad shoulders, small head sunk in the chest, big fists ---
  mech_pelvis: () => G().box(0.62, 0.26, 0.42, { c: K, ch: 0.07 }).box(0.24, 0.32, 0.5, { y: -0.04, c: M, ch: 0.06, tw: 1.5 }).box(0.28, 0.2, 0.06, { y: 0, z: 0.25, ...TEAM }).cyl(0.17, 0.17, 0.86, 10, { ax: 'x', c: D }),
  mech_torso: () => G()
    .cyl(0.26, 0.3, 0.22, 10, { y: 0.08, c: K })
    .prof([[0.42, 0.24], [0.56, 0.52], [0.42, 0.9], [0.05, 1.04], [-0.36, 0.98], [-0.5, 0.62], [-0.34, 0.2]], 0.86, { c: M, ch: 0.08 })
    .prof([[0.5, 0.44], [0.6, 0.58], [0.48, 0.86], [0.2, 0.95], [0.2, 0.4]], 0.44, { ...TEAM, ch: 0.06 })
    .box(0.3, 0.17, 0.2, { x: 0.31, y: 0.76, z: 0.42, c: L, mx: 1, ch: 0.05 }).box(0.62, 0.5, 0.26, { y: 0.66, z: -0.5, c: D, ch: 0.06 })
    .cyl(0.12, 0.15, 0.36, 8, { x: 0.2, y: 0.98, z: -0.52, c: K, mx: 1 }).cyl(0.1, 0.1, 0.02, 8, { x: 0.2, y: 1.17, z: -0.52, ...GLOW, mx: 1 })
    .cyl(0.13, 0.13, 0.05, 6, { ax: 'z', y: 0.62, z: 0.6, c: K }).cyl(0.085, 0.085, 0.03, 6, { ax: 'z', y: 0.62, z: 0.63, ...GLOW })
    .box(0.28, 0.2, 0.3, { y: 1.05, z: 0.14, c: D, ch: 0.06, tw: 0.7 }).box(0.22, 0.05, 0.03, { y: 1.05, z: 0.29, ...GLOW })
    .cyl(0.05, 0.05, 0.24, 6, { ax: 'z', x: 0.31, y: 0.76, z: 0.58, c: K, mx: 1 }),
  mech_shoulder: () => G().box(0.42, 0.42, 0.56, { c: M, ch: 0.1, tw: 0.75, td: 0.8 }).box(0.46, 0.22, 0.44, { y: 0.1, ...TEAM, ch: 0.07, tw: 0.75, td: 0.85 }).box(0.3, 0.04, 0.05, { y: -0.08, z: 0.28, c: K }),
  mech_arm: () => G().box(0.2, 0.22, 0.9, { z: 0.45, c: D, ch: 0.05 }).cyl(0.15, 0.15, 0.26, 8, { ax: 'x', z: 1, c: K }),
  mech_fore: () => G().box(0.32, 0.36, 0.62, { z: 0.34, c: M, ch: 0.08 }).box(0.36, 0.2, 0.42, { z: 0.36, y: 0.12, ...TEAM, ch: 0.05 })
    .box(0.4, 0.4, 0.36, { z: 0.82, c: K, ch: 0.09 }).box(0.085, 0.24, 0.12, { x: 0.06, z: 1.02, c: D, ch: 0.025, mx: 1 }).box(0.085, 0.24, 0.12, { x: 0.16, z: 1.01, c: D, ch: 0.025, mx: 1 }).box(0.34, 0.03, 0.04, { z: 0.66, y: 0.2, ...GLOW }),
  mech_thigh: () => G().box(0.28, 0.32, 0.9, { z: 0.46, c: D, ch: 0.07 }).box(0.3, 0.14, 0.56, { z: 0.44, y: 0.13, c: M, ch: 0.05 }).cyl(0.17, 0.17, 0.32, 8, { ax: 'x', z: 1, c: K }),
  mech_shin: () => G().box(0.34, 0.4, 0.86, { z: 0.5, c: M, ch: 0.09, }).box(0.38, 0.2, 0.52, { z: 0.44, y: 0.16, ...TEAM, ch: 0.06 }).box(0.24, 0.12, 0.2, { z: 0.06, y: 0.2, c: L, ch: 0.04 }).cyl(0.05, 0.05, 0.6, 6, { ax: 'z', y: -0.22, z: 0.45, c: O }),
  mech_foot: () => G().box(0.44, 0.16, 0.5, { y: 0.08, z: 0.05, c: K, ch: 0.05, tw: 0.75, td: 0.7 }).box(0.16, 0.1, 0.26, { x: 0.12, y: 0.05, z: 0.36, c: M, mx: 1, ch: 0.03 }).box(0.24, 0.12, 0.22, { y: 0.06, z: -0.26, c: D, ch: 0.04 }),

  // --- Hover Tank: flat wedge between two turbine pods, flame nozzle in front ---
  hover_hull: () => G()
    .prof([[0.78, 0.0], [0.7, 0.1], [0.2, 0.3], [-0.44, 0.32], [-0.68, 0.16], [-0.6, -0.08], [0.6, -0.1]], 0.6, { c: M })
    .prof([[0.56, 0.1], [0.16, 0.345], [-0.4, 0.37], [-0.5, 0.2]], 0.34, { ...TEAM })
    .box(0.3, 0.1, 0.24, { y: 0.31, z: 0.12, c: B, ch: 0.04, sz: -0.04, td: 0.6 }).box(0.24, 0.02, 0.05, { y: 0.27, z: 0.29, ...GLOW })
    .cyl(0.32, 0.27, 0.24, 12, { x: 0.52, y: 0.04, z: -0.24, c: D, mx: 1 }).cyl(0.35, 0.35, 0.07, 12, { x: 0.52, y: 0.1, z: -0.24, ...TEAM, mx: 1 }).cyl(0.24, 0.24, 0.02, 12, { x: 0.52, y: 0.17, z: -0.24, c: B, mx: 1 })
    .cyl(0.22, 0.22, 0.02, 12, { x: 0.52, y: -0.09, z: -0.24, ...GLOW, mx: 1 }).cyl(0.17, 0.15, 0.16, 10, { x: 0.36, y: 0.0, z: 0.42, c: D, mx: 1 }).cyl(0.11, 0.11, 0.02, 10, { x: 0.36, y: -0.09, z: 0.42, ...GLOW, mx: 1 })
    .box(0.05, 0.3, 0.34, { x: 0.22, y: 0.4, z: -0.54, c: L, mx: 1, sz: -0.14, td: 0.6, ch: 0.02 }),
  hover_gun: () => G().box(0.22, 0.14, 0.26, { c: K, ch: 0.04 }).cyl(0.075, 0.06, 0.34, 8, { ax: 'z', z: 0.24, c: D }).cyl(0.06, 0.1, 0.14, 8, { ax: 'z', z: 0.45, c: K }).cyl(0.06, 0.06, 0.02, 8, { ax: 'z', z: 0.53, c: 0xff7a1a, e: 0, t: 0 }).cyl(0.07, 0.07, 0.34, 8, { ax: 'z', x: 0.12, y: 0.07, z: -0.06, c: O, mx: 1 }),

  // --- Striker: forward-swept gunship ---
  striker_hull: () => G()
    .prof([[0.92, 0.0], [0.5, 0.13], [-0.1, 0.2], [-0.62, 0.12], [-0.7, -0.02], [-0.3, -0.12], [0.5, -0.1]], 0.3, { c: M })
    .box(0.18, 0.09, 0.4, { y: 0.15, z: 0.24, c: B, ch: 0.04, td: 0.6 }).box(0.32, 0.05, 0.3, { y: 0.14, z: -0.3, ...TEAM, ch: 0.02 })
    .add([[[0.12, 0.04, 0.12], [0.98, 0.0, 0.5], [0.98, 0.0, 0.22], [0.12, 0.04, -0.44]], [[0.12, -0.04, 0.12], [0.98, -0.025, 0.5], [0.98, -0.025, 0.22], [0.12, -0.04, -0.44]],
      [[0.12, 0.04, 0.12], [0.98, 0, 0.5], [0.98, -0.025, 0.5], [0.12, -0.04, 0.12]], [[0.12, 0.04, -0.44], [0.98, 0, 0.22], [0.98, -0.025, 0.22], [0.12, -0.04, -0.44]], [[0.98, 0, 0.5], [0.98, 0, 0.22], [0.98, -0.025, 0.22], [0.98, -0.025, 0.5]]], { ...TEAM })
    .add([[[-0.12, 0.04, 0.12], [-0.98, 0.0, 0.5], [-0.98, 0.0, 0.22], [-0.12, 0.04, -0.44]], [[-0.12, -0.04, 0.12], [-0.98, -0.025, 0.5], [-0.98, -0.025, 0.22], [-0.12, -0.04, -0.44]],
      [[-0.12, 0.04, 0.12], [-0.98, 0, 0.5], [-0.98, -0.025, 0.5], [-0.12, -0.04, 0.12]], [[-0.12, 0.04, -0.44], [-0.98, 0, 0.22], [-0.98, -0.025, 0.22], [-0.12, -0.04, -0.44]], [[-0.98, 0, 0.5], [-0.98, 0, 0.22], [-0.98, -0.025, 0.22], [-0.98, -0.025, 0.5]]], { ...TEAM })
    .cyl(0.13, 0.11, 0.6, 10, { ax: 'z', x: 0.27, y: 0.03, z: -0.42, c: D, mx: 1 }).cyl(0.085, 0.085, 0.03, 10, { ax: 'z', x: 0.27, y: 0.03, z: -0.73, ...GLOW, mx: 1 }).cyl(0.1, 0.1, 0.03, 10, { ax: 'z', x: 0.27, y: 0.03, z: -0.12, c: B, mx: 1 })
    .box(0.04, 0.28, 0.24, { x: 0.25, y: 0.24, z: -0.6, c: L, rz: -0.35, sz: -0.12, td: 0.6, mx: 1, ch: 0.015 }).cyl(0.028, 0.028, 0.46, 6, { ax: 'z', x: 0.46, y: -0.05, z: 0.42, c: K, mx: 1 }).box(0.09, 0.08, 0.3, { x: 0.46, y: -0.04, z: 0.2, c: D, mx: 1 })
    .box(0.03, 0.03, 0.26, { x: 0.985, y: 0, z: 0.36, ...GLOW, mx: 1 }),

  // --- Recon Drone: insect body, one big eye, four ducted rotors ---
  drone_body: () => G().prof([[0.34, 0.02], [0.26, 0.13], [-0.04, 0.17], [-0.3, 0.09], [-0.36, 0], [-0.1, -0.08], [0.24, -0.08]], 0.22, { c: L })
    .box(0.24, 0.05, 0.26, { y: 0.12, z: -0.08, ...TEAM }).cyl(0.1, 0.1, 0.06, 10, { ax: 'z', z: 0.33, y: 0.01, c: B }).cyl(0.065, 0.065, 0.03, 10, { ax: 'z', z: 0.37, y: 0.01, ...GLOW })
    .box(0.4, 0.035, 0.06, { x: 0.26, y: 0.07, z: 0.18, ry: -0.5, c: D, mx: 1 }).box(0.4, 0.035, 0.06, { x: 0.26, y: 0.07, z: -0.2, ry: 0.5, c: D, mx: 1 })
    .cyl(0.012, 0.005, 0.44, 5, { ax: 'z', x: 0.04, y: 0.1, z: 0.5, rx: -0.35, c: K, mx: 1 }).cyl(0.03, 0.006, 0.4, 6, { ax: 'z', z: -0.5, y: 0.03, c: K, ry: Math.PI }),
  drone_ring: () => G().ring(0.2, 0.025, 0.06, 12, { c: K }).ring(0.205, 0.02, 0.02, 12, { y: 0.03, ...GLOW }).cyl(0.03, 0.03, 0.08, 6, { c: D }),
  drone_blade: () => G().box(0.36, 0.008, 0.045, { c: L, ch: 0.002 }).box(0.045, 0.008, 0.36, { c: L, ch: 0.002 }),

  // --- Headquarters: three tiles wide ---
  hq_base: () => G()
    .cyl(2.75, 2.5, 0.3, 8, { y: 0.15, c: D }).cyl(2.3, 2.15, 0.2, 8, { y: 0.4, c: M }).ring(2.52, 0.05, 0.05, 8, { y: 0.3, ...GLOW, gap: 0.8 })
    .cyl(1.3, 1.0, 0.9, 8, { y: 0.95, c: M }).cyl(1.38, 1.38, 0.16, 8, { y: 0.62, ...TEAM }).cyl(1.04, 0.86, 0.5, 8, { y: 1.64, c: D }).cyl(1.12, 1.06, 0.14, 8, { y: 1.42, c: L }).cyl(0.72, 0.6, 0.3, 8, { y: 2.0, c: M })
    .ring(1.06, 0.06, 0.16, 8, { y: 1.62, ...GLOW, gap: 0.5 }),
  hq_wing: () => G() // four of these around the core
    .box(0.8, 0.62, 1.0, { y: 0.8, z: 1.72, c: M, tw: 0.8, td: 0.7, sz: -0.12, ch: 0.08 }).box(0.6, 0.34, 0.94, { y: 0.96, z: 1.74, ...TEAM, tw: 0.8, td: 0.75, sz: -0.08, ch: 0.05 }).box(0.44, 0.24, 0.06, { y: 0.68, z: 2.22, c: B })
    .box(0.34, 0.04, 0.04, { y: 0.84, z: 2.2, ...GLOW }).box(0.16, 1.5, 0.3, { y: 1.1, z: 1.22, c: D, rx: -0.42, ch: 0.05 }).cyl(0.09, 0.09, 0.44, 8, { x: 0.28, y: 1.2, z: 1.62, c: K, mx: 1 }),
  hq_ring: () => G().ring(0.92, 0.1, 0.12, 14, { ...TEAM }).ring(0.92, 0.12, 0.03, 14, { ...GLOW, gap: 0.9 }).box(0.1, 0.26, 0.1, { x: 0.92, c: L, mx: 1 }).box(0.1, 0.26, 0.1, { z: 0.92, c: L }).box(0.1, 0.26, 0.1, { z: -0.92, c: L }),
  hq_core: () => G().cyl(0.0, 0.26, 0.34, 6, { y: -0.17, c: 0xffffff, e: 0.9 }).cyl(0.26, 0.0, 0.5, 6, { y: 0.25, c: 0xffffff, e: 0.9 }),
  // --- Laser Cannon ---
  pad: () => G().cyl(0.92, 0.82, 0.16, 8, { y: 0.08, c: D }).cyl(0.72, 0.68, 0.08, 8, { y: 0.19, c: K }).ring(0.8, 0.04, 0.03, 8, { y: 0.16, ...GLOW, gap: 0.45 }),
  laser_base: () => G().cyl(0.46, 0.3, 0.5, 8, { y: 0.45, c: M }).box(0.2, 0.46, 0.5, { x: 0.42, y: 0.38, ...TEAM, tw: 0.6, td: 0.6, mx: 1, ch: 0.05 }).cyl(0.34, 0.34, 0.08, 10, { y: 0.74, c: K }),
  laser_head: () => G().box(0.14, 0.46, 0.4, { x: 0.27, y: 0.14, c: L, mx: 1, ch: 0.05, td: 0.7 }).box(0.17, 0.2, 0.3, { x: 0.28, y: 0.22, ...TEAM, mx: 1, ch: 0.04 })
    .box(0.36, 0.3, 0.7, { y: 0.2, z: -0.08, c: M, ch: 0.07 }).cyl(0.12, 0.09, 0.5, 8, { ax: 'z', y: 0.2, z: 0.48, c: D }).cyl(0.15, 0.15, 0.06, 8, { ax: 'z', y: 0.2, z: 0.4, c: K }).cyl(0.13, 0.13, 0.06, 8, { ax: 'z', y: 0.2, z: 0.58, c: K }).cyl(0.075, 0.075, 0.05, 8, { ax: 'z', y: 0.2, z: 0.74, c: 0xffffff, e: 1 })
    .box(0.26, 0.05, 0.4, { y: 0.37, z: -0.1, ...GLOW }),
  // --- Rocket Battery ---
  rocket_base: () => G().box(0.8, 0.34, 0.8, { y: 0.36, c: M, tw: 0.8, td: 0.8, ch: 0.08 }).box(0.86, 0.1, 0.5, { y: 0.32, ...TEAM, ch: 0.03 }).cyl(0.3, 0.3, 0.12, 10, { y: 0.58, c: K }),
  rocket_head: () => { const g = G().box(0.1, 0.4, 0.3, { x: 0.46, y: 0.16, c: D, mx: 1, ch: 0.04 }).box(0.8, 0.46, 0.8, { y: 0.32, c: M, ch: 0.05, rx: -0.3 }).box(0.84, 0.12, 0.5, { y: 0.42, z: -0.04, ...TEAM, rx: -0.3, ch: 0.03 });
    for (const x of [-0.25, 0, 0.25]) for (const y of [0.1, -0.11]) { const z = 0.4, c = Math.cos(-0.3), s = Math.sin(-0.3); g.cyl(0.09, 0.09, 0.05, 8, { ax: 'z', x, y: 0.32 + y * c - z * s, z: y * s + z * c, rx: -0.3, c: B }).cyl(0.045, 0.0, 0.1, 6, { ax: 'z', x, y: 0.32 + y * c - (z + 0.02) * s, z: y * s + (z + 0.02) * c, rx: -0.3, c: 0xff8a3a }); } return g; },
  // --- Incendiary Launcher: fuel tanks around a fat mortar ---
  incend_base: () => { const g = G().cyl(0.5, 0.42, 0.34, 8, { y: 0.4, c: M }).cyl(0.36, 0.36, 0.1, 10, { y: 0.62, c: K }); for (let i = 0; i < 3; i++) { const a = i * Math.PI * 2 / 3 + 0.5; g.cyl(0.17, 0.17, 0.6, 8, { x: Math.sin(a) * 0.56, z: Math.cos(a) * 0.56, y: 0.52, ...TEAM }).cyl(0.18, 0.1, 0.12, 8, { x: Math.sin(a) * 0.56, z: Math.cos(a) * 0.56, y: 0.88, c: 0xff8a2a }).cyl(0.185, 0.185, 0.06, 8, { x: Math.sin(a) * 0.56, z: Math.cos(a) * 0.56, y: 0.5, c: K }); } return g; },
  incend_head: () => G().box(0.13, 0.44, 0.36, { x: 0.29, y: 0.14, c: L, mx: 1, ch: 0.05, td: 0.7 }).cyl(0.24, 0.2, 0.6, 8, { ax: 'z', y: 0.3, z: 0.1, rx: -0.5, c: D }).cyl(0.27, 0.27, 0.12, 8, { ax: 'z', y: 0.46, z: 0.4, rx: -0.5, c: K }).cyl(0.17, 0.17, 0.03, 8, { ax: 'z', y: 0.5, z: 0.47, rx: -0.5, c: 0xff7a1a }).box(0.36, 0.26, 0.3, { y: 0.16, z: -0.26, ...TEAM, ch: 0.06 }).box(0.24, 0.05, 0.04, { y: 0.24, z: -0.42, ...GLOW }),
  // --- Plasmoid: three heavy legs carrying a caged ball of plasma ---
  plasma_hull: () => G().cyl(0.52, 0.4, 0.3, 6, { c: M }).cyl(0.56, 0.56, 0.12, 6, { y: 0.06, ...TEAM }).cyl(0.36, 0.44, 0.2, 6, { y: 0.24, c: D }).cyl(0.2, 0.3, 0.2, 6, { y: -0.22, c: K }).box(0.4, 0.07, 0.05, { y: 0.02, z: 0.5, ...GLOW }),
  plasma_cage: () => { const g = G().cyl(0.4, 0.46, 0.14, 8, { y: 0.02, c: K }).ring(0.52, 0.08, 0.12, 12, { y: 0.62, ...TEAM }).cyl(0.22, 0.1, 0.16, 8, { y: 1.2, c: K }); for (let i = 0; i < 3; i++) { const a = i * Math.PI * 2 / 3 + Math.PI; g.box(0.12, 0.66, 0.16, { x: Math.sin(a) * 0.5, z: Math.cos(a) * 0.5, y: 0.36, ry: a, rx: 0.12, c: L, ch: 0.04 }).box(0.1, 0.6, 0.13, { x: Math.sin(a) * 0.36, z: Math.cos(a) * 0.36, y: 0.92, ry: a, rx: -0.6, c: L, ch: 0.04 }); } return g.cyl(0.16, 0.12, 0.4, 8, { ax: 'z', y: 0.62, z: 0.66, c: D }).cyl(0.2, 0.2, 0.08, 8, { ax: 'z', y: 0.62, z: 0.84, c: K }); },
  plasma_ball: () => G().cyl(0.18, 0.34, 0.2, 8, { y: -0.2, c: 0xffffff, e: 1 }).cyl(0.34, 0.34, 0.16, 8, { c: 0xffffff, e: 1 }).cyl(0.34, 0.18, 0.2, 8, { y: 0.2, c: 0xffffff, e: 1 }),
  // --- Repair Station ---
  repair_base: () => { const g = G().cyl(0.5, 0.4, 0.3, 6, { y: 0.35, c: M }).cyl(0.52, 0.52, 0.08, 6, { y: 0.3, ...TEAM });
    for (let i = 0; i < 3; i++) { const a = i * Math.PI * 2 / 3, s = Math.sin(a), c = Math.cos(a); g.box(0.16, 0.7, 0.18, { x: s * 0.62, z: c * 0.62, y: 0.52, ry: a, rx: 0.25, c: D, ch: 0.04 }).box(0.13, 0.6, 0.14, { x: s * 0.52, z: c * 0.52, y: 1.05, ry: a, rx: -0.5, ...TEAM, ch: 0.04 }).box(0.08, 0.05, 0.1, { x: s * 0.36, z: c * 0.36, y: 1.32, ry: a, ...GLOW }); } return g; },
  repair_core: () => G().box(0.13, 0.44, 0.13, { c: 0x9dffc4, e: 0.35, ch: 0.02 }).box(0.44, 0.13, 0.13, { c: 0x9dffc4, e: 0.35, ch: 0.02 }).box(0.13, 0.13, 0.44, { c: 0x9dffc4, e: 0.35, ch: 0.02 }),
  // --- Repair Droid: a wedge of armour on two treads, all of it there to carry one arm that is too big for it ---
  droid_body: () => G()
    .prof([[0.4, 0.1], [0.3, 0.02], [-0.3, 0.02], [-0.42, 0.12], [-0.34, 0.24], [0.32, 0.24]], 0.17, { x: 0.27, c: K, mx: 1, ch: 0.03 }).cyl(0.075, 0.075, 0.19, 8, { ax: 'x', x: 0.27, y: 0.12, z: 0.27, c: D, mx: 1 }).cyl(0.075, 0.075, 0.19, 8, { ax: 'x', x: 0.27, y: 0.12, z: -0.27, c: D, mx: 1 }).cyl(0.06, 0.06, 0.19, 8, { ax: 'x', x: 0.27, y: 0.1, c: D, mx: 1 })
    .prof([[0.36, 0.2], [0.3, 0.27], [-0.32, 0.27], [-0.38, 0.2]], 0.2, { x: 0.275, ...TEAM, mx: 1, ch: 0.02 })
    .prof([[0.36, 0.14], [0.4, 0.21], [0.22, 0.34], [-0.28, 0.35], [-0.38, 0.24], [-0.32, 0.1]], 0.36, { c: M, ch: 0.05 }).box(0.26, 0.05, 0.16, { y: 0.35, z: -0.24, c: K, ch: 0.02 }).box(0.2, 0.035, 0.03, { y: 0.24, z: 0.375, rx: -0.7, ...GLOW }).box(0.03, 0.05, 0.1, { x: 0.09, y: 0.38, z: -0.24, ...GLOW, mx: 1 }),
  droid_turn: () => G().cyl(0.19, 0.165, 0.1, 8, { y: 0.05, c: D }).cyl(0.17, 0.17, 0.035, 8, { y: 0.09, ...GLOW }).box(0.075, 0.24, 0.24, { x: 0.125, y: 0.2, c: M, mx: 1, ch: 0.04, td: 0.65 }).cyl(0.085, 0.085, 0.34, 8, { ax: 'x', y: 0.27, c: K }),
  // the arm in two pieces, each from its own joint along +z
  droid_upper: () => G().box(0.17, 0.2, 0.6, { z: 0.29, c: L, ch: 0.05 }).box(0.2, 0.13, 0.36, { z: 0.26, y: 0.055, ...TEAM, ch: 0.045 }).box(0.09, 0.05, 0.34, { z: 0.3, y: -0.115, c: K, ch: 0.02 }).cyl(0.115, 0.115, 0.25, 8, { ax: 'x', z: 0.6, c: D }).cyl(0.06, 0.06, 0.27, 8, { ax: 'x', z: 0.6, ...GLOW }),
  droid_fore: () => G().box(0.15, 0.17, 0.42, { z: 0.25, c: M, ch: 0.045, tw: 0.9 }).box(0.17, 0.1, 0.24, { z: 0.22, y: 0.05, ...TEAM, ch: 0.035 }).box(0.24, 0.14, 0.13, { z: 0.49, c: D, ch: 0.045 }).prof([[0, 0.05], [0.14, 0.055], [0.29, 0.02], [0.3, -0.02], [0.14, -0.055], [0, -0.05]], 0.07, { x: 0.085, z: 0.52, c: L, mx: 1, ry: -0.13, ch: 0.02 }).cyl(0.045, 0.03, 0.08, 8, { ax: 'z', z: 0.58, c: 0x5affa0, e: 1 }),
  // --- Shield Generator: a coil between three swept fins, with a ring that floats over it ---
  aegis_base: () => { const g = G().cyl(0.62, 0.5, 0.26, 8, { y: 0.33, c: M }).cyl(0.52, 0.52, 0.08, 8, { y: 0.46, ...TEAM }).cyl(0.2, 0.15, 0.9, 8, { y: 0.92, c: D }).cyl(0.26, 0.26, 0.07, 10, { y: 0.72, c: O }).cyl(0.24, 0.24, 0.07, 10, { y: 0.9, c: O }).cyl(0.22, 0.22, 0.07, 10, { y: 1.08, c: O });
    for (let i = 0; i < 3; i++) { const a = i * Math.PI * 2 / 3 + Math.PI / 6, s = Math.sin(a), c = Math.cos(a); g.box(0.2, 0.66, 0.3, { x: s * 0.62, z: c * 0.62, y: 0.6, ry: a, rx: 0.2, c: L, td: 0.6, ch: 0.05 }).box(0.13, 0.62, 0.17, { x: s * 0.66, z: c * 0.66, y: 1.12, ry: a, rx: -0.28, ...TEAM, td: 0.5, ch: 0.04 }).box(0.09, 0.09, 0.12, { x: s * 0.56, z: c * 0.56, y: 1.44, ry: a, c: 0x7fdcff, e: 1, ch: 0.02 }); } return g; },
  aegis_core: () => G().cyl(0.0, 0.21, 0.2, 8, { y: -0.1, c: 0xbff0ff, e: 1 }).cyl(0.21, 0.0, 0.2, 8, { y: 0.1, c: 0xbff0ff, e: 1 }),
  aegis_ring: () => G().ring(0.42, 0.07, 0.06, 12, { c: 0x7fdcff, e: 0.8, gap: 0.55 }),
  // --- Mini Reactor: a glass core in a cage, with cooling fins on both sides ---
  reactor_base: () => { const g = G().box(1.02, 0.24, 0.86, { y: 0.32, c: M, tw: 0.9, td: 0.9, ch: 0.06 }).cyl(0.4, 0.36, 0.14, 10, { y: 0.5, c: K }).cyl(0.36, 0.42, 0.16, 10, { y: 1.12, ...TEAM }).cyl(0.2, 0.3, 0.12, 10, { y: 1.26, c: D }).cyl(0.08, 0.08, 0.2, 8, { y: 1.4, c: K });
    for (let i = 0; i < 4; i++) { const a = i * Math.PI / 2 + Math.PI / 4; g.box(0.07, 0.56, 0.09, { x: Math.sin(a) * 0.37, z: Math.cos(a) * 0.37, y: 0.82, ry: a, c: L, ch: 0.02 }); }
    for (let i = 0; i < 4; i++) g.box(0.06, 0.4, 0.5, { x: 0.52 + i * 0.09, y: 0.56 - i * 0.03, c: i % 2 ? D : O, ch: 0.02, mx: 1 });
    return g.box(0.5, 0.05, 0.05, { y: 0.34, z: 0.44, c: 0xffc85a, e: 1 }); },
  reactor_core: () => G().cyl(0.2, 0.27, 0.2, 8, { y: -0.14, c: 0xffd98a, e: 1 }).cyl(0.27, 0.2, 0.2, 8, { y: 0.06, c: 0xfff0c0, e: 1 }),
  // --- Vehicle Factory ---
  factory: () => G().box(1.86, 0.14, 1.86, { y: 0.07, c: D, ch: 0.05 })
    .prof([[0.62, 0.1], [0.62, 0.66], [0.36, 0.98], [-0.6, 0.98], [-0.86, 0.7], [-0.86, 0.1]], 1.5, { c: M, ch: 0.07 }).prof([[0.42, 0.72], [0.26, 1.04], [-0.44, 1.04], [-0.6, 0.72]], 1.1, { ...TEAM, ch: 0.05 })
    .box(0.96, 0.58, 0.06, { y: 0.4, z: 0.61, c: B, ch: 0.02 }).box(0.14, 0.76, 0.3, { x: 0.56, y: 0.46, z: 0.68, c: L, mx: 1, ch: 0.05 }).box(1.24, 0.14, 0.3, { y: 0.8, z: 0.66, c: K, ch: 0.04 }).box(0.8, 0.05, 0.03, { y: 0.8, z: 0.82, ...GLOW })
    .box(0.9, 0.03, 0.5, { y: 0.15, z: 0.82, c: K }).box(0.06, 0.02, 0.4, { x: 0.36, y: 0.17, z: 0.82, ...GLOW, mx: 1 }).cyl(0.13, 0.1, 0.6, 8, { x: 0.5, y: 1.2, z: -0.5, c: D, mx: 1 }).cyl(0.13, 0.13, 0.06, 8, { x: 0.5, y: 1.44, z: -0.5, ...TEAM, mx: 1 })
    .box(0.5, 0.12, 0.3, { y: 1.08, z: -0.1, c: K }).box(0.1, 0.3, 0.9, { x: 0.78, y: 0.4, z: -0.2, c: K, mx: 1 }),
  factory_crane: () => G().box(0.1, 0.1, 0.9, { c: O, ch: 0.02 }).box(0.16, 0.12, 0.18, { z: 0.2, y: -0.06, c: K }).box(0.03, 0.2, 0.03, { z: 0.2, y: -0.2, c: L }),
  // --- Missile Silo ---
  silo_base: () => { const g = G().cyl(0.84, 0.7, 0.5, 10, { y: 0.4, c: M }).ring(0.72, 0.2, 0.14, 10, { y: 0.62, ...TEAM }).cyl(0.52, 0.52, 0.04, 12, { y: 0.655, c: B }).ring(0.5, 0.04, 0.05, 12, { y: 0.67, ...GLOW, gap: 0.7 });
    for (let i = 0; i < 4; i++) { const a = i * Math.PI / 2 + Math.PI / 4; g.box(0.24, 0.7, 0.34, { x: Math.sin(a) * 0.82, z: Math.cos(a) * 0.82, y: 0.42, ry: a, c: D, td: 0.5, sz: -0.08, ch: 0.05 }); } return g; },
  silo_door: () => G().prof([[0, 0], [0, 0.07], [0.5, 0.07], [0.52, 0]], 0.9, { c: L, ch: 0.02 }).box(0.5, 0.02, 0.06, { z: 0.26, y: 0.075, c: 0xffb020 }),
  missile: () => G().cyl(0.13, 0.13, 0.7, 10, { c: L }).cyl(0.13, 0.0, 0.32, 10, { y: 0.51, ...TEAM }).cyl(0.14, 0.14, 0.08, 10, { y: 0.1, ...TEAM }).box(0.04, 0.24, 0.42, { y: -0.3, c: K }).box(0.42, 0.24, 0.04, { y: -0.3, c: K }).cyl(0.06, 0.1, 0.08, 8, { y: -0.38, c: B }),
  rocket: () => G().cyl(0.045, 0.045, 0.3, 6, { c: L }).cyl(0.045, 0, 0.12, 6, { y: 0.21, c: 0xff8a3a }).box(0.02, 0.1, 0.16, { y: -0.12, c: K }).box(0.16, 0.1, 0.02, { y: -0.12, c: K }),
  shell: () => G().cyl(0.035, 0.05, 0.3, 6, { c: 0xffd9a0, e: 0.6 }),
  // --- Power Station ---
  node_base: () => { const g = G().cyl(0.9, 0.78, 0.2, 6, { y: 0.1, c: D }).cyl(0.6, 0.5, 0.26, 6, { y: 0.32, c: M }).ring(0.84, 0.05, 0.05, 6, { y: 0.2, ...GLOW, gap: 0.8 });
    for (let i = 0; i < 3; i++) { const a = i * Math.PI * 2 / 3; g.box(0.18, 1.7, 0.26, { x: Math.sin(a) * 0.6, z: Math.cos(a) * 0.6, y: 0.9, ry: a, rx: -0.14, c: M, ch: 0.05, tw: 0.6, td: 0.6 }).box(0.2, 0.5, 0.1, { x: Math.sin(a) * 0.68, z: Math.cos(a) * 0.68, y: 0.95, ry: a, rx: -0.14, ...TEAM, ch: 0.03 }).box(0.08, 0.1, 0.16, { x: Math.sin(a) * 0.44, z: Math.cos(a) * 0.44, y: 1.72, ry: a, ...GLOW }); } return g; },
  node_ring: () => G().ring(0.4, 0.07, 0.07, 12, { ...GLOW, gap: 0.92 }).ring(0.44, 0.04, 0.1, 6, { c: D, gap: 0.4 }),
  node_core: () => G().cyl(0.07, 0.07, 1.5, 6, { c: 0xffffff, e: 1 }),
  chunk: () => G().box(0.2, 0.14, 0.24, { c: D, ch: 0.04, tw: 0.6 }).box(0.12, 0.05, 0.14, { y: 0.07, ...TEAM }),
};
