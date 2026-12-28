package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.data.Upgrade
import io.github.lionblaze55.countermand.core.gfx.Gl
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.Rgb
import io.github.lionblaze55.countermand.core.gfx.effects
import io.github.lionblaze55.countermand.core.gfx.events
import io.github.lionblaze55.countermand.core.gfx.ghost
import io.github.lionblaze55.countermand.core.gfx.healthBars
import io.github.lionblaze55.countermand.core.gfx.projectiles
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.net.CodeRoom
import io.github.lionblaze55.countermand.core.net.HereRoom
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.LanHost
import io.github.lionblaze55.countermand.core.net.LanScan
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * One line in a menu: something to build or buy. [note] says why it is not available, or what it
 * does.
 */
data class Item(
    val id: String,
    val name: String,
    val cost: Int,
    val note: String,
    val enabled: Boolean,
    val on: Boolean,
    /** What it belongs to in the list, such as "Weapons", or "". */
    val group: String = "",
)

/**
 * What the buttons and labels around the board should show. A new one is published every frame; two
 * that say the same are equal, so the screen only redraws its buttons when something changed.
 */
data class Hud(
    val turn: Int,
    val energy: Int,
    val income: Int,
    val planning: Boolean,
    val clock: Float,
    val length: Float,
    val mine: Boolean,
    val factory: Boolean,
    val canUpgrade: Boolean,
    val hasOrder: Boolean,
    val menuTitle: String,
    val menu: List<Item>,
    val hint: String,
    val canUndo: Boolean,
    val result: String,
    val stations: Int,
    val map: String,
    val level: String,
    val viewMoved: Boolean,
    val phase: String = "Planning",
    val sel: Sel? = null,
    val players: List<Who> = emptyList(),
    val menuKind: String = "",
    val color: Int = 0x2f9bff,
    val special: String = "",
    val canSpecial: Boolean = false,
    val specialOn: Boolean = false,
    val stats: List<Stat> = emptyList(),
    /**
     * In a campaign mission: its name, what the guide says right now, and where in its steps that
     * is ("3 of 8").
     */
    val mission: String = "",
    val guide: String = "",
    val guideAt: String = "",
    /**
     * How many vehicles are picked together (1 for a vehicle alone, 0 for anything else), how many
     * of the selected kind there are, how many stops its path has, whether taps are adding stops,
     * and the sizes of the three saved groups.
     */
    val picked: Int = 0,
    val ofKind: Int = 0,
    val stops: Int = 0,
    val adding: Boolean = false,
    val groups: List<Int> = emptyList(),
    /** Set while the map editor is open; everything else is then empty. */
    val edit: EditHud? = null,
    /**
     * The multiplayer room, while this device is in one; and the hosts heard on the local network
     * while looking for one.
     */
    val net: NetHud? = null,
    val found: List<Pair<String, String>> = emptyList(),
    /**
     * A battle being set up on this device, against bots or to be passed round; and whose turn it
     * is to take the device, while it is covered.
     */
    val setup: NetHud? = null,
    val handTo: String = "",
    /** The selected unit can fire at a tile, and whether that tile is being picked or has been. */
    val canFire: Boolean = false,
    val fireOn: Boolean = false,
    /** How many vehicles have nothing to do. */
    val idle: Int = 0,
    /**
     * A label beside the finger saying what letting go does, and the box being drawn round units:
     * places are parts of the board's width and height.
     */
    val tip: Tip? = null,
    val box: List<Float>? = null,
    val boxing: Boolean = false,
    /**
     * Whether there are people on this player's side, whether a tap marks a spot for them, and what
     * has been said lately.
     */
    val allies: Boolean = false,
    val marking: Boolean = false,
    val chat: List<Pair<String, String>> = emptyList(),
    /** Whether there is a turn that can be watched again. */
    val canReplay: Boolean = false,
    /** Every battle in progress, the last one played first: something to go back to. */
    val battles: List<Saved> = emptyList(),
    /** Seconds left to plan this turn, or -1 where there is no planning timer running. */
    val planLeft: Int = -1,
    /** Whether the overview map shows. */
    val mini: Boolean = false,
    /** What is chosen under Settings. */
    val opt: Options = Options(),
    /**
     * The map being played, by id, and, while the overview map is switched on, everything this side
     * can see on it: each a place and a colour packed into one number (see [Dot]).
     */
    val mapId: String = "",
    val dots: List<Int> = emptyList(),
    /**
     * More for the overview map: whose each power station is (a colour, or -1), the tiles this side
     * can see (null: all of them), and the corners of what the screen shows, x and y in turn.
     */
    val owners: List<Int> = emptyList(),
    val seen: java.util.BitSet? = null,
    val frame: List<Float> = emptyList(),
    /** The hint is bad news, or says why something can't be done. */
    val alert: Boolean = false,
    /** The selected vehicle is ordered but not built yet. */
    val coming: Boolean = false,
    /** This player's side is gone, and the others play on. */
    val out: Boolean = false,
)

/**
 * What the player has chosen under Settings; kept between runs. [quality]: 0 low, 1 medium, 2 high.
 */
data class Options(
    val quality: Int = 1,
    val auto: Boolean = true,
    val bars: Boolean = false,
    val mini: Boolean = false,
    val shake: Boolean = true,
    val haptic: Boolean = true,
    /** How fast a turn plays out: 1 is as it happens. */
    val speed: Float = 1f,
    /** Buttons and panels swap sides, for whoever holds the device the other way round. */
    val left: Boolean = false,
) {
    companion object {
        /**
         * The settings as kept in [file], or null if there are none yet. [first] is the graphics
         * level to fall back on.
         */
        fun read(file: java.io.File, first: Int = 1): Options? =
            runCatching { Json.parseToJsonElement(file.readText()) as JsonObject }
                .getOrNull()
                ?.let { j ->
                    fun b(k: String, d: Boolean) =
                        (j[k] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: d
                    Options(
                        ((j["quality"] as? JsonPrimitive)?.content?.toIntOrNull() ?: first)
                            .coerceIn(0, 2),
                        b("auto", true),
                        b("bars", false),
                        b("mini", false),
                        b("shake", true),
                        b("haptic", true),
                        ((j["speed"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 1f).coerceIn(
                            0.5f,
                            2f,
                        ),
                        b("left", false),
                    )
                }
    }
}

/**
 * One mark on the overview map, packed into a number so that a list of them compares cheaply: where
 * it is on the map's plane, which colour, and whether it is a building.
 */
object Dot {
    fun pack(x: Double, y: Double, color: Int, big: Boolean) =
        ((x + 1) * 5).toInt().coerceIn(0, 1023) or
            (((y + 1) * 5).toInt().coerceIn(0, 1023) shl 10) or
            ((color and 15) shl 20) or
            (if (big) 1 shl 24 else 0)

    fun x(d: Int) = (d and 1023) / 5f - 1f

    fun y(d: Int) = ((d shr 10) and 1023) / 5f - 1f

    fun color(d: Int) = (d shr 20) and 15

    fun big(d: Int) = d and (1 shl 24) != 0
}

/**
 * A label beside the finger. [tone]: "" for a plain order, "hit" for an attack, "pal" for a friend,
 * "bad" for something that will not work.
 */
data class Tip(val x: Float, val y: Float, val text: String, val tone: String)

/** A base in a multiplayer lobby. [kind]: "open", "human", "ai" or "closed". */
data class NetSlot(
    val kind: String,
    val name: String,
    val team: Int,
    val level: String,
    val mine: Boolean,
    val ready: Boolean,
    val color: Int = 0,
    val here: Boolean = false,
    val host: Boolean = false,
)

/**
 * A multiplayer room as the screens need it. [state]: "connecting", "online", "reconnecting" or
 * "failed". [info]: the code or address to join by.
 */
data class NetHud(
    val kind: String,
    val host: Boolean,
    val state: String,
    val info: String,
    val phase: String,
    val map: String,
    val mapName: String,
    val slots: List<NetSlot>,
    val canStart: String,
    val note: String,
    val rules: Rules,
    /**
     * Looking for the others in a battle that was left, with nobody found yet; and who is not here
     * right now.
     */
    val looking: Boolean = false,
    val missing: List<String> = emptyList(),
    /** How the teams are set: see [Session.teams]. */
    val teams: String = "",
    /**
     * Somebody left, and this player has not said yet whether to stop too: "pause" or "end", and
     * who it was.
     */
    val left: String = "",
    val leftBy: String = "",
    /** The others play another version of the game, so this battle can't go on here for now. */
    val mismatch: Boolean = false,
)

/**
 * One side of a map in the editor: its letter as players will see it, the colour it is shown in
 * here (in a battle every player has their own), whom it is for, how many units it starts with, and
 * where on the screen its base is, as parts of the width and height.
 */
data class EditSide(
    val key: Char,
    val letter: String,
    val color: Int,
    val bot: Boolean,
    val team: Int,
    val units: Int,
    val x: Float,
    val y: Float,
)

/** The map editor's state, for its buttons. */
data class EditHud(
    val name: String,
    val theme: String,
    val w: Int,
    val h: Int,
    val bases: Int,
    val brush: Char,
    val canUndo: Boolean,
    val changed: Boolean,
    val problems: List<String>,
    val mirror: Boolean = false,
    /** Whether single tiles can be given another land's look (not on a station). */
    val canMix: Boolean = true,
    /**
     * For placing units: which is picked, whose they are, how many are placed, and why the last one
     * was not.
     */
    val unit: String = "",
    val side: Char = 'A',
    val units: Int = 0,
    val refused: String = "",
    /** Every side there is. */
    val all: List<EditSide> = emptyList(),
    /** The view has been moved, zoomed or turned. */
    val viewMoved: Boolean = false,
)

/**
 * The selected unit, for its card: what it is, how hurt it is, and its numbers as label and value.
 */
data class Sel(
    val kind: String,
    val name: String,
    val tag: String,
    val health: Float,
    val shield: Float,
    val chips: List<Pair<String, String>>,
    val mine: Boolean,
    val color: Int,
)

/** One side's numbers when the battle is over. */
data class Stat(
    val name: String,
    val color: Int,
    val alive: Boolean,
    val stations: Int,
    val built: Int,
    val kills: Int,
    val lost: Int,
    val damage: Int,
)

/** One side in the battle, for the row of names at the top. */
data class Who(val name: String, val color: Int, val alive: Boolean)

private const val HOME_DIST = 30f
private const val TWO_PI = (2 * PI).toFloat()

/** The shortest turn from angle a to angle b. */
private fun turn(a: Float, b: Float): Float {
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
 * A battle against bots, from the player's seat: the match loop, the camera, what a finger does,
 * and the picture. It knows nothing about Android or windows. A platform gives it an OpenGL
 * context, calls [frame] to draw, passes finger positions to the pointer functions, and shows
 * [hud]. Everything here must be called on the drawing thread. [quality] is 0 (no shadows), 1 or 2.
 */
class GameScreen(
    gl: Gl,
    private var mapId: String = "fords",
    private var level: String = "normal",
    quality: Int = 1,
    private val seed: Long? = null,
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
        private set

    private val bot = if (seed != null) Bot(kotlin.random.Random(seed)) else Bot()
    /** The settings of the battle being played, and of the next one unless changed. */
    var rules = Rules()
        private set

    private var memory = listOf<BotMemory>()
    /**
     * The player at this device: 0 against bots, and the seat the host gave out in a multiplayer
     * battle.
     */
    private var me = 0
    private val team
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
    private fun ui(name: String) {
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
    private fun world(name: String, x: Float, z: Float) {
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
    private var running = false // true while the action phase plays
    private var done = 0 // steps of this action phase so far
    private var acc = 0f // time waiting to become steps
    private var time = 0f
    private val before =
        HashMap<
            Int,
            FloatArray,
        >() // where each unit was one step ago (on the map's plane), to draw it in between
    private var announced = false // the win or lose sound has played

    // --- the plan for the coming turn ---
    private class Draft(
        var p: List<IntArray>? = null,
        var t: Int? = null,
        var make: String? = null,
        var special: Boolean = false,
        var strike: IntArray? = null,
        var g: IntArray? = null,
    )

    private class Plan(
        val units: HashMap<Int, Draft> = HashMap(),
        val builds: ArrayList<Triple<String, Int, Int>> = ArrayList(),
        val ups: ArrayList<Pair<Int, String>> = ArrayList(),
    ) {
        fun copy() =
            Plan(
                HashMap(
                    units.mapValues {
                        Draft(
                            it.value.p,
                            it.value.t,
                            it.value.make,
                            it.value.special,
                            it.value.strike,
                            it.value.g,
                        )
                    }
                ),
                ArrayList(builds),
                ArrayList(ups),
            )
    }

    private var plan = Plan()
    private val undo = ArrayList<Plan>()
    private var selected = 0
    /**
     * The vehicles picked together with the selected one. An order given to it goes to all of them.
     * Empty when one unit is selected alone.
     */
    private var group = LinkedHashSet<Int>()
    /** Up to three groups the player has saved, to pick again with one tap. */
    private val saved = Array(3) { emptyList<Int>() }
    /**
     * While on, a tapped tile is added to the end of the selected vehicle's path as another stop,
     * instead of replacing the path.
     */
    private var adding = false
    private var lastTap = 0
    private var lastTapAt = -9f
    private var placing: String? = null // a structure waiting for its pad
    private var aiming = false // the selected drone's orbital strike is waiting for its tile
    private var firing = false // the selected unit's target tile is being picked
    private var boxing = false
    private var box: FloatArray? = null // units are being picked by drawing a box round them
    private var marking = false // the next tap marks a spot for allies
    /**
     * What the players on this side have planned so far, as they last told; spots marked lately,
     * each with the seconds it still shows; and the last things said, with the same.
     */
    private val allied = HashMap<Int, Orders>()
    private val pings = ArrayList<FloatArray>()
    private val said = ArrayList<Triple<String, String, Float>>()
    private var lastTold = ""
    private var tellIn = 0f
    private var menu = "" // "", "build", "vehicles" or "upgrades"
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
        private set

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
    private var slow = 0f
    private var told = ""
    private var toldFor = 0f
    private var toldBad = false

    private fun tell(text: String, seconds: Float, bad: Boolean = false) {
        told = text
        toldFor = seconds
        toldBad = bad
    }

    /** Something can't be done: says why, so that nobody has to guess. */
    private fun refuse(why: String) {
        tell(why, 2.8f, true)
        ui("deny")
    }

    /** Moves the view to a place on the map's plane: a tap on the overview map. */
    fun lookAt(x: Float, y: Float) {
        if (attract || edit != null) return
        view.rig.tx = wx(x)
        view.rig.tz = wx(y)
        view.clampCam()
    }

    // --- multiplayer ---
    /**
     * The multiplayer battle this device is in, from making or joining its room until leaving it.
     */
    var net: Session? = null
        private set

    private var scan: LanScan? = null
    private var seated = 0
    private val netTurns =
        ArrayDeque<
            Map<Int, Orders>
        >() // turns the host has sent that are waiting for the one before to finish playing

    /** This player's orders are in and the turn has not started: nothing more can be planned. */
    private fun waiting() = net?.let { it.phase == "play" && it.locked } == true

    /**
     * Opens a room for others to join: by a code over the internet ("code"), or on the local
     * network ("lan").
     */
    fun hostRoom(kind: String, name: String) {
        leaveNet()
        val id = Net.newId()
        attach(
            Session(
                if (kind == "lan") LanHost(name, myId = id) else CodeRoom(Net.makeCode(), true, id),
                id,
                name,
            )
        )
    }

    /** Joins a room: [where] is its code, or the host's address on the local network. */
    fun joinRoom(kind: String, name: String, where: String) {
        leaveNet()
        val id = Net.newId()
        attach(
            Session(
                if (kind == "lan") LanGuest(where, id)
                else CodeRoom(Net.cleanCode(where), false, id),
                id,
                name,
            )
        )
    }

    // --- battles in progress ---
    private var battles: Battles? = null
    /**
     * The file of the battle on screen, and how it began. A battle against bots gets its file with
     * its first turn: one where nothing has happened yet is nothing to go back to.
     */
    private var file = ""
    private var head: JsonObject? = null

    /** Says in which folder settings and battles are kept between runs. */
    fun store(dir: java.io.File) {
        battles = Battles(java.io.File(dir, "battles"))
        optStore(java.io.File(dir, "options.json"))
    }

    private fun head(kind: String, about: JsonObject, more: Map<String, String> = emptyMap()) =
        JsonObject(
            (mapOf("v" to "${Net.RULES}", "kind" to kind, "me" to "$me") + more).mapValues {
                JsonPrimitive(it.value)
            } + about
        )

    private fun netHead(n: Session) =
        head(n.room.kind, n.about(), mapOf("info" to n.room.info, "id" to n.myId, "name" to n.name))

    private fun line(bundle: Map<Int, Orders>) = buildJsonObject {
        put("b", Wire.bundle(bundle))
        if (step > 0) put("s", JsonPrimitive(step))
    }

    /** The battle on screen is over or given up: there is nothing to go back to. */
    fun forget() {
        battles?.drop(file)
        file = ""
        head = null
    }

    /** Takes one battle off the list. */
    fun forget(id: String) {
        if (id == file) forget() else battles?.drop(id)
    }

    /**
     * Goes back to a battle from the list. It is on screen at once, as it was. In multiplayer the
     * others are then looked for: see [look].
     */
    fun resume(id: String) {
        val (h, lines) = battles?.read(id) ?: return
        fun s(k: String) = (h[k] as? JsonPrimitive)?.content ?: ""
        leaveNet()
        val net = s("kind") != "bots"
        mission = Campaign.MISSIONS.firstOrNull { it.id == s("mission") }
        val cfg = Wire.cfg(h["cfg"] as JsonObject, battles!!.list().first { it.id == id }.mapId)
        me = s("me").toInt()
        if (!net && mission == null) {
            mapId = cfg.map.removePrefix("old_")
            level = s("level")
            rules = cfg.rules.copy(guard = true)
            again = cfg
        }
        replay(cfg, lines.map { it["b"] as JsonObject }, net)
        step = (lines.lastOrNull()?.get("s") as? JsonPrimitive)?.content?.toInt() ?: 0
        file = id
        head = h
        if (sim.s.over != null) forget() else if (net) look()
    }

    /**
     * How long this device has looked for the others, and whoever left on purpose just before: a
     * bot plays for them.
     */
    private var looked = 0f
    private var without = emptySet<Int>()
    /**
     * This device lost the others and has to look for them again, once the turn that is playing out
     * is over.
     */
    private var lost = false

    /**
     * Looks for the others of the multiplayer battle on screen. Every device has all of it, so
     * whoever comes first opens it and the rest find them: this device asks around for a few
     * seconds as a guest, and if nobody has the battle open it opens it itself. The players' seats
     * decide who waits longest, so that two don't both open it.
     */
    private fun look(gone: Set<Int> = emptySet()) {
        val (h, lines) = battles?.read(file) ?: return
        fun s(k: String) = (h[k] as JsonPrimitive).content
        looked = 0f
        without = gone
        lost = false
        val seat = me
        net?.drop()
        val my = s("id")
        val room =
            if (s("kind") == "lan") LanGuest(s("info"), my, seats(h).filter { it != my }.toSet())
            else CodeRoom(s("info"), false, my)
        attach(
            Session(
                room,
                my,
                s("name"),
                Session.Back(
                    Wire.cfg(h["cfg"] as JsonObject).seed,
                    lines.map { it["b"] as JsonObject },
                ),
            )
        )
        me = seat
    }

    /** Opens the battle on screen for the others to come back to. */
    private fun open() {
        val (h, lines) = battles?.read(file) ?: return
        fun s(k: String) = (h[k] as JsonPrimitive).content
        net?.drop()
        val my = s("id")
        val lan = s("kind") == "lan"
        attach(
            Session(
                if (lan) LanHost(s("name"), myId = my) else CodeRoom(s("info"), true, my),
                my,
                s("name"),
            )
        )
        if (lan) scanLan(true)
        net!!.restore(h, lines.map { it["b"] as JsonObject }, without)
    }

    private fun seats(h: JsonObject) =
        (h["ids"] as JsonArray).map { (it as JsonPrimitive).content }.filter { it != "" }

    /**
     * Every frame: finds the others again, on the way back to a battle and when a connection was
     * lost.
     */
    private fun search(dt: Float) {
        val n = net ?: return
        val h = head ?: return
        if (running || file == "" || sim.s.over != null) return
        if (lost || dropped(n)) {
            look(without)
            return
        }
        val ids = seats(h)
        if (n.goingBack && !n.mismatch) {
            if (n.room.state == "online" || n.room.kind == "lan") looked += dt
            // with nobody else left who could have it open there is nothing to wait for
            val could =
                ids.filter {
                    it !in
                        without.map { i ->
                            (h["ids"] as JsonArray).getOrNull(i)?.let { j ->
                                (j as JsonPrimitive).content
                            }
                        }
                }
            if (n.phase == "closed" || could.size < 2 || looked > 3.5f + could.indexOf(n.myId) * 2f)
                open()
        }
        // two opened it at the same moment: the one with the later seat goes to the other
        else if (n.host && n.missing().isNotEmpty()) {
            val others = n.room.rivals() + (scan?.list()?.map { it.id } ?: emptyList())
            if (others.any { it != n.myId && it in ids && ids.indexOf(it) < ids.indexOf(n.myId) })
                look(without)
        } else if (scan != null) scanLan(false)
    }

    /**
     * The one who had the battle open is gone without a word: their connection failed, or their
     * game was closed.
     */
    private fun dropped(n: Session) = n.phase == "closed" && n.ids.isNotEmpty() && n.notice == null

    /**
     * Somebody left, and this player keeps playing. If it was the one who had the battle open, it
     * is opened again without them.
     */
    fun keepPlaying() {
        val n = net ?: return
        val seat = n.notice?.seat ?: return
        val open = n.phase == "play"
        n.keep()
        if (!open) {
            without = setOf(seat)
            lost = true
        }
    }

    /** Every turn of the battle on screen so far. */
    private val log = ArrayList<Map<Int, Orders>>()

    /** A battle from its start with these turns played, none of it drawn. */
    private fun work(cfg: Cfg, turns: List<Map<Int, Orders>>): Sim {
        val g = Sim.create(cfg)
        mission?.setup?.invoke(g)
        g.refresh()
        for (b in turns) {
            if (g.s.over != null) break
            g.begin(b)
            var k = 0
            while (k++ < g.ticks && g.s.over == null) g.step()
            if (g.s.over == null) g.end()
        }
        g.ev = ArrayList()
        return g
    }

    private fun replay(cfg: Cfg, turns: List<JsonObject>, room: Boolean) {
        begin(cfg, room)
        log.addAll(turns.map(Wire::bundle))
        sim = work(cfg, log)
        ways.clear()
        view.fog(sim.vis[team], 0f, true)
        firstHere()
    }

    /** The battle as it really stands, while the last turn is being watched again. */
    private var live: Sim? = null

    private fun now() = live ?: sim

    /**
     * Shows the last turn again. The battle itself does not move, and a plan already made is kept.
     */
    fun replayTurn() {
        if (running || log.isEmpty() || attract || edit != null) {
            ui("deny")
            return
        }
        val g = work(sim.s.cfg, log.dropLast(1))
        live = sim
        sim = g
        sim.begin(log.last())
        show()
    }

    fun stopReplay() {
        sim = live ?: return
        live = null
        running = false
        acc = 0f
        before.clear()
    }

    private fun attach(s: Session) {
        net = s
        netTurns.clear()
        scanLan(false)
        s.onStart = { cfg, seat ->
            me = seat.coerceAtLeast(0)
            mission = null
            netTurns.clear()
            without = emptySet()
            begin(cfg)
            file = Net.newId()
            head = netHead(s)
            battles?.start(file, head!!)
        }
        s.onResume = { cfg, seat, turns ->
            stopReplay()
            val was = file.ifEmpty { Net.newId() }
            netTurns.clear()
            me = seat.coerceAtLeast(0)
            // most of the time the battle on screen is the one everybody else has, and then nothing
            // on it is touched
            if (running || s.redo || battles?.read(was)?.second?.map { it["b"] } != turns) {
                mission = null
                replay(cfg, turns, true)
            }
            file = was
            without = emptySet()
            head = netHead(s)
            if (sim.s.over != null) forget()
            else battles?.start(file, head!!, turns.map { JsonObject(mapOf("b" to it)) })
        }
        s.onTurn = { b -> netTurns.add(b) }
        s.onTalk = { seat, kind, d -> runCatching { listen(seat, kind, d) } }
        s.botOrders = { i ->
            bot.orders(now(), i, now().s.cfg.players[i].diff ?: "normal", memory[i])
        }
        s.alive = { now().s.players.getOrNull(it)?.alive == true }
        s.turn = { now().s.turn }
        s.hash = { now().hash() }
    }

    /**
     * Leaves the room. A battle stays in the list to go back to; [forGood] takes it off and tells
     * the others so.
     */
    fun leaveNet(forGood: Boolean = false) {
        net?.close(if (forGood) "end" else "pause")
        if (forGood) forget()
        file = ""
        head = null
        net = null
        netTurns.clear()
        scanLan(false)
        me = 0
    }

    /** Does something with the room, if there is one: the lobby's buttons use this. */
    fun net(f: (Session) -> Unit) {
        net?.let(f)
    }

    /** Starts or stops listening for hosts on the local network. */
    fun scanLan(on: Boolean) {
        if (on && scan == null) scan = LanScan()
        else if (!on) {
            scan?.close()
            scan = null
        }
    }

    private fun roomHud(n: Session) =
        NetHud(
            n.room.kind,
            n.host,
            n.room.state,
            n.room.info,
            n.phase,
            n.map,
            runCatching { Data.map(n.map).name }.getOrDefault(""),
            n.slots.map {
                NetSlot(
                    it.kind,
                    it.name,
                    it.team,
                    it.level,
                    it.id == n.myId,
                    it.ready || it.kind == "ai",
                    it.color,
                    it.id.startsWith("here"),
                    it.id != "" && it.id == n.hostId,
                )
            },
            if (n.host) n.canStart() else "",
            n.note.ifEmpty { if (n.room.state == "failed") n.room.error else "" },
            n.rules,
            (n.goingBack && !n.mismatch) || dropped(n),
            n.missing(),
            if (n.slots.size > 2) n.teamSet else "",
            n.notice?.what ?: "",
            n.notice?.by ?: "",
            n.mismatch,
        )

    // --- the map editor ---
    /** The map being made, while the editor is on screen. */
    var edit: MapEdit? = null
        private set

    /** The editor's map, kept while it is being tried out in a battle, to go back to. */
    private var draft: MapEdit? = null
    private val painted =
        HashMap<
            Int,
            Rgb,
        >() // tiles changed by the stroke in progress, shown as flat colour until the landscape is
    // rebuilt
    private var painting = false

    /** Opens the editor on a map. */
    fun editMap(e: MapEdit) {
        leaveNet()
        edit = e
        draft = e
        mission = null
        attract = false
        rebuildEdit(false)
    }

    /** Back to the editor after trying the map out. */
    fun backToEdit() {
        draft?.let {
            edit = it
            mission = null
            attract = false
            rebuildEdit(false)
        }
    }

    /** Leaves the editor. The main menu's backdrop goes back to an ordinary map. */
    fun closeEdit() {
        edit = null
        draft = null
        newMatch(if (mapId.startsWith("u_")) "fords" else mapId)
    }

    fun editBrush(ch: Char) {
        edit?.let {
            it.brush = ch
            if (ch != '!') it.unit = ""
        }
    }

    /** Picks a unit to place, "-" to take units off, or "" for neither. */
    fun editUnit(kind: String) {
        edit?.let {
            it.brush = '!'
            it.unit = kind
        }
    }

    /** Picks whose units are placed. Their pictures are drawn again in that side's colour. */
    fun editSide(side: Char) {
        edit?.let {
            if (it.side != side) {
                it.side = side
                portraits.clear()
            }
        }
    }

    /** Makes a side of the map being edited a bot's or a player's, or moves it to the next team. */
    fun editBot(side: Char, bot: Boolean) {
        edit?.let { it.forBot(side, bot) }
    }

    fun editTeam(side: Char) {
        edit?.let {
            it.nextTeam(side)
            portraits.clear()
            rebuildEdit(true)
        }
    }

    /**
     * The colours the sides are shown in while a map is being made: only to tell them apart, and
     * teams from each other.
     */
    private fun editColors(e: MapEdit) = Data.colorsFor(e.sides().map { e.teamOf(it) })

    private fun sideColor() =
        edit?.let { e -> editColors(e).getOrNull(e.sides().indexOf(e.side)) } ?: 0

    fun editMirror() {
        edit?.let { it.mirror = !it.mirror }
    }

    fun editUndo() {
        if (edit?.undo() == true) {
            ui("click")
            rebuildEdit(true)
        } else ui("deny")
    }

    fun editTheme(theme: String) {
        edit?.let {
            it.theme = theme
            rebuildEdit(true)
        }
    }

    fun editName(name: String) {
        edit?.let { if (name.isNotBlank()) it.name = name.trim() }
    }

    /** One more picture for the lists of what to build, until they are all there. */
    private fun nextPortrait(color: Int) {
        (Data.STRUCTURES + Data.VEHICLES + "hq")
            .firstOrNull { !portraits.containsKey(it) }
            ?.let { portraits[it] = view.portrait(it, color, PORTRAIT_W, PORTRAIT_H) }
    }

    /**
     * Builds the landscape again from the editor's text. Every base gets a headquarters so its
     * place and colour show.
     */
    private fun rebuildEdit(keepView: Boolean) {
        val e = edit ?: return
        val m = e.map()
        Data.register(m)
        val r = view.rig
        val cam = floatArrayOf(r.tx, r.tz, r.td, r.ty)
        sim =
            Sim.create(
                Cfg(
                    m.id,
                    1,
                    null,
                    false,
                    editColors(e).let { c ->
                        m.starts.indices.map { PlayerCfg("Base ${it + 1}", "idle", it, c[it], it) }
                    },
                )
            )
        view.load(sim)
        plan = Plan()
        undo.clear()
        selected = 0
        group.clear()
        adding = false
        placing = null
        aiming = false
        menu = ""
        running = false
        before.clear()
        painted.clear()
        if (keepView) {
            r.tx = cam[0]
            r.tz = cam[1]
            r.td = cam[2]
            r.ty = cam[3]
        } else {
            view.lookWhole()
            r.ty = 0f
        }
        view.clampCam()
        view.jump()
        view.fog(null, 0f, true)
    }

    private fun paintAt(x: Float, y: Float) {
        val e = edit ?: return
        val t = view.tileAt(x, y)
        val land = e.brush in MapText.LAND_CHARS
        val fresh = painted.isEmpty()
        if (e.brush == '!') {
            if (e.paint(t[0], t[1])) {
                ui("tick")
                for (p in listOf(t, e.opposite(t[0], t[1]))) if (
                    p[0] in 0 until e.w && p[1] in 0 until e.h
                )
                    painted[p[1] * e.w + p[0]] =
                        e.unitAt(p[0], p[1])?.let {
                            Rgb.hex(
                                Data.COLORS[
                                        editColors(e).getOrElse(e.sides().indexOf(it.side)) { 0 }]
                            )
                        } ?: tint('.')
            } else if (e.refused != "" && fresh && !moved) ui("deny")
            return
        }
        if (e.paint(t[0], t[1])) {
            ui("tick")
            for (p in listOf(t, e.opposite(t[0], t[1]))) if (
                p[0] in 0 until e.w && p[1] in 0 until e.h && (!land || e.at(p[0], p[1]) != ' ')
            )
                painted[p[1] * e.w + p[0]] = tint(if (land) e.brush else e.at(p[0], p[1]))
        }
    }

    private fun tint(ch: Char) =
        when (ch) {
            '#' -> Rgb.of(0.35f, 0.33f, 0.36f)
            '~' -> Rgb.of(0.15f, 0.5f, 0.85f)
            't' -> Rgb.of(0.2f, 0.6f, 0.25f)
            'c' -> Rgb.of(0.6f, 0.45f, 0.3f)
            'o' -> Rgb.of(0.75f, 0.75f, 0.78f)
            'H',
            in 'A'..'F' -> Renderer.YELLOW
            'N' -> Rgb.of(1f, 0.55f, 0.15f)
            ' ' -> Rgb.of(0.02f, 0.02f, 0.03f)
            in '1'..'9' -> Rgb.of(0.35f, 0.88f, 1f)
            'j' -> Rgb.of(0.25f, 0.5f, 0.2f)
            'd' -> Rgb.of(0.75f, 0.55f, 0.32f)
            'i' -> Rgb.of(0.72f, 0.82f, 0.9f)
            'l' -> Rgb.of(0.42f, 0.3f, 0.3f)
            else -> Rgb.of(0.6f, 0.62f, 0.5f)
        }

    /** Seconds left to plan this turn, where the battle's rules set a planning time. */
    private var planLeft = 0f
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
        private set

    private var step = 0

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
                c.rules.copy(guard = true),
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
            keep(
                mapOf("level" to botLevel)
            ) // trying a map out from the editor is not a battle to go back to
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
    private fun firstHere() {
        here.firstOrNull { sim.s.players[it].alive }?.let { if (here.size > 1) hand(it) }
    }

    /** Gets a battle against bots ready to be written down when its first turn is played. */
    private fun keep(more: Map<String, String>) {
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

    private fun begin(cfg: Cfg, room: Boolean = net != null) {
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

    // --- questions the plan needs answered ---
    private fun type(e: Ent) = Data.T.getValue(e.t)

    private fun mine(e: Ent) = e.o == me

    private fun px(e: Ent) = sim.posX(e).toFloat()

    private fun pz(e: Ent) = sim.posY(e).toFloat()

    private fun spent(): Int =
        plan.builds.sumOf { Data.T.getValue(it.first).cost } +
            plan.units.values.sumOf { d -> d.make?.let { Data.T.getValue(it).cost } ?: 0 } +
            plan.ups.sumOf { (id, u) -> sim.byId[id]?.let { Data.up(it.t, u)?.cost } ?: 0 } +
            plan.units.entries.sumOf { (id, d) ->
                if (d.strike != null) sim.byId[id]?.let { sim.orbitalCost(it) } ?: 0 else 0
            }

    private fun energy() = sim.s.players[me].energy - spent()

    private fun pending(id: Int) = plan.ups.filter { it.first == id }.map { it.second }

    private fun takenPads() = plan.builds.map { sim.key(it.second, it.third) }.toSet()

    private fun freePads() =
        sim.map.zone.keys
            .sorted()
            .map { intArrayOf(it % sim.w, it / sim.w) }
            .filter { sim.canPlace(me, "laser", it[0], it[1], takenPads()) }

    private fun change(f: () -> Unit) {
        if (toldBad) told = ""
        undo.add(plan.copy())
        if (undo.size > 60) undo.removeAt(0)
        f()
        plan.units.keys.removeAll { it < 0 && plan.units[-it]?.make == null }
    } // the orders of a vehicle that was taken back

    // --- vehicles that are ordered but not there yet ---
    /**
     * Every vehicle ordered for the coming turn, standing where it will appear. It is a unit like
     * any other to whoever plans, and only to them: it can be picked and sent somewhere before it
     * is built. Its id is its factory's, negative, and so its orders are in the plan beside
     * everyone else's. The path it starts with is the factory's.
     */
    private fun coming(): Map<Int, Ent> {
        if (running || waiting() || edit != null || plan.units.values.none { it.make != null })
            return emptyMap()
        val l =
            plan.units.entries
                .filter { it.key > 0 && it.value.make != null }
                .sortedBy { it.key }
                .mapNotNull { (id, d) ->
                    sim.byId[id]?.let { Triple(it, d.make!!, plan.units[-id]) }
                }
        fun at(p: List<IntArray>?) = p?.joinToString { "${it[0]},${it[1]}" }
        val key =
            "${sim.s.turn} $me ${plan.builds} " +
                l.joinToString { (f, kind, d) ->
                    "${f.id} $kind ${at(pathOf(f))} ${at(d?.p)} ${d?.t} ${d?.g?.let { listOf(it) }.let(::at)}"
                }
        if (key != comingKey) {
            comingKey = key
            val taken = takenPads().toMutableSet()
            coming =
                l.mapNotNull { (f, kind, _) ->
                        sim.arrival(f, kind, first(f.id) ?: UnitOrder(), pathOf(f), taken)?.let {
                            newcomer(f, kind, pathOf(f), it).also { e ->
                                taken.add(sim.key(e.x, e.y))
                            }
                        }
                    }
                    .associateBy { it.id }
        }
        return coming
    }

    private var comingKey = ""
    private var coming = emptyMap<Int, Ent>()

    private fun newcomer(f: Ent, kind: String, path: List<IntArray>, at: IntArray) =
        Ent(-f.id, kind, f.o, at[0], at[1]).also {
            it.hp = sim.stats(it).hp
            it.sh = sim.stats(it).shield
            it.path = ArrayList(path)
        }

    /** The orders a new vehicle was given itself, or null if it follows its factory's. */
    private fun first(factory: Int): UnitOrder? =
        plan.units[-factory]
            ?.takeIf { it.p != null || it.t != null || it.g != null }
            ?.let { UnitOrder(it.p, it.t, it.g) }

    /** A unit by its id, on the board or on its way. */
    private fun ent(id: Int): Ent? = if (id < 0) coming()[id] else sim.byId[id]

    private fun units(): List<Ent> =
        coming().let { if (it.isEmpty()) sim.s.ents else sim.s.ents + it.values }

    private fun spot(e: Ent) = if (e.id < 0) view.screen(e.t, e.x, e.y) else view.screen(e.id)

    /** Takes back the order for the new vehicle that is selected. */
    fun takeBack() {
        val f = -selected
        if (f <= 0 || running || waiting()) return
        val d = plan.units[f] ?: return
        change { d.make = null }
        adding = false
        group.clear()
        selected = f
        ui("click")
    }

    // --- buttons ---
    /** Opens the list of structures, or of vehicles if a factory is selected. */
    fun build() {
        if (running || waiting()) return
        placing = null
        val e = ent(selected)
        menu =
            if (menu == "build" || menu == "vehicles") ""
            else if (e != null && mine(e) && e.t == "factory") "vehicles" else "build"
    }

    fun upgrades() {
        if (running || waiting()) return
        placing = null
        val e = ent(selected)
        if (e == null || !mine(e) || Data.UP[e.t] == null) {
            menu = ""
            refuse("Tap the unit or building to upgrade first")
            return
        }
        if (e.id < 0) {
            refuse("It can be upgraded once it is built")
            return
        }
        menu = if (menu == "upgrades") "" else "upgrades"
    }

    fun closeMenu() {
        menu = ""
        placing = null
        aiming = false
        firing = false
        marking = false
        boxing = false
    }

    fun deselect() {
        closeMenu()
        selected = 0
        group.clear()
        adding = false
    }

    private fun select(id: Int) {
        if (id != selected) {
            adding = false
            group.clear()
        }
        selected = id
    }

    private fun mobile(e: Ent) = mine(e) && type(e).speed != 0.0

    /** Who an order goes to: the selected vehicle, and the rest of its group if it has one. */
    private fun crew(): List<Ent> {
        val e = ent(selected) ?: return emptyList()
        return if (group.size > 1 && e.id in group) group.mapNotNull(::ent).filter { mobile(it) }
        else listOf(e)
    }

    /** Picks every vehicle of the selected one's kind. Double-tapping a vehicle does the same. */
    fun selectKind() {
        val e = ent(selected) ?: return
        if (!mobile(e)) return
        group = LinkedHashSet(units().filter { mobile(it) && it.t == e.t }.map { it.id })
        adding = false
        ui("select")
    }

    /** Picks every vehicle that can fight. */
    fun selectArmy() {
        val all = units().filter { mobile(it) && type(it).w != null }
        if (all.isEmpty()) {
            refuse("You have no vehicles that can fight yet")
            return
        }
        if (ent(selected)?.let { it in all } != true) selected = all[0].id
        closeMenu()
        group = LinkedHashSet(all.map { it.id })
        adding = false
        ui("select")
    }

    /** Remembers the vehicles picked now as group 0, 1 or 2. */
    fun saveGroup(i: Int) {
        val now = crew().map { it.id }.filter { it > 0 }
        if (i !in saved.indices || now.isEmpty()) {
            ui("deny")
            return
        }
        saved[i] = now
        ui("buy")
    }

    /** Picks a saved group again, whoever of it is still there. */
    fun pickGroup(i: Int) {
        val now =
            saved.getOrNull(i)?.filter { id -> sim.byId[id]?.let { mobile(it) } == true }
                ?: emptyList()
        if (now.isEmpty()) {
            ui("deny")
            return
        }
        selected = now[0]
        group = LinkedHashSet(now)
        adding = false
        menu = ""
        placing = null
        aiming = false
        ui("select")
    }

    /** Switches adding stops on or off: while on, each tapped tile is one more stop on the way. */
    fun addStop() {
        val e = ent(selected)
        if (running || e == null || !mobile(e)) {
            ui("deny")
            return
        }
        adding = !adding
        ui("click")
    }

    /**
     * The weapon of a unit that can be told to fire at a tile, whoever is or is not standing there.
     */
    private fun lobber(e: Ent) =
        if (mine(e)) sim.stats(e).w?.takeIf { it.ind && it.kind != "rocket" } else null

    /** Picks a tile for the selected unit to fire at, or takes that back. */
    fun fireAtTile() {
        val e = ent(selected)
        if (running || waiting() || e == null || lobber(e) == null) {
            ui("deny")
            return
        }
        val d = plan.units[e.id]
        if (d?.g != null) {
            change { d.g = null }
            ui("click")
            return
        }
        val on = !firing
        closeMenu()
        firing = on
        ui("click")
    }

    private fun idlers() =
        units().filter {
            mobile(it) &&
                it.path.isEmpty() &&
                it.tgt == 0 &&
                it.g == null &&
                plan.units[it.id].let { d ->
                    d == null ||
                        (d.p == null &&
                            d.t == null &&
                            d.g == null &&
                            !d.special &&
                            d.strike == null)
                }
        }

    /** Picks the next vehicle that has nothing to do and goes to it. */
    fun nextIdle() {
        val l = idlers()
        if (running || l.isEmpty()) {
            refuse("Every vehicle has orders")
            return
        }
        val e = l[(l.indexOfFirst { it.id == selected } + 1) % l.size]
        deselect()
        selected = e.id
        view.look(e.x, e.y)
        ui("select")
    }

    /** Goes to this player's headquarters. */
    fun home() {
        sim.s.ents.firstOrNull { mine(it) && it.t == "hq" }?.let { view.look(it.x, it.y) }
    }

    /** Switches the box on: the next drag picks every vehicle inside it. */
    fun boxSelect() {
        if (running) {
            ui("deny")
            return
        }
        val on = !boxing
        closeMenu()
        boxing = on
        ui("click")
    }

    /** Switches marking on: the next tap shows a spot to the players on this side. */
    fun mark() {
        val on = !marking
        closeMenu()
        marking = on
        ui("click")
    }

    /** Says something to everyone in the battle. */
    fun say(text: String) {
        val t = text.trim().take(80)
        if (t == "" || net == null) return
        heard(net!!.name, t)
        net!!.talk("chat", buildJsonObject { put("x", JsonPrimitive(t)) })
    }

    private fun heard(who: String, text: String) {
        said.add(Triple(who, text, time + 14f))
        while (said.size > 5) said.removeAt(0)
    }

    private fun listen(seat: Int, kind: String, d: JsonObject) {
        fun n(k: String) = (d[k] as JsonPrimitive).content
        val who = sim.s.cfg.players.getOrNull(seat)?.name ?: return
        when (kind) {
            "plan" -> allied[seat] = Wire.orders(d)
            "ping" -> {
                pings.add(floatArrayOf(n("x").toFloat(), n("y").toFloat(), 3f))
                tell("$who marked a spot", 3f)
                ui("ready")
            }
            "chat" -> {
                heard(who, n("x").take(80))
                ui("click")
            }
        }
    }

    /**
     * Turns play out at normal speed, twice as fast or half as fast. In a multiplayer battle not
     * slower, so that nobody is waited for.
     */
    fun nextSpeed() {
        setOpt(
            opt.copy(
                speed =
                    when {
                        opt.speed == 1f -> 2f
                        opt.speed == 2f && net == null -> 0.5f
                        else -> 1f
                    }
            )
        )
        ui("click")
    }

    /** Takes back orders that were already given, to plan on, as long as the turn has not begun. */
    fun changeOrders() {
        if (waiting() && !running) {
            net?.unlock()
            ui("click")
        }
    }

    /**
     * The selected unit's special ability, for this turn. Most are simply switched on (press again
     * to take it back). The drone's orbital strike needs a tile: pressing this starts aiming, and
     * the next tap on a tile in reach sets it.
     */
    fun special() {
        if (running || waiting()) return
        val e = ent(selected)
        val sp = e?.let { Data.SPECIALS[it.t] }
        if (e == null || sp == null || !mine(e)) {
            refuse("Tap a vehicle with a special ability first")
            return
        }
        whySpecial(e)?.let {
            refuse(it)
            return
        }
        menu = ""
        placing = null
        val d = plan.units[e.id]
        if (sp.aim) {
            if (d?.strike != null) {
                change { d.strike = null }
                aiming = false
                ui("click")
            } else if (energy() < sim.orbitalCost(e)) refuse(short(sim.orbitalCost(e)))
            else {
                aiming = !aiming
                ui("click")
            }
        } else {
            change {
                val q = plan.units.getOrPut(e.id) { Draft() }
                q.special = !q.special
            }
            ui("click")
        }
    }

    /** Why a unit's special ability can't be used now, or null if it can. */
    private fun whySpecial(e: Ent): String? {
        val sp = Data.SPECIALS[e.t] ?: return null
        return when {
            e.id < 0 -> "It can use ${sp.name} once it is built"
            sp.id == "orbital" && !sim.s.cfg.rules.orbital -> "${sp.name} is off in this battle"
            e.sc > 0 -> "${sp.name} is ready in ${e.sc} ${if (e.sc == 1) "turn" else "turns"}"
            sp.need != null && sp.need !in e.up && sp.need !in pending(e.id) ->
                Data.up(e.t, sp.need)!!.name.let { n ->
                    if (n == sp.name) "$n is an upgrade it doesn't have yet"
                    else "${sp.name} needs the $n upgrade"
                }
            else -> null
        }
    }

    private fun short(cost: Int) = "Not enough energy: it costs $cost and you have ${energy()}"

    /** Has a unit anything to do, whether told so now or on an earlier turn? */
    private fun busy(e: Ent): Boolean {
        val d = plan.units[e.id]
        val anew = d != null && (d.p != null || d.t != null || d.g != null)
        return d?.p?.isNotEmpty() == true ||
            d?.t != null ||
            d?.g != null ||
            d?.special == true ||
            d?.strike != null ||
            (!anew && (e.path.isNotEmpty() || e.tgt != 0 || e.g != null))
    }

    /**
     * The picked units stop where they are and forget what they were told, on this turn or an
     * earlier one. For a factory: its new vehicles stay beside it.
     */
    fun stop() {
        val who = crew().filter { mine(it) && busy(it) }
        if (running || waiting() || who.isEmpty()) return
        change {
            for (e in who) plan.units
                .getOrPut(e.id) { Draft() }
                .let {
                    it.p = emptyList()
                    it.t = null
                    it.g = null
                    it.special = false
                    it.strike = null
                }
        }
        adding = false
        ui("click")
    }

    /** The back button: puts away whatever is open. False if there was nothing to put away. */
    fun back(): Boolean {
        if (placing != null || aiming || firing || marking || boxing || menu != "") {
            closeMenu()
            return true
        }
        if (selected != 0) {
            deselect()
            return true
        }
        return false
    }

    /** A line of the open menu was picked. */
    fun choose(id: String) {
        if (running || waiting()) return
        val why = whyNot(id)
        if (why != "") refuse(why)
        else {
            picked(id)
            ui("buy")
        }
    }

    /**
     * The units an upgrade is for: the selected one, or all of its kind that are picked with it.
     */
    private fun kin(): List<Ent> {
        val e = ent(selected) ?: return emptyList()
        return crew().filter { it.t == e.t && it.id > 0 }
    }

    /** Why one unit can't have an upgrade, energy aside, or "". */
    private fun locked(e: Ent, u: Upgrade): String {
        val have = e.up + pending(e.id)
        fun name(id: String) = Data.up(e.t, id)!!.name
        val other =
            Data.UP.getValue(e.t).firstOrNull { it.id in have && (it.ex == u.id || u.ex == it.id) }
        return if (u.id in e.up) "It has this already"
        else if (other != null) "Not together with ${other.name}"
        else if (u.req != null && u.req !in have) "Needs ${name(u.req)} first" else ""
    }

    /**
     * Why a line of the open menu can't be had right now, or "" if it can (or can be taken back).
     */
    private fun whyNot(id: String): String {
        val e = ent(selected)
        return when (menu) {
            "build" -> Data.T.getValue(id).cost.let { if (energy() < it) short(it) else "" }
            "vehicles" -> {
                val made = plan.units[selected]?.make
                val was = made?.let { Data.T.getValue(it) }
                val t = Data.T.getValue(id)
                if (made == id) ""
                else
                    sim.whyNot(
                            me,
                            e,
                            id,
                            pending(selected),
                            heavyOrders() - (if (was?.arm == true) 1 else 0),
                        )
                        .ifEmpty { if (energy() + (was?.cost ?: 0) < t.cost) short(t.cost) else "" }
            }
            "upgrades" -> {
                val u = e?.let { Data.up(it.t, id) } ?: return ""
                if (id in pending(e.id)) ""
                else
                    kin()
                        .map { locked(it, u) }
                        .let { l ->
                            if ("" in l) (if (energy() < u.cost) short(u.cost) else "")
                            else l.first()
                        }
            }
            else -> ""
        }
    }

    private fun picked(id: String) {
        val e = ent(selected)
        when (menu) {
            "build" -> {
                placing = id
                menu = ""
            }
            "vehicles" ->
                if (e != null)
                    change {
                        val d = plan.units.getOrPut(e.id) { Draft() }
                        if (d.make == id) d.make = null
                        else {
                            d.make = id
                            plan.units.remove(-e.id)
                            menu = ""
                            adding = false
                            group.clear()
                            selected = -e.id
                        }
                    } // the new vehicle is picked, ready to be sent somewhere
            "upgrades" ->
                if (e != null)
                    change {
                        val u = Data.up(e.t, id)!!
                        if (
                            id in pending(e.id)
                        ) { // taken back, and with it whatever was ordered on the strength of it
                            val gone = arrayListOf(id)
                            for (o in Data.UP.getValue(e.t)) if (o.req in gone) gone.add(o.id)
                            for (q in kin()) {
                                plan.ups.removeAll { it.first == q.id && it.second in gone }
                                plan.units[q.id]?.let { d ->
                                    if (d.make?.let { Data.VEHICLE_NEEDS[it] } in gone)
                                        d.make = null
                                    if (Data.SPECIALS[q.t]?.need in gone) {
                                        d.special = false
                                        d.strike = null
                                    }
                                }
                            }
                        } else
                            for (q in kin()) if (locked(q, u) == "" && energy() >= u.cost)
                                plan.ups.add(q.id to id)
                    }
        }
    }

    private fun heavyOrders() =
        plan.units.values.count { d -> d.make?.let { Data.T.getValue(it).arm } == true }

    fun undo() {
        if (!running && undo.isNotEmpty()) plan = undo.removeAt(undo.size - 1)
    }

    /** Locks the plan in: the bot plans too, and both play out together. */
    fun execute() {
        if (running || sim.s.over != null || edit != null) return
        if (handTo != "") return
        val mineOrders = orders()
        // in a multiplayer battle the orders go to the host, and the turn starts when the host
        // sends everyone's back
        net?.let { n ->
            if (n.phase == "play") {
                if (!n.locked && sim.s.players[me].alive) {
                    n.lock(mineOrders)
                    ui("execute")
                    placing = null
                    aiming = false
                    adding = false
                    menu = ""
                }
            } else ui("deny")
            return
        }
        lockHere(mineOrders)
    }

    /**
     * Takes these orders over as the plan, as if they had been given by hand. The checks use it.
     */
    fun planAs(o: Orders) {
        plan =
            Plan(
                HashMap(
                    o.units.mapValues { (_, u) ->
                        Draft(u.p, u.t, u.make, u.special, u.strike, u.g)
                    }
                ),
                ArrayList(o.builds),
                ArrayList(o.ups),
            )
    }

    private fun orders() =
        Orders(
            plan.ups,
            plan.builds,
            plan.units
                .filterKeys { it > 0 }
                .mapValues { (id, d) ->
                    UnitOrder(
                        d.p,
                        d.t,
                        d.g,
                        d.special,
                        d.strike,
                        d.make,
                        if (d.make != null) first(id) ?: UnitOrder() else null,
                    )
                },
        )

    // --- one device passed round ---
    /**
     * The seats of the people at this device, and the orders of those who have planned this turn.
     */
    private var here = listOf(0)
    private val held = HashMap<Int, Orders>()
    /** Who the device goes to next. While this is set the board is covered. */
    private var handTo = ""

    /** One player at this device is done: the next one plans, or the turn begins. */
    private fun lockHere(o: Orders) {
        held[me] = o
        val next = here.firstOrNull { it !in held && sim.s.players[it].alive }
        if (next != null) {
            ui("execute")
            hand(next)
        } else {
            val all = withBots(held.toMap())
            held.clear()
            run(all)
        }
    }

    /**
     * Gives the device to another player: their plan is empty and nothing is seen until they say
     * they have it.
     */
    private fun hand(seat: Int) {
        me = seat
        plan = Plan()
        undo.clear()
        for (i in saved.indices) saved[i] = emptyList()
        deselect()
        portraits.clear()
        planLeft = sim.s.cfg.rules.plan.toFloat()
        if (here.count { sim.s.players[it].alive } > 1) {
            handTo = sim.s.cfg.players[seat].name
            view.fog(ByteArray(sim.w * sim.h), 0f, true)
        }
    }

    /** The next player has the device. */
    fun takeOver() {
        handTo = ""
        view.fog(sim.vis[team], 0f, true)
        home()
    }

    /** A battle being set up on this device. */
    private var setup: Session? = null

    /**
     * Starts setting one up, as it was left last time. [name] is the player's own. [people]: for
     * several players on this device, rather than one against bots.
     */
    fun setUp(name: String, people: Boolean) {
        if (setup?.phase != "lobby") {
            val was = setup
            setup =
                Session(HereRoom(), "me", name).also { n ->
                    if (was != null && runCatching { Data.map(was.map) }.isSuccess) {
                        n.setMap(was.map)
                        n.setRules(was.rules)
                        was.slots.forEachIndexed { i, o ->
                            n.slots.getOrNull(i)?.let {
                                it.kind = o.kind
                                it.id = o.id
                                it.name = o.name
                                it.team = o.team
                                it.level = o.level
                                it.color = o.color
                                it.ready = true
                            }
                        }
                    }
                    n.onStart = { cfg, _ ->
                        leaveNet()
                        mission = null
                        mapId = cfg.map
                        level = cfg.players.firstOrNull { it.kind == "ai" }?.diff ?: level
                        rules = cfg.rules
                        again = cfg
                        begin(cfg)
                        if (draft == null) keep(mapOf("level" to level))
                    }
                }
        }
        setup!!.let { n ->
            if (runCatching { Data.map(n.map) }.isFailure)
                n.setMap("fords") // it was one of the player's own maps, and is gone
            n.slots.firstOrNull { it.id == "me" }?.name = name
            // to pass the device round there have to be two people at least; to play against bots,
            // only the one
            val others =
                n.slots.indices.filter { n.slots[it].id != "me" && n.slots[it].kind == "human" }
            if (people && others.isEmpty()) n.seat(n.slots.indexOfFirst { it.id != "me" }, "human")
            else if (!people) for (i in others) n.seat(i, "ai")
        }
    }

    /** Does something with the battle being set up. */
    fun setUp(f: (Session) -> Unit) {
        setup?.let(f)
    }

    /** The last battle set up here, to play it again with the same sides. */
    private var again: Cfg? = null

    /** This player's orders and the ones every bot gives for the same turn. */
    private fun withBots(mine: Map<Int, Orders>): Map<Int, Orders> =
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
    private fun timed() =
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
    private fun run(bundle: Map<Int, Orders>) {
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
    private fun show() {
        closeMenu()
        adding = false
        hqWarned = false
        running = true
        done = 0
        acc = 0f
        ui("execute")
        for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
    }

    // --- fingers ---
    private class Finger(var x: Float, var y: Float)

    private val fingers = HashMap<Int, Finger>()
    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var dragUnit = 0 // a path is being drawn from this unit
    private var dragTo: IntArray? = null
    private var dragStop = -1 // or this stop of its path is being moved
    private var tip: Tip? = null

    private fun pathOf(e: Ent): List<IntArray> =
        plan.units[e.id].let { d ->
            d?.p ?: if (d?.t == null && d?.g == null) e.path else emptyList()
        }

    /** The stop of the selected vehicle's path under a finger, or -1. */
    private fun stopAt(x: Float, y: Float): Int {
        val e = ent(selected) ?: return -1
        if (!mobile(e)) return -1
        return pathOf(e).indexOfLast { w ->
            val p = view.project(wx(Hex.planeX(w[0], w[1])), 0.1f, wx(Hex.planeY(w[1])))
            hypot(p[0] - x, p[1] - y) < slop * 2
        }
    }

    /**
     * The label for what letting go here does: the finger hides the spot, so it is said in words.
     */
    private fun tipAt(x: Float, y: Float): Tip? {
        val e = ent(dragUnit) ?: return null
        val at = tileAt(x, y)
        val who = if (dragStop >= 0) listOf(e) else crew()
        val t = if (dragStop >= 0 || e.t == "factory") null else targetAt(who, x, y)
        var tone = ""
        val text =
            when {
                t != null && sim.teamOf(t) == team -> {
                    tone = "pal"
                    "Follow ${type(t).name}"
                }
                t != null ->
                    if (who.any { q -> sim.stats(q).w?.let { sim.canHit(it, t) } == true }) {
                        tone = "hit"
                        "Attack ${type(t).name}"
                    } else {
                        tone = "bad"
                        "Can't hit ${type(t).name}"
                    }
                at == null || !sim.walk(sim.key(at[0], at[1]), type(e).cls == "a") -> {
                    tone = "bad"
                    "No way through"
                }
                e.t == "factory" -> "New vehicles go here"
                dragStop >= 0 -> "Move this stop"
                else -> "Move here"
            }
        return Tip(
            Math.round(x / view.vw * 500) / 500f,
            Math.round(y / view.vh * 500) / 500f,
            text,
            tone,
        )
    }

    private var pinch = 0f
    private var angle = 0f
    private var twist = 0f
    private var turning = false
    private var midX = 0f
    private var midY = 0f
    /**
     * How far a finger may wander and still count as a tap, in pixels. Platforms set it from the
     * screen density.
     */
    var slop = 14f

    fun pointerDown(id: Int, x: Float, y: Float) {
        if (attract) return
        fingers[id] = Finger(x, y)
        edit?.let { e
            -> // in the editor one finger paints (unless the hand is picked), two move the view
            if (fingers.size == 1) {
                downX = x
                downY = y
                moved = false
                dragUnit = 0
                dragTo = null
                painting = e.paints
                if (painting) {
                    e.stroke()
                    paintAt(x, y)
                }
            } else {
                if (painting && painted.isEmpty()) e.takeBack()
                painting = false
                moved = true
                pinch = 0f
            }
            return
        }
        if (fingers.size == 1) {
            downX = x
            downY = y
            moved = false
            dragUnit = 0
            dragTo = null
            dragStop = -1
            if (boxing || marking || handTo != "") return
            if (!running && !waiting() && !firing && !aiming && placing == null)
                stopAt(x, y)
                    .takeIf { it >= 0 }
                    ?.let {
                        dragStop = it
                        dragUnit = selected
                        return
                    }
            if (!running && !waiting())
                unitAt(x, y) { mine(it) && (type(it).speed != 0.0 || it.t == "factory") }
                    ?.let { dragUnit = it.id }
        } else {
            dragUnit = 0
            dragTo = null
            dragStop = -1
            tip = null
            box = null
            moved = true
            pinch = 0f
        }
    }

    fun pointerMove(id: Int, x: Float, y: Float) {
        val f = fingers[id] ?: return
        val ox = f.x
        val oy = f.y
        f.x = x
        f.y = y
        if (fingers.size >= 2) {
            val (a, b) = fingers.values.take(2)
            val d = max(20f, hypot(a.x - b.x, a.y - b.y))
            val an = atan2(a.y - b.y, a.x - b.x)
            val mx = (a.x + b.x) / 2
            val my = (a.y + b.y) / 2
            if (pinch > 0f) {
                view.zoom(pinch / d, mx, my)
                val q = turn(angle, an)
                twist += q
                if (turning) view.rig.ty -= q
                else if (abs(twist) > 0.17f)
                    turning = true // the view only turns after a clear twist
                view.pan(mx - midX, my - midY)
            } else {
                twist = 0f
                turning = false
            }
            pinch = d
            angle = an
            midX = mx
            midY = my
            return
        }
        if (painting) {
            paintAt(x, y)
            return
        }
        if (!moved && hypot(x - downX, y - downY) > slop) {
            moved = true
            if (dragStop >= 0) {} else if (dragUnit != 0 && !(dragUnit in group && group.size > 1))
                select(dragUnit)
            else if (dragUnit != 0) selected = dragUnit
            if (dragUnit != 0) menu = ""
        }
        if (!moved) return
        if (boxing) {
            box = floatArrayOf(minOf(x, downX), minOf(y, downY), max(x, downX), max(y, downY))
            return
        }
        if (dragUnit != 0) {
            dragTo = tileAt(x, y)
            tip = tipAt(x, y)
        } else view.pan(x - ox, y - oy)
    }

    fun pointerUp(id: Int, x: Float, y: Float) {
        val single = fingers.size == 1
        fingers.remove(id)
        pinch = 0f
        if (!single) { // two fingers let go within 12 degrees of straight: straighten up
            if (turning && abs(turn(0f, view.rig.ty)) < 0.21f) view.rig.ty += turn(view.rig.ty, 0f)
            turning = false
            twist = 0f
            return
        }
        if (edit != null) {
            if (painting) {
                painting = false
                if (painted.isNotEmpty()) rebuildEdit(true) else edit?.takeBack()
            }
            return
        }
        box?.let { b ->
            pickBox(b)
            box = null
            boxing = false
            return
        }
        val e = ent(dragUnit)
        if (!moved) tap(x, y)
        else if (e != null && dragStop >= 0) {
            val to = tileAt(x, y)
            val p = pathOf(e)
            if (to != null && dragStop < p.size) {
                change {
                    val d = plan.units.getOrPut(e.id) { Draft() }
                    d.p = p.mapIndexed { i, w -> if (i == dragStop) to else w }
                    d.t = null
                    d.g = null
                }
                ui("order")
            }
        } else if (e != null) order(crew(), x, y)
        dragUnit = 0
        dragTo = null
        dragStop = -1
        tip = null
    }

    fun pointerCancel() {
        if (painting) {
            painting = false
            if (painted.isNotEmpty()) rebuildEdit(true)
        }
        fingers.clear()
        dragUnit = 0
        dragTo = null
        dragStop = -1
        tip = null
        box = null
        pinch = 0f
    }

    /**
     * Picks every vehicle inside a box drawn on the screen, or, with none in it, whatever of this
     * player's stands there.
     */
    private fun pickBox(b: FloatArray) {
        val all =
            units().filter { e ->
                mine(e) && spot(e)?.let { it[0] in b[0]..b[2] && it[1] in b[1]..b[3] } == true
            }
        val l = all.filter { mobile(it) }.ifEmpty { all.take(1) }
        deselect()
        if (l.isEmpty()) {
            refuse("None of your units are in there")
            return
        }
        selected = l[0].id
        if (l.size > 1) group = LinkedHashSet(l.map { it.id })
        ui("select")
    }

    /**
     * Whether the overview map shows: when it is switched on, and always on a map too large to keep
     * in mind.
     */
    private val mini
        get() = opt.mini || sim.w * sim.h > 900

    /**
     * Turns the view back the way it started and puts the zoom back, staying over the same spot. In
     * the editor the whole map is in view again.
     */
    fun resetView() {
        if (edit != null) {
            view.rig.ty += turn(view.rig.ty, 0f)
            view.lookWhole()
            return
        }
        view.rig.ty += turn(view.rig.ty, 0f)
        view.rig.td = HOME_DIST
    }

    /** Mouse wheel or keys: zoom by a factor. */
    fun zoom(factor: Float) = view.zoom(factor)

    /** Zooms by a factor, keeping what is under a screen position where it is. */
    fun zoomAt(factor: Float, x: Float, y: Float) = view.zoom(factor, x, y)

    /** Turns the view by an angle, and moves it by screen pixels. */
    fun turnView(by: Float) {
        view.rig.ty += by
    }

    fun panView(dx: Float, dy: Float) = view.pan(dx, dy)

    private fun tap(x: Float, y: Float) {
        if (marking) {
            val p = view.ground(x, y)
            val at = floatArrayOf(p[0] / 2.5f - 0.5f, p[2] / 2.5f - 0.5f)
            marking = false
            pings.add(floatArrayOf(at[0], at[1], 3f))
            net?.talk(
                "ping",
                buildJsonObject {
                    put("x", JsonPrimitive(at[0]))
                    put("y", JsonPrimitive(at[1]))
                },
            )
            ui("ready")
            return
        }
        if (handTo != "") return
        if (running || waiting()) {
            select(unitAt(x, y) { true }?.id ?: 0)
            return
        }
        val tile = tileAt(x, y)
        val kind = placing
        if (kind != null) { // a structure waiting for its pad
            if (
                tile != null &&
                    sim.canPlace(me, kind, tile[0], tile[1], takenPads()) &&
                    energy() >= Data.T.getValue(kind).cost
            ) {
                change {
                    plan.builds.add(Triple(kind, tile[0], tile[1]))
                    placing = null
                }
                ui("buy")
            } else
                refuse(
                    if (energy() < Data.T.getValue(kind).cost) short(Data.T.getValue(kind).cost)
                    else "Structures go on one of the marked pads"
                )
            return
        }
        if (aiming) { // an orbital strike waiting for its tile
            val e = ent(selected)
            if (
                e != null &&
                    tile != null &&
                    Hex.dist(e.x, e.y, tile[0], tile[1]) <= Data.ORBITAL.range &&
                    energy() >= sim.orbitalCost(e)
            ) {
                change { plan.units.getOrPut(e.id) { Draft() }.strike = tile }
                aiming = false
                ui("buy")
            } else refuse("Out of range: pick a tile inside the outline")
            return
        }
        if (firing) { // a tile for the selected unit to fire at
            val e = ent(selected)
            val w = e?.let { lobber(it) }
            val far = if (e != null && tile != null) Hex.dist(e.x, e.y, tile[0], tile[1]) else 99
            if (w != null && far <= w.range && far >= w.min) {
                change {
                    plan.units
                        .getOrPut(e!!.id) { Draft() }
                        .let {
                            it.g = tile
                            it.p = null
                            it.t = null
                        }
                }
                firing = false
                ui("attack")
            } else
                refuse(
                    if (w != null && far < w.min) "Too close: it can't fire that near"
                    else "Out of range: pick a tile inside the outline"
                )
            return
        }
        val under = unitsAt(x, y) { true }
        val sel = ent(selected)
        // tapping where several of your units overlap picks the first, and tapping again moves on
        // to the next
        val own = under.filter { mine(it) }
        if (own.isNotEmpty()) {
            val pick = own[(own.indexOfFirst { it.id == selected } + 1) % own.size]
            // a second tap on the same vehicle straight away picks every vehicle of its kind
            val twice = pick.id == lastTap && time - lastTapAt < 0.45f && mobile(pick)
            lastTap = pick.id
            lastTapAt = time
            select(pick.id)
            menu = if (pick.t == "factory") "vehicles" else ""
            if (twice) selectKind()
            else {
                group.clear()
                ui("select")
            }
            return
        }
        val hit = under.firstOrNull()
        if (sel != null && mine(sel) && type(sel).speed != 0.0 && (hit != null || tile != null)) {
            order(crew(), x, y)
            return
        }
        if (sel != null && mine(sel) && type(sel).w != null && hit != null) {
            order(listOf(sel), x, y)
            return
        } // a gun emplacement can only be given a target
        if (tile != null && plan.builds.any { it.second == tile[0] && it.third == tile[1] }) {
            change { plan.builds.removeAll { it.second == tile[0] && it.third == tile[1] } }
            return
        }
        select(hit?.id ?: 0)
        menu = ""
    }

    private fun targetAt(who: List<Ent>, x: Float, y: Float) =
        unitAt(x, y) { t ->
            t.id > 0 &&
                who.none { it.id == t.id } &&
                (sim.teamOf(t) != team || type(t).speed != 0.0)
        }

    /**
     * Sends units to what is under the finger: an enemy to attack, a friend to follow, or a tile to
     * walk to.
     */
    private fun order(who: List<Ent>, x: Float, y: Float) {
        if (who.isEmpty()) return
        val factory = who[0].t == "factory" // dragged from a factory: where its new vehicles go
        val target = if (factory) null else targetAt(who, x, y)
        val tile = tileAt(x, y)
        var sound = ""
        // nobody is sent where none of them can go, or at something none of them can hit
        if (target == null) {
            val k = tile?.let { sim.key(it[0], it[1]) } ?: return
            if (
                who.none { type(it).speed != 0.0 && sim.walk(k, type(it).cls == "a") } &&
                    !(factory && sim.walk(k, false))
            ) {
                refuse(
                    if (sim.tile(tile!![0], tile[1]) == Tile.WATER)
                        "Only flyers and hover tanks cross water"
                    else "The cliff is in the way"
                )
                return
            }
        } else if (
            sim.teamOf(target) != team &&
                who.none { e -> sim.stats(e).w?.let { sim.canHit(it, target) } == true }
        ) {
            refuse(
                if (who.all { type(it).w == null }) "It has no weapon"
                else "Its weapon can't hit a ${type(target).name}"
            )
            return
        }
        fun ui(name: String) {
            if (sound != "attack") sound = name
        } // one sound for the whole group, not one each
        change {
            for (e in who) {
                val d = plan.units.getOrPut(e.id) { Draft() }
                if (target != null) {
                    val w = sim.stats(e).w
                    if (sim.teamOf(target) == team || (w != null && sim.canHit(w, target))) {
                        d.t = target.id
                        d.p = null
                        d.g = null
                        ui(if (sim.teamOf(target) == team) "order" else "attack")
                    }
                } else if (
                    tile != null && (type(e).speed != 0.0 || factory)
                ) { // one more stop on the way if stops are being added, otherwise a new way
                    val old = d.p
                    d.p =
                        if (adding && old != null && old.isNotEmpty() && old.size < 12)
                            (if (old.last().contentEquals(tile)) old else old + tile)
                        else listOf(tile)
                    d.t = null
                    d.g = null
                    ui("order")
                }
            }
        }
        if (sound != "") this.ui(sound)
    }

    // --- from the screen to the board ---
    private fun tileAt(sx: Float, sy: Float): IntArray? {
        val t = view.tileAt(sx, sy)
        return if (sim.inside(t[0], t[1])) t else null
    }

    /**
     * Every unit whose picture is under a finger. Vehicles come before structures, because a
     * vehicle parked beside a building is the smaller thing to hit; then nearest first.
     */
    private fun unitsAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): List<Ent> {
        val hits = ArrayList<Pair<Ent, Float>>()
        for (e in units()) {
            if (!ok(e) || !(mine(e) || sim.shown(team, e))) continue
            val p = spot(e) ?: continue
            val d = hypot(p[0] - sx, p[1] - sy)
            if (d < max(p[2], slop * 2)) hits.add(e to d / max(p[2], 1f))
        }
        return hits
            .sortedWith(compareBy({ if (type(it.first).cls == "s") 1 else 0 }, { it.second }))
            .map { it.first }
    }

    private fun unitAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): Ent? =
        unitsAt(sx, sy, ok).firstOrNull()

    // --- every frame ---
    private fun see(x: Int, y: Int): Boolean {
        val v = sim.vis[team] ?: return true
        return x >= 0 && y >= 0 && x < sim.w && y < sim.h && v[y * sim.w + x].toInt() != 0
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
        edit?.let { e
            -> // the editor: the whole map in view with no fog, and the stroke in progress as flat
            // colour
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
                view.events(happened, sim, ::see, ::world)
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
        view.projectiles(sim, alpha, ::see)
        if (planning && !attract && handTo == "") marks()
        if (!attract)
            ent(selected)?.let { e ->
                if (
                    mine(e) || sim.shown(team, e)
                ) { // the selected unit: a broken ring, and how far its weapon reaches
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

    /** What the player has planned, drawn on the ground. */
    private fun marks() {
        val v = view
        val yellow = Renderer.YELLOW
        // pads a waiting structure may go on, and structures already planned
        if (placing != null)
            for (p in freePads()) v.hexDash(p[0], p[1], yellow, 0.75f + 0.25f * sin(time * 5))
        for ((kind, x, y) in plan.builds) v.ghost(kind, x, y, me)
        // orders: a broken line to where each unit is going with a ring there, and brackets on what
        // it attacks or follows
        for ((seat, o) in allied) {
            val c = v.col(seat)
            for ((kind, x, y) in o.builds) v.ghost(kind, x, y, seat)
            for (e in sim.s.ents) if (e.o == seat) {
                val u = o.units[e.id]
                val way = u?.p ?: e.path
                val f = u?.first
                val n =
                    u?.make?.let { kind ->
                        sim.arrival(e, kind, f, way)?.let { newcomer(e, kind, way, it) }
                    }
                if (n != null) {
                    v.ghost(n.t, n.x, n.y, seat, yaw = facing(n))
                    route(n, f?.p, f?.t, f?.g, c, 0.4f)
                }
                if (n == null || f?.p != null || f?.t != null || f?.g != null)
                    route(e, u?.p, u?.t, u?.g, c, 0.4f)
            }
        }
        for (e in coming().values) v.ghost(e.t, e.x, e.y, me, yaw = facing(e))
        for (e in units()) if (mine(e)) {
            // the way out of a factory is drawn by the vehicle that takes it, if there is one
            val d = plan.units[e.id]
            if (e.t != "factory" || first(e.id) != null || !coming().containsKey(-e.id))
                route(e, d?.p, d?.t, d?.g, yellow, if (e.id == selected) 1f else 0.6f)
            if (e.id != selected && e.id in group)
                v.dashRing(
                    px(e),
                    pz(e),
                    0.6f,
                    0.06f,
                    Renderer.ORB,
                    0.75f,
                    10,
                ) // picked together with the selected one
        }
        // special abilities switched on for this turn, and orbital strikes that have their tile
        for ((id, d) in plan.units) {
            val e = sim.byId[id] ?: continue
            if (d.special) v.dashRing(px(e), pz(e), 0.62f, 0.07f, Renderer.ORB, 0.9f, 12)
            d.strike?.let { t ->
                v.reach(t[0], t[1], Data.ORBITAL.radius, 0, Renderer.ORB, 0.9f, 0.14f)
                v.line(
                    px(e),
                    pz(e),
                    Hex.planeX(t[0], t[1]).toFloat(),
                    Hex.planeY(t[1]).toFloat(),
                    0.14f,
                    Renderer.ORB,
                    0.8f,
                    true,
                )
                v.reticle(
                    wx(Hex.planeX(t[0], t[1])),
                    0.2f,
                    wx(Hex.planeY(t[1])),
                    1.4f,
                    Renderer.ORB,
                )
            }
        }
        // where the orbital strike being aimed may go
        if (aiming)
            ent(selected)?.let { e ->
                v.reach(e.x, e.y, Data.ORBITAL.range, 0, Renderer.ORB, 0.9f, 0.1f)
            }
        if (firing)
            ent(selected)?.let { e ->
                lobber(e)?.let { w -> v.reach(e.x, e.y, w.range, w.min, Renderer.RED, 0.9f, 0.1f) }
            }
        // the way being drawn right now, or a way with one of its stops held under the finger: as
        // the unit would really go
        val from = ent(dragUnit)
        val to = dragTo
        if (from != null && to != null && moved) {
            val old = plan.units[from.id]?.p
            val f = fingers.values.firstOrNull()
            val t =
                if (dragStop >= 0 || from.t == "factory" || f == null) null
                else targetAt(crew(), f.x, f.y)
            val p =
                if (t != null) emptyList()
                else if (dragStop >= 0)
                    pathOf(from).mapIndexed { i, w -> if (i == dragStop) to else w }
                else if (adding && !old.isNullOrEmpty()) old + to else listOf(to)
            draw(from, way(from, p, t, 0), Renderer.ORB, 0.95f, 0.22f)
        }
    }

    /** Where a new vehicle looks: along its way, or at the nearest enemy headquarters. */
    private fun facing(e: Ent): Float {
        val d = plan.units[e.id]
        val to =
            (d?.p ?: if (d?.t == null && d?.g == null) e.path else null)?.firstOrNull()
                ?: d?.t?.let { sim.byId[it] }?.let { intArrayOf(it.x, it.y) }
                ?: d?.g
                ?: sim.enemyHq(e.o)
                ?: return 0f
        return atan2(
            (Hex.planeX(to[0], to[1]) - px(e)).toFloat(),
            (Hex.planeY(to[1]) - pz(e)).toFloat(),
        )
    }

    /**
     * The way a unit would go: every tile of it, which of them are stops, and how many it gets
     * along this turn.
     */
    private class Way(val pts: List<IntArray>, val stops: Set<Int>, val reach: Int)

    private val ways = HashMap<Int, Pair<String, Way>>()

    /**
     * Works out the way along these stops, or up to where it can fire at (or follow) a target. For
     * a factory: the way its new vehicle takes. Kept in [slot] until something about it changes.
     */
    private fun way(e: Ent, path: List<IntArray>, tg: Ent?, slot: Int = e.id): Way {
        val d = plan.units[e.id]
        val factory = e.t == "factory"
        val extra = if (mine(e)) pending(e.id) else emptyList()
        val key =
            "${sim.s.turn} ${e.id} ${e.x},${e.y} ${path.joinToString { "${it[0]},${it[1]}" }} ${tg?.let { "${it.id} ${it.x},${it.y}" }} $extra ${d?.special} ${d?.make} ${first(e.id) != null}"
        ways[slot]?.let { if (it.first == key) return it.second }
        val q =
            Ent(
                if (factory || e.id < 0) 0 else e.id,
                if (factory) d?.make ?: "tank" else e.t,
                e.o,
                e.x,
                e.y,
            )
        if (!factory) q.up.addAll(e.up + extra)
        val pts = arrayListOf(intArrayOf(e.x, e.y))
        val stops = HashSet<Int>()
        fun go(x: Int, y: Int, near: Int) {
            for (k in sim.route(q, x, y, near, false)) pts.add(intArrayOf(k % sim.w, k / sim.w))
            q.x = pts.last()[0]
            q.y = pts.last()[1]
        }
        if (factory)
            sim.exit(e, q.t, path.firstOrNull())?.let {
                pts.add(it)
                q.x = it[0]
                q.y = it[1]
            }
        if (tg != null) {
            go(tg.x, tg.y, 1)
            val w = sim.stats(q).w
            if (w != null && sim.teamOf(tg) != sim.teamOf(e)) {
                val i =
                    pts.indexOfFirst {
                        q.x = it[0]
                        q.y = it[1]
                        sim.inReach(q, w, tg)
                    }
                if (i >= 0) while (pts.size > i + 1) pts.removeAt(pts.size - 1)
            }
        } else
            for (p in path) {
                go(p[0], p[1], 0)
                stops.add(pts.size - 1)
            }
        var left =
            sim.stats(q).speed * sim.ticks / (Data.ACTION * Data.TPS) *
                (if (q.t == "hover" && d?.special == true) 1.7 else 1.0) +
                0.5 +
                (if (factory) 1 else 0)
        var reach = 0 // halfway into a tile counts as there
        for (i in 1 until pts.size) {
            val far = if (Hex.dist(pts[i][0], pts[i][1], pts[i - 1][0], pts[i - 1][1]) > 1) 0 else 1
            if (far > left) break
            left -= far
            reach = i
        }
        return Way(
                pts,
                stops,
                if (factory && (d?.make == null || first(e.id) != null)) 0 else reach,
            )
            .also { ways[slot] = key to it }
    }

    /**
     * Draws a way: a full line as far as this turn takes the unit, broken from there on, a ring
     * where it is then, one at every stop and one at the end.
     */
    private fun draw(e: Ent, w: Way, color: Rgb, bright: Float, wide: Float = 0.2f) {
        val v = view
        if (w.pts.size < 2) return
        fun x(i: Int) = if (i == 0) px(e) else Hex.planeX(w.pts[i][0], w.pts[i][1]).toFloat()
        fun y(i: Int) = if (i == 0) pz(e) else Hex.planeY(w.pts[i][1]).toFloat()
        var i = 0
        while (i < w.pts.size - 1) {
            var j = i + 1
            val dx = x(j) - x(i)
            val dy = y(j) - y(i)
            if (Hex.dist(w.pts[i][0], w.pts[i][1], w.pts[j][0], w.pts[j][1]) > 1) {
                i = j
                continue
            } // through a teleporter: no line across the map
            while (
                i > 0 &&
                    j < w.pts.size - 1 &&
                    j != w.reach &&
                    abs(x(j + 1) - x(j) - dx) < 0.01f &&
                    abs(y(j + 1) - y(j) - dy) < 0.01f
            ) j++ // straight on: one line
            val now = j <= w.reach
            v.line(
                x(i),
                y(i),
                x(j),
                y(j),
                if (now) wide else wide * 0.8f,
                color,
                if (now) bright else bright * 0.8f,
                !now,
            )
            i = j
        }
        val end = w.pts.size - 1
        if (w.reach in 1 until end) v.circle(x(w.reach), y(w.reach), 0.2f, 0.09f, color, bright)
        for (k in w.stops) if (k in 1 until end) v.circle(x(k), y(k), 0.16f, 0.07f, color, bright)
        v.circle(x(end), y(end), 0.3f, 0.09f, color, bright)
    }

    private fun allies() = net?.let { n -> sim.s.players.indices.any { n.ally(it) } } == true

    /**
     * One unit's orders on the ground: where it goes with a ring at every stop, what it attacks or
     * follows, or the tile it fires at. What is not ordered anew carries on from last turn.
     */
    private fun route(
        e: Ent,
        p: List<IntArray>?,
        t: Int?,
        g: IntArray?,
        color: Rgb,
        bright: Float,
    ) {
        val v = view
        val path = p ?: if (t == null && g == null) e.path else null
        val tg = (t ?: if (p == null && g == null) e.tgt else 0).let { sim.byId[it] }
        val spot = g ?: if (p == null && t == null) e.g else null
        if ((type(e).speed != 0.0 || e.t == "factory") && path != null && path.isNotEmpty())
            draw(e, way(e, path, null), color, bright)
        if (tg != null && (sim.teamOf(tg) == team || sim.shown(team, tg))) {
            val c = if (sim.teamOf(tg) == team) Renderer.GREEN else Renderer.RED
            if (type(e).speed != 0.0) draw(e, way(e, emptyList(), tg), color, bright)
            v.line(px(e), pz(e), px(tg), pz(tg), 0.1f, c, bright * 0.7f, true)
            v.reticle(wx(px(tg)), 0.2f, wx(pz(tg)), 1.25f, c, bright)
        }
        if (spot != null) {
            val x = Hex.planeX(spot[0], spot[1]).toFloat()
            val y = Hex.planeY(spot[1]).toFloat()
            v.line(px(e), pz(e), x, y, 0.12f, Renderer.RED, bright, true)
            v.reticle(wx(x), 0.2f, wx(y), 1.2f, Renderer.RED, bright)
        }
    }

    private fun publish() {
        val s = sim.s
        val e = ent(selected)
        val planning = !running && s.over == null && !waiting()
        val items: List<Item> =
            if (!planning) emptyList()
            else
                when (menu) {
                    "build" ->
                        Data.STRUCTURE_GROUPS.flatMap { (g, l) ->
                            l.map {
                                val t = Data.T.getValue(it)
                                Item(it, t.name, t.cost, t.desc, energy() >= t.cost, false, g)
                            }
                        }
                    "vehicles" ->
                        if (e == null) emptyList()
                        else
                            Data.VEHICLE_GROUPS.flatMap { (g, l) ->
                                l.map {
                                    val t = Data.T.getValue(it)
                                    val made = plan.units[e.id]?.make
                                    val why =
                                        if (made == it) ""
                                        else
                                            sim.whyNot(
                                                me,
                                                e,
                                                it,
                                                pending(e.id),
                                                heavyOrders() -
                                                    (if (made != null && Data.T.getValue(made).arm)
                                                        1
                                                    else 0),
                                            )
                                    Item(
                                        it,
                                        t.name,
                                        t.cost,
                                        if (made == it) "Ordered. Tap to take it back"
                                        else why.ifEmpty { t.desc },
                                        made == it ||
                                            (why == "" &&
                                                energy() +
                                                    (made?.let { m -> Data.T.getValue(m).cost }
                                                        ?: 0) >= t.cost),
                                        made == it,
                                        g,
                                    )
                                }
                            }
                    "upgrades" ->
                        if (e == null) emptyList()
                        else
                            kin().let { all ->
                                Data.upgrades(e.t).map { u ->
                                    val own = all.all { u.id in it.up }
                                    val pend = all.count { u.id in pending(it.id) }
                                    val open =
                                        all.count { locked(it, u) == "" && u.id !in pending(it.id) }
                                    val can =
                                        if (pend > 0) pend
                                        else minOf(open, energy() / max(1, u.cost))
                                    val why =
                                        all.map { locked(it, u) }
                                            .let { l -> if ("" in l) "" else l.first() }
                                    Item(
                                        u.id,
                                        u.name,
                                        u.cost * max(1, can),
                                        if (own) "Owned"
                                        else if (pend > 0) "Ordered. Tap to take it back"
                                        else
                                            why.ifEmpty {
                                                u.desc +
                                                    (u.ex?.let {
                                                        ". Rules out ${Data.up(e.t, it)!!.name}"
                                                    } ?: "") +
                                                    if (open > 1 && can < open)
                                                        ". Energy for $can of $open"
                                                    else ""
                                            },
                                        !own && (pend > 0 || can > 0),
                                        own || pend > 0,
                                    )
                                }
                            }
                    else -> emptyList()
                }
        val title =
            when {
                !planning -> ""
                menu == "build" -> "Build a structure"
                menu == "vehicles" -> "Build a vehicle"
                menu == "upgrades" && e != null ->
                    kin().size.let {
                        if (it > 1) "Upgrade $it ${type(e).name}s" else "Upgrade ${type(e).name}"
                    }
                else -> ""
            }
        val own = e != null && mine(e)
        val spec = if (planning && own) Data.SPECIALS[e!!.t] else null
        val draft = plan.units[selected]
        val specOn = spec != null && (aiming || draft?.special == true || draft?.strike != null)
        group.retainAll { ent(it) != null }
        if (group.size == 1 && selected !in group) group.clear()
        val hint =
            when {
                s.over != null -> ""
                running -> ""
                net != null && net!!.phase == "play" && !s.players[me].alive ->
                    "You are out of this battle. You can keep watching, or leave from the menu"
                waiting() ->
                    net!!.waiting().let { w ->
                        if (w.isEmpty()) "Orders are in. The turn is about to start"
                        else "Orders are in. Waiting for ${w.joinToString(", ")}"
                    }
                net?.note?.isNotEmpty() == true &&
                    net?.phase == "play" &&
                    selected == 0 &&
                    menu == "" &&
                    placing == null -> net!!.note
                adding -> "Tap tiles in the order to visit them. Tap Stops again when done"
                placing != null -> "Tap a marked pad for the ${Data.T.getValue(placing!!).name}"
                firing -> "Tap a tile inside the red outline to fire at"
                marking -> "Tap the spot to show your allies"
                boxing -> "Drag a box round the units to pick"
                aiming ->
                    "Tap a tile inside the blue outline for the orbital strike. It costs ${sim.orbitalCost(e!!)} and lands late in the turn"
                selected < 0 && e != null && !busy(e) && menu == "" ->
                    "Tap where the new ${type(e).name} should go, or an enemy to attack"
                draft?.strike != null -> "Orbital strike set. The drone must survive until it lands"
                draft?.special == true && spec != null -> "${spec.name}: ${spec.desc}"
                else -> ""
            }
        if (s.over != null && !announced) {
            announced = true
            ui(if (s.over == team) "win" else "lose")
        }
        // a guided mission moves on as soon as the player has done what the step asked
        val steps = mission?.steps ?: emptyList()
        if (steps.isNotEmpty() && s.over == null) {
            val seen =
                Seen(
                    sim,
                    me,
                    plan.builds.map { it.first } + plan.units.values.mapNotNull { it.make },
                )
            val was = step
            while (step < steps.size - 1 && steps[step].done(seen)) step++
            if (step != was) ui("ready")
        }
        val guide = if (steps.isNotEmpty() && s.over == null && !running) steps[step].text else ""
        // against bots, a player whose headquarters is gone has lost, even if the bots have not
        // finished with each other
        val result =
            when (s.over) {
                null ->
                    if (net == null && !running && here.none { s.players[it].alive })
                        (if (here.size > 1) "The bots won" else "You lost")
                    else ""
                -1 -> "Nobody is left standing"
                else ->
                    if (here.size > 1)
                        s.cfg.players
                            .filterIndexed { i, _ -> s.players[i].team == s.over }
                            .joinToString(" and ") { it.name } + " won"
                    else if (s.over == team) "You won" else "You lost"
            }
        fun n(v: Double) = if (v == Math.floor(v)) v.toInt().toString() else "%.1f".format(v)
        val sel =
            e?.let {
                val st = sim.stats(it)
                val w = st.w
                val chips = ArrayList<Pair<String, String>>()
                chips.add(
                    "HP" to
                        (Math.ceil(it.hp).toInt().toString() +
                            if (st.shield > 0 || it.sh > 0) " +${Math.ceil(it.sh).toInt()}" else "")
                )
                chips.add("ARM" to n(st.armor))
                if (w != null) {
                    chips.add("DMG" to n(w.dmg))
                    chips.add("RNG" to w.range.toString())
                } else if (st.heal > 0) chips.add("REPAIR" to n(st.heal))
                if (st.speed > 0) chips.add("SPD" to n(st.speed))
                Sel(
                    it.t,
                    type(it).name,
                    if (mine(it))
                        (if (it.id < 0) "Appears when the turn starts"
                        else if (planning) whySpecial(it) ?: "" else "")
                    else s.cfg.players[it.o].name,
                    (it.hp / st.hp).toFloat().coerceIn(0f, 1f),
                    if (st.shield > 0 || it.sh > 0)
                        (it.sh / max(1.0, max(st.shield, it.sh))).toFloat()
                    else -1f,
                    chips,
                    mine(it),
                    Data.COLORS[s.cfg.players[it.o].color % Data.COLORS.size],
                )
            }
        hud =
            Hud(
                s.turn,
                if (planning || waiting()) energy() else s.players[me].energy,
                sim.income(me),
                planning,
                if (running) (sim.ticks - done) / Data.TPS.toFloat()
                else sim.ticks / Data.TPS.toFloat(),
                sim.ticks / Data.TPS.toFloat(),
                own,
                own && e!!.t == "factory",
                planning && own && e!!.id > 0 && Data.UP[e.t] != null,
                planning && own && crew().any(::busy),
                title,
                items,
                told.ifEmpty { hint },
                undo.isNotEmpty(),
                result,
                s.nodes.count { it.owner == me },
                sim.map.name,
                level,
                abs(turn(0f, view.rig.ty)) > 0.02f || abs(view.rig.td - HOME_DIST) > 0.6f,
                if (s.over != null) "Battle over"
                else if (live != null) "Replay"
                else if (running) "Combat" else if (waiting()) "Waiting" else "Planning",
                sel,
                s.players.mapIndexed { i, p ->
                    Who(
                        s.cfg.players[i].name,
                        Data.COLORS[s.cfg.players[i].color % Data.COLORS.size],
                        p.alive,
                    )
                },
                if (planning) menu else "",
                Data.COLORS[s.cfg.players[me].color % Data.COLORS.size],
                spec?.name ?: "",
                spec != null && e!!.id > 0 && sim.specialReady(e, pending(e.id)),
                specOn,
                if (result != "" || hold)
                    s.players.mapIndexed { i, p ->
                        Stat(
                            s.cfg.players[i].name,
                            Data.COLORS[s.cfg.players[i].color % Data.COLORS.size],
                            p.alive,
                            s.nodes.count { it.owner == i },
                            p.built,
                            p.kills,
                            p.lost,
                            p.dmg.toInt(),
                        )
                    }
                else emptyList(),
                mission?.name ?: "",
                guide,
                if (guide != "") "${step + 1} of ${mission!!.steps.size}" else "",
                if (planning && e != null && mobile(e)) crew().size else 0,
                if (e != null && mobile(e)) units().count { mobile(it) && it.t == e.t } else 0,
                plan.units[selected]?.p?.size ?: 0,
                adding,
                saved.map { g -> g.count { id -> sim.byId[id]?.let { mobile(it) } == true } },
                net = net?.let(::roomHud),
                found = scan?.list()?.map { it.address to it.name } ?: emptyList(),
                setup = setup?.let(::roomHud),
                handTo = handTo,
                canFire = planning && e != null && lobber(e) != null,
                fireOn = firing || draft?.g != null,
                idle = if (planning) idlers().size else 0,
                tip = tip,
                box =
                    box?.let { b ->
                        listOf(b[0] / view.vw, b[1] / view.vh, b[2] / view.vw, b[3] / view.vh)
                    },
                boxing = boxing,
                allies = allies(),
                marking = marking,
                chat = said.map { it.first to it.second },
                canReplay = log.isNotEmpty() && !running,
                battles = battles?.list() ?: emptyList(),
                planLeft = if (timed()) kotlin.math.ceil(planLeft).toInt().coerceAtLeast(0) else -1,
                opt = opt,
                mapId = sim.map.id,
                mini = mini,
                dots =
                    if (!mini || attract) emptyList()
                    else {
                        val all = net != null && !s.players[me].alive
                        s.ents
                            .filter {
                                all ||
                                    it.o == me ||
                                    s.players.getOrNull(it.o)?.team == team ||
                                    sim.shown(team, it)
                            }
                            .map {
                                Dot.pack(
                                    px(it).toDouble(),
                                    pz(it).toDouble(),
                                    if (it.o < 0) 15
                                    else s.cfg.players[it.o].color % Data.COLORS.size,
                                    type(it).cls == "s" || it.t == "hq",
                                )
                            }
                    },
                owners =
                    if (!mini || attract) emptyList()
                    else
                        s.nodes.map {
                            if (it.owner < 0) -1
                            else s.cfg.players[it.owner].color % Data.COLORS.size
                        },
                seen =
                    if (!mini || attract || (net != null && !s.players[me].alive)) null
                    else
                        sim.vis[team]?.let { v ->
                            java.util.BitSet(v.size).also { b ->
                                for (k in v.indices) if (v[k].toInt() != 0) b.set(k)
                            }
                        },
                frame =
                    if (!mini || attract) emptyList()
                    else
                        listOf(0 to 0, 1 to 0, 1 to 1, 0 to 1).flatMap { (x, y) ->
                            val p = view.ground(x * view.vw.toFloat(), y * view.vh.toFloat())
                            listOf(p[0], p[2]).map { Math.round((it / 2.5f - 0.5f) * 10) / 10f }
                        },
                alert = told != "" && toldBad,
                out = net?.phase == "play" && !s.players[me].alive,
                coming = planning && selected < 0,
            )
    }

    // last, so that everything above exists before the first battle is set up
    init {
        newMatch()
    }
}
