package io.github.lionblaze55.countermand.core.net

import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.*

/**
 * Orders and battle settings as JSON, for sending to the other players. Whatever comes in is cut
 * down to sane sizes; the rules check the rest.
 */
object Wire {
    private fun pt(p: IntArray) = JsonArray(listOf(JsonPrimitive(p[0]), JsonPrimitive(p[1])))

    private fun pt(e: JsonElement) =
        e.jsonArray.let { intArrayOf(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) }

    private fun unit(u: UnitOrder): JsonObject = buildJsonObject {
        u.p?.let { put("p", JsonArray(it.map(::pt))) }
        u.t?.let { put("t", it) }
        u.g?.let { put("g", pt(it)) }
        if (u.special) put("s", 1)
        u.strike?.let { put("k", pt(it)) }
        u.make?.let { put("m", it) }
        u.first?.let { put("f", unit(it)) }
    }

    private fun unit(u: JsonObject, new: Boolean = false): UnitOrder =
        UnitOrder(
            (u["p"] as? JsonArray)?.take(24)?.map(::pt),
            (u["t"] as? JsonPrimitive)?.int,
            u["g"]?.let(::pt),
            u["s"] != null,
            u["k"]?.let(::pt),
            (u["m"] as? JsonPrimitive)?.content,
            if (new) null else (u["f"] as? JsonObject)?.let { unit(it, true) },
        )

    fun orders(o: Orders): JsonObject = buildJsonObject {
        if (o.ups.isNotEmpty())
            put(
                "u",
                JsonArray(
                    o.ups.map {
                        JsonArray(listOf(JsonPrimitive(it.first), JsonPrimitive(it.second)))
                    }
                ),
            )
        if (o.builds.isNotEmpty())
            put(
                "b",
                JsonArray(
                    o.builds.map {
                        JsonArray(
                            listOf(
                                JsonPrimitive(it.first),
                                JsonPrimitive(it.second),
                                JsonPrimitive(it.third),
                            )
                        )
                    }
                ),
            )
        if (o.units.isNotEmpty())
            put("n", buildJsonObject { for ((id, u) in o.units) put(id.toString(), unit(u)) })
        if (o.quit) put("q", 1)
        if (o.pads.isNotEmpty())
            put("a", JsonArray(o.pads.map { pt(intArrayOf(it.first, it.second)) }))
    }

    fun orders(j: JsonObject): Orders =
        Orders(
            (j["u"] as? JsonArray)?.take(40)?.map {
                it.jsonArray[0].jsonPrimitive.int to it.jsonArray[1].jsonPrimitive.content
            } ?: emptyList(),
            (j["b"] as? JsonArray)?.take(40)?.map {
                Triple(
                    it.jsonArray[0].jsonPrimitive.content,
                    it.jsonArray[1].jsonPrimitive.int,
                    it.jsonArray[2].jsonPrimitive.int,
                )
            } ?: emptyList(),
            (j["n"] as? JsonObject)?.entries?.take(200)?.associate { (id, v) ->
                id.toInt() to unit(v.jsonObject)
            } ?: emptyMap(),
            j["q"] != null,
            (j["a"] as? JsonArray)?.take(20)?.map { pt(it).let { p -> p[0] to p[1] } }
                ?: emptyList(),
        )

    /** One turn: every side's orders, by seat. */
    fun bundle(b: Map<Int, Orders>): JsonObject =
        JsonObject(b.entries.associate { (i, o) -> i.toString() to orders(o) })

    fun bundle(j: JsonObject): Map<Int, Orders> =
        j.entries.associate { (i, o) -> i.toInt() to orders(o.jsonObject) }

    fun rules(r: Rules): JsonObject = buildJsonObject {
        put("len", r.len)
        put("start", r.start)
        put("base", r.base)
        put("node", r.node)
        put("orb", if (r.orbital) 1 else 0)
        put("plan", r.plan)
        if (r.siege) put("siege", 1)
        if (r.guard) put("guard", 1)
        if (r.grow) put("grow", 1)
        if (r.raze) put("raze", 1)
        if (r.modern) put("now", 1)
    }

    fun rules(j: JsonObject) =
        Rules(
            j["len"]!!.jsonPrimitive.double.coerceIn(2.0, 20.0),
            j["start"]!!.jsonPrimitive.int.coerceIn(0, 9999),
            j["base"]!!.jsonPrimitive.int.coerceIn(0, 999),
            j["node"]!!.jsonPrimitive.int.coerceIn(0, 999),
            j["orb"]!!.jsonPrimitive.int != 0,
            ((j["plan"] as? JsonPrimitive)?.int ?: 0).coerceIn(0, 600),
            j["siege"] != null,
            j["guard"] != null,
            j["grow"] != null,
            j["raze"] != null,
            j["now"] != null,
        )

    fun cfg(c: Cfg): JsonObject = buildJsonObject {
        put("map", c.map)
        put("seed", c.seed)
        put("rules", rules(c.rules))
        put(
            "players",
            JsonArray(
                c.players.map { p ->
                    buildJsonObject {
                        put("n", p.name)
                        put("k", p.kind)
                        put("t", p.team)
                        put("c", p.color)
                        put("s", p.seat)
                        put("b", p.bonus)
                        p.diff?.let { put("d", it) }
                    }
                }
            ),
        )
    }

    fun cfg(j: JsonObject, map: String = j["map"]!!.jsonPrimitive.content) =
        Cfg(
            map,
            j["seed"]!!.jsonPrimitive.long,
            null,
            false,
            j["players"]!!.jsonArray.take(6).map { e ->
                val p = e.jsonObject
                PlayerCfg(
                    p["n"]!!.jsonPrimitive.content.take(24),
                    p["k"]!!.jsonPrimitive.content,
                    p["t"]!!.jsonPrimitive.int,
                    p["c"]!!.jsonPrimitive.int,
                    p["s"]!!.jsonPrimitive.int,
                    p["b"]!!.jsonPrimitive.double,
                    (p["d"] as? JsonPrimitive)?.content,
                )
            },
            rules(j["rules"]!!.jsonObject),
        )
}
