package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.sim.Hex
import java.io.File

/**
 * One thing the editor can paint: the character it writes into the map's text, and what to call it.
 */
class Brush(val ch: Char, val name: String)

/**
 * A map being made or changed. It is kept as text, one character a tile (see [MapText]), and every
 * change goes through [paint], so there is one place that knows the rules: at most six bases,
 * teleporters in pairs, and nothing painted over by accident that cannot be taken back with [undo].
 */
class MapEdit(
    var name: String,
    var theme: String,
    rows: List<String>,
    lands: List<String>? = null,
    units: List<String> = emptyList(),
    sides: List<String> = emptyList(),
) {
    val h = rows.size
    val w = rows.maxOf { it.length }
    /**
     * The map itself, and behind it the land each tile looks like: the first w*h characters are
     * tiles (see [MapText]), the next w*h a land's letter or '.' for the map's own.
     */
    private val cells =
        CharArray(w * h * 2) { k ->
            if (k < w * h) rows[k / w].getOrElse(k % w) { ' ' }
            else
                (lands?.getOrNull((k - w * h) / w)?.getOrNull((k - w * h) % w) ?: '.').let {
                    if (it in MapText.LAND_CHARS) it else '.'
                }
        }

    /** A unit that is there from the start: what it is, and the letter of its side's base. */
    data class Unit(val kind: String, val side: Char)

    private val units = java.util.TreeMap<Int, Unit>()

    init { // every base keeps a letter of its own, so that its units stay its units whatever
        // happens to the other bases
        for (k in 0 until w * h) if (cells[k] == 'H') freeLetter()?.let { cells[k] = it }
        for (u in units) {
            val f = u.split(' ')
            if (f.size == 4) this.units[f[3].toInt() * w + f[2].toInt()] = Unit(f[1], f[0][0])
        }
    }

    /**
     * Who a side is for: the number of its team, as in the room (sides with the same number fight
     * together), and whether it is a bot's.
     */
    data class Who(val team: Int, val bot: Boolean)

    private val who = java.util.TreeMap<Char, Who>()

    init {
        val lines = sides.map { it.split(' ') }.filter { it.size == 3 }
        val order = lines.map { it[1] }.distinct()
        for (f in lines) who[f[0][0]] = Who(order.indexOf(f[1]), f[2] == "bot")
        for (s in sides()) if (s !in who) who[s] = Who(freeTeam(), false)
    }

    private fun freeTeam() = (0 until MAX_BASES).first { t -> who.values.none { it.team == t } }

    fun whoIs(side: Char) = who[side] ?: Who(0, false)

    /** The number of a side's team, as players see it. */
    fun teamOf(side: Char) = whoIs(side).team + 1

    /** Makes a side a bot's or a player's. */
    fun forBot(side: Char, bot: Boolean) {
        if (whoIs(side).bot == bot) return
        stroke()
        who[side] = whoIs(side).copy(bot = bot)
        changed = true
    }

    /**
     * Moves a side to the next team, and round to the first after the last: there are as many as
     * there are sides.
     */
    fun nextTeam(side: Char) {
        stroke()
        who[side] = whoIs(side).copy(team = (whoIs(side).team + 1) % sides().size.coerceAtLeast(1))
        changed = true
    }

    private val history = ArrayList<Triple<CharArray, Map<Int, Unit>, Map<Char, Who>>>()
    /**
     * What a tap paints. '?' is the hand: it paints nothing, so one finger moves the view. '!'
     * places units: see [unit].
     */
    var brush = '?'
    /**
     * With the brush for units: which one a tap places, "-" to take one off, or "" for none yet.
     */
    var unit = ""
    /** The side new units are for: the letter of its base. */
    var side = 'A'
    /** Why the last unit could not be placed, or "". */
    var refused = ""
        private set

    /**
     * While on, whatever is painted is painted on the opposite side of the map too, so both sides
     * get the same ground.
     */
    var mirror = false
    var changed = false
        private set

    companion object {
        val BRUSHES =
            listOf(
                Brush('?', "Look"),
                Brush('.', "Ground"),
                Brush('#', "Cliff"),
                Brush('~', "Water"),
                Brush('t', "Trees"),
                Brush('c', "Cover"),
                Brush('o', "Pad"),
                Brush('H', "Base"),
                Brush('N', "Station"),
                Brush('T', "Gate"),
                Brush(' ', "Off map"),
            )
        val THEMES = listOf("jungle", "desert", "ice", "lava", "station")
        /**
         * Brushes that change what a tile looks like and nothing else: one for each kind of land
         * that can be mixed into a map.
         */
        val LANDS =
            MapText.LANDS.mapIndexed { i, n ->
                Brush(MapText.LAND_CHARS[i], n.replaceFirstChar { it.uppercase() })
            }
        val SIZES =
            listOf(
                Triple("Small", 15, 11),
                Triple("Medium", 21, 15),
                Triple("Large", 27, 19),
                Triple("Huge", 61, 41),
            )
        const val MAX_BASES = 6

        /** An empty map: open ground with a base at either end. */
        fun blank(name: String, theme: String, w: Int, h: Int): MapEdit {
            val rows = MutableList(h) { ".".repeat(w) }.map { it.toCharArray() }
            val y = h / 2
            rows[y][2] = 'H'
            rows[y][w - 3] = 'H'
            rows[y][w / 2] = 'N'
            return MapEdit(name, theme, rows.map { String(it) })
        }

        /** A copy of a map to change: a built-in one, or one of the player's own. */
        fun from(m: GameMap, name: String = m.name) =
            MapEdit(
                name,
                m.theme,
                MapText.format(m),
                MapText.lands(m),
                MapText.units(m),
                MapText.sides(m),
            )
    }

    fun at(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) cells[y * w + x] else ' '

    fun rows() = (0 until h).map { y -> String(cells, y * w, w) }

    fun lands() = (0 until h).map { y -> String(cells, w * h + y * w, w) }

    /** The land a tile has been given the look of, or '.' for the map's own. */
    fun landAt(x: Int, y: Int) =
        if (x in 0 until w && y in 0 until h) cells[w * h + y * w + x] else '.'

    /**
     * Whether single tiles can be given another land's look: not on a station, whose floor is all
     * of one kind.
     */
    val canMix
        get() = theme != "station"

    fun text() = MapText.write(name, theme, rows(), lands(), unitLines(), sideLines())

    fun map(id: String = "u_edit"): GameMap =
        MapText.parse(id, name, theme, rows(), lands(), units = unitLines(), sides = sideLines())

    fun count(ch: Char) = (0 until w * h).count { cells[it] == ch }

    fun bases() = (0 until w * h).count { MapText.isBase(cells[it]) }

    /** The letters of the bases there are, in seating order. */
    fun sides() = ('A'..'F').filter { count(it) > 0 }

    private fun freeLetter() = ('A'..'F').firstOrNull { count(it) == 0 }

    private fun unitLines() = units.map { (k, u) -> "${u.side} ${u.kind} ${k % w} ${k / w}" }

    /**
     * Nothing where every side is a player's and on its own. A team is written as its first side's
     * letter.
     */
    private fun sideLines(): List<String> {
        val on = sides()
        val first = on.associateWith { s -> on.first { whoIs(it).team == whoIs(s).team } }
        return if (on.all { first[it] == it && !whoIs(it).bot }) emptyList()
        else on.map { "$it ${first[it]} ${if (whoIs(it).bot) "bot" else "player"}" }
    }

    fun unitAt(x: Int, y: Int) = if (x in 0 until w && y in 0 until h) units[y * w + x] else null

    val unitCount
        get() = units.size

    fun unitsOf(side: Char) = units.values.count { it.side == side }

    /**
     * Whether a tap changes something: not while looking round, and not in the unit list before one
     * is picked.
     */
    val paints
        get() = brush != '?' && (brush != '!' || unit != "")

    val canUndo
        get() = history.isNotEmpty()

    /**
     * Call before a stroke (a tap, or a finger dragged over several tiles), so that undo takes back
     * the whole stroke.
     */
    fun stroke() {
        refused = ""
        history.add(Triple(cells.copyOf(), HashMap(units), HashMap(who)))
        if (history.size > 80) history.removeAt(0)
    }

    fun undo(): Boolean {
        if (history.isEmpty()) return false
        val (c, u, p) = history.removeAt(history.size - 1)
        c.copyInto(cells)
        units.clear()
        units.putAll(u)
        who.clear()
        who.putAll(p)
        keepSide()
        changed = true
        return true
    }

    private fun keepSide() {
        if (count(side) == 0) side = sides().firstOrNull() ?: 'A'
    }

    /** The tile straight across the middle of the map from this one. */
    fun opposite(x: Int, y: Int): IntArray {
        val mx = Hex.planeX((w - 1) / 2, (h - 1) / 2)
        val my = Hex.planeY((h - 1) / 2)
        return Hex.fromPlane(2 * mx - Hex.planeX(x, y), 2 * my - Hex.planeY(y))
    }

    /**
     * Paints one tile with the brush, and the one opposite it if [mirror] is on. False if nothing
     * changed (same as before, off the board, or not allowed).
     */
    fun paint(x: Int, y: Int): Boolean {
        if (brush == '!') return paintUnit(x, y)
        val a = paintOne(x, y)
        if (!mirror) return a
        val o = opposite(x, y)
        return (if (o[0] != x || o[1] != y) paintOne(o[0], o[1]) else false) || a
    }

    private fun paintUnit(x: Int, y: Int): Boolean {
        val a = unitOne(x, y, side)
        if (!mirror) return a
        // the opposite one is for the side whose base is opposite this one's, or for the other side
        // where there are only two
        val base = cells.indexOf(side)
        val o = opposite(x, y)
        val b = opposite(base % w, base / w)
        val there =
            at(b[0], b[1]).takeIf { MapText.isBase(it) && it != side }
                ?: sides().singleOrNull { it != side }.takeIf { sides().size == 2 }
        val why = refused
        return (if (o[0] != x || o[1] != y) unitOne(o[0], o[1], there ?: return a) else false)
            .also { refused = why } || a
    }

    private fun unitOne(x: Int, y: Int, side: Char): Boolean {
        if (x !in 0 until w || y !in 0 until h || unit == "") return false
        val k = y * w + x
        if (unit == "-") {
            refused = ""
            if (units.remove(k) == null) return false
            changed = true
            return true
        }
        val put = Unit(unit, side)
        if (units[k] == put) return false
        refused =
            when {
                count(side) == 0 -> "Place a base first: units belong to a base"
                !MapText.fits(unit, cells[k]) ->
                    if (cells[k] == ' ') "That is off the map"
                    else if (Data.T.getValue(unit).cls == "s")
                        "Buildings go on clear ground or on a pad"
                    else "It could not stand there"
                k !in units && units.size >= MapText.MAX_UNITS ->
                    "A map can start with ${MapText.MAX_UNITS} units at most"
                else -> ""
            }
        if (refused != "") return false
        units[k] = put
        changed = true
        return true
    }

    private fun paintOne(x: Int, y: Int): Boolean {
        val before = at(x, y)
        if (!tileOne(x, y)) return false
        val now = at(x, y)
        // whatever stood there goes if it no longer can, and a base takes its side's units with it
        val k = y * w + x
        units[k]?.let { if (!MapText.fits(it.kind, now)) units.remove(k) }
        if (MapText.isBase(before)) {
            units.values.removeIf { it.side == before }
            who.remove(before)
            keepSide()
        }
        if (MapText.isBase(now) && now !in who) who[now] = Who(freeTeam(), false)
        return true
    }

    private fun tileOne(x: Int, y: Int): Boolean {
        if (x !in 0 until w || y !in 0 until h || brush == '?') return false
        if (
            brush in MapText.LAND_CHARS
        ) { // a land brush changes the look of ground that is there, and nothing else
            val k = w * h + y * w + x
            val put = if (MapText.LANDS[MapText.LAND_CHARS.indexOf(brush)] == theme) '.' else brush
            if (!canMix || cells[y * w + x] == ' ' || cells[k] == put) return false
            cells[k] = put
            changed = true
            return true
        }
        val k = y * w + x
        val was = cells[k]
        val put =
            when (brush) {
                'H' -> if (MapText.isBase(was)) return false else freeLetter() ?: return false
                'T' -> { // the other end of a gate that has only one, or else a new gate
                    if (was in '1'..'9') return false
                    ('1'..'9').firstOrNull { count(it) == 1 }
                        ?: ('1'..'9').firstOrNull { count(it) == 0 }
                        ?: return false
                }
                else -> brush
            }
        if (put == was) return false
        cells[k] = put
        changed = true
        // a gate that lost one end loses the other too: half a gate goes nowhere
        if (was in '1'..'9' && count(was) == 1 && put !in '1'..'9') cells[cells.indexOf(was)] = '.'
        if (put == ' ') cells[w * h + k] = '.'
        return true
    }

    /**
     * Takes back a stroke that painted nothing, leaving everything as it is, and why it was
     * refused.
     */
    fun takeBack() {
        val why = refused
        val was = changed
        undo()
        changed = was
        refused = why
    }

    fun saved() {
        changed = false
    }

    /** What stops this map from being played, in plain words. Empty when it is ready. */
    fun problems(): List<String> {
        val out = ArrayList<String>()
        val bases = (0 until w * h).filter { MapText.isBase(cells[it]) }
        if (bases.size < 2) out.add("A map needs at least two bases")
        val on = sides()
        if (on.size > 1 && on.map { whoIs(it).team }.distinct().size < 2)
            out.add("Every side is on the same team")
        if (on.isNotEmpty() && on.all { whoIs(it).bot })
            out.add("At least one side has to be for a player")
        for (d in '1'..'9') if (count(d) == 1)
            out.add("A gate has only one end: place its other end")
        fun walk(k: Int) = cells[k] != ' ' && cells[k] != '#' && cells[k] != '~'
        if (bases.size >= 2) { // every base must be able to drive to every other
            val seen = HashSet<Int>()
            val todo = ArrayDeque(listOf(bases[0]))
            seen.add(bases[0])
            while (todo.isNotEmpty()) {
                val k = todo.removeFirst()
                val next =
                    Hex.around(k % w, k / w)
                        .filter { it[0] in 0 until w && it[1] in 0 until h }
                        .map { it[1] * w + it[0] }
                        .toMutableList()
                if (cells[k] in '1'..'9')
                    (0 until w * h)
                        .firstOrNull { it != k && cells[it] == cells[k] }
                        ?.let { next.add(it) }
                for (n in next) if (walk(n) && seen.add(n)) todo.add(n)
            }
            if (bases.any { it !in seen })
                out.add("Ground vehicles cannot get from one base to another")
            for (i in bases.indices) for (j in i + 1 until bases.size) if (
                Hex.dist(bases[i] % w, bases[i] / w, bases[j] % w, bases[j] / w) < 5
            ) {
                out.add("Two bases are closer than five tiles")
                break
            }
        }
        return out.distinct()
    }
}

/** Where the player's own maps are kept: one text file each. */
class MapStore(private val dir: File) {
    private fun file(name: String) =
        File(
            dir,
            name
                .lowercase()
                .map { if (it.isLetterOrDigit()) it else '-' }
                .joinToString("")
                .trim('-')
                .ifEmpty { "map" } + ".map",
        )

    /** Every saved map, read and ready, by name. Files that are not maps are skipped. */
    fun all(): List<GameMap> =
        (dir.listFiles { f -> f.name.endsWith(".map") } ?: emptyArray())
            .sortedBy { it.name }
            .mapNotNull { f ->
                runCatching { MapText.read("u_" + f.name.removeSuffix(".map"), f.readText()) }
                    .getOrNull()
            }

    fun save(e: MapEdit): GameMap {
        dir.mkdirs()
        val f = file(e.name)
        f.writeText(e.text())
        e.saved()
        return MapText.read("u_" + f.name.removeSuffix(".map"), f.readText())!!
    }

    fun delete(m: GameMap) {
        File(dir, m.id.removePrefix("u_") + ".map").delete()
    }

    /**
     * Takes in a map that came from somewhere else as text (see [MapText.text]): kept under its own
     * name, or that name with a number if one of the player's maps has it already. Null if the text
     * is not a map.
     */
    fun add(text: String): GameMap? {
        val m = MapText.read("u_in", text.replace("\r", "").trim()) ?: return null
        val name = freeName(m.name.ifBlank { "Map" })
        dir.mkdirs()
        val f = file(name)
        f.writeText(
            MapText.write(
                name,
                m.theme,
                MapText.format(m),
                MapText.lands(m),
                MapText.units(m),
                MapText.sides(m),
            )
        )
        return MapText.read("u_" + f.name.removeSuffix(".map"), f.readText())
    }

    /** A name no saved map has yet: "My map", "My map 2", ... */
    fun freeName(base: String = "My map"): String {
        val taken = all().map { it.name.lowercase() }.toSet()
        if (base.lowercase() !in taken) return base
        var n = 2
        while ("$base $n".lowercase() in taken) n++
        return "$base $n"
    }
}
