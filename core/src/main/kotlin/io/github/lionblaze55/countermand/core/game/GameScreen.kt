package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.gfx.Gl
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.effects
import io.github.lionblaze55.countermand.core.gfx.events
import io.github.lionblaze55.countermand.core.gfx.ghost
import io.github.lionblaze55.countermand.core.gfx.healthBars
import io.github.lionblaze55.countermand.core.gfx.projectiles
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** One line in a menu: something to build or buy. [note] says why it is not available, or what it does. */
data class Item(val id: String, val name: String, val cost: Int, val note: String, val enabled: Boolean, val on: Boolean)

/**
 * What the buttons and labels around the board should show. A new one is published every frame; two that say
 * the same are equal, so the screen only redraws its buttons when something changed.
 */
data class Hud(val turn: Int, val energy: Int, val income: Int, val planning: Boolean, val clock: Float, val length: Float, val selected: String, val detail: String, val mine: Boolean,
          val factory: Boolean, val canUpgrade: Boolean, val hasOrder: Boolean, val menuTitle: String, val menu: List<Item>, val hint: String, val canUndo: Boolean, val result: String,
          val stations: Int, val map: String, val level: String, val orders: Int, val viewMoved: Boolean,
          val phase: String = "Planning", val sel: Sel? = null, val players: List<Who> = emptyList(), val menuKind: String = "", val color: Int = 0x2f9bff)

/** The selected unit, for its card: what it is, how hurt it is, and its numbers as label and value. */
data class Sel(val kind: String, val name: String, val tag: String, val health: Float, val shield: Float, val chips: List<Pair<String, String>>, val mine: Boolean, val color: Int)

/** One side in the battle, for the row of names at the top. */
data class Who(val name: String, val color: Int, val alive: Boolean)

private const val HOME_DIST = 30f
private const val TWO_PI = (2 * PI).toFloat()
/** The shortest turn from angle a to angle b. */
private fun turn(a: Float, b: Float): Float { var d = (b - a) % TWO_PI; if (d > PI) d -= TWO_PI; if (d < -PI) d += TWO_PI; return d }

/**
 * A battle against bots, from the player's seat: the match loop, the camera, what a finger does, and the picture.
 * It knows nothing about Android or windows. A platform gives it an OpenGL context, calls [frame] to draw, passes
 * finger positions to the pointer functions, and shows [hud]. Everything here must be called on the drawing thread.
 * [quality] is 0 (no shadows), 1 or 2.
 */
class GameScreen(gl: Gl, private var mapId: String = "fords", private var level: String = "normal", private val quality: Int = 1) {
    /** Draws the battle. Platforms may set its screenFbo; nothing else outside should need it. */
    var view = Renderer(gl, quality); private set
    lateinit var sim: Sim; private set
    private val bot = Bot()
    private var memory = listOf<BotMemory>()
    private val me = 0
    private val team get() = sim.s.players[me].team
    /** Pictures of the unit types for the build list, as they become ready: 116 x 96 pixels at twice that detail, 0xAARRGGBB. */
    val portraits = java.util.concurrent.ConcurrentHashMap<String, IntArray>()
    private var portraitFor = ""
    /** Asked for a sound by name at a world position. */
    var sound: (String, Float, Float) -> Unit = { _, _, _ -> }

    // --- the match clock ---
    private var running = false          // true while the action phase plays
    private var done = 0                 // steps of this action phase so far
    private var acc = 0f                 // time waiting to become steps
    private var time = 0f
    private val before = HashMap<Int, FloatArray>()   // where each unit was one step ago (on the map's plane), to draw it in between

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

    init { newMatch() }

    /** Android can take the graphics memory away while the app is in the background. This rebuilds it; the battle carries on. */
    fun reload(gl: Gl) { val old = view; view = Renderer(gl, quality); view.screenFbo = old.screenFbo; view.resize(old.vw, old.vh); view.load(sim); view.rig.tx = old.rig.tx; view.rig.tz = old.rig.tz; view.rig.td = old.rig.td; view.rig.ty = old.rig.ty; view.jump(); view.fog(sim.vis[team], 0f, true) }

    /** Starts a fresh battle against bots. */
    fun newMatch(map: String = mapId, botLevel: String = level) {
        mapId = map; level = botLevel
        // the player takes the first base; every other base on the map gets a bot of its own, each for itself
        val seats = Data.MAPS.getValue(map).starts.size
        sim = Sim.create(Cfg(map, System.nanoTime(), null, false, List(seats) { i -> if (i == 0) PlayerCfg("You", "human", 0, 0, 0) else PlayerCfg("Bot $i", "ai", i, i, i, Bot.BONUS[botLevel] ?: 0.0, botLevel) }))
        memory = sim.s.players.map { BotMemory() }
        view.load(sim); portraits.clear(); plan = Plan(); undo.clear(); selected = 0; placing = null; menu = ""; running = false; before.clear()
        // start over the player's base, pulled a little towards the middle of the map
        val hq = sim.s.ents.first { it.o == me }; view.look(hq.x, hq.y, HOME_DIST)
        view.rig.tx += (sim.w * 2.5f / 2 - view.rig.tx) * 0.25f; view.rig.tz += (sim.h * Hex.ROW.toFloat() * 2.5f / 2 - view.rig.tz) * 0.25f; view.rig.ty = 0f; view.clampCam(); view.jump()
        view.fog(sim.vis[team], 0f, true)
    }

    fun resize(w: Int, h: Int) = view.resize(w, h)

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
        fingers[id] = Finger(x, y)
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
            val d = max(20f, hypot(a.x - b.x, a.y - b.y)); val an = atan2(a.y - b.y, a.x - b.x); val mx = (a.x + b.x) / 2; val my = (a.y + b.y) / 2
            if (pinch > 0f) {
                view.zoom(pinch / d, mx, my)
                val q = turn(angle, an)
                twist += q; if (turning) view.rig.ty -= q else if (abs(twist) > 0.17f) turning = true // the view only turns after a clear twist
                view.pan(mx - midX, my - midY)
            } else { twist = 0f; turning = false }
            pinch = d; angle = an; midX = mx; midY = my
            return
        }
        if (!moved && hypot(x - downX, y - downY) > slop) { moved = true; if (dragUnit != 0) selected = dragUnit }
        if (!moved) return
        if (dragUnit != 0) dragTo = tileAt(x, y) else view.pan(x - ox, y - oy)
    }

    fun pointerUp(id: Int, x: Float, y: Float) {
        val single = fingers.size == 1
        fingers.remove(id); pinch = 0f
        if (!single) { // two fingers let go within 12 degrees of straight: straighten up
            if (turning && abs(turn(0f, view.rig.ty)) < 0.21f) view.rig.ty += turn(view.rig.ty, 0f)
            turning = false; twist = 0f; return
        }
        if (!moved) tap(x, y)
        else if (dragUnit != 0) { val e = sim.byId[dragUnit]; if (e != null) order(listOf(e), x, y) }
        dragUnit = 0; dragTo = null
    }

    fun pointerCancel() { fingers.clear(); dragUnit = 0; dragTo = null; pinch = 0f }

    /** Turns the view back the way it started and puts the zoom back, staying over the same spot. */
    fun resetView() { view.rig.ty += turn(view.rig.ty, 0f); view.rig.td = HOME_DIST }

    /** Mouse wheel or keys: zoom by a factor. */
    fun zoom(factor: Float) = view.zoom(factor)

    private fun tap(x: Float, y: Float) {
        if (running) { selected = unitAt(x, y) { true }?.id ?: 0; return }
        val tile = tileAt(x, y)
        val kind = placing
        if (kind != null) { // a structure waiting for its pad
            if (tile != null && sim.canPlace(me, kind, tile[0], tile[1], takenPads()) && energy() >= Data.T.getValue(kind).cost) change { plan.builds.add(Triple(kind, tile[0], tile[1])); placing = null }
            return
        }
        val under = unitsAt(x, y) { true }
        val sel = sim.byId[selected]
        // tapping where several of your units overlap picks the first, and tapping again moves on to the next
        val own = under.filter { mine(it) }
        if (own.isNotEmpty()) { val pick = own[(own.indexOfFirst { it.id == selected } + 1) % own.size]; selected = pick.id; menu = if (pick.t == "factory") "vehicles" else ""; return }
        val hit = under.firstOrNull()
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

    // --- from the screen to the board ---
    private fun tileAt(sx: Float, sy: Float): IntArray? { val t = view.tileAt(sx, sy); return if (sim.inside(t[0], t[1])) t else null }
    /** Every unit whose picture is under a finger. Vehicles come before structures, because a vehicle parked beside a building is the smaller thing to hit; then nearest first. */
    private fun unitsAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): List<Ent> {
        val hits = ArrayList<Pair<Ent, Float>>()
        for (e in sim.s.ents) { if (!ok(e) || !(mine(e) || sim.shown(team, e))) continue; val p = view.screen(e.id) ?: continue; val d = hypot(p[0] - sx, p[1] - sy); if (d < max(p[2], slop * 2)) hits.add(e to d / max(p[2], 1f)) }
        return hits.sortedWith(compareBy({ if (type(it.first).cls == "s") 1 else 0 }, { it.second })).map { it.first }
    }
    private fun unitAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): Ent? = unitsAt(sx, sy, ok).firstOrNull()

    // --- every frame ---
    private fun see(x: Int, y: Int): Boolean { val v = sim.vis[team] ?: return true; return x >= 0 && y >= 0 && x < sim.w && y < sim.h && v[y * sim.w + x].toInt() != 0 }

    /** Moves the match on by [dt] seconds and draws. */
    fun frame(dt: Float) {
        time += dt
        // one picture for the build list per frame until they are all there
        (Data.STRUCTURES + Data.VEHICLES + "hq").firstOrNull { !portraits.containsKey(it) }?.let { portraits[it] = view.portrait(it, sim.s.cfg.players[me].color, 232, 192) }
        if (running) {
            acc += dt
            val step = 1f / Data.TPS
            while (acc >= step && running) {
                acc -= step
                for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
                view.events(sim.step(), sim, ::see, sound)
                done++
                if (sim.s.over != null || done >= sim.ticks) { if (sim.s.over == null) sim.end(); running = false; acc = 0f; before.clear() }
            }
        }
        if (sim.byId[selected] == null) selected = 0
        val planning = !running && sim.s.over == null; val alpha = if (running) acc * Data.TPS else 1f
        view.updateCam(dt)
        view.fog(sim.vis[team], dt)
        view.grid = if (planning) 1f else 0.45f
        view.units(sim, alpha, dt, team, false) { before[it] }
        view.projectiles(sim, alpha, ::see)
        if (planning) marks()
        sim.byId[selected]?.let { e -> if (mine(e) || sim.shown(team, e)) { // the selected unit: a broken ring, and how far its weapon reaches
            view.dashRing(px(e), pz(e), if (e.t == "hq") 1.1f else 0.52f, 0.1f, if (mine(e)) Renderer.YELLOW else Renderer.RED, 1f)
            sim.stats(e).w?.let { w -> if (planning) view.reach(e.x, e.y, w.range, w.min, Renderer.RED, 0.75f, 0.08f) } } }
        view.effects(dt)
        view.healthBars(sim, team, if (selected != 0) setOf(selected) else emptySet(), false)
        view.frame(dt)
        publish()
    }

    /** What the player has planned, drawn on the ground. */
    private fun marks() {
        val v = view; val yellow = Renderer.YELLOW
        // pads a waiting structure may go on, and structures already planned
        if (placing != null) for (p in freePads()) v.hexDash(p[0], p[1], yellow, 0.75f + 0.25f * sin(time * 5))
        for ((kind, x, y) in plan.builds) v.ghost(kind, x, y, me)
        // orders: a broken line to where each unit is going with a ring there, and brackets on what it attacks or follows
        for (e in sim.s.ents) if (mine(e)) {
            val d = plan.units[e.id]; val bright = if (e.id == selected) 1f else 0.6f
            val path = d?.p ?: if (d?.t == null) e.path else null
            val tg = (d?.t ?: if (d?.p == null) e.tgt else 0).let { sim.byId[it ?: 0] }
            if (type(e).speed != 0.0 && path != null && path.isNotEmpty()) { var x0 = px(e); var y0 = pz(e)
                for (w in path) { val x1 = Hex.planeX(w[0], w[1]).toFloat(); val y1 = Hex.planeY(w[1]).toFloat(); v.line(x0, y0, x1, y1, 0.2f, yellow, bright, true); x0 = x1; y0 = y1 }
                v.circle(x0, y0, 0.3f, 0.09f, yellow, bright) }
            if (tg != null && (mine(tg) || sim.shown(team, tg))) { val c = if (sim.teamOf(tg) == team) Renderer.GREEN else Renderer.RED
                v.line(px(e), pz(e), px(tg), pz(tg), 0.16f, c, bright, true); v.reticle(wx(px(tg)), 0.2f, wx(pz(tg)), 1.25f, c, bright) }
        }
        // the path being drawn right now
        val from = sim.byId[dragUnit]; val to = dragTo
        if (from != null && to != null) { val x1 = Hex.planeX(to[0], to[1]).toFloat(); val y1 = Hex.planeY(to[1]).toFloat(); v.line(px(from), pz(from), x1, y1, 0.22f, Renderer.ORB, 0.95f); v.circle(x1, y1, 0.34f, 0.1f, Renderer.ORB, 0.95f) }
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
        fun n(v: Double) = if (v == Math.floor(v)) v.toInt().toString() else "%.1f".format(v)
        val sel = e?.let { val st = sim.stats(it); val w = st.w; val chips = ArrayList<Pair<String, String>>()
            chips.add("HP" to (Math.ceil(it.hp).toInt().toString() + if (st.shield > 0 || it.sh > 0) " +${Math.ceil(it.sh).toInt()}" else "")); chips.add("ARM" to n(st.armor))
            if (w != null) { chips.add("DMG" to n(w.dmg)); chips.add("RNG" to w.range.toString()) } else if (st.heal > 0) chips.add("REPAIR" to n(st.heal))
            if (st.speed > 0) chips.add("SPD" to n(st.speed))
            Sel(it.t, type(it).name, if (mine(it)) "" else s.cfg.players[it.o].name, (it.hp / st.hp).toFloat().coerceIn(0f, 1f), if (st.shield > 0 || it.sh > 0) (it.sh / max(1.0, max(st.shield, it.sh))).toFloat() else -1f, chips, mine(it), Data.COLORS[s.cfg.players[it.o].color % Data.COLORS.size]) }
        hud = Hud(s.turn, if (planning) energy() else s.players[me].energy, sim.income(me), planning, if (running) (sim.ticks - done) / Data.TPS.toFloat() else sim.ticks / Data.TPS.toFloat(), sim.ticks / Data.TPS.toFloat(),
            e?.let { type(it).name } ?: "", detail, own, own && e!!.t == "factory", planning && own && Data.UP[e!!.t] != null, planning && plan.units.containsKey(selected), title, items, hint, undo.isNotEmpty(), result,
            s.nodes.count { it.owner == me }, sim.map.name, level, plan.units.size + plan.builds.size + plan.ups.size, abs(turn(0f, view.rig.ty)) > 0.02f || abs(view.rig.td - HOME_DIST) > 0.6f,
            if (s.over != null) "Battle over" else if (running) "Combat" else "Planning", sel, s.players.mapIndexed { i, p -> Who(s.cfg.players[i].name, Data.COLORS[s.cfg.players[i].color % Data.COLORS.size], p.alive) }, if (planning) menu else "", Data.COLORS[s.cfg.players[me].color % Data.COLORS.size])
    }
}
