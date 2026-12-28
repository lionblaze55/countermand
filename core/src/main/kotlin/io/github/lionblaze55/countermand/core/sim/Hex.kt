package io.github.lionblaze55.countermand.core.sim

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * Hex grid maths. Tiles are stored as column and row; odd rows sit half a tile to the right
 * ("odd-r"). "Plane" coordinates are real positions where neighbouring tiles are exactly 1 apart.
 *
 * Only + - * / and rounding are used, so every device gets the same answers. That matters: in a
 * multiplayer match each device works out the turn by itself and they must all agree.
 */
object Hex {
    const val ROW = 0.8660254037844386
    private val EVEN =
        arrayOf(
            intArrayOf(1, 0),
            intArrayOf(0, 1),
            intArrayOf(-1, 1),
            intArrayOf(-1, 0),
            intArrayOf(-1, -1),
            intArrayOf(0, -1),
        )
    private val ODD =
        arrayOf(
            intArrayOf(1, 0),
            intArrayOf(1, 1),
            intArrayOf(0, 1),
            intArrayOf(-1, 0),
            intArrayOf(0, -1),
            intArrayOf(1, -1),
        )

    /** The six neighbours, clockwise from the right. */
    fun around(c: Int, r: Int): List<IntArray> =
        (if (r and 1 != 0) ODD else EVEN).map { intArrayOf(c + it[0], r + it[1]) }

    fun planeX(c: Int, r: Int): Double = c + (r and 1) * 0.5

    fun planeY(r: Int): Double = r * ROW

    private fun axial(c: Int, r: Int): Int = c - (r - (r and 1)) / 2

    /** Distance in tiles. */
    fun dist(c0: Int, r0: Int, c1: Int, r1: Int): Int {
        val q = axial(c0, r0) - axial(c1, r1)
        val r = r0 - r1
        return max(abs(q), max(abs(r), abs(q + r)))
    }

    /**
     * Rounds half up. The rules count on exactly this rounding, so that every device gets the same
     * number.
     */
    fun round(v: Double): Int = floor(v + 0.5).toInt()

    private fun roundHex(q: Double, r: Double): IntArray {
        var a = round(q)
        var b = round(r)
        val s = -q - r
        val c = round(s)
        val da = abs(a - q)
        val db = abs(b - r)
        val dc = abs(c - s)
        if (da > db && da > dc) a = -b - c else if (db > dc) b = -a - c
        return intArrayOf(a + (b - (b and 1)) / 2, b)
    }

    /** Tile under a plane position. */
    fun fromPlane(x: Double, y: Double): IntArray {
        val r = y / ROW
        return roundHex(x - r / 2, r)
    }

    /** Tiles on a straight line, both ends included. [nudge] shifts the line a hair to one side. */
    fun line(c0: Int, r0: Int, c1: Int, r1: Int, nudge: Int): List<IntArray> {
        val n = dist(c0, r0, c1, r1)
        val a = axial(c0, r0)
        val b = axial(c1, r1)
        return (0..n).map { i ->
            val t = if (n != 0) i.toDouble() / n else 0.0
            roundHex(a + (b - a) * t + nudge * 1e-4, r0 + (r1 - r0) * t + nudge * 2e-4)
        }
    }

    /** Every tile within a distance, row by row. */
    fun disc(c: Int, r: Int, radius: Int): List<IntArray> {
        val out = ArrayList<IntArray>()
        for (b in r - radius..r + radius) for (a in c - radius - 1..c + radius + 1) if (
            dist(c, r, a, b) <= radius
        )
            out.add(intArrayOf(a, b))
        return out
    }
}
