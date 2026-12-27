package io.github.lionblaze55.countermand.core.net

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.*

/** One base in the lobby. [kind]: "open" (waiting for a player), "human", "ai" or "closed" (left empty). [ready]: that player has said they are ready to start. */
class Slot(var kind: String, var id: String = "", var name: String = "", var team: Int = 0, var level: String = "normal", var ready: Boolean = false)

/**
 * A multiplayer battle from one player's side: the lobby, then the turns.
 *
 * Only orders travel. Every device runs the same rules on the same orders, so they all see the same battle. The
 * host collects everyone's orders for a turn, adds the bots', and sends the lot back out; then every device plays
 * the turn and reports a checksum, which the host compares with its own.
 *
 * A player whose connection drops is waited for, for [grace]; after that a bot plays for them until they are back.
 * Coming back works by replaying: the host keeps every turn's orders, and a player who rejoins is sent the lot and
 * works the battle out again from the start, which takes a moment and lands on exactly the same state. The host
 * can come back the same way from what [snapshot] gave it to keep.
 */
class Session(val room: Room, val myId: String, val name: String) {
    val host get() = room.host
    /** "lobby", "play" or "closed". */
    var phase = "lobby"; private set
    var map = "fords"; private set
    var rules = Rules(); private set
    val slots = ArrayList<Slot>()
    /** The last thing worth telling the player: someone left, the room is full, the devices disagree. */
    var note = ""; private set
    /** This player's number in the battle, or -1 before it starts. */
    var me = -1; private set
    /** This player's orders for the turn are in. */
    var locked = false; private set

    // --- set by the game ---
    var onStart: (Cfg, Int) -> Unit = { _, _ -> }
    var onTurn: (Map<Int, Orders>) -> Unit = {}
    /** Back in a battle that is under way: its settings, this player's number, and every turn played so far, to be worked out again. */
    var onResume: (Cfg, Int, List<Map<Int, Orders>>) -> Unit = { _, _, _ -> }
    /** How long the host waits for a player who dropped out before a bot takes their place, in milliseconds. */
    var grace = 30_000L
    /** With a planning timer: how long past the time the host still waits for a device's own plan before going on without it, in milliseconds. */
    var slack = 8_000L
    /** A rejoin was turned down: the battle is over, or was never this player's. */
    var refused = false; private set
    /** Host only: a bot's orders for a player, whether they are still in the battle, and the turn being planned. */
    var botOrders: (Int) -> Orders = { Orders() }
    var alive: (Int) -> Boolean = { true }
    var turn: () -> Int = { 0 }

    private var cfg: Cfg? = null; private var ids = listOf<String>()
    /** Orders that have come in, by player, each with the turn it is for: a quick player's can arrive while the host is still playing out the turn before. */
    private val got = HashMap<Int, Pair<Int, Orders>>(); private val off = HashSet<Int>(); private val hashes = HashMap<Int, Long>(); private val claims = HashMap<String, Pair<Int, Long>>()
    private val gone = HashMap<Int, Long>()             // players whose connection dropped, and when: still waited for
    private val history = ArrayList<JsonObject>()       // every turn's orders, for players who come back
    private var planFrom = 0L                           // when planning for this turn began, for the planning timer
    private var onlineAt = 0L; private val unanswered = if (room.kind == "code") "Nobody has answered yet. Check the code with the host." else "The host has not answered yet."
    private var lockedSeats = setOf<Int>(); private var busy = false; private var greeted = false; private var lastHello = 0L

    init {
        room.onMessage = ::recv; room.onPeer = ::peer
        if (host) { resize(); slots[0] = Slot("human", myId, name, 0, ready = true) }
    }

    /** Hands out what has come in. Call it every frame from the game's thread. */
    fun pump() {
        room.pump()
        val now = System.currentTimeMillis()
        if (!host && phase == "lobby" && !greeted && room.state == "online" && now - lastHello > 2000) { lastHello = now; room.send(null, buildJsonObject { put("k", "hello"); put("n", name) }) }
        if (!host && room.state == "failed" && phase != "closed") { note = room.error; phase = "closed" }
        // the planning timer: each device sends its plan when the time is up. A device that does not (asleep, stuck) is not waited for much longer
        if (host && phase == "play" && !busy && rules.plan > 0 && now - planFrom > rules.plan * 1000L + slack) { for (i in humans()) if (got[i]?.first != turn()) got[i] = turn() to Orders(); check() }
        if (host && phase == "play") for ((seat, at) in gone.toList()) if (now - at > grace) { gone.remove(seat); off.add(seat); say("${cfg!!.players[seat].name} did not come back. A bot plays on for them."); check() }
        // a wrong code connects fine and then hears nothing: say so rather than wait in silence
        if (!host && phase == "lobby" && room.state == "online") { if (onlineAt == 0L) onlineAt = now; if (slots.isEmpty() && now - onlineAt > 10_000 && note == "") note = unanswered } else if (room.state != "online") onlineAt = 0L
        if (slots.isNotEmpty() && note == unanswered) note = ""
    }

    // --- the lobby (host) ---
    private fun resize() {
        val n = Data.map(map).starts.size; val keep = slots.filter { it.kind == "human" || it.kind == "ai" }.take(n)
        slots.clear(); for (i in 0 until n) slots.add(keep.getOrNull(i) ?: Slot("open", team = i))
        val taken = HashSet<Int>(); for ((i, s) in slots.withIndex()) if (s.kind == "open") s.team = i
    }
    private fun mapText(): String? { if (map in Data.MAPS) return null; val m = Data.map(map); return MapText.write(m.name, m.theme, MapText.format(m)) }
    private fun lobbyMsg() = buildJsonObject { put("k", "lobby"); put("map", map); mapText()?.let { put("mt", it) }; put("rules", Wire.rules(rules))
        put("slots", JsonArray(slots.map { s -> buildJsonObject { put("k", s.kind); put("id", s.id); put("n", s.name); put("t", s.team); put("l", s.level); put("r", if (s.ready) 1 else 0) } })) }
    private fun changed() { if (host && phase == "lobby") room.send(null, lobbyMsg()) }
    /** The settings changed under the players who had said they were ready: they get to look again. */
    private fun unready() { for (s in slots) if (s.kind == "human" && s.id != myId) s.ready = false }
    fun setMap(id: String) { if (!host || phase != "lobby" || id == map) return; map = id; resize(); unready(); changed() }
    fun setRules(r: Rules) { if (!host || phase != "lobby" || r == rules) return; rules = r; unready(); changed() }
    /** A guest says whether they are ready for the host to start. */
    fun ready(on: Boolean) { if (host || phase != "lobby") return; slots.firstOrNull { it.id == myId }?.ready = on; room.send(null, buildJsonObject { put("k", "ready"); put("r", if (on) 1 else 0) }) }
    /** Changes what an empty base is: open for a player, a bot of each level in turn, or closed. */
    fun cycle(i: Int) { val s = slots.getOrNull(i) ?: return; if (!host || phase != "lobby" || s.kind == "human") return
        val order = listOf("open" to "", "ai" to "easy", "ai" to "normal", "ai" to "hard", "closed" to ""); val at = order.indexOfFirst { it.first == s.kind && (s.kind != "ai" || it.second == s.level) }
        val (k, l) = order[(at + 1) % order.size]; s.kind = k; s.level = l.ifEmpty { "normal" }; s.name = if (k == "ai") "Bot ${i + 1}" else ""; s.id = ""; unready(); changed() }
    /** Moves a base to the next team. Bases with the same team number fight together. */
    fun team(i: Int) { val s = slots.getOrNull(i) ?: return; if (!host || phase != "lobby") return; s.team = (s.team + 1) % slots.size; unready(); changed() }
    /** Every base for itself, or the bases split into two teams. */
    fun teams(two: Boolean) { if (!host || phase != "lobby") return; slots.forEachIndexed { i, s -> s.team = if (two) (if (i < (slots.size + 1) / 2) 0 else 1) else i }; unready(); changed() }
    /** Why the battle cannot start yet, or "". */
    fun canStart(): String { val p = slots.filter { it.kind == "human" || it.kind == "ai" }
        val late = p.filter { it.kind == "human" && !it.ready }.map { it.name }
        return if (p.size < 2) "Needs at least two players or bots" else if (p.map { it.team }.distinct().size < 2) "Everyone is on the same team" else if (late.isNotEmpty()) "Waiting for ${late.joinToString(", ")} to be ready" else "" }
    fun start() {
        if (!host || phase != "lobby" || canStart() != "") return
        val players = ArrayList<PlayerCfg>(); val who = ArrayList<String>()
        slots.forEachIndexed { seat, s -> if (s.kind == "human" || s.kind == "ai") { val ai = s.kind == "ai"
            players.add(PlayerCfg(s.name, if (ai) "ai" else "human", s.team, seat, seat, if (ai) Bot.BONUS[s.level] ?: 0.0 else 0.0, if (ai) s.level else null)); who.add(s.id) } }
        val c = Cfg(map, System.nanoTime(), null, false, players, rules); cfg = c; ids = who; me = who.indexOf(myId); phase = "play"; got.clear(); off.clear(); busy = false; locked = false; planFrom = System.currentTimeMillis()
        room.send(null, buildJsonObject { put("k", "start"); put("cfg", Wire.cfg(c)); put("ids", JsonArray(who.map { JsonPrimitive(it) })); mapText()?.let { put("mt", it) } })
        onStart(c, me)
    }

    // --- the turns ---
    private fun humans() = cfg!!.players.indices.filter { cfg!!.players[it].kind == "human" && alive(it) && it !in off }
    /** Whose orders the turn is still waiting for. */
    fun waiting(): List<String> { val c = cfg ?: return emptyList(); if (phase != "play") return emptyList(); val inn = if (host) got.filter { it.value.first == turn() }.keys else lockedSeats
        return c.players.indices.filter { c.players[it].kind == "human" && alive(it) && it !in off && it !in inn }.map { c.players[it].name } }
    /** This player is done planning. */
    fun lock(o: Orders) {
        if (phase != "play" || locked || me < 0) return
        locked = true
        if (host) { got[me] = turn() to o; tellLocked(); check() } else room.send(null, buildJsonObject { put("k", "orders"); put("t", turn()); put("o", Wire.orders(o)) })
    }
    private fun say(text: String) { note = text; room.send(null, buildJsonObject { put("k", "note"); put("x", text) }) }
    private fun bundle(b: JsonObject) = b.entries.associate { (i, o) -> i.toInt() to Wire.orders(o.jsonObject) }
    private fun resumeMsg() = buildJsonObject { put("k", "resume"); put("cfg", Wire.cfg(cfg!!)); put("ids", JsonArray(ids.map { JsonPrimitive(it) })); mapText()?.let { put("mt", it) }; put("turns", JsonArray(history)) }
    /** Host only: everything needed to pick this battle up again after the game was closed. Null when there is no battle under way. */
    fun snapshot(): JsonObject? = if (host && phase == "play" && cfg != null) resumeMsg() else null
    /** Host only: picks a battle up again from what [snapshot] gave. The other players are waited for like anyone whose connection dropped. */
    fun restore(j: JsonObject) {
        if (!host) return
        val c = Wire.cfg(j["cfg"]!!.jsonObject); Data.map(c.map); cfg = c; map = c.map; rules = c.rules; ids = j["ids"]!!.jsonArray.map { it.jsonPrimitive.content }; me = ids.indexOf(myId)
        history.clear(); history.addAll(j["turns"]!!.jsonArray.map { it.jsonObject }); phase = "play"; got.clear(); off.clear(); gone.clear(); busy = false; locked = false; planFrom = System.currentTimeMillis()
        val now = System.currentTimeMillis(); for (i in c.players.indices) if (c.players[i].kind == "human" && i != me) gone[i] = now
        onResume(c, me, history.map(::bundle))
    }
    private fun tellLocked() = room.send(null, buildJsonObject { put("k", "locked"); put("p", JsonArray(got.filter { it.value.first >= turn() }.keys.map { JsonPrimitive(it) })) })
    private fun check() {
        val c = cfg ?: return; if (!host || phase != "play" || busy || humans().any { got[it]?.first != turn() }) return
        val b = HashMap<Int, Orders>()
        for (i in c.players.indices) if (alive(i)) b[i] = got[i]?.takeIf { it.first == turn() }?.second ?: if (c.players[i].kind == "ai" || i in off) botOrders(i) else Orders()
        got.clear(); busy = true
        val sent = buildJsonObject { for ((i, o) in b) put(i.toString(), Wire.orders(o)) }; history.add(sent)
        room.send(null, buildJsonObject { put("k", "turn"); put("t", turn()); put("b", sent) })
        onTurn(b)
    }
    /** The turn has been played out on this device. [t] is the turn that now begins and [hash] the battle's checksum. [over]: the battle has ended. */
    fun turnEnded(t: Int, hash: Long, over: Boolean = false) {
        locked = false; lockedSeats = emptySet(); busy = false; planFrom = System.currentTimeMillis()
        if (!host) { room.send(null, buildJsonObject { put("k", "done"); put("t", t); put("h", hash) }); return }
        hashes[t] = hash; hashes.remove(t - 8)
        for ((id, c) in claims) compare(id, c.first, c.second)
        if (!over) check()
    }
    private fun compare(id: String, t: Int, h: Long) { val mine = hashes[t] ?: return; if (mine == h) return
        val who = cfg?.players?.getOrNull(ids.indexOf(id))?.name ?: "A player"; note = "$who is out of step: the battle differs between devices."
        room.send(null, buildJsonObject { put("k", "note"); put("x", note) }) }

    private fun peer(id: String, joined: Boolean) {
        if (joined) return
        if (!host) { if (phase != "closed") { note = "The host left the battle."; phase = "closed" }; return }
        if (phase == "lobby") { slots.firstOrNull { it.id == id }?.let { it.kind = "open"; it.id = ""; it.name = ""; it.ready = false }; changed() }
        else { val seat = ids.indexOf(id); if (seat >= 0 && seat !in off && seat !in gone && alive(seat)) { gone[seat] = System.currentTimeMillis()
            say("${cfg!!.players[seat].name} lost the connection. A bot takes over if they are not back in ${grace / 1000} seconds.") } }
    }
    /** A player said they are leaving: no point waiting for them. */
    private fun left(id: String) {
        if (phase == "lobby") { peer(id, false); return }
        val seat = ids.indexOf(id); if (seat < 0) return; gone.remove(seat); if (off.add(seat) && alive(seat)) { say("${cfg!!.players[seat].name} left. A bot plays on for them."); check() }
    }

    private fun recv(f: String, m: JsonObject) { runCatching { take(f, m) } }   // a message that makes no sense is dropped
    private fun take(f: String, m: JsonObject) {
        val k = (m["k"] as? JsonPrimitive)?.content ?: return
        if (host) when (k) {
            "hello" -> {
                val known = slots.firstOrNull { it.id == f }
                if (phase != "lobby") { // someone who was in this battle is back: send them everything, and the bot steps aside
                    val seat = ids.indexOf(f); if (seat < 0 || phase != "play") { room.send(f, buildJsonObject { put("k", "full"); put("x", "That battle has already started.") }); return }
                    val back = seat in off || seat in gone; off.remove(seat); gone.remove(seat); room.send(f, resumeMsg()); if (back) say("${cfg!!.players[seat].name} is back."); return }
                val s = known ?: slots.firstOrNull { it.kind == "open" } ?: run { room.send(f, buildJsonObject { put("k", "full"); put("x", "That room is full.") }); return }
                s.kind = "human"; s.id = f; s.name = (m["n"] as? JsonPrimitive)?.content?.take(16)?.ifBlank { null } ?: "Player"; changed()
            }
            "orders" -> { val seat = ids.indexOf(f); val t = m["t"]!!.jsonPrimitive.int; if (seat < 0 || phase != "play" || t != turn() + (if (busy) 1 else 0)) return; got[seat] = t to Wire.orders(m["o"]!!.jsonObject); tellLocked(); check() }
            "done" -> { val t = m["t"]!!.jsonPrimitive.int; val h = m["h"]!!.jsonPrimitive.long; claims[f] = t to h; compare(f, t, h) }
            "ready" -> { if (phase != "lobby") return; slots.firstOrNull { it.id == f }?.let { it.ready = m["r"]!!.jsonPrimitive.int != 0; changed() } }
            "leave" -> left(f)
        } else when (k) {
            "lobby" -> { if (phase != "lobby") return; useMap(m); rules = Wire.rules(m["rules"]!!.jsonObject)
                slots.clear(); for (e in m["slots"]!!.jsonArray.take(6)) { val s = e.jsonObject; slots.add(Slot(s["k"]!!.jsonPrimitive.content, s["id"]!!.jsonPrimitive.content, s["n"]!!.jsonPrimitive.content.take(16), s["t"]!!.jsonPrimitive.int, s["l"]!!.jsonPrimitive.content, (s["r"] as? JsonPrimitive)?.int == 1)) }
                greeted = slots.any { it.id == myId } }   // a lobby without this player in it is not an answer to their hello: keep asking
            "full" -> { note = (m["x"] as? JsonPrimitive)?.content ?: "That room is full."; refused = true; phase = "closed" }
            "resume" -> { if (phase != "lobby") return; useMap(m); val c = Wire.cfg(m["cfg"]!!.jsonObject, map); ids = m["ids"]!!.jsonArray.map { it.jsonPrimitive.content }; cfg = c; me = ids.indexOf(myId); rules = c.rules
                phase = "play"; locked = false; greeted = true; note = ""; onResume(c, me, m["turns"]!!.jsonArray.map { bundle(it.jsonObject) }) }
            "start" -> { useMap(m); val c = Wire.cfg(m["cfg"]!!.jsonObject, map); ids = m["ids"]!!.jsonArray.map { it.jsonPrimitive.content }; cfg = c; me = ids.indexOf(myId); rules = c.rules; phase = "play"; locked = false; onStart(c, me) }
            "turn" -> { if (phase != "play") return; val t = m["t"]!!.jsonPrimitive.int; if (t < turn()) return   // a turn this device already has, from before it rejoined
                if (t != turn()) { note = "This device is out of step with the host."; return }
                onTurn(bundle(m["b"]!!.jsonObject)) }
            "locked" -> lockedSeats = m["p"]!!.jsonArray.map { it.jsonPrimitive.int }.toSet()
            "note" -> note = (m["x"] as? JsonPrimitive)?.content?.take(120) ?: ""
        }
    }
    /** A map the host made comes along as text; everything else is known by its id. */
    private fun useMap(m: JsonObject) { val text = (m["mt"] as? JsonPrimitive)?.content
        map = if (text != null) { val own = MapText.read("u_net", text) ?: error("bad map"); Data.register(own); own.id } else (m["map"] ?: m["cfg"]!!.jsonObject["map"])!!.jsonPrimitive.content.also { check(it in Data.MAPS) } }

    fun close() { if (phase == "closed" && !host) { room.close(); return }; if (!host) room.send(null, buildJsonObject { put("k", "leave") }); phase = "closed"; room.close() }
}
