/*
 * What the walks through the screens are made of: one set of screens kept open from start to finish, and
 * ways to find a button by the words on it, press it as a finger does, and wait for what should come.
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
import io.github.lionblaze55.countermand.core.game.forget
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.LocalProbe
import io.github.lionblaze55.countermand.ui.Nav
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal class Walker(private val bench: Bench) {
    val w = bench.w
    val h = bench.h
    val density = bench.density
    val host: Host = bench.host
    val game = bench.game
    val probe = java.util.LinkedHashMap<Any, Pair<String, Rect>>()
    val nav = Nav("menu")

    init {
        game.leaveNet()
        game.hud.battles.forEach { game.forget(it.id) }
        game.attract = true
        frames(2)
        host.playerName = ""
    }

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

    init {
        game.setOpt(game.opt.copy(mini = false))
        File(host.saveDir, "options.json").writeText("{\"quality\":2,\"mini\":true}")
        game.attract = false
    }

    private val scene =
        ImageComposeScene(w, h, Density(density), coroutineContext = MainThread) {
            CompositionLocalProvider(LocalProbe provides probe) { GameUi(late, nav) }
        }
    private var t = 0L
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

    /** The screens over the board, kept as a picture. */
    fun shot(name: String) {
        step(16)
        val png = scene.render(t).encodeToData()!!.bytes
        bench.keep("${bench.sized}walk-$name", ImageIO.read(ByteArrayInputStream(png)))
    }

    /** The last map or scenario sent out. */
    fun sentOut() = bench.host.sentOut

    fun frames(n: Int) = bench.frames(n)

    fun close() = scene.close()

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

    /** A tap on a tile of the board, where no button is over it. */
    fun tapTile(x: Int, y: Int) {
        val p = game.view.project(wx(Hex.planeX(x, y)), 0f, wx(Hex.planeY(y)))
        game.pointerDown(1, p[0], p[1])
        frames(1)
        game.pointerUp(1, p[0], p[1])
        step(4)
    }

    /** Type on the keyboard, into whatever box is open for it. */
    fun type(keys: String) {
        for (k in keys) {
            bench.host.typer?.invoke(k)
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

    /** The game comes up, a moment after the screens. */
    fun start() {
        step(8)
        up = true
        until(
            "the game was not told where its things are kept, or that the main menu is up, because it came up after the screens"
        ) {
            game.opt.mini && game.attract
        }
        game.setOpt(game.opt.copy(mini = false))
        step(4)
    }

    /** Slides a row of pictures until one with these words is in view. */
    fun reachAcross(text: String) {
        var n = 0
        while (!sees(text) && n++ < 20) {
            scene.sendPointerEvent(
                PointerEventType.Scroll,
                Offset(w / 2f, h * 0.5f),
                scrollDelta = Offset(2f, 0f),
            )
            step(3)
        }
        step(20)
    }

    fun menu() {
        until("the main menu did not come back") {
            nav.screen == "menu" && nav.panel == "" && sees("Play against bots")
        }
    }
}
