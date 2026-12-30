// Several players: over the network, on one device, as allies, and battles that are left and picked
// up.
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Battles
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.home
import io.github.lionblaze55.countermand.core.game.hostRoom
import io.github.lionblaze55.countermand.core.game.keepPlaying
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.lookAt
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.resume
import io.github.lionblaze55.countermand.core.game.setUp
import io.github.lionblaze55.countermand.core.game.stopReplay
import io.github.lionblaze55.countermand.core.game.takeOver
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.Sim
import io.github.lionblaze55.countermand.core.sim.UnitOrder
import java.io.File

/** A host and a guest play, the guest leaves, and the battle is saved and picked up again. */
internal fun Bench.rooms() {
    // multiplayer on this machine: this game hosts on the local network, a second player joins from
    // another session, and two turns are played
    game.attract = true
    shot("19-multiplayer", menu = "multi")
    game.hostRoom("lan", "Ann")
    frames(5)
    check(game.hud.net?.state == "online") { "hosting did not come up: ${game.hud.net}" }
    val gid = Net.newId()
    val guest = Session(LanGuest("127.0.0.1", gid), gid, "Ben")
    var gsim: Sim? = null
    var gturns = 0
    guest.onStart = { cfg, _ -> gsim = Sim.create(cfg) }
    guest.turn = { gsim!!.s.turn }
    guest.alive = { true }
    guest.onTurn = { b ->
        val g = gsim!!
        g.begin(b)
        repeat(g.ticks) { g.step() }
        g.end()
        gturns++
        guest.turnEnded(g.s.turn, g.hash())
    }
    fun both(n: Int) =
        repeat(n) {
            guest.pump()
            frames(1)
            Thread.sleep(4)
        }
    both(150)
    check(game.hud.net!!.slots.count { it.kind == "human" } == 2) {
        "the second player did not get a base: ${game.hud.net!!.slots}"
    }
    shot("20-lobby", menu = "multi")
    check(game.hud.net!!.canStart.startsWith("Waiting for Ben")) {
        "the host should have to wait for the other player to be ready: '${game.hud.net!!.canStart}'"
    }
    game.net { it.start() }
    both(10)
    check(game.hud.net!!.phase == "lobby") { "the battle started before everyone was ready" }
    guest.ready(true)
    both(20)
    check(game.hud.net!!.canStart == "") {
        "Ready did not reach the host: '${game.hud.net!!.canStart}'"
    }
    game.net { it.teams("near") }
    both(20)
    check(game.hud.net!!.canStart != "") {
        "changing the teams should ask the players to say Ready again"
    }
    guest.ready(true)
    both(20)
    check(game.hud.net!!.canStart == "") { "the second Ready did not reach the host" }
    shot("20b-lobby-ready", menu = "multi")
    game.net { it.start() }
    both(30)
    check(gsim != null && game.hud.net!!.phase == "play") {
        "the battle did not start on both sides"
    }
    game.attract = false
    // the first turn builds a factory, the second a tank that is sent off at once: both devices
    // have to work that out the same way
    repeat(2) {
        if (it == 0) {
            game.build()
            game.choose("factory")
            val k = game.sim.map.zone.entries.first { z -> z.value == ("hq" to 0) }.key
            tapTile(k % game.sim.w, k / game.sim.w)
        } else {
            val f = game.sim.s.ents.first { e -> e.t == "factory" }
            tapUnit(f.id)
            game.choose("tank")
            frames(1)
            check(game.hud.coming) { "in a multiplayer battle the new tank is not picked" }
            val to =
                Hex.disc(f.x, f.y, 4)
                    .filter { p ->
                        game.sim.inside(p[0], p[1]) &&
                            Hex.dist(p[0], p[1], f.x, f.y) == 4 &&
                            game.sim.tile(p[0], p[1]) == Tile.OPEN
                    }
                    .first { p ->
                        at(p[0], p[1]).let { q -> q[0] in 100f..w - 100f && q[1] in 100f..h - 100f }
                    }
            tapTile(to[0], to[1])
            check(game.hud.hasOrder) { "it took no order" }
        }
        game.execute()
        both(3)
        check(game.hud.phase == "Waiting") {
            "after Execute the host should wait for the other player: ${game.hud.phase}"
        }
        if (it == 0) shot("21-waiting")
        guest.lock(Orders())
        both(20)
        frames((5.2f * 60).toInt())
        both(30)
    }
    check(gturns == 2 && game.sim.s.turn == 3 && game.sim.hash() == gsim!!.hash()) {
        "after two turns the two sides differ: turns $gturns, ${game.sim.s.turn}, ${game.sim.hash()} and ${gsim!!.hash()}"
    }
    check(
        gsim!!
            .s
            .ents
            .first { it.t == "tank" }
            .let { t ->
                gsim!!.s.ents.first { it.t == "factory" }.let { Hex.dist(it.x, it.y, t.x, t.y) }
            } >= 3
    ) {
        "the new tank did not set off in the turn it was built"
    }
    check(game.hud.net!!.note == "") {
        "the host called someone out of step: ${game.hud.net!!.note}"
    }
    // --- saved battles. The guest stops: this player is asked, keeps playing, and a bot takes the
    // guest's place
    val gone = game.sim.s.turn
    guest.close()
    both(20)
    check(game.hud.net!!.left == "pause" && game.hud.net!!.leftBy == "Ben") {
        "nobody asked whether to stop too: ${game.hud.net}"
    }
    shot("22-somebody-left")
    game.keepPlaying()
    frames(2)
    game.execute()
    frames((5.4f * 60).toInt())
    check(game.sim.s.turn == gone + 1 && game.hud.net!!.left == "") {
        "the battle did not go on with a bot: turn ${game.sim.s.turn}"
    }
    // save and exit, then Continue: the board is there at once, exactly as it was; nobody else has
    // it open, so this device opens it and waits for Ben
    val turnWas = game.sim.s.turn
    val hashWas = game.sim.hash()
    game.leaveNet()
    frames(2)
    check(
        game.hud.battles.firstOrNull()?.let {
            it.turn == turnWas && it.with == "Ben" && it.kind == "lan"
        } == true
    ) {
        "the battle is not in the list: ${game.hud.battles}"
    }
    game.attract = true
    shot("22b-saved-battles", menu = "battles")
    shot("22c-main-menu", menu = "")
    shot("22d-multiplayer", menu = "multi")
    // the list is on file: a new start of the game reads it back
    check(
        Battles(File(host.saveDir, "battles")).list().map { it.copy(at = 0) } ==
            game.hud.battles.map { it.copy(at = 0) }
    ) {
        "the saved battles are not what was written down"
    }
    game.resume(game.hud.battles[0].id)
    check(game.sim.s.turn == turnWas && game.sim.hash() == hashWas) {
        "Continue did not bring the battle back"
    }
    game.attract = false
    frames(2)
    check(game.hud.net!!.looking) { "it is not looking for the others: ${game.hud.net}" }
    var n0 = 0
    while (game.hud.net!!.looking && n0++ < 900) {
        frames(1)
        Thread.sleep(2)
    }
    both(5)
    check(game.hud.net!!.host && game.hud.net!!.missing == listOf("Ben")) {
        "nobody had it open, and it was not opened here: ${game.hud.net}"
    }
    shot("22e-waiting-for-ben")
    check(game.sim.hash() == hashWas) { "opening the battle changed it" }
    game.net { it.playOn() }
    frames(2)
    check(game.hud.net!!.missing.isEmpty()) { "still waiting after playing on" }
    game.leaveNet(true)
    frames(2)
    check(game.hud.battles.none { it.kind == "lan" }) { "an abandoned battle is still in the list" }
}

/** Battles against bots and missions are saved, continued, watched again and started over. */
internal fun Bench.saves() {
    game.store(host.saveDir) // the screens do this when they open, but none has been open yet
    game.newMatch("gulch", "easy")
    frames(3)
    // left on the very first turn, with something planned: Continue is there and so is the plan
    check(game.hud.battles.any { it.name == "Copper Gulch" && it.turn == 1 }) {
        "a battle that has just begun is not in the list"
    }
    game.build()
    game.choose("laser")
    frames(60)
    game.sim.map.zone.entries
        .first { z -> z.value == ("hq" to 0) }
        .key
        .let { tapTile(it % game.sim.w, it / game.sim.w) }
    val planned = game.hud.energy
    check(game.hud.canUndo && planned < game.sim.s.players[0].energy) { "nothing was planned" }
    game.leaveNet()
    frames(1)
    game.resume(game.hud.battles.first { it.name == "Copper Gulch" }.id)
    frames(2)
    check(game.hud.energy == planned) { "Continue lost what was planned" }
    game.startOver()
    frames(2)
    check(game.hud.battles.size == 1 && game.hud.energy > planned) {
        "Start over kept the plan, or the old battle: ${game.hud.battles}"
    }
    repeat(3) {
        if (it == 0) {
            game.build()
            game.choose("factory")
            val k = game.sim.map.zone.entries.first { z -> z.value == ("hq" to 0) }.key
            frames(60)
            tapTile(k % game.sim.w, k / game.sim.w)
        } else if (it == 1) {
            tapUnit(game.sim.s.ents.first { e -> e.o == 0 && e.t == "factory" }.id)
            game.choose("tank")
        }
        turn()
    }
    val bots = game.sim.hash()
    // the last turn can be watched again, as often as one likes, and the battle is where it was
    // afterwards
    repeat(2) {
        game.replayTurn()
        frames(60)
        check(game.hud.phase == "Replay" && game.hud.turn == 3) {
            "the replay does not run: ${game.hud.phase}, turn ${game.hud.turn}"
        }
        if (it == 0) {
            shot("22f-replay")
            frames((4.5f * 60).toInt())
        } else game.stopReplay()
        frames(1)
        check(game.hud.planning && game.sim.s.turn == 4 && game.sim.hash() == bots) {
            "watching a turn again changed the battle"
        }
    }
    game.leaveNet()
    game.newMatch("fords", "easy")
    frames(2)
    val b0 = game.hud.battles.first { it.name == "Copper Gulch" }
    check(b0.turn == 4 && b0.with == "a bot") { "$b0" }
    val began = System.nanoTime()
    game.resume(b0.id)
    println("a battle of ${b0.turn} turns opened in ${(System.nanoTime() - began) / 1_000_000} ms")
    check(game.sim.hash() == bots) { "Continue brought back another battle" }
    game.attract = false
    frames(60)
    val own = game.sim.s.ents.filter { it.o == 0 }
    check(own.map { it.t }.toSet() == setOf("hq", "factory", "tank")) {
        "a factory and a tank should have come back: ${own.map { it.t }}"
    }
    for (e in own) {
        game.home()
        game.lookAt(game.sim.posX(e).toFloat(), game.sim.posY(e).toFloat())
        frames(60)
        game.deselect()
        tapUnit(e.id)
        check(game.hud.sel?.mine == true) {
            "after Continue a tap on the ${e.t} at ${e.x},${e.y} picks ${game.hud.sel}"
        }
    }
    game.deselect()
    repeat(2) { turn() }
    check(game.hud.battles.first().turn == 6) {
        "the battle that was gone on with is not saved any further"
    }
    game.startOver()
    frames(2)
    check(
        game.hud.turn == 1 &&
            game.hud.battles.none { it.id == b0.id } &&
            game.hud.map == "Copper Gulch"
    ) {
        "Start over did not start the same battle again"
    }
    // a campaign mission comes back with its set-up and at its step
    game.newMission(Campaign.MISSIONS[0])
    frames(3)
    game.build()
    game.choose("factory")
    val pad0 = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
    tapTile(pad0 % game.sim.w, pad0 / game.sim.w)
    turn()
    frames(2)
    val at0 = game.hud.guideAt
    val m0 = game.sim.hash()
    game.leaveNet()
    game.resume(game.hud.battles[0].id)
    frames(2)
    check(game.sim.hash() == m0 && game.hud.guideAt == at0 && game.hud.mission == "First orders") {
        "the mission came back different: '${game.hud.guideAt}' for '$at0'"
    }
    game.leaveNet(true)
}

/** Two people on one device: each plans unseen, and one turn plays out with both plans. */
internal fun Bench.device() {
    game.setUp("Ann", true)
    game.setUp {
        it.setMap("gulch")
        it.start()
    }
    frames(3)
    check(game.hud.handTo == "Ann") {
        "the device is not handed to the first player: '${game.hud.handTo}'"
    }
    shot("28-hand-over")
    game.takeOver()
    frames(2)
    game.build()
    game.choose("factory")
    val z = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
    tapTile(z % game.sim.w, z / game.sim.w)
    game.execute()
    frames(1)
    check(game.hud.handTo == "Player 2" && game.sim.s.turn == 1 && game.hud.planning) {
        "the second player was not asked"
    }
    game.takeOver()
    frames(2)
    check(!game.hud.canUndo) { "the second player sees the first one's plan" }
    game.execute()
    frames(330)
    check(
        game.sim.s.turn == 2 &&
            game.sim.s.ents.any { it.t == "factory" && it.o == 0 } &&
            game.hud.handTo == "Ann"
    ) {
        "the turn did not run with both plans: turn ${game.sim.s.turn}, ${game.hud.handTo}"
    }
    lose(0)
    game.takeOver()
    game.execute()
    frames(1)
    game.takeOver()
    game.execute()
    frames(330)
    check(game.hud.result == "Player 2 won") { "who won on one device: '${game.hud.result}'" }
    shot("29-one-device-result")
    game.leaveNet()
}

/** Allies see each other's new vehicles and where they are off to. */
internal fun Bench.allies() {
    game.hostRoom("lan", "Ann")
    frames(5)
    val aid = Net.newId()
    val ally = Session(LanGuest("127.0.0.1", aid), aid, "Ben")
    fun pair(n: Int) =
        repeat(n) {
            ally.pump()
            frames(1)
            Thread.sleep(4)
        }
    pair(150)
    game.net {
        it.setMap("keep")
        it.seat(2, "ai", "easy")
        it.seat(3, "ai", "easy")
        repeat(3) { _ ->
            it.team(1)
            it.team(3)
        }
    }
    pair(20)
    ally.ready(true)
    pair(20)
    game.net { it.start() }
    pair(30)
    check(game.hud.net!!.phase == "play" && game.hud.allies) {
        "two players on one side are not allies: ${game.hud.net}"
    }
    game.attract = false
    val base = game.sim.s.ents.first { it.o == 1 && it.t == "hq" }
    val pad1 = game.sim.map.zone.entries.first { it.value == ("hq" to 1) }.key
    val theirs = game.sim.spawn("factory", 1, pad1 % game.sim.w, pad1 / game.sim.w)
    game.sim.occupancy()
    game.sim.refresh()
    val off =
        Hex.disc(theirs.x, theirs.y, 4).first { p ->
            game.sim.inside(p[0], p[1]) &&
                Hex.dist(p[0], p[1], theirs.x, theirs.y) == 4 &&
                game.sim.walk(game.sim.key(p[0], p[1]), false)
        }
    ally.talk(
        "plan",
        Wire.orders(
            Orders(
                units =
                    mapOf(theirs.id to UnitOrder(make = "tank", first = UnitOrder(p = listOf(off))))
            )
        ),
    )
    pair(30)
    game.lookAt(game.sim.posX(base).toFloat(), game.sim.posY(base).toFloat())
    frames(90)
    shot("41-ally-plans")
    ally.close()
    game.leaveNet()
}
