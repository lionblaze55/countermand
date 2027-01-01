/*
 * Draws the battle: camera, units, planning marks, effects and health bars. It only reads the simulation, it
 * never changes it.
 *
 * Each frame the game asks for what it wants drawn (units, marks, effects); that fills lists. frame() then
 * draws the shadows, the ground, the models and the lists, in that order.
 */
package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Sim
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan
import kotlin.random.Random

internal const val PIf = PI.toFloat()

internal fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k

/** The shortest turn from angle a to angle b. */
internal fun angd(a: Float, b: Float): Float {
    var d = (b - a) % (2 * PIf)
    if (d > PIf) d -= 2 * PIf
    if (d < -PIf) d += 2 * PIf
    return d
}

internal fun rand(a: Float, b: Float) = a + Random.nextFloat() * (b - a)

/** One part of a model, drawn for all units at once. */
internal class Pool(private val gl: Gl, mesh: FloatArray) {
    private val vao = gl.genVertexArray()
    private val vbo = gl.genBuffer()
    private val ibo = gl.genBuffer()
    private val verts = mesh.size / Meshes.STRIDE
    private var data = FloatArray(24 * 23)
    private var buf: FloatBuffer = Buffers.floats(data.size)
    private var sent = 0
    var n = 0

    init {
        gl.bindVertexArray(vao)
        gl.bindBuffer(Gl.ARRAY_BUFFER, vbo)
        gl.bufferData(Gl.ARRAY_BUFFER, mesh.size * 4, Buffers.floats(mesh), Gl.STATIC_DRAW)
        var off = 0
        for ((loc, size) in listOf(0 to 3, 1 to 3, 2 to 3, 3 to 2)) {
            gl.enableVertexAttribArray(loc)
            gl.vertexAttribPointer(loc, size, Gl.FLOAT, false, Meshes.STRIDE * 4, off)
            off += size * 4
        }
        gl.bindBuffer(Gl.ARRAY_BUFFER, ibo)
        gl.bufferData(Gl.ARRAY_BUFFER, data.size * 4, null, Gl.DYNAMIC_DRAW)
        off = 0
        for ((loc, size) in listOf(4 to 4, 5 to 4, 6 to 4, 7 to 4, 8 to 3, 9 to 4)) {
            gl.enableVertexAttribArray(loc)
            gl.vertexAttribPointer(loc, size, Gl.FLOAT, false, 23 * 4, off)
            gl.vertexAttribDivisor(loc, 1)
            off += size * 4
        }
        gl.bindVertexArray(0)
    }

    fun push(m: FloatArray, team: Rgb, fx: FloatArray) {
        if ((n + 1) * 23 > data.size) data = data.copyOf(data.size * 2)
        val o = n++ * 23
        System.arraycopy(m, 0, data, o, 16)
        data[o + 16] = team.r
        data[o + 17] = team.g
        data[o + 18] = team.b
        System.arraycopy(fx, 0, data, o + 19, 4)
    }

    /** Sends this frame's units to the graphics chip. */
    fun upload() {
        sent = n
        n = 0
        if (sent == 0) return
        gl.bindBuffer(Gl.ARRAY_BUFFER, ibo)
        if (buf.capacity() < data.size) {
            buf = Buffers.floats(data.size)
            gl.bufferData(Gl.ARRAY_BUFFER, data.size * 4, null, Gl.DYNAMIC_DRAW)
        }
        buf.clear()
        buf.put(data, 0, sent * 23)
        buf.flip()
        gl.bufferSubData(Gl.ARRAY_BUFFER, 0, sent * 23 * 4, buf)
    }

    fun draw() {
        if (sent == 0) return
        gl.bindVertexArray(vao)
        gl.drawArraysInstanced(Gl.TRIANGLES, 0, verts, sent)
    }
}

/** A growing list of coloured triangles rebuilt every frame: paths, rings, beams, sprites. */
internal class Batch(gl: Gl, private val cap: Int) {
    private val f = FloatArray(cap * 10)
    private var n = 0
    private val buf = Buffers.floats(f.size)
    private val mesh =
        GpuMesh(
            gl,
            listOf(0 to 3, 1 to 4, 2 to 3),
            null,
            null,
            dynamic = true,
            capacityFloats = f.size,
        )

    fun v(x: Float, y: Float, z: Float, c: Rgb, a: Float, u: Float, w: Float, k: Float) {
        if (n >= cap) return
        val i = n++ * 10
        f[i] = x
        f[i + 1] = y
        f[i + 2] = z
        f[i + 3] = c.r
        f[i + 4] = c.g
        f[i + 5] = c.b
        f[i + 6] = a
        f[i + 7] = u
        f[i + 8] = w
        f[i + 9] = k
    }

    /** Corners in order; [k] picks the look in the shader. */
    fun quad(
        a: FloatArray,
        b: FloatArray,
        c: FloatArray,
        d: FloatArray,
        col: Rgb,
        al: Float,
        k: Float = 0f,
    ) {
        if (n + 6 > cap) return
        v(a[0], a[1], a[2], col, al, 0f, 0f, k)
        v(b[0], b[1], b[2], col, al, 1f, 0f, k)
        v(c[0], c[1], c[2], col, al, 1f, 1f, k)
        v(a[0], a[1], a[2], col, al, 0f, 0f, k)
        v(c[0], c[1], c[2], col, al, 1f, 1f, k)
        v(d[0], d[1], d[2], col, al, 0f, 1f, k)
    }

    fun full(extra: Int) = n + extra > cap

    fun reset() {
        n = 0
    }

    /** Draws what was collected. With [keep] it can be drawn once more. */
    fun draw(keep: Boolean = false) {
        if (n == 0) return
        buf.clear()
        buf.put(f, 0, n * 10)
        buf.flip()
        mesh.update(buf, 0, n * 10)
        mesh.count = n
        mesh.draw()
        if (!keep) n = 0
    }
}

/**
 * Where the camera is and where it is heading: x, z, dist and yaw ease towards tx, tz, td and ty.
 */
class Rig {
    var x = 10f
    var z = 10f
    var dist = 30f
    var yaw = 0f
    var pitch = 0.95f
    var tx = 10f
    var tz = 10f
    var td = 30f
    var ty = 0f
    var shake = 0f
}

/**
 * What the renderer remembers about one unit between frames: where it faces, its legs, its recoil.
 */
class View {
    var arr = 0f
    var x = 0f
    var z = 0f
    var y = 0f
    var yaw = 0f
    var aimW = Float.NaN
    var spd = 0f
    var rec = 0f
    var flash = 0f
    var sw = 0f
    var alpha = 0f
    var t = 0f
    var bank = 0f
    var known = false
    var side = 1
    var vis = false
    var memory = false
    var tg = 0
    var ax = Float.NaN
    var az = 0f
    var hold = 0f
    var muz: FloatArray? = null
    var shot = 0f
    var open = 0f
    var slam = 0f
    /**
     * What being hurt has done to it (Damage.kt): how badly, how far it leans, how deep it sank.
     */
    var harm = -1
    var lean = 0f
    var sink = 0f
    /** How far it is drawn beside its place, to keep clear of a building it passes. */
    var ox = 0f
    /** How much higher than usual an aircraft is, to clear something tall below it. */
    var lift = 0f
    var oz = 0f
    internal var legs: Array<Leg>? = null
}

internal class Leg(val i: Int) {
    var x = Float.NaN
    var z = 0f
    var fx = 0f
    var fz = 0f
    var k = 1f
    var y = 0f
}

internal class St(var team: Rgb, var fx: FloatArray, var ghost: Boolean)

internal class Particle(
    val smoke: Boolean,
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var life: Float,
    val max: Float,
    val size: Float,
    val col: Rgb,
    val g: Float,
    val al: Float,
    val s: Float,
)

internal class Beam(
    val a: FloatArray,
    val b: FloatArray,
    val col: Rgb,
    var life: Float,
    val max: Float,
    val w: Float,
    val zap: Boolean = false,
)

internal class Ring(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val to: Float,
    var life: Float,
    val max: Float,
    val col: Rgb,
)

internal class Chunk(
    var x: Float,
    var y: Float,
    var z: Float,
    var vx: Float,
    var vy: Float,
    var vz: Float,
    var ax: Float,
    var ay: Float,
    var wx: Float,
    var wy: Float,
    val s: Float,
    var life: Float,
    val team: Rgb,
)

internal class Decal(val x: Float, val z: Float, val r: Float, var life: Float)

internal class Late(var t: Float, val f: () -> Unit)

/** [quality]: 0 low (no shadows), 1 medium, 2 high (sharper shadows). */
class Renderer(private val gl: Gl, val quality: Int = 1) {
    companion object {
        val FLY = mapOf("hover" to 0.55f, "striker" to 2.5f, "drone" to 2.1f)
        internal const val ARRIVE = 1.1f // seconds a new unit takes to appear
        internal val FIRE = Rgb.of(1f, 0.5f, 0.12f)
        internal val FIRE2 = Rgb.of(1f, 0.24f, 0.05f)
        internal val WHITE = Rgb.of(1f, 1f, 1f)
        internal val SPARK = Rgb.of(1f, 0.8f, 0.45f)
        internal val SMOKE = Rgb.of(0.16f, 0.15f, 0.15f)
        internal val GREY = Rgb.of(0.7f, 0.7f, 0.72f)
        internal val GREY2 = Rgb.of(0.35f, 0.36f, 0.4f)
        internal val BLACK2 = Rgb.of(0.12f, 0.12f, 0.13f)
        internal val BLACK = Rgb.of(0.02f, 0.02f, 0.03f)
        val ORB = Rgb.of(0.55f, 0.85f, 1f)
        internal val HEAL = Rgb.of(0.35f, 1f, 0.6f)
        internal val BARG = Rgb.of(0.3f, 0.92f, 0.45f)
        internal val BARY = Rgb.of(1f, 0.8f, 0.2f)
        internal val BARR = Rgb.of(1f, 0.3f, 0.2f)
        internal val BARS = Rgb.of(0.45f, 0.85f, 1f)
        internal val GOLD = Rgb.of(1f, 0.82f, 0.3f)
        val YELLOW = Rgb.of(1f, 0.85f, 0.1f)
        val RED = Rgb.of(1f, 0.25f, 0.18f)
        val GREEN = Rgb.of(0.3f, 0.92f, 0.45f)
    }

    /**
     * The framebuffer the picture goes to: 0 for the screen. The off-screen preview sets its own.
     */
    var screenFbo = 0
    val rig = Rig()
    var vw = 1
        private set

    var vh = 1
        private set

    internal var time = 0f
    /** How strongly the tile grid shows, 0 to 1. */
    var grid = 1f
    var shakeOn = true
    lateinit var terrain: Terrain
        private set

    internal lateinit var sim: Sim
    internal val colors = Data.COLORS.map { Rgb.hex(it) }
    internal val grey = Rgb(0.55f, 0.6f, 0.66f)

    // camera, worked out by updateCam
    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    internal val vp = FloatArray(16)
    private val inv = FloatArray(16)
    internal val eye = FloatArray(3)
    internal val camR = FloatArray(3)
    internal val camU = FloatArray(3)
    internal var fov = 32f

    private val partProg = Program(gl, "part", Shaders.PART_VS, Shaders.PART_FS)
    private val worldProg = Program(gl, "world", Shaders.WORLD_VS, Shaders.WORLD_FS)
    private val waterProg = Program(gl, "water", Shaders.WATER_VS, Shaders.WATER_FS)
    private val batchProg = Program(gl, "batch", Shaders.BATCH_VS, Shaders.BATCH_FS)
    private val shadowPart =
        Program(gl, "shadow part", Shaders.SHADOW_PART_VS, Shaders.SHADOW_PART_FS)
    private val shadowWorld =
        Program(gl, "shadow world", Shaders.SHADOW_WORLD_VS, Shaders.SHADOW_WORLD_FS)
    private val pools = HashMap<String, Pool>()
    private val ghosts = HashMap<String, Pool>()
    internal val flat = Batch(gl, 60000)
    internal val glow = Batch(gl, 40000)
    internal val smoke = Batch(gl, 12000)
    internal val bars = Batch(gl, 24000)

    /** A block of the landscape on the graphics chip, and where it is. */
    private class Block(
        val ground: GpuMesh,
        val scenery: GpuMesh,
        val cast: Int,
        val box: FloatArray,
    ) {
        fun delete() {
            ground.delete()
            scenery.delete()
        }
    }

    private var blocks: Array<Block?> = arrayOfNulls(0)
    private var waterMesh: GpuMesh? = null
    private var fogTex = 0
    private val shadowSize = if (quality > 1) 2048 else 1024
    private var shadowTex = 0
    private var shadowFbo = 0
    private val lightVP = FloatArray(16)
    // the glow of High graphics: two small pictures to blur back and forth between
    private val blurProg =
        if (quality > 1) Program(gl, "blur", Shaders.FULL_VS, Shaders.BLUR_FS) else null
    private val fullMesh =
        if (quality > 1)
            GpuMesh(gl, listOf(0 to 3), floatArrayOf(-1f, -1f, 0f, 3f, -1f, 0f, -1f, 3f, 0f), null)
        else null
    private val glowTex = IntArray(2)
    private val glowFbo = IntArray(2)
    private var glowDepth = 0
    private var glowW = 0
    private var glowH = 0
    private var stars = FloatArray(0) // under a space station: x, y, z of each

    internal val views = HashMap<Int, View>()
    internal val born = HashSet<Int>()
    internal val posts = HashMap<Int, Post>()
    internal val fallen = ArrayList<Fallen>()
    internal val rubble = ArrayList<Rubble>()
    internal var parts = ArrayList<Particle>()
    internal var beams = ArrayList<Beam>()
    internal var rings = ArrayList<Ring>()
    internal var chunks = ArrayList<Chunk>()
    internal var decals = ArrayList<Decal>()
    internal var late = ArrayList<Late>()
    internal val shots = HashMap<Int, FloatArray>()
    private val reaches = HashMap<String, Pair<List<IntArray>, List<Array<FloatArray>>>>()
    internal var dustC = Rgb(0.5f, 0.5f, 0.5f)
    /** Called for sounds: a unit arrived, a walker took a step. */
    var onArrive: ((Float, Float) -> Unit)? = null
    var onStep: ((String, Float, Float) -> Unit)? = null

    init {
        if (quality > 0) {
            shadowTex =
                gl.texture(
                    shadowSize,
                    shadowSize,
                    Gl.DEPTH_COMPONENT24,
                    Gl.DEPTH_COMPONENT,
                    Gl.UNSIGNED_INT,
                    true,
                )
            gl.texParameteri(Gl.TEXTURE_2D, Gl.TEXTURE_COMPARE_MODE, Gl.COMPARE_REF_TO_TEXTURE)
            gl.texParameteri(Gl.TEXTURE_2D, Gl.TEXTURE_COMPARE_FUNC, Gl.LEQUAL)
            shadowFbo = gl.genFramebuffer()
            gl.bindFramebuffer(Gl.FRAMEBUFFER, shadowFbo)
            gl.framebufferTexture2D(
                Gl.FRAMEBUFFER,
                Gl.DEPTH_ATTACHMENT,
                Gl.TEXTURE_2D,
                shadowTex,
                0,
            )
            gl.bindFramebuffer(Gl.FRAMEBUFFER, screenFbo)
        }
    }

    // --- scene setup ---
    private fun recast(sim: Sim) {
        this.sim = sim
        views.clear()
        born.clear()
        posts.clear()
        fallen.clear()
        rubble.clear()
        parts = ArrayList()
        beams = ArrayList()
        rings = ArrayList()
        chunks = ArrayList()
        decals = ArrayList()
        late = ArrayList()
        reaches.clear()
    }

    /** Builds the landscape for a battle and forgets everything about the last one. */
    fun load(sim: Sim) {
        recast(sim)
        land(sim.map)
        rig.td = 30f
        rig.dist = 30f
    }

    /** Builds the landscape, or only what is different from the one that is there. */
    fun land(m: GameMap) {
        val old = if (blocks.isEmpty()) null else terrain
        terrain = Terrain(m, quality)
        dustC = Rgb.hex(terrain.th.c).times(0.8f)
        val layout = listOf(0 to 3, 1 to 3, 2 to 3)
        // only what looks different is built again: nothing for another battle on the same map, a
        // few blocks for a stroke in the editor
        val change =
            old?.let { terrain.changedFrom(it) }
                ?: run {
                    blocks.forEach { it?.delete() }
                    blocks = arrayOfNulls(terrain.blocks)
                    (0 until terrain.blocks).toSet()
                }
        for (some in change.chunked(8)) for ((i, b) in terrain.build(some)) {
            blocks[i]?.delete()
            blocks[i] =
                Block(
                    GpuMesh(gl, layout, b.ground, null),
                    GpuMesh(gl, layout, b.scenery, null),
                    b.cast,
                    terrain.box(i),
                )
        }
        waterMesh?.delete()
        val x0 = -Terrain.MARGIN * S
        val x1 = (m.w + Terrain.MARGIN) * S
        val z0 = -Terrain.MARGIN * S
        val z1 = (m.h * Hex.ROW.toFloat() + Terrain.MARGIN) * S
        val y = -0.3f
        waterMesh =
            if (terrain.hasWater)
                GpuMesh(
                    gl,
                    listOf(0 to 3),
                    floatArrayOf(x0, y, z0, x0, y, z1, x1, y, z1, x0, y, z0, x1, y, z1, x1, y, z0),
                    null,
                )
            else null
        fogTex =
            gl.texture(
                terrain.fogW,
                terrain.fogH,
                Gl.RGBA8,
                Gl.RGBA,
                Gl.UNSIGNED_BYTE,
                true,
                terrain.fogPixels,
                fogTex,
            )
        val rnd = Random(7)
        stars =
            if (terrain.th.hard)
                FloatArray(1500) { i ->
                    when (i % 3) {
                        0 -> (rnd.nextFloat() * 1.6f - 0.3f) * m.w * S
                        1 -> -7f - rnd.nextFloat() * 22f
                        else -> (rnd.nextFloat() * 1.6f - 0.3f) * m.h * S
                    }
                }
            else FloatArray(0)
    }

    /** Eases the fog of war towards what [vis] says the team can see (null: everything). */
    fun fog(vis: ByteArray?, dt: Float, instant: Boolean = false) {
        if (!terrain.updateFog(vis, dt, instant)) return
        gl.bindTexture(Gl.TEXTURE_2D, fogTex)
        gl.texSubImage2D(
            Gl.TEXTURE_2D,
            0,
            0,
            0,
            terrain.fogW,
            terrain.fogH,
            Gl.RGBA,
            Gl.UNSIGNED_BYTE,
            terrain.fogPixels,
        )
    }

    fun resize(w: Int, h: Int) {
        vw = max(1, w)
        vh = max(1, h)
        fov = if (vw < vh) 46f else 32f
    }

    /**
     * Gives back the graphics memory this renderer holds: the landscape, the shadow map and the
     * small pictures. Call it before making another in its place.
     */
    fun dispose() {
        blocks.forEach { it?.delete() }
        blocks = arrayOfNulls(0)
        waterMesh?.delete()
        waterMesh = null
        fullMesh?.delete()
        dropGlow()
        for (t in intArrayOf(fogTex, shadowTex, picTex, picDepth)) if (t != 0) gl.deleteTexture(t)
        fogTex = 0
        shadowTex = 0
        picTex = 0
        picDepth = 0
        if (shadowFbo != 0) gl.deleteFramebuffer(shadowFbo)
        shadowFbo = 0
        if (picFbo != 0) gl.deleteFramebuffer(picFbo)
        picFbo = 0
        for (pr in
            listOf(
                partProg,
                worldProg,
                waterProg,
                batchProg,
                shadowPart,
                shadowWorld,
                blurProg,
            )) if (pr != null) gl.deleteProgram(pr.id)
    }

    private fun dropGlow() {
        for (i in 0..1) {
            if (glowTex[i] != 0) gl.deleteTexture(glowTex[i])
            if (glowFbo[i] != 0) gl.deleteFramebuffer(glowFbo[i])
            glowTex[i] = 0
            glowFbo[i] = 0
        }
        if (glowDepth != 0) gl.deleteTexture(glowDepth)
        glowDepth = 0
        glowW = 0
    }

    private fun sizeGlow(w: Int, h: Int) {
        if (w == glowW && h == glowH) return
        dropGlow()
        glowW = w
        glowH = h
        fun tex(format: Int, layout: Int, type: Int) =
            gl.texture(w, h, format, layout, type, layout == Gl.RGBA)
        glowDepth = tex(Gl.DEPTH_COMPONENT24, Gl.DEPTH_COMPONENT, Gl.UNSIGNED_INT)
        for (i in 0..1) {
            glowTex[i] = tex(Gl.RGBA8, Gl.RGBA, Gl.UNSIGNED_BYTE)
            glowFbo[i] = gl.genFramebuffer()
            gl.bindFramebuffer(Gl.FRAMEBUFFER, glowFbo[i])
            gl.framebufferTexture2D(
                Gl.FRAMEBUFFER,
                Gl.COLOR_ATTACHMENT0,
                Gl.TEXTURE_2D,
                glowTex[i],
                0,
            )
            if (i == 0)
                gl.framebufferTexture2D(
                    Gl.FRAMEBUFFER,
                    Gl.DEPTH_ATTACHMENT,
                    Gl.TEXTURE_2D,
                    glowDepth,
                    0,
                )
        }
    }

    /**
     * Beams, sparks, lights and new arrivals shine a little past their edges. Models stand in front
     * of what is behind them, which is why they are drawn here too.
     */
    private fun shine() {
        val pr = blurProg ?: return
        sizeGlow(max(1, vw / 4), max(1, vh / 4))
        gl.bindFramebuffer(Gl.FRAMEBUFFER, glowFbo[0])
        gl.viewport(0, 0, glowW, glowH)
        gl.clearColor(0f, 0f, 0f, 1f)
        gl.depthMask(true)
        gl.disable(Gl.BLEND)
        gl.clear(Gl.COLOR_BUFFER_BIT or Gl.DEPTH_BUFFER_BIT)
        partProg.use()
        partProg.f1("uGhost", 0f)
        partProg.f1("uBloom", 1f)
        for (p in pools.values) p.draw()
        partProg.f1("uBloom", 0f)
        gl.enable(Gl.BLEND)
        gl.depthMask(false)
        gl.blendFunc(Gl.SRC_ALPHA, Gl.ONE)
        batchProg.use()
        glow.draw()
        gl.disable(Gl.BLEND)
        gl.disable(Gl.DEPTH_TEST)
        pr.use()
        pr.i1("uTex", 0)
        gl.activeTexture(Gl.TEXTURE0)
        for (k in 0 until 4) {
            val to = 1 - k % 2
            val r = 1f + (k / 2) * 1.3f
            gl.bindFramebuffer(Gl.FRAMEBUFFER, glowFbo[to])
            gl.bindTexture(Gl.TEXTURE_2D, glowTex[1 - to])
            pr.f3("uStep", if (to == 1) r / glowW else 0f, if (to == 0) r / glowH else 0f, 1f)
            fullMesh!!.draw()
        }
        gl.bindFramebuffer(Gl.FRAMEBUFFER, screenFbo)
        gl.viewport(0, 0, vw, vh)
        gl.enable(Gl.BLEND)
        gl.blendFunc(Gl.SRC_ALPHA, Gl.ONE)
        gl.bindTexture(Gl.TEXTURE_2D, glowTex[0])
        pr.f3("uStep", 0f, 0f, 0.42f)
        fullMesh!!.draw()
        gl.enable(Gl.DEPTH_TEST)
        batchProg.use()
    }

    // --- camera ---
    /** Moves the view by a drag of dx, dy screen pixels. */
    fun pan(dx: Float, dy: Float) {
        val k = rig.dist * 2 * tan(fov * PIf / 360) / vh
        val c = cos(rig.yaw)
        val s = sin(rig.yaw)
        val fy = dy * k / sin(rig.pitch)
        val fx = dx * k
        rig.tx -= fx * c + fy * s
        rig.tz -= -fx * s + fy * c
        clampCam()
    }

    /** How far past the edge of the map the view may go: in a lesson, panels stand beside it. */
    var slack = 0f

    fun clampCam() {
        rig.tx = rig.tx.coerceIn(-slack, sim.map.w * S + slack)
        rig.tz = rig.tz.coerceIn(-slack, sim.map.h * Hex.ROW.toFloat() * S + slack)
        rig.td = rig.td.coerceIn(11f, farthest())
    }

    /** How far out the view goes: far enough to see all of a large map. */
    private fun farthest(): Float {
        val t = 2 * tan(fov * PIf / 360)
        return max(
                max(sim.map.h * Hex.ROW.toFloat() * S / t, sim.map.w * S / t * vh / vw) * 1.02f,
                105f,
            )
            .coerceAtMost(190f)
    }

    /** Zooms by a factor, keeping the point under sx, sy (if given) where it is. */
    fun zoom(f: Float, sx: Float = Float.NaN, sy: Float = 0f) {
        val before = if (sx.isNaN()) null else ground(sx, sy)
        val o = rig.td
        rig.td *= f
        clampCam()
        if (before != null) {
            val k = 1 - rig.td / o
            rig.tx += (before[0] - rig.tx) * k
            rig.tz += (before[2] - rig.tz) * k
            clampCam()
        }
    }

    /**
     * Shows as much of the map as will do, a little to the right of the middle, clear of what is
     * down the left side of the editor.
     */
    fun lookWhole() {
        val r = whole()
        rig.tx = r[0]
        rig.tz = r[1]
        rig.td = r[2]
    }

    private fun whole(): FloatArray {
        val was = floatArrayOf(rig.tx, rig.tz, rig.td)
        val t = 2 * tan(fov * PIf / 360)
        val m = sim.map
        look(
            m.w / 2,
            m.h / 2,
            max(m.w * S / (t * vw / vh * 0.55f), m.h * Hex.ROW.toFloat() * S / (t * 0.7f))
                .coerceIn(30f, 105f),
        )
        rig.tx -= rig.td * t * vw / vh * 0.19f
        clampCam()
        return floatArrayOf(rig.tx, rig.tz, rig.td).also {
            rig.tx = was[0]
            rig.tz = was[1]
            rig.td = was[2]
        }
    }

    /** Whether the view is anywhere else, or turned. */
    fun offWhole(): Boolean {
        val r = whole()
        return abs(angd(0f, rig.ty)) > 0.06f ||
            abs(rig.td / r[2] - 1) > 0.08f ||
            max(abs(rig.tx - r[0]), abs(rig.tz - r[1])) > S * 1.5f
    }

    /** Points the camera at a tile. */
    fun look(c: Int, r: Int, dist: Float = 0f) {
        rig.tx = wx(Hex.planeX(c, r))
        rig.tz = wx(Hex.planeY(r))
        if (dist > 0) rig.td = dist
        clampCam()
    }

    /** Moves the camera so that a tile comes to a place on the screen. */
    fun bring(c: Int, r: Int, sx: Float, sy: Float) {
        val p = ground(sx, sy)
        val k = rig.td / rig.dist
        rig.tx = wx(Hex.planeX(c, r)) - (p[0] - rig.x) * k
        rig.tz = wx(Hex.planeY(r)) - (p[2] - rig.z) * k
        clampCam()
    }

    /** Skips the easing: the camera is where it was heading. */
    fun jump() {
        rig.x = rig.tx
        rig.z = rig.tz
        rig.dist = rig.td
        rig.yaw = rig.ty
    }

    fun updateCam(dt: Float) {
        val r = rig
        val k = 1 - exp(-dt * 11)
        r.x = lerp(r.x, r.tx, k)
        r.z = lerp(r.z, r.tz, k)
        r.dist = lerp(r.dist, r.td, k)
        r.yaw += angd(r.yaw, r.ty) * k
        r.pitch =
            // fairly steep, so a finger lands on the tile it means
            lerp(0.92f, 1.26f, ((r.dist - 14) / 55).coerceIn(0f, 1f))
        r.shake *= exp(-dt * 6)
        val q = if (shakeOn) r.shake else 0f
        val ox = rand(-q, q)
        val oy = rand(-q, q)
        val cp = cos(r.pitch)
        val sp = sin(r.pitch)
        eye[0] = r.x + sin(r.yaw) * cp * r.dist + ox
        eye[1] = sp * r.dist + oy
        eye[2] = r.z + cos(r.yaw) * cp * r.dist
        Mat4.perspective(proj, fov, vw.toFloat() / vh, 1f, 400f)
        Mat4.lookAt(view, eye[0], eye[1], eye[2], r.x + ox, 0.3f, r.z + oy)
        Mat4.mul(vp, proj, view)
        Mat4.invert(inv, vp)
        camR[0] = view[0]
        camR[1] = view[4]
        camR[2] = view[8]
        camU[0] = view[1]
        camU[1] = view[5]
        camU[2] = view[9]
        // the sun's view of the area around the camera, snapped to steps so shadows don't crawl
        val e = min(r.dist * 0.75f, 115f)
        val f = max(1f, e / 62f)
        val step = e / 64
        val gx = floor(r.x / step) * step
        val gz = floor(r.z / step) * step
        val lv = FloatArray(16)
        Mat4.lookAt(lv, gx - 26 * f, 50f * f, gz - 20 * f, gx, 0f, gz)
        Mat4.mul(lightVP, M.ortho(-e, e, -e, e, 1f, 130f * f), lv)
    }

    /** Whether any of a block can be seen through a camera. */
    private fun inView(m: FloatArray, b: FloatArray): Boolean {
        val out = IntArray(4)
        for (i in 0 until 8) {
            val x = b[if (i and 1 == 0) 0 else 2]
            val z = b[if (i and 2 == 0) 1 else 3]
            val y = if (i and 4 == 0) Terrain.DEEP.toFloat() else 9f
            val cx = m[0] * x + m[4] * y + m[8] * z + m[12]
            val cy = m[1] * x + m[5] * y + m[9] * z + m[13]
            val cw = m[3] * x + m[7] * y + m[11] * z + m[15]
            if (cx < -cw) out[0]++
            if (cx > cw) out[1]++
            if (cy < -cw) out[2]++
            if (cy > cw) out[3]++
        }
        return out.none { it == 8 }
    }

    /** The point on the ground (or at height [y]) under a screen position. */
    fun ground(sx: Float, sy: Float, y: Float = 0f): FloatArray {
        fun un(z: Float): FloatArray {
            val x = sx / vw * 2 - 1
            val yy = 1 - sy / vh * 2
            val w = inv[3] * x + inv[7] * yy + inv[11] * z + inv[15]
            return floatArrayOf(
                (inv[0] * x + inv[4] * yy + inv[8] * z + inv[12]) / w,
                (inv[1] * x + inv[5] * yy + inv[9] * z + inv[13]) / w,
                (inv[2] * x + inv[6] * yy + inv[10] * z + inv[14]) / w,
            )
        }
        val d = V.norm(V.sub(un(0.5f), eye))
        val t = (y - eye[1]) / min(d[1], -0.02f)
        return floatArrayOf(eye[0] + d[0] * t, y, eye[2] + d[2] * t)
    }

    /** The tile under a screen position (it may be off the map). */
    fun tileAt(sx: Float, sy: Float): IntArray {
        val p = ground(sx, sy)
        return Hex.fromPlane((p[0] / S - 0.5f).toDouble(), (p[2] / S - 0.5f).toDouble())
    }

    /** Where a point in the world is on screen: x, y in pixels, and depth. */
    fun project(x: Float, y: Float, z: Float): FloatArray {
        val w = vp[3] * x + vp[7] * y + vp[11] * z + vp[15]
        return floatArrayOf(
            ((vp[0] * x + vp[4] * y + vp[8] * z + vp[12]) / w + 1) * vw / 2,
            (1 - (vp[1] * x + vp[5] * y + vp[9] * z + vp[13]) / w) * vh / 2,
            (vp[2] * x + vp[6] * y + vp[10] * z + vp[14]) / w,
        )
    }

    /** Screen position and pick radius of a unit, or null if it isn't drawn. */
    fun screen(id: Int): FloatArray? {
        val v = views[id] ?: return null
        return spot((sim.byId[id] ?: return null).t, v.x, v.y, v.z)
    }

    /** The same for a unit that is only planned, standing on its tile. */
    fun screen(kind: String, x: Int, y: Int) =
        spot(
            kind,
            wx(Hex.planeX(x, y)),
            when (kind) {
                "striker" -> 2.5f
                "drone" -> 2.1f
                "hover" -> 0.55f
                else -> 0f
            },
            wx(Hex.planeY(y)),
        )

    private fun spot(kind: String, x: Float, y: Float, z: Float): FloatArray {
        val t = Data.T.getValue(kind)
        val h = if (kind == "hq") 0.9f else if (t.arm) 1.2f else 0.4f
        val p = project(x, y + h, z)
        val k = vh / (2 * tan(fov * PIf / 360) * rig.dist)
        return floatArrayOf(
            p[0],
            p[1],
            k * (if (t.cls == "s") 1.15f else if (t.arm) 1.2f else 0.95f),
        )
    }

    // --- drawing helpers ---
    internal fun part(k: String, m: FloatArray, st: St) {
        (if (st.ghost) ghosts.getOrPut(k) { Pool(gl, Meshes.get(k)) }
            else pools.getOrPut(k) { Pool(gl, Meshes.get(k)) })
            .push(m, st.team, st.fx)
    }

    fun col(o: Int): Rgb = if (o < 0) grey else colors[sim.s.cfg.players[o].color % colors.size]

    internal var flatGround = false

    internal fun h(x: Float, z: Float) = if (flatGround) 0f else terrain.h(x, z)

    // --- flat marks for planning ---
    internal fun floor(x: Float, y: Float, z: Float, r: Float) =
        arrayOf(
            V.of(x - r, y, z - r),
            V.of(x + r, y, z - r),
            V.of(x + r, y, z + r),
            V.of(x - r, y, z + r),
        )

    /** A line lying on the ground between two plane positions. */
    fun line(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        w: Float,
        col: Rgb,
        al: Float,
        dash: Boolean = false,
    ) {
        val x0 = wx(ax)
        val z0 = wx(ay)
        val x1 = wx(bx)
        val z1 = wx(by)
        val dx = x1 - x0
        val dz = z1 - z0
        val l = kotlin.math.hypot(dx, dz)
        if (l < 0.01f) return
        val n = max(1, ceil(l / 0.7f).toInt())
        val px = -dz / l * w / 2
        val pz = dx / l * w / 2
        val k = if (dash) 5f else 0f
        for (i in 0 until n) {
            if (flat.full(6)) return
            val s = i.toFloat() / n
            val e = (i + 1f) / n
            val sx = x0 + dx * s
            val sz = z0 + dz * s
            val ex = x0 + dx * e
            val ez = z0 + dz * e
            val ha = max(0f, h(sx, sz)) + 0.12f
            val hb = max(0f, h(ex, ez)) + 0.12f
            val u0 = s * l * 1.3f
            val u1 = e * l * 1.3f
            flat.v(sx + px, ha, sz + pz, col, al, u0, 0f, k)
            flat.v(sx - px, ha, sz - pz, col, al, u0, 1f, k)
            flat.v(ex - px, hb, ez - pz, col, al, u1, 1f, k)
            flat.v(sx + px, ha, sz + pz, col, al, u0, 0f, k)
            flat.v(ex - px, hb, ez - pz, col, al, u1, 1f, k)
            flat.v(ex + px, hb, ez + pz, col, al, u1, 0f, k)
        }
    }

    /** A circle on the ground around a plane position; radius in tiles. */
    fun circle(x: Float, y: Float, r: Float, w: Float, col: Rgb, al: Float, fill: Float = 0f) {
        val n = max(28, ceil(r * 14).toInt())
        val cx = wx(x)
        val cz = wx(y)
        val rr = r * S
        fun p(q: Float, d: Float): FloatArray {
            val px = cx + sin(q) * d
            val pz = cz + cos(q) * d
            return V.of(px, max(0f, h(px, pz)) + 0.1f, pz)
        }
        for (i in 0 until n) {
            val a = i.toFloat() / n * 2 * PIf
            val b = (i + 1f) / n * 2 * PIf
            flat.quad(p(a, rr), p(b, rr), p(b, rr - w), p(a, rr - w), col, al)
            if (fill > 0)
                flat.quad(
                    p(a, rr - w),
                    p(b, rr - w),
                    V.of(cx, 0.1f, cz),
                    V.of(cx, 0.1f, cz),
                    col,
                    fill,
                )
        }
    }

    /** A broken ring on the ground: the mark for "selected" and "can be picked". */
    fun dashRing(x: Float, y: Float, r: Float, w: Float, col: Rgb, al: Float, n: Int = 8) {
        val cx = wx(x)
        val cz = wx(y)
        val rr = r * S
        val t = time * 0.6f
        fun p(q: Float, d: Float) = V.of(cx + sin(q) * d, 0.2f, cz + cos(q) * d)
        for (i in 0 until n) for (j in 0 until 4) {
            val a = t + (i + j * 0.16f) / n * 2 * PIf
            val b = a + 0.16f / n * 2 * PIf
            flat.quad(p(a, rr), p(b, rr), p(b, rr - w), p(a, rr - w), col, al)
        }
    }

    /** A broken outline around one hex: a place that can be chosen. */
    fun hexDash(c: Int, r: Int, col: Rgb, al: Float, size: Float = 0.9f) {
        val cx = wx(Hex.planeX(c, r))
        val cz = wx(Hex.planeY(r))
        val rr = S * 0.577f * size
        fun p(i: Int, q: Float): FloatArray {
            val a = (i + 0.5f) * PIf / 3
            return V.of(cx + cos(a) * rr * q, 0.19f, cz + sin(a) * rr * q)
        }
        for (i in 0 until 6) {
            val a = p(i, 1f)
            val b = p(i + 1, 1f)
            val c2 = p(i, 0.84f)
            val d = p(i + 1, 0.84f)
            flat.quad(
                V.lerp(a, b, 0.14f),
                V.lerp(a, b, 0.86f),
                V.lerp(c2, d, 0.86f),
                V.lerp(c2, d, 0.14f),
                col,
                al,
            )
        }
    }

    /** Colours in one hex. */
    fun tile(c: Int, r: Int, col: Rgb, al: Float, size: Float = 0.93f) {
        val cx = wx(Hex.planeX(c, r))
        val cz = wx(Hex.planeY(r))
        val rr = S * 0.577f * size
        fun p(i: Int): FloatArray {
            val a = (i + 0.5f) * PIf / 3
            return V.of(cx + cos(a) * rr, 0.17f, cz + sin(a) * rr)
        }
        for (i in 0 until 6 step 2) flat.quad(
            V.of(cx, 0.17f, cz),
            p(i),
            p(i + 1),
            p(i + 2),
            col,
            al,
        )
    }

    /**
     * Outline around every tile within [far] (and not closer than [near]) of a tile: a weapon's
     * reach.
     */
    fun reach(c: Int, r: Int, far: Int, near: Int, col: Rgb, al: Float, fill: Float = 0f) {
        val g =
            reaches.getOrPut("$c,$r,$far,$near") {
                // worked out once per tile and range, drawn every frame
                if (reaches.size > 80) reaches.clear()
                val inRange = HashSet<Int>()
                val rr = S * 0.577f
                val tiles = ArrayList<IntArray>()
                val edges = ArrayList<Array<FloatArray>>()
                val w = sim.map.w
                for (t in Hex.disc(c, r, far)) if (terrain.ok(t[0], t[1]))
                    inRange.add(t[1] * w + t[0])
                if (near > 0) for (t in Hex.disc(c, r, near - 1)) inRange.remove(t[1] * w + t[0])
                for (k in inRange) {
                    val a = k % w
                    val b = k / w
                    val cx = wx(Hex.planeX(a, b))
                    val cz = wx(Hex.planeY(b))
                    tiles.add(intArrayOf(a, b))
                    Hex.around(a, b).forEachIndexed { i, n ->
                        if (
                            !(n[0] in 0 until w && inRange.contains(n[1] * w + n[0]) && n[1] >= 0)
                        ) {
                            fun p(j: Int, q: Float): FloatArray {
                                val an = (j - 0.5f) * PIf / 3
                                return V.of(cx + cos(an) * rr * q, 0.19f, cz + sin(an) * rr * q)
                            }
                            edges.add(arrayOf(p(i, 1f), p(i + 1, 1f), p(i + 1, 0.92f), p(i, 0.92f)))
                        }
                    }
                }
                tiles to edges
            }
        if (fill > 0) for (t in g.first) tile(t[0], t[1], col, fill, 1f)
        for (e in g.second) flat.quad(e[0], e[1], e[2], e[3], col, al)
    }

    /** Four turning brackets around a world position. */
    fun reticle(x: Float, y: Float, z: Float, r: Float, col: Rgb, al: Float = 1f) {
        val t = time * 0.9f
        val q = r * (1 + sin(time * 5) * 0.05f)
        for (i in 0 until 4) for (j in 0 until 7) {
            val a = t + i * PIf / 2 + j * 0.11f
            val b = a + 0.112f
            val w = if (j == 0 || j == 6) 0.26f else 0.09f
            flat.quad(
                V.of(x + sin(a) * q, y, z + cos(a) * q),
                V.of(x + sin(b) * q, y, z + cos(b) * q),
                V.of(x + sin(b) * (q - w), y, z + cos(b) * (q - w)),
                V.of(x + sin(a) * (q - w), y, z + cos(a) * (q - w)),
                col,
                al,
            )
        }
    }

    /** Part of a circle around a station: how far along its capture is. */
    internal fun arc(x: Float, z: Float, r: Float, f: Float, col: Rgb) {
        val n = 40
        for (i in 0 until (n * f).toInt()) {
            val a = i.toFloat() / n * 2 * PIf
            val b = (i + 1f) / n * 2 * PIf
            glow.quad(
                V.of(x + sin(a) * r, 0.2f, z + cos(a) * r),
                V.of(x + sin(b) * r, 0.2f, z + cos(b) * r),
                V.of(x + sin(b) * (r + 0.16f), 0.2f, z + cos(b) * (r + 0.16f)),
                V.of(x + sin(a) * (r + 0.16f), 0.2f, z + cos(a) * (r + 0.16f)),
                col,
                0.9f,
            )
        }
    }

    // --- small pictures of the models, for the build list ---
    private var picFbo = 0
    private var picTex = 0
    private var picDepth = 0
    private var picW = 0
    private var picH = 0

    /**
     * A picture of one unit type in a team's colour: [w] x [h] pixels, each 0xAARRGGBB, top row
     * first, see-through around the model. Call it between frames, on the drawing thread.
     */
    fun portrait(type: String, color: Int, w: Int, h: Int): IntArray {
        if (picFbo == 0 || picW != w || picH != h) {
            if (picFbo != 0) {
                gl.deleteFramebuffer(picFbo)
                gl.deleteTexture(picTex)
                gl.deleteTexture(picDepth)
            }
            picW = w
            picH = h
            picTex = gl.texture(w, h, Gl.RGBA8, Gl.RGBA, Gl.UNSIGNED_BYTE, true)
            picDepth =
                gl.texture(w, h, Gl.DEPTH_COMPONENT24, Gl.DEPTH_COMPONENT, Gl.UNSIGNED_INT, false)
            picFbo = gl.genFramebuffer()
            gl.bindFramebuffer(Gl.FRAMEBUFFER, picFbo)
            gl.framebufferTexture2D(Gl.FRAMEBUFFER, Gl.COLOR_ATTACHMENT0, Gl.TEXTURE_2D, picTex, 0)
            gl.framebufferTexture2D(Gl.FRAMEBUFFER, Gl.DEPTH_ATTACHMENT, Gl.TEXTURE_2D, picDepth, 0)
        }
        // stand the model on flat ground at the origin, alone
        for (p in pools.values) p.n = 0
        flatGround = true
        val shake = rig.shake
        val step = onStep
        onStep = null
        val v = View()
        v.yaw = 0.65f
        v.aimW = 0.65f
        draw(
            type,
            3,
            v,
            St(colors[color % colors.size], floatArrayOf(0f, 99f, 1f, 0f), false),
            0f,
            false,
        )
        flatGround = false
        rig.shake = shake
        onStep = step
        flat.reset()
        glow.reset()
        smoke.reset()
        for (p in pools.values) p.upload()
        val (y, d) =
            when (type) {
                "mech" -> 1.55f to 9.4f
                "spider" -> 0.85f to 8.6f
                "factory" -> 0.8f to 8.4f
                "hq" -> 0.9f to 8f
                "plasma" -> 1.2f to 8.6f
                "laser",
                "rocket",
                "incend",
                "aegis",
                "reactor",
                "repair" -> 0.8f to 7.2f
                "silo" -> 0.7f to 7.2f
                "striker" -> 2.6f to 6.2f
                "drone" -> 2.2f to 4.4f
                "droid" -> 0.6f to 5.2f
                else -> 0.62f to 6.2f
            }
        val pr = FloatArray(16)
        val vw4 = FloatArray(16)
        val pv = FloatArray(16)
        val ex = 0.1f * d
        val ey = y + d * 0.45f
        val ez = d * 0.86f
        Mat4.perspective(pr, 24f, w.toFloat() / h, 0.1f, 60f)
        Mat4.lookAt(vw4, ex, ey, ez, 0f, y, 0f)
        Mat4.mul(pv, pr, vw4)
        // depth can only be cleared while it can be written, and whatever drew last (the buttons,
        // on Linux) may have switched that off
        gl.depthMask(true)
        gl.bindFramebuffer(Gl.FRAMEBUFFER, picFbo)
        gl.viewport(0, 0, w, h)
        gl.clearColor(0f, 0f, 0f, 0f)
        gl.clear(Gl.COLOR_BUFFER_BIT or Gl.DEPTH_BUFFER_BIT)
        gl.enable(Gl.DEPTH_TEST)
        gl.disable(Gl.BLEND)
        gl.disable(Gl.CULL_FACE)
        val th = terrain.th
        val p = partProg
        p.use()
        val sun = V.norm(V.of(3f, 6f, 5f))
        val sk = Rgb.hex(0xdfeeff).times(2.2f)
        val gd = Rgb.hex(0x445566).times(2.2f)
        val sky = Rgb.hex(th.sky)
        val gnd = Rgb.hex(th.gnd)
        p.m4("uVP", pv)
        p.f3("uSunDir", sun[0], sun[1], sun[2])
        p.f3("uSunCol", 3.6f, 3.6f, 3.6f)
        p.f3("uEye", ex, ey, ez)
        p.f1("uTime", time)
        p.f3("uHemiSky", sk.r, sk.g, sk.b)
        p.f3("uHemiGnd", gd.r, gd.g, gd.b)
        p.f3("uSky", sky.r, sky.g, sky.b)
        p.f3("uGnd", gnd.r, gnd.g, gnd.b)
        p.f1("uEnv", 0.85f)
        p.f1("uShadowOn", 0f)
        p.f1("uGhost", 0f)
        p.m4("uLVP", lightVP)
        gl.activeTexture(Gl.TEXTURE0 + 1)
        gl.bindTexture(Gl.TEXTURE_2D, shadowTex)
        p.i1("uShadow", 1)
        gl.activeTexture(Gl.TEXTURE0)
        for (q in pools.values) q.draw()
        val px = Buffers.bytes(w * h * 4)
        gl.readPixels(0, 0, w, h, Gl.RGBA, Gl.UNSIGNED_BYTE, px)
        gl.bindFramebuffer(Gl.FRAMEBUFFER, screenFbo)
        gl.bindVertexArray(0)
        for (q in pools.values) q.upload() // nothing of the picture stays for the next frame
        val out = IntArray(w * h)
        for (r in 0 until h) for (c in 0 until w) {
            val i = ((h - 1 - r) * w + c) * 4
            out[r * w + c] =
                ((px.get(i + 3).toInt() and 255) shl 24) or
                    ((px.get(i).toInt() and 255) shl 16) or
                    ((px.get(i + 1).toInt() and 255) shl 8) or
                    (px.get(i + 2).toInt() and 255)
        }
        return out
    }

    // --- the frame ---
    /** Draws everything asked for since the last frame. */
    fun frame(dt: Float) {
        time += dt
        val th = terrain.th
        val sun = V.norm(V.of(-26f, 50f, -20f))
        val fogc = th.fog
        for (p in pools.values) p.upload()
        for (p in ghosts.values) p.upload()
        // stars stay the same size on the screen however far the view is zoomed out
        val dot = rig.dist * 0.0011f
        val starC = Rgb.of(0.67f, 0.8f, 1f)
        for (i in stars.indices step 3) {
            val x = stars[i]
            val y = stars[i + 1]
            val z = stars[i + 2]
            fun c(a: Float, b: Float) =
                V.of(
                    x + (camR[0] * a + camU[0] * b) * dot,
                    y + (camR[1] * a + camU[1] * b) * dot,
                    z + (camR[2] * a + camU[2] * b) * dot,
                )
            flat.quad(
                c(-1f, -1f),
                c(1f, -1f),
                c(1f, 1f),
                c(-1f, 1f),
                starC,
                0.35f + 0.5f * ((i * 37) % 17) / 17f,
            )
        }
        gl.enable(Gl.DEPTH_TEST)
        gl.depthMask(true)
        gl.disable(Gl.BLEND)
        gl.disable(Gl.CULL_FACE)
        if (quality > 0) { // what the sun sees
            gl.bindFramebuffer(Gl.FRAMEBUFFER, shadowFbo)
            gl.viewport(0, 0, shadowSize, shadowSize)
            gl.clear(Gl.DEPTH_BUFFER_BIT)
            shadowWorld.use()
            shadowWorld.m4("uVP", lightVP)
            for (b in blocks) if (b != null && inView(lightVP, b.box)) b.scenery.draw(n = b.cast)
            shadowPart.use()
            shadowPart.m4("uVP", lightVP)
            for (p in pools.values) p.draw()
            gl.bindFramebuffer(Gl.FRAMEBUFFER, screenFbo)
        }
        gl.viewport(0, 0, vw, vh)
        val back = if (th.hard) th.bed else fogc // round and under a station there is only space
        gl.clearColor(
            ((back shr 16) and 255) / 255f,
            ((back shr 8) and 255) / 255f,
            (back and 255) / 255f,
            1f,
        )
        gl.clear(Gl.COLOR_BUFFER_BIT or Gl.DEPTH_BUFFER_BIT)
        fun bounds(p: Program) {
            p.f3("uFrom", 0f, 0f, 0f)
            p.f3("uTo", sim.map.w * S, 0f, sim.map.h * Hex.ROW.toFloat() * S)
        }
        fun light(p: Program) {
            p.m4("uVP", vp)
            p.m4("uLVP", lightVP)
            p.f3("uSunDir", sun[0], sun[1], sun[2])
            p.f3("uEye", eye[0], eye[1], eye[2])
            p.f1("uTime", time)
            val sc = Rgb.hex(th.sun)
            p.f3("uSunCol", sc.r * th.sunI, sc.g * th.sunI, sc.b * th.sunI)
            val hi = if (quality > 0) 1.1f else 1.9f
            val a = Rgb.hex(th.amb)
            val g = Rgb.hex(th.gnd)
            p.f3("uHemiSky", a.r * hi, a.g * hi, a.b * hi)
            p.f3("uHemiGnd", g.r * hi, g.g * hi, g.b * hi)
            val sk = Rgb.hex(th.sky)
            p.f3("uSky", sk.r, sk.g, sk.b)
            p.f3("uGnd", g.r, g.g, g.b)
            p.rgb("uFogCol", fogc)
            p.f1("uEnv", if (quality > 0) 0.85f else 0f)
            p.f1("uHaze", max(0f, rig.dist / 92f - 1))
            bounds(p)
            p.f1("uShadowOn", if (quality > 0) 1f else 0f)
            gl.activeTexture(Gl.TEXTURE0 + 1)
            gl.bindTexture(Gl.TEXTURE_2D, shadowTex)
            p.i1("uShadow", 1)
            gl.activeTexture(Gl.TEXTURE0)
        }
        fun fogUniforms(p: Program) {
            gl.activeTexture(Gl.TEXTURE0)
            gl.bindTexture(Gl.TEXTURE_2D, fogTex)
            p.i1("uFog", 0)
            p.f3("uFO", -1f, -1f, 0f)
            p.f3(
                "uFS",
                terrain.fogW.toFloat() / Terrain.RES,
                terrain.fogH.toFloat() / Terrain.RES,
                0f,
            )
            p.rgb("uFowC", 0x0a1420)
        }
        // ground and scenery
        worldProg.use()
        light(worldProg)
        fogUniforms(worldProg)
        worldProg.f1("uGround", 1f)
        worldProg.f1("uHard", if (th.hard) 1f else 0f)
        worldProg.f1("uRough", if (th.hard) 0.55f else 0.93f)
        worldProg.f1("uMetal", if (th.hard) 0.35f else 0f)
        worldProg.f1("uGrid", grid)
        val near = blocks.filter { it != null && inView(vp, it.box) }
        for (b in near) b!!.ground.draw()
        worldProg.f1("uGround", 0f)
        worldProg.f1("uRough", 0.85f)
        worldProg.f1("uMetal", if (th.hard) 0.4f else 0f)
        for (b in near) b!!.scenery.draw()
        // models
        partProg.use()
        light(partProg)
        partProg.f1("uGhost", 0f)
        for (p in pools.values) p.draw()
        // see-through things, back to front by kind
        gl.enable(Gl.BLEND)
        gl.blendFunc(Gl.SRC_ALPHA, Gl.ONE_MINUS_SRC_ALPHA)
        gl.depthMask(false)
        waterMesh?.let {
            waterProg.use()
            waterProg.m4("uVP", vp)
            waterProg.f1("uTime", time)
            waterProg.f1("uPit", if (th.hard) 1f else 0f)
            waterProg.rgb("uC", Terrain.water(terrain.map.theme))
            waterProg.rgb("uHot", Terrain.THEMES.getValue("lava").water)
            waterProg.rgb("uSky", th.sky)
            bounds(waterProg)
            fogUniforms(waterProg)
            it.draw()
        }
        batchProg.use()
        batchProg.m4("uVP", vp)
        batchProg.f1("uTime", time)
        flat.draw()
        partProg.use()
        partProg.f1("uGhost", 1f)
        for (p in ghosts.values) p.draw()
        batchProg.use()
        smoke.draw()
        gl.blendFunc(Gl.SRC_ALPHA, Gl.ONE)
        glow.draw(keep = quality > 1)
        if (quality > 1) shine()
        gl.blendFunc(Gl.SRC_ALPHA, Gl.ONE_MINUS_SRC_ALPHA)
        gl.disable(Gl.DEPTH_TEST)
        bars.draw()
        gl.enable(Gl.DEPTH_TEST)
        gl.depthMask(true)
        gl.disable(Gl.BLEND)
        gl.bindVertexArray(0)
    }
}
