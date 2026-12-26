package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.gfx.BoardRenderer
import io.github.lionblaze55.countermand.core.gfx.Gl
import io.github.lionblaze55.countermand.core.gfx.Mat4
import io.github.lionblaze55.countermand.core.gfx.Models
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** One line in a menu: something to build or buy. [note] says why it is not available, or what it does. */
data class Item(val id: String, val name: String, val cost: Int, val note: String, val enabled: Boolean, val on: Boolean)

/**
 * What the buttons and labels around the board should show. A new one is published every frame; two that say
 * the same are equal, so the screen only redraws its buttons when something changed.
 */
data class Hud(val turn: Int, val energy: Int, val income: Int, val planning: Boolean, val clock: Float, val length: Float, val selected: String, val detail: String, val mine: Boolean,
          val factory: Boolean, val canUpgrade: Boolean, val hasOrder: Boolean, val menuTitle: String, val menu: List<Item>, val hint: String, val canUndo: Boolean, val result: String,
          val stations: Int, val map: String, val level: String, val orders: Int, val viewMoved: Boolean)

/**
 * A battle against a bot, from the player's seat: the match loop, the camera, what a finger does, and the picture.
 * It knows nothing about Android or windows. A platform gives it an OpenGL context, calls [frame] to draw, passes
 * finger positions to the pointer functions, and shows [hud]. Everything here must be called on the drawing thread.
 */
private const val HOME_DIST = 15f

class GameScreen(gl: Gl, private var mapId: String = "fords", private var level: String = "normal") {
    private var board = BoardRenderer(gl)
    lateinit var sim: Sim; private set
    private val bot = Bot()
    private var memory = listOf<BotMemory>()
    private val me = 0
    private val team get() = sim.s.players[me].team

    // --- the match clock ---
    private var running = false          // true while the action phase plays
    private var done = 0                 // steps of this action phase so far
    private var acc = 0f                 // time waiting to become steps
    private var time = 0f
    private val before = HashMap<Int, FloatArray>()   // where each unit was one step ago, to draw it in between
    private val heading = HashMap<Int, Float>()
    private class Flash(val x: Float, val z: Float, val x2: Float, val z2: Float, val beam: Boolean, val color: Int, val size: Float, var left: Float, val life: Float)
    private val flashes = ArrayList<Flash>()

    // --- the plan for the coming turn ---
    private class Draft(var p: List<IntArray>? = null, var t: Int? = null, var make: String? = null)
    private class Plan(val units: HashMap<Int, Draft> = HashMap(), val builds: ArrayList<Triple<String, Int, Int>> = ArrayList(), val ups: ArrayList<Pair<Int, String>> = ArrayList()) {
        fun copy() = Plan(HashMap(units.mapValues { Draft(it.value.p, it.value.t, it.value.make) }), ArrayList(builds), ArrayList(ups))
    }
    private var plan = Plan()
    private val undo = ArrayList<Plan>()
    private var selected = 0
    private var placing: String? = null  // a structure waiting for its pad
    private var menu = ""                // "", "build", "vehicles" or "upgrades"
    @Volatile var hud = Hud(1, 0, 0, true, 0f, 5f, "", "", false, false, false, false, "", emptyList(), "", false, "", 0, "", "", 0, false); private set

    // --- the camera: looks at a point on the ground from a distance, fairly steeply ---
    private var cx = 0f; private var cz = 0f; private var dist = HOME_DIST; private var yaw = 0f
    private var settle = false           // the view is gliding back to north-up at the starting zoom
    private var settleZoom = false
    private var vw = 1; private var vh = 1
    private val proj = FloatArray(16); private val view = FloatArray(16); private val vp = FloatArray(16); private val inv = FloatArray(16)
    private var ex = 0f; private var ey = 0f; private var ez = 0f

    init { newMatch() }

    /** Android can take the graphics memory away while the app is in the background. This rebuilds it; the battle carries on. */
    fun reload(gl: Gl) { board = BoardRenderer(gl); board.load(sim.map) }

    /** Starts a fresh battle against a bot. */
    fun newMatch(map: String = mapId, botLevel: String = level) {
        mapId = map; level = botLevel
        // the player takes the first base; every other base on the map gets a bot of its own, each for itself
        val seats = Data.MAPS.getValue(map).starts.size
        sim = Sim.create(Cfg(map, System.nanoTime(), null, false, List(seats) { i -> if (i == 0) PlayerCfg("You", "human", 0, 0, 0) else PlayerCfg("Bot $i", "ai", i, i, i, Bot.BONUS[botLevel] ?: 0.0, botLevel) }))
        memory = sim.s.players.map { BotMemory() }
        board.load(sim.map); plan = Plan(); undo.clear(); selected = 0; placing = null; menu = ""; running = false; flashes.clear(); before.clear(); heading.clear()
        val hq = sim.s.ents.first { it.o == me }
        cx = Hex.planeX(hq.x, hq.y).toFloat(); cz = Hex.planeY(hq.y).toFloat(); dist = HOME_DIST; yaw = 0f; settle = false
        cx += (sim.w / 2f - cx) * 0.25f; cz += (sim.h * Hex.ROW.toFloat() / 2 - cz) * 0.25f
    }

    fun resize(w: Int, h: Int) { vw = max(1, w); vh = max(1, h) }

    // --- questions the plan needs answered ---
    private fun type(e: Ent) = Data.T.getValue(e.t)
    private fun mine(e: Ent) = e.o == me
    private fun px(e: Ent) = sim.posX(e).toFloat()
    private fun pz(e: Ent) = sim.posY(e).toFloat()
    private fun spent(): Int = plan.builds.sumOf { Data.T.getValue(it.first).cost } + plan.units.values.sumOf { d -> d.make?.let { Data.T.getValue(it).cost } ?: 0 } + plan.ups.sumOf { (id, u) -> sim.byId[id]?.let { Data.up(it.t, u)?.cost } ?: 0 }
    private fun energy() = sim.s.players[me].energy - spent()
    private fun pending(id: Int) = plan.ups.filter { it.first == id }.map { it.second }
    private fun takenPads() = plan.builds.map { sim.key(it.second, it.third) }.toSet()
    private fun freePads() = sim.map.zone.keys.sorted().map { intArrayOf(it % sim.w, it / sim.w) }.filter { sim.canPlace(me, "laser", it[0], it[1], takenPads()) }
    private fun change(f: () -> Unit) { undo.add(plan.copy()); if (undo.size > 60) undo.removeAt(0); f() }

    // --- buttons ---
    /** Opens the list of structures, or of vehicles if a factory is selected. */
    fun build() { if (running) return; placing = null; val e = sim.byId[selected]; menu = if (menu == "build" || menu == "vehicles") "" else if (e != null && mine(e) && e.t == "factory") "vehicles" else "build" }
    fun upgrades() { if (running) return; placing = null; val e = sim.byId[selected]; menu = if (menu == "upgrades" || e == null || !mine(e) || Data.UP[e.t] == null) "" else "upgrades" }
    fun closeMenu() { menu = ""; placing = null }
    fun deselect() { selected = 0; menu = ""; placing = null }
    /** Takes back what the selected unit was told this turn. */
    fun clearOrder() { if (!running && plan.units.containsKey(selected)) change { plan.units.remove(selected) } }
    /** The back button: puts away whatever is open. False if there was nothing to put away. */
    fun back(): Boolean { if (placing != null || menu != "") { closeMenu(); return true }; if (selected != 0) { selected = 0; return true }; return false }

    /** A line of the open menu was picked. */
    fun choose(id: String) {
        if (running) return
        val e = sim.byId[selected]
        when (menu) {
            "build" -> if (energy() >= Data.T.getValue(id).cost) { placing = id; menu = "" }
            "vehicles" -> if (e != null) change {
                val d = plan.units.getOrPut(e.id) { Draft() }
                if (d.make == id) d.make = null
                else { val was = d.make; d.make = null; if (sim.whyNot(me, e, id, pending(e.id), heavyOrders()) == "" && energy() >= Data.T.getValue(id).cost) { d.make = id; menu = "" } else d.make = was }
            }
            "upgrades" -> if (e != null) change {
                if (plan.ups.removeAll { it.first == e.id && it.second == id }) return@change
                val u = Data.up(e.t, id) ?: return@change
                if (sim.canUpgrade(e, id, pending(e.id)) && energy() >= u.cost) plan.ups.add(e.id to id)
            }
        }
    }
    private fun heavyOrders() = plan.units.values.count { d -> d.make?.let { Data.T.getValue(it).arm } == true }

    fun undo() { if (!running && undo.isNotEmpty()) plan = undo.removeAt(undo.size - 1) }

    /** Locks the plan in: the bot plans too, and both play out together. */
    fun execute() {
        if (running || sim.s.over != null) return
        val mineOrders = Orders(plan.ups, plan.builds, plan.units.mapValues { (_, d) -> UnitOrder(d.p, d.t, make = d.make) })
        val bundle = HashMap<Int, Orders>(); bundle[me] = mineOrders
        sim.s.players.forEachIndexed { i, p -> if (i != me && p.alive) bundle[i] = bot.orders(sim, i, sim.s.cfg.players[i].diff ?: "normal", memory[i]) }
        sim.begin(bundle)
        plan = Plan(); undo.clear(); placing = null; menu = ""; running = true; done = 0; acc = 0f
        for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
    }

    // --- fingers ---
    private class Finger(var x: Float, var y: Float)
    private val fingers = HashMap<Int, Finger>()
    private var downX = 0f; private var downY = 0f; private var moved = false
    private var dragUnit = 0             // a path is being drawn from this unit
    private var dragTo: IntArray? = null
    private var pinch = 0f; private var angle = 0f; private var twist = 0f; private var turning = false; private var midX = 0f; private var midY = 0f
    /** How far a finger may wander and still count as a tap, in pixels. Platforms set it from the screen density. */
    var slop = 14f

    fun pointerDown(id: Int, x: Float, y: Float) {
        fingers[id] = Finger(x, y); settle = false
        if (fingers.size == 1) {
            downX = x; downY = y; moved = false; dragUnit = 0; dragTo = null
            if (!running) unitAt(x, y) { mine(it) && type(it).speed != 0.0 }?.let { dragUnit = it.id }
        } else { dragUnit = 0; dragTo = null; moved = true; pinch = 0f }
    }

    fun pointerMove(id: Int, x: Float, y: Float) {
        val f = fingers[id] ?: return
        val ox = f.x; val oy = f.y; f.x = x; f.y = y
        if (fingers.size >= 2) {
            val (a, b) = fingers.values.take(2)
            val d = hypot(a.x - b.x, a.y - b.y); val an = atan2(a.y - b.y, a.x - b.x); val mx = (a.x + b.x) / 2; val my = (a.y + b.y) / 2
            if (pinch > 0f) {
                dist = (dist * pinch / max(20f, d)).coerceIn(6f, 34f)
                var q = an - angle; if (q > Math.PI) q -= (2 * Math.PI).toFloat(); if (q < -Math.PI) q += (2 * Math.PI).toFloat()
                twist += q; if (turning) yaw -= q else if (abs(twist) > 0.17f) turning = true // the view only turns after a clear twist
                pan(midX, midY, mx, my)
            } else { twist = 0f; turning = false }
            pinch = d; angle = an; midX = mx; midY = my
            return
        }
        if (!moved && hypot(x - downX, y - downY) > slop) { moved = true; if (dragUnit != 0) selected = dragUnit }
        if (!moved) return
        if (dragUnit != 0) dragTo = tileAt(x, y) else pan(ox, oy, x, y)
    }

    fun pointerUp(id: Int, x: Float, y: Float) {
        val single = fingers.size == 1
        fingers.remove(id); pinch = 0f
        if (!single && turning && abs(wrap(yaw)) < 0.21f) { settle = true; settleZoom = false } // let go within 12 degrees of straight: straighten up
        if (!single) { turning = false; twist = 0f }
        if (!single) return
        if (!moved) tap(x, y)
        else if (dragUnit != 0) { val e = sim.byId[dragUnit]; if (e != null) order(listOf(e), x, y) }
        dragUnit = 0; dragTo = null
    }

    fun pointerCancel() { fingers.clear(); dragUnit = 0; dragTo = null; pinch = 0f }

    /** Turns the view back the way it started and puts the zoom back, staying over the same spot. */
    fun resetView() { settle = true; settleZoom = true }

    /** Mouse wheel or keys: zoom by a factor. */
    fun zoom(factor: Float) { dist = (dist * factor).coerceIn(6f, 34f) }

    private fun tap(x: Float, y: Float) {
        if (running) { selected = unitAt(x, y) { true }?.id ?: 0; return }
        val tile = tileAt(x, y)
        val kind = placing
        if (kind != null) { // a structure waiting for its pad
            if (tile != null && sim.canPlace(me, kind, tile[0], tile[1], takenPads()) && energy() >= Data.T.getValue(kind).cost) change { plan.builds.add(Triple(kind, tile[0], tile[1])); placing = null }
            return
        }
        val hit = unitAt(x, y) { true }
        val sel = sim.byId[selected]
        if (hit != null && mine(hit)) { selected = hit.id; menu = if (hit.t == "factory") "vehicles" else ""; return }
        if (sel != null && mine(sel) && type(sel).speed != 0.0 && (hit != null || tile != null)) { order(listOf(sel), x, y); return }
        if (sel != null && mine(sel) && type(sel).w != null && hit != null) { order(listOf(sel), x, y); return } // a gun emplacement can only be given a target
        if (tile != null && plan.builds.any { it.second == tile[0] && it.third == tile[1] }) { change { plan.builds.removeAll { it.second == tile[0] && it.third == tile[1] } }; return }
        selected = hit?.id ?: 0; menu = ""
    }

    /** Sends units to what is under the finger: an enemy to attack, a friend to follow, or a tile to walk to. */
    private fun order(who: List<Ent>, x: Float, y: Float) {
        val target = unitAt(x, y) { it.id != who[0].id && (sim.teamOf(it) != team || type(it).speed != 0.0) }
        val tile = tileAt(x, y)
        change {
            for (e in who) {
                val d = plan.units.getOrPut(e.id) { Draft() }
                if (target != null) { val w = sim.stats(e).w; if (sim.teamOf(target) == team || (w != null && sim.canHit(w, target))) { d.t = target.id; d.p = null } }
                else if (tile != null && type(e).speed != 0.0) { d.p = listOf(tile); d.t = null }
            }
        }
    }

    // --- from the screen to the board and back ---
    private fun ground(sx: Float, sy: Float, height: Float = 0f): FloatArray? {
        fun point(z: Float): FloatArray { val x = sx / vw * 2 - 1; val y = 1 - sy / vh * 2
            val w = inv[3] * x + inv[7] * y + inv[11] * z + inv[15]
            return floatArrayOf((inv[0] * x + inv[4] * y + inv[8] * z + inv[12]) / w, (inv[1] * x + inv[5] * y + inv[9] * z + inv[13]) / w, (inv[2] * x + inv[6] * y + inv[10] * z + inv[14]) / w) }
        val a = point(-1f); val b = point(1f); val dy = b[1] - a[1]; if (abs(dy) < 1e-6f) return null
        val t = (height - a[1]) / dy; if (t < 0) return null
        return floatArrayOf(a[0] + (b[0] - a[0]) * t, a[2] + (b[2] - a[2]) * t)
    }
    private fun tileAt(sx: Float, sy: Float): IntArray? { val g = ground(sx, sy) ?: return null; val t = Hex.fromPlane(g[0].toDouble(), g[1].toDouble()); return if (sim.inside(t[0], t[1])) t else null }
    private fun unitAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): Ent? {
        // a finger usually lands on a unit's body rather than on the ground under it, so both are tried
        val g = ground(sx, sy) ?: return null; val up = ground(sx, sy, 0.4f) ?: g
        fun far(e: Ent) = min(hypot(px(e) - g[0], pz(e) - g[1]), hypot(px(e) - up[0], pz(e) - up[1]))
        return sim.s.ents.filter { ok(it) && (mine(it) || sim.shown(team, it)) }.minByOrNull { far(it) }?.takeIf { far(it) < 0.62f }
    }
    private fun pan(x0: Float, y0: Float, x1: Float, y1: Float) {
        val a = ground(x0, y0) ?: return; val b = ground(x1, y1) ?: return
        cx = (cx + a[0] - b[0]).coerceIn(-1f, sim.w + 1f); cz = (cz + a[1] - b[1]).coerceIn(-1f, sim.h * Hex.ROW.toFloat() + 1f)
    }

    // --- every frame ---
    /** Moves the match on by [dt] seconds and draws. */
    fun frame(dt: Float) {
        time += dt
        if (running) {
            acc += dt
            val step = 1f / Data.TPS
            while (acc >= step && running) {
                acc -= step
                for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
                for (ev in sim.step()) effect(ev)
                done++
                if (sim.s.over != null || done >= sim.ticks) { if (sim.s.over == null) sim.end(); running = false; acc = 0f; before.clear() }
            }
        }
        if (sim.byId[selected] == null) selected = 0
        glide(dt)
        camera()
        shapes(if (running) acc * Data.TPS else 1f, dt)
        board.draw(vp, ex, ey, ez)
        publish()
    }

    private fun effect(ev: Ev) {
        val c = if (ev.o >= 0) color(ev.o) else 0xffd27a
        when (ev.k) {
            "fire" -> if (ev.w == "laser") sim.byId[ev.id]?.let { flashes.add(Flash(px(it), pz(it), ev.x.toFloat(), ev.y.toFloat(), true, color(it.o), 0.07f, 0.16f, 0.16f)) }
            "hit" -> flashes.add(Flash(ev.x.toFloat(), ev.y.toFloat(), 0f, 0f, false, 0xffb040, if (ev.w == "missile" || ev.w == "plasma") 1.3f else if (ev.w == "arty" || ev.w == "fire") 0.8f else 0.35f, 0.3f, 0.3f))
            "die" -> flashes.add(Flash(ev.x.toFloat(), ev.y.toFloat(), 0f, 0f, false, 0xff7030, if (ev.w == "hq") 2.2f else 0.9f, 0.6f, 0.6f))
            "orbital" -> flashes.add(Flash(ev.x.toFloat(), ev.y.toFloat(), 0f, 0f, false, 0x9be8ff, 2.6f, 0.8f, 0.8f))
            "capture" -> flashes.add(Flash(ev.x.toFloat(), ev.y.toFloat(), 0f, 0f, false, c, 1.4f, 0.7f, 0.7f))
        }
    }

    private fun color(o: Int) = Data.COLORS[sim.s.cfg.players[o].color % Data.COLORS.size]

    private fun wrap(a: Float): Float { var q = a % (2 * Math.PI).toFloat(); if (q > Math.PI) q -= (2 * Math.PI).toFloat(); if (q < -Math.PI) q += (2 * Math.PI).toFloat(); return q }

    private fun glide(dt: Float) {
        if (!settle) return
        val k = min(1f, dt * 9f)
        yaw = wrap(yaw); yaw -= yaw * k
        if (settleZoom) dist += (HOME_DIST - dist) * k
        if (abs(yaw) < 0.004f && (!settleZoom || abs(dist - HOME_DIST) < 0.05f)) { yaw = 0f; if (settleZoom) dist = HOME_DIST; settle = false }
    }

    private fun camera() {
        val pitch = 0.95f + 0.3f * ((dist - 6f) / 28f).coerceIn(0f, 1f) // steeper from further away
        ex = cx + sin(yaw) * cos(pitch) * dist; ey = sin(pitch) * dist; ez = cz + cos(yaw) * cos(pitch) * dist
        Mat4.perspective(proj, if (vw < vh) 46f else 32f, vw.toFloat() / vh, 0.5f, 200f)
        Mat4.lookAt(view, ex, ey, ez, cx, 0f, cz)
        Mat4.mul(vp, proj, view); Mat4.invert(inv, vp)
    }

    /** Fills the renderer with everything that is not ground. */
    private fun shapes(alpha: Float, dt: Float) {
        val b = board.b; b.reset()
        val yellow = 0xffd91a; val red = 0xff4a35
        val seen = sim.vis[team]
        // what the team can't see right now is dimmed
        if (seen != null) for (y in 0 until sim.h) for (x in 0 until sim.w) if (seen[y * sim.w + x].toInt() == 0 && sim.inside(x, y)) b.hex(Hex.planeX(x, y).toFloat(), Hex.planeY(y).toFloat(), 0.06f, 0.585f, 0x05090d, 0.5f)
        val planning = !running && sim.s.over == null
        fun at(e: Ent): FloatArray { val p = before[e.id]; val x = px(e); val z = pz(e); return if (p != null && running) floatArrayOf(p[0] + (x - p[0]) * alpha, p[1] + (z - p[1]) * alpha) else floatArrayOf(x, z) }
        if (planning) {
            // pads a waiting structure may go on, and structures already planned
            if (placing != null) for (p in freePads()) b.ring(Hex.planeX(p[0], p[1]).toFloat(), Hex.planeY(p[1]).toFloat(), 0.09f, 0.42f, 0.5f, yellow, 0.75f + 0.25f * sin(time * 5), 6, 0.5f, 0.3f)
            b.fade = 0.5f
            for ((kind, x, y) in plan.builds) { b.at(Hex.planeX(x, y).toFloat(), 0.03f, Hex.planeY(y).toFloat(), 0f); Models.unit(b, kind, color(me), time) }
            b.fade = 1f; b.at(0f, 0f, 0f)
            // orders: a broken line to where each unit is going, a ring there, a red ring on what it attacks
            for (e in sim.s.ents) if (mine(e)) {
                val d = plan.units[e.id]; val p = at(e); val bright = if (e.id == selected) 1f else 0.6f
                val path = d?.p ?: if (d?.t == null) e.path else null
                val tg = (d?.t ?: if (d?.p == null) e.tgt else 0).let { sim.byId[it ?: 0] }
                if (path != null && path.isNotEmpty()) { var x0 = p[0]; var z0 = p[1]
                    for (w in path) { val x1 = Hex.planeX(w[0], w[1]).toFloat(); val z1 = Hex.planeY(w[1]).toFloat(); b.line(x0, z0, x1, z1, 0.1f, 0.07f, yellow, bright, 0.3f); x0 = x1; z0 = z1 }
                    b.ring(x0, z0, 0.1f, 0.24f, 0.32f, yellow, bright) }
                if (tg != null && (mine(tg) || sim.shown(team, tg))) { val q = at(tg); val c = if (sim.teamOf(tg) == team) 0x56e39a else red; b.line(p[0], p[1], q[0], q[1], 0.1f, 0.06f, c, bright, 0.3f); b.ring(q[0], q[1], 0.1f, 0.46f, 0.54f, c, bright, 24, time, 0.3f) }
            }
            // the path being drawn right now
            val from = sim.byId[dragUnit]; val to = dragTo
            if (from != null && to != null) { val p = at(from); val x1 = Hex.planeX(to[0], to[1]).toFloat(); val z1 = Hex.planeY(to[1]).toFloat(); b.line(p[0], p[1], x1, z1, 0.11f, 0.09f, 0xffffff, 0.9f); b.ring(x1, z1, 0.11f, 0.26f, 0.36f, 0xffffff, 0.9f) }
        }
        // the selected unit: a broken ring, and how far its weapon reaches
        sim.byId[selected]?.let { e -> if (mine(e) || sim.shown(team, e)) { val p = at(e)
            b.ring(p[0], p[1], 0.08f, 0.5f, 0.58f, if (mine(e)) yellow else red, 1f, 10, time * 0.6f, 0.4f)
            sim.stats(e).w?.let { w -> if (planning) for (t in Hex.disc(e.x, e.y, w.range)) if (sim.inside(t[0], t[1]) && Hex.dist(e.x, e.y, t[0], t[1]) >= max(1, w.min)) b.hex(Hex.planeX(t[0], t[1]).toFloat(), Hex.planeY(t[1]).toFloat(), 0.07f, 0.54f, red, 0.16f) } } }
        // power stations
        for (n in sim.s.nodes) { b.at(Hex.planeX(n.x, n.y).toFloat(), 0f, Hex.planeY(n.y).toFloat(), 0f); Models.station(b, if (n.owner >= 0) color(n.owner) else Models.NEUTRAL, time)
            if (n.cap > 0) { b.at(0f, 0f, 0f); b.ring(Hex.planeX(n.x, n.y).toFloat(), Hex.planeY(n.y).toFloat(), 0.09f, 0.6f, 0.68f, if (n.by >= 0) color(n.by) else 0xffffff, 0.9f, max(1, 24 * n.cap / Data.CAPTURE_TICKS), 0f) } }
        // units, each with a health bar that faces the camera
        val rx = cos(yaw); val rz = -sin(yaw)
        for (e in sim.s.ents) {
            if (!mine(e) && !sim.shown(team, e)) continue
            val p = at(e); val prev = before[e.id]
            var h = heading[e.id] ?: (if (e.o == me) Math.PI.toFloat() else 0f)
            val tg = sim.byId[e.tgt]
            val want = if (e.nx >= 0 && prev != null && hypot(px(e) - prev[0], pz(e) - prev[1]) > 1e-4f) atan2(px(e) - prev[0], pz(e) - prev[1]) else if (tg != null && e.rev > 0) atan2(px(tg) - p[0], pz(tg) - p[1]) else h
            var turn = want - h; while (turn > Math.PI) turn -= (2 * Math.PI).toFloat(); while (turn < -Math.PI) turn += (2 * Math.PI).toFloat()
            h += turn * min(1f, dt * 8f); heading[e.id] = h
            val lift = Models.lift(e.t) + (if (Models.lift(e.t) > 0f) 0.04f * sin(time * 2.5f + e.id) else 0f)
            b.fade = if (e.hid && mine(e)) 0.55f else 1f
            b.at(p[0], lift + (if (type(e).cls == "s") 0.03f else 0f), p[1], if (type(e).cls == "s") 0f else h, if (e.t == "hq") 0.9f else 1f)
            Models.unit(b, e.t, color(e.o), time)
            b.fade = 1f; b.at(0f, 0f, 0f)
            val st = sim.stats(e); val top = lift + Models.top(e.t) + 0.14f; val frac = (e.hp / st.hp).toFloat().coerceIn(0f, 1f); val wd = if (e.t == "hq") 0.9f else 0.5f
            b.bar(p[0], top, p[1], wd + 0.04f, 0.085f, rx, rz, 0x0a0f14, 0.8f)
            val nx = sin(yaw) * 0.03f; val nz = cos(yaw) * 0.03f // the coloured part sits a hair nearer the camera than its dark backing
            b.bar(p[0] - rx * wd * (1 - frac) / 2 + nx, top, p[1] - rz * wd * (1 - frac) / 2 + nz, wd * frac, 0.05f, rx, rz, if (!mine(e)) color(e.o) else if (frac > 0.5f) 0x56e39a else if (frac > 0.25f) 0xffc85a else 0xff6257)
            if (st.shield > 0 && e.sh > 0) { val sf = (e.sh / st.shield).toFloat().coerceIn(0f, 1f); b.bar(p[0] - rx * wd * (1 - sf) / 2 + nx, top + 0.06f, p[1] - rz * wd * (1 - sf) / 2 + nz, wd * sf, 0.03f, rx, rz, 0x7fdcff) }
        }
        // shots in the air, then flashes
        for (p in sim.s.projs) { if (p.wait > 0) continue; val f = ((p.t + (if (running) alpha else 0f)) / p.total).coerceIn(0f, 1f)
            val arc = when (p.k) { "arty", "fire", "plasma" -> 1.4f; "missile" -> 2.2f; "rocket" -> 0.9f; else -> 0f }
            b.at((p.sx + (p.x - p.sx) * f).toFloat(), 0.45f + arc * 4 * f * (1 - f), (p.sy + (p.y - p.sy) * f).toFloat(), time * 3)
            val s = if (p.k == "missile" || p.k == "plasma") 0.16f else 0.08f; b.box(0f, 0f, 0f, s, s, s, if (p.k == "plasma") 0x9be8ff else 0xffe08a) }
        b.at(0f, 0f, 0f)
        val it = flashes.iterator()
        while (it.hasNext()) { val f = it.next(); f.left -= dt; if (f.left <= 0) { it.remove(); continue }; val k = f.left / f.life
            if (f.beam) b.line(f.x, f.z, f.x2, f.z2, 0.45f, f.size * (0.5f + k), f.color, k) else b.ring(f.x, f.z, 0.12f, f.size * (1 - k) * 0.7f, f.size * (1 - k * 0.6f), f.color, k) }
    }

    private fun publish() {
        val s = sim.s; val e = sim.byId[selected]; val planning = !running && s.over == null
        val items: List<Item> = if (!planning) emptyList() else when (menu) {
            "build" -> Data.STRUCTURES.map { val t = Data.T.getValue(it); Item(it, t.name, t.cost, t.desc, energy() >= t.cost, false) }
            "vehicles" -> if (e == null) emptyList() else Data.VEHICLES.map { val t = Data.T.getValue(it); val made = plan.units[e.id]?.make
                val why = if (made == it) "" else sim.whyNot(me, e, it, pending(e.id), heavyOrders() - (if (made != null && Data.T.getValue(made).arm) 1 else 0))
                Item(it, t.name, t.cost, if (made == it) "Ordered. Tap to cancel" else why.ifEmpty { t.desc }, made == it || (why == "" && energy() + (made?.let { m -> Data.T.getValue(m).cost } ?: 0) >= t.cost), made == it) }
            "upgrades" -> if (e == null) emptyList() else (Data.UP[e.t] ?: emptyList()).map { u -> val own = u.id in e.up; val pend = u.id in pending(e.id)
                Item(u.id, u.name, u.cost, if (own) "Owned" else if (pend) "Ordered. Tap to cancel" else u.desc, !own && (pend || (sim.canUpgrade(e, u.id, pending(e.id)) && energy() >= u.cost)), own || pend) }
            else -> emptyList()
        }
        val title = when { !planning -> ""; menu == "build" -> "Build a structure"; menu == "vehicles" -> "Build a vehicle"; menu == "upgrades" && e != null -> "Upgrade ${type(e).name}"; else -> "" }
        val hint = when { s.over != null -> ""; running -> ""; placing != null -> "Tap a marked pad for the ${Data.T.getValue(placing!!).name}"; else -> "" }
        val detail = e?.let { val st = sim.stats(it); "${it.hp.toInt()}/${st.hp.toInt()} health" + (if (st.shield > 0) ", ${it.sh.toInt()} shield" else "") + (st.w?.let { w -> ", damage ${w.dmg.toInt()}, range ${w.range}" } ?: "") } ?: ""
        val result = when (s.over) { null -> ""; team -> "You won"; -1 -> "Nobody is left standing"; else -> "You lost" }
        val own = e != null && mine(e)
        hud = Hud(s.turn, if (planning) energy() else s.players[me].energy, sim.income(me), planning, if (running) (sim.ticks - done) / Data.TPS.toFloat() else sim.ticks / Data.TPS.toFloat(), sim.ticks / Data.TPS.toFloat(),
            e?.let { type(it).name } ?: "", detail, own, own && e!!.t == "factory", planning && own && Data.UP[e!!.t] != null, planning && plan.units.containsKey(selected), title, items, hint, undo.isNotEmpty(), result,
            s.nodes.count { it.owner == me }, sim.map.name, level, plan.units.size + plan.builds.size + plan.ups.size, settle || abs(yaw) > 0.01f || abs(dist - HOME_DIST) > 0.3f)
    }
}
