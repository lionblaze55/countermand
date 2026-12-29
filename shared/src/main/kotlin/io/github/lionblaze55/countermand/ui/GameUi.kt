/*
 * Everything on screen that is not the board: turn and sides top
 * left, energy, clock and menu top right, Build, Upgrade and Special bottom middle, undo and Execute bottom
 * right, the selected unit's card above them, and the list a button opens down the right-hand side.
 * Every control is at least 46dp and sits clear of the screen's rounded corners and cutouts.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.Edit
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.Saved
import io.github.lionblaze55.countermand.core.game.backToEdit
import io.github.lionblaze55.countermand.core.game.closeEdit
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.openEdit
import io.github.lionblaze55.countermand.core.game.resume
import io.github.lionblaze55.countermand.core.game.setUp
import io.github.lionblaze55.countermand.core.game.tryEdit
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.sim.Rules

/** What the screens need from the device they run on. */
/**
 * The small pictures of units, which the game draws as pixels, kept as pictures the buttons can
 * show. There is one set for each colour. [make] turns pixels into a picture the way this kind of
 * device does it.
 */
class Portraits(private val make: (IntArray) -> ImageBitmap) {
    private val kept = HashMap<String, ImageBitmap>()

    fun of(game: GameScreen?, kind: String): ImageBitmap? {
        val key = "$kind ${game?.hud?.color}"
        return kept[key] ?: game?.portraits?.get(kind)?.let(make)?.also { kept[key] = it }
    }
}

interface Host {
    val version: String
    val font: FontFamily
    /** The updater, or null where there is none. */
    val updates: UpdateView?

    /** Runs [f] on the drawing thread, where the game lives. */
    fun game(f: (GameScreen) -> Unit)

    /** The newest state for the buttons and labels; null until the game view has started. */
    fun hud(): Hud?

    /** A small picture of a unit type, once the game has drawn it. */
    fun picture(kind: String): ImageBitmap?

    /** The volume sliders; null where there is no sound. */
    val volumes: Volumes?

    /** Plays a sound effect for a button. */
    fun sound(name: String)

    /**
     * How many campaign missions have been won, counted from the first: the next one is the one to
     * play. Kept between runs.
     */
    var cleared: Int
        get() = 0
        set(_) {}

    /**
     * The name other players see in a multiplayer battle. Kept between runs. Empty until the player
     * has been asked for it.
     */
    var playerName: String
        get() = "Player"
        set(_) {}

    /**
     * Where there is a real keyboard and no system one that pops up (Linux): give this a function
     * and it is handed every character typed, with '\b' for Backspace and '\n' for Enter, until it
     * is given null. Null where the system brings up its own keyboard for a text box (Android).
     */
    val typing: ((((Char) -> Unit)?) -> Unit)?
        get() = null

    /**
     * A folder of the game's own to keep small things in between runs; null where there is none.
     */
    val saveDir: java.io.File?
        get() = null

    /** Where the player's own maps are kept; null where they cannot be kept. */
    val maps: MapStore?
        get() = null

    /**
     * Told when the graphics level changes (0 low, 1 medium, 2 high), so that a device can change
     * how many pixels it draws.
     */
    fun graphics(level: Int) {}

    /**
     * Whether the device can buzz, so that the setting for it is only offered where it does
     * something.
     */
    val vibrates: Boolean
        get() = false

    /**
     * Whether the game fills the screen, where the player can choose (Linux); null where it always
     * does.
     */
    val fullscreen: Boolean?
        get() = null

    fun fullscreen(on: Boolean) {}

    /**
     * Hands a map or saved data, as text, to the device to keep as a file or pass on. [done] is
     * told in a few words how it went. Null where that cannot be done.
     */
    val saveFile: ((name: String, text: String, done: (String) -> Unit) -> Unit)?
        get() = null

    /**
     * Asks the device for such a file ([right] knows one when it sees it, for a device that looks
     * through its files itself) and hands back its text, or null if none was picked. Null where
     * that cannot be done.
     */
    val openFile: ((right: (String) -> Boolean, done: (String?) -> Unit) -> Unit)?
        get() = null

    /**
     * A line about where map files go on this device, where that needs saying; shown in the
     * editor's list.
     */
    val mapsHint: String
        get() = ""

    /**
     * Closes the game, where a game can close itself (a phone's own Back and Home do that there).
     */
    val quit: (() -> Unit)?
        get() = null
}

/**
 * Which screen is showing. The platform keeps one, so its Back button or Esc key can ask it to go
 * back.
 */
class Nav(start: String = "menu") {
    /** "menu" (the main menu), "play" (a battle) or "edit" (either editor). */
    var screen by mutableStateOf(start)
    /**
     * A page open over the main menu, or over the menu of a battle: "", "bots", "settings", "help"
     * and so on.
     */
    var panel by mutableStateOf("")
    /** The pause panel, over a battle. */
    var paused by mutableStateOf(false)
    /** The battle on screen is a try-out of the map in the editor: leaving it goes back there. */
    var testing by mutableStateOf(false)
    /** How often Back was pressed in an editor, which asks before it throws changes away. */
    var backs by mutableStateOf(0)
    /**
     * What Back does, for everything that is open, the last one opened at the end: see [OnBack].
     */
    internal val open = ArrayList<() -> Unit>()

    /**
     * Back (or Esc): closes or answers whatever is on top, one page at a time. False if nothing was
     * open.
     */
    fun back(): Boolean {
        (open.lastOrNull() ?: return false)()
        return true
    }
}

internal val LocalNav = staticCompositionLocalOf<Nav?> { null }

/**
 * While this is on screen, Back does [act]. Every panel has one, so that Back and Esc always mean
 * the thing on top.
 */
@Composable
internal fun OnBack(act: () -> Unit) {
    val nav = LocalNav.current
    val now by rememberUpdatedState(act)
    DisposableEffect(nav) {
        val f = { now() }
        nav?.open?.add(f)
        onDispose { nav?.open?.remove(f) }
    }
}

/**
 * Three volumes from 0 to 1. Effects and music are both scaled by master. Call [changed] after
 * setting one.
 */
interface Volumes {
    var master: Float
    var music: Float
    var effects: Float

    fun changed()
}

/** What the screens show about updates and what they can ask of the updater. */
interface UpdateView {
    val release: Release?
    val progress: Float?
    val message: String
    val checking: Boolean
    val auto: Boolean

    fun setAutomatic(on: Boolean)

    fun check(manual: Boolean)

    fun later()

    fun install()
}

/**
 * The whole overlay: the main menu, or a battle's buttons and panels. [board] goes behind a
 * battle's buttons, where there is a mouse.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameUi(host: Host, nav: Nav = remember { Nav() }, board: (@Composable () -> Unit)? = null) {
    var h by remember { mutableStateOf(host.hud()) }
    // How far along the action is, for the bar across the top. The game counts the action in steps,
    // twenty a second, and a bar that only moved with them looked choppy.
    // So the bar runs on the clock that draws the screen, a little every frame, and is only set
    // from the game's count when the two drift apart or the action stands still.
    var bar by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = 0L
        var seen = -1f
        var still = 0f
        while (true) {
            val now = withFrameNanos { it }
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
            last = now
            val x = host.hud()
            h = x
            if (x != null && !x.planning && x.result == "" && x.length > 0f) {
                val want = (1f - x.clock / x.length).coerceIn(0f, 1f)
                val step = 0.05f / x.length
                if (want != seen) {
                    seen = want
                    still = 0f
                } else still += dt
                val rate = if (x.net != null) x.opt.speed.coerceAtLeast(1f) else x.opt.speed
                bar =
                    if (
                        still > 0.15f ||
                            bar < want - step * 0.5f * rate ||
                            bar > want + step * 2.5f * rate
                    )
                        want
                    else (bar + dt * rate / x.length).coerceAtMost(1f)
            } else {
                bar = 0f
                seen = -1f
            }
        }
    }
    // behind the main menu the board turns slowly with everything in view; in a battle it is the
    // player's
    // the game may come up a moment after the screens do (Android makes it on its drawing thread),
    // and what it is told before that is lost: so all of this waits for it
    val there = h != null
    LaunchedEffect(nav.screen, there) {
        val menu = nav.screen == "menu"
        host.game { it.attract = menu }
    }
    // a planning timer stands still while the menu is open (against bots; a multiplayer battle does
    // not wait)
    LaunchedEffect(nav.paused, there) {
        val p = nav.paused
        host.game { it.hold = p }
    }
    val start = {
        host.game { g -> g.setUp { it.start() } }
        nav.panel = ""
        nav.paused = false
        nav.screen = "play"
    }
    val cleared = remember { mutableStateOf(host.cleared) }
    // the player's own maps are read once, so they are there to pick for a battle
    remember {
        host.maps?.all()?.forEach(Data::register)
        0
    }
    LaunchedEffect(there) { if (there) host.saveDir?.let { d -> host.game { it.store(d) } } }
    val openEdit = { e: Edit ->
        host.game { it.openEdit(e) }
        nav.panel = ""
        nav.paused = false
        nav.testing = false
        nav.screen = "edit"
    }
    // leaving a battle: to the main menu, or back to the editor if the battle was a try-out of its
    // map
    val leave = { forGood: Boolean ->
        nav.panel = ""
        nav.paused = false
        host.game { it.leaveNet(forGood) }
        if (nav.testing) {
            nav.testing = false
            host.game { it.backToEdit() }
            nav.screen = "edit"
        } else nav.screen = "menu"
    }
    val go = { b: Saved ->
        host.game { it.resume(b.id) }
        nav.panel = ""
        nav.paused = false
        nav.testing = false
        nav.screen = "play"
    }
    val play = { m: Mission ->
        host.game { it.newMission(m) }
        nav.panel = ""
        nav.paused = false
        nav.screen = "play"
    }
    val s = h ?: return
    // text keeps its size whatever the phone's own font-size setting says: these screens are laid
    // out to fit, and bigger text would push their buttons off the bottom
    // and on a tablet or a big window everything grows with the space there is, up to 1.4 times,
    // instead of sitting small in the middle of it
    val names = remember { mutableStateOf<Name?>(null) }
    var space by remember { mutableStateOf(IntSize.Zero) }
    val dp = LocalDensity.current.density
    val grow =
        if (space == IntSize.Zero) 1f
        else minOf(space.width / dp / 860f, space.height / dp / 440f).coerceIn(1f, 1.4f)
    Box(Modifier.fillMaxSize().onSizeChanged { space = it }) {
        CompositionLocalProvider(
            LocalDensity provides Density(dp * grow, 1f),
            LocalFont provides host.font,
            LocalAccent provides Color(0xFF000000 or s.color.toLong()),
            LocalSound provides host::sound,
            LocalNav provides nav,
            LocalName provides names,
        ) {
            // the device is told the graphics level whenever it changes, whoever changed it: the
            // player, or the game because frames were slow
            LaunchedEffect(s.opt.quality) { host.graphics(s.opt.quality) }
            // a multiplayer battle starts when the host says so, and everyone in the room goes to
            // it from the lobby
            val room = s.net
            LaunchedEffect(room?.phase) {
                if (room?.phase == "play" && nav.screen != "play") {
                    nav.panel = ""
                    nav.paused = false
                    nav.testing = false
                    nav.screen = "play"
                }
            }
            // after a battle the host can take everyone back to the room
            LaunchedEffect(room?.phase, room?.looking) {
                if (room?.phase == "lobby" && !room.looking && nav.screen == "play") {
                    nav.paused = false
                    nav.panel = "multi"
                    nav.screen = "menu"
                }
            }
            when (nav.screen) {
                "menu" -> {
                    MainMenu(host, nav, s, go, start, cleared, play, openEdit)
                    // the first time the game is opened it asks for a name tag
                    var named by remember { mutableStateOf(host.playerName != "") }
                    if (!named && nav.panel == "")
                        NamePrompt(host) {
                            host.playerName = it
                            named = true
                        }
                    else UpdateDialog(host)
                }
                "edit" ->
                    Box(Modifier.fillMaxSize()) {
                        board?.invoke()
                        EditorHud(
                            host,
                            s,
                            nav.backs,
                            leave = {
                                host.game { it.closeEdit() }
                                nav.screen = "menu"
                            },
                            test = {
                                host.game { it.tryEdit() }
                                nav.testing = true
                                nav.screen = "play"
                            },
                        )
                    }
                else -> {
                    BattleScreen(
                        host,
                        nav,
                        s,
                        bar,
                        cleared.value,
                        {
                            cleared.value = it
                            host.cleared = it
                        },
                        leave,
                        play,
                        board,
                    )
                    UpdateDialog(host)
                }
            }
            NameTag(names)
        }
    }
}

/**
 * The main menu: the game's name and a button for everything, down the left over the turning board.
 * A panel opens over it; a tap outside the panel closes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MainMenu(
    host: Host,
    nav: Nav,
    s: Hud,
    go: (Saved) -> Unit,
    start: () -> Unit,
    won: MutableState<Int>,
    play: (Mission) -> Unit,
    openEdit: (Edit) -> Unit,
) {
    val battles = s.battles
    val cleared = won.value
    val close = { nav.panel = "" }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    0f to Color(0xF0060A0F),
                    0.36f to Color(0xBD060A0F),
                    0.68f to Color(0x00060A0F),
                )
            )
    ) {
        // on a phone the buttons are a little lower, so that all of them fit
        val low = maxHeight < 400.dp
        // while a page is open it has the screen to itself
        if (nav.panel == "")
            CompositionLocalProvider(LocalTap provides if (low) 44.dp else LocalTap.current) {
                Column(
                    Modifier.fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(start = 22.dp, top = 10.dp, bottom = 10.dp)
                        .width(350.dp)
                        .verticalScroll(rememberScrollState()),
                    Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
                ) {
                    Txt(
                        "Countermand",
                        Type.Game,
                        bold = true,
                        lineHeight = 1.05f,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                    // with a battle under way the first thing offered is to go on with it; the rest
                    // are
                    // one tap further
                    val last = battles.firstOrNull()
                    val missions = Campaign.MISSIONS.size
                    if (battles.isNotEmpty())
                        MenuRow {
                            if (last != null)
                                MenuBtn(
                                    "Continue",
                                    "${last.name}, turn ${last.turn}, with ${last.with}",
                                    main = true,
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                ) {
                                    go(last)
                                }
                            MenuBtn(
                                "Saved",
                                if (battles.size == 1) "1 battle" else "${battles.size} battles",
                                modifier = Modifier.width(98.dp).fillMaxHeight(),
                            ) {
                                nav.panel = "battles"
                            }
                        }
                    // everything else keeps its place whether there is a battle to go on with or
                    // not
                    MenuRow {
                        MenuBtn(
                            "Play against bots",
                            "",
                            main = last == null,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            nav.panel = "bots"
                        }
                        MenuBtn(
                            "Campaign",
                            if (cleared >= missions) "All $missions missions won"
                            else "Mission ${cleared + 1} of $missions",
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        ) {
                            nav.panel = "campaign"
                        }
                    }
                    @Composable
                    fun RowScope.to(name: String, page: String) =
                        MenuBtn(name, "", modifier = Modifier.weight(1f).fillMaxHeight()) {
                            nav.panel = page
                        }
                    MenuRow {
                        to("Multiplayer", "multi")
                        to("How to play", "help")
                    }
                    MenuRow {
                        to("Map editor", "maps")
                        to("Scenario editor", "scenes")
                    }
                    @Composable
                    fun version(modifier: Modifier) =
                        Txt(
                            "Version ${host.version}",
                            Type.Small,
                            Color(0xFF7B8EA0),
                            modifier = modifier,
                        )
                    // a phone has no Quit, and no height to spare for one more line
                    val quit = host.quit
                    MenuRow {
                        to("Settings", "settings")
                        if (quit != null)
                            MenuBtn("Quit", "", modifier = Modifier.weight(1f).fillMaxHeight()) {
                                quit()
                            }
                        else
                            version(
                                Modifier.weight(1f)
                                    .align(Alignment.CenterVertically)
                                    .padding(start = 14.dp)
                            )
                    }
                    if (quit != null) version(Modifier.padding(top = 4.dp))
                }
            }
    }
    when (nav.panel) {
        "bots",
        "here" -> BotsPage(host, s.setup, nav.panel == "here", close, start)
        "campaign" ->
            Sheet(660, close, "Campaign") {
                // a mission opens when the one before it is won; won missions can be played again
                Campaign.MISSIONS.forEachIndexed { i, m ->
                    val open = i <= cleared
                    if (i > 0) Rule()
                    // the one to play next is in view without scrolling to it
                    val here = remember { BringIntoViewRequester() }
                    if (i == cleared && i > 1) LaunchedEffect(Unit) { here.bringIntoView() }
                    Row(
                        Modifier.fillMaxWidth()
                            .bringIntoViewRequester(here)
                            .padding(vertical = 3.dp),
                        Arrangement.spacedBy(12.dp),
                        Alignment.CenterVertically,
                    ) {
                        Txt(
                            "${i + 1}",
                            24f,
                            if (open) LocalAccent.current else Color(0xFF55677A),
                            bold = true,
                            modifier = Modifier.width(24.dp),
                        )
                        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Txt(
                                    m.name,
                                    Type.Head,
                                    if (open) Look.Ink else Look.Dim,
                                    bold = true,
                                    lines = 1,
                                )
                                if (i < cleared) Txt("won", Type.Small, Look.Ok)
                            }
                            Txt(
                                if (open) m.brief else "Win mission $i to open this one.",
                                Type.Small,
                                Look.Dim,
                                lineHeight = 1.3f,
                            )
                        }
                        if (open) {
                            if (i < cleared) QuietBtn("Again", sound = "execute") { play(m) }
                            else
                                TextBtn("Play", main = true, minHeight = 46.dp, sound = "execute") {
                                    play(m)
                                }
                        }
                    }
                }
            }
        "maps",
        "scenes" -> key(nav.panel) { EditorList(host, nav.panel == "scenes", close, openEdit) }
        "multi" -> MultiPanel(host, s.net, s.found, battles, go, close) { nav.panel = "here" }
        "settings" -> SettingsPage(host, s.opt, close, won = won)
        "help" -> HelpPage(close)
        "battles" -> BattlesPage(host, battles, close, go)
    }
}

/**
 * One map to pick: its picture from above, its name, and how many sides it has or the teams it is
 * made for.
 */
@Composable
internal fun MapCard(m: GameMap, on: Boolean, onClick: () -> Unit) {
    val c = LocalAccent.current
    val play = LocalSound.current
    Column(
        Modifier.width(82.dp).clip(Look.small).clickable {
            play("click")
            onClick()
        },
        Arrangement.spacedBy(1.dp),
    ) {
        MapPicture(
            m,
            Modifier.size(82.dp, 50.dp)
                .clip(Look.small)
                .background(Color(0xFF0B1118))
                .border(if (on) 2.dp else 1.dp, if (on) c else Look.Line, Look.small)
                .padding(3.dp),
        )
        Txt(
            m.name,
            Type.Small,
            if (on) Color.White else Color(0xFFDCE6EF),
            bold = on,
            lines = 1,
            lineHeight = 1.2f,
            modifier = Modifier.padding(top = 3.dp),
        )
        Txt(sidesNote(m), Type.Tiny, Look.Dim, lines = 1, lineHeight = 1.15f)
    }
}

/**
 * What to play on: the maps, or the scenarios, as pictures in one row that slides sideways when
 * there are more than fit, and what the scenario is about. The same for a battle here and in a
 * room; whoever may not [pick] sees what was picked. [more] goes beside the choice between the two.
 */
@Composable
internal fun MapTab(
    room: NetHud,
    pick: ((String) -> Unit)?,
    more: @Composable RowScope.() -> Unit = {},
) {
    val m = Data.map(room.map)
    var scenes by remember(pick == null, room.map) { mutableStateOf(m.plot != null) }
    if (pick == null)
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MapPicture(
                m,
                Modifier.size(220.dp, 128.dp)
                    .clip(Look.small)
                    .background(Color(0xFF0B1118))
                    .padding(4.dp),
            )
            Column {
                Txt(m.name, Type.Title, bold = true)
                Txt("${m.w} by ${m.h}, ${sidesNote(m)}", Type.Body, Look.Dim)
                Txt(
                    "The host picks the ${if (m.plot != null) "scenario" else "map"}.",
                    Type.Small,
                    Look.Dim,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    else {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Choice(listOf(false to "Maps", true to "Scenarios"), scenes) { scenes = it }
            Spacer(Modifier.weight(1f))
            more()
        }
        key(scenes) {
            SlideRow {
                for (x in
                    if (scenes) Data.SCENARIOS.values + Data.ownScenarios()
                    else Data.BATTLE_MAPS.values + Data.ownMaps()) MapCard(x, room.map == x.id) {
                    pick(x.id)
                }
            }
        }
    }
    if (m.plot != null && m.plot!!.brief != "" && (pick == null || scenes))
        Txt("${m.name}: ${m.plot!!.brief}", Type.Small + 0.5f, Look.Dim, lineHeight = 1.35f)
}

/**
 * A battle on this device: the map, who plays, and the rules. Against bots, or with [people] taking
 * turns on the device.
 */
@Composable
private fun BotsPage(
    host: Host,
    room: NetHud?,
    people: Boolean,
    close: () -> Unit,
    start: () -> Unit,
) {
    var tab by remember { mutableStateOf(if (people) "Players" else "Map") }
    LaunchedEffect(Unit) {
        val n = host.playerName.ifEmpty { "You" }
        host.game { it.setUp(n, people) }
    }
    val r = room ?: return
    fun set(f: (Session) -> Unit) = host.game { it.setUp(f) }
    val humans = r.slots.count { it.kind == "human" }
    val bots = r.slots.filter { it.kind == "ai" }
    Sheet(
        744,
        close,
        if (people) "Play on this device" else "Play against bots",
        ROOM_TABS,
        tab,
        { tab = it },
        note =
            when {
                r.canStart != "" -> r.canStart
                tab == "Rules" ->
                    "The standard game is 5 seconds, 500 energy, 100 a turn and 100 a station, with no limit on planning. Stations after the third make half."
                tab == "Players" ->
                    if (people) "Everyone plans in turn and hands the device on."
                    else if (r.slots.size > 2) "Bases with the same team number fight together."
                    else ""
                else ->
                    "${r.mapName}, ${if (r.rules == Rules()) "standard rules" else if (r.rules == Data.map(r.map).plot?.rules) "its own rules" else "your rules"}. " +
                        (if (humans > 1) "$humans players here" else "You") +
                        (if (bots.isEmpty()) "."
                        else " against ${if (bots.size == 1) "a bot" else "${bots.size} bots"}.")
            },
        noteColor = if (r.canStart != "") Look.Energy else Look.Dim,
        footer = {
            TextBtn("Start battle", main = true, enabled = r.canStart == "", sound = "execute") {
                start()
            }
        },
    ) {
        when (tab) {
            "Rules" -> RulesTab(r.rules) { x -> set { it.setRules(x) } }
            "Players" -> SideList(r, ::set)
            else -> {
                MapTab(r, { m -> set { it.setMap(m) } }) {
                    if (bots.isNotEmpty()) {
                        Txt("Bots", Type.Small + 0.5f, Look.Dim)
                        Choice(
                            Bot.BONUS.keys.map { it to it.cap() },
                            bots.map { it.level }.distinct().singleOrNull() ?: "",
                        ) { l ->
                            set { it.level(l) }
                        }
                    }
                }
            }
        }
    }
}

/** The pages of setting up a battle, in a room and on this device alike. */
internal val ROOM_TABS = listOf("Map", "Players", "Rules")

internal fun String.cap() = replaceFirstChar { it.uppercase() }

/** One setting with its name over it, for laying settings out two to a row. */
@Composable
private fun RowScope.Over(label: String, content: @Composable () -> Unit) =
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
        Txt(label, Type.Small, Look.Dim, lines = 1, lineHeight = 1.2f)
        content()
    }

/**
 * The settings of a battle that can be changed: how long the action lasts, energy, orbital strikes,
 * time to plan. Two to a row, so that all of them are in view at once on a phone.
 */
@Composable
internal fun RulesTab(rules: Rules, change: ((Rules) -> Unit)?) {
    // whoever may not change them is shown what they are
    fun <T> on(f: (T) -> Rules): ((T) -> Unit)? = change?.let { c -> { x: T -> c(f(x)) } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        Over("Action each turn") {
            Choice(
                listOf(3.0 to "3 s", 5.0 to "5 s", 8.0 to "8 s", 10.0 to "10 s"),
                rules.len,
                height = 42.dp,
                set = on { rules.copy(len = it) },
            )
        }
        Over("Time to plan") {
            Choice(
                listOf(0 to "Unlimited", 30 to "30 s", 60 to "60 s", 90 to "90 s", 120 to "2 min"),
                rules.plan,
                height = 42.dp,
                set = on { rules.copy(plan = it) },
            )
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        Over("Starting energy") {
            Choice(
                listOf(300 to "300", 500 to "500", 750 to "750", 1000 to "1000", 2000 to "2000"),
                rules.start,
                height = 42.dp,
                set = on { rules.copy(start = it) },
            )
        }
        Row(Modifier.weight(1f), Arrangement.spacedBy(14.dp)) {
            Over("Orbital strikes") {
                Choice(
                    listOf(true to "On", false to "Off"),
                    rules.orbital,
                    height = 42.dp,
                    set = on { rules.copy(orbital = it) },
                )
            }
            Over("Siege from turn 26") {
                Choice(
                    listOf(true to "On", false to "Off"),
                    rules.siege,
                    height = 42.dp,
                    set = on { rules.copy(siege = it) },
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        Over("Energy a turn") {
            Choice(
                listOf(50 to "50", 100 to "100", 150 to "150", 200 to "200"),
                rules.base,
                height = 42.dp,
                set = on { rules.copy(base = it) },
            )
        }
        Over("Energy a station") {
            Choice(
                listOf(50 to "50", 100 to "100", 150 to "150", 200 to "200"),
                rules.node,
                height = 42.dp,
                set = on { rules.copy(node = it) },
            )
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
        Over("New pads can be bought") {
            Choice(
                listOf(true to "On", false to "Off"),
                rules.grow,
                height = 42.dp,
                set = on { rules.copy(grow = it) },
            )
        }
        Over("Stations can be destroyed") {
            Choice(
                listOf(true to "On", false to "Off"),
                rules.raze,
                height = 42.dp,
                set = on { rules.copy(raze = it) },
            )
        }
    }
    if (change != null && rules != Rules())
        Row { QuietBtn("Back to the standard game") { change(Rules()) } }
}

/** A newer version is out: what changed, and Update or Later. While it downloads, a bar. */
@Composable
private fun UpdateDialog(host: Host) {
    val up = host.updates ?: return
    val r = up.release ?: return
    val c = LocalAccent.current
    val p = up.progress
    Sheet(
        560,
        onDismiss = if (p == null) ({ up.later() }) else null,
        title = "Version ${r.version} is out",
        note =
            if (p != null) ""
            else if (up.message != "") up.message
            else
                "You have ${host.version}." +
                    if (r.size > 0) " The download is ${"%.1f".format(r.size / 1_048_576f)} MB."
                    else "",
        noteColor = if (p == null && up.message != "") Look.Bad else Look.Dim,
        footer = {
            if (p == null) {
                QuietBtn("Later") { up.later() }
                TextBtn("Update", main = true) { up.install() }
            }
        },
    ) {
        if (r.notes != "") Txt(r.notes, 13.5f, Color(0xFFC3D0DB), lineHeight = 1.35f)
        if (p != null) {
            Txt("Downloading, ${(p * 100).toInt()}%", Type.Body, c, bold = true)
            Box(
                Modifier.fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color(0x80000000))
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0f, 1f)).background(c))
            }
        }
    }
}
