// The desktop preview: plays a battle with the real game code, fingers included, and saves pictures of it.
// It is how the game is checked on a computer without a phone:
//   ./gradlew :desktop:run          (PNGs land in desktop/out/)
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.sim.Hex
import java.io.File

fun main(args: Array<String>) {
    val w = 1280; val h = 720
    val gfx = Headless(w, h)
    val game = GameScreen(gfx.gl, args.firstOrNull() ?: "fords", "normal")
    game.resize(w, h)
    fun shot(name: String) { gfx.bindTarget(); game.frame(0.016f); gfx.save(File("desktop/out/$name.png")); println("$name: turn ${game.hud.turn}, energy ${game.hud.energy}, ${game.sim.s.ents.size} units, menu '${game.hud.menuTitle}' hint '${game.hud.hint}'") }
    fun tap(x: Float, y: Float) { game.pointerDown(1, x, y); game.pointerUp(1, x, y) }
    fun drag(x0: Float, y0: Float, x1: Float, y1: Float) { game.pointerDown(1, x0, y0); for (i in 1..8) game.pointerMove(1, x0 + (x1 - x0) * i / 8, y0 + (y1 - y0) * i / 8); game.frame(0.016f); game.pointerUp(1, x1, y1) }
    fun turn() { game.execute(); var n = 0; while (!game.hud.planning && game.hud.result == "" && n++ < 2000 || n == 0) { game.frame(0.05f); n++ } }
    /** Where a tile is on screen: found by trying taps is not possible from outside, so scan the picture's grid instead. */
    fun find(test: () -> Boolean, act: (Float, Float) -> Unit): Boolean { for (y in 60 until h - 40 step 12) for (x in 40 until w - 40 step 12) { act(x.toFloat(), y.toFloat()); if (test()) return true }; return false }

    game.frame(0.016f); shot("1-start")
    // two fingers: twist a quarter turn and pinch out, then Reset view must bring both back
    fun twist(deg: Float, spread: Float) { val cx = w / 2f; val cy = h / 2f
        game.pointerDown(1, cx - 150, cy); game.pointerDown(2, cx + 150, cy)
        for (i in 1..20) { val a = Math.toRadians((deg * i / 20).toDouble()); val r = 150 * (1 + (spread - 1) * i / 20); val dx = (Math.cos(a) * r).toFloat(); val dy = (Math.sin(a) * r).toFloat()
            game.pointerMove(1, cx - dx, cy - dy); game.pointerMove(2, cx + dx, cy + dy) }
        game.pointerUp(2, 0f, 0f); game.pointerUp(1, 0f, 0f); game.frame(0.016f) }
    check(!game.hud.viewMoved) { "the view starts out as moved" }
    twist(90f, 0.6f); check(game.hud.viewMoved) { "a twist did not register" }; shot("1b-twisted")
    game.resetView(); repeat(90) { game.frame(0.016f) }; check(!game.hud.viewMoved) { "Reset view did not bring the view back" }
    twist(8f, 1f); repeat(90) { game.frame(0.016f) }; check(!game.hud.viewMoved) { "a small twist should not turn the view" }
    twist(25f, 1f); repeat(90) { game.frame(0.016f) }; check(game.hud.viewMoved) { "a 25 degree twist should stay" }
    game.resetView(); repeat(90) { game.frame(0.016f) }; check(!game.hud.viewMoved) { "second reset failed" }
    println("twist and reset view: ok")
    // build a factory: open the list, choose it, tap pads until one takes it
    game.build(); game.frame(0.016f); println("menu: " + game.hud.menu.joinToString { "${it.name} ${it.cost}${if (it.enabled) "" else " (no)"}" })
    game.choose("factory"); shot("2-pick-a-pad")
    val before = game.hud.energy
    println("factory placed: " + find({ game.hud.energy < before }) { x, y -> tap(x, y); game.frame(0.016f) })
    shot("3-factory-planned"); turn(); shot("4-turn-2")
    // select the factory by tapping around until the vehicle list opens, order a tank, play three turns
    println("factory selected: " + find({ game.hud.menuTitle == "Build a vehicle" }) { x, y -> tap(x, y); game.frame(0.016f) })
    game.choose("tank"); shot("5-tank-ordered"); turn()
    repeat(2) { find({ game.hud.menuTitle == "Build a vehicle" }) { x, y -> tap(x, y); game.frame(0.016f) }; game.choose("tank"); turn() }
    // drag from a tank towards the middle of the screen
    val tanks = game.sim.s.ents.filter { it.o == 0 && it.t == "tank" }
    println("tanks: ${tanks.size}")
    var dragged = false
    if (tanks.isNotEmpty()) dragged = find({ game.hud.selected == "Walker Tank" }) { x, y -> game.pointerCancel(); tap(x, y); game.frame(0.016f) }
    shot("6-tank-selected")
    repeat(6) { turn() }
    shot("7-later"); game.zoom(1.8f); shot("8-zoomed-out")
    println("selected a tank by tapping: $dragged; pixels differ from clear colour: " + (gfx.read().let { px -> var n = 0; for (i in 0 until w * h step 97) if (px[i * 4] != px[0]) n++; n }))
    void(Hex.ROW)
}
private fun void(@Suppress("UNUSED_PARAMETER") a: Any) {}
