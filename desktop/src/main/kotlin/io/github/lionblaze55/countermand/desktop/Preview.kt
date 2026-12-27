// The desktop preview: plays a battle with the real game code, fingers included, and saves pictures of it.
// It is how the game is checked on a computer without a phone:
//   ./gradlew :desktop:run          (PNGs land in desktop/out/)
//   ./gradlew :desktop:run --args="slag"     (another map)
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Hex
import java.io.File

fun main(args: Array<String>) {
    val w = (System.getenv("SHOT_W") ?: "1600").toInt(); val h = (System.getenv("SHOT_H") ?: "720").toInt()
    val gfx = Headless(w, h)
    val game = GameScreen(gfx.gl, args.firstOrNull() ?: "fords", "normal", 2)
    game.view.screenFbo = gfx.target
    game.resize(w, h)
    val sim = game.sim
    fun frames(n: Int, dt: Float = 0.016f) { repeat(n) { gfx.bindTarget(); game.frame(dt) } }
    fun shot(name: String) { frames(1); gfx.save(File("desktop/out/$name.png")); println("$name: turn ${game.hud.turn}, energy ${game.hud.energy}, ${sim.s.ents.size} units, menu '${game.hud.menuTitle}' hint '${game.hud.hint}'") }
    fun tap(x: Float, y: Float) { game.pointerDown(1, x, y); game.pointerUp(1, x, y); frames(1) }
    fun tapTile(c: Int, r: Int) { val p = game.view.project(wx(Hex.planeX(c, r)), 0f, wx(Hex.planeY(r))); tap(p[0], p[1]) }
    fun tapUnit(id: Int) { val p = game.view.screen(id) ?: error("unit $id is not drawn"); tap(p[0], p[1]) }
    fun turn() { game.execute(); var n = 0; do { frames(1, 0.1f); n++ } while (!game.hud.planning && game.hud.result == "" && n < 400) }
    fun mine(kind: String) = sim.s.ents.filter { it.o == 0 && it.t == kind }

    frames(30); shot("1-start")
    // two fingers: twist a quarter turn and pinch out, then Reset view must bring both back
    fun twist(deg: Float, spread: Float) { val cx = w / 2f; val cy = h / 2f
        game.pointerDown(1, cx - 150, cy); game.pointerDown(2, cx + 150, cy)
        for (i in 1..20) { val a = Math.toRadians((deg * i / 20).toDouble()); val r = 150 * (1 + (spread - 1) * i / 20); val dx = (Math.cos(a) * r).toFloat(); val dy = (Math.sin(a) * r).toFloat()
            game.pointerMove(1, cx - dx, cy - dy); game.pointerMove(2, cx + dx, cy + dy) }
        game.pointerUp(2, 0f, 0f); game.pointerUp(1, 0f, 0f); frames(40) }
    check(!game.hud.viewMoved) { "the view starts out as moved" }
    twist(90f, 0.6f); check(game.hud.viewMoved) { "a twist did not register" }; shot("1b-twisted")
    game.resetView(); frames(60); check(!game.hud.viewMoved) { "Reset view did not bring the view back" }
    twist(8f, 1f); check(!game.hud.viewMoved) { "a small twist should not turn the view" }
    twist(25f, 1f); check(game.hud.viewMoved) { "a 25 degree twist should stay" }
    game.resetView(); frames(60); check(!game.hud.viewMoved) { "second reset failed" }
    println("twist and reset view: ok")

    // build a factory on a free pad
    game.build(); frames(1); println("menu: " + game.hud.menu.joinToString { "${it.name} ${it.cost}${if (it.enabled) "" else " (no)"}" })
    game.choose("factory"); shot("2-pick-a-pad")
    val pad = sim.map.zone.keys.sorted().map { intArrayOf(it % sim.w, it / sim.w) }.first { sim.canPlace(0, "factory", it[0], it[1]) }
    val before = game.hud.energy; tapTile(pad[0], pad[1]); check(game.hud.energy < before) { "tapping a pad did not place the factory" }
    shot("3-factory-planned"); turn(); shot("4-turn-2")
    // tap the factory, order tanks for three turns
    repeat(3) { tapUnit(mine("factory").first().id); check(game.hud.menuTitle == "Build a vehicle") { "tapping the factory did not open its list" }; game.choose("tank"); if (it == 0) shot("5-tank-ordered"); turn() }
    println("tanks: ${mine("tank").size}")
    // send the first tank towards the middle of the map by tapping it and then a tile; the others by dragging
    val tanks = mine("tank"); check(tanks.isNotEmpty()) { "no tanks were built" }
    tapUnit(tanks[0].id); check(game.hud.selected == "Walker Tank") { "tapping a tank did not select it" }
    val mid = intArrayOf(sim.w / 2, sim.h / 2); tapTile(mid[0], mid[1]); check(game.hud.hasOrder) { "tapping a tile did not order the tank there" }
    shot("6-tank-ordered")
    repeat(6) { turn(); if (it == 2) shot("7-on-the-way") }
    shot("8-later"); game.zoom(2.2f); frames(60); shot("9-zoomed-out")
}
