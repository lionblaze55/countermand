package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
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
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.NetSlot
import io.github.lionblaze55.countermand.core.game.Saved
import io.github.lionblaze55.countermand.core.game.hostRoom
import io.github.lionblaze55.countermand.core.game.joinRoom
import io.github.lionblaze55.countermand.core.game.leaveNet
import io.github.lionblaze55.countermand.core.game.scanLan
import io.github.lionblaze55.countermand.core.net.Session
import kotlinx.coroutines.delay

/**
 * Multiplayer, over the main menu: make a room or join one, by a code over the internet or on the
 * local network. Once this device is in a room, the room's lobby takes the panel over until the
 * battle starts.
 */
@Composable
internal fun MultiPanel(
    host: Host,
    room: NetHud?,
    found: List<Pair<String, String>>,
    battles: List<Saved>,
    go: (Saved) -> Unit,
    close: () -> Unit,
    here: () -> Unit,
) {
    // [room], [found] and [battles] are handed down afresh whenever they change, so that the room
    // opens the moment there is one and fills as players arrive. Read from the game here
    // instead, they would only be looked at when something else redrew this panel: that was the
    // fault where Host did nothing until the panel was left and opened again.
    var view by remember { mutableStateOf("") } // "", "name", "code", "lan", "address"
    var name by remember { mutableStateOf(host.playerName.ifEmpty { "Player" }) }
    var typed by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { host.game { it.scanLan(false) } } }
    if (room != null)
        Lobby(host, room) {
            host.game { it.leaveNet() }
            view = ""
        }
    else
        when (view) {
            // everything typed is typed with the device's own keyboard
            "name" ->
                Prompt(
                    host,
                    "Your name tag",
                    "Other players see it in a battle.",
                    typed,
                    12,
                    "Use this name",
                    { typed = it },
                    "Cancel",
                    { view = "" },
                ) {
                    name = typed.trim()
                    host.playerName = name
                    view = ""
                }
            "code" ->
                Prompt(
                    host,
                    "Room code",
                    "Six characters. The host sees them at the top of their room.",
                    typed,
                    6,
                    "Join",
                    { typed = it },
                    "Cancel",
                    { view = "" },
                    kind = "code",
                    ready = { it.length == 6 },
                    sound = "execute",
                ) {
                    val c = typed
                    val n = name
                    host.game { it.joinRoom("code", n, c) }
                }
            "address" ->
                Prompt(
                    host,
                    "Address",
                    "It is at the top of the host\'s room, like 192.168.1.20",
                    typed,
                    15,
                    "Join",
                    { typed = it },
                    "Cancel",
                    { view = "lan" },
                    kind = "address",
                    ready = { a ->
                        a.count { it == '.' } == 3 && a.last() != '.' && a.first() != '.'
                    },
                    sound = "execute",
                ) {
                    val a = typed
                    val n = name
                    host.game { it.joinRoom("lan", n, a) }
                }
            "lan" ->
                Sheet(
                    560,
                    {
                        host.game { it.scanLan(false) }
                        view = ""
                    },
                    "Battles on this network",
                    note =
                        if (found.isEmpty())
                            "Looking. The host must have pressed Host for this network, and both devices must be on the same Wi-Fi or cable network."
                        else "Not listed? Type the address on the host\'s screen.",
                    footer = {
                        TextBtn("Type an address") {
                            typed = ""
                            view = "address"
                        }
                    },
                ) {
                    if (found.isEmpty())
                        Txt(
                            "None found yet",
                            Type.Body,
                            Look.Dim,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    found.forEachIndexed { i, (address, who) ->
                        if (i > 0) Rule()
                        Line(who, address) {
                            TextBtn("Join", main = true, minHeight = 46.dp, sound = "execute") {
                                val n = name
                                host.game { it.joinRoom("lan", n, address) }
                            }
                        }
                    }
                }
            else ->
                Sheet(
                    600,
                    close,
                    "Multiplayer",
                    top = {
                        Txt("Playing as", Type.Small, Look.Dim)
                        Txt(name, Type.Head, bold = true, lines = 1)
                        QuietBtn("Change name") {
                            typed = name
                            view = "name"
                        }
                    },
                ) {
                    // the last battle with other people that is still going; any others are in the
                    // list of saved battles
                    var offered = false
                    battles
                        .firstOrNull { it.kind != "bots" }
                        .also { offered = it != null }
                        ?.let { BattleLine(host, it, true, go) }
                    // the two ways to play together, each on one line with both its buttons:
                    // nothing to host or join with is below the fold
                    @Composable
                    fun way(title: String, how: String, hostIt: () -> Unit, joinIt: () -> Unit) =
                        Line(title, how) {
                            TextBtn("Host", main = !offered, minHeight = 46.dp, sound = "execute") {
                                hostIt()
                            }
                            TextBtn("Join", minHeight = 46.dp) { joinIt() }
                        }
                    Rule()
                    way(
                        "Over the internet",
                        "A six-character room code. Nothing to set up.",
                        {
                            val n = name
                            host.game { it.hostRoom("code", n) }
                        },
                    ) {
                        typed = ""
                        view = "code"
                    }
                    Rule()
                    way(
                        "On this network",
                        "Same Wi-Fi or cable network. No internet needed.",
                        {
                            val n = name
                            host.game { it.hostRoom("lan", n) }
                        },
                    ) {
                        host.game { it.scanLan(true) }
                        view = "lan"
                    }
                    Rule()
                    Line("On this device", "Everyone plans in turn and hands the device on.") {
                        TextBtn("Set up", minHeight = 46.dp) { here() }
                    }
                }
        }
}

/**
 * The room before the battle: who sits where and on which team. The host picks the map and the
 * rules, fills empty bases with bots, and starts. A tap outside this panel does nothing: leaving a
 * room takes its own button, because it drops this device out of the battle.
 */
@Composable
private fun Lobby(host: Host, room: NetHud, leave: () -> Unit) {
    var tab by remember { mutableStateOf("Players") }
    var asked by remember { mutableStateOf(false) }
    fun set(f: (Session) -> Unit) = host.game { g -> g.net(f) }
    val closed = room.phase == "closed" || room.state == "failed"
    val mine = room.slots.firstOrNull { it.mine }
    val state =
        when (room.state) {
            "online" -> if (room.host) "Others can join now" else "Connected"
            "connecting" -> "Connecting"
            "reconnecting" -> "Connection lost, trying again"
            else -> "Not connected"
        }
    // Back has to be pressed twice: once could be an accident, and would drop this device (or, for
    // the host, everyone) out
    if (asked)
        LaunchedEffect(Unit) {
            delay(4000)
            asked = false
        }
    Sheet(
        744,
        onDismiss = null,
        backKey = { if (closed || asked) leave() else asked = true },
        // the room's code or address, its tabs and how the connection is stay in view while the
        // list under them scrolls
        head = {
            Column {
                Txt(
                    if (room.kind == "code") "Room code"
                    else if (room.host) "Your address" else "Host",
                    Type.Tiny,
                    Look.Dim,
                    lineHeight = 1.1f,
                )
                Txt(
                    if (room.kind == "code") room.info.chunked(3).joinToString(" ") else room.info,
                    if (room.kind == "code") 26f else 18f,
                    LocalAccent.current,
                    bold = true,
                    spacing = if (room.kind == "code") 3f else 0f,
                    lineHeight = 1.1f,
                )
            }
        },
        tabs = if (!closed && room.slots.isNotEmpty()) ROOM_TABS else emptyList(),
        tab = tab,
        onTab = { tab = it },
        top = {
            Txt(
                state,
                Type.Small + 0.5f,
                if (room.state == "online") Look.Ok else Look.Energy,
                lines = 1,
            )
        },
        note =
            when {
                asked ->
                    if (room.host) "Press Back again to leave. That closes the room for everyone."
                    else "Press Back again to leave the room."
                room.note != "" -> room.note
                closed -> ""
                room.slots.isEmpty() -> "Waiting for the host to answer."
                room.host && room.canStart != "" -> room.canStart
                else ->
                    "${room.mapName}, ${room.rules.len.toInt()} s turns, ${room.rules.start} energy to start${if (room.rules.siege) ", siege from turn 26" else ""}, ${if (room.rules.plan == 0) "no limit on planning" else "${room.rules.plan} s to plan"}." +
                        if (room.host) "" else " Tap Ready when it looks right."
            },
        noteColor =
            if (asked || room.note != "" || (room.host && room.canStart != "" && !closed))
                Look.Energy
            else Look.Dim,
        footer = {
            QuietBtn(if (closed) "Back" else "Leave the room") { leave() }
            if (room.host && !closed)
                TextBtn(
                    "Start battle",
                    main = true,
                    enabled = room.canStart == "" && room.state == "online",
                    sound = "execute",
                ) {
                    host.game { g -> g.net { it.start() } }
                }
            // a guest says when they are ready; the host can only start once everyone has
            if (!room.host && !closed && mine != null)
                TextBtn(
                    if (mine.ready) "Cancel ready" else "Ready",
                    main = !mine.ready,
                    sound = if (mine.ready) "click" else "buy",
                ) {
                    val on = !mine.ready
                    host.game { g -> g.net { it.ready(on) } }
                }
        },
    ) {
        if (closed) return@Sheet
        when (if (room.slots.isEmpty()) "Players" else tab) {
            "Map" ->
                if (room.host) MapRow(room.map) { id -> set { it.setMap(id) } }
                else
                    Data.map(room.map).let { m ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MapPicture(
                                m,
                                Modifier.size(260.dp, 150.dp)
                                    .clip(Look.small)
                                    .background(Color(0xFF0B1118))
                                    .padding(4.dp),
                            )
                            Column {
                                Txt(m.name, Type.Title, bold = true)
                                Txt("${m.w} by ${m.h}, ${sidesNote(m)}", Type.Body, Look.Dim)
                                Txt(
                                    "The host picks the map.",
                                    Type.Small,
                                    Look.Dim,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                        }
                    }
            "Rules" ->
                RulesTab(room.rules, if (room.host) ({ r -> set { it.setRules(r) } }) else null)
            else -> SideList(room, ::set)
        }
    }
}

/** What a base is called: A for the first, as in the map editor. */
internal fun letter(base: Int) = "${'A' + base.coerceAtLeast(0)}"

private fun colorOf(s: NetSlot) =
    if (s.kind == "human" || s.kind == "ai") Data.COLORS[s.color % Data.COLORS.size] else null

/**
 * The map with a letter on every base, in the colour of whoever has it. A tap on a base that is
 * free or a bot's takes this player there; the host can also pick up anyone else and put them
 * somewhere.
 */
@Composable
private fun BaseMap(room: NetHud, modifier: Modifier, set: ((Session) -> Unit) -> Unit) {
    val m = Data.map(room.map)
    val play = LocalSound.current
    val me = room.slots.indexOfFirst { it.mine }
    var held by remember(room.map) { mutableStateOf(-1) }
    var said by remember { mutableStateOf("") }
    if (held >= 0 && room.slots.getOrNull(held)?.kind != "human") held = -1
    if (said != "")
        LaunchedEffect(said) {
            delay(3500)
            said = ""
        }
    fun tap(i: Int) {
        val s = room.slots[i]
        said = ""
        when {
            held == i -> held = -1
            held >= 0 -> {
                val from = held
                held = -1
                play("buy")
                set { it.move(from, i) }
                return
            }
            i == me -> {}
            s.kind == "human" && room.host -> held = i
            s.kind == "human" -> {
                play("deny")
                said = "Only the host can move ${s.name}"
                return
            }
            s.kind == "closed" && !room.host -> {
                play("deny")
                said = "The host closed this base"
                return
            }
            me >= 0 -> {
                play("buy")
                set { it.move(me, i) }
                return
            }
        }
        play("click")
    }
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        // not ::tap: a reference to a local function is kept from the first time, with what it knew
        // then
        SideMap(
            m,
            Modifier.fillMaxWidth(),
            room.slots.map(::colorOf),
            buildMap {
                if (me >= 0) put(me, Color.White)
                if (held >= 0) put(held, Look.Energy)
            },
        ) {
            tap(it)
        }
        Txt(
            if (said != "") said
            else if (held >= 0) "Now tap where ${room.slots[held].name} goes."
            else if (room.slots.size == 2 && !room.host && room.slots.all { it.kind == "human" })
                "The host can swap the bases."
            else if (room.host && room.slots.count { it.kind == "human" } > 1)
                "Tap a base to move there, or a player to move them."
            else "Tap a base to move there.",
            Type.Tiny + 1f,
            if (said != "" || held >= 0) Look.Energy else Look.Dim,
            lineHeight = 1.25f,
        )
    }
}

/**
 * Who plays at every base: a person, a bot of some level, or nobody; in which colour, and with more
 * than two bases on which team. Beside it the map to pick a base on. Used in a room and for a
 * battle on this device.
 */
@Composable
internal fun SideList(room: NetHud, set: ((Session) -> Unit) -> Unit) =
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (runCatching { Data.map(room.map) }.isFailure)
            return@BoxWithConstraints // one of the player's own maps, deleted a moment ago
        // teams by where the bases are; with only two sides there are none to make
        val setups: @Composable () -> Unit = {
            if (room.host && room.slots.size > 2)
                Row(
                    Modifier.fillMaxWidth(),
                    Arrangement.spacedBy(10.dp),
                    Alignment.CenterVertically,
                ) {
                    Txt("Teams", Type.Small + 0.5f, Look.Dim)
                    Choice(
                        (if (Data.map(room.map).sides.isNotEmpty()) listOf("map" to "The map's")
                        else emptyList()) +
                            listOf(
                                "each" to "None",
                                "near" to "Neighbours",
                                "far" to if (room.slots.size == 4) "Opposite" else "Alternating",
                            ),
                        room.teams,
                        height = 42.dp,
                    ) { how ->
                        set { it.teams(how) }
                    }
                }
        }
        // with little room the map is smaller, and what a base is goes round with taps instead of
        // being picked from three
        val tight = maxWidth < 660.dp
        Row(horizontalArrangement = Arrangement.spacedBy(if (tight) 10.dp else 14.dp)) {
            BaseMap(room, Modifier.width(if (tight) 150.dp else 184.dp), set)
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                setups()
                Slots(room, tight, set)
            }
        }
    }

@Composable
private fun Slots(room: NetHud, tight: Boolean, set: ((Session) -> Unit) -> Unit) {
    val here = room.kind == "here"
    val teams = room.slots.size > 2
    val levels = Bot.BONUS.keys.toList()
    val m = Data.map(room.map)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        room.slots.forEachIndexed { i, s ->
            if (i > 0) Rule()
            val taken = s.kind == "human" || s.kind == "ai"
            val units = m.units.count { it.side == i }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 46.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                val may = s.mine || here || (room.host && s.kind != "human")
                // the base's letter on the player's colour; with a light edge where a tap changes
                // the colour
                Box(
                    Modifier.size(40.dp, 44.dp)
                        .clip(Look.small)
                        .then(
                            if (may && taken) Modifier.clickable { set { it.color(i) } }
                            else Modifier
                        ),
                    Alignment.Center,
                ) {
                    SideChip(
                        letter(i),
                        colorOf(s),
                        ring = if (may && taken) Color(0xB3FFFFFF) else null,
                        ringWidth = 1.5.dp,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Txt(
                        when (s.kind) {
                            "human" -> s.name + if (s.mine) " (you)" else ""
                            "ai" -> s.name
                            "open" -> "Waiting for a player"
                            else -> "Nobody"
                        },
                        Type.Head,
                        if (taken) Look.Ink else Look.Dim,
                        bold = s.kind == "human",
                        lines = 1,
                        lineHeight = 1.2f,
                    )
                    if (units > 0)
                        Txt(
                            "$units ${if (units == 1) "unit" else "units"} from the start",
                            Type.Tiny,
                            Look.Dim,
                            lines = 1,
                            lineHeight = 1.15f,
                        )
                }
                if (s.kind == "human" && !here)
                    Txt(
                        if (s.host) "Host" else if (s.ready) "Ready" else "Not ready",
                        Type.Small + 0.5f,
                        if (s.host) Look.Dim else if (s.ready) Look.Ok else Look.Energy,
                        bold = true,
                    )
                if (room.host && !here && s.kind == "human" && !s.mine)
                    QuietBtn("Remove") { set { it.remove(i) } }
                // a bot's level goes round with every tap; everything else is picked outright
                if (s.kind == "ai") {
                    if (room.host)
                        TextBtn(s.level.cap(), size = 13.5f, minHeight = 44.dp) {
                            set {
                                it.seat(
                                    i,
                                    "ai",
                                    levels[(levels.indexOf(s.level) + 1) % levels.size],
                                )
                            }
                        }
                    else Txt(s.level.cap(), Type.Small + 0.5f, Look.Dim)
                }
                if (room.host && !s.mine && (here || s.kind != "human")) {
                    val kinds =
                        listOf(
                            (if (here) "human" else "open") to "Player",
                            "ai" to "Bot",
                            "closed" to "Nobody",
                        )
                    if (tight)
                        TextBtn(
                            kinds.firstOrNull { it.first == s.kind }?.second ?: "",
                            size = 13.5f,
                            minHeight = 44.dp,
                        ) {
                            set {
                                it.seat(
                                    i,
                                    kinds[(kinds.indexOfFirst { k -> k.first == s.kind } + 1) % 3]
                                        .first,
                                )
                            }
                        }
                    else Choice(kinds, s.kind, height = 44.dp) { k -> set { it.seat(i, k) } }
                }
                if (taken && teams) {
                    if (room.host)
                        TextBtn(
                            "Team ${s.team + 1}",
                            Modifier.width(84.dp),
                            size = 13.5f,
                            minHeight = 44.dp,
                        ) {
                            set { it.team(i) }
                        }
                    else
                        Txt(
                            "Team ${s.team + 1}",
                            Type.Small + 0.5f,
                            Look.Dim,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                }
            }
        }
    }
}

/**
 * Asked once, the first time the game is opened: the name other players will see. It can be changed
 * later under Multiplayer.
 */
@Composable
internal fun NamePrompt(host: Host, done: (String) -> Unit) {
    var typed by remember { mutableStateOf("") }
    Prompt(
        host,
        "Your name tag",
        "Other players see it in multiplayer. It can be changed later under Multiplayer.",
        typed,
        12,
        "Use this name",
        { typed = it },
        "Skip",
        { done("Player") },
    ) {
        done(typed.trim())
    }
}
