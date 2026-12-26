package io.github.lionblaze55.countermand.core.gfx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Builds triangles from simple shapes: boxes, prisms and flat marks on the ground. Everything in the game is
 * made of these, so there are no model files. A vertex is position, normal and colour with alpha (10 floats).
 * A normal of zero means "don't shade this": used for marks, health bars and glows.
 */
class MeshBuilder(capacity: Int = 1 shl 17) {
    var f = FloatArray(capacity)
    /** Floats used so far. */
    var n = 0
    private var ox = 0f; private var oy = 0f; private var oz = 0f; private var cs = 1f; private var sn = 0f; private var sc = 1f
    /** Multiplies every alpha that follows, for ghosts of things not built yet. */
    var fade = 1f

    fun reset() { n = 0; at(0f, 0f, 0f); fade = 1f }

    /** Where the shapes that follow go: position, heading (0 looks along +z) and size. */
    fun at(x: Float, y: Float, z: Float, yaw: Float = 0f, scale: Float = 1f) { ox = x; oy = y; oz = z; cs = cos(yaw); sn = sin(yaw); sc = scale }

    private fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, c: Int, a: Float) {
        if (n + 10 > f.size) f = f.copyOf(f.size * 2)
        val lx = x * sc; val lz = z * sc
        f[n++] = ox + lx * cs + lz * sn; f[n++] = oy + y * sc; f[n++] = oz - lx * sn + lz * cs
        f[n++] = nx * cs + nz * sn; f[n++] = ny; f[n++] = -nx * sn + nz * cs
        f[n++] = ((c shr 16) and 255) / 255f; f[n++] = ((c shr 8) and 255) / 255f; f[n++] = (c and 255) / 255f; f[n++] = a * fade
    }

    /** Four corners in order, one normal. */
    fun quad(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx: Float, cy: Float, cz: Float, dx: Float, dy: Float, dz: Float, nx: Float, ny: Float, nz: Float, c: Int, a: Float = 1f) {
        v(ax, ay, az, nx, ny, nz, c, a); v(bx, by, bz, nx, ny, nz, c, a); v(cx, cy, cz, nx, ny, nz, c, a)
        v(ax, ay, az, nx, ny, nz, c, a); v(cx, cy, cz, nx, ny, nz, c, a); v(dx, dy, dz, nx, ny, nz, c, a)
    }

    /** A box by its centre and full sizes. */
    fun box(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, c: Int, a: Float = 1f) {
        val x0 = x - w / 2; val x1 = x + w / 2; val y0 = y - h / 2; val y1 = y + h / 2; val z0 = z - d / 2; val z1 = z + d / 2
        quad(x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0f, 1f, 0f, c, a)
        quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f, c, a)
        quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f, c, a)
        quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f, c, a)
        quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f, c, a)
    }

    /** An upright prism from [y] up by [h], radius [r0] at the bottom and [r1] at the top (0 makes a cone). */
    fun prism(x: Float, y: Float, z: Float, r0: Float, r1: Float, h: Float, sides: Int, c: Int, a: Float = 1f, top: Int = c) {
        for (i in 0 until sides) {
            val a0 = ((i + 0.5) * 2 * PI / sides).toFloat(); val a1 = ((i + 1.5) * 2 * PI / sides).toFloat(); val am = (a0 + a1) / 2
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            quad(x + c0 * r0, y, z + s0 * r0, x + c0 * r1, y + h, z + s0 * r1, x + c1 * r1, y + h, z + s1 * r1, x + c1 * r0, y, z + s1 * r0, cos(am), 0.25f, sin(am), c, a)
            if (r1 > 0f) { v(x, y + h, z, 0f, 1f, 0f, top, a); v(x + c1 * r1, y + h, z + s1 * r1, 0f, 1f, 0f, top, a); v(x + c0 * r1, y + h, z + s0 * r1, 0f, 1f, 0f, top, a) }
        }
    }

    // --- flat, unshaded marks on the ground ---

    /** A filled hex tile. */
    fun hex(x: Float, z: Float, y: Float, r: Float, c: Int, a: Float) = ring(x, z, y, 0f, r, c, a, 6, 0.5f)

    /** A ring, or with [r0] = 0 a disc. [dash] between 0 and 1 leaves that share of every segment empty. */
    fun ring(x: Float, z: Float, y: Float, r0: Float, r1: Float, c: Int, a: Float, sides: Int = 24, phase: Float = 0f, dash: Float = 0f) {
        for (i in 0 until sides) {
            val a0 = ((i + phase + dash / 2) * 2 * PI / sides).toFloat(); val a1 = ((i + phase + 1 - dash / 2) * 2 * PI / sides).toFloat()
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            quad(x + c0 * r0, y, z + s0 * r0, x + c1 * r0, y, z + s1 * r0, x + c1 * r1, y, z + s1 * r1, x + c0 * r1, y, z + s0 * r1, 0f, 0f, 0f, c, a)
        }
    }

    /** A line on the ground, [w] wide. With [dash] it is broken into pieces that long. */
    fun line(x0: Float, z0: Float, x1: Float, z1: Float, y: Float, w: Float, c: Int, a: Float, dash: Float = 0f) {
        val dx = x1 - x0; val dz = z1 - z0; val l = sqrt(dx * dx + dz * dz); if (l < 0.001f) return
        val px = -dz / l * w / 2; val pz = dx / l * w / 2
        if (dash <= 0f) { quad(x0 + px, y, z0 + pz, x1 + px, y, z1 + pz, x1 - px, y, z1 - pz, x0 - px, y, z0 - pz, 0f, 0f, 0f, c, a); return }
        var t = 0f
        while (t < l) { val e = minOf(l, t + dash * 0.6f); val ax = x0 + dx * t / l; val az = z0 + dz * t / l; val bx = x0 + dx * e / l; val bz = z0 + dz * e / l
            quad(ax + px, y, az + pz, bx + px, y, bz + pz, bx - px, y, bz - pz, ax - px, y, az - pz, 0f, 0f, 0f, c, a); t += dash }
    }

    /** An upright bar that faces the camera, by its centre; (rx, rz) is the camera's right-hand direction. */
    fun bar(x: Float, y: Float, z: Float, w: Float, h: Float, rx: Float, rz: Float, c: Int, a: Float = 1f) =
        quad(x - rx * w / 2, y - h / 2, z - rz * w / 2, x + rx * w / 2, y - h / 2, z + rz * w / 2, x + rx * w / 2, y + h / 2, z + rz * w / 2, x - rx * w / 2, y + h / 2, z - rz * w / 2, 0f, 0f, 0f, c, a)
}
