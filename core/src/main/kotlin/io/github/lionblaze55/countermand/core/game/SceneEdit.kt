package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.*

/**
 * Where in a scenario a clause is: goal number [goal], or in event number [event] its cause ([act]
 * -1) or one of its effects.
 */
data class At(val goal: Int = -1, val event: Int = -1, val act: Int = -1)

/** A clause whose place is being picked on the board. */
data class Picking(val at: At, val part: Part, val clause: Clause)

/** Everything about a scenario besides its land. Every change makes a new one. */
data class Scene(
    val units: List<Placed> = emptyList(),
    /** Who each side is for: one for every base of the map. */
    val sides: List<Side>,
    val plot: Plot = Plot(),
) {
    fun side(i: Int, f: (Side) -> Side) =
        copy(sides = sides.mapIndexed { k, s -> if (k == i) f(s) else s })

    /**
     * Moves a side to the next team, and round to the first after the last: there are as many as
     * there are sides.
     */
    fun nextTeam(i: Int) = side(i) { it.copy(team = (it.team + 1) % sides.size) }

    fun clause(at: At): Clause? =
        if (at.goal >= 0) plot.goals.getOrNull(at.goal)
        else
            plot.events.getOrNull(at.event)?.let {
                if (at.act < 0) it.on else it.acts.getOrNull(at.act)
            }

    /** Puts a clause in its place, or after the last one there; null takes it out. */
    fun put(at: At, c: Clause?): Scene =
        copy(
            plot =
                if (at.goal >= 0) plot.copy(goals = plot.goals.with(at.goal, c, Plot.MAX_GOALS))
                else {
                    val was = plot.events.getOrNull(at.event)
                    val now =
                        if (at.act < 0) c?.let { Happening(it, was?.acts ?: emptyList()) }
                        else was?.copy(acts = was.acts.with(at.act, c, Plot.MAX_ACTS))
                    plot.copy(events = plot.events.with(at.event, now, Plot.MAX_EVENTS))
                }
        )

    private fun <T> List<T>.with(i: Int, x: T?, max: Int): List<T> =
        when {
            i >= size -> if (x == null || size >= max) this else this + x
            x == null -> filterIndexed { k, _ -> k != i }
            else -> mapIndexed { k, was -> if (k == i) x else was }
        }

    /** The same with every clause changed, or taken out. An event goes with its cause. */
    fun clauses(f: (Clause) -> Clause?) =
        copy(
            plot =
                plot.copy(
                    goals = plot.goals.mapNotNull(f),
                    events =
                        plot.events.mapNotNull { e ->
                            f(e.on)?.let { Happening(it, e.acts.mapNotNull(f)) }
                        },
                )
        )
}

/**
 * A scenario being made: units, sides, goals and events on a map whose land stays as it is. The map
 * itself is changed in the map editor, and comes back here with [onLand].
 */
class SceneEdit(land: GameMap, name: String = land.name) : Edit(name, land.w, land.h) {
    /** The bare map under it. */
    var land = land.with(units = emptyList(), sides = emptyList(), plot = null)
        private set

    var scene =
        Scene(
            land.units,
            land.sides.ifEmpty { land.starts.indices.map { Side(it, false) } },
            land.plot ?: Plot(),
        )
        private set

    /** Which unit a tap places, "-" to take one off, or "" to only look round. */
    var unit = ""
    /** The side new units are for. */
    var side = 0

    /** While a place is being picked, one finger moves the view and a tap picks. */
    var picking: Picking? = null
        private set

    /** Starts picking the place of a clause. */
    fun pick(at: At) {
        val c = scene.clause(at) ?: return
        val part = c.kind.parts.firstOrNull { it in PLACES } ?: return
        refused = ""
        picking = Picking(at, part, c)
    }

    /**
     * A tap while something is being picked. That is all there is to it, except for an area: that
     * can be moved and resized until [picked].
     */
    fun pickAt(x: Int, y: Int): Boolean {
        val p = picking ?: return false
        val t = if (inside(x, y)) land.t[y * w + x] else Tile.OUT
        val thing = map().thing(x, y)
        refused =
            when {
                t == Tile.OUT -> "That is off the map"
                p.part == Part.UNIT && thing == null ->
                    "Tap a unit, a building, a headquarters or a station"
                p.part == Part.STATION && thing != "node" -> "Tap a power station"
                p.part == Part.SPOT && !MapText.fits(p.clause.unit, t) ->
                    "${Data.T.getValue(p.clause.unit).name} can't stand there"
                else -> ""
            }
        if (refused != "") return false
        picking = p.copy(clause = p.clause.copy(x = x, y = y))
        if (p.part != Part.AREA) picked(true)
        return true
    }

    /** Makes the area being picked larger or smaller. */
    fun pickSize(r: Int) {
        picking = picking?.let { it.copy(clause = it.clause.copy(r = r)) }
    }

    /** Done picking: keeps what was picked, or leaves it as it was. */
    fun picked(use: Boolean) {
        val p = picking ?: return
        picking = null
        refused = ""
        if (use) change { it.put(p.at, p.clause) }
    }

    /** Changes something about the scenario; [undo] takes it back. */
    fun change(f: (Scene) -> Scene) {
        val now = f(scene)
        if (now == scene) return
        stroke()
        scene = now
        changed = true
    }

    override fun keep(): Any = scene

    override fun put(back: Any) {
        scene = back as Scene
    }

    override val paints
        get() = unit != "" && picking == null

    override fun teams() = scene.sides.map { it.team }

    private var made: Pair<List<Any>, GameMap>? = null

    /** The scenario as a map. The same one again as long as nothing about it has changed. */
    override fun map(id: String): GameMap {
        val of = listOf(id, name, land, scene)
        made?.let { if (it.first == of) return it.second }
        return make(id).also { made = of to it }
    }

    private fun make(id: String): GameMap {
        val firsts = scene.sides.map { it.team }.distinct()
        val sides = scene.sides.map { it.copy(team = firsts.indexOf(it.team)) }
        val plain = sides.withIndex().all { (i, s) -> s == Side(i, false) }
        return land.with(
            id,
            name,
            units = scene.units,
            sides = if (plain) emptyList() else sides,
            plot = scene.plot,
        )
    }

    fun unitAt(x: Int, y: Int) = scene.units.firstOrNull { it.x == x && it.y == y }

    override fun paint(x: Int, y: Int): Boolean {
        val a = one(x, y, side)
        if (!mirror) return a
        // the opposite one is for the side whose base is opposite this one's, or for the other side
        // where there are only two
        val o = opposite(x, y)
        val b = land.starts[side].let { opposite(it[0], it[1]) }
        val there =
            land.starts
                .indexOfFirst { it[0] == b[0] && it[1] == b[1] }
                .takeIf { it >= 0 && it != side }
                ?: (1 - side).takeIf { land.starts.size == 2 }
                ?: return a
        val why = refused
        return ((o[0] != x || o[1] != y) && one(o[0], o[1], there)).also { refused = why } || a
    }

    private fun one(x: Int, y: Int, side: Int): Boolean {
        if (!inside(x, y) || unit == "") return false
        val was = unitAt(x, y)
        refused = ""
        if (unit == "-") {
            if (was == null) return false
            scene = scene.copy(units = scene.units - was)
            changed = true
            return true
        }
        val put = Placed(unit, side, x, y)
        if (was == put) return false
        refused = refusal(put, was != null)
        if (refused != "") return false
        scene = scene.copy(units = scene.units.filter { it !== was } + put)
        changed = true
        return true
    }

    private fun refusal(p: Placed, instead: Boolean): String {
        val t = land.t[p.y * w + p.x]
        val building = Data.T.getValue(p.kind).cls == "s"
        return when {
            t == Tile.OUT -> "That is off the map"
            land.thing(p.x, p.y) != null || !MapText.fits(p.kind, t) ->
                if (building) "Buildings go on clear ground or on a pad"
                else "It could not stand there"
            !instead && scene.units.size >= MapText.MAX_UNITS ->
                "A scenario can start with ${MapText.MAX_UNITS} units at most"
            else -> ""
        }
    }

    /**
     * Takes the land over from the map editor. Bases keep their letters there, so every side is
     * still itself; what no longer has a place is taken out.
     */
    fun onLand(e: MapEdit) {
        if (!e.changed) return
        val before = map()
        val now = e.map()
        val kept = e.sides().map { it - 'A' }
        stroke()
        land = now
        val units =
            scene.units
                .mapNotNull { u ->
                    kept.indexOf(u.side).takeIf { it >= 0 }?.let { u.copy(side = it) }
                }
                .filter {
                    now.thing(it.x, it.y) == null && MapText.fits(it.kind, now.t[it.y * w + it.x])
                }
        val free =
            (0 until MapEdit.MAX_BASES).filter { t -> scene.sides.none { it.team == t } }.iterator()
        scene =
            scene.copy(
                units = units,
                sides =
                    kept.map {
                        scene.sides.getOrNull(it)
                            ?: Side(if (free.hasNext()) free.next() else it, false)
                    },
            )
        val m = map()
        scene =
            scene.clauses { c ->
                val about = Part.SIDE in c.kind.parts || Part.AUDIENCE in c.kind.parts
                val s = kept.indexOf(c.side)
                if (about && c.side >= 0 && s < 0) null
                else
                    c.copy(side = if (about && c.side >= 0) s else c.side).takeIf {
                        // one that was not finished yet stays
                        it.wrong(m) == "" || c.wrong(before) != ""
                    }
            }
        side = side.coerceIn(scene.sides.indices)
        changed = true
    }

    override fun problems(): List<String> {
        val m = map()
        val on = scene.sides
        val clauses = scene.plot.goals + scene.plot.events.flatMap { listOf(it.on) + it.acts }
        return listOfNotNull(
            "Every side is on the same team".takeIf { on.map { it.team }.distinct().size < 2 },
            "At least one side has to be for a player".takeIf { on.all { it.bot } },
        ) + clauses.map { it.wrong(m) }.filter { it != "" }.distinct()
    }

    companion object {
        /** What is picked by a tap on the board. */
        private val PLACES = listOf(Part.UNIT, Part.AREA, Part.SPOT, Part.STATION)
    }
}
