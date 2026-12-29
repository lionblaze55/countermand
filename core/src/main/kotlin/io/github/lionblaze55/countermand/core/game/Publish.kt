/*
 * Makes the pictures the screens are shown ([Hud], [NetHud]) from the game as it stands, once a
 * frame. This is the only place that decides which buttons show and what they say.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Part
import io.github.lionblaze55.countermand.core.data.words
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.abs
import kotlin.math.max

private fun GameScreen.roomHud(n: Session) =
    NetHud(
        n.room.kind,
        n.host,
        n.room.state,
        n.room.info,
        n.phase,
        n.map,
        runCatching { Data.map(n.map).name }.getOrDefault(""),
        n.slots.map {
            NetSlot(
                it.kind,
                it.name,
                it.team,
                it.level,
                it.id == n.myId,
                it.ready || it.kind == "ai",
                it.color,
                it.id.startsWith("here"),
                it.id != "" && it.id == n.hostId,
            )
        },
        if (n.host) n.canStart() else "",
        n.note.ifEmpty { if (n.room.state == "failed") n.room.error else "" },
        n.rules,
        (n.goingBack && !n.mismatch) || dropped(n),
        n.missing(),
        if (n.slots.size > 2) n.teamSet else "",
        n.notice?.what ?: "",
        n.notice?.by ?: "",
        n.mismatch,
    )

/** What the card of a power station says about it. */
private fun GameScreen.stationNote(b: Ent): String {
    val who = if (b.o < 0) "Nobody's" else sim.s.cfg.players[b.o].name
    val n = sim.s.nodes.first { it.body === b }
    if (!n.wreck) return who
    val done = (100 * b.hp / sim.stats(b).hp).toInt()
    return "$who. " +
        (if (done == 0) "Rubble" else "$done% rebuilt") +
        if (b.o < 0) ": take it, then vehicles beside it rebuild it"
        else ": vehicles beside it rebuild it, a Repair Droid twice as fast"
}

/** A new pad in the list of what to build, at the price of the cheapest there is. */
private fun GameScreen.padItem(): Item {
    val cost = growth().values.minOfOrNull { it.cost }
    val (a, b, c) = Data.PAD_COSTS
    return Item(
        PAD,
        "New Pad",
        cost ?: a,
        if (cost == null) NO_ROOM
        else
            "One more place to build, from next turn. $a for the first at a base or station, then $b and $c",
        cost != null && cost <= energy(),
        false,
        "Base",
    )
}

/** A scenario's goals and messages, in words. */
private fun GameScreen.storyHud(): StoryHud? {
    val st = sim.story?.takeIf { !attract } ?: return null
    val players = sim.s.cfg.players
    fun who(side: Int) =
        players.firstOrNull { it.seat == side }?.let { if (it === players[me]) "you" else it.name }
            ?: "nobody"
    fun goal(i: Int): GoalHud {
        val g = st.plot.goals[i]
        return GoalHud(
            g.words(sim.map, ::who),
            if (Part.TURNS !in g.kind.parts || g.turns < 2) ""
            else "${minOf(st.progress[i], g.turns)} of ${g.turns}",
            st.done[i],
        )
    }
    val all = st.plot.goals.indices.filter { st.team(st.plot.goals[it]) >= 0 }
    val (ours, theirs) = all.partition { st.team(st.plot.goals[it]) == team }
    val losers = sim.s.players.map { it.team }.distinct() - (sim.s.over ?: team)
    return StoryHud(
        sim.map.name,
        st.plot.brief,
        ours.map(::goal),
        theirs.map { who(st.plot.goals[it].side) to goal(it) },
        if (!unread || running) ""
        else
            st.notes
                .filter { it.turn == sim.s.turn && (it.team < 0 || it.team == team) }
                .joinToString("\n") { it.text },
        opening && handTo == "",
        when {
            sim.s.over == null -> ""
            sim.s.over == team && st.won(team) -> "Every goal is done."
            sim.s.over != team && st.won(sim.s.over!!) -> "The other side reached its goals first."
            sim.s.over != team && st.failed(team) -> "What you had to protect is gone."
            losers.any(st::failed) -> "They lost what they had to protect."
            else -> ""
        },
    )
}

/** The briefing has been read. */
fun GameScreen.briefed() {
    opening = false
}

/** What the scenario said has been read. */
fun GameScreen.readNote() {
    unread = false
}

internal fun GameScreen.publish() {
    val s = sim.s
    val e = ent(selected)
    val planning = !running && s.over == null && !waiting()
    val items: List<Item> =
        if (!planning) emptyList()
        else
            when (menu) {
                "build" ->
                    Data.STRUCTURE_GROUPS.flatMap { (g, l) ->
                        l.filter { it in sim.structures }
                            .map {
                                val t = Data.T.getValue(it)
                                Item(it, t.name, t.cost, t.desc, energy() >= t.cost, false, g)
                            } +
                            if (g == "Base" && sim.s.cfg.rules.grow) listOf(padItem())
                            else emptyList()
                    }
                "vehicles" ->
                    if (e == null) emptyList()
                    else
                        Data.VEHICLE_GROUPS.flatMap { (g, l) ->
                            l.filter { it in sim.vehicles }
                                .map {
                                    val t = Data.T.getValue(it)
                                    val made = plan.units[e.id]?.make
                                    val why =
                                        if (made == it) ""
                                        else
                                            sim.whyNot(
                                                me,
                                                e,
                                                it,
                                                pending(e.id),
                                                heavyOrders() -
                                                    (if (made != null && Data.T.getValue(made).arm)
                                                        1
                                                    else 0),
                                            )
                                    Item(
                                        it,
                                        t.name,
                                        t.cost,
                                        if (made == it) "Ordered. Tap to take it back"
                                        else why.ifEmpty { t.desc },
                                        made == it ||
                                            (why == "" &&
                                                energy() +
                                                    (made?.let { m -> Data.T.getValue(m).cost }
                                                        ?: 0) >= t.cost),
                                        made == it,
                                        g,
                                    )
                                }
                        }
                "upgrades" ->
                    if (e == null) emptyList()
                    else
                        kin().let { all ->
                            sim.upgrades(e.t).map { u ->
                                val own = all.all { u.id in it.up }
                                val pend = all.count { u.id in pending(it.id) }
                                val open =
                                    all.count { locked(it, u) == "" && u.id !in pending(it.id) }
                                val can =
                                    if (pend > 0) pend else minOf(open, energy() / max(1, u.cost))
                                val why =
                                    all.map { locked(it, u) }
                                        .let { l -> if ("" in l) "" else l.first() }
                                Item(
                                    u.id,
                                    u.name,
                                    u.cost * max(1, can),
                                    if (own) "Owned"
                                    else if (pend > 0) "Ordered. Tap to take it back"
                                    else
                                        why.ifEmpty {
                                            u.desc +
                                                (u.ex?.let {
                                                    ". Rules out ${Data.up(e.t, it)!!.name}"
                                                } ?: "") +
                                                if (open > 1 && can < open)
                                                    ". Energy for $can of $open"
                                                else ""
                                        },
                                    !own && (pend > 0 || can > 0),
                                    own || pend > 0,
                                )
                            }
                        }
                else -> emptyList()
            }
    val title =
        when {
            !planning -> ""
            menu == "build" -> "Build a structure"
            menu == "vehicles" -> "Build a vehicle"
            menu == "upgrades" && e != null ->
                kin().size.let {
                    if (it > 1) "Upgrade $it ${type(e).name}s" else "Upgrade ${type(e).name}"
                }
            else -> ""
        }
    val own = e != null && mine(e)
    val spec = if (planning && own) Data.SPECIALS[e!!.t] else null
    val draft = plan.units[selected]
    val specOn = spec != null && (aiming || draft?.special == true || draft?.strike != null)
    group.retainAll { ent(it) != null }
    if (group.size == 1 && selected !in group) group.clear()
    val hint =
        when {
            s.over != null -> ""
            running -> ""
            net != null && net!!.phase == "play" && !s.players[me].alive ->
                "You are out of this battle. You can keep watching, or leave from the menu"
            waiting() ->
                net!!.waiting().let { w ->
                    if (w.isEmpty()) "Orders are in. The turn is about to start"
                    else "Orders are in. Waiting for ${w.joinToString(", ")}"
                }
            net?.note?.isNotEmpty() == true &&
                net?.phase == "play" &&
                selected == 0 &&
                menu == "" &&
                placing == null -> net!!.note
            adding -> "Tap tiles in the order to visit them. Tap Stops again when done"
            placing == PAD ->
                "Tap a marked tile for the new pad. You can build on it from next turn"
            placing != null ->
                Data.T.getValue(placing!!).let { "${it.name}: ${it.desc} Tap a marked pad" }
            firing ->
                if (e != null && lobber(e) != null)
                    "Tap a tile inside the red outline to fire at, or any power station"
                else "Tap the power station to shoot to rubble"
            marking -> "Tap the spot to show your allies"
            boxing -> "Drag a box round the units to pick"
            aiming ->
                "Tap a tile inside the blue outline for the orbital strike. It costs ${sim.orbitalCost(e!!)} and lands late in the turn"
            selected < 0 && e != null && !busy(e) && menu == "" ->
                "Tap where the new ${type(e).name} should go, or an enemy to attack"
            draft?.strike != null -> "Orbital strike set. The drone must survive until it lands"
            draft?.special == true && spec != null -> "${spec.name}: ${spec.desc}"
            else -> ""
        }
    if (s.over != null && !announced) {
        announced = true
        ui(if (s.over == team) "win" else "lose")
    }
    // a guided mission moves on as soon as the player has done what the step asked
    val steps = mission?.steps ?: emptyList()
    if (steps.isNotEmpty() && s.over == null) {
        val seen =
            Seen(sim, me, plan.builds.map { it.first } + plan.units.values.mapNotNull { it.make })
        val was = step
        while (step < steps.size - 1 && steps[step].done(seen)) step++
        if (step != was) ui("ready")
    }
    val guide = if (steps.isNotEmpty() && s.over == null && !running) steps[step].text else ""
    // against bots, a player whose headquarters is gone has lost, even if the bots have not
    // finished with each other
    val result =
        when (s.over) {
            null ->
                if (net == null && !running && here.none { s.players[it].alive })
                    (if (here.size > 1) "The bots won" else "You lost")
                else ""
            -1 -> if (s.players.any { it.alive }) "A draw" else "Nobody is left standing"
            else ->
                if (here.size > 1)
                    s.cfg.players
                        .filterIndexed { i, _ -> s.players[i].team == s.over }
                        .joinToString(" and ") { it.name } + " won"
                else if (s.over == team) "You won" else "You lost"
        }
    fun n(v: Double) = if (v == Math.floor(v)) v.toInt().toString() else "%.1f".format(v)
    val sel =
        e?.let {
            val st = sim.stats(it)
            val w = st.w
            val chips = ArrayList<Pair<String, String>>()
            chips.add(
                "HP" to
                    (Math.ceil(it.hp).toInt().toString() +
                        if (st.shield > 0 || it.sh > 0) " +${Math.ceil(it.sh).toInt()}" else "")
            )
            chips.add("ARM" to n(st.armor))
            if (w != null) {
                chips.add("DMG" to n(w.dmg))
                chips.add("RNG" to w.range.toString())
            } else if (st.heal > 0) chips.add("REPAIR" to n(st.heal))
            if (st.ward > 0) chips.add("SHIELDS" to n(st.ward))
            if (st.make > 0) chips.add("ENERGY" to "+${st.make}")
            if (st.speed > 0) chips.add("SPD" to n(st.speed))
            Sel(
                it.t,
                type(it).name,
                if (mine(it) && it.t != "node")
                    (if (it.id < 0) "Appears when the turn starts"
                    else if (planning && it.t == "silo" && it.cd > 0)
                        "Reloading. Fires again next turn"
                    else if (planning) whySpecial(it) ?: "" else "")
                else if (it.t == "node") stationNote(it) else s.cfg.players[it.o].name,
                (it.hp / st.hp).toFloat().coerceIn(0f, 1f),
                if (st.shield > 0 || it.sh > 0) (it.sh / max(1.0, max(st.shield, it.sh))).toFloat()
                else -1f,
                chips,
                mine(it),
                if (it.o < 0) 0x9DB0C2
                else Data.COLORS[s.cfg.players[it.o].color % Data.COLORS.size],
            )
        }
    hud =
        Hud(
            s.turn,
            if (planning || waiting()) energy() else s.players[me].energy,
            sim.income(me),
            planning,
            if (running) (sim.ticks - done) / Data.TPS.toFloat()
            else sim.ticks / Data.TPS.toFloat(),
            sim.ticks / Data.TPS.toFloat(),
            own,
            own && e!!.t == "factory",
            planning && own && e!!.id > 0 && Data.UP[e.t] != null,
            planning && own && crew().any(this::busy),
            title,
            items,
            told.ifEmpty { hint },
            undo.isNotEmpty(),
            result,
            s.nodes.count { it.owner == me },
            sim.map.name,
            level,
            abs(turn(0f, view.rig.ty)) > 0.02f || abs(view.rig.td - HOME_DIST) > 0.6f,
            if (s.over != null) "Battle over"
            else if (live != null) "Replay"
            else if (running) "Combat" else if (waiting()) "Waiting" else "Planning",
            sel,
            s.players.mapIndexed { i, p ->
                Who(
                    s.cfg.players[i].name,
                    Data.COLORS[s.cfg.players[i].color % Data.COLORS.size],
                    p.alive,
                )
            },
            if (planning) menu else "",
            Data.COLORS[s.cfg.players[me].color % Data.COLORS.size],
            spec?.name ?: "",
            spec != null && e!!.id > 0 && sim.specialReady(e, pending(e.id)),
            specOn,
            if (result != "" || hold)
                s.players.mapIndexed { i, p ->
                    Stat(
                        s.cfg.players[i].name,
                        Data.COLORS[s.cfg.players[i].color % Data.COLORS.size],
                        p.alive,
                        s.nodes.count { it.owner == i },
                        p.built,
                        p.kills,
                        p.lost,
                        p.dmg.toInt(),
                    )
                }
            else emptyList(),
            mission?.name ?: "",
            guide,
            if (guide != "") "${step + 1} of ${mission!!.steps.size}" else "",
            if (planning && e != null && mobile(e)) crew().size else 0,
            if (e != null && mobile(e)) units().count { mobile(it) && it.t == e.t } else 0,
            plan.units[selected]?.p?.size ?: 0,
            adding,
            saved.map { g -> g.count { id -> sim.byId[id]?.let { mobile(it) } == true } },
            net = net?.let(this::roomHud),
            found = scan?.list()?.map { it.address to it.name } ?: emptyList(),
            setup = setup?.let(this::roomHud),
            handTo = handTo,
            canFire = planning && e != null && (lobber(e) != null || razer(e)),
            fireOn = firing || draft?.g != null || razing() != null,
            lobs = e != null && lobber(e) != null,
            idle = if (planning) idlers().size else 0,
            tip = tip,
            box =
                box?.let { b ->
                    listOf(b[0] / view.vw, b[1] / view.vh, b[2] / view.vw, b[3] / view.vh)
                },
            boxing = boxing,
            allies = allies(),
            marking = marking,
            chat = said.map { it.first to it.second },
            canReplay = log.isNotEmpty() && !running,
            battles = battles?.list() ?: emptyList(),
            planLeft = if (timed()) kotlin.math.ceil(planLeft).toInt().coerceAtLeast(0) else -1,
            opt = opt,
            mapId = sim.map.id,
            mini = mini,
            dots =
                if (!mini || attract) emptyList()
                else {
                    val all = net != null && !s.players[me].alive
                    s.ents
                        .filter {
                            all ||
                                it.o == me ||
                                s.players.getOrNull(it.o)?.team == team ||
                                sim.shown(team, it)
                        }
                        .map {
                            Dot.pack(
                                px(it).toDouble(),
                                pz(it).toDouble(),
                                if (it.o < 0) 15 else s.cfg.players[it.o].color % Data.COLORS.size,
                                type(it).cls == "s" || it.t == "hq",
                            )
                        }
                },
            owners =
                if (!mini || attract) emptyList()
                else
                    s.nodes.map {
                        if (it.wreck) -2
                        else if (it.owner < 0) -1
                        else s.cfg.players[it.owner].color % Data.COLORS.size
                    },
            seen =
                if (!mini || attract || (net != null && !s.players[me].alive)) null
                else
                    sim.vis[team]?.let { v ->
                        java.util.BitSet(v.size).also { b ->
                            for (k in v.indices) if (v[k].toInt() != 0) b.set(k)
                        }
                    },
            frame =
                if (!mini || attract) emptyList()
                else
                    listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1).flatMap { (x, y) ->
                        val p = view.ground(x * view.vw.toFloat(), y * view.vh.toFloat())
                        listOf(p[0], p[2]).map { Math.round((it / 2.5f - 0.5f) * 10) / 10f }
                    },
            alert = told != "" && toldBad,
            out = net?.phase == "play" && !s.players[me].alive,
            coming = planning && selected < 0,
            story = storyHud(),
        )
}
