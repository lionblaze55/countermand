/*
 * How each unit is put together from its parts and moved: turrets that track, legs that step, rotors, recoil.
 */
package io.github.lionblaze55.countermand.core.gfx

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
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
    for (n in sim.s.nodes) node(n, st, dt)
    val tall = sim.s.nodes.filter { !it.wreck }.map { it.body } + sim.s.ents.filter { it.t in TOP }
    val solid =
        sim.s.nodes.filter { !it.wreck }.map { it.body } +
            sim.s.ents.filter { Data.T.getValue(it.t).cls == "s" }
    for (e in sim.s.ents) {
        val t = Data.T.getValue(e.t)
        val clear = showAll || sim.sees(team, e)
        val vis = clear || sim.shown(team, e)
        val nx = sim.posX(e).toFloat()
        val ny = sim.posY(e).toFloat()
        val p = prev(e.id)
        var X = wx(lerp(p?.get(0) ?: nx, nx, alpha))
        var Z = wx(lerp(p?.get(1) ?: ny, ny, alpha))
        val away = if (t.speed != 0.0 && !sim.high(e)) aside(solid, e.t, X, Z) else null
        var v = views[e.id]
        if (v == null) {
            v = View()
            away?.let {
                v!!.ox = it[0]
                v!!.oz = it[1]
            }
            v.x = X
            v.z = Z
            v.yaw = faceEnemy(sim, e)
            v.alpha = if (vis) 1f else 0f
            v.t = rnd() * 9
            views[e.id] = v
        }
        seen.add(e.id)
        val near = 1 - exp(-dt * 14)
        v.ox = lerp(v.ox, away?.get(0) ?: 0f, near)
        v.oz = lerp(v.oz, away?.get(1) ?: 0f, near)
        X += v.ox
        Z += v.oz
        if (sim.high(e)) v.lift = lerp(v.lift, over(tall, e.t, X, Z), 1 - exp(-dt * 5))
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
        val hq = e.t == "hq"
        val building = t.cls == "s"
        if (v.arr <= 0 && e.id > 0)
            hurt(
                v,
                st,
                (e.hp / sim.stats(e).hp).toFloat(),
                if (hq) 2f else if (t.arm) 1.2f else if (e.t == "droid") 0.6f else 0.9f,
                if (hq) 2.2f else if (building || t.arm) 1.3f else 0.7f,
                e.id,
                building,
                dt,
            )
        if (building && v.harm > 1) litter(X, Z, if (hq) 2.1f else 1.05f, v.harm * 2 - 1, e.id, st)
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
    falling(dt)
    views.keys.retainAll(seen)
}

/** How much room a model takes up, from its middle: most are a little more or less than a tile. */
private val WIDE =
    mapOf(
        "hq" to 1.75f,
        "node" to 1.35f,
        "factory" to 1.35f,
        "tank" to 0.9f,
        "spider" to 1f,
        "mech" to 1f,
        "plasma" to 1.05f,
        "droid" to 0.55f,
        "hover" to 0.95f,
    )

/** How high the tall ones reach. */
private val TOP =
    mapOf("hq" to 3f, "node" to 3.1f, "factory" to 2.4f, "mech" to 3f, "plasma" to 2.5f)

/** How much an aircraft at [x], [z] has to climb to clear what is below and just ahead of it. */
private fun over(tall: List<Ent>, kind: String, x: Float, z: Float): Float {
    val low = (Renderer.FLY[kind] ?: 0f) - 0.45f
    return tall.maxOfOrNull {
        val d = hypot(x - wx(Hex.planeX(it.x, it.y)), z - wx(Hex.planeY(it.y)))
        val near = (1 - (d - (WIDE[it.t] ?: 1.2f) - 0.9f) / 1.4f).coerceIn(0f, 1f)
        max(0f, TOP.getValue(it.t) - low) * near
    } ?: 0f
}

/**
 * How far a vehicle at [x], [z] has to be drawn to the side so that it does not go through the
 * buildings it passes. The rules never let it onto a building's tile, but the straight line between
 * two tiles runs close by, and a headquarters is wider than its own. Only the picture moves.
 */
private fun aside(solid: List<Ent>, kind: String, x: Float, z: Float): FloatArray {
    val at = floatArrayOf(x, z)
    val r = WIDE[kind] ?: 0.9f
    // twice, as getting clear of one may bring it nearer to another
    repeat(2) {
        var px = 0f
        var pz = 0f
        for (b in solid) {
            val dx = at[0] - wx(Hex.planeX(b.x, b.y))
            val dz = at[1] - wx(Hex.planeY(b.y))
            val d = hypot(dx, dz)
            val need = r + (WIDE[b.t] ?: 1.15f)
            if (d >= need || d < 0.01f) continue
            px += dx / d * (need - d)
            pz += dz / d * (need - d)
        }
        at[0] += px
        at[1] += pz
    }
    return floatArrayOf(at[0] - x, at[1] - z)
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
        if (building)
            M.at(
                X,
                0.1f - v.sink,
                Z,
                0f,
                v.pitch(id),
                v.roll(id),
                if (kind == "hq") 0.62f else 1.2f,
            )
        else M.at(X, 0f, Z)
    fun L(x: Float, y: Float, z: Float, yaw: Float = 0f, pi: Float = 0f, ro: Float = 0f) =
        M.mul(B, M.at(x, y, z, yaw, pi, ro))
    when (kind) {
        "tank",
        "spider",
        "mech",
        "plasma" -> walker(kind, id, v, st, dt)
        "hover" -> {
            v.y = 0.55f + sin(t * 2.3f + id) * 0.06f - v.lean * 1.6f
            val b =
                M.at(
                    X,
                    v.y,
                    Z,
                    v.yaw,
                    min(v.spd, 5f) * 0.025f + v.pitch(id),
                    v.roll(id) - v.bank * 0.7f,
                    1.12f,
                )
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
            val bump = abs(sin(v.t * 11f)) * 0.012f * min(v.spd, 3f)
            val b = M.at(X, h(X, Z) + bump, Z, v.yaw, v.pitch(id), v.roll(id), 1.36f)
            // folded over its back while it drives; at work it reaches out and moves about
            val busy = min(1f, v.rec)
            v.open = lerp(v.open, if (busy > 0.05f) 1f else 0f, 1 - exp(-dt * 6))
            val o = v.open
            val turn = sin(t * 0.7f + id) * 0.25f * (1 - o) + sin(t * 5.1f + id) * 0.16f * o
            val m = M.mul(b, M.at(0f, 0.32f, -0.04f, turn))
            val upper =
                M.mul(m, M.at(0f, 0.26f, 0f, 0f, lerp(-1.35f, -0.62f, o) + sin(t * 7f) * 0.05f * o))
            P("droid_body", b)
            P("droid_turn", m)
            P("droid_upper", upper)
            P(
                "droid_fore",
                M.mul(
                    upper,
                    M.at(0f, 0f, 0.6f, 0f, lerp(2.25f, 1.2f, o) + sin(t * 8.3f) * 0.1f * o),
                ),
            )
        }
        "striker" -> {
            v.y = 2.5f + v.lift + sin(t * 1.7f + id) * 0.1f - v.lean * 4f - v.sink
            val rock = v.lean * sin(t * 5.3f + id)
            val b = M.at(X, v.y, Z, v.yaw, min(v.spd, 5f) * 0.03f + v.lean, rock - v.bank, 1.12f)
            P("striker_hull", b)
            for (s in intArrayOf(-1, 1)) {
                val p = M.pt(b, s * 0.27f, 0.03f, -0.78f)
                val q = M.pt(b, s * 0.27f, 0.03f, -0.98f - v.spd * 0.16f)
                beam(p, q, 0.13f, st.team, 0.95f)
                sprite(p, 0.24f, st.team, 0.8f)
            }
        }
        "drone" -> {
            v.y = 2.1f + v.lift + sin(t * 3 + id) * 0.13f - v.lean * 4f - v.sink
            val rock = v.lean * sin(t * 6.1f + id) * 1.5f
            val b = M.at(X, v.y, Z, v.yaw, min(v.spd, 6f) * 0.05f + v.lean, rock - v.bank, 1.2f)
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
    // hurt, it hangs lower on its legs and to one side
    val y =
        v.y + L.up + bob - v.rec * (if (kind == "spider") 0.14f else 0.05f) - v.lean * 0.9f - v.sink
    val sway =
        if (mech)
            (if (legs[0].k < 1) sin(legs[0].k * PIf) else 0f) -
                (if (legs[1].k < 1) sin(legs[1].k * PIf) else 0f)
        else 0f
    val body =
        M.at(
            X,
            y,
            Z,
            v.yaw,
            v.rec * (if (mech) 0.02f else -0.07f) + v.pitch(id),
            sway * 0.05f + v.roll(id),
            L.sc,
        )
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
