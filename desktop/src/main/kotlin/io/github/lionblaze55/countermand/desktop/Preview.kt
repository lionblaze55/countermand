// The desktop preview: plays a battle with the real game code, fingers included, and saves pictures
// of it.
// It is how the game is checked on a computer without a phone:
//   ./gradlew :desktop:run          (PNGs land in desktop/out/)
//   ./gradlew :desktop:run --args="slag"     (another map)
package io.github.lionblaze55.countermand.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.game.addStop
import io.github.lionblaze55.countermand.core.game.backToEdit
import io.github.lionblaze55.countermand.core.game.boxSelect
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.closeEdit
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.editBrush
import io.github.lionblaze55.countermand.core.game.editMirror
import io.github.lionblaze55.countermand.core.game.editSide
import io.github.lionblaze55.countermand.core.game.editUndo
import io.github.lionblaze55.countermand.core.game.editUnit
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.fireAtTile
import io.github.lionblaze55.countermand.core.game.home
import io.github.lionblaze55.countermand.core.game.hostRoom
import io.github.lionblaze55.countermand.core.game.keepPlaying
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.lookAt
import io.github.lionblaze55.countermand.core.game.nextIdle
import io.github.lionblaze55.countermand.core.game.openEdit
import io.github.lionblaze55.countermand.core.game.pickGroup
import io.github.lionblaze55.countermand.core.game.pointerCancel
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.resume
import io.github.lionblaze55.countermand.core.game.saveGroup
import io.github.lionblaze55.countermand.core.game.selectArmy
import io.github.lionblaze55.countermand.core.game.selectKind
import io.github.lionblaze55.countermand.core.game.setUp
import io.github.lionblaze55.countermand.core.game.special
import io.github.lionblaze55.countermand.core.game.stop
import io.github.lionblaze55.countermand.core.game.stopReplay
import io.github.lionblaze55.countermand.core.game.takeBack
import io.github.lionblaze55.countermand.core.game.takeOver
import io.github.lionblaze55.countermand.core.game.tryEdit
import io.github.lionblaze55.countermand.core.game.upgrades
import io.github.lionblaze55.countermand.core.game.zoom
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.Rules
import io.github.lionblaze55.countermand.core.sim.UnitOrder
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.desk.portrait
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.Portraits
import io.github.lionblaze55.countermand.ui.UpdateView
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import org.jetbrains.skia.EncodedImageFormat

/** An updater that only pretends, for the pictures. */
private class FakeUpdates(override var release: Release? = null) : UpdateView {
    override val progress: Float? = null
    override val message = ""
    override val checking = false
    override val auto = true

    override fun setAutomatic(on: Boolean) {}

    override fun check(manual: Boolean) {}

    override fun later() {}

    override fun install() {}
}

fun main(args: Array<String>) {
    MainThread.takeOver()
    if (args.firstOrNull() == "look") {
        look(args.drop(1))
        return
    }
    if (args.firstOrNull() == "leak") {
        leak()
        return
    }
    if (args.firstOrNull() == "duo") {
        duo(args.getOrNull(1)?.toIntOrNull() ?: 14)
        return
    }
    // a phone held sideways: 800 x 360 dp at 2 pixels per dp. SHOT_W / SHOT_H (in dp) try other
    // screens.
    val density = 2f
    val wDp = (System.getenv("SHOT_W") ?: "800").toInt()
    val hDp = (System.getenv("SHOT_H") ?: "360").toInt()
    val w = (wDp * density).toInt()
    val h = (hDp * density).toInt()
    val gfx = Headless(w, h)
    val game =
        // the same battle every time, so the checks below mean something
        GameScreen(
            gfx.gl,
            args.firstOrNull()?.takeIf {
                it !in listOf("walk", "scenes", "screens", "planning", "scenario", "monkey")
            } ?: "fords",
            "easy",
            2,
            seed = 11L,
        )
    game.view.screenFbo = gfx.target
    game.resize(w, h)
    val sim = game.sim
    fun frames(n: Int, dt: Float = 0.016f) {
        repeat(n) {
            gfx.bindTarget()
            game.frame(dt)
        }
    }
    // the buttons, drawn by the same code the phone runs, laid over the board
    val portraits = Portraits(::portrait)
    val fake = FakeUpdates()
    val host =
        object : Host {
            override val version = "preview"
            override val updates: UpdateView = fake
            override val font =
                FontFamily(
                    Font(File("shared/src/main/assets/fonts/Saira-Medium.ttf"), FontWeight.Medium),
                    Font(File("shared/src/main/assets/fonts/Saira-Bold.ttf"), FontWeight.Bold),
                )

            override fun game(f: (GameScreen) -> Unit) = f(game)

            override fun hud(): Hud? = game.hud

            override val volumes =
                object : io.github.lionblaze55.countermand.ui.Volumes {
                    override var master = 1f
                    override var music = 0.6f
                    override var effects = 0.8f

                    override fun changed() {}
                }

            override fun sound(name: String) {}

            override var cleared = 0
            override var playerName = ""
            // a keyboard, for the walk through the screens: whatever box is open for typing is
            // handed the characters
            var typer: ((Char) -> Unit)? = null
            override val typing: ((((Char) -> Unit)?) -> Unit) = { f -> typer = f }
            override val vibrates = true
            // a map sent out lands here, and a map file picked to bring in is whatever was last
            // sent out
            var sentOut = ""
            override val saveFile: ((String, String, (String) -> Unit) -> Unit) =
                { name, text, done ->
                    sentOut = text
                    done("Exported $name.")
                }
            override val openFile: (((String) -> Boolean, (String?) -> Unit) -> Unit) =
                { right, done ->
                    done(sentOut.takeIf { it != "" && right(it) })
                }
            override val saveDir =
                java.nio.file.Files.createTempDirectory("countermand-data").toFile()
            override val maps =
                io.github.lionblaze55.countermand.core.game.MapStore(
                    java.nio.file.Files.createTempDirectory("countermand-maps").toFile()
                )

            override fun picture(kind: String): ImageBitmap? = portraits.of(game, kind)
        }
    fun overlay(paused: Boolean, menu: String? = null): BufferedImage {
        val nav =
            io.github.lionblaze55.countermand.ui
                .Nav(
                    if (menu == "edit") "edit" else if (menu != null && !paused) "menu" else "play"
                )
                .also {
                    it.paused = paused
                    it.panel = if (menu == "edit") "" else menu ?: ""
                }
        val scene =
            ImageComposeScene(w, h, Density(density), coroutineContext = MainThread) {
                GameUi(host, nav)
            }
        var t = 0L
        repeat(12) {
            MainThread.runWaiting()
            scene.render(t).close()
            t += 16_000_000
        }
        val png = scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes
        scene.close()
        return ImageIO.read(ByteArrayInputStream(png))
    }
    // pictures of another size of screen are kept apart
    val sized =
        if (System.getenv("SHOT_W") != null) {
            File("desktop/out/sizes").mkdirs()
            "sizes/${wDp}x$hDp-"
        } else ""
    fun shot(name: String, paused: Boolean = false, menu: String? = null) {
        game.hold = paused
        if (menu == "bots" || menu == "here") {
            game.setUp("Ann", menu == "here")
        }
        frames(1)
        game.hold = false
        val file = File("desktop/out/$name.png")
        gfx.save(file)
        val board = ImageIO.read(file)
        val g = board.createGraphics()
        g.drawImage(overlay(paused, menu), 0, 0, null)
        g.dispose()
        ImageIO.write(board, "png", file)
        println(
            "$name: turn ${game.hud.turn}, energy ${game.hud.energy}, ${sim.s.ents.size} units, menu '${game.hud.menuTitle}' hint '${game.hud.hint}'"
        )
    }
    fun tap(x: Float, y: Float) {
        game.pointerDown(1, x, y)
        game.pointerUp(1, x, y)
        frames(1)
    }
    fun walker() =
        Walker(
            w,
            h,
            density,
            host,
            game,
            { host.typer?.invoke(it) },
            { host.sentOut },
            { name, png ->
                val file = File("desktop/out/${sized}walk-$name.png")
                gfx.save(file)
                val board = ImageIO.read(file)
                val g = board.createGraphics()
                g.drawImage(ImageIO.read(ByteArrayInputStream(png)), 0, 0, null)
                g.dispose()
                ImageIO.write(board, "png", file)
            },
        ) {
            frames(it)
        }
    // only the walks through the screens: ./gradlew :desktop:run --args="walk" (or "scenes")
    if (args.firstOrNull() == "walk") {
        walk(walker())
        return
    }
    if (args.firstOrNull() == "scenes") {
        walkScenes(walker())
        return
    }
    if (args.firstOrNull() == "monkey") {
        monkey(
            args.getOrNull(1)?.toIntOrNull() ?: 1500,
            args.getOrNull(2)?.toIntOrNull() ?: 1,
            w,
            h,
            density,
            host,
            game,
            { host.typer?.invoke(it) },
        ) {
            frames(it)
        }
        return
    }
    fun tapTile(c: Int, r: Int) {
        val p = game.view.project(wx(Hex.planeX(c, r)), 0f, wx(Hex.planeY(r)))
        tap(p[0], p[1])
    }
    fun tapUnit(id: Int) {
        val p = game.view.screen(id) ?: error("unit $id is not drawn")
        tap(p[0], p[1])
    }
    fun turn() {
        game.execute()
        var n = 0
        do {
            frames(1, 0.1f)
            n++
        } while (!game.hud.planning && game.hud.result == "" && n < 400)
    }
    fun turnEnd() {
        var n = 0
        while (!game.hud.planning && game.hud.result == "" && n++ < 400) frames(1, 0.1f)
    }
    /** Burns a side's headquarters down in the next turn. */
    fun lose(o: Int) {
        game.sim.s.ents
            .first { it.o == o && it.t == "hq" }
            .let {
                it.hp = 0.1
                it.sh = 0.0
                it.burn = 30
            }
    }
    fun mine(kind: String) = sim.s.ents.filter { it.o == 0 && it.t == kind }

    fun at(x: Int, y: Int) = game.view.project(wx(Hex.planeX(x, y)), 0f, wx(Hex.planeY(y)))
    /** What helps with giving orders. By itself: ./gradlew :desktop:run --args="planning" */
    fun planning() {
        // a unit still under way from the turn before is stopped, and stays where it is
        game.newMatch("fords", "easy")
        frames(40)
        fun open(near: Ent, d: IntRange, seen: Boolean = true) =
            (0 until game.sim.w * game.sim.h)
                .map { it % game.sim.w to it / game.sim.w }
                .filter { (x, y) ->
                    game.sim.tile(x, y) == Tile.OPEN &&
                        Hex.dist(x, y, near.x, near.y) in d &&
                        game.sim.s.ents.none { it.x == x && it.y == y } &&
                        (!seen ||
                            at(x, y).let { it[0] in 220f..w - 700f && it[1] in 200f..h - 200f })
                }
                .sortedBy { (x, y) -> Hex.dist(x, y, near.x, near.y) }
        val hq2 = game.sim.s.ents.first { it.o == 0 && it.t == "hq" }
        val o1 = open(hq2, 2..5)
        val u1 = game.sim.spawn("tank", 0, o1[0].first, o1[0].second)
        game.sim.spawn("tank", 0, o1[1].first, o1[1].second)
        game.sim.occupancy()
        game.sim.refresh()
        frames(90)
        val away = open(u1, 9..30, false).last()
        tapUnit(u1.id)
        game.sim.byId[u1.id]!!.path = arrayListOf(intArrayOf(away.first, away.second))
        frames(2)
        check(game.hud.hasOrder) { "a unit under way from an earlier turn has nothing to stop" }
        shot("31-route")
        game.stop()
        frames(1)
        check(!game.hud.hasOrder) { "Stop did not take" }
        val stood = u1.x to u1.y
        turn()
        check(game.sim.byId[u1.id]!!.let { it.x to it.y } == stood) { "the stopped unit went on" }
        // both tanks upgraded with one tap, and taken back with another
        game.deselect()
        frames(1)
        tapUnit(u1.id)
        game.selectKind()
        game.sim.s.players[0].energy = 1000
        game.upgrades()
        frames(1)
        val line = game.hud.menu.first { it.enabled }
        val had = game.hud.energy
        check(game.hud.menuTitle == "Upgrade 2 Walker Tanks") { game.hud.menuTitle }
        game.choose(line.id)
        frames(1)
        check(
            game.hud.energy == had - line.cost && line.cost == 2 * Data.up("tank", line.id)!!.cost
        ) {
            "upgrading both cost ${had - game.hud.energy}, the list said ${line.cost}"
        }
        shot("32-group-upgrade")
        game.choose(line.id)
        frames(1)
        check(game.hud.energy == had) { "taking the upgrade back did not give the energy back" }
        // what can't be done says why
        val locked = Data.UP.getValue("tank").firstOrNull { it.req != null }
        if (locked != null) {
            game.choose(locked.id)
            frames(1)
            check(game.hud.alert && game.hud.hint.startsWith("Needs")) {
                "a locked upgrade does not say what it needs: '${game.hud.hint}'"
            }
        }
        game.sim.s.players[0].energy = 40
        game.deselect()
        game.build()
        game.choose("silo")
        frames(1)
        check(game.hud.alert && "Not enough energy" in game.hud.hint) {
            "no reason for what is too dear: '${game.hud.hint}'"
        }
        shot("33-reason")
        game.closeMenu()
        // a factory: dragged from it, new vehicles go to where the finger lets go
        game.sim.s.players[0].energy = 2000
        val padk =
            game.sim.map.zone.entries
                .first {
                    it.value == ("hq" to 0) &&
                        it.key !in game.sim.s.ents.map { e -> game.sim.key(e.x, e.y) }
                }
                .key
        val fac = game.sim.spawn("factory", 0, padk % game.sim.w, padk / game.sim.w)
        game.sim.occupancy()
        game.sim.refresh()
        frames(90)
        val rally = open(fac, 3..5).last()
        val f0 = game.view.screen(fac.id)!!
        val f1 = at(rally.first, rally.second)
        tapUnit(fac.id)
        game.choose("tank")
        game.pointerDown(1, f0[0], f0[1])
        game.pointerMove(1, (f0[0] + f1[0]) / 2, (f0[1] + f1[1]) / 2)
        game.pointerMove(1, f1[0], f1[1])
        frames(1)
        check(game.hud.tip?.text == "New vehicles go here") { "the label says ${game.hud.tip}" }
        shot("34-factory-exit")
        game.pointerUp(1, f1[0], f1[1])
        frames(1)
        check(!game.hud.alert) {
            "an old refusal is still there after something that worked: ${game.hud.hint}"
        }
        turn()
        val made = game.sim.s.ents.filter { it.o == 0 && it.t == "tank" }.maxBy { it.id }
        repeat(2) { turn() }
        check(made.id > fac.id && Hex.dist(made.x, made.y, rally.first, rally.second) <= 1) {
            "the new tank is at ${made.x},${made.y} and not by $rally"
        }
        // a new vehicle can be told what to do before it is there: it stands beside the factory,
        // picked, and takes orders like any other
        game.deselect()
        frames(1)
        val away1 = open(fac, 3..5).maxBy { (x, y) -> Hex.dist(x, y, rally.first, rally.second) }
        val e1 = game.hud.energy
        tapUnit(fac.id)
        game.choose("hover")
        frames(1)
        check(
            game.hud.coming &&
                game.hud.sel?.name == "Hover Tank" &&
                game.hud.energy == e1 - Data.T.getValue("hover").cost
        ) {
            "the ordered hover tank is not picked: ${game.hud.sel}"
        }
        check(game.hud.hasOrder && game.hud.idle >= 0) { "it should follow the factory's way" }
        shot("38-new-vehicle")
        tapTile(away1.first, away1.second)
        check(game.hud.coming && game.hud.hasOrder && !game.hud.alert) {
            "sending the new tank did not work: '${game.hud.hint}'"
        }
        shot("39-new-vehicle-sent")
        for (kind in Data.VEHICLES.filter { it !in Data.VEHICLE_NEEDS }) {
            game.deselect()
            tapUnit(fac.id)
            if (!game.hud.menu.first { it.id == kind }.on) game.choose(kind)
            frames(1)
            val p = game.sim.arrival(fac, kind, UnitOrder(), game.sim.byId[fac.id]!!.path)!!
            val q = game.view.screen(kind, p[0], p[1])
            game.deselect()
            frames(1)
            var tries = 0
            do {
                tap(q[0], q[1])
            } while (!game.hud.coming && ++tries < 3)
            check(game.hud.coming) {
                "a finger on the new $kind does not pick it but ${game.hud.sel?.name}"
            }
        }
        game.deselect()
        tapUnit(fac.id)
        game.choose("hover")
        frames(1)
        tapTile(away1.first, away1.second)
        // the same with a drag, onto an enemy
        val foe =
            open(fac, 3..5)
                .maxBy { (x, y) -> Hex.dist(x, y, away1.first, away1.second) }
                .let { (x, y) -> game.sim.spawn("tank", 1, x, y) }
        foe.hp = 500.0
        game.sim.occupancy()
        game.sim.refresh()
        frames(90)
        game.deselect()
        frames(1)
        val near =
            game.sim
                .arrival(
                    fac,
                    "hover",
                    UnitOrder(p = listOf(intArrayOf(away1.first, away1.second))),
                    emptyList(),
                )!!
                .let { it[0] to it[1] }
        val g1 = game.view.screen("hover", near.first, near.second)
        val g2 = game.view.screen(foe.id)!!
        game.pointerDown(1, g1[0], g1[1])
        game.pointerMove(1, (g1[0] + g2[0]) / 2, (g1[1] + g2[1]) / 2)
        game.pointerMove(1, g2[0], g2[1])
        frames(1)
        check(game.hud.tip?.text == "Attack Walker Tank") { "the label says ${game.hud.tip}" }
        game.pointerUp(1, g2[0], g2[1])
        frames(1)
        shot("40-new-vehicle-attacks")
        // what it can't do yet it says, and taking it back gives the energy back and forgets its
        // orders
        game.upgrades()
        frames(1)
        check(game.hud.alert && "once it is built" in game.hud.hint) {
            "upgrading it: '${game.hud.hint}'"
        }
        game.special()
        frames(1)
        check("once it is built" in game.hud.hint) { "its special: '${game.hud.hint}'" }
        game.takeBack()
        frames(1)
        check(!game.hud.coming && game.hud.energy == e1 && game.hud.factory) {
            "taking it back left ${game.hud.energy} of $e1"
        }
        game.undo()
        frames(1)
        // the army takes it along, and it stays picked when it has arrived
        game.selectArmy()
        frames(1)
        check(game.hud.picked == game.sim.s.ents.count { it.o == 0 && it.t == "tank" } + 1) {
            "the army left the new one out: ${game.hud.picked}"
        }
        game.deselect()
        tapUnit(fac.id)
        check(game.hud.menuKind == "vehicles") {
            "tapping the factory opened '${game.hud.menuKind}'"
        }
        game.choose("hover")
        frames(1)
        check(!game.hud.coming && game.hud.energy == e1) {
            "the line in the list did not take it back"
        }
        game.choose("hover")
        frames(1)
        check(game.hud.coming) { "ordering it again: ${game.hud.sel}" }
        tapTile(away1.first, away1.second)
        game.execute()
        frames(1)
        check(!game.hud.coming && game.hud.sel?.name == "Hover Tank") {
            "it is no longer picked: ${game.hud.sel}"
        }
        turnEnd()
        val sent = game.sim.s.ents.last { it.o == 0 && it.t == "hover" }
        check(sent.t == "hover" && Hex.dist(sent.x, sent.y, away1.first, away1.second) <= 1) {
            "the new hover tank is at ${sent.x},${sent.y} and not by $away1"
        }
        println("orders for new vehicles: ok")
        foe.hp = 0.0
        game.sim.s.ents.remove(foe)
        game.sim.byId.remove(foe.id)
        game.sim.occupancy()
        game.sim.refresh()
        game.deselect()
        frames(2)
        // an order dragged to the edge of the screen takes the view along
        val cam = game.view.rig.tx
        val g0 = game.view.screen(made.id)!!
        game.pointerDown(1, g0[0], g0[1])
        game.pointerMove(1, w - 200f, g0[1])
        game.pointerMove(1, w - 5f, g0[1])
        frames(40)
        check(game.view.rig.tx > cam + 1f) { "the view did not follow to the edge" }
        game.pointerCancel()
        game.home()
        frames(60)
        // what matters in a turn is said: an enemy at a station of ours
        val node = game.sim.s.nodes[0]
        node.owner = 0
        val by =
            Hex.around(node.x, node.y).first { p ->
                game.sim.inside(p[0], p[1]) &&
                    game.sim.walk(game.sim.key(p[0], p[1]), false) &&
                    game.sim.s.ents.none { it.x == p[0] && it.y == p[1] }
            }
        game.sim.spawn("tank", 1, by[0], by[1])
        game.sim.occupancy()
        game.sim.refresh()
        game.setOpt(game.opt.copy(mini = true))
        frames(1)
        check(game.hud.owners[0] == 0 && game.hud.seen != null && game.hud.frame.size == 8) {
            "the overview map: owners ${game.hud.owners}, corners ${game.hud.frame}"
        }
        val heard = ArrayList<String>()
        game.execute()
        repeat(200) {
            frames(1)
            if (game.hud.hint != "" && game.hud.hint !in heard) {
                heard += game.hud.hint
                if (heard.size == 1) shot("35-news")
            }
        }
        check("Power station under attack" in heard) {
            "nothing was said about the station: $heard"
        }
        frames(200)
        game.setOpt(game.opt.copy(mini = false))
        println("stop, routes, group upgrades, reasons, the factory's exit, edges and news: ok")
    }
    if (args.firstOrNull() == "planning") {
        frames(20)
        planning()
        return
    }
    /**
     * Units placed in the editor, and the huge map. By itself: ./gradlew :desktop:run
     * --args="scenario"
     */
    fun scenario() {
        val e = SceneEdit(MapEdit.blank("Last stand", "ice", 21, 15).map())
        game.openEdit(e)
        frames(19)
        check(!e.paints && game.hud.edit!!.sides.size == 2) {
            "the sides offered are ${game.hud.edit!!.sides}"
        }
        shot("${sized}60-units", menu = "edit")
        game.editUnit("tank")
        tapTile(6, 4)
        tapTile(6, 6)
        game.editUnit("factory")
        tapTile(6, 9)
        game.editUnit("laser")
        tapTile(10, 6)
        game.editSide(1)
        game.editUnit("mech")
        tapTile(14, 5)
        game.editMirror()
        game.editUnit("drone")
        tapTile(13, 9)
        game.editMirror()
        frames(16)
        check(
            e.scene.units.size == 7 &&
                e.unitAt(14, 5)?.side == 1 &&
                e.unitAt(6, 4)?.kind == "tank" &&
                e.opposite(13, 9).let { e.unitAt(it[0], it[1]) }?.side == 0
        ) {
            "units placed: ${e.map().units.map { "${it.kind} ${it.side} ${it.x},${it.y}" }}"
        }
        check(game.sim.s.ents.size == 9) { "the editor shows ${game.sim.s.ents.size} units" }
        shot("${sized}61-units-placed", menu = "edit")
        // the button that puts the view back is there once the view has moved, and all of the map
        // is in view after it
        check(!game.hud.edit!!.viewMoved) { "the editor's view counts as moved from the start" }
        val rig = game.view.rig
        val home = floatArrayOf(rig.tx, rig.tz, rig.td)
        game.zoom(0.5f)
        rig.ty = 2.4f
        rig.tx += 12f
        frames(40)
        check(game.hud.edit!!.viewMoved) { "the moved view is not noticed" }
        shot("${sized}61-units-turned", menu = "edit")
        game.resetView()
        frames(90)
        check(
            !game.hud.edit!!.viewMoved &&
                kotlin.math.abs(rig.x - home[0]) < 0.5f &&
                kotlin.math.abs(rig.dist - home[2]) < 0.5f &&
                kotlin.math.abs(kotlin.math.sin(rig.yaw)) < 0.02f &&
                kotlin.math.cos(rig.yaw) > 0
        ) {
            "the view did not go back: ${rig.x} ${rig.dist} ${rig.yaw}"
        }
        // a building can't stand on a station, and the editor says why
        game.editUnit("silo")
        tapTile(10, 7)
        frames(1)
        check(e.scene.units.size == 7 && game.hud.edit!!.refused != "" && e.canUndo) {
            "a silo on the station: ${game.hud.edit!!.refused}"
        }
        shot("${sized}62-units-refused", menu = "edit")
        game.editUnit("-")
        tapTile(6, 6)
        check(e.scene.units.size == 6) { "Remove did not take a unit off" }
        // it is saved with its units and played with them
        val m = host.maps.save(e)
        Data.register(m)
        game.newMatch(m.id, "easy")
        game.attract = false
        frames(20)
        check(
            game.sim.s.ents.count { it.o == 0 } == 5 &&
                game.sim.s.ents.count { it.o == 1 } == 3 &&
                game.sim.s.nodes[0].owner == 0
        ) {
            "the battle began with ${game.sim.s.ents.map { "${it.t}${it.o}" }}, station ${game.sim.s.nodes[0].owner}"
        }
        val tank = game.sim.s.ents.first { it.t == "tank" }
        tapUnit(tank.id)
        check(game.hud.sel?.kind == "tank") { "a unit from the map can't be picked" }
        shot("${sized}63-scenario")
        game.deselect()
        game.execute()
        frames(330)
        check(game.sim.s.turn == 2) { "the scenario's first turn did not run" }
        // the largest map there can be: painted and zoomed out until all of it shows
        val (_, bw, bh) = MapEdit.SIZES.last()
        val big = MapEdit.blank("Huge", "desert", bw, bh)
        game.openEdit(big)
        frames(3)
        repeat(30) { game.zoom(1.3f) }
        frames(60)
        game.editBrush('#')
        tapTile(20, 20)
        check(big.at(20, 20) == '#') { "painting on the huge map missed" }
        shot("${sized}64-huge", menu = "edit")
        game.closeEdit()
        run {
            game.newMatch("country", "easy")
            game.attract = true
            frames(20)
            val v = game.view
            repeat(30) { v.zoom(1.3f) }
            v.look(game.sim.w / 2, game.sim.h / 2)
            v.jump()
            frames(4)
            shot("${sized}65-country", menu = "none")
        }
        game.newMatch("country", "easy")
        game.attract = false
        game.setOpt(game.opt.copy(mini = true))
        frames(40)
        shot("${sized}66-country-battle")
        game.setOpt(game.opt.copy(mini = false))
        host.maps.delete(m)
        Data.forget(m.id)
        println("units in the editor and the huge map: ok")
    }
    if (args.firstOrNull() == "scenario") {
        frames(20)
        scenario()
        return
    }
    // only the fullest screens, to see how they fit another size: SHOT_W=640 ./gradlew :desktop:run
    // --args="screens"
    if (args.firstOrNull() == "screens") {
        host.playerName = "Ann"
        File("desktop/out/sizes").mkdirs()
        fun at(name: String, paused: Boolean = false, menu: String? = null) =
            shot("sizes/${wDp}x$hDp-$name", paused, menu)
        game.setOpt(game.opt.copy(auto = false))
        turn()
        game.attract = true
        for (m in
            listOf(
                "",
                "bots",
                "here",
                "campaign",
                "multi",
                "battles",
                "maps",
                "scenes",
                "settings",
                "help",
            )) at("menu-$m", menu = m)
        game.newMatch("crown", "easy")
        game.attract = false
        val hq = game.sim.s.ents.first { it.o == 0 && it.t == "hq" }
        val spots =
            (0 until game.sim.w * game.sim.h)
                .map { it % game.sim.w to it / game.sim.w }
                .filter { (x, y) ->
                    game.sim.tile(x, y) == Tile.OPEN && Hex.dist(x, y, hq.x, hq.y) >= 2
                }
                .sortedBy { (x, y) -> Hex.dist(x, y, hq.x, hq.y) }
        val gun = game.sim.spawn("spider", 0, spots[0].first, spots[0].second)
        game.sim.spawn("spider", 0, spots[1].first, spots[1].second)
        game.sim.occupancy()
        game.sim.refresh()
        game.setOpt(game.opt.copy(mini = true))
        turn()
        tapUnit(gun.id)
        frames(30)
        at("unit")
        for (i in 0..2) game.saveGroup(i)
        game.fireAtTile()
        at("unit-hint")
        game.closeMenu()
        game.selectKind()
        at("unit-group")
        game.setOpt(game.opt.copy(left = true))
        frames(1)
        at("left")
        game.setOpt(game.opt.copy(left = false))
        game.build()
        at("build")
        game.closeMenu()
        game.deselect()
        at("battle")
        at("pause", paused = true)
        at("pause-settings", paused = true, menu = "settings")
        game.newMission(io.github.lionblaze55.countermand.core.game.Campaign.MISSIONS[0])
        frames(5)
        at("mission")
        game.newMatch("crown", "easy")
        lose(0)
        game.execute()
        frames(340)
        at("result")
        val e = MapEdit.blank("My map", "desert", 21, 15)
        game.openEdit(e)
        frames(5)
        at("edit", menu = "edit")
        game.closeEdit()
        game.attract = true
        game.hostRoom("lan", "Ann")
        game.net {
            it.setMap("crown")
            for (i in 1..5) it.seat(i, "ai", "easy")
        }
        frames(5)
        at("room", menu = "multi")
        game.net {
            it.setMap("country")
            it.teams("far")
            it.move(0, 2)
        }
        frames(5)
        at("room-teams", menu = "multi")
        game.leaveNet()
        game.openEdit(SceneEdit(Data.map("s_causeway")))
        frames(25)
        at("edit-scene", menu = "edit")
        game.closeEdit()
        game.attract = true
        game.newMatch("fords", "easy")
        val z = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
        val f = game.sim.spawn("factory", 0, z % game.sim.w, z / game.sim.w)
        game.sim.occupancy()
        game.sim.refresh()
        turn()
        tapUnit(f.id)
        frames(20)
        at("vehicles")
        game.closeMenu()
        game.upgrades()
        frames(2)
        at("upgrades")
        return
    }

    // large pictures of two models with nothing behind them, for the app icon and the website
    // (tools/icon.py)
    // the small pictures for the lists come out whole whatever was drawn before them: on Linux the
    // buttons leave depth writing off, and they used to hide each other
    for (kind in Data.STRUCTURES + Data.VEHICLES + "hq") {
        gfx.gl.depthMask(true)
        val whole = game.view.portrait(kind, 0, 232, 192).count { it ushr 24 != 0 }
        gfx.gl.depthMask(false)
        val now = game.view.portrait(kind, 0, 232, 192).count { it ushr 24 != 0 }
        check(whole > 3000 && now > whole * 0.97) {
            "the picture of $kind has $now pixels and should have $whole"
        }
    }
    gfx.gl.depthMask(true)
    println("small pictures: ok")
    for (kind in listOf("tank", "hq")) {
        val n = 768
        val px = game.view.portrait(kind, 0, n, n)
        ImageIO.write(
            BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB).also {
                it.setRGB(0, 0, n, n, px, 0, n)
            },
            "png",
            File("desktop/out/model-$kind.png").also { it.parentFile.mkdirs() },
        )
    }
    // the score, to listen to: the planning loop, then the action loop coming up over it and dying
    // away again
    run {
        val calm = io.github.lionblaze55.countermand.core.audio.Music.calm()
        val heat = io.github.lionblaze55.countermand.core.audio.Music.heat()
        val rate = io.github.lionblaze55.countermand.core.audio.Sounds.RATE
        val n = rate * 44
        val out = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray())
            .putInt(36 + n * 2)
            .put("WAVEfmt ".toByteArray())
            .putInt(16)
            .putShort(1)
            .putShort(1)
            .putInt(rate)
            .putInt(rate * 2)
            .putShort(2)
            .putShort(16)
            .put("data".toByteArray())
            .putInt(n * 2)
        for (i in 0 until n) {
            val t = i.toFloat() / rate
            val h = ((t - 10f) / 2f).coerceIn(0f, 1f) * ((34f - t) / 4f).coerceIn(0f, 1f)
            val end = ((44f - t) / 2f).coerceIn(0f, 1f)
            out.putShort(
                ((calm[i % calm.size] * (1 - 0.3f * h) + heat[i % heat.size] * h * 0.9f) *
                        0.8f *
                        end)
                    .toInt()
                    .coerceIn(-32767, 32767)
                    .toShort()
            )
        }
        File("desktop/out").mkdirs()
        File("desktop/out/score-demo.wav").writeBytes(out.array())
    }
    run { // every sound effect once, a third of a second apart, to listen through
        val names = io.github.lionblaze55.countermand.core.audio.Sounds.names.toList()
        val all = names.map { io.github.lionblaze55.countermand.core.audio.Sounds.render(it) }
        val gap = io.github.lionblaze55.countermand.core.audio.Sounds.RATE / 3
        val n = all.sumOf { it.size + gap }
        val out = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        val rate = io.github.lionblaze55.countermand.core.audio.Sounds.RATE
        out.put("RIFF".toByteArray())
            .putInt(36 + n * 2)
            .put("WAVEfmt ".toByteArray())
            .putInt(16)
            .putShort(1)
            .putShort(1)
            .putInt(rate)
            .putInt(rate * 2)
            .putShort(2)
            .putShort(16)
            .put("data".toByteArray())
            .putInt(n * 2)
        for (a in all) {
            for (v in a) out.putShort(v)
            repeat(gap) { out.putShort(0) }
        }
        File("desktop/out/effects-demo.wav").writeBytes(out.array())
        println("effects demo: ${names.size} effects, ${n / rate} s")
    }
    game.attract = true
    frames(40)
    shot("0a-name-tag", menu = "")
    host.playerName = "Ann"
    shot("0-main-menu", menu = "")
    shot("0b-play-against-bots", menu = "bots")
    shot("0c-settings", menu = "settings")
    shot("0d-campaign", menu = "campaign")
    game.attract = false
    game.resetView()
    frames(60)
    frames(30)
    shot("1-start")
    // two fingers: twist a quarter turn and pinch out, then Reset view must bring both back
    fun twist(deg: Float, spread: Float) {
        val cx = w / 2f
        val cy = h / 2f
        game.pointerDown(1, cx - 150, cy)
        game.pointerDown(2, cx + 150, cy)
        for (i in 1..20) {
            val a = Math.toRadians((deg * i / 20).toDouble())
            val r = 150 * (1 + (spread - 1) * i / 20)
            val dx = (Math.cos(a) * r).toFloat()
            val dy = (Math.sin(a) * r).toFloat()
            game.pointerMove(1, cx - dx, cy - dy)
            game.pointerMove(2, cx + dx, cy + dy)
        }
        game.pointerUp(2, 0f, 0f)
        game.pointerUp(1, 0f, 0f)
        frames(40)
    }
    check(!game.hud.viewMoved) { "the view starts out as moved" }
    twist(90f, 0.6f)
    check(game.hud.viewMoved) { "a twist did not register" }
    shot("1b-twisted")
    game.resetView()
    frames(60)
    check(!game.hud.viewMoved) { "Reset view did not bring the view back" }
    twist(8f, 1f)
    check(!game.hud.viewMoved) { "a small twist should not turn the view" }
    twist(25f, 1f)
    check(game.hud.viewMoved) { "a 25 degree twist should stay" }
    game.resetView()
    frames(60)
    check(!game.hud.viewMoved) { "second reset failed" }
    println("twist and reset view: ok")

    // build a factory on a free pad
    game.build()
    frames(1)
    println(
        "menu: " +
            game.hud.menu.joinToString { "${it.name} ${it.cost}${if (it.enabled) "" else " (no)"}" }
    )
    game.choose("factory")
    shot("2-pick-a-pad")
    val pad =
        sim.map.zone.keys
            .sorted()
            .map { intArrayOf(it % sim.w, it / sim.w) }
            .first { sim.canPlace(0, "factory", it[0], it[1]) }
    val before = game.hud.energy
    tapTile(pad[0], pad[1])
    check(game.hud.energy < before) { "tapping a pad did not place the factory" }
    shot("3-factory-planned")
    turn()
    shot("4-turn-2")
    // tap the factory, order tanks for three turns
    repeat(3) {
        tapUnit(mine("factory").first().id)
        check(game.hud.menuTitle == "Build a vehicle") {
            "tapping the factory did not open its list"
        }
        game.choose("tank")
        if (it == 0) shot("5-tank-ordered")
        turn()
    }
    println("tanks: ${mine("tank").size}")
    // a drone and its orbital strike: the Special button aims, a tap inside the outline sets it,
    // and the turn charges for it
    val played = ArrayList<String>()
    game.sound = { n, _, _ -> played.add(n) }
    while (game.hud.energy < 100) turn()
    tapUnit(mine("factory").first().id)
    val eb = game.hud.energy
    game.choose("drone")
    frames(1)
    check(game.hud.energy == eb - 100) { "the drone was not ordered" }
    turn()
    turn()
    val drone = mine("drone").firstOrNull() ?: error("no drone was built")
    tapUnit(drone.id)
    check(game.hud.sel?.name == "Drone") { "tapping the drone selected ${game.hud.sel?.name}" }
    check(game.hud.canSpecial) { "the drone's special is not offered" }
    while (game.hud.energy < Data.ORBITAL.cost) turn()
    game.deselect()
    frames(1)
    tapUnit(drone.id)
    check(game.hud.sel?.name == "Drone" && game.hud.canSpecial) {
        "after waiting for energy: selected ${game.hud.sel?.name}, special ${game.hud.canSpecial}, energy ${game.hud.energy}"
    }
    val e0 = game.hud.energy
    game.special()
    frames(2)
    check(game.hud.specialOn && game.hud.hint.startsWith("Tap a tile")) {
        "Special did not start aiming"
    }
    shot("5b-aiming")
    tapTile(drone.x + 2, drone.y)
    check(game.hud.energy == e0 - Data.ORBITAL.cost) {
        "setting the strike did not cost ${Data.ORBITAL.cost} (${e0} to ${game.hud.energy})"
    }
    shot("5c-strike-set")
    turn()
    check("orbital" in played) { "no orbital strike went off: $played" }
    println("orbital strike: ok; sounds this turn: ${played.distinct().sorted()}")
    // send the first tank towards the middle of the map by tapping it and then a tile; the others
    // by dragging
    val tanks = mine("tank")
    check(tanks.isNotEmpty()) { "no tanks were built" }
    tapUnit(tanks[0].id)
    check(game.hud.sel?.name == "Walker Tank") { "tapping a tank did not select it" }
    val mid = intArrayOf(sim.w / 2, sim.h / 2)
    tapTile(mid[0], mid[1])
    check(game.hud.hasOrder) { "tapping a tile did not order the tank there" }
    shot("6-tank-ordered")
    // stops: with Stops on, a second tile is added to the path instead of replacing it. Then all
    // tanks at once, saved as group 1
    game.addStop()
    frames(1)
    tapTile(mid[0] + 2, mid[1] - 1)
    check(game.hud.stops == 2) { "the second tile was not added as a stop: ${game.hud.stops}" }
    game.addStop()
    tapTile(mid[0], mid[1])
    check(game.hud.stops == 1) { "with Stops off a tap should replace the path: ${game.hud.stops}" }
    game.selectKind()
    frames(1)
    check(game.hud.picked == tanks.size) {
        "All did not pick every tank: ${game.hud.picked} of ${tanks.size}"
    }
    val dry = Hex.around(mid[0], mid[1]).first { sim.tile(it[0], it[1]) == Tile.OPEN }
    tapTile(dry[0], dry[1])
    frames(1)
    check(!game.hud.alert && game.hud.idle == 0) {
        "an order to the whole group left ${game.hud.idle} without one: '${game.hud.hint}'"
    }
    game.saveGroup(0)
    game.deselect()
    frames(1)
    check(game.hud.groups[0] == tanks.size && game.hud.picked == 0) {
        "the group was not saved: ${game.hud.groups}"
    }
    game.pickGroup(0)
    frames(1)
    check(game.hud.picked == tanks.size) { "picking group 1 did not pick it: ${game.hud.picked}" }
    shot("6b-group")
    println("stops and groups: ok")
    repeat(6) {
        turn()
        if (it == 2) shot("7-on-the-way")
    }
    shot("8-later")
    game.zoom(2.2f)
    frames(60)
    shot("9-zoomed-out")
    game.zoom(0.45f)
    frames(60)
    game.build()
    shot("10-build-list")
    game.closeMenu()
    shot("11-menu", paused = true)
    shot("11a-menu-settings", paused = true, menu = "settings")
    game.setOpt(game.opt.copy(mini = true, bars = true))
    frames(2)
    check(game.hud.dots.isNotEmpty()) { "the overview map has nothing on it" }
    shot("11b-overview-map")
    game.setOpt(game.opt.copy(mini = false, bars = false))
    frames(1)
    fake.release =
        Release(
            "9.9.9",
            "• An example of release notes.\n• Shown when a newer version is out.",
            "",
            5_400_000,
        )
    shot("12-update")
    fake.release = null
    // the campaign's first mission: the guide says what to do, and moves on when it has been done
    game.newMission(io.github.lionblaze55.countermand.core.game.Campaign.MISSIONS[0])
    frames(30)
    check(game.hud.guideAt.startsWith("1 of")) {
        "the guide did not start at its first step: '${game.hud.guideAt}'"
    }
    shot("13-mission")
    game.build()
    game.choose("factory")
    val spot = game.sim.map.zone.entries.first { it.value == ("hq" to 0) }.key
    tapTile(spot % game.sim.w, spot / game.sim.w)
    check(game.hud.guideAt.startsWith("2 of")) {
        "planning a factory did not move the guide on: '${game.hud.guideAt}' ${game.hud.hint}"
    }
    shot("14-mission-step-2")
    println("mission guide: ok")
    // the map editor: paint a wall of cliff with one stroke, see the problem it causes, take it
    // back, save
    val draft = MapEdit.blank("My map", "desert", 21, 15)
    game.openEdit(draft)
    frames(20)
    shot("15-editor", menu = "edit")
    check(game.hud.edit?.problems?.isEmpty() == true) {
        "a blank map should be playable: ${game.hud.edit?.problems}"
    }
    game.editBrush('#')
    val a = game.view.project(wx(Hex.planeX(10, 0)), 0f, wx(Hex.planeY(0)))
    val b = game.view.project(wx(Hex.planeX(10, 14)), 0f, wx(Hex.planeY(14)))
    game.pointerDown(1, a[0], a[1])
    for (i in 1..60) game.pointerMove(
        1,
        a[0] + (b[0] - a[0]) * i / 60f,
        a[1] + (b[1] - a[1]) * i / 60f,
    )
    frames(1)
    shot("16-editor-painting", menu = "edit")
    game.pointerUp(1, b[0], b[1])
    frames(2)
    check(game.hud.edit!!.problems.any { "cannot get" in it }) {
        "a wall across the map should cut the bases off: ${game.hud.edit!!.problems} ${draft.count('#')}"
    }
    shot("17-editor-wall", menu = "edit")
    game.editUndo()
    frames(2)
    check(game.hud.edit!!.problems.isEmpty() && draft.count('#') == 0) {
        "undo did not take the wall back"
    }
    game.editBrush('t')
    tapTile(8, 5)
    frames(2)
    check(draft.at(8, 5) == 't') { "a tap did not paint trees" }
    game.editMirror()
    game.editBrush('~')
    tapTile(4, 3)
    frames(2)
    val far = draft.opposite(4, 3)
    check(draft.at(4, 3) == '~' && draft.at(far[0], far[1]) == '~') {
        "Mirror did not paint the opposite tile"
    }
    game.editMirror()
    shot("17b-editor-mirror", menu = "edit")
    // other kinds of land painted onto a desert map: a patch of ice with its trees, and a strip of
    // jungle
    game.editBrush('t')
    tapTile(9, 6)
    tapTile(10, 8)
    game.editBrush('i')
    for (y in 5..9) for (x in 8..12) tapTile(x, y)
    game.editBrush('j')
    for (x in 13..17) for (y in 10..12) tapTile(x, y)
    game.editBrush('t')
    tapTile(15, 11)
    check(
        draft.landAt(10, 7) == 'i' &&
            draft.landAt(15, 11) == 'j' &&
            game.sim.map.land(7 * draft.w + 10) == "ice"
    ) {
        "painting land did not take"
    }
    frames(4)
    shot("17c-editor-land", menu = "edit")
    // lava beside water on a desert map, and in the pits of a station
    game.editBrush('~')
    for (y in 2..4) for (x in 10..12) tapTile(x, y)
    game.editBrush(MapEdit.LAVA)
    for (y in 2..4) for (x in 13..15) tapTile(x, y)
    for (y in 11..13) tapTile(5, y)
    frames(4)
    check(game.sim.map.lava(3 * draft.w + 14) && !game.sim.map.lava(3 * draft.w + 11)) {
        "lava and water are not told apart"
    }
    shot("17d-editor-lava", menu = "edit")
    val deck = MapEdit.from(Data.map("keep"), "Deck")
    game.openEdit(deck)
    game.editBrush(MapEdit.LAVA)
    frames(20)
    for ((k, t) in game.sim.map.t.withIndex()) if (t == Tile.WATER) tapTile(k % deck.w, k / deck.w)
    for (x in 9..11) tapTile(x, 5)
    frames(20)
    shot("17e-editor-deck", menu = "edit")
    check(game.sim.map.t.indices.any { game.sim.map.lava(it) }) { "no lava on a station" }
    game.openEdit(draft)
    frames(4)
    Data.register(host.maps.save(draft))
    shot("18-editor-list", menu = "maps")
    game.tryEdit()
    frames(10)
    check(game.hud.edit == null && game.hud.energy > 0) {
        "trying the map out did not start a battle"
    }
    turn()
    game.backToEdit()
    frames(2)
    check(game.hud.edit != null) { "did not get back to the editor" }
    game.closeEdit()
    frames(2)
    println("map editor: ok")
    scenario()
    // multiplayer on this machine: this game hosts on the local network, a second player joins from
    // another thread\'s session, and two turns are played
    game.attract = true
    shot("19-multiplayer", menu = "multi")
    game.hostRoom("lan", "Ann")
    frames(5)
    check(game.hud.net?.state == "online") { "hosting did not come up: ${game.hud.net}" }
    val gid = io.github.lionblaze55.countermand.core.net.Net.newId()
    val guest =
        io.github.lionblaze55.countermand.core.net.Session(
            io.github.lionblaze55.countermand.core.net.LanGuest("127.0.0.1", gid),
            gid,
            "Ben",
        )
    var gsim: io.github.lionblaze55.countermand.core.sim.Sim? = null
    var gturns = 0
    guest.onStart = { cfg, _ -> gsim = io.github.lionblaze55.countermand.core.sim.Sim.create(cfg) }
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
        guest.lock(io.github.lionblaze55.countermand.core.sim.Orders())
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
        io.github.lionblaze55.countermand.core.game
            .Battles(File(host.saveDir, "battles"))
            .list()
            .map { it.copy(at = 0) } == game.hud.battles.map { it.copy(at = 0) }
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
    // against bots it is the same list and the same Continue
    game.newMatch("gulch", "easy")
    frames(3)
    check(game.hud.battles.none { it.name == "Copper Gulch" }) {
        "a battle where nothing happened yet is in the list"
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
    game.newMission(io.github.lionblaze55.countermand.core.game.Campaign.MISSIONS[0])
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
    println("saved battles, continuing and replays: ok")
    // --- the less common orders. Fire at a tile: artillery takes a tile in reach, and one out of
    // reach is refused
    game.newMatch("fords", "easy")
    val hq = game.sim.s.ents.first { it.o == 0 && it.t == "hq" }
    val spots =
        (0 until game.sim.w * game.sim.h)
            .map { it % game.sim.w to it / game.sim.w }
            .filter { (x, y) -> game.sim.tile(x, y) == Tile.OPEN }
            .sortedBy { (x, y) -> Hex.dist(x, y, hq.x, hq.y) }
            .filter { (x, y) -> Hex.dist(x, y, hq.x, hq.y) >= 2 }
    val gun = game.sim.spawn("spider", 0, spots[0].first, spots[0].second)
    val t1 = game.sim.spawn("tank", 0, spots[1].first, spots[1].second)
    val t2 = game.sim.spawn("tank", 0, spots[2].first, spots[2].second)
    game.sim.occupancy()
    game.sim.refresh()
    frames(90)
    check(game.hud.idle == 3) { "three vehicles have no orders: ${game.hud.idle}" }
    game.nextIdle()
    frames(40)
    check(game.hud.sel?.mine == true && game.hud.picked == 1) {
        "the next vehicle without orders was not picked"
    }
    game.deselect()
    frames(1)
    tapUnit(gun.id)
    check(game.hud.canFire) { "artillery should be able to fire at a tile: ${game.hud.sel?.name}" }
    game.fireAtTile()
    frames(2)
    check(game.hud.fireOn && "red outline" in game.hud.hint) { "picking the tile did not start" }
    val rng = game.sim.stats(gun).w!!
    val mark =
        spots.first { (x, y) ->
            Hex.dist(x, y, gun.x, gun.y) in rng.min..rng.range &&
                at(x, y).let { it[0] in 200f..w - 200f && it[1] in 140f..h - 200f }
        }
    tapTile(mark.first, mark.second)
    check(game.hud.idle == 2 && game.hud.fireOn && game.hud.hint == "") {
        "the tile was not taken: ${game.hud.idle} ${game.hud.hint}"
    }
    shot("25-fire-at-tile")
    // the box picks what is inside it
    game.boxSelect()
    val a1 = game.view.screen(t1.id)!!
    val a2 = game.view.screen(t2.id)!!
    game.pointerDown(1, minOf(a1[0], a2[0]) - 50, minOf(a1[1], a2[1]) - 50)
    game.pointerMove(1, maxOf(a1[0], a2[0]) + 50, maxOf(a1[1], a2[1]) + 50)
    frames(1)
    check(game.hud.box != null) { "the box is not drawn" }
    shot("26-box")
    game.pointerUp(1, maxOf(a1[0], a2[0]) + 50, maxOf(a1[1], a2[1]) + 50)
    frames(1)
    check(game.hud.picked >= 2 && !game.hud.boxing) { "the box picked ${game.hud.picked}" }
    // a stop of a path is moved by dragging it, and the label says so
    game.deselect()
    tapUnit(t1.id)
    val farOnes =
        spots.filter { (x, y) ->
            game.sim.s.ents.none { e ->
                game.view.screen(e.id)?.let { q ->
                    kotlin.math.hypot(q[0] - at(x, y)[0], q[1] - at(x, y)[1]) <
                        maxOf(q[2], 40f) + 10f
                } == true
            } &&
                Hex.dist(x, y, t1.x, t1.y) in 3..5 &&
                at(x, y).let { it[0] in 250f..w - 250f && it[1] in 160f..h - 220f }
        }
    tapTile(farOnes[0].first, farOnes[0].second)
    val to =
        farOnes.first { Hex.dist(it.first, it.second, farOnes[0].first, farOnes[0].second) >= 2 }
    val p0 = at(farOnes[0].first, farOnes[0].second)
    val p1 = at(to.first, to.second)
    game.pointerDown(1, p0[0], p0[1])
    game.pointerMove(1, (p0[0] + p1[0]) / 2, (p0[1] + p1[1]) / 2)
    game.pointerMove(1, p1[0], p1[1])
    frames(1)
    check(game.hud.tip?.text == "Move this stop") { "the label says ${game.hud.tip}" }
    shot("27-moving-a-stop")
    game.pointerUp(1, p1[0], p1[1])
    frames(1)
    check(game.hud.tip == null) { "the label stayed" }
    turn()
    val moved = game.sim.byId[t1.id]!!
    check(
        Hex.dist(moved.x, moved.y, to.first, to.second) <
            Hex.dist(moved.x, moved.y, farOnes[0].first, farOnes[0].second) + 2
    ) {
        "the tank did not go to where the stop was moved"
    }
    check(game.sim.byId[gun.id]!!.g == null || game.hud.turn == 2) { "" }
    // two people on one device: each plans unseen, and one turn plays out with both plans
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
    planning()
    // allies see each other's new vehicles and where they are off to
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
    // a space station has stars under it, and on High everything that shines glows
    game.newMatch("keep", "easy")
    frames(20)
    game.zoom(1.7f)
    frames(60)
    shot("30-station")
    println("fire at a tile, the box, moving a stop, one device for two and the rest: ok")
    // losing the headquarters ends the battle
    game.newMatch("fords", "easy")
    frames(5)
    lose(0)
    game.execute()
    frames(120)
    check(game.hud.result == "You lost") {
        "losing the headquarters did not end the battle: '${game.hud.result}'"
    }
    shot("23-resigned")
    // a planning timer of two seconds: the clock counts down, and when it is up the turn runs by
    // itself
    game.newMatch("fords", "easy", Rules(plan = 2))
    frames(20)
    check(game.hud.planLeft in 1..2) { "the planning clock is not running: ${game.hud.planLeft}" }
    shot("24-planning-timer")
    frames(130)
    check(game.hud.phase == "Combat" || game.hud.turn == 2) {
        "the turn did not start when the planning time ran out: ${game.hud.phase}, turn ${game.hud.turn}"
    }
    game.newMatch("fords", "easy", Rules())
    frames(200)
    check(game.hud.planLeft == -1 && game.hud.turn == 1) { "without a timer the game should wait" }
    println("losing and the planning timer: ok")
    walk(walker())
    walkScenes(walker())
}
