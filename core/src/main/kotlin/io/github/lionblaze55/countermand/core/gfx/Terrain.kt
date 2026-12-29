/*
 * The battlefield: ground, cliffs, water, scenery, and the fog of war that is painted over all of them.
 * Everything here is worked out from the map, so a map made in the editor gets its landscape the same way a
 * built-in one does.
 */
package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.sim.Hex
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The colours and light of one kind of landscape. */
class Theme(
    val sky: Int,
    val fog: Int,
    val sun: Int,
    val sunI: Float,
    val amb: Int,
    val gnd: Int,
    val a: Int,
    val b: Int,
    val c: Int,
    val rock: Int,
    val top: Int,
    val water: Int,
    val bed: Int,
    val hard: Boolean,
)

/** World units per tile. */
const val S = 2.5f

/** A position on the map's plane (see Hex) as a world coordinate. */
fun wx(v: Float) = (v + 0.5f) * S

fun wx(v: Double) = ((v + 0.5) * S).toFloat()

class Terrain(val map: GameMap, val quality: Int) {
    companion object {
        const val MARGIN = 8 // scenery tiles around the playable map
        const val RES = 4 // fog texture detail per tile
        const val DEEP = -7.0 // how far down a station's pits and edges go
        // the landscape is built in blocks this many tiles across, so that only those in view are
        // drawn and only those changed are built again
        const val BLOCK = 10
        val THEMES =
            mapOf(
                "desert" to
                    Theme(
                        0xd9b48a,
                        0xc99a6c,
                        0xfff0d2,
                        3.1f,
                        0x9db4d8,
                        0x8a5a34,
                        0xa87a50,
                        0x946542,
                        0xbf9466,
                        0x8d5238,
                        0xb58258,
                        0x2d7f8f,
                        0x6b4a30,
                        false,
                    ),
                "ice" to
                    Theme(
                        0xb5cde0,
                        0xa6c2d8,
                        0xfff4e2,
                        2.7f,
                        0xa8c8f0,
                        0x708aa8,
                        0xa9bfd0,
                        0x8fabc2,
                        0xc6d6e2,
                        0x60778f,
                        0xcfdde8,
                        0x1f6fa0,
                        0x476a86,
                        false,
                    ),
                "jungle" to
                    Theme(
                        0x9fc0a8,
                        0x7fa58c,
                        0xffefc6,
                        2.8f,
                        0x9fc8c0,
                        0x3f5a36,
                        0x5c7a3e,
                        0x4b6a37,
                        0x7a8f4c,
                        0x59604f,
                        0x64823f,
                        0x3fa593,
                        0x3d4a30,
                        false,
                    ),
                "lava" to
                    Theme(
                        0x3a2320,
                        0x3b201b,
                        0xffd9b8,
                        3.4f,
                        0xb096a4,
                        0x6a3528,
                        0x6f6162,
                        0x5b4f52,
                        0x84706b,
                        0x4a4248,
                        0x7a6a6a,
                        0xff5a14,
                        0x5a1c0a,
                        false,
                    ),
                "station" to
                    Theme(
                        0x0d1420,
                        0x101a29,
                        0xe8f1ff,
                        2.8f,
                        0x7f9cc8,
                        0x2a3548,
                        0x66717f,
                        0x5b6573,
                        0x73808f,
                        0x4a5564,
                        0x7c8a9a,
                        0x050a14,
                        0x080c16,
                        true,
                    ),
            )

        /** The colour of a map's water, where it is not lava. A lava map has the desert's. */
        fun water(theme: String) =
            THEMES.getValue(if (theme in THEMES && theme != "lava") theme else "desert").water

        // cheap repeatable noise
        fun h2(x: Double, y: Double): Double {
            val n = sin(x * 127.1 + y * 311.7) * 43758.5453
            return n - floor(n)
        }

        fun vn(x: Double, y: Double): Double {
            val i = floor(x)
            val j = floor(y)
            var u = x - i
            var v = y - j
            u = u * u * (3 - 2 * u)
            v = v * v * (3 - 2 * v)
            return (h2(i, j) * (1 - u) + h2(i + 1, j) * u) * (1 - v) +
                (h2(i, j + 1) * (1 - u) + h2(i + 1, j + 1) * u) * v
        }

        fun fbm(x: Double, y: Double) =
            vn(x, y) * 0.55 + vn(x * 2.1 + 7, y * 2.1) * 0.3 + vn(x * 4.3, y * 4.3 + 3) * 0.15

        fun sm(a: Double, b: Double, v0: Double): Double {
            val v = min(1.0, max(0.0, (v0 - a) / (b - a)))
            return v * v * (3 - 2 * v)
        }
    }

    val th = THEMES[map.theme] ?: THEMES.getValue("jungle")
    private val theme = if (map.theme in THEMES) map.theme else "jungle"
    val w = map.w
    val h = map.h
    /**
     * Whether single tiles have the look of other kinds of land than the map's own. Light, sky and
     * the colour of the water stay the map's.
     */
    private val mixed = map.biome != null && !th.hard

    private fun landAt(c: Int, r: Int) =
        if (mixed && c >= 0 && r >= 0 && c < w && r < h)
            map.land(r * w + c).let { if (it in THEMES && it != "station") it else theme }
        else theme

    private val palettes = HashMap<String, Array<Rgb>>()

    init {
        for ((land, t) in THEMES) palettes[land] =
            arrayOf(
                Rgb.hex(t.a),
                Rgb.hex(t.b),
                Rgb.hex(t.c),
                Rgb.hex(t.rock),
                Rgb.hex(t.top),
                Rgb.hex(t.bed),
            )
    }

    private fun palette(land: String) = palettes.getValue(land)

    /**
     * The six ground colours at a plane position. Where two kinds of land meet they run into each
     * other over a ragged strip, so the seam does not follow the tiles' edges.
     */
    private fun colours(x0: Double, y0: Double): Array<Rgb> {
        if (!mixed) return palette(theme)
        val x = x0 + (fbm(x0 * 1.7, y0 * 1.7) - 0.5) * 0.45
        val y = y0 + (fbm(x0 * 1.7 + 40, y0 * 1.7) - 0.5) * 0.45
        val t = Hex.fromPlane(x, y)
        val acc = FloatArray(18)
        var sum = 0f
        fun add(q: Int, k: Int) {
            val dx = Hex.planeX(q, k) - x
            val dy = Hex.planeY(k) - y
            val wt = max(0.0, 1.05 - sqrt(dx * dx + dy * dy))
            val v = (wt * wt * wt * wt).toFloat()
            if (v <= 0f) return
            val p = palette(landAt(q, k))
            sum += v
            for (i in 0 until 6) {
                acc[i * 3] += p[i].r * v
                acc[i * 3 + 1] += p[i].g * v
                acc[i * 3 + 2] += p[i].b * v
            }
        }
        add(t[0], t[1])
        for (n in Hex.around(t[0], t[1])) add(n[0], n[1])
        return if (sum <= 0f) palette(theme)
        else Array(6) { Rgb(acc[it * 3] / sum, acc[it * 3 + 1] / sum, acc[it * 3 + 2] / sum) }
    }

    /**
     * One block of the landscape. Ground and scenery are triangles: 9 numbers a corner (position,
     * normal, colour). The first [cast] corners of the scenery throw shadows.
     */
    class Block(val ground: FloatArray, val scenery: FloatArray, val cast: Int)

    private val W = w + MARGIN * 2
    private val H = ceil(h * Hex.ROW).toInt() + MARGIN * 2
    /** How many blocks there are, across and down. */
    val across = (W + BLOCK - 1) / BLOCK
    val down = (H + BLOCK - 1) / BLOCK
    val blocks = across * down

    /** The block a plane position is in. */
    private fun blockAt(x: Double, y: Double) =
        ((floor(y).toInt() + MARGIN) / BLOCK).coerceIn(0, down - 1) * across +
            ((floor(x).toInt() + MARGIN) / BLOCK).coerceIn(0, across - 1)

    /**
     * Where a block is in the world, with room for what sticks out of it: least x, least z, most x,
     * most z.
     */
    fun box(b: Int): FloatArray {
        val x = b % across * BLOCK - MARGIN - 1.5
        val y = b / across * BLOCK - MARGIN - 1.5
        return floatArrayOf(wx(x), wx(y), wx(x + BLOCK + 3), wx(y + BLOCK + 3))
    }

    /** The blocks that look different on this map than on [old], or null if everything does. */
    fun changedFrom(old: Terrain): Set<Int>? {
        if (
            old.w != w ||
                old.h != h ||
                old.map.theme != map.theme ||
                old.quality != quality ||
                old.round != round
        )
            return null
        val out = HashSet<Int>()
        for (r in 0 until h) for (c in 0 until w) {
            val k = r * w + c
            if (map.t[k] == old.map.t[k] && map.land(k) == old.map.land(k)) continue
            val far =
                if (c < 2 || r < 2 || c >= w - 2 || r >= h - 2) MARGIN + 3
                else 3 // a river at the edge runs on past it
            var y = r * Hex.ROW - far
            while (true) {
                var x = c - far.toDouble()
                while (true) {
                    out.add(blockAt(x, y))
                    if (x >= c + far + 1) break
                    x = min(x + BLOCK, c + far + 1.0)
                }
                if (y >= r * Hex.ROW + far) break
                y = min(y + BLOCK, r * Hex.ROW + far)
            }
        }
        return out
    }

    /** Builds some of the blocks, several at a time where the device can. */
    fun build(which: Collection<Int>): Map<Int, Block> {
        val out = java.util.concurrent.ConcurrentHashMap<Int, Block>()
        val todo = java.util.concurrent.ConcurrentLinkedQueue(which)
        var failed: Throwable? = null
        fun work() {
            try {
                while (true) {
                    val b = todo.poll() ?: return
                    out[b] = block(b)
                }
            } catch (e: Throwable) {
                failed = e
            }
        }
        val more =
            List(min(Runtime.getRuntime().availableProcessors(), which.size).coerceAtMost(6) - 1) {
                kotlin.concurrent.thread { work() }
            }
        work()
        more.forEach { it.join() }
        failed?.let { throw it }
        return out
    }

    private fun block(b: Int): Block {
        val x0 = b % across * BLOCK
        val y0 = b / across * BLOCK
        val (s, n) = buildScenery(b)
        return Block(
            if (th.hard) buildDecks(b)
            else
                buildGround(
                    if (quality > 0) 5 else 3,
                    x0,
                    y0,
                    min(x0 + BLOCK, W),
                    min(y0 + BLOCK, H),
                ),
            s,
            n,
        )
    }

    private val hasLava = map.t.indices.any { map.lava(it) }
    /** Whether anything flows. A station's pits are empty unless there is lava in them. */
    val hasWater = hasLava || map.t.any { it == Tile.WATER } && !th.hard

    // fog of war: a small picture laid over the map. Red is how well a tile is seen, green is
    // whether it is on the map at all, and blue is whether what flows there is lava.
    val fogW = ceil((w + 2) * RES.toDouble()).toInt()
    val fogH = ceil((h * Hex.ROW + 1.2) * RES).toInt()
    val fogPixels: ByteBuffer = Buffers.bytes(fogW * fogH * 4)
    private val fogMap = IntArray(fogW * fogH)
    private val fogNow = FloatArray(w * h)

    fun ok(c: Int, r: Int) = c >= 0 && r >= 0 && c < w && r < h && map.t[r * w + c] != Tile.OUT

    fun code(c: Int, r: Int) = if (ok(c, r)) map.t[r * w + c] else Tile.OUT

    /** Like code, but rivers and seas carry on past the edge of the map. */
    private fun spill(c: Int, r: Int): Int {
        val k = code(c, r)
        if (k != Tile.OUT) return k
        val b = min(h - 1, max(0, r))
        val a = min(w - 1 - (b and 1), max(0, c))
        return if (code(a, b) == Tile.WATER) Tile.WATER else Tile.OUT
    }

    /**
     * Whether what flows at a plane position is lava. A bank or a deck goes by the nearest tile
     * that has something flowing on it, so that lava reaches right up to it.
     */
    private fun lavaAt(x: Double, y: Double): Boolean {
        val t = Hex.fromPlane(x, y)
        fun flows(c: Int, r: Int) = (if (th.hard) code(c, r) else spill(c, r)) == Tile.WATER
        fun hot(c: Int, r: Int): Boolean {
            val b = r.coerceIn(0, h - 1)
            return map.lava(b * w + c.coerceIn(0, w - 1 - (b and 1)))
        }
        if (flows(t[0], t[1])) return hot(t[0], t[1])
        if (th.hard && !ok(t[0], t[1])) return false
        return Hex.around(t[0], t[1])
            .filter { flows(it[0], it[1]) }
            .minByOrNull { hypot(Hex.planeX(it[0], it[1]) - x, Hex.planeY(it[1]) - y) }
            ?.let { hot(it[0], it[1]) } == true
    }

    /** How much of a tile type surrounds a plane position, with ragged borders on natural maps. */
    private fun mask(type: Int, x0: Double, y0: Double, spill: Boolean = false): Double {
        var x = x0
        var y = y0
        if (!th.hard) {
            x += (fbm(x * 1.7, y * 1.7) - 0.5) * 0.4
            y += (fbm(x * 1.7 + 40, y * 1.7) - 0.5) * 0.4
        }
        val t = Hex.fromPlane(x, y)
        var a = 0.0
        var b = 0.0
        fun add(q: Int, k: Int) {
            val dx = Hex.planeX(q, k) - x
            val dy = Hex.planeY(k) - y
            val wt = max(0.0, 1.05 - sqrt(dx * dx + dy * dy))
            val v = wt * wt
            b += v
            if ((if (spill) spill(q, k) else code(q, k)) == type) a += v
        }
        add(t[0], t[1])
        for (n in Hex.around(t[0], t[1])) add(n[0], n[1])
        return a / b
    }

    /** Whether the map is one big hexagon, with nothing in its corners. */
    private val round =
        w == h &&
            w % 2 == 1 &&
            listOf(0, w - 2, (h - 1) * w, h * w - 2).all { map.t[it] == Tile.OUT } &&
            map.t[h / 2 * w] != Tile.OUT

    /** How far outside the map a plane position is, in tiles. */
    private fun beyond(x: Double, y: Double): Double {
        if (round) {
            val dy = (y - Hex.planeY(h / 2)) / Hex.ROW
            val dx = x - Hex.planeX(w / 2, h / 2) - dy / 2
            return max(abs(dx), max(abs(dy), abs(dx + dy))) - w / 2 - 0.5
        }
        return max(max(-0.5 - x, x - w + 0.5), max(-0.5 - y, y - (h - 1) * Hex.ROW - 0.5))
    }

    /**
     * How far a plane position is from a tile's middle, measured so that the tile's whole edge is
     * at 0.5.
     */
    private fun off(c: Int, r: Int, x: Double, y: Double): Double {
        val dx = abs(Hex.planeX(c, r) - x)
        val dy = abs(Hex.planeY(r) - y)
        return max(dx, dx * 0.5 + dy * Hex.ROW)
    }

    /**
     * How firmly a plane position sits on a building pad or a teleporter. They need level ground
     * whatever is next to them, or a cliff creeps over the pad and a pad beside water hangs off the
     * bank: 1 on the tile, 0 a little way off it.
     */
    private fun level(x: Double, y: Double): Double {
        val t = Hex.fromPlane(x, y)
        var best = 0.0
        fun see(c: Int, r: Int) {
            val k = code(c, r)
            if (k == Tile.PAD || k == Tile.TELE)
                best = max(best, 1 - sm(0.5, 0.78, off(c, r, x, y)))
        }
        see(t[0], t[1])
        for (n in Hex.around(t[0], t[1])) see(n[0], n[1])
        return best
    }

    /**
     * A station tile's height. Decks are level, bulkheads stand up in blocks, and where there is no
     * deck there is a long drop.
     */
    private fun deck(c: Int, r: Int): Double =
        when (code(c, r)) {
            Tile.ROCK -> 1.5 + 0.45 * h2(c * 3.0 + 1, r * 5.0)
            Tile.WATER,
            Tile.OUT -> DEEP
            else -> 0.0
        }

    /** Ground height at a plane position. */
    fun height(x: Double, y: Double): Double {
        if (th.hard) {
            val t = Hex.fromPlane(x, y)
            return deck(t[0], t[1])
        }
        var z = (fbm(x * 0.55, y * 0.55) - 0.5) * 0.2
        val r = mask(Tile.ROCK, x, y)
        val q = mask(Tile.WATER, x, y, true)
        val out = beyond(x, y)
        // a cliff starts at its own tile's edge and a bank at the water's, so neither takes much of
        // the tile beside it
        val n = fbm(x * 0.9 + 9, y * 0.9)
        z += sm(0.43, 0.64, r) * (1.4 + n * 0.9) + sm(0.72, 0.93, r) * (0.6 + n * 0.9)
        z -= sm(0.36, 0.7, q) * 1
        if (out > 0)
            z +=
                (sm(0.8, 6.0, out) * (1 + fbm(x * 0.35, y * 0.35 + 5) * 5) +
                    sm(0.3, 0.8, out) * 0.4 * fbm(x, y)) * (1 - sm(0.2, 0.6, q))
        return z * (1 - level(x, y))
    }

    /** Ground height at a world position. */
    fun h(X: Float, Z: Float) = height(X / S - 0.5, Z / S - 0.5).toFloat()

    init {
        for (y in 0 until fogH) for (x in 0 until fogW) {
            val t = Hex.fromPlane((x + 0.5) / RES - 1, (y + 0.5) / RES - 1)
            val i = if (ok(t[0], t[1])) t[1] * w + t[0] else -1
            fogMap[y * fogW + x] = i
            fogPixels.put((y * fogW + x) * 4 + 1, (if (i < 0) 0 else 255).toByte())
            if (hasLava && lavaAt((x + 0.5) / RES - 1, (y + 0.5) / RES - 1))
                fogPixels.put((y * fogW + x) * 4 + 2, 255.toByte())
        }
    }

    private fun buildGround(N: Int, x0: Int, y0: Int, x1: Int, y1: Int): FloatArray {
        val row = (x1 - x0) * N + 1
        val grid = FloatArray(row * ((y1 - y0) * N + 1) * 3)
        // corners pushed off the grid a little so the ground doesn't look like graph paper
        for (j in y0 * N..y1 * N) for (i in x0 * N..x1 * N) {
            var x = i.toDouble() / N - MARGIN
            var y = j.toDouble() / N - MARGIN
            // ...but less so on banks and cliff faces, where a corner out of place makes a spike or
            // a slit
            val edge =
                max(
                    sm(0.2, 0.4, mask(Tile.ROCK, x, y)) * sm(0.9, 0.7, mask(Tile.ROCK, x, y)),
                    sm(0.15, 0.35, mask(Tile.WATER, x, y, true)) *
                        sm(0.9, 0.7, mask(Tile.WATER, x, y, true)),
                )
            val push = 0.5 / N * (1 - 0.75 * edge)
            x += (h2(i.toDouble(), j.toDouble()) - 0.5) * push
            y += (h2(i + 50.0, j.toDouble()) - 0.5) * push
            val k = ((j - y0 * N) * row + i - x0 * N) * 3
            grid[k] = wx(x)
            grid[k + 1] = height(x, y).toFloat()
            grid[k + 2] = wx(y)
        }
        val out = FloatArray((x1 - x0) * N * (y1 - y0) * N * 2 * 27)
        var o = 0
        fun tri(a: Int, b: Int, d: Int) {
            val ux = grid[b] - grid[a]
            val uy = grid[b + 1] - grid[a + 1]
            val uz = grid[b + 2] - grid[a + 2]
            val vx = grid[d] - grid[a]
            val vy = grid[d + 1] - grid[a + 1]
            val vz = grid[d + 2] - grid[a + 2]
            var nx = uy * vz - uz * vy
            var ny = uz * vx - ux * vz
            var nz = ux * vy - uy * vx
            val l = sqrt(nx * nx + ny * ny + nz * nz).let { if (it == 0f) 1f else it }
            nx /= l
            ny /= l
            nz /= l
            val cx = (grid[a] + grid[b] + grid[d]) / 3.0 / S - 0.5
            val cy = (grid[a + 2] + grid[b + 2] + grid[d + 2]) / 3.0 / S - 0.5
            val y = (grid[a + 1] + grid[b + 1] + grid[d + 1]) / 3.0
            val n = fbm(cx * 0.8, cy * 0.8)
            val n2 = h2(cx * 3, cy * 3)
            val pal = colours(cx, cy)
            val A = pal[0]
            val B = pal[1]
            val C = pal[2]
            val R = pal[3]
            val T = pal[4]
            val D = pal[5]
            var c =
                A.mix(B, sm(0.35, 0.65, n).toFloat())
                    .mix(C, (sm(0.6, 0.8, fbm(cx * 0.35 + 3, cy * 0.35)) * 0.8).toFloat())
            if (y > 0.55) c = T.mix(C, (n2 * 0.35).toFloat())
            if (ny < 0.82)
                c =
                    c.mix(R, sm(0.86, 0.62, ny.toDouble()).toFloat())
                        .times((0.85 + 0.25 * vn(cx, y * 5)).toFloat())
            if (y < -0.22) c = c.mix(D, sm(-0.2, -0.6, y).toFloat())
            c = c.times((0.94 + n2 * 0.1).toFloat())
            for (p in intArrayOf(a, b, d)) {
                out[o++] = grid[p]
                out[o++] = grid[p + 1]
                out[o++] = grid[p + 2]
                out[o++] = nx
                out[o++] = ny
                out[o++] = nz
                out[o++] = c.r
                out[o++] = c.g
                out[o++] = c.b
            }
        }
        for (j in y0 * N until y1 * N) for (i in x0 * N until x1 * N) {
            val a = ((j - y0 * N) * row + i - x0 * N) * 3
            val b = a + 3
            val d = a + row * 3
            val e = d + 3
            if ((i + j) % 2 != 0) {
                tri(a, d, b)
                tri(b, d, e)
            } else {
                tri(a, d, e)
                tri(a, e, b)
            }
        }
        return out
    }

    /**
     * A station's floor, built tile by tile so every bulkhead, pit and edge follows the tiles
     * exactly: a deck plate for each open tile, a block with a sloped rim for each wall tile, and
     * sheer sides wherever a tile is higher than the one beside it.
     */
    private fun buildDecks(b: Int): FloatArray {
        var out = FloatArray(1 shl 14)
        var o = 0
        val A = Rgb.hex(th.a)
        val B = Rgb.hex(th.b)
        val C = Rgb.hex(th.c)
        val R = Rgb.hex(th.rock)
        val T = Rgb.hex(th.top)
        val D = Rgb.hex(th.bed)
        class P(val x: Double, val y: Double, val z: Double, val c: Rgb)
        /** One triangle, turned so that it faces the way given. */
        fun tri(a: P, b0: P, d0: P, fx: Double, fy: Double, fz: Double) {
            var b = b0
            var d = d0
            fun n() =
                doubleArrayOf(
                    (b.y - a.y) * (d.z - a.z) - (b.z - a.z) * (d.y - a.y),
                    (b.z - a.z) * (d.x - a.x) - (b.x - a.x) * (d.z - a.z),
                    (b.x - a.x) * (d.y - a.y) - (b.y - a.y) * (d.x - a.x),
                )
            var v = n()
            if (v[0] * fx + v[1] * fy + v[2] * fz < 0) {
                b = d0
                d = b0
                v = n()
            }
            val l = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).let { if (it == 0.0) 1.0 else it }
            if (o + 27 > out.size) out = out.copyOf(out.size * 2)
            for (p in arrayOf(a, b, d)) {
                out[o++] = wx(p.x)
                out[o++] = p.y.toFloat()
                out[o++] = wx(p.z)
                out[o++] = (v[0] / l).toFloat()
                out[o++] = (v[1] / l).toFloat()
                out[o++] = (v[2] / l).toFloat()
                out[o++] = p.c.r
                out[o++] = p.c.g
                out[o++] = p.c.b
            }
        }
        fun quad(a: P, b: P, c: P, d: P, fx: Double, fy: Double, fz: Double) {
            tri(a, b, c, fx, fy, fz)
            tri(a, c, d, fx, fy, fz)
        }
        /**
         * The colour of a sheer side at a height: lit plating above the deck, fading into the dark
         * below it.
         */
        fun side(y: Double, top: Double) =
            if (y >= 0)
                T.mix(R, 0.55f).times((0.8 + 0.25 * (if (top > 0) y / top else 1.0)).toFloat())
            else R.times(0.5f).mix(D, sm(0.0, -4.5, y).toFloat())
        val rad = 1 / sqrt(3.0)
        val rim = 0.16
        val inset = 0.8
        for (r in 0 until h) for (c in 0 until w) {
            if (blockAt(Hex.planeX(c, r), Hex.planeY(r)) != b) continue
            val top = deck(c, r)
            if (top <= DEEP) continue
            val X = Hex.planeX(c, r)
            val Y = Hex.planeY(r)
            val wall = code(c, r) == Tile.ROCK
            val cx = DoubleArray(6) { X + rad * cos(Math.toRadians(30.0 + 60 * it)) }
            val cy = DoubleArray(6) { Y + rad * sin(Math.toRadians(30.0 + 60 * it)) }
            val low = if (wall) top - rim else top // the height of this tile at its edge
            val shade = (0.93 + 0.12 * h2(c * 1.7, r * 2.3)).toFloat()
            val plate =
                (if (wall) T
                    else
                        A.mix(B, h2(c * 5.1, r * 3.7).toFloat())
                            .mix(C, (0.6 * h2(c * 2.9 + 4, r * 7.3)).toFloat()))
                    .times(shade)
            for (k in 0 until 6) {
                val j = (k + 1) % 6
                if (wall) { // a raised panel on top and a sloped rim around it
                    val ax = X + (cx[k] - X) * inset
                    val ay = Y + (cy[k] - Y) * inset
                    val bx = X + (cx[j] - X) * inset
                    val by = Y + (cy[j] - Y) * inset
                    val slope = T.mix(R, 0.45f).times(shade)
                    tri(
                        P(X, top, Y, plate),
                        P(ax, top, ay, plate),
                        P(bx, top, by, plate),
                        0.0,
                        1.0,
                        0.0,
                    )
                    quad(
                        P(ax, top, ay, slope),
                        P(bx, top, by, slope),
                        P(cx[j], low, cy[j], slope),
                        P(cx[k], low, cy[k], slope),
                        0.0,
                        1.0,
                        0.0,
                    )
                } else
                    tri(
                        P(X, top, Y, plate),
                        P(cx[k], top, cy[k], plate),
                        P(cx[j], top, cy[j], plate),
                        0.0,
                        1.0,
                        0.0,
                    )
                // a sheer side down to the next tile, if that one is lower
                val a = Math.toRadians(60.0 + 60 * k)
                val n = Hex.fromPlane(X + cos(a), Y + sin(a))
                val next =
                    deck(n[0], n[1]).let { if (code(n[0], n[1]) == Tile.ROCK) it - rim else it }
                if (low <= next + 1e-6) continue
                var from = low
                for (to in listOf(0.0, next).filter { it < low }.distinct().sortedDescending()) {
                    if (to < next) continue
                    quad(
                        P(cx[k], from, cy[k], side(from, low)),
                        P(cx[j], from, cy[j], side(from, low)),
                        P(cx[j], to, cy[j], side(to, low)),
                        P(cx[k], to, cy[k], side(to, low)),
                        cos(a),
                        0.0,
                        sin(a),
                    )
                    from = to
                }
            }
        }
        return out.copyOf(o)
    }

    private fun buildScenery(b: Int): Pair<FloatArray, Int> {
        class Put(
            val name: String,
            val x: Float,
            val y: Float,
            val z: Float,
            val r: Float,
            val s: Float,
            val land: String,
        )
        val list = ArrayList<Put>()
        var land = theme
        fun put(name: String, x: Double, y: Double, r: Double, s: Double, z: Double? = null) {
            list.add(
                Put(
                    name,
                    wx(x),
                    (z ?: (height(x, y) - 0.03)).toFloat(),
                    wx(y),
                    r.toFloat(),
                    s.toFloat(),
                    land,
                )
            )
        }
        for (y in 0 until h) for (x in 0 until w) {
            val c = code(x, y)
            val X = Hex.planeX(x, y)
            val Y = Hex.planeY(y)
            if (blockAt(X, Y) != b) continue
            land = landAt(x, y)
            fun r(n: Int) = h2(x * 7.0 + n, y * 13.0 + n * 3)
            fun at(n: Int, rad: Double): DoubleArray {
                val a = r(n) * 6.283
                val d = sqrt(r(n + 1)) * rad
                return doubleArrayOf(X + cos(a) * d, Y + sin(a) * d)
            }
            when {
                c == Tile.TREES -> {
                    val n = if (land == "jungle") 6 else if (land == "station") 3 else 5
                    for (i in 0 until n) {
                        val a = i.toDouble() / n * 6.283 + r(1)
                        val d = if (i != 0) 0.27 + r(i + 40) * 0.07 else 0.05
                        put(
                            if (theme == "station") (if (r(i + 20) > 0.5) "crate" else "tank")
                            else "tree" + (if (r(i + 30) > 0.6) 1 else 0),
                            X + cos(a) * d,
                            Y + sin(a) * d,
                            r(i + 5) * 6.3,
                            0.78 + r(i + 11) * 0.36,
                        )
                    }
                }
                c == Tile.COVER ->
                    put(if (th.hard) "barrier" else "rubble", X, Y, floor(r(1) * 6) * 1.0472, 1.0)
                c == Tile.PAD -> put("pad", X, Y, floor(r(2) * 6) * 1.0472, 1.0, 0.02)
                c == Tile.TELE -> put("tele", X, Y, 0.0, 1.0, 0.02)
                c == Tile.OPEN && !th.hard -> {
                    fun flat(p: DoubleArray) =
                        height(p[0], p[1]) in -0.12..0.3 // not up a cliff, and not in the water
                    if (r(3) > 0.78) {
                        val p = at(4, 0.4)
                        if (flat(p)) put("stone", p[0], p[1], r(6) * 6, 0.35 + r(7) * 0.6)
                    }
                    if (r(8) > 0.5) {
                        val p = at(9, 0.42)
                        if (flat(p)) put("tuft", p[0], p[1], r(11) * 6, 0.6 + r(12) * 0.7)
                    }
                    if (r(13) > 0.5) {
                        val p = at(14, 0.42)
                        if (flat(p)) put("tuft", p[0], p[1], r(15) * 6, 0.6 + r(16) * 0.7)
                    }
                }
            }
        }
        land = theme
        if (!th.hard)
            for (i in 0 until max(300, (W + H) * 4)) { // greenery outside the border
                val x = h2(i.toDouble(), 1.0) * (w + MARGIN * 2) - MARGIN
                val y = h2(i.toDouble(), 2.0) * (h * Hex.ROW + MARGIN * 2) - MARGIN
                if (blockAt(x, y) == b && beyond(x, y) > 0.4 && mask(Tile.WATER, x, y, true) < 0.1)
                    put(
                        if (h2(i.toDouble(), 3.0) > 0.4) "tree0" else "stone",
                        x,
                        y,
                        h2(i.toDouble(), 4.0) * 6,
                        1 + h2(i.toDouble(), 5.0),
                    )
            }
        fun bake(items: List<Put>): FloatArray {
            val out =
                FloatArray(
                    items.sumOf { Meshes.get("${it.name}@${it.land}").size / Meshes.STRIDE } * 9
                )
            var o = 0
            for (p in items) {
                val m = Meshes.get("${p.name}@${p.land}")
                val c = cos(p.r)
                val s = sin(p.r)
                for (i in 0 until m.size / Meshes.STRIDE) {
                    val k = i * Meshes.STRIDE
                    out[o++] = p.x + (m[k] * c + m[k + 2] * s) * p.s
                    out[o++] = p.y + m[k + 1] * p.s
                    out[o++] = p.z + (-m[k] * s + m[k + 2] * c) * p.s
                    out[o++] = m[k + 3] * c + m[k + 5] * s
                    out[o++] = m[k + 4]
                    out[o++] = -m[k + 3] * s + m[k + 5] * c
                    out[o++] = m[k + 6]
                    out[o++] = m[k + 7]
                    out[o++] = m[k + 8]
                }
            }
            return out
        }
        val (low, high) =
            list.partition { it.name == "tuft" || it.name == "pad" } // too low to throw a shadow
        return bake(high + low) to
            high.sumOf { Meshes.get("${it.name}@${it.land}").size / Meshes.STRIDE }
    }

    /**
     * Eases the fog of war towards what the player's team can see. True if the picture changed and
     * must be sent to the graphics chip again.
     */
    fun updateFog(vis: ByteArray?, dt: Float, instant: Boolean): Boolean {
        val k = if (instant) 1f else 1f - exp(-dt * 5f)
        var changed = false
        for (i in fogNow.indices) {
            val to = if (vis != null) vis[i].toFloat().coerceAtMost(1f) else 1f
            val v = fogNow[i]
            if (v == to) continue
            fogNow[i] = if (abs(to - v) > 0.004f) v + (to - v) * k else to
            changed = true
        }
        if (!changed) return false
        for (i in fogMap.indices) if (fogMap[i] >= 0)
            fogPixels.put(i * 4, (fogNow[fogMap[i]] * 255).toInt().toByte())
        return true
    }

    /** How well the player's team sees a tile right now, 0 to 1. */
    fun seen(c: Int, r: Int) = if (c >= 0 && r >= 0 && c < w && r < h) fogNow[r * w + c] else 0f
}
