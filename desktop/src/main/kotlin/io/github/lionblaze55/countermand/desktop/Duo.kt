// Two players' real game screens in one battle over the local network, each drawing at its own
// pace, with its own
// graphics level and looking at its own part of the map. After every turn both must have the same
// battle, and what
// each one's screen says about energy must be what the other one's device has for that player.
//   ./gradlew :desktop:run --args="duo"      (or "duo 30" for thirty turns a battle)
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.hostRoom
import io.github.lionblaze55.countermand.core.game.joinRoom
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.lookAt
import io.github.lionblaze55.countermand.core.game.planAs
import kotlin.random.Random

fun duo(turns: Int) {
    val gfx = Headless(160, 90)
    // the last one is a scenario of the host's own, which the guest gets as text
    Data.register(MapText.read("u_mine", MapText.text(Data.map("s_holdout")))!!)
    for ((round, map) in listOf("fords", "country", "u_mine").withIndex()) {
        val ann = GameScreen(gfx.gl, "fords", "easy", 2, seed = 5L)
        val ben = GameScreen(gfx.gl, "gulch", "easy", 0, seed = 9L)
        val both = listOf(ann, ben)
        val rnd = Random(round + 1L)
        for (g in both) {
            g.view.screenFbo = gfx.target
            g.resize(160, 90)
            g.attract = false
        }
        fun frames(until: () -> Boolean, why: () -> String) {
            var n = 0
            while (!until()) {
                check(n++ < 4000) { why() }
                // one screen runs at 30 frames a second and the other in uneven steps
                gfx.bindTarget()
                ann.frame(1f / 30)
                if (n % 2 == 0) {
                    gfx.bindTarget()
                    ben.frame(if (n % 3 == 0) 0.1f else 0.05f)
                }
                Thread.sleep(1)
            }
        }
        ann.hostRoom("lan", "Ann")
        frames({ ann.hud.net?.state == "online" }) { "hosting did not come up" }
        ben.joinRoom("lan", "Ben", "127.0.0.1")
        frames({ ann.hud.net!!.slots.count { it.kind == "human" } == 2 }) {
            "the guest did not get in"
        }
        ann.net {
            it.setMap(map)
            for (i in 2 until Data.map(map).starts.size) it.seat(i, "ai", "normal")
        }
        ben.net { it.ready(true) }
        frames({ ann.hud.net!!.canStart == "" }) { "not ready: ${ann.hud.net!!.canStart}" }
        ann.net { it.start() }
        frames({ both.all { it.hud.net?.phase == "play" && it.hud.planning } }) {
            "the battle did not start"
        }
        val bots = both.map { Bot(Random(rnd.nextInt())) }
        val mem = both.map { BotMemory() }
        var checks = 0
        fun same(what: String) {
            for ((i, g) in both.withIndex()) {
                val o = both[1 - i]
                checks++
                check(g.sim.hash() == o.sim.hash()) {
                    "$map turn ${g.sim.s.turn}, $what: the two devices have different battles"
                }
                check(g.sim.s.players[i].energy == o.sim.s.players[i].energy) {
                    "$map turn ${g.sim.s.turn}, $what: player $i has ${g.sim.s.players[i].energy} there and ${o.sim.s.players[i].energy} here"
                }
            }
        }
        while (ann.sim.s.turn <= turns && ann.sim.s.over == null) {
            val t = ann.sim.s.turn
            frames({ both.all { it.hud.planning && it.sim.s.turn == t } }) {
                "turn $t did not begin on both"
            }
            same("planning")
            val left = IntArray(2)
            for ((i, g) in both.withIndex()) {
                check(g.hud.energy == both[1 - i].sim.s.players[i].energy) {
                    "$map turn $t: the screen of player $i says ${g.hud.energy} energy, the other device has ${both[1 - i].sim.s.players[i].energy}"
                }
                g.planAs(bots[i].orders(g.sim, i, "normal", mem[i]))
                val e = g.sim.s.ents.random(rnd)
                g.lookAt(e.x.toFloat(), e.y.toFloat())
            }
            var n = 0
            frames({ n++ > 3 }) { "" }
            for ((i, g) in both.withIndex()) left[i] = g.hud.energy
            // one is done first and waits; the energy on the screen must stay what is left after
            // the plan
            val first = t % 2
            both[first].execute()
            n = 0
            frames({ n++ > 4 }) { "" }
            if (both[first].sim.s.turn == t && both[first].hud.phase == "Waiting")
                check(both[first].hud.energy == left[first]) {
                    "$map turn $t: after Execute player $first's screen says ${both[first].hud.energy} instead of ${left[first]}"
                }
            both[1 - first].execute()
            frames({ both.all { it.sim.s.turn > t || it.sim.s.over != null } }) {
                "turn $t did not finish: ${both.map { it.hud.phase }}"
            }
        }
        n@ for (g in both) check(
            g.hud.net!!.note.let { "disagree" !in it && "out of step" !in it }
        ) {
            g.hud.net!!.note
        }
        println(
            "two screens on $map: ${ann.sim.s.turn} turns, $checks comparisons, the same battle and the same energy on both"
        )
        ben.leaveNet(true)
        ann.leaveNet(true)
    }
}
