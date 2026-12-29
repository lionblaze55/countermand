package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.game.EditSide
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.editBot
import io.github.lionblaze55.countermand.core.game.editBrush
import io.github.lionblaze55.countermand.core.game.editMirror
import io.github.lionblaze55.countermand.core.game.editName
import io.github.lionblaze55.countermand.core.game.editSide
import io.github.lionblaze55.countermand.core.game.editTeam
import io.github.lionblaze55.countermand.core.game.editTheme
import io.github.lionblaze55.countermand.core.game.editUndo
import io.github.lionblaze55.countermand.core.game.editUnit
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.gfx.Terrain
import io.github.lionblaze55.countermand.core.net.Net

/**
 * What a box for typing takes, by what is being typed: a name is anything, a room code only its own
 * alphabet in capitals, an address only digits and dots.
 */
internal fun typed(kind: String, text: String, max: Int): String =
    when (kind) {
        "code" -> Net.cleanCode(text)
        "address" -> text.replace(',', '.').filter { it.isDigit() || it == '.' }.take(max)
        else -> text.replace("\n", "").take(max)
    }

/**
 * A box to type a short text into with the device's own keyboard: the phone's, which comes up by
 * itself, or the real one on Linux. [kind] is "name", "code" or "address" (see [typed]).
 */
@Composable
internal fun TextBox(
    host: Host,
    text: String,
    max: Int,
    modifier: Modifier = Modifier,
    kind: String = "name",
    onDone: () -> Unit = {},
    onChange: (String) -> Unit,
) {
    val c = LocalAccent.current
    val box =
        modifier
            .clip(Look.small)
            .background(Look.Button)
            .border(1.dp, c, Look.small)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    val wide = if (kind == "code") 3f else 0f
    val capture = host.typing
    if (capture != null) { // a real keyboard: the window hands over what is typed
        val now by rememberUpdatedState(text)
        val change by rememberUpdatedState(onChange)
        val done by rememberUpdatedState(onDone)
        DisposableEffect(Unit) {
            capture { ch ->
                when {
                    ch == '\b' -> change(now.dropLast(1))
                    ch == '\n' -> done()
                    ch >= ' ' -> change(typed(kind, now + ch, max))
                }
            }
            onDispose { capture(null) }
        }
        Row(box) {
            Txt(text, 18f, lines = 1, spacing = wide)
            Txt("|", 18f, c)
        }
    } else {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        // the field keeps where the cursor is itself; what it shows is always the text as cleaned
        // up for its kind
        var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
        if (field.text != text) field = TextFieldValue(text, TextRange(text.length))
        BasicTextField(
            field,
            { v ->
                val clean = typed(kind, v.text, max)
                field = if (clean == v.text) v else TextFieldValue(clean, TextRange(clean.length))
                if (clean != text) onChange(clean)
            },
            box.focusRequester(focus),
            singleLine = true,
            cursorBrush = SolidColor(c),
            textStyle =
                TextStyle(
                    color = Look.Ink,
                    fontSize = 18.sp,
                    fontFamily = LocalFont.current,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = wide.sp,
                ),
            keyboardOptions =
                when (kind) {
                    "code" ->
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done,
                        )
                    "address" ->
                        KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        )
                    else ->
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done,
                        )
                },
            keyboardActions =
                KeyboardActions(
                    onDone = {
                        keyboard?.hide()
                        onDone()
                    }
                ),
        )
        LaunchedEffect(Unit) { focus.requestFocus() }
        DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    }
}

/**
 * Asks for one short text. It sits at the top of the screen, so a phone's keyboard coming up from
 * the bottom does not cover it. A tap outside it is the same as its cancel button. [ready] says
 * whether what is typed so far will do; until it does, the button that goes ahead is off and Enter
 * does nothing.
 */
@Composable
internal fun Prompt(
    host: Host,
    title: String,
    hint: String,
    text: String,
    max: Int,
    ok: String,
    onChange: (String) -> Unit,
    cancel: String,
    onCancel: () -> Unit,
    kind: String = "name",
    ready: (String) -> Boolean = { it.isNotBlank() },
    sound: String = "buy",
    onOk: () -> Unit,
) {
    OnBack(onCancel)
    Box(
        Modifier.fillMaxSize()
            .background(Color(0xB305080C))
            .clickable(remember { MutableInteractionSource() }, null) { onCancel() }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
        Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 640.dp)
                .panel(Look.shape, Look.Sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(title, Type.Head + 1f, bold = true)
                TextBox(
                    host,
                    text,
                    max,
                    Modifier.weight(1f),
                    kind,
                    { if (ready(text)) onOk() },
                    onChange,
                )
                QuietBtn(cancel) { onCancel() }
                TextBtn(ok, main = true, enabled = ready(text), minHeight = 46.dp, sound = sound) {
                    onOk()
                }
            }
            if (hint != "") Txt(hint, Type.Small, Look.Dim)
        }
    }
}

/**
 * The editor's way in, over the main menu: a new map, a copy of a built-in one, or one of the
 * player's own, which can also be sent out as a file. A map file from someone else comes in here
 * too.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorList(host: Host, close: () -> Unit, open: (MapEdit) -> Unit) {
    var size by remember { mutableStateOf(1) }
    var theme by remember { mutableStateOf("jungle") }
    var mine by remember { mutableStateOf(Data.ownMaps()) }
    var said by remember { mutableStateOf("") }
    val store = host.maps
    fun name(base: String) = store?.freeName(base) ?: base
    val bring = host.openFile
    val (_, wide, high) = MapEdit.SIZES[size]
    Sheet(
        744,
        close,
        "Map editor",
        note =
            said.ifEmpty {
                "$wide by $high tiles. " +
                    if (store == null) "Maps cannot be saved on this device." else host.mapsHint
            },
        footer = {
            if (bring != null && store != null)
                QuietBtn("Import") {
                    bring({ t ->
                        runCatching { MapText.read("u_in", t.replace("\r", "").trim()) }
                            .getOrNull() != null
                    }) { text ->
                        said =
                            if (text == null) "No map was picked."
                            else
                                store.add(text)?.let { m ->
                                    Data.register(m)
                                    mine = Data.ownMaps()
                                    "Imported ${m.name}."
                                } ?: "That file is not a Countermand map."
                    }
                }
            TextBtn("Start a new map", main = true) {
                open(MapEdit.blank(name("My map"), theme, wide, high))
            }
        },
    ) {
        Field("New map", 88.dp) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Choice(MapEdit.SIZES.mapIndexed { i, (n, _, _) -> i to n }, size) { size = it }
                Choice(MapEdit.THEMES.map { it to landName(it) }, theme) { theme = it }
            }
        }
        Rule()
        Txt("Or start from a copy", Type.Small + 0.5f, Look.Dim)
        SlideRow {
            for (m in Data.BATTLE_MAPS.values) MapCard(m, false) {
                open(MapEdit.from(m, name(m.name + " copy")))
            }
        }
        if (mine.isNotEmpty()) {
            Rule()
            Txt("Your maps", Type.Small + 0.5f, Look.Dim)
        }
        mine.forEachIndexed { i, m ->
            if (i > 0) Rule()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                MapPicture(
                    m,
                    Modifier.size(66.dp, 40.dp)
                        .clip(Look.small)
                        .background(Color(0xFF0B1118))
                        .padding(2.dp),
                )
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Txt(m.name, Type.Head, bold = true, lines = 1)
                    Txt(
                        "${m.w} by ${m.h}, ${sidesNote(m)}, ${landName(m.theme).lowercase()}",
                        Type.Small,
                        Look.Dim,
                    )
                }
                QuietBtn("Delete") {
                    store?.delete(m)
                    Data.forget(m.id)
                    mine = Data.ownMaps()
                    said = ""
                }
                host.saveFile?.let { send ->
                    QuietBtn("Export") { send(m.name, MapText.text(m)) { said = it } }
                }
                TextBtn("Edit", minHeight = 46.dp) { open(MapEdit.from(m)) }
            }
        }
    }
}

/**
 * The editor itself: what to paint down the left, the map's name and its buttons along the top, and
 * what is still wrong with it at the bottom.
 */
@Composable
internal fun EditorHud(host: Host, s: Hud, backs: Int, leave: () -> Unit, test: () -> Unit) {
    val e = s.edit ?: return
    val tap = LocalTap.current
    val c = Look.Blue
    var asking by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    // the Back button or Esc: put away what is open, or leave, asking first if there are changes
    val before = remember { backs }
    LaunchedEffect(backs) {
        if (backs > before) {
            if (e.changed) asking = "leave" else leave()
        }
    }
    fun save() {
        val store = host.maps ?: return
        host.game { g -> g.edit?.let { Data.register(store.save(it)) } }
        note = "Saved. It is in the list of maps for a battle."
    }
    // every base has its letter over it, as players will see it in the room. Under the panels, so
    // they never hide a button
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // on a low screen the list of units does without its headings, to fit over the row of sides
        val roomy = maxHeight >= 400.dp
        for (sd in e.all) if (sd.x in 0f..1f && sd.y in 0f..1f)
            SideChip(
                sd.letter,
                sd.color,
                24.dp,
                modifier = Modifier.offset(maxWidth * sd.x - 12.dp, maxHeight * sd.y - 12.dp),
            )
        CompositionLocalProvider(LocalAccent provides Look.Blue) {
            Box(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)
            ) {
                // the name gives way to the buttons where there is little room
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f)) {
                        Row(
                            Modifier.height(tap)
                                .panel()
                                .clickable {
                                    typed = e.name
                                    asking = "name"
                                }
                                .padding(horizontal = 11.dp),
                            Arrangement.spacedBy(8.dp),
                            Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f, fill = false), Arrangement.Center) {
                                Txt(e.name, 16f, bold = true, lineHeight = 1.15f, lines = 1)
                                Txt(
                                    "${e.w} × ${e.h}, " +
                                        (if (e.brush == '!')
                                            "${e.units} ${if (e.units == 1) "unit" else "units"}"
                                        else
                                            teamsNote(e.all)
                                                ?: "${e.bases} ${if (e.bases == 1) "base" else "bases"}"),
                                    11.5f,
                                    Look.Dim,
                                    lineHeight = 1.15f,
                                    lines = 1,
                                )
                            }
                            Icon(Icons.PEN, 17.dp, c)
                        }
                    }
                    IconBtn(Icons.UNDO, "Undo", enabled = e.canUndo) { host.game { it.editUndo() } }
                    TextBtn("Mirror", on = e.mirror, minHeight = tap) {
                        host.game { it.editMirror() }
                    }
                    TextBtn("Map: ${landName(e.theme)}", minHeight = tap) {
                        val t = MapEdit.THEMES
                        host.game { it.editTheme(t[(t.indexOf(e.theme) + 1) % t.size]) }
                    }
                    TextBtn(
                        "Try it",
                        enabled = e.problems.isEmpty(),
                        minHeight = tap,
                        sound = "execute",
                    ) {
                        test()
                    }
                    TextBtn(
                        "Save",
                        enabled = host.maps != null && e.problems.isEmpty(),
                        main = e.changed && e.problems.isEmpty(),
                        minHeight = tap,
                        sound = "buy",
                    ) {
                        save()
                    }
                    IconBtn(Icons.X, "Close") { if (e.changed) asking = "leave" else leave() }
                }
                // as in a battle: only there when there is something to put back
                if (e.viewMoved)
                    Box(Modifier.align(Alignment.TopEnd).padding(top = tap + 8.dp)) {
                        IconBtn(Icons.NORTH, "Put the view back", key = "R") {
                            host.game { it.resetView() }
                        }
                    }
                // what a finger paints. With Look picked, one finger moves the view; two fingers
                // always do. Units have a list of their own in the same place
                val units = e.brush == '!'
                Column(
                    Modifier.align(Alignment.TopStart)
                        .padding(top = tap + 8.dp)
                        .width(if (!units) 222.dp else if (roomy) 306.dp else 318.dp)
                        .panel()
                        .padding(5.dp),
                    Arrangement.spacedBy(4.dp),
                ) {
                    // their pictures are in the colour of the side they are for
                    if (units)
                        CompositionLocalProvider(
                            LocalAccent provides Color(0xFF000000 or s.color.toLong())
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Btn(
                                    Modifier.weight(1f),
                                    minHeight = 44.dp,
                                    pad = PaddingValues(horizontal = 4.dp),
                                    onClick = { host.game { it.editBrush('?') } },
                                ) {
                                    Txt("Tiles", 13f, bold = true, lines = 1)
                                }
                                for ((u, name) in listOf("" to "Look", "-" to "Remove")) Btn(
                                    Modifier.weight(1f),
                                    on = e.unit == u,
                                    minHeight = 44.dp,
                                    pad = PaddingValues(horizontal = 2.dp),
                                    onClick = { host.game { it.editUnit(u) } },
                                ) {
                                    Txt(name, 13f, bold = true, lines = 1)
                                }
                                Btn(
                                    Modifier.weight(1f),
                                    minHeight = 44.dp,
                                    pad = PaddingValues(horizontal = 2.dp),
                                    onClick = { asking = "sides" },
                                ) {
                                    Txt("Sides", 13f, c, bold = true, lines = 1)
                                }
                            }
                            // in the groups of the lists in a battle, two to a row; every button is
                            // as wide as a fifth of the panel
                            for (row in
                                listOf(
                                    Data.VEHICLE_GROUPS.take(2),
                                    Data.VEHICLE_GROUPS.drop(2) + Data.STRUCTURE_GROUPS.take(1),
                                    Data.STRUCTURE_GROUPS.drop(1),
                                )) Row(
                                horizontalArrangement =
                                    Arrangement.spacedBy(if (roomy) 4.dp else 9.dp)
                            ) {
                                for ((name, kinds) in row) Column(
                                    Modifier.weight(kinds.size.toFloat())
                                ) {
                                    if (roomy)
                                        Txt(
                                            name,
                                            10.5f,
                                            Look.Dim,
                                            lines = 1,
                                            lineHeight = 1.05f,
                                            modifier = Modifier.padding(start = 2.dp),
                                        )
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        for (u in kinds) UnitBtn(
                                            host,
                                            u,
                                            e.unit == u,
                                            Modifier.weight(1f),
                                        ) {
                                            host.game { it.editUnit(u) }
                                        }
                                    }
                                }
                                val left = 5 - row.sumOf { it.second.size }
                                if (left > 0) Spacer(Modifier.weight(left.toFloat()))
                            }
                        }
                    else
                        for (row in (MapEdit.BRUSHES + null).chunked(3)) Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            for (b in row) if (b == null)
                                Btn(
                                    Modifier.weight(1f),
                                    minHeight = 44.dp,
                                    pad = PaddingValues(horizontal = 4.dp),
                                    onClick = { host.game { it.editUnit("") } },
                                ) {
                                    Txt("Units", 13f, c, bold = true, lines = 1)
                                }
                            else
                                Btn(
                                    Modifier.weight(1f),
                                    on = e.brush == b.ch,
                                    minHeight = 44.dp,
                                    pad = PaddingValues(horizontal = 4.dp),
                                    onClick = { host.game { it.editBrush(b.ch) } },
                                ) {
                                    Txt(b.name, 13f, bold = true, lines = 1)
                                }
                        }
                }
                val line =
                    if (units && e.refused != "") e.refused + "."
                    else if (units && note == "")
                        (if (e.unit == "") "Pick a side and a unit, then tap where it starts."
                        else if (e.unit == "-") "Tap a unit to take it off the map."
                        else
                            "Tap to place ${Data.T.getValue(e.unit).name} for side ${e.all.firstOrNull { it.key == e.side }?.letter ?: ""}.")
                    else
                        e.problems.firstOrNull()
                            ?: note.ifEmpty {
                                if (e.all.size > 2 && teamsNote(e.all) == null)
                                    "Ready to play. For teams, or bots on some sides, tap Units, then Sides."
                                else
                                    "Ready to play. Save it to use it in battles, or try it against bots first."
                            }
                LaunchedEffect(e.changed) { if (e.changed) note = "" }
                Txt(
                    line,
                    14f,
                    if (if (units) e.refused == "" else e.problems.isEmpty()) Look.Ink
                    else Look.Energy,
                    center = true,
                    modifier =
                        Modifier.align(Alignment.BottomEnd)
                            .padding(
                                start =
                                    if (units) 60.dp + 51.dp * e.all.size.coerceAtLeast(2)
                                    else 268.dp
                            )
                            .widthIn(max = 480.dp)
                            .panel(Look.shape)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                )
                // what a tile looks like, apart from what it is: paint any tile with the look of
                // another kind of land. Not on a station, whose floor is all of one kind
                if (units)
                    Row(
                        Modifier.align(Alignment.BottomStart)
                            .panel()
                            .padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        Arrangement.spacedBy(5.dp),
                        Alignment.CenterVertically,
                    ) {
                        Txt("Side", Type.Small, Look.Dim, modifier = Modifier.padding(end = 3.dp))
                        for (sd in e.all) Box(
                            Modifier.clip(Look.small).clickable {
                                host.sound("click")
                                host.game { it.editSide(sd.key) }
                            }
                        ) {
                            SideChip(
                                sd.letter,
                                sd.color,
                                46.dp,
                                if (e.side == sd.key) Color.White else null,
                            )
                        }
                    }
                else if (e.canMix)
                    Row(
                        Modifier.align(Alignment.BottomStart)
                            .panel()
                            .padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        Arrangement.spacedBy(5.dp),
                        Alignment.CenterVertically,
                    ) {
                        Txt("Paint", Type.Small, Look.Dim, modifier = Modifier.padding(end = 3.dp))
                        for (b in MapEdit.LANDS) {
                            val on = e.brush == b.ch
                            val land =
                                Terrain.THEMES.getValue(
                                    MapText.LANDS[MapText.LAND_CHARS.indexOf(b.ch)]
                                )
                            Box(
                                Modifier.size(46.dp)
                                    .clip(Look.small)
                                    .background(Color(0xFF000000 or land.a.toLong()))
                                    .border(
                                        if (on) 3.dp else 1.dp,
                                        if (on) Color.White else Look.Line,
                                        Look.small,
                                    )
                                    .clickable {
                                        host.sound("click")
                                        host.game { it.editBrush(b.ch) }
                                    },
                                Alignment.BottomCenter,
                            ) {
                                Txt(
                                    b.name,
                                    11f,
                                    Color.White,
                                    bold = true,
                                    lines = 1,
                                    modifier =
                                        Modifier.fillMaxWidth().background(Color(0x99000000)),
                                    center = true,
                                    lineHeight = 1.3f,
                                )
                            }
                        }
                    }
            }
        }
    }
    when (asking) {
        // whom each side is for. The rows are the room's: a letter, who has it, and the team
        "sides" ->
            Sheet(
                680,
                onDismiss = { asking = "" },
                title = "Sides",
                note =
                    "Players pick a side in the room and bring their own colour: the colours here only tell sides and teams apart. The host can still change who plays where.",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    SideMap(Data.map("u_edit"), Modifier.width(170.dp), e.all.map { it.color })
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                        e.all.forEachIndexed { i, sd ->
                            if (i > 0) Rule()
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 46.dp),
                                Arrangement.spacedBy(8.dp),
                                Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(40.dp, 44.dp), Alignment.Center) {
                                    SideChip(sd.letter, sd.color)
                                }
                                Column(Modifier.weight(1f)) {
                                    Txt(
                                        "Side ${sd.letter}",
                                        Type.Head,
                                        bold = true,
                                        lines = 1,
                                        lineHeight = 1.2f,
                                    )
                                    if (sd.units > 0)
                                        Txt(
                                            "${sd.units} ${if (sd.units == 1) "unit" else "units"} from the start",
                                            Type.Tiny,
                                            Look.Dim,
                                            lines = 1,
                                            lineHeight = 1.15f,
                                        )
                                }
                                Choice(
                                    listOf(false to "Player", true to "Bot"),
                                    sd.bot,
                                    height = 44.dp,
                                ) { bot ->
                                    host.game { it.editBot(sd.key, bot) }
                                }
                                if (e.all.size > 2)
                                    TextBtn(
                                        "Team ${sd.team}",
                                        Modifier.width(84.dp),
                                        size = 13.5f,
                                        minHeight = 44.dp,
                                    ) {
                                        host.game { it.editTeam(sd.key) }
                                    }
                            }
                        }
                    }
                }
            }
        "name" ->
            Prompt(
                host,
                "Name of the map",
                "",
                typed,
                24,
                "Use this name",
                { typed = it },
                "Cancel",
                { asking = "" },
            ) {
                val n = typed
                host.game { it.editName(n) }
                asking = ""
            }
        "leave" ->
            Sheet(
                520,
                onDismiss = { asking = "" },
                title = "This map has changes that are not saved",
                note =
                    if (e.problems.isNotEmpty())
                        "It cannot be saved yet: ${e.problems.first().replaceFirstChar { it.lowercase() }}."
                    else "",
                footer = {
                    QuietBtn("Leave without saving") {
                        asking = ""
                        leave()
                    }
                    if (host.maps != null && e.problems.isEmpty())
                        TextBtn("Save and leave", main = true) {
                            save()
                            asking = ""
                            leave()
                        }
                    else TextBtn("Keep editing", main = true) { asking = "" }
                },
            ) {}
    }
}

/**
 * The teams a map is being made for, as "2 v 2, 1 bot"; null while every side is a player's and for
 * itself. The same words as under a map's picture.
 */
private fun teamsNote(all: List<EditSide>): String? {
    val bots = all.count { it.bot }
    if (bots == 0 && all.map { it.team }.distinct().size == all.size) return null
    return all.groupBy { it.team }.values.joinToString(" v ") { "${it.size}" } +
        if (bots > 0) ", $bots ${if (bots == 1) "bot" else "bots"}" else ""
}

/** A unit to place: its picture with its short name under it. */
@Composable
private fun UnitBtn(
    host: Host,
    kind: String,
    on: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) =
    Box(
        modifier
            .height(44.dp)
            .clip(Look.small)
            .background(Look.Button)
            .border(if (on) 2.dp else 1.dp, if (on) LocalAccent.current else Look.Line, Look.small)
            .clickable {
                host.sound("click")
                onClick()
            },
        Alignment.Center,
    ) {
        Portrait(host, kind, 60, 44)
        Txt(
            SHORT[kind] ?: "",
            11f,
            Color.White,
            bold = true,
            lines = 1,
            modifier =
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000)),
            center = true,
            lineHeight = 1.25f,
        )
    }

private val SHORT =
    mapOf(
        "tank" to "Walker",
        "hover" to "Hover",
        "spider" to "Artillery",
        "drone" to "Drone",
        "striker" to "Striker",
        "mech" to "Mech",
        "plasma" to "Plasmoid",
        "factory" to "Factory",
        "laser" to "Laser",
        "rocket" to "Rocket",
        "incend" to "Incendiary",
        "repair" to "Repair",
        "silo" to "Silo",
    )

/**
 * What a kind of land is called. The space station is Space, because Station is what a power
 * station is called in the editor.
 */
internal fun landName(id: String) = if (id == "station") "Space" else id.cap()
