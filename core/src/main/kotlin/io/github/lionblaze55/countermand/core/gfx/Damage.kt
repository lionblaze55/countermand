/*
 * What being hurt looks like. It is the same for everything on the board, so that a glance tells how
 * much is left of it: a first knock throws sparks, at half its health it smokes and leans, at a
 * quarter it burns and its lights fail, and then it comes down in pieces. What is repaired goes back
 * through the same steps.
 */
package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Node
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

private fun rnd() = Random.nextFloat()

/**
 * How bad it is: 0 for hardly a scratch, 1 for a knock, 2 for less than half, 3 for nearly gone.
 */
internal fun harm(f: Float) = if (f > 0.75f) 0 else if (f > 0.5f) 1 else if (f > 0.25f) 2 else 3

private val LEAN = floatArrayOf(0f, 0.015f, 0.05f, 0.11f)
private val SOOT = floatArrayOf(0f, 0.06f, 0.17f, 0.3f)

/**
 * Marks a unit or a building with what it has been through: soot, failing lights, a list to one
 * side, and whatever flies off it. [f] is the health it has left, [size] how large it is, [top] how
 * high up its wounds are, and [seed] keeps them in the same places from frame to frame.
 */
internal fun Renderer.hurt(
    v: View,
    st: St,
    f: Float,
    size: Float,
    top: Float,
    seed: Int,
    building: Boolean,
    dt: Float,
) {
    val now = harm(f)
    if (v.harm < 0) v.harm = now
    if (now > v.harm) {
        // a piece comes off at every step down
        wreck(v.x, v.y + top * 0.6f, v.z, st.team, 2 + (size * 2).toInt(), 0.8f)
        spark(v.x, v.y + top, v.z, 0f, 0f, 0f, 0.16f, size * 1.6f, Renderer.SPARK)
    }
    v.harm = now
    val to = LEAN[now] * (if (building) 0.75f else 1f)
    v.lean = lerp(v.lean, to, 1 - exp(-dt * 5))
    st.fx[2] *= lights(f, seed)
    st.fx[3] = max(st.fx[3], SOOT[now])
    if (now == 0 || !v.vis) return
    // two wounds, always the same two
    val i = if (rnd() < 0.6f) 0 else 1
    val a = seed * 2.4f + i * 2.6f + v.yaw * (if (building) 0f else 1f)
    val x = v.x + sin(a) * size * 0.42f
    val z = v.z + cos(a) * size * 0.42f
    val y = v.y + top * (0.95f - i * 0.35f)
    loose(x, y, z, size, now, dt)
}

/**
 * How well the lights of something hurt work: they flicker at half its health, then mostly fail.
 */
private fun Renderer.lights(f: Float, seed: Int): Float {
    val wave = sin(time * 13f + seed) * sin(time * 5.1f + seed * 1.7f)
    return when (harm(f)) {
        2 -> if (wave > 0.62f) 0.3f else 1f
        3 -> if (wave > -0.1f) 0.12f else 0.85f
        else -> 1f
    }
}

/** Sparks, smoke and fire out of one wound. */
private fun Renderer.loose(x: Float, y: Float, z: Float, size: Float, harm: Int, dt: Float) {
    if (rnd() < dt * (0.7f + harm * 0.9f)) {
        spark(x, y, z, 0f, 0f, 0f, 0.1f, 0.35f + size * 0.15f, Renderer.ORB)
        repeat(3 + harm) {
            spark(
                x,
                y,
                z,
                rand(-1.7f, 1.7f),
                rand(0.8f, 2.8f),
                rand(-1.7f, 1.7f),
                rand(0.3f, 0.6f),
                0.075f,
                Renderer.SPARK,
                9f,
            )
        }
        if (harm > 1)
            zap(
                V.of(x, y, z),
                V.of(x + rand(-0.6f, 0.6f), y - rand(0.1f, 0.6f), z + rand(-0.6f, 0.6f)),
                Renderer.ORB,
                0.11f,
                0.035f,
            )
    }
    if (harm > 1 && rnd() < dt * (if (harm == 3) 14f else 7f))
        puff(
            x,
            y + 0.1f,
            z,
            rand(0.05f, 0.35f),
            rand(0.9f, 1.4f),
            rand(-0.05f, 0.15f),
            1.2f + harm * 0.25f,
            0.22f + size * (0.07f + harm * 0.05f),
            if (harm == 3) Renderer.BLACK2 else Renderer.GREY2,
            0.2f + harm * 0.12f,
        )
    if (harm == 3 && rnd() < dt * 16)
        fire(x + rand(-0.12f, 0.12f), y, z + rand(-0.12f, 0.12f), 0.32f)
}

/** Which way something hurt leans. */
internal fun View.pitch(seed: Int) = lean * cos(seed * 1.9f)

internal fun View.roll(seed: Int) = lean * sin(seed * 1.9f)

/** Pieces lying round a building that is badly hurt, more of them the worse it is. */
internal fun Renderer.litter(x: Float, z: Float, r: Float, n: Int, seed: Int, st: St) {
    for (i in 0 until n) {
        val a = seed * 1.3f + i * 2.4f
        val d = r * (0.9f + (i * 37 % 10) * 0.03f)
        val px = x + sin(a) * d
        val pz = z + cos(a) * d
        part("chunk", M.spin(px, h(px, pz) + 0.07f, pz, i * 1.3f, a, 1.2f + i % 3 * 0.45f), st)
    }
}

// --- coming down

/** Something destroyed that is still on its way to the ground, for [life] seconds. */
internal class Fallen(val kind: String, val id: Int, val v: View, val team: Rgb, val life: Float) {
    var t = 0f
}

/** What is left of a building for a while. */
internal class Rubble(val x: Float, val z: Float, val r: Float, val seed: Int, val team: Rgb) {
    var t = 0f
}

/** How long it takes to come down, or 0 for what just bursts. */
private fun falling(kind: String) =
    when {
        kind == "hq" -> 1.7f
        Data.T.getValue(kind).cls == "s" -> 0.85f
        kind == "mech" || kind == "plasma" -> 0.7f
        kind == "striker" || kind == "drone" -> 0.55f
        else -> 0f
    }

internal fun Renderer.topple(kind: String, id: Int, v: View, team: Rgb) {
    val life = falling(kind)
    if (life > 0f) fallen.add(Fallen(kind, id, v, team, life))
}

/** Draws what is coming down, and what lies about afterwards. */
internal fun Renderer.falling(dt: Float) {
    val st = St(grey, floatArrayOf(0f, 99f, 0f, 0.35f), false)
    for (q in fallen) {
        q.t += dt
        val k = min(1f, q.t / q.life)
        val v = q.v
        val building = Data.T.getValue(q.kind).cls == "s"
        st.team = q.team
        st.fx = floatArrayOf(0f, 99f, if (rnd() < 0.3f) 0.7f else 0f, 0.3f)
        // slowly at first: it gives way, then it goes
        val drop = k * k
        v.lean = (if (building) 0.1f else 0.2f) + drop * (if (building) 0.35f else 0.9f)
        v.sink =
            drop *
                (Renderer.FLY[q.kind]?.minus(0.2f)
                    ?: if (q.kind == "hq") 2.4f else if (building) 1.5f else 0.9f)
        v.spd = 0f
        draw(q.kind, q.id, v, st, dt, false)
        val r = if (q.kind == "hq") 1.8f else 0.7f
        if (rnd() < dt * 26)
            puff(
                v.x + rand(-r, r),
                0.3f,
                v.z + rand(-r, r),
                rand(-0.8f, 0.8f),
                rand(0.5f, 1.4f),
                rand(-0.8f, 0.8f),
                1.4f,
                0.55f,
                dustC,
                0.4f,
            )
        if (rnd() < dt * 18)
            fire(v.x + rand(-r, r) * 0.6f, rand(0.3f, 1.2f), v.z + rand(-r, r) * 0.6f, 0.5f)
        if (k >= 1f) {
            if (building) rubble.add(Rubble(v.x, v.z, r + 0.35f, q.id, q.team))
            else boom(v.x, 0.3f, v.z, 0.8f)
        }
    }
    fallen.removeAll { it.t >= it.life }
    for (q in rubble) {
        q.t += dt
        st.team = q.team
        // it sinks into the ground at the end
        st.fx = floatArrayOf(0f, 99f, 0f, 0.3f)
        val low = max(0f, q.t - 7f) * 0.3f
        for (i in 0 until 6) {
            val a = q.seed * 1.3f + i * 1.1f
            val d = q.r * (0.25f + (i * 37 % 10) * 0.075f)
            val x = q.x + sin(a) * d
            val z = q.z + cos(a) * d
            part("chunk", M.spin(x, h(x, z) + 0.12f - low, z, i * 1.3f, a, 1.5f + i % 3 * 0.5f), st)
        }
        if (q.t < 4f && rnd() < dt * 4)
            puff(q.x, 0.4f, q.z, 0.15f, 0.9f, 0f, 2f, 0.45f, Renderer.BLACK2, 0.3f)
    }
    rubble.removeAll { it.t > 8f }
}

// --- power stations

/** What the renderer remembers of a power station: how far it stands, and when it fell. */
internal class Post(var at: Float, var stage: Int) {
    /** For the same soot, lights and lean as everything else. */
    val v = View()
    var fell = 99f
    var bursts = 0
}

/** The loose power in a station that is not whole: arcs from its middle to the ground round it. */
private fun Renderer.arcs(x: Float, top: Float, z: Float, wild: Float, dt: Float) {
    if (rnd() < dt * 9 * wild) {
        val a = rand(0f, 6.28f)
        val r = rand(0.7f, 1.5f)
        val far = V.of(x + sin(a) * r, 0.1f, z + cos(a) * r)
        val near =
            if (rnd() < 0.3f) V.of(x - sin(a) * r, 0.15f, z - cos(a) * r) else V.of(x, top, z)
        zap(near, far, Renderer.ORB, 0.13f, 0.07f)
        spark(far[0], 0.15f, far[2], 0f, 0f, 0f, 0.16f, 0.4f, Renderer.ORB)
    }
    if (rnd() < dt * 7 * wild)
        spark(
            x + rand(-0.8f, 0.8f),
            0.2f,
            z + rand(-0.8f, 0.8f),
            rand(-0.3f, 0.3f),
            rand(0.8f, 1.9f),
            rand(-0.3f, 0.3f),
            rand(0.7f, 1.4f),
            0.13f,
            Renderer.ORB,
        )
}

/**
 * A power station: pylons, a glowing core, and rings that turn faster once someone owns it.
 *
 * It is hurt like anything else, and its rings go out of true. When it falls the core flares up,
 * the rings are thrown off and the pylons go over. Rebuilding brings the frame back up out of the
 * ground, then ring after ring, then the core, which only stutters until it is whole.
 */
internal fun Renderer.node(n: Node, st: St, dt: Float) {
    val x = wx(Hex.planeX(n.x, n.y))
    val z = wx(Hex.planeY(n.y))
    val t = time
    val seed = n.x * 7 + n.y
    val p = posts.getOrPut(n.body.id) { Post(n.stage.toFloat(), n.stage) }
    val f = (n.body.hp / Data.T.getValue("node").hp).toFloat()
    st.team = col(n.owner)
    st.ghost = false
    st.fx = floatArrayOf(0f, 99f, if (n.owner < 0) 0.35f else 1f, 0f)
    if (n.stage != p.stage) {
        if (n.wreck && p.stage == 4) {
            p.fell = 0f
            p.bursts = 0
        } else if (n.stage > p.stage)
            rings.add(Ring(x, 0.25f, z, 0.4f, 2.3f, 0.6f, 0.6f, Renderer.HEAL))
        else {
            wreck(x, 0.8f, z, st.team, 5, 1f)
            boom(x, 0.7f, z, 0.9f)
        }
        p.stage = n.stage
    }
    p.fell += dt
    // parts rise and sink to where the stage has them
    p.at = lerp(p.at, n.stage.toFloat(), 1 - exp(-dt * (if (n.stage > p.at) 1.8f else 4f)))
    val v = p.v
    v.x = x
    v.z = z
    v.vis = true
    if (n.cap > 0 && n.by >= 0) arc(x, z, 1.4f, n.cap.toFloat() / Data.CAPTURE_TICKS, col(n.by))
    if (n.body.burn > 0 && Random.nextFloat() < dt * 30)
        fire(x + rand(-0.9f, 0.9f), 0.5f + rand(0f, 0.8f), z + rand(-0.9f, 0.9f), 0.55f)
    if (!n.wreck) {
        hurt(v, st, f, 1.3f, 1.7f, seed, true, dt)
        val bad = harm(f)
        litter(x, z, 1.35f, bad * 2 - 1, seed, st)
        if (bad > 1) arcs(x, 1.1f, z, (bad - 1) * 0.35f, dt)
        whole(n, st, x, z, bad, v, seed)
        return
    }
    v.harm = -1
    val fall = min(1f, p.fell / 1.1f)
    if (p.fell < 1.6f) collapse(p, st, x, z, dt)
    val flare = max(0f, sin(t * 7.3f + n.x) * sin(t * 2.9f + n.y * 2)).let { it * it }
    st.fx =
        floatArrayOf(
            0f,
            99f,
            if (p.at < 1.5f) flare * 0.5f else 0.25f + flare * 0.5f,
            0.3f - p.at * 0.08f,
        )
    // the frame: over on its side in the ground, or on its way back up
    val up = min(1f, p.at.coerceAtLeast(0f)) * (if (p.fell < 1.1f) 0f else 1f)
    val down = if (p.fell < 1.1f) fall * fall else 1f - up
    val set = if (p.at in 1f..2f) (p.at - 1f) else if (p.at > 2f) 1f else 0f
    part(
        "node_base",
        M.spin(
            x,
            -0.62f * down - 0.3f * (1 - down) * (1 - set) * (if (p.fell < 1.1f) 0f else 1f),
            z,
            0.34f * down,
            (n.x + n.y * 0.7f) * down,
            1.25f - 0.05f * down,
        ),
        st,
    )
    litter(x, z, if (p.at < 0.5f) 0.85f else 1.3f, (7 - p.at * 1.8f).toInt(), seed, st)
    for (i in 0 until 2) {
        val grown = (p.at - 1.3f - i).coerceIn(0f, 1f)
        if (grown > 0.02f)
            part(
                "node_ring",
                M.spin(
                    x,
                    (0.4f + (0.35f + i * 0.4f) * grown) * 1.25f + rand(-0.02f, 0.02f),
                    z,
                    0.16f * sin(t * 1.3f + i),
                    t * (if (i == 0) 0.5f else -0.4f),
                    (1 - i * 0.14f) * 1.25f * (0.4f + 0.6f * grown),
                ),
                st,
            )
    }
    val top = 0.55f + 0.55f * min(1f, p.at)
    if (p.at > 2.6f && flare > 0.04f) part("node_core", M.spin(x, 1.375f, z, 0f, t, 1.25f), st)
    sprite(V.of(x, top, z), 0.8f + flare * 1.3f, Renderer.ORB, 0.12f + flare * 0.55f)
    arcs(x, top, z, 1f - p.at * 0.22f, dt)
    if (rnd() < dt * 5 * (1f - p.at * 0.25f))
        puff(x, 0.5f, z, rand(-0.1f, 0.2f), 0.7f, 0f, 2.4f, 0.45f, Renderer.BLACK2)
}

/** One that stands. The worse it is hurt, the more its rings wander and the less its core gives. */
private fun Renderer.whole(n: Node, st: St, x: Float, z: Float, bad: Int, v: View, seed: Int) {
    val t = time
    val sp = (if (n.owner < 0) 0.25f else 1f) * (1f - bad * 0.2f)
    fun m(y: Float, r: Float, sc: Float = 1f, p: Float = 0f) =
        M.spin(x, y * 1.25f, z, p, r, sc * 1.25f)
    part("node_base", M.at(x, 0f, z, 0f, v.pitch(seed), v.roll(seed), 1.25f), st)
    val beat = if (bad == 3) 0.55f + 0.45f * sin(t * 9f) else 1f
    if (beat > 0.4f) part("node_core", m(1.1f, t), st)
    for (i in 0 until 3) {
        // one ring after the other hangs askew
        val off = if (3 - i <= bad) 1f else 0f
        val shake = if (bad == 3) rand(-0.025f, 0.025f) else 0f
        part(
            "node_ring",
            m(
                0.75f + i * 0.4f + sin(t * 1.6f * sp + i * 2) * 0.09f - off * 0.16f + shake,
                t * (if (i % 2 != 0) -1 else 1) * sp * (1 - off * 0.7f),
                1 - i * 0.14f,
                0.12f * sin(t * sp + i) + off * (0.32f + i * 0.06f),
            ),
            st,
        )
    }
    // nearly gone: the core turns from the holder's colour to a warning
    sprite(
        V.of(x, 1.2f, z),
        1.1f + (if (bad == 3) 0.5f * beat else 0f),
        if (bad == 3) Renderer.FIRE else st.team,
        (if (n.owner < 0) 0.12f else 0.4f) * (if (bad == 3) beat * 1.4f else 1f),
    )
    if (n.owner >= 0 && bad < 2) beam(V.of(x, 1.6f, z), V.of(x, 6f, z), 0.09f, st.team, 0.28f)
}

/** The second and a half in which one falls. */
private fun Renderer.collapse(p: Post, st: St, x: Float, z: Float, dt: Float) {
    val s = p.fell
    // the core goes up in a flash and a column of light
    if (s < 0.45f) {
        val k = 1 - s / 0.45f
        sprite(V.of(x, 1.5f, z), 1.1f + s * 2f, Renderer.WHITE, 0.6f * k)
        beam(V.of(x, 0.4f, z), V.of(x, 12f, z), 0.7f * k, Renderer.ORB, 0.9f * k)
    }
    // the rings are thrown off, each its own way
    if (s < 1.3f)
        for (i in 0 until 3) {
            val a = i * 2.1f + p.v.x
            val y = 1f + i * 0.45f + (4.2f + i * 0.7f) * s - 5.6f * s * s
            if (y > 0f)
                part(
                    "node_ring",
                    M.spin(
                        x + sin(a) * s * 2.3f,
                        y,
                        z + cos(a) * s * 2.3f,
                        s * (5f + i),
                        s * 7f,
                        (1 - i * 0.14f) * 1.25f,
                    ),
                    st,
                )
        }
    if (rnd() < dt * 40) {
        val a = rand(0f, 6.28f)
        val r = rand(1f, 2.8f)
        zap(
            V.of(x, 0.9f, z),
            V.of(x + sin(a) * r, 0.1f, z + cos(a) * r),
            Renderer.ORB,
            0.15f,
            0.09f,
        )
    }
    // and three blasts after the first
    if (p.bursts < 3 && s > 0.3f + p.bursts * 0.35f) {
        p.bursts++
        boom(x + rand(-0.8f, 0.8f), rand(0.4f, 1.2f), z + rand(-0.8f, 0.8f), rand(0.9f, 1.5f))
    }
}
