package io.github.lionblaze55.countermand.core.data

import kotlinx.serialization.json.*

/** Tile codes of a map. */
object Tile {
    const val OPEN = 0
    const val ROCK = 1
    const val WATER = 2
    const val TREES = 3
    const val COVER = 4
    const val PAD = 5
    const val TELE = 6
    const val OUT = 9
}

/**
 * A weapon. [hi]/[lo]: can hit high flyers / everything else. [ind]: fires over cliffs. [area]:
 * tiles around the target hit too.
 */
class Weapon(
    var kind: String,
    var dmg: Double,
    var range: Int,
    var min: Int,
    var cd: Double,
    var n: Int,
    var area: Int,
    var cone: Double,
    var hi: Boolean,
    var lo: Boolean,
    var ind: Boolean,
) {
    fun copy() = Weapon(kind, dmg, range, min, cd, n, area, cone, hi, lo, ind)
}

/**
 * One kind of unit or structure. [cls]: s = structure, g = walks, a = flies. Speed is in tiles per
 * 5 seconds.
 */
class UnitType(
    val id: String,
    val name: String,
    val cls: String,
    val cost: Int,
    val hp: Double,
    val armor: Double,
    val sight: Int,
    val speed: Double,
    val shield: Double,
    val heal: Double,
    /** How far it repairs, or shields. */
    val healR: Int,
    /** The shield it gives the buildings around it at the end of every turn. */
    val ward: Double,
    /** The energy it makes each turn. It only goes on the pads of a base then. */
    val make: Int,
    val low: Boolean,
    val arm: Boolean,
    val still: Boolean,
    val w: Weapon?,
    val desc: String,
)

/**
 * An upgrade. Numbers in [fx] add up, except dmg and cd which multiply; f sets a flag the rules
 * check.
 */
data class Upgrade(
    val id: String,
    val name: String,
    val cost: Int,
    val desc: String,
    val fx: Map<String, Double>,
    val flag: String?,
    val req: String?,
    val ex: String?,
)

class Special(
    val id: String,
    val name: String,
    val cd: Int,
    val need: String?,
    val aim: Boolean,
    val desc: String,
)

class Orbital(val cost: Int, val range: Int, val radius: Int, val dmg: Double, val at: Double)

/** A unit that is on a map from the start, for the side whose base has number [side]. */
data class Placed(val kind: String, val side: Int, val x: Int, val y: Int)

/**
 * Who a side of a map is meant for: a player or a [bot], and the number of its team: sides with the
 * same number fight together. Teams are numbered from 0 in the order of their first sides.
 * [energy]: what it starts with, or -1 for what the rules say.
 */
data class Side(val team: Int, val bot: Boolean, val energy: Int = -1)

/**
 * A map, ready to play on. [zone]: for every pad, the base ("hq") or station ("node") it belongs
 * to.
 */
class GameMap(
    val id: String,
    val name: String,
    val theme: String,
    val w: Int,
    val h: Int,
    val t: IntArray,
    val starts: List<IntArray>,
    val nodes: List<IntArray>,
    val zone: Map<Int, Pair<String, Int>>,
    val tele: Map<Int, Int>,
    /**
     * For maps with more than one kind of land: for each tile, 0 for the map's own or a place in
     * [MapText.LANDS] counted from 1. Only looks differ; the rules never read it.
     */
    val biome: IntArray? = null,
    /** Its pads are given out the old way: see [MapText.parse]. */
    val old: Boolean = false,
    /** Units that stand on it when a battle begins, besides every side's headquarters. */
    val units: List<Placed> = emptyList(),
    /**
     * Who each side is meant for, on a map made for certain teams or with sides for bots. Empty on
     * any other. The host can change it.
     */
    val sides: List<Side> = emptyList(),
    /** What is to be done on it, if it is a scenario and not only a map. */
    val plot: Plot? = null,
) {
    /** The same map with something about it changed. */
    fun with(
        id: String = this.id,
        name: String = this.name,
        t: IntArray = this.t,
        zone: Map<Int, Pair<String, Int>> = this.zone,
        units: List<Placed> = this.units,
        sides: List<Side> = this.sides,
        plot: Plot? = this.plot,
    ) = GameMap(id, name, theme, w, h, t, starts, nodes, zone, tele, biome, old, units, sides, plot)

    /** The same map with more pads on it, each belonging to the base or station it comes with. */
    fun withPads(more: Map<Int, Pair<String, Int>>) =
        with(t = t.copyOf().also { for (k in more.keys) it[k] = Tile.PAD }, zone = zone + more)

    /** The kind of land tile [k] looks like. */
    fun land(k: Int): String =
        biome?.getOrNull(k)?.takeIf { it > 0 }?.let { MapText.LANDS.getOrNull(it - 1) } ?: theme
}

/**
 * Every balance number and built-in map. They are read from data.json
 * (src/main/resources/countermand), which is where to change a number. Everyone in a battle has to
 * play by the same numbers: see [Net.RULES].
 */
object Data {
    private val root: JsonObject =
        Json.parseToJsonElement(Data::class.java.getResource("/countermand/data.json")!!.readText())
            .jsonObject

    private fun num(k: String) = root[k]!!.jsonPrimitive.double

    private fun JsonObject.d(k: String, def: Double = 0.0) =
        (this[k] as? JsonPrimitive)?.doubleOrNull ?: def

    private fun JsonObject.i(k: String, def: Int = 0) = d(k, def.toDouble()).toInt()

    private fun JsonObject.s(k: String) =
        (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun pair(e: JsonElement) =
        e.jsonArray.let { intArrayOf(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) }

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
    val VEHICLE_NEEDS: Map<String, String> =
        root["VEHICLE_NEEDS"]!!.jsonObject.mapValues { it.value.jsonPrimitive.content }
    /** How many turns it takes to repair any structure from nothing, power stations included. */
    val REPAIR_TURNS = num("REPAIR_TURNS")
    /**
     * What each further pad of a base or station costs, and so how many there can be; how far from
     * it they can be; and how far they have to stay from every other base and station, so that
     * nobody can build right up to one that is not theirs.
     */
    val PAD_COSTS: List<Int> = root["PAD_COSTS"]!!.jsonArray.map { it.jsonPrimitive.int }
    val PAD_REACH = num("PAD_REACH").toInt()
    val PAD_AWAY = num("PAD_AWAY").toInt()
    val ORBITAL =
        root["ORBITAL"]!!.jsonObject.let {
            Orbital(it.i("cost"), it.i("range"), it.i("radius"), it.d("dmg"), it.d("at"))
        }

    /** What an orbital strike and the A.R.M. Fabricator cost before [Rules.modern]. */
    val BEFORE_ORBITAL = root["BEFORE"]!!.jsonObject.i("orbital")
    val BEFORE_FABRICATOR = root["BEFORE"]!!.jsonObject.i("fabricator")
    /** How many stations make all they can; further ones make half. */
    val NODES_FULL = num("NODES_FULL").toInt()
    /** What came with [Rules.modern], and the upgrades that went with it. */
    val SINCE = setOf("reactor", "aegis", "droid")
    val GONE = setOf("factory" to "react", "hq" to "react", "drone" to "mend")

    val T: Map<String, UnitType> =
        root["T"]!!.jsonObject.mapValues { (id, v) -> unit(id, v.jsonObject) }
    /** The units whose numbers were others before [Rules.modern], as they were. */
    val BEFORE: Map<String, UnitType> =
        root["BEFORE"]!!.jsonObject["T"]!!.jsonObject.mapValues { (id, v) ->
            unit(id, JsonObject(root["T"]!!.jsonObject[id]!!.jsonObject + v.jsonObject))
        }

    private fun unit(id: String, o: JsonObject): UnitType {
        val w =
            (o["w"] as? JsonObject)?.let {
                Weapon(
                    it.s("kind")!!,
                    it.d("dmg"),
                    it.i("range"),
                    it.i("min"),
                    it.d("cd"),
                    it.i("n"),
                    it.i("area"),
                    it.d("cone"),
                    it.i("hi") != 0,
                    it.i("lo") != 0,
                    it.i("ind") != 0,
                )
            }
        return UnitType(
            id,
            o.s("name")!!,
            o.s("cls")!!,
            o.i("cost"),
            o.d("hp"),
            o.d("armor"),
            o.i("sight"),
            o.d("speed"),
            o.d("shield"),
            o.d("heal"),
            o.i("healR"),
            o.d("ward"),
            o.i("make"),
            o.i("low") != 0,
            o.i("arm") != 0,
            o.i("still") != 0,
            w,
            o.s("desc") ?: "",
        )
    }

    val UP: Map<String, List<Upgrade>> =
        root["UP"]!!.jsonObject.mapValues { (_, l) ->
            l.jsonArray.map { e ->
                val o = e.jsonObject
                val fx = o["fx"]!!.jsonObject
                Upgrade(
                    o.s("id")!!,
                    o.s("name")!!,
                    o.i("cost"),
                    o.s("desc")!!,
                    fx.filterValues { it is JsonPrimitive && !it.isString }
                        .mapValues { it.value.jsonPrimitive.double },
                    fx.s("f"),
                    o.s("req"),
                    o.s("ex"),
                )
            }
        }
    /**
     * What can be built, the way the lists show it: grouped by what it is for, and in each group
     * from cheap to dear.
     */
    val VEHICLE_GROUPS =
        listOf(
            "Main" to listOf("tank", "droid", "hover", "spider"),
            "Air" to listOf("drone", "striker"),
            "Heavy" to listOf("mech", "plasma"),
        )
    val STRUCTURE_GROUPS =
        listOf(
            "Base" to listOf("factory"),
            "Support" to listOf("reactor", "aegis", "repair"),
            "Weapons" to listOf("laser", "rocket", "incend", "silo"),
        )

    /**
     * A unit's upgrades the way the list shows them: the shield first, so that it is always in the
     * same place, then from cheap to dear. One that needs another comes right after it.
     */
    fun upgrades(kind: String): List<Upgrade> {
        val all = UP[kind] ?: return emptyList()
        val out = ArrayList<Upgrade>()
        fun put(after: String?) {
            for (u in
                all.filter { it.req == after }
                    .sortedWith(compareBy({ it.id != "shield" }, { it.cost }))) {
                out.add(u)
                put(u.id)
            }
        }
        put(null)
        return out
    }

    /**
     * In a battle between two teams, the colours each of them has: cool ones for the first and warm
     * ones for the second.
     */
    val TEAM_COLORS = listOf(listOf(0, 2, 4), listOf(1, 3, 5))

    /**
     * The colours for the sides of a battle, by their teams: with two teams of up to three, a cool
     * or a warm one each.
     */
    fun colorsFor(teams: List<Int>): List<Int> {
        val two = teams.distinct().sorted()
        if (teams.size < 3 || two.size != 2 || two.any { t -> teams.count { it == t } > 3 })
            return teams.indices.map { it % COLORS.size }
        return teams.mapIndexed { i, t ->
            TEAM_COLORS[two.indexOf(t)][teams.take(i).count { it == t }]
        }
    }

    val SPECIALS: Map<String, Special> =
        root["SPECIALS"]!!.jsonObject.mapValues { (_, v) ->
            v.jsonObject.let {
                Special(
                    it.s("id")!!,
                    it.s("name")!!,
                    it.i("cd"),
                    it.s("need"),
                    it.i("aim") != 0,
                    it.s("desc")!!,
                )
            }
        }
    /**
     * The maps as data.json has them, which is how they were up to version 3.4. Battles saved back
     * then, and the recorded matches GoldenTest replays, still play on these.
     */
    private val ORIGINAL: Map<String, GameMap> =
        root["maps"]!!.jsonObject.mapValues { (id, v) ->
            val o = v.jsonObject
            GameMap(
                id,
                o.s("name")!!,
                o.s("theme")!!,
                o.i("w"),
                o.i("h"),
                o["t"]!!.jsonArray.map { it.jsonPrimitive.int }.toIntArray(),
                o["starts"]!!.jsonArray.map(::pair),
                o["nodes"]!!.jsonArray.map(::pair),
                o["zone"]!!.jsonObject.entries.associate { (k, z) ->
                    k.toInt() to
                        (z.jsonArray[0].jsonPrimitive.content to z.jsonArray[1].jsonPrimitive.int)
                },
                o["tele"]!!.jsonObject.entries.associate { (k, z) ->
                    k.toInt() to z.jsonPrimitive.int
                },
            )
        }

    /**
     * What has changed since: loose pads that were as close to one station as to another went to
     * whichever was listed first, which gave one side a pad on the other's bank.
     */
    private fun changed(m: GameMap): GameMap? {
        fun k(x: Int, y: Int) = y * m.w + x
        return when (m.id) {
            // the pads on the river banks move back to their own side's half
            "fords" -> {
                val t = m.t.copyOf()
                t[k(7, 5)] = Tile.OPEN
                t[k(11, 9)] = Tile.OPEN
                t[k(5, 7)] = Tile.PAD
                t[k(13, 7)] = Tile.PAD
                m.with(
                    t = t,
                    zone =
                        m.zone - k(7, 5) - k(11, 9) +
                            (k(5, 7) to ("node" to 1)) +
                            (k(13, 7) to ("node" to 3)),
                )
            }
            "keep" -> m.with(zone = m.zone + (k(14, 9) to ("node" to 5)))
            "slag" ->
                m.with(
                    zone =
                        m.zone +
                            (k(16, 8) to ("node" to 5)) +
                            (k(10, 12) to ("node" to 6)) +
                            (k(16, 12) to ("node" to 3))
                )
            else -> null
        }
    }

    /** The huge map, which tools/huge-map.py draws. */
    private val HUGE =
        MapText.read(
            "country",
            Data::class.java.getResource("/countermand/maps/country.map")!!.readText(),
        )!!
    /** The maps for ordinary battles, smallest first. */
    val BATTLE_MAPS: Map<String, GameMap> =
        ORIGINAL.mapValues { changed(it.value) ?: it.value } + (HUGE.id to HUGE)
    /**
     * Maps as they were before they were changed, for battles that began on them. Their ids start
     * with "old_".
     */
    private val OLD: Map<String, GameMap> =
        ORIGINAL.values
            .filter { changed(it) != null }
            .associate { m -> "old_${m.id}" to m.with(id = "old_${m.id}") }

    /** The map a battle from before the changes was on. */
    fun oldId(id: String) = "old_$id".takeIf { it in OLD } ?: id

    /** Whether every device has this map, so that its id is enough to name it. */
    fun known(id: String) = id in MAPS || id in OLD

    /** The scenarios that come with the game, easiest first. */
    val SCENARIOS: Map<String, GameMap> =
        listOf("holdout", "convoy", "causeway").associate { id ->
            val text = Data::class.java.getResource("/countermand/maps/$id.map")!!.readText()
            "s_$id" to MapText.read("s_$id", text)!!
        }

    /** Every map there is: for ordinary battles, scenarios, and the campaign's own. */
    val MAPS: Map<String, GameMap> =
        BATTLE_MAPS + SCENARIOS + MapText.CAMPAIGN.associateBy { it.id }
    /**
     * Maps made in the editor, or sent by the host of a multiplayer battle. Their ids start with
     * "u_".
     */
    private val own = java.util.concurrent.ConcurrentHashMap<String, GameMap>()

    fun register(m: GameMap) {
        own[m.id] = m
    }

    fun forget(id: String) {
        own.remove(id)
    }

    /**
     * The player's own maps and scenarios that are ready to play, by name. What is being edited
     * ([EDIT]) is not one of them.
     */
    fun own(): List<GameMap> =
        own.values
            .filter { it.id != EDIT && !it.id.startsWith("u_net") }
            .sortedBy { it.name.lowercase() }

    fun ownMaps() = own().filter { it.plot == null }

    fun ownScenarios() = own().filter { it.plot != null }

    /** The id of whatever is in an editor. */
    const val EDIT = "u_edit"

    /** Any map by its id. */
    fun map(id: String): GameMap = MAPS[id] ?: OLD[id] ?: own.getValue(id)

    /** Player colours as 0xRRGGBB. */
    val COLORS: List<Int> =
        root["COLORS"]!!.jsonArray.map { it.jsonObject["hex"]!!.jsonPrimitive.int }

    fun up(type: String, id: String): Upgrade? = UP[type]?.firstOrNull { it.id == id }
}
