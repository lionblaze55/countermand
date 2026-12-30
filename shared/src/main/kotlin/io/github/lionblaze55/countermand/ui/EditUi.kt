/*
 * The map editor and the scenario editor: the list each is entered through, and the screen they
 * share. The tools for the land are here too; everything only a scenario has is in SceneUi.kt.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.game.Edit
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.LandHud
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.game.Unsaved
import io.github.lionblaze55.countermand.core.game.editBrush
import io.github.lionblaze55.countermand.core.game.editMirror
import io.github.lionblaze55.countermand.core.game.editName
import io.github.lionblaze55.countermand.core.game.editTheme
import io.github.lionblaze55.countermand.core.game.editUndo
import io.github.lionblaze55.countermand.core.game.landDone
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.saveEdit
import io.github.lionblaze55.countermand.core.gfx.Terrain

/**
 * The way into the editors, over the main menu, with a tab for each. For maps: a new one, a copy of
 * a built-in one, or one of the player's own. For scenarios ([scenes]) the same, where a new one is
 * built on any map. What is one's own can be sent out as a file, and a file from someone else comes
 * in here too, whichever of the two it is.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditorList(
    host: Host,
    scenes: Boolean,
    turn: (Boolean) -> Unit,
    close: () -> Unit,
    open: (Edit) -> Unit,
) {
    var size by remember { mutableStateOf(1) }
    var theme by remember { mutableStateOf("jungle") }
    fun own() = if (scenes) Data.ownScenarios() else Data.ownMaps()
    var mine by remember(scenes) { mutableStateOf(own()) }
    var said by remember { mutableStateOf("") }
    val store = host.maps
    fun name(base: String) = store?.freeName(base) ?: base
    val bring = host.openFile
    // what was being made when the game was closed or the system cleared it away
    val kept = remember { host.saveDir?.let(::Unsaved) }
    var left by remember { mutableStateOf(kept?.left()) }
    val (_, wide, high) = MapEdit.SIZES[size]
    Sheet(
        744,
        close,
        "Editor",
        listOf("Maps", "Scenarios"),
        if (scenes) "Scenarios" else "Maps",
        {
            said = ""
            turn(it == "Scenarios")
        },
        note =
            said.ifEmpty {
                (if (scenes) "Pick a map to start on. " else "$wide by $high tiles. ") +
                    if (store == null) "Nothing can be saved on this device." else host.mapsHint
            },
        footer = {
            if (bring != null && store != null)
                QuietBtn("Import") {
                    bring({ t ->
                        runCatching { MapText.read("u_in", t.replace("\r", "").trim()) }
                            .getOrNull() != null
                    }) { text ->
                        said =
                            if (text == null) "Nothing was picked."
                            else
                                store.add(text)?.let { m ->
                                    Data.register(m)
                                    mine = own()
                                    turn(m.plot != null)
                                    "Imported ${m.name}."
                                } ?: "That file is not a Countermand map or scenario."
                    }
                }
            if (!scenes)
                TextBtn("Start a new map", main = true) {
                    open(MapEdit.blank(name("My map"), theme, wide, high))
                }
        },
    ) {
        left?.let { e ->
            Line(e.name, "Not saved yet when the game was closed") {
                SureBtn("Throw away", "Tap again") {
                    kept?.clear()
                    left = null
                }
                TextBtn("Go on with it", main = true, minHeight = 46.dp) {
                    kept?.clear()
                    open(e)
                }
            }
            Rule()
        }
        // each list from its top
        key(scenes) {
            if (scenes) {
                Txt("New scenario on a map", Type.Small + 0.5f, Look.Dim)
                SlideRow {
                    for (m in Data.ownMaps() + Data.BATTLE_MAPS.values) MapCard(m, false) {
                        open(SceneEdit(m, name("${m.name} scenario")))
                    }
                }
            } else
                Field("New map", 88.dp) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Choice(MapEdit.SIZES.mapIndexed { i, (n, _, _) -> i to n }, size) {
                            size = it
                        }
                        Choice(MapEdit.THEMES.map { it to landName(it) }, theme) { theme = it }
                    }
                }
            Rule()
            Txt("Or start from a copy", Type.Small + 0.5f, Look.Dim)
            SlideRow {
                for (m in (if (scenes) Data.SCENARIOS else Data.BATTLE_MAPS).values) MapCard(
                    m,
                    false,
                ) {
                    val n = name(m.name + " copy")
                    open(if (scenes) SceneEdit(m, n) else MapEdit.from(m, n))
                }
            }
            if (mine.isNotEmpty()) {
                Rule()
                Txt(if (scenes) "Your scenarios" else "Your maps", Type.Small + 0.5f, Look.Dim)
            }
            mine.forEachIndexed { i, m ->
                if (i > 0) Rule()
                Row(
                    Modifier.fillMaxWidth(),
                    Arrangement.spacedBy(6.dp),
                    Alignment.CenterVertically,
                ) {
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
                    key(m.id) {
                        SureBtn("Delete", "Tap again") {
                            store?.delete(m)
                            Data.forget(m.id)
                            mine = own()
                            said = ""
                        }
                    }
                    host.saveFile?.let { send ->
                        QuietBtn("Export") { send(m.name, MapText.text(m)) { said = it } }
                    }
                    TextBtn("Edit", minHeight = 46.dp) {
                        open(
                            (if (scenes) SceneEdit(m) else MapEdit.from(m)).also {
                                it.file = store?.fileOf(m) ?: ""
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Either editor: its name and buttons along the top, its tools down the left ([LandTools] or
 * [SceneTools]), and a line at the bottom about what is still wrong or what a tap does.
 */
@Composable
internal fun EditorHud(host: Host, s: Hud, backs: Int, leave: () -> Unit, test: () -> Unit) {
    val e = s.edit ?: return
    val tap = LocalTap.current
    val land = e.land
    val scene = e.scene
    // the land of a scenario: this goes back to the scenario, not out of the editor
    val inner = land?.forScene == true
    var asking by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val setup = remember { SceneSetup() }
    val ready = e.problems.isEmpty()
    val close = {
        if (e.changed) asking = "leave"
        else if (inner) host.game { it.landDone(false) } else leave()
    }
    // the Back button or Esc: put away what is open, or leave, asking first if there are changes
    val before = remember { backs }
    LaunchedEffect(backs) { if (backs > before) close() }
    fun save() {
        val store = host.maps ?: return
        val was = e.name
        host.game { g ->
            val now = g.saveEdit(store)
            note =
                if (now == null) "It could not be saved. Is this device out of space?"
                else
                    (if (now == was) "Saved. "
                    else "Saved as $now, because $was exists already. ") +
                        if (scene != null) "It is under Scenarios when you set up a battle."
                        else "It is in the list of maps for a battle."
        }
    }
    LaunchedEffect(e.changed) { if (e.changed) note = "" }
    // every base has its letter over it, as players will see it in the room. Under the panels, so
    // they never hide a button
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val roomy = maxHeight >= 400.dp
        e.sides.forEachIndexed { i, sd ->
            if (sd.x in 0f..1f && sd.y in 0f..1f)
                SideChip(
                    letter(i),
                    sd.color,
                    24.dp,
                    modifier = Modifier.offset(maxWidth * sd.x - 12.dp, maxHeight * sd.y - 12.dp),
                )
        }
        CompositionLocalProvider(LocalAccent provides Look.Blue) {
            Box(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)
            ) {
                if (scene?.picking != null) {
                    PickBar(host, e, scene.picking!!, Modifier.align(Alignment.TopCenter))
                    return@Box
                }
                // the name gives way to the buttons where there is little room
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.weight(1f)) {
                        Row(
                            Modifier.height(tap)
                                .panel()
                                .clickable(enabled = !inner) {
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
                                    if (scene != null)
                                        plural(scene.scene.units.size, "unit") +
                                            ", " +
                                            plural(scene.scene.plot.goals.size, "goal")
                                    else "${e.w} × ${e.h}, ${plural(e.sides.size, "base")}",
                                    11.5f,
                                    Look.Dim,
                                    lineHeight = 1.15f,
                                    lines = 1,
                                )
                            }
                            if (!inner) Icon(Icons.PEN, 17.dp, Look.Blue)
                        }
                    }
                    IconBtn(Icons.UNDO, "Undo", enabled = e.canUndo) { host.game { it.editUndo() } }
                    TextBtn("Mirror", on = e.mirror, minHeight = tap) {
                        host.game { it.editMirror() }
                    }
                    if (land != null)
                        TextBtn("Map: ${landName(land.theme)}", minHeight = tap) {
                            val t = MapEdit.THEMES
                            host.game { it.editTheme(t[(t.indexOf(land.theme) + 1) % t.size]) }
                        }
                    else TextBtn("Setup", minHeight = tap) { setup.open = true }
                    if (inner)
                        TextBtn(
                            "Use this land",
                            enabled = ready,
                            main = true,
                            minHeight = tap,
                            sound = "buy",
                        ) {
                            host.game { it.landDone(true) }
                        }
                    else {
                        TextBtn("Try it", enabled = ready, minHeight = tap, sound = "execute") {
                            test()
                        }
                        TextBtn(
                            "Save",
                            enabled = host.maps != null && ready,
                            main = e.changed && ready,
                            minHeight = tap,
                            sound = "buy",
                        ) {
                            save()
                        }
                    }
                    IconBtn(Icons.X, "Close") { close() }
                }
                // as in a battle: only there when there is something to put back
                if (e.viewMoved)
                    Box(Modifier.align(Alignment.TopEnd).padding(top = tap + 8.dp)) {
                        IconBtn(Icons.NORTH, "Put the view back", key = "R") {
                            host.game { it.resetView() }
                        }
                    }
                Box(Modifier.align(Alignment.TopStart).padding(top = tap + 8.dp)) {
                    if (land != null) LandTools(host, land)
                    else if (scene != null)
                        CompositionLocalProvider(
                            LocalAccent provides Color(0xFF000000 or s.color.toLong())
                        ) {
                            SceneTools(host, scene, roomy)
                        }
                }
                Box(Modifier.align(Alignment.BottomStart)) {
                    if (scene != null) SideRow(host, e, scene.side)
                    else if (land!!.canMix) LandRow(host, land)
                }
                val line =
                    e.refused.takeIf { it != "" }?.let { "$it." }
                        ?: note.takeIf { it != "" }
                        ?: scene?.takeIf { it.unit != "" }?.let { sceneHint(it) }
                        ?: e.problems.firstOrNull()?.let { "$it." }
                        ?: when {
                            inner -> "Units and goals that no longer have a place are taken out."
                            scene == null ->
                                "Ready to play. Save it to use it in battles, or try it against bots first."
                            else -> sceneHint(scene)
                        }
                Txt(
                    line,
                    14f,
                    if (e.refused == "" && (note != "" || ready || scene?.unit?.isEmpty() == false))
                        Look.Ink
                    else Look.Energy,
                    center = true,
                    modifier =
                        Modifier.align(Alignment.BottomEnd)
                            .padding(
                                start =
                                    if (scene != null) 60.dp + 51.dp * e.sides.size.coerceAtLeast(2)
                                    else 268.dp
                            )
                            .widthIn(max = 480.dp)
                            .panel(Look.shape)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
    // the pages are not in the colour of the side whose units are placed
    if (scene != null && setup.open && scene.picking == null)
        CompositionLocalProvider(LocalAccent provides Look.Blue) {
            SetupPages(host, e, scene, setup)
        }
    CompositionLocalProvider(LocalAccent provides Look.Blue) {
        when (asking) {
            "name" ->
                Prompt(
                    host,
                    if (scene != null) "Name of the scenario" else "Name of the map",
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
                    title =
                        if (inner) "Keep the changes to the land?"
                        else "There are changes not saved yet",
                    note =
                        if (ready) ""
                        else
                            "${if (inner) "It can't be used" else "It can't be saved"} yet: ${e.problems.first().replaceFirstChar { it.lowercase() }}.",
                    footer = {
                        QuietBtn(if (inner) "Discard them" else "Leave without saving") {
                            asking = ""
                            if (inner) host.game { it.landDone(false) } else leave()
                        }
                        if (ready && (inner || host.maps != null))
                            TextBtn(if (inner) "Keep them" else "Save and leave", main = true) {
                                asking = ""
                                if (inner) host.game { it.landDone(true) }
                                else {
                                    save()
                                    leave()
                                }
                            }
                        else TextBtn("Keep editing", main = true) { asking = "" }
                    },
                ) {}
        }
    }
}

/** What a finger paints. With Look picked, one finger moves the view; two fingers always do. */
@Composable
private fun LandTools(host: Host, l: LandHud) =
    Column(Modifier.width(222.dp).panel().padding(5.dp), Arrangement.spacedBy(4.dp)) {
        for (row in MapEdit.BRUSHES.chunked(3)) Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (b in row) Tool(b.name, l.brush == b.ch) { host.game { it.editBrush(b.ch) } }
        }
    }

/** One tool of a palette, by its name. */
@Composable
internal fun RowScope.Tool(name: String, on: Boolean, color: Color = Look.Ink, pick: () -> Unit) =
    Btn(
        Modifier.weight(1f),
        on = on,
        minHeight = 44.dp,
        pad = PaddingValues(horizontal = 3.dp),
        onClick = pick,
    ) {
        Txt(name, 13f, color, bold = true, lines = 1)
    }

/**
 * What a tile looks like, apart from what it is: paint any tile with the look of another kind of
 * land.
 */
@Composable
private fun LandRow(host: Host, l: LandHud) =
    Row(
        Modifier.panel().padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        Arrangement.spacedBy(5.dp),
        Alignment.CenterVertically,
    ) {
        Txt("Paint", Type.Small, Look.Dim, modifier = Modifier.padding(end = 3.dp))
        for (b in MapEdit.LANDS) {
            val on = l.brush == b.ch
            val land = Terrain.THEMES.getValue(MapText.LANDS[MapText.LAND_CHARS.indexOf(b.ch)])
            Box(
                Modifier.size(46.dp)
                    .clip(Look.small)
                    .background(Color(0xFF000000 or land.a.toLong()))
                    .border(if (on) 3.dp else 1.dp, if (on) Color.White else Look.Line, Look.small)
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
                    modifier = Modifier.fillMaxWidth().background(Color(0x99000000)),
                    center = true,
                    lineHeight = 1.3f,
                )
            }
        }
    }

/** "1 unit", "3 units". */
internal fun plural(n: Int, one: String) = "$n $one${if (n == 1) "" else "s"}"

/**
 * What a kind of land is called. The space station is Space, because Station is what a power
 * station is called in the editor.
 */
internal fun landName(id: String) = if (id == "station") "Space" else id.cap()
