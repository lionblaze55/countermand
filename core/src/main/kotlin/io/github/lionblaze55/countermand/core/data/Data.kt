package io.github.lionblaze55.countermand.core.data

import kotlinx.serialization.json.*

/** Tile codes of a map. */
object Tile { const val OPEN = 0; const val ROCK = 1; const val WATER = 2; const val TREES = 3; const val COVER = 4; const val PAD = 5; const val TELE = 6; const val OUT = 9 }

/** A weapon. [hi]/[lo]: can hit high flyers / everything else. [ind]: fires over cliffs. [area]: tiles around the target hit too. */
class Weapon(var kind: String, var dmg: Double, var range: Int, var min: Int, var cd: Double, var n: Int, var area: Int, var cone: Double, var hi: Boolean, var lo: Boolean, var ind: Boolean) {
    fun copy() = Weapon(kind, dmg, range, min, cd, n, area, cone, hi, lo, ind)
}

/** One kind of unit or structure. [cls]: s = structure, g = walks, a = flies. Speed is in tiles per 5 seconds. */
class UnitType(val id: String, val name: String, val cls: String, val cost: Int, val hp: Double, val armor: Double, val sight: Int, val speed: Double,
               val shield: Double, val heal: Double, val healR: Int, val low: Boolean, val arm: Boolean, val still: Boolean, val w: Weapon?, val desc: String)

/** An upgrade. Numbers in [fx] add up, except dmg and cd which multiply; f sets a flag the rules check. */
class Upgrade(val id: String, val name: String, val cost: Int, val desc: String, val fx: Map<String, Double>, val flag: String?, val req: String?, val ex: String?)
class Special(val id: String, val name: String, val cd: Int, val need: String?, val aim: Boolean, val desc: String)
class Orbital(val cost: Int, val range: Int, val radius: Int, val dmg: Double, val at: Double)

/** A map, ready to play on. [zone]: for every pad, the base ("hq") or station ("node") it belongs to. */
class GameMap(val id: String, val name: String, val theme: String, val w: Int, val h: Int, val t: IntArray,
              val starts: List<IntArray>, val nodes: List<IntArray>, val zone: Map<Int, Pair<String, Int>>, val tele: Map<Int, Int>,
              /** For maps with more than one kind of land: for each tile, 0 for the map's own or a place in [MapText.LANDS] counted from 1. Only looks differ; the rules never read it. */
              val biome: IntArray? = null) {
    /** The kind of land tile [k] looks like. */
    fun land(k: Int): String = biome?.getOrNull(k)?.takeIf { it > 0 }?.let { MapText.LANDS.getOrNull(it - 1) } ?: theme
}

/**
 * Every balance number and built-in map. They are read from data.json, which is exported from the
 * reference rules (reference/web/tests/golden.mjs), so both sides always play by the same numbers.
 */
object Data {
    private val root: JsonObject = Json.parseToJsonElement(Data::class.java.getResource("/countermand/data.json")!!.readText()).jsonObject
    private fun num(k: String) = root[k]!!.jsonPrimitive.double
    private fun JsonObject.d(k: String, def: Double = 0.0) = (this[k] as? JsonPrimitive)?.doubleOrNull ?: def
    private fun JsonObject.i(k: String, def: Int = 0) = d(k, def.toDouble()).toInt()
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun pair(e: JsonElement) = e.jsonArray.let { intArrayOf(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) }

    val TPS = num("TPS").toInt()
    val ACTION = num("ACTION")
    val START_ENERGY = num("START_ENERGY").toInt()
    val BASE_INCOME = num("BASE_INCOME").toInt()
    val NODE_INCOME = num("NODE_INCOME").toInt()
    val CAPTURE_TICKS = num("CAPTURE_TICKS").toInt()
    val DODGE = num("DODGE")
    val BURN = num("BURN")
    val SIEGE_TURN = num("SIEGE_TURN").toInt()
    val VERSION = num("VERSION").toInt()
    val VEHICLES: List<String> = root["VEHICLES"]!!.jsonArray.map { it.jsonPrimitive.content }
    val STRUCTURES: List<String> = root["STRUCTURES"]!!.jsonArray.map { it.jsonPrimitive.content }
    val VEHICLE_NEEDS: Map<String, String> = root["VEHICLE_NEEDS"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
    val ORBITAL = root["ORBITAL"]!!.jsonObject.let { Orbital(it.i("cost"), it.i("range"), it.i("radius"), it.d("dmg"), it.d("at")) }

    val T: Map<String, UnitType> = root["T"]!!.jsonObject.mapValues { (id, v) ->
        val o = v.jsonObject
        val w = (o["w"] as? JsonObject)?.let { Weapon(it.s("kind")!!, it.d("dmg"), it.i("range"), it.i("min"), it.d("cd"), it.i("n"), it.i("area"), it.d("cone"), it.i("hi") != 0, it.i("lo") != 0, it.i("ind") != 0) }
        UnitType(id, o.s("name")!!, o.s("cls")!!, o.i("cost"), o.d("hp"), o.d("armor"), o.i("sight"), o.d("speed"), o.d("shield"), o.d("heal"), o.i("healR"), o.i("low") != 0, o.i("arm") != 0, o.i("still") != 0, w, o.s("desc") ?: "")
    }
    val UP: Map<String, List<Upgrade>> = root["UP"]!!.jsonObject.mapValues { (_, l) ->
        l.jsonArray.map { e ->
            val o = e.jsonObject; val fx = o["fx"]!!.jsonObject
            Upgrade(o.s("id")!!, o.s("name")!!, o.i("cost"), o.s("desc")!!, fx.filterValues { it is JsonPrimitive && !it.isString }.mapValues { it.value.jsonPrimitive.double }, fx.s("f"), o.s("req"), o.s("ex"))
        }
    }
    val SPECIALS: Map<String, Special> = root["SPECIALS"]!!.jsonObject.mapValues { (_, v) -> v.jsonObject.let { Special(it.s("id")!!, it.s("name")!!, it.i("cd"), it.s("need"), it.i("aim") != 0, it.s("desc")!!) } }
    /** The maps for ordinary battles. */
    val BATTLE_MAPS: Map<String, GameMap> = root["maps"]!!.jsonObject.mapValues { (id, v) ->
        val o = v.jsonObject
        GameMap(id, o.s("name")!!, o.s("theme")!!, o.i("w"), o.i("h"), o["t"]!!.jsonArray.map { it.jsonPrimitive.int }.toIntArray(), o["starts"]!!.jsonArray.map(::pair), o["nodes"]!!.jsonArray.map(::pair),
            o["zone"]!!.jsonObject.entries.associate { (k, z) -> k.toInt() to (z.jsonArray[0].jsonPrimitive.content to z.jsonArray[1].jsonPrimitive.int) },
            o["tele"]!!.jsonObject.entries.associate { (k, z) -> k.toInt() to z.jsonPrimitive.int })
    }
    /** Every map there is: the ones for ordinary battles and the campaign's own. */
    val MAPS: Map<String, GameMap> = BATTLE_MAPS + MapText.CAMPAIGN.associateBy { it.id }
    /** Maps made in the editor, or sent by the host of a multiplayer battle. Their ids start with "u_". */
    private val own = java.util.concurrent.ConcurrentHashMap<String, GameMap>()
    fun register(m: GameMap) { own[m.id] = m }
    fun forget(id: String) { own.remove(id) }
    /** The player's own maps that are ready to play on, by name. The map being edited ("u_edit") is not one of them. */
    fun ownMaps(): List<GameMap> = own.values.filter { it.id != "u_edit" && !it.id.startsWith("u_net") }.sortedBy { it.name.lowercase() }
    /** Any map by its id. */
    fun map(id: String): GameMap = MAPS[id] ?: own.getValue(id)
    /** Player colours as 0xRRGGBB. */
    val COLORS: List<Int> = root["COLORS"]!!.jsonArray.map { it.jsonObject["hex"]!!.jsonPrimitive.int }
    fun up(type: String, id: String): Upgrade? = UP[type]?.firstOrNull { it.id == id }
}
