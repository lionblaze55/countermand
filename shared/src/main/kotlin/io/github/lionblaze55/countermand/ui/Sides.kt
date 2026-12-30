/*
 * The sides of a battle on every screen that has them: the letter of a base on its player's colour, the map with
 * those letters on it, and the line with what can be chosen for a side. A room, a battle on this device and the
 * scenario editor all use these.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.NetSlot
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.sim.Hex
import kotlinx.coroutines.delay

/** What a base is called: A for the first, as in the map editor. */
internal fun letter(base: Int) = "${'A' + base.coerceAtLeast(0)}"

/**
 * A side's letter on a square: in the colour of whoever has it, or dark while nobody does. The same
 * wherever sides are shown: the room, the map in it, and the map editor.
 */
@Composable
internal fun SideChip(
    letter: String,
    color: Int?,
    size: Dp = 28.dp,
    ring: Color? = null,
    ringWidth: Dp = 2.5.dp,
    modifier: Modifier = Modifier,
) {
    val fill = color?.let { Color(0xFF000000 or it.toLong()) }
    val ink =
        fill?.let {
            if (it.red * 0.3f + it.green * 0.6f + it.blue * 0.1f > 0.6f) Color(0xFF10161D)
            else Color.White
        } ?: Look.Dim
    Box(
        modifier
            .size(size)
            .clip(Look.small)
            .background(fill ?: Color(0xE6162029))
            .border(
                if (ring != null) ringWidth else 1.dp,
                ring ?: if (fill != null) Color(0x59000000) else Look.Line,
                Look.small,
            ),
        Alignment.Center,
    ) {
        Txt(letter, size.value * 0.5f, ink, bold = true, lines = 1, lineHeight = 1f)
    }
}

/**
 * A map with a letter on every base. [colors]: whose colour each base has, or null where nobody is.
 * [ring]: the bases to mark, with the colour of the mark.
 */
@Composable
internal fun SideMap(
    m: GameMap,
    modifier: Modifier,
    colors: List<Int?>,
    ring: Map<Int, Color> = emptyMap(),
    onTap: ((Int) -> Unit)? = null,
) =
    BoxWithConstraints(
        modifier
            .aspectRatio(((m.w + 0.5f) / ((m.h - 1) * Hex.ROW.toFloat() + 1)).coerceIn(1.1f, 1.75f))
            .clip(Look.small)
            .background(Color(0xFF0B1118))
    ) {
        MapPicture(m, Modifier.fillMaxSize(), sides = colors)
        val (k, ox, oy) = mapFit(m, maxWidth.value, maxHeight.value)
        val touch = 42f
        for ((i, p) in m.starts.withIndex()) {
            val x =
                (ox + Hex.planeX(p[0], p[1]).toFloat() * k - touch / 2).coerceIn(
                    -6f,
                    maxWidth.value - touch + 6f,
                )
            val y =
                (oy + Hex.planeY(p[1]).toFloat() * k - touch / 2).coerceIn(
                    -6f,
                    maxHeight.value - touch + 6f,
                )
            Box(
                Modifier.offset(x.dp, y.dp)
                    .size(touch.dp)
                    .then(
                        if (onTap != null)
                            Modifier.clickable(remember { MutableInteractionSource() }, null) {
                                onTap(i)
                            }
                        else Modifier
                    ),
                Alignment.Center,
            ) {
                SideChip("${'A' + i}", colors.getOrNull(i), 26.dp, ring[i])
            }
        }
    }

/**
 * How many sides a map has, or the teams it was made for: "2 v 2", with the sides left to bots said
 * too.
 */
internal fun sidesNote(m: GameMap): String {
    if (m.sides.isEmpty()) return "${m.starts.size} sides"
    val bots = m.sides.count { it.bot }
    return m.sides.groupBy { it.team }.values.joinToString(" v ") { "${it.size}" } +
        if (bots > 0) ", $bots ${if (bots == 1) "bot" else "bots"}" else ""
}

/**
 * One thing to choose for a side. Its line has a button that says what it is [now] ([says]); a tap
 * on that opens the whole choice under the line, with [label] before it.
 */
internal class Pick(
    val label: String,
    val options: List<String>,
    val now: Int,
    val width: Dp,
    val says: String = options[now],
    val set: (Int) -> Unit,
)

/** Which team a side is on. There can be as many as there are [sides]. */
internal fun teamPick(team: Int, sides: Int, set: (Int) -> Unit) =
    Pick("Team", List(sides) { "${it + 1}" }, team, 92.dp, "Team ${team + 1}", set)

/** How good a bot is. */
private fun levelPick(level: String, set: (String) -> Unit) =
    Pick("Level", LEVELS.map { it.cap() }, LEVELS.indexOf(level).coerceAtLeast(0), 88.dp) {
        set(LEVELS[it])
    }

/** The levels a bot can have, from the easiest on. */
internal val LEVELS = Bot.BONUS.keys.toList()

/**
 * The line of one side, the same wherever sides are set up: its letter on its colour, who has it
 * with [notes] under the name, what can be chosen for it, and any other [buttons]. All lines of a
 * list share [open], so that only one choice is open at a time. When it is [locked] the choices can
 * only be read.
 */
@Composable
internal fun SideLine(
    i: Int,
    color: Int?,
    name: String,
    picks: List<Pick>,
    open: MutableState<String>,
    notes: List<Pair<String, Color>> = emptyList(),
    dim: Boolean = false,
    locked: Boolean = false,
    recolor: (() -> Unit)? = null,
    buttons: @Composable RowScope.() -> Unit,
) {
    if (i > 0) Rule()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        // with a light edge where a tap changes the colour
        Box(
            Modifier.size(40.dp, 44.dp)
                .clip(Look.small)
                .then(if (recolor != null) Modifier.clickable { recolor() } else Modifier),
            Alignment.Center,
        ) {
            SideChip(
                letter(i),
                color,
                ring = if (recolor != null) Color(0xB3FFFFFF) else null,
                ringWidth = 1.5.dp,
            )
        }
        Column(Modifier.weight(1f)) {
            Txt(
                name,
                Type.Head,
                if (dim) Look.Dim else Look.Ink,
                bold = !dim,
                lines = 1,
                lineHeight = 1.2f,
            )
            for ((text, ink) in notes) Txt(
                text,
                Type.Tiny + 0.5f,
                ink,
                bold = ink != Look.Dim,
                lines = 1,
                lineHeight = 1.15f,
            )
        }
        if (locked)
            Txt(
                picks.joinToString(", ") { it.says },
                Type.Small + 0.5f,
                Look.Dim,
                modifier = Modifier.padding(end = 8.dp),
            )
        else
            for (p in picks) {
                val id = "$i ${p.label}"
                val on = open.value == id
                Btn(
                    Modifier.width(p.width),
                    on = on,
                    minHeight = 44.dp,
                    pad = PaddingValues(start = 10.dp, end = 7.dp),
                    onClick = { open.value = if (on) "" else id },
                ) {
                    Txt(p.says, 13.5f, bold = true, lines = 1, modifier = Modifier.weight(1f))
                    Icon(Icons.DOWN, 13.dp, if (on) Look.Ink else Look.Dim)
                }
            }
        buttons()
    }
    val p = picks.firstOrNull { open.value == "$i ${it.label}" }
    if (p != null && !locked)
        Row(
            Modifier.fillMaxWidth().padding(bottom = 6.dp),
            Arrangement.spacedBy(10.dp, Alignment.End),
            Alignment.CenterVertically,
        ) {
            Txt(p.label, Type.Small + 0.5f, Look.Dim, lines = 1)
            Choice(p.options.mapIndexed { k, o -> k to o }, p.now) {
                open.value = ""
                p.set(it)
            }
        }
}

private fun colorOf(s: NetSlot) = if (s.taken) Data.COLORS[s.color % Data.COLORS.size] else null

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
        // with little room the map is smaller
        val tight = maxWidth < 660.dp
        Row(horizontalArrangement = Arrangement.spacedBy(if (tight) 10.dp else 14.dp)) {
            BaseMap(room, Modifier.width(if (tight) 150.dp else 184.dp), set)
            Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) {
                setups()
                Slots(room, set)
            }
        }
    }

/**
 * A line for every base with what the host can do there: add a bot, set its level, put anyone on
 * another team, or send them away. Everyone else is shown the same without the buttons.
 */
@Composable
private fun Slots(room: NetHud, set: ((Session) -> Unit) -> Unit) {
    val here = room.kind == "here"
    val m = Data.map(room.map)
    val open = remember(room.map) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        room.slots.forEachIndexed { i, s ->
            val bot = s.kind == "ai"
            val units = m.units.count { it.side == i }
            SideLine(
                i,
                colorOf(s),
                when (s.kind) {
                    "human" -> s.name + if (s.mine) " (you)" else ""
                    "ai" -> s.name
                    "open" -> "Open"
                    else -> if (here) "Empty" else "Closed"
                },
                listOfNotNull(
                    if (bot) levelPick(s.level) { l -> set { it.seat(i, "ai", l) } } else null,
                    if (room.slots.size > 2 && s.taken)
                        teamPick(s.team, room.slots.size) { t -> set { it.team(i, t) } }
                    else null,
                ),
                open,
                listOfNotNull(
                    when {
                        s.kind == "open" -> "Waiting for a player" to Look.Dim
                        s.kind == "closed" -> "Nobody plays here" to Look.Dim
                        s.kind == "ai" || here -> null
                        s.host -> "Host" to Look.Dim
                        s.ready -> "Ready" to Look.Ok
                        else -> "Not ready" to Look.Energy
                    },
                    if (units > 0)
                        "$units ${if (units == 1) "unit" else "units"} from the start" to Look.Dim
                    else null,
                ),
                dim = !s.taken,
                locked = !room.host,
                recolor =
                    if (s.taken && (s.mine || here || (room.host && bot))) ({ set { it.color(i) } })
                    else null,
            ) {
                if (!room.host) return@SideLine
                if (!s.taken)
                    TextBtn("Add bot", size = 13.5f, minHeight = 44.dp, sound = "buy") {
                        set { it.seat(i, "ai") }
                    }
                // as wide without a button, so that the others line up
                Box(Modifier.widthIn(min = 58.dp), Alignment.Center) {
                    val away = { set { it.remove(i) } }
                    when {
                        s.mine -> {}
                        // somebody real is asked about first
                        s.kind == "human" && !here ->
                            key(s.name) { SureBtn("Kick", "Sure?", act = away) }
                        s.taken -> QuietBtn(if (here) "Remove" else "Kick", onClick = away)
                        here -> QuietBtn("Add player") { set { it.seat(i, "human") } }
                        s.kind == "open" -> QuietBtn("Close") { set { it.seat(i, "closed") } }
                        else -> QuietBtn("Open") { set { it.seat(i, "open") } }
                    }
                }
            }
        }
        if (!room.host) return@Column
        val free = room.slots.indices.filter { !room.slots[it].taken }
        if (free.size > 1)
            Row(Modifier.fillMaxWidth(), Arrangement.End) {
                TextBtn("Fill with bots", size = 13.5f, minHeight = 44.dp, sound = "buy") {
                    set { n -> free.forEach { n.seat(it, "ai") } }
                }
            }
        else if (free.isEmpty() && room.slots.size < MapEdit.MAX_BASES)
            Txt(
                "All ${room.slots.size} bases are taken. For more players or bots, pick a bigger map.",
                Type.Tiny + 0.5f,
                Look.Dim,
                modifier = Modifier.padding(top = 4.dp),
            )
    }
}
