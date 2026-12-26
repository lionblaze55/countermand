// Multiplayer plumbing. A room has one host; everyone else only talks to the host. Two ways to get there:
//   - room codes: small encrypted messages passed on by public MQTT relays, so no server of our own and no port
//     forwarding. A turn is a few kilobytes, so a relay is plenty.
//   - local network: the host's app opens a WebSocket on its own machine and announces itself on the network.
// Both give the same interface: send(to, message), onMessage(from, message), onPeer(id, joined), close().

const RELAYS = ['wss://broker.emqx.io:8084/mqtt', 'wss://broker.hivemq.com:8884/mqtt', 'wss://test.mosquitto.org:8081/mqtt', 'wss://mqtt.eclipseprojects.io/mqtt'];
export const LAN_PORT = 47800;
const ALPH = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789'; // no look-alikes
export const makeCode = () => Array.from(crypto.getRandomValues(new Uint8Array(6)), v => ALPH[v % ALPH.length]).join('');
export const cleanCode = s => s.toUpperCase().replace(/[^A-Z0-9]/g, '').slice(0, 6);
export const relays = () => { try { const l = localStorage.getItem('cm_relays'); if (l) return l.split(/[\s,]+/).filter(Boolean); } catch { /* storage may be off */ } return RELAYS; };

/** This player's id. Kept for the session so a dropped or reloaded player gets their seat back. */
export const myId = (() => {
  let v; try { v = sessionStorage.getItem('cm_id'); } catch { /* ignore */ }
  if (!v) { v = Array.from(crypto.getRandomValues(new Uint8Array(6)), b => b.toString(16).padStart(2, '0')).join(''); try { sessionStorage.setItem('cm_id', v); } catch { /* ignore */ } }
  return v;
})();

const enc = new TextEncoder(), dec = new TextDecoder();
/** Just enough MQTT 3.1.1 over WebSocket: connect, subscribe, publish, ping. */
class Mqtt {
  constructor(url, topic, onMsg, onState) { Object.assign(this, { url, topic, onMsg, onState, up: false, tries: 0, closed: false }); this.open(); }
  open() {
    if (this.closed) return;
    let ws; try { ws = new WebSocket(this.url, 'mqtt'); } catch { return this.retry(); }
    this.ws = ws; ws.binaryType = 'arraybuffer'; this.buf = new Uint8Array(0);
    const guard = setTimeout(() => { if (!this.up) ws.close(); }, 9000);
    ws.onopen = () => { const id = this.str('cm' + myId + Math.random().toString(36).slice(2, 8)); this.pkt(0x10, [...this.str('MQTT'), 4, 2, 0, 40, ...id]); };
    ws.onmessage = e => { const a = new Uint8Array(e.data), b = new Uint8Array(this.buf.length + a.length); b.set(this.buf); b.set(a, this.buf.length); this.buf = b; this.read(); };
    ws.onclose = () => { clearTimeout(guard); clearInterval(this.ping); if (this.up) { this.up = false; this.onState(); } this.retry(); };
    ws.onerror = () => {};
  }
  retry() { if (!this.closed) setTimeout(() => this.open(), Math.min(15000, 1000 * 2 ** this.tries++)); }
  str(s) { const b = enc.encode(s); return [b.length >> 8, b.length & 255, ...b]; }
  pkt(type, body) {
    if (this.ws?.readyState !== 1) return;
    const len = []; let n = body.length; do { let b = n % 128; n = Math.floor(n / 128); if (n) b |= 128; len.push(b); } while (n);
    const o = new Uint8Array(1 + len.length + body.length); o[0] = type; o.set(len, 1); o.set(body, 1 + len.length); this.ws.send(o);
  }
  read() {
    for (;;) {
      const b = this.buf; if (b.length < 2) return;
      let n = 0, m = 1, i = 1, c; do { if (i >= b.length) return; c = b[i++]; n += (c & 127) * m; m *= 128; } while (c & 128);
      if (b.length < i + n) return;
      const type = b[0] >> 4, d = b.subarray(i, i + n); this.buf = b.slice(i + n);
      if (type === 2) { if (d[1] !== 0) return this.ws.close(); this.pkt(0x82, [0, 1, ...this.str(this.topic), 0]); }
      else if (type === 9) { this.up = true; this.tries = 0; this.ping = setInterval(() => this.pkt(0xc0, []), 25000); this.onState(); }
      else if (type === 3) { const tl = d[0] << 8 | d[1]; this.onMsg(d.slice(2 + tl + ((b[0] >> 1) & 3 ? 2 : 0))); }
    }
  }
  publish(topic, bytes) { const t = this.str(topic), o = new Uint8Array(t.length + bytes.length); o.set(t); o.set(bytes, t.length); this.pkt(0x30, o); }
  close() { this.closed = true; clearInterval(this.ping); if (this.ws) { this.pkt(0xe0, []); this.ws.close(); } }
}

/** A room reached by code. All relays are used at once; whichever copy of a message lands first counts. */
export class CodeRoom {
  constructor(code, host) { this.code = code; this.host = host; this.seq = 0; this.seen = new Set(); this.parts = new Map(); this.peers = new Map(); this.kind = 'code'; this.state = 'connecting'; }
  async open() {
    if (!crypto.subtle) throw new Error('Room codes need the app or a secure page. Use the local network here instead.');
    const h = new Uint8Array(await crypto.subtle.digest('SHA-256', enc.encode('countermand-room-' + this.code)));
    const hex = Array.from(h.slice(0, 10), b => b.toString(16).padStart(2, '0')).join('');
    this.key = await crypto.subtle.importKey('raw', await crypto.subtle.digest('SHA-256', enc.encode('countermand-key-' + this.code)), 'AES-GCM', false, ['encrypt', 'decrypt']);
    this.inT = `cmand1/${hex}/${this.host ? 'h' : 'g'}`; this.outT = `cmand1/${hex}/${this.host ? 'g' : 'h'}`;
    this.cl = relays().map(u => new Mqtt(u, this.inT, d => this.take(d), () => this.status()));
    this.beat = setInterval(() => this.sweep(), 3000);
    await new Promise((ok, no) => { const t = setTimeout(() => no(new Error('No relay server answered. Check the internet connection.')), 14000); this.ready = () => { clearTimeout(t); ok(); }; if (this.cl.some(c => c.up)) this.ready(); });
  }
  status() { const n = this.cl ? this.cl.filter(c => c.up).length : 0; this.state = n ? 'online' : 'reconnecting'; if (n && this.ready) { this.ready(); this.ready = null; } this.onState?.(this.state, n); }
  async send(to, msg) {
    const text = JSON.stringify(msg), id = myId + '.' + (++this.seq) + '.' + Date.now().toString(36), N = 7000, n = Math.max(1, Math.ceil(text.length / N));
    for (let i = 0; i < n; i++) {
      const iv = crypto.getRandomValues(new Uint8Array(12)), body = enc.encode(JSON.stringify({ f: myId, to: to || 0, id, i, n, d: text.slice(i * N, (i + 1) * N) }));
      const c = new Uint8Array(await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, this.key, body)), o = new Uint8Array(12 + c.length); o.set(iv); o.set(c, 12);
      for (const m of this.cl) if (m.up) m.publish(this.outT, o);
    }
  }
  async take(d) {
    let m; try { m = JSON.parse(dec.decode(await crypto.subtle.decrypt({ name: 'AES-GCM', iv: d.slice(0, 12) }, this.key, d.slice(12)))); } catch { return; }
    if (m.f === myId || (m.to && m.to !== myId) || this.seen.has(m.id + '/' + m.i)) return;
    this.seen.add(m.id + '/' + m.i); if (this.seen.size > 4000) this.seen = new Set([...this.seen].slice(2000));
    let p = this.parts.get(m.id); if (!p) this.parts.set(m.id, p = { n: m.n, got: 0, d: [] }); p.d[m.i] = m.d;
    if (++p.got < p.n) return; this.parts.delete(m.id);
    let msg; try { msg = JSON.parse(p.d.join('')); } catch { return; }
    if (!this.peers.has(m.f)) { this.peers.set(m.f, 0); this.onPeer?.(m.f, true); }
    this.peers.set(m.f, Date.now());
    if (msg.k === 'bye') { this.peers.delete(m.f); return this.onPeer?.(m.f, false); }
    if (msg.k !== 'beat') this.onMessage?.(m.f, msg); else this.onBeat?.(m.f, msg);
  }
  sweep() { const t = Date.now(); for (const [id, at] of this.peers) if (t - at > 22000) { this.peers.delete(id); this.onPeer?.(id, false); } this.send(null, { k: 'beat', ...(this.beatInfo?.() || {}) }); }
  close() { this.send(null, { k: 'bye' }); clearInterval(this.beat); setTimeout(() => this.cl?.forEach(c => c.close()), 400); this.onMessage = this.onPeer = this.onState = null; }
}

// The Android app and the Linux app both provide window.CMNative with the same few functions, and call
// window.__cm(event, a, b) when something happens on the network.
export const native = () => window.CMNative || null;
const nat = { onlan: null, room: null };
window.__cm = (ev, a, b) => {
  const r = nat.room;
  if (ev === 'lan') return nat.onlan?.(JSON.parse(a), b);
  if (!r) return;
  if (ev === 'open') r.conns.set(a, null);
  else if (ev === 'text') r.take(a, b);
  else if (ev === 'close') r.gone(a);
  else if (ev === 'hosting') r.ready?.(JSON.parse(a));
  else if (ev === 'error') r.fail?.(new Error(a));
};
window.CMNative?.listen?.((ev, a, b) => window.__cm(ev, a, b)); // the Linux app sends events this way
export function scanLan(cb) { nat.onlan = cb; native()?.scan(!!cb); }

/** Host side on the local network: the app itself listens, players connect straight to it. */
export class LanHost {
  constructor() { this.host = true; this.kind = 'lan'; this.conns = new Map(); this.state = 'online'; this.peers = new Map(); }
  open(name) { nat.room = this; return new Promise((ok, no) => { this.ready = i => { this.info = i; ok(); }; this.fail = no; native().host(LAN_PORT, name); setTimeout(() => no(new Error('Could not open the network port.')), 5000); }); }
  announce(o) { native().announce(JSON.stringify(o)); }
  take(c, text) {
    let m; try { m = JSON.parse(text); } catch { return; }
    if (m.k === 'id') { for (const [k, v] of this.conns) if (v === m.id && k !== c) { this.conns.delete(k); native().drop(k); } this.conns.set(c, m.id); this.peers.set(m.id, c); return this.onPeer?.(m.id, true); }
    const id = this.conns.get(c); if (!id) return;
    if (m.k === 'beat') return this.onBeat?.(id, m); this.onMessage?.(id, m);
  }
  gone(c) { const id = this.conns.get(c); this.conns.delete(c); if (id && this.peers.get(id) === c) { this.peers.delete(id); this.onPeer?.(id, false); } }
  send(to, msg) { const t = JSON.stringify(msg); for (const [c, id] of this.conns) if (id && (!to || id === to)) native().send(c, t); }
  close() { native().stopHost(); nat.room = null; this.onMessage = this.onPeer = null; }
}
/** Guest side on the local network. Works from any browser, too. */
export class LanGuest {
  constructor(addr) { this.host = false; this.kind = 'lan'; this.addr = addr; this.state = 'connecting'; }
  async open() {
    await window.CMNative?.direct?.(true);
    const url = `ws://${this.addr.includes(':') ? this.addr : this.addr + ':' + LAN_PORT}/play`;
    return new Promise((ok, no) => {
      let first = true;
      const go = () => {
        if (this.closed) return; let ws; try { ws = new WebSocket(url); } catch (e) { return no(e); } this.ws = ws;
        ws.onopen = () => { ws.send(JSON.stringify({ k: 'id', id: myId })); this.state = 'online'; this.onState?.('online', 1); if (first) { first = false; ok(); } else this.onPeer?.('host', true); };
        ws.onmessage = e => { let m; try { m = JSON.parse(e.data); } catch { return; } this.onMessage?.('host', m); };
        ws.onclose = () => { if (this.closed) return; if (first) { first = false; this.closed = true; return no(new Error('Nobody answered at ' + this.addr)); } this.state = 'reconnecting'; this.onState?.('reconnecting', 0); setTimeout(go, 1500); };
      };
      go(); this.beat = setInterval(() => this.send(null, { k: 'beat', ...(this.beatInfo?.() || {}) }), 3000);
    });
  }
  send(to, msg) { if (this.ws?.readyState === 1) this.ws.send(JSON.stringify(msg)); }
  close() { this.closed = true; clearInterval(this.beat); this.ws?.close(); window.CMNative?.direct?.(false); this.onMessage = this.onPeer = this.onState = null; }
}
