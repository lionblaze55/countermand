// Match flow: the lobby, collecting everyone's orders, handing out turns, and getting people back in sync.
// The host decides when a turn starts; after that every device works out the same turn by itself.
import { Sim, newState } from './sim.js';
import { aiOrders, BONUS } from './ai.js';
import { MAPS, mapById, mapSeats } from './maps.js';
import { VERSION, ACTION } from './data.js';
import { myId } from './net.js';

export const BOTS = ['Vesper', 'Kilo', 'Anvil', 'Marrow', 'Juno', 'Tundra', 'Cinder', 'Ratchet'];
const pickBot = used => BOTS.find(b => !used.includes(b)) || 'Bot';

export class Game {
  /** ui: { lobby(), start(), turn(), status(), over(), chat(name, text, pid), note(text), plan(pid, draft), ping(x, y, pid), closed(why) } */
  constructor(ui, room, name) {
    this.ui = ui; this.room = room; this.name = name; this.host = !room || room.host;
    this.phase = 'lobby'; this.sim = null; this.locals = []; this.me = 0;
    this.lob = null; this.got = {}; this.bundles = {}; this.hashes = {}; this.mem = []; this.off = new Set(); this.sent = null; this.last = {}; this.nag = 0;
    if (room) {
      room.onMessage = (f, m) => { this.last[f] = Date.now(); this.recv(f, m); };
      room.onPeer = (id, joined) => this.peer(id, joined);
      room.onBeat = (f, m) => { this.last[f] = Date.now(); this.beat(f, m); };
      room.beatInfo = () => ({ t: this.sim ? this.sim.s.turn : 0, ph: this.phase, rev: this.lob?.rev || 0 });
      room.onState = () => this.ui.status();
      this.timer = setInterval(() => this.tick(), 1000);
    }
  }
  // --- lobby ---
  makeLobby(mapId, mode = 'duel') {
    this.lob = { map: mapId, timer: this.room ? 120 : 0, len: ACTION, siege: false, rev: 1, mode, slots: [] };
    this.lob.slots[0] = { kind: 'human', id: myId, name: this.name, team: 0, color: 0, ready: true };
    this.resizeLobby(); this.setMode(mode);
  }
  /** The map the lobby is set to: a built-in one, or the host's own. */
  mapDef() { return this.lob.custom || mapById(this.lob.map); }
  resizeLobby() {
    const l = this.lob, n = mapSeats(this.mapDef()), keep = l.slots.filter(s => s && s.kind !== 'closed' && s.kind !== 'open').slice(0, n);
    l.slots = Array.from({ length: n }, (_, i) => keep[i] || { kind: 'open', team: i, color: i });
    this.fixColors();
  }
  fixColors() { const used = new Set(); for (const s of this.lob.slots) { if (s.color === undefined || used.has(s.color)) s.color = [0, 1, 2, 3, 4, 5].find(c => !used.has(c)); used.add(s.color); } }
  bot(i, diff = 'normal') { return { kind: 'ai', name: pickBot(this.lob.slots.map(s => s?.name)), diff, team: i, color: this.lob.slots[i]?.color ?? i, ready: true }; }
  /** Presets for the common ways to play. */
  setMode(mode) {
    const l = this.lob; l.mode = mode;
    const fill = i => { if (l.slots[i].kind === 'open' || l.slots[i].kind === 'closed') { if (this.room && mode !== 'coop') l.slots[i] = { kind: 'open', team: i, color: l.slots[i].color }; else l.slots[i] = this.bot(i); } };
    const foe = this.mapDef().sym === 'h6' ? 3 : 1; // the seat straight across
    if (mode === 'duel') l.slots.forEach((s, i) => { s.team = i; if (i && i !== foe && s.kind !== 'human') l.slots[i] = { kind: 'closed', team: i, color: s.color }; else fill(i); });
    if (mode === 'ffa') l.slots.forEach((s, i) => { fill(i); l.slots[i].team = i; });
    if (mode === 'teams') l.slots.forEach((s, i) => { fill(i); l.slots[i].team = this.side(i); });
    if (mode === 'coop') { // people sit next to each other on one side, bots fill the other
      const people = l.slots.filter(s => s.kind === 'human'), order = l.slots.map((s, i) => i).sort((a, b) => this.side(a) - this.side(b) || a - b);
      const cols = l.slots.map(s => s.color); l.slots = l.slots.map((s, i) => ({ kind: 'open', team: 0, color: i }));
      order.forEach((i, k) => {
        if (people[k]) l.slots[i] = { ...people[k], team: 0 };
        else if (this.side(i) === 1 || (k === order.length - 1)) l.slots[i] = { ...this.bot(i), team: 1 };
        else l.slots[i] = this.room ? { kind: 'open', team: 0, color: cols[i] } : { ...this.bot(i), team: 0 };
      });
      const used = new Set(people.map(q => q.color)); for (const s of l.slots) if (s.kind !== 'human') { s.color = [0, 1, 2, 3, 4, 5].find(c => !used.has(c)); used.add(s.color); }
    }
    this.changed();
  }
  /** Which half of the map a seat is on, so partners start next to each other. */
  side(i) { const m = this.mapDef(); if (m.sym === 'm4') return i === 0 || i === 3 ? 0 : 1; return i < mapSeats(m) / 2 ? 0 : 1; }
  changed() { this.fixColors(); this.lob.rev++; this.room?.send(null, { k: 'lobby', l: this.lob }); this.ui.lobby(); }
  mySlot() { return this.lob.slots.findIndex(s => s.id === myId); }
  canStart() {
    const p = this.lob.slots.filter(s => s.kind === 'human' || s.kind === 'ai');
    if (p.length < 2) return 'Needs at least two players or bots';
    if (new Set(p.map(s => s.team)).size < 2) return 'Everyone is on the same team';
    if (p.some(s => s.kind === 'human' && !s.ready)) return 'Waiting for everyone to be ready';
    return '';
  }
  start(hotseat) {
    const l = this.lob, players = [];
    l.slots.forEach((s, seat) => { if (s.kind === 'human' || s.kind === 'ai') players.push({ name: s.name, kind: s.kind, id: s.id || '', team: s.team, color: s.color, diff: s.diff, seat, bonus: s.kind === 'ai' ? BONUS[s.diff] || 0 : 0 }); });
    this.hotseat = !!hotseat;
    this.begin(newState({ map: l.map, mapData: l.custom || undefined, timer: l.timer, len: l.len || ACTION, siege: !!l.siege, seed: crypto.getRandomValues(new Uint32Array(1))[0] || 1, players }));
    this.room?.send(null, { k: 'sync', s: this.turnState });
  }
  /** Takes over a full state: a new match, a saved one, or a resync. */
  begin(state, quiet) {
    this.sim = new Sim(state); this.turnState = Sim.pack(state);
    const P = state.cfg.players;
    this.locals = P.map((p, i) => i).filter(i => this.hotseat || !this.room && !P.some(p => p.id === myId) ? P[i].kind === 'human' : P[i].id === myId);
    if (!this.locals.length) this.locals = [-1]; // watching only
    this.me = this.locals.find(i => i >= 0 && state.players[i].alive) ?? this.locals[0];
    this.got = {}; this.sent = null; this.mem = P.map(() => ({}));
    if (!quiet) this.ui.start();
    this.plan();
  }
  get team() { return this.me >= 0 ? this.sim.s.players[this.me].team : -1; }
  get out() { return this.me < 0 || !this.sim.s.players.some(p => p.alive && p.team === this.team); }

  // --- turns ---
  plan() {
    this.phase = 'plan'; this.t0 = Date.now(); this.got = {}; this.sent = null;
    const alive = this.locals.filter(i => i >= 0 && this.sim.s.players[i].alive);
    this.queue = alive.slice(); if (alive.length) this.me = alive[0];
    if (!alive.length) { this.phase = 'wait'; if (!this.room) setTimeout(() => this.check(), 500); }
    this.ui.turn(); if (this.host) this.check();
  }
  /** The person at this device is done planning. */
  lock(orders) {
    if (this.phase !== 'plan') return;
    if (this.host) this.got[this.me] = orders; else this.sent = orders;
    this.queue.shift();
    if (this.queue.length) { this.me = this.queue[0]; return this.ui.turn(true); }
    this.phase = 'wait';
    if (this.host) { this.room?.send(null, { k: 'locked', t: this.sim.s.turn, p: Object.keys(this.got).map(Number) }); this.check(); }
    else this.room.send(null, { k: 'orders', t: this.sim.s.turn, o: orders });
    this.ui.status();
  }
  unlock() { // changed my mind, as long as the turn has not started
    if (this.phase !== 'wait' || !this.sim.s.players[this.me]?.alive || this.me < 0) return false;
    if (this.host) delete this.got[this.me]; else { this.sent = null; this.room.send(null, { k: 'unlock', t: this.sim.s.turn }); }
    this.phase = 'plan'; this.queue = [this.me]; this.ui.status(); return true;
  }
  waitingFor() { return this.sim.s.cfg.players.map((p, i) => i).filter(i => this.sim.s.cfg.players[i].kind === 'human' && this.sim.s.players[i].alive && !this.got[i] && !this.off.has(i)); }
  check(force) {
    if (!this.host || !this.sim || (this.phase !== 'plan' && this.phase !== 'wait') || this.sim.s.over !== null) return;
    if (this.waitingFor().length && !force) return;
    if (this.phase === 'plan' && !force) return;
    const b = {}, s = this.sim.s;
    s.cfg.players.forEach((p, i) => {
      if (!s.players[i].alive) return;
      if (this.got[i]) b[i] = this.got[i]; else if (p.kind === 'ai' || this.off.has(i)) b[i] = aiOrders(this.sim, i, p.diff === 'insane' ? 'hard' : p.diff || 'normal', this.mem[i]); else b[i] = {};
    });
    this.bundles[s.turn] = b; delete this.bundles[s.turn - 4];
    this.room?.send(null, { k: 'turn', t: s.turn, b });
    this.run(b);
  }
  run(b) { this.bundle = JSON.parse(JSON.stringify(b)); this.phase = 'run'; this.sim.begin(JSON.parse(JSON.stringify(b))); this.ui.run(); }
  /** The action phase has been played out on this device. */
  finish() {
    this.lastTurn = { s: this.turnState, b: this.bundle };
    if (this.sim.s.over !== null) { this.phase = 'over'; this.ui.over(); return; }
    this.sim.end(); this.turnState = Sim.pack(this.sim.s);
    const t = this.sim.s.turn, h = this.sim.hash();
    if (this.host) { this.hashes[t] = h; delete this.hashes[t - 4]; for (const [id, q] of Object.entries(this.claims || {})) if (q.t === t && q.h !== h) this.resync(id); }
    else this.room.send(null, { k: 'done', t, h });
    this.plan();
    if (this.next && this.next.t === t) { const n = this.next; this.next = null; this.run(n.b); } else this.next = null;
  }
  resync(id) { this.room.send(id, { k: 'sync', s: this.turnState, b: this.phase === 'run' ? this.bundle : null }); }

  // --- messages ---
  recv(f, m) {
    if (this.host) {
      const seat = this.sim ? this.sim.s.cfg.players.findIndex(p => p.id === f) : -1;
      if (m.k === 'hello') return this.hello(f, m);
      if (m.k === 'slot' && this.phase === 'lobby') { const i = this.lob.slots.findIndex(s => s.id === f); if (i < 0) return; const s = this.lob.slots[i]; if (m.team !== undefined) s.team = m.team; if (m.color !== undefined && !this.lob.slots.some(q => q !== s && q.color === m.color && (q.kind === 'human' || q.kind === 'ai'))) { const o = this.lob.slots.find(q => q !== s && q.color === m.color); if (o) o.color = s.color; s.color = m.color; } if (m.ready !== undefined) s.ready = !!m.ready; return this.changed(); }
      if (m.k === 'chat') { this.room.send(null, { k: 'chat', n: this.nameOf(f), x: String(m.x).slice(0, 200), id: f }); return this.ui.chat(this.nameOf(f), String(m.x).slice(0, 200)); }
      if (m.k === 'quit') return this.peer(f, false);
      if (seat < 0) return;
      if (m.k === 'orders' && m.t === this.sim.s.turn && this.phase !== 'run') { this.got[seat] = m.o; this.room.send(null, { k: 'locked', t: m.t, p: Object.keys(this.got).map(Number) }); this.ui.status(); this.check(); }
      if (m.k === 'orders' && m.t === this.sim.s.turn + 1 && this.phase === 'run') (this.early ||= {})[f] = m; // a faster device is already planning
      if (m.k === 'unlock' && this.got[seat] && this.phase !== 'run') { delete this.got[seat]; this.room.send(null, { k: 'locked', t: m.t, p: Object.keys(this.got).map(Number) }); this.ui.status(); }
      if (m.k === 'done') { (this.claims ||= {})[f] = m; if (this.hashes[m.t] !== undefined && this.hashes[m.t] !== m.h) this.resync(f); }
      if (m.k === 'plan' || m.k === 'ping') { this.fwd(f, seat, m); if (this.sim.s.players[seat].team === this.team) m.k === 'plan' ? this.ui.plan(seat, m.d) : this.ui.ping(m.x, m.y, seat); }
      return;
    }
    if (m.k === 'lobby') { if (m.l.v && m.l.v !== VERSION) return; this.lob = m.l; if (this.phase === 'lobby' || this.phase === 'over') { if (this.phase === 'over') { this.phase = 'lobby'; this.sim = null; } this.ui.lobby(); } }
    if (m.k === 'no') { this.ui.closed(m.why); }
    if (m.k === 'sync') { const st = JSON.parse(m.s); if (this.sim && this.sim.s.turn === st.turn && this.phase !== 'lobby' && this.phase !== 'over' && !m.force && this.turnState === m.s) return; const fresh = !this.sim || this.phase === 'lobby' || this.phase === 'over'; this.begin(st, !fresh); if (!fresh) this.ui.resynced(); if (m.b) this.run(m.b); }
    if (m.k === 'turn' && this.sim) { if (m.t === this.sim.s.turn && (this.phase === 'plan' || this.phase === 'wait')) this.run(m.b); else if (m.t === this.sim.s.turn + 1 && this.phase === 'run') this.next = m; }
    if (m.k === 'locked' && this.sim && m.t === this.sim.s.turn) { this.got = Object.fromEntries(m.p.map(p => [p, 1])); this.ui.status(); }
    if (m.k === 'off') { this.off = new Set(m.p); this.ui.status(); if (m.n) this.ui.note(m.n); }
    if (m.k === 'chat') this.ui.chat(m.n, m.x);
    if (m.k === 'plan') this.ui.plan(m.p, m.d);
    if (m.k === 'ping') this.ui.ping(m.x, m.y, m.p);
    if (m.k === 'kick') this.ui.closed('The host removed you from the room.');
  }
  fwd(from, seat, m) { const s = this.sim.s; s.cfg.players.forEach((p, i) => { if (p.kind === 'human' && p.id !== from && p.id !== myId && s.players[i].team === s.players[seat].team) this.room.send(p.id, { ...m, p: seat }); }); }
  share(m) { if (!this.room || !this.sim || this.me < 0) return; if (this.host) this.fwd(myId, this.me, m); else if (this.sim.s.players.some((p, i) => i !== this.me && p.team === this.team && this.sim.s.cfg.players[i].kind === 'human')) this.room.send(null, m); }
  nameOf(id) { return (this.lob?.slots.find(s => s.id === id) || this.sim?.s.cfg.players.find(p => p.id === id))?.name || 'Player'; }
  hello(f, m) {
    if (m.v !== VERSION) return this.room.send(f, { k: 'no', why: 'You and the host have different versions of the game. Update both and try again.' });
    if (this.phase !== 'lobby') {
      const i = this.sim ? this.sim.s.cfg.players.findIndex(p => p.id === f) : -1;
      if (i < 0) return this.room.send(f, { k: 'no', why: 'That match has already started.' });
      if (this.off.delete(i)) this.tellOff(this.nameOf(f) + ' is back');
      return this.resync(f);
    }
    let s = this.lob.slots.find(q => q.id === f);
    if (!s) {
      let i = this.lob.slots.findIndex(q => q.kind === 'open'); if (i < 0) i = this.lob.slots.findIndex(q => q.kind === 'closed'); if (i < 0) { const bots = this.lob.slots.filter(q => q.kind === 'ai').length; if (this.lob.mode !== 'coop' || bots > 1) i = this.lob.slots.findIndex(q => q.kind === 'ai'); } if (i < 0) return this.room.send(f, { k: 'no', why: 'The room is full.' });
      const o = this.lob.slots[i]; this.lob.slots[i] = s = { kind: 'human', id: f, team: this.lob.mode === 'coop' ? 0 : o.team, color: o.color, ready: false }; this.ui.note(`${m.name} joined`);
    }
    s.name = String(m.name || 'Player').slice(0, 16); this.changed();
  }
  peer(id, joined) {
    if (!this.host) { if (!joined && this.room.kind === 'code' && this.phase !== 'over') this.ui.closed('The host left.', !!this.sim); else if (joined) this.greet(); return; }
    if (joined) return;
    if (this.phase === 'lobby') { const i = this.lob.slots.findIndex(s => s.id === id); if (i >= 0) { this.ui.note(this.lob.slots[i].name + ' left'); this.lob.slots[i] = { kind: 'open', team: this.lob.slots[i].team, color: this.lob.slots[i].color }; this.changed(); } return; }
    const i = this.sim?.s.cfg.players.findIndex(p => p.id === id);
    if (i >= 0 && this.phase !== 'over' && !this.off.has(i)) { this.off.add(i); this.tellOff(`${this.nameOf(id)} dropped out. A bot plays for them until they return.`); this.check(); }
  }
  tellOff(n) { this.room.send(null, { k: 'off', p: [...this.off], n }); this.ui.note(n); this.ui.status(); }
  greet() { this.room.send(null, { k: 'hello', name: this.name, v: VERSION }); }
  beat(f, m) { // repairs whatever got lost on the way
    if (!this.host) return;
    if (this.phase === 'lobby') { if (m.ph === 'lobby' && m.rev !== this.lob.rev) this.room.send(f, { k: 'lobby', l: this.lob }); return; }
    if (!this.sim || this.phase === 'over') return;
    const seat = this.sim.s.cfg.players.findIndex(p => p.id === f); if (seat < 0) return;
    if (this.off.delete(seat)) this.tellOff(this.nameOf(f) + ' is back');
    const t = this.sim.s.turn;
    if (m.ph === 'lobby' || m.t < t - 1) return this.resync(f);
    if (m.ph === 'wait' || m.ph === 'plan') { if (this.bundles[m.t]) this.room.send(f, { k: 'turn', t: m.t, b: this.bundles[m.t] }); else if (m.ph === 'wait' && m.t === t && !this.got[seat]) this.room.send(f, { k: 'again' }); }
  }
  tick() {
    if (!this.host) { if (this.phase === 'lobby' && !this.lob) this.greet(); if (this.phase === 'wait' && this.sent && ++this.nag % 5 === 0) this.room.send(null, { k: 'orders', t: this.sim.s.turn, o: this.sent }); if (this.phase !== 'wait') this.nag = 0; this.ui.status(); return; }
    if (this.early && this.phase !== 'run') { const e = this.early; this.early = null; for (const [f, m] of Object.entries(e)) this.recv(f, m); }
    const lim = this.sim?.s.cfg.timer;
    if (lim && (this.phase === 'plan' || this.phase === 'wait') && Date.now() - this.t0 > (lim + 12) * 1000) this.check(true);
    if (this.room.kind === 'lan') for (const [id, at] of Object.entries(this.last)) if (Date.now() - at > 20000) { delete this.last[id]; this.peer(id, false); }
    this.ui.status();
  }
  left() { const lim = this.room && this.sim?.s.cfg.timer; return lim ? Math.max(0, Math.ceil(lim - (Date.now() - this.t0) / 1000)) : null; }
  say(x) { if (!this.room || !x) return; if (this.host) { this.room.send(null, { k: 'chat', n: this.name, x }); this.ui.chat(this.name, x); } else this.room.send(null, { k: 'chat', x }); }
  /** Host is gone: carry on alone, with bots in the empty seats. */
  goSolo() {
    const st = JSON.parse(this.turnState); st.cfg.players.forEach(p => { if (p.id !== myId) { p.kind = 'ai'; p.diff = p.diff || 'normal'; } }); st.cfg.timer = 0;
    this.close(true); this.room = null; this.host = true; this.off = new Set(); this.begin(st);
  }
  backToLobby() { this.phase = 'lobby'; this.sim = null; this.off = new Set(); this.bundles = {}; this.hashes = {}; this.claims = {}; for (const s of this.lob.slots) if (s.kind === 'human' && s.id !== myId) s.ready = false; this.changed(); }
  close(keep) { clearInterval(this.timer); if (this.room) { if (!this.host) this.room.send(null, { k: 'quit' }); const r = this.room; setTimeout(() => r.close(), 150); r.onMessage = r.onPeer = r.onState = null; } if (!keep) this.phase = 'closed'; }
}
export { MAPS };
