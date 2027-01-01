package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.Lessons
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.boxSelect
import io.github.lionblaze55.countermand.core.game.briefed
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.changeOrders
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.keepPlaying
import io.github.lionblaze55.countermand.core.game.mark
import io.github.lionblaze55.countermand.core.game.nextIdle
import io.github.lionblaze55.countermand.core.game.nextSpeed
import io.github.lionblaze55.countermand.core.game.pickGroup
import io.github.lionblaze55.countermand.core.game.readNote
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.say
import io.github.lionblaze55.countermand.core.game.selectArmy
import io.github.lionblaze55.countermand.core.game.special
import io.github.lionblaze55.countermand.core.game.stopReplay
import io.github.lionblaze55.countermand.core.game.upgrades

/**
 * A battle on screen: what is going on along the top, what can be done along the bottom, and
 * whatever is open over it. This puts each part in its place; the parts along the edges follow
 * below, and what opens is in BattlePanels.kt.
 */
@Composable
internal fun BattleScreen(
    host: Host,
    nav: Nav,
    s: Hud,
    bar: Float,
    cleared: Int,
    setCleared: (Int) -> Unit,
    leave: (Boolean) -> Unit,
    play: (Mission) -> Unit,
    board: (@Composable () -> Unit)?,
) {
    val c = LocalAccent.current
    var saying by remember { mutableStateOf(false) }
    var goals by remember { mutableStateOf(false) }
    // a mission won opens the next one
    val at = if (s.mission != "") Campaign.MISSIONS.indexOfFirst { it.name == s.mission } else -1
    val lesson = Lessons.ALL.indexOfFirst { it.name == s.mission }
    LaunchedEffect(s.won, at) { if (s.won && at >= 0 && at + 1 > cleared) setCleared(at + 1) }
    Box(Modifier.fillMaxSize()) {
        // where there is a mouse, the board sits behind everything and takes the clicks no button
        // wanted
        board?.invoke()
        // the action's progress along the very top
        if (!s.planning && s.result == "")
            Box(
                Modifier.fillMaxWidth().height(4.dp).background(Color(0x59000000)).drawBehind {
                    drawRect(c, size = Size(size.width * bar, size.height))
                }
            )
        // everything has its place by "start" and "end", and those two change sides for a left hand
        CompositionLocalProvider(
            LocalLayoutDirection provides
                if (s.opt.left) LayoutDirection.Rtl else LayoutDirection.Ltr,
            LocalPoint provides (s.lesson?.button ?: ""),
            LocalMouse provides (board != null),
        ) {
            BoxWithConstraints(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)
            ) {
                Around(host, s, Fit(maxWidth, maxHeight, s), { saying = true }, { goals = true }) {
                    nav.paused = true
                }
            }
        }
        BattleMenu(host, nav, s, leave)
        if (s.result != "")
            GameOver(
                host,
                s,
                nav.testing,
                when {
                    !s.won -> null
                    // a lesson leads to the next one, and the last to the campaign
                    lesson >= 0 -> Lessons.ALL.getOrNull(lesson + 1) ?: Campaign.MISSIONS[1]
                    at >= 0 -> Campaign.MISSIONS.getOrNull(at + 1)
                    else -> null
                },
                leave,
                play,
            )
        Finger(s)
        s.lesson?.let { if (!nav.paused) Pointer(host, it, board != null) }
        if (saying) Say(host) { saying = false }
        s.story?.let { st ->
            if ((st.opening || goals) && s.result == "" && !nav.paused)
                Briefing(st) {
                    goals = false
                    host.game { it.briefed() }
                }
        }
        if (s.handTo != "") HandOver(host, s, leave)
        if (s.net != null && s.result == "")
            LeftPrompt(s.net!!, { host.game { it.keepPlaying() } }, leave)
    }
}

/** What stands beside what on a screen this size, and what gives way where there is little room. */
private class Fit(wide: Dp, high: Dp, s: Hud) {
    /**
     * Where the three buttons at the bottom begin. They stand next to Undo and Execute, all in
     * reach of one thumb, and stay put when the replay button beside them comes and goes. The other
     * thumb has what picks units.
     */
    val middle = wide - 280.dp - 204.dp
    val roomy = middle > 128.dp + 156.dp
    /** The saved groups stand beside Army where they fit, and over it on a narrow screen. */
    val over = s.groups.any { it > 0 } && middle < 141.dp + 50.dp * s.groups.count { it > 0 }
    /** The button for vehicles with nothing to do is at the bottom, unless a low screen is full. */
    val below = s.lesson == null && !(s.mini && over && high < 356.dp)
    /**
     * A list is open on a phone on its side, where there is no height for a long one: it is shown
     * over most of the width instead. Not while a mission is explaining something on the left.
     */
    val low = high < 440.dp && s.lesson == null && s.menuKind != ""
    val tiles = low && s.menuKind != "upgrades"
    val listWidth = if (low) (wide - 130.dp).coerceIn(300.dp, 560.dp) else 300.dp
    /** Something is open on the right-hand side. */
    val side = s.menuKind != "" || (s.sel != null && !s.boxing)
    /** How many rows of buttons there are in the bottom left corner while planning. */
    val rows = 1 + (if (over) 1 else 0) + (if (below) 1 else 0)
}

/** Everything around the board. */
@Composable
private fun BoxWithConstraintsScope.Around(
    host: Host,
    s: Hud,
    fit: Fit,
    say: () -> Unit,
    goals: () -> Unit,
    menu: () -> Unit,
) {
    val tap = LocalTap.current
    Ltr { TurnPanel(s, Modifier.align(Alignment.TopStart)) }
    if (s.lesson == null && s.result == "")
        UnderTurn(
            host,
            s,
            !fit.below && !fit.low,
            say,
            goals,
            Modifier.align(Alignment.TopStart).padding(top = tap + 6.dp),
        )
    EnergyPanel(host, s, fit.roomy, menu, Modifier.align(Alignment.TopEnd))
    s.lesson?.let { l ->
        Ltr {
            Coach(
                host,
                l,
                LocalMouse.current,
                Modifier.align(Alignment.TopStart).padding(top = tap + 10.dp),
            )
        }
    }
    // in a lesson at the bottom, as the coach stands above. Otherwise
    // centred in what is left between the buttons on the left and whatever is open on the right. On
    // a narrow screen that is too little, and it goes under the buttons on the left instead
    Notices(
        host,
        s,
        Modifier.align(if (s.lesson != null) Alignment.BottomStart else Alignment.TopStart)
            .fillMaxWidth()
            .then(
                if (s.lesson != null)
                    Modifier.padding(bottom = 66.dp, end = if (fit.side) 310.dp else 0.dp)
                else if (fit.side && (fit.low || !fit.roomy))
                    Modifier.padding(top = tap + 56.dp, end = fit.listWidth + 10.dp)
                else
                    Modifier.padding(
                        top = tap + 10.dp,
                        start = if (fit.side || !fit.roomy) 170.dp else 0.dp,
                        end = if (fit.side) 310.dp else 0.dp,
                    )
            ),
    )
    if (s.planning)
        Box(Modifier.align(Alignment.BottomStart).padding(start = fit.middle)) {
            Ltr { SpendBar(host, s) }
        }
    GoBar(host, s, Modifier.align(Alignment.BottomEnd))
    // what opens on the right does so over the corner buttons: the middle of the board stays clear,
    // and on a tall screen what it offers is still in reach
    val open = Modifier.align(Alignment.BottomEnd).padding(top = tap + 8.dp, bottom = 58.dp)
    s.sel?.let { u ->
        if (s.menuKind == "" && !s.boxing && s.result == "")
            Ltr { UnitCard(host, s, u, open.cover("side")) }
    }
    // the overview map, if it is switched on: above the bottom-left buttons
    if (
        s.mini &&
            (fit.roomy || !fit.side || (s.hint == "" && !s.waiting())) &&
            s.result == "" &&
            s.menuKind == "" &&
            s.lesson == null &&
            s.story?.note.isNullOrEmpty()
    )
        Overview(
            host,
            s,
            Modifier.align(Alignment.BottomStart)
                .padding(bottom = (tap + 8.dp) * (if (s.planning) fit.rows else 1)),
        )
    if (s.planning && s.result == "") ArmyBar(host, s, fit, Modifier.align(Alignment.BottomStart))
    if (s.menuKind != "")
        Ltr {
            BuyList(
                host,
                s,
                fit.tiles,
                if (fit.tiles) 4 else if (fit.low) 2 else 1,
                open.cover("side").width(fit.listWidth),
            )
        }
}

/** Top left: the turn, and who is still in. */
@Composable
private fun TurnPanel(s: Hud, modifier: Modifier) {
    Row(
        modifier.height(LocalTap.current).panel().padding(horizontal = 13.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.Center) {
            Txt("Turn ${s.turn}", 16f, bold = true, lineHeight = 1.15f)
            Txt(s.phase.uppercase(), 12f, Look.Dim, spacing = 1f, lineHeight = 1.15f)
        }
        Box(Modifier.width(1.dp).height(22.dp).background(Look.Line))
        // the sides: with two, by name; with more, a square each and how many are
        // left
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (s.players.size <= 2) 10.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            for (p in s.players) Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            Color(0xFF000000 or p.color.toLong())
                                .copy(alpha = if (p.alive) 1f else 0.3f)
                        )
                )
                if (s.players.size <= 2)
                    Txt(p.name, 13.5f, if (p.alive) Look.Ink else Look.Dim, lines = 1)
            }
            if (s.players.size > 2)
                Txt(
                    "${s.players.count { it.alive }} of ${s.players.size} left",
                    13f,
                    Look.Dim,
                    modifier = Modifier.padding(start = 4.dp),
                )
        }
    }
}

/**
 * Under the turn: vehicles with nothing to do ([idle]: that button is here and not at the bottom),
 * ways to tell other people something, a scenario's goals, and what others have said.
 */
@Composable
private fun UnderTurn(
    host: Host,
    s: Hud,
    idle: Boolean,
    say: () -> Unit,
    goals: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier, Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (idle) IdleBtn(host, s)
            if (s.net != null)
                IconBtn(Icons.CHAT, "Say something", size = 46.dp, glyph = 21.dp) { say() }
            if (s.allies)
                IconBtn(
                    Icons.MARK,
                    "Mark a spot for allies",
                    key = "M",
                    size = 46.dp,
                    glyph = 22.dp,
                    on = s.marking,
                ) {
                    host.game { it.mark() }
                }
        }
        s.story?.let { st -> Ltr { StoryPanel(st, goals) { host.game { it.readNote() } } } }
        for ((who, text) in s.chat) Ltr {
            Row(
                Modifier.widthIn(max = 280.dp)
                    .panel(Look.small)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                Arrangement.spacedBy(7.dp),
            ) {
                Txt(who, 13f, LocalAccent.current, bold = true, lines = 1)
                Txt(text, 13f, lineHeight = 1.25f)
            }
        }
    }
}

/** Top right: energy, the clock, a way back to the starting view, and the menu. */
@Composable
private fun EnergyPanel(host: Host, s: Hud, roomy: Boolean, menu: () -> Unit, modifier: Modifier) {
    val tap = LocalTap.current
    Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (s.viewMoved && (roomy || s.phase == "Planning"))
            IconBtn(Icons.NORTH, "Put the view back", Modifier.spot("view"), key = "R") {
                host.game { it.resetView() }
            }
        val run = s.phase == "Combat" || s.phase == "Replay"
        Ltr {
            Row(
                Modifier.height(tap).panel().padding(horizontal = 13.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Icon(Icons.BOLT, 18.dp, Look.Energy, filled = true)
                Txt("${s.energy}", 21f, Look.Energy, bold = true, lineHeight = 1f)
                Txt("+${s.income}", 13.5f, Look.Ok, lineHeight = 1f)
                Box(
                    Modifier.padding(horizontal = 4.dp)
                        .width(1.dp)
                        .height(22.dp)
                        .background(Look.Line)
                )
                Clock(s, run)
            }
        }
        if (run)
            TextBtn(
                if (s.opt.speed == 0.5f && s.net == null) "0.5x"
                else if (s.opt.speed == 2f) "2x" else "1x",
                minHeight = tap,
                sound = null,
            ) {
                host.game { it.nextSpeed() }
            }
        IconBtn(Icons.MENU, "Menu", key = "Esc") { menu() }
    }
}

/**
 * The clock. While planning against a timer it counts that down; in the action ([run]), the seconds
 * that are left of it.
 */
@Composable
private fun Clock(s: Hud, run: Boolean) {
    val timed = !run && s.planLeft >= 0
    val t = if (run) s.clock.coerceAtLeast(0f) else if (timed) s.planLeft.toFloat() else s.length
    Row(Modifier.widthIn(min = 48.dp), Arrangement.Center, Alignment.CenterVertically) {
        // planning against a timer reads as minutes and seconds; the
        // action, which is over in seconds, shows hundredths as well
        if (timed) {
            val left = kotlin.math.ceil(t).toInt()
            Txt(
                "%d:%02d".format(left / 60, left % 60),
                21f,
                if (s.planLeft <= 10) Look.Bad else Look.Energy,
                bold = true,
                lineHeight = 1f,
            )
        } else {
            Txt(
                "%02d".format(t.toInt()),
                21f,
                if (run) LocalAccent.current else Look.Ink,
                bold = true,
                lineHeight = 1f,
            )
            Txt(
                "%02d".format(((t * 100).toInt() % 100)),
                13f,
                Look.Dim,
                bold = true,
                lineHeight = 1f,
                modifier = Modifier.padding(start = 2.dp, bottom = 6.dp),
            )
        }
    }
}

/** Who is being waited for, with a way to go on without them, and a line about what to do. */
@Composable
private fun Notices(host: Host, s: Hud, modifier: Modifier) {
    val room = s.net
    val wait = s.waiting()
    Column(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        // somebody is not here: say so, with a way to go on without them
        if (wait)
            Row(
                Modifier.panel(Look.shape)
                    .padding(start = 18.dp, end = if (room!!.looking) 18.dp else 6.dp),
                Arrangement.spacedBy(8.dp),
                Alignment.CenterVertically,
            ) {
                Txt(
                    if (room.looking) room.note.ifEmpty { "Looking for the other players" }
                    else
                        (if (s.phase == "Waiting") "Your orders are in. " else "") +
                            "Waiting for ${room.missing.joinToString(" and ")}",
                    14.5f,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
                if (!room.looking)
                    QuietBtn(
                        if (room.missing.size == 1) "Keep playing with a bot"
                        else "Keep playing with bots",
                        LocalAccent.current,
                    ) {
                        host.game { g -> g.net { it.playOn() } }
                    }
            }
        if (s.hint != "" && !(wait && s.phase == "Waiting"))
            Txt(
                s.hint,
                14.5f,
                if (s.alert) Look.Energy else Look.Ink,
                center = true,
                modifier =
                    Modifier.widthIn(max = 420.dp)
                        .panel(Look.shape)
                        .padding(horizontal = 18.dp, vertical = 8.dp),
            )
    }
}

/** Whether the battle is waiting for someone who is not here. */
private fun Hud.waiting() =
    result == "" && net?.let { it.looking || it.missing.isNotEmpty() } == true

/** The middle of the bottom: what to spend energy on. */
@Composable
private fun SpendBar(host: Host, s: Hud) {
    Row(Modifier.height(50.dp).panel()) {
        Seg(
            Icons.BUILD,
            if (s.factory) "Vehicles" else "Build",
            s.menuKind == "build" || s.menuKind == "vehicles",
            true,
            "build",
        ) {
            host.game { it.build() }
        }
        Seg(Icons.UP, "Upgrade", s.menuKind == "upgrades", s.canUpgrade, "upgrade", sound = null) {
            host.game { it.upgrades() }
        }
        Seg(Icons.SPECIAL, "Special", s.specialOn, s.canSpecial, "special", sound = null) {
            host.game { it.special() }
        }
    }
}

/**
 * Bottom right: take back, and go. Execute stands a little apart, because it can't be taken back.
 */
@Composable
private fun GoBar(host: Host, s: Hud, modifier: Modifier) {
    Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        if (s.planning && s.canReplay)
            IconBtn(
                Icons.REPLAY,
                "Watch the last turn again",
                key = "L",
                size = 50.dp,
                glyph = 24.dp,
            ) {
                host.game { it.replayTurn() }
            }
        if (s.planning)
            IconBtn(
                Icons.UNDO,
                "Undo",
                key = "Z",
                enabled = s.canUndo,
                size = 50.dp,
                glyph = 24.dp,
            ) {
                host.game { it.undo() }
            }
        if (s.phase == "Replay")
            TextBtn("Skip replay", minHeight = 50.dp) { host.game { it.stopReplay() } }
        else if (s.phase == "Waiting")
            TextBtn("Change orders", minHeight = 50.dp, sound = null) {
                host.game { it.changeOrders() }
            }
        else {
            if (s.planning) Spacer(Modifier.width(4.dp))
            Btn(
                Modifier.spot("execute").height(50.dp),
                enabled = s.planning,
                main = true,
                pad = PaddingValues(start = if (s.planning) 14.dp else 18.dp, end = 18.dp),
                sound = null,
                onClick = { host.game { it.execute() } },
            ) {
                if (s.planning) {
                    Icon(Icons.PLAY, 18.dp, Color(0xFF04121E), filled = true)
                    Spacer(Modifier.width(9.dp))
                }
                Txt(
                    if (s.planning) "Execute turn" else s.phase,
                    16f,
                    if (s.planning) Color(0xFF04121E) else Color(0xFF7F93A6),
                    bold = true,
                )
            }
        }
    }
}

/**
 * Bottom left: every fighting vehicle at once, picking with a box, and the groups that have been
 * saved. Vehicles with nothing to do are asked for every turn, so that button is here too if it
 * fits.
 */
@Composable
private fun ArmyBar(host: Host, s: Hud, fit: Fit, modifier: Modifier) {
    Column(modifier, Arrangement.spacedBy(8.dp)) {
        if (fit.below && !fit.low) IdleBtn(host, s)
        if (fit.over && !fit.low) Groups(host, s)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextBtn("Army", Modifier.spot("army"), minHeight = LocalTap.current, sound = null) {
                host.game { it.selectArmy() }
            }
            IconBtn(Icons.BOX, "Pick by drawing a box", key = "X", on = s.boxing) {
                host.game { it.boxSelect() }
            }
            if (!fit.over) Groups(host, s)
        }
    }
}

/** The groups that have been saved, by number and size. */
@Composable
private fun Groups(host: Host, s: Hud) {
    Ltr {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            s.groups.forEachIndexed { i, n ->
                if (n > 0)
                    Btn(
                        minHeight = LocalTap.current,
                        pad = PaddingValues(horizontal = 14.dp),
                        sound = null,
                        onClick = { host.game { it.pickGroup(i) } },
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Txt("${i + 1}", 15f, bold = true)
                            Txt("$n", 12f, Look.Dim)
                        }
                    }
            }
        }
    }
}

/** Goes to the next vehicle that has nothing to do. */
@Composable
private fun IdleBtn(host: Host, s: Hud) {
    if (s.planning && s.idle > 0)
        TextBtn(
            "${s.idle} without orders",
            size = 14f,
            minHeight = LocalTap.current,
            sound = null,
        ) {
            host.game { it.nextIdle() }
        }
}

/**
 * One of the buttons in the bottom middle: an icon over a word, with a line of the player's colour
 * under it when it is on. A tap on one that can't be used says why.
 */
@Composable
private fun Seg(
    icon: String,
    text: String,
    on: Boolean,
    enabled: Boolean,
    id: String,
    sound: String? = "click",
    onClick: () -> Unit,
) {
    val play = LocalSound.current
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val c = LocalAccent.current
    val ink = if (!enabled) Color(0xFF55677A) else if (on) Color.White else Look.Ink
    Box(
        Modifier.spot(id)
            .width(68.dp)
            .fillMaxHeight()
            .background(
                if (on) c.copy(alpha = 0.2f)
                else if (down && enabled) Look.ButtonDown else Color.Transparent
            )
            .clickable(src, null) {
                if (sound != null) play(sound)
                onClick()
            }
    ) {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, 22.dp, ink)
            Txt(text, 12f, ink, bold = true, lineHeight = 1.1f)
        }
        if (on)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(c))
    }
}
