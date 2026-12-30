/*
 * Setting up a battle: the map, who plays (see Sides.kt) and the rules. A room and a battle on this device are
 * the same pages in another frame.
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
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.setUp
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.sim.Rules

/** The pages of setting up a battle, in a room and on this device alike. */
internal val ROOM_TABS = listOf("Map", "Players", "Rules")

/**
 * One of the [ROOM_TABS] of setting up a battle: the same pages in a room and on this device. The
 * host changes things with [set]; everyone else can only look.
 */
@Composable
internal fun SetupPage(room: NetHud, tab: String, set: ((Session) -> Unit) -> Unit) =
    when (tab) {
        "Map" -> MapTab(room, set)
        "Rules" -> RulesTab(room.rules, if (room.host) ({ r -> set { it.setRules(r) } }) else null)
        else -> SideList(room, set)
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
 * there are more than fit, and what the scenario is about; and the level of all the bots at once.
 * Whoever is not the host sees what was picked.
 */
@Composable
private fun MapTab(room: NetHud, set: ((Session) -> Unit) -> Unit) {
    val m = Data.map(room.map)
    var scenes by remember(room.host, room.map) { mutableStateOf(m.plot != null) }
    if (!room.host)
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
            val bots = room.slots.filter { it.kind == "ai" }
            if (bots.isNotEmpty()) {
                Txt("All bots", Type.Small + 0.5f, Look.Dim)
                Choice(
                    LEVELS.map { it to it.cap() },
                    bots.map { it.level }.distinct().singleOrNull() ?: "",
                ) { l ->
                    set { it.level(l) }
                }
            }
        }
        key(scenes) {
            SlideRow {
                for (x in
                    if (scenes) Data.SCENARIOS.values + Data.ownScenarios()
                    else Data.BATTLE_MAPS.values + Data.ownMaps()) MapCard(x, room.map == x.id) {
                    set { it.setMap(x.id) }
                }
            }
        }
    }
    if (m.plot != null && m.plot!!.brief != "" && (!room.host || scenes))
        Txt("${m.name}: ${m.plot!!.brief}", Type.Small + 0.5f, Look.Dim, lineHeight = 1.35f)
}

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

/**
 * A battle on this device: the map, who plays, and the rules. Against bots, or with [people] taking
 * turns on the device.
 */
@Composable
internal fun BotsPage(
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
        SetupPage(r, tab, ::set)
    }
}
