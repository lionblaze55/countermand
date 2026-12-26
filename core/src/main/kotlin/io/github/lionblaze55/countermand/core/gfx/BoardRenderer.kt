package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.sim.Hex
import kotlin.math.cos
import kotlin.math.sin

/** Colours of one kind of landscape. */
class Theme(val ground: Int, val rock: Int, val water: Int, val trees: Int, val pad: Int, val sky: Int)

/**
 * Draws the board. The ground is built once per map; everything that moves is rebuilt every frame into one
 * buffer, which is plenty fast for a few hundred boxes. World space is the map's plane: x across, z down the
 * rows, y up, one unit per tile.
 */
class BoardRenderer(private val gl: Gl) {
    companion object {
        val THEMES = mapOf(
            "jungle" to Theme(0x5c7a3e, 0x4f5548, 0x2a8a78, 0x2f5a22, 0x8f8f86, 0x7fa58c), "desert" to Theme(0xa9794d, 0x7a4a30, 0x2d7f8f, 0x7f8a4c, 0xa09a90, 0xc99a6c),
            "ice" to Theme(0xb7cbda, 0x60778f, 0x1f6fa0, 0x3f6f62, 0x9aa6b0, 0xa6c2d8), "lava" to Theme(0x4c4244, 0x2a2428, 0xff6a1c, 0x7d4a3a, 0x807a7a, 0x3b201b),
            "station" to Theme(0x5f6a78, 0x3a4554, 0x0a111c, 0xa8763c, 0x8a95a2, 0x101a29),
        )
        private val LAYOUT = listOf(Attr.POS to 3, Attr.NRM to 3, Attr.COL to 4)
        private const val VS = """
layout(location = 0) in vec3 aPos; layout(location = 1) in vec3 aNrm; layout(location = 2) in vec4 aCol;
uniform mat4 uVP; out vec4 vCol; out vec3 vN; out vec3 vP;
void main() { vCol = aCol; vN = aNrm; vP = aPos; gl_Position = uVP * vec4(aPos, 1.0); }"""
        private const val FS = """
in vec4 vCol; in vec3 vN; in vec3 vP; uniform vec3 uSun; uniform vec3 uSky; uniform vec3 uEye; out vec4 o;
void main() {
  float l = dot(vN, vN) > 0.01 ? 0.52 + 0.5 * max(dot(normalize(vN), uSun), 0.0) : 1.0;   // a zero normal means: don't shade
  vec3 c = mix(vCol.rgb * l, uSky, clamp((distance(vP, uEye) - 30.0) / 80.0, 0.0, 0.55));
  o = vec4(c, vCol.a);
}"""
        /** A colour made brighter or darker. */
        fun shade(c: Int, k: Float): Int {
            val r = (((c shr 16) and 255) * k).toInt().coerceIn(0, 255)
            val g = (((c shr 8) and 255) * k).toInt().coerceIn(0, 255)
            val b = ((c and 255) * k).toInt().coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }
    }

    private val program = Program(gl, "board", VS, FS)
    private var ground: GpuMesh? = null
    private var moving: GpuMesh? = null
    private var buffer = Buffers.floats(1)
    var theme = THEMES.getValue("jungle"); private set
    /** Shapes for this frame. Fill it, then call [draw]. */
    val b = MeshBuilder()

    /** Builds the ground for a map. */
    fun load(map: GameMap) {
        theme = THEMES[map.theme] ?: THEMES.getValue("jungle")
        val m = MeshBuilder(1 shl 18); val th = theme
        fun noise(x: Int, y: Int, n: Int) = (((x * 73856093) xor (y * 19349663) xor (n * 83492791)) and 0xffff) / 65535f
        m.at(0f, 0f, 0f)
        // a dark slab under everything; the gaps between tiles show it as grid lines
        val e = 90f; val w = map.w + e; val h = map.h * Hex.ROW.toFloat() + e // wide enough that its edge is never on screen
        m.quad(-e, -0.02f, -e, -e, -0.02f, h, w, -0.02f, h, w, -0.02f, -e, 0f, 1f, 0f, shade(th.ground, 0.42f))
        for (y in 0 until map.h) for (x in 0 until map.w) {
            val c = map.t[y * map.w + x]; if (c == Tile.OUT) continue
            val px = Hex.planeX(x, y).toFloat(); val pz = Hex.planeY(y).toFloat(); val k = 0.9f + noise(x, y, 1) * 0.2f; val r = 0.555f
            when (c) {
                Tile.ROCK -> m.prism(px, 0f, pz, 0.577f, 0.4f + noise(x, y, 2) * 0.1f, 0.55f + noise(x, y, 3) * 0.45f, 6, shade(th.rock, k), top = shade(th.rock, k * 1.25f))
                Tile.WATER -> m.prism(px, -0.2f, pz, 0.58f, 0.58f, 0.1f, 6, shade(th.water, k), top = shade(th.water, 0.95f + noise(x, y, 4) * 0.15f))
                Tile.PAD -> { m.prism(px, 0f, pz, r, r, 0.03f, 6, shade(th.pad, 0.7f), top = shade(th.pad, k)); m.ring(px, pz, 0.035f, 0.4f, 0.44f, shade(th.pad, 0.72f), 1f, 6, 0.5f) }
                Tile.TELE -> { m.prism(px, 0f, pz, r, r, 0.05f, 6, 0x39424d); m.ring(px, pz, 0.055f, 0.2f, 0.42f, 0x58e0ff, 1f, 12) }
                else -> m.prism(px, -0.1f, pz, r, r, 0.1f, 6, shade(th.ground, k * 0.8f), top = shade(if (c == Tile.TREES) th.trees else th.ground, k))
            }
            if (c == Tile.TREES) for (i in 0 until 4) { // a few trees: trunk and two cones
                val a = i * 1.571f + noise(x, y, 5) * 6f; val d = if (i == 0) 0.05f else 0.3f; val tx = px + cos(a) * d; val tz = pz + sin(a) * d; val s = 0.7f + noise(x, y, 6 + i) * 0.5f
                m.prism(tx, 0f, tz, 0.035f * s, 0.03f * s, 0.2f * s, 5, 0x5a4632); m.prism(tx, 0.16f * s, tz, 0.2f * s, 0f, 0.36f * s, 6, shade(th.trees, 0.85f + noise(x, y, 10 + i) * 0.5f)); m.prism(tx, 0.36f * s, tz, 0.14f * s, 0f, 0.3f * s, 6, shade(th.trees, 1.3f))
            }
            if (c == Tile.COVER) for (i in 0 until 7) { // rubble to hide behind
                val a = i * 2.4f + noise(x, y, 7) * 6f; val d = 0.06f + (i % 4) * 0.09f; val s = 0.2f - d * 0.25f
                m.at(px + cos(a) * d, 0f, pz + sin(a) * d, a * 1.7f); m.box(0f, s * 0.4f, 0f, s, s * 0.8f, s * 0.9f, shade(th.rock, 1.1f + noise(x, y, 20 + i) * 0.4f)); m.at(0f, 0f, 0f)
            }
        }
        ground?.delete()
        ground = GpuMesh(gl, LAYOUT, m.f.copyOf(m.n), null)
    }

    /** Draws the ground and then this frame's shapes. [vp] is projection times view. */
    fun draw(vp: FloatArray, ex: Float, ey: Float, ez: Float) {
        val sky = theme.sky
        gl.clearColor(((sky shr 16) and 255) / 255f * 0.55f, ((sky shr 8) and 255) / 255f * 0.55f, (sky and 255) / 255f * 0.55f, 1f)
        gl.clear(Gl.COLOR_BUFFER_BIT or Gl.DEPTH_BUFFER_BIT)
        gl.enable(Gl.DEPTH_TEST); gl.disable(Gl.CULL_FACE); gl.depthMask(true)
        program.use(); program.m4("uVP", vp); program.f3("uSun", 0.35f, 0.82f, 0.45f); program.rgb("uSky", shade(sky, 0.55f)); program.f3("uEye", ex, ey, ez)
        gl.disable(Gl.BLEND)
        ground?.draw()
        if (b.n > 0) {
            if (buffer.capacity() < b.n) { buffer = Buffers.floats(b.f.size); moving?.delete(); moving = null }
            val mesh = moving ?: GpuMesh(gl, LAYOUT, null, null, dynamic = true, capacityFloats = buffer.capacity()).also { moving = it }
            buffer.clear(); buffer.put(b.f, 0, b.n); buffer.flip()
            mesh.update(buffer, 0, b.n); mesh.count = b.n / mesh.stride
            gl.enable(Gl.BLEND); gl.blendFunc(Gl.SRC_ALPHA, Gl.ONE_MINUS_SRC_ALPHA)
            mesh.draw()
            gl.disable(Gl.BLEND)
        }
        gl.bindVertexArray(0)
    }
}
