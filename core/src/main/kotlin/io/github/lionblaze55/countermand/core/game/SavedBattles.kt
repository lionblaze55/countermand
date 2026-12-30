/*
 * Battles that can be gone back to. Every battle is on file from its beginning (Battles.kt keeps
 * the files): this is what writes them, puts one back on screen, finds the other players of a
 * multiplayer battle again, and shows the last turn a second time. The fields are under "battles
 * in progress" in GameScreen.kt.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.net.CodeRoom
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.LanHost
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal fun GameScreen.head(
    kind: String,
    about: JsonObject,
    more: Map<String, String> = emptyMap(),
) =
    JsonObject(
        (mapOf("v" to "${Net.RULES}", "kind" to kind, "me" to "$me") + more).mapValues {
            JsonPrimitive(it.value)
        } + about
    )

internal fun GameScreen.netHead(n: Session) =
    head(n.room.kind, n.about(), mapOf("info" to n.room.info, "id" to n.myId, "name" to n.name))

internal fun GameScreen.line(bundle: Map<Int, Orders>) = buildJsonObject {
    put("b", Wire.bundle(bundle))
    if (step > 0) put("s", JsonPrimitive(step))
}

/** The battle on screen is over or given up: there is nothing to go back to. */
fun GameScreen.forget() {
    battles?.drop(file)
    file = ""
    head = null
}

/** Takes one battle off the list. */
fun GameScreen.forget(id: String) {
    if (id == file) forget() else battles?.drop(id)
}

/**
 * The player leaves: to the main menu, to another app, or for good. What could be lost with that is
 * written down: the orders planned for the coming turn, and unsaved work in an editor. Whoever runs
 * the game calls this when it closes or goes to the background.
 */
fun GameScreen.away() {
    unsaved?.keep(edit ?: draft ?: return planned())
}

/**
 * Keeps the plan for the coming turn. Not where people pass the device round: a plan is its maker's
 * own.
 */
internal fun GameScreen.planned() {
    if (net != null || file == "" || here.size > 1 || (running && live == null)) return
    val o = Wire.orders(orders())
    battles?.plan(file, o.takeIf { it.isNotEmpty() })
}

/**
 * Goes back to a battle from the list. It is on screen at once, as it was. In multiplayer the
 * others are then looked for: see [look].
 */
fun GameScreen.resume(id: String) {
    val (h, lines) = battles?.read(id) ?: return
    fun s(k: String) = (h[k] as? JsonPrimitive)?.content ?: ""
    leaveNet()
    val net = s("kind") != "bots"
    mission = Campaign.MISSIONS.firstOrNull { it.id == s("mission") }
    val cfg = Wire.cfg(h["cfg"] as JsonObject, battles!!.list().first { it.id == id }.mapId)
    me = s("me").toInt()
    if (!net && mission == null) {
        mapId = cfg.map
        level = s("level")
        rules = cfg.rules
        again = cfg
    }
    replay(cfg, lines.map { it["b"] as JsonObject }, net)
    step = (lines.lastOrNull()?.get("s") as? JsonPrimitive)?.content?.toInt() ?: 0
    file = id
    head = h
    if (sim.s.over != null) forget()
    else if (net) look() else battles?.plan(id)?.let { o -> runCatching { planAs(Wire.orders(o)) } }
}

/**
 * Looks for the others of the multiplayer battle on screen. Every device has all of it, so whoever
 * comes first opens it and the rest find them: this device asks around for a few seconds as a
 * guest, and if nobody has the battle open it opens it itself. The players' seats decide who waits
 * longest, so that two don't both open it.
 */
internal fun GameScreen.look(gone: Set<Int> = emptySet()) {
    val (h, lines) = battles?.read(file) ?: return
    fun s(k: String) = (h[k] as JsonPrimitive).content
    looked = 0f
    without = gone
    lost = false
    val seat = me
    net?.drop()
    val my = s("id")
    val room =
        if (s("kind") == "lan") LanGuest(s("info"), my, seats(h).filter { it != my }.toSet())
        else CodeRoom(s("info"), false, my)
    attach(
        Session(
            room,
            my,
            s("name"),
            Session.Back(Wire.cfg(h["cfg"] as JsonObject).seed, lines.map { it["b"] as JsonObject }),
        )
    )
    me = seat
}

/** Opens the battle on screen for the others to come back to. */
internal fun GameScreen.open() {
    val (h, lines) = battles?.read(file) ?: return
    fun s(k: String) = (h[k] as JsonPrimitive).content
    net?.drop()
    val my = s("id")
    val lan = s("kind") == "lan"
    attach(
        Session(
            if (lan) LanHost(s("name"), myId = my) else CodeRoom(s("info"), true, my),
            my,
            s("name"),
        )
    )
    if (lan) scanLan(true)
    net!!.restore(h, lines.map { it["b"] as JsonObject }, without)
}

internal fun GameScreen.seats(h: JsonObject) =
    (h["ids"] as JsonArray).map { (it as JsonPrimitive).content }.filter { it != "" }

/**
 * Every frame: finds the others again, on the way back to a battle and when a connection was lost.
 */
internal fun GameScreen.search(dt: Float) {
    val n = net ?: return
    val h = head ?: return
    if (running || file == "" || sim.s.over != null) return
    if (lost || dropped(n)) {
        look(without)
        return
    }
    val ids = seats(h)
    if (n.goingBack && !n.mismatch) {
        if (n.room.state == "online" || n.room.kind == "lan") looked += dt
        // with nobody else left who could have it open there is nothing to wait for
        val could =
            ids.filter {
                it !in
                    without.map { i ->
                        (h["ids"] as JsonArray).getOrNull(i)?.let { j ->
                            (j as JsonPrimitive).content
                        }
                    }
            }
        if (n.phase == "closed" || could.size < 2 || looked > 3.5f + could.indexOf(n.myId) * 2f)
            open()
    }
    // two opened it at the same moment: the one with the later seat goes to the other
    else if (n.host && n.missing().isNotEmpty()) {
        val others = n.room.rivals() + (scan?.list()?.map { it.id } ?: emptyList())
        if (others.any { it != n.myId && it in ids && ids.indexOf(it) < ids.indexOf(n.myId) })
            look(without)
    } else if (scan != null) scanLan(false)
}

/**
 * The one who had the battle open is gone without a word: their connection failed, or their game
 * was closed.
 */
internal fun GameScreen.dropped(n: Session) =
    n.phase == "closed" && n.ids.isNotEmpty() && n.notice == null

/**
 * Somebody left, and this player keeps playing. If it was the one who had the battle open, it is
 * opened again without them.
 */
fun GameScreen.keepPlaying() {
    val n = net ?: return
    val seat = n.notice?.seat ?: return
    val open = n.phase == "play"
    n.keep()
    if (!open) {
        without = setOf(seat)
        lost = true
    }
}

/** A battle from its start with these turns played, none of it drawn. */
internal fun GameScreen.work(cfg: Cfg, turns: List<Map<Int, Orders>>): Sim {
    val g = Sim.create(cfg)
    mission?.setup?.invoke(g)
    g.refresh()
    for (b in turns) {
        if (g.s.over != null) break
        g.begin(b)
        var k = 0
        while (k++ < g.ticks && g.s.over == null) g.step()
        if (g.s.over == null) g.end()
    }
    g.ev = ArrayList()
    return g
}

internal fun GameScreen.replay(cfg: Cfg, turns: List<JsonObject>, room: Boolean) {
    begin(cfg, room)
    log.addAll(turns.map(Wire::bundle))
    sim = work(cfg, log)
    ways.clear()
    view.fog(sim.vis[team], 0f, true)
    firstHere()
}

/** Shows the last turn again. The battle itself does not move, and a plan already made is kept. */
fun GameScreen.replayTurn() {
    if (running || log.isEmpty() || attract || edit != null) {
        ui("deny")
        return
    }
    val g = work(sim.s.cfg, log.dropLast(1))
    live = sim
    sim = g
    sim.begin(log.last())
    show()
}

fun GameScreen.stopReplay() {
    sim = live ?: return
    live = null
    running = false
    acc = 0f
    before.clear()
}
