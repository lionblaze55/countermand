package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What came with [Rules.modern]: reactors, shield generators, and the numbers changed with them.
 */
class ModernTest {
    private class Board(rules: Rules = Rules()) {
        val sim =
            Sim.create(
                Cfg(
                    "fords",
                    3L,
                    null,
                    false,
                    List(2) { PlayerCfg("P$it", "human", it, it, it) },
                    rules,
                )
            )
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
    fun reactorsMakeALittleAndOnlyAtHome() {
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
        assertTrue(s.canPlace(0, "laser", pad % s.w, pad / s.w))
        assertFalse("not at a station", s.canPlace(0, "reactor", pad % s.w, pad / s.w))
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
        assertEquals(listOf(60.0, 60.0, 60.0), listOf(g.sh, hq.sh, laser.sh))
        assertEquals("not vehicles, not others", 0.0, tank.sh + foe.sh, 0.0)
        b.put(
            "aegis",
            0,
            b.pads.first { k -> b.sim.s.ents.none { it.x == k % b.sim.w && it.y == k / b.sim.w } },
        )
        b.turn()
        assertEquals("two do no more than one", 60.0, hq.sh, 0.0)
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

    /** Repairing is the droid's now: a drone does it only in a battle from before. */
    @Test
    fun dronesRepairOnlyInOldBattles() {
        for (modern in listOf(true, false)) {
            val b = Board(Rules(modern = modern))
            val e = b.put("tank", 0, b.pads[0])
            e.hp = 10.0
            b.put("drone", 0, e.y * b.sim.w + e.x + 1)
            b.turn()
            assertEquals(!modern, e.hp > 10.0)
            assertEquals(modern, "droid" in b.sim.vehicles)
            assertEquals(!modern, b.sim.upgrades("drone").any { it.id == "mend" })
        }
    }

    /** A battle from before goes on by the numbers it began with. */
    @Test
    fun oldBattlesKeepTheirNumbers() {
        val old = Board(Rules(modern = false)).sim
        val new = Board().sim
        fun hq(s: Sim) = s.s.ents.first { it.t == "hq" }
        assertEquals(500.0, hq(old).hp, 0.0)
        assertEquals(800.0, hq(new).hp, 0.0)
        val k = Board().pads[0]
        assertFalse(old.canPlace(0, "aegis", k % old.w, k / old.w))
        assertTrue(new.canPlace(0, "aegis", k % new.w, k / new.w))
        assertTrue(old.canUpgrade(hq(old), "react"))
        assertFalse(new.canUpgrade(hq(new), "react"))
        assertEquals(null, new.upgrades("hq").firstOrNull { it.flag == "react" })
        assertEquals(300, old.orbitalCost(hq(old)))
        assertEquals(Data.ORBITAL.cost, new.orbitalCost(hq(new)))
        for (x in old.s.nodes) x.owner = 0
        assertEquals(100 + 100 * old.s.nodes.size, old.income(0))
    }
}
