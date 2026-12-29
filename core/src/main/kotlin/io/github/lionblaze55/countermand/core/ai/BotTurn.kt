package io.github.lionblaze55.countermand.core.ai

import io.github.lionblaze55.countermand.core.ai.Bot.Companion.SIEGE
import io.github.lionblaze55.countermand.core.ai.Bot.Companion.SUPPORT
import io.github.lionblaze55.countermand.core.ai.Bot.Companion.WANTED
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.covers
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * One bot thinking about one turn. Each function decides one thing, for the units and the energy
 * that those before it have left; [plan] and [spend] have them in order of importance.
 */
internal class BotTurn(
    private val sim: Sim,
    private val pid: Int,
    /** "easy", "normal" or "hard". */
    private val diff: String,
    private val mem: BotMemory,
    private val rnd: Random,
    private val hq: Ent,
    private val foeHq: Ent,
) {
    private val lv = Bot.LEVEL[diff] ?: Bot.LEVEL.getValue("normal")
    private val s = sim.s
    private val me = s.players[pid]
    private val team = me.team
    private val calm = mem.calm && diff != "easy"

    // the orders so far
    private val ups = ArrayList<Pair<Int, String>>()
    private val builds = ArrayList<Triple<String, Int, Int>>()
    private val pads = ArrayList<Pair<Int, Int>>()
    private val drafts = HashMap<Int, Draft>()

    fun plan(): Orders {
        repairs()
        drones()
        droids()
        val goals = goals()
        retreat()
        stations(goals)
        areas()
        army()
        specials()
        spend()
        return done()
    }

    private class Draft(
        var p: List<IntArray>? = null,
        var t: Int? = null,
        var special: Boolean = false,
        var strike: IntArray? = null,
        var make: String? = null,
    )

    private fun done() =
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

    // what it knows
    private fun type(e: Ent) = Data.T.getValue(e.t)

    private fun d(ax: Int, ay: Int, bx: Int, by: Int) = Hex.dist(ax, ay, bx, by)

    private fun d(a: Ent, b: Ent) = d(a.x, a.y, b.x, b.y)

    private fun d(a: Ent, n: Node) = d(a.x, a.y, n.x, n.y)

    private fun value(e: Ent) =
        (if (type(e).cost != 0) type(e).cost else 300) *
            (0.4 + 0.6 * e.hp / type(e).hp) *
            (1 + e.up.size * 0.15)

    private val mine = s.ents.filter { it.o == pid }
    private val units = mine.filter { type(it).cls != "s" }
    private val factories = mine.filter { it.t == "factory" }
    private val foes = s.ents.filter { sim.teamOf(it) != team && sim.sees(team, it) }
    private val armed = foes.filter { type(it).w != null }

    private fun threat(x: Int, y: Int, r: Int) =
        armed.filter { d(it.x, it.y, x, y) <= r }.sumOf { value(it) }

    private val held = s.nodes.filter { it.owner == pid }

    private fun ally(n: Node) = n.owner >= 0 && s.players[n.owner].team == team

    /** Units that have their orders. */
    private val busy = HashSet<Int>()
    /** Pads that are spoken for. */
    private val taken = HashSet<Int>()
    /** Tiles somebody has been sent to. */
    private val aimed = HashSet<String>()
    private var cash = me.energy

    private fun ord(e: Ent) = drafts.getOrPut(e.id) { Draft() }

    private fun go(e: Ent, to: IntArray) {
        val o = ord(e)
        o.t = null
        o.p = listOf(to)
        busy.add(e.id)
    }

    private fun hit(e: Ent, tg: Ent) {
        val o = ord(e)
        o.p = null
        o.t = tg.id
        busy.add(e.id)
    }

    private fun free(x: Int, y: Int, kind: String) =
        sim.inside(x, y) &&
            sim.walk(sim.key(x, y), Data.T.getValue(kind).cls == "a") &&
            (sim.high(kind) || sim.gnd[sim.key(x, y)] != -1)

    /** A free tile at or near a place that no other unit has been sent to this turn. */
    private fun close(kind: String, x: Int, y: Int): IntArray {
        for (p in Hex.disc(x, y, 2).sortedBy { d(it[0], it[1], x, y) }) {
            val tag = "${sim.key(p[0], p[1])}${if (sim.high(kind)) 'a' else 'g'}"
            if (free(p[0], p[1], kind) && aimed.add(tag)) return p
        }
        return intArrayOf(x, y)
    }

    private fun close(e: Ent, x: Int, y: Int) = close(e.t, x, y)

    private val homeThreat = threat(hq.x, hq.y, 6)
    // with more energy than it can spend, a bot builds a bigger army from more factories
    private val rich = if (diff == "easy") 0 else min(6, me.energy / 1500)
    private val frontNode = held.minByOrNull { d(foeHq, it) }
    private val fx = frontNode?.x ?: hq.x
    private val fy = frontNode?.y ?: hq.y // the held station closest to the enemy, or home

    private fun spare() = units.filter { it.id !in busy && it.t !in SIEGE && it.t !in SUPPORT }

    private class Goal(val n: Node, val th: Double, val far: Int)

    /** Hurt units go and get repaired. */
    private fun repairs() {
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
    }

    /** Drones call a strike, or scout. */
    private fun drones() {
        for (e in units.filter { it.t == "drone" }) {
            if (strike(e)) continue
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
    }

    /** Calls an orbital strike, if there is something in reach of this drone that is worth one. */
    private fun strike(e: Ent): Boolean {
        val c = sim.orbitalCost(e)
        if (cash < c || !sim.specialReady(e)) return false
        var best: Ent? = null
        var bv = c * (if (diff == "easy") 2.3 else 1.3)
        for (f in foes) if (d(e, f) <= Data.ORBITAL.range) {
            var v = 0.0
            for (q in s.ents) {
                val dq = d(q, f)
                if (dq <= Data.ORBITAL.radius)
                    v +=
                        (if (sim.teamOf(q) == team) -1.5 else if (sim.sees(team, q)) 1.0 else 0.0) *
                            (if (q.t == "hq") 600.0 else value(q)) *
                            (1 - dq * 0.25) *
                            (if (type(q).speed != 0.0) 0.6 else 1.0)
            }
            if (v > bv) {
                bv = v
                best = f
            }
        }
        val at = best ?: return false
        drafts[e.id] = Draft(strike = intArrayOf(at.x, at.y))
        cash -= c
        busy.add(e.id)
        return true
    }

    /** Droids go to the wreck or the building that needs it most, or along behind the army. */
    private fun droids() {
        val sick = HashSet<Int>()
        for (e in units.filter { it.t == "droid" && it.id !in busy }) {
            val job =
                (held
                        .filter { it.wreck || it.body.hp < sim.stats(it.body).hp * 0.67 }
                        .map { it.body } +
                        mine.filter { it !== e && it.hp < sim.stats(it).hp * 0.7 })
                    .filter { it.id !in sick && threat(it.x, it.y, 3) < 250 }
                    .minByOrNull { d(e, it) + (if (it.t == "node") -4 else 0) }
            if (job != null) sick.add(job.id)
            val x = job?.x ?: fx
            val y = job?.y ?: fy
            if (d(e.x, e.y, x, y) > 1) go(e, close(e, x, y)) else busy.add(e.id)
        }
    }

    /** The power stations to take next, nearest and least defended first. */
    private fun goals(): List<Goal> {
        fun ours(n: Node) = d(hq, n) <= d(foeHq, n)
        return s.nodes
            .filter { !calm || ours(it) || s.turn > 14 }
            .filter { !ally(it) || (it.wreck && it.owner == pid) } // rubble needs repairing
            .map { Goal(it, threat(it.x, it.y, 4), d(hq, it)) }
            .sortedBy { it.far + it.th / 80 }
            // a big army goes for their base and leaves only a few to gather stations
            .take(if (units.size > lv.max) 3 else lv.cap)
    }

    /** Backs off from a stronger group (the easy level hasn't learned that). */
    private fun retreat() {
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
    }

    /**
     * Takes power stations with enough force for what is known to be there. Closest units first, so
     * nobody swaps places with a friend halfway.
     */
    private fun stations(goals: List<Goal>) {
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
                                free(it[0], it[1], e.t) && "${sim.key(it[0], it[1])}n" !in aimed
                            }
                            .minByOrNull { d(it[0], it[1], e.x, e.y) } ?: continue
                    aimed.add("${sim.key(sp[0], sp[1])}n")
                    go(e, sp)
                }
                force[n] = f + value(e)
            }
        }
    }

    /** In a scenario, an area somebody has to hold wants vehicles in it, whoever's goal it is. */
    private fun areas() {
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
    }

    /** The army: defend, hold a line, or push together. */
    private fun army() {
        val army = units.filter { it.id !in busy && it.t !in SUPPORT }
        val power = army.sumOf { value(it) }
        mem.seen = max(armed.filter { type(it).speed != 0.0 }.sumOf { value(it) }, mem.seen * 0.8)
        val need =
            max(250.0 + 45 * min(s.turn, 14), mem.seen) *
                lv.push *
                (if (calm) (if (s.turn < 16) 2.2 else 1.3) else 1.0) *
                (if (s.turn > 16) max(0.5, 1 - (s.turn - 16) * 0.03) else 1.0) *
                (1 - rich * 0.08)
        // what it is after: their base, unless a scenario asks for something else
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
            if (mem.push) push(army, power, need, prey) else hold(army)
        }
    }

    /** Everyone forward, as one group: towards [prey], by way of the stations on our half. */
    private fun push(army: List<Ent>, power: Double, need: Double, prey: Ent) {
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
                drafts[e.id] = Draft(p = emptyList()) // the fast ones wait for the slow ones
            else if (e.t in SIEGE && shell(e)) {} else if (!viaStation) hit(e, prey)
            else go(e, close(e, gx, gy))
        }
    }

    /** Waits at the front, shooting at what comes near. */
    private fun hold(army: List<Ent>) {
        for (e in army) {
            val tg = best(e, if (e.t in SIEGE) 7 else 4)
            if (tg != null) attack(e, tg)
            else if (e.t in SIEGE && shell(e)) {} else if (d(e.x, e.y, fx, fy) > 3)
                go(e, close(e, fx, fy))
        }
    }

    // agreeing on targets brings them down before they can shoot back
    private val picked = HashMap<Int, Int>()

    private fun pref(e: Ent, f: Ent) =
        (if (lv.focus) -min(4, picked[f.id] ?: 0) * 0.9 - (1 - f.hp / type(f).hp) * 1.5 else 0.0) +
            d(e, f) * (if (e.t in SIEGE) 0.4 else 1.0) +
            (if (e.t == "striker" && f.t in SIEGE) -5 else 0) +
            (if (e.t in SIEGE && type(f).cls == "s") -4 else 0) +
            (if (e.t == "hover" && f.t == "laser") 4 else 0) +
            (if (f.t == "hq" && d(e, f) < 5) -6 else 0)

    private fun best(e: Ent, r: Int) =
        foes
            .filter { d(e, it) <= r && sim.canHit(sim.stats(e).w!!, it) }
            .minByOrNull { pref(e, it) }

    /** Artillery with nothing better to do shoots at a station they hold, if one is near. */
    private fun shell(e: Ent): Boolean {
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

    private fun attack(e: Ent, tg: Ent) {
        picked[tg.id] = (picked[tg.id] ?: 0) + 1
        hit(e, tg)
    }

    /** Uses specials where there is somebody to use them on. */
    private fun specials() {
        for (e in units) if (
            e.t !in SUPPORT &&
                sim.specialReady(e) &&
                rnd.nextDouble() < lv.specials &&
                armed.any { d(it, e) <= (if (e.t == "spider") 7 else 4) } &&
                (e.t != "striker" || e.hp < 50)
        )
            ord(e).special = true
    }

    // --- spending ---
    private val keep = me.energy * lv.save

    private fun has(kind: String) = mine.count { it.t == kind } + builds.count { it.first == kind }

    private fun cost(kind: String) = Data.T.getValue(kind).cost

    /**
     * Builds a structure on the best free pad near a place. Defences go towards the enemy, the rest
     * away from them.
     */
    private fun place(kind: String, nx: Int, ny: Int): Boolean {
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

    private fun upgrade(e: Ent, ids: List<String>): Boolean {
        for (id in ids) {
            val u = Data.up(e.t, id) ?: continue
            if (ups.none { it.first == e.id } && sim.canUpgrade(e, id) && cash - u.cost >= keep) {
                ups.add(e.id to id)
                cash -= u.cost
                return true
            }
        }
        return false
    }

    private val flyers = foes.count { sim.high(it) }
    private val total = units.size

    /** What the energy goes into, most urgent first. */
    private fun spend() {
        if (has("factory") == 0) {
            place("factory", hq.x, hq.y)
            return
        }
        base()
        if (diff != "easy" && s.turn > (if (calm) 5 else 9)) shield()
        specialise()
        produce()
        expand()
        turrets()
        if (s.turn > (if (calm) 9 else 12) && has("silo") < 1 + s.turn / (if (calm) 10 else 20))
            place("silo", hq.x, hq.y)
        upgrades()
    }

    /**
     * Turrets when the base is in danger, and reactors where few stations are to be had or for a
     * side that means to sit it out.
     */
    private fun base() {
        if (homeThreat > 120 && has("laser") < 3) place("laser", hq.x, hq.y)
        if (
            diff != "easy" &&
                homeThreat < 80 &&
                units.size >= 3 &&
                has("reactor") <
                    (if (calm) (if (units.size >= 5 && cash >= 350) 3 else 0)
                    else if (held.size < 3 && s.turn > 7 && units.size >= 5) 1 else 0)
        )
            place("reactor", 2 * hq.x - foeHq.x, 2 * hq.y - foeHq.y)
        if (calm && s.turn > 11 && has("silo") == 0) place("silo", hq.x, hq.y)
    }

    /** A shield generator once there is something around it to shield. */
    private fun shield() {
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

    /** Decides what kind of factory each is going to be. */
    private fun specialise() {
        for (f in factories) {
            if (s.turn > 4 && "hangar" !in f.up && "arm" !in f.up)
                upgrade(
                    f,
                    listOf(
                        if (
                            // only one of the big vehicles at a time, so one fabricator will do
                            factories.none { "arm" in it.up } &&
                                ups.none { it.second == "arm" } &&
                                rnd.nextDouble() < 0.6
                        )
                            "arm"
                        else "hangar"
                    ),
                )
        }
    }

    /** One vehicle from each factory. */
    private fun produce() {
        var arm = if (mine.any { type(it).arm }) 1 else 0
        for (f in factories) {
            if (total >= lv.max + rich * 3) break
            val pending = ups.filter { it.first == f.id }.map { it.second }
            val weight = wants()
            val can =
                weight.keys.filter {
                    weight.getValue(it) > 0 &&
                        sim.whyNot(pid, f, it, pending, arm) == "" &&
                        cash - cost(it) >= (if (s.turn < 5) 0.0 else keep)
                }
            if (can.isEmpty()) continue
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
            o.p = listOf(close("tank", fx, fy))
            cash -= cost(kind)
            if (Data.T.getValue(kind).arm) arm = 1
        }
    }

    /** How much it would like each vehicle right now. */
    private fun wants(): Map<String, Double> =
        linkedMapOf(
            "tank" to (if (s.turn < 8) 3.0 else 1.6) + flyers * 1.5,
            "hover" to 2.0,
            "spider" to (if (units.count { it.t == "spider" } < 1 + total / 4.0) 2.4 else 0.3),
            "drone" to (if (units.any { it.t == "drone" }) 0.1 else if (cash > 500) 2.0 else 0.4),
            "droid" to
                (if (units.any { it.t == "droid" } || total < 5) 0.0
                else if (held.any { it.wreck }) 4.0
                else if (mine.any { it.hp < sim.stats(it).hp * 0.6 }) 0.8 else 0.0),
            "striker" to 2.0 + flyers,
            "mech" to 9.0,
            "plasma" to 5.0,
        )

    /** More factories, and a repair station. */
    private fun expand() {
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
    }

    /** Turrets at the stations it holds. */
    private fun turrets() {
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
    }

    /** Better versions of what it has, the most expensive first. */
    private fun upgrades() {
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
                    "hq" -> if (s.turn > 9) listOf("shield") else emptyList()
                    else -> WANTED[e.t] ?: emptyList()
                },
            )
        }
    }
}
