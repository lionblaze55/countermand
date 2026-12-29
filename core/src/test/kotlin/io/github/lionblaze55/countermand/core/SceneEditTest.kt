package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.*
import io.github.lionblaze55.countermand.core.game.At
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.sim.*
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The scenario editor: units, sides, goals and events on a map. */
class SceneEditTest {
    /** Water at 8,3 and a cliff at 9,3. */
    private fun land() =
        MapEdit.blank("Scenario", "ice", 21, 15).also {
            it.brush = '~'
            it.paint(8, 3)
            it.brush = '#'
            it.paint(9, 3)
        }

    private fun SceneEdit.put(kind: String, side: Int, x: Int, y: Int): Boolean {
        unit = kind
        this.side = side
        stroke()
        return paint(x, y)
    }

    @Test
    fun unitsArePlacedForASideAndAreThereWhenTheBattleBegins() {
        val e = SceneEdit(land().map())
        for (k in MapText.UNITS) assertTrue(k, e.put(k, 0, MapText.UNITS.indexOf(k) + 3, 11))
        assertFalse(
            "the same again changes nothing",
            e.put("silo", 0, MapText.UNITS.indexOf("silo") + 3, 11),
        )
        assertFalse(e.put("tank", 0, 8, 3))
        assertTrue(e.refused != "")
        assertTrue("aircraft start over water", e.put("drone", 1, 8, 3))
        assertEquals("", e.refused)
        assertFalse(e.put("drone", 1, 9, 3))
        assertFalse("a base is taken", e.put("tank", 1, 2, 7))
        assertTrue("a building on the station's pads", e.put("laser", 1, 11, 7))
        val placed = e.scene.units.size
        // mirrored: the opposite one is the other side's
        e.mirror = true
        assertTrue(e.put("tank", 0, 4, 4))
        e.mirror = false
        val o = e.opposite(4, 4)
        assertEquals(Placed("tank", 1, o[0], o[1]), e.unitAt(o[0], o[1]))
        assertTrue(e.undo())
        assertEquals(placed, e.scene.units.size)
        // through a file and back
        val m = MapText.read("u_sc", e.text())!!
        assertEquals(placed, m.units.size)
        assertEquals(e.text(), SceneEdit(m).text())
        Data.register(m)
        val sim =
            Sim.create(Cfg("u_sc", 4, null, false, List(2) { PlayerCfg("P$it", "ai", it, it, it) }))
        assertEquals(placed + 2, sim.s.ents.size)
        for (u in m.units) assertEquals(
            u.kind,
            sim.s.ents.single { it.x == u.x && it.y == u.y }.also { assertEquals(u.side, it.o) }.t,
        )
        assertEquals("a station with their building on its pads is theirs", 1, sim.s.nodes[0].owner)
        // a seat nobody has brings no units
        val solo =
            Sim.create(Cfg("u_sc", 4, null, false, listOf(PlayerCfg("P", "ai", 0, 0, seat = 1))))
        assertTrue(solo.s.ents.all { it.o == 0 })
        assertEquals(1 + m.units.count { it.side == 1 }, solo.s.ents.size)
        Data.forget("u_sc")
        e.unit = "-"
        e.stroke()
        assertTrue(e.paint(8, 3))
        assertNull(e.unitAt(8, 3))
        assertFalse(e.paint(8, 3))
    }

    /** The land comes back from the map editor: what has lost its place is gone, the rest stays. */
    @Test
    fun theLandCanBeChangedUnderAScenario() {
        val e = SceneEdit(land().map())
        e.put("tank", 0, 4, 4)
        e.put("tank", 1, 5, 9)
        e.put("drone", 1, 8, 3)
        e.change { s ->
            s.side(1) { it.copy(bot = true) }
                .put(At(goal = 0), Clause(Kind.DESTROY, 0, x = 5, y = 9))
                .put(At(goal = 1), Clause(Kind.SURVIVE, 1, turns = 9))
                .put(At(event = 0), Clause(Kind.LOST, x = 4, y = 4))
                .put(At(event = 0, act = 0), Clause(Kind.SAY, 1, text = "They lost it"))
                .put(At(event = 1), Clause.new(Kind.TURN))
                .put(At(event = 1, act = 0), Clause.new(Kind.SAY))
        }
        val was = e.text()
        // nothing changed: nothing happens
        e.onLand(MapEdit.from(e.land, e.name, e))
        assertEquals(was, e.text())
        // the first base goes, and with it everything of that side
        val l = MapEdit.from(e.land, e.name, e)
        l.brush = '.'
        l.paint(2, 7)
        l.brush = 'H'
        l.paint(10, 1)
        l.brush = '.'
        l.paint(10, 1)
        assertEquals(listOf('B'), l.sides())
        e.onLand(l)
        assertEquals(listOf(Side(1, true)), e.scene.sides)
        assertEquals(listOf(5 to 9, 8 to 3), e.scene.units.map { it.x to it.y })
        assertTrue(e.scene.units.all { it.side == 0 })
        assertEquals(listOf(Kind.SURVIVE), e.scene.plot.goals.map { it.kind })
        assertEquals("an unfinished message stays", 1, e.scene.plot.events.size)
        assertEquals(1, e.scene.plot.events[0].acts.size)
    }

    @Test
    fun goalsAndEventsAreFilledInAndTheirPlacesPicked() {
        val e = SceneEdit(land().map())
        e.put("tank", 1, 5, 9)
        val goal = At(goal = 0)
        e.change { it.put(goal, Clause.new(Kind.DESTROY)) }
        assertEquals(1, e.problems().size)
        e.unit = "tank"
        assertTrue(e.paints)
        e.pick(goal)
        assertFalse("a tap picks now", e.paints)
        assertFalse(e.pickAt(6, 6))
        assertTrue(e.refused != "")
        assertTrue(e.pickAt(5, 9))
        assertNull(e.picking)
        assertEquals(5 to 9, e.scene.clause(goal)!!.let { it.x to it.y })
        assertTrue(e.problems().isEmpty())
        // an area is moved and sized until it is right
        val area = At(event = 0)
        e.change { it.put(area, Clause.new(Kind.ENTER, 1)) }
        e.pick(area)
        assertTrue(e.pickAt(6, 6))
        e.pickSize(3)
        assertTrue(e.pickAt(7, 6))
        e.picked(true)
        assertEquals(Clause(Kind.ENTER, 1, x = 7, y = 6, r = 3), e.scene.clause(area))
        e.pick(area)
        e.pickAt(3, 3)
        e.picked(false)
        assertEquals("left as it was", 7, e.scene.clause(area)!!.x)
        val spot = At(event = 0, act = 0)
        e.change { it.put(spot, Clause.new(Kind.BRING)) }
        e.pick(spot)
        assertFalse("a tank in the water", e.pickAt(8, 3))
        assertTrue(e.pickAt(7, 3))
        // taking the unit away leaves the goal without its target
        e.unit = "-"
        e.stroke()
        e.paint(5, 9)
        assertEquals(1, e.problems().size)
        e.change { it.put(goal, null).put(area, null) }
        assertEquals(Plot(), e.scene.plot)
        assertTrue(e.undo())
        assertEquals(1, e.scene.plot.events.size)
        // there is an end to how much fits
        e.change { s -> (0..20).fold(s) { x, i -> x.put(At(goal = i), Clause(Kind.SURVIVE)) } }
        assertEquals(Plot.MAX_GOALS, e.scene.plot.goals.size)
    }

    @Test
    fun aSavedScenarioIsNotAMap() {
        val store = MapStore(Files.createTempDirectory("maps").toFile())
        val e = SceneEdit(land().map(), "Mine")
        e.change { it.put(At(goal = 0), Clause(Kind.SURVIVE, 0, turns = 5)) }
        for (m in listOf(store.save(land()), store.save(e))) Data.register(m)
        assertEquals(listOf("Scenario"), Data.ownMaps().map { it.name })
        assertEquals(listOf("Mine"), Data.ownScenarios().map { it.name })
        assertEquals(
            "sent to somebody else",
            e.scene.plot,
            store.add(MapText.text(Data.ownScenarios()[0]))!!.plot,
        )
        for (m in Data.own()) Data.forget(m.id)
    }
}
