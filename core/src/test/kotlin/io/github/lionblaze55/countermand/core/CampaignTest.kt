package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.Seen
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CampaignTest {
    @Test
    fun aMapWrittenAsTextGetsPadsRoundItsBasesAndStations() {
        val m =
            MapText.parse("t", "Test", "jungle", listOf(".......", "..H.N..", ".......", "...~#tc"))
        assertEquals(listOf(2, 1), m.starts.single().toList())
        assertEquals(listOf(4, 1), m.nodes.single().toList())
        assertEquals("the tile between them is one pad", Tile.PAD, m.t[1 * m.w + 3])
        assertEquals(11, m.t.count { it == Tile.PAD })
        assertEquals(11, m.zone.size)
        assertEquals("hq" to 0, m.zone[1 * m.w + 1])
        assertEquals("node" to 0, m.zone[1 * m.w + 5])
        assertEquals(
            listOf(Tile.WATER, Tile.ROCK, Tile.TREES, Tile.COVER),
            (3..6).map { m.t[3 * m.w + it] },
        )
    }

    @Test
    fun campaignMapsAreKeptOutOfOrdinaryBattles() {
        assertTrue(Data.MAPS.keys.any { it.startsWith("c_") })
        assertTrue(Data.BATTLE_MAPS.keys.none { it.startsWith("c_") })
    }

    /**
     * Plays the first mission the way its guide tells a new player to, and checks that each step is
     * noticed in turn and that it can be won.
     */
    @Test
    fun theFirstMissionCanBeWonByFollowingItsGuide() {
        val m = Campaign.MISSIONS[0]
        val sim = Sim.create(Campaign.cfg(m, 3))
        m.setup(sim)
        sim.refresh()
        var step = 0
        fun look(planned: List<String> = emptyList()) {
            val seen = Seen(sim, 0, planned)
            while (step < m.steps.size - 1 && m.steps[step].done(seen)) step++
        }
        fun turn(o: Orders = Orders()) {
            sim.begin(mapOf(0 to o))
            var n = 0
            while (n++ < sim.ticks && sim.s.over == null) sim.step()
            if (sim.s.over == null) sim.end()
            look()
        }
        fun mine(kind: String) = sim.s.ents.filter { it.o == 0 && it.t == kind }
        fun pad(zone: Pair<String, Int>) =
            sim.map.zone.entries
                .first { it.value == zone && sim.gnd[it.key] == 0 }
                .key
                .let { intArrayOf(it % sim.w, it / sim.w) }
        look()
        assertEquals(0, step)
        val at = pad("hq" to 0)
        look(listOf("factory"))
        assertEquals("planning the factory is step one done", 1, step)
        turn(Orders(builds = listOf(Triple("factory", at[0], at[1]))))
        assertEquals(2, step)
        val factory = mine("factory").single()
        turn(Orders(units = mapOf(factory.id to UnitOrder(make = "tank"))))
        assertEquals(3, step)
        val node = sim.s.nodes.single()
        val beside = Hex.around(node.x, node.y).first { sim.walk(sim.key(it[0], it[1]), false) }
        turn(Orders(units = mapOf(mine("tank")[0].id to UnitOrder(p = listOf(beside)))))
        var turns = 0
        while (node.owner != 0 && turns++ < 6) turn()
        assertEquals("the station should be taken within a few turns", 0, node.owner)
        assertEquals(5, step)
        val p = pad("node" to 0)
        turn(
            Orders(
                builds = listOf(Triple("laser", p[0], p[1])),
                units = mapOf(factory.id to UnitOrder(make = "tank")),
            )
        )
        assertEquals(6, step)
        val guard = sim.s.ents.single { it.o == 1 && it.t == "tank" }
        turns = 0
        while (!guard.dead && turns++ < 12) turn(
            Orders(units = mine("tank").associate { it.id to UnitOrder(t = guard.id) })
        )
        assertTrue("two tanks should beat the worn guard", guard.dead)
        assertEquals(7, step)
        val hq = sim.s.ents.single { it.o == 1 && it.t == "hq" }
        turns = 0
        while (sim.s.over == null && turns++ < 12) turn(
            Orders(units = mine("tank").associate { it.id to UnitOrder(t = hq.id) })
        )
        assertEquals("the mission should be won", 0, sim.s.over)
        println("first mission: won on turn ${sim.s.turn} with ${mine("tank").size} tanks left")
    }

    /**
     * The other missions are battles with a briefing: each must start, and bots in every seat must
     * be able to finish it.
     */
    @Test
    fun everyMissionStartsAndCanBeFinished() {
        for (m in Campaign.MISSIONS.drop(1)) {
            val sim = Sim.create(Campaign.cfg(m, 9))
            m.setup(sim)
            sim.refresh()
            val bot = Bot(Random(4))
            val mem = m.seats.map { BotMemory() }
            while (sim.s.over == null && sim.s.turn <= 90) {
                sim.begin(
                    m.seats.indices
                        .filter { sim.s.players[it].alive }
                        .associateWith { bot.orders(sim, it, m.seats[it].level, mem[it]) }
                )
                var n = 0
                while (n++ < sim.ticks && sim.s.over == null) sim.step()
                if (sim.s.over == null) sim.end()
            }
            println(
                "${m.name}: team ${sim.s.over} won on turn ${sim.s.turn} with a normal bot in your seat"
            )
            assertTrue("${m.name} did not finish", sim.s.over != null)
        }
    }
}
