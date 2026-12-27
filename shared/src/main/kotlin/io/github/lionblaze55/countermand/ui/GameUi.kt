/*
 * Everything on screen that is not the board, laid out like the browser version's HUD: turn and sides top
 * left, energy, clock and menu top right, Build, Upgrade and Special bottom middle, undo and Execute bottom
 * right, the selected unit's card above them, and the list a button opens down the right-hand side.
 * Every control is at least 46dp and sits clear of the screen's rounded corners and cutouts.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.MapStore
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.NetLast
import io.github.lionblaze55.countermand.core.game.Item
import io.github.lionblaze55.countermand.core.net.Release
import io.github.lionblaze55.countermand.core.sim.Rules

/** What the screens need from the device they run on. */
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
    /** How many campaign missions have been won, counted from the first: the next one is the one to play. Kept between runs. */
    var cleared: Int get() = 0; set(_) {}
    /** The name other players see in a multiplayer battle. Kept between runs. Empty until the player has been asked for it. */
    var playerName: String get() = "Player"; set(_) {}
    /** Where there is a real keyboard and no system one that pops up (Linux): give this a function and it is handed every character typed,
     *  with '\b' for Backspace and '\n' for Enter, until it is given null. Null where the system brings up its own keyboard for a text box (Android). */
    val typing: ((((Char) -> Unit)?) -> Unit)? get() = null
    /** A folder of the game's own to keep small things in between runs; null where there is none. */
    val saveDir: java.io.File? get() = null
    /** Where the player's own maps are kept; null where they cannot be kept. */
    val maps: MapStore? get() = null
    /** Closes the game, where a game can close itself (a phone's own Back and Home do that there). */
    val quit: (() -> Unit)? get() = null
}

/** Which screen is showing. The platform keeps one, so its Back button or Esc key can ask it to go back. */
class Nav(start: String = "menu") {
    /** "menu" (the main menu), "play" (a battle) or "edit" (the map editor). */
    var screen by mutableStateOf(start)
    /** A panel open over the main menu: "", "bots", "settings" or "help". */
    var panel by mutableStateOf("")
    /** The pause panel, over a battle. */
    var paused by mutableStateOf(false)
    /** The battle on screen is a try-out of the map in the editor: leaving it goes back there. */
    var testing by mutableStateOf(false)
    /** How often Back was pressed in the map editor, which asks before it throws changes away. */
    var backs by mutableStateOf(0)
    /** Closes whatever is open. False if nothing was. */
    fun back(): Boolean = when { panel != "" -> { panel = ""; true }; paused -> { paused = false; true }; else -> false }
}

/** Three volumes from 0 to 1. Effects and music are both scaled by master. Call [changed] after setting one. */
interface Volumes { var master: Float; var music: Float; var effects: Float; fun changed() }

/** What the screens show about updates and what they can ask of the updater. */
interface UpdateView {
    val release: Release?; val progress: Float?; val message: String; val checking: Boolean; val auto: Boolean
    fun setAutomatic(on: Boolean); fun check(manual: Boolean); fun later(); fun install()
}

/** The whole overlay: the main menu, or a battle's buttons and panels. [board] goes behind a battle's buttons, where there is a mouse. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun GameUi(host: Host, nav: Nav = remember { Nav() }, board: (@Composable () -> Unit)? = null) {
    var h by remember { mutableStateOf(host.hud()) }
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; h = host.hud() } }
    var paused by nav::paused
    val map = remember { mutableStateOf("fords") }; val level = remember { mutableStateOf("normal") }; val rules = remember { mutableStateOf(Rules()) }
    var tab by remember { mutableStateOf("Settings") }; var sure by remember { mutableStateOf(false) }
    // behind the main menu the board turns slowly with everything in view; in a battle it is the player's
    LaunchedEffect(nav.screen) { val menu = nav.screen == "menu"; host.game { it.attract = menu } }
    // a planning timer stands still while the menu is open (against bots; a multiplayer battle does not wait)
    LaunchedEffect(nav.paused) { val p = nav.paused; host.game { it.hold = p } }
    val start = { val m = map.value; val l = level.value; val r = rules.value; host.game { it.newMatch(m, l, r) }; nav.panel = ""; nav.paused = false; nav.screen = "play" }
    val cleared = remember { mutableStateOf(host.cleared) }
    // the player's own maps are read once, so they are there to pick for a battle
    remember { host.maps?.all()?.forEach(Data::register); host.saveDir?.let { d -> host.game { it.netStore(java.io.File(d, "last-room.json")) } }; 0 }
    val openEdit = { e: MapEdit -> host.game { it.editMap(e) }; nav.panel = ""; nav.paused = false; nav.testing = false; nav.screen = "edit" }
    // leaving a battle: to the main menu, or back to the editor if the battle was a try-out of its map
    val leave = { nav.paused = false; host.game { it.leaveNet() }; if (nav.testing) { nav.testing = false; host.game { it.backToEdit() }; nav.screen = "edit" } else nav.screen = "menu" }
    val play = { m: Mission -> host.game { it.newMission(m) }; nav.panel = ""; nav.paused = false; nav.screen = "play" }
    val s = h ?: return
    val up = host.updates
    CompositionLocalProvider(LocalFont provides host.font, LocalAccent provides Color(0xFF000000 or s.color.toLong()), LocalSound provides host::sound) {
        val c = LocalAccent.current; val tap = LocalTap.current
        // a multiplayer battle starts when the host says so, and everyone in the room goes to it from the lobby
        val room = s.net
        LaunchedEffect(room?.phase) { if (room?.phase == "play" && nav.screen != "play") { nav.panel = ""; nav.paused = false; nav.testing = false; nav.screen = "play" } }
        if (nav.screen == "menu") { MainMenu(host, nav, s.net, s.found, s.last, map, level, rules, start, cleared.value, play, openEdit)
            // the first time the game is opened it asks for a name tag
            var named by remember { mutableStateOf(host.playerName != "") }
            if (!named && nav.panel == "") NamePrompt(host) { host.playerName = it; named = true } else UpdateDialog(host)
            return@CompositionLocalProvider }
        if (nav.screen == "edit") { Box(Modifier.fillMaxSize()) { board?.invoke(); EditorHud(host, s, nav.backs, leave = { host.game { it.closeEdit() }; nav.screen = "menu" },
            test = { val l = level.value; val r = rules.value; host.game { it.newMatch("u_edit", l, r) }; nav.testing = true; nav.screen = "play" }) }; return@CompositionLocalProvider }
        // a mission won opens the next one
        val won = s.result == "You won"; val at = if (s.mission != "") Campaign.MISSIONS.indexOfFirst { it.name == s.mission } else -1
        LaunchedEffect(won, at) { if (won && at >= 0 && at + 1 > cleared.value) { cleared.value = at + 1; host.cleared = at + 1 } }
        Box(Modifier.fillMaxSize()) {
            // where there is a mouse, the board sits behind everything and takes the clicks no button wanted
            board?.invoke()
            // the action's progress along the very top
            if (!s.planning && s.result == "") Box(Modifier.fillMaxWidth((1f - s.clock / s.length).coerceIn(0f, 1f)).height(3.dp).background(c))
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)) {
                // top left: the turn, and who is still in
                Row(Modifier.align(Alignment.TopStart).height(tap).panel().padding(horizontal = 13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Column(verticalArrangement = Arrangement.Center) { Txt("Turn ${s.turn}", 16f, bold = true, lineHeight = 1.15f); Txt(s.phase.uppercase(), 11.5f, Look.Dim, spacing = 1f, lineHeight = 1.15f) }
                    Box(Modifier.width(1.dp).height(22.dp).background(Look.Line))
                    // the sides: with two, by name; with more, a square each and how many are left
                    Row(horizontalArrangement = Arrangement.spacedBy(if (s.players.size <= 2) 10.dp else 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (p in s.players) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF000000 or p.color.toLong()).copy(alpha = if (p.alive) 1f else 0.3f)))
                            if (s.players.size <= 2) Txt(p.name, 13.5f, if (p.alive) Look.Ink else Look.Dim, lines = 1)
                        }
                        if (s.players.size > 2) Txt("${s.players.count { it.alive }} of ${s.players.size} left", 13f, Look.Dim, modifier = Modifier.padding(start = 4.dp))
                    }
                }
                // top right: energy, the clock, a way back to the starting view, the menu
                Row(Modifier.align(Alignment.TopEnd), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (s.viewMoved) IconBtn(Icons.NORTH, "Reset view") { host.game { it.resetView() } }
                    val run = !s.planning && s.result == ""; val timed = !run && s.planLeft >= 0   // while planning against a timer, the clock counts that down instead
                    val t = if (run) s.clock.coerceAtLeast(0f) else if (timed) s.planLeft.toFloat() else s.length
                    Row(Modifier.height(tap).panel().padding(horizontal = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        Icon(Icons.BOLT, 18.dp, Look.Energy, filled = true); Txt("${s.energy}", 21f, Look.Energy, bold = true, lineHeight = 1f); Txt("+${s.income}", 13.5f, Look.Ok, lineHeight = 1f)
                        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(22.dp).background(Look.Line))
                        Row(Modifier.widthIn(min = 48.dp), Arrangement.Center, Alignment.CenterVertically) {
                            // planning against a timer reads as minutes and seconds; the action, which is over in seconds, shows hundredths as well
                            if (timed) { val left = kotlin.math.ceil(t).toInt(); Txt("%d:%02d".format(left / 60, left % 60), 21f, if (s.planLeft <= 10) Look.Bad else Look.Energy, bold = true, lineHeight = 1f) }
                            else { Txt("%02d".format(t.toInt()), 21f, if (run) c else Look.Ink, bold = true, lineHeight = 1f)
                                Txt("%02d".format(((t * 100).toInt() % 100)), 13f, Look.Dim, bold = true, lineHeight = 1f, modifier = Modifier.padding(start = 2.dp, bottom = 6.dp)) }
                        }
                    }
                    IconBtn(Icons.MENU, "Menu") { paused = true }
                }
                // a line about what to do, under the top row
                // a guided mission says what to do next, unless something more pressing is being said
                // it sits down the left side, clear of the middle of the board where the tapping happens
                if (s.guide != "" && s.hint == "") Column(Modifier.align(Alignment.TopStart).padding(top = tap + 10.dp).width(292.dp).panel(Look.shape).padding(horizontal = 14.dp, vertical = 10.dp), Arrangement.spacedBy(3.dp)) {
                    Txt("Step ${s.guideAt}", 12f, c, bold = true); Txt(s.guide, 14f, lineHeight = 1.3f) }
                if (s.hint != "") Txt(s.hint, 14.5f, center = true, modifier = Modifier.align(Alignment.TopCenter).padding(top = tap + 10.dp).widthIn(max = 420.dp).panel(Look.shape).padding(horizontal = 18.dp, vertical = 8.dp))

                // bottom middle: what to spend energy on
                if (s.planning) Row(Modifier.align(Alignment.BottomCenter).height(50.dp).panel()) {
                    Seg(Icons.BUILD, if (s.factory) "Vehicles" else "Build", s.menuKind == "build" || s.menuKind == "vehicles", true) { host.game { it.build() } }
                    Seg(Icons.UP, "Upgrade", s.menuKind == "upgrades", s.canUpgrade) { host.game { it.upgrades() } }
                    Seg(Icons.SPECIAL, "Special", s.specialOn, s.canSpecial, sound = null) { host.game { it.special() } }
                }
                // bottom right: take back, and go
                Row(Modifier.align(Alignment.BottomEnd), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (s.planning) IconBtn(Icons.UNDO, "Undo", enabled = s.canUndo, size = 50.dp, glyph = 24.dp) { host.game { it.undo() } }
                    Btn(Modifier.height(50.dp), enabled = s.planning, main = true, pad = PaddingValues(start = if (s.planning) 14.dp else 18.dp, end = 18.dp), sound = null, onClick = { host.game { it.execute() } }) {
                        if (s.planning) { Icon(Icons.PLAY, 18.dp, Color(0xFF04121E), filled = true); Spacer(Modifier.width(9.dp)) }
                        Txt(if (s.planning) "Execute turn" else s.phase, 16f, if (s.planning) Color(0xFF04121E) else Color(0xFF7F93A6), bold = true)
                    }
                }
                // the selected unit, above the bottom row
                s.sel?.let { u -> if (s.menuKind == "") Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 66.dp).panel().padding(start = 7.dp, top = 7.dp, bottom = 7.dp, end = 8.dp), Arrangement.spacedBy(7.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Portrait(host, u.kind, 62, 52)
                    Column(Modifier.widthIn(min = 150.dp).padding(end = 6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) { Txt(u.name, 16f, bold = true, lineHeight = 1.15f); if (u.tag != "") Txt(u.tag, 12.5f, Color(0xFF000000 or u.color.toLong()), lineHeight = 1.15f)
                            if (s.picked > 1) Txt("and ${s.picked - 1} more", 12.5f, c, lineHeight = 1.15f) }
                        Box(Modifier.padding(top = 5.dp, bottom = 4.dp).width(190.dp).height(6.dp).clip(RoundedCornerShape(1.dp)).background(Color(0x80000000))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(u.health).clip(RoundedCornerShape(1.dp)).background(Look.Ok))
                            if (u.shield >= 0) Box(Modifier.height(3.dp).fillMaxWidth(u.shield.coerceIn(0f, 1f)).background(Look.Shield))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((k, v) in u.chips) Row(verticalAlignment = Alignment.Bottom) { Txt(k, 10.5f, Look.Dim, spacing = 0.7f, modifier = Modifier.padding(end = 3.dp, bottom = 1.dp)); Txt(v, 13.5f, lineHeight = 1.2f) } }
                    }
                    if (s.hasOrder) IconBtn(Icons.STOP, "Cancel order", size = 46.dp, glyph = 20.dp) { host.game { it.clearOrder() } }
                    IconBtn(Icons.X, "Close", size = 46.dp, glyph = 20.dp) { host.game { it.deselect() } }
                }
                    // for your own vehicles: pick all of the kind, add stops to the path, or save what is picked as a group
                    if (s.picked > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (s.ofKind > 1) TextBtn("All ${s.ofKind}", on = s.picked == s.ofKind && s.picked > 1, size = 13.5f, minHeight = 40.dp, sound = null) { host.game { it.selectKind() } }
                        TextBtn(if (s.stops > 1) "Stops: ${s.stops}" else "Stops", on = s.adding, size = 13.5f, minHeight = 40.dp, sound = null) { host.game { it.addStop() } }
                        Txt("Save as group", 12.5f, Look.Dim, modifier = Modifier.padding(start = 6.dp))
                        for (i in 0 until 3) TextBtn("${i + 1}", size = 13.5f, minHeight = 40.dp, sound = null) { host.game { it.saveGroup(i) } }
                    }
                } }
                // bottom left: every fighting vehicle at once, and the groups that have been saved
                if (s.planning && s.result == "" && s.menuKind == "") Row(Modifier.align(Alignment.BottomStart), Arrangement.spacedBy(6.dp)) {
                    TextBtn("Army", minHeight = tap, sound = null) { host.game { it.selectArmy() } }
                    s.groups.forEachIndexed { i, n -> if (n > 0) Btn(minHeight = tap, pad = PaddingValues(horizontal = 14.dp), sound = null, onClick = { host.game { it.pickGroup(i) } }) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Txt("${i + 1}", 15f, bold = true); Txt("$n", 12f, Look.Dim) } } }
                }
                // the list a button opened, down the right-hand side
                if (s.menuKind != "") Column(Modifier.align(Alignment.TopEnd).padding(top = tap + 10.dp, bottom = 66.dp).width(290.dp).panel().padding(10.dp), Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt(s.menuTitle, 17f, bold = true); IconBtn(Icons.X, "Close", size = 42.dp, glyph = 18.dp) { host.game { it.closeMenu() } } }
                    Column(Modifier.clip(Look.shape).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (it in s.menu) Card(host, it, s.menuKind != "upgrades") { id -> host.game { g -> g.choose(id) } } }
                }
                // the battle is over
                if (s.result != "") Column(Modifier.align(Alignment.Center).panel(Look.shape).padding(horizontal = 26.dp, vertical = 22.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Txt(s.result, 30f, if (s.result == "You won") Look.Ok else Look.Ink, bold = true)
                    Txt(if (s.mission != "") "${s.mission}, turn ${s.turn}" else "${s.map}, turn ${s.turn}", 14f, Look.Dim)
                    // how each side did
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row { Txt("", 12f, modifier = Modifier.width(118.dp)); for (hd in listOf("Built", "Destroyed", "Lost", "Damage")) Txt(hd.uppercase(), 10.5f, Look.Dim, spacing = 0.7f, modifier = Modifier.width(74.dp)) }
                        for (p in s.stats) Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.width(118.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) { Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF000000 or p.color.toLong()))); Txt(p.name, 14f, lines = 1) }
                            for (v in listOf(p.built, p.kills, p.lost, p.damage)) Txt("$v", 14.5f, bold = true, modifier = Modifier.width(74.dp))
                        }
                    }
                    val next = if (won && at >= 0) Campaign.MISSIONS.getOrNull(at + 1) else null
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { TextBtn(if (nav.testing) "Back to the editor" else "Main menu") { leave() }
                        TextBtn("Play again", main = next == null, sound = "execute") { host.game { g -> g.mission?.let { g.newMission(it) } ?: g.newMatch() } }
                        if (next != null) TextBtn("Next: ${next.name}", main = true, sound = "execute") { play(next) } }
                }
            }
            // the menu: carry on, or set up another battle
            if (paused) Dialog(footer = {
                TextBtn(if (nav.testing) "Back to the editor" else "Main menu") { leave() }
                // giving up takes two taps, so it cannot happen by accident
                if (s.result == "" && s.phase == "Planning") TextBtn(if (sure) "Tap again to resign" else "Resign", sound = if (sure) "lost" else "click") { if (sure) { sure = false; paused = false; host.game { it.resign() } } else sure = true }
                TextBtn("Back to the battle", main = tab == "Settings") { sure = false; paused = false }
                if (tab != "Settings") TextBtn("Start new battle", main = true, sound = "execute") { start() }
            }) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Txt("Paused", 22f, bold = true, modifier = Modifier.padding(end = 10.dp))
                    for (t in listOf("Settings", "New battle", "Rules")) TextBtn(t, on = tab == t, minHeight = 44.dp) { tab = t }
                }
                when (tab) { "New battle" -> BattleTab(map, level); "Rules" -> RulesTab(rules); else -> SettingsTab(host) }
            }
            if (room != null && room.phase == "closed" && s.result == "") Dialog(460, footer = { TextBtn("Main menu", main = true) { leave() } }) { Txt("The battle has ended", 20f, bold = true); Txt(room.note.ifEmpty { "The connection to the other players was lost." }, 14.5f, Look.Dim) }
            UpdateDialog(host)
        }
    }
}

/** The main menu: the game's name and a button for everything, down the left over the turning board. */
@Composable private fun MainMenu(host: Host, nav: Nav, room: NetHud?, found: List<Pair<String, String>>, last: NetLast?, map: MutableState<String>, level: MutableState<String>, rules: MutableState<Rules>, start: () -> Unit, cleared: Int, play: (Mission) -> Unit, openEdit: (MapEdit) -> Unit) {
    var tab by remember { mutableStateOf("Battle") }
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF0060A0F), 0.36f to Color(0xBD060A0F), 0.68f to Color(0x00060A0F)))) {
        Column(Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = 22.dp, top = 14.dp, bottom = 12.dp).width(340.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            Txt("Countermand", 40f, bold = true, lineHeight = 1.05f, modifier = Modifier.padding(bottom = 6.dp))
            MenuBtn("Play against bots", "", main = true, modifier = Modifier.fillMaxWidth()) { nav.panel = "bots" }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { MenuBtn("Campaign", if (cleared >= Campaign.MISSIONS.size) "all ${Campaign.MISSIONS.size} missions won" else "mission ${cleared + 1} of ${Campaign.MISSIONS.size}", modifier = Modifier.weight(1f)) { nav.panel = "campaign" }; MenuBtn("Multiplayer", "", modifier = Modifier.weight(1f)) { nav.panel = "multi" } }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { MenuBtn("Map editor", "", modifier = Modifier.weight(1f)) { nav.panel = "editor" }; MenuBtn("How to play", "", modifier = Modifier.weight(1f)) { nav.panel = "help" } }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { MenuBtn("Settings", "", modifier = Modifier.weight(1f)) { nav.panel = "settings" }; host.quit?.let { q -> MenuBtn("Quit", "", modifier = Modifier.weight(1f)) { q() } } }
            Txt("version ${host.version}", 12.5f, Color(0xFF7B8EA0), modifier = Modifier.padding(top = 4.dp))
        }
    }
    when (nav.panel) {
        "bots" -> Dialog(footer = { TextBtn("Back") { nav.panel = "" }; TextBtn("Start battle", main = true, sound = "execute") { start() } }, header = {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Txt("Play against bots", 22f, bold = true, modifier = Modifier.padding(end = 10.dp)); for (t in listOf("Battle", "Rules")) TextBtn(t, on = tab == t, minHeight = 44.dp) { tab = t } } }) {
            if (tab == "Rules") RulesTab(rules) else BattleTab(map, level)
        }
        "campaign" -> Dialog(660, footer = { TextBtn("Back") { nav.panel = "" }; Campaign.MISSIONS.getOrNull(cleared)?.let { m -> TextBtn(if (cleared == 0) "Start: ${m.name}" else "Continue: ${m.name}", main = true, sound = "execute") { play(m) } } }) {
            Txt("Campaign", 22f, bold = true)
            // a mission opens when the one before it is won; won missions can be played again
            Campaign.MISSIONS.forEachIndexed { i, m -> val open = i <= cleared
                Row(Modifier.fillMaxWidth().clip(Look.small).background(Look.Button).padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Txt("${i + 1}", 22f, if (open) LocalAccent.current else Look.Dim, bold = true, modifier = Modifier.width(24.dp))
                    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                        Txt(m.name + if (i < cleared) "  (won)" else "", 16f, if (open) Look.Ink else Look.Dim, bold = true, lines = 1)
                        Txt(if (open) m.brief else "Win mission $i to open this one.", 13f, Look.Dim, lineHeight = 1.3f) }
                    if (open) TextBtn(if (i < cleared) "Again" else "Play", main = i == cleared, minHeight = 44.dp, sound = "execute") { play(m) }
                } }
        }
        "editor" -> EditorList(host, { nav.panel = "" }, openEdit)
        "multi" -> MultiPanel(host, room, found, last, rules) { nav.panel = "" }
        "settings" -> Dialog(560, footer = { TextBtn("Done", main = true) { nav.panel = "" } }) { Txt("Settings", 22f, bold = true); SettingsTab(host) }
        "help" -> Dialog(620, footer = { TextBtn("Done", main = true) { nav.panel = "" } }) {
            Txt("How to play", 22f, bold = true)
            for ((head, body) in listOf(
                "The turn" to "Everyone plans at the same time. When you press Execute turn, every side's orders play out together for a few seconds and nobody can change anything. Then you plan again. Destroy every other headquarters to win.",
                "Energy" to "Your headquarters makes energy every turn and each power station you hold adds more. Keep a vehicle next to a station for two seconds of action to take it.",
                "Building" to "Tap Build, pick a structure, then tap one of the marked pads around your headquarters or a station you hold. Tap a factory to order a vehicle; it builds one a turn.",
                "Orders" to "Tap a unit, then a tile to send it there or an enemy to attack it. Or drag from the unit. A unit keeps its order from turn to turn.",
                "Upgrades and specials" to "Select a unit and tap Upgrade to improve that one unit. Special switches on its ability for the turn; a drone's is an orbital strike, which you aim at a tile.",
                "The view" to "Drag the ground to move, pinch to zoom, twist with two fingers to turn. With a mouse: the wheel zooms and the right button turns. The compass button puts the view back.",
            )) { Section(head); Txt(body, 14f, Color(0xFFCBD7E1)) }
        }
    }
}

/** A button of the main menu: its name and, for one that can't be used yet, why under it. */
@Composable private fun MenuBtn(name: String, note: String, modifier: Modifier = Modifier, enabled: Boolean = true, main: Boolean = false, onClick: () -> Unit) =
    Btn(modifier, enabled, main, minHeight = if (main) 50.dp else 46.dp, pad = PaddingValues(horizontal = 14.dp, vertical = 4.dp), onClick = onClick) {
        Column { Txt(name, if (main) 17f else 15f, if (!enabled) Color(0xFF6C7F91) else if (main) Color(0xFF04121E) else Look.Ink, bold = true, lines = 1, lineHeight = 1.15f); if (note != "") Txt(note, 11.5f, Color(0xFF55677A), lines = 1, lineHeight = 1.15f) }
        Spacer(Modifier.weight(1f))
    }

/** Which map, and how good the bots are. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun BattleTab(map: MutableState<String>, level: MutableState<String>) {
    Section("Map")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (m in Data.BATTLE_MAPS.values + Data.ownMaps()) Pick(m.name, if (m.starts.size == 2) "2 sides" else "${m.starts.size} sides", map.value == m.id) { map.value = m.id } }
    Section("Bots")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (l in Bot.BONUS.keys) Pick(l.replaceFirstChar { it.uppercase() }, "", level.value == l) { level.value = l } }
    Txt("You take one base and a bot takes each of the others, every bot for itself.", 13f, Look.Dim)
}

/** The settings of a battle that can be changed: how long the action lasts, energy, orbital strikes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun RulesTab(state: MutableState<Rules>) {
    var rules by state
    @Composable fun <T> choice(label: String, options: List<Pair<T, String>>, now: T, set: (T) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
        Txt(label, 14.5f, modifier = Modifier.width(150.dp)); FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((v, name) in options) TextBtn(name, on = v == now, minHeight = 44.dp) { set(v) } }
    }
    Txt("These apply to the next battle you start. The standard game is 5 seconds, 500 energy, 100 a turn and 100 a station, with no limit on planning.", 13f, Look.Dim)
    choice("Action each turn", listOf(3.0 to "3 s", 5.0 to "5 s", 8.0 to "8 s", 10.0 to "10 s"), rules.len) { rules = rules.copy(len = it) }
    choice("Starting energy", listOf(300 to "300", 500 to "500", 750 to "750", 1000 to "1000", 2000 to "2000"), rules.start) { rules = rules.copy(start = it) }
    choice("Energy a turn", listOf(50 to "50", 100 to "100", 150 to "150", 200 to "200"), rules.base) { rules = rules.copy(base = it) }
    choice("Energy a station", listOf(50 to "50", 100 to "100", 150 to "150", 200 to "200"), rules.node) { rules = rules.copy(node = it) }
    choice("Orbital strikes", listOf(true to "Allowed", false to "Off"), rules.orbital) { rules = rules.copy(orbital = it) }
    choice("Time to plan", listOf(0 to "Unlimited", 30 to "30 s", 60 to "60 s", 90 to "90 s", 120 to "2 min"), rules.plan) { rules = rules.copy(plan = it) }
    if (rules != Rules()) TextBtn("Back to the standard game", minHeight = 44.dp) { rules = Rules() }
}

/** Volumes and updates. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun SettingsTab(host: Host) {
    host.volumes?.let { v ->
        Section("Sound")
        for ((name, get, set) in listOf(Triple("Master", { v.master }, { x: Float -> v.master = x }), Triple("Music", { v.music }, { x: Float -> v.music = x }), Triple("Effects", { v.effects }, { x: Float -> v.effects = x })))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(name, 14.5f, modifier = Modifier.width(74.dp)); Slider(get(), Modifier.weight(1f), onDone = { if (name != "Music") host.sound("select") }) { set(it); v.changed() }
                Txt("${(get() * 100).toInt()}", 14f, Look.Dim, modifier = Modifier.width(40.dp).padding(start = 10.dp))
            }
    }
    host.updates?.let { up ->
        Section("Updates")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Pick("Look for updates at start", if (up.auto) "On" else "Off", up.auto) { up.setAutomatic(!up.auto) }
            TextBtn(if (up.checking) "Looking" else "Check now", enabled = !up.checking) { up.check(true) }
        }
        if (up.message != "" && up.release == null) Txt(up.message, 13f, Look.Dim)
    }
}

/** A newer version is out: what changed, and Update or Later. While it downloads, a bar. */
@Composable private fun UpdateDialog(host: Host) {
    val up = host.updates ?: return; val r = up.release ?: return; val c = LocalAccent.current
    Dialog(560, footer = { if (up.progress == null) { TextBtn("Later") { up.later() }; TextBtn("Update", main = true) { up.install() } } }) {
        Txt("Version ${r.version} is out", 24f, bold = true)
        Txt("You have ${host.version}." + if (r.size > 0) " The download is ${"%.1f".format(r.size / 1_048_576f)} MB." else "", 13f, Look.Dim)
        if (r.notes != "") Box(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState())) { Txt(r.notes, 14f) }
        val p = up.progress
        if (p != null) {
            Txt("Downloading, ${(p * 100).toInt()}%", 14f, c, bold = true)
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(1.dp)).background(Color(0x80000000))) { Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0f, 1f)).background(c)) }
        } else if (up.message != "") Txt(up.message, 13f, Look.Bad)
    }
}

/** A panel in the middle of a dimmed screen. What doesn't fit scrolls; the buttons in [footer] always stay in reach. Touches outside it do nothing. */
/** A panel in the middle of the screen. [header] stays put at the top and [footer] at the bottom; what is between them scrolls if the screen is too short for it. */
@Composable internal fun Dialog(width: Int = 700, footer: @Composable RowScope.() -> Unit, header: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().background(Color(0xB305080C)).clickable(remember { MutableInteractionSource() }, null) { }.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = width.dp).panel(Look.shape).padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
            if (header != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = header)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp, Alignment.End), content = footer)
        }
    }

/** One of the buttons in the bottom middle: an icon over a word, with a line of the player's colour under it when it is on. */
@Composable private fun Seg(icon: String, text: String, on: Boolean, enabled: Boolean, sound: String? = "click", onClick: () -> Unit) {
    val play = LocalSound.current; val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = LocalAccent.current; val ink = if (!enabled) Color(0xFF55677A) else if (on) Color.White else Look.Ink
    Box(Modifier.width(68.dp).fillMaxHeight().background(if (on) c.copy(alpha = 0.2f) else if (down && enabled) Look.ButtonDown else Color.Transparent).clickable(src, null, enabled) { if (sound != null) play(sound); onClick() }) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) { Icon(icon, 22.dp, ink); Txt(text, 11.5f, ink, bold = true, lineHeight = 1.1f) }
        if (on) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(c))
    }
}

/** One thing to build or buy: its picture, its name and what it does, and its price. */
@Composable private fun Card(host: Host, it: Item, picture: Boolean, choose: (String) -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = LocalAccent.current
    val owned = it.on && !it.enabled; val on = it.on && it.enabled
    Row(Modifier.scale(if (down && it.enabled) 0.98f else 1f).alpha(if (!it.enabled && !owned) 0.45f else 1f).fillMaxWidth().heightIn(min = if (picture) 62.dp else 56.dp).clip(Look.shape)
        .background(if (on) c.copy(alpha = 0.22f) else if (owned) Look.Ok.copy(alpha = 0.08f) else Look.Card).border(1.dp, if (on) c else if (owned) Look.Ok.copy(alpha = 0.45f) else Look.CardLine, Look.shape)
        .clickable(src, null, it.enabled) { choose(it.id) }.padding(start = if (picture) 6.dp else 13.dp, top = 6.dp, bottom = 6.dp, end = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (picture) Portrait(host, it.id, 60, 50)
        Column(Modifier.weight(1f)) { Txt(it.name, 15f, bold = true, lineHeight = 1.2f); if (it.note != "") Txt(it.note, 13f, Look.Dim) }
        if (owned) Txt("✓", 15.5f, Look.Ok, bold = true) else Txt("${it.cost}", 16f, Look.Energy, bold = true)
    }
}

/** A choice in the menu: a name with a quieter note beside it, lit when chosen. */
@Composable internal fun Pick(name: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val c = LocalAccent.current; val play = LocalSound.current
    Row(Modifier.heightIn(min = 44.dp).clip(Look.shape).background(if (on) c.copy(alpha = 0.2f) else Look.Card).border(1.dp, if (on) c else Look.CardLine, Look.shape).clickable { play("click"); onClick() }.padding(horizontal = 13.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Txt(name, 14.5f, bold = on, lineHeight = 1.2f); if (sub != "") Txt(sub, 12.5f, Look.Dim, lineHeight = 1.2f)
    }
}

/** The small picture of a unit type, on its faint tile. Empty until the game has drawn it. */
@Composable private fun Portrait(host: Host, kind: String, w: Int, h: Int) {
    var img by remember(kind) { mutableStateOf(host.picture(kind)) }
    if (img == null) LaunchedEffect(kind) { while (img == null) { withFrameNanos { }; img = host.picture(kind) } }
    Box(Modifier.size(w.dp, h.dp).clip(Look.small).background(Color(0x0DFFFFFF))) { img?.let { Image(it, null, Modifier.fillMaxSize()) } }
}
