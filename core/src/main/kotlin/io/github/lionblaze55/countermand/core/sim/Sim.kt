package io.github.lionblaze55.countermand.core.sim

import io.github.lionblaze55.countermand.core.data.*
import io.github.lionblaze55.countermand.core.sim.Hex.dist
import io.github.lionblaze55.countermand.core.sim.Hex.planeX
import io.github.lionblaze55.countermand.core.sim.Hex.planeY
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** How many steps it takes to repair a structure from nothing. */
private val MEND = Data.REPAIR_TURNS * Data.ACTION * Data.TPS

/**
 * The battle simulation. Every player's device runs this same code on the same orders and gets the
 * same result, so only orders travel over the network. Rules that keep it that way:
 * - no random numbers except [roll], no sin/cos, no clocks;
 * - rules use whole tiles; positions between tiles only matter for drawing;
 * - damage is collected in [hits] and applied at the end of each step, so two units can destroy
 *   each other.
 *
 * GoldenTest replays recorded matches and compares checksums turn by turn, so a change to the rules
 * shows there at once. Any such change raises Net.RULES.
 */
class Sim(val s: State) {
    /** The map as it is now: with the pads that have been bought. */
    var map: GameMap = Data.map(s.cfg.map)
        private set

    val w = map.w
    val h = map.h
    private var t = map.t
    /** Steps in one action phase. */
    val ticks = Hex.round(s.cfg.rules.len * Data.TPS)
    var ev = ArrayList<Ev>()
    private val hits = ArrayList<Hit>()

    private class Hit(val q: Ent, val raw: Double, val by: Int, val fire: Boolean)

    private val seen = HashMap<Int, IntArray>()
    val byId = HashMap<Int, Ent>()
    private var teams = listOf<Int>()
    var gnd = IntArray(0)
    var air = IntArray(0)
    /** Per team: 1 for every tile it can see right now. */
    val vis = HashMap<Int, ByteArray>()

    /** What is to be done in this battle, if it is a scenario. */
    var story: Story? = null
        private set

    init {
        refresh()
    }

    companion object {
        fun create(cfg: Cfg): Sim {
            val st = State(cfg, (cfg.seed and 0xffffffffL).toInt().let { if (it == 0) 1 else it })
            val m = Data.map(cfg.map)
            for (p in cfg.players) {
                val own = m.sides.getOrNull(p.seat)?.energy ?: -1
                st.players.add(Player(if (own >= 0) own else cfg.rules.start, true, p.team))
            }
            m.nodes.forEachIndexed { i, it -> st.nodes.add(Node(Node.FIRST_ID + i, it[0], it[1])) }
            val sim = Sim(st)
            cfg.players.forEachIndexed { i, p ->
                val at = m.starts[p.seat]
                sim.spawn("hq", i, at[0], at[1])
            }
            // units the map comes with, for the sides that are playing; a station with buildings on
            // its pads is already theirs
            for (u in m.units) {
                val pid = cfg.players.indexOfFirst { it.seat == u.side }
                if (pid < 0) continue
                sim.spawn(u.kind, pid, u.x, u.y)
                val z = m.zone[sim.key(u.x, u.y)]
                if (
                    Data.T.getValue(u.kind).cls == "s" &&
                        z?.first == "node" &&
                        st.nodes[z.second].owner < 0
                )
                    st.nodes[z.second].owner = pid
            }
            sim.refresh()
            m.plot?.let {
                sim.story = Story(sim, it)
                sim.refresh()
            }
            return sim
        }
    }

    fun refresh() {
        byId.clear()
        for (e in s.ents) {
            byId[e.id] = e
            e.stats = null
        }
        // a station can be given as a target like anything else
        if (s.cfg.rules.raze) for (n in s.nodes) byId[n.body.id] = n.body
        teams = s.players.map { it.team }.distinct()
        occupancy()
        updateVision()
    }

    /** A checksum of everything that matters. Devices compare it after every turn. */
    fun hash(): Long {
        var x = 2166136261L.toInt()
        fun add(v: Int) {
            x = (x xor v) * 16777619
        }
        add(s.turn)
        add(s.rng)
        for (p in s.players) {
            add(p.energy)
            add(if (p.alive) 1 else 0)
        }
        for (n in s.nodes) {
            add(n.owner + 2)
            if (n.body.hp != stats(n.body).hp) add(Hex.round(n.body.hp * 100))
            if (n.wreck) add(-7)
        }
        for (e in s.ents) {
            add(e.id)
            add(e.x * 100 + e.y)
            add(Hex.round(e.hp * 100))
            add(Hex.round(e.sh * 100))
            add(e.up.size)
        }
        for (k in s.pads.keys) add(k)
        story?.let { for (p in it.progress) add(p) }
        return x.toLong() and 0xffffffffL
    }

    /** The match's random numbers: 0 to 1, the same on every device. */
    private fun roll(): Double {
        var r = s.rng
        r = r xor (r shl 13)
        r = r xor (r ushr 17)
        r = r xor (r shl 5)
        s.rng = r
        return (r.toLong() and 0xffffffffL) / 4294967296.0
    }

    // --- lookups ---
    fun key(x: Int, y: Int) = y * w + x

    fun inside(x: Int, y: Int) = x >= 0 && y >= 0 && y < h && x < w && t[y * w + x] != Tile.OUT

    fun tile(x: Int, y: Int) = if (inside(x, y)) t[y * w + x] else Tile.OUT

    /** The team something belongs to; -1 for a power station nobody holds. */
    fun teamOf(e: Ent) = if (e.o < 0) -1 else s.players[e.o].team

    private fun type(e: Ent) = Data.T.getValue(e.t)

    /**
     * Whether it flies over what stands on the ground. A hover tank does not: it crosses water and
     * lava, but buildings and vehicles are in its way like in any other's.
     */
    fun high(kind: String) = Data.T.getValue(kind).let { it.cls == "a" && !it.low }

    fun high(e: Ent) = high(e.t)

    fun walk(k: Int, air: Boolean): Boolean {
        val c = t[k]
        return c != Tile.OUT && c != Tile.ROCK && (air || c != Tile.WATER)
    }

    fun posX(e: Ent) =
        if (e.nx >= 0) planeX(e.fx, e.fy) + (planeX(e.nx, e.ny) - planeX(e.fx, e.fy)) * e.pr
        else planeX(e.x, e.y)

    fun posY(e: Ent) =
        if (e.nx >= 0) planeY(e.fy) + (planeY(e.ny) - planeY(e.fy)) * e.pr else planeY(e.y)

    fun dist(a: Ent, b: Ent) = dist(a.x, a.y, b.x, b.y)

    private fun layer(e: Ent) = if (high(e)) air else gnd

    /**
     * Who stands where. Rebuilt every step; a unit on the move holds both tiles. Stations count as
     * -1.
     */
    fun occupancy() {
        gnd = IntArray(w * h)
        air = IntArray(w * h)
        for (n in s.nodes) gnd[key(n.x, n.y)] = -1
        for (e in s.ents) if (!e.dead) {
            val g = layer(e)
            if (e.nx >= 0) g[key(e.nx, e.ny)] = e.id
            g[key(e.x, e.y)] = e.id
        }
    }

    fun stats(e: Ent): Stats {
        e.stats?.let {
            return it
        }
        val b = type(e)
        val st =
            Stats(
                b.hp,
                b.shield,
                b.armor,
                b.speed,
                b.sight,
                b.heal,
                b.healR,
                b.ward,
                b.make,
                b.w?.copy(),
                null,
                HashSet(),
            )
        for (id in e.up) {
            val u = Data.up(e.t, id) ?: continue
            u.flag?.let { st.f.add(it) }
            fun v(k: String) = u.fx[k] ?: 0.0
            st.hp += v("hp")
            st.shield += v("shield")
            st.armor += v("armor")
            st.sight += v("sight").toInt()
            st.heal += v("heal")
            st.healR += v("healR").toInt()
            st.ward += v("ward")
            st.make += v("make").toInt()
            st.speed += v("speed")
            st.w?.let { w ->
                if (v("dmg") != 0.0) w.dmg *= v("dmg")
                if (v("flat") != 0.0) w.dmg += v("flat")
                if (v("cd") != 0.0) w.cd *= v("cd")
                w.range += v("range").toInt()
                w.area += v("area").toInt()
                w.n += v("n").toInt()
            }
        }
        if ("wide" in st.f) st.w!!.cone = 0.2
        if ("chest" in st.f)
            st.w2 = Weapon("shell", 14.0, 3, 0, 1.0, 0, 0, 0.0, hi = true, lo = true, ind = false)
        e.stats = st
        return st
    }

    // --- costs and permissions (the interface asks these too) ---
    fun income(pid: Int): Int {
        val p = s.players[pid]
        if (!p.alive) return 0
        val n = s.nodes.count { it.owner == pid && !it.wreck }
        // a side that has a lot of them gets less out of each further one
        val full = min(n, Data.NODES_FULL)
        var v = s.cfg.rules.base + s.cfg.rules.node * full + s.cfg.rules.node / 2 * (n - full)
        for (e in s.ents) if (e.o == pid && !e.dead) v += stats(e).make
        return Hex.round(v * (1 + s.cfg.players[pid].bonus))
    }

    fun canUpgrade(e: Ent, id: String, extra: List<String> = emptyList()): Boolean {
        val u = Data.up(e.t, id) ?: return false
        val have = e.up + extra
        if (id in have || (u.req != null && u.req !in have)) return false
        return Data.UP.getValue(e.t).none { o -> o.id in have && (o.ex == id || u.ex == o.id) }
    }

    /** A power station that this player holds and that works: only then is there building at it. */
    private fun builds(pid: Int, node: Int) = s.nodes[node].let { it.owner == pid && !it.wreck }

    /**
     * Structures go on empty pads that belong to a base or power station you hold. What stands at a
     * station keeps working when it is shot to rubble, but nothing is added until it is repaired.
     */
    fun canPlace(pid: Int, kind: String, x: Int, y: Int, taken: Set<Int>? = null): Boolean {
        if (!inside(x, y) || kind !in Data.STRUCTURES) return false
        val k = key(x, y)
        val z = map.zone[k] ?: return false
        if (gnd[k] != 0 || (taken != null && k in taken)) return false
        return if (z.first == "node") Data.T.getValue(kind).make == 0 && builds(pid, z.second)
        else s.cfg.players[pid].seat == z.second && s.players[pid].alive
    }

    /**
     * Whether this player can buy a pad for this tile, and what it costs; null if not. It goes
     * beside a pad of a base or station they hold, no further than two tiles from it, and not near
     * any other: so a base gets more room, and nobody gets to creep up on someone else's. Each one
     * at the same place costs more, up to three. [more]: tiles they are buying in the same turn.
     */
    fun grow(pid: Int, x: Int, y: Int, more: List<Pair<Int, Int>> = emptyList()): Growth? {
        if (!s.cfg.rules.grow || !s.players[pid].alive || !inside(x, y) || x to y in more)
            return null
        val k = key(x, y)
        if (k in map.zone || (t[k] != Tile.OPEN && t[k] != Tile.TREES && t[k] != Tile.COVER))
            return null
        val z = room(pid, x, y) ?: return null
        val n = extra(z) + more.count { (a, b) -> room(pid, a, b) == z }
        val cost = Data.PAD_COSTS.getOrNull(n) ?: return null
        val team = s.players[pid].team
        // not under fire: with an enemy beside it, there is no building there
        if (s.ents.any { teamOf(it) != team && dist(it.x, it.y, x, y) <= 1 && sees(team, it) })
            return null
        return Growth(z, cost)
    }

    /** How many pads were bought for a base or station. */
    fun extra(z: Pair<String, Int>) = s.pads.values.count { it == z }

    /** The base or station of this player's that a pad on this tile would belong to. */
    private fun room(pid: Int, x: Int, y: Int): Pair<String, Int>? {
        var best: Pair<String, Int>? = null
        var near = 99
        fun ask(z: Pair<String, Int>, p: IntArray, held: Boolean) {
            val d = dist(x, y, p[0], p[1])
            if (d == 0) near = -1 // a base or a station stands here, whoever's it is
            if (
                held &&
                    d <= Data.PAD_REACH &&
                    d < near &&
                    Hex.around(x, y).any {
                        inside(it[0], it[1]) && map.zone[key(it[0], it[1])] == z
                    }
            ) {
                near = d
                best = z
            }
        }
        val all =
            map.starts.mapIndexed { i, p -> Triple("hq" to i, p, s.cfg.players[pid].seat == i) } +
                map.nodes.mapIndexed { i, p -> Triple("node" to i, p, builds(pid, i)) }
        for ((z, p, held) in all) ask(z, p, held)
        val z = best?.takeIf { near > 0 } ?: return null
        return z.takeIf {
            all.none { (o, p, _) -> o != z && dist(x, y, p[0], p[1]) < Data.PAD_AWAY }
        }
    }

    /** Every tile this player can buy a pad for, with what it costs. */
    fun growth(pid: Int, more: List<Pair<Int, Int>> = emptyList()): Map<Int, Growth> {
        val out = LinkedHashMap<Int, Growth>()
        if (!s.cfg.rules.grow) return out
        val at =
            map.starts.filterIndexed { i, _ -> s.cfg.players[pid].seat == i } +
                map.nodes.filterIndexed { i, _ -> builds(pid, i) }
        for (p in at) for (q in Hex.disc(p[0], p[1], Data.PAD_REACH)) if (inside(q[0], q[1])) {
            val k = key(q[0], q[1])
            if (k !in out) grow(pid, q[0], q[1], more)?.let { out[k] = it }
        }
        return out
    }

    /**
     * Why a factory can't build this vehicle right now, or "". [more] counts A.R.M. units already
     * ordered this turn.
     */
    fun whyNot(
        pid: Int,
        f: Ent?,
        kind: String,
        ups: List<String> = emptyList(),
        more: Int = 0,
    ): String {
        if (f == null || f.o != pid || f.t != "factory") return "Needs a Vehicle Factory"
        val need = Data.VEHICLE_NEEDS[kind]
        if (need != null && need !in f.up && need !in ups)
            return "Needs ${Data.up("factory", need)!!.name}"
        if (Data.T.getValue(kind).arm && s.ents.count { it.o == pid && type(it).arm } + more > 0)
            return "Only one A.R.M. unit at a time"
        return ""
    }

    fun orbitalCost(e: Ent) = Data.ORBITAL.cost - if ("link" in e.up) 100 else 0

    fun specialReady(e: Ent, extra: List<String> = emptyList()): Boolean {
        val sp = Data.SPECIALS[e.t] ?: return false
        if (sp.id == "orbital" && !s.cfg.rules.orbital) return false
        return e.sc <= 0 && (sp.need == null || sp.need in e.up || sp.need in extra)
    }

    /**
     * Where a factory's next vehicle appears: on the side it is going to, whether by its [first]
     * orders or the factory's own [path]. With first orders, even empty ones, it takes a tile with
     * nothing on it or over it if there is one, so that it is never hidden. Battles from before
     * there were any have none, and play out as they did.
     */
    fun arrival(
        f: Ent,
        kind: String,
        first: UnitOrder?,
        path: List<IntArray>,
        taken: Set<Int> = emptySet(),
    ): IntArray? =
        exit(
            f,
            kind,
            first?.p?.firstOrNull()
                ?: first?.t?.let { byId[it] }?.let { intArrayOf(it.x, it.y) }
                ?: first?.g
                ?: path.firstOrNull(),
            taken,
            first != null,
        )

    /**
     * Free tile next to a factory, closest to where its vehicles are meant to go. [taken]: tiles
     * that something else planned will stand on.
     */
    fun exit(
        f: Ent,
        kind: String,
        rally: IntArray?,
        taken: Set<Int> = emptySet(),
        clear: Boolean = false,
    ): IntArray? {
        val fly = Data.T.getValue(kind).cls == "a"
        val g = if (high(kind)) air else gnd
        val to = rally ?: enemyHq(f.o) ?: intArrayOf(f.x, f.y)
        var best: IntArray? = null
        var bs = 1_000_000_000
        for (p in Hex.disc(f.x, f.y, 2)) {
            if (!inside(p[0], p[1])) continue
            val k = key(p[0], p[1])
            if (
                k in taken ||
                    g[k] != 0 ||
                    (clear && (gnd[k] != 0 || air[k] != 0)) ||
                    !walk(k, fly) ||
                    (t[k] == Tile.WATER && !fly)
            )
                continue
            // an aircraft does not come out over a building or a power station, its own factory
            // least of all: it would sit on the roof, hard to see and hard to pick
            if (high(kind)) {
                val o = gnd[k]
                if (o < 0 || (o > 0 && byId[o]?.let { Data.T.getValue(it.t).cls == "s" } == true))
                    continue
            }
            val sc =
                dist(p[0], p[1], f.x, f.y) * 100 +
                    (if (t[k] == Tile.PAD) 30 else 0) +
                    dist(p[0], p[1], to[0], to[1])
            if (sc < bs) {
                bs = sc
                best = p
            }
        }
        return best ?: if (clear) exit(f, kind, rally, taken) else null
    }

    fun enemyHq(pid: Int): IntArray? {
        var b: IntArray? = null
        var d = 1_000_000_000
        val me = s.ents.firstOrNull { it.t == "hq" && it.o == pid }
        for (e in s.ents) if (e.t == "hq" && s.players[e.o].team != s.players[pid].team) {
            val q = if (me != null) dist(me, e) else 0
            if (q < d) {
                d = q
                b = intArrayOf(e.x, e.y)
            }
        }
        return b
    }

    fun spawn(kind: String, o: Int, x: Int, y: Int): Ent {
        val e = Ent(s.nextId++, kind, o, x, y)
        e.hp = stats(e).hp
        e.sh = stats(e).shield
        s.ents.add(e)
        byId[e.id] = e
        layer(e)[key(x, y)] = e.id
        return e
    }

    // --- turn start: orders ---
    fun begin(bundle: Map<Int, Orders>) {
        val n = s.players.size
        s.tick = 0
        told.clear()
        for (i in 0 until n) {
            val pid = (i + s.turn) % n
            val o = bundle[pid] ?: continue
            val p = s.players[pid]
            if (!p.alive) continue
            if (o.quit) {
                eliminate(pid)
                s.ents = ArrayList(s.ents.filter { !it.dead })
                continue
            }
            for ((id, up) in o.ups) {
                val e = byId[id] ?: continue
                if (e.o != pid || !canUpgrade(e, up)) continue
                val u = Data.up(e.t, up)!!
                if (p.energy < u.cost) continue
                p.energy -= u.cost
                val a = stats(e)
                val hp0 = a.hp
                val sh0 = a.shield
                e.up.add(up)
                e.stats = null
                val b = stats(e)
                e.hp += b.hp - hp0
                e.sh += b.shield - sh0
                ev.add(Ev("upgrade", e.id))
            }
            for ((kind, x, y) in
                o.builds) { // only its owner can use a pad, so nobody can be beaten to one
                if (!canPlace(pid, kind, x, y) || p.energy < Data.T.getValue(kind).cost) continue
                p.energy -= Data.T.getValue(kind).cost
                p.built++
                ev.add(Ev("build", spawn(kind, pid, x, y).id))
            }
            for (id in o.units.keys.sorted()) {
                val e = byId[id] ?: continue
                val u = o.units.getValue(id)
                if (e.o != pid) continue
                tell(e, u)
                if ((u.special || u.strike != null) && specialReady(e)) startSpecial(e, u.strike, p)
                if (
                    u.make != null &&
                        u.make in Data.VEHICLES &&
                        whyNot(pid, e, u.make) == "" &&
                        p.energy >= Data.T.getValue(u.make).cost
                ) {
                    val to = arrival(e, u.make, u.first, e.path)
                    if (to != null) {
                        p.energy -= Data.T.getValue(u.make).cost
                        p.built++
                        val v = spawn(u.make, pid, to[0], to[1])
                        v.path = ArrayList(e.path.map { it.copyOf() })
                        u.first?.let { tell(v, it) }
                        ev.add(Ev("build", v.id))
                    }
                }
            }
            // last, so that a new pad is there to build on from the next turn
            val laid = ArrayList<Pair<Int, Int>>()
            val owns = LinkedHashMap<Int, Pair<String, Int>>()
            for ((x, y) in o.pads) {
                val g = grow(pid, x, y, laid) ?: continue
                if (p.energy < g.cost) continue
                p.energy -= g.cost
                laid.add(x to y)
                owns[key(x, y)] = g.zone
                ev.add(Ev("pad", 0, planeX(x, y), planeY(y), x, y, pid))
            }
            if (owns.isNotEmpty()) {
                s.pads.putAll(owns)
                map = map.withPads(owns)
                t = map.t
            }
        }
        occupancy()
        updateVision()
    }

    /** Where a unit goes, what it attacks or follows, or the tile it fires at. */
    private fun tell(e: Ent, u: UnitOrder) {
        if (u.p != null) {
            e.path =
                ArrayList(
                    u.p.take(24).filter { inside(it[0], it[1]) }.map { intArrayOf(it[0], it[1]) }
                )
            e.rt = ArrayList()
            e.wt = 0
            e.tgt = 0
            e.g = null
        }
        if (u.t != null) {
            e.tgt = u.t
            e.g = null
            e.rt = ArrayList()
            if (u.p == null) e.path = ArrayList()
        }
        if (u.g != null && inside(u.g[0], u.g[1])) {
            e.g = intArrayOf(u.g[0], u.g[1])
            e.tgt = 0
            e.path = ArrayList()
            e.rt = ArrayList()
        }
    }

    private fun startSpecial(e: Ent, strike: IntArray?, p: Player) {
        val d = Data.SPECIALS.getValue(e.t)
        if (d.id == "orbital") {
            val c = orbitalCost(e)
            if (strike == null || p.energy < c || !inside(strike[0], strike[1])) return
            p.energy -= c
            s.strikes.add(Strike(strike[0], strike[1], e.id, e.o))
            ev.add(
                Ev(
                    "paint",
                    e.id,
                    planeX(strike[0], strike[1]),
                    planeY(strike[1]),
                    strike[0],
                    strike[1],
                )
            )
        }
        if (d.id == "over") {
            e.sh += 50
            ev.add(Ev("over", e.id))
        }
        e.sp = 1
        e.sc = d.cd + 1
    }

    // --- one step of the action phase ---
    fun step(): List<Ev> {
        ev = ArrayList()
        hits.clear()
        occupancy()
        // who goes first alternates, so nobody always wins the race for a tile
        val order = if (s.turn % 2 != 0) s.ents else s.ents.asReversed()
        for (e in order) {
            if (e.rev > 0) e.rev--
            if (e.slow > 0) e.slow--
            burn(e)
            if (e.stun > 0) {
                e.stun--
                continue
            }
            if (type(e).speed != 0.0) move(e)
            if (stats(e).heal != 0.0) heal(e)
            if (stats(e).w != null) fight(e)
            if (e.sp != 0 && e.t == "mech") shockwave(e)
        }
        for (n in s.nodes) if (!n.body.dead) burn(n.body)
        projectiles()
        burning()
        for (k in s.strikes) orbital(k)
        applyHits()
        capture()
        repair()
        story?.step()
        if (s.tick % 3 == 0) updateVision()
        s.tick++
        return ev
    }

    /** After the last step: income, cooldowns, clean-up. */
    fun end() {
        ev = ArrayList()
        s.players.forEachIndexed { i, p -> p.energy += income(i) }
        s.strikes = ArrayList()
        for (e in s.ents) {
            val m = stats(e).shield
            e.sh = min(m, max(0.0, e.sh) + m * 0.25) // shields recover a quarter each turn
            e.sp = 0
            if (e.sc > 0) e.sc--
            if (e.tgt != 0 && !byId.containsKey(e.tgt)) e.tgt = 0
            if (e.g != null && type(e).speed != 0.0) e.g = null
        }
        wards()
        s.turn++
        s.tick = 0
        occupancy()
        story?.end()
        updateVision()
    }

    /**
     * Shield generators put a shield on the buildings around them, their own included, on top of
     * what those have. More than one do no more than the strongest.
     */
    private fun wards() {
        val on = s.ents.filter { !it.dead && it.stun == 0 && stats(it).ward > 0 }
        if (on.isNotEmpty())
            for (q in s.ents) if (!q.dead && type(q).cls == "s")
                q.sh +=
                    on.filter { teamOf(it) == teamOf(q) && dist(it, q) <= stats(it).healR }
                        .maxOfOrNull { stats(it).ward } ?: 0.0
    }

    /** Whether a vehicle of this kind could be put on a tile right now. */
    fun free(kind: String, x: Int, y: Int): Boolean {
        val fly = Data.T.getValue(kind).cls == "a"
        return inside(x, y) && walk(key(x, y), fly) && gnd[key(x, y)] == 0 && air[key(x, y)] == 0
    }

    /** A vehicle that a scenario brings in. */
    fun arrive(kind: String, pid: Int, x: Int, y: Int) {
        ev.add(Ev("arrive", spawn(kind, pid, x, y).id, planeX(x, y), planeY(y), x, y, pid))
    }

    /** A team is out of the battle: everything it has goes with it. */
    fun out(team: Int) {
        s.players.indices.filter { s.players[it].team == team }.forEach(::eliminate)
        s.ents = ArrayList(s.ents.filter { !it.dead })
    }

    // --- movement ---
    private fun pace(e: Ent): Double {
        var v = stats(e).speed / (Data.ACTION * Data.TPS)
        if (e.sp != 0 && e.t == "hover") v *= 1.7
        if (e.slow > 0) v *= 0.45
        return v
    }

    private fun move(e: Ent) {
        if (e.nx >= 0) {
            val was = e.pr
            e.pr += pace(e)
            if (was < 0.5 && e.pr >= 0.5) {
                e.x = e.nx
                e.y = e.ny
            } // it counts as being on the next tile from halfway on
            if (e.pr < 1) return
            val carry = e.pr - 1
            e.fx = e.x
            e.fy = e.y
            e.nx = -1
            e.ny = -1
            e.pr = 0.0
            val here = key(e.x, e.y)
            if (t[here] == Tile.TELE && e.rt.isNotEmpty() && e.rt[0] == map.tele[here]) warp(e)
            if (next(e)) e.pr = min(carry, 0.4)
            return
        }
        next(e)
    }

    /**
     * Steps through a teleporter, unless something is standing at the far end. A friend there makes
     * room, and one that wants through the other way changes places.
     */
    private fun warp(e: Ent) {
        val k = e.rt[0]
        val g = layer(e)
        val here = key(e.x, e.y)
        val q = byId[g[k]]?.takeIf { it !== e }
        if (q != null) {
            if (!friend(q.id, e)) return
            if (q.nx >= 0 || q.rt.firstOrNull() != here || q.stun > 0) {
                aside(q, e)
                return
            }
            through(q, here)
        } else if (g[k] != 0) return
        through(e, k)
        g[here] = q?.id ?: g[here]
    }

    private fun through(e: Ent, k: Int) {
        ev.add(Ev("warp", e.id, planeX(e.x, e.y), planeY(e.y), k % w, k / w, e.o))
        e.rt.removeAt(0)
        e.x = k % w
        e.fx = e.x
        e.y = (k - e.x) / w
        e.fy = e.y
        layer(e)[k] = e.id
    }

    private fun friend(id: Int, e: Ent): Boolean {
        val b = byId[id] ?: return false
        return type(b).cls != "s" && teamOf(b) == teamOf(e)
    }

    /** Picks the next tile. True if the unit is on its way. */
    private fun next(e: Ent): Boolean {
        val g = layer(e)
        val gx: Int
        val gy: Int
        var reach = 0
        if (e.g != null) return false
        if (e.tgt != 0) {
            val tg = byId[e.tgt]
            if (tg == null || tg.dead) {
                e.tgt = 0
                e.rt = ArrayList()
                return false
            }
            val wp = stats(e).w
            val own = teamOf(tg) == teamOf(e)
            if (!own && wp != null && spots(teamOf(e), tg) && inReach(e, wp, tg)) {
                e.rt = ArrayList()
                return settle(e, g)
            }
            gx = tg.x
            gy = tg.y
            reach = 1
            if (own && dist(e.x, e.y, gx, gy) <= 1) {
                e.rt = ArrayList()
                return settle(e, g)
            }
            if (e.rt.isNotEmpty() && (s.tick + e.id) % 12 == 0) e.rt = ArrayList()
        } else {
            while (e.path.isNotEmpty() && e.path[0][0] == e.x && e.path[0][1] == e.y) {
                e.path.removeAt(0)
                e.rt = ArrayList()
            }
            if (e.path.isEmpty()) return settle(e, g)
            gx = e.path[0][0]
            gy = e.path[0][1]
            // someone friendly is parked on the last tile: next to them is close enough
            if (e.path.size == 1 && dist(e.x, e.y, gx, gy) == 1) {
                val b = g[key(gx, gy)]
                if (
                    b != 0 &&
                        b != e.id &&
                        (b < 0 ||
                            friend(b, e) &&
                                byId.getValue(b).nx < 0 &&
                                byId.getValue(b).path.isEmpty())
                ) {
                    e.path = ArrayList()
                    e.rt = ArrayList()
                    return settle(e, g)
                }
            }
        }
        if (e.rt.isEmpty()) {
            e.rt = route(e, gx, gy, reach, e.wt > 0)
            if (e.rt.isEmpty()) {
                if (e.tgt == 0 && e.wt == 0) e.path.removeAt(0)
                e.wt = 0
                return false
            }
        }
        val k = e.rt[0]
        val here = key(e.x, e.y)
        if (map.tele[here] == k && t[here] == Tile.TELE && dist(e.x, e.y, k % w, k / w) > 1) {
            warp(e)
            if (e.rt.firstOrNull() == k) return false
            return next(e)
        }
        val nx = k % w
        val ny = (k - nx) / w
        if (dist(e.x, e.y, nx, ny) != 1) {
            e.rt = ArrayList()
            return false
        }
        if (g[k] != 0 && g[k] != e.id && !clearing(e, k, g)) {
            wait(e, byId[g[k]], gx, gy, reach)
            return false
        }
        return go(e, nx, ny, g)
    }

    /** Whether the one on this tile is just leaving it, no slower than [e] comes in behind. */
    private fun clearing(e: Ent, k: Int, g: IntArray): Boolean {
        val b = byId[g[k]] ?: return false
        return b.nx >= 0 &&
            key(b.fx, b.fy) == k &&
            dist(b.nx, b.ny, e.x, e.y) > 1 && // not back past it
            pace(b) >= pace(e) &&
            s.ents.none { it.nx >= 0 && key(it.nx, it.ny) == k && high(it) == high(e) }
    }

    /**
     * The next tile is taken by [b]. Nobody goes through anybody: it waits a moment, then looks for
     * a way round. If that is no way at all, or a long one, a friend with nothing to do steps aside
     * and comes back, and of two that want past each other the later one gives way.
     */
    private fun wait(e: Ent, b: Ent?, gx: Int, gy: Int, reach: Int) {
        val mate = b != null && friend(b.id, e)
        if (++e.wt <= (if (mate && b!!.nx < 0) 3 else 8)) return
        e.wt = 1
        val round = route(e, gx, gy, reach, true)
        val far = round.isEmpty() || round.size > e.rt.size + 6
        if (far && mate && aside(b!!, e)) return
        e.rt = round
    }

    /** Has [q] make room for [e], if it can. */
    private fun aside(q: Ent, e: Ent): Boolean {
        if (q.nx >= 0 || q.stun > 0 || q.tgt != 0 || q.g != null) return false
        val idle = q.path.isEmpty()
        if (!idle && (q.wt == 0 || q.id < e.id)) return false
        val g = layer(q)
        val to =
            Hex.around(q.x, q.y)
                .filter {
                    inside(it[0], it[1]) &&
                        g[key(it[0], it[1])] == 0 &&
                        walk(key(it[0], it[1]), type(q).cls == "a")
                }
                .minByOrNull { if (key(it[0], it[1]) in e.rt) 1 else 0 } ?: return false
        if (idle) q.path = arrayListOf(intArrayOf(q.x, q.y))
        q.rt = ArrayList()
        return go(q, to[0], to[1], g)
    }

    private fun go(e: Ent, nx: Int, ny: Int, g: IntArray): Boolean {
        e.wt = 0
        if (e.rt.firstOrNull() == key(nx, ny)) e.rt.removeAt(0)
        e.fx = e.x
        e.fy = e.y
        e.nx = nx
        e.ny = ny
        e.pr = 0.0
        g[key(nx, ny)] = e.id
        return true
    }

    /** Two friends that end up on one tile: the one that can moves to a free tile next to it. */
    private fun settle(e: Ent, g: IntArray): Boolean {
        val fly = type(e).cls == "a"
        if (
            s.ents.none { q ->
                q !== e &&
                    !q.dead &&
                    q.x == e.x &&
                    q.y == e.y &&
                    q.nx < 0 &&
                    high(q) == high(e) &&
                    q.id < e.id
            }
        )
            return false
        for (p in Hex.around(e.x, e.y)) if (
            inside(p[0], p[1]) && g[key(p[0], p[1])] == 0 && walk(key(p[0], p[1]), fly)
        )
            return go(e, p[0], p[1], g)
        return false
    }

    /**
     * Shortest way over the tiles (A*). [crowd] takes units standing nearby for walls. Returns tile
     * keys.
     */
    fun route(e: Ent, gx: Int, gy: Int, reach: Int, crowd: Boolean): ArrayList<Int> {
        val n = w * h
        val fly = type(e).cls == "a"
        val g = layer(e)
        val start = key(e.x, e.y)
        val team = teamOf(e)
        val tele = map.tele
        val cost = IntArray(n) { 1_000_000_000 }
        val from = IntArray(n) { -1 }
        val done = BooleanArray(n)
        val hasTele = tele.isNotEmpty()
        fun hh(x: Int, y: Int) = if (hasTele) 0 else dist(x, y, gx, gy) * 10
        // among equally short ways, prefer the one closest to a straight line
        val ax = planeX(e.x, e.y)
        val ay = planeY(e.y)
        val bx = planeX(gx, gy) - ax
        val by = planeY(gy) - ay
        val bl = sqrt(bx * bx + by * by).let { if (it == 0.0) 1.0 else it }
        fun off(x: Int, y: Int) =
            min(3, Hex.round(abs((planeX(x, y) - ax) * by - (planeY(y) - ay) * bx) / bl))
        // a small binary heap of (estimate, tile); ties go to the lower tile number
        val open = ArrayList<IntArray>()
        fun less(a: IntArray, b: IntArray) = a[0] < b[0] || (a[0] == b[0] && a[1] < b[1])
        fun push(f: Int, k: Int) {
            open.add(intArrayOf(f, k))
            var i = open.size - 1
            while (i > 0) {
                val p = (i - 1) shr 1
                if (less(open[i], open[p])) {
                    val q = open[i]
                    open[i] = open[p]
                    open[p] = q
                    i = p
                } else break
            }
        }
        fun pop(): IntArray {
            val top = open[0]
            val last = open.removeAt(open.size - 1)
            if (open.isNotEmpty()) {
                open[0] = last
                var i = 0
                while (true) {
                    var c = 2 * i + 1
                    if (c >= open.size) break
                    if (c + 1 < open.size && less(open[c + 1], open[c])) c++
                    if (less(open[c], open[i])) {
                        val q = open[i]
                        open[i] = open[c]
                        open[c] = q
                        i = c
                    } else break
                }
            }
            return top
        }
        push(hh(e.x, e.y), start)
        cost[start] = 0
        var best = start
        var bestH = dist(e.x, e.y, gx, gy)
        var goal = -1
        while (open.isNotEmpty()) {
            val k = pop()[1]
            if (done[k]) continue
            done[k] = true
            val x = k % w
            val y = (k - x) / w
            val d = dist(x, y, gx, gy)
            if (g[k] == 0 || g[k] == e.id) {
                if (d < bestH) {
                    bestH = d
                    best = k
                }
                if (d <= reach) {
                    goal = k
                    break
                }
            } // can't stop where someone else stands
            fun try1(a: Int, c: Int) {
                if (!walk(a, fly)) return
                val o = g[a]
                var extra = 0
                if (o == -1) return
                if (o > 0 && o != e.id) {
                    val b = byId[o]
                    if (b != null && type(b).cls == "s") return
                    val mate = b != null && s.players[b.o].team == team
                    val leaving = mate && b!!.nx >= 0
                    if (crowd && !leaving && dist(e.x, e.y, a % w, a / w) <= 3) return
                    extra = if (leaving) 1 else 12
                }
                val v = cost[k] + c + extra
                if (v < cost[a]) {
                    cost[a] = v
                    from[a] = k
                    push(v + hh(a % w, a / w), a)
                }
            }
            for (p in Hex.around(x, y)) if (inside(p[0], p[1]))
                try1(key(p[0], p[1]), 10 + off(p[0], p[1]))
            tele[k]?.let { try1(it, 6) }
        }
        if (goal < 0) goal = best
        val out = ArrayList<Int>()
        var k = goal
        while (k != start && k >= 0) {
            out.add(k)
            k = from[k]
        }
        out.reverse()
        return out
    }

    // --- sight ---
    /** Clear if either of two lines a hair apart is clear, so A sees B exactly when B sees A. */
    fun los(ax: Int, ay: Int, bx: Int, by: Int): Boolean {
        var x0 = ax
        var y0 = ay
        var x1 = bx
        var y1 = by
        if (y0 > y1 || (y0 == y1 && x0 > x1)) {
            x0 = bx
            y0 = by
            x1 = ax
            y1 = ay
        }
        for (nudge in intArrayOf(1, -1)) {
            val l = Hex.line(x0, y0, x1, y1, nudge)
            if ((1 until l.size - 1).none { tile(l[it][0], l[it][1]) == Tile.ROCK }) return true
        }
        return false
    }

    private fun seenFrom(x: Int, y: Int, r: Int, through: Boolean): IntArray =
        seen.getOrPut((key(x, y) * 32 + r) * 2 + (if (through) 1 else 0)) {
            Hex.disc(x, y, r)
                .filter { inside(it[0], it[1]) && (through || los(x, y, it[0], it[1])) }
                .map { key(it[0], it[1]) }
                .toIntArray()
        }

    fun updateVision() {
        vis.clear()
        for (tm in teams) vis[tm] = ByteArray(w * h)
        for (e in s.ents) if (!e.dead) {
            val st = stats(e)
            val v = vis.getValue(teamOf(e))
            for (k in seenFrom(e.x, e.y, st.sight, "detect" in st.f || high(e))) v[k] = 1
        }
        for (n in s.nodes) if (n.owner >= 0) {
            val v = vis.getValue(s.players[n.owner].team)
            for (k in seenFrom(n.x, n.y, 3, false)) v[k] = 1
        }
        val veils = s.ents.filter { it.t == "hq" && "veil" in it.up }
        for (e in s.ents) {
            val ty = type(e)
            e.hid =
                ty.cls != "s" &&
                    !ty.arm &&
                    ((ty.cls == "g" && t[key(e.x, e.y)] == Tile.TREES) ||
                        "cloak" in stats(e).f ||
                        veils.any { q ->
                            teamOf(q) == teamOf(e) && dist(q, e) <= (if ("veil2" in q.up) 5 else 3)
                        })
            e.spot = HashMap()
        }
    }

    /**
     * Can this team see (and shoot at) it? This is what the rules go by. The answer for something
     * hidden is worked out once and kept until sight is next worked out, so when it is asked
     * matters: only the rules may ask, in the same order on every device. Whoever just looks asks
     * [sees], which keeps nothing.
     */
    private fun spots(team: Int, e: Ent): Boolean =
        sees(team, e).also { r ->
            if (teamOf(e) != team && e.hid && e.rev <= 0)
                e.spot?.let { if (team !in it) it[team] = r }
        }

    /** The same for the screen, the bots and anyone else who only looks. Asking changes nothing. */
    fun sees(team: Int, e: Ent): Boolean {
        if (teamOf(e) == team) return true
        val v = vis[team] ?: return false
        if (v[key(e.x, e.y)].toInt() == 0) return false
        if (!e.hid || e.rev > 0) return true
        e.spot?.get(team)?.let {
            return it
        }
        var r = false
        val cloak = "cloak" in stats(e).f
        for (q in s.ents) if (!q.dead && teamOf(q) == team) {
            val d = dist(q, e)
            if (d <= (if (cloak) 1 else 2) || ("detect" in stats(q).f && d <= stats(q).sight)) {
                r = true
                break
            }
        }
        return r
    }

    /** Headquarters and A.R.M. units are so big that everyone always knows where they are. */
    fun shown(team: Int, e: Ent) = e.t == "hq" || type(e).arm || sees(team, e)

    // --- combat ---
    fun canHit(wp: Weapon, tg: Ent) = if (high(tg)) wp.hi else wp.lo

    fun inReach(e: Ent, wp: Weapon, tg: Ent): Boolean {
        val d = dist(e, tg)
        if (d > wp.range || d < wp.min) return false
        if (d == 0 && type(e).cls != type(tg).cls)
            return false // can't hit what hovers right above, or below
        return wp.ind || high(tg) || high(e) || los(e.x, e.y, tg.x, tg.y)
    }

    /**
     * The ordered target if possible, otherwise the closest, with a small preference for weak ones.
     * Whole numbers only.
     */
    private fun pick(e: Ent, wp: Weapon, skip: List<Int>?): Ent? {
        val team = teamOf(e)
        if (e.tgt != 0 && skip == null) {
            val tg = byId[e.tgt]
            if (
                tg != null &&
                    !tg.dead &&
                    teamOf(tg) != team &&
                    canHit(wp, tg) &&
                    spots(team, tg) &&
                    inReach(e, wp, tg)
            )
                return tg
        }
        var best: Ent? = null
        var bs = 1_000_000_000
        for (tg in s.ents) {
            if (
                tg.dead ||
                    teamOf(tg) == team ||
                    !canHit(wp, tg) ||
                    !inReach(e, wp, tg) ||
                    !spots(team, tg)
            )
                continue
            var sc =
                dist(e, tg) * 100 +
                    Hex.round(tg.hp / 5) +
                    (if (type(tg).cls == "s" && type(tg).w == null) 150 else 0) +
                    (if (skip != null && tg.id in skip) 400 else 0)
            if (wp.kind == "missile") sc = -type(tg).cost - (if (tg.t == "hq") 300 else 0)
            if (wp.area != 0)
                for (q in s.ents) if (q !== tg && !q.dead && dist(q, tg) <= wp.area)
                    sc += if (teamOf(q) == team) 0 else -40
            if (sc < bs) {
                bs = sc
                best = tg
            }
        }
        return best
    }

    private fun fight(e: Ent) {
        val st = stats(e)
        shoot(e, st.w!!, false)
        st.w2?.let { shoot(e, it, true) }
        if ("inter" in st.f) intercept(e)
    }

    private fun shoot(e: Ent, wp: Weapon, second: Boolean) {
        val wait = if (second) e.cd2 else e.cd
        if (wait > 0) {
            if (second) e.cd2-- else e.cd--
            return
        }
        if (type(e).still && e.nx >= 0) return
        var tg: Ent? = null
        val tx: Int
        val ty: Int
        val spot = e.g
        if (spot != null && wp.ind && wp.kind != "rocket") {
            tx = spot[0]
            ty = spot[1]
            val d = dist(e.x, e.y, tx, ty)
            if (d > wp.range || d < wp.min) return
        } else {
            if ((s.tick + e.id) % 2 != 0) return
            tg = pick(e, wp, null) ?: return
            tx = tg.x
            ty = tg.y
        }
        val reload =
            if (wp.cd >= 90) ticks * (wp.cd.toInt() / 100 + 1) - s.tick
            else
                Hex.round(wp.cd * Data.TPS * (if (e.sp != 0 && e.t == "spider") 0.5 else 1.0)) -
                    1 // 90 and up means once per turn, 190 every other turn, and so on
        if (second) e.cd2 = reload else e.cd = reload
        e.rev = 24
        var dmg = wp.dmg
        if (e.sp != 0 && e.t == "plasma") {
            dmg *= 2
            e.sp = 0
        }
        val f = stats(e).f
        val x = posX(e)
        val y = posY(e)
        val px = if (tg != null) posX(tg) else planeX(tx, ty)
        val py = if (tg != null) posY(tg) else planeY(ty)
        val d = dist(e.x, e.y, tx, ty)
        val ig = if ("ignite" in f || wp.kind == "fire") (if ("nap" in f) 2 else 1) else 0
        fun launch(time: Double, emp: Boolean = false) {
            s.projs.add(
                Proj(
                    s.nextId++,
                    e.o,
                    e.id,
                    wp.kind,
                    x,
                    y,
                    px,
                    py,
                    tx,
                    ty,
                    tg?.id ?: 0,
                    max(2, Hex.round(time)),
                    0,
                    dmg,
                    wp.area,
                    ig,
                    emp = emp,
                )
            )
        }
        ev.add(Ev("fire", e.id, px, py, w = wp.kind, tg = tg?.id ?: 0))
        when (wp.kind) {
            "laser" ->
                if ("cutter" in f) {
                    val l = Hex.line(e.x, e.y, tx, ty, 1)
                    val team = teamOf(e)
                    for (q in targets()) if (
                        !q.dead &&
                            teamOf(q) != team &&
                            canHit(wp, q) &&
                            l.any { it[0] == q.x && it[1] == q.y }
                    )
                        strike(e, q, dmg, e)
                } else strike(e, tg!!, dmg, e)
            "fist" -> launch(5.0)
            "shell" -> launch(d * 1.6)
            "bolt" -> launch(d * 1.3)
            "arty" -> launch(10.0 + d * 3)
            "fire" -> launch(8.0 + d * 3)
            "plasma" -> launch(12.0 + d * 3)
            "missile" -> launch(18 + d * 3.2, emp = "emp" in f)
            "rocket" -> { // each rocket prefers a target the volley hasn't picked yet
                val picked = ArrayList<Int>()
                for (i in 0 until wp.n) {
                    val q = if (i != 0) pick(e, wp, picked) ?: tg!! else tg!!
                    picked.add(q.id)
                    s.projs.add(
                        Proj(
                            s.nextId++,
                            e.o,
                            e.id,
                            wp.kind,
                            x,
                            y,
                            posX(q),
                            posY(q),
                            q.x,
                            q.y,
                            q.id,
                            max(2, Hex.round(6.0 + dist(e, q) * 3)),
                            i * 6,
                            dmg,
                            wp.area,
                            ig,
                            conc = "conc" in f,
                            aa = "aa" in f,
                        )
                    )
                }
            }
            "flame" -> flame(e, wp, tg!!, x, y, f)
        }
    }

    /** A direct hit, unless low cover makes it miss. */
    private fun strike(e: Ent?, tg: Ent, dmg: Double, from: Ent?): Boolean {
        var d = dmg
        if (e != null && !e.dead && "hunt" in stats(e).f && type(tg).cls == "a") d *= 1.6
        if (dodges(tg, from)) {
            ev.add(Ev("miss", tg.id))
            s.players[tg.o].dod++
            return false
        }
        hits.add(Hit(tg, d, e?.o ?: -1, false))
        return true
    }

    private fun dodges(tg: Ent, from: Ent?) =
        type(tg).cls == "g" &&
            t[key(tg.x, tg.y)] == Tile.COVER &&
            !(from != null && dist(from.x, from.y, tg.x, tg.y) <= 1) &&
            roll() < Data.DODGE

    private fun flame(e: Ent, wp: Weapon, tg: Ent, x: Double, y: Double, f: Set<String>) {
        val tx = posX(tg) - x
        val ty = posY(tg) - y
        val l = sqrt(tx * tx + ty * ty).let { if (it == 0.0) 1.0 else it }
        val team = teamOf(e)
        for (q in targets()) {
            if (
                q.dead ||
                    teamOf(q) == team ||
                    !canHit(wp, q) ||
                    dist(e, q) > wp.range ||
                    !spots(team, q) ||
                    (q !== tg && !inReach(e, wp, q))
            )
                continue
            val qx = posX(q) - x
            val qy = posY(q) - y
            val m = sqrt(qx * qx + qy * qy).let { if (it == 0.0) 1.0 else it }
            if (q !== tg && (qx * tx + qy * ty) / (m * l) < wp.cone) continue
            hits.add(Hit(q, wp.dmg, e.o, false))
            if ("nap" in f) ignite(q, e.o, 1)
        }
    }

    /** Everything a shot or a blast can hurt: units, buildings, and power stations that stand. */
    private fun targets() =
        if (s.cfg.rules.raze) s.ents + s.nodes.map { it.body }.filter { !it.dead } else s.ents

    private fun burn(e: Ent) {
        if (e.burn <= 0) return
        e.burn--
        if (e.burn % 10 == 0)
            hits.add(Hit(e, Data.BURN / 2 * (if (e.hot != 0) 2 else 1), e.bo, true))
    }

    private fun ignite(q: Ent, o: Int, heat: Int) {
        q.burn = max(q.burn, 60)
        q.bo = o
        q.hot = if (heat > 1) 1 else 0
    }

    /** A side's own fires do not burn its buildings, which cannot get out of the way. */
    private fun fireproof(e: Ent, by: Int) = type(e).cls == "s" && teamOf(e) == s.players[by].team

    /** Fires on the ground: anything standing in one catches fire. Flyers are safe. */
    private fun burning() {
        if (s.fires.isEmpty()) return
        for (f in s.fires) {
            f.t--
            if (f.t % 10 == 0)
                for (e in targets()) if (
                    !e.dead && e.x == f.x && e.y == f.y && !high(e) && !fireproof(e, f.o)
                )
                    ignite(e, f.o, f.h)
        }
        s.fires = ArrayList(s.fires.filter { it.t > 0 })
    }

    private fun setFire(x: Int, y: Int, o: Int, heat: Int) {
        if (!inside(x, y) || t[key(x, y)] == Tile.WATER || t[key(x, y)] == Tile.ROCK) return
        val f = s.fires.firstOrNull { it.x == x && it.y == y }
        if (f != null) {
            f.t = 80
            f.o = o
            f.h = heat
        } else s.fires.add(Fire(x, y, o, heat, 80))
    }

    /**
     * A laser with the Point Defence upgrade shoots down rockets nearby. Silo missiles are too
     * tough.
     */
    private fun intercept(e: Ent) {
        if (e.pd > 0) {
            e.pd--
            return
        }
        val team = teamOf(e)
        val x = posX(e)
        val y = posY(e)
        for (p in s.projs) {
            if (p.dead || p.k != "rocket" || p.wait > 0 || s.players[p.o].team == team) continue
            val q = p.t.toDouble() / p.total
            val a = p.sx + (p.x - p.sx) * q - x
            val b = p.sy + (p.y - p.sy) * q - y
            if (a * a + b * b > 12) continue
            p.dead = true
            e.pd = 12
            ev.add(Ev("pd", e.id))
            return
        }
    }

    private fun projectiles() {
        for (p in s.projs) {
            if (p.dead) continue
            if (p.wait > 0) {
                p.wait--
                continue
            }
            val tg = if (p.tg != 0) byId[p.tg] else null
            val homes = p.k == "shell" || p.k == "bolt" || p.k == "fist" || p.k == "rocket"
            if (homes && tg != null && !tg.dead) {
                p.x = posX(tg)
                p.y = posY(tg)
                p.cx = tg.x
                p.cy = tg.y
            }
            if (++p.t < p.total) continue
            p.dead = true
            val e = byId[p.by]
            val team = s.players[p.o].team
            ev.add(Ev("hit", 0, p.x, p.y, p.cx, p.cy, w = p.k, tg = if (homes) p.tg else 0))
            if (homes) {
                if (tg != null && !tg.dead) {
                    var d = p.dmg
                    if (p.aa && type(tg).cls == "a") d *= 2
                    val hit =
                        if (p.k == "rocket") {
                            hits.add(Hit(tg, d, p.o, false))
                            true
                        } else strike(e, tg, d, e)
                    if (hit && p.conc) tg.slow = 40
                }
                if (p.k == "rocket")
                    for (q in targets()) if (
                        q !== tg &&
                            !q.dead &&
                            teamOf(q) != team &&
                            dist(q.x, q.y, p.cx, p.cy) <= p.area
                    )
                        hits.add(Hit(q, p.dmg * 0.25, p.o, false))
                continue
            }
            for (q in
                targets()) { // lobbed weapons hit a place, not a unit, and everything there equally
                if (q.dead || teamOf(q) == team || high(q) || dist(q.x, q.y, p.cx, p.cy) > p.area)
                    continue
                hits.add(
                    Hit(
                        q,
                        if (p.k == "missile" && !(q.x == p.cx && q.y == p.cy)) p.dmg * 0.5
                        else p.dmg,
                        p.o,
                        false,
                    )
                )
                if (p.emp && q.t != "node") {
                    q.stun = 40
                    ev.add(Ev("emp", q.id))
                }
                if (p.ig != 0) ignite(q, p.o, p.ig)
            }
            if (p.ig != 0)
                for (c in Hex.disc(p.cx, p.cy, if (p.k == "fire") p.area else 0)) setFire(
                    c[0],
                    c[1],
                    p.o,
                    p.ig,
                )
        }
        if (s.projs.any { it.dead }) s.projs = ArrayList(s.projs.filter { !it.dead })
    }

    /** The Giant Mech's special: goes off as soon as an enemy is next to it. Hits friends too. */
    private fun shockwave(e: Ent) {
        val team = teamOf(e)
        if (s.ents.none { q -> !q.dead && teamOf(q) != team && dist(e, q) <= 1 && !high(q) }) return
        e.sp = 0
        ev.add(Ev("shock", e.id))
        for (q in targets()) {
            if (q === e || q.dead || high(q)) continue
            val d = dist(e, q)
            if (d <= 1) hits.add(Hit(q, if ("coil" in stats(e).f) 80.0 else 40.0, e.o, false))
            if (d <= 2 && teamOf(q) != team) q.slow = 60
        }
    }

    private fun orbital(k: Strike) {
        if (k.done) return
        val e = byId[k.by]
        val at = Hex.round(ticks * Data.ORBITAL.at)
        val held = e != null && !e.dead && dist(e.x, e.y, k.x, k.y) <= Data.ORBITAL.range
        val px = planeX(k.x, k.y)
        val py = planeY(k.y)
        if (s.tick >= 20 && !held) {
            k.done = true
            ev.add(Ev("lost", 0, px, py, o = k.o))
            return
        }
        if (s.tick == at - 14) ev.add(Ev("beam", 0, px, py))
        if (s.tick != at) return
        k.done = true
        ev.add(Ev("orbital", 0, px, py))
        for (q in targets()) {
            val d = dist(q.x, q.y, k.x, k.y)
            if (!q.dead && d <= Data.ORBITAL.radius)
                hits.add(
                    Hit(
                        q,
                        Data.ORBITAL.dmg * (if (d == 0) 1.0 else if (d == 1) 0.75 else 0.5),
                        k.o,
                        false,
                    )
                )
        } // friend or foe
    }

    private fun heal(e: Ent) {
        if ((s.tick + e.id) % 5 != 0) return
        val st = stats(e)
        val team = teamOf(e)
        for (q in s.ents) {
            if (
                q.dead ||
                    teamOf(q) != team ||
                    dist(e, q) > st.healR ||
                    q === e ||
                    // structures are repaired by their own rule: see [repair]
                    type(q).cls == "s"
            )
                continue
            val m = stats(q).hp
            if (q.hp >= m) continue
            val was = q.hp
            q.hp = min(m, q.hp + st.heal / 4)
            s.players[e.o].rep += q.hp - was
            if (s.tick % 10 < 5) weld(e, q)
        }
    }

    private fun siege(): Double {
        val n = s.turn - Data.SIEGE_TURN
        return if (!s.cfg.rules.siege || n <= 0) 1.0 else min(6.0, 1 + n * 0.07)
    }

    private fun applyHits() {
        val siege = siege()
        for (hit in hits) {
            val q = hit.q
            if (q.dead) continue
            var d =
                if (hit.fire) hit.raw
                else
                // armor takes a flat amount off every hit; fire ignores it
                max(1.0, hit.raw - stats(q).armor)
            if (type(q).cls == "s") d *= siege
            if (hit.by >= 0 && hit.by != q.o) s.players[hit.by].dmg += min(d, q.hp + max(0.0, q.sh))
            if (q.sh > 0) {
                val u = min(q.sh, d)
                q.sh -= u
                d -= u
                if (d <= 0) ev.add(Ev("shield", q.id))
            }
            q.hp -= d
            if (!hit.fire) ev.add(Ev("dmg", q.id))
            q.last = hit.by
            if (q.hp > 0 && !hit.fire) {
                if (
                    q.t == "drone" &&
                        q.nx < 0 &&
                        q.path.isEmpty() &&
                        q.sp == 0 &&
                        q.tgt == 0 &&
                        !capping(q)
                )
                    flee(q)
                if (q.t == "striker" && q.sp != 0) flee(q)
            }
        }
        for (q in s.ents) if (!q.dead && q.hp <= 0) kill(q, q.last)
        for (n in s.nodes) if (!n.body.dead && n.body.hp <= 0) {
            // rubble with nothing rebuilt on it is nothing to shoot at any more
            n.wreck = true
            n.body.dead = true
            n.body.hp = 0.0
            ev.add(Ev("wreck", n.body.id, planeX(n.x, n.y), planeY(n.y), n.x, n.y, n.owner))
        }
        if (s.ents.any { it.dead }) s.ents = ArrayList(s.ents.filter { !it.dead })
    }

    private fun capping(q: Ent) =
        s.nodes.any { n ->
            (n.owner < 0 || s.players[n.owner].team != teamOf(q)) && dist(q.x, q.y, n.x, n.y) == 1
        }

    /** Slips away from whatever is shooting, towards home. */
    private fun flee(q: Ent) {
        val hq = s.ents.firstOrNull { it.t == "hq" && it.o == q.o } ?: return
        if (dist(hq, q) < 2) return
        val l = Hex.line(q.x, q.y, hq.x, hq.y, 1)
        val to = l[min(4, l.size - 2)]
        if (!inside(to[0], to[1])) return
        q.path = arrayListOf(intArrayOf(to[0], to[1]))
        q.rt = ArrayList()
        q.tgt = 0
        if (q.t == "striker") q.sp = 0
    }

    private fun kill(q: Ent, by: Int) {
        q.dead = true
        q.hp = 0.0
        byId.remove(q.id)
        s.players[q.o].lost++
        if (by >= 0 && by != q.o) s.players[by].kills++
        ev.add(Ev("die", q.id, posX(q), posY(q), q.x, q.y, q.o, w = q.t))
        if (q.t == "hq") eliminate(q.o)
    }

    /** A player without an HQ is out: everything they own shuts down. */
    private fun eliminate(pid: Int) {
        if (!s.players[pid].alive) return
        s.players[pid].alive = false
        ev.add(Ev("out", o = pid))
        for (e in s.ents) if (e.o == pid && !e.dead) kill(e, -1)
        for (n in s.nodes) if (n.owner == pid) {
            n.owner = -1
            n.cap = 0
        }
        val left = s.players.filter { it.alive }.map { it.team }.distinct()
        if (left.size <= 1) s.over = left.firstOrNull() ?: -1
    }

    /**
     * Any vehicle next to a station that isn't its team's tries to take it. Enemies next to it hold
     * it up. While the side that has it still has a structure on its pads or a vehicle within two
     * tiles, it can't be taken: those have to go first, so a station never changes hands from under
     * its defenders.
     */
    private fun capture() {
        for ((i, n) in s.nodes.withIndex()) {
            var team = -1
            var who = -1
            var mixed = false
            for (e in s.ents) {
                if (e.dead || type(e).cls == "s" || dist(e.x, e.y, n.x, n.y) > 1) continue
                val tm = teamOf(e)
                if (team == -1) {
                    team = tm
                    who = e.o
                } else if (tm != team) mixed = true
            }
            val own = if (n.owner >= 0) s.players[n.owner].team else -1
            if (team < 0 || team == own) {
                if (n.cap > 0) n.cap--
                continue
            }
            if (mixed) continue
            val px = planeX(n.x, n.y)
            val py = planeY(n.y)
            if (own >= 0) {
                val g = guard(i)
                if (g != null) {
                    if (n.cap > 0) n.cap--
                    if (told.add(i)) ev.add(Ev("held", g.id, px, py, o = who, w = type(g).cls))
                    continue
                }
            }
            if (n.by != who) {
                n.by = who
                n.cap = 0
                if (n.owner >= 0) ev.add(Ev("capping", 0, px, py, o = n.owner))
            }
            if (++n.cap >= Data.CAPTURE_TICKS) {
                n.owner = who
                n.cap = 0
                n.by = -1
                ev.add(Ev("capture", 0, px, py, n.x, n.y, who))
            }
        }
    }

    /**
     * Every structure is repaired at the same pace whatever it is: a quarter of its full health a
     * turn for each thing of its side that repairs and has it in reach, more if that is upgraded
     * for it.
     */
    private fun repair() {
        for (q in s.ents) if (!q.dead && type(q).cls == "s" && q.hp < stats(q).hp)
            mend(q, menders(q))
        if (s.cfg.rules.raze) for (n in s.nodes) rebuild(n)
    }

    /** How fast a structure is being repaired: 1 for each at work on it, as they come. */
    private fun menders(q: Ent): Double {
        var pace = 0.0
        for (e in s.ents) {
            val st = stats(e)
            if (st.heal == 0.0 || e.dead || e.stun > 0 || teamOf(e) != teamOf(q)) continue
            if (dist(e, q) > st.healR) continue
            val one = st.heal / type(e).heal
            pace += one
            s.players[e.o].rep += one * stats(q).hp / MEND
            if (s.tick % 10 == 0) weld(e, q)
        }
        return pace
    }

    private fun weld(e: Ent, q: Ent) {
        ev.add(Ev("heal", q.id))
        if (e.t == "droid") ev.add(Ev("weld", e.id, posX(q), posY(q), q.x, q.y, tg = q.id))
    }

    /** However many work on it, nothing is made whole in less than a turn. */
    private fun mend(q: Ent, pace: Double) {
        val full = stats(q).hp
        q.hp = min(full, q.hp + min(pace, Data.REPAIR_TURNS) * full / MEND)
    }

    /**
     * A power station is repaired the same way, and at half the pace by any other vehicle of the
     * side that holds it that stands beside it; but not while an enemy vehicle does. One that was
     * shot to rubble works again once it is whole.
     */
    private fun rebuild(n: Node) {
        val q = n.body
        if (n.owner < 0 || q.hp >= stats(q).hp) return
        val near = s.ents.filter { !it.dead && type(it).cls != "s" && dist(it, q) <= 1 }
        if (near.any { teamOf(it) != teamOf(q) }) return
        val pace = menders(q) + near.count { stats(it).heal == 0.0 } * 0.5
        if (pace == 0.0) return
        mend(q, pace)
        q.dead = false
        if (n.wreck && q.hp >= stats(q).hp) {
            n.wreck = false
            ev.add(Ev("mended", q.id, planeX(n.x, n.y), planeY(n.y), n.x, n.y, n.owner))
        }
    }

    /**
     * What keeps a station with the side that has it: one of its structures on the station's pads,
     * or one of its vehicles within two tiles. Structures come first. Null if nothing does.
     */
    fun guard(i: Int): Ent? {
        val n = s.nodes[i]
        if (n.owner < 0) return null
        val team = s.players[n.owner].team
        var near: Ent? = null
        for (e in s.ents) {
            if (e.dead || teamOf(e) != team) continue
            if (type(e).cls == "s") {
                if (
                    map.zone[key(e.x, e.y)].let {
                        it != null && it.first == "node" && it.second == i
                    }
                )
                    return e
            } else if (near == null && dist(e.x, e.y, n.x, n.y) <= 2) near = e
        }
        return near
    }

    private val told =
        HashSet<Int>() // stations whose defence has been reported this turn; for messages only
}
