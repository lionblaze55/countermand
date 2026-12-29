/*
 * What only the scenario editor has: the units to place, picking a spot on the board, and the pages
 * under Setup for the briefing, the sides, the goals, the events and the rules.
 *
 * Goals and events are made of clauses (data/Plot.kt). [ClauseFields] makes the controls for any of
 * them from the parts its kind has, so a new kind of goal needs nothing here.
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
import io.github.lionblaze55.countermand.core.data.Clause
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.Kind
import io.github.lionblaze55.countermand.core.data.Part
import io.github.lionblaze55.countermand.core.data.Plot
import io.github.lionblaze55.countermand.core.data.words
import io.github.lionblaze55.countermand.core.game.At
import io.github.lionblaze55.countermand.core.game.EditHud
import io.github.lionblaze55.countermand.core.game.Picking
import io.github.lionblaze55.countermand.core.game.Scene
import io.github.lionblaze55.countermand.core.game.SceneHud
import io.github.lionblaze55.countermand.core.game.editLand
import io.github.lionblaze55.countermand.core.game.editPick
import io.github.lionblaze55.countermand.core.game.editPickSize
import io.github.lionblaze55.countermand.core.game.editPicked
import io.github.lionblaze55.countermand.core.game.editScene
import io.github.lionblaze55.countermand.core.game.editSide
import io.github.lionblaze55.countermand.core.game.editUnit

/** What a tap on the board does right now, or what there is left to do. */
internal fun sceneHint(sc: SceneHud): String =
    when {
        sc.unit == "-" -> "Tap a unit to take it off the map."
        sc.unit != "" ->
            "Tap to place ${Data.T.getValue(sc.unit).name} for side ${letter(sc.side)}."
        sc.scene.plot.goals.isEmpty() ->
            "Pick a side and a unit, then tap where it starts. Goals and events are under Setup."
        else -> "Ready to play. Save it to use it in battles, or try it against bots first."
    }

/** The units to place, in the groups of the lists in a battle and in the colour of their side. */
@Composable
internal fun SceneTools(host: Host, sc: SceneHud, roomy: Boolean) =
    // on a low screen the list does without its headings, to fit over the row of sides
    Column(Modifier.width(336.dp).panel().padding(5.dp), Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((u, name) in listOf("" to "Look", "-" to "Remove")) Tool(name, sc.unit == u) {
                host.game { it.editUnit(u) }
            }
            Tool("Edit land", false) { host.game { it.editLand() } }
        }
        // a few groups to a row; every button is as wide as a sixth of the panel
        for (row in
            listOf(
                Data.VEHICLE_GROUPS.take(2),
                Data.VEHICLE_GROUPS.drop(2) + Data.STRUCTURE_GROUPS.take(2),
                Data.STRUCTURE_GROUPS.drop(2),
            )) Row(horizontalArrangement = Arrangement.spacedBy(if (roomy) 4.dp else 9.dp)) {
            for ((name, kinds) in row) Column(Modifier.weight(kinds.size.toFloat())) {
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
                    for (u in kinds) UnitBtn(host, u, sc.unit == u, Modifier.weight(1f)) {
                        host.game { it.editUnit(u) }
                    }
                }
            }
            val left = 6 - row.sumOf { it.second.size }
            if (left > 0) Spacer(Modifier.weight(left.toFloat()))
        }
    }

/** Whose units are placed. */
@Composable
internal fun SideRow(host: Host, e: EditHud, now: Int) =
    Row(
        Modifier.panel().padding(start = 10.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        Arrangement.spacedBy(5.dp),
        Alignment.CenterVertically,
    ) {
        Txt("Side", Type.Small, Look.Dim, modifier = Modifier.padding(end = 3.dp))
        SideChips(host, e, now) { i -> host.game { it.editSide(i) } }
    }

/** A side to pick, by its letter. */
@Composable
private fun SideChips(host: Host, e: EditHud, now: Int, pick: (Int) -> Unit) =
    e.sides.forEachIndexed { i, sd ->
        Box(
            Modifier.clip(Look.small).clickable {
                host.sound("click")
                pick(i)
            }
        ) {
            SideChip(letter(i), sd.color, 46.dp, if (now == i) Color.White else null)
        }
    }

/** While a place is being picked: what to tap, how large an area is, and a way out. */
@Composable
internal fun PickBar(host: Host, e: EditHud, p: Picking, modifier: Modifier) {
    OnBack { host.game { it.editPicked(false) } }
    Row(
        modifier.panel(Look.shape).padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        val area = p.part == Part.AREA
        Txt(
            e.refused.ifEmpty {
                when (p.part) {
                    Part.UNIT -> "Tap a unit, a building, a headquarters or a station"
                    Part.STATION -> "Tap a power station"
                    Part.SPOT -> "Tap where they should appear"
                    else -> if (p.clause.placed) "Tap to move it" else "Tap the middle of the area"
                }
            },
            14.5f,
            if (e.refused == "") Look.Ink else Look.Energy,
            lines = 1,
            modifier = Modifier.padding(end = 6.dp),
        )
        if (area)
            Stepper(p.clause.r, Clause.range(Part.AREA, p.clause.kind).toList(), ::across) { r ->
                host.game { it.editPickSize(r) }
            }
        QuietBtn("Cancel") { host.game { it.editPicked(false) } }
        if (area)
            TextBtn("Done", main = true, enabled = p.clause.placed, minHeight = 46.dp) {
                host.game { it.editPicked(true) }
            }
    }
}

private fun across(r: Int) = if (r == 0) "1 tile" else "${r * 2 + 1} tiles"

/** Where in Setup the player is. It stays while they are at the board to pick a place. */
class SceneSetup {
    var open by mutableStateOf(false)
    var tab by mutableStateOf(TABS[0])
    /** The goal, or the part of an event, that is open. */
    var at by mutableStateOf<At?>(null)

    internal companion object {
        val TABS = listOf("Story", "Sides", "Goals", "Events", "Rules")
    }
}

/** Setup: everything about a scenario that is not on the board. */
@Composable
internal fun SetupPages(host: Host, e: EditHud, sc: SceneHud, st: SceneSetup) {
    var writing by remember { mutableStateOf(false) }
    fun change(f: (Scene) -> Scene) = host.game { it.editScene(f) }
    val close = {
        st.at = null
        st.open = false
    }
    val at = st.at
    if (at != null) {
        val c = sc.scene.clause(at)
        if (at.goal < 0 && at.act < 0) EventPage(host, e, sc, st, at, close)
        else
            Sheet(
                700,
                close,
                c?.kind?.label ?: "",
                onBack = { st.at = if (at.goal >= 0) null else At(event = at.event) },
                note = c?.wrong(sc.map)?.let { if (it == "") "" else "$it." } ?: "",
                noteColor = Look.Energy,
                footer = {
                    QuietBtn("Delete") {
                        change { it.put(at, null) }
                        st.at = if (at.goal >= 0) null else At(event = at.event)
                    }
                    TextBtn("Done", main = true) {
                        st.at = if (at.goal >= 0) null else At(event = at.event)
                    }
                },
            ) {
                if (c != null) ClauseFields(host, e, sc, at, c)
            }
        return
    }
    val plot = sc.scene.plot
    Sheet(
        744,
        close,
        "Setup",
        SceneSetup.TABS,
        st.tab,
        { st.tab = it },
        note =
            when (st.tab) {
                "Sides" ->
                    "Players bring their own colours, and a host can still change who plays where."
                "Goals" ->
                    "A team wins when all its goals are done, or when no enemy headquarters is left."
                "Events" -> "Events happen between turns."
                "Rules" -> "Used whenever this scenario is played. A host can still change them."
                else -> ""
            },
    ) {
        when (st.tab) {
            "Story" -> {
                Written(
                    plot.brief,
                    "Tap to write a briefing. Players read it before the first turn.",
                ) {
                    writing = true
                }
                Field("Name") { Txt(e.name, Type.Head, bold = true, lines = 1) }
                Field("Map") {
                    Txt(
                        "${e.w} by ${e.h}, ${landName(sc.map.theme).lowercase()}",
                        Type.Body,
                        modifier = Modifier.weight(1f),
                    )
                    TextBtn("Edit land", minHeight = 44.dp) {
                        close()
                        host.game { it.editLand() }
                    }
                }
            }
            "Sides" -> SidesTab(e, sc, ::change)
            "Goals" -> {
                if (plot.goals.isEmpty())
                    Txt(
                        "No goals yet: the last headquarters standing wins, as in any battle.",
                        Type.Body,
                        Look.Dim,
                    )
                plot.goals.forEachIndexed { i, g ->
                    if (i > 0) Rule()
                    ClauseLine(e, sc, g, { st.at = At(goal = i) }) {
                        change { it.put(At(goal = i), null) }
                    }
                }
                if (plot.goals.size < Plot.MAX_GOALS)
                    AddRow("Add a goal", Kind.GOALS) { k ->
                        add(host, st, At(goal = plot.goals.size), k)
                    }
            }
            "Events" -> {
                if (plot.events.isEmpty())
                    Txt(
                        "Nothing happens by itself yet. An event can show a message, bring in vehicles, give energy or end the battle.",
                        Type.Body,
                        Look.Dim,
                    )
                plot.events.forEachIndexed { i, h ->
                    if (i > 0) Rule()
                    val then =
                        h.acts
                            .joinToString(". ") {
                                it.words(sc.map, ::side).trimEnd('.').replaceFirstChar { c ->
                                    c.uppercase()
                                }
                            }
                            .ifEmpty { "Nothing happens then yet" }
                    ClauseLine(e, sc, h.on, { st.at = At(event = i) }, then) {
                        change { it.put(At(event = i), null) }
                    }
                }
                if (plot.events.size < Plot.MAX_EVENTS)
                    AddRow("Add an event, when", Kind.WHENS) { k ->
                        add(host, st, At(event = plot.events.size), k)
                    }
            }
            "Rules" ->
                RulesTab(plot.rules) { r -> change { it.copy(plot = it.plot.copy(rules = r)) } }
        }
    }
    if (writing)
        Write(host, "Briefing", plot.brief, Plot.MAX_BRIEF, { writing = false }) { t ->
            change { it.copy(plot = it.plot.copy(brief = Plot.flat(t))) }
        }
}

private fun side(i: Int) = "side ${letter(i)}"

/** Adds a clause and opens it. One about a place goes to the board first, to pick it. */
private fun add(host: Host, st: SceneSetup, at: At, k: Kind) {
    host.game { g ->
        g.editScene { it.put(at, Clause.new(k)) }
        if (k != Kind.TAKEN) g.editPick(at)
    }
    st.at = at
}

/** An event: what brings it about, and what happens then. */
@Composable
private fun EventPage(
    host: Host,
    e: EditHud,
    sc: SceneHud,
    st: SceneSetup,
    at: At,
    close: () -> Unit,
) {
    val h = sc.scene.plot.events.getOrNull(at.event)
    fun change(f: (Scene) -> Scene) = host.game { it.editScene(f) }
    Sheet(
        700,
        close,
        "Event",
        onBack = { st.at = null },
        note = h?.on?.wrong(sc.map)?.let { if (it == "") "" else "$it." } ?: "",
        noteColor = Look.Energy,
        footer = {
            QuietBtn("Delete") {
                change { it.put(at, null) }
                st.at = null
            }
            TextBtn("Done", main = true) { st.at = null }
        },
    ) {
        if (h == null) return@Sheet
        ClauseFields(host, e, sc, at, h.on)
        Rule()
        Txt("Then", Type.Head, bold = true)
        h.acts.forEachIndexed { i, a ->
            if (i > 0) Rule()
            ClauseLine(e, sc, a, { st.at = at.copy(act = i) }) {
                change { it.put(at.copy(act = i), null) }
            }
        }
        if (h.acts.size < Plot.MAX_ACTS)
            AddRow("", Kind.THENS) { k -> add(host, st, at.copy(act = h.acts.size), k) }
    }
}

/** One goal, cause or effect in a list: whose it is, what it says, and what is still missing. */
@Composable
private fun ClauseLine(
    e: EditHud,
    sc: SceneHud,
    c: Clause,
    open: () -> Unit,
    more: String = "",
    delete: () -> Unit,
) {
    val play = LocalSound.current
    val wrong = c.wrong(sc.map)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable {
            play("click")
            open()
        },
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        if (Part.SIDE in c.kind.parts) SideChip(letter(c.side), e.sides.getOrNull(c.side)?.color)
        Column(Modifier.weight(1f)) {
            Txt(
                c.words(sc.map, ::side).replaceFirstChar { it.uppercase() },
                Type.Body,
                bold = true,
                lines = 2,
                lineHeight = 1.2f,
            )
            if (wrong != "") Txt("$wrong.", Type.Small, Look.Energy, lines = 1)
            else if (more != "") Txt(more, Type.Small, Look.Dim, lines = 2, lineHeight = 1.25f)
        }
        IconBtn(Icons.PEN, "Change", size = 44.dp, glyph = 18.dp, onClick = open)
        IconBtn(Icons.X, "Delete", size = 44.dp, glyph = 16.dp, onClick = delete)
    }
}

/** A button for every kind of thing that can be added. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRow(label: String, kinds: List<Kind>, add: (Kind) -> Unit) {
    if (label != "")
        Txt(label, Type.Small + 0.5f, Look.Dim, modifier = Modifier.padding(top = 4.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (k in kinds) TextBtn(k.label, size = 14f, minHeight = 44.dp) { add(k) }
    }
}

/** The controls for one goal, cause or effect: one for each part its kind has. */
@Composable
private fun ClauseFields(host: Host, e: EditHud, sc: SceneHud, at: At, c: Clause) {
    fun set(n: Clause) = host.game { g -> g.editScene { it.put(at, n) } }
    var writing by remember(at) { mutableStateOf(c.kind == Kind.SAY && c.text == "") }
    @Composable
    fun number(
        label: String,
        p: Part,
        now: Int,
        say: (Int) -> String = { "$it" },
        f: (Int) -> Clause,
    ) = Field(label) { Stepper(now, steps(p, c.kind), say) { set(f(it)) } }
    @Composable
    fun place(label: String, now: String) =
        Field(label) {
            if (c.placed) Txt(now, Type.Body, lines = 1, modifier = Modifier.padding(end = 14.dp))
            TextBtn(
                if (c.placed) "Pick another" else "Pick on the map",
                main = !c.placed,
                minHeight = 44.dp,
            ) {
                host.game { it.editPick(at) }
            }
        }
    for (p in c.kind.parts) when (p) {
        Part.SIDE,
        Part.AUDIENCE ->
            Field("Who") {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (p == Part.AUDIENCE)
                        TextBtn("Everyone", on = c.side < 0, minHeight = 46.dp) {
                            set(c.copy(side = -1))
                        }
                    SideChips(host, e, c.side) { set(c.copy(side = it)) }
                }
            }
        Part.UNIT -> place("Target", c.words(sc.map, ::side).target())
        Part.AREA -> place("Area", "${across(c.r)} across")
        Part.SPOT -> place("Where", "Marked on the map")
        Part.STATION ->
            Field("Station") {
                Choice(listOf(false to "Any", true to "One of them"), c.placed) { one ->
                    if (one) host.game { it.editPick(at) } else set(c.copy(x = -1, y = -1))
                }
            }
        Part.COUNT ->
            number(if (c.kind == Kind.STATIONS) "Stations" else "How many", p, c.n) {
                c.copy(n = it)
            }
        Part.TURNS ->
            number(if (c.kind == Kind.SURVIVE) "Turns" else "Turns in a row", p, c.turns) {
                c.copy(turns = it)
            }
        Part.AT -> number("Turn", p, c.n) { c.copy(n = it) }
        Part.EVERY ->
            number(
                "Again",
                p,
                c.turns,
                { if (it == 0) "Only once" else if (it == 1) "Every turn" else "Every $it turns" },
            ) {
                c.copy(turns = it)
            }
        Part.ENERGY -> number("Energy", p, c.n) { c.copy(n = it) }
        Part.VEHICLE ->
            Field("Vehicle") {
                CompositionLocalProvider(LocalAccent provides Color.White) {
                    Row(Modifier.weight(1f).widthIn(max = 540.dp), Arrangement.spacedBy(4.dp)) {
                        for (u in Data.VEHICLE_GROUPS.flatMap { it.second }) UnitBtn(
                            host,
                            u,
                            c.unit == u,
                            Modifier.weight(1f),
                        ) {
                            set(c.copy(unit = u))
                        }
                    }
                }
            }
        Part.TEXT -> Written(c.text, "Tap to write the message.") { writing = true }
    }
    if (writing)
        Write(host, "Message", c.text, Plot.MAX_TEXT, { writing = false }) {
            set(c.copy(text = Plot.flat(it)))
        }
}

/** What a goal is about, out of its sentence. */
private fun String.target() =
    removePrefix("Destroy ")
        .removePrefix("Protect ")
        .removeSuffix(" is destroyed")
        .replaceFirstChar { it.uppercase() }

/** The numbers a stepper goes through: one by one while they are small, then in larger steps. */
private fun steps(p: Part, k: Kind): List<Int> {
    val r = Clause.range(p, k)
    val nice =
        if (p == Part.ENERGY)
            listOf(50, 100, 150, 200, 300, 400, 500, 750, 1000, 1500, 2000, 3000, 5000)
        else (0..12) + listOf(15, 20, 25, 30, 40, 50, 60, 80, 99)
    return nice.filter { it in r }
}

/** Something written, in a box that opens the keyboard when tapped. */
@Composable
private fun Written(text: String, empty: String, write: () -> Unit) {
    val play = LocalSound.current
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(Look.small)
            .background(Look.Button)
            .border(1.dp, Look.Line, Look.small)
            .clickable {
                play("click")
                write()
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        Arrangement.spacedBy(10.dp),
        Alignment.CenterVertically,
    ) {
        Txt(
            text.ifEmpty { empty },
            Type.Body,
            if (text == "") Look.Dim else Look.Ink,
            modifier = Modifier.weight(1f),
            lineHeight = 1.3f,
        )
        Icon(Icons.PEN, 17.dp, LocalAccent.current)
    }
}

@Composable
private fun Write(
    host: Host,
    title: String,
    text: String,
    max: Int,
    done: () -> Unit,
    put: (String) -> Unit,
) {
    var typed by remember { mutableStateOf(text) }
    Prompt(
        host,
        title,
        "${typed.length} of $max letters",
        typed,
        max,
        "Use this",
        { typed = it },
        "Cancel",
        done,
        kind = "text",
        ready = { true },
    ) {
        put(typed)
        done()
    }
}

/** Whom each side is for, which team it is on, and what it starts with. */
@Composable
private fun SidesTab(e: EditHud, sc: SceneHud, change: ((Scene) -> Scene) -> Unit) =
    sc.scene.sides.forEachIndexed { i, sd ->
        if (i > 0) Rule()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 46.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            SideChip(letter(i), e.sides.getOrNull(i)?.color)
            Txt(
                "Side ${letter(i)}",
                Type.Head,
                bold = true,
                lines = 1,
                modifier = Modifier.weight(1f),
            )
            Choice(listOf(false to "Player", true to "Bot"), sd.bot) { bot ->
                change { s -> s.side(i) { it.copy(bot = bot) } }
            }
            if (sc.scene.sides.size > 2)
                TextBtn(
                    "Team ${sd.team + 1}",
                    Modifier.width(84.dp),
                    size = 13.5f,
                    minHeight = 44.dp,
                ) {
                    change { it.nextTeam(i) }
                }
            Icon(Icons.BOLT, 15.dp, Look.Energy, filled = true)
            Stepper(
                sd.energy,
                listOf(-1, 0, 100, 200, 300, 500, 750, 1000, 1500, 2000, 3000, 5000),
                { if (it < 0) "Default" else "$it" },
            ) { n ->
                change { s -> s.side(i) { it.copy(energy = n) } }
            }
        }
    }

/** A unit to place: its picture with its short name under it. */
@Composable
internal fun UnitBtn(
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
        "droid" to "Droid",
        "drone" to "Drone",
        "striker" to "Striker",
        "mech" to "Mech",
        "plasma" to "Plasmoid",
        "factory" to "Factory",
        "laser" to "Laser",
        "rocket" to "Rocket",
        "incend" to "Incend.",
        "repair" to "Repair",
        "silo" to "Silo",
        "reactor" to "Reactor",
        "aegis" to "Shield",
    )
