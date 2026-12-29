package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who holds a power station, what keeps it, and whose the pads on every map are. */
class StationTest {
    /** A station's health when nothing is wrong with it. */
    private val full = Data.T.getValue("node").hp

    private class Board(rules: Rules = Rules()) {
        val sim =
            Sim.create(Cfg("gulch", 3L, List(2) { PlayerCfg("P$it", "human", it, it, it) }, rules))
        val node = sim.s.nodes[2]
        val heard = ArrayList<Ev>()
        val pads =
            sim.map.zone
                .filter { it.value == ("node" to 2) }
                .keys
                .filter { Hex.dist(it % sim.w, it / sim.w, node.x, node.y) == 1 }

        init {
            node.owner = 1
        }

        fun put(kind: String, o: Int, k: Int) = sim.spawn(kind, o, k % sim.w, k / sim.w)

        fun at(d: Int) =
            Hex.disc(node.x, node.y, d)
                .filter {
                    Hex.dist(it[0], it[1], node.x, node.y) == d &&
                        sim.inside(it[0], it[1]) &&
                        sim.walk(sim.key(it[0], it[1]), false)
                }
                .map { sim.key(it[0], it[1]) }

        fun turn() {
            sim.refresh()
            sim.begin(mapOf(0 to Orders(), 1 to Orders()))
            repeat(sim.ticks) { heard += sim.step() }
            sim.end()
        }
    }

    @Test
    fun aStationIsNotTakenFromUnderABuilding() {
        val b = Board()
        b.put("drone", 0, b.pads[0])
        val f = b.put("factory", 1, b.pads[2])
        b.turn()
        assertEquals("it was taken with a factory on its pads", 1, b.node.owner)
        assertEquals(
            "the one who tries is told once",
            listOf("s"),
            b.heard.filter { it.k == "held" && it.o == 0 }.map { it.w },
        )
        f.hp = 0.0
        b.sim.s.ents.remove(f)
        b.turn()
        assertEquals("with the factory gone it should fall", 0, b.node.owner)
    }

    @Test
    fun norWithAVehicleOfTheirsNearby() {
        val b = Board()
        b.put("drone", 0, b.pads[0])
        val d = b.put("drone", 1, b.at(2).last())
        b.turn()
        assertEquals(1, b.node.owner)
        assertEquals(listOf("a"), b.heard.filter { it.k == "held" }.map { it.w })
        b.sim.s.ents.remove(d)
        b.put("drone", 1, b.at(3).last())
        b.turn()
        assertEquals("three tiles away is not near", 0, b.node.owner)
    }

    @Test
    fun nobodyDefendsAStationNobodyHas() {
        val b = Board()
        b.node.owner = -1
        b.put("drone", 0, b.pads[0])
        b.put("drone", 1, b.at(2).last())
        b.turn()
        assertEquals(0, b.node.owner)
    }

    /**
     * On a map where every side has the same ground, every side has the same pads: turned round,
     * each base's and station's pads are those of the one opposite.
     */
    @Test
    fun noSideHasAPadTheOtherLacks() {
        for (m in Data.BATTLE_MAPS.values) {
            fun count(o: Pair<String, Int>, far: Int) =
                m.zone
                    .filter {
                        it.value == o &&
                            (if (o.first == "hq") m.starts else m.nodes)[o.second].let { p ->
                                Hex.dist(it.key % m.w, it.key / m.w, p[0], p[1])
                            } >= far
                    }
                    .size
            val bases = m.starts.indices.map { b -> count("hq" to b, 1) }
            if (m.id != "saddle")
                assertEquals("${m.name}: pads round each base", 1, bases.distinct().size)
            // a pad is never on the far bank: it takes no longer to drive to than another station's
            // would
            for ((k, z) in m.zone) if (z.first == "node") {
                val own = m.nodes[z.second].let { Hex.dist(k % m.w, k / m.w, it[0], it[1]) }
                for ((i, n) in m.nodes.withIndex()) if (i != z.second)
                    assertTrue(
                        "${m.name}: the pad at ${k % m.w},${k / m.w} is closer to another station",
                        Hex.dist(k % m.w, k / m.w, n[0], n[1]) >= own,
                    )
            }
            for (i in m.nodes.indices) for (k in
                m.zone.filter { it.value == ("node" to i) }.keys) for ((b, p) in
                m.starts.withIndex()) assertTrue(
                "${m.name}: a station's pad at ${k % m.w},${k / m.w} is ${Hex.dist(k % m.w, k / m.w, p[0], p[1])} from base $b",
                Hex.dist(k % m.w, k / m.w, p[0], p[1]) >= 4,
            )
        }
    }

    /**
     * A river between two stations: a pad as far from one as from the other belongs to the one on
     * its own bank.
     */
    @Test
    fun aTieGoesToTheOwnBank() {
        val rows =
            listOf(
                    "...........",
                    ".A..N...~..",
                    "........~..",
                    "......o.~N.",
                    "........~..",
                    "B..........",
                    "...........",
                )
                .map { it }
        val m =
            MapText.parse(
                "t",
                "T",
                "jungle",
                listOf(
                    "..............",
                    ".A...N..~..N..",
                    "........~.....",
                    "........~.....",
                    "......o.~.o...",
                    "........~.....",
                    ".B......~.....",
                ),
            )
        assertTrue(rows.isNotEmpty())
        val k = m.zone.keys.first { it / m.w == 4 && it % m.w == 6 }
        assertEquals("node" to 0, m.zone[k])
    }

    /** A tank beside the station that shoots at it, a turn at a time. */
    private fun Board.shootAt(turns: Int) {
        sim.refresh()
        val e = put("tank", 0, at(2).first())
        e.hp = 5000.0
        repeat(turns) {
            sim.refresh()
            sim.begin(mapOf(0 to Orders(units = mapOf(e.id to UnitOrder(t = node.body.id)))))
            repeat(sim.ticks) { heard += sim.step() }
            sim.end()
        }
        sim.s.ents.remove(e)
    }

    @Test
    fun aStationCanBeShotToRubbleAndMakesNothing() {
        val b = Board()
        val before = b.sim.income(1)
        b.shootAt(9)
        assertTrue("it still stands", b.node.wreck)
        assertEquals("it falls once", 1, b.heard.count { it.k == "wreck" })
        assertEquals("it is still theirs", 1, b.node.owner)
        assertEquals(before - 100, b.sim.income(1))
        val k = b.pads[3]
        fun can() = b.sim.canPlace(1, "laser", k % b.sim.w, k / b.sim.w)
        assertTrue("nothing new is built at rubble", !can())
        b.node.wreck = false
        assertTrue(can())
    }

    @Test
    fun aDroidBesideItRebuildsItInFourTurns() {
        val b = Board()
        fun rubble() {
            b.node.wreck = true
            b.node.body.dead = true
            b.node.body.hp = 0.0
        }
        rubble()
        b.turn()
        assertTrue("nothing repairs itself", b.node.wreck && b.node.body.hp == 0.0)
        val d = b.put("droid", 1, b.pads[0])
        for (i in 1..3) {
            b.turn()
            assertTrue(b.node.wreck)
            assertEquals("a stage a turn", i, b.node.stage)
        }
        b.turn()
        assertTrue("four turns should do it", !b.node.wreck)
        assertEquals(4, b.node.stage)
        assertEquals(1, b.heard.count { it.k == "mended" })
        b.sim.s.ents.remove(d)
        rubble()
        b.put("repair", 1, b.pads[1])
        repeat(4) { b.turn() }
        assertTrue("a repair station does it by itself", !b.node.wreck)
        b.sim.s.ents.removeAll { it.t == "repair" }
        rubble()
        for (i in 0..1) b.put("tank", 1, b.pads[i])
        repeat(4) { b.turn() }
        assertTrue("other vehicles take twice as long, so two of them do too", !b.node.wreck)
    }

    @Test
    fun whatIsRebuiltCanBeShotDownOrTaken() {
        val b = Board()
        b.node.wreck = true
        b.node.body.hp = full * 0.53
        assertEquals(2, b.node.stage)
        val hash = b.sim.hash()
        b.node.wreck = false
        assertTrue("devices tell a wreck from a damaged one", hash != b.sim.hash())
        b.node.wreck = true
        val before = b.sim.income(0)
        b.shootAt(1)
        assertTrue(
            "some of it is gone: ${b.node.body.hp}",
            b.node.body.hp < full * 0.47 && b.node.wreck,
        )
        b.shootAt(6)
        assertTrue("all of it is gone", b.node.body.dead && b.node.stage == 0)
        // three quarters done, and then the other side takes it: they have a quarter left to do
        b.node.body.dead = false
        b.node.body.hp = full * 0.8
        b.put("tank", 0, b.pads[0])
        b.turn()
        assertEquals(0, b.node.owner)
        assertTrue(b.node.wreck && b.node.body.hp > full * 0.8)
        repeat(2) { b.turn() }
        assertTrue("finished by whoever took it", !b.node.wreck)
        assertEquals(before + 100, b.sim.income(0))
    }

    @Test
    fun rubbleCanBeTakenAndUnitsLeaveStationsAloneUnlessTold() {
        val b = Board()
        val e = b.put("tank", 0, b.at(2).first())
        b.turn()
        assertEquals("nobody told it to", full, b.node.body.hp, 0.0)
        b.sim.s.ents.remove(e)
        b.node.wreck = true
        b.node.body.hp = 0.0
        b.put("tank", 0, b.pads[0])
        b.turn()
        assertEquals("whoever takes it repairs it", 0, b.node.owner)
        assertTrue(b.node.body.hp > 0)
    }

    @Test
    fun inOldBattlesStationsCannotBeHarmed() {
        val b = Board(Rules(raze = false))
        b.shootAt(9)
        assertEquals(full, b.node.body.hp, 0.0)
        val s = Board()
        s.sim.s.strikes.add(Strike(s.node.x, s.node.y, s.put("drone", 0, s.at(3).first()).id, 0))
        s.sim.refresh()
        repeat(s.sim.ticks) { s.sim.step() }
        assertTrue("an orbital strike does harm them", s.node.body.hp < full)
    }

    /** What an artillery shell that lands on a pad beside the station does to it. */
    private fun shelled(by: Int, holder: Int, rules: Rules = Rules()): Pair<Double, Double> {
        val b = Board(rules)
        b.node.owner = holder
        val gun = b.put("laser", 1 - by, b.pads[0])
        val from = b.at(4).first { it !in b.pads }
        val spider = b.put("spider", by, from)
        val hp = b.node.body.hp
        val was = gun.hp
        b.sim.refresh()
        b.sim.begin(mapOf(by to Orders(units = mapOf(spider.id to UnitOrder(t = gun.id)))))
        // until the first shell is down
        var n = 0
        while (gun.hp == was && !gun.dead && n++ < b.sim.ticks) b.sim.step()
        return was - gun.hp to hp - b.node.body.hp
    }

    @Test
    fun aBlastNextToAStationHurtsItLikeAnythingElse() {
        val (gun, station) = shelled(by = 0, holder = 1)
        assertTrue("the shell never landed", gun > 0)
        assertEquals("the station and the turret take the same", gun, station, 1e-9)
        assertEquals("nobody's station is no safer", gun, shelled(0, -1).second, 1e-9)
    }

    @Test
    fun butNotOnesOwnAndNotWhereStationsCannotBeDestroyed() {
        assertEquals(0.0, shelled(by = 0, holder = 0).second, 0.0)
        assertEquals(0.0, shelled(by = 0, holder = 1, rules = Rules(raze = false)).second, 0.0)
    }
}
