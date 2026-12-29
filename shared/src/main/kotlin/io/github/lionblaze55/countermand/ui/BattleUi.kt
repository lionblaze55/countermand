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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.Campaign
import io.github.lionblaze55.countermand.core.game.GoalHud
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.Item
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.Stat
import io.github.lionblaze55.countermand.core.game.StoryHud
import io.github.lionblaze55.countermand.core.game.addStop
import io.github.lionblaze55.countermand.core.game.boxSelect
import io.github.lionblaze55.countermand.core.game.briefed
import io.github.lionblaze55.countermand.core.game.build
import io.github.lionblaze55.countermand.core.game.changeOrders
import io.github.lionblaze55.countermand.core.game.choose
import io.github.lionblaze55.countermand.core.game.closeMenu
import io.github.lionblaze55.countermand.core.game.deselect
import io.github.lionblaze55.countermand.core.game.execute
import io.github.lionblaze55.countermand.core.game.fireAtTile
import io.github.lionblaze55.countermand.core.game.keepPlaying
import io.github.lionblaze55.countermand.core.game.lookAt
import io.github.lionblaze55.countermand.core.game.mark
import io.github.lionblaze55.countermand.core.game.nextIdle
import io.github.lionblaze55.countermand.core.game.nextSpeed
import io.github.lionblaze55.countermand.core.game.pickGroup
import io.github.lionblaze55.countermand.core.game.readNote
import io.github.lionblaze55.countermand.core.game.replayTurn
import io.github.lionblaze55.countermand.core.game.resetView
import io.github.lionblaze55.countermand.core.game.saveGroup
import io.github.lionblaze55.countermand.core.game.say
import io.github.lionblaze55.countermand.core.game.selectArmy
import io.github.lionblaze55.countermand.core.game.selectKind
import io.github.lionblaze55.countermand.core.game.special
import io.github.lionblaze55.countermand.core.game.stop
import io.github.lionblaze55.countermand.core.game.stopReplay
import io.github.lionblaze55.countermand.core.game.takeBack
import io.github.lionblaze55.countermand.core.game.takeOver
import io.github.lionblaze55.countermand.core.game.upgrades

/**
 * A battle on screen: what is going on along the top, what can be done along the bottom, and
 * whatever is open over it.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val tap = LocalTap.current
    val room = s.net
    var saying by remember { mutableStateOf(false) }
    var goals by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    // a mission won opens the next one
    val won = s.result == "You won"
    val at = if (s.mission != "") Campaign.MISSIONS.indexOfFirst { it.name == s.mission } else -1
    LaunchedEffect(won, at) { if (won && at >= 0 && at + 1 > cleared) setCleared(at + 1) }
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
                if (s.opt.left) LayoutDirection.Rtl else LayoutDirection.Ltr
        ) {
            BoxWithConstraints(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(10.dp)
            ) {
                // the three buttons at the bottom stand next to Undo and Execute, all in reach of
                // one thumb, and stay put when the replay button beside them comes and goes.
                // The other thumb has what picks units. The saved groups stand beside Army where
                // they fit, and over it on a narrow screen
                val middle = maxWidth - 280.dp - 204.dp
                val roomy = middle > 128.dp + 156.dp
                val groups = s.groups.any { it > 0 }
                val over = groups && middle < 141.dp + 50.dp * s.groups.count { it > 0 }
                // vehicles with nothing to do are asked for every turn, so that button is down
                // there too, unless a low screen is full already
                val below = s.guide == "" && !(s.mini && over && maxHeight < 356.dp)
                // a phone on its side has no height for a long list: what can be built is shown as
                // small tiles there, all at once, over most of the width. Not while a mission is
                // explaining something on the left
                val low = maxHeight < 440.dp && s.guide == "" && s.menuKind != ""
                val high = 1 + (if (over) 1 else 0) + (if (below) 1 else 0)
                val idle: @Composable () -> Unit = {
                    if (s.planning && s.idle > 0)
                        TextBtn(
                            "${s.idle} without orders",
                            size = 14f,
                            minHeight = tap,
                            sound = null,
                        ) {
                            host.game { it.nextIdle() }
                        }
                }
                // top left: the turn, and who is still in
                Ltr {
                    Row(
                        Modifier.align(Alignment.TopStart)
                            .height(tap)
                            .panel()
                            .padding(horizontal = 13.dp),
                        Arrangement.spacedBy(12.dp),
                        Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.Center) {
                            Txt("Turn ${s.turn}", 16f, bold = true, lineHeight = 1.15f)
                            Txt(
                                s.phase.uppercase(),
                                12f,
                                Look.Dim,
                                spacing = 1f,
                                lineHeight = 1.15f,
                            )
                        }
                        Box(Modifier.width(1.dp).height(22.dp).background(Look.Line))
                        // the sides: with two, by name; with more, a square each and how many are
                        // left
                        Row(
                            horizontalArrangement =
                                Arrangement.spacedBy(if (s.players.size <= 2) 10.dp else 5.dp),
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
                                    Txt(
                                        p.name,
                                        13.5f,
                                        if (p.alive) Look.Ink else Look.Dim,
                                        lines = 1,
                                    )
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
                // under it: vehicles that have nothing to do, and with other people about, ways to
                // tell them something
                if (s.guide == "" && s.result == "")
                    Column(
                        Modifier.align(Alignment.TopStart).padding(top = tap + 6.dp),
                        Arrangement.spacedBy(6.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!below && !low) idle()
                            if (room != null)
                                IconBtn(Icons.CHAT, "Say something", size = 46.dp, glyph = 21.dp) {
                                    typed = ""
                                    saying = true
                                }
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
                        s.story?.let { st ->
                            Ltr { StoryPanel(st, { goals = true }) { host.game { it.readNote() } } }
                        }
                        for ((who, text) in s.chat) Ltr {
                            Row(
                                Modifier.widthIn(max = 280.dp)
                                    .panel(Look.small)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                Arrangement.spacedBy(7.dp),
                            ) {
                                Txt(who, 13f, c, bold = true, lines = 1)
                                Txt(text, 13f, lineHeight = 1.25f)
                            }
                        }
                    }
                // top right: energy, the clock, a way back to the starting view, the menu
                Row(
                    Modifier.align(Alignment.TopEnd),
                    Arrangement.spacedBy(6.dp),
                    Alignment.CenterVertically,
                ) {
                    if (s.viewMoved && (roomy || s.phase == "Planning"))
                        IconBtn(Icons.NORTH, "Put the view back", key = "R") {
                            host.game { it.resetView() }
                        }
                    val run = s.phase == "Combat" || s.phase == "Replay"
                    // while planning against a timer, the clock counts that down instead
                    val timed = !run && s.planLeft >= 0
                    val t =
                        if (run) s.clock.coerceAtLeast(0f)
                        else if (timed) s.planLeft.toFloat() else s.length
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
                            Row(
                                Modifier.widthIn(min = 48.dp),
                                Arrangement.Center,
                                Alignment.CenterVertically,
                            ) {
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
                                        if (run) c else Look.Ink,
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
                    }
                    if (run)
                        TextBtn(
                            if (s.opt.speed == 0.5f && room == null) "0.5x"
                            else if (s.opt.speed == 2f) "2x" else "1x",
                            minHeight = tap,
                            sound = null,
                        ) {
                            host.game { it.nextSpeed() }
                        }
                    IconBtn(Icons.MENU, "Menu", key = "Esc") { nav.paused = true }
                }
                // a line about what to do, under the top row
                // a guided mission says what to do next, unless something more pressing is being
                // said
                // it sits down the left side, clear of the middle of the board where the tapping
                // happens
                if (s.guide != "" && s.hint == "")
                    Ltr {
                        Column(
                            Modifier.align(Alignment.TopStart)
                                .padding(top = tap + 10.dp)
                                .width(292.dp)
                                .panel(Look.shape)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            Arrangement.spacedBy(3.dp),
                        ) {
                            Txt("Step ${s.guideAt}", 12f, c, bold = true)
                            Txt(s.guide, 14f, lineHeight = 1.3f)
                        }
                    }
                // it is centred in what is left between the buttons on the left and whatever is
                // open on the right
                // on a narrow screen that is too little, and it goes under the buttons on the left
                // instead
                val side = s.menuKind != "" || (s.sel != null && !s.boxing)
                val tiles = low && s.menuKind != "upgrades"
                val listWidth = if (low) (maxWidth - 130.dp).coerceIn(300.dp, 560.dp) else 300.dp
                val left = if (side || !roomy) 170.dp else 0.dp
                val wait =
                    room != null && s.result == "" && (room.looking || room.missing.isNotEmpty())
                Column(
                    Modifier.align(Alignment.TopStart)
                        .fillMaxWidth()
                        .then(
                            if (side && (low || !roomy))
                                Modifier.padding(top = tap + 56.dp, end = listWidth + 10.dp)
                            else
                                Modifier.padding(
                                    top = tap + 10.dp,
                                    start = left,
                                    end = if (side) 310.dp else 0.dp,
                                )
                        ),
                    Arrangement.spacedBy(6.dp),
                    Alignment.CenterHorizontally,
                ) {
                    // somebody is not here: say so, with a way to go on without them
                    if (wait)
                        Row(
                            Modifier.panel(Look.shape)
                                .padding(start = 18.dp, end = if (room!!.looking) 18.dp else 6.dp),
                            Arrangement.spacedBy(8.dp),
                            Alignment.CenterVertically,
                        ) {
                            Txt(
                                if (room.looking)
                                    room.note.ifEmpty { "Looking for the other players" }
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
                                    c,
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

                // beside those in the corner: what to spend energy on
                if (s.planning)
                    Box(Modifier.align(Alignment.BottomStart).padding(start = middle)) {
                        Ltr {
                            Row(Modifier.height(50.dp).panel()) {
                                Seg(
                                    Icons.BUILD,
                                    if (s.factory) "Vehicles" else "Build",
                                    s.menuKind == "build" || s.menuKind == "vehicles",
                                    true,
                                ) {
                                    host.game { it.build() }
                                }
                                Seg(
                                    Icons.UP,
                                    "Upgrade",
                                    s.menuKind == "upgrades",
                                    s.canUpgrade,
                                    sound = null,
                                ) {
                                    host.game { it.upgrades() }
                                }
                                Seg(
                                    Icons.SPECIAL,
                                    "Special",
                                    s.specialOn,
                                    s.canSpecial,
                                    sound = null,
                                ) {
                                    host.game { it.special() }
                                }
                            }
                        }
                    }
                // bottom right: take back, and go. Execute stands a little apart, because it can't
                // be taken back
                Row(
                    Modifier.align(Alignment.BottomEnd),
                    Arrangement.spacedBy(6.dp),
                    Alignment.CenterVertically,
                ) {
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
                            Modifier.height(50.dp),
                            enabled = s.planning,
                            main = true,
                            pad =
                                PaddingValues(
                                    start = if (s.planning) 14.dp else 18.dp,
                                    end = 18.dp,
                                ),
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
                // the selected unit, over the corner buttons where the lists open too: the middle
                // of the board stays clear, and on a tall screen what it offers is still in reach
                s.sel?.let { u ->
                    if (s.menuKind == "" && !s.boxing && s.result == "")
                        Ltr {
                            Column(
                                Modifier.align(Alignment.BottomEnd)
                                    .padding(top = tap + 8.dp, bottom = 58.dp)
                                    .width(300.dp)
                                    .panel()
                                    .padding(9.dp),
                                Arrangement.spacedBy(7.dp),
                            ) {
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
                                                c,
                                                lines = 1,
                                                lineHeight = 1.1f,
                                            )
                                        else if (u.tag != "")
                                            Txt(
                                                u.tag,
                                                Type.Small,
                                                if (u.mine) Look.Dim
                                                else Color(0xFF000000 or u.color.toLong()),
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
                                        IconBtn(
                                            Icons.STOP,
                                            "Stop",
                                            key = "Del",
                                            size = 44.dp,
                                            glyph = 20.dp,
                                        ) {
                                            host.game { it.stop() }
                                        }
                                    IconBtn(
                                        Icons.X,
                                        "Close",
                                        key = "Esc",
                                        size = 44.dp,
                                        glyph = 18.dp,
                                    ) {
                                        host.game { it.deselect() }
                                    }
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    for ((k, v) in u.chips) Row(
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        Txt(
                                            k,
                                            Type.Tiny,
                                            Look.Dim,
                                            modifier = Modifier.padding(end = 4.dp, bottom = 1.dp),
                                        )
                                        Txt(v, 14f, bold = true, lineHeight = 1.2f)
                                    }
                                }
                                // what it can be told besides where to go: fire at a place, add
                                // stops to its path, or pick all of its kind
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
                                        TextBtn(
                                            "Take back",
                                            size = 14f,
                                            minHeight = 44.dp,
                                            sound = null,
                                        ) {
                                            host.game { it.takeBack() }
                                        }
                                    }
                                else if (s.picked > 0)
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Txt(
                                            "Save as group",
                                            Type.Small,
                                            Look.Dim,
                                            modifier = Modifier.weight(1f),
                                        )
                                        for (i in 0 until 3) TextBtn(
                                            "${i + 1}",
                                            size = 14f,
                                            minHeight = 44.dp,
                                            sound = null,
                                        ) {
                                            host.game { it.saveGroup(i) }
                                        }
                                    }
                            }
                        }
                }
                // the overview map, if it is switched on: above the bottom-left buttons. A tap on
                // it moves the view there
                if (
                    s.mini &&
                        (roomy || !side || (s.hint == "" && !wait)) &&
                        s.result == "" &&
                        s.menuKind == "" &&
                        s.guide == "" &&
                        s.story?.note.isNullOrEmpty()
                )
                    Data.map(s.mapId).let { m ->
                        MapPicture(
                            m,
                            Modifier.align(Alignment.BottomStart)
                                .padding(bottom = (tap + 8.dp) * (if (s.planning) high else 1))
                                .size(
                                    136.dp,
                                    (136f * ((m.h - 1) * 0.866f + 1) / (m.w + 0.5f))
                                        .coerceIn(60f, 130f)
                                        .dp,
                                )
                                .panel(Look.small)
                                .padding(3.dp),
                            s.dots,
                            s,
                        ) { x, y ->
                            host.game { it.lookAt(x, y) }
                        }
                    }
                // bottom left: every fighting vehicle at once, and the groups that have been saved
                if (s.planning && s.result == "") {
                    val saved: @Composable () -> Unit = {
                        Ltr {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                s.groups.forEachIndexed { i, n ->
                                    if (n > 0)
                                        Btn(
                                            minHeight = tap,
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
                    Column(Modifier.align(Alignment.BottomStart), Arrangement.spacedBy(8.dp)) {
                        if (below && !low) idle()
                        if (over && !low) saved()
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextBtn("Army", minHeight = tap, sound = null) {
                                host.game { it.selectArmy() }
                            }
                            IconBtn(Icons.BOX, "Pick by drawing a box", key = "X", on = s.boxing) {
                                host.game { it.boxSelect() }
                            }
                            if (!over) saved()
                        }
                    }
                }
                // the list a button opened, down the right-hand side
                if (s.menuKind != "")
                    Ltr {
                        Column(
                            Modifier.align(Alignment.BottomEnd)
                                .padding(top = tap + 8.dp, bottom = 58.dp)
                                .width(listWidth)
                                .panel()
                                .padding(10.dp),
                            Arrangement.spacedBy(8.dp),
                        ) {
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
                                            modifier =
                                                Modifier.padding(
                                                    start = 8.dp,
                                                    top = if (i > 0) 6.dp else 0.dp,
                                                ),
                                        )
                                    // each group begins a row of its own
                                    val across = if (tiles) 4 else if (low) 2 else 1
                                    for (row in of.value.chunked(across)) Row(
                                        Modifier.height(IntrinsicSize.Max),
                                        Arrangement.spacedBy(if (tiles) 4.dp else 6.dp),
                                    ) {
                                        for (it in row) if (tiles)
                                            Tile(host, it, { told = it.note }, choose)
                                        else Card(host, it, s.menuKind != "upgrades", choose)
                                        repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            }
                        }
                    }
            }
        }
        // the menu, and the pages behind it, which are the main menu's own. A tap outside any of
        // them goes back to the battle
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
        // the battle is over
        val next = if (won && at >= 0) Campaign.MISSIONS.getOrNull(at + 1) else null
        if (s.result != "")
            Sheet(
                620,
                null,
                backKey = { leave(false) },
                head = {
                    Txt(s.result, 26f, if (won) Look.Ok else Look.Ink, bold = true, lines = 1)
                },
                top = {
                    Txt(
                        "${s.mission.ifEmpty { s.map }}, turn ${s.turn}",
                        Type.Small,
                        Look.Dim,
                        lines = 1,
                    )
                },
                footer = {
                    QuietBtn(if (nav.testing) "Back to the editor" else "Main menu") {
                        leave(false)
                    }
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
        // what is under the finger is hidden by it, so what letting go does is said beside it; and
        // the box being drawn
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
        if (saying)
            Prompt(
                host,
                "Say something",
                "Everyone in the battle sees it.",
                typed,
                80,
                "Send",
                { typed = it },
                "Cancel",
                { saying = false },
            ) {
                val t = typed
                host.game { it.say(t) }
                saying = false
            }
        s.story?.let { st ->
            if ((st.opening || goals) && s.result == "" && !nav.paused)
                Briefing(st) {
                    goals = false
                    host.game { it.briefed() }
                }
        }
        // one device, several players: the board stays covered until the next one has it
        if (s.handTo != "")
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
                        if (s.canReplay)
                            " The replay button shows you the last turn from your side."
                        else "",
                    Type.Body,
                    Look.Dim,
                    lineHeight = 1.4f,
                )
            }
        if (room != null && s.result == "")
            LeftPrompt(room, { host.game { it.keepPlaying() } }, leave)
    }
}

/**
 * In a scenario, under the turn: what this player has to do and how far along it is. A tap opens
 * the [Briefing]. What the scenario says this turn stands under it until it is put away.
 */
@Composable
private fun StoryPanel(st: StoryHud, open: () -> Unit, read: () -> Unit) {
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
private fun Briefing(st: StoryHud, close: () -> Unit) =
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
    sound: String? = "click",
    onClick: () -> Unit,
) {
    val play = LocalSound.current
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val c = LocalAccent.current
    val ink = if (!enabled) Color(0xFF55677A) else if (on) Color.White else Look.Ink
    Box(
        Modifier.width(68.dp)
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
        Modifier.scale(if (down) 0.98f else 1f)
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
