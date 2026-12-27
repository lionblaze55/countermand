package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.MapEdit

/** Rows of keys for [Keys]: '<' takes the last character back. */
object KeyRows {
    val CODE = listOf("ABCDEFGHJKM", "NPQRSTUVWXY", "Z23456789<")
    val ADDRESS = listOf("12345", "67890", ".<")
}

/** What is being typed with [Keys], beside its title. */
@Composable internal fun Typing(title: String, text: String, size: Float = 20f, spacing: Float = 0f) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    Txt(title, 18f, bold = true); Txt(text.ifEmpty { " " }, size, spacing = spacing, lines = 1, modifier = Modifier.weight(1f).clip(Look.small).background(Look.Button).padding(horizontal = 12.dp, vertical = 5.dp)) }

/**
 * A small keypad on the screen for a room code or an address, which only use a few characters: the code's
 * alphabet has no look-alikes, and a keypad that offers nothing else cannot be mistyped. Names are typed with
 * the system's keyboard instead (see [TextBox]).
 */
@Composable internal fun Keys(text: String, max: Int, rows: List<String>, onChange: (String) -> Unit) =
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        for (row in rows) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (ch in row) Btn(Modifier.width(if (ch == '<') 66.dp else 41.dp), minHeight = 38.dp, pad = PaddingValues(0.dp), onClick = { onChange(if (ch == '<') text.dropLast(1) else if (text.length >= max) text else text + ch) }) {
                Txt(if (ch == '<') "Delete" else ch.toString(), if (ch == '<') 12.5f else 16f, bold = true) }
        }
    }

/** A box to type a short text into with the system's keyboard: the phone's own, which comes up by itself, or the real one on Linux. */
@Composable internal fun TextBox(host: Host, text: String, max: Int, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val c = LocalAccent.current; val box = modifier.clip(Look.small).background(Look.Button).border(1.dp, c, Look.small).padding(horizontal = 12.dp, vertical = 9.dp)
    val capture = host.typing
    if (capture != null) { // a real keyboard: the window hands over what is typed
        val now by rememberUpdatedState(text); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
        DisposableEffect(Unit) { capture { ch -> when { ch == '\b' -> change(now.dropLast(1)); ch == '\n' -> done(); ch >= ' ' && now.length < max -> change(now + ch) } }; onDispose { capture(null) } }
        Row(box) { Txt(text, 18f, lines = 1); Txt("|", 18f, c) }
    } else {
        val focus = remember { FocusRequester() }; val keyboard = LocalSoftwareKeyboardController.current
        BasicTextField(text, { onChange(it.replace("\n", "").take(max)) }, box.focusRequester(focus), singleLine = true, cursorBrush = SolidColor(c),
            textStyle = TextStyle(color = Look.Ink, fontSize = 18.sp, fontFamily = LocalFont.current, fontWeight = FontWeight.Medium),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); onDone() }))
        LaunchedEffect(Unit) { focus.requestFocus() }
        DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    }
}

/** Asks for one short text. It sits at the top of the screen, so a phone's keyboard coming up from the bottom does not cover it. */
@Composable internal fun Prompt(host: Host, title: String, hint: String, text: String, max: Int, ok: String, onChange: (String) -> Unit, cancel: String, onCancel: () -> Unit, onOk: () -> Unit) =
    Box(Modifier.fillMaxSize().background(Color(0xB305080C)).clickable(remember { MutableInteractionSource() }, null) { }.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).panel(Look.shape).padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(title, 17f, bold = true); TextBox(host, text, max, Modifier.weight(1f), { if (text.isNotBlank()) onOk() }, onChange)
                TextBtn(cancel, minHeight = 44.dp) { onCancel() }; TextBtn(ok, main = true, enabled = text.isNotBlank(), minHeight = 44.dp, sound = "buy") { onOk() } }
            if (hint != "") Txt(hint, 13f, Look.Dim)
        }
    }

/** The editor's way in, over the main menu: a new map, a copy of a built-in one, or one of the player's own. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun EditorList(host: Host, close: () -> Unit, open: (MapEdit) -> Unit) {
    var size by remember { mutableStateOf(1) }; var theme by remember { mutableStateOf("jungle") }
    var mine by remember { mutableStateOf(Data.ownMaps()) }
    val store = host.maps
    fun name(base: String) = store?.freeName(base) ?: base
    Dialog(680, footer = { TextBtn("Back") { close() }; TextBtn("Start a new map", main = true) { val (_, w, h) = MapEdit.SIZES[size]; open(MapEdit.blank(name("My map"), theme, w, h)) } }) {
        Txt("Map editor", 22f, bold = true)
        Section("A new map")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { MapEdit.SIZES.forEachIndexed { i, (n, w, h) -> Pick(n, "$w by $h", size == i) { size = i } } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (t in MapEdit.THEMES) Pick(t.replaceFirstChar { it.uppercase() }, "", theme == t) { theme = t } }
        Section("Start from a built-in map")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (m in Data.BATTLE_MAPS.values) Pick(m.name, "${m.starts.size} sides", false) { open(MapEdit.from(m, name(m.name + " copy"))) } }
        Section("Your maps")
        if (mine.isEmpty()) Txt(if (store == null) "Maps cannot be saved here." else "None yet. A map you save shows up here and in the list of maps for a battle.", 13.5f, Look.Dim)
        for (m in mine) Row(Modifier.fillMaxWidth().clip(Look.small).background(Look.Button).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Txt(m.name, 15.5f, bold = true, lines = 1); Txt("${m.w} by ${m.h}, ${m.starts.size} sides, ${m.theme}", 12.5f, Look.Dim) }
            TextBtn("Delete", minHeight = 42.dp) { store?.delete(m); Data.forget(m.id); mine = Data.ownMaps() }
            TextBtn("Edit", minHeight = 42.dp) { open(MapEdit.from(m)) }
        }
    }
}

/** The editor itself: what to paint down the left, the map's name and its buttons along the top, and what is still wrong with it at the bottom. */
@Composable internal fun EditorHud(host: Host, s: Hud, backs: Int, leave: () -> Unit, test: () -> Unit) {
    val e = s.edit ?: return; val tap = LocalTap.current; val c = LocalAccent.current
    var asking by remember { mutableStateOf("") }; var typed by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    // the Back button or Esc: put away what is open, or leave, asking first if there are changes
    val before = remember { backs }
    LaunchedEffect(backs) { if (backs > before) { if (asking != "") asking = "" else if (e.changed) asking = "leave" else leave() } }
    fun save() { val store = host.maps ?: return; host.game { g -> g.edit?.let { Data.register(store.save(it)) } }; note = "Saved. It is in the list of maps for a battle." }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)) {
        Row(Modifier.align(Alignment.TopStart).height(tap).panel().clickable { typed = e.name; asking = "name" }.padding(horizontal = 13.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.Center) { Txt(e.name, 16f, bold = true, lineHeight = 1.15f, lines = 1); Txt("${e.w} by ${e.h}, ${e.bases} ${if (e.bases == 1) "base" else "bases"}", 11.5f, Look.Dim, lineHeight = 1.15f) }
            Txt("Rename", 12.5f, c)
        }
        // what a finger paints. With Look picked, one finger moves the view; two fingers always do
        Column(Modifier.align(Alignment.TopStart).padding(top = tap + 8.dp).width(170.dp).panel().padding(5.dp), Arrangement.spacedBy(4.dp)) {
            for (two in MapEdit.BRUSHES.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (b in two) Btn(Modifier.weight(1f), on = e.brush == b.ch, minHeight = 36.dp, pad = PaddingValues(horizontal = 4.dp), onClick = { host.game { it.editBrush(b.ch) } }) { Txt(b.name, 13f, bold = true, lines = 1) }
                repeat(2 - two.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Row(Modifier.align(Alignment.TopEnd), Arrangement.spacedBy(6.dp)) {
            IconBtn(Icons.UNDO, "Undo", enabled = e.canUndo) { host.game { it.editUndo() } }
            TextBtn("Mirror", on = e.mirror, minHeight = tap) { host.game { it.editMirror() } }
            TextBtn(e.theme.replaceFirstChar { it.uppercase() }, minHeight = tap) { val t = MapEdit.THEMES; host.game { it.editTheme(t[(t.indexOf(e.theme) + 1) % t.size]) } }
            TextBtn("Try it", enabled = e.problems.isEmpty(), minHeight = tap, sound = "execute") { test() }
            TextBtn("Save", enabled = host.maps != null && e.problems.isEmpty(), main = e.changed && e.problems.isEmpty(), minHeight = tap, sound = "buy") { save() }
            IconBtn(Icons.X, "Close") { if (e.changed) asking = "leave" else leave() }
        }
        val line = e.problems.firstOrNull() ?: note.ifEmpty { "Ready to play. Save it to use it in battles, or try it against bots first." }
        LaunchedEffect(e.changed) { if (e.changed) note = "" }
        Txt(line, 14f, if (e.problems.isEmpty()) Look.Ink else Look.Energy, center = true, modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 460.dp).panel(Look.shape).padding(horizontal = 16.dp, vertical = 8.dp))
    }
    when (asking) {
        "name" -> Prompt(host, "Name of the map", "", typed, 24, "Use this name", { typed = it }, "Cancel", { asking = "" }) { val n = typed; host.game { it.editName(n) }; asking = "" }
        "leave" -> Dialog(480, footer = { TextBtn("Keep editing") { asking = "" }; TextBtn("Leave without saving") { asking = ""; leave() }
            if (host.maps != null && e.problems.isEmpty()) TextBtn("Save and leave", main = true) { save(); asking = ""; leave() } }) {
            Txt("This map has changes that are not saved", 18f, bold = true)
            if (e.problems.isNotEmpty()) Txt("It cannot be saved yet: ${e.problems.first().replaceFirstChar { it.lowercase() }}.", 14f, Look.Dim)
        }
    }
}
