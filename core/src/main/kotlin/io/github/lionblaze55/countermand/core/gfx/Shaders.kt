/*
 * The shader programs:
 * sunlight with soft shadows, light from the sky and the ground, metal that reflects a simple sky, panel seams
 * on the models, the tile grid and fog of war on the ground, and film-like tone mapping at the end.
 */
package io.github.lionblaze55.countermand.core.gfx

object Shaders {
    /** Lighting shared by the models and the ground. */
    private const val LIGHT =
        """
uniform vec3 uSunDir, uSunCol, uHemiSky, uHemiGnd, uSky, uGnd, uEye, uFogCol; uniform mat4 uLVP; uniform highp sampler2DShadow uShadow; uniform float uShadowOn, uEnv, uTime, uHaze; uniform vec3 uFrom, uTo;
float shadow(vec3 w, vec3 n) {
  if (uShadowOn < .5) return 1.;
  vec4 p = uLVP * vec4(w + n * .06, 1.); vec3 q = p.xyz * .5 + .5;
  if (q.x < 0. || q.x > 1. || q.y < 0. || q.y > 1. || q.z > 1.) return 1.;
  float t = 1. / float(textureSize(uShadow, 0).x), s = 0.;
  for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) s += texture(uShadow, vec3(q.xy + vec2(float(i), float(j)) * t, q.z - .0012));
  return s / 9.;
}
// what a surface reflects: sky above, ground below, and three bright strips so metal has something to catch
vec3 envc(vec3 d, float rough) {
  vec3 c = mix(uGnd * .7, uSky * .75, smoothstep(-.12 - rough * .6, .12 + rough * .6, d.y));
  float sh = mix(90., 3., rough), k = 1. - rough * .7;
  c += uSunCol * .3 * k * (5. * pow(max(dot(d, normalize(vec3(20., 26., -18.))), 0.), sh) + 3. * pow(max(dot(d, normalize(vec3(-26., 18., 8.))), 0.), sh) + 4. * pow(max(dot(d, normalize(vec3(6., 34., 20.))), 0.), sh)) * .25;
  return c;
}
vec3 lit(vec3 alb, vec3 n, vec3 w, float rough, float metal, float envI, float sh) {
  vec3 v = normalize(uEye - w), diff = alb * (1. - metal), f0 = mix(vec3(.04), alb, metal);
  float nl = max(dot(n, uSunDir), 0.) * sh, nv = max(dot(n, v), .001);
  vec3 h = normalize(v + uSunDir); float nh = max(dot(n, h), 0.), a = rough * rough, a2 = a * a, d = nh * nh * (a2 - 1.) + 1., D = a2 / (3.14159 * d * d);
  float k = (rough + 1.) * (rough + 1.) / 8., G = .25 / ((nl * (1. - k) + k) * (nv * (1. - k) + k) + 1e-4);
  vec3 F = f0 + (1. - f0) * pow(1. - max(dot(h, v), 0.), 5.);
  vec3 c = (diff / 3.14159 + min(D * G, 8.) * F) * uSunCol * nl;
  c += diff * mix(uHemiGnd, uHemiSky, .5 + .5 * n.y) / 3.14159;
  c += diff * envc(n, 1.) * envI;
  c += envc(reflect(-v, n), rough) * (f0 + (max(vec3(1. - rough), f0) - f0) * pow(1. - nv, 5.)) * envI;
  return c;
}
vec3 aces(vec3 c) {
  c *= .74 / .6;
  c = mat3(.59719, .07600, .02840, .35458, .90834, .13383, .04823, .01566, .83777) * c;
  c = (c * (c + .0245786) - .000090537) / (c * (.983729 * c + .4329510) + .238081);
  return clamp(mat3(1.60475, -.10208, -.00327, -.53108, 1.10813, -.07276, -.07367, -.00605, 1.07602) * c, 0., 1.);
}
// everything fades into the distance, and so does the land round the map towards where it ends
vec3 finish(vec3 c, vec3 w) { vec2 o = max(uFrom.xz - w.xz, w.xz - uTo.xz); return mix(pow(aces(c), vec3(1. / 2.2)), uFogCol, max(smoothstep(90., 190., distance(w, uEye) / (1. + uHaze)), smoothstep(8., 19., max(o.x, o.y)))); }
"""
    private const val NOISE =
        """
float hsh(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float nz(vec2 p) { vec2 i = floor(p), f = fract(p); f = f * f * (3. - 2. * f); return mix(mix(hsh(i), hsh(i + vec2(1, 0)), f.x), mix(hsh(i + vec2(0, 1)), hsh(i + vec2(1, 1)), f.x), f.y); }
"""

    // --- models: one part drawn for every unit that has it. Per unit: where it is, its team
    // colour, and
    // iFx = (hit flash, arrival height: parts above it are still missing, glow strength, darkness)
    const val PART_VS =
        """
layout(location = 0) in vec3 aPos; layout(location = 1) in vec3 aNrm; layout(location = 2) in vec3 aCol; layout(location = 3) in vec2 aKind;
layout(location = 4) in mat4 iM; layout(location = 8) in vec3 iTeam; layout(location = 9) in vec4 iFx;
uniform mat4 uVP; out vec3 vC, vT, vO, vP, vN, vN2; out vec2 vK; out vec4 vF;
void main() {
  vec4 w = iM * vec4(aPos, 1.); vP = w.xyz; vO = aPos; vN2 = aNrm; mat3 im = mat3(iM);
  vN = im * (aNrm / vec3(dot(im[0], im[0]), dot(im[1], im[1]), dot(im[2], im[2])));
  vC = aCol; vT = iTeam; vK = aKind; vF = iFx; gl_Position = uVP * w;
}"""
    const val PART_FS =
        """
in vec3 vC, vT, vO, vP, vN, vN2; in vec2 vK; in vec4 vF; uniform float uGhost, uBloom;
$LIGHT
void main() {
  if (vF.y < 90. && vP.y > vF.y) discard;
  vec3 alb = mix(vC, vT * .82 + .03, vK.x);
  vec3 an = abs(vN2); vec2 pq = an.x > an.y && an.x > an.z ? vO.zy : an.y > an.z ? vO.xz : vO.xy; // panel seams
  vec2 pl = abs(fract(pq * 3.1 + .27) - .5); float seam = smoothstep(.482, .497, max(pl.x, pl.y)) * (1. - vK.y);
  float fwp = fwidth(pq.x) + fwidth(pq.y); alb *= 1. - seam * .34 * smoothstep(.06, .015, fwp);
  alb *= (.9 + .16 * fract(sin(dot(floor(pq * 3.1 + .27), vec2(12.9, 78.2))) * 4375.5)) * (1. - vF.w);
  if (uBloom > .5) { vec3 e = (vT * 1.2) * vK.y * vF.z + vec3(1., .92, .8) * vF.x * .5; if (vF.y < 90.) e += vT * 1.6 * smoothstep(.34, 0., vF.y - vP.y); fragColor = vec4(e, 1.); return; }
  vec3 n = normalize(vN); if (!gl_FrontFacing) n = -n;
  vec3 c = lit(alb, n, vP, .42, .55, uEnv, shadow(vP, n));
  c += (vT * 1.7 + .12) * vK.y * vF.z + vec3(1., .92, .8) * vF.x * .8;
  if (vF.y < 90.) c += (vT + .25) * 2.4 * smoothstep(.34, 0., vF.y - vP.y);
  vec3 o = finish(c, vP); float a = 1.;
  if (uGhost > .5) { float ln = .55 + .45 * sin(vP.y * 34. - uTime * 7.); o = mix(o, pow(vT, vec3(1. / 2.2)), .72) * (.75 + ln * .5); a = .3 + .22 * ln; }
  fragColor = vec4(o, a);
}"""

    // --- ground and scenery
    const val WORLD_VS =
        """
layout(location = 0) in vec3 aPos; layout(location = 1) in vec3 aNrm; layout(location = 2) in vec3 aCol;
uniform mat4 uVP; out vec3 vW, vN, vC;
void main() { vW = aPos; vN = aNrm; vC = aCol; gl_Position = uVP * vec4(aPos, 1.); }"""
    const val WORLD_FS =
        """
in vec3 vW, vN, vC; uniform float uGround, uHard, uRough, uMetal, uGrid; uniform sampler2D uFog; uniform vec3 uFO, uFS, uFowC;
$LIGHT
$NOISE
void main() {
  vec3 alb = vC; vec2 q = vW.xz; vec3 n = normalize(vN);
  // where this is on its tile: he is 0 in the middle and .5 all along the edge
  vec2 hp = q / 2.5 - .5, hr = vec2(1., 1.7320508), hh = hr * .5, ha = mod(hp + hh, hr) - hh, hb = mod(hp, hr) - hh, gv = abs(dot(ha, ha) < dot(hb, hb) ? ha : hb);
  float he = max(gv.x, gv.x * .5 + gv.y * .8660254), fw = fwidth(hp.x) + fwidth(hp.y), up = smoothstep(.5, .8, n.y);
  if (uGround > .5) {
    float g = nz(q * 3.1) * .5 + nz(q * 8.7) * .3 + nz(q * 23.) * .2; alb *= .86 + g * .28;
    // a station's deck is plates the shape of the tiles: a dark seam between them and a faint line set in from it
    if (uHard > .5) alb *= 1. - up * (smoothstep(.462 - fw, .488, he) * .4 + (smoothstep(.385 - fw, .395, he) - smoothstep(.405, .415 + fw, he)) * .1);
  }
  vec3 c = lit(alb, n, vW, uRough, uMetal, uEnv * .5, shadow(vW, n));
  // fog of war, the tile grid, and a faint line where the map ends. The lines are for level ground: on a cliff face they would only be streaks.
  vec4 fg = texture(uFog, clamp((hp - uFO.xy) / uFS.xy, .001, .999)); float inside = smoothstep(.42, .58, fg.g);
  if (uGround > .5) {
    float gl = smoothstep(.5 - .012 - fw * .9, .5 - fw * .2, he) * uGrid * inside * up; c = mix(c, c * 1.55 + vec3(.02, .05, .07), gl * .6);
    c = mix(c, vec3(.3, .7, 1.), (1. - smoothstep(.0, .16, abs(fg.g - .5))) * .3 * up);
  }
  float v = mix(.34, fg.r, inside), lum = dot(c, vec3(.3, .59, .11));
  c = mix(vec3(.55, .78, 1.) * lum * .2 + c * .14 + uFowC * .35, c, v);
  fragColor = vec4(finish(c, vW), 1.);
}"""

    // --- water, and lava where the fog's picture has blue. uPit: a station, where only lava flows
    const val WATER_VS =
        """
layout(location = 0) in vec3 aPos; uniform mat4 uVP; out vec3 vW;
void main() { vW = aPos; gl_Position = uVP * vec4(aPos, 1.); }"""
    const val WATER_FS =
        """
in vec3 vW; uniform float uTime, uPit; uniform vec3 uC, uHot, uSky, uFowC, uFO, uFS, uFrom, uTo; uniform sampler2D uFog;
$NOISE
void main() {
  vec2 q = vW.xz, o = max(uFrom.xz - q, q - uTo.xz); float t = uTime;
  float a = nz(q * 1.1 + vec2(t * .12, t * .35)), b = nz(q * 2.3 - vec2(t * .2, -t * .3)), r = abs(a - b);
  vec4 fg = texture(uFog, clamp((q / 2.5 - .5 - uFO.xy) / uFS.xy, .001, .999)); float v = mix(.4, fg.r, smoothstep(.42, .58, fg.g));
  float hot = smoothstep(.3, .7, fg.b + (a - .5) * .25 * (1. - uPit));
  vec3 l = mix(vec3(1., .72, .2), uHot, smoothstep(.0, .22, r)); l = mix(l, vec3(.34, .13, .1), smoothstep(.2, .5, r) * .9);
  float s = smoothstep(.06, .0, r); vec3 c = mix(uC * .95, uC * 1.35, a) + uSky * s * .45;
  c = mix(c, l, hot); float al = mix((.78 + s * .2) * (1. - uPit), 1., hot);
  float crust = (1. - abs(hot * 2. - 1.)) * .85; c = mix(c, vec3(.2, .12, .11), crust); al = max(al, crust);
  c = mix(uFowC * .7 + c * mix(.3, .35, hot), c, v);
  fragColor = vec4(pow(pow(max(c, 0.), vec3(mix(1.45, 2.2, hot))), vec3(1. / 2.2)), al * smoothstep(19., 8., max(o.x, o.y)));
}"""

    // --- flat coloured triangles rebuilt every frame: paths, rings, beams, sparks, smoke, health
    // bars.
    // The third texture number picks the look: 0 flat, 1 soft round glow, 2 smoke puff, 3 beam, 4
    // ring, 5 dashes that move
    const val BATCH_VS =
        """
layout(location = 0) in vec3 aPos; layout(location = 1) in vec4 aCol; layout(location = 2) in vec3 aUv;
uniform mat4 uVP; out vec4 vC; out vec3 vU;
void main() { vC = aCol; vU = aUv; gl_Position = uVP * vec4(aPos, 1.); }"""
    const val BATCH_FS =
        """
in vec4 vC; in vec3 vU; uniform float uTime;
$NOISE
void main() {
  float a = vC.a, k = floor(vU.z + .001), s = fract(vU.z); vec2 q = vU.xy * 2. - 1.; vec3 col = vC.rgb;
  if (k == 1.) { float d = max(0., 1. - length(q)); a *= d * d * (1. + d); col += vec3(d * d * d * .6); }
  else if (k == 2.) { float n = nz(q * 2.2 + s * 40.) * .6 + nz(q * 5. + s * 70.) * .4; a *= smoothstep(1., .35, length(q) + n * .55); col *= .75 + n * .5; }
  else if (k == 3.) { float d = 1. - abs(q.y); a *= d * d; col += vec3(d * d * d * d * .8); }
  else if (k == 4.) { float d = length(q); a *= smoothstep(1., .96, d) * smoothstep(.76, .96, d) * .8; }
  else if (k == 5.) { a *= step(.42, fract(vU.x - uTime * 1.4)); }
  if (a < .004) discard;
  fragColor = vec4(pow(max(col, 0.), vec3(1. / 2.2)), a);
}"""

    // --- glow, on High graphics: everything that shines, drawn small, blurred and laid over the
    // picture
    const val FULL_VS =
        """
layout(location = 0) in vec3 aPos; out vec2 vUv;
void main() { vUv = aPos.xy * .5 + .5; gl_Position = vec4(aPos.xy, 0., 1.); }"""
    const val BLUR_FS =
        """
in vec2 vUv; uniform sampler2D uTex; uniform vec3 uStep;
void main() {
  vec3 c = texture(uTex, vUv).rgb * .227;
  c += (texture(uTex, vUv + uStep.xy * 1.385).rgb + texture(uTex, vUv - uStep.xy * 1.385).rgb) * .316;
  c += (texture(uTex, vUv + uStep.xy * 3.231).rgb + texture(uTex, vUv - uStep.xy * 3.231).rgb) * .070;
  fragColor = vec4(c * uStep.z, 1.);
}"""

    // --- shadows: the same shapes drawn from the sun, keeping only how far away they are
    const val SHADOW_PART_VS =
        """
layout(location = 0) in vec3 aPos; layout(location = 4) in mat4 iM; layout(location = 9) in vec4 iFx; uniform mat4 uVP; out float vCut;
void main() { vec4 w = iM * vec4(aPos, 1.); vCut = iFx.y < 90. ? iFx.y - w.y : 1.; gl_Position = uVP * w; }"""
    const val SHADOW_PART_FS =
        "in float vCut; void main() { if (vCut < 0.) discard; fragColor = vec4(1.); }"
    const val SHADOW_WORLD_VS =
        "layout(location = 0) in vec3 aPos; uniform mat4 uVP; void main() { gl_Position = uVP * vec4(aPos, 1.); }"
    const val SHADOW_WORLD_FS = "void main() { fragColor = vec4(1.); }"
}
