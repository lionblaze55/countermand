/*
 * Fingers on the board, and the camera they move: a tap picks or orders, a drag moves the view or
 * a unit's way, two fingers zoom and turn. Mouse and keyboard on Linux come in through the same
 * functions. The fields are under "fingers" in GameScreen.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** The most stops one vehicle's way can have. */
private const val MAX_STOPS = 12

/** Moves the view to a place on the map's plane: a tap on the overview map. */
fun GameScreen.lookAt(x: Float, y: Float) {
    if (attract || edit != null) return
    view.rig.tx = wx(x)
    view.rig.tz = wx(y)
    view.clampCam()
}

/** A finger on the screen, and where it is now. */
internal class Finger(var x: Float, var y: Float)

/** The stop of the selected vehicle's path under a finger, or -1. */
private fun GameScreen.stopAt(x: Float, y: Float): Int {
    val e = ent(selected) ?: return -1
    if (!mobile(e)) return -1
    return pathOf(e).indexOfLast { w ->
        val p = view.project(wx(Hex.planeX(w[0], w[1])), 0.1f, wx(Hex.planeY(w[1])))
        hypot(p[0] - x, p[1] - y) < slop * 2
    }
}

/** The label for what letting go here does: the finger hides the spot, so it is said in words. */
internal fun GameScreen.tipAt(x: Float, y: Float): Tip? {
    val e = ent(dragUnit) ?: return null
    val at = tileAt(x, y)
    val who = if (dragStop >= 0) listOf(e) else crew()
    val t = if (dragStop >= 0 || e.t == "factory") null else targetAt(who, x, y)
    var tone = ""
    val text =
        when {
            t != null && sim.teamOf(t) == team -> {
                tone = "pal"
                "Follow ${type(t).name}"
            }
            t != null ->
                if (who.any { q -> sim.stats(q).w?.let { sim.canHit(it, t) } == true }) {
                    tone = "hit"
                    "Attack ${type(t).name}"
                } else {
                    tone = "bad"
                    "Can't hit ${type(t).name}"
                }
            at == null || !sim.walk(sim.key(at[0], at[1]), type(e).cls == "a") -> {
                tone = "bad"
                "No way through"
            }
            e.t == "factory" -> "New vehicles go here"
            dragStop >= 0 -> "Move this stop"
            else -> "Move here"
        }
    return Tip(
        Math.round(x / view.vw * 500) / 500f,
        Math.round(y / view.vh * 500) / 500f,
        text,
        tone,
    )
}

fun GameScreen.pointerDown(id: Int, x: Float, y: Float) {
    if (attract) return
    fingers[id] = Finger(x, y)
    edit?.let { e ->
        // in the editor one finger paints (unless the hand is picked), two move the view
        if (fingers.size == 1) {
            downX = x
            downY = y
            moved = false
            dragUnit = 0
            dragTo = null
            painting = e.paints
            if (painting) {
                e.stroke()
                paintAt(x, y)
            }
        } else {
            if (painting && painted.isEmpty()) e.takeBack()
            painting = false
            moved = true
            pinch = 0f
        }
        return
    }
    if (fingers.size == 1) {
        downX = x
        downY = y
        moved = false
        dragUnit = 0
        dragTo = null
        dragStop = -1
        if (boxing || marking || handTo != "") return
        if (!running && !waiting() && !firing && !aiming && placing == null)
            stopAt(x, y)
                .takeIf { it >= 0 }
                ?.let {
                    dragStop = it
                    dragUnit = selected
                    return
                }
        if (!running && !waiting())
            unitAt(x, y) { mine(it) && (type(it).speed != 0.0 || it.t == "factory") }
                ?.let { dragUnit = it.id }
    } else {
        dragUnit = 0
        dragTo = null
        dragStop = -1
        tip = null
        box = null
        moved = true
        pinch = 0f
    }
}

fun GameScreen.pointerMove(id: Int, x: Float, y: Float) {
    val f = fingers[id] ?: return
    val ox = f.x
    val oy = f.y
    f.x = x
    f.y = y
    if (fingers.size >= 2) {
        val (a, b) = fingers.values.take(2)
        val d = max(20f, hypot(a.x - b.x, a.y - b.y))
        val an = atan2(a.y - b.y, a.x - b.x)
        val mx = (a.x + b.x) / 2
        val my = (a.y + b.y) / 2
        if (pinch > 0f) {
            view.zoom(pinch / d, mx, my)
            val q = turn(angle, an)
            twist += q
            if (turning) view.rig.ty -= q
            else if (abs(twist) > 0.17f) turning = true // the view only turns after a clear twist
            view.pan(mx - midX, my - midY)
        } else {
            twist = 0f
            turning = false
        }
        pinch = d
        angle = an
        midX = mx
        midY = my
        return
    }
    if (painting) {
        paintAt(x, y)
        return
    }
    if (!moved && hypot(x - downX, y - downY) > slop) {
        moved = true
        if (dragStop >= 0) {} else if (dragUnit != 0 && !(dragUnit in group && group.size > 1))
            select(dragUnit)
        else if (dragUnit != 0) selected = dragUnit
        if (dragUnit != 0) menu = ""
    }
    if (!moved) return
    if (boxing) {
        box = floatArrayOf(minOf(x, downX), minOf(y, downY), max(x, downX), max(y, downY))
        return
    }
    if (dragUnit != 0) {
        dragTo = tileAt(x, y)
        tip = tipAt(x, y)
    } else view.pan(x - ox, y - oy)
}

fun GameScreen.pointerUp(id: Int, x: Float, y: Float) {
    val single = fingers.size == 1
    fingers.remove(id)
    pinch = 0f
    if (!single) { // two fingers let go within 12 degrees of straight: straighten up
        if (turning && abs(turn(0f, view.rig.ty)) < 0.21f) view.rig.ty += turn(view.rig.ty, 0f)
        turning = false
        twist = 0f
        return
    }
    if (edit != null) {
        if (painting) {
            painting = false
            if (painted.isNotEmpty()) rebuildEdit(true) else edit?.takeBack()
        } else if (!moved) pickAt(x, y)
        return
    }
    box?.let { b ->
        pickBox(b)
        box = null
        boxing = false
        return
    }
    val e = ent(dragUnit)
    if (!moved) tap(x, y)
    else if (e != null && dragStop >= 0) {
        val to = tileAt(x, y)
        val p = pathOf(e)
        if (to != null && dragStop < p.size) {
            change {
                val d = plan.units.getOrPut(e.id) { Draft() }
                d.p = p.mapIndexed { i, w -> if (i == dragStop) to else w }
                d.t = null
                d.g = null
            }
            ui("order")
        }
    } else if (e != null) order(crew(), x, y)
    dragUnit = 0
    dragTo = null
    dragStop = -1
    tip = null
}

fun GameScreen.pointerCancel() {
    if (painting) {
        painting = false
        if (painted.isNotEmpty()) rebuildEdit(true)
    }
    fingers.clear()
    dragUnit = 0
    dragTo = null
    dragStop = -1
    tip = null
    box = null
    pinch = 0f
}

/**
 * Picks every vehicle inside a box drawn on the screen, or, with none in it, whatever of this
 * player's stands there.
 */
private fun GameScreen.pickBox(b: FloatArray) {
    val all =
        units().filter { e ->
            mine(e) && spot(e)?.let { it[0] in b[0]..b[2] && it[1] in b[1]..b[3] } == true
        }
    val l = all.filter { mobile(it) }.ifEmpty { all.take(1) }
    deselect()
    if (l.isEmpty()) {
        refuse("None of your units are in there")
        return
    }
    selected = l[0].id
    if (l.size > 1) group = LinkedHashSet(l.map { it.id })
    ui("select")
}

/**
 * Turns the view back the way it started and puts the zoom back, staying over the same spot. In the
 * editor the whole map is in view again.
 */
fun GameScreen.resetView() {
    if (edit != null) {
        view.rig.ty += turn(view.rig.ty, 0f)
        view.lookWhole()
        return
    }
    view.rig.ty += turn(view.rig.ty, 0f)
    view.rig.td = HOME_DIST
}

/** Mouse wheel or keys: zoom by a factor. */
fun GameScreen.zoom(factor: Float) = view.zoom(factor)

/** Zooms by a factor, keeping what is under a screen position where it is. */
fun GameScreen.zoomAt(factor: Float, x: Float, y: Float) = view.zoom(factor, x, y)

/** Turns the view by an angle, and moves it by screen pixels. */
fun GameScreen.turnView(by: Float) {
    view.rig.ty += by
}

fun GameScreen.panView(dx: Float, dy: Float) = view.pan(dx, dy)

internal fun GameScreen.tap(x: Float, y: Float) {
    if (marking) {
        val p = view.ground(x, y)
        val at = floatArrayOf(p[0] / 2.5f - 0.5f, p[2] / 2.5f - 0.5f)
        marking = false
        pings.add(floatArrayOf(at[0], at[1], 3f))
        net?.talk(
            "ping",
            buildJsonObject {
                put("x", JsonPrimitive(at[0]))
                put("y", JsonPrimitive(at[1]))
            },
        )
        ui("ready")
        return
    }
    if (handTo != "") return
    if (running || waiting()) {
        select(unitAt(x, y) { true }?.id ?: 0)
        return
    }
    val tile = tileAt(x, y)
    val kind = placing
    if (kind == PAD) { // a new pad waiting for its tile
        val g = tile?.let { growth()[sim.key(it[0], it[1])] }
        if (g != null && energy() >= g.cost) {
            change {
                plan.pads.add(tile[0] to tile[1])
                placing = null
            }
            ui("buy")
        } else
            refuse(
                if (g != null) short(g.cost)
                else "A new pad goes on one of the marked tiles, beside your own pads"
            )
        return
    }
    if (kind != null) { // a structure waiting for its pad
        if (
            tile != null &&
                sim.canPlace(me, kind, tile[0], tile[1], takenPads()) &&
                energy() >= Data.T.getValue(kind).cost
        ) {
            change {
                plan.builds.add(Triple(kind, tile[0], tile[1]))
                placing = null
            }
            ui("buy")
        } else
            refuse(
                if (energy() < Data.T.getValue(kind).cost) short(Data.T.getValue(kind).cost)
                else "Structures go on one of the marked pads"
            )
        return
    }
    if (aiming) { // an orbital strike waiting for its tile
        val e = ent(selected)
        if (
            e != null &&
                tile != null &&
                Hex.dist(e.x, e.y, tile[0], tile[1]) <= Data.ORBITAL.range &&
                energy() >= sim.orbitalCost(e)
        ) {
            change { plan.units.getOrPut(e.id) { Draft() }.strike = tile }
            aiming = false
            ui("buy")
        } else refuse("Out of range: pick a tile inside the outline")
        return
    }
    if (firing) { // a tile for the selected unit to fire at
        val e = ent(selected)
        val w = e?.let { lobber(it) }
        val station = tile?.let { p -> sim.s.nodes.firstOrNull { it.x == p[0] && it.y == p[1] } }
        if (e != null && station != null && razer(e)) {
            if (station.body.dead) refuse("That station is rubble already")
            else if (sim.teamOf(station.body) == team) refuse("That station is on your side")
            else {
                change {
                    for (q in (crew() + e).distinct()) if (razer(q))
                        plan.units
                            .getOrPut(q.id) { Draft() }
                            .let {
                                it.t = station.body.id
                                it.p = null
                                it.g = null
                            }
                }
                firing = false
                ui("attack")
            }
            return
        }
        val far = if (e != null && tile != null) Hex.dist(e.x, e.y, tile[0], tile[1]) else 99
        if (w != null && far <= w.range && far >= w.min) {
            change {
                plan.units
                    .getOrPut(e!!.id) { Draft() }
                    .let {
                        it.g = tile
                        it.p = null
                        it.t = null
                    }
            }
            firing = false
            ui("attack")
        } else
            refuse(
                if (w == null) "Tap a power station to shoot at"
                else if (far < w.min) "Too close: it can't fire that near"
                else "Out of range: pick a tile inside the outline"
            )
        return
    }
    val under = unitsAt(x, y) { true }
    val sel = ent(selected)
    // tapping where several of your units overlap picks the first, and tapping again moves on
    // to the next
    val own = under.filter { mine(it) }
    if (own.isNotEmpty()) {
        val pick = own[(own.indexOfFirst { it.id == selected } + 1) % own.size]
        // a second tap on the same vehicle straight away picks every vehicle of its kind
        val twice = pick.id == lastTap && time - lastTapAt < 0.45f && mobile(pick)
        lastTap = pick.id
        lastTapAt = time
        select(pick.id)
        menu = if (pick.t == "factory") "vehicles" else ""
        if (twice) selectKind()
        else {
            group.clear()
            ui("select")
        }
        return
    }
    val hit = under.firstOrNull()
    if (sel != null && mine(sel) && type(sel).speed != 0.0 && (hit != null || tile != null)) {
        order(crew(), x, y)
        return
    }
    if (sel != null && mine(sel) && type(sel).w != null && hit != null) {
        order(listOf(sel), x, y)
        return
    } // a gun emplacement can only be given a target
    if (tile != null && plan.builds.any { it.second == tile[0] && it.third == tile[1] }) {
        change { plan.builds.removeAll { it.second == tile[0] && it.third == tile[1] } }
        return
    }
    // nothing there but a power station: how it is doing
    val node = tile?.let { p -> sim.s.nodes.firstOrNull { it.x == p[0] && it.y == p[1] } }
    select(hit?.id ?: node?.body?.id?.takeIf { it in sim.byId } ?: 0)
    menu = ""
}

internal fun GameScreen.targetAt(who: List<Ent>, x: Float, y: Float) =
    unitAt(x, y) { t ->
        t.id > 0 && who.none { it.id == t.id } && (sim.teamOf(t) != team || type(t).speed != 0.0)
    }

/**
 * Sends units to what is under the finger: an enemy to attack, a friend to follow, or a tile to
 * walk to.
 */
internal fun GameScreen.order(who: List<Ent>, x: Float, y: Float) {
    if (who.isEmpty()) return
    val factory = who[0].t == "factory" // dragged from a factory: where its new vehicles go
    val target = if (factory) null else targetAt(who, x, y)
    val tile = tileAt(x, y)
    var sound = ""
    // nobody is sent where none of them can go, or at something none of them can hit
    if (target == null) {
        val k = tile?.let { sim.key(it[0], it[1]) } ?: return
        if (
            who.none { type(it).speed != 0.0 && sim.walk(k, type(it).cls == "a") } &&
                !(factory && sim.walk(k, false))
        ) {
            refuse(
                if (sim.tile(tile!![0], tile[1]) == Tile.WATER)
                    "Only flyers and hover tanks cross " +
                        if (sim.map.lava(tile[1] * sim.map.w + tile[0])) "lava" else "water"
                else "The cliff is in the way"
            )
            return
        }
    } else if (
        sim.teamOf(target) != team &&
            who.none { e -> sim.stats(e).w?.let { sim.canHit(it, target) } == true }
    ) {
        refuse(
            if (who.all { type(it).w == null }) "It has no weapon"
            else "Its weapon can't hit a ${type(target).name}"
        )
        return
    }
    if (adding && target == null && who.all { pathOf(it).size >= MAX_STOPS }) {
        refuse("$MAX_STOPS stops are the most there can be")
        return
    }
    fun ui(name: String) {
        if (sound != "attack") sound = name
    } // one sound for the whole group, not one each
    change {
        for (e in who) {
            val d = plan.units.getOrPut(e.id) { Draft() }
            if (target != null) {
                val w = sim.stats(e).w
                if (sim.teamOf(target) == team || (w != null && sim.canHit(w, target))) {
                    d.t = target.id
                    d.p = null
                    d.g = null
                    ui(if (sim.teamOf(target) == team) "order" else "attack")
                }
            } else if (tile != null && (type(e).speed != 0.0 || factory)) {
                // one more stop on the way if stops are being added, otherwise a new way
                // (a way it is still on from an earlier turn is gone on with too)
                val old = if (adding && !factory) pathOf(e) else emptyList()
                d.p =
                    if (old.size >= MAX_STOPS || old.lastOrNull().contentEquals(tile)) old
                    else old + tile
                d.t = null
                d.g = null
                ui("order")
            }
        }
    }
    if (sound != "") this.ui(sound)
}

internal fun GameScreen.tileAt(sx: Float, sy: Float): IntArray? {
    val t = view.tileAt(sx, sy)
    return if (sim.inside(t[0], t[1])) t else null
}

/**
 * Every unit whose picture is under a finger. Vehicles come before structures, because a vehicle
 * parked beside a building is the smaller thing to hit; then nearest first.
 */
private fun GameScreen.unitsAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): List<Ent> {
    val hits = ArrayList<Pair<Ent, Float>>()
    for (e in units()) {
        if (!ok(e) || !(mine(e) || sim.shown(team, e))) continue
        val p = spot(e) ?: continue
        val d = hypot(p[0] - sx, p[1] - sy)
        if (d < max(p[2], slop * 2)) hits.add(e to d / max(p[2], 1f))
    }
    return hits
        .sortedWith(compareBy({ if (type(it.first).cls == "s") 1 else 0 }, { it.second }))
        .map { it.first }
}

internal fun GameScreen.unitAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): Ent? =
    unitsAt(sx, sy, ok).firstOrNull()
