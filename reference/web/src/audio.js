// All sound is synthesised here with Web Audio: effects on demand, and a slow dark synth score that picks up
// drums and a bass line while the action runs.
let ac, out, sfxBus, musBus, verb, noiseBuf;
const last = {};
const vol = { sfx: 0.8, music: 0.5 };

export function initAudio() {
  if (ac) { if (ac.state === 'suspended') ac.resume(); return; }
  const AC = window.AudioContext || window.webkitAudioContext; if (!AC) return;
  ac = new AC({ latencyHint: 'interactive' });
  out = ac.createDynamicsCompressor(); out.threshold.value = -14; out.ratio.value = 6; out.connect(ac.destination);
  sfxBus = ac.createGain(); musBus = ac.createGain(); sfxBus.connect(out); musBus.connect(out);
  noiseBuf = ac.createBuffer(1, ac.sampleRate * 2, ac.sampleRate); const d = noiseBuf.getChannelData(0); for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
  const ir = ac.createBuffer(2, ac.sampleRate * 2.6, ac.sampleRate); for (let c = 0; c < 2; c++) { const q = ir.getChannelData(c); let l = 0; for (let i = 0; i < q.length; i++) { l += ((Math.random() * 2 - 1) - l) * 0.35; q[i] = l * Math.pow(1 - i / q.length, 2.6); } }
  verb = ac.createConvolver(); verb.buffer = ir; const vg = ac.createGain(); vg.gain.value = 0.5; verb.connect(vg); vg.connect(musBus);
  setVolume(vol.sfx, vol.music);
  music();
}
export function setVolume(s, m) { vol.sfx = s; vol.music = m; if (ac) { sfxBus.gain.setTargetAtTime(s * 0.9, ac.currentTime, 0.05); musBus.gain.setTargetAtTime(m * 0.7, ac.currentTime, 0.1); } }
export function suspend(v) { if (ac) v ? ac.suspend() : ac.resume(); }

const env = (g, t, a, pk, d) => { g.gain.setValueAtTime(0.0001, t); g.gain.linearRampToValueAtTime(pk, t + a); g.gain.exponentialRampToValueAtTime(0.0001, t + a + d); };
function tone(dst, type, f0, f1, a, d, pk, t0 = 0, det = 0) {
  const t = ac.currentTime + t0, o = ac.createOscillator(), g = ac.createGain(); o.type = type; o.detune.value = det;
  o.frequency.setValueAtTime(f0, t); o.frequency.exponentialRampToValueAtTime(Math.max(12, f1), t + a + d); env(g, t, a, pk, d); o.connect(g); g.connect(dst); o.start(t); o.stop(t + a + d + 0.05);
}
function noise(dst, type, f0, f1, q, a, d, pk, t0 = 0) {
  const t = ac.currentTime + t0, n = ac.createBufferSource(), f = ac.createBiquadFilter(), g = ac.createGain(); n.buffer = noiseBuf; n.loop = true; f.type = type; f.Q.value = q;
  f.frequency.setValueAtTime(f0, t); f.frequency.exponentialRampToValueAtTime(Math.max(20, f1), t + a + d); env(g, t, a, pk, d); n.connect(f); f.connect(g); g.connect(dst); n.start(t, Math.random()); n.stop(t + a + d + 0.05);
}
const boom = (d, k) => { noise(d, 'lowpass', 2600 * k, 90, 0.6, 0.004, 0.45 + k * 0.7, 0.9); noise(d, 'bandpass', 900, 200, 0.7, 0.002, 0.16, 0.5); tone(d, 'sine', 150 - 40 * k, 30, 0.003, 0.35 + k * 0.6, 0.9); };
const FX = {
  laser: d => { tone(d, 'sawtooth', 1500, 260, 0.002, 0.13, 0.13); tone(d, 'square', 2300, 420, 0.002, 0.08, 0.05); noise(d, 'highpass', 4000, 2000, 0.5, 0.001, 0.05, 0.08); },
  shell: d => { noise(d, 'lowpass', 3200, 300, 0.8, 0.002, 0.16, 0.5); tone(d, 'triangle', 220, 50, 0.002, 0.16, 0.5); },
  bolt: d => { tone(d, 'square', 760, 180, 0.001, 0.07, 0.12); noise(d, 'bandpass', 2600, 900, 1, 0.001, 0.06, 0.2); },
  arty: d => { boom(d, 0.7); tone(d, 'sawtooth', 90, 36, 0.004, 0.4, 0.25); },
  missile: d => { noise(d, 'bandpass', 300, 1700, 0.6, 0.18, 1.5, 0.6); tone(d, 'sawtooth', 60, 110, 0.1, 1.2, 0.14); },
  rocket: d => { for (let i = 0; i < 3; i++) noise(d, 'bandpass', 700, 2400, 0.9, 0.02, 0.32, 0.35, i * 0.25); },
  flame: d => noise(d, 'bandpass', 520, 380, 0.5, 0.05, 0.28, 0.28),
  fist: d => noise(d, 'bandpass', 300, 900, 1.2, 0.05, 0.12, 0.2),
  fire: d => { noise(d, 'lowpass', 900, 200, 0.7, 0.01, 0.35, 0.6); tone(d, 'sine', 120, 50, 0.004, 0.25, 0.5); },
  burst: d => { boom(d, 0.4); noise(d, 'bandpass', 700, 260, 0.5, 0.05, 1.1, 0.4); },
  plasma: d => { tone(d, 'sawtooth', 180, 720, 0.12, 0.3, 0.16); tone(d, 'sine', 90, 40, 0.01, 0.6, 0.6); noise(d, 'bandpass', 2200, 500, 1.5, 0.02, 0.5, 0.25); },
  punch: d => { boom(d, 0.35); tone(d, 'square', 170, 60, 0.002, 0.18, 0.2); tone(d, 'triangle', 1240, 1180, 0.001, 0.3, 0.06); },
  boom1: d => boom(d, 0.3), boom2: d => boom(d, 0.65), boom3: d => { boom(d, 1.2); noise(d, 'lowpass', 500, 60, 0.4, 0.06, 1.8, 0.5, 0.08); },
  shock: d => { tone(d, 'sine', 100, 22, 0.005, 1.1, 1); noise(d, 'lowpass', 900, 70, 0.5, 0.01, 0.9, 0.7); },
  charge: d => { tone(d, 'sawtooth', 70, 900, 0.5, 0.25, 0.14); tone(d, 'sine', 180, 2200, 0.55, 0.2, 0.14); },
  orbital: d => { tone(d, 'sawtooth', 520, 40, 0.005, 1.5, 0.28); boom(d, 1.5); boom(d, 1); noise(d, 'highpass', 2500, 700, 0.5, 0.01, 1.3, 0.25); },
  step: d => { tone(d, 'sine', 74, 34, 0.004, 0.17, 0.5); noise(d, 'lowpass', 500, 120, 0.6, 0.003, 0.1, 0.24); },
  tick: d => { tone(d, 'triangle', 420, 190, 0.001, 0.035, 0.06); noise(d, 'bandpass', 1500, 900, 2, 0.001, 0.03, 0.08); },
  ready: d => { tone(d, 'sine', 330, 660, 0.02, 0.24, 0.16); noise(d, 'bandpass', 800, 3200, 2, 0.05, 0.22, 0.13); },
  capture: d => { [392, 494, 587].forEach((f, i) => tone(d, 'triangle', f, f, 0.01, 0.4, 0.17, i * 0.09)); },
  lost: d => { [330, 262, 196].forEach((f, i) => tone(d, 'triangle', f, f * 0.98, 0.01, 0.35, 0.18, i * 0.11)); },
  alarm: d => { for (let i = 0; i < 2; i++) tone(d, 'square', 620, 460, 0.01, 0.22, 0.09, i * 0.3); },
  click: d => { tone(d, 'triangle', 980, 760, 0.001, 0.04, 0.14); noise(d, 'highpass', 5000, 4000, 1, 0.001, 0.02, 0.05); },
  select: d => { tone(d, 'triangle', 620, 820, 0.002, 0.06, 0.13); },
  order: d => { tone(d, 'triangle', 520, 520, 0.002, 0.045, 0.14); tone(d, 'triangle', 780, 780, 0.002, 0.07, 0.12, 0.05); },
  attack: d => { tone(d, 'sawtooth', 360, 300, 0.002, 0.07, 0.09); tone(d, 'sawtooth', 300, 220, 0.002, 0.1, 0.09, 0.07); },
  buy: d => { tone(d, 'triangle', 440, 440, 0.002, 0.07, 0.13); tone(d, 'triangle', 660, 660, 0.002, 0.11, 0.13, 0.06); noise(d, 'bandpass', 1800, 2600, 2, 0.01, 0.12, 0.06); },
  deny: d => { tone(d, 'square', 170, 150, 0.004, 0.12, 0.1); },
  execute: d => { tone(d, 'sawtooth', 110, 220, 0.02, 0.5, 0.17); tone(d, 'sine', 55, 40, 0.01, 0.8, 0.6); noise(d, 'bandpass', 400, 3600, 1, 0.22, 0.3, 0.22); },
  win: d => { [262, 330, 392, 523, 659].forEach((f, i) => { tone(d, 'triangle', f, f, 0.02, 1.2, 0.15, i * 0.13); tone(d, 'sawtooth', f / 2, f / 2, 0.02, 1, 0.05, i * 0.13); }); },
  lose: d => { [262, 233, 196, 131].forEach((f, i) => tone(d, 'triangle', f, f * 0.97, 0.03, 1.1, 0.17, i * 0.24)); },
};
/** Plays an effect. pan -1..1, gain 0..1. The same effect can't pile up within a few milliseconds. */
export function sfx(name, pan = 0, gain = 1) {
  if (!ac || ac.state !== 'running' || !FX[name] || vol.sfx <= 0 || gain < 0.03) return;
  const t = ac.currentTime, gap = { flame: 0.16, step: 0.06, tick: 0.05 }[name] || 0.035; if (t - (last[name] || 0) < gap) return; last[name] = t;
  const g = ac.createGain(), p = ac.createStereoPanner ? ac.createStereoPanner() : null; g.gain.value = gain;
  if (p) { p.pan.value = Math.max(-0.8, Math.min(0.8, pan)); g.connect(p); p.connect(sfxBus); } else g.connect(sfxBus);
  FX[name](g); setTimeout(() => { g.disconnect(); p?.disconnect(); }, 3600);
}

// --- score ---
let heat = 0, heatTo = 0; // 0 = planning, 1 = action
export function setHeat(v) { heatTo = v; }
const hz = n => 440 * Math.pow(2, (n - 69) / 12);
// D minor, eight bars; roots and the notes of each pad
const PADS = [[38, [57, 62, 65, 69]], [38, [57, 60, 65, 69]], [34, [58, 62, 65, 70]], [34, [57, 62, 65, 70]], [41, [57, 60, 65, 72]], [36, [55, 60, 64, 67]], [31, [58, 62, 67, 70]], [33, [57, 61, 64, 69]]];
function music() {
  const BPM = 92, st = 60 / BPM / 4; let n = 0, next = ac.currentTime + 0.1;
  const pad = (t, f, d, pk) => { for (const det of [-9, 0, 8]) { const o = ac.createOscillator(), g = ac.createGain(), l = ac.createBiquadFilter(); o.type = 'sawtooth'; o.frequency.value = f; o.detune.value = det; l.type = 'lowpass'; l.Q.value = 0.8; l.frequency.setValueAtTime(260, t); l.frequency.linearRampToValueAtTime(620 + heat * 700, t + d * 0.5); l.frequency.linearRampToValueAtTime(240, t + d); g.gain.setValueAtTime(0, t); g.gain.linearRampToValueAtTime(pk, t + d * 0.35); g.gain.linearRampToValueAtTime(0, t + d * 1.15); o.connect(l); l.connect(g); g.connect(musBus); g.connect(verb); o.start(t); o.stop(t + d * 1.2); } };
  const bass = (t, f, pk) => { const o = ac.createOscillator(), g = ac.createGain(), l = ac.createBiquadFilter(); o.type = 'sawtooth'; o.frequency.value = f; l.type = 'lowpass'; l.Q.value = 5; l.frequency.setValueAtTime(700, t); l.frequency.exponentialRampToValueAtTime(110, t + 0.2); g.gain.setValueAtTime(pk, t); g.gain.exponentialRampToValueAtTime(0.001, t + 0.24); o.connect(l); l.connect(g); g.connect(musBus); o.start(t); o.stop(t + 0.26); };
  const drum = (t, kind, pk) => { const g = ac.createGain(); g.connect(musBus); if (kind === 'k') { const o = ac.createOscillator(); o.frequency.setValueAtTime(130, t); o.frequency.exponentialRampToValueAtTime(38, t + 0.13); g.gain.setValueAtTime(pk, t); g.gain.exponentialRampToValueAtTime(0.001, t + 0.3); o.connect(g); o.start(t); o.stop(t + 0.32); } else { const s = ac.createBufferSource(), f = ac.createBiquadFilter(); s.buffer = noiseBuf; f.type = kind === 's' ? 'bandpass' : 'highpass'; f.frequency.value = kind === 's' ? 1500 : 7500; const d = kind === 's' ? 0.2 : 0.045; g.gain.setValueAtTime(pk, t); g.gain.exponentialRampToValueAtTime(0.001, t + d); s.connect(f); f.connect(g); if (kind === 's') g.connect(verb); s.start(t, Math.random()); s.stop(t + d + 0.02); } };
  setInterval(() => {
    if (ac.state !== 'running') { next = ac.currentTime + 0.1; return; }
    if (next < ac.currentTime - 0.5) next = ac.currentTime + 0.05;
    while (next < ac.currentTime + 0.35) {
      heat += (heatTo - heat) * 0.2;
      const s = n % 16, bar = (n >> 4) % 8, [root, notes] = PADS[bar], t = next;
      if (vol.music > 0) {
        if (s === 0) { notes.forEach(k => pad(t, hz(k), st * 16, 0.016)); pad(t, hz(root), st * 16, 0.045); }
        if (heat > 0.25) { if (s % 2 === 0 && s !== 6) bass(t, hz(root + (s === 14 ? 7 : 0)), 0.2 * heat); if (s % 4 === 0) drum(t, 'k', 0.5 * heat); if (s === 4 || s === 12) drum(t, 's', 0.16 * heat); if (s % 2) drum(t, 'h', 0.035 * heat); }
        else if (s === 0 || s === 10) drum(t, 'k', 0.16);
        if (s % 4 === 2 && (bar % 2 || heat > 0.4)) { const o = ac.createOscillator(), g = ac.createGain(); o.type = 'triangle'; o.frequency.value = hz(notes[(n >> 2) % 4] + 12); g.gain.setValueAtTime(0.028, t); g.gain.exponentialRampToValueAtTime(0.001, t + 0.5); o.connect(g); g.connect(verb); o.start(t); o.stop(t + 0.55); }
      }
      n++; next += st;
    }
  }, 90);
}
