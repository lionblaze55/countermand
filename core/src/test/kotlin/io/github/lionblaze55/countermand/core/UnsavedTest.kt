package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.game.Unsaved
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nothing made in the editors is lost by accident: not by closing the game, and not by a name. */
class UnsavedTest {
    private fun dir() = Files.createTempDirectory("maps").toFile()

    private fun draw(e: MapEdit, brush: Char, x: Int, y: Int) {
        e.brush = brush
        e.stroke()
        e.paint(x, y)
    }

    @Test
    fun aMapSavedUnderATakenNameGetsANumber() {
        val store = MapStore(dir())
        val a = MapEdit.blank("Map 1", "ice", 21, 15)
        store.save(a)
        // the same file name, though not the same name
        val b = MapEdit.blank("map-1", "desert", 21, 15)
        assertEquals("map-1 2", store.save(b).name)
        assertEquals(listOf("desert", "ice"), store.all().map { it.theme }.sorted())
        // saved again, or opened and saved, each goes where it was
        store.save(a)
        store.save(b)
        val m = store.all().first { it.theme == "ice" }
        store.save(MapEdit.from(m).also { it.file = store.fileOf(m) })
        assertEquals(2, store.all().size)
        // names of nothing but signs do not share a file either
        store.save(MapEdit.blank("!!", "lava", 21, 15))
        store.save(MapEdit.blank("??", "station", 21, 15))
        assertEquals(4, store.all().size)
    }

    @Test
    fun workThatWasNotSavedIsThereNextTime() {
        val at = dir()
        val e = MapEdit.blank("Half done", "jungle", 21, 15)
        Unsaved(at).keep(e)
        assertEquals("nothing was changed", null, Unsaved(at).left())
        draw(e, 'T', 5, 5) // one end of a gate, which could not be saved as a map
        draw(e, '#', 9, 9)
        assertTrue(e.problems().isNotEmpty())
        e.file = "half-done.map"
        Unsaved(at).keep(e)
        val back = Unsaved(at).left() as MapEdit
        assertEquals("Half done", back.name)
        assertEquals("half-done.map", back.file)
        assertEquals('#', back.at(9, 9))
        assertEquals('.', back.at(5, 5))
        assertTrue(back.changed)
        // what another day left stays until it is asked for; what was made today goes when it is
        // saved
        val today = Unsaved(at)
        today.done()
        assertTrue(today.left() != null)
        today.keep(back)
        today.done()
        assertEquals(null, today.left())
    }

    @Test
    fun aScenarioIsKeptWithTheLandAsItIsBeingChanged() {
        val at = dir()
        val s = SceneEdit(Data.map("fords"), "Mine")
        s.unit = "tank"
        val land = MapEdit.from(s.land, s.name, s)
        val k = (0 until land.w * land.h).first { land.at(it % land.w, it / land.w) == 't' }
        draw(land, '#', k % land.w, k / land.w)
        Unsaved(at).keep(land)
        val back = Unsaved(at).left() as SceneEdit
        assertEquals('#', MapEdit.from(back.land).at(k % land.w, k / land.w))
        assertEquals("the one being edited is as it was", false, s.changed)
    }
}
