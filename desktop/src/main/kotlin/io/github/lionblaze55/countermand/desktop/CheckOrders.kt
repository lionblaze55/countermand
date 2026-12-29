// Giving orders: everything a finger can tell a unit to do.
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.boxSelect
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.fireAtTile
import io.github.lionblaze55.countermand.core.game.home
import io.github.lionblaze55.countermand.core.game.nextIdle
import io.github.lionblaze55.countermand.core.game.pointerCancel
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.selectArmy
import io.github.lionblaze55.countermand.core.game.selectKind
import io.github.lionblaze55.countermand.core.game.special
import io.github.lionblaze55.countermand.core.game.stop
import io.github.lionblaze55.countermand.core.game.takeBack
import io.github.lionblaze55.countermand.core.game.upgrades
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.UnitOrder
import kotlin.math.hypot

/**
 * Routes, stopping, group upgrades, why something can't be done, and orders for a vehicle that is
 * not there yet.
 */
internal fun Bench.planning() {
    frames(20)
    // a unit still under way from the turn before is stopped, and stays where it is
    game.newMatch("fords", "easy")
    frames(40)
    fun open(near: Ent, d: IntRange, seen: Boolean = true) =
        (0 until game.sim.w * game.sim.h)
            .map { it % game.sim.w to it / game.sim.w }
            .filter { (x, y) ->
                game.sim.tile(x, y) == Tile.OPEN &&
                    Hex.dist(x, y, near.x, near.y) in d &&
                    game.sim.s.ents.none { it.x == x && it.y == y } &&
                    (!seen || at(x, y).let { it[0] in 220f..w - 700f && it[1] in 200f..h - 200f })
            }
            .sortedBy { (x, y) -> Hex.dist(x, y, near.x, near.y) }
    val hq2 = game.sim.s.ents.first { it.o == 0 && it.t == "hq" }
    val o1 = open(hq2, 2..5)
    val u1 = game.sim.spawn("tank", 0, o1[0].first, o1[0].second)
    game.sim.spawn("tank", 0, o1[1].first, o1[1].second)
    game.sim.occupancy()
    game.sim.refresh()
    frames(90)
    val away = open(u1, 9..30, false).last()
    tapUnit(u1.id)
    game.sim.byId[u1.id]!!.path = arrayListOf(intArrayOf(away.first, away.second))
    frames(2)
    check(game.hud.hasOrder) { "a unit under way from an earlier turn has nothing to stop" }
    shot("31-route")
    game.stop()
    frames(1)
    check(!game.hud.hasOrder) { "Stop did not take" }
    val stood = u1.x to u1.y
    turn()
    check(game.sim.byId[u1.id]!!.let { it.x to it.y } == stood) { "the stopped unit went on" }
    // both tanks upgraded with one tap, and taken back with another
    game.deselect()
    frames(1)
    tapUnit(u1.id)
    game.selectKind()
    game.sim.s.players[0].energy = 1000
    game.upgrades()
    frames(1)
    val line = game.hud.menu.first { it.enabled }
    val had = game.hud.energy
    check(game.hud.menuTitle == "Upgrade 2 Walker Tanks") { game.hud.menuTitle }
    game.choose(line.id)
    frames(1)
    check(game.hud.energy == had - line.cost && line.cost == 2 * Data.up("tank", line.id)!!.cost) {
        "upgrading both cost ${had - game.hud.energy}, the list said ${line.cost}"
    }
    shot("32-group-upgrade")
    game.choose(line.id)
    frames(1)
    check(game.hud.energy == had) { "taking the upgrade back did not give the energy back" }
    // what can't be done says why
    val locked = Data.UP.getValue("tank").firstOrNull { it.req != null }
    if (locked != null) {
        game.choose(locked.id)
        frames(1)
        check(game.hud.alert && game.hud.hint.startsWith("Needs")) {
            "a locked upgrade does not say what it needs: '${game.hud.hint}'"
        }
    }
    game.sim.s.players[0].energy = 40
    game.deselect()
    game.build()
    game.choose("silo")
    frames(1)
    check(game.hud.alert && "Not enough energy" in game.hud.hint) {
        "no reason for what is too dear: '${game.hud.hint}'"
    }
    shot("33-reason")
    game.closeMenu()
    // a factory: dragged from it, new vehicles go to where the finger lets go
    game.sim.s.players[0].energy = 2000
    val padk =
        game.sim.map.zone.entries
            .first {
                it.value == ("hq" to 0) &&
                    it.key !in game.sim.s.ents.map { e -> game.sim.key(e.x, e.y) }
            }
            .key
    val fac = game.sim.spawn("factory", 0, padk % game.sim.w, padk / game.sim.w)
    game.sim.occupancy()
    game.sim.refresh()
    frames(90)
    val rally = open(fac, 3..5).last()
    val f0 = game.view.screen(fac.id)!!
    val f1 = at(rally.first, rally.second)
    tapUnit(fac.id)
    game.choose("tank")
    game.pointerDown(1, f0[0], f0[1])
    game.pointerMove(1, (f0[0] + f1[0]) / 2, (f0[1] + f1[1]) / 2)
    game.pointerMove(1, f1[0], f1[1])
    frames(1)
    check(game.hud.tip?.text == "New vehicles go here") { "the label says ${game.hud.tip}" }
    shot("34-factory-exit")
    game.pointerUp(1, f1[0], f1[1])
    frames(1)
    check(!game.hud.alert) {
        "an old refusal is still there after something that worked: ${game.hud.hint}"
    }
    turn()
    val made = game.sim.s.ents.filter { it.o == 0 && it.t == "tank" }.maxBy { it.id }
    repeat(2) { turn() }
    check(made.id > fac.id && Hex.dist(made.x, made.y, rally.first, rally.second) <= 1) {
        "the new tank is at ${made.x},${made.y} and not by $rally"
    }
    // a new vehicle can be told what to do before it is there: it stands beside the factory,
    // picked, and takes orders like any other
    game.deselect()
    frames(1)
    val away1 = open(fac, 3..5).maxBy { (x, y) -> Hex.dist(x, y, rally.first, rally.second) }
    val e1 = game.hud.energy
    tapUnit(fac.id)
    game.choose("hover")
    frames(1)
    check(
        game.hud.coming &&
            game.hud.sel?.name == "Hover Tank" &&
            game.hud.energy == e1 - Data.T.getValue("hover").cost
    ) {
        "the ordered hover tank is not picked: ${game.hud.sel}"
    }
    check(game.hud.hasOrder && game.hud.idle >= 0) { "it should follow the factory's way" }
    shot("38-new-vehicle")
    tapTile(away1.first, away1.second)
    check(game.hud.coming && game.hud.hasOrder && !game.hud.alert) {
        "sending the new tank did not work: '${game.hud.hint}'"
    }
    shot("39-new-vehicle-sent")
    for (kind in Data.VEHICLES.filter { it !in Data.VEHICLE_NEEDS }) {
        game.deselect()
        tapUnit(fac.id)
        if (!game.hud.menu.first { it.id == kind }.on) game.choose(kind)
        frames(1)
        val p = game.sim.arrival(fac, kind, UnitOrder(), game.sim.byId[fac.id]!!.path)!!
        val q = game.view.screen(kind, p[0], p[1])
        game.deselect()
        frames(1)
        var tries = 0
        do {
            tap(q[0], q[1])
        } while (!game.hud.coming && ++tries < 3)
        check(game.hud.coming) {
            "a finger on the new $kind does not pick it but ${game.hud.sel?.name}"
        }
    }
    game.deselect()
    tapUnit(fac.id)
    game.choose("hover")
    frames(1)
    tapTile(away1.first, away1.second)
    // the same with a drag, onto an enemy
    val foe =
        open(fac, 3..5)
            .maxBy { (x, y) -> Hex.dist(x, y, away1.first, away1.second) }
            .let { (x, y) -> game.sim.spawn("tank", 1, x, y) }
    foe.hp = 500.0
    game.sim.occupancy()
    game.sim.refresh()
    frames(90)
    game.deselect()
    frames(1)
    val near =
        game.sim
            .arrival(
                fac,
                "hover",
                UnitOrder(p = listOf(intArrayOf(away1.first, away1.second))),
                emptyList(),
            )!!
            .let { it[0] to it[1] }
    val g1 = game.view.screen("hover", near.first, near.second)
    val g2 = game.view.screen(foe.id)!!
    game.pointerDown(1, g1[0], g1[1])
    game.pointerMove(1, (g1[0] + g2[0]) / 2, (g1[1] + g2[1]) / 2)
    game.pointerMove(1, g2[0], g2[1])
    frames(1)
    check(game.hud.tip?.text == "Attack Walker Tank") { "the label says ${game.hud.tip}" }
    game.pointerUp(1, g2[0], g2[1])
    frames(1)
    shot("40-new-vehicle-attacks")
    // what it can't do yet it says, and taking it back gives the energy back and forgets its
    // orders
    game.upgrades()
    frames(1)
    check(game.hud.alert && "once it is built" in game.hud.hint) {
        "upgrading it: '${game.hud.hint}'"
    }
    game.special()
    frames(1)
    check("once it is built" in game.hud.hint) { "its special: '${game.hud.hint}'" }
    game.takeBack()
    frames(1)
    check(!game.hud.coming && game.hud.energy == e1 && game.hud.factory) {
        "taking it back left ${game.hud.energy} of $e1"
    }
    game.undo()
    frames(1)
    // the army takes it along, and it stays picked when it has arrived
    game.selectArmy()
    frames(1)
    check(game.hud.picked == game.sim.s.ents.count { it.o == 0 && it.t == "tank" } + 1) {
        "the army left the new one out: ${game.hud.picked}"
    }
    game.deselect()
    tapUnit(fac.id)
    check(game.hud.menuKind == "vehicles") { "tapping the factory opened '${game.hud.menuKind}'" }
    game.choose("hover")
    frames(1)
    check(!game.hud.coming && game.hud.energy == e1) { "the line in the list did not take it back" }
    game.choose("hover")
    frames(1)
    check(game.hud.coming) { "ordering it again: ${game.hud.sel}" }
    tapTile(away1.first, away1.second)
    game.execute()
    frames(1)
    check(!game.hud.coming && game.hud.sel?.name == "Hover Tank") {
        "it is no longer picked: ${game.hud.sel}"
    }
    turnEnd()
    val sent = game.sim.s.ents.last { it.o == 0 && it.t == "hover" }
    check(sent.t == "hover" && Hex.dist(sent.x, sent.y, away1.first, away1.second) <= 1) {
        "the new hover tank is at ${sent.x},${sent.y} and not by $away1"
    }
    foe.hp = 0.0
    game.sim.s.ents.remove(foe)
    game.sim.byId.remove(foe.id)
    game.sim.occupancy()
    game.sim.refresh()
    game.deselect()
    frames(2)
    // an order dragged to the edge of the screen takes the view along
    val cam = game.view.rig.tx
    val g0 = game.view.screen(made.id)!!
    game.pointerDown(1, g0[0], g0[1])
    game.pointerMove(1, w - 200f, g0[1])
    game.pointerMove(1, w - 5f, g0[1])
    frames(40)
    check(game.view.rig.tx > cam + 1f) { "the view did not follow to the edge" }
    game.pointerCancel()
    game.home()
    frames(60)
    // what matters in a turn is said: an enemy at a station of ours
    val node = game.sim.s.nodes[0]
    node.owner = 0
    val by =
        Hex.around(node.x, node.y).first { p ->
            game.sim.inside(p[0], p[1]) &&
                game.sim.walk(game.sim.key(p[0], p[1]), false) &&
                game.sim.s.ents.none { it.x == p[0] && it.y == p[1] }
        }
    game.sim.spawn("tank", 1, by[0], by[1])
    game.sim.occupancy()
    game.sim.refresh()
    game.setOpt(game.opt.copy(mini = true))
    frames(1)
    check(game.hud.owners[0] == 0 && game.hud.seen != null && game.hud.frame.size == 8) {
        "the overview map: owners ${game.hud.owners}, corners ${game.hud.frame}"
    }
    val heard = ArrayList<String>()
    game.execute()
    repeat(200) {
        frames(1)
        if (game.hud.hint != "" && game.hud.hint !in heard) {
            heard += game.hud.hint
            if (heard.size == 1) shot("35-news")
        }
    }
    check("Power station under attack" in heard) { "nothing was said about the station: $heard" }
    frames(200)
    game.setOpt(game.opt.copy(mini = false))
}

/** Firing at a tile, the box, and moving a stop. */
internal fun Bench.orders() {
    // fire at a tile: artillery takes a tile in reach, and one out of
    // reach is refused
    game.newMatch("fords", "easy")
    val hq = game.sim.s.ents.first { it.o == 0 && it.t == "hq" }
    val spots =
        (0 until game.sim.w * game.sim.h)
            .map { it % game.sim.w to it / game.sim.w }
            .filter { (x, y) -> game.sim.tile(x, y) == Tile.OPEN }
            .sortedBy { (x, y) -> Hex.dist(x, y, hq.x, hq.y) }
            .filter { (x, y) -> Hex.dist(x, y, hq.x, hq.y) >= 2 }
    val gun = game.sim.spawn("spider", 0, spots[0].first, spots[0].second)
    val t1 = game.sim.spawn("tank", 0, spots[1].first, spots[1].second)
    val t2 = game.sim.spawn("tank", 0, spots[2].first, spots[2].second)
    game.sim.occupancy()
    game.sim.refresh()
    frames(90)
    check(game.hud.idle == 3) { "three vehicles have no orders: ${game.hud.idle}" }
    game.nextIdle()
    frames(40)
    check(game.hud.sel?.mine == true && game.hud.picked == 1) {
        "the next vehicle without orders was not picked"
    }
    game.deselect()
    frames(1)
    tapUnit(gun.id)
    check(game.hud.canFire) { "artillery should be able to fire at a tile: ${game.hud.sel?.name}" }
    game.fireAtTile()
    frames(2)
    check(game.hud.fireOn && "red outline" in game.hud.hint) { "picking the tile did not start" }
    val rng = game.sim.stats(gun).w!!
    val mark =
        spots.first { (x, y) ->
            Hex.dist(x, y, gun.x, gun.y) in rng.min..rng.range &&
                at(x, y).let { it[0] in 200f..w - 200f && it[1] in 140f..h - 200f }
        }
    tapTile(mark.first, mark.second)
    check(game.hud.idle == 2 && game.hud.fireOn && game.hud.hint == "") {
        "the tile was not taken: ${game.hud.idle} ${game.hud.hint}"
    }
    shot("25-fire-at-tile")
    // the box picks what is inside it
    game.boxSelect()
    val a1 = game.view.screen(t1.id)!!
    val a2 = game.view.screen(t2.id)!!
    game.pointerDown(1, minOf(a1[0], a2[0]) - 50, minOf(a1[1], a2[1]) - 50)
    game.pointerMove(1, maxOf(a1[0], a2[0]) + 50, maxOf(a1[1], a2[1]) + 50)
    frames(1)
    check(game.hud.box != null) { "the box is not drawn" }
    shot("26-box")
    game.pointerUp(1, maxOf(a1[0], a2[0]) + 50, maxOf(a1[1], a2[1]) + 50)
    frames(1)
    check(game.hud.picked >= 2 && !game.hud.boxing) { "the box picked ${game.hud.picked}" }
    // a stop of a path is moved by dragging it, and the label says so
    game.deselect()
    tapUnit(t1.id)
    val farOnes =
        spots.filter { (x, y) ->
            game.sim.s.ents.none { e ->
                game.view.screen(e.id)?.let { q ->
                    hypot(q[0] - at(x, y)[0], q[1] - at(x, y)[1]) < maxOf(q[2], 40f) + 10f
                } == true
            } &&
                Hex.dist(x, y, t1.x, t1.y) in 3..5 &&
                at(x, y).let { it[0] in 250f..w - 250f && it[1] in 160f..h - 220f }
        }
    tapTile(farOnes[0].first, farOnes[0].second)
    val to =
        farOnes.first { Hex.dist(it.first, it.second, farOnes[0].first, farOnes[0].second) >= 2 }
    val p0 = at(farOnes[0].first, farOnes[0].second)
    val p1 = at(to.first, to.second)
    game.pointerDown(1, p0[0], p0[1])
    game.pointerMove(1, (p0[0] + p1[0]) / 2, (p0[1] + p1[1]) / 2)
    game.pointerMove(1, p1[0], p1[1])
    frames(1)
    check(game.hud.tip?.text == "Move this stop") { "the label says ${game.hud.tip}" }
    shot("27-moving-a-stop")
    game.pointerUp(1, p1[0], p1[1])
    frames(1)
    check(game.hud.tip == null) { "the label stayed" }
    turn()
    val moved = game.sim.byId[t1.id]!!
    check(
        Hex.dist(moved.x, moved.y, to.first, to.second) <
            Hex.dist(moved.x, moved.y, farOnes[0].first, farOnes[0].second) + 2
    ) {
        "the tank did not go to where the stop was moved"
    }
}
