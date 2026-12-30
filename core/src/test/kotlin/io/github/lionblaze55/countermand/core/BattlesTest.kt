package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.game.Battles
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.Rules
import java.io.File
import java.nio.file.Files
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Battles kept in files: those from other rules are cleared, and a file that was cut short loses no
 * more than the turn it was cut in.
 */
class BattlesTest {
    private fun head(map: String, v: Int = Net.RULES, more: String = "") =
        """{"v":"$v","kind":"bots","me":"0","level":"normal","cfg":{"map":"$map","seed":29336,"rules":{"len":5.0,"start":500,"base":100,"node":100,"orb":1,"plan":0,"siege":1,"grow":1,"raze":1},"players":[{"n":"Ann","k":"human","t":0,"c":0,"s":0,"b":0.0},{"n":"Bot 1","k":"ai","t":1,"c":1,"s":1,"b":-0.15,"d":"normal"}]}$more}"""

    private val first = """{"b":{"0":{"b":[["factory",1,9]]},"1":{"b":[["factory",17,4]]}}}"""

    private fun cfg(b: Battles, id: String) =
        Wire.cfg(b.read(id)!!.first["cfg"]!!.jsonObject, b.list().first { it.id == id }.mapId)

    @Test
    fun battlesFromOtherRulesAreCleared() {
        val dir = Files.createTempDirectory("battles").toFile()
        val e = MapEdit.blank("Mine", "ice", 21, 15).map("u_x")
        val text = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(MapText.text(e)))
        File(dir, "old.battle").writeText(head("fords", Net.RULES - 1) + "\n$first\n")
        File(dir, "now.battle").writeText(head("fords") + "\n$first\n")
        File(dir, "own.battle").writeText(head("u_x", more = ",\"mt\":$text") + "\n")
        val b = Battles(dir)
        assertEquals(setOf("now", "own"), b.list().map { it.id }.toSet())
        assertFalse(File(dir, "old.battle").exists())
        assertEquals("the player is told that one had to go", 1, b.expired)
        assertEquals("once", 0, Battles(dir).expired)
        assertEquals("fords", cfg(b, "now").map)
        assertEquals(Rules(), cfg(b, "now").rules)
        assertEquals("a map somebody made comes with it", "Mine", Data.map(cfg(b, "own").map).name)
    }

    @Test
    fun aPlanIsKeptUntilItsTurnIsPlayed() {
        val dir = Files.createTempDirectory("battles").toFile()
        File(dir, "x.battle").writeText(head("gulch") + "\n")
        val plan = Wire.orders(Orders(builds = listOf(Triple("laser", 1, 9))))
        Battles(dir).plan("x", plan)
        val b = Battles(dir)
        assertEquals(plan, b.plan("x"))
        b.add("x", buildJsonObject { put("b", Wire.bundle(mapOf(0 to Orders()))) })
        assertEquals(null, Battles(dir).plan("x"))
        b.plan("x", plan)
        b.drop("x")
        assertEquals("nothing is left of a battle that is gone", 0, dir.list()!!.size)
    }

    @Test
    fun aLineCutShortIsLeftOutAndTheBattleGoesOnFromThere() {
        val dir = Files.createTempDirectory("battles").toFile()
        val f = File(dir, "x.battle")
        f.writeText(head("gulch") + "\n$first\n" + first.take(20))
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
