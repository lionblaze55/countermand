/*
 * A walk through the screens the way a player goes through them: one set of screens kept open from start to
 * finish, every button found by the words on it and pressed as a finger presses it, and after every press a
 * check that the screen in front of the player really changed. The pictures elsewhere are each drawn fresh,
 * which cannot show a screen that fails to update; this can, and is here because one did.
 *
 *   ./gradlew :desktop:run --args="walk"
 */
package io.github.lionblaze55.countermand.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.forget
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.lookAt
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.setUp
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.LanHost
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.LocalProbe
import io.github.lionblaze55.countermand.ui.Nav
import java.io.File

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun walk(
    w: Int,
    h: Int,
    density: Float,
    host: Host,
    game: GameScreen,
    key: (Char) -> Unit,
    sentOut: () -> String,
    frames: (Int) -> Unit,
) {
    val probe = java.util.LinkedHashMap<Any, Pair<String, Rect>>()
    val nav = Nav("menu")
    game.leaveNet()
    game.hud.battles.forEach { game.forget(it.id) }
    game.attract = true
    frames(2)
    host.playerName = ""
    // as on a phone: the screens are up a moment before the game is, and whatever is asked of it
    // until then is lost
    var up = false
    val late =
        object : Host by host {
            override fun hud() = if (up) game.hud else null

            override fun game(f: (GameScreen) -> Unit) {
                if (up) f(game)
            }
        }
    game.setOpt(game.opt.copy(mini = false))
    File(host.saveDir, "options.json").writeText("{\"quality\":2,\"mini\":true}")
    game.attract = false
    val scene =
        ImageComposeScene(w, h, Density(density), coroutineContext = MainThread) {
            CompositionLocalProvider(LocalProbe provides probe) { GameUi(late, nav) }
        }
    var t = 0L
    val others = ArrayList<Session>()
    /** Another device in the battle, which works it out for itself the way a real one does. */
    fun player(o: Session): Session {
        var sim: io.github.lionblaze55.countermand.core.sim.Sim? = null
        o.onStart = { cfg, _ -> sim = io.github.lionblaze55.countermand.core.sim.Sim.create(cfg) }
        o.turn = { sim?.s?.turn ?: 1 }
        o.alive = { true }
        o.onTurn = { b ->
            val g = sim!!
            g.begin(b)
            repeat(g.ticks) { g.step() }
            g.end()
            o.turnEnded(g.s.turn, g.hash())
        }
        others += o
        return o
    }
    fun step(n: Int = 4) {
        repeat(n) {
            for (o in others) o.pump()
            frames(1)
            MainThread.runWaiting()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            scene.render(t).close()
            t += 16_000_000
        }
    }
    fun shown(r: Rect) = r.width > 1f && r.height > 1f
    /**
     * The piece of text with these words: the last one put on screen, which is the one on top, or
     * the [nth] from the top of the screen when several are meant.
     */
    fun on(text: String, nth: Int = -1) =
        probe.values
            .filter { it.first == text && shown(it.second) }
            .let {
                if (nth < 0) it.lastOrNull() else it.sortedBy { r -> r.second.top }.getOrNull(nth)
            }
    fun screen() =
        probe.values
            .filter { shown(it.second) }
            .map { it.first }
            .filter { !it.startsWith("[") }
            .distinct()
            .joinToString(" | ")
            .take(700) +
            " (screen '${nav.screen}', page '${nav.panel}', room ${game.hud.net?.phase}, turn ${game.hud.turn}, battles ${game.hud.battles.size})"
    fun sees(text: String, part: Boolean = false) =
        probe.values.any { (if (part) text in it.first else it.first == text) && shown(it.second) }
    fun until(what: String, ok: () -> Boolean) {
        var n = 0
        while (!ok() && n++ < 400) {
            step(1)
            Thread.sleep(5)
        }
        check(ok()) {
            File("desktop/out/walk-stopped.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
            "$what. On screen: ${screen()}"
        }
    }
    fun expect(text: String, what: String, part: Boolean = false) {
        until("$what: '$text' never came on screen") { sees(text, part) }
        // nothing to press is smaller than a fingertip
        probe.values
            .filter { it.first.startsWith("[") && shown(it.second) }
            .minByOrNull { minOf(it.second.width, it.second.height) }
            ?.let { (name, r) ->
                check(minOf(r.width, r.height) >= 43.5f * density) {
                    "a button '$name' is only ${r.width / density} by ${r.height / density} dp. On screen: ${screen()}"
                }
            }
    }
    fun gone(text: String, what: String, part: Boolean = false) =
        until("$what: '$text' stayed on screen") { !sees(text, part) }
    /**
     * Press the button with these words on it. If it is below the fold, scroll to it first, as a
     * player would.
     */
    fun tap(text: String, nth: Int = -1) {
        var r = on(text, nth)
        var n = 0
        while (r == null && n++ < 28) {
            scene.sendPointerEvent(
                PointerEventType.Scroll,
                Offset(w / 2f, h / 2f),
                scrollDelta = Offset(0f, if (n <= 14) 2f else -2f),
            )
            step(2)
            r = on(text, nth)
        }
        // let whatever is moving come to rest first, as a player does: a press on a list that is
        // still sliding only stops it
        var rest = 0
        while (rest++ < 40) {
            val was = r?.second
            step(2)
            r = on(text, nth)
            if (r?.second == was) break
        }
        val at =
            checkNotNull(r) { "there is no '$text' to press. On screen: ${screen()}" }.second.center
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        step(1)
        scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        step(4)
    }
    /** Type on the keyboard, into whatever box is open for it. */
    fun type(keys: String) {
        for (k in keys) {
            key(k)
            step(2)
        }
    }
    /** A tap on the dimmed screen beside a panel, which closes it. */
    fun outside() {
        val at = Offset(5f, h - 6f)
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        step(1)
        scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        step(4)
    }
    /** Scroll down until this text is in view. */
    fun reach(text: String, what: String) {
        var n = 0
        while (!sees(text) && n++ < 14) {
            scene.sendPointerEvent(
                PointerEventType.Scroll,
                Offset(w / 2f, h / 2f),
                scrollDelta = Offset(0f, 2f),
            )
            step(3)
        }
        step(20)
        check(sees(text)) { "$what: '$text' is not there. On screen: ${screen()}" }
    }
    /**
     * Presses a base's letter on the map in the players' list, which is left of the same letter in
     * the list.
     */
    fun tapMap(letter: String) {
        until("there is no base $letter on the map") {
            probe.values.any { it.first == letter && shown(it.second) }
        }
        val at =
            probe.values
                .filter { it.first == letter && shown(it.second) }
                .minBy { it.second.left }
                .second
                .center
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        step(1)
        scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        step(4)
    }
    /**
     * Press the button with these words that is on the same line as [beside]: the Delete of one map
     * in a list of several.
     */
    fun tapBeside(beside: String, text: String) {
        reach(beside, "the line to press a button on")
        var n = 0
        // the line may be half below the fold, with its button not on screen yet
        fun find() =
            on(beside)?.second?.center?.y?.let { line ->
                probe.values
                    .filter {
                        it.first == text &&
                            shown(it.second) &&
                            kotlin.math.abs(it.second.center.y - line) < 24 * density
                    }
                    .minByOrNull { kotlin.math.abs(it.second.center.y - line) }
            }
        while (find() == null && n++ < 14) {
            scene.sendPointerEvent(
                PointerEventType.Scroll,
                Offset(w / 2f, h / 2f),
                scrollDelta = Offset(0f, 2f),
            )
            step(3)
        }
        step(20)
        val at =
            find()?.second?.center
                ?: error("there is no '$text' beside '$beside'. On screen: ${screen()}")
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        step(1)
        scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        step(4)
    }
    /** Hold a finger on a button that has no words, for as long as it takes to be told its name. */
    fun hold(name: String) {
        val at = checkNotNull(on("[$name]")) { "there is no button called '$name'" }.second.center
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        until("holding '$name' does not say what it is") { sees(name) }
        File("desktop/out/37-name.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
        scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        step(4)
    }
    fun tapMenu() {
        nav.paused = true
        step(4)
    }
    fun menu() {
        until("the main menu did not come back") {
            nav.screen == "menu" && nav.panel == "" && sees("Play against bots")
        }
    }

    step(8)
    up = true
    until(
        "the game was not told where its things are kept, or that the main menu is up, because it came up after the screens"
    ) {
        game.opt.mini && game.attract
    }
    game.setOpt(game.opt.copy(mini = false))
    // the first start asks for a name tag; skipping it is allowed, and it is not asked twice
    step(12)
    expect("Your name tag", "the first start did not ask for a name")
    nav.back()
    step(6)
    gone("Your name tag", "the name prompt stayed")
    expect("Multiplayer", "the main menu")
    check(host.playerName == "Player") { "skipping should leave the name as Player" }
    host.playerName = "Ann"

    // --- host on this network: the room must open the moment the button is pressed, with no going
    // out and back in
    tap("Multiplayer")
    expect("On this network", "the multiplayer panel")
    check(probe.values.count { it.first == "Host" && it.second.height > 20f } == 2) {
        "both ways to host should be on screen without scrolling. On screen: ${screen()}"
    }
    tap("Host", 1)
    expect("Your address", "pressing Host for this network did not open the room")
    expect("Others can join now", "the room did not come up")
    expect("Ann (you)", "the host is not in their own room")
    // the host's own buttons change the room in front of them
    check(!sees("Team 1")) { "with two sides there are no teams to make. On screen: ${screen()}" }
    tap("Bot")
    expect("Bot 1", "adding a bot did not show")
    tap("Normal")
    expect("Hard", "making the bot harder did not show")
    tap("Hard")
    expect("Insane", "the hardest bot did not show")
    tap("Insane")
    expect("Easy", "the level does not go round")
    tap("Rules")
    expect("Action each turn", "the room's Rules tab")
    tap("60 s")
    tap("Players")
    expect(
        "60 s to plan",
        "the planning time set by the host did not reach the room's summary",
        part = true,
    )
    tap("Map")
    expect("Copper Gulch", "the room's Map tab")
    tap("Copper Gulch")
    tap("Players")
    expect(
        "Copper Gulch",
        "the map picked by the host did not reach the room's summary",
        part = true,
    )
    // the host takes the other base with a tap on its letter; the bot goes where the host was
    check(game.hud.net!!.slots[0].mine) { "the host should begin at the first base" }
    tapMap("B")
    until("a tap on a bot's base did not move the host there") {
        game.hud.net!!.slots.let { it[1].mine && it[0].kind == "ai" }
    }
    tapMap("A")
    until("the host did not get back") { game.hud.net!!.slots[0].mine }
    // with a bot in the only other base the room is full, and someone who tries to join is told so
    val did = Net.newId()
    val dee = Session(LanGuest("127.0.0.1", did), did, "Dee")
    others += dee
    until("a player was not told the room is full") { dee.phase == "closed" && "full" in dee.note }
    dee.close()
    others.clear()
    tap("Nobody")
    expect(
        "Needs at least two players or bots",
        "an empty base does not stop the battle from starting",
    )
    tap("Player")
    expect("Waiting for a player", "opening a base did not show")
    // Back is asked twice, and the room does not go away behind the screen
    nav.back()
    expect(
        "Press Back again to leave. That closes the room for everyone.",
        "Back in a room does not ask",
    )
    check(game.hud.net != null && nav.panel == "multi") { "Back hid the room" }
    // someone joins from another device: they appear, and their Ready shows, without the host
    // touching anything
    val gid = Net.newId()
    val ben = player(Session(LanGuest("127.0.0.1", gid), gid, "Ben"))
    expect("Ben", "a player who joined did not appear in the host's room")
    expect("Not ready", "the joined player's state did not show")
    until("the guest never got the room") { ben.slots.any { it.id == gid } }
    expect("Waiting for Ben", "the host is not told who is not ready yet", part = true)
    ben.ready(true)
    until("the guest's Ready did not show on the host's screen") {
        probe.values.count { it.first == "Ready" && shown(it.second) } == 1
    }
    gone("Waiting for Ben", "the host was still told to wait", part = true)
    tap("Start battle")
    until("pressing Start battle did not start the battle on the host") {
        nav.screen == "play" && game.hud.net?.phase == "play"
    }
    expect("Execute turn", "the battle's buttons")
    until("the guest's battle did not start") { ben.phase == "play" }
    // Save and exit: the other player is told; then Continue on the main menu goes straight back
    // in, and the battle waits for Ben without anyone being host or guest
    fun pause() {
        tapMenu()
        expect("Resume", "the menu during a battle")
    }
    pause()
    check(!sees("Graphics") && sees("Settings") && sees("How to play") && sees("Abandon")) {
        "the menu should open on its own first page. On screen: ${screen()}"
    }
    tap("Save and exit")
    menu()
    until("the other player was not told that this one stopped for now") {
        ben.notice?.what == "pause" && ben.phase == "closed"
    }
    ben.close()
    others.clear()
    tap("Multiplayer")
    expect("Copper Gulch", "the battle to go back to is not on the multiplayer page")
    // even with that on the screen, both ways to host are in full view: nothing a player needs is
    // cut off at the bottom of a phone
    probe.values
        .filter { it.first == "Host" && shown(it.second) }
        .let {
            check(it.size == 2 && kotlin.math.abs(it[0].second.height - it[1].second.height) < 1f) {
                "with a battle to go back to on screen, the Host buttons are cut off: ${it.map { r -> r.second }}"
            }
        }
    outside()
    menu()
    tap("Continue")
    until("Continue did not go back into the battle") { nav.screen == "play" }
    expect("Looking for the other players", "it does not say that it is looking")
    expect("Waiting for Ben", "it does not say who is missing")
    tap("Keep playing with a bot")
    gone("Waiting for Ben", "playing on did not stop the waiting")
    tap("Execute turn")
    until("the turn did not run with a bot in Ben's place") { game.hud.phase == "Combat" }
    until("the turn did not end") { game.hud.planning }
    // Abandon takes two taps and says what it means
    pause()
    tap("Abandon")
    expect("You give up.", "what Abandon means", part = true)
    tap("Tap again")
    menu()
    check(!sees("Continue")) { "an abandoned battle is still offered" }
    println(
        "walk, hosting on this network, the room's buttons, Save and exit, Continue and Abandon: ok"
    )

    // --- join on this network by address, as a guest: Ready, then the host starts
    val hid = Net.newId()
    val cy = player(Session(LanHost("Cy"), hid, "Cy"))
    until("the other host did not come up") { cy.room.state == "online" }
    tap("Multiplayer")
    expect("On this network", "the multiplayer panel")
    tap("Join", 1)
    expect("Type an address", "the list of battles on this network")
    // by typing the host's address: the room opens, and leaving it goes back to the panel
    tap("Type an address")
    expect("Address", "typing an address")
    type("127,0.0x.1")
    expect("127.0.0.1", "an address is not kept to digits and dots as it is typed")
    tap("Join")
    expect("Connected", "joining by address did not open the room")
    expect("Ann (you)", "the guest is not in the room")
    tap("Leave the room")
    expect("On this network", "leaving the room did not go back to the panel")
    until("the host did not free the base of a player who left") {
        cy.slots.none { it.kind == "human" && it.name == "Ann" }
    }
    // by the search: the list fills in while it is open. Cy's own announcement may or may not
    // travel inside this sandbox, so a second battle that cannot have been
    // listed before is announced straight to this machine, and has to show up; then Cy's row is the
    // one joined
    tap("Join", 1)
    expect("Type an address", "the list of battles on this network")
    check(!sees("Zed")) { "a battle nobody has announced is listed" }
    val shout = java.net.DatagramSocket()
    fun say(name: String, port: Int) {
        val b = "CMND1\t$name\t$port".toByteArray()
        shout.send(
            java.net.DatagramPacket(
                b,
                b.size,
                java.net.InetAddress.getLoopbackAddress(),
                Net.PORT + 1,
            )
        )
    }
    until("battles announced on the network did not appear in the list while it was open") {
        say("Cy", Net.PORT)
        say("Zed", 47999)
        sees("Cy") && sees("Zed")
    }
    shout.close()
    tap("Join", 0)
    expect("Connected", "joining did not open the room")
    expect("Ann (you)", "the guest is not in the room")
    expect("Cy", "the host is not shown in the room")
    // a guest can look at the map and the rules, and not change them
    tap("Rules")
    expect("Orbital strikes", "a guest can't see the rules")
    check(sees("5 s") && !sees("10 s")) {
        "a guest is offered rules to pick. On screen: ${screen()}"
    }
    tap("Map")
    expect("The host picks the map.", "a guest can't see the map")
    tap("Players")
    expect("Ann (you)", "the Players tab did not come back")
    step(6)
    tap("Ready")
    expect("Cancel ready", "pressing Ready did not show")
    until("the host never saw the guest ready") { cy.canStart() == "" }
    cy.start()
    until("the host starting did not take the guest to the battle") {
        nav.screen == "play" && game.hud.net?.phase == "play"
    }
    expect("Execute turn", "the battle's buttons")
    // the host stops: this player is asked, and keeps playing. The battle is opened again here,
    // with a bot in the host's place
    cy.close("end")
    others.clear()
    expect("Cy has given up", "a guest was not told that the host gave up")
    tap("Keep playing")
    until("the battle was not opened again without the host") {
        game.hud.net?.let { it.host && it.phase == "play" && it.missing.isEmpty() } == true
    }
    tap("Execute turn")
    until("the turn did not run without the host") { game.hud.phase == "Combat" }
    until("the turn did not end") { game.hud.planning }
    tap("Skip replay".takeIf { sees(it) } ?: "Execute turn")
    until("the second turn did not run") { game.hud.turn == 3 && game.hud.planning }
    pause()
    tap("Save and exit")
    menu()
    tap("Saved")
    expect("Saved battles", "the list of battles")
    tapBeside("Twin Fords", "Delete")
    tap("Tap again")
    expect("No battle is in progress.", "a deleted battle stayed in the list")
    outside()
    menu()
    println("walk, joining by address and from the list, leaving, Ready and the host starting: ok")

    // --- a room code: the room opens at once (no relay can be reached from here, so it stays at
    // connecting), and leaving goes back to the panel
    tap("Multiplayer")
    expect("Over the internet", "the multiplayer panel")
    tap("Host", 0)
    expect("Room code", "pressing Host for a room code did not open the room")
    outside()
    expect(
        "Leave the room",
        "a tap beside the room closed it, which would drop a player out of a battle by accident",
    )
    nav.back()
    expect("Press Back again", "Back in a room does not ask", part = true)
    nav.back()
    step(6)
    expect("Over the internet", "leaving the room did not go back to the panel")
    // a code is typed with the keyboard; small letters and characters no code has are put right or
    // left out as they are typed, and Join waits for all six
    tap("Join", 0)
    expect("Room code", "typing a code")
    nav.back()
    expect("Over the internet", "Back from typing a code did not go up one page")
    tap("Join", 0)
    expect("Room code", "typing a code")
    type("ab!c")
    expect("ABC", "what is typed is not shown in capitals without the stray character")
    tap("Join")
    check(!sees("Leave the room")) { "Join went ahead with half a code" }
    type("234o")
    expect("ABC234", "the rest of the code")
    tap("Join")
    expect("Leave the room", "joining with a code did not open the room")
    tap("Leave the room")
    expect("Over the internet", "leaving the room did not go back to the panel")
    // the name is changed the same way, and a tap beside the box is the same as Cancel
    tap("Change name")
    expect("Use this name", "changing the name")
    type("\b\b\bBea")
    tap("Use this name")
    expect("Bea", "the new name did not show")
    check(host.playerName == "Bea") { "the new name was not kept" }
    tap("Change name")
    expect("Use this name", "changing the name")
    outside()
    gone("Use this name", "a tap beside the name box did not close it")
    check(host.playerName == "Bea") { "closing the name box changed the name" }
    outside()
    menu()
    println("walk, room codes and typing: ok")

    // --- the rest of the main menu. Every panel closes on a tap beside it
    tap("Play against bots")
    expect("Start battle", "the bots panel")
    outside()
    menu()
    // several people on this device: there is a second player from the start. The board is covered
    // until each says they have the device
    tap("Multiplayer")
    tap("Set up")
    expect("Play on this device", "setting up a battle on one device")
    expect("Bea (you)", "the list of players")
    expect("Player 2", "there is no second player to start with")
    tap("Start battle")
    expect("Bea, your turn to plan", "the first player is not asked to take the device")
    tap("Start planning")
    gone("Bea, your turn to plan", "the cover stayed")
    tap("Execute turn")
    expect("Player 2, your turn to plan", "the device does not go to the second player")
    tap("Start planning")
    tap("Execute turn")
    until("the turn did not run after both had planned") { game.hud.phase == "Combat" }
    tap("1x")
    until("the turn does not play faster") { game.opt.speed == 2f }
    until("the turn did not end") { game.hud.handTo == "Bea" }
    check(sees("Save and exit")) { "there is no way out of a covered board" }
    tap("Start planning")
    pause()
    expect("Stations", "the scores beside the menu")
    tap("Abandon")
    tap("Tap again")
    menu()
    game.setOpt(game.opt.copy(speed = 1f))
    // against bots there is only the one player again, whatever was set up before
    tap("Play against bots")
    tap("Players")
    expect("Bot 1", "a second player was left over from before")
    check(!sees("Player 2")) { "a second player was left over" }
    tap("Nobody")
    expect("Needs at least two players or bots", "nothing says why the battle can't start")
    tap("Bot")
    // the player may start from any base, and does so again with Play again
    tapMap("B")
    tap("Start battle")
    until("Start battle did not start one") { nav.screen == "play" }
    fun side() = game.sim.s.cfg.players.indexOfFirst { it.kind == "human" }
    check(
        side() == 1 && game.sim.s.cfg.players[1].name.startsWith("Bea") && game.hud.stats.isEmpty()
    ) {
        "the player is not at base B: ${game.sim.s.cfg.players.map { it.name }}"
    }
    tap("Build")
    expect("Base", "the build list has no groups")
    check(game.hud.menu.map { it.group }.distinct() == listOf("Base", "Weapons")) {
        "the groups of the build list: ${game.hud.menu.map { it.group }}"
    }
    game.choose("laser")
    step(3)
    val pad =
        game.sim.map.zone.entries
            .first {
                it.value == ("hq" to 1) &&
                    io.github.lionblaze55.countermand.core.sim.Hex.dist(
                        it.key % game.sim.w,
                        it.key / game.sim.w,
                        game.sim.map.starts[1][0],
                        game.sim.map.starts[1][1],
                    ) == 1
            }
            .key
    game.lookAt((pad % game.sim.w).toFloat(), (pad / game.sim.w).toFloat())
    step(20)
    val padAt =
        game.view.project(
            io.github.lionblaze55.countermand.core.sim.Hex.planeX(
                    pad % game.sim.w,
                    pad / game.sim.w,
                )
                .toFloat() * 2.5f + 1.25f,
            0f,
            io.github.lionblaze55.countermand.core.sim.Hex.planeY(pad / game.sim.w).toFloat() *
                2.5f + 1.25f,
        )
    run {
        game.pointerDown(1, padAt[0], padAt[1])
        game.pointerUp(1, padAt[0], padAt[1])
        step(4)
    }
    tap("Execute turn")
    until("the turn did not end") { game.hud.turn == 2 && game.hud.planning }
    check(game.sim.s.ents.any { it.t == "laser" && it.o == 1 }) {
        "the player at base B could not build there"
    }
    pause()
    tap("Start over")
    tap("Tap again")
    until("starting over did not begin again") { game.hud.turn == 1 && game.hud.planning }
    check(side() == 1) { "starting over moved the player to another base" }
    pause()
    tap("Abandon")
    tap("Tap again")
    menu()
    tap("Play against bots")
    tap("Players")
    check(game.hud.setup!!.slots[1].mine) { "the base picked last time was forgotten" }
    tapMap("A")
    outside()
    menu()
    tap("Play against bots")
    expect("Start battle", "the bots panel")
    check(sees("Broken Crown") && sees("Insane")) {
        "every map and every bot level should be in view without scrolling. On screen: ${screen()}"
    }
    tap("Rules")
    expect("Action each turn", "the Rules tab")
    check(sees("Energy a station") && sees("Time to plan") && sees("Siege from turn 26")) {
        "every rule should be in view without scrolling. On screen: ${screen()}"
    }
    tap("Start battle")
    until("Start battle did not start one") { nav.screen == "play" }
    expect("Execute turn", "the battle's buttons")
    tap("Build")
    expect("Vehicle Factory", "the build menu")
    game.closeMenu()
    step(4)
    tap("Execute turn")
    until("Execute turn did not run the turn") { !game.hud.planning }
    until("the turn did not end") { game.hud.planning }
    // the buttons that need something picked first say so
    tap("Upgrade")
    expect(
        "Tap the unit or building to upgrade first",
        "Upgrade with nothing picked does not say why",
    )
    // ordering a vehicle picks it, with a word on what to do next and a way to take it back
    run {
        val z = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
        val f = game.sim.spawn("factory", 0, z % game.sim.w, z / game.sim.w)
        game.sim.occupancy()
        game.sim.refresh()
        step(60)
        val p = game.view.screen(f.id)!!
        game.pointerDown(1, p[0], p[1])
        game.pointerUp(1, p[0], p[1])
        expect("Build a vehicle", "tapping a factory")
        tap("Walker Tank")
        expect("Take back", "the new vehicle's card")
        expect("Appears when the turn starts", "what the card says")
        expect(
            "Tap where the new Walker Tank should go, or an enemy to attack",
            "what to do with it",
        )
        check(!sees("Save as group")) { "a vehicle that is not there yet can't join a group" }
        tap("Take back")
        gone("Take back", "taking it back")
        expect("Vehicle Factory", "taking it back does not go back to the factory")
        game.deselect()
        game.sim.s.ents.remove(f)
        game.sim.refresh()
        step(8)
    }
    // vehicles without orders are offered; the last turn can be watched again and skipped
    game.replayTurn()
    expect("Skip replay", "watching the last turn again")
    tap("Skip replay")
    expect("Execute turn", "skipping the replay")
    // the menu during a battle: a tap beside it goes back to the battle, also from a page behind
    // it; Back goes up one page. The settings take effect at once
    pause()
    outside()
    until("a tap beside the menu did not go back to the battle") { !nav.paused }
    pause()
    tap("How to play")
    expect("The turn", "the help")
    nav.back()
    expect("Resume", "Back did not go up to the menu")
    tap("Settings")
    expect("Graphics", "the display settings")
    outside()
    until("a tap beside the settings did not go back to the battle") {
        !nav.paused && nav.panel == ""
    }
    pause()
    tap("Settings")
    expect("Graphics", "the display settings")
    tap("Low")
    until("choosing Low did not lower the graphics") { game.opt.quality == 0 }
    tap("High")
    until("choosing High did not raise the graphics") { game.opt.quality == 2 }
    tap("Medium")
    tap("Overview map in a corner")
    until("the overview map did not switch on") { game.opt.mini && game.hud.dots.isNotEmpty() }
    tap("Always show health bars")
    until("health bars did not switch on") { game.opt.bars }
    check(sees("Shake the view on explosions") && sees("Vibrate on orders")) {
        "every display setting should be in view without scrolling. On screen: ${screen()}"
    }
    check(File(host.saveDir, "options.json").readText().contains("\"mini\":true")) {
        "the settings were not written down"
    }
    // swapped for the left hand, what acts is on the left and what picks units on the right, and
    // the words still read the usual way
    val right = on("Execute turn")!!.second.center.x
    tap("Swap sides for the left hand")
    until("the sides did not swap") {
        game.opt.left &&
            on("Execute turn")!!.second.center.x < w / 2 &&
            on("Army")!!.second.center.x > w / 2
    }
    outside()
    File("desktop/out/36-left-hand-walk.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
    hold("Menu")
    check(!nav.paused) { "holding the menu button opened the menu as well" }
    gone("Menu", "the name of the button stayed")
    pause()
    tap("Settings")
    tap("Swap sides for the left hand")
    until("the sides did not swap back") {
        !game.opt.left && on("Execute turn")!!.second.center.x == right
    }
    tap("Overview map in a corner")
    tap("Always show health bars")
    tap("Sound")
    expect("Music", "the sound settings")
    nav.back()
    expect("Resume", "Back did not go up to the menu")
    tap("Save and exit")
    menu()
    tap("Continue")
    until("Continue did not bring the battle back") { nav.screen == "play" && game.hud.turn == 2 }
    pause()
    tap("Start over")
    tap("Tap again")
    until("Start over did not start over") { game.hud.turn == 1 && !nav.paused }
    pause()
    tap("Abandon")
    tap("Tap again")
    menu()
    check(!sees("Continue")) { "an abandoned battle is still offered" }
    tap("Campaign")
    expect("First orders", "the campaign list")
    tap("Play")
    until("the first mission did not start") { nav.screen == "play" && game.hud.mission != "" }
    pause()
    tap("Save and exit")
    menu()
    // the editor: a copy of a built-in map, a patch of another land painted on it, saved, sent out
    // as a file, deleted and brought back in from that file
    tap("Map editor")
    expect("Start a new map", "the editor's list")
    tap("Twin Fords")
    until("the editor did not open") { nav.screen == "edit" }
    expect("Twin Fords copy", "the map's name in the editor")
    tap("Desert")
    until("picking a land did not take") { game.hud.edit?.brush == 'd' }
    val e = game.edit!!
    val spot =
        (0 until e.w * e.h).first {
            e.at(it % e.w, it / e.w) == '.' &&
                it % e.w in 4 until e.w - 4 &&
                it / e.w in 3 until e.h - 3
        }
    val at =
        game.view.project(
            io.github.lionblaze55.countermand.core.gfx.wx(
                io.github.lionblaze55.countermand.core.sim.Hex.planeX(spot % e.w, spot / e.w)
            ),
            0f,
            io.github.lionblaze55.countermand.core.gfx.wx(
                io.github.lionblaze55.countermand.core.sim.Hex.planeY(spot / e.w)
            ),
        )
    game.pointerDown(1, at[0], at[1])
    frames(1)
    game.pointerUp(1, at[0], at[1])
    step(4)
    check(e.landAt(spot % e.w, spot / e.w) == 'd') {
        "painting with the Desert land did not change the tile"
    }
    check(game.sim.map.land(spot) == "desert") {
        "the painted land did not reach the map that is drawn"
    }
    tap("Mirror")
    tap("Save")
    expect("Saved.", "saving the map did not say so", part = true)
    nav.backs++
    step(6)
    if (sees("Leave without saving")) tap("Leave without saving")
    menu()
    tap("Map editor")
    expect("Start a new map", "the editor's list")
    reach("Twin Fords copy", "a saved map is not in the editor's list")
    tapBeside("Twin Fords copy", "Export")
    expect("Exported Twin Fords copy.", "exporting did not say so")
    check("\nlands\n" in sentOut() && "d" in sentOut().substringAfter("\nlands\n")) {
        "the exported map lost its painted land"
    }
    tapBeside("Twin Fords copy", "Delete")
    gone("Twin Fords copy", "a deleted map stayed in the list")
    tap("Import")
    expect("Imported Twin Fords copy.", "importing did not say so")
    reach("Twin Fords copy", "an imported map is not in the list")
    check(
        io.github.lionblaze55.countermand.core.data.Data.ownMaps()
            .first { it.name == "Twin Fords copy" }
            .land(spot) == "desert"
    ) {
        "the imported map lost its painted land"
    }
    tapBeside("Twin Fords copy", "Delete")
    gone("Twin Fords copy", "a deleted map stayed in the list")
    outside()
    menu()
    // a map made for two against two, with one side left to a bot: set up in the editor, and the
    // room is set up by it
    tap("Map editor")
    expect("Start a new map", "the editor's list")
    tap("Drydock Nine")
    until("the editor did not open") { nav.screen == "edit" }
    tap("Units")
    expect("Silo", "the list of units to place")
    tap("Sides")
    expect("Side A", "the page of sides")
    expect("Team 4", "the teams of the sides")
    tapBeside("Side C", "Team 3")
    tapBeside("Side C", "Team 4")
    tapBeside("Side D", "Team 4")
    tapBeside("Side D", "Team 1")
    tapBeside("Side D", "Bot")
    until("the sides were not set") {
        game.hud.edit!!.all.map { it.team } == listOf(1, 2, 1, 2) && game.hud.edit!!.all[3].bot
    }
    check(
        game.hud.edit!!.all.let {
            it[0].color != it[1].color && it.map { s -> s.color }.distinct().size == 4
        }
    ) {
        "the sides are not told apart: ${game.hud.edit!!.all}"
    }
    step(30)
    File("desktop/out/67-editor-sides.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
    outside()
    gone("Side A", "the page of sides stayed")
    step(20)
    File("desktop/out/67-editor-letters.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
    tap("Save")
    expect("Saved.", "saving the map did not say so", part = true)
    nav.backs++
    step(6)
    menu()
    val two =
        io.github.lionblaze55.countermand.core.data.Data.ownMaps().first {
            it.name == "Drydock Nine copy"
        }
    check(two.sides.map { it.team } == listOf(0, 1, 0, 1) && two.sides[3].bot) {
        "the saved map lost its sides: ${two.sides}"
    }
    tap("Play against bots")
    expect("Start battle", "the bots panel")
    game.setUp { it.setMap(two.id) }
    tap("Players")
    expect("The map's", "the teams of the map are not offered")
    check(
        game.hud.setup!!.let {
            it.teams == "map" &&
                it.slots.map { s -> s.team } == listOf(0, 1, 0, 1) &&
                it.slots[0].mine
        }
    ) {
        "the room was not set up by the map: ${game.hud.setup}"
    }
    step(20)
    File("desktop/out/68-room-scenario.png").writeBytes(scene.render(t).encodeToData()!!.bytes)
    // the player's colour goes with them to another base
    val mine = game.hud.setup!!.slots[0].color
    tapMap("C")
    until("the player did not move") { game.hud.setup!!.slots[2].mine }
    check(game.hud.setup!!.slots[2].color == mine) { "the colour stayed behind" }
    tap("None")
    until("the teams were not taken apart") { game.hud.setup!!.teams == "each" }
    tap("The map's")
    until("the map's teams did not come back") { game.hud.setup!!.teams == "map" }
    tap("Start battle")
    until("the scenario did not start") { nav.screen == "play" }
    check(
        game.sim.s.cfg.players.map { it.team } == listOf(0, 1, 0, 1) &&
            game.sim.s.cfg.players[2].kind == "human"
    ) {
        "the battle is not the map's two against two: ${game.sim.s.cfg.players.map { "${it.kind} ${it.team}" }}"
    }
    pause()
    tap("Abandon")
    tap("Tap again")
    menu()
    tap("Map editor")
    tapBeside("Drydock Nine copy", "Delete")
    gone("Drydock Nine copy", "a deleted map stayed in the list")
    outside()
    menu()
    tap("Play against bots")
    tap("Players")
    expect("Bot 1", "setting up a battle after its map was deleted")
    outside()
    menu()
    tap("Settings")
    expect("Graphics", "the settings")
    tap("Sound")
    expect("Music", "the sound settings")
    tap("Data")
    expect("Everything on this device", "the saved data page")
    tap("Export")
    expect("Exported Countermand data.", "exporting the data did not say so", part = true)
    check("options.json" in sentOut()) { "the settings are not in the exported data" }
    tap("Import")
    expect("Imported.", "importing the data did not say so", part = true)
    outside()
    menu()
    tap("How to play")
    expect("The turn", "the help")
    outside()
    menu()
    scene.close()
    println("walk through every screen: ok")
}
