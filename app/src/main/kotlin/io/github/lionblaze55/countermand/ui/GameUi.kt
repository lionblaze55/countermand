/*
 * Everything on screen that is not the board: energy and turn at the top, the build and upgrade buttons on
 * the left, Execute on the right, the lists that open from them, and the pause and result panels.
 * Every button is at least 56dp tall, sits clear of the screen's rounded corners and cutouts, and nothing
 * needs a long press or a second finger.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lionblaze55.countermand.BuildConfig
import io.github.lionblaze55.countermand.MainActivity
import io.github.lionblaze55.countermand.Updater
import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.Item
import kotlin.math.ceil

private val Panel = Color(0xE60E161E)
private val Raised = Color(0xFF1B2733)
private val Pressed = Color(0xFF2B3D50)
private val Line = Color(0xFF30475C)
private val Ink = Color(0xFFE9F1F7)
private val Dim = Color(0xFF93A7B8)
private val Blue = Color(0xFF4DA3FF)
private val Yellow = Color(0xFFFFD91A)
private val Green = Color(0xFF56E39A)
private val Shape = RoundedCornerShape(14.dp)

@Composable private fun Label(text: String, size: Int = 15, color: Color = Ink, bold: Boolean = false, modifier: Modifier = Modifier, center: Boolean = false) =
    BasicText(text, modifier, TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = if (center) TextAlign.Center else TextAlign.Start))

/** A button big enough for a thumb. It darkens while pressed; a disabled one is faded and does nothing. */
@Composable private fun Btn(text: String, modifier: Modifier = Modifier, fill: Color = Raised, ink: Color = Ink, enabled: Boolean = true, height: Dp = 60.dp, size: Int = 17, sub: String = "", onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    Column(modifier.heightIn(min = height).clip(Shape).background(if (!enabled) fill.copy(alpha = 0.35f) else if (down) Pressed else fill).border(1.dp, Line, Shape)
        .clickable(src, null, enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Label(text, size, if (enabled) ink else ink.copy(alpha = 0.5f), bold = true)
        if (sub != "") Label(sub, 12, if (enabled) ink.copy(alpha = 0.75f) else ink.copy(alpha = 0.4f))
    }
}

/** One small choice among several; the chosen one is lit. */
@Composable private fun Chip(text: String, on: Boolean, onClick: () -> Unit) =
    Box(Modifier.heightIn(min = 52.dp).clip(Shape).background(if (on) Blue else Raised).border(1.dp, if (on) Blue else Line, Shape).clickable(onClick = onClick).padding(horizontal = 18.dp), Alignment.Center) {
        Label(text, 15, if (on) Color(0xFF06121E) else Ink, bold = on)
    }

/** The whole overlay. [hud] is read once a frame; it is null until the game view has started. */
@OptIn(ExperimentalLayoutApi::class)
@Composable fun GameUi(act: MainActivity, hud: () -> Hud?) {
    var h by remember { mutableStateOf<Hud?>(null) }
    LaunchedEffect(Unit) { while (true) { withFrameNanos { }; h = hud() } }
    var paused by remember { mutableStateOf(false) }
    var map by remember { mutableStateOf("fords") }
    var level by remember { mutableStateOf("normal") }
    val up = act.updater
    val s = h ?: return
    // keeps clear of rounded corners, camera cutouts and the gesture bar
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp)) {
        // top left: where the battle stands
        Row(Modifier.align(Alignment.TopStart).clip(Shape).background(Panel).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(18.dp), Alignment.CenterVertically) {
            Label("Turn ${s.turn}", 16, bold = true)
            Label("Energy ${s.energy}", 16, Yellow, bold = true)
            Label("+${s.income} a turn", 14, Dim)
            Label(if (s.stations == 1) "1 station" else "${s.stations} stations", 14, Dim)
        }
        // top middle: what is happening right now
        Box(Modifier.align(Alignment.TopCenter)) {
            if (!s.planning && s.result == "") Column(Modifier.clip(Shape).background(Panel).padding(horizontal = 18.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Label("${ceil(s.clock).toInt()}", 22, Yellow, bold = true)
                Box(Modifier.width(160.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Raised)) { Box(Modifier.fillMaxHeight().fillMaxWidth((s.clock / s.length).coerceIn(0f, 1f)).background(Yellow)) }
            } else if (s.hint != "") Box(Modifier.clip(Shape).background(Panel).border(1.dp, Yellow, Shape).padding(horizontal = 18.dp, vertical = 12.dp)) { Label(s.hint, 16, Yellow, bold = true) }
        }
        // top right: the menu, and a way back to the starting view once it has been turned or zoomed
        Row(Modifier.align(Alignment.TopEnd), Arrangement.spacedBy(10.dp)) {
            if (s.viewMoved) Btn("Reset view", height = 52.dp, size = 15) { act.onGame { it.resetView() } }
            Btn("Menu", height = 52.dp, size = 15) { paused = true }
        }

        if (s.planning) {
            // bottom left: what to spend energy on. With a factory selected the first button lists vehicles.
            Row(Modifier.align(Alignment.BottomStart), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
                Btn(if (s.factory) "Vehicles" else "Build", fill = if (s.menuTitle.startsWith("Build")) Pressed else Raised) { act.onGame { it.build() } }
                if (s.canUpgrade) Btn("Upgrade", fill = if (s.menuTitle.startsWith("Upgrade")) Pressed else Raised) { act.onGame { it.upgrades() } }
            }
            // bottom right: take back, and go
            Row(Modifier.align(Alignment.BottomEnd), Arrangement.spacedBy(10.dp), Alignment.Bottom) {
                Btn("Undo", enabled = s.canUndo) { act.onGame { it.undo() } }
                Btn("Execute", Modifier.widthIn(min = 150.dp), fill = Yellow, ink = Color(0xFF1A1400), height = 68.dp, size = 20,
                    sub = if (s.orders == 0) "no new orders" else if (s.orders == 1) "1 order" else "${s.orders} orders") { act.onGame { it.execute() } }
            }
        }
        // bottom middle: what is selected
        if (s.selected != "" && s.menuTitle == "") Row(Modifier.align(Alignment.BottomCenter).widthIn(max = 420.dp).clip(Shape).background(Panel).border(1.dp, if (s.mine) Blue else Color(0xFFFF6257), Shape).padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f, fill = false)) { Label(s.selected + if (s.mine) "" else " (enemy)", 16, bold = true); Label(s.detail, 13, Dim) }
            if (s.hasOrder) Btn("Cancel order", height = 52.dp, size = 14) { act.onGame { it.clearOrder() } }
            Btn("Close", height = 52.dp, size = 14) { act.onGame { it.deselect() } }
        }
        // the list a button opened, down the right-hand side above Execute
        if (s.menuTitle != "") Column(Modifier.align(Alignment.CenterEnd).padding(top = 64.dp, bottom = 80.dp).width(330.dp).clip(Shape).background(Panel).border(1.dp, Line, Shape).padding(10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Label(s.menuTitle, 16, bold = true, modifier = Modifier.padding(start = 6.dp))
                Btn("Close", height = 48.dp, size = 14) { act.onGame { it.closeMenu() } }
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (it in s.menu) MenuLine(it) { id -> act.onGame { g -> g.choose(id) } } }
        }

        // the battle is over
        if (s.result != "") Column(Modifier.align(Alignment.Center).clip(Shape).background(Panel).border(1.dp, Line, Shape).padding(28.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
            Label(s.result, 30, if (s.result == "You won") Green else Ink, bold = true)
            Label("${s.map}, turn ${s.turn}", 14, Dim)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn("Play again", fill = Yellow, ink = Color(0xFF1A1400)) { act.onGame { it.newMatch() } }
                Btn("Change battle") { paused = true }
            }
        }
    }
    // the pause panel: carry on, or set up another battle
    if (paused) Box(Modifier.fillMaxSize().background(Color(0xB3060A0E)).clickable(remember { MutableInteractionSource() }, null) { }, Alignment.Center) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp).widthIn(max = 640.dp).clip(Shape).background(Panel).border(1.dp, Line, Shape).verticalScroll(rememberScrollState()).padding(22.dp), Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Label("Countermand", 24, bold = true)
                Label("version ${BuildConfig.VERSION_NAME}", 13, Dim)
            }
            Label("Map", 14, Dim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in Data.MAPS.values) Chip("${m.name} (${m.starts.size})", map == m.id) { map = m.id }
            }
            Label("Bots", 14, Dim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (l in Bot.BONUS.keys) Chip(l.replaceFirstChar { it.uppercase() }, level == l) { level = l }
            }
            Label("The number after a map is how many bases it has. You take one and a bot takes each of the others, every bot for itself.", 13, Dim)
            Label("Updates", 14, Dim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(if (up.auto) "Looks for updates at start: on" else "Looks for updates at start: off", up.auto) { up.setAutomatic(!up.auto) }
                Btn(if (up.checking) "Looking" else "Check now", height = 52.dp, size = 15, enabled = !up.checking) { up.check(true) }
            }
            if (up.message != "" && up.release == null) Label(up.message, 13, Dim)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.End)) {
                Btn("Back to the battle") { paused = false }
                Btn("Start new battle", fill = Yellow, ink = Color(0xFF1A1400)) { val m = map; val l = level; act.onGame { it.newMatch(m, l) }; paused = false }
            }
        }
    }
    UpdatePanel(up)
}

/** A newer version is out: what changed, and Update or Later. While it downloads, a bar. */
@Composable private fun UpdatePanel(up: Updater) {
    val r = up.release ?: return
    Box(Modifier.fillMaxSize().background(Color(0xB3060A0E)).clickable(remember { MutableInteractionSource() }, null) { }, Alignment.Center) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp).widthIn(max = 560.dp).clip(Shape).background(Panel).border(1.dp, Line, Shape).padding(22.dp), Arrangement.spacedBy(12.dp)) {
            Label("Version ${r.version} is out", 22, bold = true)
            Label("You have ${BuildConfig.VERSION_NAME}." + if (r.size > 0) " The download is ${"%.1f".format(r.size / 1_048_576f)} MB." else "", 13, Dim)
            if (r.notes != "") Box(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState())) { Label(r.notes, 14) }
            val p = up.progress
            if (p != null) {
                Label("Downloading, ${(p * 100).toInt()}%", 14, Yellow, bold = true)
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Raised)) { Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0f, 1f)).background(Yellow)) }
            } else {
                if (up.message != "") Label(up.message, 13, Color(0xFFFF8A80))
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.End)) {
                    Btn("Later") { up.later() }
                    Btn("Update", fill = Yellow, ink = Color(0xFF1A1400)) { up.install() }
                }
            }
        }
    }
}

/** One thing to build or buy: name and what it does on the left, price on the right. */
@Composable private fun MenuLine(it: Item, choose: (String) -> Unit) {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(Shape).background(if (it.on) Color(0xFF16344F) else if (down && it.enabled) Pressed else Raised).border(1.dp, if (it.on) Blue else Line, Shape)
        .clickable(src, null, it.enabled) { choose(it.id) }.padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(it.name, 16, if (it.enabled) Ink else Ink.copy(alpha = 0.45f), bold = true)
            if (it.note != "") Label(it.note, 12, if (it.enabled) Dim else Dim.copy(alpha = 0.7f))
        }
        Label("${it.cost}", 17, if (it.enabled) Yellow else Yellow.copy(alpha = 0.4f), bold = true)
    }
}
