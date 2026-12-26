// Draws the battle: camera, instanced units with walking legs, planning overlays, effects and health bars.
// It only reads the simulation, it never changes it.
import * as THREE from 'three';
import { EffectComposer } from 'three/addons/postprocessing/EffectComposer.js';
import { RenderPass } from 'three/addons/postprocessing/RenderPass.js';
import { UnrealBloomPass } from 'three/addons/postprocessing/UnrealBloomPass.js';
import { OutputPass } from 'three/addons/postprocessing/OutputPass.js';
import { PARTS } from './models.js';
import { World, S, wx, tileOf, fow, THEMES } from './world.js';
import { T, COLORS, CAPTURE_TICKS, ORBITAL } from './data.js';
import { ROW, around, disc, planeX, planeY } from './hex.js';

const { PI, sin, cos, hypot, atan2, min, max, abs, random, exp, floor } = Math;
const lerp = (a, b, k) => a + (b - a) * k;
const V3 = (x = 0, y = 0, z = 0) => new THREE.Vector3(x, y, z);
const angd = (a, b) => { let d = (b - a) % (2 * PI); if (d > PI) d -= 2 * PI; if (d < -PI) d += 2 * PI; return d; };
const rand = (a, b) => a + random() * (b - a);
const ARRIVE = 1.1; // seconds a new unit takes to appear
const sfxReady = (R, X, Z) => { R.rings.push({ x: X, y: 0.2, z: Z, r: 0.3, to: 2, life: 0.6, max: 0.6, col: ORB }); R.onArrive?.(X, Z); };
export const FLY = { hover: 0.55, striker: 2.5, drone: 2.1 };

/** One part of a model, drawn for all units at once. */
class Pool {
  constructor(geo, mat, scene, shadow) {
    this.cap = 24; this.n = 0; this.geo = geo; this.mat = mat; this.scene = scene; this.shadow = shadow; this.make();
  }
  make() {
    const old = this.mesh;
    this.geo.setAttribute('iTeam', this.team = new THREE.InstancedBufferAttribute(new Float32Array(this.cap * 3), 3).setUsage(THREE.DynamicDrawUsage));
    this.geo.setAttribute('iFx', this.fx = new THREE.InstancedBufferAttribute(new Float32Array(this.cap * 4), 4).setUsage(THREE.DynamicDrawUsage));
    const m = this.mesh = new THREE.InstancedMesh(this.geo, this.mat, this.cap);
    m.instanceMatrix.setUsage(THREE.DynamicDrawUsage);
    m.frustumCulled = false; m.castShadow = this.shadow; m.receiveShadow = this.shadow;
    if (old) { m.instanceMatrix.array.set(old.instanceMatrix.array); this.scene.remove(old); old.dispose(); }
    this.scene.add(m);
  }
  push(mx, c, fx) {
    if (this.n >= this.cap) {
      const t = this.team.array, f = this.fx.array; this.cap *= 2; this.make(); this.team.array.set(t); this.fx.array.set(f);
    }
    const i = this.n++;
    this.mesh.instanceMatrix.array.set(mx.elements, i * 16);
    this.team.array[i * 3] = c.r; this.team.array[i * 3 + 1] = c.g; this.team.array[i * 3 + 2] = c.b;
    this.fx.array.set(fx, i * 4);
  }
  flush() {
    const m = this.mesh; m.count = this.n; m.visible = this.n > 0;
    if (this.n) { m.instanceMatrix.needsUpdate = this.team.needsUpdate = this.fx.needsUpdate = true; }
    this.n = 0;
  }
}

/** A growing list of coloured triangles rebuilt every frame: paths, rings, beams, sprites. */
class Batch {
  constructor(scene, mat, cap) {
    this.cap = cap; this.g = new THREE.BufferGeometry();
    this.p = new Float32Array(cap * 3); this.c = new Float32Array(cap * 4); this.u = new Float32Array(cap * 3);
    for (const [k, a, s] of [['position', this.p, 3], ['aCol', this.c, 4], ['aUv', this.u, 3]]) this.g.setAttribute(k, new THREE.BufferAttribute(a, s).setUsage(THREE.DynamicDrawUsage));
    this.m = new THREE.Mesh(this.g, mat); this.m.frustumCulled = false; this.n = 0; scene.add(this.m);
  }
  v(x, y, z, r, g, b, a, u, w, k) {
    const i = this.n++; if (i >= this.cap) { this.n = this.cap; return; }
    this.p[i * 3] = x; this.p[i * 3 + 1] = y; this.p[i * 3 + 2] = z; this.c[i * 4] = r; this.c[i * 4 + 1] = g; this.c[i * 4 + 2] = b; this.c[i * 4 + 3] = a; this.u[i * 3] = u; this.u[i * 3 + 1] = w; this.u[i * 3 + 2] = k;
  }
  quad(a, b, c, d, col, al, k = 0) { // corners in order; k picks the look in the shader
    const { r, g, b: bl } = col;
    if (this.n + 6 > this.cap) return;
    this.v(a[0], a[1], a[2], r, g, bl, al, 0, 0, k); this.v(b[0], b[1], b[2], r, g, bl, al, 1, 0, k); this.v(c[0], c[1], c[2], r, g, bl, al, 1, 1, k);
    this.v(a[0], a[1], a[2], r, g, bl, al, 0, 0, k); this.v(c[0], c[1], c[2], r, g, bl, al, 1, 1, k); this.v(d[0], d[1], d[2], r, g, bl, al, 0, 1, k);
  }
  flush() {
    this.g.setDrawRange(0, this.n); this.m.visible = this.n > 0;
    if (this.n) for (const k of ['position', 'aCol', 'aUv']) { const a = this.g.attributes[k]; a.clearUpdateRanges(); a.addUpdateRange(0, this.n * a.itemSize); a.needsUpdate = true; }
    this.n = 0;
  }
}
// looks: 0 flat, 1 soft round glow, 2 smoke puff, 3 beam (soft edges), 4 ring, 5 dashes that move
const batchMat = add => new THREE.ShaderMaterial({ transparent: true, depthWrite: false, side: THREE.DoubleSide, blending: add ? THREE.AdditiveBlending : THREE.NormalBlending, uniforms: { uTime: fow.uTime },
  vertexShader: 'attribute vec4 aCol; attribute vec3 aUv; varying vec4 vC; varying vec3 vU; void main(){ vC=aCol; vU=aUv; gl_Position=projectionMatrix*modelViewMatrix*vec4(position,1.); }',
  fragmentShader: `varying vec4 vC; varying vec3 vU; uniform float uTime;
    float hsh(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
    float nz(vec2 p){ vec2 i = floor(p), f = fract(p); f = f*f*(3.-2.*f); return mix(mix(hsh(i), hsh(i+vec2(1,0)), f.x), mix(hsh(i+vec2(0,1)), hsh(i+vec2(1,1)), f.x), f.y); }
    void main(){ float a = vC.a; float k = floor(vU.z + .001), s = fract(vU.z); vec2 q = vU.xy*2.-1.; vec3 col = vC.rgb;
      if (k == 1.) { float d = max(0., 1.-length(q)); a *= d*d*(1.+d); col += vec3(d*d*d*.6); }
      else if (k == 2.) { float n = nz(q*2.2+s*40.)*.6+nz(q*5.+s*70.)*.4; a *= smoothstep(1., .35, length(q)+n*.55); col *= .75+n*.5; }
      else if (k == 3.) { float d = 1.-abs(q.y); a *= d*d; col += vec3(d*d*d*d*.8); }
      else if (k == 4.) { float d = length(q); a *= smoothstep(1., .96, d)*smoothstep(.76, .96, d)*.8; }
      else if (k == 5.) { a *= step(.42, fract(vU.x*1.0 - uTime*1.4)); }
      if (a < .004) discard; gl_FragColor = vec4(max(col, 0.), a);
      #include <colorspace_fragment>
    }` });

export class Renderer {
  constructor(canvas, opts) {
    this.canvas = canvas; this.opts = opts;
    const q = this.q = opts.quality; // 0 low, 1 medium, 2 high
    const r = this.r = new THREE.WebGLRenderer({ canvas, antialias: q > 0, powerPreference: 'high-performance' });
    r.shadowMap.enabled = q > 0; r.shadowMap.type = THREE.PCFShadowMap;
    r.toneMapping = THREE.ACESFilmicToneMapping; r.toneMappingExposure = 0.74;
    this.scene = new THREE.Scene();
    this.cam = new THREE.PerspectiveCamera(32, 1, 1, 400);
    this.rig = { x: 10, z: 10, dist: 30, yaw: 0, pitch: 0.95, tx: 10, tz: 10, td: 30, ty: 0, shake: 0 };
    this.sun = new THREE.DirectionalLight(0xffffff, 3); this.scene.add(this.sun, this.sun.target);
    if (q > 0) { this.sun.castShadow = true; this.sun.shadow.mapSize.set(q > 1 ? 2048 : 1024, q > 1 ? 2048 : 1024); this.sun.shadow.bias = -0.0008; this.sun.shadow.normalBias = 0.03; }
    this.hemi = new THREE.HemisphereLight(0xffffff, 0x555555, 1.2); this.scene.add(this.hemi);
    this.pools = {}; this.ghosts = {};
    this.mat = this.partMaterial(false); this.gmat = this.partMaterial(true);
    for (const [k, f] of Object.entries(PARTS)) {
      const g = f().done();
      this.pools[k] = new Pool(g, this.mat, this.scene, q > 0);
      this.ghosts[k] = null; // made when first needed
    }
    const A = batchMat(true), N = batchMat(false);
    A.polygonOffset = N.polygonOffset = false;
    this.flat = new Batch(this.scene, N, 60000); this.flat.m.renderOrder = 3;
    this.glow = new Batch(this.scene, A, 40000); this.glow.m.renderOrder = 6;
    this.smoke = new Batch(this.scene, N.clone(), 12000); this.smoke.m.renderOrder = 5; this.smoke.m.material.uniforms.uTime = fow.uTime;
    this.bars = new Batch(this.scene, (() => { const m = N.clone(); m.depthTest = false; m.uniforms.uTime = fow.uTime; return m; })(), 24000); this.bars.m.renderOrder = 9;
    this.views = new Map(); this.parts = []; this.beams = []; this.rings = []; this.chunks = []; this.decals = []; this.late = [];
    this.colors = COLORS.map(c => new THREE.Color(c.hex));
    this.white = new THREE.Color(1, 1, 1); this.grey = new THREE.Color(0.55, 0.6, 0.66);
    this.time = 0; this.scale = 1; this.slow = 0;
    this.env = {};
    if (q > 1) this.setupBloom();
    this.resize();
  }
  setupBloom() {
    this.comp = new EffectComposer(this.r, new THREE.WebGLRenderTarget(4, 4, { type: THREE.HalfFloatType, samples: 4 }));
    this.comp.addPass(new RenderPass(this.scene, this.cam));
    this.bloom = new UnrealBloomPass(new THREE.Vector2(256, 256), 0.38, 0.45, 1.5); this.comp.addPass(this.bloom);
    this.comp.addPass(new OutputPass());
  }
  partMaterial(ghost) {
    const o = { vertexColors: true };
    const m = this.q > 0 ? new THREE.MeshStandardMaterial({ ...o, roughness: 0.42, metalness: 0.55, envMapIntensity: 1 }) : new THREE.MeshLambertMaterial(o);
    if (ghost) { m.transparent = true; m.depthWrite = false; }
    m.onBeforeCompile = sh => {
      sh.uniforms.uTime = fow.uTime;
      sh.vertexShader = sh.vertexShader.replace('#include <common>', '#include <common>\nattribute vec2 kind; attribute vec3 iTeam; attribute vec4 iFx; varying vec2 vK; varying vec3 vT, vO, vP; varying vec4 vF; varying vec3 vN2;')
        .replace('#include <project_vertex>', '#include <project_vertex>\nvK = kind; vT = iTeam; vF = iFx; vO = position; vN2 = normal; vP = (instanceMatrix * vec4(transformed, 1.)).xyz;');
      sh.fragmentShader = sh.fragmentShader.replace('#include <common>', '#include <common>\nvarying vec2 vK; varying vec3 vT, vO, vP; varying vec4 vF; varying vec3 vN2; uniform float uTime;')
        .replace('#include <color_fragment>', `#include <color_fragment>
          // iFx: x = hit flash, y = arrival height (parts above it are still missing), z = glow strength, w = darkness
          if (vF.y < 90. && vP.y > vF.y) discard;
          diffuseColor.rgb = mix(diffuseColor.rgb, vT * .82 + .03, vK.x);
          vec3 an = abs(vN2); vec2 pq = an.x > an.y && an.x > an.z ? vO.zy : an.y > an.z ? vO.xz : vO.xy; // panel seams
          vec2 pl = abs(fract(pq * 3.1 + .27) - .5); float seam = smoothstep(.482, .497, max(pl.x, pl.y)) * (1. - vK.y);
          float fwp = fwidth(pq.x) + fwidth(pq.y); diffuseColor.rgb *= 1. - seam * .34 * smoothstep(.06, .015, fwp);
          diffuseColor.rgb *= (.9 + .16 * fract(sin(dot(floor(pq * 3.1 + .27), vec2(12.9, 78.2))) * 4375.5)) * (1. - vF.w);`)
        .replace('#include <emissivemap_fragment>', `#include <emissivemap_fragment>
          totalEmissiveRadiance += (vT * 1.7 + .12) * vK.y * vF.z + vec3(1., .92, .8) * vF.x * .8;
          if (vF.y < 90.) totalEmissiveRadiance += (vT + .25) * 2.4 * smoothstep(.34, 0., vF.y - vP.y);`)
        .replace('#include <dithering_fragment>', ghost ? `#include <dithering_fragment>
          float ln = .55 + .45 * sin(vP.y * 34. - uTime * 7.); gl_FragColor = vec4(mix(gl_FragColor.rgb, vT, .72) * (.75 + ln * .5), .3 + .22 * ln);` : '#include <dithering_fragment>');
    };
    m.customProgramCacheKey = () => 'part' + ghost;
    return m;
  }
  ghostPool(k) { return this.ghosts[k] ||= (() => { const p = new Pool(this.pools[k].geo.clone(), this.gmat, this.scene, false); p.mesh.renderOrder = 4; return p; })(); }

  // --- scene setup ---
  load(sim) {
    if (this.world) { this.scene.remove(this.world.group); this.world.dispose(); }
    this.views.clear(); this.parts = []; this.beams = []; this.rings = []; this.chunks = []; this.decals = []; this.late = [];
    this.reaches = null; this.world = new World(sim.map, this.q); this.scene.add(this.world.group);
    const th = THEMES[sim.map.theme];
    this.scene.background = new THREE.Color(th.fog); this.scene.fog = new THREE.Fog(th.fog, 90, 190);
    this.sun.color.set(th.sun); this.sun.intensity = th.sunI; this.hemi.color.set(th.amb); this.hemi.groundColor.set(th.gnd); this.hemi.intensity = this.q > 0 ? 1.1 : 1.9;
    if (this.q > 0) {
      if (!this.env[sim.map.theme]) {
        // a simple sky with bright strips, just to give the metal something to reflect
        const s = new THREE.Scene(), c = new THREE.Color(th.sky), mk = (col, k) => new THREE.MeshBasicMaterial({ color: new THREE.Color(col).multiplyScalar(k), side: THREE.DoubleSide });
        const sky = new THREE.Mesh(new THREE.SphereGeometry(50, 16, 10), new THREE.MeshBasicMaterial({ color: c.clone().multiplyScalar(0.75), side: THREE.BackSide }));
        const gr = new THREE.Mesh(new THREE.CircleGeometry(50, 16), mk(th.gnd, 0.7)); gr.rotation.x = -PI / 2; gr.position.y = -4; s.add(sky, gr);
        for (const [x, y, z, w, h, k] of [[20, 26, -18, 26, 6, 5], [-26, 18, 8, 5, 24, 3], [6, 34, 20, 30, 4, 4]]) { const p = new THREE.Mesh(new THREE.PlaneGeometry(w, h), mk(th.sun, k)); p.position.set(x, y, z); p.lookAt(0, 0, 0); s.add(p); }
        const g = new THREE.PMREMGenerator(this.r); this.env[sim.map.theme] = g.fromScene(s, 0.03).texture; g.dispose();
      }
      this.scene.environment = this.env[sim.map.theme]; this.scene.environmentIntensity = 0.85;
    }
    this.map = sim.map;
    this.rig.td = this.rig.dist = 30;
  }
  resize() {
    const w = this.canvas.clientWidth || innerWidth, h = this.canvas.clientHeight || innerHeight;
    this.vw = w; this.vh = h;
    const pr = min(devicePixelRatio || 1, [1.25, 1.75, 2][this.q]) * this.scale;
    this.r.setPixelRatio(pr); this.r.setSize(w, h, false);
    if (this.comp) { this.comp.setPixelRatio(pr); this.comp.setSize(w, h); }
    this.cam.aspect = w / h; this.cam.fov = w < h ? 46 : 32; this.cam.updateProjectionMatrix();
  }
  /** Lowers the resolution when the device can't keep up, and raises it again when it can. */
  adapt(dt) {
    if (this.opts.fixed || dt > 0.25) return;
    this.avg = lerp(this.avg || 0.016, dt, 0.04); this.cool = (this.cool || 0) + dt;
    this.bad = this.avg > 0.031 && (this.stuck || this.scale <= 0.62) ? (this.bad || 0) + dt : 0; // seconds it has been slow with nothing left to try here
    if (this.cool < 1.5) return;
    if (this.tried && this.avg > this.tried * 0.93) { // it didn't help, so the pixels aren't the problem: put them back
      this.scale = min(1, this.scale + 0.12); this.tried = 0; this.stuck = true; this.resize(); this.cool = 0; return;
    }
    this.tried = 0;
    if (this.avg > 0.026 && this.scale > 0.62 && !this.stuck) { this.tried = this.avg; this.scale = max(0.6, this.scale - 0.12); this.resize(); this.cool = 0; }
    else if (this.avg < 0.0175 && this.scale < 1 && this.cool > 8) { this.scale = min(1, this.scale + 0.08); this.resize(); this.cool = 0; }
  }

  // --- camera ---
  pan(dx, dy) { // screen pixels
    const k = this.rig.dist * 2 * Math.tan(this.cam.fov * PI / 360) / this.vh, c = cos(this.rig.yaw), s = sin(this.rig.yaw), fy = dy * k / sin(this.rig.pitch), fx = dx * k;
    this.rig.tx -= fx * c + fy * s; this.rig.tz -= -fx * s + fy * c; this.clampCam();
  }
  clampCam() { const r = this.rig; r.tx = min(max(r.tx, 0), this.map.w * S); r.tz = min(max(r.tz, 0), this.map.h * ROW * S); r.td = min(max(r.td, 11), 92); }
  zoom(f, sx, sy) {
    const r = this.rig, before = sx === undefined ? null : this.ground(sx, sy), o = r.td;
    r.td *= f; this.clampCam();
    if (before) { const k = 1 - r.td / o; r.tx += (before.x - r.tx) * k; r.tz += (before.z - r.tz) * k; this.clampCam(); }
  }
  /** Points the camera at a tile. */
  look(c, r, dist) { this.rig.tx = wx(planeX(Math.round(c), Math.round(r))); this.rig.tz = wx(planeY(r)); if (dist) this.rig.td = dist; this.clampCam(); }
  jump() { const r = this.rig; r.x = r.tx; r.z = r.tz; r.dist = r.td; r.yaw = r.ty; }
  updateCam(dt) {
    const r = this.rig, k = 1 - exp(-dt * 11);
    r.x = lerp(r.x, r.tx, k); r.z = lerp(r.z, r.tz, k); r.dist = lerp(r.dist, r.td, k); r.yaw += angd(r.yaw, r.ty) * k;
    r.pitch = lerp(0.92, 1.26, min(1, max(0, (r.dist - 14) / 55))); // fairly steep, so a finger lands on the tile it means
    r.shake *= exp(-dt * 6);
    const q = r.shake * (this.opts.shake === false ? 0 : 1), ox = rand(-q, q), oy = rand(-q, q), cp = cos(r.pitch), sp = sin(r.pitch);
    this.cam.position.set(r.x + sin(r.yaw) * cp * r.dist + ox, sp * r.dist + oy, r.z + cos(r.yaw) * cp * r.dist);
    this.cam.lookAt(r.x + ox, 0.3, r.z + oy);
    this.cam.updateMatrixWorld();
    if (this.q > 0) {
      const e = min(r.dist * 0.75, 62); const sc = this.sun.shadow.camera;
      const step = e / 64, gx = floor(r.x / step) * step, gz = floor(r.z / step) * step; // snapped, so shadows don't crawl
      this.sun.target.position.set(gx, 0, gz); this.sun.position.set(gx - 26, 50, gz - 20);
      if (abs(sc.right - e) > 0.5) { sc.left = -e; sc.right = e; sc.top = e; sc.bottom = -e; sc.near = 1; sc.far = 130; sc.updateProjectionMatrix(); }
    } else this.sun.position.set(-26, 50, -20);
  }
  ray(sx, sy) { const v = V3(sx / this.vw * 2 - 1, 1 - sy / this.vh * 2, 0.5).unproject(this.cam).sub(this.cam.position).normalize(); return v; }
  ground(sx, sy, y = 0) { const d = this.ray(sx, sy), t = (y - this.cam.position.y) / min(d.y, -0.02); return V3(this.cam.position.x + d.x * t, y, this.cam.position.z + d.z * t); }
  tileAt(sx, sy) { const p = this.ground(sx, sy); return tileOf(p.x, p.z); }
  project(x, y, z) { const v = V3(x, y, z).project(this.cam); return [(v.x + 1) * this.vw / 2, (1 - v.y) * this.vh / 2, v.z]; }
  /** Screen position and pick radius of an entity. */
  screen(e) {
    const v = this.views.get(e.id); if (!v) return null;
    const h = e.t === 'hq' ? 0.9 : T[e.t].arm ? 1.2 : 0.4, p = this.project(v.x, v.y + h, v.z), k = this.vh / (2 * Math.tan(this.cam.fov * PI / 360) * this.rig.dist);
    return [p[0], p[1], k * (T[e.t].cls === 's' ? 1.15 : T[e.t].arm ? 1.2 : 0.95)];
  }

  // --- drawing helpers ---
  part(k, m, st) { (st.ghost ? this.ghostPool(k) : this.pools[k]).push(m, st.team, st.fx); }
  col(o) { return o < 0 ? this.grey : this.colors[this.cfg.players[o].color]; }
  h(x, z) { return this.world.height(x / S - 0.5, z / S - 0.5); }

  /** Draws all entities. `alpha` is how far we are between two simulation steps. */
  units(sim, alpha, dt, me, showAll) {
    const seen = new Set(), st = { team: null, fx: [0, 99, 1, 0], ghost: false };
    for (const n of sim.s.nodes) this.node(n, sim, dt, st);
    for (const e of sim.s.ents) {
      let v = this.views.get(e.id);
      const clear = showAll || sim.sees(me, e), vis = clear || sim.shown(me, e);
      const px = lerp(e._px ?? sim.posX(e), sim.posX(e), alpha), py = lerp(e._py ?? sim.posY(e), sim.posY(e), alpha), X = wx(px), Z = wx(py);
      if (!v) this.views.set(e.id, v = { arr: 0, x: X, z: Z, y: 0, yaw: this.faceEnemy(sim, e), aim: 0, aimY: 0, legs: null, spd: 0, rec: 0, flash: 0, sw: 0, alpha: vis ? 1 : 0, t: random() * 9, bank: 0, known: false, side: 1 });
      seen.add(e.id); if (this.born?.delete(e.id)) { v = this.views.get(e.id); v.arr = ARRIVE; v.alpha = 1; if (vis) sfxReady(this, X, Z); }
      v.vis = vis; if (vis) v.known = true; v.arr = max(0, (v.arr || 0) - dt);
      // buildings we have seen before stay on the map until we look again
      v.memory = !vis && v.known && T[e.t].cls === 's';
      v.alpha = lerp(v.alpha, vis || v.memory ? 1 : 0, 1 - exp(-dt * 9));
      const dx = X - v.x, dz = Z - v.z, sp = hypot(dx, dz) / max(dt, 0.001);
      v.x = X; v.z = Z; v.spd = lerp(v.spd, min(sp, 12), 1 - exp(-dt * 10)); v.t += dt;
      if (sp > 0.25 && T[e.t].speed) { const a = atan2(dx, dz), d = angd(v.yaw, a); v.yaw += d * (1 - exp(-dt * (T[e.t].cls === 'a' ? 5 : 7))); v.bank = lerp(v.bank, max(-0.6, min(0.6, d * 1.2)), 1 - exp(-dt * 5)); } else v.bank *= exp(-dt * 4);
      const tg = v.tg && sim.byId.get(v.tg), hold = v.hold > 0;
      v.hold = max(0, (v.hold || 0) - dt);
      const want = tg && hold && this.views.get(tg.id) ? atan2(this.views.get(tg.id).x - X, this.views.get(tg.id).z - Z) : hold && v.ax !== undefined ? atan2(v.ax - X, v.az - Z) : null;
      if (want !== null) { v.aimW = lerp(v.aimW ?? v.yaw, v.aimW + angd(v.aimW ?? v.yaw, want), 1 - exp(-dt * 16)); if (e.t === 'striker' || e.t === 'hover' || ((T[e.t].arm || e.t === 'spider') && sp < 0.3)) v.yaw += angd(v.yaw, want) * (1 - exp(-dt * 6)); }
      else v.aimW = (v.aimW ?? v.yaw) + angd(v.aimW ?? v.yaw, T[e.t].cls === 's' ? v.yaw + sin(this.time * 0.35 + e.id) * 0.7 : v.yaw) * (1 - exp(-dt * 3));
      v.rec *= exp(-dt * 9); v.flash *= exp(-dt * 13);
      if (v.alpha < 0.05) continue;
      st.team = this.col(e.o);
      const base = FLY[e.t] ? 0 : T[e.t].cls === 's' ? 0 : this.h(X, Z), tall = { hq: 2.4, mech: 3, plasma: 2.6, factory: 2.2 }[e.t] || 2.1;
      const arrive = v.arr > 0 ? base + (FLY[e.t] || 0) - 0.3 + (1 - v.arr / ARRIVE) * tall : 99;
      st.fx = [v.flash, arrive, e.stun > 0 ? 0.1 + 0.3 * random() : 1, v.memory || !clear ? 0.6 : e._hid && vis ? 0.25 : 0];
      st.ghost = v.alpha < 0.5 || (e._hid && vis && !v.memory && e.o >= 0 && sim.stats(e).f.cloak);
      if (v.arr > 0 && random() < dt * 40) this.spark(X + rand(-0.8, 0.8), arrive, Z + rand(-0.8, 0.8), 0, 1.2, 0, 0.5, 0.12, st.team);
      this.draw(e, v, st, sim, dt);
      if (this.q === 0) this.flat.quad([X - 0.8, 0.08, Z - 0.6], [X + 0.8, 0.08, Z - 0.6], [X + 0.8, 0.08, Z + 0.9], [X - 0.8, 0.08, Z + 0.9], { r: 0, g: 0, b: 0 }, 0.42, 1);
    }
    for (const id of this.views.keys()) if (!seen.has(id)) this.views.delete(id);
  }
  faceEnemy(sim, e) { const hq = sim.s.ents.find(q => q.t === 'hq' && sim.teamOf(q) !== sim.teamOf(e)); return hq ? atan2(sim.posX(hq) - sim.posX(e), sim.posY(hq) - sim.posY(e)) : 0; }

  draw(e, v, st, sim, dt) {
    const M = new THREE.Matrix4(), R = m => M.multiply(m), t = this.time, X = v.x, Z = v.z;
    const at = (x, y, z, yaw = 0, pitch = 0, roll = 0, s = 1) => new THREE.Matrix4().compose(V3(x, y, z), new THREE.Quaternion().setFromEuler(new THREE.Euler(pitch, yaw, roll, 'YXZ')), V3(s, s, s));
    const mul = (a, b) => new THREE.Matrix4().multiplyMatrices(a, b);
    const P = (k, m) => this.part(k, m, st);
    void R; const B = T[e.t].cls === 's' ? at(X, 0.1, Z, 0, 0, 0, e.t === 'hq' ? 0.62 : 1.2) : null, L = (x, y, z, yaw, pi, ro) => mul(B, at(x, y, z, yaw, pi, ro));
    const gy = T[e.t].cls === 's' ? 0 : FLY[e.t] ? 0 : this.h(X, Z);
    switch (e.t) {
      case 'tank': case 'spider': case 'mech': case 'plasma': this.walker(e, v, st, at, mul, P, gy, dt); break;
      case 'hover': {
        v.y = FLY.hover + sin(t * 2.3 + e.id) * 0.06;
        const b = at(X, v.y, Z, v.yaw, min(v.spd, 5) * 0.025, -v.bank * 0.7, 1.12);
        P('hover_hull', b); P('hover_gun', mul(b, at(0, 0.02, 0.62, max(-0.7, min(0.7, angd(v.yaw, v.aimW))), 0.06)));
        if (random() < dt * (8 + v.spd * 5)) this.puff(X + rand(-0.7, 0.7), 0.15, Z + rand(-0.7, 0.7), rand(-0.6, 0.6), 0.3, rand(-0.6, 0.6), 0.7, 0.45, this.dust(), 0.16);
        const f = e.sp ? 1 : 0.4; for (const s of [-1, 1]) { const p = V3(s * 0.52, -0.16, -0.24).applyMatrix4(b); this.glow.quad(...this.floor(p.x, p.y, p.z, 0.44), st.team, f, 1); }
        break;
      }
      case 'striker': {
        v.y = FLY.striker + sin(t * 1.7 + e.id) * 0.1;
        const b = at(X, v.y, Z, v.yaw, min(v.spd, 5) * 0.03, -v.bank, 1.12); P('striker_hull', b);
        for (const s of [-1, 1]) { const p = V3(s * 0.27, 0.03, -0.78).applyMatrix4(b), q = V3(s * 0.27, 0.03, -0.98 - v.spd * 0.16).applyMatrix4(b); this.beam(p, q, 0.13, st.team, 0.95); this.sprite(p, 0.24, st.team, 0.8); }
        break;
      }
      case 'drone': {
        v.y = FLY.drone + sin(t * 3 + e.id) * 0.13;
        const b = at(X, v.y, Z, v.yaw, min(v.spd, 6) * 0.05, -v.bank, 1.2); P('drone_body', b);
        for (const [x, z] of [[0.45, 0.28], [-0.45, 0.28], [0.45, -0.3], [-0.45, -0.3]]) { P('drone_ring', mul(b, at(x, 0.08, z, 0))); P('drone_blade', mul(b, at(x, 0.1, z, t * 34 * (x > 0 ? 1 : -1)))); }
        this.sprite(V3(0, 0.01, 0.42).applyMatrix4(b), 0.2, st.team, 0.7);
        break;
      }
      case 'hq': {
        v.y = 0; P('hq_base', B); for (let i = 0; i < 4; i++) P('hq_wing', L(0, 0, 0, i * PI / 2 + PI / 4));
        P('hq_ring', L(0, 2.62 + sin(t) * 0.05, 0, t * 0.5, 0.14 * sin(t * 0.7), 0.14 * cos(t * 0.7))); P('hq_core', L(0, 2.62 + sin(t * 1.6) * 0.08, 0, -t));
        this.sprite(V3(X, 1.75, Z), 1.0 + sin(t * 3) * 0.06, st.team, 0.55); this.beam(V3(X, 1.8, Z), V3(X, 8, Z), 0.1, st.team, 0.35); break;
      }
      case 'laser': v.y = 0; P('pad', B); P('laser_base', B); P('laser_head', L(-sin(v.aimW) * v.rec * 0.2, 0.78, -cos(v.aimW) * v.rec * 0.2, v.aimW)); this.sprite(V3(X + sin(v.aimW) * 0.93, 1.28, Z + cos(v.aimW) * 0.93), 0.28 + v.rec * 0.5, st.team, 0.8); break;
      case 'rocket': v.y = 0; P('pad', B); P('rocket_base', B); P('rocket_head', L(0, 0.62 - v.rec * 0.08, 0, v.aimW, -v.rec * 0.12)); break;
      case 'incend': v.y = 0; P('pad', B); P('incend_base', B); P('incend_head', L(0, 0.64 - v.rec * 0.1, 0, v.aimW, -v.rec * 0.16)); if (random() < dt * 9) this.fire(X + sin(v.aimW) * 0.6, 1.5, Z + cos(v.aimW) * 0.6, 0.16); break;
      case 'repair': v.y = 0; P('pad', B); P('repair_base', L(0, 0, 0, t * 0.15)); P('repair_core', L(0, 1.0 + sin(t * 2) * 0.07, 0, t * 1.3)); this.sprite(V3(X, 1.3, Z), 1, HEAL, 0.35 + v.rec); break;
      case 'factory': {
        const y = Math.round(v.yaw / (PI / 3)) * PI / 3; v.y = 0; P('factory', L(0, 0, 0, y)); P('factory_crane', mul(L(0, 0, 0, y), at(sin(t * 0.6) * 0.5, 1.3, -0.1)));
        if (random() < dt * 5 && v.vis) for (const s of [-0.5, 0.5]) { const p = V3(s, 1.5, -0.5).applyMatrix4(L(0, 0, 0, y)); this.puff(p.x, p.y, p.z, 0.2, 0.9, 0.1, 1.6, 0.35, GREY2, 0.3); }
        break;
      }
      case 'silo': {
        v.y = 0; P('silo_base', B); v.open = lerp(v.open || 0, v.hold > 0 ? 1 : 0, 1 - exp(-dt * 6));
        P('silo_door', mul(L(0, 0.66, -0.5), at(0, 0, 0, 0, -v.open * 1.9))); P('silo_door', mul(L(0, 0.66, 0.5, PI), at(0, 0, 0, 0, -v.open * 1.9))); break;
      }
    }
    // shields, specials and trouble
    const s = sim.stats(e);
    if (e.sh > 0 && (v.shot > 0 || (e.sp && e.t === 'tank'))) { v.shot = max(0, (v.shot || 0) - dt * 3); this.sprite(V3(X, v.y + 0.5, Z), e.t === 'hq' ? 1.7 : T[e.t].arm ? 1.6 : 1.25, st.team, 0.3 + 0.5 * (v.shot || 0), 4); }
    if (e.stun > 0 && random() < dt * 30) this.zap(V3(X + rand(-0.6, 0.6), v.y + rand(0, 1), Z + rand(-0.6, 0.6)), V3(X + rand(-0.6, 0.6), v.y + rand(0, 1), Z + rand(-0.6, 0.6)), ORB, 0.1, 0.04);
    if (e.burn > 0 && random() < dt * 30) this.fire(X + rand(-0.4, 0.4), v.y + 0.4, Z + rand(-0.4, 0.4), 0.45);
    if (e.hp < s.hp * 0.45 && random() < dt * 7) this.puff(X + rand(-0.2, 0.2), v.y + 0.6, Z + rand(-0.2, 0.2), 0.2, 1.1, 0.1, 1.3, 0.3, BLACK2, 0.5);
  }
  dust() { return this.dustC ||= new THREE.Color(THEMES[this.map.theme].c).multiplyScalar(0.8); }

  /** Walker Tank, Spider and Mech: feet stay planted and step when the body has moved away from them. */
  walker(e, v, st, at, mul, P, gy, dt) {
    const kind = e.t, L = { tank: { n: 4, sc: 0.95, up: 0.62, reach: 0.72, thr: 0.34, hip: [0.36, 0.34] }, spider: { n: 6, sc: 0.95, up: 0.86, reach: 1.12, thr: 0.46, hip: [0.26, 0.34] }, mech: { n: 2, sc: 1.02, up: 1.5, reach: 0.42, thr: 0.5, hip: [0.34, 0] }, plasma: { n: 4, sc: 1.18, up: 0.72, reach: 0.86, thr: 0.36, hip: [0.36, 0.34] } }[kind], quad = kind === 'tank' || kind === 'plasma';
    const X = v.x, Z = v.z, c = cos(v.yaw), s = sin(v.yaw), W = (lx, lz) => [X + lx * c + lz * s, Z - lx * s + lz * c];
    if (!v.legs) v.legs = Array.from({ length: L.n }, (_, i) => ({ i, x: null, k: 1 }));
    let down = 0, lift = 0;
    for (const l of v.legs) {
      const side = l.i % 2 ? -1 : 1, row = floor(l.i / 2);
      const z0 = kind === 'mech' ? 0 : quad ? (row ? -0.55 : 0.55) * (kind === 'tank' ? 1 : 1.3) : [0.85, 0, -0.85][row], x0 = kind === 'mech' || quad ? L.reach : [0.86, 1.18, 0.86][row];
      const lead = min(v.spd, 3) * 0.13, [hx, hz] = W(side * x0, z0 + lead);
      if (l.x === null || hypot(l.x - hx, l.z - hz) > 2.6) { l.x = l.fx = l.tx = hx; l.z = l.fz = l.tz = hz; l.k = 1; }
      const group = kind === 'mech' ? l.i : (l.i + row) % 2;
      if (l.k >= 1 && hypot(l.x - hx, l.z - hz) > L.thr && !v.legs.some(o => o.k < 1 && (kind === 'mech' ? o !== l : (o.i + floor(o.i / 2)) % 2 !== group))) { l.k = 0; l.fx = l.x; l.fz = l.z; }
      if (l.k < 1) {
        l.k = min(1, l.k + dt * (kind === 'mech' ? 2.3 + v.spd : 4.5 + v.spd * 2.4)); const q = l.k * l.k * (3 - 2 * l.k);
        l.x = lerp(l.fx, hx, q); l.z = lerp(l.fz, hz, q); lift += sin(q * PI);
        if (l.k >= 1) {
          this.puff(l.x, this.h(l.x, l.z) + 0.05, l.z, rand(-0.4, 0.4), 0.3, rand(-0.4, 0.4), 0.6, kind === 'mech' ? 0.5 : 0.25, this.dust(), 0.3);
          this.onStep?.(kind, X, Z); if (kind === 'mech' && this.rig.dist < 34) this.rig.shake = max(this.rig.shake, 0.035);
        }
      }
      l.y = this.h(l.x, l.z) + (l.k < 1 ? sin(l.k * PI) * (kind === 'mech' ? 0.34 : 0.28) : 0); down += l.y;
    }
    down /= L.n;
    const bob = kind === 'mech' ? -0.05 + lift * 0.07 + sin(this.time * 1.4 + e.id) * 0.015 : lift * 0.02 + sin(this.time * 1.8 + e.id) * 0.012;
    v.y = lerp(v.y || gy, down + 0, 1 - exp(-dt * 10));
    const y = v.y + L.up + bob - v.rec * (kind === 'spider' ? 0.14 : 0.05), sway = kind === 'mech' ? (v.legs[0].k < 1 ? sin(v.legs[0].k * PI) : 0) - (v.legs[1].k < 1 ? sin(v.legs[1].k * PI) : 0) : 0;
    const body = at(X, y, Z, v.yaw, v.rec * (kind === 'mech' ? 0.02 : -0.07), sway * 0.05, L.sc);
    const seg = (a, b, k, len = 1) => { // stretches a leg part between two points
      const d = V3().subVectors(b, a), l = d.length(), yaw = atan2(d.x, d.z), pit = -Math.asin(d.y / (l || 1)), w = L.sc * len;
      P(k, new THREE.Matrix4().compose(a, new THREE.Quaternion().setFromEuler(new THREE.Euler(pit, yaw, 0, 'YXZ')), V3(w, w, l)));
    };
    const knee = (h, f, la, lb, out) => { // two-bone leg: where does the knee go?
      const d = V3().subVectors(f, h), l = min(d.length(), la + lb - 0.01), a = (la * la - lb * lb + l * l) / (2 * l), q = Math.sqrt(max(0, la * la - a * a));
      d.normalize(); const o = out.clone().addScaledVector(d, -out.dot(d)).normalize(); return h.clone().addScaledVector(d, a).addScaledVector(o, q);
    };
    for (const l of v.legs) {
      const side = l.i % 2 ? -1 : 1, row = floor(l.i / 2), f = V3(l.x, l.y, l.z);
      if (kind === 'mech') {
        const hip = V3(side * 0.32, 0, 0).applyMatrix4(body), ank = f.clone().add(V3(0, 0.2, 0)), kn = knee(hip, ank, 0.74, 0.76, V3(s + side * c * 0.22, 0.1, c - side * s * 0.22));
        seg(hip, kn, 'mech_thigh'); seg(kn, ank, 'mech_shin'); P('mech_foot', at(l.x, l.y, l.z, v.yaw + side * 0.12, l.k < 1 ? 0.35 * cos(l.k * PI) : 0, 0, L.sc));
      } else if (quad) {
        const hip = V3(side * 0.42, 0.02, row ? -0.36 : 0.36).applyMatrix4(body), ank = f.clone().add(V3(0, 0.1, 0)), o = V3(l.x - X, 0, l.z - Z).normalize().multiplyScalar(0.6); o.y = 1;
        const kn = knee(hip, ank, 0.42 * L.sc, 0.58 * L.sc, o);
        P('leg_hip', at(hip.x, hip.y, hip.z, v.yaw, 0, 0, L.sc)); seg(hip, kn, 'leg_thigh'); seg(kn, ank, 'leg_shin'); P('leg_foot', at(l.x, l.y, l.z, atan2(l.x - X, l.z - Z), 0, 0, L.sc));
      } else {
        const hip = V3(side * 0.24, 0.04, [0.32, 0, -0.32][row]).applyMatrix4(body), o = V3(l.x - X, 0, l.z - Z).normalize().multiplyScalar(0.5); o.y = 1.4;
        const kn = knee(hip, f, 0.74, 1.16, o); seg(hip, kn, 'sleg_a'); seg(kn, f, 'sleg_b');
      }
    }
    if (kind === 'tank') {
      P('tank_hull', body); const tu = mul(body, at(0, 0.34, -0.06, angd(v.yaw, v.aimW))); P('tank_turret', tu); P('tank_gun', mul(tu, at(0, 0.18, 0.3 - v.rec * 0.22, 0, -0.03)));
      v.muz = V3(0, 0.2, 1.4).applyMatrix4(tu);
    } else if (kind === 'spider') {
      P('spider_hull', body); const mo = mul(body, at(0, 0.3, -0.12, angd(v.yaw, v.aimW))); P('spider_mount', mo); const g = mul(mo, at(0, 0.32, -v.rec * 0.34, 0, -0.62)); P('spider_gun', g); v.muz = V3(0, 0, 1.6).applyMatrix4(g);
    } else if (kind === 'plasma') {
      P('plasma_hull', body); const c = mul(body, at(0, 0.34, 0, angd(v.yaw, v.aimW), -v.rec * 0.1)); P('plasma_cage', c); const g = 0.75 + 0.2 * sin(this.time * 5) + v.rec * 0.4; P('plasma_ball', mul(c, new THREE.Matrix4().compose(V3(0, 0.62, 0), new THREE.Quaternion().setFromEuler(new THREE.Euler(this.time, this.time * 1.7, 0)), V3(g, g, g)))); v.muz = V3(0, 0.62, 0.9).applyMatrix4(c); this.sprite(V3(0, 0.62, 0).applyMatrix4(c), 0.9 + v.rec, st.team, 0.85);
    } else {
      P('mech_pelvis', body); const tw = max(-1, min(1, angd(v.yaw, v.aimW))), to = mul(body, at(0, 0.12, 0, tw, 0.04 + (v.sw > 0 ? 0.12 : 0), -sway * 0.06)); P('mech_torso', to);
      v.sw = max(0, v.sw - dt * 2.4); v.slam = max(0, (v.slam || 0) - dt * 1.6);
      for (const q of [1, -1]) {
        const sh = mul(to, at(q * 0.66, 0.78, 0)); P('mech_shoulder', sh);
        const sw = v.side === q ? v.sw : 0, k = sw > 0 ? sin((1 - sw) * PI) : 0, walk = (q > 0 ? 1 : -1) * sway * 0.35, sl = v.slam > 0 ? sin(v.slam * PI) : 0;
        const a = V3(q * 0.7, 0.7, 0).applyMatrix4(to), el = V3(q * (0.8 - k * 0.1), 0.18 + k * 0.42 + sl * 0.6, -0.18 + k * 0.55 + walk * 0.5 + sl * 0.2).applyMatrix4(to), ha = V3(q * (0.7 - k * 0.45), -0.06 + k * 0.5 + sl * 0.3, 0.42 + k * 1.0 + walk).applyMatrix4(to);
        seg(a, el, 'mech_arm'); const d = V3().subVectors(ha, el); P('mech_fore', at(el.x, el.y, el.z, atan2(d.x, d.z), -Math.asin(d.y / d.length()), 0, L.sc));
      }
      v.muz = V3(0.31 * v.side, 0.76, 0.72).applyMatrix4(to);
    }
  }
  node(n, sim, dt, st) {
    const X = wx(planeX(n.x, n.y)), Z = wx(planeY(n.y)), t = this.time;
    st.team = this.col(n.owner); st.fx = [0, 99, n.owner < 0 ? 0.35 : 1, 0]; st.ghost = false;
    const m = (y, r, sc = 1, p = 0) => new THREE.Matrix4().compose(V3(X, y * 1.25, Z), new THREE.Quaternion().setFromEuler(new THREE.Euler(p, r, 0)), V3(sc * 1.25, sc * 1.25, sc * 1.25)), sp = n.owner < 0 ? 0.25 : 1;
    this.part('node_base', m(0, 0), st); this.part('node_core', m(1.1, t), st);
    for (let i = 0; i < 3; i++) this.part('node_ring', m(0.75 + i * 0.4 + sin(t * 1.6 * sp + i * 2) * 0.09, t * (i % 2 ? -1 : 1) * sp, 1 - i * 0.14, 0.12 * sin(t * sp + i)), st);
    this.sprite(V3(X, 1.2, Z), 1.1, st.team, n.owner < 0 ? 0.12 : 0.4);
    if (n.owner >= 0) this.beam(V3(X, 1.6, Z), V3(X, 6, Z), 0.09, st.team, 0.28);
    if (n.cap > 0 && n.by >= 0) this.arc(X, Z, 1.4, n.cap / CAPTURE_TICKS, this.col(n.by));
    void dt;
  }
  arc(X, Z, r, f, col) { const N = 40; for (let i = 0; i < N * f; i++) { const a = i / N * 2 * PI, b = (i + 1) / N * 2 * PI; this.glow.quad([X + sin(a) * r, 0.2, Z + cos(a) * r], [X + sin(b) * r, 0.2, Z + cos(b) * r], [X + sin(b) * (r + 0.16), 0.2, Z + cos(b) * (r + 0.16)], [X + sin(a) * (r + 0.16), 0.2, Z + cos(a) * (r + 0.16)], col, 0.9); } }

  // --- flat overlays for planning ---
  floor(x, y, z, r) { return [[x - r, y, z - r], [x + r, y, z - r], [x + r, y, z + r], [x - r, y, z + r]]; }
  line(a, b, w, col, al, dash) { // tile coordinates, lying on the ground
    const X0 = wx(a[0]), Z0 = wx(a[1]), X1 = wx(b[0]), Z1 = wx(b[1]), dx = X1 - X0, dz = Z1 - Z0, l = hypot(dx, dz); if (l < 0.01) return;
    const n = max(1, Math.ceil(l / 0.7)), px = -dz / l * w / 2, pz = dx / l * w / 2;
    for (let i = 0; i < n; i++) {
      const s = i / n, e = (i + 1) / n, ax = X0 + dx * s, az = Z0 + dz * s, bx = X0 + dx * e, bz = Z0 + dz * e, ha = max(0, this.h(ax, az)) + 0.12, hb = max(0, this.h(bx, bz)) + 0.12;
      const { r, g, b: c } = col, k = dash ? 5 : 0, B = this.flat, u0 = s * l * 1.3, u1 = e * l * 1.3; if (B.n + 6 > B.cap) return;
      B.v(ax + px, ha, az + pz, r, g, c, al, u0, 0, k); B.v(ax - px, ha, az - pz, r, g, c, al, u0, 1, k); B.v(bx - px, hb, bz - pz, r, g, c, al, u1, 1, k);
      B.v(ax + px, ha, az + pz, r, g, c, al, u0, 0, k); B.v(bx - px, hb, bz - pz, r, g, c, al, u1, 1, k); B.v(bx + px, hb, bz + pz, r, g, c, al, u1, 0, k);
    }
  }
  circle(x, y, r, w, col, al, fill = 0) { // radius in tiles
    const N = max(28, Math.ceil(r * 14)), X = wx(x), Z = wx(y), R = r * S;
    for (let i = 0; i < N; i++) {
      const a = i / N * 2 * PI, b = (i + 1) / N * 2 * PI, p = (q, rr) => { const px = X + sin(q) * rr, pz = Z + cos(q) * rr; return [px, max(0, this.h(px, pz)) + 0.1, pz]; };
      this.flat.quad(p(a, R), p(b, R), p(b, R - w), p(a, R - w), col, al);
      if (fill) this.flat.quad(p(a, R - w), p(b, R - w), [X, 0.1, Z], [X, 0.1, Z], col, fill);
    }
  }
  /** A broken ring on the ground: the mark for "selected" and "can be picked". */
  dashRing(x, y, r, w, col, al, n = 8) {
    const X = wx(x), Z = wx(y), R = r * S, t = this.time * 0.6;
    for (let i = 0; i < n; i++) for (let j = 0; j < 4; j++) { const a = t + (i + j * 0.16) / n * 2 * PI, b = a + 0.16 / n * 2 * PI, p = (q, rr) => [X + sin(q) * rr, 0.2, Z + cos(q) * rr]; this.flat.quad(p(a, R), p(b, R), p(b, R - w), p(a, R - w), col, al); }
  }
  /** A broken outline around one hex: a place that can be chosen. */
  hexDash(c, r, col, al, size = 0.9) {
    const X = wx(planeX(c, r)), Z = wx(planeY(r)), R = S * 0.577 * size, p = (i, q) => { const a = (i + 0.5) * PI / 3; return [X + cos(a) * R * q, 0.19, Z + sin(a) * R * q]; }, mix = (u, v, f) => [u[0] + (v[0] - u[0]) * f, u[1], u[2] + (v[2] - u[2]) * f];
    for (let i = 0; i < 6; i++) { const a = p(i, 1), b = p(i + 1, 1), c2 = p(i, 0.84), d = p(i + 1, 0.84); this.flat.quad(mix(a, b, 0.14), mix(a, b, 0.86), mix(c2, d, 0.86), mix(c2, d, 0.14), col, al); }
  }
  /** Colours in one hex. */
  tile(c, r, col, al, size = 0.93) {
    const X = wx(planeX(c, r)), Z = wx(planeY(r)), R = S * 0.577 * size, p = i => { const a = (i + 0.5) * PI / 3; return [X + cos(a) * R, 0.17, Z + sin(a) * R]; };
    for (let i = 0; i < 6; i += 2) this.flat.quad([X, 0.17, Z], p(i), p(i + 1), p(i + 2), col, al);
  }
  /** Outline around every tile within `far` (and not closer than `near`) of a tile: a weapon's reach. */
  reach(c, r, far, near, col, al, fill = 0) {
    const key = c + ',' + r + ',' + far + ',' + near; let g = (this.reaches ||= new Map()).get(key);
    if (!g) { // worked out once per tile and range, drawn every frame
      const inRange = new Set(), R = S * 0.577; g = { tiles: [], edges: [] }; if (this.reaches.size > 80) this.reaches.clear(); this.reaches.set(key, g);
      for (const [a, b] of disc(c, r, far)) if (this.map.ok(a, b)) inRange.add(a + ',' + b); if (near) for (const [a, b] of disc(c, r, near - 1)) inRange.delete(a + ',' + b);
      for (const k of inRange) {
        const [a, b] = k.split(',').map(Number), X = wx(planeX(a, b)), Z = wx(planeY(b)); g.tiles.push([a, b]);
        around(a, b).forEach(([u, v], i) => { if (inRange.has(u + ',' + v)) return; const p = (j, q) => { const an = (j - 0.5) * PI / 3; return [X + cos(an) * R * q, 0.19, Z + sin(an) * R * q]; }; g.edges.push([p(i, 1), p(i + 1, 1), p(i + 1, 0.92), p(i, 0.92)]); });
      }
    }
    if (fill) for (const [a, b] of g.tiles) this.tile(a, b, col, fill, 1);
    for (const e of g.edges) this.flat.quad(e[0], e[1], e[2], e[3], col, al);
  }
  reticle(x, y, z, r, col, al = 1) { // four turning brackets
    const t = this.time * 0.9, q = r * (1 + sin(this.time * 5) * 0.05);
    for (let i = 0; i < 4; i++) for (let j = 0; j < 7; j++) { const a = t + i * PI / 2 + j * 0.11, b = a + 0.112, w = j === 0 || j === 6 ? 0.26 : 0.09; this.flat.quad([x + sin(a) * q, y, z + cos(a) * q], [x + sin(b) * q, y, z + cos(b) * q], [x + sin(b) * (q - w), y, z + cos(b) * (q - w)], [x + sin(a) * (q - w), y, z + cos(a) * (q - w)], col, al); }
  }
  ghost(type, x, y, o, bad) {
    const v = { x: wx(planeX(x, y)), z: wx(planeY(y)), y: 0, yaw: 0, aimW: 0, spd: 0, rec: 0, flash: 0, sw: 0, bank: 0, side: 1, legs: null, hold: 0 };
    const st = { team: bad ? this.red ||= new THREE.Color(1, 0.15, 0.1) : this.col(o), fx: [0, 99, 1, 0], ghost: true };
    this.draw({ t: type, id: 1, o, sh: 0, hp: 99, stun: 0, burn: 0, sp: 0 }, v, st, { stats: () => ({ hp: 1, f: {} }) }, 0);
  }

  // --- effects ---
  sprite(p, r, col, al, look = 1) {
    const m = this.cam.matrixWorld.elements, rx = m[0] * r, ry = m[1] * r, rz = m[2] * r, ux = m[4] * r, uy = m[5] * r, uz = m[6] * r;
    this.glow.quad([p.x - rx - ux, p.y - ry - uy, p.z - rz - uz], [p.x + rx - ux, p.y + ry - uy, p.z + rz - uz], [p.x + rx + ux, p.y + ry + uy, p.z + rz + uz], [p.x - rx + ux, p.y - ry + uy, p.z - rz + uz], col, al, look);
  }
  beam(a, b, w, col, al) {
    const d = V3().subVectors(b, a), s = d.cross(V3().subVectors(this.cam.position, a)).normalize().multiplyScalar(w);
    this.glow.quad([a.x - s.x, a.y - s.y, a.z - s.z], [b.x - s.x, b.y - s.y, b.z - s.z], [b.x + s.x, b.y + s.y, b.z + s.z], [a.x + s.x, a.y + s.y, a.z + s.z], col, al, 3);
  }
  spark(x, y, z, vx, vy, vz, life, size, col, g = 0) { if (this.parts.length < [500, 1200, 2200][this.q]) this.parts.push({ k: 0, x, y, z, vx, vy, vz, life, max: life, size, col, g }); }
  puff(x, y, z, vx, vy, vz, life, size, col, al = 0.4) { if (this.parts.length < [350, 1000, 2000][this.q]) this.parts.push({ k: 1, x, y, z, vx, vy, vz, life, max: life, size, col, al, g: 0, s: random() * 0.99 }); }
  fire(x, y, z, size) { this.spark(x, y, z, rand(-0.3, 0.3), rand(0.8, 2), rand(-0.3, 0.3), rand(0.25, 0.5), size, random() > 0.4 ? FIRE : FIRE2); }
  zap(a, b, col, life, w) { this.beams.push({ a, b, col, life, max: life, w, zap: true }); }
  boom(x, y, z, r, col = FIRE) {
    this.spark(x, y, z, 0, 0, 0, 0.16, r * 2.2, WHITE);
    const n = min(26, 6 + r * 7);
    for (let i = 0; i < n; i++) { const a = random() * 2 * PI, s = rand(0.5, 2.6) * r, u = rand(0.4, 3) * r; this.spark(x, y, z, sin(a) * s, u, cos(a) * s, rand(0.25, 0.6), rand(0.25, 0.6) * r, random() > 0.5 ? col : FIRE2, 3); }
    for (let i = 0; i < n; i++) { const a = random() * 2 * PI, s = rand(4, 9) * Math.sqrt(r); this.spark(x, y, z, sin(a) * s, rand(2, 8), cos(a) * s, rand(0.3, 0.8), 0.09, SPARK, 14); }
    for (let i = 0; i < n * 0.7; i++) { const a = random() * 2 * PI, s = rand(0.3, 1.6) * r; this.puff(x + sin(a) * r * 0.3, y, z + cos(a) * r * 0.3, sin(a) * s, rand(0.5, 1.8), cos(a) * s, rand(0.8, 1.9), rand(0.4, 0.9) * r, SMOKE, 0.55); }
    this.rings.push({ x, y: max(0.15, y - 0.2), z, r: 0.2, to: r * 2.4, life: 0.38, max: 0.38, col });
    if (y < 1.6) this.decals.push({ x, z, r: r * 0.95, life: 26 }); if (this.decals.length > 60) this.decals.shift();
    this.rig.shake = min(0.7, this.rig.shake + r * 0.07 * min(1, 30 / this.rig.dist));
  }
  wreck(x, y, z, team, n, r) { for (let i = 0; i < n; i++) { const a = random() * 2 * PI, s = rand(1.5, 5); this.chunks.push({ x, y: y + 0.4, z, vx: sin(a) * s, vy: rand(3, 8), vz: cos(a) * s, ax: random() * 6, ay: random() * 6, wx: rand(-9, 9), wy: rand(-9, 9), s: rand(0.5, 1.3) * r, life: rand(1.6, 3), team }); } }

  /** Turns simulation events into effects. `see(x, y)` says whether the player's team can see a tile. */
  events(list, sim, see, sfx) {
    const pos = id => { const v = this.views.get(id), e = sim.byId.get(id); return v ? { v, e, X: v.x, Z: v.z, Y: v.y + (e?.t === 'hq' ? 1.6 : 0.5) } : null; };
    for (const q of list) {
      if (q.k === 'fire') {
        const p = pos(q.id); if (!p) continue;
        const { v } = p, tv = q.tg && this.views.get(q.tg);
        v.tg = q.tg; v.ax = wx(q.x); v.az = wx(q.y); v.hold = { flame: 0.45, laser: 1.1, missile: 1.4 }[q.w] || 1.5; if (q.w !== 'flame') v.rec = 1;
        if (!v.vis) continue;
        const col = this.col(p.e?.o ?? 0), a = atan2(v.ax - v.x, v.az - v.z), from = v.muz ? v.muz.clone() : V3(v.x + sin(a) * 0.8, v.y + (p.e?.t === 'hq' ? 2.6 : p.e?.t === 'laser' ? 0.98 : 0.1), v.z + cos(a) * 0.8);
        const to = tv ? V3(tv.x, tv.y + (sim.byId.get(q.tg)?.t === 'hq' ? 1.2 : 0.5), tv.z) : V3(v.ax, 0.4, v.az);
        if (q.w === 'laser') { this.beams.push({ a: from, b: to, col, life: 0.22, max: 0.22, w: 0.13 }); this.spark(to.x, to.y, to.z, 0, 0, 0, 0.2, 0.7, col); for (let i = 0; i < 5; i++) this.spark(to.x, to.y, to.z, rand(-3, 3), rand(1, 4), rand(-3, 3), 0.3, 0.08, SPARK, 9); }
        else if (q.w === 'flame') { const d = V3().subVectors(to, from).setY(0).normalize(), wide = p.e && sim.stats(p.e).f.wide ? 0.75 : 0.3; for (let i = 0; i < 5; i++) { const an = rand(-wide, wide), c = cos(an), s = sin(an), sp = rand(7, 10); this.spark(from.x + d.x * 0.2, from.y - 0.02, from.z + d.z * 0.2, (d.x * c + d.z * s) * sp, rand(-0.2, 0.6), (d.z * c - d.x * s) * sp, rand(0.3, 0.46), rand(0.3, 0.75), random() > 0.35 ? FIRE : FIRE2); } if (random() < 0.4) this.puff(to.x, to.y, to.z, 0, 1.2, 0, 1, 0.5, SMOKE, 0.3); }
        else if (q.w === 'fist') { v.sw = 1; v.side = -v.side; }
        else if (q.w === 'missile') { for (let i = 0; i < 16; i++) this.puff(v.x, 0.6, v.z, rand(-2.4, 2.4), rand(0.2, 1), rand(-2.4, 2.4), rand(0.8, 1.8), 0.7, GREY, 0.5); this.spark(v.x, 0.9, v.z, 0, 0, 0, 0.3, 1.8, FIRE); }
        else { if (p.e?.t === 'mech') v.side = -v.side; this.spark(from.x, from.y, from.z, 0, 0, 0, 0.09, q.w === 'arty' ? 1.3 : 0.55, FIRE); if (q.w === 'arty') { for (let i = 0; i < 8; i++) this.puff(from.x, from.y, from.z, rand(-1, 1) + sin(a), rand(0.4, 1.6), rand(-1, 1) + cos(a), 1, 0.4, GREY, 0.45); this.puff(v.x, 0.2, v.z, 0, 0.3, 0, 1, 1.4, this.dust(), 0.35); } }
        sfx(q.w, v.x, v.z);
      } else if (q.k === 'hit') {
        if (!see(q.tx, q.ty)) continue; const X = wx(q.x), Z = wx(q.y), tv = q.tg && this.views.get(q.tg), Y = tv ? tv.y + 0.5 : 0.3;
        if (q.w === 'shell' || q.w === 'bolt') { this.spark(X, Y, Z, 0, 0, 0, 0.12, q.w === 'shell' ? 0.8 : 0.45, FIRE); for (let i = 0; i < 6; i++) this.spark(X, Y, Z, rand(-4, 4), rand(1, 5), rand(-4, 4), rand(0.2, 0.45), 0.07, SPARK, 12); if (q.w === 'shell') this.puff(X, Y, Z, 0, 0.8, 0, 0.7, 0.4, SMOKE, 0.35); }
        else if (q.w === 'fist') { this.boom(X, Y, Z, 0.55, SPARK); this.rig.shake += 0.06; sfx('punch', X, Z); }
        else { this.boom(X, q.w === 'rocket' ? Y : 0.4, Z, { missile: 2.2, arty: 1.5, plasma: 2.6, fire: 1.1 }[q.w] || 0.75, q.w === 'plasma' ? ORB : FIRE); if (q.w === 'fire' || q.w === 'plasma') for (let i = 0; i < 16; i++) this.fire(X + rand(-1, 1), 0.3, Z + rand(-1, 1), rand(0.4, 0.9)); sfx({ missile: 'boom3', plasma: 'boom3', arty: 'boom2', fire: 'burst' }[q.w] || 'boom1', X, Z); }
      } else if (q.k === 'dmg') { const v = this.views.get(q.id); if (v) v.flash = min(1, v.flash + min(0.8, q.d / 40)); }
      else if (q.k === 'shield') { const v = this.views.get(q.id); if (v) v.shot = 1; }
      else if (q.k === 'die') {
        const v = this.views.get(q.id); if (!(v ? v.vis : see(q.tx, q.ty))) continue;
        const X = v ? v.x : wx(q.x), Z = v ? v.z : wx(q.y), Y = (v ? v.y : 0) + 0.5, big = { hq: 3.4, mech: 2.2, plasma: 2.4, factory: 2.2, silo: 2, drone: 0.7 }[q.t] || 1.3;
        this.boom(X, Y, Z, big); this.wreck(X, Y, Z, this.col(q.o), q.t === 'hq' ? 30 : big * 6, big > 2 ? 1.5 : 1); sfx(big > 1.8 ? 'boom3' : 'boom2', X, Z);
        if (q.t === 'hq' || q.t === 'mech') for (let i = 1; i < (q.t === 'hq' ? 9 : 4); i++) this.late.push({ t: i * 0.16, f: () => { this.boom(X + rand(-2, 2) * big / 4, Y + rand(0, 1.4), Z + rand(-2, 2) * big / 4, rand(0.8, 1.7)); sfx('boom2', X, Z); } });
      } else if (q.k === 'shock') { const p = pos(q.id); if (p) { p.v.slam = 1; this.rings.push({ x: p.X, y: 0.25, z: p.Z, r: 0.3, to: 2 * S, life: 0.6, max: 0.6, col: this.col(p.e.o) }); for (let i = 0; i < 26; i++) { const a = i / 26 * 2 * PI; this.puff(p.X + sin(a), 0.2, p.Z + cos(a), sin(a) * 5, 0.8, cos(a) * 5, 0.9, 0.7, this.dust(), 0.5); } this.rig.shake += 0.35; sfx('shock', p.X, p.Z); } }
      else if (q.k === 'orbital') { const X = wx(q.x), Z = wx(q.y); this.beams.push({ a: V3(X, 0, Z), b: V3(X, 70, Z), col: ORB, life: 1.1, max: 1.1, w: 3.1 }, { a: V3(X, 0, Z), b: V3(X, 70, Z), col: WHITE, life: 0.8, max: 0.8, w: 1.3 }); this.boom(X, 0.5, Z, 3.6, ORB); for (let i = 0; i < 8; i++) this.late.push({ t: i * 0.07, f: () => this.boom(X + rand(-3.6, 3.6), 0.4, Z + rand(-3.6, 3.6), 1.2, ORB) }); this.rings.push({ x: X, y: 0.3, z: Z, r: 0.5, to: ORBITAL.radius * S * 1.7, life: 0.8, max: 0.8, col: ORB }); this.rig.shake = 0.9; sfx('orbital', X, Z); }
      else if (q.k === 'beam') sfx('charge', wx(q.x), wx(q.y));
      else if (q.k === 'pd') { const p = pos(q.id), r = this.shots?.get(q.p); if (p && r) { this.beams.push({ a: V3(p.X, 1, p.Z), b: r.clone(), col: this.col(p.e.o), life: 0.18, max: 0.18, w: 0.08 }); this.boom(r.x, r.y + 2, r.z, 0.5); sfx('laser', p.X, p.Z); } }
      else if (q.k === 'emp') { const p = pos(q.id); if (p) this.rings.push({ x: p.X, y: p.Y, z: p.Z, r: 0.2, to: 1.8, life: 0.4, max: 0.4, col: ORB }); }
      else if (q.k === 'heal') { const p = pos(q.id), f = pos(q.from); if (p && p.v.vis) { this.spark(p.X + rand(-0.5, 0.5), p.Y, p.Z + rand(-0.5, 0.5), 0, 1.4, 0, 0.7, 0.16, HEAL); if (f) { f.v.rec = 0.4; this.zap(V3(f.X, f.Y + 0.4, f.Z), V3(p.X, p.Y, p.Z), HEAL, 0.16, 0.05); } } }
      else if (q.k === 'capture') { const X = wx(q.x), Z = wx(q.y); this.rings.push({ x: X, y: 0.3, z: Z, r: 0.4, to: 4, life: 0.8, max: 0.8, col: this.col(q.o) }); for (let i = 0; i < 24; i++) this.spark(X + rand(-0.8, 0.8), rand(0, 2), Z + rand(-0.8, 0.8), 0, rand(1, 4), 0, 0.9, 0.16, this.col(q.o)); if (see(q.tx, q.ty)) sfx('capture', X, Z); }
      else if (q.k === 'upgrade' || q.k === 'over') { const p = pos(q.id); if (p && p.v.vis) { for (let i = 0; i < 14; i++) { const a = i / 14 * 2 * PI; this.spark(p.X + sin(a) * 0.9, 0.2, p.Z + cos(a) * 0.9, 0, rand(1.5, 3), 0, 0.7, 0.14, this.col(p.e.o)); } if (q.k === 'over') p.v.shot = 1; } }
      else if (q.k === 'miss') { const v = this.views.get(q.id); if (v && v.vis) { for (let i = 0; i < 6; i++) this.puff(v.x + rand(-0.9, 0.9), 0.2, v.z + rand(-0.9, 0.9), rand(-0.5, 0.5), 1, rand(-0.5, 0.5), 0.7, 0.25, this.dust(), 0.5); this.miss?.(v.x, v.y + 1.4, v.z); } }
      else if (q.k === 'warp') { for (const [a, b] of [[q.x, q.y], [q.tx, q.ty]]) { const X = wx(a), Z = wx(b); this.beam(V3(X, 0, Z), V3(X, 5, Z), 0.8, ORB, 1); this.beams.push({ a: V3(X, 0, Z), b: V3(X, 7, Z), col: ORB, life: 0.5, max: 0.5, w: 0.9 }); this.rings.push({ x: X, y: 0.3, z: Z, r: 0.2, to: 2, life: 0.4, max: 0.4, col: ORB }); } const v = this.views.get(q.id); if (v) v.legs = null; sfx('ready', wx(q.tx), wx(q.ty)); }
      else if (q.k === 'build') { this.views.set(q.id, undefined); this.views.delete(q.id); (this.born ||= new Set()).add(q.id); }
      else if (q.k === 'ready') { const p = pos(q.id); if (p && p.v.vis) { this.rings.push({ x: p.X, y: 0.2, z: p.Z, r: 0.3, to: 2, life: 0.45, max: 0.45, col: this.col(p.e.o) }); sfx('ready', p.X, p.Z); } }
    }
  }
  projectiles(sim, alpha, see) {
    const st = { team: null, fx: [0, 99, 1, 0], ghost: false }; this.shots = new Map();
    const up = V3(0, 1, 0), d = V3(), q = new THREE.Quaternion();
    for (const p of sim.s.projs) {
      if (p.wait > 0 || p.k === 'fist') continue;
      const f = min(1, (p.t + alpha) / p.T), arc = { arty: 1.3, fire: 1.2, plasma: 1.5, missile: 2, rocket: 0.9 }[p.k] || 0, src = this.views.get(p.by);
      const D = hypot(p.x - p.sx, p.y - p.sy), H = arc * (2 + D * 0.32), sy = src?.muz?.y ?? (src ? src.y + 0.6 : 0.6), tv = p.tg && arc < 1 ? this.views.get(p.tg) : null, ty = tv ? tv.y + 0.5 : 0.2;
      const side = p.k === 'rocket' ? sin(f * PI) * ((p.i % 3) - 1) * 1.2 : 0, l = D || 1, px = -(p.y - p.sy) / l * side, pz = (p.x - p.sx) / l * side;
      const at = g => { const m = p.k === 'missile' ? g * g * (3 - 2 * g) : g; return V3(wx(lerp(p.sx, p.x, m)) + px, lerp(sy, ty, g) + H * 4 * g * (1 - g) + (p.k === 'missile' ? 3.5 * sin(min(1, g * 3) * PI / 2) * (1 - g) : 0), wx(lerp(p.sy, p.y, m)) + pz); };
      const a = at(f), b = at(max(0, f - 0.03)); this.shots.set(p.id, a);
      if (!see(...tileOf(a.x, a.z)) && !(src && src.vis)) continue;
      st.team = this.col(p.o); d.subVectors(a, b); if (d.lengthSq() < 1e-6) d.set(0, 1, 0); d.normalize(); q.setFromUnitVectors(up, d);
      const m = new THREE.Matrix4().compose(a, q, V3(1, 1, 1));
      if (p.k === 'missile') { this.part('missile', m, st); this.sprite(a.clone().addScaledVector(d, -0.6), 0.6, FIRE, 1); if (random() < 0.9) this.puff(a.x - d.x * 0.7, a.y - d.y * 0.7, a.z - d.z * 0.7, 0, 0.2, 0, 1.6, 0.38, GREY, 0.5); }
      else if (p.k === 'rocket') { this.part('rocket', m, st); this.sprite(a.clone().addScaledVector(d, -0.2), 0.26, FIRE, 1); if (random() < 0.7) this.puff(a.x, a.y, a.z, 0, 0.2, 0, 0.8, 0.18, GREY, 0.45); }
      else if (p.k === 'fire') { this.sprite(a, 0.5, FIRE, 1); this.sprite(a, 0.24, SPARK, 1); if (random() < 0.8) this.fire(a.x, a.y, a.z, 0.4); }
      else if (p.k === 'plasma') { this.sprite(a, 0.95, st.team, 1); this.sprite(a, 0.4, WHITE, 1); if (random() < 0.7) this.spark(a.x, a.y, a.z, rand(-1, 1), rand(-1, 1), rand(-1, 1), 0.5, 0.3, st.team); this.beam(a, at(max(0, f - 0.12)), 0.2, st.team, 0.6); }
      else if (p.k === 'arty') { this.part('shell', m, st); this.sprite(a, 0.3, FIRE, 0.9); this.beam(a, at(max(0, f - 0.08)), 0.08, FIRE, 0.7); }
      else { this.beam(a, a.clone().addScaledVector(d, -(p.k === 'bolt' ? 0.8 : 0.6)), p.k === 'bolt' ? 0.07 : 0.09, p.k === 'bolt' ? st.team : FIRE, 1); this.sprite(a, 0.2, p.k === 'bolt' ? st.team : FIRE, 0.9); }
    }
    for (const k of sim.s.strikes) if (!k.done) this.strike(k.x, k.y, this.col(k.o), sim.s.tick / (sim.ticks * ORBITAL.at), see(k.x, k.y));
    for (const f of sim.s.fires) this.blaze(f, see(f.x, f.y));
  }
  /** A burning tile. */
  blaze(f, on) { if (!on) return; const X = wx(planeX(f.x, f.y)), Z = wx(planeY(f.y)); this.flat.quad([X - 1.2, 0.18, Z - 1.2], [X + 1.2, 0.18, Z - 1.2], [X + 1.2, 0.18, Z + 1.2], [X - 1.2, 0.18, Z + 1.2], BLACK, 0.5, 2.3); this.sprite(V3(X, 0.4, Z), 1.5 + sin(this.time * 9 + f.x) * 0.15, FIRE, 0.4); for (let i = 0; i < 2; i++) if (random() < 0.7) { const a = random() * 6.28, d = Math.sqrt(random()) * 1; this.fire(X + cos(a) * d, 0.2, Z + sin(a) * d, rand(0.3, 0.6)); } }
  strike(x, y, col, f, on = true) { if (!on) return; const px = planeX(x, y), py = planeY(y), X = wx(px), Z = wx(py); this.reach(x, y, ORBITAL.radius, 0, ORB, 0.9, 0.12); this.circle(px, py, ORBITAL.radius * max(0.05, 1 - f), 0.08, ORB, 0.8); this.beam(V3(X, 0, Z), V3(X, 60, Z), 0.05 + f * 0.12, ORB, 0.4 + f * 0.5); this.reticle(X, 0.2, Z, 1.4, col); }

  effects(dt) {
    for (const l of this.late) l.t -= dt; for (const l of this.late) if (l.t <= 0) l.f(); this.late = this.late.filter(l => l.t > 0);
    for (const d of this.decals) { d.life -= dt; const y = max(0, this.h(d.x, d.z)) + 0.05; this.flat.quad([d.x - d.r, y, d.z - d.r], [d.x + d.r, y, d.z - d.r], [d.x + d.r, y, d.z + d.r], [d.x - d.r, y, d.z + d.r], BLACK, min(1, d.life / 6) * 0.55, 2.3); }
    this.decals = this.decals.filter(d => d.life > 0);
    const m = this.cam.matrixWorld.elements;
    for (const p of this.parts) {
      p.life -= dt; if (p.life <= 0) continue;
      p.vy -= p.g * dt; p.x += p.vx * dt; p.y += p.vy * dt; p.z += p.vz * dt; if (p.g && p.y < 0.05) { p.y = 0.05; p.vy *= -0.35; p.vx *= 0.6; p.vz *= 0.6; }
      const k = p.life / p.max, r = p.k ? p.size * (1.7 - k * 0.9) : p.size * (0.45 + 0.55 * k), b = p.k ? this.smoke : this.glow, dr = exp(-dt * 1.6); if (p.k) { p.vx *= dr; p.vz *= dr; p.vy *= dr; }
      const rx = m[0] * r, ry = m[1] * r, rz = m[2] * r, ux = m[4] * r, uy = m[5] * r, uz = m[6] * r;
      b.quad([p.x - rx - ux, p.y - ry - uy, p.z - rz - uz], [p.x + rx - ux, p.y + ry - uy, p.z + rz - uz], [p.x + rx + ux, p.y + ry + uy, p.z + rz + uz], [p.x - rx + ux, p.y - ry + uy, p.z - rz + uz], p.col, p.k ? p.al * min(1, k * 1.6) : min(1, k * 1.8), p.k ? 2 + p.s : 1);
    }
    this.parts = this.parts.filter(p => p.life > 0);
    for (const b of this.beams) {
      b.life -= dt; const k = max(0, b.life / b.max);
      if (b.zap) { let a = b.a; for (let i = 1; i <= 4; i++) { const q = i === 4 ? b.b : b.a.clone().lerp(b.b, i / 4).add(V3(rand(-0.14, 0.14), rand(-0.14, 0.14), rand(-0.14, 0.14))); this.beam(a, q, b.w, b.col, k); a = q; } } else this.beam(b.a, b.b, b.w * (0.4 + 0.6 * k), b.col, k);
    }
    this.beams = this.beams.filter(b => b.life > 0);
    for (const r of this.rings) { r.life -= dt; const k = 1 - max(0, r.life / r.max), R = lerp(r.r, r.to, 1 - (1 - k) * (1 - k)); this.glow.quad(...this.floor(r.x, r.y, r.z, R), r.col, (1 - k) * 0.95, 4); }
    this.rings = this.rings.filter(r => r.life > 0);
    const st = { fx: [0, 99, 0.2, 0.35], ghost: false }, o = new THREE.Object3D();
    for (const c of this.chunks) { c.life -= dt; c.vy -= 16 * dt; c.x += c.vx * dt; c.y += c.vy * dt; c.z += c.vz * dt; if (c.y < 0.1) { c.y = 0.1; c.vy *= -0.3; c.vx *= 0.5; c.vz *= 0.5; c.wx *= 0.4; c.wy *= 0.4; } c.ax += c.wx * dt; c.ay += c.wy * dt; const s = c.s * min(1, c.life * 2); o.position.set(c.x, c.y, c.z); o.rotation.set(c.ax, c.ay, 0); o.scale.set(s, s, s); o.updateMatrix(); st.team = c.team; this.part('chunk', o.matrix, st); if (c.life > 1.4 && random() < dt * 20) this.puff(c.x, c.y, c.z, 0, 0.3, 0, 0.6, 0.2, SMOKE, 0.4); }
    this.chunks = this.chunks.filter(c => c.life > 0);
  }

  /** Health and shield bars, chevrons for upgrades. */
  healthBars(sim, me, sel, always) {
    const m = this.cam.matrixWorld.elements, k = this.rig.dist / 30, R = V3(m[0], m[1], m[2]), U = V3(m[4], m[5], m[6]);
    for (const e of sim.s.ents) {
      const v = this.views.get(e.id); if (!v || !v.vis || v.alpha < 0.5 || v.arr > 0) continue;
      const s = sim.stats(e), hurt = e.hp < s.hp - 0.5 || (e._hid && e.o >= 0) || e.sh < s.shield - 0.5; if (!always && !hurt && !sel.has(e.id) && !e.up.length) continue;
      const w = (e.t === 'hq' ? 1.2 : T[e.t].arm ? 1 : 0.7) * (0.5 + k * 0.5), h = 0.075 * (0.4 + k * 0.7), p = V3(v.x, v.y + { hq: 2.6, mech: 3.05, plasma: 2.8, factory: 2.3, spider: 1.9, tank: 1.55, silo: 1.6, repair: 2.2, laser: 2, rocket: 2, incend: 2 }[e.t] || 0, v.z); if (FLY[e.t]) p.y = v.y + 0.85;
      const bar = (x0, x1, y, hh, col, a) => { const q = (x, yy) => [p.x + R.x * x + U.x * yy, p.y + R.y * x + U.y * yy, p.z + R.z * x + U.z * yy]; this.bars.quad(q(x0, y - hh), q(x1, y - hh), q(x1, y + hh), q(x0, y + hh), col, a); };
      if (hurt || sel.has(e.id) || always) {
        const f = e.hp / s.hp; bar(-w - 0.03, w + 0.03, 0, h + 0.03, BLACK, 0.75);
        bar(-w, -w + 2 * w * f, 0, h, sim.teamOf(e) === me ? (f > 0.5 ? BARG : f > 0.25 ? BARY : BARR) : this.col(e.o), 1);
        for (let i = 1; i < s.hp / 50; i++) bar(-w + 2 * w * i * 50 / s.hp - 0.008 * k, -w + 2 * w * i * 50 / s.hp + 0.008 * k, 0, h, BLACK, 0.5);
        if (s.shield || e.sh > 0) { const g = min(1, e.sh / max(s.shield, 60)); bar(-w, -w + 2 * w * g, h * 2.1, h * 0.6, BARS, 1); }
      }
      const n = min(4, e.up.length), cw = 0.13 * (0.5 + k * 0.5); // chevrons
      for (let i = 0; i < n; i++) { const x = (i - (n - 1) / 2) * cw * 2.3, y = h * 3.6 + cw * 0.6, q = (a, b) => [p.x + R.x * a + U.x * b, p.y + R.y * a + U.y * b, p.z + R.z * a + U.z * b]; for (const sd of [-1, 1]) this.bars.quad(q(x, y + cw), q(x + sd * cw * 0.85, y + cw * 0.15), q(x + sd * cw * 0.85, y - cw * 0.4), q(x, y + cw * 0.42), GOLD, 1); }
    }
  }
  frame(dt) {
    this.time += dt; fow.uTime.value = this.time;
    for (const p of Object.values(this.pools)) p.flush(); for (const p of Object.values(this.ghosts)) p?.flush();
    this.flat.flush(); this.glow.flush(); this.smoke.flush(); this.bars.flush();
    if (this.comp) this.comp.render(dt); else this.r.render(this.scene, this.cam);
  }
  /** A small picture of one model for the build menu. */
  portrait(type, color) {
    const sc = new THREE.Scene(), W = 116, H = 96, cam = new THREE.PerspectiveCamera(24, W / H, 0.1, 60), keep = [this.scene, this.pools, this.cfg, this.time, this.map, this.world, this.glow, this.cam];
    sc.add(new THREE.HemisphereLight(0xdfeeff, 0x445566, 2.2)); const l = new THREE.DirectionalLight(0xffffff, 3.6); l.position.set(3, 6, 5); sc.add(l); sc.environment = this.scene.environment;
    const pools = {}; for (const [k, p] of Object.entries(this.pools)) pools[k] = { push: (m, c, fx) => { (pools[k].p ||= new Pool(p.geo.clone(), this.mat, sc, false)).push(m, c, fx); } };
    this.scene = sc; this.pools = pools; this.cfg = { players: [{ color }] }; this.world = { height: () => 0, code: () => 0 }; this.glow = { quad() {} }; const step = this.onStep, sh = this.rig.shake; this.onStep = null;
    const v = { x: 0, z: 0, y: 0, yaw: 0.65, aimW: 0.65, spd: 0, rec: 0, flash: 0, sw: 0, bank: 0, side: 1, legs: null, hold: 0 };
    this.draw({ t: type, id: 3, o: 0, sh: 0, hp: 99, stun: 0, burn: 0, sp: 0 }, v, { team: this.colors[color], fx: [0, 99, 1, 0], ghost: false }, { stats: () => ({ hp: 1, f: {} }) }, 0);
    for (const p of Object.values(pools)) p.p?.flush();
    const [y, d] = { mech: [1.55, 9.4], spider: [0.85, 8.6], factory: [0.8, 8.4], hq: [0.9, 8], plasma: [1.2, 8.6], laser: [0.8, 7.2], rocket: [0.8, 7.2], incend: [0.8, 7.2], silo: [0.7, 7.2], striker: [2.6, 6.2], drone: [2.2, 4.4], repair: [0.8, 7.2] }[type] || [0.62, 6.2];
    cam.position.set(0.1 * d, y + d * 0.45, d * 0.86); cam.lookAt(0, y, 0);
    const rt = new THREE.WebGLRenderTarget(W * 2, H * 2, { samples: 4 }), old = this.r.toneMapping, buf = new Uint8Array(W * H * 16); rt.texture.colorSpace = THREE.SRGBColorSpace;
    this.r.setRenderTarget(rt); this.r.setClearColor(0, 0); this.r.clear(); this.r.render(sc, cam); this.r.readRenderTargetPixels(rt, 0, 0, W * 2, H * 2, buf); this.r.setRenderTarget(null); this.r.toneMapping = old;
    [this.scene, this.pools, this.cfg, this.time, this.map, this.world, this.glow, this.cam] = keep; this.onStep = step; this.rig.shake = sh;
    const a = document.createElement('canvas'); a.width = W * 2; a.height = H * 2; const g = a.getContext('2d'), im = g.createImageData(W * 2, H * 2);
    for (let r = 0; r < H * 2; r++) im.data.set(buf.subarray((H * 2 - 1 - r) * W * 8, (H * 2 - r) * W * 8), r * W * 8); g.putImageData(im, 0, 0);
    const out = document.createElement('canvas'); out.width = W; out.height = H; const o = out.getContext('2d'); o.imageSmoothingQuality = 'high'; o.drawImage(a, 0, 0, W, H);
    rt.dispose(); for (const p of Object.values(pools)) if (p.p) { p.p.geo.dispose(); p.p.mesh.dispose(); } return out;
  }
  dispose() { this.world?.dispose(); this.r.dispose(); }
}
export const C = (r, g, b) => ({ r: r ** 2.2, g: g ** 2.2, b: b ** 2.2 }); // colours are given the way they should look on screen
const FIRE = C(1, 0.5, 0.12), FIRE2 = C(1, 0.24, 0.05), WHITE = C(1, 1, 1), SPARK = C(1, 0.8, 0.45), SMOKE = C(0.16, 0.15, 0.15), GREY = C(0.7, 0.7, 0.72), GREY2 = C(0.35, 0.36, 0.4), BLACK2 = C(0.12, 0.12, 0.13), BLACK = C(0.02, 0.02, 0.03), ORB = C(0.55, 0.85, 1), HEAL = C(0.35, 1, 0.6);
const BARG = C(0.3, 0.92, 0.45), BARY = C(1, 0.8, 0.2), BARR = C(1, 0.3, 0.2), BARS = C(0.45, 0.85, 1), GOLD = C(1, 0.82, 0.3);
