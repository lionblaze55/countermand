// What every check works with: the real game drawing off-screen, and a player's fingers.
package io.github.lionblaze55.countermand.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.setUp
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.desk.portrait
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.Nav
import io.github.lionblaze55.countermand.ui.Portraits
import io.github.lionblaze55.countermand.ui.UpdateView
import io.github.lionblaze55.countermand.ui.Volumes
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import org.jetbrains.skia.EncodedImageFormat

// a phone held sideways: 800 x 360 dp at 2 pixels per dp. SHOT_W / SHOT_H (in dp) try other screens
internal const val DENSITY = 2f
internal val wDp = (System.getenv("SHOT_W") ?: "800").toInt()
internal val hDp = (System.getenv("SHOT_H") ?: "360").toInt()

/** An updater that only pretends, for the pictures. */
internal class FakeUpdates(override var release: Release? = null) : UpdateView {
    override val progress: Float? = null
    override val message = ""
    override val checking = false
    override val auto = true

    override fun setAutomatic(on: Boolean) {}

    override fun check(manual: Boolean) {}

    override fun later() {}

    override fun install() {}
}

/** A game, its screens and a player's fingers, without a phone. Every check gets a fresh one. */
internal class Bench(private val gfx: Headless, val density: Float = DENSITY) {
    val w = gfx.w
    val h = gfx.h
    // the same battle every time, so the checks mean something
    val game = GameScreen(gfx.gl, "fords", "easy", 2, seed = 11L)
    private val portraits = Portraits(::portrait)
    val updates = FakeUpdates()
    val host = FakeHost()

    init {
        game.view.screenFbo = gfx.target
        game.resize(w, h)
    }

    fun close() = game.view.dispose()

    fun frames(n: Int, dt: Float = 0.016f) {
        repeat(n) {
            gfx.bindTarget()
            game.frame(dt)
        }
    }

    /** What the screens need from the phone or computer they run on. */
    internal inner class FakeHost : Host {
        override val version = "preview"
        override val updates: UpdateView = this@Bench.updates
        override val font =
            FontFamily(
                Font(File("shared/src/main/assets/fonts/Saira-Medium.ttf"), FontWeight.Medium),
                Font(File("shared/src/main/assets/fonts/Saira-Bold.ttf"), FontWeight.Bold),
            )

        override fun game(f: (GameScreen) -> Unit) = f(game)

        override fun hud(): Hud? = game.hud

        override val volumes =
            object : Volumes {
                override var master = 1f
                override var music = 0.6f
                override var effects = 0.8f

                override fun changed() {}
            }

        /** Told of every sound the buttons ask for. */
        var heard: (String) -> Unit = {}

        override fun sound(name: String) = heard(name)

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
        override val saveFile: ((String, String, (String) -> Unit) -> Unit) = { name, text, done ->
            sentOut = text
            done("Exported $name.")
        }
        override val openFile: (((String) -> Boolean, (String?) -> Unit) -> Unit) = { right, done ->
            done(sentOut.takeIf { it != "" && right(it) })
        }
        override val saveDir = Files.createTempDirectory("countermand-data").toFile()
        override val maps = MapStore(Files.createTempDirectory("countermand-maps").toFile())

        override fun picture(kind: String): ImageBitmap? = portraits.of(game, kind)
    }

    /** The screens, drawn by the same code the phone runs. */
    private fun overlay(paused: Boolean, menu: String? = null): BufferedImage {
        val nav =
            Nav(if (menu == "edit") "edit" else if (menu != null && !paused) "menu" else "play")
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

    /** Saves the board with [over] laid on it. */
    fun keep(name: String, over: BufferedImage) {
        val file = File("desktop/out/$name.png")
        gfx.save(file)
        val board = ImageIO.read(file)
        val g = board.createGraphics()
        g.drawImage(over, 0, 0, null)
        g.dispose()
        ImageIO.write(board, "png", file)
    }

    // pictures of another size of screen are kept apart
    val sized =
        if (System.getenv("SHOT_W") != null) {
            File("desktop/out/sizes").mkdirs()
            "sizes/${wDp}x$hDp-"
        } else ""

    /** A picture of the game as it is now: in the battle, paused, or on a page of the menu. */
    fun shot(name: String, paused: Boolean = false, menu: String? = null) {
        game.hold = paused
        if (menu == "bots" || menu == "here") {
            game.setUp("Ann", menu == "here")
        }
        frames(1)
        game.hold = false
        keep(name, overlay(paused, menu))
        println(
            "$name: turn ${game.hud.turn}, energy ${game.hud.energy}, ${game.sim.s.ents.size} units, menu '${game.hud.menuTitle}' hint '${game.hud.hint}'"
        )
    }

    fun tap(x: Float, y: Float) {
        game.pointerDown(1, x, y)
        game.pointerUp(1, x, y)
        frames(1)
    }

    fun tapTile(x: Int, y: Int) {
        val p = at(x, y)
        tap(p[0], p[1])
    }

    fun tapUnit(id: Int) {
        val p = game.view.screen(id) ?: error("unit $id is not drawn")
        tap(p[0], p[1])
    }

    /** Executes the orders and waits until the turn has played out. */
    fun turn() {
        game.execute()
        frames(1, 0.1f)
        turnEnd()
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

    fun mine(kind: String) = game.sim.s.ents.filter { it.o == 0 && it.t == kind }

    /** Where a tile is on the screen. */
    fun at(x: Int, y: Int) = game.view.project(wx(Hex.planeX(x, y)), 0f, wx(Hex.planeY(y)))
}
