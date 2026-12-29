package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Battles
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.Rules
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Battles kept in files: those from older versions go on as they were, and a file that was cut
 * short loses no more than the turn it was cut in.
 */
class BattlesTest {
    // as 3.2 and 3.3 wrote them: no word of what defends a station, and maps by their id or as text
    private fun head(map: String, v: Int, more: String = "") =
        """{"v":"$v","kind":"bots","me":"0","level":"normal","cfg":{"map":"$map","seed":29336,"rules":{"len":5.0,"start":500,"base":100,"node":100,"orb":1,"plan":0},"players":[{"n":"Ann","k":"human","t":0,"c":0,"s":0,"b":0.0},{"n":"Bot 1","k":"ai","t":1,"c":1,"s":1,"b":-0.15,"d":"normal"}]}$more}"""

    private val first = """{"b":{"0":{"b":[["factory",1,9]]},"1":{"b":[["factory",17,4]]}}}"""

    private fun cfg(b: Battles, id: String) =
        Wire.cfg(b.read(id)!!.first["cfg"]!!.jsonObject, b.list().first { it.id == id }.mapId)

    @Test
    fun oldBattlesKeepTheirMapsAndRules() {
        val dir = Files.createTempDirectory("battles").toFile()
        val e = MapEdit.blank("Mine", "ice", 21, 15).map("u_x")
        val text = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(MapText.text(e)))
        for (v in 2..3) {
            File(dir, "a$v.battle").writeText(head("fords", v) + "\n$first\n")
            File(dir, "b$v.battle").writeText(head("gulch", v) + "\n")
            File(dir, "c$v.battle").writeText(head("u_x", v, ",\"mt\":$text") + "\n")
        }
        val b = Battles(dir)
        assertEquals(6, b.list().size)
        assertTrue(b.list().none { it.old })
        for (v in 2..3) {
            val c = cfg(b, "a$v")
            assertEquals("old_fords", c.map)
            assertEquals("Twin Fords", b.list().first { it.id == "a$v" }.name)
            assertEquals(
                "the pad on the river bank is where it was",
                Tile.PAD,
                Data.map(c.map).t[5 * 20 + 7],
            )
            assertEquals(false, c.rules.guard)
            assertEquals("gulch", cfg(b, "b$v").map)
            assertTrue(Data.map(cfg(b, "c$v").map).old)
        }
        // written down again and read by another run it stays the same battle
        val (h, turns) = b.read("a3")!!
        b.start("again", h, turns)
        assertEquals("old_fords", Battles(dir).list().first { it.id == "again" }.mapId)
        // a battle of today is on the map of today
        File(dir, "n.battle")
            .writeText(
                head("fords", 4)
                    .replace(
                        "\"plan\":0",
                        "\"plan\":0,\"siege\":1,\"guard\":1,\"grow\":1,\"raze\":1,\"now\":1",
                    ) + "\n"
            )
        val n = Battles(dir)
        assertEquals("fords", cfg(n, "n").map)
        assertEquals(Rules(), cfg(n, "n").rules)
    }

    @Test
    fun aLineCutShortIsLeftOutAndTheBattleGoesOnFromThere() {
        val dir = Files.createTempDirectory("battles").toFile()
        val f = File(dir, "x.battle")
        f.writeText(head("gulch", 4) + "\n$first\n" + first.take(20))
        val b = Battles(dir)
        assertEquals(1, b.read("x")!!.second.size)
        b.add("x", buildJsonObject { put("b", Wire.bundle(mapOf(0 to Orders()))) })
        b.add("x", buildJsonObject { put("b", Wire.bundle(mapOf(0 to Orders()))) })
        assertEquals(
            "the turns played after it are all there",
            3,
            Battles(dir).read("x")!!.second.size,
        )
        // files that are no battles at all are passed over
        File(dir, "junk.battle").writeText("hello")
        File(dir, "empty.battle").writeText("")
        assertEquals(1, Battles(dir).list().size)
    }
}
