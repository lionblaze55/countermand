// Starts battle after battle, on small maps and the huge one, and says how much memory the game
// holds after each few: it must not grow.
//   ./gradlew :desktop:run --args="leak"
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.execute
import java.io.File
import java.lang.management.BufferPoolMXBean
import java.lang.management.ManagementFactory

fun leak() {
    val gfx = Headless(160, 90, 0)
    val game = GameScreen(gfx.gl, "fords", "normal", 0, seed = 5L)
    game.view.screenFbo = gfx.target
    game.resize(160, 90)
    game.attract = false
    fun say(what: String) {
        repeat(2) {
            System.gc()
            Thread.sleep(100)
        }
        val r = Runtime.getRuntime()
        val rss =
            File("/proc/self/status")
                .readLines()
                .first { it.startsWith("VmRSS") }
                .filter { it.isDigit() }
                .toLong() / 1024
        println(
            "$what: ${(r.totalMemory() - r.freeMemory()) shr 20} MB of objects, ${ManagementFactory.getPlatformMXBeans(BufferPoolMXBean::class.java).sumOf { it.memoryUsed } shr 20} MB of buffers, $rss MB in all"
        )
    }
    fun frames(n: Int) =
        repeat(n) {
            gfx.bindTarget()
            game.frame(0.05f)
        }
    frames(5)
    say("at the start")
    for (round in 1..6) {
        for (map in listOf("fords", "crown", "country", "gulch")) {
            game.newMatch(map, "normal")
            frames(20)
            game.execute()
            frames(110)
            check(game.sim.s.turn == 2)
        }
        say("after ${round * 4} battles")
    }
    for (round in 1..4) {
        repeat(2) {
            game.setOpt(game.opt.copy(quality = 1 + it), false)
            frames(3)
            game.setOpt(game.opt.copy(quality = 0), false)
            frames(3)
        }
        say("after ${round * 4} changes of the graphics level")
    }
}
