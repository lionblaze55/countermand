package io.github.lionblaze55.countermand.core.net

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Side
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.serialization.json.*

/**
 * One base in the lobby. [kind]: "open" (waiting for a player), "human", "ai" or "closed" (left
 * empty). [ready]: that player has said they are ready to start.
 */
class Slot(
    var kind: String,
    var id: String = "",
    var name: String = "",
    var team: Int = 0,
    var level: String = "normal",
    var ready: Boolean = false,
    var color: Int = 0,
) {
    val taken
        get() = kind == "human" || kind == "ai"
}

/**
 * A multiplayer battle from one player's side: the lobby, then the turns.
 *
 * Only orders travel. Every device runs the same rules on the same orders, so they all see the same
 * battle. The host collects everyone's orders for a turn, adds the bots', and sends the lot back
 * out; then every device plays the turn and reports a checksum, which the host compares with its
 * own.
 *
 * A player whose connection drops is waited for, for [grace]; after that a bot plays for them until
 * they are back. Coming back works by replaying: the host keeps every turn's orders, and a player
 * who rejoins is sent the lot and works the battle out again from the start, which takes a moment
 * and lands on exactly the same state.
 *
 * Every device keeps those orders, not only the host's, so a battle everyone has left does not
 * depend on any one of them: whoever goes back to it first opens it with [restore] and the others
 * find them there. Should one of the others have played further than the one who opened it, the
 * longer battle is the one that counts.
 */
class Session(val room: Room, val myId: String, val name: String, private val back: Back? = null) {
    /**
     * What a guest going back to a battle has of it: which battle it is, and every turn it knows
     * of.
     */
    class Back(val seed: Long, val turns: List<JsonObject>)

    val host
        get() = room.host

    /** "lobby", "play" or "closed". */
    var phase = "lobby"
        private set

    /** Who has the room, for telling them apart in the list of players. */
    var hostId = if (host) myId else ""
        private set

    var map = "fords"
        private set

    var rules = Rules()
        private set

    /** The rules from before a scenario brought its own, to go back to on another map. */
    var plain: Rules? = null

    val slots = ArrayList<Slot>()
    /**
     * The last thing worth telling the player: someone left, the room is full, the devices
     * disagree.
     */
    var note = ""
        private set

    /** This player's number in the battle, or -1 before it starts. */
    var me = -1
        private set

    /** This player's orders for the turn are in. */
    var locked = false
        private set

    private companion object {
        val TALK = setOf("plan", "ping", "chat")
    }

    // --- set by the game ---
    var onStart: (Cfg, Int) -> Unit = { _, _ -> }
    var onTurn: (Map<Int, Orders>) -> Unit = {}
    /**
     * Back in a battle that is under way: its settings, this player's number, and every turn played
     * so far, to be worked out again.
     */
    var onResume: (Cfg, Int, List<JsonObject>) -> Unit = { _, _, _ -> }
    /**
     * How long the host waits for a player who dropped out before a bot takes their place, in
     * milliseconds.
     */
    var grace = 30_000L
    /**
     * Something a player tells the others: "plan" and "ping" go to allies, "chat" to everyone. Who
     * said it, what kind, and what.
     */
    var onTalk: (Int, String, JsonObject) -> Unit = { _, _, _ -> }
    /** The room is back in its lobby after a battle, for another one. */
    var onAgain: () -> Unit = {}
    /**
     * With a planning timer: how long past the time the host still waits for a device's own plan
     * before going on without it, in milliseconds.
     */
    var slack = 8_000L

    /**
     * Someone left the battle on purpose, and this player has not said yet whether to stop too.
     * [what]: "pause" (they may be back) or "end" (they gave up).
     */
    class Notice(val what: String, val by: String, val seat: Int)

    var notice: Notice? = null
        private set

    /**
     * This device is on its way back to a battle it was in, and has not found anyone who has it
     * open yet.
     */
    val goingBack
        get() = back != null && ids.isEmpty()

    /** The one who has the battle open plays another version of the game. */
    var mismatch = false
        private set

    /** This device's checksum of the battle as it stands. */
    var hash: () -> Long = { 0L }
    /**
     * The battle is being worked out again because the devices did not agree on it: what is on
     * screen is not to be trusted, even if it was made from the same orders.
     */
    var redo = false
        private set

    private var mended = -1
    /**
     * How often the battle was worked out again. Orders and checksums say which working-out they
     * belong to, so that what was still under way from before it does not count.
     */
    private var epoch = 0
    /**
     * Host only: a bot's orders for a player, whether they are still in the battle, and the turn
     * being planned.
     */
    var botOrders: (Int) -> Orders = { Orders() }
    var alive: (Int) -> Boolean = { true }
    var turn: () -> Int = { 0 }

    private var cfg: Cfg? = null
    private var over = false
    private val here = room.kind == "here"
    /** The level a new bot gets when a battle is set up on this device. */
    private var botLevel = "normal"
    /** Every player's device, by seat; empty for a bot. */
    var ids = listOf<String>()
        private set

    /**
     * Orders that have come in, by player, each with the turn it is for: a quick player's can
     * arrive while the host is still playing out the turn before.
     */
    private val got = HashMap<Int, Pair<Int, Orders>>()
    private val off = HashSet<Int>()
    private val hashes = HashMap<Int, Long>()
    private val claims = HashMap<String, Pair<Int, Long>>()
    // players whose connection dropped, and when: still waited for
    private val gone = HashMap<Int, Long>()
    // of those, the ones who have not been back since this battle was opened again: waited for
    // without end
    private val away = HashSet<Int>()
    // players who have not said yet whether they keep playing after somebody left
    private val asked = HashSet<Int>()
    private var absent = emptyList<Int>() // who is not here right now, as every device knows it
    private val history = ArrayList<JsonObject>() // every turn's orders, for players who come back
    private var planFrom = 0L // when planning for this turn began, for the planning timer
    private var onlineAt = 0L
    private val unanswered =
        if (room.kind == "code") "Nobody has answered yet. Check the code with the host."
        else "The host has not answered yet."
    private var lockedSeats = setOf<Int>()
    private var busy = false
    private var greeted = false
    private var lastHello = 0L

    init {
        room.onMessage = ::recv
        room.onPeer = ::peer
        if (host) {
            resize()
            slots[0] = Slot("human", myId, name, 0, ready = true)
            settle()
        }
    }

    /** Hands out what has come in. Call it every frame from the game's thread. */
    fun pump() {
        room.pump()
        val now = System.currentTimeMillis()
        if (
            !host &&
                phase == "lobby" &&
                !greeted &&
                room.state == "online" &&
                now - lastHello > 2000
        ) {
            lastHello = now
            room.send(
                null,
                buildJsonObject {
                    put("k", "hello")
                    put("n", name)
                    put("v", Net.RULES)
                    back?.let {
                        put("b", it.seed)
                        put("t", it.turns.size)
                    }
                },
            )
        }
        if (!host && room.state == "failed" && phase != "closed") {
            note = room.error
            phase = "closed"
        }
        // the planning timer: each device sends its plan when the time is up. A device that does
        // not (asleep, stuck) is not waited for much longer
        if (
            host &&
                phase == "play" &&
                !busy &&
                away.isEmpty() &&
                rules.plan > 0 &&
                now - planFrom > rules.plan * 1000L + slack
        ) {
            for (i in humans()) if (got[i]?.first != turn()) got[i] = turn() to Orders()
            check()
        }
        if (host && phase == "play")
            for ((seat, at) in gone.toList()) if (seat !in away && now - at > grace) {
                gone.remove(seat)
                off.add(seat)
                say("${cfg!!.players[seat].name} did not come back. A bot plays on for them.")
                check()
            }
        if (host && phase == "play") {
            val a = gone.keys.filter(alive).sorted()
            if (a != absent) {
                absent = a
                tellAbsent()
            }
        }
        // a wrong code connects fine and then hears nothing: say so rather than wait in silence
        if (!host && phase == "lobby" && room.state == "online") {
            if (onlineAt == 0L) onlineAt = now
            if (slots.isEmpty() && now - onlineAt > 10_000 && note == "")
                if (back == null) note = unanswered
        } else if (room.state != "online") onlineAt = 0L
        if (slots.isNotEmpty() && note == unanswered) note = ""
    }

    // --- the lobby (host) ---
    private fun resize() {
        val n = Data.map(map).starts.size
        val old = slots.toList()
        val put = arrayOfNulls<Slot>(n)
        // everyone keeps their base where the new map has it. People whose base it does not have
        // take one from nobody or from a bot, this player before all others
        for (i in 0 until minOf(n, old.size)) if (old[i].taken) put[i] = old[i]
        for (s in old.drop(n).filter { it.kind == "human" }.sortedByDescending { it.id == myId }) {
            val i =
                put.indexOfFirst { it == null }.takeIf { it >= 0 }
                    ?: put.indexOfFirst { it!!.kind == "ai" }.takeIf { it >= 0 }
                    ?: if (s.id == myId) n - 1 else continue
            put[i] = s
            s.team = i
        }
        slots.clear()
        for (i in 0 until n) slots.add(
            put[i]
                ?: if (here) Slot("ai", team = i, level = botLevel, ready = true)
                else Slot("open", team = i)
        )
        // on another map two sides may be left as one: then everyone is for themselves again
        for ((i, s) in slots.withIndex()) if (s.kind == "open" || s.team >= n) s.team = i
        if (slots.map { it.team }.distinct().size < 2) slots.forEachIndexed { i, s -> s.team = i }
        settle()
    }

    /**
     * With two teams, the set of colours a team's bots take theirs from, so that one look tells
     * friend from foe: the set most of its people have a colour of. Everyone's own colours stay as
     * they are. Any colour with only two sides, or when a team has more of them than a set has
     * colours.
     */
    private fun palette(s: Slot): List<Int> {
        val on = slots.filter { it.taken }
        val teams = on.map { it.team }.distinct().sorted()
        if (
            on.size < 3 ||
                teams.size != 2 ||
                on.groupBy { it.team }.values.any { it.size > Data.TEAM_COLORS[0].size } ||
                s.team !in teams
        )
            return Data.COLORS.indices.toList()
        val turned =
            on.filter { it.kind == "human" }
                .sumOf {
                    val cool = it.color in Data.TEAM_COLORS[0]
                    if (cool == (it.team == teams[0])) 1L else -1L
                } < 0
        return Data.TEAM_COLORS[if ((s.team == teams[0]) != turned) 0 else 1]
    }

    /**
     * After any change: bots and further players here are numbered from the first base on, and no
     * two bases have the same colour. People keep theirs, wherever they are; bots make way.
     */
    private fun settle() {
        var bots = 0
        var people = 1
        for (s in slots) if (s.kind == "ai") s.name = "Bot ${++bots}"
        else if (s.kind == "human" && s.id.startsWith("here")) s.name = "Player ${++people}"
        val used = HashSet<Int>()
        for (s in slots.sortedBy { if (it.kind == "human") 0 else if (it.taken) 1 else 2 }) {
            val may = if (s.kind == "human") Data.COLORS.indices.toList() else palette(s)
            if (s.color !in may || s.color in used)
                s.color = (may + Data.COLORS.indices).first { it !in used }
            used.add(s.color)
        }
        teamSet = teamsNow()
    }

    private fun mapText(): String? {
        if (Data.known(map)) return null
        return MapText.text(Data.map(map))
    }

    private fun lobbyMsg() = buildJsonObject {
        put("k", "lobby")
        put("h", myId)
        put("map", map)
        mapText()?.let { put("mt", it) }
        put("rules", Wire.rules(rules))
        put(
            "slots",
            JsonArray(
                slots.map { s ->
                    buildJsonObject {
                        put("k", s.kind)
                        put("id", s.id)
                        put("n", s.name)
                        put("t", s.team)
                        put("l", s.level)
                        put("r", if (s.ready) 1 else 0)
                        put("c", s.color)
                    }
                }
            ),
        )
    }

    private fun changed() {
        if (!host || phase != "lobby") return
        settle()
        room.send(null, lobbyMsg())
    }

    /**
     * The settings changed under the players who had said they were ready: they get to look again.
     */
    private fun unready() {
        if (!here) for (s in slots) if (s.kind == "human" && s.id != myId) s.ready = false
    }

    fun setMap(id: String) {
        if (!host || phase != "lobby" || id == map) return
        val before = sidesOf(map)
        map = id
        resize()
        // what a scenario set up goes with it; and what this one asks for is set up, for the host
        // to change as they like
        if (before.isNotEmpty()) slots.forEachIndexed { i, s -> s.team = i }
        scenario(sidesOf(id))
        val plot = Data.map(id).plot
        val back = plain ?: rules
        plain = back.takeIf { plot != null }
        rules = plot?.rules ?: back
        unready()
        changed()
    }

    private fun sidesOf(id: String) = runCatching { Data.map(id).sides }.getOrDefault(emptyList())

    /**
     * Sets the teams a map was made for, and puts people at the sides for players, as long as there
     * are any, and bots at the others.
     */
    private fun scenario(sides: List<Side>) {
        if (sides.size != slots.size) return
        for (i in
            slots.indices
                .filter { sides[it].bot && slots[it].kind == "human" }
                .sortedByDescending { slots[it].id == myId }) {
            val to =
                slots.indices.firstOrNull { !sides[it].bot && slots[it].kind != "human" }
                    ?: continue
            val s = slots[i]
            slots[i] = slots[to]
            slots[to] = s
        }
        for ((i, s) in slots.withIndex()) {
            s.team = sides[i].team
            if (sides[i].bot && s.kind != "human") {
                if (s.kind != "ai") s.level = botLevel
                s.kind = "ai"
                s.id = ""
                s.ready = here
            } else if (!sides[i].bot && s.kind == "ai" && !here) {
                s.kind = "open"
                s.name = ""
            }
        }
    }

    fun setRules(r: Rules) {
        if (!host || phase != "lobby" || r == rules) return
        rules = r
        unready()
        changed()
    }

    /** A guest says whether they are ready for the host to start. */
    fun ready(on: Boolean) {
        if (host || phase != "lobby") return
        slots.firstOrNull { it.id == myId }?.ready = on
        room.send(
            null,
            buildJsonObject {
                put("k", "ready")
                put("r", if (on) 1 else 0)
            },
        )
    }

    /**
     * Changes what a base is: "open" for a player from another device, "human" for one more at this
     * device, "ai" for a bot of a [level], or "closed". A base another player has is theirs.
     */
    fun seat(i: Int, kind: String, level: String? = null) {
        val s = slots.getOrNull(i) ?: return
        if (!host || phase != "lobby" || s.id == myId || (s.kind == "human" && !here)) return
        if (kind == "ai") s.level = level ?: if (s.kind == "ai") s.level else botLevel
        if (kind != s.kind)
            s.id =
                if (kind == "human")
                    (1..slots.size).map { "here$it" }.first { id -> slots.none { it.id == id } }
                else ""
        s.kind = kind
        s.name = ""
        s.ready = here
        unready()
        changed()
    }

    /** Sets every bot to one level, and those still to come. */
    fun level(l: String) {
        botLevel = l
        for (s in slots) if (s.kind == "ai") s.level = l
        changed()
    }

    /**
     * Gives a base the next colour no other person has; a bot that has it takes the old one. A
     * guest may do so for their own.
     */
    fun color(i: Int, by: String = myId) {
        val s = slots.getOrNull(i) ?: return
        if (phase != "lobby" || !(s.id == by || (by == myId && host && s.kind != "human") || here))
            return
        if (!host) {
            room.send(null, buildJsonObject { put("k", "color") })
            return
        }
        val n = Data.COLORS.size
        val used = slots.filter { it !== s && it.kind == "human" }.map { it.color }
        val next = (1..n).map { (s.color + it) % n }.first { it !in used }
        slots.firstOrNull { it !== s && it.color == next }?.color = s.color
        s.color = next
        changed()
    }

    /**
     * Puts whoever is at one base at another, and whoever was there in their place. Their colours
     * go with them; the teams belong to the bases and stay where they are. The host can move
     * anyone; a guest only themselves, to a base that is waiting for a player or has a bot, unless
     * the map means it for one.
     */
    fun move(from: Int, to: Int, by: String = myId) {
        val a = slots.getOrNull(from) ?: return
        val b = slots.getOrNull(to) ?: return
        if (phase != "lobby" || from == to || !a.taken) return
        if (
            (!host || by != myId) &&
                (a.id != by ||
                    (b.kind != "open" && b.kind != "ai") ||
                    sidesOf(map).getOrNull(to)?.bot == true)
        )
            return
        if (!host) {
            room.send(
                null,
                buildJsonObject {
                    put("k", "move")
                    put("b", to)
                },
            )
            return
        }
        val t = a.team
        a.team = b.team
        b.team = t
        slots[from] = b
        slots[to] = a
        if (by == myId) unready()
        changed()
    }

    /** Sends a player out of the room. */
    fun remove(i: Int) {
        val s = slots.getOrNull(i) ?: return
        if (!host || phase != "lobby" || s.kind != "human" || s.id == myId) return
        room.send(
            s.id,
            buildJsonObject {
                put("k", "full")
                put("x", "The host took you out of the room.")
            },
        )
        s.kind = "open"
        s.id = ""
        s.name = ""
        s.ready = false
        changed()
    }

    /**
     * After a battle: everyone still here goes back to the lobby, with the same bases, teams and
     * rules.
     */
    fun again() {
        if (!host || phase != "play" || !over) return
        for (i in ids.indices) if (ids[i] != "" && ids[i] != myId && (i in off || i in gone))
            slots
                .firstOrNull { it.id == ids[i] }
                ?.let {
                    it.kind = "open"
                    it.id = ""
                    it.name = ""
                }
        toLobby()
        unready()
        changed()
        onAgain()
    }

    private fun toLobby() {
        phase = "lobby"
        map = map.removePrefix("old_")
        rules = rules.today()
        over = false
        mended = -1
        epoch = 0
        ids = emptyList()
        me = -1
        note = ""
        notice = null
        got.clear()
        off.clear()
        gone.clear()
        away.clear()
        asked.clear()
        absent = emptyList()
        history.clear()
        hashes.clear()
        claims.clear()
        locked = false
        busy = false
    }

    /** Moves a base to the next team. Bases with the same team number fight together. */
    fun team(i: Int) {
        val s = slots.getOrNull(i) ?: return
        if (!host || phase != "lobby") return
        s.team = (s.team + 1) % slots.size
        unready()
        changed()
    }

    /**
     * Sets the teams: the ones the "map" was made for, "each" base for itself, or two teams by
     * where the bases are, of bases "near" each other or as "far" apart as can be.
     */
    fun teams(how: String) {
        if (!host || phase != "lobby") return
        if (how == "map") {
            scenario(sidesOf(map))
            unready()
            changed()
            return
        }
        val t = split(how)
        slots.forEachIndexed { i, s -> s.team = t[i] }
        unready()
        changed()
    }

    /** Which of those the teams are set to now, or "" for teams of the host's own making. */
    var teamSet = ""
        private set

    private fun teamsNow(): String {
        val on = slots.indices.filter { slots[it].kind != "closed" }
        fun shape(t: List<Int>) = on.map { i -> on.first { t[it] == t[i] } }
        val now = shape(slots.map { it.team })
        // a map made for certain teams comes first: its own may happen to be one of the others too
        val own =
            sidesOf(map).takeIf { it.size == slots.size }?.let { s -> shape(s.map { it.team }) }
        return if (own == now) "map"
        else listOf("each", "near", "far").firstOrNull { shape(split(it)) == now } ?: ""
    }

    private fun split(how: String): List<Int> {
        val on = slots.indices.filter { slots[it].kind != "closed" }
        val at = Data.map(map).starts
        if (how == "each" || on.size < 3) return slots.indices.toList()
        fun apart(i: Int, j: Int) =
            hypot(
                Hex.planeX(at[i][0], at[i][1]) - Hex.planeX(at[j][0], at[j][1]),
                Hex.planeY(at[i][1]) - Hex.planeY(at[j][1]),
            )
        fun spread(m: Int) =
            on.indices.sumOf { a ->
                on.indices
                    .filter { it > a && (m shr it and 1) == (m shr a and 1) }
                    .sumOf { b -> apart(on[a], on[b]) }
            }
        // every way to halve them; the first of those that are as good as each other
        val ways =
            (0 until (1 shl on.size))
                .filter { Integer.bitCount(it) == (on.size + 1) / 2 }
                .map { it to spread(it) }
        val best = if (how == "near") ways.minOf { it.second } else ways.maxOf { it.second }
        val m = ways.first { abs(it.second - best) < 1e-6 }.first
        return slots.indices.map { i ->
            val k = on.indexOf(i)
            if (k < 0) i else if ((m shr k and 1) == (m and 1)) 0 else 1
        }
    }

    /** Why the battle cannot start yet, or "". */
    fun canStart(): String {
        val p = slots.filter { it.kind == "human" || it.kind == "ai" }
        val late = p.filter { it.kind == "human" && !it.ready }.map { it.name }
        return if (p.size < 2) "Needs at least two players or bots"
        else if (p.map { it.team }.distinct().size < 2) "Everyone is on the same team"
        else if (late.isNotEmpty()) "Waiting for ${late.joinToString(", ")} to be ready" else ""
    }

    fun start() {
        if (!host || phase != "lobby" || canStart() != "") return
        val players = ArrayList<PlayerCfg>()
        val who = ArrayList<String>()
        slots.forEachIndexed { seat, s ->
            if (s.kind == "human" || s.kind == "ai") {
                val ai = s.kind == "ai"
                players.add(
                    PlayerCfg(
                        s.name,
                        if (ai) "ai" else "human",
                        s.team,
                        s.color,
                        seat,
                        if (ai) Bot.BONUS[s.level] ?: 0.0 else 0.0,
                        if (ai) s.level else null,
                    )
                )
                who.add(s.id)
            }
        }
        val c = Cfg(map, System.nanoTime(), null, false, players, rules)
        cfg = c
        ids = who
        me = who.indexOf(myId)
        phase = "play"
        over = false
        mended = -1
        epoch = 0
        history.clear()
        hashes.clear()
        claims.clear()
        got.clear()
        off.clear()
        gone.clear()
        away.clear()
        busy = false
        locked = false
        planFrom = System.currentTimeMillis()
        room.send(
            null,
            buildJsonObject {
                put("k", "start")
                put("cfg", Wire.cfg(c))
                put("ids", JsonArray(who.map { JsonPrimitive(it) }))
                mapText()?.let { put("mt", it) }
            },
        )
        onStart(c, me)
    }

    // --- the turns ---
    private fun humans() =
        cfg!!.players.indices.filter {
            cfg!!.players[it].kind == "human" && alive(it) && it !in off
        }

    /** Whose orders the turn is still waiting for. */
    fun waiting(): List<String> {
        val c = cfg ?: return emptyList()
        if (phase != "play") return emptyList()
        val inn = if (host) got.filter { it.value.first == turn() }.keys else lockedSeats
        return c.players.indices
            .filter { c.players[it].kind == "human" && alive(it) && it !in off && it !in inn }
            .map { c.players[it].name }
    }

    /** This player is done planning. */
    fun lock(o: Orders) {
        if (phase != "play" || locked || me < 0) return
        locked = true
        if (host) {
            got[me] = turn() to o
            tellLocked()
            check()
        } else
            room.send(
                null,
                buildJsonObject {
                    put("k", "orders")
                    put("t", turn())
                    put("e", epoch)
                    put("o", Wire.orders(o))
                },
            )
    }

    /**
     * Takes this player's orders back, as long as the turn has not begun. If it has, it simply
     * comes.
     */
    fun unlock() {
        if (phase != "play" || !locked || busy) return
        locked = false
        if (host) {
            got.remove(me)
            tellLocked()
        } else
            room.send(
                null,
                buildJsonObject {
                    put("k", "unlock")
                    put("t", turn())
                },
            )
    }

    /** Whether a player is on this player's side and is a person. */
    fun ally(seat: Int): Boolean =
        cfg?.players?.let { p ->
            seat != me &&
                me in p.indices &&
                seat in p.indices &&
                p[seat].team == p[me].team &&
                p[seat].kind == "human"
        } == true

    /** Tells the others something: see [onTalk]. */
    fun talk(kind: String, data: JsonObject) {
        if (phase == "closed") return
        if (host) pass(kind, me, data, myId)
        else
            room.send(
                null,
                buildJsonObject {
                    put("k", "talk")
                    put("c", kind)
                    put("d", data)
                },
            )
    }

    private fun pass(kind: String, seat: Int, data: JsonObject, from: String) {
        val m = buildJsonObject {
            put("k", "talk")
            put("c", kind)
            put("s", seat)
            put("d", data)
        }
        val p = cfg?.players
        for ((i, id) in ids.withIndex()) if (
            id != "" &&
                id != from &&
                id != myId &&
                (kind == "chat" || (p != null && seat in p.indices && p[i].team == p[seat].team))
        )
            room.send(id, m)
        if (from != myId && (kind == "chat" || ally(seat))) onTalk(seat, kind, data)
    }

    private fun say(text: String) {
        note = text
        room.send(
            null,
            buildJsonObject {
                put("k", "note")
                put("x", text)
            },
        )
    }

    /**
     * How the battle began. Together with every turn's orders this is all it takes to pick it up
     * again.
     */
    fun about() = buildJsonObject {
        put("cfg", Wire.cfg(cfg!!))
        put("ids", JsonArray(ids.map { JsonPrimitive(it) }))
        mapText()?.let { put("mt", it) }
    }

    private fun resumeMsg() =
        JsonObject(
            about() +
                mapOf(
                    "k" to JsonPrimitive("resume"),
                    "e" to JsonPrimitive(epoch),
                    "turns" to JsonArray(history),
                )
        )

    /**
     * Host only: opens a battle again from what [about] gave and the turns played since. The others
     * are waited for until they are back, except those in [without]: bots play for them until then.
     */
    fun restore(j: JsonObject, turns: List<JsonObject>, without: Set<Int> = emptySet()) {
        if (!host) return
        useMap(j)
        val c = Wire.cfg(j["cfg"]!!.jsonObject, map)
        cfg = c
        rules = c.rules
        ids = j["ids"]!!.jsonArray.map { it.jsonPrimitive.content }
        me = ids.indexOf(myId)
        phase = "play"
        off.clear()
        gone.clear()
        away.clear()
        adopt(turns)
        planFrom = System.currentTimeMillis()
        val now = System.currentTimeMillis()
        for (i in c.players.indices) if (c.players[i].kind == "human" && i != me)
            if (i in without) off.add(i)
            else if (alive(i)) {
                gone[i] = now
                away.add(i)
            }
    }

    private fun adopt(turns: List<JsonObject>) {
        history.clear()
        history.addAll(turns)
        got.clear()
        hashes.clear()
        claims.clear()
        busy = false
        locked = false
        onResume(cfg!!, me, turns.toList())
    }

    /** The players who are not here right now and whose base no bot has taken over. */
    fun missing(): List<String> =
        if (phase == "play") absent.mapNotNull { cfg?.players?.getOrNull(it)?.name }
        else emptyList()

    private fun tellAbsent() =
        room.send(
            null,
            buildJsonObject {
                put("k", "absent")
                put("p", JsonArray(absent.map { JsonPrimitive(it) }))
            },
        )

    /** Stops waiting for whoever is missing. Bots play for them until they are back. */
    fun playOn() {
        if (phase != "play") return
        if (!host) {
            room.send(null, buildJsonObject { put("k", "playon") })
            return
        }
        val who = missing()
        off.addAll(gone.keys)
        gone.clear()
        away.clear()
        planFrom = System.currentTimeMillis()
        if (who.isNotEmpty())
            say(
                "Playing on without ${who.joinToString(" and ")}. Bots play for them until they are back."
            )
        check()
    }

    /**
     * This player plays on after somebody left. The battle stands still until everyone still here
     * has said so, or has left too.
     */
    fun keep() {
        if (notice == null) return
        notice = null
        if (host) {
            asked.remove(me)
            check()
        } else room.send(null, buildJsonObject { put("k", "keep") })
    }

    /** Lets a player back into their place, with everything that has happened. */
    private fun welcome(f: String, seat: Int) {
        val was = seat in off || seat in gone
        off.remove(seat)
        gone.remove(seat)
        if (away.remove(seat) && away.isEmpty()) planFrom = System.currentTimeMillis()
        room.send(f, resumeMsg())
        absent = absent - seat
        tellAbsent()
        if (was) say("${cfg!!.players[seat].name} is back.")
    }

    private fun tellLocked() =
        room.send(
            null,
            buildJsonObject {
                put("k", "locked")
                put(
                    "p",
                    JsonArray(
                        got.filter { it.value.first >= turn() }.keys.map { JsonPrimitive(it) }
                    ),
                )
            },
        )

    private fun check() {
        val c = cfg ?: return
        if (
            !host ||
                phase != "play" ||
                busy ||
                asked.any { it in humans() && it !in gone } ||
                humans().any { got[it]?.first != turn() }
        )
            return
        val b = HashMap<Int, Orders>()
        for (i in c.players.indices) if (alive(i))
            b[i] =
                got[i]?.takeIf { it.first == turn() }?.second
                    ?: if (c.players[i].kind == "ai" || i in off) botOrders(i) else Orders()
        got.clear()
        busy = true
        val sent = Wire.bundle(b)
        history.add(sent)
        room.send(
            null,
            buildJsonObject {
                put("k", "turn")
                put("t", turn())
                put("b", sent)
            },
        )
        onTurn(Wire.bundle(sent)) // the very same orders the others get, as they get them
    }

    /**
     * The turn has been played out on this device. [now] is the turn that now begins and [hash] the
     * battle's checksum. [over]: the battle has ended.
     */
    fun turnEnded(now: Int, hash: Long, over: Boolean = false) {
        // the last turn of a battle does not begin another one, and its checksum must not pass for
        // that of the turn before
        val t = if (over) now + 1 else now
        locked = false
        lockedSeats = emptySet()
        busy = false
        planFrom = System.currentTimeMillis()
        this.over = over
        if (!host) {
            room.send(
                null,
                buildJsonObject {
                    put("k", "done")
                    put("t", t)
                    put("e", epoch)
                    put("h", hash)
                },
            )
            return
        }
        hashes[t] = hash
        hashes.remove(t - 8)
        for ((id, c) in claims.toList()) compare(id, c.first, c.second)
        if (!over) check()
    }

    private fun compare(id: String, t: Int, h: Long) {
        val mine = hashes[t] ?: return
        if (mine == h || t <= mended || t != turn() + (if (over) 1 else 0)) return
        if (!busy) mend(id)
    }

    /**
     * The devices do not agree on the battle. That should never happen; if it does, all of them
     * work it out again from the orders, which are the same everywhere. Should even that not help,
     * it is said.
     */
    private fun mend(id: String = "") {
        val t = turn()
        if (mended >= 0 && t - mended < 2) {
            val who = cfg?.players?.getOrNull(ids.indexOf(id))?.name ?: "A player"
            mended = t
            say("$who is out of step: the battle differs between devices.")
            return
        }
        mended = t
        epoch++
        val turns = history.toList()
        redo = true
        adopt(turns)
        redo = false
        hashes[turn()] = hash()
        mended = turn() - 1
        val again = JsonObject(resumeMsg() + mapOf("redo" to JsonPrimitive(1)))
        for (i in ids) if (i != "" && i != myId) room.send(i, again)
        tellLocked()
        planFrom = System.currentTimeMillis()
        say(
            "The devices disagreed about the battle, so it was worked out again. Please plan this turn once more."
        )
    }

    private fun peer(id: String, joined: Boolean) {
        if (joined) return
        if (!host) {
            if (phase != "closed") {
                note = "The host left the battle."
                phase = "closed"
            }
            return
        }
        if (phase == "lobby") {
            slots
                .firstOrNull { it.id == id }
                ?.let {
                    it.kind = "open"
                    it.id = ""
                    it.name = ""
                    it.ready = false
                }
            changed()
        } else {
            val seat = ids.indexOf(id)
            if (seat >= 0 && seat !in off && seat !in gone && alive(seat)) {
                gone[seat] = System.currentTimeMillis()
                say(
                    "${cfg!!.players[seat].name} lost the connection. A bot takes over if they are not back in ${grace / 1000} seconds."
                )
            }
        }
    }

    /**
     * A player said they are leaving, for now ("pause") or for good ("end"): no point waiting for
     * them. The others are asked whether they stop too.
     */
    private fun left(id: String, what: String) {
        if (phase == "lobby") {
            peer(id, false)
            return
        }
        val seat = ids.indexOf(id)
        if (seat < 0) return
        gone.remove(seat)
        away.remove(seat)
        asked.remove(seat)
        if (!off.add(seat) || !alive(seat)) return
        val by = cfg!!.players[seat].name
        asked.clear()
        asked.addAll(humans().filter { it !in gone })
        room.send(null, leftMsg(what, by, seat))
        if (alive(me)) notice = Notice(what, by, seat)
        say("$by left.")
        check()
    }

    private fun leftMsg(what: String, by: String, seat: Int) = buildJsonObject {
        put("k", "left")
        put("x", what)
        put("by", by)
        put("s", seat)
        if (seat == me) put("h", 1)
    }

    private fun current(m: JsonObject) = ((m["e"] as? JsonPrimitive)?.int ?: 0) == epoch

    private fun recv(f: String, m: JsonObject) {
        runCatching { take(f, m) }
    } // a message that makes no sense is dropped

    private fun take(f: String, m: JsonObject) {
        val k = (m["k"] as? JsonPrimitive)?.content ?: return
        if (host)
            when (k) {
                "hello" -> {
                    // a device whose rules are another version's would work the battle out
                    // differently, and the two would drift apart: it is told so instead of being
                    // let in
                    if (((m["v"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 1) != Net.RULES) {
                        room.send(
                            f,
                            buildJsonObject {
                                put("k", "full")
                                put("v", Net.RULES)
                                put(
                                    "x",
                                    "That battle is on another version of the game. Update both devices and try again.",
                                )
                            },
                        )
                        return
                    }
                    // someone looking for a battle they were in, where this is another one: not a
                    // new player for this room
                    val b = (m["b"] as? JsonPrimitive)?.content?.toLongOrNull()
                    if (b != null && b != cfg?.seed) {
                        room.send(
                            f,
                            buildJsonObject {
                                put("k", "full")
                                put("x", "They are in another battle right now.")
                            },
                        )
                        return
                    }
                    val known = slots.firstOrNull { it.id == f }
                    // someone who was in this battle is back: send them everything, and the bot
                    // steps aside
                    if (phase != "lobby") {
                        val seat = ids.indexOf(f)
                        if (seat < 0 || phase != "play") {
                            room.send(
                                f,
                                buildJsonObject {
                                    put("k", "full")
                                    put("x", "That battle has already started.")
                                },
                            )
                            return
                        }
                        // they have played further than this device has: theirs is the battle to go
                        // on with
                        if (((m["t"] as? JsonPrimitive)?.int ?: 0) > history.size) {
                            room.send(f, buildJsonObject { put("k", "more") })
                            return
                        }
                        welcome(f, seat)
                        return
                    }
                    val s =
                        known
                            ?: slots.firstOrNull { it.kind == "open" }
                            ?: run {
                                room.send(
                                    f,
                                    buildJsonObject {
                                        put("k", "full")
                                        put("x", "That room is full.")
                                    },
                                )
                                return
                            }
                    s.kind = "human"
                    s.id = f
                    s.name =
                        (m["n"] as? JsonPrimitive)?.content?.take(16)?.ifBlank { null } ?: "Player"
                    changed()
                }
                "orders" -> {
                    val seat = ids.indexOf(f)
                    val t = m["t"]!!.jsonPrimitive.int
                    if (
                        seat < 0 ||
                            !current(m) ||
                            phase != "play" ||
                            t != turn() + (if (busy) 1 else 0)
                    )
                        return
                    got[seat] = t to Wire.orders(m["o"]!!.jsonObject)
                    tellLocked()
                    check()
                }
                "done" -> {
                    val t = m["t"]!!.jsonPrimitive.int
                    val h = m["h"]!!.jsonPrimitive.long
                    if (current(m)) {
                        claims[f] = t to h
                        compare(f, t, h)
                    }
                }
                "ready" -> {
                    if (phase != "lobby") return
                    slots
                        .firstOrNull { it.id == f }
                        ?.let {
                            it.ready = m["r"]!!.jsonPrimitive.int != 0
                            changed()
                        }
                }
                "unlock" ->
                    if (m["t"]!!.jsonPrimitive.int == turn() && !busy) {
                        got.remove(ids.indexOf(f))
                        tellLocked()
                    }
                "color" -> color(slots.indexOfFirst { it.id == f }, f)
                "move" -> move(slots.indexOfFirst { it.id == f }, m["b"]!!.jsonPrimitive.int, f)
                "talk" -> {
                    val seat = ids.indexOf(f)
                    val c = m["c"]!!.jsonPrimitive.content
                    if (seat >= 0 && c in TALK) pass(c, seat, m["d"]!!.jsonObject, f)
                }
                "leave" ->
                    left(f, if ((m["x"] as? JsonPrimitive)?.content == "end") "end" else "pause")
                "mine" -> {
                    val seat = ids.indexOf(f)
                    val t = m["turns"]!!.jsonArray.map { it.jsonObject }
                    if (seat < 0 || phase != "play" || busy || t.size <= history.size) return
                    t.forEach(Wire::bundle)
                    adopt(t)
                    room.send(null, resumeMsg())
                    welcome(f, seat)
                }
                "keep" -> {
                    asked.remove(ids.indexOf(f))
                    check()
                }
                "playon" -> if (ids.indexOf(f) >= 0) playOn()
            }
        else
            when (k) {
                "lobby" -> {
                    if (phase == "play" && over) {
                        toLobby()
                        onAgain()
                    }
                    if (phase != "lobby") return
                    hostId = (m["h"] as? JsonPrimitive)?.content ?: ""
                    useMap(m)
                    rules = Wire.rules(m["rules"]!!.jsonObject)
                    slots.clear()
                    for (e in m["slots"]!!.jsonArray.take(6)) {
                        val s = e.jsonObject
                        slots.add(
                            Slot(
                                s["k"]!!.jsonPrimitive.content,
                                s["id"]!!.jsonPrimitive.content,
                                s["n"]!!.jsonPrimitive.content.take(16),
                                s["t"]!!.jsonPrimitive.int,
                                s["l"]!!.jsonPrimitive.content,
                                (s["r"] as? JsonPrimitive)?.int == 1,
                                ((s["c"] as? JsonPrimitive)?.int ?: 0).coerceIn(
                                    0,
                                    Data.COLORS.size - 1,
                                ),
                            )
                        )
                    }
                    teamSet = runCatching { teamsNow() }.getOrDefault("")
                    greeted = slots.any { it.id == myId }
                } // a lobby without this player in it is not an answer to their hello: keep asking
                "full" -> {
                    note = (m["x"] as? JsonPrimitive)?.content ?: "That room is full."
                    mismatch = m["v"] != null
                    phase = "closed"
                }
                "resume" -> {
                    if (phase == "closed") return
                    val c = seated(m)
                    greeted = true
                    note = ""
                    redo = m["redo"] != null
                    epoch = (m["e"] as? JsonPrimitive)?.int ?: 0
                    onResume(c, me, m["turns"]!!.jsonArray.map { it.jsonObject })
                    redo = false
                    room.send(
                        null,
                        buildJsonObject {
                            put("k", "done")
                            put("t", turn())
                            put("e", epoch)
                            put("h", hash())
                        },
                    )
                }
                "start" -> {
                    val c = seated(m)
                    over = false
                    onStart(c, me)
                }
                "turn" -> {
                    if (phase != "play") return
                    val t = m["t"]!!.jsonPrimitive.int
                    if (t < turn())
                        return // a turn this device already has, from before it rejoined
                    if (t != turn()) {
                        note = "This device is out of step with the host."
                        return
                    }
                    onTurn(Wire.bundle(m["b"]!!.jsonObject))
                }
                "more" ->
                    back?.let { b ->
                        room.send(
                            null,
                            buildJsonObject {
                                put("k", "mine")
                                put("turns", JsonArray(b.turns))
                            },
                        )
                    }
                "left" -> {
                    val x = m["x"]!!.jsonPrimitive.content
                    if (x != "out" && alive(me))
                        notice =
                            Notice(
                                x,
                                m["by"]!!.jsonPrimitive.content.take(16),
                                m["s"]!!.jsonPrimitive.int,
                            )
                    if (m["h"] != null) phase = "closed"
                }
                "absent" -> absent = m["p"]!!.jsonArray.map { it.jsonPrimitive.int }
                "talk" -> {
                    val c = m["c"]!!.jsonPrimitive.content
                    val seat = m["s"]!!.jsonPrimitive.int
                    if (c == "chat" || (c in TALK && ally(seat)))
                        onTalk(seat, c, m["d"]!!.jsonObject)
                }
                "locked" -> lockedSeats = m["p"]!!.jsonArray.map { it.jsonPrimitive.int }.toSet()
                "note" -> note = (m["x"] as? JsonPrimitive)?.content?.take(120) ?: ""
            }
    }

    /** A map the host made comes along as text; everything else is known by its id. */
    /**
     * The host says a battle is on, new or picked up again: who sits where, on which map and by
     * which rules.
     */
    private fun seated(m: JsonObject): Cfg {
        useMap(m)
        val c = Wire.cfg(m["cfg"]!!.jsonObject, map)
        ids = m["ids"]!!.jsonArray.map { it.jsonPrimitive.content }
        cfg = c
        me = ids.indexOf(myId)
        rules = c.rules
        phase = "play"
        locked = false
        return c
    }

    private fun useMap(m: JsonObject) {
        val text = (m["mt"] as? JsonPrimitive)?.content
        map =
            if (text != null) {
                val own = MapText.read("u_net", text) ?: error("bad map")
                Data.register(own)
                own.id
            } else
                (m["map"] ?: m["cfg"]!!.jsonObject["map"])!!.jsonPrimitive.content.also {
                    check(Data.known(it))
                }
    }

    /**
     * Leaves the room: for now ("pause") or for good ("end"). The others are told, and asked
     * whether they stop too.
     */
    fun close(what: String = "pause") {
        if (phase != "closed" && !host)
            room.send(
                null,
                buildJsonObject {
                    put("k", "leave")
                    put("x", what)
                },
            )
        else if (phase == "play") room.send(null, leftMsg(if (alive(me)) what else "out", name, me))
        drop()
    }

    /** Leaves without a word, to look for the battle elsewhere. */
    fun drop() {
        phase = "closed"
        room.close()
    }
}
