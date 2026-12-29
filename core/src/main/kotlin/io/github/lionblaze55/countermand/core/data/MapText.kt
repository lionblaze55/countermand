package io.github.lionblaze55.countermand.core.data

import io.github.lionblaze55.countermand.core.sim.Hex

/**
 * Maps written as text, one string a row, one character a tile. Odd rows sit half a tile to the
 * right, as on the board. The campaign's own maps are written this way, and it is what the map
 * editor will save.
 *
 * . open ground # cliff (blocks movement and sight) ~ water (only flyers cross) t trees (hide
 * ground vehicles) c cover o a building pad 1 to 9 a teleporter: the two tiles with the same digit
 * are its two ends (T also works: first with second, third with fourth) H a base N a power station
 * space off the map A to F a base with its place in the seating order: A is the first seat. Bases
 * marked H come after them.
 *
 * Units that are there from the start are listed after the rows, one a line: the letter of their
 * side's base, what they are, and where.
 *
 * A map made for certain teams or with sides for bots says so after that, one line a side: its
 * letter, the letter of the first side on its team, "bot" or "player", and what it starts with if
 * that is not what the rules say.
 *
 * A scenario has its story last: see [Plot]. A map with units or teams is a scenario too, one with
 * nothing in its story yet.
 *
 * Every base and station gets building pads on the open tiles round it. A pad belongs to the base
 * or station it is closest to. Where two are as close, it is the one with the shorter drive (so a
 * river counts), then the one with fewer pads of its own, and a base before a station. Bases marked
 * H are numbered in reading order.
 */
object MapText {
    fun isBase(ch: Char) = ch == 'H' || ch in 'A'..'F'

    /**
     * The kinds of land a single tile can be given the look of, and the letter each has in a map's
     * second grid. A station is all or nothing: its floor is built differently.
     */
    val LANDS = listOf("jungle", "desert", "ice", "lava")
    const val LAND_CHARS = "jdil"

    /**
     * [old]: pads are given out the way they were before ties were settled fairly, for battles that
     * began then. [lands], if given, is a second grid the same shape as [rows]: a land's letter
     * where a tile has the look of another land than the map's, anything else where it has not.
     */
    fun parse(
        id: String,
        name: String,
        theme: String,
        rows: List<String>,
        lands: List<String>? = null,
        old: Boolean = false,
        units: List<String> = emptyList(),
        sides: List<String> = emptyList(),
        story: List<String>? = null,
    ): GameMap {
        val h = rows.size
        val w = rows.maxOf { it.length }
        val t = IntArray(w * h) { Tile.OUT }
        val starts = ArrayList<IntArray>()
        val nodes = ArrayList<IntArray>()
        val gates = ArrayList<Int>()
        val ends = HashMap<Char, ArrayList<Int>>()
        val seated = ArrayList<Pair<Char, IntArray>>()
        for (y in 0 until h) for (x in 0 until w) {
            val k = y * w + x
            t[k] =
                when (rows[y].getOrElse(x) { ' ' }) {
                    '.',
                    'H',
                    'N',
                    in 'A'..'F' -> Tile.OPEN
                    '#' -> Tile.ROCK
                    '~' -> Tile.WATER
                    't' -> Tile.TREES
                    'c' -> Tile.COVER
                    'o' -> Tile.PAD
                    'T',
                    in '1'..'9' -> Tile.TELE
                    else -> Tile.OUT
                }
            when (rows[y].getOrElse(x) { ' ' }) {
                'H' -> starts.add(intArrayOf(x, y))
                in 'A'..'F' -> seated.add(rows[y][x] to intArrayOf(x, y))
                'N' -> nodes.add(intArrayOf(x, y))
                'T' -> gates.add(k)
                in '1'..'9' -> ends.getOrPut(rows[y][x]) { ArrayList() }.add(k)
            }
        }
        seated.sortBy { it.first }
        starts.addAll(0, seated.map { it.second })
        val bases = (starts + nodes).map { it[1] * w + it[0] }.toSet()
        val put = LinkedHashMap<Int, Placed>()
        for (line in units) {
            val f = line.split(' ')
            if (f.size != 4 || put.size >= MAX_UNITS) continue
            val x = f[2].toIntOrNull() ?: continue
            val y = f[3].toIntOrNull() ?: continue
            val side = seated.indexOfFirst { it.first.toString() == f[0] }
            val k = y * w + x
            if (
                side < 0 ||
                    x !in 0 until w ||
                    y !in 0 until h ||
                    k in bases ||
                    k in put ||
                    !fits(f[1], rows[y].getOrElse(x) { ' ' })
            )
                continue
            put[k] = Placed(f[1], side, x, y)
        }
        // who the sides are for. With everyone for themselves and nobody left to bots there is
        // nothing to say
        val own = sides.map { it.split(' ') }.filter { it.size in 3..4 }.associateBy { it[0] }
        fun number(letter: String?) = seated.indexOfFirst { it.first.toString() == letter }
        val teams =
            starts.indices.map { i ->
                number(own[seated.getOrNull(i)?.first?.toString()]?.get(1)).takeIf { it >= 0 } ?: i
            }
        val firsts = teams.distinct()
        val plan =
            starts.indices.map { i ->
                Side(
                    firsts.indexOf(teams[i]),
                    own[seated.getOrNull(i)?.first?.toString()]?.get(2) == "bot",
                    own[seated.getOrNull(i)?.first?.toString()]
                        ?.getOrNull(3)
                        ?.toIntOrNull()
                        ?.coerceIn(0, 9999) ?: -1,
                )
            }
        val said =
            plan.withIndex().any { (i, s) -> s.team != i || s.bot || s.energy >= 0 } &&
                plan.map { it.team }.distinct().size > 1
        val taken = (starts + nodes).map { it[1] * w + it[0] }.toSet()
        for (p in starts + nodes) for (n in Hex.around(p[0], p[1])) if (
            n[0] in 0 until w && n[1] in 0 until h
        ) {
            val k = n[1] * w + n[0]
            if (t[k] == Tile.OPEN && k !in taken) t[k] = Tile.PAD
        }
        val zone = HashMap<Int, Pair<String, Int>>()
        val tied = LinkedHashMap<Int, List<Pair<String, Int>>>()
        for (k in t.indices) if (t[k] == Tile.PAD) {
            val x = k % w
            val y = k / w
            val db = starts.map { Hex.dist(x, y, it[0], it[1]) }
            val ds = nodes.map { Hex.dist(x, y, it[0], it[1]) }
            val near = minOf(db.minOrNull() ?: 99, ds.minOrNull() ?: 99)
            if (near > 3) continue
            val all =
                db.indices.filter { db[it] == near }.map { "hq" to it } +
                    ds.indices.filter { ds[it] == near }.map { "node" to it }
            if (old || all.size == 1) zone[k] = all[0] else tied[k] = all
        }
        // the ties are settled after the rest, by what is the same for every side, and not by which
        // comes first on the map
        val count = zone.values.groupingBy { it }.eachCount()
        for ((k, all) in tied) {
            val far = drive(t, w, h, k)
            zone[k] =
                all.minWith(
                    compareBy(
                        {
                            (if (it.first == "hq") starts else nodes)[it.second].let { p ->
                                Hex.around(p[0], p[1])
                                    .filter { n -> n[0] in 0 until w && n[1] in 0 until h }
                                    .minOfOrNull { n -> far[n[1] * w + n[0]] } ?: 999
                            }
                        },
                        { count[it] ?: 0 },
                    )
                )
        }
        val tele = HashMap<Int, Int>()
        for (i in 0 until gates.size / 2) {
            tele[gates[i * 2]] = gates[i * 2 + 1]
            tele[gates[i * 2 + 1]] = gates[i * 2]
        }
        for (e in ends.values) if (e.size == 2) {
            tele[e[0]] = e[1]
            tele[e[1]] = e[0]
        }
        val biome =
            if (lands == null || theme == "station") null
            else
                IntArray(w * h) { k ->
                        val i = LAND_CHARS.indexOf(lands.getOrNull(k / w)?.getOrNull(k % w) ?: '.')
                        if (i >= 0 && LANDS[i] != theme && t[k] != Tile.OUT) i + 1 else 0
                    }
                    .takeIf { b -> b.any { it != 0 } }
        val m =
            GameMap(
                id,
                name,
                theme,
                w,
                h,
                t,
                starts,
                nodes,
                zone,
                tele,
                biome,
                old,
                put.values.toList(),
                if (said) plan else emptyList(),
            )
        return if (story != null || m.units.isNotEmpty() || said)
            m.with(plot = Plot.read(story ?: emptyList(), m))
        else m
    }

    /** The largest map there can be, in tiles either way, and the most units it can start with. */
    const val MAX_SIZE = 64
    const val MAX_UNITS = 90
    /** Everything that can be placed on a map to be there from the start: all that can be built. */
    val UNITS
        get() = (Data.VEHICLE_GROUPS + Data.STRUCTURE_GROUPS).flatMap { it.second }

    /**
     * Whether a unit can stand on a tile when the battle begins: buildings on clear ground,
     * vehicles where they could also go.
     */
    fun fits(kind: String, tile: Char): Boolean {
        if (kind !in UNITS) return false
        val c = Data.T.getValue(kind).cls
        return tile == '.' ||
            tile == 'o' ||
            (c != "s" && (tile == 't' || tile == 'c')) ||
            (c == "a" && tile == '~')
    }

    /** The same for a tile of a map that has been read. */
    fun fits(kind: String, tile: Int) =
        fits(
            kind,
            when (tile) {
                Tile.OPEN,
                Tile.PAD -> '.'
                Tile.TREES,
                Tile.COVER -> 't'
                Tile.WATER -> '~'
                else -> ' '
            },
        )

    /** A map's units the way [parse] reads them. */
    fun units(m: GameMap) = m.units.map { "${'A' + it.side} ${it.kind} ${it.x} ${it.y}" }

    /** Who a map's sides are for, the way [parse] reads it. */
    fun sides(m: GameMap) =
        m.sides.mapIndexed { i, s ->
            "${'A' + i} ${'A' + m.sides.indexOfFirst { it.team == s.team }} ${if (s.bot) "bot" else "player"}" +
                if (s.energy >= 0) " ${s.energy}" else ""
        }

    /** How far a ground vehicle drives from a tile to every other; 999 where it can't. */
    private fun drive(t: IntArray, w: Int, h: Int, from: Int): IntArray {
        val d = IntArray(w * h) { 999 }
        d[from] = 0
        val todo = ArrayDeque(listOf(from))
        while (todo.isNotEmpty()) {
            val k = todo.removeFirst()
            for (n in Hex.around(k % w, k / w)) if (n[0] in 0 until w && n[1] in 0 until h) {
                val j = n[1] * w + n[0]
                if (d[j] == 999 && t[j] != Tile.OUT && t[j] != Tile.ROCK && t[j] != Tile.WATER) {
                    d[j] = d[k] + 1
                    todo.add(j)
                }
            }
        }
        return d
    }

    /** A map's second grid, the way [parse] reads it, or null if all its land is the map's own. */
    fun lands(m: GameMap): List<String>? =
        m.biome?.let { b ->
            (0 until m.h).map { y ->
                String(
                    CharArray(m.w) { x ->
                        b[y * m.w + x].let { if (it > 0) LAND_CHARS[it - 1] else '.' }
                    }
                )
            }
        }

    /** A whole map as one piece of text. */
    fun text(m: GameMap) =
        write(
            m.name,
            m.theme + (if (m.old) OLD else ""),
            format(m),
            lands(m),
            units(m),
            sides(m),
            m.plot?.lines(),
        )

    /** After the theme in a map's text: its pads are given out the old way. */
    private const val OLD = "!"

    /** Marks the text of a map that a battle from before the change is being played on. */
    fun asOld(text: String) =
        text.lines().joinToString("\n") {
            if (it.startsWith("theme=") && !it.endsWith(OLD)) it + OLD else it
        }

    /**
     * A map as text again, the way [parse] reads it. Pads that a base or station gets anyway are
     * left out.
     */
    fun format(m: GameMap): List<String> {
        val special = HashMap<Int, Char>()
        m.starts.forEachIndexed { i, it ->
            special[it[1] * m.w + it[0]] = if (i < 6) 'A' + i else 'H'
        }
        m.nodes.forEach { special[it[1] * m.w + it[0]] = 'N' }
        val auto =
            (m.starts + m.nodes)
                .flatMap { Hex.around(it[0], it[1]) }
                .filter { it[0] in 0 until m.w && it[1] in 0 until m.h }
                .map { it[1] * m.w + it[0] }
                .toSet()
        var digit = '1'
        for (k in m.tele.keys.sorted()) if (k !in special) {
            val o = m.tele.getValue(k)
            special[k] = digit
            special[o] = digit
            digit++
        }
        return (0 until m.h).map { y ->
            String(
                CharArray(m.w) { x ->
                    val k = y * m.w + x
                    special[k]
                        ?: when (m.t[k]) {
                            Tile.OPEN -> '.'
                            Tile.ROCK -> '#'
                            Tile.WATER -> '~'
                            Tile.TREES -> 't'
                            Tile.COVER -> 'c'
                            Tile.PAD -> if (k in auto) '.' else 'o'
                            Tile.TELE -> 'T'
                            else -> ' '
                        }
                }
            )
        }
    }

    /**
     * A map as one piece of text, to keep in a file or send to another player: its name, its theme,
     * its rows, and what only some maps have, each under its heading. A map with units always has
     * its lands written too: 3.3.0 and older then read the map and leave the units out.
     */
    fun write(
        name: String,
        theme: String,
        rows: List<String>,
        lands: List<String>? = null,
        units: List<String> = emptyList(),
        sides: List<String> = emptyList(),
        story: List<String>? = null,
    ): String {
        val mixed = lands != null && lands.any { r -> r.any { it in LAND_CHARS } }
        return (listOf("name=${name.replace("\n", " ")}", "theme=$theme") +
                rows.map { it.replace(' ', '_') } +
                (if (mixed || units.isNotEmpty() || sides.isNotEmpty() || story != null)
                    listOf("lands") + (lands ?: rows.map { ".".repeat(it.length) })
                else emptyList()) +
                (if (units.isNotEmpty()) listOf("units") + units else emptyList()) +
                (if (sides.isNotEmpty()) listOf("sides") + sides else emptyList()) +
                (if (story != null) listOf("story") + story else emptyList()))
            .joinToString("\n")
    }

    private val PARTS = setOf("lands", "units", "sides", "story")

    /** Reads what [write] wrote. Null if it is not a map. */
    fun read(id: String, text: String): GameMap? {
        val lines = text.lines().filter { it.isNotEmpty() }
        if (lines.size < 4 || !lines[0].startsWith("name=") || !lines[1].startsWith("theme="))
            return null
        val body = lines.drop(2)
        fun part(name: String) =
            body.indexOf(name).let { i ->
                if (i < 0) emptyList() else body.drop(i + 1).takeWhile { it !in PARTS }
            }
        val rows = body.takeWhile { it !in PARTS }.map { it.replace('_', ' ') }
        if (rows.size > MAX_SIZE || rows.any { it.length > MAX_SIZE }) return null
        return runCatching {
                parse(
                    id,
                    lines[0].substring(5).take(40),
                    lines[1].substring(6).removeSuffix(OLD),
                    rows,
                    part("lands").takeIf { it.isNotEmpty() },
                    lines[1].endsWith(OLD),
                    part("units"),
                    part("sides"),
                    part("story").takeIf { "story" in body },
                )
            }
            .getOrNull()
    }

    /**
     * The campaign's own maps. Their ids start with "c_" and they are not offered for ordinary
     * battles.
     */
    val CAMPAIGN =
        listOf(
            // a short, open valley: your base in the west, a station in the middle, and theirs in
            // the east, out of reach of a tank at the station
            parse(
                "c_drill",
                "Proving Ground",
                "jungle",
                listOf(
                    "...tt.....#......",
                    "..........#......",
                    "............t....",
                    "......c..........",
                    "..H....N......H..",
                    "........c........",
                    "....t............",
                    ".....#....tt.....",
                    ".....#...........",
                ),
            )
        )
}
