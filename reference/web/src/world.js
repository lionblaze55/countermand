// The battlefield: ground, cliffs, water, props and the fog of war that is painted over all of them.
import * as THREE from 'three';
import { TILE } from './maps.js';
import { Geo } from './models.js';
import { ROW, around, fromPlane, planeX, planeY, dist } from './hex.js';

export const S = 2.5;                             // world units per tile
export const wx = v => (v + 0.5) * S;             // plane coordinate (see hex.js) to world
export const MARGIN = 8;                          // scenery tiles around the playable map
const RES = 4;                                    // fog texture detail per tile
export const tileOf = (X, Z) => fromPlane(X / S - 0.5, Z / S - 0.5);

export const THEMES = {
  desert:  { sky: 0xd9b48a, fog: 0xc99a6c, sun: 0xfff0d2, sunI: 3.1, amb: 0x9db4d8, gnd: 0x8a5a34, a: 0xa87a50, b: 0x946542, c: 0xbf9466, rock: 0x8d5238, top: 0xb58258, water: 0x2d7f8f, bed: 0x6b4a30, hard: 0 },
  ice:     { sky: 0xb5cde0, fog: 0xa6c2d8, sun: 0xfff4e2, sunI: 2.7, amb: 0xa8c8f0, gnd: 0x708aa8, a: 0xa9bfd0, b: 0x8fabc2, c: 0xc6d6e2, rock: 0x60778f, top: 0xcfdde8, water: 0x1f6fa0, bed: 0x476a86, hard: 0 },
  jungle:  { sky: 0x9fc0a8, fog: 0x7fa58c, sun: 0xffefc6, sunI: 2.8, amb: 0x9fc8c0, gnd: 0x3f5a36, a: 0x5c7a3e, b: 0x4b6a37, c: 0x7a8f4c, rock: 0x59604f, top: 0x64823f, water: 0x3fa593, bed: 0x3d4a30, hard: 0 },
  lava:    { sky: 0x3a2320, fog: 0x3b201b, sun: 0xffd9b8, sunI: 3.4, amb: 0xb096a4, gnd: 0x6a3528, a: 0x6f6162, b: 0x5b4f52, c: 0x84706b, rock: 0x4a4248, top: 0x7a6a6a, water: 0xff5a14, bed: 0x5a1c0a, hard: 0 },
  station: { sky: 0x0d1420, fog: 0x101a29, sun: 0xe8f1ff, sunI: 2.8, amb: 0x7f9cc8, gnd: 0x2a3548, a: 0x66717f, b: 0x5b6573, c: 0x73808f, rock: 0x4a5564, top: 0x7c8a9a, water: 0x050a14, bed: 0x080c16, hard: 1 },
};

// cheap repeatable noise
const h2 = (x, y) => { let n = Math.sin(x * 127.1 + y * 311.7) * 43758.5453; return n - Math.floor(n); };
const vn = (x, y) => { const i = Math.floor(x), j = Math.floor(y); let u = x - i, v = y - j; u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v);
  return (h2(i, j) * (1 - u) + h2(i + 1, j) * u) * (1 - v) + (h2(i, j + 1) * (1 - u) + h2(i + 1, j + 1) * u) * v; };
const fbm = (x, y) => vn(x, y) * 0.55 + vn(x * 2.1 + 7, y * 2.1) * 0.3 + vn(x * 4.3, y * 4.3 + 3) * 0.15;
const sm = (a, b, v) => { v = Math.min(1, Math.max(0, (v - a) / (b - a))); return v * v * (3 - 2 * v); };

/** Uniforms shared by everything that fog of war darkens. */
export const fow = { uFog: { value: null }, uFO: { value: new THREE.Vector2(-1, -1) }, uFS: { value: new THREE.Vector2(1, 1) }, uGrid: { value: 0 }, uTime: { value: 0 }, uFogC: { value: new THREE.Color(0x0a1420) } };

/** Adds fog of war (and optionally the tile grid) to a material. */
export function patchFog(mat, { grid = 0, hard = 0 } = {}) {
  mat.onBeforeCompile = sh => {
    Object.assign(sh.uniforms, fow);
    sh.vertexShader = sh.vertexShader.replace('#include <common>', '#include <common>\nvarying vec3 vW;')
      .replace('#include <project_vertex>', `#include <project_vertex>
        vec4 wq = vec4(transformed, 1.0);
        #ifdef USE_INSTANCING
          wq = instanceMatrix * wq;
        #endif
        vW = (modelMatrix * wq).xyz;`);
    sh.fragmentShader = sh.fragmentShader.replace('#include <common>', `#include <common>
      varying vec3 vW; uniform sampler2D uFog; uniform vec2 uFO, uFS; uniform float uGrid; uniform float uTime; uniform vec3 uFogC;
      float hsh(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
      float nz(vec2 p){ vec2 i = floor(p), f = fract(p); f = f*f*(3.-2.*f); return mix(mix(hsh(i), hsh(i+vec2(1,0)), f.x), mix(hsh(i+vec2(0,1)), hsh(i+vec2(1,1)), f.x), f.y); }`)
      .replace('#include <color_fragment>', `#include <color_fragment>
      ${grid ? `{ vec2 q = vW.xz; float g = nz(q*3.1)*.5 + nz(q*8.7)*.3 + nz(q*23.)*.2;
        diffuseColor.rgb *= .86 + g*.28;
        ${hard ? `vec2 pn = abs(fract(q/4.)-.5)*4.; float ln = smoothstep(1.94, 1.985, max(pn.x, pn.y));
        vec2 p2 = abs(fract(q/2.+.25)-.5)*2.; float l2 = smoothstep(.965,.985, max(p2.x,p2.y));
        diffuseColor.rgb *= 1. - ln*.5 - l2*.13; diffuseColor.rgb *= .93 + .1*hsh(floor(q/4.));` : ''} }` : ''}`)
      .replace('#include <tonemapping_fragment>', `
      { vec2 hp = vW.xz / ${S.toFixed(1)} - .5; vec4 fg = texture2D(uFog, clamp((hp - uFO) / uFS, .001, .999)); float inside = smoothstep(.42, .58, fg.g);
        ${grid ? `vec2 hr = vec2(1., 1.7320508), hh = hr * .5, ha = mod(hp + hh, hr) - hh, hb = mod(hp, hr) - hh, gv = abs(dot(ha, ha) < dot(hb, hb) ? ha : hb);
        float he = max(gv.x, gv.x * .5 + gv.y * .8660254), fw = fwidth(hp.x) + fwidth(hp.y);
        float gl = smoothstep(.5 - .012 - fw * .9, .5 - fw * .2, he) * uGrid * inside; gl_FragColor.rgb = mix(gl_FragColor.rgb, gl_FragColor.rgb * 1.55 + vec3(.02, .05, .07), gl * .6);
        gl_FragColor.rgb = mix(gl_FragColor.rgb, vec3(.3, .7, 1.), (1. - smoothstep(.0, .16, abs(fg.g - .5))) * .3);` : ''}
        float v = mix(.34, fg.r, inside);
        float lum = dot(gl_FragColor.rgb, vec3(.3,.59,.11));
        gl_FragColor.rgb = mix(vec3(.55, .78, 1.) * lum * .2 + gl_FragColor.rgb * .14 + uFogC * .35, gl_FragColor.rgb, v); }
      #include <tonemapping_fragment>`);
  };
  mat.customProgramCacheKey = () => 'fog' + grid + hard;
  return mat;
}

export class World {
  constructor(map, quality) {
    this.map = map; this.th = THEMES[map.theme];
    this.group = new THREE.Group();
    const { w, h } = map, fw = Math.ceil((w + 1) * RES), fh = Math.ceil((h * ROW + 1.2) * RES);
    fow.uFO.value.set(-1, -1); fow.uFS.value.set(fw / RES, fh / RES);
    this.fogNow = new Float32Array(w * h);
    this.fogTex = new THREE.DataTexture(new Uint8Array(fw * fh * 4), fw, fh); this.fogMap = new Int32Array(fw * fh);
    for (let y = 0; y < fh; y++) for (let x = 0; x < fw; x++) { const [c, r] = fromPlane((x + 0.5) / RES - 1, (y + 0.5) / RES - 1), i = map.ok(c, r) ? r * w + c : -1; this.fogMap[y * fw + x] = i; this.fogTex.image.data[(y * fw + x) * 4 + 1] = i < 0 ? 0 : 255; }
    this.fogTex.magFilter = this.fogTex.minFilter = THREE.LinearFilter; fow.uFog.value = this.fogTex;
    this.quality = quality;
    this.ground(); this.water(); this.props();
  }
  code(c, r) { return this.map.ok(c, r) ? this.map.t[r * this.map.w + c] : TILE.OUT; }
  /** Like code, but rivers and seas carry on past the edge of the map. */
  spill(c, r) { const m = this.map, k = this.code(c, r); if (k !== TILE.OUT) return k; const b = Math.min(m.h - 1, Math.max(0, r)), a = Math.min(m.w - 1 - (b & 1), Math.max(0, c)), q = this.code(a, b); return q === TILE.WATER ? q : TILE.OUT; }
  /** How much of a tile type surrounds a plane position, with ragged borders on natural maps. */
  mask(type, x, y, spill) {
    if (!this.th.hard) { x += (fbm(x * 1.7, y * 1.7) - 0.5) * 0.4; y += (fbm(x * 1.7 + 40, y * 1.7) - 0.5) * 0.4; }
    const [c, r] = fromPlane(x, y); let a = 0, b = 0;
    const add = (q, k) => { const dx = planeX(q, k) - x, dy = planeY(k) - y, w = Math.max(0, 1.05 - Math.sqrt(dx * dx + dy * dy)), v = w * w; b += v; if ((spill ? this.spill(q, k) : this.code(q, k)) === type) a += v; };
    add(c, r); for (const [q, k] of around(c, r)) add(q, k); return a / b;
  }
  /** How far outside the map a plane position is, in tiles. */
  beyond(x, y) { const m = this.map; if (m.theme && m.starts.length === 6) { const [c, r] = fromPlane(x, y); return dist(c, r, (m.w - 1) / 2, (m.h - 1) / 2) - (m.w - 1) / 2; } return Math.max(-0.5 - x, x - m.w + 0.5, -0.5 - y, y - (m.h - 1) * ROW - 0.5); }
  /** Ground height at a plane position. */
  height(x, y) {
    const hard = this.th.hard; let z = hard ? 0 : (fbm(x * 0.55, y * 0.55) - 0.5) * 0.2;
    const r = this.mask(TILE.ROCK, x, y), q = this.mask(TILE.WATER, x, y, true), out = this.beyond(x, y);
    if (hard) { z += sm(0.5, 0.56, r) * (1.9 + 0.3 * h2(Math.floor(x), Math.floor(y))); z -= sm(0.5, 0.56, q) * 5; if (out > 0) z += sm(0.5, 0.8, out) * -7; }
    else { const n = fbm(x * 0.9 + 9, y * 0.9); z += sm(0.38, 0.58, r) * (1.4 + n * 0.9) + sm(0.7, 0.92, r) * (0.6 + n * 0.9); z -= sm(0.34, 0.7, q) * 1; if (out > 0) z += (sm(0.8, 6, out) * (1 + fbm(x * 0.35, y * 0.35 + 5) * 5) + sm(0.3, 0.8, out) * 0.4 * fbm(x, y)) * (1 - sm(0.2, 0.6, q)); }
    return z;
  }
  ground() {
    const m = this.map, th = this.th, N = this.quality > 0 ? 4 : 3, W = m.w + MARGIN * 2, H = Math.ceil(m.h * ROW) + MARGIN * 2;
    const pos = [], col = [], nor = [];
    const V = (i, j) => { // corners pushed off the grid a little so the ground doesn't look like graph paper
      let x = i / N - MARGIN, y = j / N - MARGIN;
      if (!th.hard) { x += (h2(i, j) - 0.5) * 0.13; y += (h2(i + 50, j) - 0.5) * 0.13; }
      return [wx(x), this.height(x, y), wx(y)];
    };
    const grid = [];
    for (let j = 0; j <= H * N; j++) for (let i = 0; i <= W * N; i++) grid.push(V(i, j));
    const A = new THREE.Color(th.a), B = new THREE.Color(th.b), C = new THREE.Color(th.c), R = new THREE.Color(th.rock), T = new THREE.Color(th.top), D = new THREE.Color(th.bed), c = new THREE.Color();
    const tri = (a, b, d) => {
      const ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2], vx = d[0] - a[0], vy = d[1] - a[1], vz = d[2] - a[2];
      let nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx; const l = Math.hypot(nx, ny, nz) || 1; nx /= l; ny /= l; nz /= l;
      const cx = (a[0] + b[0] + d[0]) / 3 / S - 0.5, cy = (a[2] + b[2] + d[2]) / 3 / S - 0.5, y = (a[1] + b[1] + d[1]) / 3;
      const n = fbm(cx * 0.8, cy * 0.8), n2 = h2(cx * 3, cy * 3);
      c.copy(A).lerp(B, sm(0.35, 0.65, n)).lerp(C, sm(0.6, 0.8, fbm(cx * 0.35 + 3, cy * 0.35)) * 0.8);
      if (!th.hard) {
        if (y > 0.55) c.copy(T).lerp(C, n2 * 0.35);
        if (ny < 0.82) c.lerp(R, sm(0.86, 0.62, ny)).multiplyScalar(0.85 + 0.25 * vn(cx, y * 5));
        if (y < -0.22) c.lerp(D, sm(-0.2, -0.6, y));
        c.multiplyScalar(0.94 + n2 * 0.1);
      } else {
        if (y > 0.5) c.copy(T); if (ny < 0.7) c.copy(R).multiplyScalar(y < 0 ? 0.55 : 0.9); if (y < -2) c.copy(D);
      }
      pos.push(...a, ...b, ...d); for (let q = 0; q < 3; q++) { col.push(c.r, c.g, c.b); nor.push(nx, ny, nz); }
    };
    const row = W * N + 1;
    for (let j = 0; j < H * N; j++) for (let i = 0; i < W * N; i++) {
      const k = j * row + i, a = grid[k], b = grid[k + 1], d = grid[k + row], e = grid[k + row + 1];
      if ((i + j) % 2) { tri(a, d, b); tri(b, d, e); } else { tri(a, d, e); tri(a, e, b); }
    }
    const g = new THREE.BufferGeometry();
    g.setAttribute('position', new THREE.Float32BufferAttribute(pos, 3));
    g.setAttribute('normal', new THREE.Float32BufferAttribute(nor, 3));
    g.setAttribute('color', new THREE.Float32BufferAttribute(col, 3));
    const mat = patchFog(this.quality > 0 ? new THREE.MeshStandardMaterial({ vertexColors: true, roughness: th.hard ? 0.55 : 0.93, metalness: th.hard ? 0.35 : 0, envMapIntensity: 0.5 })
      : new THREE.MeshLambertMaterial({ vertexColors: true }), { grid: 1, hard: th.hard });
    const mesh = new THREE.Mesh(g, mat);
    mesh.receiveShadow = true; mesh.castShadow = false;
    this.group.add(mesh); this.groundMesh = mesh;
  }
  water() {
    const m = this.map, th = this.th;
    if (!m.t.includes(TILE.WATER)) return;
    if (th.hard) return this.stars();
    const lava = m.theme === 'lava';
    const g = new THREE.PlaneGeometry((m.w + MARGIN * 2) * S, (m.h * ROW + MARGIN * 2) * S, 1, 1).rotateX(-Math.PI / 2);
    const mat = new THREE.ShaderMaterial({ transparent: true, uniforms: { ...fow, uC: { value: new THREE.Color(th.water) }, uSky: { value: new THREE.Color(th.sky) } },
      vertexShader: 'varying vec3 vW; void main(){ vec4 w = modelMatrix*vec4(position,1.); vW = w.xyz; gl_Position = projectionMatrix*viewMatrix*w; }',
      fragmentShader: `varying vec3 vW; uniform float uTime; uniform vec3 uC, uSky, uFogC; uniform sampler2D uFog; uniform vec2 uFO, uFS;
        float hsh(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float nz(vec2 p){ vec2 i = floor(p), f = fract(p); f = f*f*(3.-2.*f); return mix(mix(hsh(i), hsh(i+vec2(1,0)), f.x), mix(hsh(i+vec2(0,1)), hsh(i+vec2(1,1)), f.x), f.y); }
        void main(){ vec2 q = vW.xz; float t = uTime;
          float a = nz(q*1.1 + vec2(t*.12, t*.35)) , b = nz(q*2.3 - vec2(t*.2, -t*.3)); float r = abs(a-b);
          ${lava ? `vec3 c = mix(vec3(1.,.72,.2), uC, smoothstep(.0,.22,r)); c = mix(c, vec3(.34,.13,.1), smoothstep(.2,.5,r)*.9); float al = 1.;`
            : `float l = smoothstep(.06,.0,r); vec3 c = mix(uC*.95, uC*1.35, a) + uSky*l*.45; float al = .78 + l*.2;`}
          vec4 fg = texture2D(uFog, clamp((q / ${S.toFixed(1)} - .5 - uFO) / uFS, .001, .999)); float v = mix(.4, fg.r, smoothstep(.42, .58, fg.g)); c = mix(uFogC*.7 + c*${lava ? '.35' : '.3'}, c, v);
          gl_FragColor = vec4(pow(c, vec3(${lava ? '2.2' : '1.45'})), al);
          #include <colorspace_fragment>
        }` });
    const mesh = new THREE.Mesh(g, mat);
    mesh.position.set(m.w * S / 2, -0.3, m.h * ROW * S / 2);
    this.group.add(mesh);
  }
  stars() {
    const p = []; for (let i = 0; i < 700; i++) p.push((Math.random() * 1.6 - 0.3) * this.map.w * S, -7 - Math.random() * 22, (Math.random() * 1.6 - 0.3) * this.map.h * S);
    const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(p, 3));
    this.group.add(new THREE.Points(g, new THREE.PointsMaterial({ color: 0xaaccff, size: 2, sizeAttenuation: false, fog: false })));
  }
  props() {
    const m = this.map, th = this.th, theme = m.theme, list = {};
    const put = (name, x, y, r, s, z) => (list[name] ||= []).push([wx(x), z ?? this.height(x, y) - 0.03, wx(y), r, s]);
    for (let y = 0; y < m.h; y++) for (let x = 0; x < m.w; x++) {
      const c = this.code(x, y), X = planeX(x, y), Y = planeY(y), r = n => h2(x * 7 + n, y * 13 + n * 3), at = (n, rad) => { const a = r(n) * 6.283, d = Math.sqrt(r(n + 1)) * rad; return [X + Math.cos(a) * d, Y + Math.sin(a) * d]; };
      if (c === TILE.TREES) { const n = theme === 'jungle' ? 6 : theme === 'station' ? 3 : 5; for (let i = 0; i < n; i++) { const a = i / n * 6.283 + r(1), d = i ? 0.3 + r(i + 40) * 0.08 : 0.05; put(theme === 'station' ? (r(i + 20) > 0.5 ? 'crate' : 'tank') : 'tree' + (r(i + 30) > 0.6 ? 1 : 0), X + Math.cos(a) * d, Y + Math.sin(a) * d, r(i + 5) * 6.3, 0.8 + r(i + 11) * 0.45); } }
      else if (c === TILE.COVER) put(th.hard ? 'barrier' : 'rubble', X, Y, Math.floor(r(1) * 6) * 1.0472, 1);
      else if (c === TILE.PAD) put('pad', X, Y, Math.floor(r(2) * 6) * 1.0472, 1, 0.02);
      else if (c === TILE.TELE) put('tele', X, Y, 0, 1, 0.02);
      else if (c === TILE.OPEN && !th.hard) { if (r(3) > 0.78) put('stone', ...at(4, 0.45), r(6) * 6, 0.35 + r(7) * 0.6); if (r(8) > 0.5) put('tuft', ...at(9, 0.5), r(11) * 6, 0.6 + r(12) * 0.7); if (r(13) > 0.5) put('tuft', ...at(14, 0.5), r(15) * 6, 0.6 + r(16) * 0.7); }
    }
    for (let i = 0; i < (th.hard ? 0 : 300); i++) { // greenery outside the border
      const x = h2(i, 1) * (m.w + MARGIN * 2) - MARGIN, y = h2(i, 2) * (m.h * ROW + MARGIN * 2) - MARGIN;
      if (this.beyond(x, y) > 0.4 && this.mask(TILE.WATER, x, y, true) < 0.1) put(h2(i, 3) > 0.4 ? 'tree0' : 'stone', x, y, h2(i, 4) * 6, 1 + h2(i, 5));
    }
    const mat = patchFog(this.quality > 0 ? new THREE.MeshStandardMaterial({ vertexColors: true, roughness: 0.85, metalness: th.hard ? 0.4 : 0, envMapIntensity: 0.5 }) : new THREE.MeshLambertMaterial({ vertexColors: true }));
    const o = new THREE.Object3D();
    for (const [name, arr] of Object.entries(list)) {
      const mesh = new THREE.InstancedMesh(PROPS[name](theme, th), mat, arr.length);
      arr.forEach(([x, y, z, r, s], i) => { o.position.set(x, y, z); o.rotation.set(0, r, 0); o.scale.set(s, s, s); o.updateMatrix(); mesh.setMatrixAt(i, o.matrix); });
      mesh.castShadow = name !== 'tuft' && name !== 'pad'; mesh.receiveShadow = true; mesh.frustumCulled = false;
      this.group.add(mesh);
    }
  }
  /** Eases the fog of war towards what the player's team can see. */
  updateFog(vis, dt, instant) {
    const n = this.fogNow.length, k = instant ? 1 : 1 - Math.exp(-dt * 5); let changed = false;
    for (let i = 0; i < n; i++) { const to = vis ? vis[i] : 1, v = this.fogNow[i]; if (v === to) continue; this.fogNow[i] = Math.abs(to - v) > 0.004 ? v + (to - v) * k : to; changed = true; }
    if (!changed) return;
    const d = this.fogTex.image.data, m = this.fogMap; for (let i = 0; i < m.length; i++) if (m[i] >= 0) d[i * 4] = this.fogNow[m[i]] * 255; this.fogTex.needsUpdate = true;
  }
  dispose() { this.group.traverse(o => { if (o.geometry) o.geometry.dispose(); if (o.material) o.material.dispose(); if (o.dispose) o.dispose(); }); this.fogTex.dispose(); }
}

const G = () => new Geo();
const PROPS = {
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
