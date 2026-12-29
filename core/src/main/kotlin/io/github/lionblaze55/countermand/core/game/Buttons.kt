/*
 * What each button of a battle does: lists to build and buy from, picking units, the special
 * orders, and going back. The screens call these and draw the buttons (BattleUi.kt); whether a
 * button shows at all is worked out in Publish.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Upgrade
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.sim.*

/** Opens the list of structures, or of vehicles if a factory is selected. */
fun GameScreen.build() {
    if (running || waiting()) return
    placing = null
    val e = ent(selected)
    menu =
        if (menu == "build" || menu == "vehicles") ""
        else if (e != null && mine(e) && e.t == "factory") "vehicles" else "build"
}

fun GameScreen.upgrades() {
    if (running || waiting()) return
    placing = null
    val e = ent(selected)
    if (e == null || !mine(e) || Data.UP[e.t] == null) {
        menu = ""
        refuse("Tap the unit or building to upgrade first")
        return
    }
    if (e.id < 0) {
        refuse("It can be upgraded once it is built")
        return
    }
    menu = if (menu == "upgrades") "" else "upgrades"
}

fun GameScreen.closeMenu() {
    menu = ""
    placing = null
    aiming = false
    firing = false
    marking = false
    boxing = false
}

fun GameScreen.deselect() {
    closeMenu()
    selected = 0
    group.clear()
    adding = false
}

internal fun GameScreen.select(id: Int) {
    if (id != selected) {
        adding = false
        group.clear()
    }
    selected = id
}

internal fun GameScreen.mobile(e: Ent) = mine(e) && type(e).speed != 0.0

/** Who an order goes to: the selected vehicle, and the rest of its group if it has one. */
internal fun GameScreen.crew(): List<Ent> {
    val e = ent(selected) ?: return emptyList()
    return if (group.size > 1 && e.id in group) group.mapNotNull(this::ent).filter { mobile(it) }
    else listOf(e)
}

/** Picks every vehicle of the selected one's kind. Double-tapping a vehicle does the same. */
fun GameScreen.selectKind() {
    val e = ent(selected) ?: return
    if (!mobile(e)) return
    group = LinkedHashSet(units().filter { mobile(it) && it.t == e.t }.map { it.id })
    adding = false
    ui("select")
}

/** Picks every vehicle that can fight. */
fun GameScreen.selectArmy() {
    val all = units().filter { mobile(it) && type(it).w != null }
    if (all.isEmpty()) {
        refuse("You have no vehicles that can fight yet")
        return
    }
    if (ent(selected)?.let { it in all } != true) selected = all[0].id
    closeMenu()
    group = LinkedHashSet(all.map { it.id })
    adding = false
    ui("select")
}

/** Remembers the vehicles picked now as group 0, 1 or 2. */
fun GameScreen.saveGroup(i: Int) {
    val now = crew().map { it.id }.filter { it > 0 }
    if (i !in saved.indices || now.isEmpty()) {
        ui("deny")
        return
    }
    saved[i] = now
    ui("buy")
}

/** Picks a saved group again, whoever of it is still there. */
fun GameScreen.pickGroup(i: Int) {
    val now =
        saved.getOrNull(i)?.filter { id -> sim.byId[id]?.let { mobile(it) } == true } ?: emptyList()
    if (now.isEmpty()) {
        ui("deny")
        return
    }
    selected = now[0]
    group = LinkedHashSet(now)
    adding = false
    menu = ""
    placing = null
    aiming = false
    ui("select")
}

/** Switches adding stops on or off: while on, each tapped tile is one more stop on the way. */
fun GameScreen.addStop() {
    val e = ent(selected)
    if (running || e == null || !mobile(e)) {
        ui("deny")
        return
    }
    adding = !adding
    ui("click")
}

/** The weapon of a unit that can be told to fire at a tile, whoever is or is not standing there. */
internal fun GameScreen.lobber(e: Ent) =
    if (mine(e)) sim.stats(e).w?.takeIf { it.ind && it.kind != "rocket" } else null

/**
 * Whether a unit can be told to shoot a power station to pieces. A tap on a station sends vehicles
 * to take it, so this has a button of its own.
 */
internal fun GameScreen.razer(e: Ent) =
    mine(e) && sim.s.cfg.rules.raze && sim.stats(e).w?.lo == true

/** The station the selected unit is ordered to shoot at, if it is. */
internal fun GameScreen.razing() =
    plan.units[selected]?.t?.takeIf { it >= Node.FIRST_ID && sim.byId[it]?.o != me }

/**
 * Picks something on the ground for the selected units to fire at, or takes that back: a power
 * station, or for weapons that lob, any tile.
 */
fun GameScreen.fireAtTile() {
    val e = ent(selected)
    if (running || waiting() || e == null || (lobber(e) == null && !razer(e))) {
        ui("deny")
        return
    }
    val d = plan.units[e.id]
    if (d != null && (d.g != null || razing() != null)) {
        change {
            d.g = null
            if (razing() != null) for (q in crew() + e) plan.units[q.id]?.t = null
        }
        ui("click")
        return
    }
    val on = !firing
    closeMenu()
    firing = on
    ui("click")
}

internal fun GameScreen.idlers() =
    units().filter {
        mobile(it) &&
            it.path.isEmpty() &&
            it.tgt == 0 &&
            it.g == null &&
            plan.units[it.id].let { d ->
                d == null ||
                    (d.p == null && d.t == null && d.g == null && !d.special && d.strike == null)
            }
    }

/** Picks the next vehicle that has nothing to do and goes to it. */
fun GameScreen.nextIdle() {
    val l = idlers()
    if (running || l.isEmpty()) {
        refuse("Every vehicle has orders")
        return
    }
    val e = l[(l.indexOfFirst { it.id == selected } + 1) % l.size]
    deselect()
    selected = e.id
    view.look(e.x, e.y)
    ui("select")
}

/** Goes to this player's headquarters. */
fun GameScreen.home() {
    sim.s.ents.firstOrNull { mine(it) && it.t == "hq" }?.let { view.look(it.x, it.y) }
}

/** Switches the box on: the next drag picks every vehicle inside it. */
fun GameScreen.boxSelect() {
    if (running) {
        ui("deny")
        return
    }
    val on = !boxing
    closeMenu()
    boxing = on
    ui("click")
}

/** Switches marking on: the next tap shows a spot to the players on this side. */
fun GameScreen.mark() {
    val on = !marking
    closeMenu()
    marking = on
    ui("click")
}

/**
 * Turns play out at normal speed, twice as fast or half as fast. In a multiplayer battle not
 * slower, so that nobody is waited for.
 */
fun GameScreen.nextSpeed() {
    setOpt(
        opt.copy(
            speed =
                when {
                    opt.speed == 1f -> 2f
                    opt.speed == 2f && net == null -> 0.5f
                    else -> 1f
                }
        )
    )
    ui("click")
}

/** Takes back orders that were already given, to plan on, as long as the turn has not begun. */
fun GameScreen.changeOrders() {
    if (waiting() && !running) {
        net?.unlock()
        ui("click")
    }
}

/**
 * The selected unit's special ability, for this turn. Most are simply switched on (press again to
 * take it back). The drone's orbital strike needs a tile: pressing this starts aiming, and the next
 * tap on a tile in reach sets it.
 */
fun GameScreen.special() {
    if (running || waiting()) return
    val e = ent(selected)
    val sp = e?.let { Data.SPECIALS[it.t] }
    if (e == null || sp == null || !mine(e)) {
        refuse("Tap a vehicle with a special ability first")
        return
    }
    whySpecial(e)?.let {
        refuse(it)
        return
    }
    menu = ""
    placing = null
    val d = plan.units[e.id]
    if (sp.aim) {
        if (d?.strike != null) {
            change { d.strike = null }
            aiming = false
            ui("click")
        } else if (energy() < sim.orbitalCost(e)) refuse(short(sim.orbitalCost(e)))
        else {
            aiming = !aiming
            ui("click")
        }
    } else {
        change {
            val q = plan.units.getOrPut(e.id) { Draft() }
            q.special = !q.special
        }
        ui("click")
    }
}

/** Why a unit's special ability can't be used now, or null if it can. */
internal fun GameScreen.whySpecial(e: Ent): String? {
    val sp = Data.SPECIALS[e.t] ?: return null
    return when {
        e.id < 0 -> "It can use ${sp.name} once it is built"
        sp.id == "orbital" && !sim.s.cfg.rules.orbital -> "${sp.name} is off in this battle"
        e.sc > 0 -> "${sp.name} is ready in ${e.sc} ${if (e.sc == 1) "turn" else "turns"}"
        sp.need != null && sp.need !in e.up && sp.need !in pending(e.id) ->
            Data.up(e.t, sp.need)!!.name.let { n ->
                if (n == sp.name) "$n is an upgrade it doesn't have yet"
                else "${sp.name} needs the $n upgrade"
            }
        else -> null
    }
}

internal fun GameScreen.short(cost: Int) =
    "Not enough energy: it costs $cost and you have ${energy()}"

/** Has a unit anything to do, whether told so now or on an earlier turn? */
internal fun GameScreen.busy(e: Ent): Boolean {
    val d = plan.units[e.id]
    val anew = d != null && (d.p != null || d.t != null || d.g != null)
    return d?.p?.isNotEmpty() == true ||
        d?.t != null ||
        d?.g != null ||
        d?.special == true ||
        d?.strike != null ||
        (!anew && (e.path.isNotEmpty() || e.tgt != 0 || e.g != null))
}

/**
 * The picked units stop where they are and forget what they were told, on this turn or an earlier
 * one. For a factory: its new vehicles stay beside it.
 */
fun GameScreen.stop() {
    val who = crew().filter { mine(it) && busy(it) }
    if (running || waiting() || who.isEmpty()) return
    change {
        for (e in who) plan.units
            .getOrPut(e.id) { Draft() }
            .let {
                it.p = emptyList()
                it.t = null
                it.g = null
                it.special = false
                it.strike = null
            }
    }
    adding = false
    ui("click")
}

/** The back button: puts away whatever is open. False if there was nothing to put away. */
fun GameScreen.back(): Boolean {
    if (placing != null || aiming || firing || marking || boxing || menu != "") {
        closeMenu()
        return true
    }
    if (selected != 0) {
        deselect()
        return true
    }
    return false
}

/** A line of the open menu was picked. */
fun GameScreen.choose(id: String) {
    if (running || waiting()) return
    val why = whyNot(id)
    if (why != "") refuse(why)
    else {
        picked(id)
        ui("buy")
    }
}

/** The units an upgrade is for: the selected one, or all of its kind that are picked with it. */
internal fun GameScreen.kin(): List<Ent> {
    val e = ent(selected) ?: return emptyList()
    return crew().filter { it.t == e.t && it.id > 0 }
}

/** Why one unit can't have an upgrade, energy aside, or "". */
internal fun GameScreen.locked(e: Ent, u: Upgrade): String {
    val have = e.up + pending(e.id)
    fun name(id: String) = Data.up(e.t, id)!!.name
    val other =
        Data.UP.getValue(e.t).firstOrNull { it.id in have && (it.ex == u.id || u.ex == it.id) }
    return if (u.id in e.up) "It has this already"
    else if (other != null) "Not together with ${other.name}"
    else if (u.req != null && u.req !in have) "Needs ${name(u.req)} first" else ""
}

/** Why a line of the open menu can't be had right now, or "" if it can (or can be taken back). */
internal fun GameScreen.whyNot(id: String): String {
    val e = ent(selected)
    return when (menu) {
        "build" -> {
            val cost =
                if (id == PAD) growth().values.minOfOrNull { it.cost } ?: return NO_ROOM
                else Data.T.getValue(id).cost
            if (energy() < cost) short(cost) else ""
        }
        "vehicles" -> {
            val made = plan.units[selected]?.make
            val was = made?.let { Data.T.getValue(it) }
            val t = Data.T.getValue(id)
            if (made == id) ""
            else
                sim.whyNot(
                        me,
                        e,
                        id,
                        pending(selected),
                        heavyOrders() - (if (was?.arm == true) 1 else 0),
                    )
                    .ifEmpty { if (energy() + (was?.cost ?: 0) < t.cost) short(t.cost) else "" }
        }
        "upgrades" -> {
            val u = e?.let { sim.upgrade(it.t, id) } ?: return ""
            if (id in pending(e.id)) ""
            else
                kin()
                    .map { locked(it, u) }
                    .let { l ->
                        if ("" in l) (if (energy() < u.cost) short(u.cost) else "") else l.first()
                    }
        }
        else -> ""
    }
}

internal fun GameScreen.picked(id: String) {
    val e = ent(selected)
    when (menu) {
        "build" -> {
            placing = id
            menu = ""
        }
        "vehicles" ->
            if (e != null)
                change {
                    val d = plan.units.getOrPut(e.id) { Draft() }
                    if (d.make == id) d.make = null
                    else {
                        d.make = id
                        plan.units.remove(-e.id)
                        menu = ""
                        adding = false
                        group.clear()
                        selected = -e.id
                    }
                } // the new vehicle is picked, ready to be sent somewhere
        "upgrades" ->
            if (e != null)
                change {
                    val u = sim.upgrade(e.t, id)!!
                    if (id in pending(e.id)) {
                        // taken back, and with it whatever was ordered on the strength of it
                        val gone = arrayListOf(id)
                        for (o in Data.UP.getValue(e.t)) if (o.req in gone) gone.add(o.id)
                        for (q in kin()) {
                            plan.ups.removeAll { it.first == q.id && it.second in gone }
                            plan.units[q.id]?.let { d ->
                                if (d.make?.let { Data.VEHICLE_NEEDS[it] } in gone) d.make = null
                                if (Data.SPECIALS[q.t]?.need in gone) {
                                    d.special = false
                                    d.strike = null
                                }
                            }
                        }
                    } else
                        for (q in kin()) if (locked(q, u) == "" && energy() >= u.cost)
                            plan.ups.add(q.id to id)
                }
    }
}
