// The desktop preview: plays a battle with the real game code, fingers included, and saves pictures of it.
// It is how the game is checked on a computer without a phone:
//   ./gradlew :desktop:run          (PNGs land in desktop/out/)
//   ./gradlew :desktop:run --args="slag"     (another map)
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Hex
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.UpdateView
import kotlinx.coroutines.CoroutineDispatcher
import org.jetbrains.skia.EncodedImageFormat
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue
import javax.imageio.ImageIO
import kotlin.coroutines.CoroutineContext

/** Runs the screens' effects on the thread that draws them. Left to itself Compose uses another one, and the two can lock up. */
internal object OnThisThread : CoroutineDispatcher() {
    private val waiting = ConcurrentLinkedQueue<Runnable>()
    override fun dispatch(context: CoroutineContext, block: Runnable) { waiting += block }
    fun runWaiting() { repeat(waiting.size) { waiting.poll()?.run() } }
}

/** An updater that only pretends, for the pictures. */
private class FakeUpdates(override var release: Release? = null) : UpdateView {
    override val progress: Float? = null; override val message = ""; override val checking = false; override val auto = true
    override fun setAutomatic(on: Boolean) {}; override fun check(manual: Boolean) {}; override fun later() {}; override fun install() {}
}

fun main(args: Array<String>) {
    if (args.firstOrNull() == "look") { look(args.drop(1)); return }
    // a phone held sideways: 800 x 360 dp at 2 pixels per dp. SHOT_W / SHOT_H (in dp) try other screens.
    val density = 2f; val wDp = (System.getenv("SHOT_W") ?: "800").toInt(); val hDp = (System.getenv("SHOT_H") ?: "360").toInt()
    val w = (wDp * density).toInt(); val h = (hDp * density).toInt()
    val gfx = Headless(w, h)
    val game = GameScreen(gfx.gl, args.firstOrNull()?.takeIf { it != "walk" } ?: "fords", "easy", 2, seed = 11L) // the same battle every time, so the checks below mean something
    game.view.screenFbo = gfx.target
    game.resize(w, h)
    val sim = game.sim
    fun frames(n: Int, dt: Float = 0.016f) { repeat(n) { gfx.bindTarget(); game.frame(dt) } }
    // the buttons, drawn by the same code the phone runs, laid over the board
    val pictures = HashMap<String, ImageBitmap>(); val fake = FakeUpdates()
    val host = object : Host {
        override val version = "preview"; override val updates: UpdateView = fake
        override val font = FontFamily(Font(File("shared/src/main/assets/fonts/Saira-Medium.ttf"), FontWeight.Medium), Font(File("shared/src/main/assets/fonts/Saira-Bold.ttf"), FontWeight.Bold))
        override fun game(f: (GameScreen) -> Unit) = f(game)
        override fun hud(): Hud? = game.hud
        override val volumes = object : io.github.lionblaze55.countermand.ui.Volumes { override var master = 1f; override var music = 0.6f; override var effects = 0.8f; override fun changed() {} }
        override fun sound(name: String) {}
        override var cleared = 0
        override var playerName = ""
        override val saveDir = java.nio.file.Files.createTempDirectory("countermand-data").toFile()
        override val maps = io.github.lionblaze55.countermand.core.game.MapStore(java.nio.file.Files.createTempDirectory("countermand-maps").toFile())
        override fun picture(kind: String): ImageBitmap? = pictures[kind] ?: game.portraits[kind]?.let { px -> BufferedImage(232, 192, BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, 232, 192, px, 0, 232) }.toComposeImageBitmap().also { pictures[kind] = it } }
    }
    fun overlay(paused: Boolean, menu: String? = null): BufferedImage {
        val nav = io.github.lionblaze55.countermand.ui.Nav(if (menu == "edit") "edit" else if (menu != null) "menu" else "play").also { it.paused = paused; it.panel = if (menu == "edit") "" else menu ?: "" }
        val scene = ImageComposeScene(w, h, Density(density), coroutineContext = OnThisThread) { GameUi(host, nav) }
        var t = 0L; repeat(12) { OnThisThread.runWaiting(); scene.render(t).close(); t += 16_000_000 }
        val png = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes; scene.close()
        return ImageIO.read(ByteArrayInputStream(png))
    }
    fun shot(name: String, paused: Boolean = false, menu: String? = null) {
        frames(1); val file = File("desktop/out/$name.png"); gfx.save(file)
        val board = ImageIO.read(file); val g = board.createGraphics(); g.drawImage(overlay(paused, menu), 0, 0, null); g.dispose(); ImageIO.write(board, "png", file)
        println("$name: turn ${game.hud.turn}, energy ${game.hud.energy}, ${sim.s.ents.size} units, menu '${game.hud.menuTitle}' hint '${game.hud.hint}'") }
    fun tap(x: Float, y: Float) { game.pointerDown(1, x, y); game.pointerUp(1, x, y); frames(1) }
    // only the walk through the screens, which is quick: ./gradlew :desktop:run --args="walk"
    if (args.firstOrNull() == "walk") { walk(w, h, density, host, game) { frames(it) }; return }
    fun tapTile(c: Int, r: Int) { val p = game.view.project(wx(Hex.planeX(c, r)), 0f, wx(Hex.planeY(r))); tap(p[0], p[1]) }
    fun tapUnit(id: Int) { val p = game.view.screen(id) ?: error("unit $id is not drawn"); tap(p[0], p[1]) }
    fun turn() { game.execute(); var n = 0; do { frames(1, 0.1f); n++ } while (!game.hud.planning && game.hud.result == "" && n < 400) }
    fun mine(kind: String) = sim.s.ents.filter { it.o == 0 && it.t == kind }

    // large pictures of two models with nothing behind them, for the app icon and the website (tools/icon.py)
    for (kind in listOf("tank", "hq")) { val n = 768; val px = game.view.portrait(kind, 0, n, n); ImageIO.write(BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB).also { it.setRGB(0, 0, n, n, px, 0, n) }, "png", File("desktop/out/model-$kind.png").also { it.parentFile.mkdirs() }) }
    // the score, to listen to: the planning loop, then the action loop coming up over it and dying away again
    run { val calm = io.github.lionblaze55.countermand.core.audio.Music.calm(); val heat = io.github.lionblaze55.countermand.core.audio.Music.heat(); val rate = io.github.lionblaze55.countermand.core.audio.Sounds.RATE; val n = rate * 44
        val out = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (i in 0 until n) { val t = i.toFloat() / rate; val h = ((t - 10f) / 2f).coerceIn(0f, 1f) * ((34f - t) / 4f).coerceIn(0f, 1f); val end = ((44f - t) / 2f).coerceIn(0f, 1f)
            out.putShort(((calm[i % calm.size] * (1 - 0.3f * h) + heat[i % heat.size] * h * 0.9f) * 0.8f * end).toInt().coerceIn(-32767, 32767).toShort()) }
        File("desktop/out").mkdirs(); File("desktop/out/score-demo.wav").writeBytes(out.array()) }
    run { // every sound effect once, a third of a second apart, to listen through
        val names = io.github.lionblaze55.countermand.core.audio.Sounds.names.toList()
        val all = names.map { io.github.lionblaze55.countermand.core.audio.Sounds.render(it) }; val gap = io.github.lionblaze55.countermand.core.audio.Sounds.RATE / 3; val n = all.sumOf { it.size + gap }
        val out = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN); val rate = io.github.lionblaze55.countermand.core.audio.Sounds.RATE
        out.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        for (a in all) { for (v in a) out.putShort(v); repeat(gap) { out.putShort(0) } }
        File("desktop/out/effects-demo.wav").writeBytes(out.array()); println("effects demo: ${names.size} effects, ${n / rate} s") }
    game.attract = true; frames(40); shot("0a-name-tag", menu = ""); host.playerName = "Ann"; shot("0-main-menu", menu = ""); shot("0b-play-against-bots", menu = "bots"); shot("0c-settings", menu = "settings"); shot("0d-campaign", menu = "campaign"); game.attract = false; game.resetView(); frames(60)
    frames(30); shot("1-start")
    // two fingers: twist a quarter turn and pinch out, then Reset view must bring both back
    fun twist(deg: Float, spread: Float) { val cx = w / 2f; val cy = h / 2f
        game.pointerDown(1, cx - 150, cy); game.pointerDown(2, cx + 150, cy)
        for (i in 1..20) { val a = Math.toRadians((deg * i / 20).toDouble()); val r = 150 * (1 + (spread - 1) * i / 20); val dx = (Math.cos(a) * r).toFloat(); val dy = (Math.sin(a) * r).toFloat()
            game.pointerMove(1, cx - dx, cy - dy); game.pointerMove(2, cx + dx, cy + dy) }
        game.pointerUp(2, 0f, 0f); game.pointerUp(1, 0f, 0f); frames(40) }
    check(!game.hud.viewMoved) { "the view starts out as moved" }
    twist(90f, 0.6f); check(game.hud.viewMoved) { "a twist did not register" }; shot("1b-twisted")
    game.resetView(); frames(60); check(!game.hud.viewMoved) { "Reset view did not bring the view back" }
    twist(8f, 1f); check(!game.hud.viewMoved) { "a small twist should not turn the view" }
    twist(25f, 1f); check(game.hud.viewMoved) { "a 25 degree twist should stay" }
    game.resetView(); frames(60); check(!game.hud.viewMoved) { "second reset failed" }
    println("twist and reset view: ok")

    // build a factory on a free pad
    game.build(); frames(1); println("menu: " + game.hud.menu.joinToString { "${it.name} ${it.cost}${if (it.enabled) "" else " (no)"}" })
    game.choose("factory"); shot("2-pick-a-pad")
    val pad = sim.map.zone.keys.sorted().map { intArrayOf(it % sim.w, it / sim.w) }.first { sim.canPlace(0, "factory", it[0], it[1]) }
    val before = game.hud.energy; tapTile(pad[0], pad[1]); check(game.hud.energy < before) { "tapping a pad did not place the factory" }
    shot("3-factory-planned"); turn(); shot("4-turn-2")
    // tap the factory, order tanks for three turns
    repeat(3) { tapUnit(mine("factory").first().id); check(game.hud.menuTitle == "Build a vehicle") { "tapping the factory did not open its list" }; game.choose("tank"); if (it == 0) shot("5-tank-ordered"); turn() }
    println("tanks: ${mine("tank").size}")
    // a drone and its orbital strike: the Special button aims, a tap inside the outline sets it, and the turn charges for it
    val played = ArrayList<String>(); game.sound = { n, _, _ -> played.add(n) }
    while (game.hud.energy < 100) turn(); tapUnit(mine("factory").first().id); val eb = game.hud.energy; game.choose("drone"); frames(1); check(game.hud.energy == eb - 100) { "the drone was not ordered" }; turn(); turn()
    val drone = mine("drone").firstOrNull() ?: error("no drone was built")
    tapUnit(drone.id); check(game.hud.selected == "Drone") { "tapping the drone selected ${game.hud.selected}" }
    check(game.hud.canSpecial) { "the drone's special is not offered" }
    while (game.hud.energy < 300) turn(); game.deselect(); frames(1); tapUnit(drone.id); check(game.hud.selected == "Drone" && game.hud.canSpecial) { "after waiting for energy: selected ${game.hud.selected}, special ${game.hud.canSpecial}, energy ${game.hud.energy}" }
    val e0 = game.hud.energy; game.special(); frames(2); check(game.hud.specialOn && game.hud.hint.startsWith("Tap a tile")) { "Special did not start aiming" }; shot("5b-aiming")
    tapTile(drone.x + 2, drone.y); check(game.hud.energy == e0 - 300) { "setting the strike did not cost 300 (${e0} to ${game.hud.energy})" }; shot("5c-strike-set")
    turn(); check("orbital" in played) { "no orbital strike went off: $played" }; println("orbital strike: ok; sounds this turn: ${played.distinct().sorted()}")
    // send the first tank towards the middle of the map by tapping it and then a tile; the others by dragging
    val tanks = mine("tank"); check(tanks.isNotEmpty()) { "no tanks were built" }
    tapUnit(tanks[0].id); check(game.hud.selected == "Walker Tank") { "tapping a tank did not select it" }
    val mid = intArrayOf(sim.w / 2, sim.h / 2); tapTile(mid[0], mid[1]); check(game.hud.hasOrder) { "tapping a tile did not order the tank there" }
    shot("6-tank-ordered")
    // stops: with Stops on, a second tile is added to the path instead of replacing it. Then all tanks at once, saved as group 1
    game.addStop(); frames(1); tapTile(mid[0] + 2, mid[1] - 1); check(game.hud.stops == 2) { "the second tile was not added as a stop: ${game.hud.stops}" }
    game.addStop(); tapTile(mid[0], mid[1]); check(game.hud.stops == 1) { "with Stops off a tap should replace the path: ${game.hud.stops}" }
    game.selectKind(); frames(1); check(game.hud.picked == tanks.size) { "All did not pick every tank: ${game.hud.picked} of ${tanks.size}" }
    tapTile(mid[0], mid[1] + 1); frames(1); check(tanks.all { t -> game.sim.byId[t.id] == null || game.hud.picked > 0 }) { "group order failed" }
    game.saveGroup(0); game.deselect(); frames(1); check(game.hud.groups[0] == tanks.size && game.hud.picked == 0) { "the group was not saved: ${game.hud.groups}" }
    game.pickGroup(0); frames(1); check(game.hud.picked == tanks.size) { "picking group 1 did not pick it: ${game.hud.picked}" }; shot("6b-group")
    println("stops and groups: ok")
    repeat(6) { turn(); if (it == 2) shot("7-on-the-way") }
    shot("8-later"); game.zoom(2.2f); frames(60); shot("9-zoomed-out"); game.zoom(0.45f); frames(60)
    game.build(); shot("10-build-list"); game.closeMenu(); shot("11-menu", paused = true)
    fake.release = Release("9.9.9", "• An example of release notes.\n• Shown when a newer version is out.", "", 5_400_000); shot("12-update"); fake.release = null
    // the campaign's first mission: the guide says what to do, and moves on when it has been done
    game.newMission(io.github.lionblaze55.countermand.core.game.Campaign.MISSIONS[0]); frames(30)
    check(game.hud.guideAt.startsWith("1 of")) { "the guide did not start at its first step: '${game.hud.guideAt}'" }; shot("13-mission")
    game.build(); game.choose("factory"); val spot = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key; tapTile(spot % game.sim.w, spot / game.sim.w)
    check(game.hud.guideAt.startsWith("2 of")) { "planning a factory did not move the guide on: '${game.hud.guideAt}' ${game.hud.hint}" }; shot("14-mission-step-2")
    println("mission guide: ok")
    // the map editor: paint a wall of cliff with one stroke, see the problem it causes, take it back, save
    val draft = io.github.lionblaze55.countermand.core.game.MapEdit.blank("My map", "desert", 21, 15); game.editMap(draft); frames(20); shot("15-editor", menu = "edit")
    check(game.hud.edit?.problems?.isEmpty() == true) { "a blank map should be playable: ${game.hud.edit?.problems}" }
    game.editBrush('#'); val a = game.view.project(wx(Hex.planeX(10, 0)), 0f, wx(Hex.planeY(0))); val b = game.view.project(wx(Hex.planeX(10, 14)), 0f, wx(Hex.planeY(14)))
    game.pointerDown(1, a[0], a[1]); for (i in 1..60) game.pointerMove(1, a[0] + (b[0] - a[0]) * i / 60f, a[1] + (b[1] - a[1]) * i / 60f); frames(1); shot("16-editor-painting", menu = "edit"); game.pointerUp(1, b[0], b[1]); frames(2)
    check(game.hud.edit!!.problems.any { "cannot get" in it }) { "a wall across the map should cut the bases off: ${game.hud.edit!!.problems} ${draft.count('#')}" }; shot("17-editor-wall", menu = "edit")
    game.editUndo(); frames(2); check(game.hud.edit!!.problems.isEmpty() && draft.count('#') == 0) { "undo did not take the wall back" }
    game.editBrush('t'); tapTile(8, 5); frames(2); check(draft.at(8, 5) == 't') { "a tap did not paint trees" }
    game.editMirror(); game.editBrush('~'); tapTile(4, 3); frames(2); val far = draft.opposite(4, 3); check(draft.at(4, 3) == '~' && draft.at(far[0], far[1]) == '~') { "Mirror did not paint the opposite tile" }; game.editMirror(); shot("17b-editor-mirror", menu = "edit")
    io.github.lionblaze55.countermand.core.data.Data.register(host.maps.save(draft)); shot("18-editor-list", menu = "editor")
    game.newMatch("u_edit", "easy"); frames(10); check(game.hud.edit == null && game.hud.energy > 0) { "trying the map out did not start a battle" }; turn(); game.backToEdit(); frames(2); check(game.hud.edit != null) { "did not get back to the editor" }
    game.closeEdit(); frames(2); println("map editor: ok")
    // multiplayer on this machine: this game hosts on the local network, a second player joins from another thread\'s session, and two turns are played
    game.attract = true; shot("19-multiplayer", menu = "multi")
    game.hostRoom("lan", "Ann"); frames(5); check(game.hud.net?.state == "online") { "hosting did not come up: ${game.hud.net}" }
    val gid = io.github.lionblaze55.countermand.core.net.Net.newId(); val guest = io.github.lionblaze55.countermand.core.net.Session(io.github.lionblaze55.countermand.core.net.LanGuest("127.0.0.1", gid), gid, "Ben")
    var gsim: io.github.lionblaze55.countermand.core.sim.Sim? = null; var gturns = 0
    guest.onStart = { cfg, _ -> gsim = io.github.lionblaze55.countermand.core.sim.Sim.create(cfg) }; guest.turn = { gsim!!.s.turn }; guest.alive = { true }
    guest.onTurn = { b -> val g = gsim!!; g.begin(b); repeat(g.ticks) { g.step() }; g.end(); gturns++; guest.turnEnded(g.s.turn, g.hash()) }
    fun both(n: Int) = repeat(n) { guest.pump(); frames(1); Thread.sleep(4) }
    both(150); check(game.hud.net!!.slots.count { it.kind == "human" } == 2) { "the second player did not get a base: ${game.hud.net!!.slots}" }; shot("20-lobby", menu = "multi")
    check(game.hud.net!!.canStart.startsWith("Waiting for Ben")) { "the host should have to wait for the other player to be ready: '${game.hud.net!!.canStart}'" }
    game.net { it.start() }; both(10); check(game.hud.net!!.phase == "lobby") { "the battle started before everyone was ready" }
    guest.ready(true); both(20); check(game.hud.net!!.canStart == "") { "Ready did not reach the host: '${game.hud.net!!.canStart}'" }
    game.net { it.teams(true) }; both(20); check(game.hud.net!!.canStart != "") { "changing the teams should ask the players to say Ready again" }
    guest.ready(true); both(20); check(game.hud.net!!.canStart == "") { "the second Ready did not reach the host" }; shot("20b-lobby-ready", menu = "multi")
    game.net { it.start() }; both(30); check(gsim != null && game.hud.net!!.phase == "play") { "the battle did not start on both sides" }; game.attract = false
    repeat(2) { game.execute(); both(3); check(game.hud.phase == "Waiting") { "after Execute the host should wait for the other player: ${game.hud.phase}" }; if (it == 0) shot("21-waiting")
        guest.lock(io.github.lionblaze55.countermand.core.sim.Orders()); both(20); frames((5.2f * 60).toInt()); both(30) }
    check(gturns == 2 && game.sim.s.turn == 3 && game.sim.hash() == gsim!!.hash()) { "after two turns the two sides differ: turns $gturns, ${game.sim.s.turn}, ${game.sim.hash()} and ${gsim!!.hash()}" }
    check(game.hud.net!!.note == "") { "the host called someone out of step: ${game.hud.net!!.note}" }
    // the game is closed by mistake in the middle of the battle: the note it kept offers Rejoin, and rejoining lands on the same turn and state
    val kept = File(host.saveDir, "last-room.json"); check(kept.exists()) { "the battle under way was not written down" }; val copy = kept.readText(); val turnWas = game.sim.s.turn; val hashWas = game.sim.hash()
    guest.close(); game.leaveNet(); frames(2); check(!kept.exists()) { "leaving on purpose should forget the battle" }
    kept.writeText(copy); game.netStore(kept); game.attract = true; frames(2); check(game.hud.last?.host == true) { "nothing to rejoin was offered: ${game.hud.last}" }; shot("22-rejoin", menu = "multi")
    game.rejoin(); frames(3); game.attract = false; check(game.hud.net?.phase == "play" && game.sim.s.turn == turnWas && game.sim.hash() == hashWas) { "rejoining did not bring the battle back: ${game.hud.net?.phase}, turn ${game.sim.s.turn} for $turnWas" }
    game.leaveNet(); frames(2); check(game.hud.last == null) { "the battle should be forgotten after leaving it" }
    // resigning against bots ends the battle as lost
    game.newMatch("fords", "easy"); frames(5); game.resign(); frames(30); check(game.hud.result == "You lost") { "resigning did not end the battle: '${game.hud.result}'" }; shot("23-resigned")
    // a planning timer of two seconds: the clock counts down, and when it is up the turn runs by itself
    game.newMatch("fords", "easy", io.github.lionblaze55.countermand.core.sim.Rules(plan = 2)); frames(20); check(game.hud.planLeft in 1..2) { "the planning clock is not running: ${game.hud.planLeft}" }; shot("24-planning-timer")
    frames(130); check(game.hud.phase == "Combat" || game.hud.turn == 2) { "the turn did not start when the planning time ran out: ${game.hud.phase}, turn ${game.hud.turn}" }
    game.newMatch("fords", "easy", io.github.lionblaze55.countermand.core.sim.Rules()); frames(200); check(game.hud.planLeft == -1 && game.hud.turn == 1) { "without a timer the game should wait" }
    println("multiplayer, rejoin, resign and the planning timer: ok")
    walk(w, h, density, host, game) { frames(it) }
}
