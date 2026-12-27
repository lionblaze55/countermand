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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.gfx.Terrain
import io.github.lionblaze55.countermand.core.net.Net
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.MapEdit

/** What a box for typing takes, by what is being typed: a name is anything, a room code only its own alphabet in capitals, an address only digits and dots. */
internal fun typed(kind: String, text: String, max: Int): String = when (kind) {
    "code" -> Net.cleanCode(text)
    "address" -> text.replace(',', '.').filter { it.isDigit() || it == '.' }.take(max)
    else -> text.replace("\n", "").take(max)
}

/** A box to type a short text into with the device's own keyboard: the phone's, which comes up by itself, or the real one on Linux. [kind] is "name", "code" or "address" (see [typed]). */
@Composable internal fun TextBox(host: Host, text: String, max: Int, modifier: Modifier = Modifier, kind: String = "name", onDone: () -> Unit = {}, onChange: (String) -> Unit) {
    val c = LocalAccent.current; val box = modifier.clip(Look.small).background(Look.Button).border(1.dp, c, Look.small).padding(horizontal = 12.dp, vertical = 9.dp)
    val wide = if (kind == "code") 3f else 0f
    val capture = host.typing
    if (capture != null) { // a real keyboard: the window hands over what is typed
        val now by rememberUpdatedState(text); val change by rememberUpdatedState(onChange); val done by rememberUpdatedState(onDone)
        DisposableEffect(Unit) { capture { ch -> when { ch == '\b' -> change(now.dropLast(1)); ch == '\n' -> done(); ch >= ' ' -> change(typed(kind, now + ch, max)) } }; onDispose { capture(null) } }
        Row(box) { Txt(text, 18f, lines = 1, spacing = wide); Txt("|", 18f, c) }
    } else {
        val focus = remember { FocusRequester() }; val keyboard = LocalSoftwareKeyboardController.current
        // the field keeps where the cursor is itself; what it shows is always the text as cleaned up for its kind
        var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
        if (field.text != text) field = TextFieldValue(text, TextRange(text.length))
        BasicTextField(field, { v -> val clean = typed(kind, v.text, max); field = if (clean == v.text) v else TextFieldValue(clean, TextRange(clean.length)); if (clean != text) onChange(clean) }, box.focusRequester(focus), singleLine = true, cursorBrush = SolidColor(c),
            textStyle = TextStyle(color = Look.Ink, fontSize = 18.sp, fontFamily = LocalFont.current, fontWeight = FontWeight.Medium, letterSpacing = wide.sp),
            keyboardOptions = when (kind) {
                "code" -> KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done)
                "address" -> KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done)
                else -> KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done) },
            keyboardActions = KeyboardActions(onDone = { keyboard?.hide(); onDone() }))
        LaunchedEffect(Unit) { focus.requestFocus() }
        DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    }
}

/** Asks for one short text. It sits at the top of the screen, so a phone's keyboard coming up from the bottom does not cover it. A tap outside it is the same as its cancel button.
 *  [ready] says whether what is typed so far will do; until it does, the button that goes ahead is off and Enter does nothing. */
@Composable internal fun Prompt(host: Host, title: String, hint: String, text: String, max: Int, ok: String, onChange: (String) -> Unit, cancel: String, onCancel: () -> Unit, kind: String = "name", ready: (String) -> Boolean = { it.isNotBlank() }, sound: String = "buy", onOk: () -> Unit) {
    OnBack(onCancel)
    Box(Modifier.fillMaxSize().background(Color(0xB305080C)).clickable(remember { MutableInteractionSource() }, null) { onCancel() }.windowInsetsPadding(WindowInsets.safeDrawing).padding(12.dp), Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp).panel(Look.shape, Look.Sheet).clickable(remember { MutableInteractionSource() }, null) { }.padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Txt(title, Type.Head + 1f, bold = true); TextBox(host, text, max, Modifier.weight(1f), kind, { if (ready(text)) onOk() }, onChange)
                QuietBtn(cancel) { onCancel() }; TextBtn(ok, main = true, enabled = ready(text), minHeight = 44.dp, sound = sound) { onOk() } }
            if (hint != "") Txt(hint, Type.Small, Look.Dim)
        }
    }
}

/** The editor's way in, over the main menu: a new map, a copy of a built-in one, or one of the player's own, which can also be sent out as a file. A map file from someone else comes in here too. */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun EditorList(host: Host, close: () -> Unit, open: (MapEdit) -> Unit) {
    var size by remember { mutableStateOf(1) }; var theme by remember { mutableStateOf("jungle") }
    var mine by remember { mutableStateOf(Data.ownMaps()) }; var said by remember { mutableStateOf("") }
    val store = host.maps
    fun name(base: String) = store?.freeName(base) ?: base
    val bring = host.openFile
    Sheet(700, close, "Map editor", note = said.ifEmpty { if (store == null) "Maps cannot be saved on this device." else host.mapsHint },
        footer = if (bring != null && store != null) ({ QuietBtn("Import") { bring({ t -> runCatching { MapText.read("u_in", t.replace("\r", "").trim()) }.getOrNull() != null }) { text -> said = if (text == null) "No map was picked." else store.add(text)?.let { m -> Data.register(m); mine = Data.ownMaps(); "Imported ${m.name}." } ?: "That file is not a Countermand map." } } }) else null) {
        Field("New map", 88.dp) { FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice(MapEdit.SIZES.mapIndexed { i, (n, _, _) -> i to n }, size) { size = it }
            Choice(MapEdit.THEMES.map { it to landName(it) }, theme) { theme = it } } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Spacer(Modifier.width(88.dp))
            TextBtn("Start a new map", main = true, minHeight = 42.dp) { val (_, w, h) = MapEdit.SIZES[size]; open(MapEdit.blank(name("My map"), theme, w, h)) }
            Txt("${MapEdit.SIZES[size].second} by ${MapEdit.SIZES[size].third} tiles. Any tile can be given another land's look in the editor.", Type.Small, Look.Dim, modifier = Modifier.weight(1f)) }
        Rule()
        Txt("Or start from a copy", Type.Small + 0.5f, Look.Dim)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { for (m in Data.BATTLE_MAPS.values) MapCard(m, false) { open(MapEdit.from(m, name(m.name + " copy"))) } }
        if (mine.isNotEmpty()) { Rule(); Txt("Your maps", Type.Small + 0.5f, Look.Dim) }
        mine.forEachIndexed { i, m -> if (i > 0) Rule()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                MapPicture(m, Modifier.size(66.dp, 40.dp).clip(Look.small).background(Color(0xFF0B1118)).padding(2.dp))
                Column(Modifier.weight(1f).padding(start = 6.dp)) { Txt(m.name, Type.Head, bold = true, lines = 1); Txt("${m.w} by ${m.h}, ${m.starts.size} sides, ${landName(m.theme).lowercase()}", Type.Small, Look.Dim) }
                QuietBtn("Delete") { store?.delete(m); Data.forget(m.id); mine = Data.ownMaps(); said = "" }
                host.saveFile?.let { send -> QuietBtn("Export") { send(m.name, MapText.text(m)) { said = it } } }
                TextBtn("Edit", minHeight = 42.dp) { open(MapEdit.from(m)) }
            } }
    }
}

/** The editor itself: what to paint down the left, the map's name and its buttons along the top, and what is still wrong with it at the bottom. */
@Composable internal fun EditorHud(host: Host, s: Hud, backs: Int, leave: () -> Unit, test: () -> Unit) {
    val e = s.edit ?: return; val tap = LocalTap.current; val c = LocalAccent.current
    var asking by remember { mutableStateOf("") }; var typed by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    // the Back button or Esc: put away what is open, or leave, asking first if there are changes
    val before = remember { backs }
    LaunchedEffect(backs) { if (backs > before) { if (e.changed) asking = "leave" else leave() } }
    fun save() { val store = host.maps ?: return; host.game { g -> g.edit?.let { Data.register(store.save(it)) } }; note = "Saved. It is in the list of maps for a battle." }
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)) {
        // the name gives way to the buttons where there is little room
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            Box(Modifier.weight(1f)) { Row(Modifier.height(tap).panel().clickable { typed = e.name; asking = "name" }.padding(horizontal = 11.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f, fill = false), Arrangement.Center) { Txt(e.name, 16f, bold = true, lineHeight = 1.15f, lines = 1); Txt("${e.w} by ${e.h}, ${e.bases} ${if (e.bases == 1) "base" else "bases"}", 11.5f, Look.Dim, lineHeight = 1.15f, lines = 1) }
                Txt("Rename", 12.5f, c, lines = 1)
            } }
            IconBtn(Icons.UNDO, "Undo", enabled = e.canUndo) { host.game { it.editUndo() } }
            TextBtn("Mirror", on = e.mirror, minHeight = tap) { host.game { it.editMirror() } }
            TextBtn("Map: ${landName(e.theme)}", minHeight = tap) { val t = MapEdit.THEMES; host.game { it.editTheme(t[(t.indexOf(e.theme) + 1) % t.size]) } }
            TextBtn("Try it", enabled = e.problems.isEmpty(), minHeight = tap, sound = "execute") { test() }
            TextBtn("Save", enabled = host.maps != null && e.problems.isEmpty(), main = e.changed && e.problems.isEmpty(), minHeight = tap, sound = "buy") { save() }
            IconBtn(Icons.X, "Close") { if (e.changed) asking = "leave" else leave() }
        }
        // what a finger paints. With Look picked, one finger moves the view; two fingers always do
        Column(Modifier.align(Alignment.TopStart).padding(top = tap + 8.dp).width(170.dp).panel().padding(5.dp), Arrangement.spacedBy(4.dp)) {
            for (two in MapEdit.BRUSHES.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (b in two) Btn(Modifier.weight(1f), on = e.brush == b.ch, minHeight = 34.dp, pad = PaddingValues(horizontal = 4.dp), onClick = { host.game { it.editBrush(b.ch) } }) { Txt(b.name, 13f, bold = true, lines = 1) }
                repeat(2 - two.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val line = e.problems.firstOrNull() ?: note.ifEmpty { "Ready to play. Save it to use it in battles, or try it against bots first." }
        LaunchedEffect(e.changed) { if (e.changed) note = "" }
        Txt(line, 14f, if (e.problems.isEmpty()) Look.Ink else Look.Energy, center = true, modifier = Modifier.align(Alignment.BottomEnd).padding(start = 240.dp).widthIn(max = 480.dp).panel(Look.shape).padding(horizontal = 16.dp, vertical = 8.dp))
        // what a tile looks like, apart from what it is: paint any tile with the look of another kind of land. Not on a station, whose floor is all of one kind
        if (e.canMix) Row(Modifier.align(Alignment.BottomStart).panel().padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
            Txt("Paint", Type.Small, Look.Dim, modifier = Modifier.padding(end = 3.dp))
            for (b in MapEdit.LANDS) { val on = e.brush == b.ch; val land = Terrain.THEMES.getValue(MapText.LANDS[MapText.LAND_CHARS.indexOf(b.ch)])
                Box(Modifier.size(40.dp).clip(Look.small).background(Color(0xFF000000 or land.a.toLong())).border(if (on) 3.dp else 1.dp, if (on) Color.White else Look.Line, Look.small).clickable { host.sound("click"); host.game { it.editBrush(b.ch) } }, Alignment.BottomCenter) {
                    Txt(b.name, 9.5f, Color.White, bold = true, lines = 1, modifier = Modifier.fillMaxWidth().background(Color(0x99000000)), center = true, lineHeight = 1.3f) } }
        }
    }
    when (asking) {
        "name" -> Prompt(host, "Name of the map", "", typed, 24, "Use this name", { typed = it }, "Cancel", { asking = "" }) { val n = typed; host.game { it.editName(n) }; asking = "" }
        "leave" -> Sheet(520, onDismiss = { asking = "" }, title = "This map has changes that are not saved",
            note = if (e.problems.isNotEmpty()) "It cannot be saved yet: ${e.problems.first().replaceFirstChar { it.lowercase() }}." else "",
            footer = { QuietBtn("Leave without saving") { asking = ""; leave() }
                if (host.maps != null && e.problems.isEmpty()) TextBtn("Save and leave", main = true) { save(); asking = ""; leave() } else TextBtn("Keep editing", main = true) { asking = "" } }) { }
    }
}

/** What a kind of land is called. The space station is Space, because Station is what a power station is called in the editor. */
internal fun landName(id: String) = if (id == "station") "Space" else id.cap()
