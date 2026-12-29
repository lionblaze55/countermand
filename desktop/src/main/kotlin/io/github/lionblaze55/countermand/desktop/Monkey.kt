/*
 * Presses, drags, pinches and goes back at random, all over the screens and the board, for as long as it is told,
 * and expects two things: nothing breaks, and from wherever it ends up there is a way back to the main menu.
 *
 *   ./gradlew :desktop:run --args="monkey 2000 7"     (how many actions, and which random run)
 */
package io.github.lionblaze55.countermand.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.back
import io.github.lionblaze55.countermand.core.game.pointerCancel
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.LocalProbe
import io.github.lionblaze55.countermand.ui.Nav
import java.io.File
import kotlin.random.Random

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun monkey(
    actions: Int,
    seed: Int,
    w: Int,
    h: Int,
    density: Float,
    host: Host,
    game: GameScreen,
    key: (Char) -> Unit,
    frames: (Int) -> Unit,
) {
    val rnd = Random(seed)
    val probe = java.util.LinkedHashMap<Any, Pair<String, Rect>>()
    val nav = Nav("menu")
    host.playerName = "Ann"
    host.cleared = 7
    game.setOpt(game.opt.copy(quality = 0, auto = false))
    game.attract = true
    val scene =
        ImageComposeScene(w, h, Density(density), coroutineContext = MainThread) {
            CompositionLocalProvider(LocalProbe provides probe) { GameUi(host, nav) }
        }
    val pressed = HashMap<String, Int>()
    var t = 0L
    val log = ArrayDeque<String>()
    val been = java.util.TreeMap<String, Int>()
    var slowest = 0L
    var slowAt = ""
    // a second pair of eyes: says what the game is doing whenever one frame takes more than a
    // second
    val main = Thread.currentThread()
    val began = java.util.concurrent.atomic.AtomicLong(0)
    kotlin.concurrent.thread(isDaemon = true) {
        var said = 0L
        while (true) {
            Thread.sleep(200)
            val b = began.get()
            if (b != 0L && b != said && System.nanoTime() - b > 1_000_000_000) {
                said = b
                println(
                    "slow, after ${log.lastOrNull()}, on ${game.hud.map}:\n    " +
                        main.stackTrace
                            .filter { "countermand" in it.className }
                            .take(9)
                            .joinToString("\n    ")
                )
            }
        }
    }
    fun step(n: Int) =
        repeat(n) {
            val a = System.nanoTime()
            began.set(a)
            frames(1)
            MainThread.runWaiting()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            scene.render(t).close()
            t += 16_000_000
            began.set(0)
            val d = System.nanoTime() - a
            if (d > slowest && t > 1_000_000_000) {
                slowest = d
                slowAt = log.lastOrNull() ?: ""
            }
        }
    fun rects() =
        probe.values.filter {
            it.second.width > 4f &&
                it.second.height > 4f &&
                it.second.left >= 0 &&
                it.second.top >= 0 &&
                it.second.right <= w &&
                it.second.bottom <= h
        }
    fun press(at: Offset) {
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        step(1)
        scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        step(2)
    }
    /** The board gets a finger only where no button is, as on a phone. */
    fun free(): Offset {
        repeat(30) {
            val o = Offset(rnd.nextFloat() * w, rnd.nextFloat() * h)
            if (rects().none { it.second.inflate(14f).contains(o) }) return o
        }
        return Offset(w / 2f, h / 2f)
    }
    fun back() {
        if (nav.back()) return
        if (nav.screen == "edit") nav.backs++
        else if (nav.screen == "play" && !game.back()) nav.paused = true
    }
    try {
        step(10)
        for (i in 0 until actions) {
            val board = nav.screen != "menu" && nav.panel == "" && !nav.paused
            val what = rnd.nextInt(100)
            when {
                what < 55 -> {
                    val r = rects().filter { it.first.isNotBlank() }
                    if (r.isNotEmpty()) {
                        val p = List(5) { r.random(rnd) }.minBy { pressed[it.first] ?: 0 }
                        // what has been pressed least comes first
                        pressed.merge(p.first, 1, Int::plus)
                        log += "press '${p.first}'"
                        press(p.second.center)
                    }
                }
                what < 60 -> {
                    log += "back"
                    back()
                    step(3)
                }
                what < 66 -> {
                    val o = Offset(rnd.nextFloat() * w, rnd.nextFloat() * h)
                    log += "press at $o"
                    press(o)
                }
                what < 70 -> {
                    log += "scroll"
                    scene.sendPointerEvent(
                        PointerEventType.Scroll,
                        Offset(w / 2f, h / 2f),
                        scrollDelta = Offset(0f, rnd.nextFloat() * 6 - 3),
                    )
                    step(3)
                }
                what < 73 -> {
                    log += "type"
                    repeat(3) {
                        key("ABC7.\b\n".random(rnd))
                        step(1)
                    }
                }
                board && what < 88 -> {
                    val o = free()
                    log += "tap the board"
                    game.pointerDown(1, o.x, o.y)
                    step(1)
                    game.pointerUp(1, o.x, o.y)
                    step(2)
                }
                board && what < 94 -> {
                    val a = free()
                    val b = free()
                    log += "drag"
                    game.pointerDown(1, a.x, a.y)
                    for (k in 1..5) {
                        game.pointerMove(1, a.x + (b.x - a.x) * k / 5, a.y + (b.y - a.y) * k / 5)
                        step(1)
                    }
                    if (rnd.nextInt(8) == 0) game.pointerCancel() else game.pointerUp(1, b.x, b.y)
                    step(1)
                }
                board && what < 98 -> {
                    val a = free()
                    val b = free()
                    log += "pinch"
                    game.pointerDown(1, a.x, a.y)
                    game.pointerDown(2, b.x, b.y)
                    for (k in 1..5) {
                        game.pointerMove(1, a.x + k * (rnd.nextFloat() - 0.5f) * 80, a.y)
                        game.pointerMove(2, b.x, b.y + k * (rnd.nextFloat() - 0.5f) * 80)
                        step(1)
                    }
                    game.pointerUp(if (rnd.nextBoolean()) 1 else 2, a.x, a.y)
                    step(1)
                    game.pointerUp(1, a.x, a.y)
                    game.pointerUp(2, b.x, b.y)
                    step(1)
                }
                else -> {
                    log += "wait"
                    step(rnd.nextInt(40))
                }
            }
            while (log.size > 25) log.removeFirst()
            been.merge(
                "${nav.screen}/${nav.panel}${if (nav.paused) " paused" else ""}${if (game.edit != null) " editing" else ""}${if (game.hud.net != null) " in a room" else ""}",
                1,
                Int::plus,
            )
            if (i % 100 == 99) {
                System.gc()
                val r = Runtime.getRuntime()
                println(
                    "after ${i + 1}: ${(r.totalMemory() - r.freeMemory()) shr 20} MB of objects, ${File("/proc/self/status").readLines().first { it.startsWith("VmRSS") }.filter { it.isDigit() }.toLong() / 1024} MB in all, ${probe.size} things on screen, ${pressed.size} different ones pressed"
                )
            }
            // every now and then: can one still get out?
            if (i % 250 == 249) {
                var n = 0
                while ((nav.screen != "menu" || nav.panel != "") && n++ < 60) {
                    val out =
                        listOf(
                                "Leave without saving",
                                "Save and exit",
                                "Save and leave",
                                "Main menu",
                                "Leave",
                                "Exit",
                                "Abandon",
                                "Close",
                            )
                            .firstNotNullOfOrNull { x -> rects().lastOrNull { it.first == x } }
                    log += "out: ${out?.first ?: "back"}"
                    if (out != null) press(out.second.center)
                    else {
                        back()
                        step(4)
                    }
                }
                check(nav.screen == "menu" && nav.panel == "") {
                    "no way back to the menu from ${nav.screen}/${nav.panel}. On screen: ${rects().map { it.first }.distinct().joinToString(" | ").take(600)}"
                }
            }
        }
    } catch (e: Throwable) {
        File("desktop/out/monkey-stopped.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
        println("the last things done:\n  " + log.joinToString("\n  "))
        throw e
    }
    println(
        "$actions random actions (run $seed): nothing broke. Slowest frame ${slowest / 1_000_000} ms, after $slowAt. Where it was: $been"
    )
    scene.close()
}
