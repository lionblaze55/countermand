/*
 * More than one player: rooms over the internet or the local network (the room itself is
 * net/Session.kt), several players passing one device round, and setting a battle up before it
 * starts, which a battle against bots does the same way. The fields are under "multiplayer" and
 * "one device passed round" in GameScreen.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.net.CodeRoom
import io.github.lionblaze55.countermand.core.net.HereRoom
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.LanHost
import io.github.lionblaze55.countermand.core.net.LanScan
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/** This player's orders are in and the turn has not started: nothing more can be planned. */
internal fun GameScreen.waiting() = net?.let { it.phase == "play" && it.locked } == true

/**
 * Opens a room for others to join: by a code over the internet ("code"), or on the local network
 * ("lan").
 */
fun GameScreen.hostRoom(kind: String, name: String) {
    leaveNet()
    val id = Net.newId()
    attach(
        Session(
            if (kind == "lan") LanHost(name, myId = id) else CodeRoom(Net.makeCode(), true, id),
            id,
            name,
        )
    )
}

/** Joins a room: [where] is its code, or the host's address on the local network. */
fun GameScreen.joinRoom(kind: String, name: String, where: String) {
    leaveNet()
    val id = Net.newId()
    attach(
        Session(
            if (kind == "lan") LanGuest(where, id) else CodeRoom(Net.cleanCode(where), false, id),
            id,
            name,
        )
    )
}

internal fun GameScreen.attach(s: Session) {
    net = s
    netTurns.clear()
    scanLan(false)
    s.onStart = { cfg, seat ->
        me = seat.coerceAtLeast(0)
        mission = null
        netTurns.clear()
        without = emptySet()
        begin(cfg)
        file = Net.newId()
        head = netHead(s)
        battles?.start(file, head!!)
    }
    s.onResume = { cfg, seat, turns ->
        stopReplay()
        val was = file.ifEmpty { Net.newId() }
        netTurns.clear()
        me = seat.coerceAtLeast(0)
        // most of the time the battle on screen is the one everybody else has, and then nothing
        // on it is touched
        if (running || s.redo || battles?.read(was)?.second?.map { it["b"] } != turns) {
            mission = null
            replay(cfg, turns, true)
        }
        file = was
        without = emptySet()
        head = netHead(s)
        if (sim.s.over != null) forget()
        else battles?.start(file, head!!, turns.map { JsonObject(mapOf("b" to it)) })
    }
    s.onTurn = { b -> netTurns.add(b) }
    s.onTalk = { seat, kind, d -> runCatching { listen(seat, kind, d) } }
    s.botOrders = { i -> bot.orders(now(), i, now().s.cfg.players[i].diff ?: "normal", memory[i]) }
    s.alive = { now().s.players.getOrNull(it)?.alive == true }
    s.turn = { now().s.turn }
    s.hash = { now().hash() }
}

/**
 * Leaves the room. A battle stays in the list to go back to; [forGood] takes it off and tells the
 * others so.
 */
fun GameScreen.leaveNet(forGood: Boolean = false) {
    net?.close(if (forGood) "end" else "pause")
    if (forGood) forget() else planned()
    file = ""
    head = null
    net = null
    netTurns.clear()
    scanLan(false)
    me = 0
}

/** Starts or stops listening for hosts on the local network. */
fun GameScreen.scanLan(on: Boolean) {
    if (on && scan == null) scan = LanScan()
    else if (!on) {
        scan?.close()
        scan = null
    }
}

/** Says something to everyone in the battle. */
fun GameScreen.say(text: String) {
    val t = text.trim().take(80)
    if (t == "" || net == null) return
    heard(net!!.name, t)
    net!!.talk("chat", buildJsonObject { put("x", JsonPrimitive(t)) })
}

internal fun GameScreen.heard(who: String, text: String) {
    said.add(Triple(who, text, time + 14f))
    while (said.size > 5) said.removeAt(0)
}

private fun GameScreen.listen(seat: Int, kind: String, d: JsonObject) {
    fun n(k: String) = (d[k] as JsonPrimitive).content
    val who = sim.s.cfg.players.getOrNull(seat)?.name ?: return
    when (kind) {
        "plan" -> allied[seat] = Wire.orders(d)
        "ping" -> {
            pings.add(floatArrayOf(n("x").toFloat(), n("y").toFloat(), 3f))
            tell("$who marked a spot", 3f)
            ui("ready")
        }
        "chat" -> {
            heard(who, n("x").take(80))
            ui("click")
        }
    }
}

/** One player at this device is done: the next one plans, or the turn begins. */
internal fun GameScreen.lockHere(o: Orders) {
    held[me] = o
    val next = here.firstOrNull { it !in held && sim.s.players[it].alive }
    if (next != null) {
        ui("execute")
        hand(next)
    } else {
        val all = withBots(held.toMap())
        held.clear()
        run(all)
    }
}

/**
 * Gives the device to another player: their plan is empty and nothing is seen until they say they
 * have it.
 */
internal fun GameScreen.hand(seat: Int) {
    me = seat
    plan = Plan()
    undo.clear()
    for (i in saved.indices) saved[i] = emptyList()
    deselect()
    portraits.clear()
    planLeft = sim.s.cfg.rules.plan.toFloat()
    if (here.count { sim.s.players[it].alive } > 1) {
        handTo = sim.s.cfg.players[seat].name
        view.fog(ByteArray(sim.w * sim.h), 0f, true)
    }
}

/** The next player has the device. */
fun GameScreen.takeOver() {
    handTo = ""
    view.fog(sim.vis[team], 0f, true)
    home()
}

/**
 * Starts setting one up, as it was left last time. [name] is the player's own. [people]: for
 * several players on this device, rather than one against bots.
 */
fun GameScreen.setUp(name: String, people: Boolean) {
    if (setup?.phase != "lobby") {
        val was = setup
        setup =
            Session(HereRoom(), "me", name).also { n ->
                if (was != null && runCatching { Data.map(was.map) }.isSuccess) {
                    n.setMap(was.map)
                    n.setRules(was.rules)
                    n.plain = was.plain
                    was.slots.forEachIndexed { i, o ->
                        n.slots.getOrNull(i)?.let {
                            it.kind = o.kind
                            it.id = o.id
                            it.name = o.name
                            it.team = o.team
                            it.level = o.level
                            it.color = o.color
                            it.ready = true
                        }
                    }
                }
                n.onStart = { cfg, _ ->
                    leaveNet()
                    mission = null
                    mapId = cfg.map
                    level = cfg.players.firstOrNull { it.kind == "ai" }?.diff ?: level
                    rules = cfg.rules
                    again = cfg
                    begin(cfg)
                    if (draft == null) keep(mapOf("level" to level))
                }
            }
    }
    setup!!.let { n ->
        if (runCatching { Data.map(n.map) }.isFailure)
            n.setMap("fords") // it was one of the player's own maps, and is gone
        n.slots.firstOrNull { it.id == "me" }?.name = name
        // to pass the device round there have to be two people at least; to play against bots,
        // only the one
        val others =
            n.slots.indices.filter { n.slots[it].id != "me" && n.slots[it].kind == "human" }
        if (people && others.isEmpty()) n.seat(n.slots.indexOfFirst { it.id != "me" }, "human")
        else if (!people) for (i in others) n.seat(i, "ai")
    }
}

/** Does something with the battle being set up. */
fun GameScreen.setUp(f: (Session) -> Unit) {
    setup?.let(f)
}
