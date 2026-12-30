/*
 * The map editor and the scenario editor, as far as the game is in them: what is being made is on
 * the board like a battle's, and a finger paints on it, places units, or picks a spot. What may be
 * done to a map is in MapEdit.kt and to a scenario in SceneEdit.kt; the editors' buttons are in the
 * screens (EditUi.kt, SceneUi.kt). The fields these work on are under "the editors" in
 * GameScreen.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Clause
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Part
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.Rgb
import io.github.lionblaze55.countermand.core.gfx.effects
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.*

/** Opens the editor on a map or a scenario. */
fun GameScreen.openEdit(e: Edit) {
    leaveNet()
    edit = e
    draft = e
    mission = null
    attract = false
    rebuildEdit(false)
}

/** Back to the editor after trying it out. */
fun GameScreen.backToEdit() {
    draft?.let { openEdit(it) }
}

/** Leaves the editor. The main menu's backdrop goes back to an ordinary map. */
fun GameScreen.closeEdit() {
    edit = null
    newMatch(if (mapId.startsWith("u_")) "fords" else mapId, with = Rules())
    draft = null // only now: that board is no battle to go back to
    unsaved?.done()
}

/** Plays what is being made against bots, a scenario by its own rules. */
fun GameScreen.tryEdit() {
    val m = (edit ?: return).map()
    Data.register(m)
    newMatch(m.id, "normal", m.plot?.rules ?: Rules())
}

/** Saves what is being made. Its name then, or null if it could not be written. */
fun GameScreen.saveEdit(store: MapStore): String? {
    val e = edit ?: return null
    val m = runCatching { store.save(e) }.getOrNull() ?: return null
    Data.register(m)
    unsaved?.done()
    return m.name
}

fun GameScreen.editMirror() {
    edit?.let { it.mirror = !it.mirror }
}

fun GameScreen.editUndo() {
    if (edit?.undo() == true) {
        ui("click")
        rebuildEdit(true)
    } else ui("deny")
}

fun GameScreen.editName(name: String) {
    edit?.let { if (name.isNotBlank()) it.name = name.trim() }
}

// --- the land

fun GameScreen.editBrush(ch: Char) {
    (edit as? MapEdit)?.brush = ch
}

fun GameScreen.editTheme(theme: String) {
    (edit as? MapEdit)?.let {
        it.theme = theme
        rebuildEdit(true)
    }
}

/** From a scenario to the map editor, for its land. */
fun GameScreen.editLand() {
    (edit as? SceneEdit)?.let { openEdit(MapEdit.from(it.land, it.name, it)) }
}

/** And back again, with the land as it is now or as it was. */
fun GameScreen.landDone(use: Boolean) {
    val e = edit as? MapEdit ?: return
    val sc = e.scene ?: return
    if (use) sc.onLand(e)
    openEdit(sc)
}

// --- a scenario

private inline fun GameScreen.scene(f: (SceneEdit) -> Unit) {
    (edit as? SceneEdit)?.let(f)
}

/** Picks a unit to place, "-" to take units off, or "" for neither. */
fun GameScreen.editUnit(kind: String) = scene { it.unit = kind }

/** Picks whose units are placed. Their pictures are drawn again in that side's colour. */
fun GameScreen.editSide(side: Int) = scene {
    if (it.side != side) {
        it.side = side
        portraits.clear()
    }
}

/** Changes anything about a scenario. The board follows where it shows. */
fun GameScreen.editScene(f: (Scene) -> Scene) = scene { e ->
    val was = e.scene
    e.change(f)
    if (e.scene.sides != was.sides || e.scene.units != was.units) {
        portraits.clear()
        rebuildEdit(true)
    }
}

/** Starts picking on the board where a clause is about. */
fun GameScreen.editPick(at: At) = scene { it.pick(at) }

fun GameScreen.editPickSize(r: Int) = scene { it.pickSize(r) }

fun GameScreen.editPicked(use: Boolean) = scene { it.picked(use) }

/**
 * The colours the sides are shown in while editing: only to tell them apart, and teams from each
 * other.
 */
private fun colors(e: Edit) = Data.colorsFor(e.teams())

/**
 * Builds the landscape again from what is being edited. Every base gets a headquarters so its place
 * and colour show.
 */
internal fun GameScreen.rebuildEdit(keepView: Boolean) {
    val e = edit ?: return
    val m = e.board()
    Data.register(m)
    val r = view.rig
    val cam = floatArrayOf(r.tx, r.tz, r.td, r.ty)
    val c = colors(e)
    sim =
        Sim.create(
            Cfg(
                m.id,
                1,
                m.starts.indices.map { PlayerCfg("Base ${it + 1}", "idle", it, c[it], it) },
            )
        )
    view.load(sim)
    plan = Plan()
    undo.clear()
    selected = 0
    group.clear()
    adding = false
    placing = null
    aiming = false
    menu = ""
    running = false
    before.clear()
    painted.clear()
    if (keepView) {
        r.tx = cam[0]
        r.tz = cam[1]
        r.td = cam[2]
        r.ty = cam[3]
    } else {
        view.lookWhole()
        r.ty = 0f
    }
    view.clampCam()
    view.jump()
    view.fog(null, 0f, true)
}

/** A finger on the board while something is picked to paint or place. */
internal fun GameScreen.paintAt(x: Float, y: Float) {
    val e = edit ?: return
    val t = view.tileAt(x, y)
    if (!e.paint(t[0], t[1])) {
        // only a tap is told why not: a finger drawn over many tiles passes some that won't do
        if (e.refused != "" && painted.isEmpty() && !moved) ui("deny")
        return
    }
    ui("tick")
    for (p in listOf(t, e.opposite(t[0], t[1]))) if (e.inside(p[0], p[1]))
        tint(e, p[0], p[1])?.let { painted[p[1] * e.w + p[0]] = it }
}

/** A tap while a place is being picked. */
internal fun GameScreen.pickAt(x: Float, y: Float) = scene { e ->
    if (e.picking == null) return@scene
    val t = view.tileAt(x, y)
    ui(if (e.pickAt(t[0], t[1])) "select" else "deny")
}

/** What a changed tile looks like until the landscape is built again. */
private fun GameScreen.tint(e: Edit, x: Int, y: Int): Rgb? =
    when (e) {
        is MapEdit -> {
            val land = e.brush in MapText.LAND_CHARS
            if (land && e.at(x, y) == ' ') null
            else tint(if (land || e.brush == MapEdit.LAVA) e.brush else e.at(x, y))
        }
        is SceneEdit ->
            e.unitAt(x, y)?.let { Rgb.hex(Data.COLORS[colors(e)[it.side]]) } ?: tint('.')
        else -> null
    }

/** The spot, the area or the unit a clause is about, marked on the ground. */
internal fun GameScreen.place(c: Clause, color: Rgb, bright: Float) {
    if (!c.placed) return
    if (Part.AREA in c.kind.parts) view.reach(c.x, c.y, c.r, 0, color, bright, 0.14f)
    else view.reticle(wx(Hex.planeX(c.x, c.y)), 0.2f, wx(Hex.planeY(c.y)), 1.3f, color, bright)
}

/** One frame of the editor: all of it in view with no fog, and the stroke in progress. */
internal fun GameScreen.editFrame(e: Edit, dt: Float) {
    view.updateCam(dt)
    view.fog(null, dt)
    view.grid = 0.55f
    view.units(sim, 1f, dt, 0, true) { null }
    for ((k, c) in painted) view.tile(k % e.w, k / e.w, c, 0.8f)
    val col = colors(e)
    val sc = e as? SceneEdit
    if (sc != null) {
        val pk = sc.picking
        for (c in sc.scene.plot.goals) if (pk == null) place(c, Renderer.YELLOW, 0.8f)
        for (h in sc.scene.plot.events) for (c in h.acts + h.on) if (pk == null)
            place(c, Renderer.ORB, 0.6f)
        if (pk != null) place(pk.clause, Renderer.YELLOW, 1f)
        nextPortrait(col[sc.side])
    }
    view.effects(dt)
    view.frame(dt)
    val sides =
        sim.map.starts.mapIndexed { i, at ->
            val p = view.project(wx(Hex.planeX(at[0], at[1])), 2.6f, wx(Hex.planeY(at[1])))
            fun part(v: Float, of: Int) = Math.round(v / of * 500) / 500f
            EditSide(Data.COLORS[col[i]], part(p[0], view.vw), part(p[1], view.vh))
        }
    hud =
        Hud(
            0,
            0,
            0,
            true,
            0f,
            5f,
            false,
            false,
            false,
            false,
            "",
            emptyList(),
            "",
            false,
            "",
            0,
            e.name,
            "",
            false,
            edit =
                EditHud(
                    e.name,
                    e.w,
                    e.h,
                    e.canUndo,
                    e.changed,
                    e.problems(),
                    e.mirror,
                    e.refused,
                    sides,
                    view.offWhole(),
                    (e as? MapEdit)?.let {
                        LandHud(it.theme, it.brush, it.canMix, it.scene != null)
                    },
                    sc?.let { SceneHud(it.unit, it.side, it.scene, it.map(), it.picking) },
                ),
            opt = opt,
            color = if (sc != null) Data.COLORS[col[sc.side]] else 0x2f9bff,
        )
}

private fun tint(ch: Char) =
    when (ch) {
        '#' -> Rgb.of(0.35f, 0.33f, 0.36f)
        '~' -> Rgb.of(0.15f, 0.5f, 0.85f)
        MapEdit.LAVA -> Rgb.of(1f, 0.35f, 0.08f)
        't' -> Rgb.of(0.2f, 0.6f, 0.25f)
        'c' -> Rgb.of(0.6f, 0.45f, 0.3f)
        'o' -> Rgb.of(0.75f, 0.75f, 0.78f)
        'H',
        in 'A'..'F' -> Renderer.YELLOW
        'N' -> Rgb.of(1f, 0.55f, 0.15f)
        ' ' -> Rgb.of(0.02f, 0.02f, 0.03f)
        in '1'..'9' -> Rgb.of(0.35f, 0.88f, 1f)
        'j' -> Rgb.of(0.25f, 0.5f, 0.2f)
        'd' -> Rgb.of(0.75f, 0.55f, 0.32f)
        'i' -> Rgb.of(0.72f, 0.82f, 0.9f)
        'l' -> Rgb.of(0.42f, 0.3f, 0.3f)
        else -> Rgb.of(0.6f, 0.62f, 0.5f)
    }
