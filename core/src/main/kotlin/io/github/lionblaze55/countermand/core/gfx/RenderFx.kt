/*
 * Effects: shots in the air, beams, explosions, smoke, wreckage, and the health bars over units.
 */
package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.Ev
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Node
import io.github.lionblaze55.countermand.core.sim.Sim
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private fun rnd() = Random.nextFloat()

private val PART_CAP = intArrayOf(500, 1200, 2200)
private val PUFF_CAP = intArrayOf(350, 1000, 2000)

/** A glowing dot that always faces the camera. */
internal fun Renderer.sprite(p: FloatArray, r: Float, col: Rgb, al: Float, look: Float = 1f) {
    val rx = camR[0] * r
    val ry = camR[1] * r
    val rz = camR[2] * r
    val ux = camU[0] * r
    val uy = camU[1] * r
    val uz = camU[2] * r
    glow.quad(
        V.of(p[0] - rx - ux, p[1] - ry - uy, p[2] - rz - uz),
        V.of(p[0] + rx - ux, p[1] + ry - uy, p[2] + rz - uz),
        V.of(p[0] + rx + ux, p[1] + ry + uy, p[2] + rz + uz),
        V.of(p[0] - rx + ux, p[1] - ry + uy, p[2] - rz + uz),
        col,
        al,
        look,
    )
}

/** A glowing line between two points. */
internal fun Renderer.beam(a: FloatArray, b: FloatArray, w: Float, col: Rgb, al: Float) {
    val n = V.norm(V.cross(V.sub(b, a), V.sub(eye, a)))
    val s = V.of(n[0] * w, n[1] * w, n[2] * w)
    glow.quad(V.sub(a, s), V.sub(b, s), V.add(b, s), V.add(a, s), col, al, 3f)
}

internal fun Renderer.spark(
    x: Float,
    y: Float,
    z: Float,
    vx: Float,
    vy: Float,
    vz: Float,
    life: Float,
    size: Float,
    col: Rgb,
    g: Float = 0f,
) {
    if (parts.size < PART_CAP[quality])
        parts.add(Particle(false, x, y, z, vx, vy, vz, life, life, size, col, g, 0f, 0f))
}

internal fun Renderer.puff(
    x: Float,
    y: Float,
    z: Float,
    vx: Float,
    vy: Float,
    vz: Float,
    life: Float,
    size: Float,
    col: Rgb,
    al: Float = 0.4f,
) {
    if (parts.size < PUFF_CAP[quality])
        parts.add(Particle(true, x, y, z, vx, vy, vz, life, life, size, col, 0f, al, rnd() * 0.99f))
}

internal fun Renderer.fire(x: Float, y: Float, z: Float, size: Float) =
    spark(
        x,
        y,
        z,
        rand(-0.3f, 0.3f),
        rand(0.8f, 2f),
        rand(-0.3f, 0.3f),
        rand(0.25f, 0.5f),
        size,
        if (rnd() > 0.4f) Renderer.FIRE else Renderer.FIRE2,
    )

internal fun Renderer.zap(a: FloatArray, b: FloatArray, col: Rgb, life: Float, w: Float) {
    beams.add(Beam(a, b, col, life, life, w, true))
}

/** An explosion of radius [r]: flash, fire, sparks, smoke, a ring and a scorch mark. */
internal fun Renderer.boom(x: Float, y: Float, z: Float, r: Float, col: Rgb = Renderer.FIRE) {
    spark(x, y, z, 0f, 0f, 0f, 0.16f, r * 2.2f, Renderer.WHITE)
    val n = min(26f, 6 + r * 7).toInt()
    for (i in 0 until n) {
        val a = rnd() * 2 * PIf
        val s = rand(0.5f, 2.6f) * r
        spark(
            x,
            y,
            z,
            sin(a) * s,
            rand(0.4f, 3f) * r,
            cos(a) * s,
            rand(0.25f, 0.6f),
            rand(0.25f, 0.6f) * r,
            if (rnd() > 0.5f) col else Renderer.FIRE2,
            3f,
        )
    }
    for (i in 0 until n) {
        val a = rnd() * 2 * PIf
        val s = rand(4f, 9f) * sqrt(r)
        spark(
            x,
            y,
            z,
            sin(a) * s,
            rand(2f, 8f),
            cos(a) * s,
            rand(0.3f, 0.8f),
            0.09f,
            Renderer.SPARK,
            14f,
        )
    }
    for (i in 0 until (n * 0.7f).toInt()) {
        val a = rnd() * 2 * PIf
        val s = rand(0.3f, 1.6f) * r
        puff(
            x + sin(a) * r * 0.3f,
            y,
            z + cos(a) * r * 0.3f,
            sin(a) * s,
            rand(0.5f, 1.8f),
            cos(a) * s,
            rand(0.8f, 1.9f),
            rand(0.4f, 0.9f) * r,
            Renderer.SMOKE,
            0.55f,
        )
    }
    rings.add(Ring(x, max(0.15f, y - 0.2f), z, 0.2f, r * 2.4f, 0.38f, 0.38f, col))
    if (y < 1.6f) decals.add(Decal(x, z, r * 0.95f, 26f))
    if (decals.size > 60) decals.removeAt(0)
    rig.shake = min(0.7f, rig.shake + r * 0.07f * min(1f, 30 / rig.dist))
}

internal fun Renderer.wreck(x: Float, y: Float, z: Float, team: Rgb, n: Int, r: Float) {
    for (i in 0 until n) {
        val a = rnd() * 2 * PIf
        val s = rand(1.5f, 5f)
        chunks.add(
            Chunk(
                x,
                y + 0.4f,
                z,
                sin(a) * s,
                rand(3f, 8f),
                cos(a) * s,
                rnd() * 6,
                rnd() * 6,
                rand(-9f, 9f),
                rand(-9f, 9f),
                rand(0.5f, 1.3f) * r,
                rand(1.6f, 3f),
                team,
            )
        )
    }
}

/**
 * Turns what happened in a simulation step into effects. [see] says whether the player's team can
 * see a tile, [sfx] is asked for a sound by name at a world position.
 */
fun Renderer.events(
    list: List<Ev>,
    sim: Sim,
    see: (Int, Int) -> Boolean,
    sfx: (String, Float, Float) -> Unit,
) {
    for (q in list) {
        val v = views[q.id]
        val e = sim.byId[q.id]
        val pY = if (v != null) v.y + (if (e?.t == "hq") 1.6f else 0.5f) else 0f
        when (q.k) {
            "fire" -> {
                if (v == null) continue
                val tv = if (q.tg != 0) views[q.tg] else null
                v.tg = q.tg
                v.ax = wx(q.x)
                v.az = wx(q.y)
                v.hold =
                    when (q.w) {
                        "flame" -> 0.45f
                        "laser" -> 1.1f
                        "missile" -> 1.4f
                        else -> 1.5f
                    }
                if (q.w != "flame") v.rec = 1f
                if (!v.vis) continue
                val col = col(e?.o ?: 0)
                val a = atan2(v.ax - v.x, v.az - v.z)
                val from =
                    v.muz?.copyOf()
                        ?: V.of(
                            v.x + sin(a) * 0.8f,
                            v.y +
                                (if (e?.t == "hq") 2.6f else if (e?.t == "laser") 0.98f else 0.1f),
                            v.z + cos(a) * 0.8f,
                        )
                val to =
                    if (tv != null)
                        V.of(tv.x, tv.y + (if (sim.byId[q.tg]?.t == "hq") 1.2f else 0.5f), tv.z)
                    else V.of(v.ax, 0.4f, v.az)
                when (q.w) {
                    "laser" -> {
                        beams.add(Beam(from, to, col, 0.22f, 0.22f, 0.13f))
                        spark(to[0], to[1], to[2], 0f, 0f, 0f, 0.2f, 0.7f, col)
                        for (i in 0 until 5) spark(
                            to[0],
                            to[1],
                            to[2],
                            rand(-3f, 3f),
                            rand(1f, 4f),
                            rand(-3f, 3f),
                            0.3f,
                            0.08f,
                            Renderer.SPARK,
                            9f,
                        )
                    }
                    "flame" -> {
                        val d = V.norm(V.of(to[0] - from[0], 0f, to[2] - from[2]))
                        val wide = if (e != null && "wide" in sim.stats(e).f) 0.75f else 0.3f
                        for (i in 0 until 5) {
                            val an = rand(-wide, wide)
                            val c = cos(an)
                            val s = sin(an)
                            val sp = rand(7f, 10f)
                            spark(
                                from[0] + d[0] * 0.2f,
                                from[1] - 0.02f,
                                from[2] + d[2] * 0.2f,
                                (d[0] * c + d[2] * s) * sp,
                                rand(-0.2f, 0.6f),
                                (d[2] * c - d[0] * s) * sp,
                                rand(0.3f, 0.46f),
                                rand(0.3f, 0.75f),
                                if (rnd() > 0.35f) Renderer.FIRE else Renderer.FIRE2,
                            )
                        }
                        if (rnd() < 0.4f)
                            puff(to[0], to[1], to[2], 0f, 1.2f, 0f, 1f, 0.5f, Renderer.SMOKE, 0.3f)
                    }
                    "fist" -> {
                        v.sw = 1f
                        v.side = -v.side
                    }
                    "missile" -> {
                        for (i in 0 until 16) puff(
                            v.x,
                            0.6f,
                            v.z,
                            rand(-2.4f, 2.4f),
                            rand(0.2f, 1f),
                            rand(-2.4f, 2.4f),
                            rand(0.8f, 1.8f),
                            0.7f,
                            Renderer.GREY,
                            0.5f,
                        )
                        spark(v.x, 0.9f, v.z, 0f, 0f, 0f, 0.3f, 1.8f, Renderer.FIRE)
                    }
                    else -> {
                        if (e?.t == "mech") v.side = -v.side
                        spark(
                            from[0],
                            from[1],
                            from[2],
                            0f,
                            0f,
                            0f,
                            0.09f,
                            if (q.w == "arty") 1.3f else 0.55f,
                            Renderer.FIRE,
                        )
                        if (q.w == "arty") {
                            for (i in 0 until 8) puff(
                                from[0],
                                from[1],
                                from[2],
                                rand(-1f, 1f) + sin(a),
                                rand(0.4f, 1.6f),
                                rand(-1f, 1f) + cos(a),
                                1f,
                                0.4f,
                                Renderer.GREY,
                                0.45f,
                            )
                            puff(v.x, 0.2f, v.z, 0f, 0.3f, 0f, 1f, 1.4f, dustC, 0.35f)
                        }
                    }
                }
                sfx(q.w, v.x, v.z)
            }
            "hit" -> {
                if (!see(q.tx, q.ty)) continue
                val X = wx(q.x)
                val Z = wx(q.y)
                val tv = if (q.tg != 0) views[q.tg] else null
                val Y = if (tv != null) tv.y + 0.5f else 0.3f
                if (q.w == "shell" || q.w == "bolt") {
                    spark(
                        X,
                        Y,
                        Z,
                        0f,
                        0f,
                        0f,
                        0.12f,
                        if (q.w == "shell") 0.8f else 0.45f,
                        Renderer.FIRE,
                    )
                    for (i in 0 until 6) spark(
                        X,
                        Y,
                        Z,
                        rand(-4f, 4f),
                        rand(1f, 5f),
                        rand(-4f, 4f),
                        rand(0.2f, 0.45f),
                        0.07f,
                        Renderer.SPARK,
                        12f,
                    )
                    if (q.w == "shell")
                        puff(X, Y, Z, 0f, 0.8f, 0f, 0.7f, 0.4f, Renderer.SMOKE, 0.35f)
                    sfx(if (q.w == "shell") "clang" else "zap", X, Z)
                } else if (q.w == "fist") {
                    boom(X, Y, Z, 0.55f, Renderer.SPARK)
                    rig.shake += 0.06f
                    sfx("punch", X, Z)
                } else {
                    boom(
                        X,
                        if (q.w == "rocket") Y else 0.4f,
                        Z,
                        when (q.w) {
                            "missile" -> 2.2f
                            "arty" -> 1.5f
                            "plasma" -> 2.6f
                            "fire" -> 1.1f
                            else -> 0.75f
                        },
                        if (q.w == "plasma") Renderer.ORB else Renderer.FIRE,
                    )
                    if (q.w == "fire" || q.w == "plasma")
                        for (i in 0 until 16) fire(
                            X + rand(-1f, 1f),
                            0.3f,
                            Z + rand(-1f, 1f),
                            rand(0.4f, 0.9f),
                        )
                    sfx(
                        when (q.w) {
                            "missile",
                            "plasma" -> "boom3"
                            "arty" -> "boom2"
                            "fire" -> "burst"
                            else -> "boom1"
                        },
                        X,
                        Z,
                    )
                }
            }
            "dmg" -> if (v != null) v.flash = min(1f, v.flash + 0.5f)
            "shield" ->
                if (v != null) {
                    v.shot = 1f
                    if (v.vis) sfx("shield", v.x, v.z)
                }
            "die" -> {
                if (!(v?.vis ?: see(q.tx, q.ty))) continue
                val X = v?.x ?: wx(q.x)
                val Z = v?.z ?: wx(q.y)
                val Y = (v?.y ?: 0f) + 0.5f
                val big =
                    when (q.w) {
                        "hq" -> 3.4f
                        "mech" -> 2.2f
                        "plasma" -> 2.4f
                        "factory" -> 2.2f
                        "silo",
                        "reactor" -> 2f
                        "drone" -> 0.7f
                        else -> 1.3f
                    }
                boom(X, Y, Z, big)
                wreck(
                    X,
                    Y,
                    Z,
                    col(q.o),
                    if (q.w == "hq") 30 else (big * 6).toInt(),
                    if (big > 2) 1.5f else 1f,
                )
                if (v != null) topple(q.w, q.id, v, col(q.o))
                if (q.w == "drone") sfx("pop", X, Z)
                else {
                    sfx(if (big > 1.8f) "boom3" else "boom2", X, Z)
                    sfx(if (Data.T[q.w]?.cls == "s") "collapse" else "wreck", X, Z)
                }
                if (q.w == "hq" || q.w == "mech")
                    for (i in 1 until (if (q.w == "hq") 9 else 4)) late.add(
                        Late(i * 0.16f) {
                            boom(
                                X + rand(-2f, 2f) * big / 4,
                                Y + rand(0f, 1.4f),
                                Z + rand(-2f, 2f) * big / 4,
                                rand(0.8f, 1.7f),
                            )
                            sfx("boom2", X, Z)
                        }
                    )
            }
            "shock" ->
                if (v != null && e != null) {
                    v.slam = 1f
                    rings.add(Ring(v.x, 0.25f, v.z, 0.3f, 2 * S, 0.6f, 0.6f, col(e.o)))
                    for (i in 0 until 26) {
                        val a = i / 26f * 2 * PIf
                        puff(
                            v.x + sin(a),
                            0.2f,
                            v.z + cos(a),
                            sin(a) * 5,
                            0.8f,
                            cos(a) * 5,
                            0.9f,
                            0.7f,
                            dustC,
                            0.5f,
                        )
                    }
                    rig.shake += 0.35f
                    sfx("shock", v.x, v.z)
                }
            "orbital" -> {
                val X = wx(q.x)
                val Z = wx(q.y)
                beams.add(Beam(V.of(X, 0f, Z), V.of(X, 70f, Z), Renderer.ORB, 1.1f, 1.1f, 3.1f))
                beams.add(Beam(V.of(X, 0f, Z), V.of(X, 70f, Z), Renderer.WHITE, 0.8f, 0.8f, 1.3f))
                boom(X, 0.5f, Z, 3.6f, Renderer.ORB)
                for (i in 0 until 8) late.add(
                    Late(i * 0.07f) {
                        boom(X + rand(-3.6f, 3.6f), 0.4f, Z + rand(-3.6f, 3.6f), 1.2f, Renderer.ORB)
                    }
                )
                rings.add(
                    Ring(X, 0.3f, Z, 0.5f, Data.ORBITAL.radius * S * 1.7f, 0.8f, 0.8f, Renderer.ORB)
                )
                rig.shake = 0.9f
                sfx("orbital", X, Z)
            }
            "beam" -> sfx("charge", wx(q.x), wx(q.y))
            "pd" ->
                if (v != null && e != null) {
                    beams.add(
                        Beam(
                            V.of(v.x, 1f, v.z),
                            V.of(v.x + rand(-2f, 2f), 3f, v.z + rand(-2f, 2f)),
                            col(e.o),
                            0.18f,
                            0.18f,
                            0.08f,
                        )
                    )
                    sfx("pd", v.x, v.z)
                }
            "emp" ->
                if (v != null) {
                    if (v.vis) sfx("emp", v.x, v.z)
                    rings.add(Ring(v.x, pY, v.z, 0.2f, 1.8f, 0.4f, 0.4f, Renderer.ORB))
                }
            "heal" ->
                if (v != null && v.vis) {
                    sfx("heal", v.x, v.z)
                    spark(
                        v.x + rand(-0.5f, 0.5f),
                        pY,
                        v.z + rand(-0.5f, 0.5f),
                        0f,
                        1.4f,
                        0f,
                        0.7f,
                        0.16f,
                        Renderer.HEAL,
                    )
                }
            "capture" -> {
                val X = wx(q.x)
                val Z = wx(q.y)
                rings.add(Ring(X, 0.3f, Z, 0.4f, 4f, 0.8f, 0.8f, col(q.o)))
                for (i in 0 until 24) spark(
                    X + rand(-0.8f, 0.8f),
                    rand(0f, 2f),
                    Z + rand(-0.8f, 0.8f),
                    0f,
                    rand(1f, 4f),
                    0f,
                    0.9f,
                    0.16f,
                    col(q.o),
                )
                if (see(q.tx, q.ty)) sfx("capture", X, Z)
            }
            "upgrade",
            "over" ->
                if (v != null && e != null && v.vis) {
                    sfx(if (q.k == "over") "shieldup" else "upgrade", v.x, v.z)
                    for (i in 0 until 14) {
                        val a = i / 14f * 2 * PIf
                        spark(
                            v.x + sin(a) * 0.9f,
                            0.2f,
                            v.z + cos(a) * 0.9f,
                            0f,
                            rand(1.5f, 3f),
                            0f,
                            0.7f,
                            0.14f,
                            col(e.o),
                        )
                    }
                    if (q.k == "over") v.shot = 1f
                }
            "miss" ->
                if (v != null && v.vis) {
                    sfx("whiff", v.x, v.z)
                    for (i in 0 until 6) puff(
                        v.x + rand(-0.9f, 0.9f),
                        0.2f,
                        v.z + rand(-0.9f, 0.9f),
                        rand(-0.5f, 0.5f),
                        1f,
                        rand(-0.5f, 0.5f),
                        0.7f,
                        0.25f,
                        dustC,
                        0.5f,
                    )
                }
            "warp" -> {
                for ((a, b) in
                    listOf(
                        wx(q.x) to wx(q.y),
                        wx(Hex.planeX(q.tx, q.ty)) to wx(Hex.planeY(q.ty)),
                    )) {
                    beam(V.of(a, 0f, b), V.of(a, 5f, b), 0.8f, Renderer.ORB, 1f)
                    beams.add(Beam(V.of(a, 0f, b), V.of(a, 7f, b), Renderer.ORB, 0.5f, 0.5f, 0.9f))
                    rings.add(Ring(a, 0.3f, b, 0.2f, 2f, 0.4f, 0.4f, Renderer.ORB))
                }
                v?.legs = null
                sfx("warp", wx(Hex.planeX(q.tx, q.ty)), wx(Hex.planeY(q.ty)))
            }
            "build" -> {
                views.remove(q.id)
                born.add(q.id)
            }
            "wreck" ->
                if (see(q.tx, q.ty)) {
                    val X = wx(q.x)
                    val Z = wx(q.y)
                    boom(X, 0.9f, Z, 2.6f)
                    wreck(X, 0.8f, Z, col(q.o), 16, 1.4f)
                    sfx("boom3", X, Z)
                    sfx("collapse", X, Z)
                }
            "weld" -> {
                if (v == null || !v.vis) continue
                v.rec = 1.6f
                v.yaw = atan2(wx(q.x) - v.x, wx(q.y) - v.z).takeIf { v.spd < 0.3f } ?: v.yaw
                val x = v.x + (wx(q.x) - v.x) * 0.48f
                val z = v.z + (wx(q.y) - v.z) * 0.48f
                for (i in 0 until 5) spark(
                    wx(q.x),
                    0.8f,
                    wx(q.y),
                    rand(-1.6f, 1.6f),
                    rand(0.8f, 2.6f),
                    rand(-1.6f, 1.6f),
                    0.35f,
                    0.08f,
                    Renderer.SPARK,
                    9f,
                )
                // the beam from its arms to the work, half a second long: the next one follows on
                val to = V.of(wx(q.x), if (q.tg >= Node.FIRST_ID) 1f else 0.75f, wx(q.y))
                beams.add(Beam(V.of(x, 0.7f, z), to, Renderer.HEAL, 0.55f, 0.55f, 0.09f))
                beams.add(Beam(V.of(x, 0.7f, z), to, Renderer.WHITE, 0.55f, 0.55f, 0.03f))
                spark(to[0], to[1], to[2], 0f, 0f, 0f, 0.55f, 0.75f, Renderer.HEAL)
            }
            "arrive" -> { // dropped in: a streak from the sky, and the dust it lands in
                if (!see(q.tx, q.ty)) continue
                val x = wx(q.x)
                val z = wx(q.y)
                beams.add(Beam(V.of(x, 14f, z), V.of(x, 0.3f, z), col(q.o), 0.5f, 0.5f, 0.3f))
                spark(x, 0.6f, z, 0f, 0f, 0f, 0.35f, 1.6f, col(q.o))
                for (i in 0 until 10) puff(
                    x,
                    0.2f,
                    z,
                    rand(-2f, 2f),
                    rand(0.2f, 0.8f),
                    rand(-2f, 2f),
                    rand(0.7f, 1.3f),
                    0.6f,
                    dustC,
                    0.45f,
                )
                sfx("ready", x, z)
            }
            "mended",
            "pad" ->
                if (see(q.tx, q.ty)) {
                    rings.add(Ring(wx(q.x), 0.2f, wx(q.y), 0.4f, 2.2f, 0.5f, 0.5f, col(q.o)))
                    sfx("ready", wx(q.x), wx(q.y))
                }
            "ready" ->
                if (v != null && e != null && v.vis) {
                    rings.add(Ring(v.x, 0.2f, v.z, 0.3f, 2f, 0.45f, 0.45f, col(e.o)))
                    sfx("ready", v.x, v.z)
                }
        }
    }
}

/** Shots in the air, orbital strikes on their way, and burning ground. */
fun Renderer.projectiles(sim: Sim, alpha: Float, see: (Int, Int) -> Boolean) {
    val st = St(grey, floatArrayOf(0f, 99f, 1f, 0f), false)
    shots.clear()
    for (p in sim.s.projs) {
        if (p.wait > 0 || p.k == "fist") continue
        val f = min(1f, (p.t + alpha) / p.total)
        val arc =
            when (p.k) {
                "arty" -> 1.3f
                "fire" -> 1.2f
                "plasma" -> 1.5f
                "missile" -> 2f
                "rocket" -> 0.9f
                else -> 0f
            }
        val src = views[p.by]
        val sx = p.sx.toFloat()
        val sy0 = p.sy.toFloat()
        val tx = p.x.toFloat()
        val ty0 = p.y.toFloat()
        val D = hypot(tx - sx, ty0 - sy0)
        val H = arc * (2 + D * 0.32f)
        val sy = src?.muz?.get(1) ?: (if (src != null) src.y + 0.6f else 0.6f)
        val tv = if (p.tg != 0 && arc < 1) views[p.tg] else null
        val ty = if (tv != null) tv.y + 0.5f else 0.2f
        val side = if (p.k == "rocket") sin(f * PIf) * ((p.id % 3) - 1) * 1.2f else 0f
        val l = if (D == 0f) 1f else D
        val px = -(ty0 - sy0) / l * side
        val pz = (tx - sx) / l * side
        fun at(g: Float): FloatArray {
            val m = if (p.k == "missile") g * g * (3 - 2 * g) else g
            return V.of(
                wx(lerp(sx, tx, m)) + px,
                lerp(sy, ty, g) +
                    H * 4 * g * (1 - g) +
                    (if (p.k == "missile") 3.5f * sin(min(1f, g * 3) * PIf / 2) * (1 - g) else 0f),
                wx(lerp(sy0, ty0, m)) + pz,
            )
        }
        val a = at(f)
        val b = at(max(0f, f - 0.03f))
        shots[p.id] = a
        val tile = Hex.fromPlane((a[0] / S - 0.5f).toDouble(), (a[2] / S - 0.5f).toDouble())
        if (!see(tile[0], tile[1]) && src?.vis != true) continue
        st.team = col(p.o)
        var d = V.sub(a, b)
        d = if (V.dot(d, d) < 1e-6f) V.of(0f, 1f, 0f) else V.norm(d)
        val m = M.along(a, d)
        when (p.k) {
            "missile" -> {
                part("missile", m, st)
                sprite(V.add(a, d, -0.6f), 0.6f, Renderer.FIRE, 1f)
                if (rnd() < 0.9f)
                    puff(
                        a[0] - d[0] * 0.7f,
                        a[1] - d[1] * 0.7f,
                        a[2] - d[2] * 0.7f,
                        0f,
                        0.2f,
                        0f,
                        1.6f,
                        0.38f,
                        Renderer.GREY,
                        0.5f,
                    )
            }
            "rocket" -> {
                part("rocket", m, st)
                sprite(V.add(a, d, -0.2f), 0.26f, Renderer.FIRE, 1f)
                if (rnd() < 0.7f)
                    puff(a[0], a[1], a[2], 0f, 0.2f, 0f, 0.8f, 0.18f, Renderer.GREY, 0.45f)
            }
            "fire" -> {
                sprite(a, 0.5f, Renderer.FIRE, 1f)
                sprite(a, 0.24f, Renderer.SPARK, 1f)
                if (rnd() < 0.8f) fire(a[0], a[1], a[2], 0.4f)
            }
            "plasma" -> {
                sprite(a, 0.95f, st.team, 1f)
                sprite(a, 0.4f, Renderer.WHITE, 1f)
                if (rnd() < 0.7f)
                    spark(
                        a[0],
                        a[1],
                        a[2],
                        rand(-1f, 1f),
                        rand(-1f, 1f),
                        rand(-1f, 1f),
                        0.5f,
                        0.3f,
                        st.team,
                    )
                beam(a, at(max(0f, f - 0.12f)), 0.2f, st.team, 0.6f)
            }
            "arty" -> {
                part("shell", m, st)
                sprite(a, 0.3f, Renderer.FIRE, 0.9f)
                beam(a, at(max(0f, f - 0.08f)), 0.08f, Renderer.FIRE, 0.7f)
            }
            else -> {
                val bolt = p.k == "bolt"
                beam(
                    a,
                    V.add(a, d, -(if (bolt) 0.8f else 0.6f)),
                    if (bolt) 0.07f else 0.09f,
                    if (bolt) st.team else Renderer.FIRE,
                    1f,
                )
                sprite(a, 0.2f, if (bolt) st.team else Renderer.FIRE, 0.9f)
            }
        }
    }
    for (k in sim.s.strikes) if (!k.done && see(k.x, k.y)) { // an orbital strike on its way
        val f = (sim.s.tick / (sim.ticks * Data.ORBITAL.at)).toFloat()
        val px = Hex.planeX(k.x, k.y).toFloat()
        val py = Hex.planeY(k.y).toFloat()
        val X = wx(px)
        val Z = wx(py)
        reach(k.x, k.y, Data.ORBITAL.radius, 0, Renderer.ORB, 0.9f, 0.12f)
        circle(px, py, Data.ORBITAL.radius * max(0.05f, 1 - f), 0.08f, Renderer.ORB, 0.8f)
        beam(V.of(X, 0f, Z), V.of(X, 60f, Z), 0.05f + f * 0.12f, Renderer.ORB, 0.4f + f * 0.5f)
        reticle(X, 0.2f, Z, 1.4f, col(k.o))
    }
    for (f in sim.s.fires) if (see(f.x, f.y)) { // a burning tile
        val X = wx(Hex.planeX(f.x, f.y))
        val Z = wx(Hex.planeY(f.y))
        val q = floor(X, 0.18f, Z, 1.2f)
        flat.quad(q[0], q[1], q[2], q[3], Renderer.BLACK, 0.5f, 2.3f)
        sprite(V.of(X, 0.4f, Z), 1.5f + sin(time * 9 + f.x) * 0.15f, Renderer.FIRE, 0.4f)
        for (i in 0 until 2) if (rnd() < 0.7f) {
            val a = rnd() * 6.28f
            val d = sqrt(rnd())
            fire(X + cos(a) * d, 0.2f, Z + sin(a) * d, rand(0.3f, 0.6f))
        }
    }
}

/** Moves and draws everything that outlives the event that started it. */
fun Renderer.effects(dt: Float) {
    for (l in late) l.t -= dt
    val due = late.filter { it.t <= 0 }
    late = ArrayList(late.filter { it.t > 0 })
    for (l in due) l.f()
    for (d in decals) {
        d.life -= dt
        val y = max(0f, h(d.x, d.z)) + 0.05f
        val q = floor(d.x, y, d.z, d.r)
        flat.quad(q[0], q[1], q[2], q[3], Renderer.BLACK, min(1f, d.life / 6) * 0.55f, 2.3f)
    }
    decals.removeAll { it.life <= 0 }
    for (p in parts) {
        p.life -= dt
        if (p.life <= 0) continue
        p.vy -= p.g * dt
        p.x += p.vx * dt
        p.y += p.vy * dt
        p.z += p.vz * dt
        if (p.g != 0f && p.y < 0.05f) {
            p.y = 0.05f
            p.vy *= -0.35f
            p.vx *= 0.6f
            p.vz *= 0.6f
        }
        val k = p.life / p.max
        val r = if (p.smoke) p.size * (1.7f - k * 0.9f) else p.size * (0.45f + 0.55f * k)
        if (p.smoke) {
            val dr = exp(-dt * 1.6f)
            p.vx *= dr
            p.vz *= dr
            p.vy *= dr
        }
        val rx = camR[0] * r
        val ry = camR[1] * r
        val rz = camR[2] * r
        val ux = camU[0] * r
        val uy = camU[1] * r
        val uz = camU[2] * r
        (if (p.smoke) smoke else glow).quad(
            V.of(p.x - rx - ux, p.y - ry - uy, p.z - rz - uz),
            V.of(p.x + rx - ux, p.y + ry - uy, p.z + rz - uz),
            V.of(p.x + rx + ux, p.y + ry + uy, p.z + rz + uz),
            V.of(p.x - rx + ux, p.y - ry + uy, p.z - rz + uz),
            p.col,
            if (p.smoke) p.al * min(1f, k * 1.6f) else min(1f, k * 1.8f),
            if (p.smoke) 2 + p.s else 1f,
        )
    }
    parts.removeAll { it.life <= 0 }
    for (b in beams) {
        b.life -= dt
        val k = max(0f, b.life / b.max)
        if (b.zap) {
            var a = b.a
            for (i in 1..4) {
                val q =
                    if (i == 4) b.b
                    else
                        V.add(
                            V.lerp(b.a, b.b, i / 4f),
                            V.of(rand(-0.14f, 0.14f), rand(-0.14f, 0.14f), rand(-0.14f, 0.14f)),
                        )
                beam(a, q, b.w, b.col, k)
                a = q
            }
        } else beam(b.a, b.b, b.w * (0.4f + 0.6f * k), b.col, k)
    }
    beams.removeAll { it.life <= 0 }
    for (r in rings) {
        r.life -= dt
        val k = 1 - max(0f, r.life / r.max)
        val R = lerp(r.r, r.to, 1 - (1 - k) * (1 - k))
        val q = floor(r.x, r.y, r.z, R)
        glow.quad(q[0], q[1], q[2], q[3], r.col, (1 - k) * 0.95f, 4f)
    }
    rings.removeAll { it.life <= 0 }
    val st = St(grey, floatArrayOf(0f, 99f, 0.2f, 0.35f), false)
    for (c in chunks) {
        c.life -= dt
        c.vy -= 16 * dt
        c.x += c.vx * dt
        c.y += c.vy * dt
        c.z += c.vz * dt
        if (c.y < 0.1f) {
            c.y = 0.1f
            c.vy *= -0.3f
            c.vx *= 0.5f
            c.vz *= 0.5f
            c.wx *= 0.4f
            c.wy *= 0.4f
        }
        c.ax += c.wx * dt
        c.ay += c.wy * dt
        st.team = c.team
        part("chunk", M.spin(c.x, c.y, c.z, c.ax, c.ay, c.s * min(1f, c.life * 2)), st)
        if (c.life > 1.4f && rnd() < dt * 20)
            puff(c.x, c.y, c.z, 0f, 0.3f, 0f, 0.6f, 0.2f, Renderer.SMOKE, 0.4f)
    }
    chunks.removeAll { it.life <= 0 }
}

private val BAR_TOP =
    mapOf(
        "hq" to 2.6f,
        "mech" to 3.05f,
        "plasma" to 2.8f,
        "factory" to 2.3f,
        "spider" to 1.9f,
        "tank" to 1.55f,
        "droid" to 1.6f,
        "silo" to 1.6f,
        "repair" to 2.2f,
        "aegis" to 2.6f,
        "reactor" to 2.1f,
        "laser" to 2f,
        "rocket" to 2f,
        "incend" to 2f,
        "node" to 3f,
    )

/** Where something that never moves stands, for drawing over it. */
private fun at(x: Int, y: Int) =
    View().also {
        it.x = wx(Hex.planeX(x, y))
        it.z = wx(Hex.planeY(y))
    }

/**
 * Health and shield bars, and a chevron for each upgrade. [sel] are the selected units, which
 * always show theirs. [mark] get a small pointer above them, drawn over everything like the bars:
 * for a vehicle a building is hiding.
 */
fun Renderer.healthBars(
    sim: Sim,
    team: Int,
    sel: Set<Int>,
    always: Boolean,
    mark: Set<Int> = emptySet(),
) {
    val k = rig.dist / 30
    val stations = sim.s.nodes.map { it.body }.filter { it.hp < sim.stats(it).hp || it.id in sel }
    for (e in sim.s.ents + stations) {
        val v =
            if (e.t == "node") at(e.x, e.y)
            else views[e.id]?.takeIf { it.vis && it.alpha >= 0.5f && it.arr <= 0 } ?: continue
        val t = Data.T.getValue(e.t)
        val s = sim.stats(e)
        val hurt = e.hp < s.hp - 0.5 || (e.hid && e.o >= 0) || e.sh < s.shield - 0.5
        if (!always && !hurt && e.id !in sel && e.up.isEmpty() && e.id !in mark) continue
        val w = (if (e.t == "hq") 1.2f else if (t.arm) 1f else 0.7f) * (0.5f + k * 0.5f)
        val hh = 0.075f * (0.4f + k * 0.7f)
        val py = if (Renderer.FLY.containsKey(e.t)) v.y + 0.85f else v.y + (BAR_TOP[e.t] ?: 0f)
        fun q(x: Float, y: Float) =
            V.of(
                v.x + camR[0] * x + camU[0] * y,
                py + camR[1] * x + camU[1] * y,
                v.z + camR[2] * x + camU[2] * y,
            )
        fun bar(x0: Float, x1: Float, y: Float, half: Float, col: Rgb, a: Float) =
            bars.quad(q(x0, y - half), q(x1, y - half), q(x1, y + half), q(x0, y + half), col, a)
        if (hurt || e.id in sel || always) {
            val f = (e.hp / s.hp).toFloat()
            bar(-w - 0.03f, w + 0.03f, 0f, hh + 0.03f, Renderer.BLACK, 0.75f)
            bar(
                -w,
                -w + 2 * w * f,
                0f,
                hh,
                if (sim.teamOf(e) == team)
                    (if (f > 0.5f) Renderer.BARG
                    else if (f > 0.25f) Renderer.BARY else Renderer.BARR)
                else col(e.o),
                1f,
            )
            var i = 1
            while (i < s.hp / 50) {
                val x = -w + 2 * w * i * 50 / s.hp.toFloat()
                bar(x - 0.008f * k, x + 0.008f * k, 0f, hh, Renderer.BLACK, 0.5f)
                i++
            }
            if (s.shield > 0 || e.sh > 0) {
                val g = min(1.0, e.sh / max(s.shield, 60.0)).toFloat()
                bar(-w, -w + 2 * w * g, hh * 2.1f, hh * 0.6f, Renderer.BARS, 1f)
            }
        }
        if (e.id in mark) {
            val m = 0.17f * (0.5f + k * 0.5f)
            val y0 = hh * 3.2f + m * 1.6f + (if (e.up.isEmpty()) 0f else m * 1.6f)
            bars.quad(
                q(0f, y0 - m * 1.3f),
                q(m * 1.15f, y0 + m * 0.18f),
                q(0f, y0 + m * 0.18f),
                q(-m * 1.15f, y0 + m * 0.18f),
                Renderer.BLACK,
                0.8f,
            )
            bars.quad(q(0f, y0 - m), q(m * 0.85f, y0), q(0f, y0), q(-m * 0.85f, y0), col(e.o), 1f)
        }
        val n = min(4, e.up.size)
        val cw = 0.13f * (0.5f + k * 0.5f) // chevrons
        for (i in 0 until n) {
            val x = (i - (n - 1) / 2f) * cw * 2.3f
            val y = hh * 3.6f + cw * 0.6f
            for (sd in intArrayOf(-1, 1)) bars.quad(
                q(x, y + cw),
                q(x + sd * cw * 0.85f, y + cw * 0.15f),
                q(x + sd * cw * 0.85f, y - cw * 0.4f),
                q(x, y + cw * 0.42f),
                Renderer.GOLD,
                1f,
            )
        }
    }
}
