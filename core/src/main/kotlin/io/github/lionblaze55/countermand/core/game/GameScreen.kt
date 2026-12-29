package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.gfx.Gl
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.Rgb
import io.github.lionblaze55.countermand.core.gfx.effects
import io.github.lionblaze55.countermand.core.gfx.events
import io.github.lionblaze55.countermand.core.gfx.healthBars
import io.github.lionblaze55.countermand.core.gfx.projectiles
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.net.LanScan
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal const val HOME_DIST = 30f
private const val TWO_PI = (2 * PI).toFloat()

/** The shortest turn from angle a to angle b. */
internal fun turn(a: Float, b: Float): Float {
    var d = (b - a) % TWO_PI
    if (d > PI) d -= TWO_PI
    if (d < -PI) d += TWO_PI
    return d
}

/**
 * The size, in pixels, of the small pictures of units the game draws for the lists
 * ([GameScreen.portraits]).
 */
const val PORTRAIT_W = 232
const val PORTRAIT_H = 192

/**
 * A battle from the player's seat, and everything else that happens on the board: the map editor
 * and the turning board behind the main menu. It knows nothing about Android or windows. A platform
 * gives it an OpenGL context, calls [frame] to draw, passes finger positions to the pointer
 * functions, and shows [hud]. Everything here must be called on the drawing thread. [quality] is 0
 * (no shadows), 1 or 2.
 *
 * This file holds what the game remembers, how a battle starts, and what happens every frame. What
 * it does with all that is in the files beside it, as functions on this class, one file to a
 * subject: Plan.kt, Buttons.kt, Touch.kt, Marks.kt, Publish.kt, Editing.kt, SavedBattles.kt and
 * Multiplayer.kt. The fields stay here because they are shared between those; each group's heading
 * names the file that works on it most. Something only one file needs is private to that file.
 */
class GameScreen(
    gl: Gl,
    internal var mapId: String = "fords",
    internal var level: String = "normal",
    quality: Int = 1,
    internal val seed: Long? = null,
) {
    private var gl0 = gl
    /** What is chosen under Settings. Change it with [setOpt]. */
    var opt = Options(quality = quality)
        private set

    private var optFile: java.io.File? = null
    /** Draws the battle. Platforms may set its screenFbo; nothing else outside should need it. */
    var view = Renderer(gl, quality).also { it.shakeOn = opt.shake }
        private set

    lateinit var sim: Sim
        internal set

    internal val bot = if (seed != null) Bot(kotlin.random.Random(seed)) else Bot()
    /** The settings of the battle being played, and of the next one unless changed. */
    var rules = Rules()
        internal set

    internal var memory = listOf<BotMemory>()
    /**
     * The player at this device: 0 against bots, and the seat the host gave out in a multiplayer
     * battle.
     */
    internal var me = 0
    internal val team
        get() = sim.s.players[me].team

    /**
     * Pictures of the unit types for the build list, as they become ready: 116 x 96 pixels at twice
     * that detail, 0xAARRGGBB.
     */
    val portraits = java.util.concurrent.ConcurrentHashMap<String, IntArray>()
    /**
     * While the main menu is up: the board turns slowly with everything in view, and fingers do
     * nothing to it.
     */
    @Volatile var attract = false
    /**
     * Asked to play a sound effect (see core/audio/Sounds): its name, where between the left (-1)
     * and right (1) speaker, and how loud (0 to 1).
     */
    var sound: (String, Float, Float) -> Unit = { _, _, _ -> }
    private val lastPlayed = HashMap<String, Float>()
    /**
     * When the last few sounds from the board started: a volley landing all at once is turned down
     * a little each, so that together they do not add up past what the speaker can take.
     */
    private val lately = ArrayDeque<Float>()
    /**
     * How far the music should lean into its action layer: 0 while planning, easing to 1 while a
     * turn plays out.
     */
    @Volatile
    var heat = 0f
        private set

    /** Makes the device buzz for so many thousandths of a second, where it can. */
    var buzz: (Int) -> Unit = {}

    /** A sound from the buttons or the planner: straight ahead, full strength. */
    internal fun ui(name: String) {
        sound(name, 0f, 1f)
        if (opt.haptic)
            when (name) {
                "order",
                "attack",
                "buy" -> buzz(12)
                "execute" -> buzz(28)
                "deny" -> buzz(40)
            }
    }

    /**
     * A sound from somewhere on the board: quieter the further it is from what the camera looks at,
     * and to the side it is on.
     */
    internal fun world(name: String, x: Float, z: Float) {
        val gap = io.github.lionblaze55.countermand.core.audio.Sounds.gap(name)
        if (time - (lastPlayed[name] ?: -9f) < gap) return
        val r = view.rig
        val gain = (1.15f - hypot(x - r.x, z - r.z) / (r.dist * 1.4f)).coerceIn(0f, 1f)
        if (gain < 0.03f) return
        while (
            lately.isNotEmpty() && (time - lately.first() > 0.12f || time < lately.first())
        ) lately.removeFirst()
        val crowd = 1f / (1f + 0.22f * lately.size)
        lately.addLast(time)
        lastPlayed[name] = time
        sound(
            name,
            ((view.project(x, 0.5f, z)[0] / view.vw) * 2 - 1).coerceIn(-0.8f, 0.8f),
            gain * crowd,
        )
    }

    // --- the match clock ---
    internal var running = false // true while the action phase plays
    internal var done = 0 // steps of this action phase so far
    internal var acc = 0f // time waiting to become steps
    internal var time = 0f
    // where each unit was one step ago (on the map's plane), to draw it in between
    internal val before = HashMap<Int, FloatArray>()
    internal var announced = false // the win or lose sound has played

    // --- the plan for the coming turn (Plan.kt, Buttons.kt) ---

    internal var plan = Plan()
    internal val undo = ArrayList<Plan>()
    internal var selected = 0
    /**
     * The vehicles picked together with the selected one. An order given to it goes to all of them.
     * Empty when one unit is selected alone.
     */
    internal var group = LinkedHashSet<Int>()
    /** Up to three groups the player has saved, to pick again with one tap. */
    internal val saved = Array(3) { emptyList<Int>() }
    /**
     * While on, a tapped tile is added to the end of the selected vehicle's path as another stop,
     * instead of replacing the path.
     */
    internal var adding = false
    internal var lastTap = 0
    internal var lastTapAt = -9f
    internal var placing: String? = null // a structure waiting for its pad
    internal var aiming = false // the selected drone's orbital strike is waiting for its tile
    internal var firing = false // the selected unit's target tile is being picked
    internal var boxing = false
    internal var box: FloatArray? = null // units are being picked by drawing a box round them
    internal var marking = false // the next tap marks a spot for allies
    /**
     * What the players on this side have planned so far, as they last told; spots marked lately,
     * each with the seconds it still shows; and the last things said, with the same.
     */
    internal val allied = HashMap<Int, Orders>()
    internal val pings = ArrayList<FloatArray>()
    internal val said = ArrayList<Triple<String, String, Float>>()
    private var lastTold = ""
    private var tellIn = 0f
    internal var menu = "" // "", "build", "vehicles" or "upgrades"
    @Volatile
    var hud =
        Hud(
            1,
            0,
            0,
            true,
            0f,
            5f,
            false,
            false,
            false,
            false,
            "",
            emptyList(),
            "",
            false,
            "",
            0,
            "",
            "",
            false,
        )
        internal set

    /**
     * Android can take the graphics memory away while the app is in the background. This rebuilds
     * it; the battle carries on.
     */
    fun reload(gl: Gl) {
        gl0 = gl
        rebuildView(false)
    }

    /**
     * A new renderer for the graphics level chosen, with the battle and the view carried over.
     * [free]: give back what the old one held, which must not be done when the system has already
     * taken it.
     */
    private fun rebuildView(free: Boolean) {
        val old = view
        if (free) old.dispose()
        val gl = gl0
        view = Renderer(gl, opt.quality)
        view.shakeOn = opt.shake
        view.onArrive = old.onArrive
        view.screenFbo = old.screenFbo
        view.resize(old.vw, old.vh)
        view.load(sim)
        view.rig.tx = old.rig.tx
        view.rig.tz = old.rig.tz
        view.rig.td = old.rig.td
        view.rig.ty = old.rig.ty
        view.jump()
        view.fog(if (edit != null || attract) null else sim.vis[team], 0f, true)
        portraits.clear()
    }

    // --- settings ---
    /** Where the settings are kept between runs. Reads what is there. */
    private fun optStore(file: java.io.File) {
        optFile = file
        Options.read(file, opt.quality)?.let { setOpt(it, false) }
    }

    /**
     * Changes the settings. A new graphics level rebuilds the renderer on the spot; the battle
     * carries on.
     */
    fun setOpt(o: Options, save: Boolean = true) {
        val was = opt
        opt = o
        view.shakeOn = o.shake
        slow = 0f
        if (o.quality != was.quality) rebuildView(true)
        if (save)
            runCatching {
                optFile?.writeText(
                    buildJsonObject {
                            put("quality", JsonPrimitive(o.quality))
                            put("auto", JsonPrimitive(o.auto))
                            put("bars", JsonPrimitive(o.bars))
                            put("mini", JsonPrimitive(o.mini))
                            put("shake", JsonPrimitive(o.shake))
                            put("haptic", JsonPrimitive(o.haptic))
                            put("speed", JsonPrimitive(o.speed))
                            put("left", JsonPrimitive(o.left))
                        }
                        .toString()
                )
            }
    }

    /**
     * How long frames have been taking too long, and a line to tell the player the graphics were
     * lowered because of it.
     */
    internal var slow = 0f
    internal var told = ""
    private var toldFor = 0f
    internal var toldBad = false

    internal fun tell(text: String, seconds: Float, bad: Boolean = false) {
        told = text
        toldFor = seconds
        toldBad = bad
    }

    /** Something can't be done: says why, so that nobody has to guess. */
    internal fun refuse(why: String) {
        tell(why, 2.8f, true)
        ui("deny")
    }

    // --- multiplayer (Multiplayer.kt) ---
    /**
     * The multiplayer battle this device is in, from making or joining its room until leaving it.
     */
    var net: Session? = null
        internal set

    internal var scan: LanScan? = null
    internal var seated = 0
    // turns the host has sent that are waiting for the one before to finish playing
    internal val netTurns = ArrayDeque<Map<Int, Orders>>()

    /** Does something with the room, if there is one: the lobby's buttons use this. */
    fun net(f: (Session) -> Unit) {
        net?.let(f)
    }

    // --- battles in progress (SavedBattles.kt) ---
    internal var battles: Battles? = null
    /**
     * The file of the battle on screen, and how it began. A battle against bots gets its file with
     * its first turn: one where nothing has happened yet is nothing to go back to.
     */
    internal var file = ""
    internal var head: JsonObject? = null

    /** Says in which folder settings and battles are kept between runs. */
    fun store(dir: java.io.File) {
        battles = Battles(java.io.File(dir, "battles"))
        optStore(java.io.File(dir, "options.json"))
    }

    /**
     * How long this device has looked for the others, and whoever left on purpose just before: a
     * bot plays for them.
     */
    internal var looked = 0f
    internal var without = emptySet<Int>()
    /**
     * This device lost the others and has to look for them again, once the turn that is playing out
     * is over.
     */
    internal var lost = false

    /** Every turn of the battle on screen so far. */
    internal val log = ArrayList<Map<Int, Orders>>()

    /** The battle as it really stands, while the last turn is being watched again. */
    internal var live: Sim? = null

    internal fun now() = live ?: sim

    // --- the map editor (Editing.kt) ---
    /** The map being made, while the editor is on screen. */
    var edit: MapEdit? = null
        internal set

    /** The editor's map, kept while it is being tried out in a battle, to go back to. */
    internal var draft: MapEdit? = null
    // tiles changed by the stroke in progress, shown as flat colour until the landscape is rebuilt
    internal val painted = HashMap<Int, Rgb>()
    internal var painting = false

    // --- starting a battle ---

    /** Seconds left to plan this turn, where the battle's rules set a planning time. */
    internal var planLeft = 0f
    /**
     * Set while the game is paused behind a menu: the planning time stands still. Multiplayer does
     * not stop for one player's menu.
     */
    @Volatile var hold = false

    /**
     * The campaign mission being played, or null in an ordinary battle; and which of its guided
     * steps the player is on.
     */
    var mission: Mission? = null
        internal set

    internal var step = 0

    /**
     * The battle on screen once more from the start: the same map, sides and rules. If it began in
     * an older version, it is the map and the rules of today.
     */
    fun playAgain() {
        val c = again
        if (mission != null || c == null) {
            mission?.let { newMission(it) } ?: newMatch()
            return
        }
        leaveNet()
        val n =
            Cfg(
                c.map.removePrefix("old_"),
                seed ?: System.nanoTime(),
                null,
                false,
                c.players,
                c.rules.today(),
            )
        again = n
        begin(n)
        if (draft == null) keep(mapOf("level" to level))
    }

    /** Starts a fresh battle against bots, every side for itself. */
    fun newMatch(map: String = mapId, botLevel: String = level, with: Rules = rules) {
        leaveNet()
        mapId = map
        level = botLevel
        rules = with
        mission = null
        again = null
        // the player takes the first base that is for a player; every other base on the map gets a
        // bot. Each is for itself, unless the map was made for certain teams
        val m = Data.map(map)
        val seats = m.starts.size
        val mine = m.sides.indexOfFirst { !it.bot }.coerceAtLeast(0)
        val teams = List(seats) { m.sides.getOrNull(it)?.team ?: it }
        val colors = Data.colorsFor(teams).toMutableList()
        colors.indexOf(0).let { i ->
            if (i >= 0 && teams.distinct().size != 2) {
                colors[i] = colors[mine]
                colors[mine] = 0
            }
        }
        var bots = 0
        begin(
            Cfg(
                map,
                seed ?: System.nanoTime(),
                null,
                false,
                List(seats) { i ->
                    if (i == mine) PlayerCfg("You", "human", teams[i], colors[i], i)
                    else
                        PlayerCfg(
                            "Bot ${++bots}",
                            "ai",
                            teams[i],
                            colors[i],
                            i,
                            Bot.BONUS[botLevel] ?: 0.0,
                            botLevel,
                        )
                },
                rules,
            )
        )
        if (draft == null)
        // trying a map out from the editor is not a battle to go back to
        keep(mapOf("level" to botLevel))
    }

    /**
     * Starts a campaign mission. The map and rules chosen for ordinary battles are left as they
     * were.
     */
    fun newMission(m: Mission) {
        leaveNet()
        mission = m
        step = 0
        begin(Campaign.cfg(m, seed ?: System.nanoTime()))
        // the guide stands on the left of the screen: the base starts a little further right, clear
        // of it
        if (m.steps.isNotEmpty()) {
            view.rig.tx -= 6f
            view.clampCam()
            view.jump()
        }
        keep(mapOf("mission" to m.id))
    }

    /** The same battle again from its first turn, in place of the one on screen. */
    fun startOver() {
        forget()
        playAgain()
    }

    /** A new turn begins for the first of the people at this device who is still in the battle. */
    internal fun firstHere() {
        here.firstOrNull { sim.s.players[it].alive }?.let { if (here.size > 1) hand(it) }
    }

    /** Gets a battle against bots ready to be written down when its first turn is played. */
    internal fun keep(more: Map<String, String>) {
        firstHere()
        head =
            head(
                "bots",
                buildJsonObject {
                    put("cfg", Wire.cfg(sim.s.cfg))
                    if (sim.map.id !in Data.MAPS) put("mt", JsonPrimitive(MapText.text(sim.map)))
                },
                more,
            )
    }

    internal fun begin(cfg: Cfg, room: Boolean = net != null) {
        edit = null
        attract = false
        file = ""
        head = null
        live = null
        log.clear()
        ways.clear()
        told = ""
        toldFor = 0f
        sim = work(cfg, emptyList())
        planLeft = cfg.rules.plan.toFloat()
        held.clear()
        handTo = ""
        allied.clear()
        pings.clear()
        boxing = false
        box = null
        marking = false
        firing = false
        // people at this device: everyone who is a person, where there is no room to be in
        here =
            if (!room)
                cfg.players.indices.filter { cfg.players[it].kind == "human" }.ifEmpty { listOf(0) }
            else listOf(me)
        if (!room) me = here.first() // not always the first base: players choose theirs
        memory = sim.s.players.map { BotMemory() }
        view.load(sim)
        land = sim.map
        portraits.clear()
        plan = Plan()
        undo.clear()
        selected = 0
        group.clear()
        adding = false
        for (i in saved.indices) saved[i] = emptyList()
        placing = null
        aiming = false
        menu = ""
        running = false
        before.clear()
        announced = false
        view.onArrive = { x, z -> world("ready", x, z) }
        view.onStep = { kind, x, z -> if (kind == "mech") world("step", x, z) }
        // start over the player's base, pulled a little towards the middle of the map
        val hq = sim.s.ents.first { it.o == me }
        view.look(hq.x, hq.y, HOME_DIST)
        view.rig.tx += (sim.w * 2.5f / 2 - view.rig.tx) * 0.25f
        view.rig.tz += (sim.h * Hex.ROW.toFloat() * 2.5f / 2 - view.rig.tz) * 0.25f
        view.rig.ty = 0f
        view.clampCam()
        view.jump()
        view.fog(sim.vis[team], 0f, true)
    }

    fun resize(w: Int, h: Int) = view.resize(w, h)

    // --- vehicles that are ordered but not there yet (Plan.kt) ---

    internal var comingKey = ""
    internal var coming = emptyMap<Int, Ent>()

    /** Takes back the last change to the plan. */
    fun undo() {
        if (!running && undo.isNotEmpty()) plan = undo.removeAt(undo.size - 1)
    }

    // --- one device passed round, and setting a battle up (Multiplayer.kt) ---
    /**
     * The seats of the people at this device, and the orders of those who have planned this turn.
     */
    internal var here = listOf(0)
    internal val held = HashMap<Int, Orders>()
    /** Who the device goes to next. While this is set the board is covered. */
    internal var handTo = ""

    /** A battle being set up on this device. */
    internal var setup: Session? = null

    /** The last battle set up here, to play it again with the same sides. */
    internal var again: Cfg? = null

    /** This player's orders and the ones every bot gives for the same turn. */
    internal fun withBots(mine: Map<Int, Orders>): Map<Int, Orders> =
        mine +
            sim.s.players.indices
                .filter { i ->
                    i !in mine && sim.s.players[i].alive && sim.s.cfg.players[i].kind == "ai"
                }
                .associateWith { i ->
                    bot.orders(sim, i, sim.s.cfg.players[i].diff ?: "normal", memory[i])
                }

    /**
     * Is a planning timer running right now? Not in the guided mission, which waits for the player,
     * and not for someone who is out.
     */
    internal fun timed() =
        sim.s.cfg.rules.plan > 0 &&
            (!running || live != null) &&
            !attract &&
            edit == null &&
            sim.s.over == null &&
            !waiting() &&
            handTo == "" &&
            sim.s.players[me].alive &&
            mission?.steps.isNullOrEmpty() &&
            (net == null || (net!!.phase == "play" && net!!.missing().isEmpty()))

    /** Plays out a turn with everyone's orders. */
    internal fun run(bundle: Map<Int, Orders>) {
        // the turn is on file before any of it is seen: closing the game in the middle of it goes
        // back to its end
        head
            ?.takeIf { file == "" }
            ?.let {
                file = Net.newId()
                battles?.start(file, it)
            }
        battles?.add(file, line(bundle))
        val new = coming().toMap()
        sim.begin(bundle)
        log.add(bundle)
        plan = Plan()
        undo.clear()
        allied.clear()
        lastTold = ""
        show()
        // new vehicles that were picked stay picked now that they are there
        fun there(id: Int) =
            if (id >= 0) id
            else
                new[id]?.let { n ->
                    sim.s.ents
                        .lastOrNull { it.o == n.o && it.t == n.t && it.x == n.x && it.y == n.y }
                        ?.id
                } ?: 0
        selected = there(selected)
        group = LinkedHashSet(group.map(::there).filter { it != 0 })
        if (sim.s.turn == Data.SIEGE_TURN + 1 && sim.s.cfg.rules.siege) {
            tell("From now on structures take more damage every turn", 6f)
        }
    }

    /** Starts drawing the turn that has begun. */
    internal fun show() {
        closeMenu()
        adding = false
        hqWarned = false
        running = true
        done = 0
        acc = 0f
        ui("execute")
        for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
    }

    // --- fingers (Touch.kt) ---

    internal val fingers = HashMap<Int, Finger>()
    internal var downX = 0f
    internal var downY = 0f
    internal var moved = false
    internal var dragUnit = 0 // a path is being drawn from this unit
    internal var dragTo: IntArray? = null
    internal var dragStop = -1 // or this stop of its path is being moved
    internal var tip: Tip? = null

    internal var pinch = 0f
    internal var angle = 0f
    internal var twist = 0f
    internal var turning = false
    internal var midX = 0f
    internal var midY = 0f
    /**
     * How far a finger may wander and still count as a tap, in pixels. Platforms set it from the
     * screen density.
     */
    var slop = 14f

    /**
     * Whether the overview map shows: when it is switched on, and always on a map too large to keep
     * in mind.
     */
    internal val mini
        get() = opt.mini || sim.w * sim.h > 900

    // --- every frame ---

    /** One more picture for the lists of what to build, until they are all there. */
    private fun nextPortrait(color: Int) {
        (Data.STRUCTURES + Data.VEHICLES + "hq" + PAD)
            .firstOrNull { !portraits.containsKey(it) }
            ?.let { portraits[it] = view.portrait(it, color, PORTRAIT_W, PORTRAIT_H) }
    }

    internal fun see(x: Int, y: Int): Boolean {
        val v = sim.vis[team] ?: return true
        return x >= 0 && y >= 0 && x < sim.w && y < sim.h && v[y * sim.w + x].toInt() != 0
    }

    /**
     * What the landscape on screen was built from: when a pad was laid, that place is built again.
     */
    private var land: GameMap? = null

    private fun keepLand() {
        val m = sim.map
        if (land === m) return
        val more = land?.id == m.id && land?.t?.contentEquals(m.t) == false
        land = m
        if (more) {
            view.land(m)
            view.fog(if (attract) null else sim.vis[team], 0f, true)
        }
    }

    /** Moves the match on by [dt] seconds and draws. */
    fun frame(dt: Float) {
        time += dt
        net?.pump()
        search(dt)
        net?.let { n ->
            if (n.phase == "lobby") {
                val c = n.slots.count { it.kind == "human" }
                if (c > seated) ui("ready") else if (c < seated) ui("deny")
                seated = c
            } else seated = 0
        } // someone joined the room, or left it
        if (live != null && netTurns.isNotEmpty()) stopReplay()
        if (!running && edit == null && netTurns.isNotEmpty() && net?.phase == "play")
            run(netTurns.removeFirst())
        // the editor: the whole map in view with no fog, and the stroke in progress as flat colour
        edit?.let { e ->
            heat += (0f - heat) * (1 - kotlin.math.exp(-dt * 1.2f))
            view.updateCam(dt)
            view.fog(null, dt)
            view.grid = 0.55f
            view.units(sim, 1f, dt, 0, true) { null }
            for ((k, c) in painted) view.tile(k % e.w, k / e.w, c, 0.8f)
            if (e.brush == '!') nextPortrait(sideColor())
            view.effects(dt)
            view.frame(dt)
            val col = editColors(e)
            val m = sim.map
            val sides =
                e.sides().mapIndexed { i, s ->
                    val p =
                        m.starts.getOrNull(i)?.let {
                            view.project(wx(Hex.planeX(it[0], it[1])), 2.6f, wx(Hex.planeY(it[1])))
                        }
                    EditSide(
                        s,
                        "${'A' + i}",
                        Data.COLORS[col[i]],
                        e.whoIs(s).bot,
                        e.teamOf(s),
                        e.unitsOf(s),
                        p?.let { Math.round(it[0] / view.vw * 500) / 500f } ?: -1f,
                        p?.let { Math.round(it[1] / view.vh * 500) / 500f } ?: -1f,
                    )
                }
            hud =
                Hud(
                    0,
                    0,
                    0,
                    true,
                    0f,
                    5f,
                    false,
                    false,
                    false,
                    false,
                    "",
                    emptyList(),
                    "",
                    false,
                    "",
                    0,
                    e.name,
                    "",
                    false,
                    edit =
                        EditHud(
                            e.name,
                            e.theme,
                            e.w,
                            e.h,
                            e.bases(),
                            e.brush,
                            e.canUndo,
                            e.changed,
                            e.problems(),
                            e.mirror,
                            e.canMix,
                            e.unit,
                            e.side,
                            e.unitCount,
                            e.refused,
                            sides,
                            view.offWhole(),
                        ),
                    opt = opt,
                    color = if (e.brush == '!') Data.COLORS[sideColor()] else 0x2f9bff,
                )
            return
        }
        // one picture for the build list per frame until they are all there
        nextPortrait(sim.s.cfg.players[me].color)
        // a device that cannot keep up gets its graphics lowered a step, once frames have been slow
        // for a few seconds on end
        if (opt.auto && opt.quality > 0 && !attract && dt < 0.5f) {
            slow = if (dt > 0.036f) slow + dt else (slow - dt * 2).coerceAtLeast(0f)
            if (slow > 4f) {
                setOpt(opt.copy(quality = opt.quality - 1))
                tell("Graphics lowered to keep things smooth. Settings can change it back", 6f)
            }
        }
        if (toldFor > 0f) {
            toldFor -= dt
            if (toldFor <= 0f) told = ""
        }
        val pace = if (!running) 1f else if (net != null) max(1f, opt.speed) else opt.speed
        if (running) {
            acc += dt * pace
            val step = 1f / Data.TPS
            while (acc >= step && running) {
                acc -= step
                for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
                val happened = sim.step()
                view.events(happened, sim, this::see, this::world)
                if (live == null) news(happened)
                done++
                if (sim.s.over != null || done >= sim.ticks)
                    if (live != null) stopReplay()
                    else {
                        if (sim.s.over == null) sim.end()
                        running = false
                        acc = 0f
                        before.clear()
                        planLeft = sim.s.cfg.rules.plan.toFloat()
                        net?.let {
                            if (it.phase == "play")
                                it.turnEnded(sim.s.turn, sim.hash(), sim.s.over != null)
                        }
                        if (
                            sim.s.over != null ||
                                (net == null && here.none { sim.s.players[it].alive })
                        )
                            forget()
                        else if (net == null) firstHere()
                    }
            }
        }
        // the planning timer, where the rules have one: when it runs out, what is planned so far is
        // what happens
        if (timed()) {
            if (!(hold && net == null)) planLeft -= dt
            if (planLeft <= 0f) {
                stopReplay()
                planLeft = sim.s.cfg.rules.plan.toFloat()
                ui("alarm")
                execute()
            }
        }
        if (ent(selected) == null)
            selected =
                if (selected < 0 && sim.byId.containsKey(-selected)) -selected
                else 0 // a new vehicle that was taken back: its factory
        // an order dragged to the edge of the screen: the view follows
        if (dragUnit != 0 && moved && fingers.size == 1) {
            val f = fingers.values.first()
            val m = slop * 3.4f
            val by = slop * 46f * dt
            val dx = if (f.x < m) by else if (f.x > view.vw - m) -by else 0f
            val dy = if (f.y < m) by else if (f.y > view.vh - m) -by else 0f
            if (dx != 0f || dy != 0f) {
                view.pan(dx, dy)
                dragTo = tileAt(f.x, f.y)
                tip = tipAt(f.x, f.y)
            }
        }
        heat +=
            ((if (running) 1f else 0f) - heat) *
                (1 - kotlin.math.exp(-dt * (if (running) 3f else 1.2f)))
        keepLand()
        val planning = !running && sim.s.over == null && !waiting()
        val alpha = if (running) acc * Data.TPS else 1f
        if (attract) view.rig.ty += dt * 0.045f
        view.updateCam(dt)
        val watching =
            attract ||
                (net != null &&
                    !sim.s.players[me]
                        .alive) // someone who is out of a multiplayer battle sees all of it
        view.fog(
            if (watching) null else if (handTo != "") ByteArray(sim.w * sim.h) else sim.vis[team],
            dt,
        )
        view.grid =
            if (planning) 0.38f
            else 0.1f // the tile lines: there to plan by, nearly gone while the turn plays
        if (handTo == "") view.units(sim, alpha, dt * pace, team, watching) { before[it] }
        view.projectiles(sim, alpha, this::see)
        if (planning && !attract && handTo == "") marks()
        if (!attract)
            ent(selected)?.let { e ->
                if (mine(e) || sim.shown(team, e)) {
                    // the selected unit: a broken ring, and how far its weapon reaches
                    view.dashRing(
                        px(e),
                        pz(e),
                        if (e.t == "hq") 1.1f else 0.52f,
                        0.1f,
                        if (mine(e)) Renderer.YELLOW else Renderer.RED,
                        1f,
                    )
                    sim.stats(e).w?.let { w ->
                        if (planning)
                            view.reach(e.x, e.y, w.range, w.min, Renderer.RED, 0.75f, 0.08f)
                    }
                }
            }
        // spots marked for this side: rings that run outwards for a few seconds
        for (p in pings) {
            p[2] -= dt
            val k = (3f - p[2]) % 1f
            view.circle(p[0], p[1], 0.3f + k * 1.6f, 0.14f, Renderer.YELLOW, 1f - k)
        }
        pings.removeAll { it[2] <= 0f }
        said.removeAll { it.third < time }
        // allies see what this player is planning, a moment after it changes
        if (planning && net?.phase == "play" && allies()) {
            tellIn -= dt
            if (tellIn <= 0f) {
                tellIn = 0.5f
                val now = Wire.orders(orders())
                if (now.toString() != lastTold) {
                    lastTold = now.toString()
                    net!!.talk("plan", now)
                }
            }
        }
        view.effects(dt * pace)
        // the player's own vehicles that stand against a building get a pointer over them, so one a
        // building hides can still be found and picked
        val hidden =
            if (!planning || attract) emptySet()
            else {
                val blocks = sim.s.ents.filter { type(it).cls == "s" }
                sim.s.ents
                    .filter { e ->
                        mine(e) &&
                            mobile(e) &&
                            e.id != selected &&
                            blocks.any { b -> Hex.dist(e.x, e.y, b.x, b.y) <= 1 }
                    }
                    .map { it.id }
                    .toSet()
            }
        view.healthBars(
            sim,
            team,
            if (selected != 0) setOf(selected) else emptySet(),
            opt.bars,
            hidden,
        )
        view.frame(dt)
        publish()
    }

    /**
     * What matters to this player in the turn that is playing out, said in words; and a ring on the
     * board where something of theirs is in danger.
     */
    private var warnedAt = -9f
    private var hqWarned = false

    private fun news(l: List<Ev>) {
        fun who(o: Int) = if (here.size > 1) sim.s.cfg.players[o].name + ": " else ""
        fun warn(text: String, x: Double, y: Double) {
            if (time - warnedAt < 1.5f) return
            warnedAt = time
            ui("alarm")
            tell(text, 3f, true)
            pings.add(floatArrayOf(x.toFloat(), y.toFloat(), 3f))
        }
        for (q in l) when (q.k) {
            "capping" -> if (q.o in here) warn(who(q.o) + "Power station under attack", q.x, q.y)
            "held" ->
                if (q.o in here)
                    tell(
                        who(q.o) +
                            if (q.w == "s")
                                "This station is defended: destroy the buildings on its pads first"
                            else "This station is defended: drive off the vehicles near it first",
                        3.5f,
                        true,
                    )
            "capture" -> if (q.o in here) tell(who(q.o) + "Power station captured", 2.5f)
            "wreck" ->
                if (q.o in here)
                    warn(
                        who(q.o) + "Power station destroyed: a vehicle beside it repairs it",
                        q.x,
                        q.y,
                    )
            "mended" -> if (q.o in here) tell(who(q.o) + "Power station repaired", 2.5f)
            "dmg" ->
                sim.byId[q.id]?.let { e ->
                    if (e.t == "hq" && e.o in here && !hqWarned) {
                        hqWarned = true
                        warn(
                            who(e.o) + "Your headquarters is under attack",
                            sim.posX(e),
                            sim.posY(e),
                        )
                    }
                }
            "lost" ->
                if (q.o in here) {
                    ui("lost")
                    tell(who(q.o) + "Orbital strike lost: the drone was destroyed", 3f, true)
                }
            "out" -> if (q.o !in here) tell("${sim.s.cfg.players[q.o].name} is out", 3f)
        }
    }

    internal val ways = HashMap<Int, Pair<String, Way>>()

    // last, so that everything above exists before the first battle is set up
    init {
        newMatch()
    }
}
