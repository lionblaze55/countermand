/*
 * What the player has planned, drawn on the ground: the way each unit will go, what it attacks,
 * pads a structure may go on. Nothing here changes the plan.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Kind
import io.github.lionblaze55.countermand.core.data.Part
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.Rgb
import io.github.lionblaze55.countermand.core.gfx.ghost
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin

/** What the player has planned, drawn on the ground. */
internal fun GameScreen.marks() {
    val v = view
    val yellow = Renderer.YELLOW
    // pads a waiting structure may go on, and structures already planned
    val blink = 0.75f + 0.25f * sin(time * 5)
    if (placing == PAD) {
        for ((k, g) in growth()) if (g.cost <= energy())
            v.hexDash(k % sim.w, k / sim.w, yellow, blink)
    } else placing?.let { kind -> for (p in freePads(kind)) v.hexDash(p[0], p[1], yellow, blink) }
    for ((x, y) in plan.pads) newPad(x, y, yellow)
    for ((kind, x, y) in plan.builds) v.ghost(kind, x, y, me)
    // orders: a broken line to where each unit is going with a ring there, and brackets on what
    // it attacks or follows
    for ((seat, o) in allied) {
        val c = v.col(seat)
        for ((x, y) in o.pads) newPad(x, y, c)
        for ((kind, x, y) in o.builds) v.ghost(kind, x, y, seat)
        for (e in sim.s.ents) if (e.o == seat) {
            val u = o.units[e.id]
            val way = u?.p ?: e.path
            val f = u?.first
            val n =
                u?.make?.let { kind ->
                    sim.arrival(e, kind, f, way)?.let { newcomer(e, kind, way, it) }
                }
            if (n != null) {
                v.ghost(n.t, n.x, n.y, seat, yaw = facing(n))
                route(n, f?.p, f?.t, f?.g, c, 0.4f)
            }
            if (n == null || f?.p != null || f?.t != null || f?.g != null)
                route(e, u?.p, u?.t, u?.g, c, 0.4f)
        }
    }
    for (e in coming().values) v.ghost(e.t, e.x, e.y, me, yaw = facing(e))
    for (e in units()) if (mine(e)) {
        // the way out of a factory is drawn by the vehicle that takes it, if there is one
        val d = plan.units[e.id]
        if (e.t != "factory" || first(e.id) != null || !coming().containsKey(-e.id))
            route(e, d?.p, d?.t, d?.g, yellow, if (e.id == selected) 1f else 0.6f)
        if (e.id != selected && e.id in group)
        // picked together with the selected one
        v.dashRing(px(e), pz(e), 0.6f, 0.06f, Renderer.ORB, 0.75f, 10)
    }
    // special abilities switched on for this turn, and orbital strikes that have their tile
    for ((id, d) in plan.units) {
        val e = sim.byId[id] ?: continue
        if (d.special) v.dashRing(px(e), pz(e), 0.62f, 0.07f, Renderer.ORB, 0.9f, 12)
        d.strike?.let { t ->
            v.reach(t[0], t[1], Data.ORBITAL.radius, 0, Renderer.ORB, 0.9f, 0.14f)
            v.line(
                px(e),
                pz(e),
                Hex.planeX(t[0], t[1]).toFloat(),
                Hex.planeY(t[1]).toFloat(),
                0.14f,
                Renderer.ORB,
                0.8f,
                true,
            )
            v.reticle(wx(Hex.planeX(t[0], t[1])), 0.2f, wx(Hex.planeY(t[1])), 1.4f, Renderer.ORB)
        }
    }
    // where the orbital strike being aimed may go
    if (aiming)
        ent(selected)?.let { e ->
            v.reach(e.x, e.y, Data.ORBITAL.range, 0, Renderer.ORB, 0.9f, 0.1f)
        }
    if (firing)
        ent(selected)?.let { e ->
            lobber(e)?.let { w -> v.reach(e.x, e.y, w.range, w.min, Renderer.RED, 0.9f, 0.1f) }
        }
    // the way being drawn right now, or a way with one of its stops held under the finger: as
    // the unit would really go
    val from = ent(dragUnit)
    val to = dragTo
    if (from != null && to != null && moved) {
        val old = plan.units[from.id]?.p
        val f = fingers.values.firstOrNull()
        val t =
            if (dragStop >= 0 || from.t == "factory" || f == null) null
            else targetAt(crew(), f.x, f.y)
        val p =
            if (t != null) emptyList()
            else if (dragStop >= 0) pathOf(from).mapIndexed { i, w -> if (i == dragStop) to else w }
            else if (adding && !old.isNullOrEmpty()) old + to else listOf(to)
        draw(from, way(from, p, t, 0), Renderer.ORB, 0.95f, 0.22f)
    }
}

/**
 * What a scenario is about, marked on the ground: areas to hold, and what has to be destroyed or
 * protected. Green is ours to look after, red is theirs. An enemy vehicle shows only while it is
 * seen; buildings stay where they are, so those always do.
 */
internal fun GameScreen.goals() {
    val story = sim.story ?: return
    for ((i, g) in story.plot.goals.withIndex()) {
        if (story.done[i] || sim.s.over != null) continue
        if (g.kind == Kind.AREA)
            place(g, if (story.team(g) == team) Renderer.YELLOW else Renderer.RED, 0.8f)
        val e = story.mark(g).takeIf { Part.UNIT in g.kind.parts } ?: continue
        val ours = sim.teamOf(e) == team
        if (e.dead || !(ours || type(e).cls == "s" || sim.shown(team, e))) continue
        view.reticle(
            wx(px(e)),
            0.2f,
            wx(pz(e)),
            1.5f,
            if (ours) Renderer.GREEN else Renderer.RED,
            0.8f,
        )
    }
}

/** A pad that is planned: the tile filled in, with a firm edge. */
private fun GameScreen.newPad(x: Int, y: Int, color: Rgb) {
    view.tile(x, y, Rgb.of(0.75f, 0.75f, 0.78f), 0.55f)
    view.hexDash(x, y, color, 0.95f)
}

/** Where a new vehicle looks: along its way, or at the nearest enemy headquarters. */
private fun GameScreen.facing(e: Ent): Float {
    val d = plan.units[e.id]
    val to =
        (d?.p ?: if (d?.t == null && d?.g == null) e.path else null)?.firstOrNull()
            ?: d?.t?.let { sim.byId[it] }?.let { intArrayOf(it.x, it.y) }
            ?: d?.g
            ?: sim.enemyHq(e.o)
            ?: return 0f
    return atan2(
        (Hex.planeX(to[0], to[1]) - px(e)).toFloat(),
        (Hex.planeY(to[1]) - pz(e)).toFloat(),
    )
}

/**
 * The way a unit would go: every tile of it, which of them are stops, and how many it gets along
 * this turn.
 */
internal class Way(val pts: List<IntArray>, val stops: Set<Int>, val reach: Int)

/**
 * Works out the way along these stops, or up to where it can fire at (or follow) a target. For a
 * factory: the way its new vehicle takes. Kept in [slot] until something about it changes.
 */
internal fun GameScreen.way(e: Ent, path: List<IntArray>, tg: Ent?, slot: Int = e.id): Way {
    val d = plan.units[e.id]
    val factory = e.t == "factory"
    val extra = if (mine(e)) pending(e.id) else emptyList()
    val key =
        "${sim.s.turn} ${e.id} ${e.x},${e.y} ${path.joinToString { "${it[0]},${it[1]}" }} ${tg?.let { "${it.id} ${it.x},${it.y}" }} $extra ${d?.special} ${d?.make} ${first(e.id) != null}"
    ways[slot]?.let { if (it.first == key) return it.second }
    val q =
        Ent(
            if (factory || e.id < 0) 0 else e.id,
            if (factory) d?.make ?: "tank" else e.t,
            e.o,
            e.x,
            e.y,
        )
    if (!factory) q.up.addAll(e.up + extra)
    val pts = arrayListOf(intArrayOf(e.x, e.y))
    val stops = HashSet<Int>()
    fun go(x: Int, y: Int, near: Int) {
        for (k in sim.route(q, x, y, near, false)) pts.add(intArrayOf(k % sim.w, k / sim.w))
        q.x = pts.last()[0]
        q.y = pts.last()[1]
    }
    if (factory)
        sim.exit(e, q.t, path.firstOrNull())?.let {
            pts.add(it)
            q.x = it[0]
            q.y = it[1]
        }
    if (tg != null) {
        go(tg.x, tg.y, 1)
        val w = sim.stats(q).w
        if (w != null && sim.teamOf(tg) != sim.teamOf(e)) {
            val i =
                pts.indexOfFirst {
                    q.x = it[0]
                    q.y = it[1]
                    sim.inReach(q, w, tg)
                }
            if (i >= 0) while (pts.size > i + 1) pts.removeAt(pts.size - 1)
        }
    } else
        for (p in path) {
            go(p[0], p[1], 0)
            stops.add(pts.size - 1)
        }
    var left =
        sim.stats(q).speed * sim.ticks / (Data.ACTION * Data.TPS) *
            (if (q.t == "hover" && d?.special == true) 1.7 else 1.0) + 0.5 + (if (factory) 1 else 0)
    var reach = 0 // halfway into a tile counts as there
    for (i in 1 until pts.size) {
        val far = if (Hex.dist(pts[i][0], pts[i][1], pts[i - 1][0], pts[i - 1][1]) > 1) 0 else 1
        if (far > left) break
        left -= far
        reach = i
    }
    return Way(pts, stops, if (factory && (d?.make == null || first(e.id) != null)) 0 else reach)
        .also { ways[slot] = key to it }
}

/**
 * Draws a way: a full line as far as this turn takes the unit, broken from there on, a ring where
 * it is then, one at every stop and one at the end.
 */
internal fun GameScreen.draw(e: Ent, w: Way, color: Rgb, bright: Float, wide: Float = 0.2f) {
    val v = view
    if (w.pts.size < 2) return
    fun x(i: Int) = if (i == 0) px(e) else Hex.planeX(w.pts[i][0], w.pts[i][1]).toFloat()
    fun y(i: Int) = if (i == 0) pz(e) else Hex.planeY(w.pts[i][1]).toFloat()
    var i = 0
    while (i < w.pts.size - 1) {
        var j = i + 1
        val dx = x(j) - x(i)
        val dy = y(j) - y(i)
        if (Hex.dist(w.pts[i][0], w.pts[i][1], w.pts[j][0], w.pts[j][1]) > 1) {
            i = j
            continue
        } // through a teleporter: no line across the map
        while (
            i > 0 &&
                j < w.pts.size - 1 &&
                j != w.reach &&
                abs(x(j + 1) - x(j) - dx) < 0.01f &&
                abs(y(j + 1) - y(j) - dy) < 0.01f
        ) j++ // straight on: one line
        val now = j <= w.reach
        v.line(
            x(i),
            y(i),
            x(j),
            y(j),
            if (now) wide else wide * 0.8f,
            color,
            if (now) bright else bright * 0.8f,
            !now,
        )
        i = j
    }
    val end = w.pts.size - 1
    if (w.reach in 1 until end) v.circle(x(w.reach), y(w.reach), 0.2f, 0.09f, color, bright)
    for (k in w.stops) if (k in 1 until end) v.circle(x(k), y(k), 0.16f, 0.07f, color, bright)
    v.circle(x(end), y(end), 0.3f, 0.09f, color, bright)
}

internal fun GameScreen.allies() =
    net?.let { n -> sim.s.players.indices.any { n.ally(it) } } == true

/**
 * One unit's orders on the ground: where it goes with a ring at every stop, what it attacks or
 * follows, or the tile it fires at. What is not ordered anew carries on from last turn.
 */
internal fun GameScreen.route(
    e: Ent,
    p: List<IntArray>?,
    t: Int?,
    g: IntArray?,
    color: Rgb,
    bright: Float,
) {
    val v = view
    val path = p ?: if (t == null && g == null) e.path else null
    val tg = (t ?: if (p == null && g == null) e.tgt else 0).let { sim.byId[it] }
    val spot = g ?: if (p == null && t == null) e.g else null
    if ((type(e).speed != 0.0 || e.t == "factory") && path != null && path.isNotEmpty())
        draw(e, way(e, path, null), color, bright)
    if (tg != null && (sim.teamOf(tg) == team || sim.shown(team, tg))) {
        val c = if (sim.teamOf(tg) == team) Renderer.GREEN else Renderer.RED
        if (type(e).speed != 0.0) draw(e, way(e, emptyList(), tg), color, bright)
        v.line(px(e), pz(e), px(tg), pz(tg), 0.1f, c, bright * 0.7f, true)
        v.reticle(wx(px(tg)), 0.2f, wx(pz(tg)), 1.25f, c, bright)
    }
    if (spot != null) {
        val x = Hex.planeX(spot[0], spot[1]).toFloat()
        val y = Hex.planeY(spot[1]).toFloat()
        v.line(px(e), pz(e), x, y, 0.12f, Renderer.RED, bright, true)
        v.reticle(wx(x), 0.2f, wx(y), 1.2f, Renderer.RED, bright)
    }
}
