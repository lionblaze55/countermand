package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Replays whole matches that were recorded from the rules as they were when version 3.2 came out
 * (the files in src/test/resources/golden) and checks that the rules still reach the same state
 * after every single turn. If this fails, a battle saved by an older version would no longer play
 * back the same: put the change behind a switch that old battles leave off, the way [Rules.guard]
 * is.
 */
class GoldenTest {
    private fun pair(e: JsonElement) =
        e.jsonArray.let { intArrayOf(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) }

    private fun orders(o: JsonObject) =
        Orders(
            ups =
                o["ups"]?.jsonArray?.map {
                    it.jsonArray[0].jsonPrimitive.int to it.jsonArray[1].jsonPrimitive.content
                } ?: emptyList(),
            builds =
                o["builds"]?.jsonArray?.map {
                    Triple(
                        it.jsonArray[0].jsonPrimitive.content,
                        it.jsonArray[1].jsonPrimitive.int,
                        it.jsonArray[2].jsonPrimitive.int,
                    )
                } ?: emptyList(),
            units =
                o["units"]?.jsonObject?.entries?.associate { (id, v) ->
                    val u = v.jsonObject
                    val sp = u["sp"]
                    id.toInt() to
                        UnitOrder(
                            u["p"]?.jsonArray?.map(::pair),
                            u["t"]?.jsonPrimitive?.int,
                            u["g"]?.let(::pair),
                            special = sp is JsonPrimitive && sp.int != 0,
                            strike = (sp as? JsonArray)?.let(::pair),
                            make = u["make"]?.jsonPrimitive?.content,
                        )
                } ?: emptyMap(),
            quit = o["quit"] != null,
        )

    private fun replay(name: String) {
        val g =
            Json.parseToJsonElement(javaClass.getResource("/golden/$name.json")!!.readText())
                .jsonObject
        val c = g["cfg"]!!.jsonObject
        val cfg =
            Cfg(
                io.github.lionblaze55.countermand.core.data.Data.oldId(
                    c["map"]!!.jsonPrimitive.content
                ),
                c["seed"]!!.jsonPrimitive.long,
                c["len"]?.jsonPrimitive?.doubleOrNull,
                false,
                c["players"]!!.jsonArray.map {
                    it.jsonObject.let { p ->
                        PlayerCfg(
                            p["name"]!!.jsonPrimitive.content,
                            "ai",
                            p["team"]!!.jsonPrimitive.int,
                            p["color"]!!.jsonPrimitive.int,
                            p["seat"]!!.jsonPrimitive.int,
                            p["bonus"]!!.jsonPrimitive.double,
                        )
                    }
                },
                Rules(siege = false, guard = false, grow = false, raze = false, modern = false),
            )
        val sim = Sim.create(cfg)
        g["turns"]!!.jsonArray.forEachIndexed { i, turn ->
            val tn = turn.jsonObject
            sim.begin(
                tn["b"]!!.jsonObject.entries.associate { (pid, o) ->
                    pid.toInt() to orders(o.jsonObject)
                }
            )
            var n = 0
            while (n++ < sim.ticks && sim.s.over == null) sim.step()
            if (sim.s.over == null) sim.end()
            val mine =
                sim.s.ents.map {
                    "${it.id} ${it.t} ${it.x} ${it.y} ${Hex.round(it.hp * 100)} ${Hex.round(it.sh * 100)}"
                }
            val theirs = tn["ents"]!!.jsonArray.map { it.jsonPrimitive.content }
            assertEquals(
                "$name turn ${i + 1}: units",
                theirs.joinToString("\n"),
                mine.joinToString("\n"),
            )
            assertEquals(
                "$name turn ${i + 1}: energy",
                tn["energy"]!!.jsonArray.map { it.jsonPrimitive.int },
                sim.s.players.map { it.energy },
            )
            assertEquals("$name turn ${i + 1}: checksum", tn["h"]!!.jsonPrimitive.long, sim.hash())
        }
        assertEquals("$name: winner", g["over"]!!.jsonPrimitive.intOrNull, sim.s.over)
        println("$name: ${g["turns"]!!.jsonArray.size} turns match the recording")
    }

    @Test fun duel() = replay("duel")

    @Test fun teleporters() = replay("teleport")

    @Test fun teams() = replay("teams")

    @Test fun sixPlayers() = replay("six")

    @Test fun shortTurnsOnLava() = replay("lava")
}
