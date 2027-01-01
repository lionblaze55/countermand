package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.Lessons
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
     * What the lessons point at is there, and a raid that does nothing but attack is beaten by the
     * gun and the shield the lesson has the player build. The screen check "lessons" plays all
     * three by following their coach.
     */
    @Test
    fun theRaidInTheThirdLessonIsBeaten() {
        for (m in Lessons.ALL) {
            val sim = Sim.create(Campaign.cfg(m, 3))
            m.setup(sim)
            sim.refresh()
            assertTrue(m.id, m.steps.size > 5 && Campaign.find(m.id) === m)
            assertTrue("a step says too much at once", m.steps.all { it.watch.length <= 80 })
        }
        val m = Lessons.THIRD
        val sim = Sim.create(Campaign.cfg(m, 3))
        m.setup(sim)
        sim.refresh()
        val raid = m.steps.first { it.title == "Hold the line" }
        var builds = listOf(Triple("laser", 5, 5), Triple("aegis", 4, 4))
        var n = 0
        while (sim.s.ents.any { it.o == 1 && it.t == "tank" } && n++ < 12) {
            sim.begin(mapOf(0 to Orders(builds = builds), 1 to m.foe!!(sim, raid)))
            builds = emptyList()
            repeat(sim.ticks) { sim.step() }
            sim.end()
        }
        assertTrue("the raid was not beaten", n < 12)
        val gun = sim.s.ents.first { it.t == "laser" }
        println("third lesson: raid beaten in $n turns, the gun has ${gun.hp} health left")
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
