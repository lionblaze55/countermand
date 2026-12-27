package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.NetLast
import io.github.lionblaze55.countermand.core.sim.Rules

/**
 * Multiplayer, over the main menu: make a room or join one, by a code over the internet or on the local network.
 * Once this device is in a room, the room's lobby takes the panel over until the battle starts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun MultiPanel(host: Host, room: NetHud?, found: List<Pair<String, String>>, last: NetLast?, rules: MutableState<Rules>, close: () -> Unit) {
    // [room], [found] and [last] are handed down afresh whenever they change, so that the room opens the moment there is one and fills as players arrive. Read from the game here
    // instead, they would only be looked at when something else redrew this panel: that was the fault where Host did nothing until the panel was left and opened again.
    var view by remember { mutableStateOf("") }   // "", "name", "code", "lan", "address"
    var name by remember { mutableStateOf(host.playerName.ifEmpty { "Player" }) }; var typed by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { host.game { it.scanLan(false) } } }
    if (room != null) { Lobby(host, room, rules) { host.game { it.leaveNet() }; view = "" }; return }
    when (view) {
        "name" -> Prompt(host, "Your name tag", "", typed, 12, "Use this name", { typed = it }, "Cancel", { view = "" }) { name = typed.trim(); host.playerName = name; view = "" }
        "code" -> Dialog(560, footer = { TextBtn("Back") { view = "" }; TextBtn("Join", main = true, enabled = typed.length == 6, sound = "execute") { val c = typed; val n = name; host.game { it.joinRoom("code", n, c) } } }) {
            Typing("Room code", typed.chunked(3).joinToString(" "), 24f, 3f); Txt("Six characters. The host sees them at the top of their room.", 13f, Look.Dim); Keys(typed, 6, KeyRows.CODE) { typed = it } }
        "lan" -> Dialog(560, footer = { TextBtn("Back") { host.game { it.scanLan(false) }; view = "" }; TextBtn("Type an address") { typed = ""; view = "address" } }) {
            Txt("Join on this network", 20f, bold = true)
            if (found.isEmpty()) Txt("Looking for battles on this network. The host must have chosen Host on this network, and both devices must be on the same Wi-Fi or cable network. If nothing shows up, type the address on the host\'s screen.", 13.5f, Look.Dim)
            for ((address, who) in found) Row(Modifier.fillMaxWidth().clip(Look.small).background(Look.Button).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Txt(who, 15.5f, bold = true, lines = 1); Txt(address, 12.5f, Look.Dim) }
                TextBtn("Join", main = true, minHeight = 42.dp, sound = "execute") { val n = name; host.game { it.joinRoom("lan", n, address) } } }
        }
        "address" -> Dialog(480, footer = { TextBtn("Back") { view = "lan" }; TextBtn("Join", main = true, enabled = typed.count { it == '.' } == 3 && typed.last() != '.', sound = "execute") { val a = typed; val n = name; host.game { it.joinRoom("lan", n, a) } } }) {
            Typing("Address", typed); Txt("It is at the top of the host\'s room, like 192.168.1.20", 13f, Look.Dim); Keys(typed, 15, KeyRows.ADDRESS) { typed = it } }
        else -> Dialog(600, footer = { TextBtn("Back") { close() } }) {
            // everything on one screen of a phone held sideways: nothing to host or join with is below the fold
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Txt("Multiplayer", 22f, bold = true, modifier = Modifier.weight(1f))
                Txt("Playing as", 13f, Look.Dim); Txt(name, 15.5f, bold = true, lines = 1); TextBtn("Change name", size = 13.5f, minHeight = 38.dp) { typed = name; view = "name" } }
            // the battle this device was in when the game was last closed, if it was not left on purpose
            last?.let { l -> Row(Modifier.fillMaxWidth().clip(Look.small).background(Look.Button).border(1.dp, LocalAccent.current, Look.small).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Txt("Your last battle may still be going", 15.5f, bold = true, lines = 1)
                    Txt((if (l.kind == "code") "Room ${l.info.chunked(3).joinToString(" ")}" else if (l.host) "On this network" else "On this network, at ${l.info}") + (if (l.host) ". You were the host; the others rejoin after you." else "."), 12.5f, Look.Dim) }
                TextBtn("Disconnect", minHeight = 42.dp) { host.game { it.forgetRoom() } }
                TextBtn("Rejoin", main = true, minHeight = 42.dp, sound = "execute") { host.game { it.rejoin() } } } }
            @Composable fun way(title: String, how: String, hostIt: () -> Unit, joinIt: () -> Unit) = Row(Modifier.fillMaxWidth().clip(Look.small).background(Look.Button).padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Txt(title, 15.5f, bold = true, lines = 1); Txt(how, 12.5f, Look.Dim, lines = 1) }
                TextBtn("Host", main = true, minHeight = 42.dp, sound = "execute") { hostIt() }; TextBtn("Join", minHeight = 42.dp) { joinIt() } }
            way("Over the internet", "A six-character room code. Nothing to set up.", { val n = name; host.game { it.hostRoom("code", n) } }) { typed = ""; view = "code" }
            way("On this network", "Same Wi-Fi or cable network. No internet needed.", { val n = name; host.game { it.hostRoom("lan", n) } }) { host.game { it.scanLan(true) }; view = "lan" }
        }
    }
}

/** The room before the battle: who sits where and on which team. The host picks the map and the rules, fills empty bases with bots, and starts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Lobby(host: Host, room: NetHud, rules: MutableState<Rules>, leave: () -> Unit) {
    var tab by remember { mutableStateOf("Players") }
    // the rules chosen on the Rules tab are the room's rules
    if (room.host) LaunchedEffect(rules.value) { val r = rules.value; host.game { g -> g.net { it.setRules(r) } } }
    val closed = room.phase == "closed" || room.state == "failed"
    Dialog(700, footer = { TextBtn(if (closed) "Back" else "Leave the room") { leave() }
        val mine = room.slots.firstOrNull { it.mine }
        if (room.host && !closed) TextBtn("Play", main = true, enabled = room.canStart == "" && room.state == "online", sound = "execute") { host.game { g -> g.net { it.start() } } }
        // a guest says when they are ready; the host can only start once everyone has
        if (!room.host && !closed && mine != null) TextBtn(if (mine.ready) "Not ready after all" else "Ready", main = !mine.ready, sound = if (mine.ready) "click" else "buy") { val on = !mine.ready; host.game { g -> g.net { it.ready(on) } } } }, header = {
        // the room's code or address, its tabs and how the connection is stay in view while the list under them scrolls
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Column {
                Txt(if (room.kind == "code") "Room code" else if (room.host) "Your address" else "Host", 12f, Look.Dim, lineHeight = 1.1f)
                Txt(if (room.kind == "code") room.info.chunked(3).joinToString(" ") else room.info, if (room.kind == "code") 26f else 18f, LocalAccent.current, bold = true, spacing = if (room.kind == "code") 3f else 0f, lineHeight = 1.1f) }
            if (room.host && !closed) Row(Modifier.padding(start = 8.dp), Arrangement.spacedBy(6.dp)) { for (t in listOf("Players", "Map", "Rules")) TextBtn(t, on = tab == t, size = 14f, minHeight = 40.dp) { tab = t } }
            Spacer(Modifier.weight(1f))
            Txt(when (room.state) { "online" -> if (room.host) "Others can join now" else "Connected"; "connecting" -> "Connecting"; "reconnecting" -> "Connection lost, trying again"; else -> "Not connected" }, 13.5f, if (room.state == "online") Look.Ok else Look.Energy)
        }
        if (room.note != "") Txt(room.note, 14f, Look.Energy) }) {
        if (closed) return@Dialog
        when (if (room.host) tab else "Players") {
            "Map" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (m in Data.BATTLE_MAPS.values + Data.ownMaps()) Pick(m.name, "${m.starts.size} sides", room.map == m.id) { host.game { g -> g.net { it.setMap(m.id) } } } }
            "Rules" -> RulesTab(rules)
            else -> {
                if (room.slots.isEmpty()) Txt("Waiting for the host to answer.", 14f, Look.Dim)
                else Txt("${room.mapName}, ${room.rules.len.toInt()} s turns, ${room.rules.start} energy to start, ${if (room.rules.plan == 0) "no limit on planning" else "${room.rules.plan} s to plan"}. " + (if (room.host) "Bases with the same team number fight together, and the sides need not be even." else "Tap Ready when it looks right: the host can start once everyone is ready."), 13f, Look.Dim)
                room.slots.forEachIndexed { i, s ->
                    Row(Modifier.fillMaxWidth().clip(Look.small).background(Look.Button).padding(start = 12.dp, end = 6.dp, top = 3.dp, bottom = 3.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(Look.small).background(Color(0xFF000000 or Data.COLORS[i % Data.COLORS.size].toLong()).copy(alpha = if (s.kind == "human" || s.kind == "ai") 1f else 0.25f)))
                        Txt("${i + 1}", 13f, Look.Dim)
                        Txt(when (s.kind) { "human" -> s.name + if (s.mine) " (you)" else ""; "ai" -> "Bot, ${s.level}"; "open" -> "Open for a player"; else -> "Closed" }, 15.5f, if (s.kind == "human" || s.kind == "ai") Look.Ink else Look.Dim, bold = s.kind == "human", lines = 1, modifier = Modifier.weight(1f))
                        if (s.kind == "human") Txt(if (s.ready) "Ready" else "Not ready", 13.5f, if (s.ready) Look.Ok else Look.Energy, bold = true)
                        if (room.host && s.kind != "human") TextBtn(when (s.kind) { "open" -> "Add a bot"; "ai" -> if (s.level == "hard") "Close" else "Harder"; else -> "Open" }, size = 13.5f, minHeight = 38.dp) { host.game { g -> g.net { it.cycle(i) } } }
                        if (s.kind == "human" || s.kind == "ai") { if (room.host) TextBtn("Team ${s.team + 1}", size = 13.5f, minHeight = 38.dp) { host.game { g -> g.net { it.team(i) } } } else Txt("Team ${s.team + 1}", 13.5f, Look.Dim, modifier = Modifier.padding(end = 8.dp)) }
                    }
                }
                if (room.host) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextBtn("Every base for itself", size = 13.5f, minHeight = 42.dp) { host.game { g -> g.net { it.teams(false) } } }; TextBtn("Two teams", size = 13.5f, minHeight = 42.dp) { host.game { g -> g.net { it.teams(true) } } }
                    if (room.canStart != "") Txt(room.canStart, 13.5f, Look.Energy) }
            }
        }
    }
}

/** Asked once, the first time the game is opened: the name other players will see. It can be changed later under Multiplayer. */
@Composable internal fun NamePrompt(host: Host, done: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    Prompt(host, "Your name tag", "Other players see it in multiplayer. It can be changed later under Multiplayer.", typed, 12, "That is me", { typed = it }, "Skip", { done("Player") }) { done(typed.trim()) }
}
