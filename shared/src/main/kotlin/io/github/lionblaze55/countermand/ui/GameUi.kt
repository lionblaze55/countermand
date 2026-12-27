/*
 * Everything on screen that is not the board, laid out like the browser version's HUD: turn and sides top
 * left, energy, clock and menu top right, Build and Upgrade bottom middle, undo and Execute bottom right, the
 * selected unit's card above them, and the list a button opens down the right-hand side.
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.GameScreen
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.Item
import io.github.lionblaze55.countermand.core.net.Release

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
}

/** What the screens show about updates and what they can ask of the updater. */
interface UpdateView {
    val release: Release?; val progress: Float?; val message: String; val checking: Boolean; val auto: Boolean
    fun setAutomatic(on: Boolean); fun check(manual: Boolean); fun later(); fun install()
}

/** The whole overlay. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun GameUi(host: Host, startPaused: Boolean = false) {
    var h by remember { mutableStateOf(host.hud()) }
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; h = host.hud() } }
    var paused by remember { mutableStateOf(startPaused) }
    var map by remember { mutableStateOf("fords") }
    var level by remember { mutableStateOf("normal") }
    val s = h ?: return
    val up = host.updates
    CompositionLocalProvider(LocalFont provides host.font, LocalAccent provides Color(0xFF000000 or s.color.toLong())) {
        val c = LocalAccent.current; val tap = LocalTap.current
        Box(Modifier.fillMaxSize()) {
            // the action's progress along the very top
            if (!s.planning && s.result == "") Box(Modifier.fillMaxWidth((1f - s.clock / s.length).coerceIn(0f, 1f)).height(3.dp).background(c))
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)) {
                // top left: the turn, and who is still in
                Row(Modifier.align(Alignment.TopStart), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    Column(Modifier.height(tap).panel(CircleShape).padding(horizontal = 14.dp), Arrangement.Center) { Txt("Turn ${s.turn}", 16f, bold = true, lineHeight = 1.15f); Txt(s.phase.uppercase(), 12.5f, Look.Dim, spacing = 0.9f, lineHeight = 1.15f) }
                    Row(Modifier.height(tap).panel(CircleShape).padding(horizontal = 13.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                        for (p in s.players) Box(Modifier.size(10.dp).clip(CircleShape).background(Color(0xFF000000 or p.color.toLong()).copy(alpha = if (p.alive) 1f else 0.3f)))
                    }
                }
                // top right: energy, the clock, a way back to the starting view, the menu
                Row(Modifier.align(Alignment.TopEnd), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (s.viewMoved) IconBtn(Icons.NORTH, "Reset view", glyph = 24.dp) { host.game { it.resetView() } }
                    Row(Modifier.height(tap).panel(CircleShape).padding(start = 12.dp, end = 15.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                        Icon(Icons.BOLT, 20.dp, Look.Energy, filled = true); Txt("${s.energy}", 22f, Look.Energy, bold = true, lineHeight = 1f); Txt("+${s.income}", 14f, Look.Ok, lineHeight = 1f)
                    }
                    val run = !s.planning && s.result == ""; val t = if (run) s.clock.coerceAtLeast(0f) else s.length
                    Row(Modifier.height(tap).widthIn(min = 78.dp).panel(CircleShape).padding(horizontal = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
                        Txt("%02d".format(t.toInt()), 22f, if (run) c else Look.Ink, bold = true, lineHeight = 1f)
                        Txt("%02d".format(((t * 100).toInt() % 100)), 13.5f, Look.Dim, bold = true, lineHeight = 1f, modifier = Modifier.padding(start = 2.dp, bottom = 6.dp))
                    }
                    IconBtn(Icons.MENU, "Menu") { paused = true }
                }
                // a line about what to do, under the top row
                if (s.hint != "") Txt(s.hint, 14.5f, center = true, modifier = Modifier.align(Alignment.TopCenter).padding(top = tap + 10.dp).widthIn(max = 420.dp).panel(RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 8.dp))

                // bottom middle: what to spend energy on
                if (s.planning) Row(Modifier.align(Alignment.BottomCenter).panel(RoundedCornerShape(22.dp)).padding(5.dp), Arrangement.spacedBy(4.dp)) {
                    Seg(Icons.BUILD, if (s.factory) "Vehicles" else "Build", s.menuKind == "build" || s.menuKind == "vehicles", true) { host.game { it.build() } }
                    Seg(Icons.UP, "Upgrade", s.menuKind == "upgrades", s.canUpgrade) { host.game { it.upgrades() } }
                }
                // bottom right: take back, and go
                Row(Modifier.align(Alignment.BottomEnd), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                    if (s.planning) IconBtn(Icons.UNDO, "Undo", enabled = s.canUndo, size = 50.dp, glyph = 26.dp) { host.game { it.undo() } }
                    Btn(Modifier.height(54.dp), enabled = s.planning, main = true, shape = CircleShape, pad = PaddingValues(start = if (s.planning) 7.dp else 18.dp, end = 18.dp), onClick = { host.game { it.execute() } }) {
                        if (s.planning) { Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0x3304121E)), Alignment.Center) { Icon(Icons.PLAY, 20.dp, Color(0xFF04121E), filled = true) }; Spacer(Modifier.width(8.dp)) }
                        Txt(if (s.planning) "Execute turn" else s.phase, 16f, if (s.planning) Color(0xFF04121E) else Color(0xFF7F93A6), bold = true)
                    }
                }
                // the selected unit, above the bottom row
                s.sel?.let { u -> if (s.menuKind == "") Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 66.dp).panel().padding(start = 7.dp, top = 7.dp, bottom = 7.dp, end = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Portrait(host, u.kind, 62, 52)
                    Column(Modifier.widthIn(min = 150.dp).padding(end = 6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) { Txt(u.name, 16f, bold = true, lineHeight = 1.15f); if (u.tag != "") Txt(u.tag, 12.5f, Color(0xFF000000 or u.color.toLong()), lineHeight = 1.15f) }
                        Box(Modifier.padding(top = 5.dp, bottom = 4.dp).width(190.dp).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x80000000))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(u.health).clip(RoundedCornerShape(3.dp)).background(Look.Ok))
                            if (u.shield >= 0) Box(Modifier.height(3.dp).fillMaxWidth(u.shield.coerceIn(0f, 1f)).background(Look.Shield))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((k, v) in u.chips) Row(verticalAlignment = Alignment.Bottom) { Txt(k, 10.5f, Look.Dim, spacing = 0.7f, modifier = Modifier.padding(end = 3.dp, bottom = 1.dp)); Txt(v, 13.5f, lineHeight = 1.2f) } }
                    }
                    if (s.hasOrder) IconBtn(Icons.STOP, "Cancel order", size = 46.dp, glyph = 20.dp) { host.game { it.clearOrder() } }
                    IconBtn(Icons.X, "Close", size = 46.dp, glyph = 20.dp) { host.game { it.deselect() } }
                } }
                // the list a button opened, down the right-hand side
                if (s.menuKind != "") Column(Modifier.align(Alignment.TopEnd).padding(top = tap + 10.dp, bottom = 66.dp).width(290.dp).panel().padding(10.dp), Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt(s.menuTitle, 17f, bold = true); IconBtn(Icons.X, "Close", size = 42.dp, glyph = 18.dp) { host.game { it.closeMenu() } } }
                    Column(Modifier.clip(RoundedCornerShape(12.dp)).verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (it in s.menu) Card(host, it, s.menuKind != "upgrades") { id -> host.game { g -> g.choose(id) } } }
                }
                // the battle is over
                if (s.result != "") Column(Modifier.align(Alignment.Center).panel(RoundedCornerShape(22.dp)).padding(horizontal = 26.dp, vertical = 22.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                    Txt(s.result, 30f, if (s.result == "You won") Look.Ok else Look.Ink, bold = true)
                    Txt("${s.map}, turn ${s.turn}", 14f, Look.Dim)
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { TextBtn("Change battle") { paused = true }; TextBtn("Play again", main = true) { host.game { it.newMatch() } } }
                }
            }
            // the menu: carry on, or set up another battle
            if (paused) Dialog(footer = {
                TextBtn("Back to the battle") { paused = false }
                TextBtn("Start new battle", main = true) { val m = map; val l = level; host.game { it.newMatch(m, l) }; paused = false }
            }) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Txt("Countermand", 24f, bold = true); Txt("version ${host.version}", 12.5f, Color(0xFF7B8EA0)) }
                Section("Map")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (m in Data.MAPS.values) Pick(m.name, if (m.starts.size == 2) "2 sides" else "${m.starts.size} sides", map == m.id) { map = m.id } }
                Section("Bots")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (l in Bot.BONUS.keys) Pick(l.replaceFirstChar { it.uppercase() }, "", level == l) { level = l } }
                if (up != null) {
                    Section("Updates")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pick("Look for updates at start", if (up.auto) "On" else "Off", up.auto) { up.setAutomatic(!up.auto) }
                        TextBtn(if (up.checking) "Looking" else "Check now", enabled = !up.checking) { up.check(true) }
                    }
                    if (up.message != "" && up.release == null) Txt(up.message, 13f, Look.Dim)
                }
            }
            // a newer version is out: what changed, and Update or Later. While it downloads, a bar.
            val r = up?.release
            if (up != null && r != null) Dialog(560, footer = { if (up.progress == null) { TextBtn("Later") { up.later() }; TextBtn("Update", main = true) { up.install() } } }) {
                Txt("Version ${r.version} is out", 24f, bold = true)
                Txt("You have ${host.version}." + if (r.size > 0) " The download is ${"%.1f".format(r.size / 1_048_576f)} MB." else "", 13f, Look.Dim)
                if (r.notes != "") Box(Modifier.heightIn(max = 170.dp).verticalScroll(rememberScrollState())) { Txt(r.notes, 14f) }
                val p = up.progress
                if (p != null) {
                    Txt("Downloading, ${(p * 100).toInt()}%", 14f, c, bold = true)
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x80000000))) { Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0f, 1f)).background(c)) }
                } else if (up.message != "") Txt(up.message, 13f, Look.Bad)
            }
        }
    }
}

/** A panel in the middle of a dimmed screen. What doesn't fit scrolls; the buttons in [footer] always stay in reach. Touches outside it do nothing. */
@Composable private fun Dialog(width: Int = 700, footer: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) =
    Box(Modifier.fillMaxSize().background(Color(0xB305080C)).clickable(remember { MutableInteractionSource() }, null) { }.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), Alignment.Center) {
        Column(Modifier.widthIn(max = width.dp).panel(RoundedCornerShape(22.dp)).padding(start = 20.dp, top = 14.dp, end = 20.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp, Alignment.End), content = footer)
        }
    }

/** One of the buttons in the bottom middle: an icon over a word. */
@Composable private fun Seg(icon: String, text: String, on: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = LocalAccent.current; val shape = RoundedCornerShape(17.dp); val ink = if (!enabled) Color(0xFF5F7183) else if (on) Color.White else Look.Ink
    Column(Modifier.scale(if (down && enabled) 0.94f else 1f).size(66.dp, 50.dp).clip(shape).then(if (on) Modifier.background(c.copy(alpha = 0.3f)).border(1.5.dp, c, shape) else Modifier).clickable(src, null, enabled, onClick = onClick), Arrangement.Center, Alignment.CenterHorizontally) {
        Icon(icon, 23.dp, ink); Txt(text, 12f, ink, bold = true, lineHeight = 1.1f)
    }
}

/** One thing to build or buy: its picture, its name and what it does, and its price. */
@Composable private fun Card(host: Host, it: Item, picture: Boolean, choose: (String) -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = LocalAccent.current; val shape = RoundedCornerShape(12.dp)
    val owned = it.on && !it.enabled; val on = it.on && it.enabled
    Row(Modifier.scale(if (down && it.enabled) 0.98f else 1f).alpha(if (!it.enabled && !owned) 0.45f else 1f).fillMaxWidth().heightIn(min = if (picture) 62.dp else 56.dp).clip(shape)
        .background(if (on) c.copy(alpha = 0.22f) else if (owned) Look.Ok.copy(alpha = 0.08f) else Look.Card).border(1.dp, if (on) c else if (owned) Look.Ok.copy(alpha = 0.45f) else Look.CardLine, shape)
        .clickable(src, null, it.enabled) { choose(it.id) }.padding(start = if (picture) 6.dp else 13.dp, top = 6.dp, bottom = 6.dp, end = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        if (picture) Portrait(host, it.id, 60, 50)
        Column(Modifier.weight(1f)) { Txt(it.name, 15f, bold = true, lineHeight = 1.2f); if (it.note != "") Txt(it.note, 13f, Look.Dim) }
        if (owned) Txt("✓", 15.5f, Look.Ok, bold = true) else Txt("${it.cost}", 15.5f, Look.Energy, bold = true, modifier = Modifier.clip(RoundedCornerShape(11.dp)).background(Look.Energy.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 3.dp))
    }
}

/** A choice in the menu: a name with a smaller line under it, lit when chosen. */
@Composable private fun Pick(name: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val c = LocalAccent.current; val shape = RoundedCornerShape(14.dp)
    Column(Modifier.heightIn(min = 50.dp).clip(shape).background(if (on) c.copy(alpha = 0.2f) else Look.Card).border(1.dp, if (on) c else Look.CardLine, shape).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 7.dp), Arrangement.Center) {
        Txt(name, 14.5f, bold = on, lineHeight = 1.2f); if (sub != "") Txt(sub, 12.5f, Look.Dim, lineHeight = 1.2f)
    }
}

/** The small picture of a unit type, on its faint tile. Empty until the game has drawn it. */
@Composable private fun Portrait(host: Host, kind: String, w: Int, h: Int) {
    var img by remember(kind) { mutableStateOf(host.picture(kind)) }
    if (img == null) LaunchedEffect(kind) { while (img == null) { withFrameNanos { }; img = host.picture(kind) } }
    Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(10.dp)).background(Color(0x0DFFFFFF))) { img?.let { Image(it, null, Modifier.fillMaxSize()) } }
}
