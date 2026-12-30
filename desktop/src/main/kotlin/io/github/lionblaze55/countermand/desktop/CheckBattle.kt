// A battle against a bot from the first factory on, the campaign's guide, and how a battle ends.
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.addStop
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.pickGroup
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.saveGroup
import io.github.lionblaze55.countermand.core.game.selectKind
import io.github.lionblaze55.countermand.core.game.special
import io.github.lionblaze55.countermand.core.game.zoom
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Rules
import kotlin.math.cos
import kotlin.math.sin

/** Twisting and pinching the board, and the button that puts it back. */
internal fun Bench.view() {
    game.attract = false
    game.resetView()
    frames(90)
    shot("1-start")
    // two fingers: twist a quarter turn and pinch out, then Reset view must bring both back
    fun twist(deg: Float, spread: Float) {
        val cx = w / 2f
        val cy = h / 2f
        game.pointerDown(1, cx - 150, cy)
        game.pointerDown(2, cx + 150, cy)
        for (i in 1..20) {
            val a = Math.toRadians((deg * i / 20).toDouble())
            val r = 150 * (1 + (spread - 1) * i / 20)
            val dx = (Math.cos(a) * r).toFloat()
            val dy = (Math.sin(a) * r).toFloat()
            game.pointerMove(1, cx - dx, cy - dy)
            game.pointerMove(2, cx + dx, cy + dy)
        }
        game.pointerUp(2, 0f, 0f)
        game.pointerUp(1, 0f, 0f)
        frames(40)
    }
    check(!game.hud.viewMoved) { "the view starts out as moved" }
    twist(90f, 0.6f)
    check(game.hud.viewMoved) { "a twist did not register" }
    shot("1b-twisted")
    game.resetView()
    frames(60)
    check(!game.hud.viewMoved) { "Reset view did not bring the view back" }
    twist(8f, 1f)
    check(!game.hud.viewMoved) { "a small twist should not turn the view" }
    twist(25f, 1f)
    check(game.hud.viewMoved) { "a 25 degree twist should stay" }
    game.resetView()
    frames(60)
    check(!game.hud.viewMoved) { "second reset failed" }
}

/** The first turns: a factory, tanks, an orbital strike, stops on a path and groups. */
internal fun Bench.battle() {
    val sim = game.sim
    game.resetView()
    frames(90)
    // build a factory on a free pad
    game.build()
    frames(1)
    println(
        "menu: " +
            game.hud.menu.joinToString { "${it.name} ${it.cost}${if (it.enabled) "" else " (no)"}" }
    )
    game.choose("factory")
    shot("2-pick-a-pad")
    val pad =
        sim.map.zone.keys
            .sorted()
            .map { intArrayOf(it % sim.w, it / sim.w) }
            .first { sim.canPlace(0, "factory", it[0], it[1]) }
    val before = game.hud.energy
    tapTile(pad[0], pad[1])
    check(game.hud.energy < before) { "tapping a pad did not place the factory" }
    shot("3-factory-planned")
    turn()
    shot("4-turn-2")
    // tap the factory, order tanks for three turns
    repeat(3) {
        tapUnit(mine("factory").first().id)
        check(game.hud.menuTitle == "Build a vehicle") {
            "tapping the factory did not open its list"
        }
        game.choose("tank")
        if (it == 0) shot("5-tank-ordered")
        turn()
    }
    println("tanks: ${mine("tank").size}")
    // a drone and its orbital strike: the Special button aims, a tap inside the outline sets it,
    // and the turn charges for it
    val played = ArrayList<String>()
    game.sound = { n, _, _ -> played.add(n) }
    while (game.hud.energy < 100) turn()
    tapUnit(mine("factory").first().id)
    val eb = game.hud.energy
    game.choose("drone")
    frames(1)
    check(game.hud.energy == eb - 100) { "the drone was not ordered" }
    turn()
    turn()
    val drone = mine("drone").firstOrNull() ?: error("no drone was built")
    tapUnit(drone.id)
    check(game.hud.sel?.name == "Drone") { "tapping the drone selected ${game.hud.sel?.name}" }
    check(game.hud.canSpecial) { "the drone's special is not offered" }
    while (game.hud.energy < Data.ORBITAL.cost) turn()
    game.deselect()
    frames(1)
    tapUnit(drone.id)
    check(game.hud.sel?.name == "Drone" && game.hud.canSpecial) {
        "after waiting for energy: selected ${game.hud.sel?.name}, special ${game.hud.canSpecial}, energy ${game.hud.energy}"
    }
    val e0 = game.hud.energy
    game.special()
    frames(2)
    check(game.hud.specialOn && game.hud.hint.startsWith("Tap a tile")) {
        "Special did not start aiming"
    }
    shot("5b-aiming")
    tapTile(drone.x + 2, drone.y)
    check(game.hud.energy == e0 - Data.ORBITAL.cost) {
        "setting the strike did not cost ${Data.ORBITAL.cost} (${e0} to ${game.hud.energy})"
    }
    shot("5c-strike-set")
    turn()
    check("orbital" in played) { "no orbital strike went off: $played" }
    println("orbital strike: ok; sounds this turn: ${played.distinct().sorted()}")
    // send the first tank towards the middle of the map by tapping it and then a tile; the others
    // by dragging
    val tanks = mine("tank")
    check(tanks.isNotEmpty()) { "no tanks were built" }
    tapUnit(tanks[0].id)
    check(game.hud.sel?.name == "Walker Tank") { "tapping a tank did not select it" }
    val mid = intArrayOf(sim.w / 2, sim.h / 2)
    tapTile(mid[0], mid[1])
    check(game.hud.hasOrder) { "tapping a tile did not order the tank there" }
    shot("6-tank-ordered")
    // stops: with Stops on, a second tile is added to the path instead of replacing it. Then all
    // tanks at once, saved as group 1
    game.addStop()
    frames(1)
    tapTile(mid[0] + 2, mid[1] - 1)
    check(game.hud.stops == 2) { "the second tile was not added as a stop: ${game.hud.stops}" }
    repeat(12) { tapTile(mid[0] + it % 2 * 2, mid[1] - it % 2) }
    check(game.hud.stops == 12 && game.hud.alert) {
        "one stop too many should be refused, and the others stay: ${game.hud.stops}"
    }
    game.addStop()
    tapTile(mid[0], mid[1])
    check(game.hud.stops == 1) { "with Stops off a tap should replace the path: ${game.hud.stops}" }
    game.selectKind()
    frames(1)
    check(game.hud.picked == tanks.size) {
        "All did not pick every tank: ${game.hud.picked} of ${tanks.size}"
    }
    val dry = Hex.around(mid[0], mid[1]).first { sim.tile(it[0], it[1]) == Tile.OPEN }
    tapTile(dry[0], dry[1])
    frames(1)
    check(!game.hud.alert && game.hud.idle == 0) {
        "an order to the whole group left ${game.hud.idle} without one: '${game.hud.hint}'"
    }
    game.saveGroup(0)
    game.deselect()
    frames(1)
    check(game.hud.groups[0] == tanks.size && game.hud.picked == 0) {
        "the group was not saved: ${game.hud.groups}"
    }
    game.pickGroup(0)
    frames(1)
    check(game.hud.picked == tanks.size) { "picking group 1 did not pick it: ${game.hud.picked}" }
    shot("6b-group")
    repeat(6) {
        turn()
        if (it == 2) shot("7-on-the-way")
    }
    shot("8-later")
    game.zoom(2.2f)
    frames(60)
    shot("9-zoomed-out")
    game.zoom(0.45f)
    frames(60)
    game.build()
    shot("10-build-list")
    game.closeMenu()
    shot("11-menu", paused = true)
    shot("11a-menu-settings", paused = true, menu = "settings")
    game.setOpt(game.opt.copy(mini = true, bars = true))
    frames(2)
    check(game.hud.dots.isNotEmpty()) { "the overview map has nothing on it" }
    shot("11b-overview-map")
    game.setOpt(game.opt.copy(mini = false, bars = false))
    frames(1)
    updates.release =
        Release(
            "9.9.9",
            "• An example of release notes.\n• Shown when a newer version is out.",
            "",
            5_400_000,
        )
    shot("12-update")
    updates.release = null
}

/** The first mission: its guide says what to do, and moves on when that is done. */
internal fun Bench.mission() {
    // the campaign's first mission: the guide says what to do, and moves on when it has been done
    game.newMission(Campaign.MISSIONS[0])
    frames(30)
    check(game.hud.guideAt.startsWith("1 of")) {
        "the guide did not start at its first step: '${game.hud.guideAt}'"
    }
    shot("13-mission")
    game.build()
    game.choose("factory")
    val spot = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
    tapTile(spot % game.sim.w, spot / game.sim.w)
    check(game.hud.guideAt.startsWith("2 of")) {
        "planning a factory did not move the guide on: '${game.hud.guideAt}' ${game.hud.hint}"
    }
    shot("14-mission-step-2")
}

/** Losing, and the planning timer. */
internal fun Bench.endings() {
    // losing the headquarters ends the battle
    game.newMatch("fords", "easy")
    frames(5)
    lose(0)
    game.execute()
    frames(120)
    check(game.hud.result == "You lost") {
        "losing the headquarters did not end the battle: '${game.hud.result}'"
    }
    shot("23-resigned")
    // a planning timer of two seconds: the clock counts down, and when it is up the turn runs by
    // itself
    game.newMatch("fords", "easy", Rules(plan = 2))
    frames(20)
    check(game.hud.planLeft in 1..2) { "the planning clock is not running: ${game.hud.planLeft}" }
    shot("24-planning-timer")
    frames(130)
    check(game.hud.phase == "Combat" || game.hud.turn == 2) {
        "the turn did not start when the planning time ran out: ${game.hud.phase}, turn ${game.hud.turn}"
    }
    game.newMatch("fords", "easy", Rules())
    frames(200)
    check(game.hud.planLeft == -1 && game.hud.turn == 1) { "without a timer the game should wait" }
}
