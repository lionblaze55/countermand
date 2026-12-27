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
import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import kotlinx.coroutines.delay
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.Saved
import io.github.lionblaze55.countermand.core.net.Session

/**
 * Multiplayer, over the main menu: make a room or join one, by a code over the internet or on the local network.
 * Once this device is in a room, the room's lobby takes the panel over until the battle starts.
 */
@Composable internal fun MultiPanel(host: Host, room: NetHud?, found: List<Pair<String, String>>, battles: List<Saved>, go: (Saved) -> Unit, close: () -> Unit, here: () -> Unit) {
    // [room], [found] and [battles] are handed down afresh whenever they change, so that the room opens the moment there is one and fills as players arrive. Read from the game here
    // instead, they would only be looked at when something else redrew this panel: that was the fault where Host did nothing until the panel was left and opened again.
    var view by remember { mutableStateOf("") }   // "", "name", "code", "lan", "address"
    var name by remember { mutableStateOf(host.playerName.ifEmpty { "Player" }) }; var typed by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { host.game { it.scanLan(false) } } }
    if (room != null) Lobby(host, room) { host.game { it.leaveNet() }; view = "" } else when (view) {
        // everything typed is typed with the device's own keyboard
        "name" -> Prompt(host, "Your name tag", "Other players see it in a battle.", typed, 12, "Use this name", { typed = it }, "Cancel", { view = "" }) { name = typed.trim(); host.playerName = name; view = "" }
        "code" -> Prompt(host, "Room code", "Six characters. The host sees them at the top of their room.", typed, 6, "Join", { typed = it }, "Cancel", { view = "" }, kind = "code", ready = { it.length == 6 }, sound = "execute") {
            val c = typed; val n = name; host.game { it.joinRoom("code", n, c) } }
        "address" -> Prompt(host, "Address", "It is at the top of the host\'s room, like 192.168.1.20", typed, 15, "Join", { typed = it }, "Cancel", { view = "lan" }, kind = "address", ready = { a -> a.count { it == '.' } == 3 && a.last() != '.' && a.first() != '.' }, sound = "execute") {
            val a = typed; val n = name; host.game { it.joinRoom("lan", n, a) } }
        "lan" -> Sheet(560, { host.game { it.scanLan(false) }; view = "" }, "Battles on this network",
            note = if (found.isEmpty()) "Looking. The host must have pressed Host for this network, and both devices must be on the same Wi-Fi or cable network." else "Not listed? Type the address on the host\'s screen.",
            footer = { TextBtn("Type an address") { typed = ""; view = "address" } }) {
            if (found.isEmpty()) Txt("None found yet", Type.Body, Look.Dim, modifier = Modifier.padding(vertical = 10.dp))
            found.forEachIndexed { i, (address, who) -> if (i > 0) Rule()
                Line(who, address) { TextBtn("Join", main = true, minHeight = 46.dp, sound = "execute") { val n = name; host.game { it.joinRoom("lan", n, address) } } } }
        }
        else -> Sheet(600, close, "Multiplayer", top = { Txt("Playing as", Type.Small, Look.Dim); Txt(name, Type.Head, bold = true, lines = 1); QuietBtn("Change name") { typed = name; view = "name" } }) {
            // the last battle with other people that is still going; any others are in the list of saved battles
            var offered = false; battles.firstOrNull { it.kind != "bots" }.also { offered = it != null }?.let { BattleLine(host, it, true, go) }
            // the two ways to play together, each on one line with both its buttons: nothing to host or join with is below the fold
            @Composable fun way(title: String, how: String, hostIt: () -> Unit, joinIt: () -> Unit) = Line(title, how) { TextBtn("Host", main = !offered, minHeight = 46.dp, sound = "execute") { hostIt() }; TextBtn("Join", minHeight = 46.dp) { joinIt() } }
            Rule()
            way("Over the internet", "A six-character room code. Nothing to set up.", { val n = name; host.game { it.hostRoom("code", n) } }) { typed = ""; view = "code" }
            Rule()
            way("On this network", "Same Wi-Fi or cable network. No internet needed.", { val n = name; host.game { it.hostRoom("lan", n) } }) { host.game { it.scanLan(true) }; view = "lan" }
            Rule()
            Line("On this device", "Everyone plans in turn and hands the device on.") { TextBtn("Set up", minHeight = 46.dp) { here() } }
        }
    }
}

/** The room before the battle: who sits where and on which team. The host picks the map and the rules, fills empty bases with bots, and starts.
 *  A tap outside this panel does nothing: leaving a room takes its own button, because it drops this device out of the battle. */
@Composable private fun Lobby(host: Host, room: NetHud, leave: () -> Unit) {
    var tab by remember { mutableStateOf("Players") }; var asked by remember { mutableStateOf(false) }
    fun set(f: (Session) -> Unit) = host.game { g -> g.net(f) }
    val closed = room.phase == "closed" || room.state == "failed"; val mine = room.slots.firstOrNull { it.mine }
    val state = when (room.state) { "online" -> if (room.host) "Others can join now" else "Connected"; "connecting" -> "Connecting"; "reconnecting" -> "Connection lost, trying again"; else -> "Not connected" }
    // Back has to be pressed twice: once could be an accident, and would drop this device (or, for the host, everyone) out
    if (asked) LaunchedEffect(Unit) { delay(4000); asked = false }
    Sheet(700, onDismiss = null, backKey = { if (closed || asked) leave() else asked = true },
        // the room's code or address, its tabs and how the connection is stay in view while the list under them scrolls
        head = { Column { Txt(if (room.kind == "code") "Room code" else if (room.host) "Your address" else "Host", Type.Tiny, Look.Dim, lineHeight = 1.1f)
            Txt(if (room.kind == "code") room.info.chunked(3).joinToString(" ") else room.info, if (room.kind == "code") 26f else 18f, LocalAccent.current, bold = true, spacing = if (room.kind == "code") 3f else 0f, lineHeight = 1.1f) } },
        tabs = if (!closed && room.slots.isNotEmpty()) ROOM_TABS else emptyList(), tab = tab, onTab = { tab = it },
        top = { Txt(state, Type.Small + 0.5f, if (room.state == "online") Look.Ok else Look.Energy, lines = 1) },
        note = when { asked -> if (room.host) "Press Back again to leave. That closes the room for everyone." else "Press Back again to leave the room."; room.note != "" -> room.note; closed -> ""; room.slots.isEmpty() -> "Waiting for the host to answer."; room.host && room.canStart != "" -> room.canStart
            else -> "${room.mapName}, ${room.rules.len.toInt()} s turns, ${room.rules.start} energy to start${if (room.rules.siege) ", siege from turn 26" else ""}, ${if (room.rules.plan == 0) "no limit on planning" else "${room.rules.plan} s to plan"}." + if (room.host) "" else " Tap Ready when it looks right." },
        noteColor = if (asked || room.note != "" || (room.host && room.canStart != "" && !closed)) Look.Energy else Look.Dim,
        footer = { QuietBtn(if (closed) "Back" else "Leave the room") { leave() }
            if (room.host && !closed) TextBtn("Start battle", main = true, enabled = room.canStart == "" && room.state == "online", sound = "execute") { host.game { g -> g.net { it.start() } } }
            // a guest says when they are ready; the host can only start once everyone has
            if (!room.host && !closed && mine != null) TextBtn(if (mine.ready) "Cancel ready" else "Ready", main = !mine.ready, sound = if (mine.ready) "click" else "buy") { val on = !mine.ready; host.game { g -> g.net { it.ready(on) } } } }) {
        if (closed) return@Sheet
        when (if (room.slots.isEmpty()) "Players" else tab) {
            "Map" -> if (room.host) MapRow(room.map) { id -> set { it.setMap(id) } } else Data.map(room.map).let { m -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                MapPicture(m, Modifier.size(260.dp, 150.dp).clip(Look.small).background(Color(0xFF0B1118)).padding(4.dp)); Column { Txt(m.name, Type.Title, bold = true); Txt("${m.w} by ${m.h}, ${m.starts.size} sides", Type.Body, Look.Dim); Txt("The host picks the map.", Type.Small, Look.Dim, modifier = Modifier.padding(top = 6.dp)) } } }
            "Rules" -> RulesTab(room.rules, if (room.host) ({ r -> set { it.setRules(r) } }) else null)
            else -> SideList(room, ::set)
        }
    }
}

/** Who plays at every base: a person, a bot of some level, or nobody; in which colour, and with more than two bases on which team. Used in a room and for a battle on this device. */
@Composable internal fun SideList(room: NetHud, set: ((Session) -> Unit) -> Unit) { val here = room.kind == "here"; val teams = room.slots.size > 2; val levels = Bot.BONUS.keys.toList()
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    room.slots.forEachIndexed { i, s -> if (i > 0) Rule(); val taken = s.kind == "human" || s.kind == "ai"
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val may = s.mine || here || (room.host && s.kind != "human")
            // the colour; with a light edge where a tap changes it
            Box(Modifier.size(44.dp).clip(Look.small).then(if (may && taken) Modifier.clickable { set { it.color(i) } } else Modifier), Alignment.Center) {
                Box(Modifier.size(22.dp).clip(Look.small).background(Color(0xFF000000 or Data.COLORS[s.color % Data.COLORS.size].toLong()).copy(alpha = if (taken) 1f else 0.2f)).then(if (may && taken) Modifier.border(1.5.dp, Color(0xB3FFFFFF), Look.small) else Modifier)) }
            Txt(when (s.kind) { "human" -> s.name + if (s.mine) " (you)" else ""; "ai" -> s.name; "open" -> "Waiting for a player"; else -> "Nobody" }, Type.Head, if (taken) Look.Ink else Look.Dim, bold = s.kind == "human", lines = 1, modifier = Modifier.weight(1f))
            if (s.kind == "human" && !here) Txt(if (s.host) "Host" else if (s.ready) "Ready" else "Not ready", Type.Small + 0.5f, if (s.host) Look.Dim else if (s.ready) Look.Ok else Look.Energy, bold = true)
            if (room.host && !here && s.kind == "human" && !s.mine) QuietBtn("Remove") { set { it.remove(i) } }
            // a bot's level goes round with every tap; everything else is picked outright
            if (s.kind == "ai") { if (room.host) TextBtn(s.level.cap(), size = 13.5f, minHeight = 44.dp) { set { it.seat(i, "ai", levels[(levels.indexOf(s.level) + 1) % levels.size]) } } else Txt(s.level.cap(), Type.Small + 0.5f, Look.Dim) }
            if (room.host && !s.mine && (here || s.kind != "human")) Choice(listOf((if (here) "human" else "open") to "Player", "ai" to "Bot", "closed" to "Nobody"), s.kind, height = 44.dp) { k -> set { it.seat(i, k) } }
            // with only two sides there are no teams to make
            if (taken && teams) { if (room.host) TextBtn("Team ${s.team + 1}", size = 13.5f, minHeight = 44.dp) { set { it.team(i) } } else Txt("Team ${s.team + 1}", Type.Small + 0.5f, Look.Dim, modifier = Modifier.padding(end = 8.dp)) }
        }
    } }
    if (room.host && teams) Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Txt("Teams", Type.Small + 0.5f, Look.Dim); QuietBtn("Every base for itself") { set { it.teams(false) } }; QuietBtn("Two teams") { set { it.teams(true) } } }
}

/** Asked once, the first time the game is opened: the name other players will see. It can be changed later under Multiplayer. */
@Composable internal fun NamePrompt(host: Host, done: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    Prompt(host, "Your name tag", "Other players see it in multiplayer. It can be changed later under Multiplayer.", typed, 12, "Use this name", { typed = it }, "Skip", { done("Player") }) { done(typed.trim()) }
}
