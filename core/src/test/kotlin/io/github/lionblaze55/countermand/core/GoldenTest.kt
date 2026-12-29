package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import java.io.File
import kotlin.random.Random
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * Plays recorded matches again (src/test/resources/golden) and checks that the rules still reach
 * the same state after every turn. When they don't, two versions of the game would work the same
 * battle out differently, so [Net.RULES] has to go up. Then record the matches again:
 *
 *     GOLDEN=record ./gradlew :core:test --tests '*GoldenTest*'
 */
class GoldenTest {
    private val dir = File("src/test/resources/golden")
    private val recording = System.getenv("GOLDEN") == "record"

    /** A match between bots. The bots may change: what is kept is the orders they gave. */
    private fun record(name: String, map: String, teams: List<Int>, rules: Rules, turns: Int) {
        val level = "hard"
        val players = teams.mapIndexed { i, t -> PlayerCfg("P$i", "ai", t, i, i, 0.0, level) }
        val sim = Sim.create(Cfg(map, 7L + map.length, players, rules))
        val bot = Bot(Random(5))
        val memory = players.map { BotMemory() }
        val lines =
            arrayListOf(
                buildJsonObject {
                    put("v", Net.RULES)
                    put("cfg", Wire.cfg(sim.s.cfg))
                }
            )
        while (sim.s.over == null && sim.s.turn <= turns) {
            val orders = players.indices.associateWith { bot.orders(sim, it, level, memory[it]) }
            turn(sim, orders)
            lines += buildJsonObject {
                put("b", Wire.bundle(orders))
                put("h", sim.hash())
            }
        }
        dir.mkdirs()
        File(dir, "$name.battle").writeText(lines.joinToString("\n", postfix = "\n"))
    }

    private fun turn(sim: Sim, orders: Map<Int, Orders>) {
        sim.begin(orders)
        var n = 0
        while (n++ < sim.ticks && sim.s.over == null) sim.step()
        if (sim.s.over == null) sim.end()
    }

    private fun check(
        name: String,
        map: String,
        teams: List<Int>,
        rules: Rules = Rules(),
        turns: Int = 25,
    ) {
        if (recording) record(name, map, teams, rules, turns)
        val lines =
            File(dir, "$name.battle").readLines().map { Json.parseToJsonElement(it).jsonObject }
        assertEquals(
            "recorded by other rules: record it again",
            Net.RULES,
            lines[0]["v"]!!.jsonPrimitive.int,
        )
        val sim = Sim.create(Wire.cfg(lines[0]["cfg"]!!.jsonObject))
        for ((i, l) in lines.drop(1).withIndex()) {
            turn(sim, Wire.bundle(l["b"]!!.jsonObject))
            if (sim.hash() != l["h"]!!.jsonPrimitive.long)
                fail("$name plays out differently from turn ${i + 1} on: raise Net.RULES")
        }
    }

    @Test fun duel() = check("duel", "fords", listOf(0, 1), turns = 40)

    @Test fun teleporters() = check("teleport", "isles", listOf(0, 1))

    @Test fun teams() = check("teams", "keep", listOf(0, 1, 0, 1))

    @Test fun sixPlayers() = check("six", "crown", List(6) { it }, turns = 15)

    @Test
    fun shortTurnsOnLava() =
        check("lava", "slag", List(4) { it }, Rules(len = 3.0, start = 1500, orbital = false))

    @Test fun scenario() = check("scenario", "s_causeway", listOf(0, 1, 0, 1))
}
