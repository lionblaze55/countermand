package io.github.lionblaze55.countermand.core.sim

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Weapon

/** One player's seat in a match. [bonus] is extra (or missing) income, used for bot levels. */
class PlayerCfg(
    val name: String,
    val kind: String,
    val team: Int,
    val color: Int,
    val seat: Int,
    val bonus: Double = 0.0,
    val diff: String? = null,
)

/** Everything that defines a match before it starts. [len] is the action phase in seconds. */
class Cfg(
    val map: String,
    val seed: Long,
    val len: Double?,
    val siege: Boolean,
    val players: List<PlayerCfg>,
    val rules: Rules = Rules(),
)

/**
 * The settings of a battle that the host may change. The defaults are the standard game. [len] is
 * the action phase in seconds, [start] the energy everyone begins with, [base] what a headquarters
 * makes each turn and [node] what each power station adds; [orbital] says whether drones may call
 * orbital strikes.
 */
data class Rules(
    val len: Double = Data.ACTION,
    val start: Int = Data.START_ENERGY,
    val base: Int = Data.BASE_INCOME,
    val node: Int = Data.NODE_INCOME,
    val orbital: Boolean = true,
    /**
     * Seconds each player gets to plan a turn; 0 is as long as they like. When it runs out, what
     * they have planned so far is what happens.
     */
    val plan: Int = 0,
    /**
     * Structures take more and more damage from turn 26 on, so that a battle between two walls
     * still ends.
     */
    val siege: Boolean = true,
    /**
     * A station can't be taken from a side that has a structure on its pads or a vehicle within two
     * tiles of it. Off only in battles from before this was so.
     */
    val guard: Boolean = true,
    /**
     * More pads can be bought beside those a base or station has: see [Sim.grow]. Off in battles
     * from before there were any.
     */
    val grow: Boolean = true,
    /**
     * Power stations can be shot to rubble, and then make nothing until they are repaired: see
     * [Node.wreck]. Off in battles from before they could.
     */
    val raze: Boolean = true,
    /**
     * The numbers and buildings since version 3.6: reactors, shield generators, tougher
     * headquarters, dearer orbital strikes, slower silos, and stations past the third making half.
     * Off only in battles from before; what those had is in [Data.BEFORE].
     */
    val modern: Boolean = true,
) {
    /** For playing a battle from an older version once more: by the rules as they are now. */
    fun today() = if (modern) this else copy(guard = true, grow = true, raze = true, modern = true)
}

class Player(
    var energy: Int,
    var alive: Boolean,
    val team: Int,
    var kills: Int = 0,
    var lost: Int = 0,
    var built: Int = 0,
    var dmg: Double = 0.0,
    var rep: Double = 0.0,
    var dod: Int = 0,
)

/**
 * A power station. [owner]: who holds it, or -1. [cap]: how far [by] has got with taking it. Its
 * [body] is what weapons see of it: a structure of the owner's, or of nobody's, which is not among
 * the units.
 */
class Node(id: Int, val x: Int, val y: Int) {
    val body = Ent(id, "node", -1, x, y).also { it.hp = Data.T.getValue("node").hp }
    var owner = -1
        set(v) {
            field = v
            body.o = v
        }

    var cap = 0
    var by = -1

    /**
     * Shot to rubble: it makes no energy until it has been repaired all the way. What has been
     * rebuilt so far is its body's health. That can be shot down again, and whoever takes the
     * station takes it over.
     */
    var wreck = false

    /** How far a wreck has been rebuilt, in quarters: 0 is bare rubble. 4 for one that works. */
    val stage
        get() = if (!wreck) 4 else (4 * body.hp / Data.T.getValue("node").hp).toInt().coerceIn(0, 3)

    companion object {
        /** The ids of stations begin here, far beyond any that units get to. */
        const val FIRST_ID = 1_000_000
    }
}

/** Final numbers for a unit after its upgrades. */
class Stats(
    var hp: Double,
    var shield: Double,
    var armor: Double,
    var speed: Double,
    var sight: Int,
    var heal: Double,
    var healR: Int,
    var ward: Double,
    var make: Int,
    var w: Weapon?,
    var w2: Weapon?,
    val f: MutableSet<String>,
)

/**
 * A unit or structure. x, y is the tile it counts as standing on; while it moves, fx, fy to nx, ny
 * and [pr] say how far along it is.
 */
class Ent(val id: Int, val t: String, var o: Int, var x: Int, var y: Int) {
    var fx = x
    var fy = y
    var nx = -1
    var ny = -1
    var pr = 0.0
    var hp = 0.0
    var sh = 0.0
    val up = ArrayList<String>()
    var cd = 0
    var cd2 = 0
    var pd = 0
    var path =
        ArrayList<IntArray>() // waypoints still to visit (for a factory: where its vehicles go)
    var tgt = 0 // unit to attack, or to follow if it is a friend
    var g: IntArray? = null // tile to fire at
    var rt = ArrayList<Int>() // tiles of the route being walked
    var wt = 0
    var sp = 0
    var sc = 0
    var stun = 0
    var slow = 0
    var burn = 0
    var rev = 0
    var bo = -1
    var hot = 0
    var last = -1
    var dead = false
    // caches, rebuilt when needed and never part of the checksum
    var stats: Stats? = null
    var hid = false
    var spot: HashMap<Int, Boolean>? = null
}

class Proj(
    val id: Int,
    val o: Int,
    val by: Int,
    val k: String,
    val sx: Double,
    val sy: Double,
    var x: Double,
    var y: Double,
    var cx: Int,
    var cy: Int,
    val tg: Int,
    val total: Int,
    var wait: Int,
    val dmg: Double,
    val area: Int,
    val ig: Int,
    val emp: Boolean = false,
    val conc: Boolean = false,
    val aa: Boolean = false,
) {
    var t = 0
    var dead = false
}

class Strike(val x: Int, val y: Int, val by: Int, val o: Int) {
    var done = false
}

class Fire(val x: Int, val y: Int, var o: Int, var h: Int, var t: Int)

/** Something that happened in a step, for graphics and sound. */
class Ev(
    val k: String,
    val id: Int = 0,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val tx: Int = 0,
    val ty: Int = 0,
    val o: Int = -1,
    val w: String = "",
    val tg: Int = 0,
)

/**
 * What one unit is told to do this turn. Anything left null stays as it was. A factory that is told
 * to [make] a vehicle can hand it its [first] orders, which it follows from the moment it appears;
 * without them it goes where the factory sends everything.
 */
class UnitOrder(
    val p: List<IntArray>? = null,
    val t: Int? = null,
    val g: IntArray? = null,
    val special: Boolean = false,
    val strike: IntArray? = null,
    val make: String? = null,
    val first: UnitOrder? = null,
)

/** One player's orders for a turn. [pads]: the tiles to lay new pads on, x and y. */
class Orders(
    val ups: List<Pair<Int, String>> = emptyList(),
    val builds: List<Triple<String, Int, Int>> = emptyList(),
    val units: Map<Int, UnitOrder> = emptyMap(),
    val quit: Boolean = false,
    val pads: List<Pair<Int, Int>> = emptyList(),
)

/** Where a base or station can have one more pad: whose it would be, and what it costs. */
class Growth(val zone: Pair<String, Int>, val cost: Int)

class State(val cfg: Cfg, var rng: Int) {
    var turn = 1
    var tick = 0
    var nextId = 1
    var over: Int? = null // winning team, -1 for nobody, null while the match runs
    val players = ArrayList<Player>()
    val nodes = ArrayList<Node>()
    var ents = ArrayList<Ent>()
    var projs = ArrayList<Proj>()
    var strikes = ArrayList<Strike>()
    var fires = ArrayList<Fire>()
    /** The pads that were bought, by tile, and which base or station each belongs to. */
    val pads = LinkedHashMap<Int, Pair<String, Int>>()
}
