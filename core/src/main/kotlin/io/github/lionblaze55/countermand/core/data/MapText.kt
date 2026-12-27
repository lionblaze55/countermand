package io.github.lionblaze55.countermand.core.data

import io.github.lionblaze55.countermand.core.sim.Hex

/**
 * Maps written as text, one string a row, one character a tile. Odd rows sit half a tile to the right, as on
 * the board. The campaign's own maps are written this way, and it is what the map editor will save.
 *
 *   .  open ground      #  cliff (blocks movement and sight)      ~  water (only flyers cross)
 *   t  trees (hide ground vehicles)      c  cover      o  a building pad      T  teleporter (in pairs)
 *   H  a base           N  a power station                        space  off the map
 *
 * Every base and station gets building pads on the open tiles round it. A pad belongs to the base or station
 * it is closest to. Bases are numbered in reading order: the first one is the first seat.
 */
object MapText {
    fun parse(id: String, name: String, theme: String, rows: List<String>): GameMap {
        val h = rows.size; val w = rows.maxOf { it.length }; val t = IntArray(w * h) { Tile.OUT }
        val starts = ArrayList<IntArray>(); val nodes = ArrayList<IntArray>(); val gates = ArrayList<Int>()
        for (y in 0 until h) for (x in 0 until w) {
            val k = y * w + x
            t[k] = when (rows[y].getOrElse(x) { ' ' }) { '.', 'H', 'N' -> Tile.OPEN; '#' -> Tile.ROCK; '~' -> Tile.WATER; 't' -> Tile.TREES; 'c' -> Tile.COVER; 'o' -> Tile.PAD; 'T' -> Tile.TELE; else -> Tile.OUT }
            when (rows[y].getOrElse(x) { ' ' }) { 'H' -> starts.add(intArrayOf(x, y)); 'N' -> nodes.add(intArrayOf(x, y)); 'T' -> gates.add(k) }
        }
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
        return GameMap(id, name, theme, w, h, t, starts, nodes, zone, tele)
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
