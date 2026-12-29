// The map editor and the scenario editor, by finger on the board.
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.game.backToEdit
import io.github.lionblaze55.countermand.core.game.closeEdit
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.editBrush
import io.github.lionblaze55.countermand.core.game.editMirror
import io.github.lionblaze55.countermand.core.game.editSide
import io.github.lionblaze55.countermand.core.game.editUndo
import io.github.lionblaze55.countermand.core.game.editUnit
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.home
import io.github.lionblaze55.countermand.core.game.openEdit
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.tryEdit
import io.github.lionblaze55.countermand.core.game.zoom
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Hex
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Painting a map, undo, mirror, mixed land and lava, and trying it out. */
internal fun Bench.editor() {
    // the map editor: paint a wall of cliff with one stroke, see the problem it causes, take it
    // back, save
    val draft = MapEdit.blank("My map", "desert", 21, 15)
    game.openEdit(draft)
    frames(20)
    shot("15-editor", menu = "edit")
    check(game.hud.edit?.problems?.isEmpty() == true) {
        "a blank map should be playable: ${game.hud.edit?.problems}"
    }
    game.editBrush('#')
    val a = game.view.project(wx(Hex.planeX(10, 0)), 0f, wx(Hex.planeY(0)))
    val b = game.view.project(wx(Hex.planeX(10, 14)), 0f, wx(Hex.planeY(14)))
    game.pointerDown(1, a[0], a[1])
    for (i in 1..60) game.pointerMove(
        1,
        a[0] + (b[0] - a[0]) * i / 60f,
        a[1] + (b[1] - a[1]) * i / 60f,
    )
    frames(1)
    shot("16-editor-painting", menu = "edit")
    game.pointerUp(1, b[0], b[1])
    frames(2)
    check(game.hud.edit!!.problems.any { "cannot get" in it }) {
        "a wall across the map should cut the bases off: ${game.hud.edit!!.problems} ${draft.count('#')}"
    }
    shot("17-editor-wall", menu = "edit")
    game.editUndo()
    frames(2)
    check(game.hud.edit!!.problems.isEmpty() && draft.count('#') == 0) {
        "undo did not take the wall back"
    }
    game.editBrush('t')
    tapTile(8, 5)
    frames(2)
    check(draft.at(8, 5) == 't') { "a tap did not paint trees" }
    game.editMirror()
    game.editBrush('~')
    tapTile(4, 3)
    frames(2)
    val far = draft.opposite(4, 3)
    check(draft.at(4, 3) == '~' && draft.at(far[0], far[1]) == '~') {
        "Mirror did not paint the opposite tile"
    }
    game.editMirror()
    shot("17b-editor-mirror", menu = "edit")
    // other kinds of land painted onto a desert map: a patch of ice with its trees, and a strip of
    // jungle
    game.editBrush('t')
    tapTile(9, 6)
    tapTile(10, 8)
    game.editBrush('i')
    for (y in 5..9) for (x in 8..12) tapTile(x, y)
    game.editBrush('j')
    for (x in 13..17) for (y in 10..12) tapTile(x, y)
    game.editBrush('t')
    tapTile(15, 11)
    check(
        draft.landAt(10, 7) == 'i' &&
            draft.landAt(15, 11) == 'j' &&
            game.sim.map.land(7 * draft.w + 10) == "ice"
    ) {
        "painting land did not take"
    }
    frames(4)
    shot("17c-editor-land", menu = "edit")
    // lava beside water on a desert map, and in the pits of a station
    game.editBrush('~')
    for (y in 2..4) for (x in 10..12) tapTile(x, y)
    game.editBrush(MapEdit.LAVA)
    for (y in 2..4) for (x in 13..15) tapTile(x, y)
    for (y in 11..13) tapTile(5, y)
    frames(4)
    check(game.sim.map.lava(3 * draft.w + 14) && !game.sim.map.lava(3 * draft.w + 11)) {
        "lava and water are not told apart"
    }
    shot("17d-editor-lava", menu = "edit")
    val deck = MapEdit.from(Data.map("keep"), "Deck")
    game.openEdit(deck)
    game.editBrush(MapEdit.LAVA)
    frames(20)
    for ((k, t) in game.sim.map.t.withIndex()) if (t == Tile.WATER) tapTile(k % deck.w, k / deck.w)
    for (x in 9..11) tapTile(x, 5)
    frames(20)
    shot("17e-editor-deck", menu = "edit")
    check(game.sim.map.t.indices.any { game.sim.map.lava(it) }) { "no lava on a station" }
    game.openEdit(draft)
    frames(4)
    Data.register(host.maps.save(draft))
    shot("18-editor-list", menu = "maps")
    game.tryEdit()
    frames(10)
    check(game.hud.edit == null && game.hud.energy > 0) {
        "trying the map out did not start a battle"
    }
    turn()
    game.backToEdit()
    frames(2)
    check(game.hud.edit != null) { "did not get back to the editor" }
    game.closeEdit()
    frames(2)
}

/** Units placed in the editor, and the huge map. */
internal fun Bench.scenario() {
    frames(20)
    val e = SceneEdit(MapEdit.blank("Last stand", "ice", 21, 15).map())
    game.openEdit(e)
    frames(19)
    check(!e.paints && game.hud.edit!!.sides.size == 2) {
        "the sides offered are ${game.hud.edit!!.sides}"
    }
    shot("${sized}60-units", menu = "edit")
    game.editUnit("tank")
    tapTile(6, 4)
    tapTile(6, 6)
    game.editUnit("factory")
    tapTile(6, 9)
    game.editUnit("laser")
    tapTile(10, 6)
    game.editSide(1)
    game.editUnit("mech")
    tapTile(14, 5)
    game.editMirror()
    game.editUnit("drone")
    tapTile(13, 9)
    game.editMirror()
    frames(16)
    check(
        e.scene.units.size == 7 &&
            e.unitAt(14, 5)?.side == 1 &&
            e.unitAt(6, 4)?.kind == "tank" &&
            e.opposite(13, 9).let { e.unitAt(it[0], it[1]) }?.side == 0
    ) {
        "units placed: ${e.map().units.map { "${it.kind} ${it.side} ${it.x},${it.y}" }}"
    }
    check(game.sim.s.ents.size == 9) { "the editor shows ${game.sim.s.ents.size} units" }
    shot("${sized}61-units-placed", menu = "edit")
    // the button that puts the view back is there once the view has moved, and all of the map
    // is in view after it
    check(!game.hud.edit!!.viewMoved) { "the editor's view counts as moved from the start" }
    val rig = game.view.rig
    val home = floatArrayOf(rig.tx, rig.tz, rig.td)
    game.zoom(0.5f)
    rig.ty = 2.4f
    rig.tx += 12f
    frames(40)
    check(game.hud.edit!!.viewMoved) { "the moved view is not noticed" }
    shot("${sized}61-units-turned", menu = "edit")
    game.resetView()
    frames(90)
    check(
        !game.hud.edit!!.viewMoved &&
            abs(rig.x - home[0]) < 0.5f &&
            abs(rig.dist - home[2]) < 0.5f &&
            abs(sin(rig.yaw)) < 0.02f &&
            cos(rig.yaw) > 0
    ) {
        "the view did not go back: ${rig.x} ${rig.dist} ${rig.yaw}"
    }
    // a building can't stand on a station, and the editor says why
    game.editUnit("silo")
    tapTile(10, 7)
    frames(1)
    check(e.scene.units.size == 7 && game.hud.edit!!.refused != "" && e.canUndo) {
        "a silo on the station: ${game.hud.edit!!.refused}"
    }
    shot("${sized}62-units-refused", menu = "edit")
    game.editUnit("-")
    tapTile(6, 6)
    check(e.scene.units.size == 6) { "Remove did not take a unit off" }
    // it is saved with its units and played with them
    val m = host.maps.save(e)
    Data.register(m)
    game.newMatch(m.id, "easy")
    game.attract = false
    frames(20)
    check(
        game.sim.s.ents.count { it.o == 0 } == 5 &&
            game.sim.s.ents.count { it.o == 1 } == 3 &&
            game.sim.s.nodes[0].owner == 0
    ) {
        "the battle began with ${game.sim.s.ents.map { "${it.t}${it.o}" }}, station ${game.sim.s.nodes[0].owner}"
    }
    val tank = game.sim.s.ents.first { it.t == "tank" }
    tapUnit(tank.id)
    check(game.hud.sel?.kind == "tank") { "a unit from the map can't be picked" }
    shot("${sized}63-scenario")
    game.deselect()
    game.execute()
    frames(330)
    check(game.sim.s.turn == 2) { "the scenario's first turn did not run" }
    // the largest map there can be: painted and zoomed out until all of it shows
    val (_, bw, bh) = MapEdit.SIZES.last()
    val big = MapEdit.blank("Huge", "desert", bw, bh)
    game.openEdit(big)
    frames(3)
    repeat(30) { game.zoom(1.3f) }
    frames(60)
    game.editBrush('#')
    tapTile(20, 20)
    check(big.at(20, 20) == '#') { "painting on the huge map missed" }
    shot("${sized}64-huge", menu = "edit")
    game.closeEdit()
    run {
        game.newMatch("country", "easy")
        game.attract = true
        frames(20)
        val v = game.view
        repeat(30) { v.zoom(1.3f) }
        v.look(game.sim.w / 2, game.sim.h / 2)
        v.jump()
        frames(4)
        shot("${sized}65-country", menu = "none")
    }
    game.newMatch("country", "easy")
    game.attract = false
    game.setOpt(game.opt.copy(mini = true))
    frames(40)
    shot("${sized}66-country-battle")
    game.setOpt(game.opt.copy(mini = false))
    host.maps.delete(m)
    Data.forget(m.id)
}
