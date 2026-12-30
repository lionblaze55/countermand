/*
 * The plan for the coming turn: what it holds, the questions everything else asks about it, the
 * vehicles that are ordered but not there yet, and handing it in. The buttons that change it are
 * in Buttons.kt and the fingers in Touch.kt. The fields are under "the plan for the coming turn"
 * in GameScreen.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.sim.*

/**
 * One unit's orders while they are being planned. It holds what a [UnitOrder] holds, and becomes
 * one when the turn is handed in.
 */
internal class Draft(
    var p: List<IntArray>? = null,
    var t: Int? = null,
    var make: String? = null,
    var special: Boolean = false,
    var strike: IntArray? = null,
    var g: IntArray? = null,
)

/**
 * Everything planned for the coming turn: orders by unit, structures to place (which, and on which
 * tile), upgrades to buy (for which unit, and which one) and tiles to lay new pads on.
 */
internal class Plan(
    val units: HashMap<Int, Draft> = HashMap(),
    val builds: ArrayList<Triple<String, Int, Int>> = ArrayList(),
    val ups: ArrayList<Pair<Int, String>> = ArrayList(),
    val pads: ArrayList<Pair<Int, Int>> = ArrayList(),
) {
    fun copy() =
        Plan(
            HashMap(
                units.mapValues {
                    Draft(
                        it.value.p,
                        it.value.t,
                        it.value.make,
                        it.value.special,
                        it.value.strike,
                        it.value.g,
                    )
                }
            ),
            ArrayList(builds),
            ArrayList(ups),
            ArrayList(pads),
        )
}

internal fun GameScreen.type(e: Ent) = Data.T.getValue(e.t)

internal fun GameScreen.mine(e: Ent) = e.o == me

internal fun GameScreen.px(e: Ent) = sim.posX(e).toFloat()

internal fun GameScreen.pz(e: Ent) = sim.posY(e).toFloat()

private fun GameScreen.spent(): Int =
    plan.builds.sumOf { Data.T.getValue(it.first).cost } +
        plan.units.values.sumOf { d -> d.make?.let { Data.T.getValue(it).cost } ?: 0 } +
        plan.ups.sumOf { (id, u) -> sim.byId[id]?.let { Data.up(it.t, u)?.cost } ?: 0 } +
        plan.units.entries.sumOf { (id, d) ->
            if (d.strike != null) sim.byId[id]?.let { sim.orbitalCost(it) } ?: 0 else 0
        } +
        plan.pads.withIndex().sumOf { (i, p) ->
            sim.grow(me, p.first, p.second, plan.pads.take(i))?.cost ?: 0
        }

internal fun GameScreen.energy() = sim.s.players[me].energy - spent()

internal fun GameScreen.pending(id: Int) = plan.ups.filter { it.first == id }.map { it.second }

internal fun GameScreen.takenPads() = plan.builds.map { sim.key(it.second, it.third) }.toSet()

internal fun GameScreen.freePads(kind: String) =
    sim.map.zone.keys
        .sorted()
        .map { intArrayOf(it % sim.w, it / sim.w) }
        .filter { sim.canPlace(me, kind, it[0], it[1], takenPads()) }

/** What a new pad is called in the list of what to build, and where it can go at what price. */
internal const val PAD = "pad"
internal const val NO_ROOM = "No room beside your pads, or every place has its three new ones"

internal fun GameScreen.growth() = sim.growth(me, plan.pads)

internal fun GameScreen.change(f: () -> Unit) {
    if (toldBad) told = ""
    undo.add(plan.copy())
    if (undo.size > 60) undo.removeAt(0)
    f()
    plan.units.keys.removeAll { it < 0 && plan.units[-it]?.make == null }
} // the orders of a vehicle that was taken back

/**
 * Every vehicle ordered for the coming turn, standing where it will appear. It is a unit like any
 * other to whoever plans, and only to them: it can be picked and sent somewhere before it is built.
 * Its id is its factory's, negative, and so its orders are in the plan beside everyone else's. The
 * path it starts with is the factory's.
 */
internal fun GameScreen.coming(): Map<Int, Ent> {
    if (running || waiting() || edit != null || plan.units.values.none { it.make != null })
        return emptyMap()
    val l =
        plan.units.entries
            .filter { it.key > 0 && it.value.make != null }
            .sortedBy { it.key }
            .mapNotNull { (id, d) -> sim.byId[id]?.let { Triple(it, d.make!!, plan.units[-id]) } }
    fun at(p: List<IntArray>?) = p?.joinToString { "${it[0]},${it[1]}" }
    val key =
        "${sim.s.turn} $me ${plan.builds} " +
            l.joinToString { (f, kind, d) ->
                "${f.id} $kind ${at(pathOf(f))} ${at(d?.p)} ${d?.t} ${d?.g?.let { listOf(it) }.let(::at)}"
            }
    if (key != comingKey) {
        comingKey = key
        val taken = takenPads().toMutableSet()
        coming =
            l.mapNotNull { (f, kind, _) ->
                    sim.arrival(f, kind, first(f.id) ?: UnitOrder(), pathOf(f), taken)?.let {
                        newcomer(f, kind, pathOf(f), it).also { e -> taken.add(sim.key(e.x, e.y)) }
                    }
                }
                .associateBy { it.id }
    }
    return coming
}

internal fun GameScreen.newcomer(f: Ent, kind: String, path: List<IntArray>, at: IntArray) =
    Ent(-f.id, kind, f.o, at[0], at[1]).also {
        it.hp = sim.stats(it).hp
        it.sh = sim.stats(it).shield
        it.path = ArrayList(path)
    }

/** The orders a new vehicle was given itself, or null if it follows its factory's. */
internal fun GameScreen.first(factory: Int): UnitOrder? =
    plan.units[-factory]
        ?.takeIf { it.p != null || it.t != null || it.g != null }
        ?.let { UnitOrder(it.p, it.t, it.g) }

/** A unit by its id, on the board or on its way. */
internal fun GameScreen.ent(id: Int): Ent? = if (id < 0) coming()[id] else sim.byId[id]

internal fun GameScreen.units(): List<Ent> =
    coming().let { if (it.isEmpty()) sim.s.ents else sim.s.ents + it.values }

internal fun GameScreen.spot(e: Ent) =
    if (e.id < 0) view.screen(e.t, e.x, e.y) else view.screen(e.id)

/** Takes back the order for the new vehicle that is selected. */
fun GameScreen.takeBack() {
    val f = -selected
    if (f <= 0 || running || waiting()) return
    val d = plan.units[f] ?: return
    change { d.make = null }
    adding = false
    group.clear()
    selected = f
    ui("click")
}

internal fun GameScreen.heavyOrders() =
    plan.units.values.count { d -> d.make?.let { Data.T.getValue(it).arm } == true }

/** Locks the plan in: the bot plans too, and both play out together. */
fun GameScreen.execute() {
    if (running || sim.s.over != null || edit != null) return
    if (handTo != "") return
    val mineOrders = orders()
    // in a multiplayer battle the orders go to the host, and the turn starts when the host
    // sends everyone's back
    net?.let { n ->
        if (n.phase == "play") {
            if (!n.locked && sim.s.players[me].alive) {
                n.lock(mineOrders)
                ui("execute")
                placing = null
                aiming = false
                adding = false
                menu = ""
            }
        } else ui("deny")
        return
    }
    lockHere(mineOrders)
}

/** Takes these orders over as the plan, as if they had been given by hand: see [orders]. */
fun GameScreen.planAs(o: Orders) {
    fun draft(u: UnitOrder) = Draft(u.p, u.t, u.make, u.special, u.strike, u.g)
    val units = HashMap(o.units.mapValues { draft(it.value) })
    for ((id, u) in o.units) u.first
        ?.takeIf { it.p != null || it.t != null || it.g != null }
        ?.let { units[-id] = draft(it) }
    plan = Plan(units, ArrayList(o.builds), ArrayList(o.ups), ArrayList(o.pads))
}

internal fun GameScreen.orders() =
    Orders(
        plan.ups,
        plan.builds,
        plan.units
            .filterKeys { it > 0 }
            .mapValues { (id, d) ->
                UnitOrder(
                    d.p,
                    d.t,
                    d.g,
                    d.special,
                    d.strike,
                    d.make,
                    if (d.make != null) first(id) ?: UnitOrder() else null,
                )
            },
        pads = plan.pads.toList(),
    )

internal fun GameScreen.pathOf(e: Ent): List<IntArray> =
    plan.units[e.id].let { d -> d?.p ?: if (d?.t == null && d?.g == null) e.path else emptyList() }
