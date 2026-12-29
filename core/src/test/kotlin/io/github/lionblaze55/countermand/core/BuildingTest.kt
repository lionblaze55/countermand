package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the buildings do: reactors, shield generators, silos, and how everything is repaired. */
class BuildingTest {
    private class Board(rules: Rules = Rules()) {
        val sim =
            Sim.create(Cfg("fords", 3L, List(2) { PlayerCfg("P$it", "human", it, it, it) }, rules))
        val pads = sim.map.zone.entries.filter { it.value == "hq" to 0 }.map { it.key }.sorted()

        fun put(kind: String, o: Int, k: Int) =
            sim.spawn(kind, o, k % sim.w, k / sim.w).also {
                sim.occupancy()
                sim.refresh()
            }

        fun turn(o: Orders = Orders()): List<Ev> {
            val ev = ArrayList<Ev>()
            sim.begin(mapOf(0 to o))
            repeat(sim.ticks) { ev += sim.step() }
            sim.end()
            return ev
        }
    }

    @Test
    fun reactorsMakeALittleAtHomeAndAtStations() {
        val b = Board()
        val s = b.sim
        val base = s.income(0)
        val e = b.put("reactor", 0, b.pads[0])
        assertEquals(base + 25, s.income(0))
        s.s.players[0].energy = 1000
        b.turn(Orders(ups = listOf(e.id to "over")))
        assertEquals("overcharged", base + 50, s.income(0))
        assertEquals(1000 - 250 + base + 50, s.s.players[0].energy)
        s.s.ents.remove(e)
        s.refresh()
        assertEquals("gone for good", base, s.income(0))
        s.s.nodes[0].owner = 0
        val pad = s.map.zone.entries.first { it.value == "node" to 0 }.key
        assertTrue(s.canPlace(0, "reactor", pad % s.w, pad / s.w))
        assertFalse("not at somebody else's", s.canPlace(1, "reactor", pad % s.w, pad / s.w))
        val held = s.income(0)
        b.put("reactor", 0, pad)
        assertEquals("as much as at home", held + 25, s.income(0))
    }

    @Test
    fun aShieldGeneratorShieldsTheBuildingsRoundIt() {
        val b = Board()
        val g = b.put("aegis", 0, b.pads[0])
        val hq = b.sim.s.ents.first { it.o == 0 && it.t == "hq" }
        val foe = b.sim.s.ents.first { it.o == 1 && it.t == "hq" }
        val near = b.pads.drop(1).first { Hex.dist(it % b.sim.w, it / b.sim.w, g.x, g.y) <= 2 }
        val laser = b.put("laser", 0, near)
        val tank = b.put("tank", 0, b.pads.last())
        b.turn()
        assertEquals(listOf(80.0, 80.0, 80.0), listOf(g.sh, hq.sh, laser.sh))
        assertEquals("not vehicles, not others", 0.0, tank.sh + foe.sh, 0.0)
        b.put(
            "aegis",
            0,
            b.pads.first { k -> b.sim.s.ents.none { it.x == k % b.sim.w && it.y == k / b.sim.w } },
        )
        b.turn()
        assertEquals("two do no more than one", 80.0, hq.sh, 0.0)
        b.sim.s.ents.removeAll { it.t == "aegis" }
        b.turn()
        assertEquals("without it the shield is gone again", 0.0, hq.sh, 0.0)
    }

    @Test
    fun aSiloFiresEveryOtherTurnAndStationsPastTheThirdMakeHalf() {
        val b = Board()
        b.put("silo", 0, b.pads[0])
        val foe = b.sim.s.ents.first { it.o == 1 && it.t == "hq" }
        val at = b.sim.s.ents.first { it.o == 0 && it.t == "hq" }
        foe.x = at.x + 6
        foe.y = at.y
        b.put("drone", 0, foe.y * b.sim.w + foe.x - 2)
        val shots = List(4) { b.turn().count { it.k == "fire" && it.w == "missile" } }
        assertEquals(listOf(1, 0, 1, 0), shots)
        val n = b.sim.s.nodes
        for (x in n) x.owner = -1
        val none = b.sim.income(1)
        val now =
            n.map { x ->
                x.owner = 1
                b.sim.income(1) - none
            }
        assertEquals(listOf(100, 200, 300, 350), now.take(4))
    }

    /** The same shot does the same to every building, and each is whole again after four turns. */
    @Test
    fun everyStructureIsHurtAndRepairedAlike() {
        val kinds = Data.T.values.filter { it.cls == "s" }
        assertEquals("one armour for all", 1, kinds.map { it.armor }.distinct().size)
        for (kind in listOf("factory", "laser", "reactor")) {
            val b = Board()
            val e = b.put(kind, 0, b.pads[0])
            val full = e.hp
            e.hp = 1.0
            b.turn()
            assertEquals("nothing gets better by itself", 1.0, e.hp, 0.0)
            b.put("droid", 0, e.y * b.sim.w + e.x + 1)
            b.turn()
            assertEquals("a quarter a turn", 1 + full / 4, e.hp, 0.1)
            b.put("droid", 0, e.y * b.sim.w + e.x - 1)
            b.turn()
            assertEquals("two work twice as fast", 1 + full * 3 / 4, e.hp, 0.1)
            e.hp = 1.0
            for (p in Hex.around(e.x, e.y).drop(2)) b.put("droid", 0, p[1] * b.sim.w + p[0])
            b.turn()
            assertTrue("never less than a turn: ${e.hp}", e.hp <= full && e.hp > full * 0.9)
        }
    }

    /** Repairing is the droid's: a drone only flies. */
    @Test
    fun dronesDoNotRepair() {
        val b = Board()
        val e = b.put("tank", 0, b.pads[0])
        e.hp = 10.0
        b.put("drone", 0, e.y * b.sim.w + e.x + 1)
        b.turn()
        assertEquals(10.0, e.hp, 0.0)
    }
}
