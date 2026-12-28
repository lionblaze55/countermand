package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Two devices that play the same battle must agree on all of it, whatever each of them draws and
 * however often.
 */
class StepTest {
    /** One device: the battle as it works it out, and a player who looks at it from one side. */
    private class Screen(cfg: Cfg, val team: Int, seed: Int) {
        val sim = Sim.create(cfg)
        val rnd = Random(seed)

        /** What drawing a frame, and planning, ask the battle. */
        fun look() {
            for (e in sim.s.ents.toList()) {
                sim.shown(team, e)
                sim.sees(team, e)
                sim.stats(e)
                sim.posX(e)
            }
            sim.income(team)
            sim.s.ents.randomOrNull(rnd)?.let { sim.route(it, sim.w / 2, sim.h / 2, 0, false) }
            sim.s.ents
                .filter { it.t == "factory" }
                .forEach { sim.arrival(it, "tank", UnitOrder(), it.path) }
        }

        fun turn(b: Map<Int, Orders>) {
            sim.begin(b)
            var n = 0
            while (n++ < sim.ticks && sim.s.over == null) {
                if (rnd.nextInt(3) != 0) look()
                sim.step()
            }
            if (sim.s.over == null) sim.end()
            repeat(rnd.nextInt(3)) { look() }
        }
    }

    @Test
    fun whatAScreenShowsNeverChangesTheBattle() {
        var turns = 0
        for ((i, map) in
            listOf(
                    "fords",
                    "gulch",
                    "saddle",
                    "isles",
                    "keep",
                    "slag",
                    "crown",
                    "fords",
                    "slag",
                    "crown",
                )
                .withIndex()) {
            val n = io.github.lionblaze55.countermand.core.data.Data.map(map).starts.size
            val cfg =
                Cfg(
                    map,
                    1000L + i,
                    null,
                    false,
                    List(n) { PlayerCfg("P$it", "human", it % 2, it, it) },
                    Rules(start = 1500),
                )
            val a = Screen(cfg, 0, i)
            val b = Screen(cfg, 1, 100 + i)
            val bot = Bot(Random(i))
            val mem = List(n) { BotMemory() }
            while (a.sim.s.over == null && a.sim.s.turn < 40) {
                val o =
                    (0 until n)
                        .filter { a.sim.s.players[it].alive }
                        .associateWith { bot.orders(a.sim, it, "hard", mem[it]) }
                a.turn(o)
                b.turn(Wire.bundle(Wire.bundle(o)))
                turns++
                assertEquals(
                    "$map: the two devices differ after turn ${a.sim.s.turn}",
                    a.sim.hash(),
                    b.sim.hash(),
                )
            }
        }
        println("two screens agreed for $turns turns")
    }

    /**
     * The same with crowds driving in and out of cover, where who sees whom changes from one step
     * to the next.
     */
    @Test
    fun norDoesItWhereUnitsHide() {
        var hidden = 0
        var turns = 0
        val apart = ArrayList<String>()
        for (i in 0 until 60) {
            val map = listOf("fords", "gulch", "slag", "crown", "saddle")[i % 5]
            val rnd = Random(i)
            val m = io.github.lionblaze55.countermand.core.data.Data.map(map)
            val cfg =
                Cfg(map, 50L + i, null, false, List(2) { PlayerCfg("P$it", "human", it, it, it) })
            val screens = listOf(Screen(cfg, 0, i), Screen(cfg, 1, 500 + i))
            val sim = screens[0].sim
            val open =
                (0 until m.w * m.h)
                    .filter {
                        sim.walk(it, false) &&
                            sim.s.nodes.none { n -> sim.key(n.x, n.y) == it } &&
                            sim.s.ents.none { e -> sim.key(e.x, e.y) == it }
                    }
                    .shuffled(rnd)
            val trees =
                open
                    .filter { m.t[it] == io.github.lionblaze55.countermand.core.data.Tile.TREES }
                    .ifEmpty { open }
            for (u in 0 until 24) for (sc in screens) sc.sim
                .spawn(
                    listOf("tank", "hover", "spider", "drone", "striker", "tank")[u % 6],
                    u % 2,
                    open[u] % m.w,
                    open[u] / m.w,
                )
                .also { if (u % 5 == 0) it.up.add("cloak") }
            for (sc in screens) sc.sim.refresh()
            for (t in 0 until 8) {
                if (sim.s.over != null) break
                val o =
                    (0..1).associateWith { p ->
                        Orders(
                            units =
                                sim.s.ents
                                    .filter { it.o == p && it.t != "hq" }
                                    .associate { e ->
                                        e.id to
                                            UnitOrder(
                                                p =
                                                    List(3) {
                                                        (if (rnd.nextInt(3) > 0) trees else open)
                                                            .random(rnd)
                                                            .let { k ->
                                                                intArrayOf(k % m.w, k / m.w)
                                                            }
                                                    }
                                            )
                                    }
                        )
                    }
                screens[0].turn(o)
                screens[1].turn(Wire.bundle(Wire.bundle(o)))
                turns++
                hidden += sim.s.ents.count { it.hid }
                if (screens[0].sim.hash() != screens[1].sim.hash()) {
                    apart.add("$map, battle $i, turn ${t + 1}")
                    break
                }
            }
        }
        println(
            "crowds: $turns turns, $hidden times somebody was hidden, apart in ${apart.size} battles"
        )
        assertEquals("the two devices drifted apart", emptyList<String>(), apart)
    }
}
