package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.*
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scenarios: their goals, what happens in them, and the text they are kept as. */
class StoryTest {
    /** Two bases and a station, with units standing on it, and a plot. */
    private fun sim(
        plot: Plot,
        units: List<Placed> = emptyList(),
        sides: List<Side> = listOf(Side(0, false), Side(1, false)),
    ): Sim {
        val m =
            MapEdit.blank("T", "ice", 21, 15)
                .map("u_story")
                .with(units = units, sides = sides, plot = plot)
        Data.register(m)
        return Sim.create(
            Cfg(
                m.id,
                5L,
                null,
                false,
                List(2) { PlayerCfg("P$it", "human", sides[it].team, it, it) },
            )
        )
    }

    private fun Sim.turn(vararg o: Pair<Int, Orders>) {
        begin(mapOf(*o))
        var n = 0
        while (n++ < ticks && s.over == null) step()
        if (s.over == null) end()
    }

    private fun Sim.of(kind: String, o: Int = 0) = s.ents.filter { it.t == kind && it.o == o }

    @Test
    fun survivingLongEnoughWins() {
        val sim = sim(Plot(goals = listOf(Clause(Kind.SURVIVE, turns = 3))))
        repeat(2) { sim.turn() }
        assertNull(sim.s.over)
        sim.turn()
        assertEquals(0, sim.s.over)
    }

    @Test
    fun everyGoalOfATeamHasToBeDoneAndWhatItProtectsHasToStand() {
        val tank = Placed("tank", 0, 6, 3)
        val goals =
            listOf(
                Clause(Kind.SURVIVE, turns = 2),
                Clause(Kind.STATIONS, n = 1, turns = 2),
                Clause(Kind.PROTECT, x = 6, y = 3),
            )
        val sim = sim(Plot(goals = goals), listOf(tank))
        repeat(3) { sim.turn() }
        assertNull("the station is not held yet", sim.s.over)
        sim.s.nodes[0].owner = 0
        sim.turn()
        assertNull(sim.s.over)
        sim.turn()
        assertEquals(0, sim.s.over)
        val lost = sim(Plot(goals = goals), listOf(tank))
        lost.of("tank")[0].hp = -1.0
        lost.turn()
        assertEquals("they lost what they had to protect", 1, lost.s.over)
    }

    @Test
    fun destroyingATargetWinsEvenAStation() {
        val sim =
            sim(
                Plot(goals = listOf(Clause(Kind.DESTROY, side = 1, x = 6, y = 3))),
                listOf(Placed("silo", 0, 6, 3)),
            )
        sim.turn()
        assertNull(sim.s.over)
        sim.of("silo")[0].hp = -1.0
        sim.turn()
        assertEquals(1, sim.s.over)
        val st = sim(Plot(goals = listOf(Clause(Kind.DESTROY, x = 10, y = 7))))
        assertEquals("node", st.map.thing(10, 7))
        st.s.nodes[0].body.hp = -1.0
        st.turn()
        assertEquals(0, st.s.over)
    }

    @Test
    fun anAreaIsHeldWhileNoEnemyIsInIt() {
        val sim =
            sim(
                Plot(goals = listOf(Clause(Kind.AREA, x = 8, y = 3, r = 2, turns = 2))),
                listOf(Placed("drone", 0, 8, 3), Placed("factory", 1, 9, 3)),
            )
        sim.turn()
        assertEquals("a building does not hold it up", 1, sim.story!!.progress[0])
        val foe = sim.arrive("drone", 1, 8, 5)
        sim.turn()
        assertEquals(0, sim.story!!.progress[0])
        sim.s.ents.removeAll { it.o == 1 && it.t == "drone" }
        sim.refresh()
        repeat(2) { sim.turn() }
        assertEquals("$foe", 0, sim.s.over)
    }

    @Test
    fun thingsHappenWhenTheyShould() {
        fun say(t: String, side: Int = -1) = Clause(Kind.SAY, side, text = t)
        val sim =
            sim(
                Plot(
                    events =
                        listOf(
                            Happening(Clause(Kind.TURN, n = 1, turns = 0), listOf(say("start"))),
                            Happening(
                                Clause(Kind.TURN, n = 2, turns = 2),
                                listOf(
                                    Clause(Kind.BRING, 1, n = 2, x = 15, y = 3),
                                    Clause(Kind.GIVE, 0, n = 50),
                                ),
                            ),
                            Happening(
                                Clause(Kind.ENTER, 0, x = 12, y = 3, r = 1),
                                listOf(say("seen", 1)),
                            ),
                            Happening(Clause(Kind.TAKEN, 0), listOf(say("taken"))),
                            Happening(Clause(Kind.LOST, x = 6, y = 3), listOf(Clause(Kind.WIN, 1))),
                        )
                ),
                listOf(Placed("drone", 0, 6, 3)),
            )
        fun told() = sim.story!!.notes.map { "${it.turn} ${it.team} ${it.text}" }
        assertEquals(listOf("1 -1 start"), told())
        val before = sim.s.players[0].energy
        val d = sim.of("drone")[0]
        sim.turn(
            0 to
                Orders(
                    units =
                        mapOf(d.id to UnitOrder(p = listOf(intArrayOf(12, 3), intArrayOf(6, 3))))
                )
        )
        assertEquals(before + 100 + 50, sim.s.players[0].energy)
        assertEquals("two tanks for turn two", 2, sim.of("tank", 1).size)
        assertTrue("they are there to be seen arriving", sim.ev.count { it.k == "arrive" } == 2)
        repeat(3) { sim.turn() }
        assertEquals("and two more for turn four", 4, sim.of("tank", 1).size)
        assertTrue("passing through is enough: ${told()}", told().any { it.endsWith("1 seen") })
        sim.s.nodes[0].owner = 0
        repeat(2) { sim.turn() }
        assertEquals("once is enough", 1, told().count { it.endsWith("taken") })
        d.hp = -1.0
        sim.turn()
        assertEquals(1, sim.s.over)
    }

    @Test
    fun aSideCanStartWithEnergyOfItsOwn() {
        val sim = sim(Plot(), sides = listOf(Side(0, false, 0), Side(1, true)))
        assertEquals(listOf(0, 500), sim.s.players.map { it.energy })
    }

    @Test
    fun theTextSaysAllOfIt() {
        val goals =
            listOf(
                Clause(Kind.DESTROY, 1, x = 6, y = 3),
                Clause(Kind.PROTECT, 0, x = 6, y = 3),
                Clause(Kind.STATIONS, 1, n = 1, turns = 4),
                Clause(Kind.AREA, 0, x = 3, y = 4, r = 2, turns = 3),
                Clause(Kind.SURVIVE, 0, turns = 9),
            )
        val acts =
            listOf(
                Clause(Kind.SAY, -1, text = "Mind the = and the units"),
                Clause(Kind.BRING, 1, n = 3, unit = "striker", x = 4, y = 4),
                Clause(Kind.GIVE, 0, n = 250),
                Clause(Kind.WIN, 1),
            )
        val events =
            listOf(
                Happening(Clause(Kind.TURN, n = 4, turns = 2), acts),
                Happening(Clause(Kind.ENTER, 1, x = 5, y = 5, r = 0), emptyList()),
                Happening(Clause(Kind.LOST, x = 2, y = 7), listOf(Clause(Kind.LOSE, 0))),
                Happening(Clause(Kind.TAKEN, 0), acts.take(1)),
                Happening(Clause(Kind.TAKEN, 1, x = 10, y = 7), emptyList()),
            )
        val plot =
            Plot("What it is\nabout", Rules(len = 8.0, plan = 60, raze = false), goals, events)
        val m =
            MapEdit.blank("T", "ice", 21, 15)
                .map("u_text")
                .with(
                    units = listOf(Placed("tank", 0, 6, 3)),
                    sides = listOf(Side(0, false, 900), Side(1, true)),
                    plot = plot,
                )
        val back = MapText.read("u_text", MapText.text(m))!!
        assertEquals(plot.copy(brief = "What it is about"), back.plot)
        assertEquals(m.sides, back.sides)
        assertEquals(MapText.text(m), MapText.text(back))
        assertTrue(
            "every kind is covered",
            Kind.entries.all { k ->
                (goals + acts + events.map { it.on } + events.flatMap { it.acts }).any {
                    it.kind == k
                }
            },
        )
        for (c in goals + acts + events.map { it.on }) assertFalse(
            "$c",
            c.words(m) { "side $it" }.contains("null"),
        )
    }

    @Test
    fun whatMakesNoSenseIsLeftOut() {
        val m = MapEdit.blank("T", "ice", 21, 15).map("u_bad")
        val p =
            Plot.read(
                listOf(
                    "brief=x",
                    "goal=destroy A 5 5",
                    "goal=survive Z 5",
                    "goal=survive A 500",
                    "goal=nonsense",
                    "goal=",
                    "when=turn",
                    "then=win A",
                    "when=area A 1 1 1",
                    "then=win A",
                    "when=turn 2 0",
                    "then=bring A hq 1 3 3",
                    "then=bring A tank 99 3 3",
                    "rules={}",
                ),
                m,
            )
        assertEquals(listOf(Clause(Kind.SURVIVE, 0, turns = 60)), p.goals)
        assertEquals(1, p.events.size)
        assertEquals(listOf(8), p.events[0].acts.map { it.n })
        assertEquals(Rules(), p.rules)
        assertNull("a plain map has none", MapText.read("x", MapText.text(m))!!.plot)
    }

    /** Only orders travel, and a map as text: two devices have to come to the same battle. */
    @Test
    fun itPlaysOutTheSameOnEveryDevice() {
        for (m in Data.SCENARIOS.values) {
            val own = MapText.read("u_sent", MapText.text(m))!!
            Data.register(own)
            fun cfg(map: String) =
                Cfg(
                    map,
                    11L,
                    null,
                    false,
                    m.starts.indices.map { PlayerCfg("P$it", "ai", m.sides[it].team, it, it) },
                    m.plot!!.rules,
                )
            val a = Sim.create(cfg(m.id))
            val b = Sim.create(Wire.cfg(Wire.cfg(cfg(own.id))))
            val bot = Bot(Random(4))
            val mem = m.starts.map { BotMemory() }
            while (a.s.over == null && a.s.turn < 60) {
                val o =
                    m.starts.indices
                        .filter { a.s.players[it].alive }
                        .associateWith { bot.orders(a, it, "hard", mem[it]) }
                a.turn(*o.toList().toTypedArray())
                b.turn(*Wire.bundle(Wire.bundle(o)).toList().toTypedArray())
                assertEquals("${m.name} turn ${a.s.turn}", a.hash(), b.hash())
                assertEquals(a.s.over, b.s.over)
                assertEquals(a.story!!.notes.map { it.text }, b.story!!.notes.map { it.text })
            }
            Data.forget(own.id)
        }
    }

    @Test
    fun theOnesThatComeWithTheGameCanBePlayedToTheEnd() {
        for (m in Data.SCENARIOS.values) {
            assertTrue("${m.id} is not in order", SceneEdit(m).problems().isEmpty())
            val text =
                Data::class.java.getResource("/countermand/maps/${m.id.drop(2)}.map")!!.readText()
            assertEquals(
                "something in ${m.id} was left out",
                text.lines().count {
                    it.startsWith("goal=") || it.startsWith("when=") || it.startsWith("then=")
                },
                m.plot!!.goals.size + m.plot!!.events.size + m.plot!!.events.sumOf { it.acts.size },
            )
            val won = ArrayList<Int?>()
            val turns = ArrayList<Int>()
            for (seed in 1..12) {
                val lv = listOf("normal", "hard")[seed % 2]
                val sim =
                    Sim.create(
                        Cfg(
                            m.id,
                            seed + 7L,
                            null,
                            false,
                            m.starts.indices.map {
                                PlayerCfg("P$it", "ai", m.sides[it].team, it, it, 0.0, lv)
                            },
                            m.plot!!.rules,
                        )
                    )
                val bot = Bot(Random(seed))
                val mem = m.starts.map { BotMemory() }
                while (sim.s.over == null && sim.s.turn < 80) sim.turn(
                    *m.starts.indices
                        .filter { sim.s.players[it].alive }
                        .map { it to bot.orders(sim, it, lv, mem[it]) }
                        .toTypedArray()
                )
                won += sim.s.over
                turns += sim.s.turn
            }
            println("${m.name}: teams $won in turns $turns")
            assertTrue("${m.name} did not finish", won.none { it == null })
        }
    }
}
