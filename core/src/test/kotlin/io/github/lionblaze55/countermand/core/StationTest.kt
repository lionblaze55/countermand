package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who holds a power station, what keeps it, and whose the pads on every map are. */
class StationTest {
    private class Board(rules: Rules = Rules()) {
        val sim =
            Sim.create(
                Cfg(
                    "gulch",
                    3L,
                    null,
                    false,
                    List(2) { PlayerCfg("P$it", "human", it, it, it) },
                    rules,
                )
            )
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

    @Test
    fun battlesFromBeforeKeepTheirRule() {
        val b = Board(Rules(guard = false))
        b.put("drone", 0, b.pads[0])
        b.put("factory", 1, b.pads[2])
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
        // the two that were on the river banks of Twin Fords are out of reach of the station across
        // it now
        val f = Data.map("fords")
        for ((pad, theirs) in listOf((7 * f.w + 5) to 3, (7 * f.w + 13) to 1)) {
            assertEquals(Tile.PAD, f.t[pad])
            val n = f.nodes[theirs]
            assertTrue(
                "it is ${Hex.dist(pad % f.w, pad / f.w, n[0], n[1])} away",
                Hex.dist(pad % f.w, pad / f.w, n[0], n[1]) >= 6,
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
}
