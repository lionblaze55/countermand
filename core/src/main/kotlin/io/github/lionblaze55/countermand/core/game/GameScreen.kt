package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.gfx.Rgb
import io.github.lionblaze55.countermand.core.gfx.Gl
import io.github.lionblaze55.countermand.core.gfx.Renderer
import io.github.lionblaze55.countermand.core.gfx.effects
import io.github.lionblaze55.countermand.core.gfx.events
import io.github.lionblaze55.countermand.core.gfx.ghost
import io.github.lionblaze55.countermand.core.gfx.healthBars
import io.github.lionblaze55.countermand.core.gfx.projectiles
import io.github.lionblaze55.countermand.core.gfx.units
import io.github.lionblaze55.countermand.core.gfx.wx
import io.github.lionblaze55.countermand.core.net.CodeRoom
import io.github.lionblaze55.countermand.core.net.LanGuest
import io.github.lionblaze55.countermand.core.net.LanHost
import io.github.lionblaze55.countermand.core.net.LanScan
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Session
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/** One line in a menu: something to build or buy. [note] says why it is not available, or what it does. */
data class Item(val id: String, val name: String, val cost: Int, val note: String, val enabled: Boolean, val on: Boolean)

/**
 * What the buttons and labels around the board should show. A new one is published every frame; two that say
 * the same are equal, so the screen only redraws its buttons when something changed.
 */
data class Hud(val turn: Int, val energy: Int, val income: Int, val planning: Boolean, val clock: Float, val length: Float, val selected: String, val detail: String, val mine: Boolean,
          val factory: Boolean, val canUpgrade: Boolean, val hasOrder: Boolean, val menuTitle: String, val menu: List<Item>, val hint: String, val canUndo: Boolean, val result: String,
          val stations: Int, val map: String, val level: String, val orders: Int, val viewMoved: Boolean,
          val phase: String = "Planning", val sel: Sel? = null, val players: List<Who> = emptyList(), val menuKind: String = "", val color: Int = 0x2f9bff,
          val special: String = "", val canSpecial: Boolean = false, val specialOn: Boolean = false, val stats: List<Stat> = emptyList(),
          /** In a campaign mission: its name, what the guide says right now, and where in its steps that is ("3 of 8"). */
          val mission: String = "", val guide: String = "", val guideAt: String = "",
          /** How many vehicles are picked together (1 for a vehicle alone, 0 for anything else), how many of the selected kind there are,
           *  how many stops its path has, whether taps are adding stops, and the sizes of the three saved groups. */
          val picked: Int = 0, val ofKind: Int = 0, val stops: Int = 0, val adding: Boolean = false, val groups: List<Int> = emptyList(),
          /** Set while the map editor is open; everything else is then empty. */
          val edit: EditHud? = null,
          /** The multiplayer room, while this device is in one; and the hosts heard on the local network while looking for one. */
          val net: NetHud? = null, val found: List<Pair<String, String>> = emptyList(),
          /** The last multiplayer battle this device was in, if it may still be going: something to rejoin. */
          val last: NetLast? = null,
          /** Seconds left to plan this turn, or -1 where there is no planning timer running. */
          val planLeft: Int = -1)

/** A multiplayer battle to go back to: how it was reached, the code or address, and whether this device was its host. */
data class NetLast(val kind: String, val info: String, val host: Boolean)

/** A base in a multiplayer lobby. [kind]: "open", "human", "ai" or "closed". */
data class NetSlot(val kind: String, val name: String, val team: Int, val level: String, val mine: Boolean, val ready: Boolean)
/** A multiplayer room as the screens need it. [state]: "connecting", "online", "reconnecting" or "failed". [info]: the code or address to join by. */
data class NetHud(val kind: String, val host: Boolean, val state: String, val info: String, val phase: String, val map: String, val mapName: String, val slots: List<NetSlot>, val canStart: String, val note: String, val rules: Rules)

/** The map editor's state, for its buttons. */
data class EditHud(val name: String, val theme: String, val w: Int, val h: Int, val bases: Int, val brush: Char, val canUndo: Boolean, val changed: Boolean, val problems: List<String>, val mirror: Boolean = false)

/** The selected unit, for its card: what it is, how hurt it is, and its numbers as label and value. */
data class Sel(val kind: String, val name: String, val tag: String, val health: Float, val shield: Float, val chips: List<Pair<String, String>>, val mine: Boolean, val color: Int)

/** One side's numbers when the battle is over. */
data class Stat(val name: String, val color: Int, val built: Int, val kills: Int, val lost: Int, val damage: Int)

/** One side in the battle, for the row of names at the top. */
data class Who(val name: String, val color: Int, val alive: Boolean)

private const val HOME_DIST = 30f
private const val TWO_PI = (2 * PI).toFloat()
/** The shortest turn from angle a to angle b. */
private fun turn(a: Float, b: Float): Float { var d = (b - a) % TWO_PI; if (d > PI) d -= TWO_PI; if (d < -PI) d += TWO_PI; return d }

/**
 * A battle against bots, from the player's seat: the match loop, the camera, what a finger does, and the picture.
 * It knows nothing about Android or windows. A platform gives it an OpenGL context, calls [frame] to draw, passes
 * finger positions to the pointer functions, and shows [hud]. Everything here must be called on the drawing thread.
 * [quality] is 0 (no shadows), 1 or 2.
 */
class GameScreen(gl: Gl, private var mapId: String = "fords", private var level: String = "normal", private val quality: Int = 1, private val seed: Long? = null) {
    /** Draws the battle. Platforms may set its screenFbo; nothing else outside should need it. */
    var view = Renderer(gl, quality); private set
    lateinit var sim: Sim; private set
    private val bot = if (seed != null) Bot(kotlin.random.Random(seed)) else Bot()
    /** The settings of the battle being played, and of the next one unless changed. */
    var rules = Rules(); private set
    private var memory = listOf<BotMemory>()
    /** The player at this device: 0 against bots, and the seat the host gave out in a multiplayer battle. */
    private var me = 0
    private val team get() = sim.s.players[me].team
    /** Pictures of the unit types for the build list, as they become ready: 116 x 96 pixels at twice that detail, 0xAARRGGBB. */
    val portraits = java.util.concurrent.ConcurrentHashMap<String, IntArray>()
    private var portraitFor = ""
    /** While the main menu is up: the board turns slowly with everything in view, and fingers do nothing to it. */
    @Volatile var attract = false
    /** Asked to play a sound effect (see core/audio/Sounds): its name, where between the left (-1) and right (1) speaker, and how loud (0 to 1). */
    var sound: (String, Float, Float) -> Unit = { _, _, _ -> }
    private val lastPlayed = HashMap<String, Float>()
    /** When the last few sounds from the board started: a volley landing all at once is turned down a little each, so that together they do not add up past what the speaker can take. */
    private val lately = ArrayDeque<Float>()
    /** How far the music should lean into its action layer: 0 while planning, easing to 1 while a turn plays out. */
    @Volatile var heat = 0f; private set
    /** A sound from the buttons or the planner: straight ahead, full strength. */
    private fun ui(name: String) = sound(name, 0f, 1f)
    /** A sound from somewhere on the board: quieter the further it is from what the camera looks at, and to the side it is on. */
    private fun world(name: String, x: Float, z: Float) {
        val gap = io.github.lionblaze55.countermand.core.audio.Sounds.gap(name); if (time - (lastPlayed[name] ?: -9f) < gap) return
        val r = view.rig; val gain = (1.15f - hypot(x - r.x, z - r.z) / (r.dist * 1.4f)).coerceIn(0f, 1f); if (gain < 0.03f) return
        while (lately.isNotEmpty() && (time - lately.first() > 0.12f || time < lately.first())) lately.removeFirst()
        val crowd = 1f / (1f + 0.22f * lately.size); lately.addLast(time)
        lastPlayed[name] = time; sound(name, ((view.project(x, 0.5f, z)[0] / view.vw) * 2 - 1).coerceIn(-0.8f, 0.8f), gain * crowd)
    }

    // --- the match clock ---
    private var running = false          // true while the action phase plays
    private var done = 0                 // steps of this action phase so far
    private var acc = 0f                 // time waiting to become steps
    private var time = 0f
    private val before = HashMap<Int, FloatArray>()   // where each unit was one step ago (on the map's plane), to draw it in between
    private var announced = false        // the win or lose sound has played

    // --- the plan for the coming turn ---
    private class Draft(var p: List<IntArray>? = null, var t: Int? = null, var make: String? = null, var special: Boolean = false, var strike: IntArray? = null)
    private class Plan(val units: HashMap<Int, Draft> = HashMap(), val builds: ArrayList<Triple<String, Int, Int>> = ArrayList(), val ups: ArrayList<Pair<Int, String>> = ArrayList()) {
        fun copy() = Plan(HashMap(units.mapValues { Draft(it.value.p, it.value.t, it.value.make, it.value.special, it.value.strike) }), ArrayList(builds), ArrayList(ups))
    }
    private var plan = Plan()
    private val undo = ArrayList<Plan>()
    private var selected = 0
    /** The vehicles picked together with the selected one. An order given to it goes to all of them. Empty when one unit is selected alone. */
    private var group = LinkedHashSet<Int>()
    /** Up to three groups the player has saved, to pick again with one tap. */
    private val saved = Array(3) { emptyList<Int>() }
    /** While on, a tapped tile is added to the end of the selected vehicle's path as another stop, instead of replacing the path. */
    private var adding = false
    private var lastTap = 0; private var lastTapAt = -9f
    private var placing: String? = null  // a structure waiting for its pad
    private var aiming = false           // the selected drone's orbital strike is waiting for its tile
    private var menu = ""                // "", "build", "vehicles" or "upgrades"
    @Volatile var hud = Hud(1, 0, 0, true, 0f, 5f, "", "", false, false, false, false, "", emptyList(), "", false, "", 0, "", "", 0, false); private set


    /** Android can take the graphics memory away while the app is in the background. This rebuilds it; the battle carries on. */
    fun reload(gl: Gl) { val old = view; view = Renderer(gl, quality); view.screenFbo = old.screenFbo; view.resize(old.vw, old.vh); view.load(sim); view.rig.tx = old.rig.tx; view.rig.tz = old.rig.tz; view.rig.td = old.rig.td; view.rig.ty = old.rig.ty; view.jump(); view.fog(sim.vis[team], 0f, true) }

    // --- multiplayer ---
    /** The multiplayer battle this device is in, from making or joining its room until leaving it. */
    var net: Session? = null; private set
    private var scan: LanScan? = null
    private var seated = 0
    private val netTurns = ArrayDeque<Map<Int, Orders>>()   // turns the host has sent that are waiting for the one before to finish playing
    /** This player's orders are in and the turn has not started: nothing more can be planned. */
    private fun waiting() = net?.let { it.phase == "play" && it.locked } == true

    /** Opens a room for others to join: by a code over the internet ("code"), or on the local network ("lan"). */
    fun hostRoom(kind: String, name: String) { leaveNet(); val id = Net.newId(); attach(Session(if (kind == "lan") LanHost(name) else CodeRoom(Net.makeCode(), true, id), id, name)) }
    /** Joins a room: [where] is its code, or the host's address on the local network. */
    fun joinRoom(kind: String, name: String, where: String, id: String = Net.newId()) { leaveNet(); attach(Session(if (kind == "lan") LanGuest(where, id) else CodeRoom(Net.cleanCode(where), false, id), id, name)) }

    // the last multiplayer battle is written down while it runs, so that after the game is closed by mistake it can be gone back to
    private var roomFile: java.io.File? = null
    private var lastRoom: JsonObject? = null
    /** Says where the note about the last multiplayer battle is kept. */
    fun netStore(file: java.io.File) { roomFile = file; lastRoom = runCatching { Json.parseToJsonElement(file.readText()) as JsonObject }.getOrNull() }
    private fun remember() { val n = net ?: return; if (n.phase != "play" || roomFile == null) return
        val j = buildJsonObject { put("kind", JsonPrimitive(n.room.kind)); put("info", JsonPrimitive(n.room.info)); put("id", JsonPrimitive(n.myId)); put("name", JsonPrimitive(n.name)); put("host", JsonPrimitive(n.host))
            (n.room as? LanHost)?.let { put("port", JsonPrimitive(it.port)) }; n.snapshot()?.let { put("resume", it) } }
        lastRoom = j; runCatching { roomFile!!.parentFile?.mkdirs(); roomFile!!.writeText(j.toString()) } }
    private fun lastHud(): NetLast? { val j = lastRoom ?: return null
        fun s(k: String) = (j[k] as? JsonPrimitive)?.content ?: ""
        return NetLast(s("kind"), s("info"), s("host") == "true") }
    /** Forgets the last multiplayer battle: the Disconnect button, and what happens when a battle ends or is left on purpose. */
    fun forgetRoom() { lastRoom = null; runCatching { roomFile?.delete() } }
    /** Goes back to the last multiplayer battle, if it is still going. A host opens its room again and the others rejoin it there. */
    fun rejoin() {
        val j = lastRoom ?: return; fun s(k: String) = (j[k] as JsonPrimitive).content
        runCatching {
            if (s("host") == "true") { val keep = j; leaveNet(); lastRoom = keep
                val room = if (s("kind") == "lan") LanHost(s("name"), (j["port"] as? JsonPrimitive)?.content?.toIntOrNull() ?: Net.PORT) else CodeRoom(s("info"), true, s("id"))
                val n = Session(room, s("id"), s("name")); attach(n); n.restore(j["resume"] as JsonObject) }
            else { val keep = j; joinRoom(s("kind"), s("name"), s("info"), s("id")); lastRoom = keep }
        }.onFailure { leaveNet(); forgetRoom() }
    }
    private fun attach(s: Session) {
        net = s; netTurns.clear(); scanLan(false)
        s.onStart = { cfg, seat -> me = seat.coerceAtLeast(0); mission = null; netTurns.clear(); begin(cfg); remember() }
        s.onResume = { cfg, seat, turns -> // back in a battle: work it out again from its first turn, without drawing any of it
            me = seat.coerceAtLeast(0); mission = null; netTurns.clear(); begin(cfg)
            for (b in turns) { if (sim.s.over != null) break; sim.begin(b); var k = 0; while (k++ < sim.ticks && sim.s.over == null) sim.step(); if (sim.s.over == null) sim.end() }
            sim.ev = ArrayList(); view.fog(sim.vis[team], 0f, true); planLeft = cfg.rules.plan.toFloat(); remember() }
        s.onTurn = { b -> netTurns.add(b) }
        s.botOrders = { i -> bot.orders(sim, i, sim.s.cfg.players[i].diff ?: "normal", memory[i]) }
        s.alive = { sim.s.players.getOrNull(it)?.alive == true }; s.turn = { sim.s.turn }
    }
    /** Leaves the room. A host leaving ends the battle for everyone. */
    fun leaveNet() { val n = net; if (n != null && n.phase == "play") forgetRoom()   // leaving a battle on purpose. One that ended because the host vanished is kept, in case the host comes back
        n?.close(); net = null; netTurns.clear(); me = 0 }
    /** Does something with the room, if there is one: the lobby's buttons use this. */
    fun net(f: (Session) -> Unit) { net?.let(f) }
    /** Starts or stops listening for hosts on the local network. */
    fun scanLan(on: Boolean) { if (on && scan == null) scan = LanScan() else if (!on) { scan?.close(); scan = null } }
    private fun netHud(): NetHud? = net?.let { n -> NetHud(n.room.kind, n.host, n.room.state, n.room.info, n.phase, n.map, runCatching { Data.map(n.map).name }.getOrDefault(""),
        n.slots.map { NetSlot(it.kind, it.name, it.team, it.level, it.id == n.myId, it.ready || it.kind == "ai") }, if (n.host) n.canStart() else "", n.note.ifEmpty { if (n.room.state == "failed") n.room.error else "" }, n.rules) }

    // --- the map editor ---
    /** The map being made, while the editor is on screen. */
    var edit: MapEdit? = null; private set
    /** The editor's map, kept while it is being tried out in a battle, to go back to. */
    private var draft: MapEdit? = null
    private val painted = HashMap<Int, Char>()   // tiles changed by the stroke in progress, shown as flat colour until the landscape is rebuilt
    private var painting = false

    /** Opens the editor on a map. */
    fun editMap(e: MapEdit) { leaveNet(); edit = e; draft = e; mission = null; attract = false; rebuildEdit(false) }
    /** Back to the editor after trying the map out. */
    fun backToEdit() { draft?.let { edit = it; mission = null; attract = false; rebuildEdit(false) } }
    /** Leaves the editor. The main menu's backdrop goes back to an ordinary map. */
    fun closeEdit() { edit = null; draft = null; newMatch(if (mapId.startsWith("u_")) "fords" else mapId) }
    fun editBrush(ch: Char) { edit?.brush = ch }
    fun editMirror() { edit?.let { it.mirror = !it.mirror } }
    fun editUndo() { if (edit?.undo() == true) { ui("click"); rebuildEdit(true) } else ui("deny") }
    fun editTheme(theme: String) { edit?.let { it.theme = theme; rebuildEdit(true) } }
    fun editName(name: String) { edit?.let { if (name.isNotBlank()) it.name = name.trim() } }

    /** Builds the landscape again from the editor's text. Every base gets a headquarters so its place and colour show. */
    private fun rebuildEdit(keepView: Boolean) {
        val e = edit ?: return; val m = e.map(); Data.register(m)
        val r = view.rig; val cam = floatArrayOf(r.tx, r.tz, r.td, r.ty)
        sim = Sim.create(Cfg(m.id, 1, null, false, m.starts.indices.map { PlayerCfg("Base ${it + 1}", "idle", it, it, it) }))
        view.load(sim); plan = Plan(); undo.clear(); selected = 0; group.clear(); adding = false; placing = null; aiming = false; menu = ""; running = false; before.clear(); painted.clear()
        if (keepView) { r.tx = cam[0]; r.tz = cam[1]; r.td = cam[2]; r.ty = cam[3] } else { view.look(m.w / 2, m.h / 2, 52f); r.ty = 0f }
        view.clampCam(); view.jump(); view.fog(null, 0f, true)
    }
    private fun paintAt(x: Float, y: Float) { val e = edit ?: return; val t = view.tileAt(x, y); if (e.paint(t[0], t[1])) { ui("tick"); for (p in listOf(t, e.opposite(t[0], t[1]))) if (p[0] in 0 until e.w && p[1] in 0 until e.h) painted[p[1] * e.w + p[0]] = e.at(p[0], p[1]) } }
    private fun tint(ch: Char) = when (ch) { '#' -> Rgb.of(0.35f, 0.33f, 0.36f); '~' -> Rgb.of(0.15f, 0.5f, 0.85f); 't' -> Rgb.of(0.2f, 0.6f, 0.25f); 'c' -> Rgb.of(0.6f, 0.45f, 0.3f); 'o' -> Rgb.of(0.75f, 0.75f, 0.78f)
        'H' -> Renderer.YELLOW; 'N' -> Rgb.of(1f, 0.55f, 0.15f); ' ' -> Rgb.of(0.02f, 0.02f, 0.03f); in '1'..'9' -> Rgb.of(0.35f, 0.88f, 1f); else -> Rgb.of(0.6f, 0.62f, 0.5f) }

    /** Seconds left to plan this turn, where the battle's rules set a planning time. */
    private var planLeft = 0f
    /** Set while the game is paused behind a menu: the planning time stands still. Multiplayer does not stop for one player's menu. */
    @Volatile var hold = false

    /** The campaign mission being played, or null in an ordinary battle; and which of its guided steps the player is on. */
    var mission: Mission? = null; private set
    private var step = 0

    /** Starts a fresh battle against bots. */
    fun newMatch(map: String = mapId, botLevel: String = level, with: Rules = rules) {
        leaveNet(); mapId = map; level = botLevel; rules = with; mission = null
        // the player takes the first base; every other base on the map gets a bot of its own, each for itself
        val seats = Data.map(map).starts.size
        begin(Cfg(map, seed ?: System.nanoTime(), null, false, List(seats) { i -> if (i == 0) PlayerCfg("You", "human", 0, 0, 0) else PlayerCfg("Bot $i", "ai", i, i, i, Bot.BONUS[botLevel] ?: 0.0, botLevel) }, rules))
    }

    /** Starts a campaign mission. The map and rules chosen for ordinary battles are left as they were. */
    fun newMission(m: Mission) {
        leaveNet(); mission = m; step = 0
        begin(Campaign.cfg(m, seed ?: System.nanoTime()))
        m.setup(sim); sim.refresh(); view.fog(sim.vis[team], 0f, true)
    }

    private fun begin(cfg: Cfg) {
        edit = null; attract = false; sim = Sim.create(cfg); planLeft = cfg.rules.plan.toFloat()
        memory = sim.s.players.map { BotMemory() }
        view.load(sim); portraits.clear(); plan = Plan(); undo.clear(); selected = 0; group.clear(); adding = false; for (i in saved.indices) saved[i] = emptyList(); placing = null; aiming = false; menu = ""; running = false; before.clear(); announced = false
        view.onArrive = { x, z -> world("ready", x, z) }; view.onStep = { kind, x, z -> if (kind == "mech") world("step", x, z) }
        // start over the player's base, pulled a little towards the middle of the map
        val hq = sim.s.ents.first { it.o == me }; view.look(hq.x, hq.y, HOME_DIST)
        view.rig.tx += (sim.w * 2.5f / 2 - view.rig.tx) * 0.25f; view.rig.tz += (sim.h * Hex.ROW.toFloat() * 2.5f / 2 - view.rig.tz) * 0.25f; view.rig.ty = 0f; view.clampCam(); view.jump()
        view.fog(sim.vis[team], 0f, true)
    }

    fun resize(w: Int, h: Int) = view.resize(w, h)

    // --- questions the plan needs answered ---
    private fun type(e: Ent) = Data.T.getValue(e.t)
    private fun mine(e: Ent) = e.o == me
    private fun px(e: Ent) = sim.posX(e).toFloat()
    private fun pz(e: Ent) = sim.posY(e).toFloat()
    private fun spent(): Int = plan.builds.sumOf { Data.T.getValue(it.first).cost } + plan.units.values.sumOf { d -> d.make?.let { Data.T.getValue(it).cost } ?: 0 } + plan.ups.sumOf { (id, u) -> sim.byId[id]?.let { Data.up(it.t, u)?.cost } ?: 0 } + plan.units.entries.sumOf { (id, d) -> if (d.strike != null) sim.byId[id]?.let { sim.orbitalCost(it) } ?: 0 else 0 }
    private fun energy() = sim.s.players[me].energy - spent()
    private fun pending(id: Int) = plan.ups.filter { it.first == id }.map { it.second }
    private fun takenPads() = plan.builds.map { sim.key(it.second, it.third) }.toSet()
    private fun freePads() = sim.map.zone.keys.sorted().map { intArrayOf(it % sim.w, it / sim.w) }.filter { sim.canPlace(me, "laser", it[0], it[1], takenPads()) }
    private fun change(f: () -> Unit) { undo.add(plan.copy()); if (undo.size > 60) undo.removeAt(0); f() }

    // --- buttons ---
    /** Opens the list of structures, or of vehicles if a factory is selected. */
    fun build() { if (running || waiting()) return; placing = null; val e = sim.byId[selected]; menu = if (menu == "build" || menu == "vehicles") "" else if (e != null && mine(e) && e.t == "factory") "vehicles" else "build" }
    fun upgrades() { if (running || waiting()) return; placing = null; val e = sim.byId[selected]; menu = if (menu == "upgrades" || e == null || !mine(e) || Data.UP[e.t] == null) "" else "upgrades" }
    fun closeMenu() { menu = ""; placing = null; aiming = false }
    fun deselect() { selected = 0; group.clear(); adding = false; menu = ""; placing = null; aiming = false }
    private fun select(id: Int) { if (id != selected) { adding = false; group.clear() }; selected = id }
    private fun mobile(e: Ent) = mine(e) && type(e).speed != 0.0
    /** Who an order goes to: the selected vehicle, and the rest of its group if it has one. */
    private fun crew(): List<Ent> { val e = sim.byId[selected] ?: return emptyList(); return if (group.size > 1 && e.id in group) group.mapNotNull { sim.byId[it] }.filter { mobile(it) } else listOf(e) }

    /** Picks every vehicle of the selected one's kind. Double-tapping a vehicle does the same. */
    fun selectKind() { val e = sim.byId[selected] ?: return; if (!mobile(e)) return; group = LinkedHashSet(sim.s.ents.filter { mobile(it) && it.t == e.t }.map { it.id }); adding = false; ui("select") }
    /** Picks every vehicle that can fight. */
    fun selectArmy() { val all = sim.s.ents.filter { mobile(it) && type(it).w != null }; if (all.isEmpty()) { ui("deny"); return }
        if (sim.byId[selected]?.let { it in all } != true) selected = all[0].id; group = LinkedHashSet(all.map { it.id }); adding = false; menu = ""; ui("select") }
    /** Remembers the vehicles picked now as group 0, 1 or 2. */
    fun saveGroup(i: Int) { val now = crew().map { it.id }; if (i !in saved.indices || now.isEmpty()) { ui("deny"); return }; saved[i] = now; ui("buy") }
    /** Picks a saved group again, whoever of it is still there. */
    fun pickGroup(i: Int) { val now = saved.getOrNull(i)?.filter { id -> sim.byId[id]?.let { mobile(it) } == true } ?: emptyList(); if (now.isEmpty()) { ui("deny"); return }
        selected = now[0]; group = LinkedHashSet(now); adding = false; menu = ""; placing = null; aiming = false; ui("select") }
    /** Switches adding stops on or off: while on, each tapped tile is one more stop on the way. */
    fun addStop() { val e = sim.byId[selected]; if (running || e == null || !mobile(e)) { ui("deny"); return }; adding = !adding; ui("click") }

    /**
     * The selected unit's special ability, for this turn. Most are simply switched on (press again to take it back).
     * The drone's orbital strike needs a tile: pressing this starts aiming, and the next tap on a tile in reach sets it.
     */
    fun special() {
        if (running || waiting()) return
        val e = sim.byId[selected] ?: return; val sp = Data.SPECIALS[e.t] ?: return
        if (!mine(e) || !sim.specialReady(e, pending(e.id))) { ui("deny"); return }
        menu = ""; placing = null
        val d = plan.units[e.id]
        if (sp.aim) {
            if (d?.strike != null) { change { d.strike = null }; aiming = false; ui("click") }
            else if (energy() < sim.orbitalCost(e)) ui("deny") else { aiming = !aiming; ui("click") }
        } else { change { val q = plan.units.getOrPut(e.id) { Draft() }; q.special = !q.special }; ui("click") }
    }
    /** Takes back what the selected unit was told this turn. */
    fun clearOrder() { val ids = crew().map { it.id }.ifEmpty { listOf(selected) }; if (!running && ids.any { plan.units.containsKey(it) }) change { for (id in ids) plan.units.remove(id) }; adding = false }
    /** The back button: puts away whatever is open. False if there was nothing to put away. */
    fun back(): Boolean { if (placing != null || aiming || menu != "") { closeMenu(); return true }; if (selected != 0) { deselect(); return true }; return false }

    /** A line of the open menu was picked. */
    fun choose(id: String) {
        if (running || waiting()) return
        val was = spent() to placing; picked(id); ui(if (spent() != was.first || placing != was.second) "buy" else "deny")
    }
    private fun picked(id: String) {
        val e = sim.byId[selected]
        when (menu) {
            "build" -> if (energy() >= Data.T.getValue(id).cost) { placing = id; menu = "" }
            "vehicles" -> if (e != null) change {
                val d = plan.units.getOrPut(e.id) { Draft() }
                if (d.make == id) d.make = null
                else { val was = d.make; d.make = null; if (sim.whyNot(me, e, id, pending(e.id), heavyOrders()) == "" && energy() >= Data.T.getValue(id).cost) { d.make = id; menu = "" } else d.make = was }
            }
            "upgrades" -> if (e != null) change {
                if (plan.ups.removeAll { it.first == e.id && it.second == id }) return@change
                val u = Data.up(e.t, id) ?: return@change
                if (sim.canUpgrade(e, id, pending(e.id)) && energy() >= u.cost) plan.ups.add(e.id to id)
            }
        }
    }
    private fun heavyOrders() = plan.units.values.count { d -> d.make?.let { Data.T.getValue(it).arm } == true }

    fun undo() { if (!running && undo.isNotEmpty()) plan = undo.removeAt(undo.size - 1) }

    /** Locks the plan in: the bot plans too, and both play out together. */
    fun execute() {
        if (running || sim.s.over != null || edit != null) return
        val mineOrders = Orders(plan.ups, plan.builds, plan.units.mapValues { (_, d) -> UnitOrder(d.p, d.t, special = d.special, strike = d.strike, make = d.make) })
        // in a multiplayer battle the orders go to the host, and the turn starts when the host sends everyone's back
        net?.let { n -> if (n.phase == "play") { if (!n.locked && sim.s.players[me].alive) { n.lock(mineOrders); ui("execute"); placing = null; aiming = false; adding = false; menu = "" }; return } }
        val bundle = HashMap<Int, Orders>(); bundle[me] = mineOrders
        sim.s.players.forEachIndexed { i, p -> if (i != me && p.alive && sim.s.cfg.players[i].kind == "ai") bundle[i] = bot.orders(sim, i, sim.s.cfg.players[i].diff ?: "normal", memory[i]) }
        run(bundle)
    }
    /** Gives up. This player's side shuts down: against bots that ends the battle, in multiplayer the others play on and this player may watch. */
    fun resign() {
        if (running || sim.s.over != null || edit != null || !sim.s.players[me].alive) { ui("deny"); return }
        val quit = Orders(quit = true)
        net?.let { n -> if (n.phase == "play") { if (n.locked) ui("deny") else { n.lock(quit); ui("lost") }; return } }
        val bundle = HashMap<Int, Orders>(); bundle[me] = quit
        sim.s.players.forEachIndexed { i, p -> if (i != me && p.alive && sim.s.cfg.players[i].kind == "ai") bundle[i] = bot.orders(sim, i, sim.s.cfg.players[i].diff ?: "normal", memory[i]) }
        run(bundle)
    }
    /** Is a planning timer running right now? Not in the guided mission, which waits for the player, and not for someone who is out. */
    private fun timed() = sim.s.cfg.rules.plan > 0 && !running && !attract && edit == null && sim.s.over == null && !waiting() && sim.s.players[me].alive && mission?.steps.isNullOrEmpty() && (net == null || net!!.phase == "play")
    /** Plays out a turn with everyone's orders. */
    private fun run(bundle: Map<Int, Orders>) {
        sim.begin(bundle)
        plan = Plan(); undo.clear(); placing = null; aiming = false; adding = false; menu = ""; running = true; done = 0; acc = 0f; ui("execute")
        for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
    }

    // --- fingers ---
    private class Finger(var x: Float, var y: Float)
    private val fingers = HashMap<Int, Finger>()
    private var downX = 0f; private var downY = 0f; private var moved = false
    private var dragUnit = 0             // a path is being drawn from this unit
    private var dragTo: IntArray? = null
    private var pinch = 0f; private var angle = 0f; private var twist = 0f; private var turning = false; private var midX = 0f; private var midY = 0f
    /** How far a finger may wander and still count as a tap, in pixels. Platforms set it from the screen density. */
    var slop = 14f

    fun pointerDown(id: Int, x: Float, y: Float) {
        if (attract) return
        fingers[id] = Finger(x, y)
        edit?.let { e -> // in the editor one finger paints (unless the hand is picked), two move the view
            if (fingers.size == 1) { downX = x; downY = y; moved = false; dragUnit = 0; dragTo = null; painting = e.brush != '?'; if (painting) { e.stroke(); paintAt(x, y) } }
            else { if (painting && painted.isEmpty()) e.undo(); painting = false; moved = true; pinch = 0f }
            return }
        if (fingers.size == 1) {
            downX = x; downY = y; moved = false; dragUnit = 0; dragTo = null
            if (!running && !waiting()) unitAt(x, y) { mine(it) && type(it).speed != 0.0 }?.let { dragUnit = it.id }
        } else { dragUnit = 0; dragTo = null; moved = true; pinch = 0f }
    }

    fun pointerMove(id: Int, x: Float, y: Float) {
        val f = fingers[id] ?: return
        val ox = f.x; val oy = f.y; f.x = x; f.y = y
        if (fingers.size >= 2) {
            val (a, b) = fingers.values.take(2)
            val d = max(20f, hypot(a.x - b.x, a.y - b.y)); val an = atan2(a.y - b.y, a.x - b.x); val mx = (a.x + b.x) / 2; val my = (a.y + b.y) / 2
            if (pinch > 0f) {
                view.zoom(pinch / d, mx, my)
                val q = turn(angle, an)
                twist += q; if (turning) view.rig.ty -= q else if (abs(twist) > 0.17f) turning = true // the view only turns after a clear twist
                view.pan(mx - midX, my - midY)
            } else { twist = 0f; turning = false }
            pinch = d; angle = an; midX = mx; midY = my
            return
        }
        if (painting) { paintAt(x, y); return }
        if (!moved && hypot(x - downX, y - downY) > slop) { moved = true; if (dragUnit != 0 && !(dragUnit in group && group.size > 1)) select(dragUnit) else if (dragUnit != 0) selected = dragUnit }
        if (!moved) return
        if (dragUnit != 0) dragTo = tileAt(x, y) else view.pan(x - ox, y - oy)
    }

    fun pointerUp(id: Int, x: Float, y: Float) {
        val single = fingers.size == 1
        fingers.remove(id); pinch = 0f
        if (!single) { // two fingers let go within 12 degrees of straight: straighten up
            if (turning && abs(turn(0f, view.rig.ty)) < 0.21f) view.rig.ty += turn(view.rig.ty, 0f)
            turning = false; twist = 0f; return
        }
        if (edit != null) { if (painting) { painting = false; if (painted.isNotEmpty()) rebuildEdit(true) else edit?.undo() }; return }
        if (!moved) tap(x, y)
        else if (dragUnit != 0) { if (sim.byId[dragUnit] != null) order(crew(), x, y) }
        dragUnit = 0; dragTo = null
    }

    fun pointerCancel() { if (painting) { painting = false; if (painted.isNotEmpty()) rebuildEdit(true) }; fingers.clear(); dragUnit = 0; dragTo = null; pinch = 0f }

    /** Turns the view back the way it started and puts the zoom back, staying over the same spot. */
    fun resetView() { view.rig.ty += turn(view.rig.ty, 0f); view.rig.td = HOME_DIST }

    /** Mouse wheel or keys: zoom by a factor. */
    fun zoom(factor: Float) = view.zoom(factor)
    /** Zooms by a factor, keeping what is under a screen position where it is. */
    fun zoomAt(factor: Float, x: Float, y: Float) = view.zoom(factor, x, y)
    /** Turns the view by an angle, and moves it by screen pixels. */
    fun turnView(by: Float) { view.rig.ty += by }
    fun panView(dx: Float, dy: Float) = view.pan(dx, dy)

    private fun tap(x: Float, y: Float) {
        if (running || waiting()) { select(unitAt(x, y) { true }?.id ?: 0); return }
        val tile = tileAt(x, y)
        val kind = placing
        if (kind != null) { // a structure waiting for its pad
            if (tile != null && sim.canPlace(me, kind, tile[0], tile[1], takenPads()) && energy() >= Data.T.getValue(kind).cost) { change { plan.builds.add(Triple(kind, tile[0], tile[1])); placing = null }; ui("buy") } else ui("deny")
            return
        }
        if (aiming) { // an orbital strike waiting for its tile
            val e = sim.byId[selected]
            if (e != null && tile != null && Hex.dist(e.x, e.y, tile[0], tile[1]) <= Data.ORBITAL.range && energy() >= sim.orbitalCost(e)) { change { plan.units.getOrPut(e.id) { Draft() }.strike = tile }; aiming = false; ui("buy") } else ui("deny")
            return
        }
        val under = unitsAt(x, y) { true }
        val sel = sim.byId[selected]
        // tapping where several of your units overlap picks the first, and tapping again moves on to the next
        val own = under.filter { mine(it) }
        if (own.isNotEmpty()) { val pick = own[(own.indexOfFirst { it.id == selected } + 1) % own.size]
            // a second tap on the same vehicle straight away picks every vehicle of its kind
            val twice = pick.id == lastTap && time - lastTapAt < 0.45f && mobile(pick); lastTap = pick.id; lastTapAt = time
            select(pick.id); menu = if (pick.t == "factory") "vehicles" else ""; if (twice) selectKind() else { group.clear(); ui("select") }; return }
        val hit = under.firstOrNull()
        if (sel != null && mine(sel) && type(sel).speed != 0.0 && (hit != null || tile != null)) { order(crew(), x, y); return }
        if (sel != null && mine(sel) && type(sel).w != null && hit != null) { order(listOf(sel), x, y); return } // a gun emplacement can only be given a target
        if (tile != null && plan.builds.any { it.second == tile[0] && it.third == tile[1] }) { change { plan.builds.removeAll { it.second == tile[0] && it.third == tile[1] } }; return }
        select(hit?.id ?: 0); menu = ""
    }

    /** Sends units to what is under the finger: an enemy to attack, a friend to follow, or a tile to walk to. */
    private fun order(who: List<Ent>, x: Float, y: Float) {
        if (who.isEmpty()) return
        val ids = who.map { it.id }.toSet()
        val target = unitAt(x, y) { it.id !in ids && (sim.teamOf(it) != team || type(it).speed != 0.0) }
        val tile = tileAt(x, y); var sound = ""
        fun ui(name: String) { if (sound != "attack") sound = name }   // one sound for the whole group, not one each
        change {
            for (e in who) {
                val d = plan.units.getOrPut(e.id) { Draft() }
                if (target != null) { val w = sim.stats(e).w; if (sim.teamOf(target) == team || (w != null && sim.canHit(w, target))) { d.t = target.id; d.p = null; ui(if (sim.teamOf(target) == team) "order" else "attack") } else ui("deny") }
                else if (tile != null && type(e).speed != 0.0) { // one more stop on the way if stops are being added, otherwise a new way
                    val old = d.p; d.p = if (adding && old != null && old.isNotEmpty() && old.size < 12) (if (old.last().contentEquals(tile)) old else old + tile) else listOf(tile); d.t = null; ui("order") }
            }
        }
        if (sound != "") this.ui(sound)
    }

    // --- from the screen to the board ---
    private fun tileAt(sx: Float, sy: Float): IntArray? { val t = view.tileAt(sx, sy); return if (sim.inside(t[0], t[1])) t else null }
    /** Every unit whose picture is under a finger. Vehicles come before structures, because a vehicle parked beside a building is the smaller thing to hit; then nearest first. */
    private fun unitsAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): List<Ent> {
        val hits = ArrayList<Pair<Ent, Float>>()
        for (e in sim.s.ents) { if (!ok(e) || !(mine(e) || sim.shown(team, e))) continue; val p = view.screen(e.id) ?: continue; val d = hypot(p[0] - sx, p[1] - sy); if (d < max(p[2], slop * 2)) hits.add(e to d / max(p[2], 1f)) }
        return hits.sortedWith(compareBy({ if (type(it.first).cls == "s") 1 else 0 }, { it.second })).map { it.first }
    }
    private fun unitAt(sx: Float, sy: Float, ok: (Ent) -> Boolean): Ent? = unitsAt(sx, sy, ok).firstOrNull()

    // --- every frame ---
    private fun see(x: Int, y: Int): Boolean { val v = sim.vis[team] ?: return true; return x >= 0 && y >= 0 && x < sim.w && y < sim.h && v[y * sim.w + x].toInt() != 0 }

    /** Moves the match on by [dt] seconds and draws. */
    fun frame(dt: Float) {
        time += dt
        net?.pump()
        if (net?.refused == true && lastRoom != null) forgetRoom()   // the battle to go back to is over
        net?.let { n -> if (n.phase == "lobby") { val c = n.slots.count { it.kind == "human" }; if (c > seated) ui("ready") else if (c < seated) ui("deny"); seated = c } else seated = 0 }   // someone joined the room, or left it
        if (!running && edit == null && netTurns.isNotEmpty() && net?.phase == "play") run(netTurns.removeFirst())
        edit?.let { e -> // the editor: the whole map in view with no fog, and the stroke in progress as flat colour
            heat += (0f - heat) * (1 - kotlin.math.exp(-dt * 1.2f))
            view.updateCam(dt); view.fog(null, dt); view.grid = 0.55f
            view.units(sim, 1f, dt, 0, true) { null }
            for ((k, ch) in painted) view.tile(k % e.w, k / e.w, tint(ch), 0.8f)
            view.effects(dt); view.frame(dt)
            hud = Hud(0, 0, 0, true, 0f, 5f, "", "", false, false, false, false, "", emptyList(), "", false, "", 0, e.name, "", 0, false,
                edit = EditHud(e.name, e.theme, e.w, e.h, e.bases(), e.brush, e.canUndo, e.changed, e.problems(), e.mirror))
            return }
        // one picture for the build list per frame until they are all there
        (Data.STRUCTURES + Data.VEHICLES + "hq").firstOrNull { !portraits.containsKey(it) }?.let { portraits[it] = view.portrait(it, sim.s.cfg.players[me].color, 232, 192) }
        if (running) {
            acc += dt
            val step = 1f / Data.TPS
            while (acc >= step && running) {
                acc -= step
                for (e in sim.s.ents) before[e.id] = floatArrayOf(px(e), pz(e))
                val happened = sim.step(); view.events(happened, sim, ::see, ::world)
                if (happened.any { it.k == "capping" && it.o == me }) ui("alarm")   // someone has started taking one of this player's stations
                done++
                if (sim.s.over != null || done >= sim.ticks) { if (sim.s.over == null) sim.end(); running = false; acc = 0f; before.clear(); planLeft = sim.s.cfg.rules.plan.toFloat()
                    net?.let { if (it.phase == "play") { it.turnEnded(sim.s.turn, sim.hash(), sim.s.over != null); if (sim.s.over != null) forgetRoom() else if (it.host) remember() } } }
            }
        }
        // the planning timer, where the rules have one: when it runs out, what is planned so far is what happens
        if (timed()) { if (!(hold && net == null)) planLeft -= dt; if (planLeft <= 0f) { planLeft = sim.s.cfg.rules.plan.toFloat(); ui("alarm"); execute() } }
        if (sim.byId[selected] == null) selected = 0
        heat += ((if (running) 1f else 0f) - heat) * (1 - kotlin.math.exp(-dt * (if (running) 3f else 1.2f)))
        val planning = !running && sim.s.over == null && !waiting(); val alpha = if (running) acc * Data.TPS else 1f
        if (attract) view.rig.ty += dt * 0.045f
        view.updateCam(dt)
        val watching = attract || (net != null && !sim.s.players[me].alive)   // someone who is out of a multiplayer battle sees all of it
        view.fog(if (watching) null else sim.vis[team], dt)
        view.grid = if (planning) 0.38f else 0.1f // the tile lines: there to plan by, nearly gone while the turn plays
        view.units(sim, alpha, dt, team, watching) { before[it] }
        view.projectiles(sim, alpha, ::see)
        if (planning && !attract) marks()
        if (!attract) sim.byId[selected]?.let { e -> if (mine(e) || sim.shown(team, e)) { // the selected unit: a broken ring, and how far its weapon reaches
            view.dashRing(px(e), pz(e), if (e.t == "hq") 1.1f else 0.52f, 0.1f, if (mine(e)) Renderer.YELLOW else Renderer.RED, 1f)
            sim.stats(e).w?.let { w -> if (planning) view.reach(e.x, e.y, w.range, w.min, Renderer.RED, 0.75f, 0.08f) } } }
        view.effects(dt)
        view.healthBars(sim, team, if (selected != 0) setOf(selected) else emptySet(), false)
        view.frame(dt)
        publish()
    }

    /** What the player has planned, drawn on the ground. */
    private fun marks() {
        val v = view; val yellow = Renderer.YELLOW
        // pads a waiting structure may go on, and structures already planned
        if (placing != null) for (p in freePads()) v.hexDash(p[0], p[1], yellow, 0.75f + 0.25f * sin(time * 5))
        for ((kind, x, y) in plan.builds) v.ghost(kind, x, y, me)
        // orders: a broken line to where each unit is going with a ring there, and brackets on what it attacks or follows
        for (e in sim.s.ents) if (mine(e)) {
            val d = plan.units[e.id]; val bright = if (e.id == selected) 1f else 0.6f
            val path = d?.p ?: if (d?.t == null) e.path else null
            val tg = (d?.t ?: if (d?.p == null) e.tgt else 0).let { sim.byId[it ?: 0] }
            if (type(e).speed != 0.0 && path != null && path.isNotEmpty()) { var x0 = px(e); var y0 = pz(e)
                for ((i, w) in path.withIndex()) { val x1 = Hex.planeX(w[0], w[1]).toFloat(); val y1 = Hex.planeY(w[1]).toFloat(); v.line(x0, y0, x1, y1, 0.2f, yellow, bright, true); x0 = x1; y0 = y1
                    if (i < path.size - 1) v.circle(x1, y1, 0.16f, 0.07f, yellow, bright) }   // a small ring at every stop on the way
                v.circle(x0, y0, 0.3f, 0.09f, yellow, bright) }
            if (e.id != selected && e.id in group) v.dashRing(px(e), pz(e), 0.6f, 0.06f, Renderer.ORB, 0.75f, 10)   // picked together with the selected one
            if (tg != null && (mine(tg) || sim.shown(team, tg))) { val c = if (sim.teamOf(tg) == team) Renderer.GREEN else Renderer.RED
                v.line(px(e), pz(e), px(tg), pz(tg), 0.16f, c, bright, true); v.reticle(wx(px(tg)), 0.2f, wx(pz(tg)), 1.25f, c, bright) }
        }
        // special abilities switched on for this turn, and orbital strikes that have their tile
        for ((id, d) in plan.units) { val e = sim.byId[id] ?: continue
            if (d.special) v.dashRing(px(e), pz(e), 0.62f, 0.07f, Renderer.ORB, 0.9f, 12)
            d.strike?.let { t -> v.reach(t[0], t[1], Data.ORBITAL.radius, 0, Renderer.ORB, 0.9f, 0.14f); v.line(px(e), pz(e), Hex.planeX(t[0], t[1]).toFloat(), Hex.planeY(t[1]).toFloat(), 0.14f, Renderer.ORB, 0.8f, true); v.reticle(wx(Hex.planeX(t[0], t[1])), 0.2f, wx(Hex.planeY(t[1])), 1.4f, Renderer.ORB) } }
        // where the orbital strike being aimed may go
        if (aiming) sim.byId[selected]?.let { e -> v.reach(e.x, e.y, Data.ORBITAL.range, 0, Renderer.ORB, 0.9f, 0.1f) }
        // the path being drawn right now
        val from = sim.byId[dragUnit]; val to = dragTo
        if (from != null && to != null) { val x1 = Hex.planeX(to[0], to[1]).toFloat(); val y1 = Hex.planeY(to[1]).toFloat(); v.line(px(from), pz(from), x1, y1, 0.22f, Renderer.ORB, 0.95f); v.circle(x1, y1, 0.34f, 0.1f, Renderer.ORB, 0.95f) }
    }

    private fun publish() {
        val s = sim.s; val e = sim.byId[selected]; val planning = !running && s.over == null && !waiting()
        val items: List<Item> = if (!planning) emptyList() else when (menu) {
            "build" -> Data.STRUCTURES.map { val t = Data.T.getValue(it); Item(it, t.name, t.cost, t.desc, energy() >= t.cost, false) }
            "vehicles" -> if (e == null) emptyList() else Data.VEHICLES.map { val t = Data.T.getValue(it); val made = plan.units[e.id]?.make
                val why = if (made == it) "" else sim.whyNot(me, e, it, pending(e.id), heavyOrders() - (if (made != null && Data.T.getValue(made).arm) 1 else 0))
                Item(it, t.name, t.cost, if (made == it) "Ordered. Tap to cancel" else why.ifEmpty { t.desc }, made == it || (why == "" && energy() + (made?.let { m -> Data.T.getValue(m).cost } ?: 0) >= t.cost), made == it) }
            "upgrades" -> if (e == null) emptyList() else (Data.UP[e.t] ?: emptyList()).map { u -> val own = u.id in e.up; val pend = u.id in pending(e.id)
                Item(u.id, u.name, u.cost, if (own) "Owned" else if (pend) "Ordered. Tap to cancel" else u.desc, !own && (pend || (sim.canUpgrade(e, u.id, pending(e.id)) && energy() >= u.cost)), own || pend) }
            else -> emptyList()
        }
        val title = when { !planning -> ""; menu == "build" -> "Build a structure"; menu == "vehicles" -> "Build a vehicle"; menu == "upgrades" && e != null -> "Upgrade ${type(e).name}"; else -> "" }
        val own = e != null && mine(e)
        val spec = if (planning && own) Data.SPECIALS[e!!.t] else null; val draft = plan.units[selected]; val specOn = spec != null && (aiming || draft?.special == true || draft?.strike != null)
        group.retainAll { sim.byId.containsKey(it) }; if (group.size == 1 && selected !in group) group.clear()
        val hint = when { s.over != null -> ""; running -> ""; net != null && net!!.phase == "play" && !s.players[me].alive -> "You are out of this battle. You can keep watching, or leave from the menu"; waiting() -> net!!.waiting().let { w -> if (w.isEmpty()) "Orders are in. The turn is about to start" else "Orders are in. Waiting for ${w.joinToString(", ")}" }
            net?.note?.isNotEmpty() == true && net?.phase == "play" && selected == 0 && menu == "" && placing == null -> net!!.note; adding -> "Tap tiles in the order to visit them. Tap Stops again when done"; placing != null -> "Tap a marked pad for the ${Data.T.getValue(placing!!).name}"
            aiming -> "Tap a tile inside the blue outline for the orbital strike. It costs ${sim.orbitalCost(e!!)} and lands late in the turn"
            draft?.strike != null -> "Orbital strike set. The drone must survive until it lands"
            draft?.special == true && spec != null -> "${spec.name}: ${spec.desc}"; else -> "" }
        if (s.over != null && !announced) { announced = true; ui(if (s.over == team) "win" else "lose") }
        val detail = e?.let { val st = sim.stats(it); "${it.hp.toInt()}/${st.hp.toInt()} health" + (if (st.shield > 0) ", ${it.sh.toInt()} shield" else "") + (st.w?.let { w -> ", damage ${w.dmg.toInt()}, range ${w.range}" } ?: "") } ?: ""
        // a guided mission moves on as soon as the player has done what the step asked
        val steps = mission?.steps ?: emptyList()
        if (steps.isNotEmpty() && s.over == null) { val seen = Seen(sim, me, plan.builds.map { it.first } + plan.units.values.mapNotNull { it.make }, plan.units.keys); val was = step
            while (step < steps.size - 1 && steps[step].done(seen)) step++
            if (step != was) ui("ready") }
        val guide = if (steps.isNotEmpty() && s.over == null && !running) steps[step].text else ""
        // against bots, a player whose headquarters is gone has lost, even if the bots have not finished with each other
        val result = when (s.over) { null -> if (net == null && !running && !s.players[me].alive) "You lost" else ""; team -> "You won"; -1 -> "Nobody is left standing"; else -> "You lost" }
        fun n(v: Double) = if (v == Math.floor(v)) v.toInt().toString() else "%.1f".format(v)
        val sel = e?.let { val st = sim.stats(it); val w = st.w; val chips = ArrayList<Pair<String, String>>()
            chips.add("HP" to (Math.ceil(it.hp).toInt().toString() + if (st.shield > 0 || it.sh > 0) " +${Math.ceil(it.sh).toInt()}" else "")); chips.add("ARM" to n(st.armor))
            if (w != null) { chips.add("DMG" to n(w.dmg)); chips.add("RNG" to w.range.toString()) } else if (st.heal > 0) chips.add("REPAIR" to n(st.heal))
            if (st.speed > 0) chips.add("SPD" to n(st.speed))
            Sel(it.t, type(it).name, if (mine(it)) "" else s.cfg.players[it.o].name, (it.hp / st.hp).toFloat().coerceIn(0f, 1f), if (st.shield > 0 || it.sh > 0) (it.sh / max(1.0, max(st.shield, it.sh))).toFloat() else -1f, chips, mine(it), Data.COLORS[s.cfg.players[it.o].color % Data.COLORS.size]) }
        hud = Hud(s.turn, if (planning) energy() else s.players[me].energy, sim.income(me), planning, if (running) (sim.ticks - done) / Data.TPS.toFloat() else sim.ticks / Data.TPS.toFloat(), sim.ticks / Data.TPS.toFloat(),
            e?.let { type(it).name } ?: "", detail, own, own && e!!.t == "factory", planning && own && Data.UP[e!!.t] != null, planning && plan.units.containsKey(selected), title, items, hint, undo.isNotEmpty(), result,
            s.nodes.count { it.owner == me }, sim.map.name, level, plan.units.size + plan.builds.size + plan.ups.size, abs(turn(0f, view.rig.ty)) > 0.02f || abs(view.rig.td - HOME_DIST) > 0.6f,
            if (s.over != null) "Battle over" else if (running) "Combat" else if (waiting()) "Waiting" else "Planning", sel, s.players.mapIndexed { i, p -> Who(s.cfg.players[i].name, Data.COLORS[s.cfg.players[i].color % Data.COLORS.size], p.alive) }, if (planning) menu else "", Data.COLORS[s.cfg.players[me].color % Data.COLORS.size],
            spec?.name ?: "", spec != null && sim.specialReady(e!!, pending(e.id)), specOn,
            if (result != "") s.players.mapIndexed { i, p -> Stat(s.cfg.players[i].name, Data.COLORS[s.cfg.players[i].color % Data.COLORS.size], p.built, p.kills, p.lost, p.dmg.toInt()) } else emptyList(),
            mission?.name ?: "", guide, if (guide != "") "${step + 1} of ${mission!!.steps.size}" else "",
            if (planning && e != null && mobile(e)) crew().size else 0, if (e != null && mobile(e)) s.ents.count { mobile(it) && it.t == e.t } else 0,
            plan.units[selected]?.p?.size ?: 0, adding, saved.map { g -> g.count { id -> sim.byId[id]?.let { mobile(it) } == true } },
            net = netHud(), found = scan?.list()?.map { it.address to it.name } ?: emptyList(),
            last = if (net == null) lastHud() else null, planLeft = if (timed()) kotlin.math.ceil(planLeft).toInt().coerceAtLeast(0) else -1)
    }

    // last, so that everything above exists before the first battle is set up
    init { newMatch() }
}
