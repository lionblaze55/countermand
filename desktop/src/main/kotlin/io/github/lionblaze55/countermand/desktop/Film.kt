// The trailer on the website: battles set up shot by shot and filmed with the game's own renderer,
// screens, rules, sounds and music. Needs ffmpeg.
//   ./gradlew :desktop:run --args="film"              (all of it, into site/assets/video)
//   ./gradlew :desktop:run --args="film orbital hq"   (only these shots again, then joined)
//   ./gradlew :desktop:run --args="film join"        (nothing filmed, only joined)
//   ./gradlew :desktop:run --args="film draft hq"     (small, as a sheet of pictures to look at)
// The shots themselves are in Shots.kt.
package io.github.lionblaze55.countermand.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import io.github.lionblaze55.countermand.core.audio.Music
import io.github.lionblaze55.countermand.core.audio.Sounds
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.planAs
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.UnitOrder
import io.github.lionblaze55.countermand.desk.MainThread
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.LocalProbe
import io.github.lionblaze55.countermand.ui.Nav
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.tanh
import kotlin.random.Random
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ImageInfo

private const val FPS = 30
private const val DT = 1f / FPS
private val DIR = File("desktop/out/film")
private val SITE = File("site/assets/video")

/** Where the camera is: over a tile, how far away, and turned how far. */
internal class Cam(val x: Int, val y: Int, val dist: Float, val yaw: Float)

/**
 * One shot. [lead]: seconds of the turn that have played before it begins. [heat]: how far the
 * music leans into its action layer. [speed]: how fast the turn plays, as in the settings.
 */
internal class Shot(
    val name: String,
    val secs: Float,
    val map: String,
    val from: Cam,
    val to: Cam,
    val caption: String = "",
    val lead: Float = 0f,
    val heat: Float = 1f,
    val speed: Float = 1f,
    val card: Boolean = false,
    /** What a finger does and when, with the buttons on screen. Null films the board alone. */
    val hand: (Hand.() -> Unit)? = null,
    val scene: Stage.() -> Unit,
)

/** Sets a battle up. Side 0 is blue, side 1 is red. */
internal class Stage(val game: GameScreen) {
    val sim = game.sim
    private val mine = HashMap<Int, UnitOrder>()
    private val theirs = HashMap<Ent, UnitOrder>()

    fun put(kind: String, side: Int, x: Int, y: Int, vararg up: String, hp: Double = 1.0): Ent {
        val e = sim.spawn(kind, side, x, y)
        e.up.addAll(up)
        e.stats = null
        e.hp = sim.stats(e).hp * hp
        e.sh = if (hp < 1) 0.0 else sim.stats(e).shield
        return e
    }

    fun hq(side: Int) = sim.s.ents.first { it.t == "hq" && it.o == side }

    fun attack(e: Ent, target: Ent, special: Boolean = false) =
        order(e, UnitOrder(t = target.id, special = special))

    fun go(e: Ent, x: Int, y: Int) = order(e, UnitOrder(p = listOf(intArrayOf(x, y))))

    fun strike(drone: Ent, x: Int, y: Int) =
        order(drone, UnitOrder(p = emptyList(), strike = intArrayOf(x, y)))

    private fun order(e: Ent, o: UnitOrder) {
        if (e.o == 0) mine[e.id] = o else theirs[e] = o
    }

    fun ready() {
        sim.occupancy()
        sim.refresh()
    }

    /** Starts the turn. The other side's bot gives its orders too, but these come first. */
    fun begin() {
        game.planAs(Orders(units = mine))
        game.execute()
        for ((e, o) in theirs) {
            e.tgt = o.t ?: 0
            e.path = ArrayList(o.p ?: emptyList())
        }
    }
}

/** A finger on the screens: what it presses, and when. */
internal class Hand(val game: GameScreen) {
    class Press(val at: Float, val words: String?, val unit: () -> Ent)

    val presses = ArrayList<Press>()

    fun button(at: Float, words: String) {
        presses += Press(at, words) { error("a button") }
    }

    fun unit(at: Float, e: Ent) {
        presses += Press(at, null) { e }
    }
}

/** A sound in a shot: when, which, between which speaker, how loud. */
private class Heard(val at: Float, val name: String, val pan: Float, val gain: Float)

private class Studio(val w: Int, val h: Int, val draft: Boolean) {
    val gfx = Headless(w, h)
    // the layout of a phone held sideways, whatever size the film is
    val density = w / 768f
    val font =
        Font.createFont(Font.TRUETYPE_FONT, File("shared/src/main/assets/fonts/Saira-Bold.ttf"))
    val thin =
        Font.createFont(Font.TRUETYPE_FONT, File("shared/src/main/assets/fonts/Saira-Medium.ttf"))

    fun board(): BufferedImage {
        val px = gfx.read().order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val out = (img.raster.dataBuffer as DataBufferInt).data
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[(h - 1 - y) * w + x]
            out[y * w + x] = (c and 255 shl 16) or (c and 0xff00) or (c shr 16 and 255)
        }
        return img
    }

    fun shoot(shot: Shot) {
        val bench = Bench(gfx, density)
        val game = bench.game
        game.setOpt(game.opt.copy(auto = false, speed = shot.speed), false)
        game.newMatch(shot.map, "normal")
        bench.host.playerName = "Ann"
        game.attract = shot.hand == null
        val stage = Stage(game)
        shot.scene(stage)
        stage.ready()
        val sounds = ArrayList<Heard>()
        var t = -1f
        game.sound = { n, pan, gain -> if (t >= 0) sounds += Heard(t, n, pan, gain) }
        bench.host.heard = { if (t >= 0) sounds += Heard(t, it, 0f, 1f) }
        val hand = shot.hand?.let { f -> Hand(game).also(f) }
        val screens = if (hand != null) Screens(bench, hand) else null

        fun camera(k: Float) {
            val r = game.view.rig
            fun mix(a: Float, b: Float) = a + (b - a) * k
            r.tx =
                mix(wx(Hex.planeX(shot.from.x, shot.from.y)), wx(Hex.planeX(shot.to.x, shot.to.y)))
            r.tz = mix(wx(Hex.planeY(shot.from.y)), wx(Hex.planeY(shot.to.y)))
            r.td = mix(shot.from.dist, shot.to.dist)
            r.ty = mix(shot.from.yaw, shot.to.yaw)
            game.view.jump()
        }
        // the lists' small pictures are drawn one a frame at first, and units ease into place
        repeat(24) {
            camera(0f)
            bench.frames(1, DT)
        }
        if (hand == null && shot.heat > 0f) stage.begin()
        repeat((shot.lead * FPS).toInt()) {
            camera(0f)
            bench.frames(1, DT)
        }
        screens?.settle()
        val n = (shot.secs * FPS).toInt()
        DIR.mkdirs()
        val file = File(DIR, "${shot.name}.mp4")
        val part = File(DIR, "${shot.name}.part.mp4")
        val pipe =
            if (draft) null
            else
                ProcessBuilder(
                        ("ffmpeg -y -loglevel error -f rawvideo -pix_fmt bgr0 -s ${w}x$h -r $FPS -i - " +
                                "-c:v libx264 -preset veryfast -crf 14 -pix_fmt yuv420p")
                            .split(" ") + part.path
                    )
                    .redirectErrorStream(true)
                    .redirectOutput(File(DIR, "${shot.name}.log"))
                    .start()
        val bytes = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN)
        val stills = ArrayList<BufferedImage>()
        for (i in 0 until n) {
            t = i * DT
            camera(i / (n - 1f))
            screens?.act(t)
            bench.frames(1, DT)
            val img = board()
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
            )
            screens?.draw(g, t)
            if (shot.card) card(g, t, shot.secs)
            else if (shot.caption != "") caption(g, shot.caption, t, shot.secs)
            g.dispose()
            if (pipe != null) {
                bytes.clear()
                bytes.asIntBuffer().put((img.raster.dataBuffer as DataBufferInt).data)
                pipe.outputStream.write(bytes.array())
            } else if (i % 10 == 5) stills += img
        }
        if (pipe != null) {
            pipe.outputStream.close()
            check(pipe.waitFor() == 0) { "ffmpeg: " + File(DIR, "${shot.name}.log").readText() }
            check(part.renameTo(file))
        } else {
            val cols = 3
            val sheet =
                BufferedImage(w * cols, h * ((stills.size + cols - 1) / cols), 1).also { s ->
                    val g = s.createGraphics()
                    for ((i, p) in stills.withIndex()) g.drawImage(
                        p,
                        i % cols * w,
                        i / cols * h,
                        null,
                    )
                    g.dispose()
                }
            ImageIO.write(sheet, "png", File(DIR, "${shot.name}-draft.png"))
        }
        File(DIR, "${shot.name}.sounds")
            .writeText(sounds.joinToString("\n") { "${it.at} ${it.name} ${it.pan} ${it.gain}" })
        println("${shot.name}: ${sounds.groupingBy { it.name }.eachCount()}")
        screens?.close()
        bench.close()
    }

    private fun fade(t: Float, secs: Float, into: Float = 0.25f, out: Float = 0.25f) =
        min(t / into, (secs - t) / out).coerceIn(0f, 1f)

    private fun Graphics2D.alpha(a: Float) {
        composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, a)
    }

    private fun caption(g: Graphics2D, text: String, t: Float, secs: Float) {
        g.alpha(fade(t - 0.1f, secs - 0.2f))
        val high = h * 0.34f
        g.paint =
            GradientPaint(0f, h - high, Color(6, 10, 15, 0), 0f, h.toFloat(), Color(6, 10, 15, 200))
        g.fillRect(0, (h - high).toInt(), w, high.toInt() + 1)
        g.font = font.deriveFont(h * 0.062f)
        g.color = Color.WHITE
        g.drawString(text, w * 0.05f, h * 0.915f)
    }

    /** The end: the name and where it runs, over a quiet board. */
    private fun card(g: Graphics2D, t: Float, secs: Float) {
        g.color = Color(8, 13, 19, 165)
        g.fillRect(0, 0, w, h)
        g.alpha(fade(t - 0.15f, secs, 0.4f, 0.01f))
        g.color = Color.WHITE
        val x = w * 0.09f
        g.font = font.deriveFont(h * 0.17f)
        g.drawString("Countermand", x, h * 0.5f)
        g.alpha(fade(t - 0.7f, secs, 0.4f, 0.01f))
        g.font = thin.deriveFont(h * 0.052f)
        g.color = Color(0xc9d8ea)
        g.drawString("Free and open source, for Android and Linux", x, h * 0.6f)
        g.color = Color(0x2f9bff)
        g.drawString("lionblaze55.github.io/countermand", x, h * 0.685f)
        // the picture goes dark at the very end
        g.alpha(((t - secs + 0.6f) / 0.5f).coerceIn(0f, 1f))
        g.color = Color.BLACK
        g.fillRect(0, 0, w, h)
    }

    /** The buttons and panels over the board, and the finger that presses them. */
    private inner class Screens(val bench: Bench, val hand: Hand) {
        private val probe = java.util.LinkedHashMap<Any, Pair<String, Rect>>()
        private val scene =
            ImageComposeScene(w, h, Density(density), coroutineContext = MainThread) {
                CompositionLocalProvider(LocalProbe provides probe) {
                    GameUi(bench.host, Nav("play"))
                }
            }
        private var clock = 0L
        private var up: (() -> Unit)? = null
        private val done = HashSet<Hand.Press>()
        private var touched: Pair<Offset, Float>? = null

        fun close() = scene.close()

        private fun render(): org.jetbrains.skia.Image {
            MainThread.runWaiting()
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
            clock += 1_000_000_000L / FPS
            return scene.render(clock)
        }

        fun settle() = repeat(20) { render().close() }

        private fun where(p: Hand.Press): Offset =
            if (p.words == null) bench.game.view.screen(p.unit().id)!!.let { Offset(it[0], it[1]) }
            else
                probe.values
                    .lastOrNull { it.first == p.words && it.second.width > 1f }
                    ?.second
                    ?.center
                    ?: error(
                        "no button '${p.words}' among " +
                            probe.values.filter { it.second.width > 1f }.map { it.first }
                    )

        fun act(t: Float) {
            // a finger stays down for a tenth of a second
            for (p in hand.presses) {
                if (t >= p.at && done.add(p)) {
                    val at = where(p)
                    touched = at to t
                    if (p.words == null) {
                        bench.game.pointerDown(1, at.x, at.y)
                        up = { bench.game.pointerUp(1, at.x, at.y) }
                    } else {
                        val touch = PointerType.Touch
                        scene.sendPointerEvent(PointerEventType.Press, at, type = touch)
                        up = { scene.sendPointerEvent(PointerEventType.Release, at, type = touch) }
                    }
                }
            }
            if (up != null && t - touched!!.second >= 0.1f) {
                up!!()
                up = null
            }
        }

        fun draw(g: Graphics2D, t: Float) {
            val image = render()
            val bmp = Bitmap().also { it.allocPixels(ImageInfo.makeN32Premul(w, h)) }
            image.readPixels(bmp)
            image.close()
            val over = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB_PRE)
            ByteBuffer.wrap(bmp.readPixels()!!)
                .order(ByteOrder.LITTLE_ENDIAN)
                .asIntBuffer()
                .get((over.raster.dataBuffer as DataBufferInt).data)
            bmp.close()
            g.drawImage(over, 0, 0, null)
            // the finger comes down a moment before it presses, and lets go
            val next = hand.presses.filter { it !in done }.minByOrNull { it.at }
            val soon = next?.takeIf { it.at - t < 0.2f }
            val r = 21 * density
            fun dot(at: Offset, a: Float, k: Float) {
                g.alpha(a.coerceIn(0f, 1f) * 0.55f)
                g.color = Color.WHITE
                g.fillOval(
                    (at.x - r * k).toInt(),
                    (at.y - r * k).toInt(),
                    (r * k * 2).toInt(),
                    (r * k * 2).toInt(),
                )
                g.alpha(1f)
            }
            if (soon != null)
                runCatching { where(soon) }
                    .getOrNull()
                    ?.let { dot(it, 1 - (soon.at - t) / 0.2f, 1.3f - (0.2f - soon.at + t) * 1.5f) }
            else
                touched?.let { (at, since) ->
                    dot(
                        at,
                        1 - (t - since - 0.12f) / 0.25f,
                        1f + (t - since).coerceAtLeast(0.12f) * 0.8f - 0.1f,
                    )
                }
        }
    }

    /** All shots one after the other, with their sounds and the music under them. */
    fun join() {
        SITE.mkdirs()
        val list = File(DIR, "list.txt")
        list.writeText(SHOTS.joinToString("\n") { "file '${it.name}.mp4'" })
        val rate = Sounds.RATE
        val total = (SHOTS.sumOf { it.secs.toDouble() } * rate).toInt()
        val left = FloatArray(total)
        val right = FloatArray(total)
        val calm = Music.calm()
        val heat = Music.heat()
        val effects = Sounds.names.associateWith { Sounds.render(it) }
        val rnd = Random(4)
        var start = 0f
        var hot = 0f
        for (shot in SHOTS) {
            for (l in File(DIR, "${shot.name}.sounds").readLines().filter { it != "" }) {
                val (at, name, pan, gain) = l.split(" ")
                val s = effects[name] ?: continue
                val from = ((start + at.toFloat()) * rate).toInt()
                val pitch = 0.94f + rnd.nextFloat() * 0.12f
                val p = pan.toFloat()
                val k = gain.toFloat() * 1.25f
                for (i in 0 until (s.size / pitch).toInt()) {
                    if (from + i >= total) break
                    val v = s[min(s.size - 1, (i * pitch).toInt())] / 32768f * k
                    left[from + i] += v * (1 - p.coerceAtLeast(0f))
                    right[from + i] += v * (1 + p.coerceAtMost(0f))
                }
            }
            val a = (start * rate).toInt()
            for (i in a until min(total, a + (shot.secs * rate).toInt())) {
                // the action layer comes up with the press on Execute and goes down slowly; under
                // all of it the music leaves room for the shots and blasts
                val lean =
                    if (shot.hand != null) (if (i - a > PRESSED * rate) 1f else 0f) else shot.heat
                hot += (lean - hot) * (1 - exp(-(if (lean > hot) 14f else 1.6f) / rate))
                val v =
                    (calm[i % calm.size] * (1 - 0.3f * hot) + heat[i % heat.size] * hot * 0.9f) /
                        32768f * (0.44f + 0.06f * hot)
                left[i] += v
                right[i] += v
            }
            start += shot.secs
        }
        val out = ByteBuffer.allocate(total * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until total) {
            val end = min(1f, min(i / (rate * 0.4f), (total - i) / (rate * 1.4f)))
            out.putShort((tanh(left[i]) * end * 32700).toInt().toShort())
            out.putShort((tanh(right[i]) * end * 32700).toInt().toShort())
        }
        val pcm = File(DIR, "sound.raw").also { it.writeBytes(out.array()) }
        run(
            "ffmpeg -y -loglevel error -f concat -safe 0 -i ${list.path} -f s16le -ar $rate -ac 2 -i ${pcm.path} " +
                "-map 0:v -map 1:a -c:v libx264 -preset veryfast -crf 27 -pix_fmt yuv420p -af volume=2dB,alimiter=limit=0.8:level=false " +
                "-ar 48000 -c:a aac -b:a 160k -movflags +faststart ${SITE.path}/trailer.mp4"
        )
        println("trailer: ${total / rate} s, ${File(SITE, "trailer.mp4").length() / 1024} KB")
        // the silent loop behind the top of the page: the shots without words, for wide screens and
        // for phones, each with its first picture to show until it plays. It is seen darkened, so
        // it can be packed tightly
        val loop = SHOTS.filter { it.caption == "" && !it.card && it.hand == null }
        list.writeText(loop.joinToString("\n") { "file '${it.name}.mp4'" })
        for ((name, wide, crf) in
            listOf(Triple("battle", 1280, 31), Triple("battle-small", 854, 32))) {
            run(
                "ffmpeg -y -loglevel error -f concat -safe 0 -i ${list.path} -an -vf scale=$wide:-2 " +
                    "-c:v libx264 -preset veryfast -crf $crf -pix_fmt yuv420p -movflags +faststart ${SITE.path}/$name.mp4"
            )
            still("-i ${SITE.path}/$name.mp4", 60, name)
        }
        still("-ss 1.75 -i ${DIR.path}/mech.mp4 -vf scale=1600:-2", 82, "trailer")
    }

    /** One picture for the page. */
    private fun still(from: String, quality: Int, name: String) =
        run(
            "ffmpeg -y -loglevel error $from -frames:v 1 -c:v libwebp -quality $quality ${SITE.path}/$name.webp"
        )

    private fun run(command: String) {
        val p = ProcessBuilder(command.split(" ")).inheritIO().start()
        check(p.waitFor() == 0) { command }
    }
}

fun film(args: List<String>) {
    val draft = "draft" in args
    val names = args - "draft" - "join"
    for (a in names) require(SHOTS.any { it.name == a }) {
        "no shot '$a': ${SHOTS.map { it.name }}"
    }
    val studio = if (draft) Studio(640, 360, true) else Studio(1920, 1080, false)
    if ("join" !in args) for (s in SHOTS) if (names.isEmpty() || s.name in names) studio.shoot(s)
    if (!draft) studio.join()
}
