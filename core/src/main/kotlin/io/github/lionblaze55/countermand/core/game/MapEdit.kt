package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.sim.Hex

/**
 * One thing the editor can paint: the character it writes into the map's text, and what to call it.
 */
class Brush(val ch: Char, val name: String)

/**
 * A map being made or changed: the land and nothing else. Who plays on it, and what stands there
 * from the start, is a scenario's business ([SceneEdit]). It is kept as text, one character a tile
 * (see [MapText]), and every change goes through [paint], so there is one place that knows the
 * rules: at most six bases, teleporters in pairs, and nothing painted over by accident that cannot
 * be taken back with [undo].
 */
class MapEdit(
    name: String,
    var theme: String,
    rows: List<String>,
    lands: List<String>? = null,
    /** The scenario whose land this is, while it is being changed for that. */
    val scene: SceneEdit? = null,
) : Edit(name, rows.maxOf { it.length }, rows.size) {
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

    // every base keeps a letter of its own, so that its side stays the same side whatever happens
    // to
    // the other bases
    init {
        for (k in 0 until w * h) if (cells[k] == 'H') freeLetter()?.let { cells[k] = it }
        // half a gate, from work that was kept before it had its other end
        for (k in 0 until w * h) if (cells[k] == 'T') cells[k] = '.'
    }

    /** What a tap paints. '?' is the hand: it paints nothing, so one finger moves the view. */
    var brush = '?'

    companion object {
        val BRUSHES =
            listOf(
                Brush('?', "Look"),
                Brush('.', "Ground"),
                Brush('#', "Cliff"),
                Brush('~', "Water"),
                Brush(LAVA, "Lava"),
                Brush('t', "Trees"),
                Brush('c', "Cover"),
                Brush('o', "Pad"),
                Brush('H', "Base"),
                Brush('N', "Station"),
                Brush('T', "Gate"),
                Brush(' ', "Off map"),
            )
        /** Paints a water tile and the lava land that makes it lava. In a map's text it is both. */
        const val LAVA = '*'
        val THEMES = listOf("jungle", "desert", "ice", "lava", "station")
        /**
         * Brushes that change what a tile looks like and nothing else: one for each kind of land
         * that can be mixed into a map. A lava map's dark ground is Ash here, so that nobody takes
         * it for the lava itself.
         */
        val LANDS =
            MapText.LANDS.mapIndexed { i, n ->
                Brush(
                    MapText.LAND_CHARS[i],
                    if (n == "lava") "Ash" else n.replaceFirstChar { it.uppercase() },
                )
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

        /** The land of a map to change: a built-in one's, or one of the player's own. */
        fun from(m: GameMap, name: String = m.name, scene: SceneEdit? = null) =
            MapEdit(name, m.theme, MapText.format(m), MapText.lands(m), scene)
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

    override fun text() = MapText.write(name, theme, rows(), lands())

    override fun map(id: String): GameMap = MapText.parse(id, name, theme, rows(), lands())

    fun count(ch: Char) = (0 until w * h).count { cells[it] == ch }

    fun bases() = (0 until w * h).count { MapText.isBase(cells[it]) }

    /** The letters of the bases there are, in seating order. */
    fun sides() = ('A'..'F').filter { count(it) > 0 }

    private fun freeLetter() = ('A'..'F').firstOrNull { count(it) == 0 }

    override fun teams() = sides().indices.toList()

    override val paints
        get() = brush != '?'

    override fun keep(): Any = cells.copyOf()

    override fun put(back: Any) {
        (back as CharArray).copyInto(cells)
    }

    /**
     * Paints one tile with the brush, and the one opposite it if [mirror] is on. False if nothing
     * changed (same as before, off the board, or not allowed).
     */
    override fun paint(x: Int, y: Int): Boolean {
        val a = tileOne(x, y)
        if (!mirror) return a
        val o = opposite(x, y)
        return (if (o[0] != x || o[1] != y) tileOne(o[0], o[1]) else false) || a
    }

    private fun tileOne(x: Int, y: Int): Boolean {
        if (x !in 0 until w || y !in 0 until h || brush == '?') return false
        if (brush in MapText.LAND_CHARS) {
            // a land brush changes the look of ground that is there, and nothing else
            val k = w * h + y * w + x
            val put = if (MapText.LANDS[MapText.LAND_CHARS.indexOf(brush)] == theme) '.' else brush
            if (!canMix || cells[y * w + x] == ' ' || cells[k] == put) return false
            cells[k] = put
            changed = true
            return true
        }
        val k = y * w + x
        val was = cells[k]
        val land = cells[w * h + k]
        val put =
            when (brush) {
                LAVA -> '~'
                'H' -> if (MapText.isBase(was)) return false else freeLetter() ?: return false
                'T' -> { // the other end of a gate that has only one, or else a new gate
                    if (was in '1'..'9') return false
                    ('1'..'9').firstOrNull { count(it) == 1 }
                        ?: ('1'..'9').firstOrNull { count(it) == 0 }
                        ?: return false
                }
                else -> brush
            }
        // water is lava where the land is, so each of the two brushes sees to the land as well; and
        // what it put there goes again with the lava or the water
        val hot = if (theme == "lava") '.' else 'l'
        val cold = if (theme == "lava") 'd' else '.'
        val under =
            when {
                brush == LAVA -> hot
                brush == '~' -> if (land == 'l' || land == hot) cold else land
                put == ' ' || was == '~' && (land == hot || land == cold) -> '.'
                else -> land
            }
        if (put == was && under == land) return false
        cells[k] = put
        cells[w * h + k] = under
        changed = true
        // a gate that lost one end loses the other too: half a gate goes nowhere
        if (was in '1'..'9' && count(was) == 1 && put !in '1'..'9') cells[cells.indexOf(was)] = '.'
        return true
    }

    override fun problems(): List<String> {
        val out = ArrayList<String>()
        val bases = (0 until w * h).filter { MapText.isBase(cells[it]) }
        if (bases.size < 2) out.add("A map needs at least two bases")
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
