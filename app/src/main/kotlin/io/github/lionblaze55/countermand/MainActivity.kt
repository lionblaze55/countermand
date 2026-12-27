/*
 * The one activity. Two layers fill the screen: the game view (OpenGL, drawn on its own thread) and the
 * buttons and labels on top of it (Compose). A finger that lands on a button stays with the buttons; one
 * that lands anywhere else goes to the board.
 */
package io.github.lionblaze55.countermand

import android.annotation.SuppressLint
import android.opengl.GLSurfaceView
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.gl.AndroidGl
import io.github.lionblaze55.countermand.gl.MsaaChooser
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.ui.GameUi
import io.github.lionblaze55.countermand.ui.Host
import io.github.lionblaze55.countermand.ui.Nav
import io.github.lionblaze55.countermand.ui.UpdateView
import io.github.lionblaze55.countermand.ui.Volumes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** The one activity: see the file comment for its two layers. */
class MainActivity : ComponentActivity(), Host {
    private lateinit var surface: GLSurfaceView
    /** The battle. Made on the drawing thread once OpenGL is up, and only ever touched from that thread. */
    @Volatile private var game: GameScreen? = null
    private var last = 0L
    /** Game picture pixels per screen pixel: the game is drawn a little smaller than a sharp screen and stretched, which costs nothing to look at and saves a lot of work. */
    private var scale = 1f
    private lateinit var updater: Updater
    private lateinit var sfx: Sfx
    private val nav = Nav()
    private lateinit var music: MusicOut
    private val prefs by lazy { getSharedPreferences("countermand", MODE_PRIVATE) }
    /** The three volume sliders, kept between starts. */
    override val volumes = object : Volumes {
        override var master by mutableFloatStateOf(1f); override var music by mutableFloatStateOf(0.6f); override var effects by mutableFloatStateOf(0.8f)
        override fun changed() { prefs.edit().putFloat("volMaster", master).putFloat("volMusic", music).putFloat("volEffects", effects).apply(); sfx.volume = master * effects }
    }
    override fun sound(name: String) = sfx.play(name, 0f, 1f)
    override val saveDir: java.io.File get() = filesDir
    override val maps by lazy { io.github.lionblaze55.countermand.core.game.MapStore(java.io.File(filesDir, "maps")) }
    override var playerName: String get() = prefs.getString("name", null) ?: ""; set(v) { prefs.edit().putString("name", v).apply() }
    override var cleared: Int get() = prefs.getInt("cleared", 0); set(v) { prefs.edit().putInt("cleared", v).apply() }
    override val updates: UpdateView get() = updater
    override val version: String get() = BuildConfig.VERSION_NAME
    override val font by lazy { FontFamily(Font("fonts/Saira-Medium.ttf", assets, FontWeight.Medium), Font("fonts/Saira-Bold.ttf", assets, FontWeight.Bold)) }
    override fun hud(): Hud? = game?.hud
    private val pictures = HashMap<String, ImageBitmap>()
    /** The game draws the small unit pictures; here they become something the buttons can show. */
    override fun picture(kind: String): ImageBitmap? = pictures[kind] ?: game?.portraits?.get(kind)?.let { Bitmap.createBitmap(it, 232, 192, Bitmap.Config.ARGB_8888).asImageBitmap().also { b -> pictures[kind] = b } }

    override fun game(f: (GameScreen) -> Unit) { surface.queueEvent { game?.let(f) } }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        val density = resources.displayMetrics.density
        scale = (1.6f / density).coerceAtMost(1f) // at most 1.6 pixels per dp, as the browser version did on Medium
        updater = Updater(this)
        sfx = Sfx(this); music = MusicOut(this)
        volumes.master = prefs.getFloat("volMaster", 1f); volumes.music = prefs.getFloat("volMusic", 0.6f); volumes.effects = prefs.getFloat("volEffects", 0.8f); sfx.volume = volumes.master * volumes.effects

        surface = GLSurfaceView(this).apply {
            setEGLContextClientVersion(3)
            setEGLConfigChooser(MsaaChooser(4)) // smooth edges where the phone offers them
            preserveEGLContextOnPause = true
            setRenderer(object : GLSurfaceView.Renderer {
                private var w = 1; private var h = 1
                override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                    // the first time, start a battle; after Android has taken the graphics memory away, rebuild it and carry on
                    val g = game
                    if (g == null) game = GameScreen(AndroidGl()).also { it.slop = 12f * density * scale; it.sound = sfx::play } else g.reload(AndroidGl())
                    last = 0L
                }
                override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) { w = width; h = height; android.opengl.GLES30.glViewport(0, 0, width, height); game?.resize(width, height) }
                override fun onDrawFrame(gl: GL10?) {
                    val now = System.nanoTime()
                    val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceAtMost(0.1f) // a long pause must not fast-forward the turn
                    last = now
                    game?.let { it.frame(dt); music.set(volumes.master * volumes.music, it.heat) }
                }
            })
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, e -> touch(e); true }
        }
        surface.addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ -> if (scale < 1f) (v as GLSurfaceView).holder.setFixedSize(((r - l) * scale).toInt(), ((b - t) * scale).toInt()) }

        val ui = ComposeView(this).apply { setContent { GameUi(this@MainActivity, nav) } }
        setContentView(FrameLayout(this).apply { addView(surface); addView(ui) })
        updater.autoCheck()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            // Back closes whatever is open; in a battle with nothing open it pauses, and on the main menu it leaves the app
            override fun handleOnBackPressed() {
                if (nav.back()) return
                if (nav.screen == "edit") { nav.backs++; return }
                if (nav.screen == "play") surface.queueEvent { if (game?.back() != true) runOnUiThread { nav.paused = true } } else finish()
            }
        })
    }

    /** Hands every finger to the game, by its id, in the game picture's pixels. */
    private fun touch(e: MotionEvent) {
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> { val id = e.getPointerId(i); val x = e.getX(i) * scale; val y = e.getY(i) * scale; game { it.pointerDown(id, x, y) } }
            MotionEvent.ACTION_MOVE -> for (k in 0 until e.pointerCount) { val id = e.getPointerId(k); val x = e.getX(k) * scale; val y = e.getY(k) * scale; game { it.pointerMove(id, x, y) } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { val id = e.getPointerId(i); val x = e.getX(i) * scale; val y = e.getY(i) * scale; game { it.pointerUp(id, x, y) } }
            MotionEvent.ACTION_CANCEL -> game { it.pointerCancel() }
        }
    }

    override fun onResume() { super.onResume(); surface.onResume(); sfx.resume(); music.resume() }
    override fun onPause() { super.onPause(); surface.onPause(); sfx.pause(); music.pause() }
    override fun onDestroy() { super.onDestroy(); updater.close(); sfx.release(); music.release() }
}
