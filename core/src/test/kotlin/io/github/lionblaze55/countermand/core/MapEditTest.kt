package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.random.Random

class MapEditTest {
    @Test fun everyBuiltInMapSurvivesBeingWrittenAsTextAndReadBack() {
        for (m in Data.BATTLE_MAPS.values) {
            val again = MapEdit.from(m).map("u_x")
            assertEquals(m.id, m.starts.map { it.toList() }, again.starts.map { it.toList() }); assertEquals(m.id, m.nodes.map { it.toList() }.toSet(), again.nodes.map { it.toList() }.toSet())
            assertEquals("${m.id}: teleporters", m.tele, again.tele)
            for (k in m.t.indices) if (m.t[k] != Tile.PAD && again.t[k] != Tile.PAD) assertEquals("${m.id}: tile $k", m.t[k], again.t[k])
            assertTrue("${m.id} should be playable as it is", MapEdit.from(m).problems().isEmpty())
        }
    }

    @Test fun aBlankMapIsPlayableAndPaintingFollowsTheRules() {
        val e = MapEdit.blank("Test", "desert", 15, 11); assertTrue(e.problems().isEmpty())
        e.brush = 'H'; e.stroke(); for (i in 0 until 8) e.paint(4 + i, 1)
        assertEquals("no more than six bases", MapEdit.MAX_BASES, e.bases())
        assertTrue(e.undo()); assertEquals(2, e.bases())
        e.brush = 'T'; e.stroke(); e.paint(5, 2); assertTrue("half a gate is a problem", e.problems().any { "gate" in it })
        e.paint(9, 8); assertTrue(e.problems().isEmpty()); assertEquals(e.at(5, 2), e.at(9, 8)); assertEquals(2, e.map().tele.size)
        e.brush = '.'; e.stroke(); e.paint(5, 2); assertEquals("painting over one end removes the other", 0, ('1'..'9').sumOf { e.count(it) })
        e.brush = '#'; e.stroke(); for (y in 0 until e.h) e.paint(7, y)
        assertTrue("a wall right across cuts the bases off", e.problems().any { "cannot get" in it })
        e.brush = '?'; assertTrue(!e.paint(1, 1))
        // Mirror: the opposite tile is painted too, and the two bases of a blank map are each other's opposites
        val m = MapEdit.blank("Fair", "ice", 21, 15); assertEquals(listOf(18, 7), m.opposite(2, 7).toList()); assertEquals(listOf(10, 7), m.opposite(10, 7).toList())
        m.mirror = true; m.brush = 't'; m.stroke(); assertTrue(m.paint(3, 2)); val o = m.opposite(3, 2); assertEquals('t', m.at(o[0], o[1])); assertEquals(2, m.count('t'))
        assertEquals("the opposite of the opposite is the tile itself", listOf(3, 2), m.opposite(o[0], o[1]).toList())
        for (y in 0 until m.h) for (x in 0 until m.w) { val q = m.opposite(x, y); if (q[0] in 0 until m.w && q[1] in 0 until m.h) assertEquals("$x,$y", listOf(x, y), m.opposite(q[0], q[1]).toList()) }
    }

    @Test fun aSavedMapComesBackAndBotsCanPlayOnIt() {
        val dir = Files.createTempDirectory("maps").toFile(); val store = MapStore(dir)
        val e = MapEdit.blank(store.freeName(), "ice", 15, 11); e.brush = 't'; e.stroke(); e.paint(7, 2); e.paint(7, 3)
        val saved = store.save(e); assertEquals("My map", saved.name); assertEquals("My map 2", store.freeName())
        val back = store.all().single(); assertEquals(saved.id, back.id); assertEquals(Tile.TREES, back.t[2 * back.w + 7])
        Data.register(back)
        val sim = Sim.create(Cfg(back.id, 4, null, false, List(2) { PlayerCfg("P$it", "ai", it, it, it) })); val bot = Bot(Random(2)); val mem = List(2) { BotMemory() }
        while (sim.s.over == null && sim.s.turn <= 60) { sim.begin((0..1).filter { sim.s.players[it].alive }.associateWith { bot.orders(sim, it, "normal", mem[it]) }); var n = 0; while (n++ < sim.ticks && sim.s.over == null) sim.step(); if (sim.s.over == null) sim.end() }
        println("bots on a map from the editor: team ${sim.s.over} won on turn ${sim.s.turn}"); assertTrue(sim.s.over != null)
        store.delete(back); assertTrue(store.all().isEmpty()); Data.forget(back.id)
        assertEquals(null, MapText.read("u_x", "not a map"))
    }
}
