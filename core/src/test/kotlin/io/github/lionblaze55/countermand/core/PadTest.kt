package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Buying new pads: where they can go, what they cost, and that nobody can creep up with them. */
class PadTest {
    private fun board(map: String = "gulch", rules: Rules = Rules(start = 5000)) =
        Sim.create(
            Cfg(
                map,
                3L,
                null,
                false,
                List(Data.map(map).starts.size) { PlayerCfg("P$it", "human", it, it, it) },
                rules,
            )
        )

    private fun Sim.turn(o: Orders) {
        begin(mapOf(0 to o))
        repeat(ticks) { step() }
        end()
    }

    private fun Sim.at(k: Int) = k % w to k / w

    @Test
    fun theThirdOneHurts() {
        val sim = board()
        val before = sim.s.players[0].energy
        val spots = ArrayList<Pair<Int, Int>>()
        val costs = ArrayList<Int>()
        while (true) {
            val (k, g) = sim.growth(0, spots).entries.firstOrNull() ?: break
            assertEquals("hq" to 0, g.zone)
            costs += g.cost
            spots += sim.at(k)
        }
        assertEquals(listOf(100, 200, 500), costs)
        sim.begin(mapOf(0 to Orders(pads = spots + spots)))
        assertEquals("each is paid for once", before - 800, sim.s.players[0].energy)
        assertEquals(3, sim.s.pads.size)
        assertTrue("and that is all there can be", sim.growth(0).isEmpty())
    }

    @Test
    fun itIsThereToBuildOnFromTheNextTurn() {
        val sim = board()
        val p = sim.at(sim.growth(0).keys.first())
        val build = listOf(Triple("laser", p.first, p.second))
        val same = sim.hash()
        sim.turn(Orders(builds = build, pads = listOf(p)))
        assertTrue("not in the same turn", sim.s.ents.none { it.t == "laser" })
        assertEquals(Tile.PAD, sim.tile(p.first, p.second))
        assertNotEquals("every device has to agree on it", same, sim.hash())
        assertFalse("only for whoever bought it", sim.canPlace(1, "laser", p.first, p.second))
        sim.turn(Orders(builds = build))
        assertTrue(sim.s.ents.any { it.t == "laser" && it.x == p.first && it.y == p.second })
        assertNotEquals(
            "the map everyone else plays on stays as it is",
            Tile.PAD,
            Data.map("gulch").t[sim.key(p.first, p.second)],
        )
    }

    @Test
    fun nobodyCreepsUpOnAnotherPlace() {
        for (m in Data.BATTLE_MAPS.values) {
            val sim = board(m.id)
            for (n in sim.s.nodes) n.owner = 0
            val all =
                m.starts.mapIndexed { i, p -> ("hq" to i) to p } +
                    m.nodes.mapIndexed { i, p -> ("node" to i) to p }
            val reach = Data.T.getValue("laser").w!!.range
            for ((k, g) in sim.growth(0)) for ((z, p) in all) {
                val d = Hex.dist(k % sim.w, k / sim.w, p[0], p[1])
                if (z == g.zone) assertTrue(d <= 2)
                else assertTrue("${m.id}: a laser there would reach ${z.first}", d > reach)
            }
        }
    }

    @Test
    fun aStationTakesItsPadsAlong() {
        val sim = board()
        sim.s.nodes[0].owner = 0
        val (k, _) = sim.growth(0).entries.first { it.value.zone.first == "node" }
        val (x, y) = sim.at(k)
        sim.turn(Orders(pads = listOf(x to y)))
        assertTrue(sim.canPlace(0, "laser", x, y))
        sim.s.nodes[0].owner = 1
        assertTrue(sim.canPlace(1, "laser", x, y))
        assertEquals(
            "and what was bought counts for the next owner too",
            200,
            sim.growth(1).values.first { it.zone == "node" to 0 }.cost,
        )
    }

    @Test
    fun notWithAnEnemyBesideIt() {
        val sim = board()
        val (x, y) = sim.at(sim.growth(0).keys.first())
        sim.spawn("tank", 1, x, y)
        sim.refresh()
        assertNull(sim.grow(0, x, y))
    }

    @Test
    fun theyTravelAndCanBeSwitchedOff() {
        val o = Orders(pads = listOf(3 to 4, 5 to 6))
        assertEquals(o.pads, Wire.orders(Wire.orders(o)).pads)
        assertFalse(Wire.rules(Wire.rules(Rules(grow = false))).grow)
        assertTrue(Wire.rules(Wire.rules(Rules())).grow)
        assertTrue(board(rules = Rules(grow = false)).growth(0).isEmpty())
    }
}
