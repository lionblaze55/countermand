/*
 * The map editor, as far as the game is in it: the map being made is on the board like a battle's,
 * and a finger paints on it. What a map is and what may be done to one is in MapEdit.kt; the
 * editor's buttons are in the screens (EditUi.kt). The fields these work on are under "the map
 * editor" in GameScreen.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.Rgb
import io.github.lionblaze55.countermand.core.sim.*

/** Opens the editor on a map. */
fun GameScreen.editMap(e: MapEdit) {
    leaveNet()
    edit = e
    draft = e
    mission = null
    attract = false
    rebuildEdit(false)
}

/** Back to the editor after trying the map out. */
fun GameScreen.backToEdit() {
    draft?.let {
        edit = it
        mission = null
        attract = false
        rebuildEdit(false)
    }
}

/** Leaves the editor. The main menu's backdrop goes back to an ordinary map. */
fun GameScreen.closeEdit() {
    edit = null
    draft = null
    newMatch(if (mapId.startsWith("u_")) "fords" else mapId)
}

fun GameScreen.editBrush(ch: Char) {
    edit?.let {
        it.brush = ch
        if (ch != '!') it.unit = ""
    }
}

/** Picks a unit to place, "-" to take units off, or "" for neither. */
fun GameScreen.editUnit(kind: String) {
    edit?.let {
        it.brush = '!'
        it.unit = kind
    }
}

/** Picks whose units are placed. Their pictures are drawn again in that side's colour. */
fun GameScreen.editSide(side: Char) {
    edit?.let {
        if (it.side != side) {
            it.side = side
            portraits.clear()
        }
    }
}

/** Makes a side of the map being edited a bot's or a player's, or moves it to the next team. */
fun GameScreen.editBot(side: Char, bot: Boolean) {
    edit?.let { it.forBot(side, bot) }
}

fun GameScreen.editTeam(side: Char) {
    edit?.let {
        it.nextTeam(side)
        portraits.clear()
        rebuildEdit(true)
    }
}

/**
 * The colours the sides are shown in while a map is being made: only to tell them apart, and teams
 * from each other.
 */
internal fun GameScreen.editColors(e: MapEdit) = Data.colorsFor(e.sides().map { e.teamOf(it) })

internal fun GameScreen.sideColor() =
    edit?.let { e -> editColors(e).getOrNull(e.sides().indexOf(e.side)) } ?: 0

fun GameScreen.editMirror() {
    edit?.let { it.mirror = !it.mirror }
}

fun GameScreen.editUndo() {
    if (edit?.undo() == true) {
        ui("click")
        rebuildEdit(true)
    } else ui("deny")
}

fun GameScreen.editTheme(theme: String) {
    edit?.let {
        it.theme = theme
        rebuildEdit(true)
    }
}

fun GameScreen.editName(name: String) {
    edit?.let { if (name.isNotBlank()) it.name = name.trim() }
}

/**
 * Builds the landscape again from the editor's text. Every base gets a headquarters so its place
 * and colour show.
 */
internal fun GameScreen.rebuildEdit(keepView: Boolean) {
    val e = edit ?: return
    val m = e.map()
    Data.register(m)
    val r = view.rig
    val cam = floatArrayOf(r.tx, r.tz, r.td, r.ty)
    sim =
        Sim.create(
            Cfg(
                m.id,
                1,
                null,
                false,
                editColors(e).let { c ->
                    m.starts.indices.map { PlayerCfg("Base ${it + 1}", "idle", it, c[it], it) }
                },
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

internal fun GameScreen.paintAt(x: Float, y: Float) {
    val e = edit ?: return
    val t = view.tileAt(x, y)
    val land = e.brush in MapText.LAND_CHARS
    val fresh = painted.isEmpty()
    if (e.brush == '!') {
        if (e.paint(t[0], t[1])) {
            ui("tick")
            for (p in listOf(t, e.opposite(t[0], t[1]))) if (
                p[0] in 0 until e.w && p[1] in 0 until e.h
            )
                painted[p[1] * e.w + p[0]] =
                    e.unitAt(p[0], p[1])?.let {
                        Rgb.hex(
                            Data.COLORS[editColors(e).getOrElse(e.sides().indexOf(it.side)) { 0 }]
                        )
                    } ?: tint('.')
        } else if (e.refused != "" && fresh && !moved) ui("deny")
        return
    }
    if (e.paint(t[0], t[1])) {
        ui("tick")
        for (p in listOf(t, e.opposite(t[0], t[1]))) if (
            p[0] in 0 until e.w && p[1] in 0 until e.h && (!land || e.at(p[0], p[1]) != ' ')
        )
            painted[p[1] * e.w + p[0]] = tint(if (land) e.brush else e.at(p[0], p[1]))
    }
}

private fun GameScreen.tint(ch: Char) =
    when (ch) {
        '#' -> Rgb.of(0.35f, 0.33f, 0.36f)
        '~' -> Rgb.of(0.15f, 0.5f, 0.85f)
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
