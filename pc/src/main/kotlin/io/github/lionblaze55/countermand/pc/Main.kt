/*
 * Countermand on Linux: opens the window and runs the loop.
 *
 * Everything happens on the main thread, once per screen refresh: read the mouse and keyboard, run what was
 * posted to the UI, draw the game, draw the buttons and panels over it, show the result.
 *
 * The window asks for X11 (through XWayland on Wayland desktops), because that's the only kind of OpenGL ES
 * window the screens' drawing library accepts.
 *
 * Mouse: the left button does what a finger does (click to select and order, drag from a unit to send it, drag
 * the ground to move the view). The wheel zooms, dragging with the right button turns the view.
 * Keys: Space or Enter executes the turn, B build, U upgrade, S special, Backspace or Z undo, R resets the
 * view, arrows move it, + and - zoom, Q and E turn it, Esc closes what is open or opens the menu, F11 full screen.
 */
package io.github.lionblaze55.countermand.pc

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.away
import io.github.lionblaze55.countermand.core.game.back
import io.github.lionblaze55.countermand.core.game.boxSelect
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.changeOrders
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.fireAtTile
import io.github.lionblaze55.countermand.core.game.home
import io.github.lionblaze55.countermand.core.game.mark
import io.github.lionblaze55.countermand.core.game.nextIdle
import io.github.lionblaze55.countermand.core.game.nextSpeed
import io.github.lionblaze55.countermand.core.game.panView
import io.github.lionblaze55.countermand.core.game.pickGroup
import io.github.lionblaze55.countermand.core.game.pointerCancel
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.saveGroup
import io.github.lionblaze55.countermand.core.game.selectArmy
import io.github.lionblaze55.countermand.core.game.special
import io.github.lionblaze55.countermand.core.game.stop
import io.github.lionblaze55.countermand.core.game.stopReplay
import io.github.lionblaze55.countermand.core.game.takeOver
import io.github.lionblaze55.countermand.core.game.turnView
import io.github.lionblaze55.countermand.core.game.upgrades
import io.github.lionblaze55.countermand.core.game.zoom
import io.github.lionblaze55.countermand.core.game.zoomAt
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.desk.portrait
import io.github.lionblaze55.countermand.gl.LwjglGl
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.Nav
import io.github.lionblaze55.countermand.ui.Portraits
import io.github.lionblaze55.countermand.ui.UpdateView
import io.github.lionblaze55.countermand.ui.Volumes
import java.awt.image.BufferedImage
import java.io.File
import java.util.prefs.Preferences
import kotlin.math.pow
import org.lwjgl.glfw.GLFW.*
import org.lwjgl.glfw.GLFWErrorCallback
import org.lwjgl.opengles.GLES
import org.lwjgl.opengles.GLES30
import org.lwjgl.system.MemoryUtil.NULL

fun main() {
    val win = openWindow()
    MainThread.takeOver()

    val prefs = Preferences.userRoot().node("countermand")
    var typed: ((Char) -> Unit)? = null // the text box that is open, if any
    val sound = PcSound()
    val target = GameTarget()
    val w = IntArray(1)
    val h = IntArray(1)
    glfwGetFramebufferSize(win, w, h)
    target.size(w[0], h[0])
    val game = GameScreen(LwjglGl(), quality = 2)
    game.view.screenFbo = target.framebuffer
    game.slop = 6f
    var quitting = false
    val version = System.getProperty("jpackage.app-version") ?: "from source"
    val updater = PcUpdater.home()?.let { PcUpdater(it, version, MainThread) { quitting = true } }
    val nav = Nav()
    val portraits = Portraits(::portrait)
    val host =
        object : Host {
            override val version = version
            override val font =
                FontFamily(
                    Font("fonts/Saira-Medium.ttf", FontWeight.Medium),
                    Font("fonts/Saira-Bold.ttf", FontWeight.Bold),
                )
            override val updates: UpdateView? = updater

            override fun game(f: (GameScreen) -> Unit) = f(game)

            override fun hud(): Hud? = game.hud

            override fun picture(kind: String): ImageBitmap? = portraits.of(game, kind)

            override val volumes =
                object : Volumes {
                    override var master by mutableFloatStateOf(prefs.getFloat("volMaster", 1f))
                    override var music by mutableFloatStateOf(prefs.getFloat("volMusic", 0.6f))
                    override var effects by mutableFloatStateOf(prefs.getFloat("volEffects", 0.8f))

                    override fun changed() {
                        prefs.putFloat("volMaster", master)
                        prefs.putFloat("volMusic", music)
                        prefs.putFloat("volEffects", effects)
                        sound.effectsVolume = master * effects
                        sound.musicVolume = master * music
                    }
                }

            override fun sound(name: String) = sound.play(name, 0f, 1f)

            override val saveDir =
                java.io.File(System.getProperty("user.home"), ".local/share/countermand")
            override val maps =
                io.github.lionblaze55.countermand.core.game.MapStore(
                    java.io.File(System.getProperty("user.home"), ".local/share/countermand/maps")
                )
            override var playerName: String
                get() = prefs.get("name", "")
                set(v) {
                    prefs.put("name", v)
                }

            override val typing: ((((Char) -> Unit)?) -> Unit) = { typed = it }
            override var cleared: Int
                get() = prefs.getInt("cleared", 0)
                set(v) {
                    prefs.putInt("cleared", v)
                }

            override val quit: (() -> Unit) = { quitting = true }
            // maps go out to a folder in the home directory, and the newest file there is the one
            // brought in: there is no file chooser here to ask with
            val shared = java.io.File(System.getProperty("user.home"), "Countermand maps")
            override val mapsHint =
                "Exports go to ${shared.path}. To import a file, put it there: the newest one of the right kind is taken."
            override val fullscreen
                get() = glfwGetWindowMonitor(win) != NULL

            override fun fullscreen(on: Boolean) {
                if (on != fullscreen) toggleFullscreen(win)
            }

            override val saveFile: ((String, String, (String) -> Unit) -> Unit) =
                { name, text, done ->
                    done(
                        runCatching {
                                shared.mkdirs()
                                val f =
                                    java.io.File(
                                        shared,
                                        name
                                            .filter { it.isLetterOrDigit() || it in " _-" }
                                            .trim()
                                            .ifEmpty { "map" } + ".countermand.txt",
                                    )
                                f.writeText(text)
                                "Exported to ${f.path}"
                            }
                            .getOrElse { "The file could not be written to ${shared.path}" }
                    )
                }
            override val openFile: (((String) -> Boolean, (String?) -> Unit) -> Unit) =
                { right, done ->
                    done(
                        runCatching {
                                shared
                                    .listFiles { f -> f.isFile && f.length() < 8_000_000 }
                                    ?.sortedByDescending { it.lastModified() }
                                    ?.firstNotNullOfOrNull { f -> f.readText().takeIf(right) }
                            }
                            .getOrNull()
                    )
                }
        }
    host.volumes.changed()
    game.sound = sound::play
    var scale = 1f // game picture pixels per window pixel
    val ui =
        UiLayer(MainThread) {
            GameUi(host, nav) {
                // the board, behind the buttons: whatever the mouse does that no button took
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        awaitPointerEventScope {
                            var left = false
                            var turning = false
                            var lastX = 0f
                            var dragged = 0f
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.first()
                                val x = c.position.x * scale
                                val y = c.position.y * scale
                                when (e.type) {
                                    PointerEventType.Press -> {
                                        if (e.buttons.isPrimaryPressed && !left) {
                                            left = true
                                            game.pointerDown(1, x, y)
                                        }
                                        if (e.buttons.isSecondaryPressed) {
                                            turning = true
                                            lastX = x
                                            dragged = 0f
                                        }
                                    }
                                    PointerEventType.Move -> {
                                        if (left) game.pointerMove(1, x, y)
                                        if (turning) {
                                            dragged += kotlin.math.abs(x - lastX)
                                            game.turnView((x - lastX) * 0.006f)
                                            lastX = x
                                        }
                                    }
                                    PointerEventType.Release -> {
                                        if (left && !e.buttons.isPrimaryPressed) {
                                            left = false
                                            game.pointerUp(1, x, y)
                                        }
                                        if (turning && !e.buttons.isSecondaryPressed) {
                                            turning = false
                                            if (dragged < 6f * scale) game.back()
                                        }
                                    } // a right click that turned nothing puts away what is open
                                    PointerEventType.Scroll ->
                                        game.zoomAt(1.12f.pow(c.scrollDelta.y), x, y)
                                    PointerEventType.Exit ->
                                        if (left) {
                                            left = false
                                            game.pointerCancel()
                                        }
                                }
                            }
                        }
                    }
                )
            }
        }
    glfwSetCursorPosCallback(win) { _, x, y -> ui.mouseMoved(x, y) }
    glfwSetMouseButtonCallback(win) { _, button, action, _ ->
        ui.mouseButton(button, action == GLFW_PRESS)
    }
    glfwSetScrollCallback(win) { _, x, y -> ui.scrolled(x, y) }
    val held = HashSet<Int>()
    // while a text box is open, the keyboard types into it and does nothing else (Esc still closes)
    glfwSetCharCallback(win) { _, code -> if (code in 32..0xFFFF) typed?.invoke(code.toChar()) }
    glfwSetKeyCallback(win) { _, key, _, action, _ ->
        typed?.let { box ->
            if (key != GLFW_KEY_ESCAPE) {
                if (action != GLFW_RELEASE)
                    when (key) {
                        GLFW_KEY_BACKSPACE -> box('\b')
                        GLFW_KEY_ENTER,
                        GLFW_KEY_KP_ENTER -> box('\n')
                    }
                return@glfwSetKeyCallback
            }
        }
        if (action == GLFW_RELEASE) held.remove(key) else held.add(key)
        if (action == GLFW_PRESS)
            when (key) {
                GLFW_KEY_F11 -> toggleFullscreen(win)
                GLFW_KEY_ESCAPE ->
                    if (!nav.back()) {
                        if (nav.screen == "edit") nav.backs++
                        else if (nav.screen == "play" && !game.back()) nav.paused = true
                    }
                else ->
                    if (nav.screen == "play" && !nav.paused)
                        when (key) {
                            GLFW_KEY_SPACE,
                            GLFW_KEY_ENTER,
                            GLFW_KEY_KP_ENTER ->
                                if (game.hud.handTo != "") game.takeOver()
                                else if (game.hud.phase == "Waiting") game.changeOrders()
                                else if (game.hud.phase == "Replay") game.stopReplay()
                                else game.execute()
                            GLFW_KEY_TAB -> game.nextIdle()
                            GLFW_KEY_DELETE -> game.stop()
                            GLFW_KEY_H -> game.home()
                            GLFW_KEY_G -> game.fireAtTile()
                            GLFW_KEY_A -> game.selectArmy()
                            GLFW_KEY_V -> game.nextSpeed()
                            GLFW_KEY_L -> game.replayTurn()
                            GLFW_KEY_X -> game.boxSelect()
                            GLFW_KEY_M -> if (game.hud.allies) game.mark()
                            // a number picks a saved group; with Ctrl held it saves what is picked
                            // as that group
                            in GLFW_KEY_1..GLFW_KEY_3 ->
                                if (GLFW_KEY_LEFT_CONTROL in held || GLFW_KEY_RIGHT_CONTROL in held)
                                    game.saveGroup(key - GLFW_KEY_1)
                                else game.pickGroup(key - GLFW_KEY_1)
                            GLFW_KEY_B -> game.build()
                            GLFW_KEY_U -> game.upgrades()
                            GLFW_KEY_S -> game.special()
                            GLFW_KEY_BACKSPACE,
                            GLFW_KEY_Z -> game.undo()
                            GLFW_KEY_R -> game.resetView()
                        }
            }
    }
    updater?.autoCheck()

    // for checking a build without a person: COUNTERMAND_SHOT=file.png saves a picture of the
    // window after a few seconds and quits
    val shot = System.getenv("COUNTERMAND_SHOT")
    var frames = 0
    var last = System.nanoTime()
    while (!glfwWindowShouldClose(win) && !quitting) {
        glfwPollEvents()
        MainThread.runWaiting()
        glfwGetFramebufferSize(win, w, h)
        if (w[0] == 0 || h[0] == 0) {
            glfwWaitEventsTimeout(0.1)
            continue
        } // minimised
        val now = System.nanoTime()
        val dt = ((now - last) / 1e9f).coerceAtMost(0.1f)
        last = now
        if ((nav.screen == "play" || nav.screen == "edit") && !nav.paused) {
            // the keys that are held: move, zoom and turn the view
            val pan = 900f * dt * scale
            if (GLFW_KEY_LEFT in held) game.panView(pan, 0f)
            if (GLFW_KEY_RIGHT in held) game.panView(-pan, 0f)
            if (GLFW_KEY_UP in held) game.panView(0f, pan)
            if (GLFW_KEY_DOWN in held) game.panView(0f, -pan)
            if (GLFW_KEY_EQUAL in held || GLFW_KEY_KP_ADD in held) game.zoom(1 - dt)
            if (GLFW_KEY_MINUS in held || GLFW_KEY_KP_SUBTRACT in held) game.zoom(1 + dt)
            if (GLFW_KEY_Q in held) game.turnView(dt * 1.6f)
            if (GLFW_KEY_E in held) game.turnView(-dt * 1.6f)
        }
        target.size(w[0], h[0])
        scale = target.width.toFloat() / w[0]
        game.view.screenFbo = target.framebuffer
        game.resize(target.width, target.height)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.framebuffer)
        game.frame(dt)
        sound.heat = game.heat
        target.show()
        ui.draw(w[0], h[0])
        if (shot != null && frames == 100 && System.getenv("COUNTERMAND_SHOT_PLAY") != null) {
            nav.screen = "play"
            game.newMatch()
        }
        if (shot != null && ++frames == 240) {
            save(File(shot), w[0], h[0])
            break
        }
        glfwSwapBuffers(win)
    }
    game.away()
    sound.close()
    ui.close()
    glfwDestroyWindow(win)
    glfwTerminate()
    System.exit(0)
}

/** Opens the game's window, with OpenGL ES 3.0 ready to use in it. */
private fun openWindow(): Long {
    GLFWErrorCallback.createPrint(System.err).set()
    if (glfwPlatformSupported(GLFW_PLATFORM_X11)) glfwInitHint(GLFW_PLATFORM, GLFW_PLATFORM_X11)
    check(glfwInit()) { "Couldn't open the display" }
    glfwWindowHint(GLFW_CLIENT_API, GLFW_OPENGL_ES_API)
    glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3)
    glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 0)
    glfwWindowHint(GLFW_STENCIL_BITS, 8) // the buttons and panels clip with it
    glfwWindowHint(GLFW_DEPTH_BITS, 0) // the game brings its own (see GameTarget)
    val win = glfwCreateWindow(1280, 720, "Countermand", NULL, NULL)
    check(win != NULL) {
        "Couldn't make an OpenGL ES 3.0 window. Updating your graphics driver may help."
    }
    glfwSetWindowSizeLimits(win, 800, 450, GLFW_DONT_CARE, GLFW_DONT_CARE)
    glfwMakeContextCurrent(win)
    GLES.createCapabilities()
    glfwSwapInterval(1)
    return win
}

private var windowed = IntArray(4)

/** Switches between a window and the whole screen, and puts the window back where it was. */
private fun toggleFullscreen(win: Long) {
    if (glfwGetWindowMonitor(win) != NULL)
        glfwSetWindowMonitor(
            win,
            NULL,
            windowed[0],
            windowed[1],
            windowed[2],
            windowed[3],
            GLFW_DONT_CARE,
        )
    else {
        val x = IntArray(1)
        val y = IntArray(1)
        val w = IntArray(1)
        val h = IntArray(1)
        glfwGetWindowPos(win, x, y)
        glfwGetWindowSize(win, w, h)
        windowed = intArrayOf(x[0], y[0], w[0], h[0])
        val screen = glfwGetPrimaryMonitor()
        val mode = glfwGetVideoMode(screen) ?: return
        glfwSetWindowMonitor(win, screen, 0, 0, mode.width(), mode.height(), mode.refreshRate())
    }
    glfwSwapInterval(1)
}

/** Saves what is in the window as a PNG. */
private fun save(file: File, w: Int, h: Int) {
    val px = java.nio.ByteBuffer.allocateDirect(w * h * 4)
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, px)
    val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
    for (y in 0 until h) for (x in 0 until w) {
        val i = ((h - 1 - y) * w + x) * 4
        img.setRGB(
            x,
            y,
            ((px.get(i).toInt() and 255) shl 16) or
                ((px.get(i + 1).toInt() and 255) shl 8) or
                (px.get(i + 2).toInt() and 255),
        )
    }
    file.absoluteFile.parentFile?.mkdirs()
    javax.imageio.ImageIO.write(img, "png", file)
}
