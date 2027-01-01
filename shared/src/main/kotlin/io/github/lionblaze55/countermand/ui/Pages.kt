package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.Backup
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.game.Lessons
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.NetHud
import io.github.lionblaze55.countermand.core.game.Options
import io.github.lionblaze55.countermand.core.game.Saved
import io.github.lionblaze55.countermand.core.game.forget
import java.text.SimpleDateFormat
import java.util.Date

/*
 * Pages that are opened from more than one place: from the main menu, and from the menu of a battle.
 * [close] closes everything; [back], where there is one, goes back to the menu the page was opened from.
 */

/**
 * The menu of a battle: go on, stop for now, or stop for good. Settings and the rules are pages of
 * their own.
 */
@Composable
internal fun PauseMenu(
    s: Hud,
    testing: Boolean,
    close: () -> Unit,
    open: (String) -> Unit,
    startOver: () -> Unit,
    leave: (Boolean) -> Unit,
) {
    var warn by remember { mutableStateOf("") }
    val over = testing || s.result != ""
    Sheet(
        690,
        close,
        if (s.net == null) "Paused" else "Menu",
        top = {
            Txt("${s.mission.ifEmpty { s.map }}, turn ${s.turn}", Type.Small, Look.Dim, lines = 1)
        },
        note =
            if (s.out) "You are out of this battle. Leaving does not change it for the others."
            else warn,
        noteColor = if (s.out) Look.Dim else Look.Energy,
        footer =
            if (over || s.out) null
            else
                ({
                    if (s.net == null)
                        SureBtn(
                            "Start over",
                            "Tap again",
                            { warn = "This battle starts again from turn 1." },
                        ) {
                            startOver()
                        }
                    SureBtn(
                        "Abandon",
                        "Tap again",
                        {
                            warn =
                                if (s.net == null) "This battle is deleted."
                                else
                                    "You give up. The others can end the battle or play on with a bot."
                        },
                    ) {
                        leave(true)
                    }
                }),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(7.dp)) {
                MenuBtn(
                    if (s.out) "Keep watching" else "Resume",
                    "",
                    main = true,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = close,
                )
                if (over)
                    MenuBtn(
                        if (testing) "Back to the editor" else "Main menu",
                        "",
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        leave(false)
                    }
                else if (s.out)
                    MenuBtn("Leave the battle", "", modifier = Modifier.fillMaxWidth()) {
                        leave(true)
                    }
                else
                    MenuBtn(
                        "Save and exit",
                        if (s.net == null) "Continue picks up from here"
                        else "The others are asked what they want to do",
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        leave(false)
                    }
                MenuRow {
                    MenuBtn("How to play", "", modifier = Modifier.weight(1f)) { open("help") }
                    MenuBtn("Settings", "", modifier = Modifier.weight(1f)) { open("settings") }
                }
            }
            Column(Modifier.width(292.dp).padding(top = 4.dp)) { ScoreTable(s.stats, full = false) }
        }
    }
}

/**
 * Somebody left a multiplayer battle: stop too, or go on with a bot in their place. Also says so
 * when the others play another version of the game.
 */
@Composable
internal fun LeftPrompt(room: NetHud, keep: () -> Unit, leave: (Boolean) -> Unit) {
    val who = room.leftBy
    if (room.mismatch)
        Sheet(
            460,
            null,
            "Different versions",
            footer = { TextBtn("Main menu", main = true) { leave(false) } },
        ) {
            Txt(
                "The other players have another version of the game, and everybody needs the same one. A battle can't go on after an update that changes the rules.",
                Type.Body,
                Look.Dim,
                lineHeight = 1.4f,
            )
        }
    else if (room.left != "")
        Sheet(
            500,
            null,
            if (room.left == "end") "$who has given up" else "$who is stopping for now",
            footer = {
                TextBtn("Keep playing") { keep() }
                TextBtn(if (room.left == "end") "End battle" else "Save and exit", main = true) {
                    leave(room.left == "end")
                }
            },
        ) {
            Txt(
                if (room.left == "end")
                    "End the battle for good, or keep playing with a bot in $who's place."
                else
                    "Stop here too and go on together another day, or keep playing with a bot in $who's place until they are back.",
                Type.Body,
                Look.Dim,
                lineHeight = 1.4f,
            )
        }
}

/** Every battle in progress, against bots and people alike. */
@Composable
internal fun BattlesPage(host: Host, battles: List<Saved>, close: () -> Unit, go: (Saved) -> Unit) =
    Sheet(
        640,
        close,
        "Saved battles",
        note =
            "Every battle is saved as you play. In multiplayer, everyone picks Continue to meet again.",
    ) {
        if (battles.isEmpty())
            Txt(
                "No battle is in progress.",
                Type.Body,
                Look.Dim,
                modifier = Modifier.padding(vertical = 10.dp),
            )
        battles.forEachIndexed { i, b ->
            if (i > 0) Rule()
            BattleLine(host, b, i == 0, go)
        }
    }

/** One battle to go back to. */
@Composable
internal fun BattleLine(host: Host, b: Saved, main: Boolean, go: (Saved) -> Unit) =
    key(b.id) {
        Line(
            b.name,
            "Turn ${b.turn} with ${b.with}, ${remember(b.at) { SimpleDateFormat("d MMM HH:mm").format(Date(b.at)) }}",
            lead = {
                MapPicture(
                    Data.map(b.mapId),
                    Modifier.size(66.dp, 40.dp)
                        .clip(Look.small)
                        .background(Color(0xFF0B1118))
                        .padding(2.dp),
                )
            },
        ) {
            SureBtn("Delete", "Tap again") { host.game { it.forget(b.id) } }
            TextBtn("Continue", main = main, minHeight = 46.dp, sound = "execute") { go(b) }
        }
    }

/** How the game looks and sounds, and its updates. */
@Composable
internal fun SettingsPage(
    host: Host,
    opt: Options,
    close: () -> Unit,
    back: (() -> Unit)? = null,
    won: MutableState<Int>? = null,
) {
    var tab by remember { mutableStateOf("Display") }
    Sheet(
        600,
        close,
        "Settings",
        listOfNotNull(
            "Display",
            "Sound".takeIf { host.volumes != null },
            "Data".takeIf { won != null && host.saveFile != null },
            "Updates".takeIf { host.updates != null },
        ),
        tab,
        { tab = it },
        onBack = back,
    ) {
        when (tab) {
            "Sound" -> SoundTab(host)
            "Data" -> DataTab(host, won!!)
            "Updates" -> UpdatesTab(host)
            else -> DisplayTab(host, opt)
        }
    }
}

/** The rules of the game in short. */
@Composable
internal fun HelpPage(
    close: () -> Unit,
    back: (() -> Unit)? = null,
    learned: Int = 0,
    play: ((Mission) -> Unit)? = null,
) =
    Sheet(640, close, "How to play", onBack = back) {
        if (play != null) {
            val next = Lessons.ALL.indices.firstOrNull { learned shr it and 1 == 0 }
            Lessons.ALL.forEachIndexed { i, m ->
                MissionLine(i, m, learned shr i and 1 == 1, i == next) { play(m) }
                Rule()
            }
            Txt(
                "To look things up",
                Type.Head,
                bold = true,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        listOf(
                "The turn" to
                    "Everyone plans at the same time. When you press Execute turn, every side's orders play out together for a few seconds and nobody can change anything. Then you plan again. Destroy every other headquarters to win.",
                "Energy" to
                    "Your headquarters makes energy every turn and each power station you hold adds more. Keep a vehicle next to a station for two seconds of action to take it. One that somebody holds has to be cleared first: no structures of theirs on its pads and no vehicles of theirs within two tiles. The first three make the most; further ones make half.",
                "Damage and repair" to
                    "Any armed vehicle can shoot a station to rubble when you tell it to, and so can an orbital strike. It makes nothing until it is rebuilt: any vehicle beside it does that, and a Repair Droid twice as fast. Every building is repaired by a quarter of its health a turn for each droid beside it or Repair Station near it. What is rebuilt can be shot down again or taken.",
                "Building" to
                    "Tap Build, pick a structure, then tap one of the marked pads around your headquarters or a station you hold. New Pad in the same list buys one more place to build. Tap a factory to order a vehicle; it builds one a turn. The new vehicle shows beside it: tap where it should go, or an enemy, and it sets off as soon as it is built. Drag from the factory to give all its vehicles a place to go.",
                "Orders" to
                    "Tap a unit, then a tile to send it there or an enemy to attack it. Or drag from the unit. The full part of its line is how far it gets this turn. It carries on next turn until it is there; the square button on its card stops it.",
                "Several units" to
                    "Tap a vehicle twice for all of its kind, Army for all that can fight, or the dashed box to draw round some. Save them as group 1, 2 or 3 on their card.",
                "Upgrades and specials" to
                    "Select a unit and tap Upgrade. With several of a kind picked it is for all of them. Special switches on its ability for the turn; a drone's is an orbital strike, which you aim at a tile.",
                "The view" to
                    "Drag the ground to move, pinch to zoom, twist with two fingers to turn. With a mouse: the wheel zooms, dragging with the right button turns, and a right click puts away what is open. The compass button puts the view back. Hold any button without words to see its name.",
                "Stopping" to
                    "Every battle is saved as you play. Save and exit leaves it, and Continue on the main menu goes on with it. An update that changes the rules ends the battles saved before it. With other people, everyone picks Continue to meet again.",
            )
            .forEachIndexed { i, (head, body) ->
                if (i > 0) Rule()
                Row(Modifier.padding(vertical = 2.dp), Arrangement.spacedBy(12.dp)) {
                    Txt(head, Type.Body, bold = true, modifier = Modifier.width(126.dp))
                    Txt(
                        body,
                        13.5f,
                        Color(0xFFC3D0DB),
                        lineHeight = 1.35f,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
    }

/** A mission or a lesson in a list: its number, what it is about, and a button to play it. */
@Composable
internal fun MissionLine(
    i: Int,
    m: Mission,
    won: Boolean,
    next: Boolean,
    modifier: Modifier = Modifier,
    shut: String? = null,
    play: () -> Unit,
) =
    Row(
        modifier.fillMaxWidth().padding(vertical = 3.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Txt(
            "${i + 1}",
            24f,
            if (shut == null) LocalAccent.current else Color(0xFF55677A),
            bold = true,
            modifier = Modifier.width(24.dp),
        )
        Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(
                    m.name,
                    Type.Head,
                    if (shut == null) Look.Ink else Look.Dim,
                    bold = true,
                    lines = 1,
                )
                if (won) Txt(if (m.steps.isEmpty()) "won" else "done", Type.Small, Look.Ok)
            }
            Txt(shut ?: m.brief, Type.Small, Look.Dim, lineHeight = 1.3f)
        }
        if (shut == null) {
            if (won) QuietBtn("Again", sound = "execute", onClick = play)
            else TextBtn("Play", main = next, minHeight = 46.dp, sound = "execute", onClick = play)
        }
    }

/** A button of a menu: its name and, for one that can't be used yet, why under it. */
@Composable
internal fun MenuBtn(
    name: String,
    note: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    main: Boolean = false,
    onClick: () -> Unit,
) =
    Btn(
        modifier,
        enabled,
        main,
        minHeight = LocalTap.current,
        pad = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
        onClick = onClick,
    ) {
        Column {
            Txt(
                name,
                Type.Head,
                if (!enabled) Color(0xFF6C7F91) else if (main) Color(0xFF04121E) else Look.Ink,
                bold = true,
                lines = 1,
                lineHeight = 1.15f,
            )
            if (note != "")
                Txt(
                    note,
                    Type.Tiny,
                    if (main) Color(0xCC04121E) else Color(0xFF8195A8),
                    lines = 1,
                    lineHeight = 1.15f,
                )
        }
        Spacer(Modifier.weight(1f))
    }

/** Buttons of a menu side by side, all as tall as the tallest. */
@Composable
internal fun MenuRow(content: @Composable RowScope.() -> Unit) =
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        Arrangement.spacedBy(7.dp),
        content = content,
    )

/**
 * How the game looks and feels: the graphics level and the things that are either on or off, two to
 * a row so that nothing is below the fold.
 */
@Composable
private fun DisplayTab(host: Host, opt: Options) {
    fun set(o: Options) {
        host.game { it.setOpt(o) }
    }
    @Composable
    fun pair(a: @Composable () -> Unit, b: (@Composable () -> Unit)?) =
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(22.dp), Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { a() }
            Box(Modifier.weight(1f)) { b?.invoke() }
        }
    pair(
        {
            Field("Graphics", 74.dp) {
                Choice(listOf(0 to "Low", 1 to "Medium", 2 to "High"), opt.quality) {
                    set(opt.copy(quality = it))
                }
            }
        },
        { Toggle("Lower them if the device struggles", opt.auto) { set(opt.copy(auto = it)) } },
    )
    Rule()
    pair(
        { Toggle("Always show health bars", opt.bars) { set(opt.copy(bars = it)) } },
        { Toggle("Overview map in a corner", opt.mini) { set(opt.copy(mini = it)) } },
    )
    Rule()
    pair(
        { Toggle("Shake the view on explosions", opt.shake) { set(opt.copy(shake = it)) } },
        if (host.vibrates)
            ({ Toggle("Vibrate on orders", opt.haptic) { set(opt.copy(haptic = it)) } })
        else
            host.fullscreen?.let { full ->
                {
                    var on by remember { mutableStateOf(full) }
                    Toggle("Full screen", on) {
                        on = it
                        host.fullscreen(it)
                    }
                }
            },
    )
    Rule()
    pair({ Toggle("Swap sides for the left hand", opt.left) { set(opt.copy(left = it)) } }, null)
}

/** The three volumes. */
@Composable
private fun SoundTab(host: Host) {
    val v =
        host.volumes
            ?: run {
                Txt("There is no sound on this device.", Type.Body, Look.Dim)
                return
            }
    for ((name, get, set) in
        listOf(
            Triple("Master", { v.master }, { x: Float -> v.master = x }),
            Triple("Music", { v.music }, { x: Float -> v.music = x }),
            Triple("Effects", { v.effects }, { x: Float -> v.effects = x }),
        )) Row(verticalAlignment = Alignment.CenterVertically) {
        Txt(name, Type.Small + 0.5f, Look.Dim, modifier = Modifier.width(74.dp))
        Slider(get(), Modifier.weight(1f), onDone = { if (name != "Music") host.sound("select") }) {
            set(it)
            v.changed()
        }
        Txt(
            "${(get() * 100).toInt()}",
            Type.Body,
            modifier = Modifier.width(44.dp).padding(start = 12.dp),
        )
    }
}

/** Everything kept on this device in one file, to move to another device or keep safe. */
@Composable
private fun DataTab(host: Host, won: MutableState<Int>) {
    var note by remember {
        mutableStateOf("Settings, saved battles, your maps and the campaign, in one file.")
    }
    val dir = host.saveDir ?: return
    Line("Everything on this device", "Writes one file with all of it") {
        TextBtn("Export", minHeight = 46.dp) {
            host.saveFile?.invoke(
                "Countermand data",
                Backup.pack(dir, host.playerName, host.cleared),
            ) {
                note = it
            }
        }
    }
    Rule()
    Line("Data from another device", "Adds what is in such a file to what is here") {
        TextBtn("Import", minHeight = 46.dp) {
            host.openFile?.invoke(Backup::isOne) { t ->
                if (t != null) {
                    val f = Backup.unpack(t, dir, host.maps)
                    if (f == null) note = "That is not a file with Countermand data."
                    else {
                        if (host.playerName == "") host.playerName = f.name
                        if (f.cleared > won.value) {
                            won.value = f.cleared
                            host.cleared = f.cleared
                        }
                        host.game { it.store(dir) }
                        note = "Imported."
                    }
                } else note = "No file with Countermand data was picked."
            }
        }
    }
    Txt(
        listOf(note, host.mapsHint).filter { it != "" }.joinToString(" "),
        Type.Small,
        Look.Dim,
        lineHeight = 1.35f,
    )
}

/** Looking for a newer version. */
@Composable
private fun UpdatesTab(host: Host) {
    val up = host.updates ?: return
    Toggle("Look for updates when the game starts", up.auto) { up.setAutomatic(it) }
    Rule()
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        TextBtn(
            if (up.checking) "Looking" else "Check now",
            enabled = !up.checking,
            minHeight = 46.dp,
        ) {
            up.check(true)
        }
        Txt(
            if (up.message != "" && up.release == null) up.message
            else "You have version ${host.version}.",
            Type.Small,
            Look.Dim,
            modifier = Modifier.weight(1f),
        )
    }
}
