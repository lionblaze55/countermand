package io.github.lionblaze55.countermand.core.sim

import io.github.lionblaze55.countermand.core.data.Clause
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Kind
import io.github.lionblaze55.countermand.core.data.Plot
import io.github.lionblaze55.countermand.core.data.covers

/** Something a scenario says to [team] (-1: to everyone) while they plan turn [turn]. */
class Note(val turn: Int, val team: Int, val text: String)

/**
 * Acts out a scenario's [plot] on a battle: what has happened of it, and how far every goal has
 * got.
 *
 * What it does, it does between turns, so that vehicles it brings in are there to give orders to
 * and messages are read while there is time to. Whether an area was entered is watched for all
 * through the turn. Like the rules it works the same on every device: it looks at nothing but the
 * battle.
 *
 * A goal belongs to the whole team of the side it is written for. A team that has done all of its
 * goals wins; one that loses something it had to protect is out. Destroying every enemy
 * headquarters wins as it always does.
 */
class Story(private val sim: Sim, val plot: Plot) {
    private val s = sim.s
    /** For how many turns a goal has been held, or how many turns were survived. */
    val progress = IntArray(plot.goals.size)
    val done = BooleanArray(plot.goals.size)
    val notes = ArrayList<Note>()
    private val seen = BooleanArray(plot.events.size)
    private val over = BooleanArray(plot.events.size)
    /** What stood on the tiles that the plot is about when the battle began. */
    private val marks = HashMap<Pair<Int, Int>, Ent>()
    private val first = s.nodes.map { it.owner }

    init {
        for (e in s.ents + s.nodes.map { it.body }) marks[e.x to e.y] = e
        happen()
    }

    /** The unit, building or station a clause is about. */
    fun mark(c: Clause): Ent? = marks[c.x to c.y]

    /** Whether that is destroyed. A station is while it is a wreck, however much is rebuilt. */
    private fun gone(c: Clause): Boolean {
        val m = mark(c) ?: return true
        return m.dead || s.nodes.any { it.body === m && it.wreck }
    }

    /** The team a clause is for, or -1 if nobody plays that side. */
    fun team(c: Clause): Int = s.cfg.players.firstOrNull { it.seat == c.side }?.team ?: -1

    private fun drives(e: Ent) = !e.dead && Data.T.getValue(e.t).cls != "s"

    private fun within(c: Clause) = s.ents.filter { drives(it) && c.covers(it.x, it.y) }

    /** What a team still has to destroy, and the areas that it or anyone else still has to hold. */
    fun targets(team: Int): List<Ent> =
        open(Kind.DESTROY).filter { team(it) == team }.mapNotNull(::mark).filter { !it.dead }

    fun areas(): List<Clause> = open(Kind.AREA).filter { alive(team(it)) }

    private fun open(k: Kind) = plot.goals.filterIndexed { i, g -> g.kind == k && !done[i] }

    /** After every step of the action. */
    fun step() {
        for ((i, h) in plot.events.withIndex()) if (h.on.kind == Kind.ENTER && !seen[i])
            seen[i] = within(h.on).any { sim.teamOf(it) == team(h.on) }
    }

    /** When a turn is over and the next one is about to be planned. */
    fun end() {
        happen()
        for ((i, g) in plot.goals.withIndex()) if (!done[i]) judge(i, g)
        if (s.over != null) return
        val won = plot.goals.map { team(it) }.distinct().filter { it >= 0 && alive(it) && won(it) }
        if (won.isNotEmpty()) s.over = won.singleOrNull() ?: -1
    }

    /** Whether a team did everything it had to. */
    fun won(team: Int) =
        plot.goals.indices
            .filter { plot.goals[it].kind != Kind.PROTECT && team(plot.goals[it]) == team }
            .let { l -> l.isNotEmpty() && l.all { done[it] } }

    /** Whether a team lost something it had to protect. */
    fun failed(team: Int) =
        plot.goals.any { it.kind == Kind.PROTECT && team(it) == team && gone(it) }

    private fun alive(team: Int) = s.players.any { it.alive && it.team == team }

    private fun judge(i: Int, g: Clause) {
        val team = team(g)
        if (team < 0 || !alive(team)) return
        fun hold(on: Boolean) {
            progress[i] = if (on) progress[i] + 1 else 0
            done[i] = progress[i] >= g.turns
        }
        when (g.kind) {
            Kind.DESTROY -> done[i] = gone(g)
            Kind.PROTECT -> if (gone(g)) sim.out(team)
            Kind.STATIONS ->
                hold(
                    s.nodes.count {
                        it.owner >= 0 && s.players[it.owner].team == team && !it.wreck
                    } >= g.n
                )
            Kind.AREA ->
                hold(within(g).let { l -> l.isNotEmpty() && l.all { sim.teamOf(it) == team } })
            Kind.SURVIVE -> {
                progress[i] = s.turn - 1
                done[i] = progress[i] >= g.turns
            }
            else -> {}
        }
    }

    /** Does whatever is due before the turn that is about to be planned. */
    private fun happen() {
        for ((i, h) in plot.events.withIndex()) {
            val c = h.on
            val due =
                when (c.kind) {
                    Kind.TURN ->
                        s.turn == c.n ||
                            (c.turns > 0 && s.turn > c.n && (s.turn - c.n) % c.turns == 0)
                    Kind.LOST -> gone(c)
                    Kind.TAKEN ->
                        s.nodes.withIndex().any { (k, n) ->
                            n.owner >= 0 &&
                                n.owner != first[k] &&
                                s.players[n.owner].team == team(c) &&
                                (!c.placed || (n.x == c.x && n.y == c.y))
                        }
                    else -> seen[i]
                }
            if (!due || over[i]) continue
            over[i] = c.kind != Kind.TURN
            for (a in h.acts) if (s.over == null) act(a)
        }
    }

    private fun act(a: Clause) {
        val pid = s.cfg.players.indexOfFirst { it.seat == a.side }
        if (a.kind == Kind.SAY) {
            if (a.side < 0 || pid >= 0)
                notes.add(Note(s.turn, if (a.side < 0) -1 else team(a), a.text))
            return
        }
        if (pid < 0 || !s.players[pid].alive) return
        when (a.kind) {
            Kind.BRING -> repeat(a.n) { bring(pid, a) }
            Kind.GIVE -> s.players[pid].energy += a.n
            Kind.WIN -> s.over = team(a)
            Kind.LOSE -> sim.out(team(a))
            else -> {}
        }
    }

    /** Puts a vehicle on the free tile closest to where it should be. */
    private fun bring(pid: Int, a: Clause) {
        val at =
            Hex.disc(a.x, a.y, 5)
                .filter { sim.free(a.unit, it[0], it[1]) }
                .minWithOrNull(
                    compareBy({ Hex.dist(it[0], it[1], a.x, a.y) }, { sim.key(it[0], it[1]) })
                ) ?: return
        sim.arrive(a.unit, pid, at[0], at[1])
    }
}
