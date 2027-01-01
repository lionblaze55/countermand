/*
 * What opens during a battle: the card of what is selected, the list of what can be bought, a
 * scenario's goals, the menu, and the pages for when it is over. BattleUi.kt puts them in place.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.GoalHud
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.Item
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.Sel
import io.github.lionblaze55.countermand.core.game.Stat
import io.github.lionblaze55.countermand.core.game.StoryHud
import io.github.lionblaze55.countermand.core.game.addStop
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.fireAtTile
import io.github.lionblaze55.countermand.core.game.lookAt
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.saveGroup
import io.github.lionblaze55.countermand.core.game.say
import io.github.lionblaze55.countermand.core.game.selectKind
import io.github.lionblaze55.countermand.core.game.stop
import io.github.lionblaze55.countermand.core.game.takeBack
import io.github.lionblaze55.countermand.core.game.takeOver

/** The selected unit: how it is, what it can do, and what it can be told besides where to go. */
@Composable
internal fun UnitCard(host: Host, s: Hud, u: Sel, modifier: Modifier) {
    Column(modifier.width(300.dp).panel().padding(9.dp), Arrangement.spacedBy(7.dp)) {
        CardHead(host, s, u)
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            for ((k, v) in u.chips) Row(verticalAlignment = Alignment.Bottom) {
                Txt(k, Type.Tiny, Look.Dim, modifier = Modifier.padding(end = 4.dp, bottom = 1.dp))
                Txt(v, 14f, bold = true, lineHeight = 1.2f)
            }
        }
        CardOrders(host, s)
        CardFoot(host, s, u)
    }
}

/** Its picture, name and health, and the buttons to stop it and to let go of it. */
@Composable
private fun CardHead(host: Host, s: Hud, u: Sel) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Portrait(host, u.kind, 52, 43)
        Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
            Txt(u.name, 15f, bold = true, lines = 1, lineHeight = 1.15f)
            if (s.picked > 1)
                Txt(
                    "and ${s.picked - 1} more",
                    Type.Small,
                    LocalAccent.current,
                    lines = 1,
                    lineHeight = 1.1f,
                )
            else if (u.tag != "")
                Txt(
                    u.tag,
                    Type.Small,
                    if (u.mine) Look.Dim else Color(0xFF000000 or u.color.toLong()),
                    lines = 2,
                    lineHeight = 1.15f,
                )
            Box(
                Modifier.fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(Color(0x80000000))
            ) {
                Box(
                    Modifier.fillMaxHeight()
                        .fillMaxWidth(u.health)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Look.Ok)
                )
                if (u.shield >= 0)
                    Box(
                        Modifier.height(3.dp)
                            .fillMaxWidth(u.shield.coerceIn(0f, 1f))
                            .background(Look.Shield)
                    )
            }
        }
        if (s.hasOrder && s.planning)
            IconBtn(Icons.STOP, "Stop", key = "Del", size = 44.dp, glyph = 20.dp) {
                host.game { it.stop() }
            }
        IconBtn(
            Icons.X,
            "Close",
            Modifier.spot("close"),
            key = "Esc",
            size = 44.dp,
            glyph = 18.dp,
        ) {
            host.game { it.deselect() }
        }
    }
}

/** Fire at a place, add stops to its path, or pick all of its kind. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CardOrders(host: Host, s: Hud) {
    if (s.canFire || s.picked > 0)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (s.canFire)
                TextBtn(
                    if (s.lobs) "Fire at tile" else "Destroy station",
                    on = s.fireOn,
                    size = 14f,
                    minHeight = 44.dp,
                    sound = null,
                ) {
                    host.game { it.fireAtTile() }
                }
            if (s.picked > 0)
                TextBtn(
                    if (s.stops > 1) "Stops: ${s.stops}" else "Stops",
                    Modifier.spot("stops"),
                    on = s.adding,
                    size = 14f,
                    minHeight = 44.dp,
                    sound = null,
                ) {
                    host.game { it.addStop() }
                }
            if (s.ofKind > 1)
                TextBtn(
                    "All ${s.ofKind}",
                    on = s.picked == s.ofKind && s.picked > 1,
                    size = 14f,
                    minHeight = 44.dp,
                    sound = null,
                ) {
                    host.game { it.selectKind() }
                }
        }
}

/** A vehicle that is only ordered can be taken back; others can be kept as a group. */
@Composable
private fun CardFoot(host: Host, s: Hud, u: Sel) {
    if (s.coming && s.picked == 1)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt(
                "Ordered for ${Data.T.getValue(u.kind).cost}",
                Type.Small,
                Look.Dim,
                modifier = Modifier.weight(1f),
            )
            TextBtn("Take back", size = 14f, minHeight = 44.dp, sound = null) {
                host.game { it.takeBack() }
            }
        }
    else if (s.picked > 0)
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Txt("Save as group", Type.Small, Look.Dim, modifier = Modifier.weight(1f))
            for (i in 0 until 3) TextBtn("${i + 1}", size = 14f, minHeight = 44.dp, sound = null) {
                host.game { it.saveGroup(i) }
            }
        }
}

/**
 * The list a button opened: what can be built, or the upgrades there are. On a phone on its side
 * what can be built is shown as small tiles ([tiles]), and upgrades, which need their words,
 * [across] to a row.
 */
@Composable
internal fun BuyList(host: Host, s: Hud, tiles: Boolean, across: Int, modifier: Modifier) {
    Column(modifier.panel().padding(10.dp), Arrangement.spacedBy(8.dp)) {
        // what the tile that is held down does
        var told by remember(s.menuKind) { mutableStateOf("") }
        val drag = "Drag from the factory to set where its vehicles go."
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp),
            Arrangement.spacedBy(14.dp),
            Alignment.CenterVertically,
        ) {
            Txt(s.menuTitle, 17f, bold = true)
            Box(Modifier.weight(1f)) {
                if (tiles)
                    Txt(
                        told.ifEmpty {
                            "Hold one to see what it does." +
                                if (s.menuKind == "vehicles") " $drag" else ""
                        },
                        Type.Small,
                        if (told == "") Look.Dim else Look.Ink,
                        lineHeight = 1.2f,
                    )
            }
            IconBtn(
                Icons.X,
                "Close",
                Modifier.spot("close"),
                key = "Esc",
                size = if (tiles) 44.dp else 46.dp,
                glyph = 18.dp,
            ) {
                host.game { it.closeMenu() }
            }
        }
        val choose = { id: String -> host.game { g -> g.choose(id) } }
        ScrollList(Modifier.clip(Look.shape), if (tiles) 4.dp else 6.dp) {
            if (s.menuKind == "vehicles" && !tiles)
                Txt(
                    drag,
                    Type.Small,
                    Look.Dim,
                    lineHeight = 1.3f,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            for ((i, of) in s.menu.groupBy { it.group }.entries.withIndex()) {
                if (of.key != "" && !tiles)
                    Txt(
                        of.key,
                        Type.Small,
                        Look.Dim,
                        bold = true,
                        lineHeight = 1.2f,
                        modifier = Modifier.padding(start = 8.dp, top = if (i > 0) 6.dp else 0.dp),
                    )
                // each group begins a row of its own
                for (row in of.value.chunked(across)) Row(
                    Modifier.height(IntrinsicSize.Max),
                    Arrangement.spacedBy(if (tiles) 4.dp else 6.dp),
                ) {
                    for (it in row) if (tiles) Tile(host, it, { told = it.note }, choose)
                    else Card(host, it, s.menuKind != "upgrades", choose)
                    repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The frame of one thing to build or buy, in a row of them. [held]: what holding it down does. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun RowScope.Offer(
    it: Item,
    tall: Dp,
    held: (() -> Unit)?,
    choose: (String) -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val c = LocalAccent.current
    val owned = it.on && !it.enabled
    val on = it.on && it.enabled
    Row(
        Modifier.spot(it.id)
            .scale(if (down) 0.98f else 1f)
            .alpha(if (!it.enabled && !owned) 0.45f else 1f)
            .weight(1f)
            .fillMaxHeight()
            .heightIn(min = tall)
            .clip(Look.shape)
            .background(
                if (on) c.copy(alpha = 0.22f)
                else if (owned) Look.Ok.copy(alpha = 0.08f) else Look.Card
            )
            .border(
                1.dp,
                if (on) c else if (owned) Look.Ok.copy(alpha = 0.45f) else Look.CardLine,
                Look.shape,
            )
            .combinedClickable(src, null, !owned, onLongClick = held) { choose(it.id) },
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** One thing to build or buy: its picture, its name and what it does, and its price. */
@Composable
private fun RowScope.Card(host: Host, it: Item, picture: Boolean, choose: (String) -> Unit) =
    Offer(it, if (picture) 62.dp else 56.dp, null, choose) {
        Row(
            Modifier.fillMaxWidth()
                .padding(
                    start = if (picture) 6.dp else 13.dp,
                    top = 6.dp,
                    bottom = 6.dp,
                    end = 12.dp,
                ),
            Arrangement.spacedBy(10.dp),
            Alignment.CenterVertically,
        ) {
            if (picture) Portrait(host, it.id, 60, 50)
            Column(Modifier.weight(1f)) {
                Txt(it.name, 15f, bold = true, lineHeight = 1.2f)
                if (it.note != "") Txt(it.note, 13f, Look.Dim)
            }
            if (it.on && !it.enabled) Txt("✓", 15.5f, Look.Ok, bold = true)
            else Txt("${it.cost}", 16f, Look.Energy, bold = true)
        }
    }

/** The same without what it does, for a screen with little height. */
@Composable
private fun RowScope.Tile(host: Host, it: Item, held: () -> Unit, choose: (String) -> Unit) =
    Offer(it, 46.dp, held, choose) {
        Row(
            Modifier.fillMaxWidth().padding(3.dp),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterVertically,
        ) {
            Box {
                Portrait(host, it.id, 40, 40)
                Txt(
                    "${it.cost}",
                    12f,
                    Look.Energy,
                    bold = true,
                    lineHeight = 1.1f,
                    modifier =
                        Modifier.align(Alignment.BottomCenter)
                            .width(40.dp)
                            .background(Look.Sheet.copy(alpha = 0.5f))
                            .wrapContentWidth(),
                )
            }
            Txt(it.name, 12.5f, bold = true, lineHeight = 1.1f)
        }
    }

/** The small picture of a unit type, on its faint tile. Empty until the game has drawn it. */
@Composable
internal fun Portrait(host: Host, kind: String, w: Int, h: Int) {
    val c = LocalAccent.current // the pictures are in the player's colour
    var img by remember(kind, c) { mutableStateOf(host.picture(kind)) }
    if (img == null)
        LaunchedEffect(kind, c) {
            while (img == null) {
                withFrameNanos {}
                img = host.picture(kind)
            }
        }
    Box(Modifier.size(w.dp, h.dp).clip(Look.small).background(Color(0x0DFFFFFF))) {
        img?.let { Image(it, null, Modifier.fillMaxSize()) }
    }
}

/** The overview map. A tap on it moves the view there. */
@Composable
internal fun Overview(host: Host, s: Hud, modifier: Modifier) {
    val m = Data.map(s.mapId)
    MapPicture(
        m,
        modifier
            .size(136.dp, (136f * ((m.h - 1) * 0.866f + 1) / (m.w + 0.5f)).coerceIn(60f, 130f).dp)
            .panel(Look.small)
            .padding(3.dp),
        s.dots,
        s,
    ) { x, y ->
        host.game { it.lookAt(x, y) }
    }
}

/**
 * In a scenario, under the turn: what this player has to do and how far along it is. A tap opens
 * the [Briefing]. What the scenario says this turn stands under it until it is put away.
 */
@Composable
internal fun StoryPanel(st: StoryHud, open: () -> Unit, read: () -> Unit) {
    val play = LocalSound.current
    if (st.goals.isNotEmpty())
        Column(
            Modifier.width(286.dp)
                .panel(Look.small)
                .clickable {
                    play("click")
                    open()
                }
                .padding(horizontal = 11.dp, vertical = 7.dp),
            Arrangement.spacedBy(3.dp),
        ) {
            for (g in st.goals.take(3)) GoalLine(g, Type.Small + 0.5f, 1)
            if (st.goals.size > 3)
                Txt("and ${st.goals.size - 3} more", Type.Tiny, Look.Dim, lines = 1)
        }
    if (st.note != "")
        Row(
            Modifier.width(286.dp).panel(Look.small).padding(start = 11.dp),
            Arrangement.spacedBy(4.dp),
        ) {
            Txt(
                st.note,
                13.5f,
                lineHeight = 1.3f,
                modifier = Modifier.weight(1f).padding(vertical = 9.dp),
            )
            QuietBtn("OK", LocalAccent.current, onClick = read)
        }
}

@Composable
private fun GoalLine(g: GoalHud, size: Float, lines: Int) =
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Txt(
            g.text,
            size,
            if (g.done) Look.Dim else Look.Ink,
            lines = lines,
            modifier = Modifier.weight(1f),
        )
        if (g.done) Txt("Done", size, Look.Ok, bold = true, lines = 1)
        else if (g.at != "") Txt(g.at, size, LocalAccent.current, bold = true, lines = 1)
    }

/** What a scenario is about: before its first turn, and whenever the goals are tapped. */
@Composable
internal fun Briefing(st: StoryHud, close: () -> Unit) =
    Sheet(
        600,
        close,
        st.name,
        note = "Destroying every enemy headquarters wins too.",
        footer = { TextBtn(if (st.opening) "Begin" else "Back", main = true) { close() } },
    ) {
        if (st.brief != "") Txt(st.brief, Type.Body, lineHeight = 1.4f)
        if (st.goals.isNotEmpty()) {
            Rule()
            Txt("Your goals", Type.Small, Look.Dim)
            for (g in st.goals) GoalLine(g, Type.Body, 2)
        }
        for ((who, l) in st.others.groupBy({ it.first }, { it.second })) {
            Rule()
            Txt("Goals of $who", Type.Small, Look.Dim)
            for (g in l) GoalLine(g, Type.Body, 2)
        }
    }

/** How each side is doing or did. [full]: every column; without it only what fits beside a menu. */
@Composable
internal fun ScoreTable(stats: List<Stat>, full: Boolean) {
    val w = if (full) 82.dp else 68.dp
    Column(verticalArrangement = Arrangement.spacedBy(if (full) 3.dp else 5.dp)) {
        Row {
            Spacer(Modifier.width(if (full) 150.dp else 88.dp))
            for (hd in
                listOfNotNull(
                    "Stations",
                    "Built".takeIf { full },
                    "Destroyed",
                    "Lost",
                    "Damage".takeIf { full },
                )) Txt(hd, Type.Tiny, Look.Dim, lines = 1, modifier = Modifier.width(w))
        }
        for (p in stats) Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.width(if (full) 150.dp else 88.dp),
                Arrangement.spacedBy(7.dp),
                Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            Color(0xFF000000 or p.color.toLong())
                                .copy(alpha = if (p.alive) 1f else 0.3f)
                        )
                )
                Txt(p.name, 14f, if (p.alive) Look.Ink else Look.Dim, lines = 1)
            }
            for (v in
                listOfNotNull(
                    p.stations,
                    p.built.takeIf { full },
                    p.kills,
                    p.lost,
                    p.damage.takeIf { full },
                )) Txt(
                "$v",
                Type.Body,
                if (p.alive) Look.Ink else Look.Dim,
                bold = true,
                modifier = Modifier.width(w),
            )
        }
    }
}

/** Whether the battle is over and this player's side has won it. */
internal val Hud.won
    get() = result == "You won"

/**
 * The menu, and the pages behind it, which are the main menu's own. A tap outside any of them goes
 * back to the battle.
 */
@Composable
internal fun BattleMenu(host: Host, nav: Nav, s: Hud, leave: (Boolean) -> Unit) {
    // a battle can end while the menu is open, when other people's turn plays on behind it
    LaunchedEffect(s.result) {
        if (s.result != "") {
            nav.panel = ""
            nav.paused = false
        }
    }
    val resume = {
        nav.panel = ""
        nav.paused = false
    }
    val up = { nav.panel = "" }
    if (nav.paused)
        when (nav.panel) {
            "settings" -> SettingsPage(host, s.opt, resume, up)
            "help" -> HelpPage(resume, up)
            else ->
                PauseMenu(
                    s,
                    nav.testing,
                    resume,
                    { nav.panel = it },
                    {
                        resume()
                        host.game { it.startOver() }
                    },
                    leave,
                )
        }
}

/**
 * The battle is over: who won, the score, and what to do now. [next]: the mission this one opened.
 */
@Composable
internal fun GameOver(
    host: Host,
    s: Hud,
    testing: Boolean,
    next: Mission?,
    leave: (Boolean) -> Unit,
    play: (Mission) -> Unit,
) {
    val room = s.net
    val won = s.won
    Sheet(
        620,
        null,
        backKey = { leave(false) },
        head = { Txt(s.result, 26f, if (won) Look.Ok else Look.Ink, bold = true, lines = 1) },
        top = {
            Txt("${s.mission.ifEmpty { s.map }}, turn ${s.turn}", Type.Small, Look.Dim, lines = 1)
        },
        footer = {
            QuietBtn(if (testing) "Back to the editor" else "Main menu") { leave(false) }
            if (s.canReplay) QuietBtn("Replay last turn") { host.game { it.replayTurn() } }
            if (room == null)
                TextBtn("Play again", main = next == null, sound = "execute") {
                    host.game { it.playAgain() }
                }
            else if (room.host)
                TextBtn("Back to the room", main = true, sound = "ready") {
                    host.game { g -> g.net { it.again() } }
                }
            if (next != null)
                TextBtn("Next: ${next.name}", main = true, sound = "execute") { play(next) }
        },
    ) {
        s.story?.end?.takeIf { it != "" }?.let { Txt(it, Type.Body) }
        ScoreTable(s.stats, full = true)
        if (room != null && !room.host)
            Txt(
                "The host can take everyone back to the room for another battle.",
                Type.Small,
                Look.Dim,
            )
    }
}

/**
 * What is under the finger is hidden by it, so what letting go does is said beside it; and the box
 * being drawn.
 */
@Composable
internal fun Finger(s: Hud) {
    val c = LocalAccent.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        s.tip?.let { t ->
            Txt(
                t.text,
                14f,
                when (t.tone) {
                    "hit",
                    "bad" -> Color(0xFFFF9A8C)
                    "pal" -> Look.Ok
                    else -> Look.Ink
                },
                bold = true,
                center = true,
                lines = 1,
                modifier =
                    Modifier.offset(
                            (maxWidth * t.x - 90.dp).coerceIn(6.dp, maxWidth - 186.dp),
                            (maxHeight * t.y - 78.dp).coerceAtLeast(6.dp),
                        )
                        .width(180.dp)
                        .panel(Look.small)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        s.box?.let { (x0, y0, x1, y1) ->
            Box(
                Modifier.offset(maxWidth * x0, maxHeight * y0)
                    .size(maxWidth * (x1 - x0), maxHeight * (y1 - y0))
                    .background(c.copy(alpha = 0.14f))
                    .border(1.5.dp, c)
            )
        }
    }
}

/** One device, several players: the board stays covered until the next one has it. */
@Composable
internal fun HandOver(host: Host, s: Hud, leave: (Boolean) -> Unit) {
    Sheet(
        460,
        null,
        "${s.handTo}, your turn to plan",
        footer = {
            QuietBtn("Save and exit") { leave(false) }
            TextBtn("Start planning", main = true, sound = "execute") {
                host.game { it.takeOver() }
            }
        },
    ) {
        Txt(
            "Take the device. Nobody else should be looking." +
                if (s.canReplay) " The replay button shows you the last turn from your side."
                else "",
            Type.Body,
            Look.Dim,
            lineHeight = 1.4f,
        )
    }
}

/** A line to everyone in the battle. */
@Composable
internal fun Say(host: Host, close: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    Prompt(
        host,
        "Say something",
        "Everyone in the battle sees it.",
        typed,
        80,
        "Send",
        { typed = it },
        "Cancel",
        close,
    ) {
        val t = typed
        host.game { it.say(t) }
        close()
    }
}
