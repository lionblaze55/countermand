/*
 * Small pieces the renderer is built from: matrices, points, colours, and the baked models.
 */
package io.github.lionblaze55.countermand.core.gfx

import java.io.DataInputStream
import java.util.zip.GZIPInputStream
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A colour in linear light, which is what the lighting maths wants. */
class Rgb(val r: Float, val g: Float, val b: Float) {
    fun times(k: Float) = Rgb(r * k, g * k, b * k)

    fun mix(o: Rgb, k: Float) = Rgb(r + (o.r - r) * k, g + (o.g - g) * k, b + (o.b - b) * k)

    companion object {
        private fun lin(c: Int): Float {
            val v = c / 255f
            return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }

        /** From a colour as written for a screen, 0xRRGGBB. */
        fun hex(h: Int) = Rgb(lin((h shr 16) and 255), lin((h shr 8) and 255), lin(h and 255))

        /** From screen values 0 to 1 (the way the effects' colours are written). */
        fun of(r: Float, g: Float, b: Float) = Rgb(r.pow(2.2f), g.pow(2.2f), b.pow(2.2f))
    }
}

/** Points and directions are FloatArray(3). */
object V {
    fun of(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    fun sub(a: FloatArray, b: FloatArray) = floatArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])

    fun add(a: FloatArray, b: FloatArray, k: Float = 1f) =
        floatArrayOf(a[0] + b[0] * k, a[1] + b[1] * k, a[2] + b[2] * k)

    fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    fun len(a: FloatArray) = sqrt(dot(a, a))

    fun norm(a: FloatArray): FloatArray {
        val l = len(a)
        return if (l < 1e-9f) floatArrayOf(0f, 0f, 0f)
        else floatArrayOf(a[0] / l, a[1] / l, a[2] / l)
    }

    fun cross(a: FloatArray, b: FloatArray) =
        floatArrayOf(
            a[1] * b[2] - a[2] * b[1],
            a[2] * b[0] - a[0] * b[2],
            a[0] * b[1] - a[1] * b[0],
        )

    fun lerp(a: FloatArray, b: FloatArray, k: Float) =
        floatArrayOf(a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k, a[2] + (b[2] - a[2]) * k)
}

/** 4x4 matrices as FloatArray(16), column by column, the way OpenGL wants them. */
object M {
    /**
     * A place, a heading about the up axis, then tilt (nose down is positive) and roll, and one
     * size for all axes.
     */
    fun at(
        x: Float,
        y: Float,
        z: Float,
        yaw: Float = 0f,
        pitch: Float = 0f,
        roll: Float = 0f,
        s: Float = 1f,
    ) = trs(x, y, z, pitch, yaw, roll, s, s, s)

    /** Position, rotation (turn about y first, then about x, then about z) and a size per axis. */
    fun trs(
        x: Float,
        y: Float,
        z: Float,
        rx: Float,
        ry: Float,
        rz: Float,
        sx: Float,
        sy: Float,
        sz: Float,
    ): FloatArray {
        val a = cos(rx)
        val b = sin(rx)
        val c = cos(ry)
        val d = sin(ry)
        val e = cos(rz)
        val f = sin(rz)
        val ce = c * e
        val cf = c * f
        val de = d * e
        val df = d * f
        return floatArrayOf(
            (ce + df * b) * sx,
            a * f * sx,
            (cf * b - de) * sx,
            0f,
            (de * b - cf) * sy,
            a * e * sy,
            (df + ce * b) * sy,
            0f,
            a * d * sz,
            -b * sz,
            a * c * sz,
            0f,
            x,
            y,
            z,
            1f,
        )
    }

    /** Position, rotation about x and then about y, and one size: for things that just spin. */
    fun spin(x: Float, y: Float, z: Float, rx: Float, ry: Float, s: Float): FloatArray {
        val a = cos(rx)
        val b = sin(rx)
        val c = cos(ry)
        val d = sin(ry)
        return floatArrayOf(
            c * s,
            b * d * s,
            -a * d * s,
            0f,
            0f,
            a * s,
            b * s,
            0f,
            d * s,
            -b * c * s,
            a * c * s,
            0f,
            x,
            y,
            z,
            1f,
        )
    }

    /** At [p], with the model's up axis pointing along the unit direction [d]. */
    fun along(p: FloatArray, d: FloatArray): FloatArray {
        val ref =
            if (kotlin.math.abs(d[1]) > 0.99f) floatArrayOf(1f, 0f, 0f)
            else floatArrayOf(0f, 1f, 0f)
        val x = V.norm(V.cross(ref, d))
        val z = V.cross(x, d)
        return floatArrayOf(
            x[0],
            x[1],
            x[2],
            0f,
            d[0],
            d[1],
            d[2],
            0f,
            z[0],
            z[1],
            z[2],
            0f,
            p[0],
            p[1],
            p[2],
            1f,
        )
    }

    fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val o = FloatArray(16)
        for (c in 0 until 4) for (r in 0 until 4) o[c * 4 + r] =
            a[r] * b[c * 4] +
                a[4 + r] * b[c * 4 + 1] +
                a[8 + r] * b[c * 4 + 2] +
                a[12 + r] * b[c * 4 + 3]
        return o
    }

    /** Where the point x, y, z of a model ends up. */
    fun pt(m: FloatArray, x: Float, y: Float, z: Float) =
        floatArrayOf(
            m[0] * x + m[4] * y + m[8] * z + m[12],
            m[1] * x + m[5] * y + m[9] * z + m[13],
            m[2] * x + m[6] * y + m[10] * z + m[14],
        )

    fun ortho(l: Float, r: Float, b: Float, t: Float, n: Float, f: Float) =
        floatArrayOf(
            2f / (r - l),
            0f,
            0f,
            0f,
            0f,
            2f / (t - b),
            0f,
            0f,
            0f,
            0f,
            -2f / (f - n),
            0f,
            -(r + l) / (r - l),
            -(t + b) / (t - b),
            -(f + n) / (f - n),
            1f,
        )
}

/**
 * The models: every unit, structure and piece of scenery, as triangles. They are written as code in
 * tools/models (models.js and scenery.js) and stored by tools/models/bake.mjs; see that file for
 * the format. Each corner here is 11 numbers: position, normal, colour (linear), how much team
 * colour, how much glow.
 */
object Meshes {
    const val STRIDE = 11
    val all: Map<String, FloatArray> by lazy {
        val out = HashMap<String, FloatArray>()
        DataInputStream(
                GZIPInputStream(
                    Meshes::class.java.getResourceAsStream("/countermand/models.bin.gz")!!
                )
            )
            .use { d ->
                fun u8() = d.readUnsignedByte()
                fun i16(): Int {
                    val lo = u8()
                    return ((d.readByte().toInt() shl 8) or lo)
                }
                fun u32(): Int {
                    val a = u8()
                    val b = u8()
                    val c = u8()
                    return a or (b shl 8) or (c shl 16) or (u8() shl 24)
                }
                fun lin(c: Int): Float {
                    val v = c / 255f
                    return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
                }
                check(
                    u8() == 'C'.code && u8() == 'M'.code && u8() == 'D'.code && u8() == 'L'.code
                ) {
                    "not a models file"
                }
                repeat(u32()) {
                    val name = String(ByteArray(u8()) { d.readByte() }, Charsets.UTF_8)
                    val n = u32()
                    val f = FloatArray(n * STRIDE)
                    for (i in 0 until n) {
                        val o = i * STRIDE
                        f[o] = i16() / 4096f
                        f[o + 1] = i16() / 4096f
                        f[o + 2] = i16() / 4096f
                        f[o + 3] = d.readByte() / 127f
                        f[o + 4] = d.readByte() / 127f
                        f[o + 5] = d.readByte() / 127f
                        f[o + 6] = lin(u8())
                        f[o + 7] = lin(u8())
                        f[o + 8] = lin(u8())
                        f[o + 9] = u8() / 255f
                        f[o + 10] = u8() / 255f
                    }
                    out[name] = f
                }
            }
        out
    }

    fun get(name: String): FloatArray = all[name] ?: error("no model called $name")
}
