package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.sim.Cfg
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.PlayerCfg
import io.github.lionblaze55.countermand.core.sim.Sim
import io.github.lionblaze55.countermand.core.sim.UnitOrder
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing that moves along the ground goes through a building, a base or a power station. */
class GroundTest {
    private fun sim(map: String, seed: Int) =
        Sim.create(
            Cfg(
                map,
                seed.toLong(),
                List(Data.map(map).starts.size) { PlayerCfg("P$it", "ai", it, it, it, 0.5, "hard") },
            )
        )

    /** Goes through every step of a turn, and says who is on the same spot as a building. */
    private fun through(sim: Sim, orders: Map<Int, Orders>, step: () -> Unit = {}): Int {
        var bad = 0
        sim.begin(orders)
        var k = 0
        while (k++ < sim.ticks && sim.s.over == null) {
            sim.step()
            step()
            val solid =
                sim.s.nodes.map { it.body } + sim.s.ents.filter { Data.T.getValue(it.t).cls == "s" }
            for (e in sim.s.ents) if (Data.T.getValue(e.t).speed != 0.0 && !sim.high(e))
                bad +=
                    solid.count {
                        // one that is on its way off a pad may still be near when something is
                        // built
                        !(e.nx >= 0 && e.fx == it.x && e.fy == it.y && e.pr >= 0.5) &&
                            hypot(
                                sim.posX(e) - Hex.planeX(it.x, it.y),
                                sim.posY(e) - Hex.planeY(it.y),
                            ) < 0.8
                    }
        }
        if (sim.s.over == null) sim.end()
        return bad
    }

    @Test
    fun `in whole battles nobody drives through a building`() {
        for (map in listOf("fords", "keep", "isles", "crown")) {
            val sim = sim(map, 3)
            val bot = Bot(Random(3))
            val memory = sim.s.players.map { BotMemory() }
            var hovers = 0
            while (sim.s.over == null && sim.s.turn <= 20) {
                val o = memory.indices.associateWith { bot.orders(sim, it, "hard", memory[it]) }
                assertEquals("$map, turn ${sim.s.turn}", 0, through(sim, o))
                hovers += sim.s.ents.count { it.t == "hover" }
            }
            assertTrue("no hover tanks on $map", hovers > 0)
        }
    }

    /** Sends a hover tank somewhere for [turns] turns, and gives every tile it was on. */
    private fun drive(from: IntArray, to: IntArray, turns: Int): Pair<Sim, List<IntArray>> {
        val sim = sim("fords", 1)
        val e = sim.spawn("hover", 0, from[0], from[1])
        sim.occupancy()
        val way = ArrayList<IntArray>()
        repeat(turns) {
            assertEquals(
                0,
                through(sim, mapOf(0 to Orders(units = mapOf(e.id to UnitOrder(p = listOf(to)))))) {
                    way += intArrayOf(e.x, e.y)
                },
            )
        }
        assertTrue("it is at ${e.x},${e.y}", Hex.dist(e.x, e.y, to[0], to[1]) == 0)
        return sim to way
    }

    @Test
    fun `a hover tank goes round a base`() {
        val hq = sim("fords", 1).s.ents.first { it.t == "hq" && it.o == 0 }
        val (_, way) = drive(intArrayOf(hq.x - 1, hq.y), intArrayOf(hq.x + 2, hq.y), 2)
        assertTrue(way.none { it[0] == hq.x && it[1] == hq.y })
    }

    @Test
    fun `a hover tank still crosses water`() {
        val (sim, way) = drive(intArrayOf(8, 9), intArrayOf(12, 9), 2)
        assertTrue(way.any { sim.tile(it[0], it[1]) == Tile.WATER })
    }
}
