/*
 * The one activity. Two layers fill the screen: the game view (OpenGL, drawn on its own thread) and the
 * buttons and labels on top of it (Compose). A finger that lands on a button stays with the buttons; one
 * that lands anywhere else goes to the board.
 */
package io.github.lionblaze55.countermand

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.PORTRAIT_H
import io.github.lionblaze55.countermand.core.game.PORTRAIT_W
import io.github.lionblaze55.countermand.core.game.away
import io.github.lionblaze55.countermand.core.game.back
import io.github.lionblaze55.countermand.core.game.pointerCancel
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import io.github.lionblaze55.countermand.gl.AndroidGl
import io.github.lionblaze55.countermand.gl.MsaaChooser
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.Nav
import io.github.lionblaze55.countermand.ui.Portraits
import io.github.lionblaze55.countermand.ui.UpdateView
import io.github.lionblaze55.countermand.ui.Volumes
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.concurrent.thread

/** The one activity: see the file comment for its two layers. */
class MainActivity : ComponentActivity(), Host {
    private lateinit var surface: GLSurfaceView
    /**
     * The battle. Made on the drawing thread once OpenGL is up, and only ever touched from that
     * thread.
     */
    @Volatile private var game: GameScreen? = null
    private var last = 0L
    /**
     * Game picture pixels per screen pixel: the game is drawn a little smaller than a sharp screen
     * and stretched, which costs nothing to look at and saves a lot of work.
     */
    private var scale = 1f
    private lateinit var updater: Updater
    private lateinit var sfx: Sfx
    private val nav = Nav()
    private lateinit var music: MusicOut
    private val prefs by lazy { getSharedPreferences("countermand", MODE_PRIVATE) }
    /** The three volume sliders, kept between starts. */
    override val volumes =
        object : Volumes {
            override var master by mutableFloatStateOf(1f)
            override var music by mutableFloatStateOf(0.6f)
            override var effects by mutableFloatStateOf(0.8f)

            override fun changed() {
                prefs
                    .edit()
                    .putFloat("volMaster", master)
                    .putFloat("volMusic", music)
                    .putFloat("volEffects", effects)
                    .apply()
                sfx.volume = master * effects
            }
        }

    override fun sound(name: String) = sfx.play(name, 0f, 1f)

    override val saveDir: java.io.File
        get() = filesDir

    override val maps by lazy {
        io.github.lionblaze55.countermand.core.game.MapStore(java.io.File(filesDir, "maps"))
    }
    override var playerName: String
        get() = prefs.getString("name", null) ?: ""
        set(v) {
            prefs.edit().putString("name", v).apply()
        }

    override var cleared: Int
        get() = prefs.getInt("cleared", 0)
        set(v) {
            prefs.edit().putInt("cleared", v).apply()
        }

    override val updates: UpdateView
        get() = updater

    override val version: String
        get() = BuildConfig.VERSION_NAME

    override val font by lazy {
        FontFamily(
            Font("fonts/Saira-Medium.ttf", assets, FontWeight.Medium),
            Font("fonts/Saira-Bold.ttf", assets, FontWeight.Bold),
        )
    }

    override fun hud(): Hud? = game?.hud

    private val portraits = Portraits {
        Bitmap.createBitmap(it, PORTRAIT_W, PORTRAIT_H, Bitmap.Config.ARGB_8888).asImageBitmap()
    }

    override fun picture(kind: String): ImageBitmap? = portraits.of(game, kind)

    override fun game(f: (GameScreen) -> Unit) {
        surface.queueEvent { game?.let(f) }
    }

    // --- settings that reach the device ---
    /**
     * How much of a sharp screen's detail the game is drawn at, by graphics level: about 1.15, 1.6
     * and 2.5 of the game's pixels to a dp, and never more than the screen has.
     */
    private fun scaleFor(level: Int) =
        (floatArrayOf(1.15f, 1.6f, 2.5f)[level.coerceIn(0, 2)] / resources.displayMetrics.density)
            .coerceAtMost(1f)

    override fun graphics(level: Int) {
        runOnUiThread {
            val s = scaleFor(level)
            if (s == scale || !::surface.isInitialized) return@runOnUiThread
            scale = s
            if (s < 1f)
                surface.holder.setFixedSize(
                    (surface.width * s).toInt(),
                    (surface.height * s).toInt(),
                )
            else surface.holder.setSizeFromLayout()
            val slop = 12f * resources.displayMetrics.density * s
            surface.queueEvent { game?.slop = slop }
        }
    }

    private val vibrator by lazy {
        if (Build.VERSION.SDK_INT >= 31)
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as android.os.VibratorManager)
                .defaultVibrator
        else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as android.os.Vibrator)
    }
    override val vibrates: Boolean
        get() = runCatching { vibrator.hasVibrator() }.getOrDefault(false)

    private fun buzz(ms: Int) {
        runCatching {
            vibrator.vibrate(
                android.os.VibrationEffect.createOneShot(
                    ms.toLong(),
                    android.os.VibrationEffect.DEFAULT_AMPLITUDE,
                )
            )
        }
    }

    /** Held while the game is in front, so that hosts on the same Wi-Fi are heard. */
    private val wifi by lazy {
        (applicationContext.getSystemService(WIFI_SERVICE) as? android.net.wifi.WifiManager)
            ?.createMulticastLock("countermand")
            ?.apply { setReferenceCounted(false) }
    }

    // --- map files, through the system's own file chooser ---
    private var outName = ""
    private var outText = ""
    private var outDone: ((String) -> Unit)? = null
    private val saveMap =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
        ) { uri ->
            val done = outDone
            outDone = null
            done?.invoke(
                if (uri == null) ""
                else
                    runCatching {
                            contentResolver.openOutputStream(uri)!!.use {
                                it.write(outText.toByteArray())
                            }
                            "Exported $outName."
                        }
                        .getOrElse { "The file could not be written." }
            )
        }
    private var inDone: ((String?) -> Unit)? = null
    private val openMap =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri ->
            val done = inDone
            inDone = null
            done?.invoke(
                if (uri == null) null
                else
                    runCatching {
                            contentResolver.openInputStream(uri)!!.use { s ->
                                val b = ByteArray(8_000_001)
                                var n = 0
                                while (n < b.size) {
                                    val k = s.read(b, n, b.size - n)
                                    if (k < 0) break
                                    n += k
                                }
                                if (n > 8_000_000) "" else String(b, 0, n)
                            }
                        }
                        .getOrElse { "" }
            )
        }
    override val saveFile: ((String, String, (String) -> Unit) -> Unit) = { name, text, done ->
        outName = name
        outText = text
        outDone = done
        runCatching {
                saveMap.launch(
                    name.filter { it.isLetterOrDigit() || it in " _-" }.trim().ifEmpty { "map" } +
                        ".countermand.txt"
                )
            }
            .onFailure {
                outDone = null
                done("This device has no way to save a file.")
            }
    }
    override val openFile: (((String) -> Boolean, (String?) -> Unit) -> Unit) = { _, done ->
        inDone = done
        runCatching { openMap.launch(arrayOf("*/*")) }
            .onFailure {
                inDone = null
                done(null)
            }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28)
            window.attributes =
                window.attributes.apply {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
        wholeScreen()
        val density = resources.displayMetrics.density
        // how sharp the game is drawn goes by the graphics level in Settings: 1.6 pixels to a dp on
        // Medium
        scale =
            scaleFor(
                io.github.lionblaze55.countermand.core.game.Options.read(
                        java.io.File(filesDir, "options.json")
                    )
                    ?.quality ?: 1
            )
        updater = Updater(this)
        sfx = Sfx(this)
        music = MusicOut(this)
        volumes.master = prefs.getFloat("volMaster", 1f)
        volumes.music = prefs.getFloat("volMusic", 0.6f)
        volumes.effects = prefs.getFloat("volEffects", 0.8f)
        sfx.volume = volumes.master * volumes.effects

        surface =
            GLSurfaceView(this).apply {
                setEGLContextClientVersion(3)
                setEGLConfigChooser(MsaaChooser(4)) // smooth edges where the phone offers them
                preserveEGLContextOnPause = true
                setRenderer(
                    object : GLSurfaceView.Renderer {
                        private var w = 1
                        private var h = 1

                        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                            // the first time, start a battle; after Android has taken the graphics
                            // memory away, rebuild it and carry on
                            val g = game
                            if (g == null)
                                game =
                                    GameScreen(AndroidGl()).also {
                                        it.slop = 12f * density * scale
                                        it.sound = sfx::play
                                        it.buzz = ::buzz
                                    }
                            else g.reload(AndroidGl())
                            last = 0L
                        }

                        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                            w = width
                            h = height
                            android.opengl.GLES30.glViewport(0, 0, width, height)
                            game?.resize(width, height)
                        }

                        override fun onDrawFrame(gl: GL10?) {
                            val now = System.nanoTime()
                            val dt =
                                if (last == 0L) 0f
                                else
                                // a long pause must not fast-forward the turn
                                ((now - last) / 1e9f).coerceAtMost(0.1f)
                            last = now
                            game?.let {
                                it.frame(dt)
                                music.set(volumes.master * volumes.music, it.heat)
                            }
                        }
                    }
                )
                renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
                setOnTouchListener { _, e ->
                    touch(e)
                    true
                }
            }
        surface.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
            if (scale < 1f)
                (v as GLSurfaceView)
                    .holder
                    .setFixedSize(((r - l) * scale).toInt(), ((b - t) * scale).toInt())
        }

        val ui = ComposeView(this).apply { setContent { GameUi(this@MainActivity, nav) } }
        setContentView(
            FrameLayout(this).apply {
                addView(surface)
                addView(ui)
            }
        )
        updater.autoCheck()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                // Back closes whatever is open; in a battle with nothing open it pauses, and on the
                // main menu it leaves the app
                override fun handleOnBackPressed() {
                    if (nav.back()) return
                    if (nav.screen == "edit") {
                        nav.backs++
                        return
                    }
                    if (nav.screen == "play")
                        surface.queueEvent {
                            if (game?.back() != true) runOnUiThread { nav.paused = true }
                        }
                    else finish()
                }
            },
        )
    }

    /** Hides the system's bars; a swipe from the edge shows them for a moment. */
    private fun wholeScreen() =
        WindowInsetsControllerCompat(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

    /**
     * The keyboard, the file chooser and a call can bring the bars back for good on some phones.
     */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) wholeScreen()
    }

    /** Hands every finger to the game, by its id, in the game picture's pixels. */
    private fun touch(e: MotionEvent) {
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN,
            MotionEvent.ACTION_POINTER_DOWN -> {
                val id = e.getPointerId(i)
                val x = e.getX(i) * scale
                val y = e.getY(i) * scale
                game { it.pointerDown(id, x, y) }
            }
            MotionEvent.ACTION_MOVE ->
                for (k in 0 until e.pointerCount) {
                    val id = e.getPointerId(k)
                    val x = e.getX(k) * scale
                    val y = e.getY(k) * scale
                    game { it.pointerMove(id, x, y) }
                }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_POINTER_UP -> {
                val id = e.getPointerId(i)
                val x = e.getX(i) * scale
                val y = e.getY(i) * scale
                game { it.pointerUp(id, x, y) }
            }
            MotionEvent.ACTION_CANCEL -> game { it.pointerCancel() }
        }
    }

    override fun onResume() {
        super.onResume()
        runCatching { wifi?.acquire() }
        surface.onResume()
        sfx.resume()
        music.resume()
    }

    override fun onPause() {
        super.onPause()
        runCatching { wifi?.release() }
        // the system may clear the game away while it is in the background: what is not on file yet
        // is written down. The drawing thread does what it was handed before it stops
        game { it.away() }
        surface.onPause()
        sfx.pause()
        music.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        // the game goes with this screen, but its room would stay open with nobody in it
        game?.let { g -> thread { g.net { it.drop() } } }
        updater.close()
        sfx.release()
        music.release()
    }
}
