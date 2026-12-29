package io.github.lionblaze55.countermand.core.data

import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Rules
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * What makes a map a scenario: what it is about, the rules it is meant to be played by, what each
 * side has to do, and what happens along the way. Units and who the sides are for belong to the map
 * itself. The rules act it out in sim/Story.kt; it is written into a map's text by [lines].
 */
data class Plot(
    val brief: String = "",
    val rules: Rules = Rules(),
    val goals: List<Clause> = emptyList(),
    val events: List<Happening> = emptyList(),
) {
    /** The plot as lines of a map's text, the way [read] reads it. */
    fun lines(): List<String> =
        listOfNotNull(
            "brief=${flat(brief)}",
            if (rules == Rules()) null else "rules=${Wire.rules(rules)}",
        ) +
            goals.map { "goal=${it.line()}" } +
            events.flatMap { e ->
                listOf("when=${e.on.line()}") + e.acts.map { "then=${it.line()}" }
            }

    companion object {
        /** As much as a scenario can hold. A device has to show all of it, and send it on. */
        const val MAX_BRIEF = 240
        const val MAX_GOALS = 8
        const val MAX_EVENTS = 24
        const val MAX_ACTS = 4
        const val MAX_TEXT = 140

        /** What anybody typed, on one line. */
        fun flat(s: String) = s.replace(Regex("\\s+"), " ").trim()

        /** Reads what [lines] wrote. Whatever makes no sense on map [m] is left out. */
        fun read(lines: List<String>, m: GameMap): Plot {
            var brief = ""
            var rules = Rules()
            val goals = ArrayList<Clause>()
            val events = ArrayList<Happening>()
            var on: Clause? = null
            val acts = ArrayList<Clause>()
            fun close() {
                on?.let { if (events.size < MAX_EVENTS) events.add(Happening(it, acts.toList())) }
                on = null
                acts.clear()
            }
            for (l in lines) {
                val v = l.substringAfter('=', "")
                fun clause(of: List<Kind>) = Clause.read(v, of)?.takeIf { it.wrong(m) == "" }
                when (l.substringBefore('=')) {
                    "brief" -> brief = v.take(MAX_BRIEF)
                    "rules" ->
                        rules =
                            runCatching {
                                    Wire.rules(Json.parseToJsonElement(v).jsonObject)
                                        .copy(modern = true)
                                }
                                .getOrDefault(rules)
                    "goal" -> clause(Kind.GOALS)?.let { if (goals.size < MAX_GOALS) goals.add(it) }
                    "when" -> {
                        close()
                        on = clause(Kind.WHENS)
                    }
                    "then" -> clause(Kind.THENS)?.let { if (acts.size < MAX_ACTS) acts.add(it) }
                }
            }
            close()
            return Plot(brief, rules, goals, events)
        }
    }
}

/** Something that happens in a scenario: when [on] comes true, [acts] are done. */
data class Happening(val on: Clause, val acts: List<Clause>)

/** What there is to fill in about a [Clause]; [Kind] says which of them each one has. */
enum class Part {
    /** A side, by its place in the seating order. Its whole team counts. */
    SIDE,
    /** The same, or everybody. */
    AUDIENCE,
    /** A unit, building, headquarters or power station that is there from the start. */
    UNIT,
    /** A place on the map, and how far round it. */
    AREA,
    /** A tile. */
    SPOT,
    /** A power station, or any of them. */
    STATION,
    /** How many. */
    COUNT,
    /** For how many turns. */
    TURNS,
    /** On which turn, and how many turns later again (0: only once). */
    AT,
    EVERY,
    /** What kind of vehicle. */
    VEHICLE,
    ENERGY,
    TEXT,
}

/**
 * Every kind of goal, of cause and of effect there is. [parts] is all the rest of the game needs to
 * know to write one down, read it back, check it, and offer the right controls for it in the
 * editor: to add one, add it here and say what it does in sim/Story.kt.
 */
enum class Kind(val id: String, val label: String, val parts: List<Part>) {
    DESTROY("destroy", "Destroy a target", listOf(Part.SIDE, Part.UNIT)),
    PROTECT("protect", "Protect a target", listOf(Part.SIDE, Part.UNIT)),
    STATIONS("stations", "Hold stations", listOf(Part.SIDE, Part.COUNT, Part.TURNS)),
    AREA("area", "Hold an area", listOf(Part.SIDE, Part.AREA, Part.TURNS)),
    SURVIVE("survive", "Survive", listOf(Part.SIDE, Part.TURNS)),
    TURN("turn", "A turn begins", listOf(Part.AT, Part.EVERY)),
    ENTER("enter", "An area is entered", listOf(Part.SIDE, Part.AREA)),
    LOST("lost", "Something is destroyed", listOf(Part.UNIT)),
    TAKEN("taken", "A station is taken", listOf(Part.SIDE, Part.STATION)),
    SAY("say", "Show a message", listOf(Part.AUDIENCE, Part.TEXT)),
    BRING("bring", "Bring in vehicles", listOf(Part.SIDE, Part.VEHICLE, Part.COUNT, Part.SPOT)),
    GIVE("give", "Give energy", listOf(Part.SIDE, Part.ENERGY)),
    WIN("win", "Win the battle", listOf(Part.SIDE)),
    LOSE("lose", "Lose the battle", listOf(Part.SIDE));

    companion object {
        val GOALS = listOf(DESTROY, PROTECT, STATIONS, AREA, SURVIVE)
        val WHENS = listOf(TURN, ENTER, LOST, TAKEN)
        val THENS = listOf(SAY, BRING, GIVE, WIN, LOSE)
    }
}

/**
 * One goal, cause or effect, with whatever its [kind] needs filled in and the rest left alone.
 * [side] is -1 for everybody. [n] is the count, the turn or the energy; [turns] for how long, or
 * how often again. [x] and [y] are -1 until a place is picked; [r] is how far round it.
 */
data class Clause(
    val kind: Kind,
    val side: Int = 0,
    val n: Int = 1,
    val turns: Int = 1,
    val x: Int = -1,
    val y: Int = -1,
    val r: Int = 1,
    val unit: String = "tank",
    val text: String = "",
) {
    val placed
        get() = x >= 0

    fun line(): String =
        (listOf(kind.id) +
                kind.parts.flatMap { p ->
                    when (p) {
                        Part.SIDE,
                        Part.AUDIENCE -> listOf(if (side < 0) "*" else "${'A' + side}")
                        Part.UNIT,
                        Part.SPOT,
                        Part.STATION -> listOf("$x", "$y")
                        Part.AREA -> listOf("$x", "$y", "$r")
                        Part.COUNT,
                        Part.AT,
                        Part.ENERGY -> listOf("$n")
                        Part.TURNS,
                        Part.EVERY -> listOf("$turns")
                        Part.VEHICLE -> listOf(unit)
                        Part.TEXT -> listOf(Plot.flat(text))
                    }
                })
            .joinToString(" ")

    /** Why this can't be used on a map, or "" if it can. */
    fun wrong(m: GameMap): String {
        fun on() = x in 0 until m.w && y in 0 until m.h && m.t[y * m.w + x] != Tile.OUT
        for (p in kind.parts) when (p) {
            Part.SIDE -> if (side !in m.starts.indices) return "Pick a side"
            Part.AUDIENCE -> if (side >= m.starts.size) return "Pick a side"
            Part.UNIT ->
                if (m.thing(x, y) == null) return "Pick a unit or building on the map"
                else if (kind == Kind.DESTROY && m.owner(x, y) == side)
                    return "That is their own: pick another target"
            Part.AREA,
            Part.SPOT -> if (!on()) return "Pick a place on the map"
            Part.STATION ->
                if (placed && m.nodes.none { it[0] == x && it[1] == y }) return "Pick a station"
            Part.COUNT ->
                if (kind == Kind.STATIONS && n > m.nodes.size)
                    return "The map has only ${m.nodes.size} stations"
            Part.VEHICLE -> if (unit !in Data.VEHICLES) return "Pick a vehicle"
            Part.TEXT -> if (text.isBlank()) return "Write the message"
            else -> {}
        }
        return ""
    }

    companion object {
        /** How far each number can go. */
        fun range(p: Part, k: Kind): IntRange =
            when (p) {
                Part.COUNT -> 1..(if (k == Kind.BRING) 8 else 12)
                Part.ENERGY -> 50..5000
                Part.AT -> 1..99
                Part.EVERY -> 0..20
                Part.TURNS -> 1..(if (k == Kind.SURVIVE) 60 else 20)
                Part.AREA -> 0..4
                else -> 0..0
            }

        /** A new one, with numbers that make sense to begin with. */
        fun new(k: Kind, side: Int = 0) =
            when (k) {
                Kind.STATIONS -> Clause(k, side, n = 3, turns = 3)
                Kind.AREA -> Clause(k, side, turns = 3)
                Kind.SURVIVE -> Clause(k, side, turns = 12)
                Kind.TURN -> Clause(k, n = 3, turns = 0)
                Kind.SAY -> Clause(k, side = -1)
                Kind.BRING -> Clause(k, side, n = 2)
                Kind.GIVE -> Clause(k, side, n = 300)
                else -> Clause(k, side)
            }

        fun read(line: String, of: List<Kind>): Clause? =
            runCatching {
                    val f = line.split(' ')
                    val k = of.first { it.id == f[0] }
                    var at = 1
                    var c = Clause(k)
                    fun int(p: Part) =
                        f[at++].toInt().let { v ->
                            range(p, k).let { v.coerceIn(it.first, it.last) }
                        }
                    for (p in k.parts) when (p) {
                        Part.SIDE,
                        Part.AUDIENCE ->
                            c = c.copy(side = f[at++].let { if (it == "*") -1 else it[0] - 'A' })
                        Part.UNIT,
                        Part.SPOT,
                        Part.STATION -> c = c.copy(x = f[at++].toInt(), y = f[at++].toInt())
                        Part.AREA ->
                            c = c.copy(x = f[at++].toInt(), y = f[at++].toInt(), r = int(p))
                        Part.COUNT,
                        Part.AT,
                        Part.ENERGY -> c = c.copy(n = int(p))
                        Part.TURNS,
                        Part.EVERY -> c = c.copy(turns = int(p))
                        Part.VEHICLE -> c = c.copy(unit = f[at++])
                        Part.TEXT ->
                            c = c.copy(text = f.drop(at).joinToString(" ").take(Plot.MAX_TEXT))
                    }
                    c
                }
                .getOrNull()
    }
}

/** What stands on a tile when the battle begins, by its kind: "hq", "node" or a unit's. */
fun GameMap.thing(x: Int, y: Int): String? =
    if (starts.any { it[0] == x && it[1] == y }) "hq"
    else if (nodes.any { it[0] == x && it[1] == y }) "node"
    else units.firstOrNull { it.x == x && it.y == y }?.kind

/** Whose that is: a side, or -1 for a station or nothing. */
fun GameMap.owner(x: Int, y: Int): Int =
    units.firstOrNull { it.x == x && it.y == y }?.side
        ?: starts.indexOfFirst { it[0] == x && it[1] == y }

/** Whether a tile is in the area of a clause. */
fun Clause.covers(ax: Int, ay: Int) = Hex.dist(x, y, ax, ay) <= r

/**
 * A clause in plain words, the same in the editor and in a battle. [who] says what a side is
 * called: by its letter in the editor; by who plays it in a battle, or "you".
 */
fun Clause.words(m: GameMap, who: (Int) -> String): String {
    fun s(n: Int, one: String) = if (n == 1) "1 $one" else "$n ${one}s"
    val target =
        when (val t = m.thing(x, y)) {
            null -> "a target that is not picked yet"
            "hq" ->
                who(m.starts.indexOfFirst { it[0] == x && it[1] == y }).let {
                    if (it == "you") "your headquarters" else "$it's headquarters"
                }
            "node" -> "the marked power station"
            else -> "the marked ${Data.T.getValue(t).name}"
        }
    val vehicle = Data.T[unit]?.name ?: unit
    val whom = if (side < 0) "everyone" else who(side)
    return when (kind) {
        Kind.DESTROY -> "Destroy $target"
        Kind.PROTECT -> "Protect $target"
        Kind.STATIONS -> "Hold ${s(n, "power station")} for ${s(turns, "turn")}"
        Kind.AREA -> "Hold the marked area for ${s(turns, "turn")}"
        Kind.SURVIVE -> "Survive ${s(turns, "turn")}"
        Kind.TURN ->
            "Turn $n begins" +
                if (turns > 0) ", and again every ${if (turns == 1) "turn" else "$turns turns"}"
                else ""
        Kind.ENTER -> "$whom enters the marked area"
        Kind.LOST -> "${target.replaceFirstChar { it.uppercase() }} is destroyed"
        Kind.TAKEN -> "$whom takes ${if (placed) "the marked power station" else "a power station"}"
        Kind.SAY -> if (text.isBlank()) "A message" else "Tell $whom: $text"
        Kind.BRING -> "$whom gets $n $vehicle${if (n > 1) "s" else ""}"
        Kind.GIVE -> "$whom gets $n energy"
        Kind.WIN -> "$whom wins"
        Kind.LOSE -> "$whom loses"
    }
}
