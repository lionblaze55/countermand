package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.sim.Cfg
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.PlayerCfg
import io.github.lionblaze55.countermand.core.sim.Sim
import io.github.lionblaze55.countermand.core.sim.UnitOrder
import kotlin.math.hypot
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vehicles wait for each other, go round, or make room, and never drive through one another. */
class PassingTest {
    private fun sim(map: String, seed: Int = 1) =
        Sim.create(
            Cfg(
                map,
                seed.toLong(),
                List(Data.map(map).starts.size) { PlayerCfg("P$it", "ai", it % 2, it, it) },
            )
        )

    /** Plays a turn out; fails when two at the same height come closer than a body's width. */
    private fun turn(sim: Sim, orders: Map<Int, Orders>) {
        sim.begin(orders)
        var k = 0
        while (k++ < sim.ticks && sim.s.over == null) {
            sim.step()
            val all = sim.s.ents.filter { Data.T.getValue(it.t).speed != 0.0 }
            for ((i, a) in all.withIndex()) for (b in all.drop(i + 1)) {
                if (sim.high(a) != sim.high(b)) continue
                val d = hypot(sim.posX(a) - sim.posX(b), sim.posY(a) - sim.posY(b))
                assertTrue(
                    "turn ${sim.s.turn}: a ${a.t} and a ${b.t} are $d apart at ${a.x},${a.y}",
                    d > 0.45,
                )
            }
        }
        if (sim.s.over == null) sim.end()
    }

    @Test
    fun `in whole battles nobody goes through anybody`() {
        for (map in listOf("fords", "isles", "keep", "crown")) {
            val sim = sim(map, 5)
            val bot = Bot(Random(5))
            val memory = sim.s.players.map { BotMemory() }
            while (sim.s.over == null && sim.s.turn <= 25) turn(
                sim,
                memory.indices.associateWith { bot.orders(sim, it, "hard", memory[it]) },
            )
        }
    }

    /** A battle on a map with one lane, a single tile wide, along the middle. */
    private fun lane(): Sim {
        val e = MapEdit.blank("Lane", "desert", 21, 15)
        for (y in listOf(4, 5, 6, 8, 9, 10)) for (x in 7..13) {
            e.brush = '#'
            e.paint(x, y)
        }
        for (x in 7..13) {
            e.brush = '.'
            e.paint(x, 7)
        }
        Data.register(e.map("u_lane"))
        return sim("u_lane").also { Data.forget("u_lane") }
    }

    private fun Sim.put(kind: String, x: Int, y: Int): Ent =
        spawn(kind, 0, x, y).also { occupancy() }

    @Test
    fun `one with nothing to do makes room and comes back`() {
        val sim = lane()
        val far = sim.w - 5
        // it stands at the mouth of the lane, with room beside it
        val idle = sim.put("tank", 6, 7)
        val tank = sim.put("tank", 4, 7)
        val round = sim.route(tank, far, 7, 0, true)
        assertTrue(round.isNotEmpty())
        repeat(6) {
            turn(
                sim,
                mapOf(
                    0 to Orders(units = mapOf(tank.id to UnitOrder(p = listOf(intArrayOf(far, 7)))))
                ),
            )
        }
        assertEquals("the one that wanted past", far to 7, tank.x to tank.y)
        assertEquals("the one that made room", 6 to 7, idle.x to idle.y)
    }

    @Test
    fun `two friends that meet get past each other`() {
        val sim = lane()
        val a = sim.put("tank", 5, 3)
        val b = sim.put("tank", 15, 3)
        val to = mapOf(a.id to intArrayOf(15, 3), b.id to intArrayOf(5, 3))
        repeat(6) {
            turn(sim, mapOf(0 to Orders(units = to.mapValues { UnitOrder(p = listOf(it.value)) })))
        }
        assertEquals(15 to 3, a.x to a.y)
        assertEquals(5 to 3, b.x to b.y)
    }

    @Test
    fun `aircraft go round aircraft and over what is on the ground`() {
        val sim = lane()
        val under = sim.put("tank", 5, 2)
        sim.put("drone", 6, 2)
        val flyer = sim.put("striker", 4, 2)
        turn(
            sim,
            mapOf(0 to Orders(units = mapOf(flyer.id to UnitOrder(p = listOf(intArrayOf(9, 2)))))),
        )
        assertEquals(9 to 2, flyer.x to flyer.y)
        assertEquals(5 to 2, under.x to under.y)
    }
}
