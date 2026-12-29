/*
 * How each unit is put together from its parts and moved: turrets that track, legs that step, rotors, recoil.
 */
package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Node
import io.github.lionblaze55.countermand.core.sim.Sim
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

private fun rnd() = Random.nextFloat()

/**
 * Draws all units. [alpha] is how far we are between two simulation steps, [prev] gives where a
 * unit was one step ago (on the map's plane), [team] is whose eyes we look through.
 */
fun Renderer.units(
    sim: Sim,
    alpha: Float,
    dt: Float,
    team: Int,
    showAll: Boolean,
    prev: (Int) -> FloatArray?,
) {
    // the battle on screen can be swapped for another one on the same map: a saved one coming back,
    // or the last turn being watched again
    this.sim = sim
    val seen = HashSet<Int>()
    val st = St(grey, floatArrayOf(0f, 99f, 1f, 0f), false)
    for (n in sim.s.nodes) node(n, st)
    for (e in sim.s.ents) {
        val t = Data.T.getValue(e.t)
        val clear = showAll || sim.sees(team, e)
        val vis = clear || sim.shown(team, e)
        val nx = sim.posX(e).toFloat()
        val ny = sim.posY(e).toFloat()
        val p = prev(e.id)
        val X = wx(lerp(p?.get(0) ?: nx, nx, alpha))
        val Z = wx(lerp(p?.get(1) ?: ny, ny, alpha))
        var v = views[e.id]
        if (v == null) {
            v = View()
            v.x = X
            v.z = Z
            v.yaw = faceEnemy(sim, e)
            v.alpha = if (vis) 1f else 0f
            v.t = rnd() * 9
            views[e.id] = v
        }
        seen.add(e.id)
        if (born.remove(e.id)) {
            v.arr = Renderer.ARRIVE
            v.alpha = 1f
            if (vis) {
                rings.add(Ring(X, 0.2f, Z, 0.3f, 2f, 0.6f, 0.6f, Renderer.ORB))
                onArrive?.invoke(X, Z)
            }
        }
        v.vis = vis
        if (vis) v.known = true
        v.arr = max(0f, v.arr - dt)
        // buildings we have seen before stay on the map until we look again
        v.memory = !vis && v.known && t.cls == "s"
        v.alpha = lerp(v.alpha, if (vis || v.memory) 1f else 0f, 1 - exp(-dt * 9))
        val dx = X - v.x
        val dz = Z - v.z
        val sp = hypot(dx, dz) / max(dt, 0.001f)
        v.x = X
        v.z = Z
        v.spd = lerp(v.spd, min(sp, 12f), 1 - exp(-dt * 10))
        v.t += dt
        if (sp > 0.25f && t.speed != 0.0) {
            val a = atan2(dx, dz)
            val d = angd(v.yaw, a)
            v.yaw += d * (1 - exp(-dt * (if (t.cls == "a") 5 else 7)))
            v.bank = lerp(v.bank, (d * 1.2f).coerceIn(-0.6f, 0.6f), 1 - exp(-dt * 5))
        } else v.bank *= exp(-dt * 4)
        val hold = v.hold > 0
        val tv = if (v.tg != 0 && sim.byId[v.tg] != null) views[v.tg] else null
        v.hold = max(0f, v.hold - dt)
        if (v.aimW.isNaN()) v.aimW = v.yaw
        val want =
            if (tv != null && hold) atan2(tv.x - X, tv.z - Z)
            else if (hold && !v.ax.isNaN()) atan2(v.ax - X, v.az - Z) else Float.NaN
        if (!want.isNaN()) {
            v.aimW += angd(v.aimW, want) * (1 - exp(-dt * 16))
            if (e.t == "striker" || e.t == "hover" || ((t.arm || e.t == "spider") && sp < 0.3f))
                v.yaw += angd(v.yaw, want) * (1 - exp(-dt * 6))
        } else
            v.aimW +=
                angd(v.aimW, if (t.cls == "s") v.yaw + sin(time * 0.35f + e.id) * 0.7f else v.yaw) *
                    (1 - exp(-dt * 3))
        v.rec *= exp(-dt * 9)
        v.flash *= exp(-dt * 13)
        if (v.alpha < 0.05f) continue
        st.team = col(e.o)
        val fly = Renderer.FLY[e.t]
        val base = if (fly != null || t.cls == "s") 0f else h(X, Z)
        val tall =
            when (e.t) {
                "hq" -> 2.4f
                "mech" -> 3f
                "plasma" -> 2.6f
                "factory" -> 2.2f
                else -> 2.1f
            }
        val arrive =
            if (v.arr > 0) base + (fly ?: 0f) - 0.3f + (1 - v.arr / Renderer.ARRIVE) * tall else 99f
        st.fx =
            floatArrayOf(
                v.flash,
                arrive,
                if (e.stun > 0) 0.1f + 0.3f * rnd() else 1f,
                if (v.memory || !clear) 0.6f else if (e.hid && vis) 0.25f else 0f,
            )
        st.ghost =
            v.alpha < 0.5f || (e.hid && vis && !v.memory && e.o >= 0 && "cloak" in sim.stats(e).f)
        if (v.arr > 0 && rnd() < dt * 40)
            spark(
                X + rand(-0.8f, 0.8f),
                arrive,
                Z + rand(-0.8f, 0.8f),
                0f,
                1.2f,
                0f,
                0.5f,
                0.12f,
                st.team,
            )
        draw(e.t, e.id, v, st, dt, e.sp != 0)
        // shields, specials and trouble
        val s = sim.stats(e)
        if (e.sh > 0 && (v.shot > 0 || (e.sp != 0 && e.t == "tank"))) {
            v.shot = max(0f, v.shot - dt * 3)
            sprite(
                V.of(X, v.y + 0.5f, Z),
                if (e.t == "hq") 1.7f else if (t.arm) 1.6f else 1.25f,
                st.team,
                0.3f + 0.5f * v.shot,
                4f,
            )
        }
        if (e.stun > 0 && rnd() < dt * 30)
            zap(
                V.of(X + rand(-0.6f, 0.6f), v.y + rand(0f, 1f), Z + rand(-0.6f, 0.6f)),
                V.of(X + rand(-0.6f, 0.6f), v.y + rand(0f, 1f), Z + rand(-0.6f, 0.6f)),
                Renderer.ORB,
                0.1f,
                0.04f,
            )
        if (e.burn > 0 && rnd() < dt * 30)
            fire(X + rand(-0.4f, 0.4f), v.y + 0.4f, Z + rand(-0.4f, 0.4f), 0.45f)
        if (e.hp < s.hp * 0.45 && rnd() < dt * 7)
            puff(
                X + rand(-0.2f, 0.2f),
                v.y + 0.6f,
                Z + rand(-0.2f, 0.2f),
                0.2f,
                1.1f,
                0.1f,
                1.3f,
                0.3f,
                Renderer.BLACK2,
                0.5f,
            )
        if (quality == 0)
            flat.quad(
                V.of(X - 0.8f, 0.08f, Z - 0.6f),
                V.of(X + 0.8f, 0.08f, Z - 0.6f),
                V.of(X + 0.8f, 0.08f, Z + 0.9f),
                V.of(X - 0.8f, 0.08f, Z + 0.9f),
                Rgb(0f, 0f, 0f),
                0.42f,
                1f,
            )
    }
    views.keys.retainAll(seen)
}

private fun faceEnemy(sim: Sim, e: Ent): Float {
    val hq = sim.s.ents.firstOrNull { it.t == "hq" && sim.teamOf(it) != sim.teamOf(e) } ?: return 0f
    return atan2((sim.posX(hq) - sim.posX(e)).toFloat(), (sim.posY(hq) - sim.posY(e)).toFloat())
}

/**
 * A see-through copy of a unit type on a tile: something planned but not built yet, facing [yaw].
 * [bad] shows it in red.
 */
fun Renderer.ghost(type: String, x: Int, y: Int, o: Int, bad: Boolean = false, yaw: Float = 0f) {
    val v = View()
    v.yaw = yaw
    v.x = wx(Hex.planeX(x, y))
    v.z = wx(Hex.planeY(y))
    v.aimW = yaw
    draw(
        type,
        1,
        v,
        St(if (bad) Rgb(1f, 0.15f, 0.1f) else col(o), floatArrayOf(0f, 99f, 1f, 0f), true),
        0f,
        false,
    )
}

internal fun Renderer.draw(kind: String, id: Int, v: View, st: St, dt: Float, special: Boolean) {
    val t = time
    val X = v.x
    val Z = v.z
    // everything that stands on a pad, and the pad alone, for its picture in the list
    val building = Data.T[kind]?.cls.let { it == null || it == "s" }
    fun P(k: String, m: FloatArray) = part(k, m, st)
    val B =
        if (building) M.at(X, 0.1f, Z, 0f, 0f, 0f, if (kind == "hq") 0.62f else 1.2f)
        else M.at(X, 0f, Z)
    fun L(x: Float, y: Float, z: Float, yaw: Float = 0f, pi: Float = 0f, ro: Float = 0f) =
        M.mul(B, M.at(x, y, z, yaw, pi, ro))
    when (kind) {
        "tank",
        "spider",
        "mech",
        "plasma" -> walker(kind, id, v, st, dt)
        "hover" -> {
            v.y = 0.55f + sin(t * 2.3f + id) * 0.06f
            val b = M.at(X, v.y, Z, v.yaw, min(v.spd, 5f) * 0.025f, -v.bank * 0.7f, 1.12f)
            P("hover_hull", b)
            P(
                "hover_gun",
                M.mul(b, M.at(0f, 0.02f, 0.62f, angd(v.yaw, v.aimW).coerceIn(-0.7f, 0.7f), 0.06f)),
            )
            if (rnd() < dt * (8 + v.spd * 5))
                puff(
                    X + rand(-0.7f, 0.7f),
                    0.15f,
                    Z + rand(-0.7f, 0.7f),
                    rand(-0.6f, 0.6f),
                    0.3f,
                    rand(-0.6f, 0.6f),
                    0.7f,
                    0.45f,
                    dustC,
                    0.16f,
                )
            val f = if (special) 1f else 0.4f
            for (s in intArrayOf(-1, 1)) {
                val p = M.pt(b, s * 0.52f, -0.16f, -0.24f)
                val q = floor(p[0], p[1], p[2], 0.44f)
                glow.quad(q[0], q[1], q[2], q[3], st.team, f, 1f)
            }
        }
        "droid" -> {
            v.y = 0f
            val b =
                M.at(
                    X,
                    h(X, Z) + abs(sin(v.t * 11f)) * 0.015f * min(v.spd, 3f),
                    Z,
                    v.yaw,
                    0f,
                    0f,
                    1.15f,
                )
            P("droid_body", b)
            // it looks round while it has nothing to do, and at its work when it does
            val busy = min(1f, v.rec)
            P(
                "droid_head",
                M.mul(
                    b,
                    M.at(0f, 0.68f, 0.14f, sin(t * 0.9f + id) * 0.5f * (1 - busy), 0.25f * busy),
                ),
            )
            for (sd in intArrayOf(-1, 1)) {
                val a =
                    sin(t * (if (busy > 0.1f) 9f else 1.3f) + sd * 1.4f + id) *
                        (0.08f + 0.2f * busy)
                P("droid_arm", M.mul(b, M.at(sd * 0.27f, 0.52f, 0.2f, sd * -0.12f, a - 0.1f)))
            }
        }
        "striker" -> {
            v.y = 2.5f + sin(t * 1.7f + id) * 0.1f
            val b = M.at(X, v.y, Z, v.yaw, min(v.spd, 5f) * 0.03f, -v.bank, 1.12f)
            P("striker_hull", b)
            for (s in intArrayOf(-1, 1)) {
                val p = M.pt(b, s * 0.27f, 0.03f, -0.78f)
                val q = M.pt(b, s * 0.27f, 0.03f, -0.98f - v.spd * 0.16f)
                beam(p, q, 0.13f, st.team, 0.95f)
                sprite(p, 0.24f, st.team, 0.8f)
            }
        }
        "drone" -> {
            v.y = 2.1f + sin(t * 3 + id) * 0.13f
            val b = M.at(X, v.y, Z, v.yaw, min(v.spd, 6f) * 0.05f, -v.bank, 1.2f)
            P("drone_body", b)
            for ((x, z) in
                listOf(0.45f to 0.28f, -0.45f to 0.28f, 0.45f to -0.3f, -0.45f to -0.3f)) {
                P("drone_ring", M.mul(b, M.at(x, 0.08f, z)))
                P("drone_blade", M.mul(b, M.at(x, 0.1f, z, t * 34 * (if (x > 0) 1 else -1))))
            }
            sprite(M.pt(b, 0f, 0.01f, 0.42f), 0.2f, st.team, 0.7f)
        }
        "hq" -> {
            v.y = 0f
            P("hq_base", B)
            for (i in 0 until 4) P("hq_wing", L(0f, 0f, 0f, i * PIf / 2 + PIf / 4))
            P(
                "hq_ring",
                L(
                    0f,
                    2.62f + sin(t) * 0.05f,
                    0f,
                    t * 0.5f,
                    0.14f * sin(t * 0.7f),
                    0.14f * cos(t * 0.7f),
                ),
            )
            P("hq_core", L(0f, 2.62f + sin(t * 1.6f) * 0.08f, 0f, -t))
            sprite(V.of(X, 1.75f, Z), 1.0f + sin(t * 3) * 0.06f, st.team, 0.55f)
            beam(V.of(X, 1.8f, Z), V.of(X, 8f, Z), 0.1f, st.team, 0.35f)
        }
        "pad" -> {
            v.y = 0f
            P("pad", B)
        }
        "laser" -> {
            v.y = 0f
            P("pad", B)
            P("laser_base", B)
            P(
                "laser_head",
                L(-sin(v.aimW) * v.rec * 0.2f, 0.78f, -cos(v.aimW) * v.rec * 0.2f, v.aimW),
            )
            sprite(
                V.of(X + sin(v.aimW) * 0.93f, 1.28f, Z + cos(v.aimW) * 0.93f),
                0.28f + v.rec * 0.5f,
                st.team,
                0.8f,
            )
        }
        "rocket" -> {
            v.y = 0f
            P("pad", B)
            P("rocket_base", B)
            P("rocket_head", L(0f, 0.62f - v.rec * 0.08f, 0f, v.aimW, -v.rec * 0.12f))
        }
        "incend" -> {
            v.y = 0f
            P("pad", B)
            P("incend_base", B)
            P("incend_head", L(0f, 0.64f - v.rec * 0.1f, 0f, v.aimW, -v.rec * 0.16f))
            if (rnd() < dt * 9) fire(X + sin(v.aimW) * 0.6f, 1.5f, Z + cos(v.aimW) * 0.6f, 0.16f)
        }
        "repair" -> {
            v.y = 0f
            P("pad", B)
            P("repair_base", L(0f, 0f, 0f, t * 0.15f))
            P("repair_core", L(0f, 1.0f + sin(t * 2) * 0.07f, 0f, t * 1.3f))
            sprite(V.of(X, 1.3f, Z), 1f, Renderer.HEAL, 0.35f + v.rec)
        }
        "aegis" -> {
            v.y = 0f
            P("pad", B)
            P("aegis_base", B)
            P("aegis_core", L(0f, 1.62f + sin(t * 1.7f) * 0.06f, 0f, t * 0.9f))
            P(
                "aegis_ring",
                L(0f, 1.62f, 0f, -t * 0.7f, 0.22f * sin(t * 0.8f), 0.22f * cos(t * 0.8f)),
            )
            sprite(V.of(X, 1.95f, Z), 1.1f + sin(t * 2.4f) * 0.1f, Renderer.ORB, 0.4f)
        }
        "reactor" -> {
            v.y = 0f
            P("pad", B)
            P("reactor_base", B)
            P("reactor_core", L(0f, 0.85f, 0f, t * 0.6f))
            sprite(V.of(X, 1.05f, Z), 0.9f + sin(t * 5f) * 0.07f, Renderer.YELLOW, 0.4f)
        }
        "factory" -> {
            val y = (v.yaw / (PIf / 3)).roundToInt() * PIf / 3
            v.y = 0f
            val f = L(0f, 0f, 0f, y)
            P("factory", f)
            P("factory_crane", M.mul(f, M.at(sin(t * 0.6f) * 0.5f, 1.3f, -0.1f)))
            if (rnd() < dt * 5 && v.vis)
                for (s in floatArrayOf(-0.5f, 0.5f)) {
                    val p = M.pt(f, s, 1.5f, -0.5f)
                    puff(p[0], p[1], p[2], 0.2f, 0.9f, 0.1f, 1.6f, 0.35f, Renderer.GREY2, 0.3f)
                }
        }
        "silo" -> {
            v.y = 0f
            P("silo_base", B)
            v.open = lerp(v.open, if (v.hold > 0) 1f else 0f, 1 - exp(-dt * 6))
            P("silo_door", M.mul(L(0f, 0.66f, -0.5f), M.at(0f, 0f, 0f, 0f, -v.open * 1.9f)))
            P("silo_door", M.mul(L(0f, 0.66f, 0.5f, PIf), M.at(0f, 0f, 0f, 0f, -v.open * 1.9f)))
        }
    }
}

private class Walk(val n: Int, val sc: Float, val up: Float, val reach: Float, val thr: Float)

private val WALK =
    mapOf(
        "tank" to Walk(4, 0.95f, 0.62f, 0.72f, 0.34f),
        "spider" to Walk(6, 0.95f, 0.86f, 1.12f, 0.46f),
        "mech" to Walk(2, 1.02f, 1.5f, 0.42f, 0.5f),
        "plasma" to Walk(4, 1.18f, 0.72f, 0.86f, 0.36f),
    )

/**
 * Walker Tank, Spider, Mech and Plasmoid: feet stay planted and step when the body has moved away
 * from them.
 */
private fun Renderer.walker(kind: String, id: Int, v: View, st: St, dt: Float) {
    val L = WALK.getValue(kind)
    val quad = kind == "tank" || kind == "plasma"
    val mech = kind == "mech"
    fun P(k: String, m: FloatArray) = part(k, m, st)
    val X = v.x
    val Z = v.z
    val c = cos(v.yaw)
    val s = sin(v.yaw)
    val gy = h(X, Z)
    val legs = v.legs ?: Array(L.n) { Leg(it) }.also { v.legs = it }
    var down = 0f
    var lift = 0f
    for (l in legs) {
        val side = if (l.i % 2 != 0) -1 else 1
        val row = l.i / 2
        val z0 =
            if (mech) 0f
            else if (quad) (if (row != 0) -0.55f else 0.55f) * (if (kind == "tank") 1f else 1.3f)
            else floatArrayOf(0.85f, 0f, -0.85f)[row]
        val x0 = if (mech || quad) L.reach else floatArrayOf(0.86f, 1.18f, 0.86f)[row]
        val lead = min(v.spd, 3f) * 0.13f
        val lx = side * x0
        val lz = z0 + lead
        val hx = X + lx * c + lz * s
        val hz = Z - lx * s + lz * c
        if (l.x.isNaN() || hypot(l.x - hx, l.z - hz) > 2.6f) {
            l.x = hx
            l.fx = hx
            l.z = hz
            l.fz = hz
            l.k = 1f
        }
        val group = if (mech) l.i else (l.i + row) % 2
        if (
            l.k >= 1 &&
                hypot(l.x - hx, l.z - hz) > L.thr &&
                legs.none { o -> o.k < 1 && (if (mech) o !== l else (o.i + o.i / 2) % 2 != group) }
        ) {
            l.k = 0f
            l.fx = l.x
            l.fz = l.z
        }
        if (l.k < 1) {
            l.k = min(1f, l.k + dt * (if (mech) 2.3f + v.spd else 4.5f + v.spd * 2.4f))
            val q = l.k * l.k * (3 - 2 * l.k)
            l.x = lerp(l.fx, hx, q)
            l.z = lerp(l.fz, hz, q)
            lift += sin(q * PIf)
            if (l.k >= 1) {
                puff(
                    l.x,
                    h(l.x, l.z) + 0.05f,
                    l.z,
                    rand(-0.4f, 0.4f),
                    0.3f,
                    rand(-0.4f, 0.4f),
                    0.6f,
                    if (mech) 0.5f else 0.25f,
                    dustC,
                    0.3f,
                )
                onStep?.invoke(kind, X, Z)
                if (mech && rig.dist < 34) rig.shake = max(rig.shake, 0.035f)
            }
        }
        l.y = h(l.x, l.z) + (if (l.k < 1) sin(l.k * PIf) * (if (mech) 0.34f else 0.28f) else 0f)
        down += l.y
    }
    down /= L.n
    val bob =
        if (mech) -0.05f + lift * 0.07f + sin(time * 1.4f + id) * 0.015f
        else lift * 0.02f + sin(time * 1.8f + id) * 0.012f
    v.y = lerp(if (v.y == 0f) gy else v.y, down, 1 - exp(-dt * 10))
    val y = v.y + L.up + bob - v.rec * (if (kind == "spider") 0.14f else 0.05f)
    val sway =
        if (mech)
            (if (legs[0].k < 1) sin(legs[0].k * PIf) else 0f) -
                (if (legs[1].k < 1) sin(legs[1].k * PIf) else 0f)
        else 0f
    val body = M.at(X, y, Z, v.yaw, v.rec * (if (mech) 0.02f else -0.07f), sway * 0.05f, L.sc)
    fun seg(a: FloatArray, b: FloatArray, k: String) { // stretches a leg part between two points
        val d = V.sub(b, a)
        val l = V.len(d)
        val yaw = atan2(d[0], d[2])
        val pit = -asin((d[1] / (if (l == 0f) 1f else l)).coerceIn(-1f, 1f))
        P(k, M.trs(a[0], a[1], a[2], pit, yaw, 0f, L.sc, L.sc, l))
    }
    fun knee(
        hp: FloatArray,
        f: FloatArray,
        la: Float,
        lb: Float,
        out: FloatArray,
    ): FloatArray { // two-bone leg: where does the knee go?
        val d0 = V.sub(f, hp)
        val l = min(V.len(d0), la + lb - 0.01f)
        val a = (la * la - lb * lb + l * l) / (2 * l)
        val q = sqrt(max(0f, la * la - a * a))
        val d = V.norm(d0)
        val o = V.norm(V.add(out, d, -V.dot(out, d)))
        return V.add(V.add(hp, d, a), o, q)
    }
    for (l in legs) {
        val side = if (l.i % 2 != 0) -1f else 1f
        val row = l.i / 2
        val f = V.of(l.x, l.y, l.z)
        if (mech) {
            val hip = M.pt(body, side * 0.32f, 0f, 0f)
            val ank = V.of(f[0], f[1] + 0.2f, f[2])
            val kn =
                knee(hip, ank, 0.74f, 0.76f, V.of(s + side * c * 0.22f, 0.1f, c - side * s * 0.22f))
            seg(hip, kn, "mech_thigh")
            seg(kn, ank, "mech_shin")
            P(
                "mech_foot",
                M.at(
                    l.x,
                    l.y,
                    l.z,
                    v.yaw + side * 0.12f,
                    if (l.k < 1) 0.35f * cos(l.k * PIf) else 0f,
                    0f,
                    L.sc,
                ),
            )
        } else if (quad) {
            val hip = M.pt(body, side * 0.42f, 0.02f, if (row != 0) -0.36f else 0.36f)
            val ank = V.of(f[0], f[1] + 0.1f, f[2])
            val o = V.norm(V.of(l.x - X, 0f, l.z - Z))
            o[0] *= 0.6f
            o[2] *= 0.6f
            o[1] = 1f
            val kn = knee(hip, ank, 0.42f * L.sc, 0.58f * L.sc, o)
            P("leg_hip", M.at(hip[0], hip[1], hip[2], v.yaw, 0f, 0f, L.sc))
            seg(hip, kn, "leg_thigh")
            seg(kn, ank, "leg_shin")
            P("leg_foot", M.at(l.x, l.y, l.z, atan2(l.x - X, l.z - Z), 0f, 0f, L.sc))
        } else {
            val hip = M.pt(body, side * 0.24f, 0.04f, floatArrayOf(0.32f, 0f, -0.32f)[row])
            val o = V.norm(V.of(l.x - X, 0f, l.z - Z))
            o[0] *= 0.5f
            o[2] *= 0.5f
            o[1] = 1.4f
            val kn = knee(hip, f, 0.74f, 1.16f, o)
            seg(hip, kn, "sleg_a")
            seg(kn, f, "sleg_b")
        }
    }
    when (kind) {
        "tank" -> {
            P("tank_hull", body)
            val tu = M.mul(body, M.at(0f, 0.34f, -0.06f, angd(v.yaw, v.aimW)))
            P("tank_turret", tu)
            P("tank_gun", M.mul(tu, M.at(0f, 0.18f, 0.3f - v.rec * 0.22f, 0f, -0.03f)))
            v.muz = M.pt(tu, 0f, 0.2f, 1.4f)
        }
        "spider" -> {
            P("spider_hull", body)
            val mo = M.mul(body, M.at(0f, 0.3f, -0.12f, angd(v.yaw, v.aimW)))
            P("spider_mount", mo)
            val g = M.mul(mo, M.at(0f, 0.32f, -v.rec * 0.34f, 0f, -0.62f))
            P("spider_gun", g)
            v.muz = M.pt(g, 0f, 0f, 1.6f)
        }
        "plasma" -> {
            P("plasma_hull", body)
            val cg = M.mul(body, M.at(0f, 0.34f, 0f, angd(v.yaw, v.aimW), -v.rec * 0.1f))
            P("plasma_cage", cg)
            val g = 0.75f + 0.2f * sin(time * 5) + v.rec * 0.4f
            P("plasma_ball", M.mul(cg, M.spin(0f, 0.62f, 0f, time, time * 1.7f, g)))
            v.muz = M.pt(cg, 0f, 0.62f, 0.9f)
            sprite(M.pt(cg, 0f, 0.62f, 0f), 0.9f + v.rec, st.team, 0.85f)
        }
        else -> {
            P("mech_pelvis", body)
            val tw = angd(v.yaw, v.aimW).coerceIn(-1f, 1f)
            val to =
                M.mul(
                    body,
                    M.at(0f, 0.12f, 0f, tw, 0.04f + (if (v.sw > 0) 0.12f else 0f), -sway * 0.06f),
                )
            P("mech_torso", to)
            v.sw = max(0f, v.sw - dt * 2.4f)
            v.slam = max(0f, v.slam - dt * 1.6f)
            for (q in intArrayOf(1, -1)) {
                P("mech_shoulder", M.mul(to, M.at(q * 0.66f, 0.78f, 0f)))
                val sw = if (v.side == q) v.sw else 0f
                val k = if (sw > 0) sin((1 - sw) * PIf) else 0f
                val walk = q * sway * 0.35f
                val sl = if (v.slam > 0) sin(v.slam * PIf) else 0f
                val a = M.pt(to, q * 0.7f, 0.7f, 0f)
                val el =
                    M.pt(
                        to,
                        q * (0.8f - k * 0.1f),
                        0.18f + k * 0.42f + sl * 0.6f,
                        -0.18f + k * 0.55f + walk * 0.5f + sl * 0.2f,
                    )
                val ha =
                    M.pt(
                        to,
                        q * (0.7f - k * 0.45f),
                        -0.06f + k * 0.5f + sl * 0.3f,
                        0.42f + k * 1.0f + walk,
                    )
                seg(a, el, "mech_arm")
                val d = V.sub(ha, el)
                P(
                    "mech_fore",
                    M.at(
                        el[0],
                        el[1],
                        el[2],
                        atan2(d[0], d[2]),
                        -asin((d[1] / V.len(d)).coerceIn(-1f, 1f)),
                        0f,
                        L.sc,
                    ),
                )
            }
            v.muz = M.pt(to, 0.31f * v.side, 0.76f, 0.72f)
        }
    }
}

/**
 * A power station: pylons, a glowing core, and rings that turn faster once someone owns it. One
 * that was shot to pieces leans in its own rubble, dark and smoking, until it is whole again.
 */
internal fun Renderer.node(n: Node, st: St) {
    val X = wx(Hex.planeX(n.x, n.y))
    val Z = wx(Hex.planeY(n.y))
    val t = time
    st.team = col(n.owner)
    st.fx = floatArrayOf(0f, 99f, if (n.owner < 0) 0.35f else 1f, 0f)
    st.ghost = false
    fun m(y: Float, r: Float, sc: Float = 1f, p: Float = 0f) =
        M.spin(X, y * 1.25f, Z, p, r, sc * 1.25f)
    if (n.wreck) {
        ruin(n, st, X, Z)
        if (n.cap > 0 && n.by >= 0) arc(X, Z, 1.4f, n.cap.toFloat() / Data.CAPTURE_TICKS, col(n.by))
        return
    }
    val sp = if (n.owner < 0) 0.25f else 1f
    part("node_base", m(0f, 0f), st)
    part("node_core", m(1.1f, t), st)
    for (i in 0 until 3) part(
        "node_ring",
        m(
            0.75f + i * 0.4f + sin(t * 1.6f * sp + i * 2) * 0.09f,
            t * (if (i % 2 != 0) -1 else 1) * sp,
            1 - i * 0.14f,
            0.12f * sin(t * sp + i),
        ),
        st,
    )
    sprite(V.of(X, 1.2f, Z), 1.1f, st.team, if (n.owner < 0) 0.12f else 0.4f)
    if (n.owner >= 0) beam(V.of(X, 1.6f, Z), V.of(X, 6f, Z), 0.09f, st.team, 0.28f)
    if (n.cap > 0 && n.by >= 0) arc(X, Z, 1.4f, n.cap.toFloat() / Data.CAPTURE_TICKS, col(n.by))
}

/**
 * A power station that was shot to pieces. The power in it is loose: arcs jump over the rubble and
 * the core flares up. It is rebuilt in stages that look different from afar: first the frame stands
 * again, then the coils turn, then the core stutters on. The further along it is, the less is left
 * lying about and the calmer it gets.
 */
private fun Renderer.ruin(n: Node, st: St, X: Float, Z: Float) {
    val t = time
    val stage = n.stage
    val wild = 1f - stage * 0.22f
    // nearly dark, with sudden flares: two waves that rarely meet, so it does not look regular
    val flare = max(0f, sin(t * 7.3f + n.x) * sin(t * 2.9f + n.y * 2)).let { it * it }
    st.fx = floatArrayOf(0f, 99f, if (stage < 2) flare * 0.5f else 0.25f + flare * 0.5f, 0f)
    if (stage == 0) part("node_base", M.spin(X, -0.62f, Z, 0.34f, n.x + n.y * 0.7f, 1.2f), st)
    else part("node_base", M.spin(X, if (stage == 1) -0.3f else 0f, Z, 0f, 0f, 1.25f), st)
    for (i in 0 until 7 - stage * 2) {
        val a = i * 0.9f + n.x
        val r = (if (stage == 0) 0.7f else 1.15f) + (i * 37 % 10) * 0.055f
        part(
            "chunk",
            M.spin(X + sin(a) * r, 0.06f, Z + cos(a) * r, i * 1.3f, a, 1.5f + i % 3 * 0.5f),
            st,
        )
    }
    for (i in 0 until stage - 1) part(
        "node_ring",
        M.spin(
            X,
            (0.75f + i * 0.4f) * 1.25f + rand(-0.02f, 0.02f),
            Z,
            0.16f * sin(t * 1.3f + i),
            t * (if (i == 0) 0.5f else -0.4f),
            (1 - i * 0.14f) * 1.25f,
        ),
        st,
    )
    val top = if (stage == 0) 0.55f else 1.1f
    if (stage == 3 && flare > 0.04f) part("node_core", M.spin(X, 1.375f, Z, 0f, t, 1.25f), st)
    sprite(V.of(X, top, Z), 0.8f + flare * 1.3f, Renderer.ORB, 0.12f + flare * 0.55f)
    // arcs from the core to the ground, and now and then right across
    if (rnd() < 0.16f * wild) {
        val a = rand(0f, 6.28f)
        val r = rand(0.7f, 1.5f)
        val far = V.of(X + sin(a) * r, 0.1f, Z + cos(a) * r)
        val near =
            if (rnd() < 0.3f) V.of(X - sin(a) * r, 0.15f, Z - cos(a) * r) else V.of(X, top, Z)
        beams.add(Beam(near, far, Renderer.ORB, 0.13f, 0.13f, 0.07f, zap = true))
        spark(far[0], 0.15f, far[2], 0f, 0f, 0f, 0.16f, 0.4f, Renderer.ORB)
    }
    if (rnd() < 0.12f * wild)
        spark(
            X + rand(-0.8f, 0.8f),
            0.2f,
            Z + rand(-0.8f, 0.8f),
            rand(-0.3f, 0.3f),
            rand(0.8f, 1.9f),
            rand(-0.3f, 0.3f),
            rand(0.7f, 1.4f),
            0.13f,
            Renderer.ORB,
        )
    if (rnd() < 0.08f * wild)
        puff(X, 0.5f, Z, rand(-0.1f, 0.2f), 0.7f, 0f, 2.4f, 0.45f, Rgb.of(0.16f, 0.16f, 0.17f))
}
