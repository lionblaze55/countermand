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
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.LanHost
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.LocalProbe
import io.github.lionblaze55.countermand.ui.Nav
import java.io.File

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun walk(w: Int, h: Int, density: Float, host: Host, game: GameScreen, frames: (Int) -> Unit) {
    val probe = java.util.LinkedHashMap<Any, Pair<String, Rect>>(); val nav = Nav("menu")
    game.leaveNet(); game.forgetRoom(); game.attract = true; frames(2); host.playerName = ""
    val scene = ImageComposeScene(w, h, Density(density), coroutineContext = OnThisThread) { CompositionLocalProvider(LocalProbe provides probe) { GameUi(host, nav) } }
    var t = 0L; val others = ArrayList<Session>()
    /** Another device in the battle, which works it out for itself the way a real one does. */
    fun player(o: Session): Session { var sim: io.github.lionblaze55.countermand.core.sim.Sim? = null
        o.onStart = { cfg, _ -> sim = io.github.lionblaze55.countermand.core.sim.Sim.create(cfg) }; o.turn = { sim?.s?.turn ?: 1 }; o.alive = { true }
        o.onTurn = { b -> val g = sim!!; g.begin(b); repeat(g.ticks) { g.step() }; g.end(); o.turnEnded(g.s.turn, g.hash()) }; others += o; return o }
    fun step(n: Int = 4) { repeat(n) { for (o in others) o.pump(); frames(1); OnThisThread.runWaiting(); scene.render(t).close(); t += 16_000_000 } }
    fun shown(r: Rect) = r.width > 1f && r.height > 1f
    /** The piece of text with these words: the last one put on screen, which is the one on top, or the [nth] from the top of the screen when several are meant. */
    fun on(text: String, nth: Int = -1) = probe.values.filter { it.first == text && shown(it.second) }.let { if (nth < 0) it.lastOrNull() else it.sortedBy { r -> r.second.top }.getOrNull(nth) }
    fun screen() = probe.values.filter { shown(it.second) }.map { it.first }.distinct().joinToString(" | ").take(700)
    fun sees(text: String, part: Boolean = false) = probe.values.any { (if (part) text in it.first else it.first == text) && shown(it.second) }
    fun until(what: String, ok: () -> Boolean) { var n = 0; while (!ok() && n++ < 400) { step(1); Thread.sleep(5) }; check(ok()) { "$what. On screen: ${screen()}" } }
    fun expect(text: String, what: String, part: Boolean = false) = until("$what: '$text' never came on screen") { sees(text, part) }
    fun gone(text: String, what: String, part: Boolean = false) = until("$what: '$text' stayed on screen") { !sees(text, part) }
    /** Press the button with these words on it. If it is below the fold, scroll to it first, as a player would. */
    fun tap(text: String, nth: Int = -1) { var r = on(text, nth); var n = 0
        while (r == null && n++ < 28) { scene.sendPointerEvent(PointerEventType.Scroll, Offset(w / 2f, h / 2f), scrollDelta = Offset(0f, if (n <= 14) 2f else -2f)); step(2); r = on(text, nth) }
        if (n > 0) { step(20); r = on(text, nth) }   // let the list come to rest: a press on a list that is still moving only stops it
        val at = checkNotNull(r) { "there is no '$text' to press. On screen: ${screen()}" }.second.center
        scene.sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch); step(1); scene.sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch); step(4) }
    fun type(keys: String) { for (k in keys) tap(k.toString()) }
    /** Scroll down until this text is in view. */
    fun reach(text: String, what: String) { var n = 0; while (!sees(text) && n++ < 14) { scene.sendPointerEvent(PointerEventType.Scroll, Offset(w / 2f, h / 2f), scrollDelta = Offset(0f, 2f)); step(3) }; step(20); check(sees(text)) { "$what: '$text' is not there. On screen: ${screen()}" } }
    fun menu() { until("the main menu did not come back") { nav.screen == "menu" && nav.panel == "" && sees("Play against bots") } }

    // the first start asks for a name tag; skipping it is allowed, and it is not asked twice
    step(12); expect("Your name tag", "the first start did not ask for a name"); tap("Skip"); gone("Your name tag", "the name prompt stayed"); expect("Multiplayer", "the main menu"); check(host.playerName == "Player") { "skipping should leave the name as Player" }
    host.playerName = "Ann"

    // --- host on this network: the room must open the moment the button is pressed, with no going out and back in
    tap("Multiplayer"); expect("On this network", "the multiplayer panel")
    check(probe.values.count { it.first == "Host" && it.second.height > 20f } == 2) { "both ways to host should be on screen without scrolling. On screen: ${screen()}" }
    tap("Host", 1); expect("Your address", "pressing Host for this network did not open the room"); expect("Others can join now", "the room did not come up")
    expect("Ann (you)", "the host is not in their own room")
    // the host's own buttons change the room in front of them
    tap("Add a bot"); expect("Bot, easy", "adding a bot did not show", part = false)
    tap("Harder"); expect("Bot, normal", "making the bot harder did not show")
    tap("Team 2"); until("changing the bot's team did not show") { probe.values.count { it.first == "Team 1" && shown(it.second) } == 2 }
    tap("Team 1"); tap("Rules"); expect("Action each turn", "the room's Rules tab"); tap("60 s"); tap("Players"); expect("60 s to plan", "the planning time set by the host did not reach the room's summary", part = true)
    tap("Map"); expect("Copper Gulch", "the room's Map tab"); tap("Copper Gulch"); tap("Players"); expect("Copper Gulch", "the map picked by the host did not reach the room's summary", part = true)
    // with a bot in the only other base the room is full, and someone who tries to join is told so
    val did = Net.newId(); val dee = Session(LanGuest("127.0.0.1", did), did, "Dee"); others += dee
    until("a player was not told the room is full") { dee.phase == "closed" && "full" in dee.note }; dee.close(); others.clear()
    // the button on a base goes all the way round: a bot of each level, closed, and open again
    tap("Harder"); expect("Bot, hard", "the hardest bot did not show"); tap("Close"); expect("Closed", "closing a base did not show"); tap("Open"); expect("Open for a player", "opening a base did not show")
    // someone joins from another device: they appear, and their Ready shows, without the host touching anything
    val gid = Net.newId(); val ben = player(Session(LanGuest("127.0.0.1", gid), gid, "Ben"))
    expect("Ben", "a player who joined did not appear in the host's room"); expect("Not ready", "the joined player's state did not show")
    until("the guest never got the room") { ben.slots.any { it.id == gid } }; expect("Waiting for Ben", "the host is not told who is not ready yet", part = true)
    ben.ready(true); until("the guest's Ready did not show on the host's screen") { probe.values.count { it.first == "Ready" && shown(it.second) } == 2 }; gone("Waiting for Ben", "the host was still told to wait", part = true)
    tap("Play"); until("pressing Play did not start the battle on the host") { nav.screen == "play" && game.hud.net?.phase == "play" }; expect("Execute turn", "the battle's buttons")
    until("the guest's battle did not start") { ben.phase == "play" }
    // closed by mistake: the battle is offered again under Multiplayer, Disconnect takes the offer away at once, and Rejoin goes back in
    val kept = File(host.saveDir, "last-room.json"); until("the battle under way was not written down") { kept.exists() }; val copy = kept.readText()
    // resign from the menu takes two presses, and then the host's orders are in
    nav.paused = true; expect("Resign", "the menu during a battle"); tap("Resign"); expect("Tap again to resign", "the first press on Resign"); tap("Tap again to resign")
    until("resigning did nothing") { game.hud.phase != "Planning" || game.hud.result != "" }
    game.leaveNet(); nav.paused = false; nav.screen = "menu"; nav.panel = ""; ben.close(); others.clear(); menu()
    kept.writeText(copy); game.netStore(kept); step(4)
    tap("Multiplayer"); expect("Your last battle may still be going", "the battle that was closed is not offered")
    // even with that offer on the screen, both ways to host are in full view: nothing a player needs is cut off at the bottom of a phone
    probe.values.filter { it.first == "Host" && shown(it.second) }.let { check(it.size == 2 && kotlin.math.abs(it[0].second.height - it[1].second.height) < 1f) { "with a battle to rejoin on screen, the Host buttons are cut off: ${it.map { r -> r.second }}" } }
    tap("Disconnect"); gone("Your last battle may still be going", "Disconnect did not take the offer away")
    kept.writeText(copy); game.netStore(kept); expect("Your last battle may still be going", "the offer did not come back"); tap("Rejoin")
    until("Rejoin did not go back into the battle") { nav.screen == "play" && game.hud.net?.phase == "play" }; expect("Execute turn", "the battle's buttons after rejoining")
    game.leaveNet(); nav.screen = "menu"; nav.panel = ""; menu()
    println("walk, hosting on this network, the room's buttons, Resign, Disconnect and Rejoin: ok")

    // --- join on this network by address, as a guest: Ready, then the host starts
    val hid = Net.newId(); val cy = player(Session(LanHost("Cy"), hid, "Cy")); until("the other host did not come up") { cy.room.state == "online" }
    tap("Multiplayer"); expect("On this network", "the multiplayer panel"); tap("Join", 1); expect("Type an address", "the list of battles on this network")
    // by typing the host's address: the room opens, and leaving it goes back to the panel
    tap("Type an address"); expect("Address", "typing an address"); type("127.0.0.1"); tap("Join"); expect("Connected", "joining by address did not open the room"); expect("Ann (you)", "the guest is not in the room")
    tap("Leave the room"); expect("On this network", "leaving the room did not go back to the panel"); until("the host did not free the base of a player who left") { cy.slots.none { it.kind == "human" && it.name == "Ann" } }
    // by the search: the list fills in while it is open. Cy's own announcement may or may not travel inside this sandbox, so a second battle that cannot have been
    // listed before is announced straight to this machine, and has to show up; then Cy's row is the one joined
    tap("Join", 1); expect("Type an address", "the list of battles on this network"); check(!sees("Zed")) { "a battle nobody has announced is listed" }
    val shout = java.net.DatagramSocket(); fun say(name: String, port: Int) { val b = "CMND1\t$name\t$port".toByteArray(); shout.send(java.net.DatagramPacket(b, b.size, java.net.InetAddress.getLoopbackAddress(), Net.PORT + 1)) }
    until("battles announced on the network did not appear in the list while it was open") { say("Cy", Net.PORT); say("Zed", 47999); sees("Cy") && sees("Zed") }; shout.close()
    tap("Join", 0)
    expect("Connected", "joining did not open the room"); expect("Ann (you)", "the guest is not in the room"); expect("Cy", "the host is not shown in the room")
    tap("Ready"); expect("Not ready after all", "pressing Ready did not show"); until("the host never saw the guest ready") { cy.canStart() == "" }
    cy.start(); until("the host starting did not take the guest to the battle") { nav.screen == "play" && game.hud.net?.phase == "play" }; expect("Execute turn", "the battle's buttons")
    // the host goes away for good: the guest is told the battle has ended, and one button leads home
    cy.close(); expect("The battle has ended", "a guest was not told that the host closed the battle"); tap("Main menu"); others.clear(); menu()
    println("walk, joining by address and from the list, leaving, Ready and the host starting: ok")

    // --- a room code: the room opens at once (no relay can be reached from here, so it stays at connecting), and leaving goes back to the panel
    tap("Multiplayer"); expect("Over the internet", "the multiplayer panel"); tap("Host", 0); expect("Room code", "pressing Host for a room code did not open the room")
    tap("Leave the room"); expect("Over the internet", "leaving the room did not go back to the panel")
    tap("Join", 0); expect("Room code", "typing a code"); type("ABC234"); tap("Join"); expect("Leave the room", "joining with a code did not open the room")
    tap("Leave the room"); expect("Over the internet", "leaving the room did not go back to the panel"); tap("Back"); menu()
    println("walk, room codes: ok")

    // --- the rest of the main menu
    tap("Play against bots"); expect("Start battle", "the bots panel"); tap("Rules"); expect("Action each turn", "the Rules tab"); tap("Start battle")
    until("Start battle did not start one") { nav.screen == "play" }; expect("Execute turn", "the battle's buttons"); tap("Build"); expect("Vehicle Factory", "the build menu")
    game.closeMenu(); step(4); tap("Execute turn"); until("Execute turn did not run the turn") { !game.hud.planning }; until("the turn did not end") { game.hud.planning }
    nav.paused = true; expect("Resign", "the menu during a battle"); tap("Resign"); tap("Tap again to resign"); expect("You lost", "the end of a resigned battle"); tap("Main menu"); menu()
    tap("Campaign"); expect("Start: First orders", "the campaign list"); tap("Start: First orders"); until("the first mission did not start") { nav.screen == "play" && game.hud.mission != "" }
    nav.paused = true; expect("Main menu", "the menu during a mission"); tap("Main menu"); menu()
    tap("Map editor"); expect("Start a new map", "the editor's list"); tap("Twin Fords"); until("the editor did not open") { nav.screen == "edit" }; expect("Twin Fords copy", "the map's name in the editor")
    tap("Mirror"); tap("Save"); expect("Saved.", "saving the map did not say so", part = true); nav.backs++; step(6); if (sees("Leave without saving")) tap("Leave without saving"); menu()
    tap("Map editor"); expect("Start a new map", "the editor's list"); reach("Twin Fords copy", "a saved map is not in the editor's list"); tap("Delete"); gone("Twin Fords copy", "a deleted map stayed in the list"); tap("Back"); menu()
    tap("Settings"); expect("Music", "the settings", part = true); tap("Done"); menu()
    tap("How to play"); expect("Done", "the help"); tap("Done"); menu()
    scene.close(); println("walk through every screen: ok")
}
