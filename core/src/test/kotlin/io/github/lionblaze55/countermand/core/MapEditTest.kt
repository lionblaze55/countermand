package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.gfx.Terrain
import io.github.lionblaze55.countermand.core.sim.*
import java.nio.file.Files
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MapEditTest {
    private fun Terrain.all() =
        build((0 until blocks).toList()).toSortedMap().values.let { l ->
            fun join(p: List<FloatArray>): FloatArray {
                val out = FloatArray(p.sumOf { it.size })
                var o = 0
                for (a in p) {
                    a.copyInto(out, o)
                    o += a.size
                }
                return out
            }
            join(l.map { it.ground }) to join(l.map { it.scenery })
        }

    @Test
    fun everyBuiltInMapSurvivesBeingWrittenAsTextAndReadBack() {
        for (m in Data.BATTLE_MAPS.values) {
            val again = MapEdit.from(m).map("u_x")
            assertEquals(m.id, m.starts.map { it.toList() }, again.starts.map { it.toList() })
            assertEquals(
                m.id,
                m.nodes.map { it.toList() }.toSet(),
                again.nodes.map { it.toList() }.toSet(),
            )
            assertEquals("${m.id}: teleporters", m.tele, again.tele)
            for (k in m.t.indices) if (m.t[k] != Tile.PAD && again.t[k] != Tile.PAD)
                assertEquals("${m.id}: tile $k", m.t[k], again.t[k])
            assertTrue("${m.id} should be playable as it is", MapEdit.from(m).problems().isEmpty())
        }
    }

    @Test
    fun aBlankMapIsPlayableAndPaintingFollowsTheRules() {
        val e = MapEdit.blank("Test", "desert", 15, 11)
        assertTrue(e.problems().isEmpty())
        e.brush = 'H'
        e.stroke()
        for (i in 0 until 8) e.paint(4 + i, 1)
        assertEquals("no more than six bases", MapEdit.MAX_BASES, e.bases())
        assertTrue(e.undo())
        assertEquals(2, e.bases())
        e.brush = 'T'
        e.stroke()
        e.paint(5, 2)
        assertTrue("half a gate is a problem", e.problems().any { "gate" in it })
        e.paint(9, 8)
        assertTrue(e.problems().isEmpty())
        assertEquals(e.at(5, 2), e.at(9, 8))
        assertEquals(2, e.map().tele.size)
        e.brush = '.'
        e.stroke()
        e.paint(5, 2)
        assertEquals("painting over one end removes the other", 0, ('1'..'9').sumOf { e.count(it) })
        e.brush = '#'
        e.stroke()
        for (y in 0 until e.h) e.paint(7, y)
        assertTrue(
            "a wall right across cuts the bases off",
            e.problems().any { "cannot get" in it },
        )
        e.brush = '?'
        assertTrue(!e.paint(1, 1))
        // Mirror: the opposite tile is painted too, and the two bases of a blank map are each
        // other's opposites
        val m = MapEdit.blank("Fair", "ice", 21, 15)
        assertEquals(listOf(18, 7), m.opposite(2, 7).toList())
        assertEquals(listOf(10, 7), m.opposite(10, 7).toList())
        m.mirror = true
        m.brush = 't'
        m.stroke()
        assertTrue(m.paint(3, 2))
        val o = m.opposite(3, 2)
        assertEquals('t', m.at(o[0], o[1]))
        assertEquals(2, m.count('t'))
        assertEquals(
            "the opposite of the opposite is the tile itself",
            listOf(3, 2),
            m.opposite(o[0], o[1]).toList(),
        )
        for (y in 0 until m.h) for (x in 0 until m.w) {
            val q = m.opposite(x, y)
            if (q[0] in 0 until m.w && q[1] in 0 until m.h)
                assertEquals("$x,$y", listOf(x, y), m.opposite(q[0], q[1]).toList())
        }
    }

    @Test
    fun aSavedMapComesBackAndBotsCanPlayOnIt() {
        val dir = Files.createTempDirectory("maps").toFile()
        val store = MapStore(dir)
        val e = MapEdit.blank(store.freeName(), "ice", 15, 11)
        e.brush = 't'
        e.stroke()
        e.paint(7, 2)
        e.paint(7, 3)
        val saved = store.save(e)
        assertEquals("My map", saved.name)
        assertEquals("My map 2", store.freeName())
        val back = store.all().single()
        assertEquals(saved.id, back.id)
        assertEquals(Tile.TREES, back.t[2 * back.w + 7])
        Data.register(back)
        val sim = Sim.create(Cfg(back.id, 4, List(2) { PlayerCfg("P$it", "ai", it, it, it) }))
        val bot = Bot(Random(2))
        val mem = List(2) { BotMemory() }
        while (sim.s.over == null && sim.s.turn <= 60) {
            sim.begin(
                (0..1)
                    .filter { sim.s.players[it].alive }
                    .associateWith { bot.orders(sim, it, "normal", mem[it]) }
            )
            var n = 0
            while (n++ < sim.ticks && sim.s.over == null) sim.step()
            if (sim.s.over == null) sim.end()
        }
        println("bots on a map from the editor: team ${sim.s.over} won on turn ${sim.s.turn}")
        assertTrue(sim.s.over != null)
        store.delete(back)
        assertTrue(store.all().isEmpty())
        Data.forget(back.id)
        assertEquals(null, MapText.read("u_x", "not a map"))
    }

    @Test
    fun aTileCanBeGivenAnotherLandsLookAndTheMapKeepsItThroughAFile() {
        val e = MapEdit.blank("Mix", "jungle", 15, 11)
        e.brush = 'd'
        e.stroke()
        assertTrue(e.paint(5, 5))
        assertEquals('d', e.landAt(5, 5))
        e.brush = 'j'
        assertTrue("the map's own land paints a tile back", e.paint(5, 5))
        assertEquals('.', e.landAt(5, 5))
        e.brush = 'i'
        e.stroke()
        assertTrue(e.paint(6, 5))
        assertEquals(false, e.paint(6, 5))
        val m = e.map("u_t")
        assertEquals("ice", m.land(5 * 15 + 6))
        assertEquals("jungle", m.land(0))
        // the look is all that changes: the tiles, and so the rules, are the same map
        assertTrue(m.t.contentEquals(MapEdit.blank("Mix", "jungle", 15, 11).map("u_p").t))
        val back = MapText.read("u_b", MapText.text(m))!!
        assertEquals("ice", back.land(5 * 15 + 6))
        assertEquals("Mix", back.name)
        assertEquals("ice", MapEdit.from(back).map("u_c").land(5 * 15 + 6))
        // the ground is really drawn differently, and trees on a painted tile are that land's trees
        val plain = Terrain(MapEdit.blank("Mix", "jungle", 15, 11).map("u_p"), 1).all().first
        val mixed = Terrain(m, 1).all().first
        assertEquals(plain.size, mixed.size)
        assertTrue(
            "the painted land did not change the ground's colours",
            (0 until plain.size).any { plain[it] != mixed[it] },
        )
        // undo takes a painted land back like anything else
        assertTrue(e.undo())
        assertEquals('.', e.landAt(6, 5))
        // a station is all of one kind
        val s = MapEdit.blank("S", "station", 15, 11)
        s.brush = 'd'
        assertEquals(false, s.paint(5, 5))
        assertEquals(false, s.canMix)
        // a map with nothing painted is written exactly as before, so an older version of the game
        // reads it
        assertEquals(false, "lands" in MapEdit.blank("P", "jungle", 15, 11).text())
        // maps brought in from files: kept under their own name, or that name with a number;
        // anything that is not a map is turned away
        val dir = java.nio.file.Files.createTempDirectory("maps").toFile()
        val store = io.github.lionblaze55.countermand.core.game.MapStore(dir)
        assertEquals("Mix", store.add(MapText.text(m))!!.name)
        val two = store.add(MapText.text(m).replace("\n", "\r\n"))!!
        assertEquals("Mix 2", two.name)
        assertEquals("ice", two.land(5 * 15 + 6))
        assertEquals(null, store.add("hello"))
        assertEquals(2, store.all().size)
    }

    @Test
    fun aHugeMapIsReadAndLandscapedInReasonableTime() {
        val (n, w, h) = MapEdit.SIZES.last()
        assertEquals("Huge", n)
        val e = MapEdit.blank("Big", "jungle", w, h)
        e.mirror = true
        val r = Random(3)
        for (c in "#~tc") {
            e.brush = c
            e.stroke()
            repeat(160) { e.paint(4 + r.nextInt(w - 8), r.nextInt(h)) }
        }
        e.stroke()
        val m = MapText.read("u_big", e.text())!!
        assertEquals(w, m.w)
        for (q in 2 downTo 0) {
            val t = System.nanoTime()
            val g = Terrain(m, q).all()
            println(
                "landscape of $w x $h at quality $q: ${(System.nanoTime() - t) / 1_000_000} ms, ${g.first.size / 27} + ${g.second.size / 27} triangles"
            )
        }
        // painting one tile builds only the blocks round it again, and the rest are as they would
        // be on a new landscape
        val a = Terrain(m, 1)
        val before = a.build((0 until a.blocks).toList())
        for ((x, y, ch) in
            listOf(
                Triple(30, 20, '#'),
                Triple(0, 12, '~'),
                Triple(59, 40, '~'),
                Triple(25, 3, 't'),
            )) {
            e.mirror = false
            e.brush = if (e.at(x, y) == ch) '.' else ch
            e.paint(x, y)
            val b = Terrain(e.map("u_c"), 1)
            val t = System.nanoTime()
            val changed = b.changedFrom(a)!!
            val some = b.build(changed)
            println(
                "a stroke at $x,$y: ${changed.size} of ${b.blocks} blocks, ${(System.nanoTime() - t) / 1_000_000} ms"
            )
            assertTrue(changed.isNotEmpty() && changed.size <= 9)
            val now = b.build((0 until b.blocks).toList())
            for (i in 0 until b.blocks) {
                val want = now.getValue(i)
                val have = some[i] ?: before.getValue(i)
                assertTrue(
                    "block $i after painting $x,$y",
                    want.ground.contentEquals(have.ground) &&
                        want.scenery.contentEquals(have.scenery) &&
                        want.cast == have.cast,
                )
            }
            e.undo()
            e.stroke()
        }
        assertEquals(
            "the same map again: nothing to build",
            emptySet<Int>(),
            Terrain(m, 1).changedFrom(a),
        )
        assertEquals(null, Terrain(m, 0).changedFrom(a))
    }

    @Test
    fun settingsAreReadBackAsTheyWereWritten() {
        val f = java.io.File.createTempFile("options", ".json")
        f.writeText(
            """{"quality":0,"auto":false,"bars":true,"mini":true,"shake":false,"haptic":false,"left":true}"""
        )
        assertEquals(
            io.github.lionblaze55.countermand.core.game.Options(
                0,
                false,
                true,
                true,
                false,
                false,
                left = true,
            ),
            io.github.lionblaze55.countermand.core.game.Options.read(f),
        )
        f.writeText("""{"quality":9}""")
        assertEquals(
            io.github.lionblaze55.countermand.core.game.Options(2),
            io.github.lionblaze55.countermand.core.game.Options.read(f),
        )
        f.writeText("nonsense")
        assertEquals(null, io.github.lionblaze55.countermand.core.game.Options.read(f))
    }

    @Test
    fun lavaAndWaterCanBothBePaintedOnEveryKindOfMap() {
        for (theme in MapEdit.THEMES) {
            val e = MapEdit.blank("Hot", theme, 15, 11)
            val k = 5 * 15 + 5
            e.stroke()
            e.brush = MapEdit.LAVA
            assertTrue(theme, e.paint(5, 5))
            assertEquals("the same again changes nothing", false, e.paint(5, 5))
            e.paint(6, 5)
            e.brush = '~'
            assertTrue(theme, e.paint(6, 5))
            assertEquals(false, e.paint(6, 5))
            val m = MapText.read("u_h", MapText.text(e.map("u_h")))!!
            assertTrue("no lava on $theme", m.lava(k))
            assertEquals(false, m.lava(k + 1))
            // to the rules it is water
            assertEquals(Tile.WATER, m.t[k])
            assertEquals(Tile.WATER, m.t[k + 1])
            // and nothing of either is left when something else is put there
            e.brush = '.'
            e.paint(5, 5)
            e.paint(6, 5)
            assertEquals('.', e.landAt(5, 5))
            assertEquals('.', e.landAt(6, 5))
        }
    }
}
