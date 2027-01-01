/*
 * The coach of a lesson. A step asks for one thing at a time and works out from what is on screen what has to
 * be pressed next for it, so it can't be lost: whatever the player opens, closes or takes back, it points at
 * the way on from there. The lessons themselves are in Lessons.kt; the screens draw this (LessonUi.kt).
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Sim
import kotlin.math.abs
import kotlin.math.hypot

/** What the coach points at. */
sealed class Spot {
    /** Nothing. */
    object None : Spot()

    /**
     * A button, by the name the screens give it: "build", "execute", "close", or what it buys, such
     * as "factory".
     */
    data class Button(val id: String) : Spot()

    data class Tile(val x: Int, val y: Int) : Spot()

    /** A unit or building, by its number. */
    data class Unit(val id: Int) : Spot()

    /** A movement of the fingers: "drag", "zoom" or "turn". */
    data class Hand(val move: String) : Spot()
}

/** What to do next, and where. [mouse]: the same for a player who has a mouse. */
class Cue(val say: String, val at: Spot = Spot.None, val mouse: String = say)

/**
 * One thing to learn: its name, how to know that it is done, and what to say and point at until
 * then. [watch] is said while the turn plays out. One that is only practice has a button to [skip]
 * it.
 */
class Step(
    val title: String,
    val done: (Seen) -> Boolean,
    val watch: String = "",
    val skip: Boolean = false,
    val cue: (Seen) -> Cue,
)

/**
 * Everything a step can look at: the battle, what the player has planned and has open, and what
 * they have done with the view since the step began.
 */
class Seen internal constructor(private val g: GameScreen) {
    val sim: Sim = g.sim
    private val me = g.me
    private val plan = g.plan
    private val rig = g.view.rig
    private val from = g.viewAt ?: g.viewNow()

    val moved
        get() = hypot(rig.tx - from[0], rig.tz - from[1]) > 4f

    val zoomed
        get() = rig.td / from[2] !in 0.85f..1.18f

    val turned
        get() = abs(turn(from[3], rig.ty)) > 0.3f

    /** The view is as it was at the start: the button that puts it back is gone. */
    val home
        get() = !g.viewMoved()

    fun mine(kind: String): List<Ent> = sim.s.ents.filter { it.o == me && it.t == kind && !it.dead }

    fun theirs(kind: String): List<Ent> =
        sim.s.ents.filter { it.o != me && it.t == kind && !it.dead }

    /** Every vehicle of the player's that can fight. */
    fun army(): List<Ent> =
        sim.s.ents.filter { g.mobile(it) && !it.dead && Data.T.getValue(it.t).w != null }

    fun stations() = sim.s.nodes.count { it.owner == me && !it.wreck }

    fun planned(kind: String) =
        plan.builds.any { it.first == kind } || plan.units.values.any { it.make == kind }

    fun upgrading(e: Ent) = plan.ups.any { it.first == e.id }

    val pads
        get() = plan.pads.size

    /** Whether this unit or building is the one that is picked. */
    fun chosen(e: Ent) = g.selected == e.id

    /** How many vehicles are picked together. */
    val picked
        get() = if (g.ent(g.selected)?.let(g::mobile) == true) g.crew().size else 0

    private fun button(say: String, id: String) = Cue(say, Spot.Button(id))

    fun go(say: String = "Execute the turn.") = button(say, "execute")

    /** Waiting until there is enough energy, or null if there is. */
    private fun short(cost: Int) =
        if (g.energy() >= cost) null
        else
            go(
                "That takes $cost energy and you have ${g.energy()}. Execute the turn: more comes in every turn."
            )

    /** Something is half done that the next tap would go to: how to put it away. */
    fun tidy(): Cue? =
        when {
            g.placing != null || g.menu == "build" ->
                button("Put the list away first: tap Build.", "build")
            g.menu != "" -> button("Close the list first.", "close")
            g.aiming -> button("Put the strike away first: tap Special.", "special")
            g.adding -> button("That is the whole way. Tap Stops again to finish it.", "stops")
            else -> null
        }

    /** Building something, on the free pad that is nearest to a tile. */
    fun put(kind: String, x: Int, y: Int, say: String): Cue {
        val pad = kind == PAD
        val places =
            if (pad) g.growth().keys.map { intArrayOf(it % sim.w, it / sim.w) }
            else g.freePads(kind)
        val at =
            places.minWithOrNull(
                compareBy({ Hex.dist(it[0], it[1], x, y) }, { sim.key(it[0], it[1]) })
            )
        if (planned(kind) || (pad && plan.pads.isNotEmpty()) || at == null) return go()
        val name = if (pad) "New Pad" else Data.T.getValue(kind).name
        if (g.placing == kind)
            return Cue(
                if (pad) "Now tap the marked tile. The pad is ready next turn."
                else "Now tap the marked pad.",
                Spot.Tile(at[0], at[1]),
            )
        short(if (pad) g.growth().values.minOf { it.cost } else Data.T.getValue(kind).cost)?.let {
            return it
        }
        if (g.menu == "build") return button("Pick the $name.", kind)
        // with a factory picked the same button is for its vehicles
        if (g.menu != "" || g.ent(g.selected)?.t == "factory")
            return button("Close this first.", "close")
        return button(say, "build")
    }

    /** Ordering a vehicle from a factory. */
    fun make(kind: String, say: String): Cue {
        if (planned(kind)) return go()
        val f = mine("factory").firstOrNull() ?: return go()
        short(Data.T.getValue(kind).cost)?.let {
            return it
        }
        return when {
            g.menu == "vehicles" -> button("Pick the ${Data.T.getValue(kind).name}.", kind)
            g.selected == f.id -> button("Tap Vehicles.", "build")
            else -> tidy() ?: Cue(say, Spot.Unit(f.id))
        }
    }

    /** Getting another of a vehicle that was lost, with a factory first if there is none. */
    fun replace(kind: String): Cue {
        val name = Data.T.getValue(kind).name
        val hq = mine("hq").first()
        return if (mine("factory").any()) make(kind, "You need another $name. Tap your factory.")
        else put("factory", hq.x, hq.y, "You need another $name, and a factory for it. Tap Build.")
    }

    /** Picks a unit, or null if it is the one that is picked. */
    fun pick(e: Ent, say: String = "Tap your ${Data.T.getValue(e.t).name}."): Cue? =
        if (g.selected == e.id && g.group.size <= 1 && g.menu == "") null
        else if (g.selected == e.id && g.menu != "") button("Close the list first.", "close")
        // (one of several that are picked is picked alone with a tap of its own)
        else tidy() ?: Cue(say, Spot.Unit(e.id))

    /** Whether a vehicle is on its way to a place that is right, or there. */
    fun bound(e: Ent, ok: (Int, Int) -> Boolean) =
        (plan.units[e.id]?.p ?: e.path).lastOrNull().let { p ->
            if (p != null) ok(p[0], p[1]) else ok(e.x, e.y)
        }

    /** Sending a vehicle to a tile; any tile that is [ok] will do. */
    fun send(e: Ent, x: Int, y: Int, say: String, go: String, ok: (Int, Int) -> Boolean): Cue =
        if (bound(e, ok)) go(go) else pick(e) ?: Cue(say, Spot.Tile(x, y))

    private fun after(e: Ent, target: Ent) =
        plan.units[e.id].let { d ->
            if (d != null && (d.p != null || d.t != null || d.g != null)) d.t == target.id
            else e.tgt == target.id
        }

    /** Sending one vehicle at a target. */
    fun attack(e: Ent, target: Ent, say: String, go: String): Cue =
        if (after(e, target)) go(go) else pick(e) ?: Cue(say, Spot.Unit(target.id))

    /** Sending everything that can fight at a target. */
    fun attack(target: Ent, say: String, go: String): Cue {
        val all = army()
        if (all.isEmpty()) return replace("tank")
        if (all.all { after(it, target) }) return go(go)
        if (picked == all.size && g.menu == "") return Cue(say, Spot.Unit(target.id))
        return tidy() ?: button("Army picks everything you have that can fight. Tap it.", "army")
    }

    /** Buying the first upgrade of a unit. */
    fun upgrade(e: Ent, id: String, say: String): Cue {
        if (upgrading(e)) return go()
        val u = Data.up(e.t, id)!!
        short(u.cost)?.let {
            return it
        }
        if (g.selected != e.id) return pick(e)!!
        if (g.menu == "upgrades") return button("Pick ${u.name}: ${u.desc}.", id)
        return button(say, "upgrade")
    }

    /** Giving a vehicle a way with stops. */
    fun stops(e: Ent, way: List<Pair<Int, Int>>, go: String): Cue {
        val p = plan.units[e.id]?.p.orEmpty()
        val next = if (g.adding && g.selected == e.id) p.size else 0
        if (p.size >= way.size) return if (g.adding) tidy()!! else go(go)
        if (g.selected != e.id) return pick(e)!!
        if (!g.adding) return button("Tap Stops to give it a way with more than one leg.", "stops")
        val (x, y) = way[next]
        return Cue(if (next == 0) "Tap the first stop." else "And the next one.", Spot.Tile(x, y))
    }

    /** How many stops the way of a vehicle has, and whether more are being added. */
    fun way(e: Ent) = plan.units[e.id]?.p.orEmpty().size

    val adding
        get() = g.adding

    /** Aiming a drone's orbital strike. */
    fun strike(e: Ent, target: Ent, say: String, go: String): Cue {
        if (striking(e)) return go(go)
        short(sim.orbitalCost(e))?.let {
            return it
        }
        if (g.aiming && g.selected == e.id)
            return Cue("Tap their Headquarters.", Spot.Tile(target.x, target.y))
        return pick(e) ?: button(say, "special")
    }

    fun striking(e: Ent) = plan.units[e.id]?.strike != null
}

/** Whether the view is turned or zoomed away from how a battle starts. */
internal fun GameScreen.viewMoved() =
    abs(turn(0f, view.rig.ty)) > 0.02f || abs(view.rig.td - HOME_DIST) > 0.6f

internal fun GameScreen.viewNow() = view.rig.let { floatArrayOf(it.tx, it.tz, it.td, it.ty) }

/** Goes on to the next step, for one that the player does not want to practise. */
fun GameScreen.skipStep() {
    val steps = mission?.steps ?: return
    if (steps[step].skip && step < steps.size - 1) {
        step++
        viewAt = viewNow()
        ui("click")
    }
}

/**
 * Moves the view so that what the coach points at comes to a place on the screen that is free ([x]
 * and [y] in parts of its size).
 */
fun GameScreen.showMe(x: Float, y: Float) {
    if (sim.s.over != null) return
    val at = mission?.steps?.getOrNull(step)?.cue?.invoke(Seen(this))?.at
    place(at)?.let { view.bring(it[0], it[1], x * view.vw, y * view.vh) }
}

/** The tile of something on the board. */
private fun GameScreen.place(at: Spot?): IntArray? =
    when (at) {
        is Spot.Tile -> intArrayOf(at.x, at.y)
        is Spot.Unit -> ent(at.id)?.let { intArrayOf(it.x, it.y) }
        else -> null
    }

/** Moves a lesson on if the player has done what it asked, and says what comes next. */
internal fun GameScreen.coach(): LessonHud? {
    val steps = mission?.steps.orEmpty()
    if (steps.isEmpty() || sim.s.over != null || attract || live != null) return null
    view.slack = 12f
    if (viewAt == null) viewAt = viewNow()
    val was = step
    while (step < steps.size - 1 && steps[step].done(Seen(this))) {
        step++
        viewAt = viewNow()
    }
    if (step != was) ui("ready")
    val now = steps[step]
    val cue =
        if (running) Cue(now.watch.ifEmpty { "Watch the turn play out." }) else now.cue(Seen(this))
    // where it is on the screen, in parts of its width and height
    val p =
        when (val at = cue.at) {
            is Spot.Tile -> view.project(wx(Hex.planeX(at.x, at.y)), 0.1f, wx(Hex.planeY(at.y)))
            is Spot.Unit -> view.screen(at.id)
            else -> null
        }
    val x = p?.let { it[0] / view.vw } ?: -1f
    val y = p?.let { it[1] / view.vh } ?: -1f
    return LessonHud(
        now.title,
        cue.say,
        cue.mouse,
        step,
        steps.size,
        now.skip && !running,
        (cue.at as? Spot.Button)?.id ?: "",
        (cue.at as? Spot.Hand)?.move ?: "",
        if (p == null) 0 else cue.at.hashCode(),
        Math.round(x * 2000) / 2000f,
        Math.round(y * 2000) / 2000f,
    )
}
