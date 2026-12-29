package io.github.lionblaze55.countermand.core.ai

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.covers
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * How a bot level plays. [save]: share of energy left unspent. [ups]: eagerness to upgrade. [push]:
 * how much stronger it wants to be before attacking. [cap]: stations it goes for at once. [max]:
 * army size it stops building at. [wary]: backs off from stronger groups. [group]: sends
 * reinforcements together. [focus]: agrees on targets.
 */
class Level(
    val save: Double,
    val ups: Double,
    val push: Double,
    val specials: Double,
    val cap: Int,
    val max: Int,
    val wary: Boolean,
    val group: Boolean,
    val focus: Boolean,
)

/** What a bot remembers between turns. One per bot, kept by whoever runs the match. */
class BotMemory {
    var seen = 0.0
    var push = false
    var wait = 0
    /** Sits tight: holds its own half, builds, and attacks late with everything. */
    var calm = false
}

/**
 * The computer opponent. It plays by the same rules and with the same orders as a person: it knows
 * where the bases and stations are, and otherwise only what its team can see. It runs on one device
 * and its orders are sent out like anyone else's, so it may use ordinary random numbers.
 *
 * Because of the random numbers it cannot be checked turn by turn like the rules; BotTest checks
 * instead that matches finish and that the levels rank in the right order.
 */
class Bot(private val rnd: Random = Random.Default) {
    companion object {
        val LEVEL =
            mapOf(
                "easy" to
                    Level(0.4, 0.2, 1.7, 0.1, 1, 6, wary = false, group = false, focus = false),
                "normal" to
                    Level(0.1, 0.6, 1.2, 0.6, 3, 14, wary = true, group = true, focus = false),
                "hard" to Level(0.0, 0.9, 1.0, 1.0, 4, 24, wary = true, group = true, focus = true),
            )
        /**
         * Extra (or missing) income per level. The lobby says so, nothing is hidden. "insane" plays
         * like hard with more income.
         */
        val BONUS = mapOf("easy" to -0.4, "normal" to -0.15, "hard" to 0.0, "insane" to 0.5)
        private val SIEGE = setOf("spider", "plasma")
        /** Vehicles that do not fight. */
        private val SUPPORT = setOf("drone", "droid")
        private val WANTED =
            mapOf( // upgrades in the order a bot buys them
                "droid" to listOf("arms"),
                "tank" to listOf("gun", "plate", "gun2", "over", "servo"),
                "hover" to listOf("shield", "nap", "turbo"),
                "spider" to listOf("he", "barrel", "plate"),
                "mech" to listOf("fist", "shield", "chest", "coil"),
                "plasma" to listOf("hot", "lens", "shield"),
                "laser" to listOf("focus", "shield", "cutter", "lens"),
                "incend" to listOf("clust", "nap", "shield"),
                "repair" to listOf("boost", "reach"),
                "silo" to listOf("heavy", "boost"),
                "reactor" to listOf("over"),
                "aegis" to listOf("cap", "reach"),
            )
    }

    private class Draft(
        var p: List<IntArray>? = null,
        var t: Int? = null,
        var special: Boolean = false,
        var strike: IntArray? = null,
        var make: String? = null,
    )

    /** One player's orders for this turn. */
    fun orders(sim: Sim, pid: Int, level: String, mem: BotMemory): Orders {
        val diff = if (level == "insane") "hard" else level
        val lv = LEVEL[diff] ?: LEVEL.getValue("normal")
        val s = sim.s
        val me = s.players[pid]
        val team = me.team
        val ups = ArrayList<Pair<Int, String>>()
        val builds = ArrayList<Triple<String, Int, Int>>()
        val pads = ArrayList<Pair<Int, Int>>()
        val drafts = HashMap<Int, Draft>()
        fun done() =
            Orders(
                ups,
                builds,
                drafts.mapValues { (_, d) ->
                    UnitOrder(
                        d.p,
                        d.t,
                        null,
                        d.special,
                        d.strike,
                        d.make,
                        if (d.make != null) UnitOrder() else null,
                    )
                },
                pads = pads,
            )
        val hq = s.ents.firstOrNull { it.o == pid && it.t == "hq" }
        if (hq == null || !me.alive) return done()
        fun type(e: Ent) = Data.T.getValue(e.t)
        fun high(e: Ent) = type(e).cls == "a" && !type(e).low
        fun d(ax: Int, ay: Int, bx: Int, by: Int) = Hex.dist(ax, ay, bx, by)
        fun d(a: Ent, b: Ent) = d(a.x, a.y, b.x, b.y)
        fun d(a: Ent, n: Node) = d(a.x, a.y, n.x, n.y)
        fun value(e: Ent) =
            (if (type(e).cost != 0) type(e).cost else 300) *
                (0.4 + 0.6 * e.hp / type(e).hp) *
                (1 + e.up.size * 0.15)

        val mine = s.ents.filter { it.o == pid }
        val units = mine.filter { type(it).cls != "s" }
        val factories = mine.filter { it.t == "factory" }
        val foes = s.ents.filter { sim.teamOf(it) != team && sim.sees(team, it) }
        val armed = foes.filter { type(it).w != null }
        val foeHq =
            s.ents.filter { it.t == "hq" && sim.teamOf(it) != team }.minByOrNull { d(it, hq) }
                ?: return done()
        fun threat(x: Int, y: Int, r: Int) =
            armed.filter { d(it.x, it.y, x, y) <= r }.sumOf { value(it) }
        val held = s.nodes.filter { it.owner == pid }
        fun ally(n: Node) = n.owner >= 0 && s.players[n.owner].team == team
        val busy = HashSet<Int>()
        val taken = HashSet<Int>()
        val aimed = HashSet<String>()
        var cash = me.energy
        fun ord(e: Ent) = drafts.getOrPut(e.id) { Draft() }
        fun go(e: Ent, to: IntArray) {
            val o = ord(e)
            o.t = null
            o.p = listOf(to)
            busy.add(e.id)
        }
        fun hit(e: Ent, tg: Ent) {
            val o = ord(e)
            o.p = null
            o.t = tg.id
            busy.add(e.id)
        }
        fun free(x: Int, y: Int, air: Boolean) =
            sim.inside(x, y) &&
                sim.walk(sim.key(x, y), air) &&
                (air || sim.gnd[sim.key(x, y)] != -1)
        /** A free tile at or near a place that no other unit has been sent to this turn. */
        fun close(air: Boolean, x: Int, y: Int): IntArray {
            for (p in Hex.disc(x, y, 2).sortedBy { d(it[0], it[1], x, y) }) {
                val tag = "${sim.key(p[0], p[1])}${if (air) 'a' else 'g'}"
                if (free(p[0], p[1], air) && aimed.add(tag)) return p
            }
            return intArrayOf(x, y)
        }
        fun close(e: Ent, x: Int, y: Int) = close(type(e).cls == "a", x, y)
        val homeThreat = threat(hq.x, hq.y, 6)
        // with more energy than it can spend, a bot builds a bigger army from more factories
        val rich = if (diff == "easy") 0 else min(6, me.energy / 1500)
        val frontNode = held.minByOrNull { d(foeHq, it) }
        val fx = frontNode?.x ?: hq.x
        val fy = frontNode?.y ?: hq.y // the held station closest to the enemy, or home

        // hurt units go and get repaired
        val shops = mine.filter { it.t == "repair" }
        if (shops.isNotEmpty()) {
            for (e in units) {
                val shop = shops.minBy { d(e, it) }
                val f = e.hp / sim.stats(e).hp
                if (e.t != "drone" && (f < 0.4 || (f < 0.85 && d(e, shop) <= 2))) {
                    if (d(e, shop) > 2) go(e, close(e, shop.x, shop.y)) else busy.add(e.id)
                }
            }
        }

        // drones: call a strike, or scout
        for (e in units.filter { it.t == "drone" }) {
            val c = sim.orbitalCost(e)
            if (cash >= c && sim.specialReady(e)) {
                var best: Ent? = null
                var bv = if (diff == "easy") 700.0 else 380.0
                for (f in foes) if (d(e, f) <= Data.ORBITAL.range) {
                    var v = 0.0
                    for (q in s.ents) {
                        val dq = d(q, f)
                        if (dq <= Data.ORBITAL.radius)
                            v +=
                                (if (sim.teamOf(q) == team) -1.5
                                else if (sim.sees(team, q)) 1.0 else 0.0) *
                                    (if (q.t == "hq") 600.0 else value(q)) *
                                    (1 - dq * 0.25) *
                                    (if (type(q).speed != 0.0) 0.6 else 1.0)
                    }
                    if (v > bv) {
                        bv = v
                        best = f
                    }
                }
                if (best != null) {
                    drafts[e.id] = Draft(strike = intArrayOf(best.x, best.y))
                    cash -= c
                    busy.add(e.id)
                    continue
                }
            }
            val spot = s.nodes.filter { !ally(it) }.minByOrNull { d(e, it) }
            if (spot != null && rnd.nextDouble() < 0.8) go(e, close(e, spot.x, spot.y))
            else {
                val l = max(1, d(foeHq, hq))
                go(
                    e,
                    close(
                        e,
                        Hex.round(foeHq.x + (hq.x - foeHq.x).toDouble() / l * 5),
                        Hex.round(foeHq.y + (hq.y - foeHq.y).toDouble() / l * 5),
                    ),
                )
            } // watch their base from a distance
        }

        // droids: to the wreck or the building that needs it most, or along behind the army
        val sick = HashSet<Int>()
        for (e in units.filter { it.t == "droid" && it.id !in busy }) {
            val job =
                (held.filter { it.wreck || it.body.hp < 200 }.map { it.body } +
                        mine.filter { it !== e && it.hp < sim.stats(it).hp * 0.7 })
                    .filter { it.id !in sick && threat(it.x, it.y, 3) < 250 }
                    .minByOrNull { d(e, it) + (if (it.t == "node") -4 else 0) }
            if (job != null) sick.add(job.id)
            val x = job?.x ?: fx
            val y = job?.y ?: fy
            if (d(e.x, e.y, x, y) > 1) go(e, close(e, x, y)) else busy.add(e.id)
        }

        // take power stations: enough force for what is known to be there
        fun spare() = units.filter { it.id !in busy && it.t !in SIEGE && it.t !in SUPPORT }
        class Goal(val n: Node, val th: Double, val far: Int)
        val calm = mem.calm && diff != "easy"
        fun ours(n: Node) = d(hq, n) <= d(foeHq, n)
        val goals =
            s.nodes
                .filter { !calm || ours(it) || s.turn > 14 }
                .filter { !ally(it) || (it.wreck && it.owner == pid) } // rubble needs repairing
                .map { Goal(it, threat(it.x, it.y, 4), d(hq, it)) }
                .sortedBy { it.far + it.th / 80 }
                // a big army goes for their base and leaves only a few to gather stations
                .take(if (units.size > lv.max) 3 else lv.cap)
        // don't walk into a stronger group alone (the easy level hasn't learned that)
        if (lv.wary && homeThreat < 80)
            for (e in units) if (e.id !in busy && !type(e).arm) {
                val th = threat(e.x, e.y, 5)
                val own =
                    units.filter { d(it, e) <= 4 }.sumOf { value(it) } +
                        mine
                            .filter { type(it).w != null && type(it).cls == "s" && d(it, e) <= 4 }
                            .sumOf { value(it) * 0.7 }
                if (th > own * 1.5 && d(e, hq) > 4) go(e, close(e, fx, fy))
            }
        // closest units first, so nobody swaps places with a friend halfway
        if (homeThreat < 250) {
            class Pick(val e: Ent, val g: Goal, val v: Double)
            val picks = ArrayList<Pick>()
            goals.take(1 + ceil(s.turn / 3.0).toInt()).forEachIndexed { i, g ->
                for (e in spare()) picks.add(Pick(e, g, d(e, g.n) / type(e).speed + i * 0.35))
            }
            val force = HashMap<Node, Double>()
            for (p in picks.sortedBy { it.v }) {
                val e = p.e
                val n = p.g.n
                val th = p.g.th
                val f = force[n] ?: 0.0
                if (
                    e.id in busy ||
                        (f > 0 && f > th * 1.2) ||
                        (type(e).arm && th < 100 && s.turn > 8)
                )
                    continue
                val tg =
                    (if (th > 0)
                        armed
                            .filter { d(it, n) <= 4 && sim.canHit(sim.stats(e).w!!, it) }
                            .minByOrNull { d(it, e) }
                    else null)
                        // what stands on its pads has to go before it can be taken
                        ?: foes
                            .filter { q ->
                                type(q).cls == "s" &&
                                    q.t != "hq" &&
                                    sim.map.zone[sim.key(q.x, q.y)].let {
                                        it != null && it.first == "node" && s.nodes[it.second] === n
                                    } &&
                                    sim.canHit(sim.stats(e).w!!, q)
                            }
                            .minByOrNull { d(it, e) }
                if (tg != null && d(e, n) < 6) hit(e, tg)
                else {
                    val sp =
                        Hex.around(n.x, n.y)
                            .filter {
                                free(it[0], it[1], type(e).cls == "a") &&
                                    "${sim.key(it[0], it[1])}n" !in aimed
                            }
                            .minByOrNull { d(it[0], it[1], e.x, e.y) } ?: continue
                    aimed.add("${sim.key(sp[0], sp[1])}n")
                    go(e, sp)
                }
                force[n] = f + value(e)
            }
        }

        // in a scenario, an area somebody has to hold wants vehicles in it, whoever's goal it is
        for (a in sim.story?.areas() ?: emptyList()) {
            val there = units.count { a.covers(it.x, it.y) }
            for (e in spare().sortedBy { d(it.x, it.y, a.x, a.y) }.take(4)) {
                val tg =
                    armed
                        .filter { a.covers(it.x, it.y) && sim.canHit(sim.stats(e).w!!, it) }
                        .minByOrNull { d(it, e) }
                if (tg != null) hit(e, tg)
                else if (a.covers(e.x, e.y)) {
                    ord(e).p = emptyList()
                    busy.add(e.id)
                } else if (there < 4) go(e, close(e, a.x, a.y))
            }
        }

        // the army: defend, hold a line, or push together
        val army = units.filter { it.id !in busy && it.t !in SUPPORT }
        val power = army.sumOf { value(it) }
        mem.seen = max(armed.filter { type(it).speed != 0.0 }.sumOf { value(it) }, mem.seen * 0.8)
        val need =
            max(250.0 + 45 * min(s.turn, 14), mem.seen) *
                lv.push *
                (if (calm) (if (s.turn < 16) 2.2 else 1.3) else 1.0) *
                (if (s.turn > 16) max(0.5, 1 - (s.turn - 16) * 0.03) else 1.0) *
                (1 - rich * 0.08)
        // agreeing on targets brings them down before they can shoot back
        val picked = HashMap<Int, Int>()
        fun pref(e: Ent, f: Ent) =
            (if (lv.focus) -min(4, picked[f.id] ?: 0) * 0.9 - (1 - f.hp / type(f).hp) * 1.5
            else 0.0) +
                d(e, f) * (if (e.t in SIEGE) 0.4 else 1.0) +
                (if (e.t == "striker" && f.t in SIEGE) -5 else 0) +
                (if (e.t in SIEGE && type(f).cls == "s") -4 else 0) +
                (if (e.t == "hover" && f.t == "laser") 4 else 0) +
                (if (f.t == "hq" && d(e, f) < 5) -6 else 0)
        fun best(e: Ent, r: Int) =
            foes
                .filter { d(e, it) <= r && sim.canHit(sim.stats(e).w!!, it) }
                .minByOrNull { pref(e, it) }
        /** Artillery with nothing better to do shoots at a station they hold, if one is near. */
        fun shell(e: Ent): Boolean {
            if (!s.cfg.rules.raze || diff == "easy") return false
            val n =
                s.nodes
                    .filter {
                        it.owner >= 0 &&
                            !ally(it) &&
                            !it.body.dead &&
                            d(e, it) <= sim.stats(e).w!!.range + 1 &&
                            sim.sees(team, it.body)
                    }
                    .minByOrNull { d(e, it) } ?: return false
            hit(e, n.body)
            return true
        }
        fun attack(e: Ent, tg: Ent) {
            picked[tg.id] = (picked[tg.id] ?: 0) + 1
            hit(e, tg)
        }
        // what the army is after: their base, unless a scenario asks for something else
        val prey =
            sim.story?.targets(team)?.filter { sim.shown(team, it) }?.minByOrNull { d(it, hq) }
                ?: foeHq
        if (homeThreat > 80) {
            mem.push = false
            for (e in army) if (d(e, hq) < 13) {
                val tg =
                    armed
                        .filter { d(it, hq) <= 7 && sim.canHit(sim.stats(e).w!!, it) }
                        .minByOrNull { pref(e, it) }
                if (tg != null) attack(e, tg) else go(e, close(e, hq.x, hq.y))
            }
        } else if (army.isNotEmpty()) {
            if (power > need) mem.push = true
            if (power < need * 0.4) mem.push = false
            if (mem.push) {
                // on the way to their base, take back the stations they hold on our half first
                val step =
                    s.nodes
                        .filter { it.owner >= 0 && !ally(it) && d(hq, it) < d(foeHq, hq) }
                        .minByOrNull { d(hq, it) }
                val viaStation = step != null && power < need * 1.4 && s.turn < 25
                val gx = if (viaStation) step!!.x else prey.x
                val gy = if (viaStation) step!!.y else prey.y
                val mid =
                    army
                        .map { d(it.x, it.y, gx, gy) }
                        .sorted()
                        .take(10)
                        .average() // where the head of the army is; the rest catches up as it can
                val late = army.filter { d(it, hq) < 5 && d(it.x, it.y, gx, gy) > mid + 4 }
                val wait = lv.group && late.size < army.size && late.sumOf { value(it) } < 300
                for (e in army) {
                    val tg = best(e, 6)
                    if (wait && e in late) {
                        if (d(e.x, e.y, fx, fy) > 3) go(e, close(e, fx, fy))
                    } // reinforcements leave in groups
                    else if (tg != null) attack(e, tg)
                    else if (mid - d(e.x, e.y, gx, gy) > 3.5)
                        drafts[e.id] =
                            Draft(p = emptyList()) // the fast ones wait for the slow ones
                    else if (e.t in SIEGE && shell(e)) {} else if (!viaStation) hit(e, prey)
                    else go(e, close(e, gx, gy))
                }
            } else
                for (e in army) {
                    val tg = best(e, if (e.t in SIEGE) 7 else 4)
                    if (tg != null) attack(e, tg)
                    else if (e.t in SIEGE && shell(e)) {} else if (d(e.x, e.y, fx, fy) > 3)
                        go(e, close(e, fx, fy))
                }
        }
        for (e in units) if (
            e.t !in SUPPORT &&
                sim.specialReady(e) &&
                rnd.nextDouble() < lv.specials &&
                armed.any { d(it, e) <= (if (e.t == "spider") 7 else 4) } &&
                (e.t != "striker" || e.hp < 50)
        )
            ord(e).special = true

        // --- spending ---
        val keep = me.energy * lv.save
        fun has(kind: String) = mine.count { it.t == kind } + builds.count { it.first == kind }
        fun cost(kind: String) = Data.T.getValue(kind).cost
        /**
         * Builds a structure on the best free pad near a place. Defences go towards the enemy, the
         * rest away from them.
         */
        fun place(kind: String, nx: Int, ny: Int): Boolean {
            if (cash < cost(kind)) return false
            var b: IntArray? = null
            var bs = 1e9
            for (k in sim.map.zone.keys.sorted()) {
                val x = k % sim.w
                val y = k / sim.w
                if (!sim.canPlace(pid, kind, x, y, taken)) continue
                val q =
                    d(x, y, nx, ny) * 10 +
                        d(x, y, foeHq.x, foeHq.y) *
                            (if (Data.T.getValue(kind).w == null || kind == "silo") -1 else 1) +
                        rnd.nextDouble() * 4
                if (q < bs) {
                    bs = q
                    b = intArrayOf(x, y)
                }
            }
            if (b == null) {
                // no pad left there: with energy to spare it buys one, to build on next turn
                val g =
                    if (diff == "easy" || pads.isNotEmpty()) null
                    else
                        sim.growth(pid)
                            .filter { it.value.cost <= (if (rich > 0) cash / 3 else 200) }
                            .minByOrNull { (k, g) ->
                                g.cost / 10 + d(k % sim.w, k / sim.w, nx, ny) * 10
                            }
                if (g != null && cash - g.value.cost >= keep) {
                    pads.add(g.key % sim.w to g.key / sim.w)
                    cash -= g.value.cost
                }
                return false
            }
            taken.add(sim.key(b[0], b[1]))
            builds.add(Triple(kind, b[0], b[1]))
            cash -= cost(kind)
            return true
        }
        fun upgrade(e: Ent, ids: List<String>): Boolean {
            for (id in ids) {
                val u = Data.up(e.t, id) ?: continue
                if (
                    ups.none { it.first == e.id } && sim.canUpgrade(e, id) && cash - u.cost >= keep
                ) {
                    ups.add(e.id to id)
                    cash -= u.cost
                    return true
                }
            }
            return false
        }
        if (has("factory") == 0) {
            place("factory", hq.x, hq.y)
            return done()
        }
        if (homeThreat > 120 && has("laser") < 3) place("laser", hq.x, hq.y)
        // reactors where few stations are to be had, or for a side that means to sit it out
        if (
            diff != "easy" &&
                s.cfg.rules.modern &&
                homeThreat < 80 &&
                units.size >= 3 &&
                has("reactor") <
                    (if (calm) (if (units.size >= 5 && cash >= 350) 3 else 0)
                    else if (held.size < 3 && s.turn > 7 && units.size >= 5) 1 else 0)
        )
            place("reactor", 2 * hq.x - foeHq.x, 2 * hq.y - foeHq.y)
        if (calm && s.turn > 11 && has("silo") == 0) place("silo", hq.x, hq.y)
        // a shield generator once there is something around it to shield
        if (diff != "easy" && s.cfg.rules.modern && s.turn > (if (calm) 5 else 9)) {
            fun walls(x: Int, y: Int) =
                mine
                    .filter { type(it).cls == "s" && d(it.x, it.y, x, y) <= 2 }
                    .sumOf { if (it.t == "hq") 400 else type(it).cost }
            val at =
                (held.map { it.x to it.y } + (hq.x to hq.y))
                    .filter { (x, y) -> mine.none { it.t == "aegis" && d(it.x, it.y, x, y) <= 3 } }
                    .maxByOrNull { (x, y) -> walls(x, y) }
            if (
                at != null &&
                    walls(at.first, at.second) >= (if (calm) 500 else 900) &&
                    (cash >= cost("aegis") + (if (calm) 100 else 200))
            )
                place("aegis", at.first, at.second)
        }
        val flyers = foes.count { high(it) }
        val total = units.size
        var arm = if (mine.any { type(it).arm }) 1 else 0
        // first decide what kind of factory it is going to be
        factories.forEachIndexed { i, f ->
            if (s.turn > 4 && "hangar" !in f.up && "arm" !in f.up)
                upgrade(
                    f,
                    listOf(
                        if (i % 2 != 0) "hangar"
                        else if (rnd.nextDouble() < 0.7) "arm" else "hangar"
                    ),
                )
        }
        for (f in factories) {
            if (total >= lv.max + rich * 3) break
            val pending = ups.filter { it.first == f.id }.map { it.second }
            val weight =
                linkedMapOf(
                    "tank" to (if (s.turn < 8) 3.0 else 1.6),
                    "hover" to 2.0,
                    "spider" to
                        (if (units.count { it.t == "spider" } < 1 + total / 4.0) 2.4 else 0.3),
                    "drone" to
                        (if (units.any { it.t == "drone" }) 0.1 else if (s.turn > 2) 2.0 else 0.5),
                    "droid" to
                        (if (!s.cfg.rules.modern || units.any { it.t == "droid" } || total < 5) 0.0
                        else if (held.any { it.wreck }) 4.0
                        else if (mine.any { it.hp < sim.stats(it).hp * 0.6 }) 0.8 else 0.0),
                    "striker" to 2.0 + flyers,
                    "mech" to 9.0,
                    "plasma" to 5.0,
                )
            val can =
                weight.keys.filter {
                    weight.getValue(it) > 0 &&
                        sim.whyNot(pid, f, it, pending, arm) == "" &&
                        cash - cost(it) >= (if (s.turn < 5) 0.0 else keep)
                }
            if (can.isEmpty()) continue
            // an A.R.M. unit is worth waiting a turn or two for
            if (
                diff != "easy" &&
                    arm == 0 &&
                    "arm" in f.up &&
                    cash < 400 &&
                    cash > 200 &&
                    ++mem.wait < 3
            )
                continue
            mem.wait = 0
            var r = rnd.nextDouble() * can.sumOf { weight.getValue(it) }
            var kind = can[0]
            for (q in can) {
                r -= weight.getValue(q)
                if (r <= 0) {
                    kind = q
                    break
                }
            }
            val o = ord(f)
            o.make = kind
            o.p = listOf(close(false, fx, fy))
            cash -= cost(kind)
            if (Data.T.getValue(kind).arm) arm = 1
        }
        if (
            s.turn > 3 &&
                has("factory") < 2 + (if (diff == "hard" && s.turn > 14) 1 else 0) + rich / 2 &&
                held.size >= 2 &&
                diff != "easy"
        ) {
            if (rich > 0) place("factory", fx, fy) else place("factory", hq.x, hq.y)
        } // on a long front, at the front
        if (
            s.turn > 6 &&
                held.size >= 2 &&
                (has("repair") == 0 ||
                    (rich > 0 &&
                        has("repair") < 3 &&
                        mine.none { it.t == "repair" && d(it.x, it.y, fx, fy) < 10 }))
        )
            place("repair", fx, fy)
        if (
            s.turn > 4 &&
                held.isNotEmpty() &&
                rnd.nextDouble() < (if (calm) 0.9 else 0.5) &&
                has("laser") + has("rocket") + has("incend") <
                    (if (calm) 2 + s.turn / 3.0 else min(5.0, 1 + s.turn / 8.0))
        ) {
            val g =
                held
                    // a side that sits tight puts something at every station first
                    .sortedBy { n ->
                        if (!calm) 0
                        else
                            mine.count {
                                type(it).w != null && type(it).cls == "s" && d(it, n) <= 2
                            }
                    }
                    .take(if (calm) 2 else held.size)
                    .sortedWith(
                        compareByDescending<Node> { threat(it.x, it.y, 6) }.thenBy { d(foeHq, it) }
                    )[0] // the station in most danger
            place(
                if (flyers > 1) "rocket"
                else listOf("laser", "laser", "rocket", "incend").random(rnd),
                g.x,
                g.y,
            )
        }
        if (s.turn > (if (calm) 9 else 12) && has("silo") < 1 + s.turn / (if (calm) 10 else 20))
            place("silo", hq.x, hq.y)
        for (e in mine.sortedByDescending { type(it).cost }) {
            if (
                rnd.nextDouble() > lv.ups * (if (rich > 0) 1.0 else 0.6) ||
                    e.up.size >= 4 ||
                    e.hp < sim.stats(e).hp * 0.5
            )
                continue
            upgrade(
                e,
                when (e.t) {
                    "striker" -> listOf("twin", "shield", if (flyers > 0) "hunt" else "plate")
                    "rocket" -> listOf("shield", "n1", "n2", if (flyers > 0) "aa" else "conc")
                    "drone" -> if (s.turn > 8) listOf("link") else emptyList()
                    "factory" -> if (s.turn > 7) listOf("react") else emptyList()
                    "hq" -> if (s.turn > 9) listOf("react", "shield") else emptyList()
                    else -> WANTED[e.t] ?: emptyList()
                },
            )
        }
        return done()
    }
}
