package io.github.lionblaze55.countermand.core.data

import io.github.lionblaze55.countermand.core.sim.Hex

/**
 * Maps written as text, one string a row, one character a tile. Odd rows sit half a tile to the right, as on
 * the board. The campaign's own maps are written this way, and it is what the map editor will save.
 *
 *   .  open ground      #  cliff (blocks movement and sight)      ~  water (only flyers cross)
 *   t  trees (hide ground vehicles)      c  cover      o  a building pad
 *   1 to 9  a teleporter: the two tiles with the same digit are its two ends (T also works: first with second, third with fourth)
 *   H  a base           N  a power station                        space  off the map
 *   A to F  a base with its place in the seating order: A is the first seat. Bases marked H come after them.
 *
 * Every base and station gets building pads on the open tiles round it. A pad belongs to the base or station
 * it is closest to. Bases marked H are numbered in reading order.
 */
object MapText {
    fun isBase(ch: Char) = ch == 'H' || ch in 'A'..'F'
    /** The kinds of land a single tile can be given the look of, and the letter each has in a map's second grid. A station is all or nothing: its floor is built differently. */
    val LANDS = listOf("jungle", "desert", "ice", "lava"); const val LAND_CHARS = "jdil"
    /** [lands], if given, is a second grid the same shape as [rows]: a land's letter where a tile has the look of another land than the map's, anything else where it has not. */
    fun parse(id: String, name: String, theme: String, rows: List<String>, lands: List<String>? = null): GameMap {
        val h = rows.size; val w = rows.maxOf { it.length }; val t = IntArray(w * h) { Tile.OUT }
        val starts = ArrayList<IntArray>(); val nodes = ArrayList<IntArray>(); val gates = ArrayList<Int>(); val ends = HashMap<Char, ArrayList<Int>>(); val seated = ArrayList<Pair<Char, IntArray>>()
        for (y in 0 until h) for (x in 0 until w) {
            val k = y * w + x
            t[k] = when (rows[y].getOrElse(x) { ' ' }) { '.', 'H', 'N', in 'A'..'F' -> Tile.OPEN; '#' -> Tile.ROCK; '~' -> Tile.WATER; 't' -> Tile.TREES; 'c' -> Tile.COVER; 'o' -> Tile.PAD; 'T', in '1'..'9' -> Tile.TELE; else -> Tile.OUT }
            when (rows[y].getOrElse(x) { ' ' }) { 'H' -> starts.add(intArrayOf(x, y)); in 'A'..'F' -> seated.add(rows[y][x] to intArrayOf(x, y)); 'N' -> nodes.add(intArrayOf(x, y)); 'T' -> gates.add(k); in '1'..'9' -> ends.getOrPut(rows[y][x]) { ArrayList() }.add(k) }
        }
        starts.addAll(0, seated.sortedBy { it.first }.map { it.second })
        val taken = (starts + nodes).map { it[1] * w + it[0] }.toSet()
        for (p in starts + nodes) for (n in Hex.around(p[0], p[1])) if (n[0] in 0 until w && n[1] in 0 until h) { val k = n[1] * w + n[0]; if (t[k] == Tile.OPEN && k !in taken) t[k] = Tile.PAD }
        val zone = HashMap<Int, Pair<String, Int>>()
        for (k in t.indices) if (t[k] == Tile.PAD) {
            val x = k % w; val y = k / w
            val base = starts.indices.minByOrNull { Hex.dist(x, y, starts[it][0], starts[it][1]) }; val station = nodes.indices.minByOrNull { Hex.dist(x, y, nodes[it][0], nodes[it][1]) }
            val db = base?.let { Hex.dist(x, y, starts[it][0], starts[it][1]) } ?: 99; val ds = station?.let { Hex.dist(x, y, nodes[it][0], nodes[it][1]) } ?: 99
            if (minOf(db, ds) <= 3) zone[k] = if (db <= ds) "hq" to base!! else "node" to station!!
        }
        val tele = HashMap<Int, Int>(); for (i in 0 until gates.size / 2) { tele[gates[i * 2]] = gates[i * 2 + 1]; tele[gates[i * 2 + 1]] = gates[i * 2] }
        for (e in ends.values) if (e.size == 2) { tele[e[0]] = e[1]; tele[e[1]] = e[0] }
        val biome = if (lands == null || theme == "station") null else IntArray(w * h) { k -> val i = LAND_CHARS.indexOf(lands.getOrNull(k / w)?.getOrNull(k % w) ?: '.'); if (i >= 0 && LANDS[i] != theme && t[k] != Tile.OUT) i + 1 else 0 }.takeIf { b -> b.any { it != 0 } }
        return GameMap(id, name, theme, w, h, t, starts, nodes, zone, tele, biome)
    }
    /** A map's second grid, the way [parse] reads it, or null if all its land is the map's own. */
    fun lands(m: GameMap): List<String>? = m.biome?.let { b -> (0 until m.h).map { y -> String(CharArray(m.w) { x -> b[y * m.w + x].let { if (it > 0) LAND_CHARS[it - 1] else '.' } }) } }
    /** A whole map as one piece of text. */
    fun text(m: GameMap) = write(m.name, m.theme, format(m), lands(m))

    /** A map as text again, the way [parse] reads it. Pads that a base or station gets anyway are left out. */
    fun format(m: GameMap): List<String> {
        val special = HashMap<Int, Char>(); m.starts.forEachIndexed { i, it -> special[it[1] * m.w + it[0]] = if (i < 6) 'A' + i else 'H' }; m.nodes.forEach { special[it[1] * m.w + it[0]] = 'N' }
        val auto = (m.starts + m.nodes).flatMap { Hex.around(it[0], it[1]) }.filter { it[0] in 0 until m.w && it[1] in 0 until m.h }.map { it[1] * m.w + it[0] }.toSet()
        var digit = '1'; for (k in m.tele.keys.sorted()) if (k !in special) { val o = m.tele.getValue(k); special[k] = digit; special[o] = digit; digit++ }
        return (0 until m.h).map { y -> String(CharArray(m.w) { x -> val k = y * m.w + x
            special[k] ?: when (m.t[k]) { Tile.OPEN -> '.'; Tile.ROCK -> '#'; Tile.WATER -> '~'; Tile.TREES -> 't'; Tile.COVER -> 'c'; Tile.PAD -> if (k in auto) '.' else 'o'; Tile.TELE -> 'T'; else -> ' ' } }) }
    }

    /** A map as one piece of text, to keep in a file or send to another player: its name, its theme, then its rows. */
    fun write(name: String, theme: String, rows: List<String>, lands: List<String>? = null) = "name=${name.replace("\n", " ")}\ntheme=$theme\n" + rows.joinToString("\n") { it.replace(' ', '_') } +
        (if (lands != null && lands.any { r -> r.any { it in LAND_CHARS } }) "\nlands\n" + lands.joinToString("\n") else "")
    /** Reads what [write] wrote. Null if it is not a map. */
    fun read(id: String, text: String): GameMap? {
        val lines = text.lines().filter { it.isNotEmpty() }; if (lines.size < 4 || !lines[0].startsWith("name=") || !lines[1].startsWith("theme=")) return null
        val body = lines.drop(2); val cut = body.indexOf("lands")
        val rows = (if (cut < 0) body else body.take(cut)).map { it.replace('_', ' ') }; if (rows.size > 40 || rows.any { it.length > 40 }) return null
        val lands = if (cut < 0) null else body.drop(cut + 1).take(rows.size)
        return runCatching { parse(id, lines[0].substring(5).take(40), lines[1].substring(6), rows, lands) }.getOrNull()
    }

    /** The campaign's own maps. Their ids start with "c_" and they are not offered for ordinary battles. */
    val CAMPAIGN = listOf(
        // a short, open valley: your base in the west, a station in the middle, and theirs in the east, out of reach of a tank at the station
        parse("c_drill", "Proving Ground", "jungle", listOf(
            "...tt.....#......",
            "..........#......",
            "............t....",
            "......c..........",
            "..H....N......H..",
            "........c........",
            "....t............",
            ".....#....tt.....",
            ".....#...........",
        )),
    )
}
