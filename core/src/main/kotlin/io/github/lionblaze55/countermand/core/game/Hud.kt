/*
 * What the game tells the screens. They ask the game to do things but never read its own state;
 * they see these finished pictures of it, made once a frame: [Hud] is a battle as it stands this
 * frame, with everything a button or a list needs worked out already; [NetHud] is a room,
 * [EditHud] the editors. Nothing here does anything. [Options] is the other way round: what the
 * player chose under Settings.
 */
package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.net.Session
import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * One line in a menu: something to build or buy. [note] says why it is not available, or what it
 * does.
 */
data class Item(
    val id: String,
    val name: String,
    val cost: Int,
    val note: String,
    val enabled: Boolean,
    val on: Boolean,
    /** What it belongs to in the list, such as "Weapons", or "". */
    val group: String = "",
)

/**
 * What the buttons and labels around the board should show. A new one is published every frame; two
 * that say the same are equal, so the screen only redraws its buttons when something changed.
 */
data class Hud(
    val turn: Int,
    val energy: Int,
    val income: Int,
    val planning: Boolean,
    val clock: Float,
    val length: Float,
    val mine: Boolean,
    val factory: Boolean,
    val canUpgrade: Boolean,
    val hasOrder: Boolean,
    val menuTitle: String,
    val menu: List<Item>,
    val hint: String,
    val canUndo: Boolean,
    val result: String,
    val stations: Int,
    val map: String,
    val level: String,
    val viewMoved: Boolean,
    val phase: String = "Planning",
    val sel: Sel? = null,
    val players: List<Who> = emptyList(),
    val menuKind: String = "",
    val color: Int = 0x2f9bff,
    val special: String = "",
    val canSpecial: Boolean = false,
    val specialOn: Boolean = false,
    val stats: List<Stat> = emptyList(),
    /** In a campaign mission or a lesson: its name; and in a lesson what its coach says. */
    val mission: String = "",
    val lesson: LessonHud? = null,
    /**
     * How many vehicles are picked together (1 for a vehicle alone, 0 for anything else), how many
     * of the selected kind there are, how many stops its path has, whether taps are adding stops,
     * and the sizes of the three saved groups.
     */
    val picked: Int = 0,
    val ofKind: Int = 0,
    val stops: Int = 0,
    val adding: Boolean = false,
    val groups: List<Int> = emptyList(),
    /** Set while an editor is open; everything else is then empty. */
    val edit: EditHud? = null,
    /**
     * The multiplayer room, while this device is in one; and the hosts heard on the local network
     * while looking for one.
     */
    val net: NetHud? = null,
    val found: List<Pair<String, String>> = emptyList(),
    /**
     * A battle being set up on this device, against bots or to be passed round; and whose turn it
     * is to take the device, while it is covered.
     */
    val setup: NetHud? = null,
    val handTo: String = "",
    /**
     * The selected unit can be told to fire at a place, whether that is being picked or has been,
     * and whether it can be any tile or only a power station.
     */
    val canFire: Boolean = false,
    val fireOn: Boolean = false,
    val lobs: Boolean = false,
    /** How many vehicles have nothing to do. */
    val idle: Int = 0,
    /**
     * A label beside the finger saying what letting go does, and the box being drawn round units:
     * places are parts of the board's width and height.
     */
    val tip: Tip? = null,
    val box: List<Float>? = null,
    val boxing: Boolean = false,
    /**
     * Whether there are people on this player's side, whether a tap marks a spot for them, and what
     * has been said lately.
     */
    val allies: Boolean = false,
    val marking: Boolean = false,
    val chat: List<Pair<String, String>> = emptyList(),
    /** Whether there is a turn that can be watched again. */
    val canReplay: Boolean = false,
    /** Every battle in progress, the last one played first: something to go back to. */
    val battles: List<Saved> = emptyList(),
    /** How many battles were cleared at the start because an update changed the rules. */
    val expired: Int = 0,
    /** Seconds left to plan this turn, or -1 where there is no planning timer running. */
    val planLeft: Int = -1,
    /** Whether the overview map shows. */
    val mini: Boolean = false,
    /** What is chosen under Settings. */
    val opt: Options = Options(),
    /**
     * The map being played, by id, and, while the overview map is switched on, everything this side
     * can see on it: each a place and a colour packed into one number (see [Dot]).
     */
    val mapId: String = "",
    val dots: List<Int> = emptyList(),
    /**
     * More for the overview map: whose each power station is (a colour, -1 for nobody's, -2 for one
     * that is rubble), the tiles this side can see (null: all of them), and the corners of what the
     * screen shows, x and y in turn.
     */
    val owners: List<Int> = emptyList(),
    val seen: java.util.BitSet? = null,
    val frame: List<Float> = emptyList(),
    /** The hint is bad news, or says why something can't be done. */
    val alert: Boolean = false,
    /** The selected vehicle is ordered but not built yet. */
    val coming: Boolean = false,
    /** This player's side is gone, and the others play on. */
    val out: Boolean = false,
    /** What a scenario asks for and says, or null in an ordinary battle. */
    val story: StoryHud? = null,
)

/**
 * A scenario being played. [goals] are this player's and their team's; [others] what the rest are
 * after, each with who. [note]: what it says this turn, or "". [brief] is shown before the first
 * turn, while [opening]. [end]: in an ending that a goal brought about, which one it was.
 */
data class StoryHud(
    val name: String,
    val brief: String,
    val goals: List<GoalHud>,
    val others: List<Pair<String, GoalHud>>,
    val note: String,
    val opening: Boolean,
    val end: String,
)

/**
 * What the coach of a lesson wants next: the name of the step, what to do ([mouse]: for a player
 * with a mouse), which step it is [of] how many, and whether it may be skipped. It points at a
 * [button], at a movement of the [hand], or at a place on the board: [x] and [y] in parts of its
 * width and height, and a [place] that is another number for every other place, and 0 for none.
 */
data class LessonHud(
    val title: String,
    val say: String,
    val mouse: String,
    val at: Int,
    val of: Int,
    val skip: Boolean,
    val button: String,
    val hand: String,
    val place: Int,
    val x: Float,
    val y: Float,
)

/** One goal: what it is, how far along it is ("2 of 5", or ""), and whether it is done. */
data class GoalHud(val text: String, val at: String, val done: Boolean)

/**
 * What the player has chosen under Settings; kept between runs. [quality]: 0 low, 1 medium, 2 high.
 */
data class Options(
    val quality: Int = 1,
    val auto: Boolean = true,
    val bars: Boolean = false,
    val mini: Boolean = false,
    val shake: Boolean = true,
    val haptic: Boolean = true,
    /** How fast a turn plays out: 1 is as it happens. */
    val speed: Float = 1f,
    /** Buttons and panels swap sides, for whoever holds the device the other way round. */
    val left: Boolean = false,
    /** Which of the [Lessons] have been finished, a bit for each. */
    val learned: Int = 0,
) {
    companion object {
        /**
         * The settings as kept in [file], or null if there are none yet. [first] is the graphics
         * level to fall back on.
         */
        fun read(file: java.io.File, first: Int = 1): Options? =
            runCatching { Json.parseToJsonElement(file.readText()) as JsonObject }
                .getOrNull()
                ?.let { j ->
                    fun b(k: String, d: Boolean) =
                        (j[k] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: d
                    Options(
                        ((j["quality"] as? JsonPrimitive)?.content?.toIntOrNull() ?: first)
                            .coerceIn(0, 2),
                        b("auto", true),
                        b("bars", false),
                        b("mini", false),
                        b("shake", true),
                        b("haptic", true),
                        ((j["speed"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 1f).coerceIn(
                            0.5f,
                            2f,
                        ),
                        b("left", false),
                        (j["learned"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                    )
                }
    }
}

/**
 * One mark on the overview map, packed into a number so that a list of them compares cheaply: where
 * it is on the map's plane, which colour, and whether it is a building.
 */
object Dot {
    fun pack(x: Double, y: Double, color: Int, big: Boolean) =
        ((x + 1) * 5).toInt().coerceIn(0, 1023) or
            (((y + 1) * 5).toInt().coerceIn(0, 1023) shl 10) or
            ((color and 15) shl 20) or
            (if (big) 1 shl 24 else 0)

    fun x(d: Int) = (d and 1023) / 5f - 1f

    fun y(d: Int) = ((d shr 10) and 1023) / 5f - 1f

    fun color(d: Int) = (d shr 20) and 15

    fun big(d: Int) = d and (1 shl 24) != 0
}

/**
 * A label beside the finger. [tone]: "" for a plain order, "hit" for an attack, "pal" for a friend,
 * "bad" for something that will not work.
 */
data class Tip(val x: Float, val y: Float, val text: String, val tone: String)

/** A base in a multiplayer lobby. [kind]: "open", "human", "ai" or "closed". */
data class NetSlot(
    val kind: String,
    val name: String,
    val team: Int,
    val level: String,
    val mine: Boolean,
    val ready: Boolean,
    val color: Int = 0,
    val here: Boolean = false,
    val host: Boolean = false,
) {
    val taken
        get() = kind == "human" || kind == "ai"
}

/**
 * A multiplayer room as the screens need it. [state]: "connecting", "online", "reconnecting" or
 * "failed". [info]: the code or address to join by.
 */
data class NetHud(
    val kind: String,
    val host: Boolean,
    val state: String,
    val info: String,
    val phase: String,
    val map: String,
    val mapName: String,
    val slots: List<NetSlot>,
    val canStart: String,
    val note: String,
    val rules: Rules,
    /**
     * Looking for the others in a battle that was left, with nobody found yet; and who is not here
     * right now.
     */
    val looking: Boolean = false,
    val missing: List<String> = emptyList(),
    /** How the teams are set: see [Session.teams]. */
    val teams: String = "",
    /**
     * Somebody left, and this player has not said yet whether to stop too: "pause" or "end", and
     * who it was.
     */
    val left: String = "",
    val leftBy: String = "",
    /** The others play another version of the game, so this battle can't go on here for now. */
    val mismatch: Boolean = false,
)

/**
 * One side in an editor: the colour it is shown in there (in a battle every player has their own),
 * and where on the screen its base is, as parts of the width and height.
 */
data class EditSide(val color: Int, val x: Float, val y: Float)

/**
 * The state of the map editor or the scenario editor, for its buttons: what they have in common,
 * and then one of [land] and [scene].
 */
data class EditHud(
    val name: String,
    val w: Int,
    val h: Int,
    val canUndo: Boolean,
    val changed: Boolean,
    val problems: List<String>,
    val mirror: Boolean,
    /** Why the last tap changed nothing, or "". */
    val refused: String,
    /** Every side there is, in seating order. */
    val sides: List<EditSide>,
    /** The view has been moved, zoomed or turned. */
    val viewMoved: Boolean,
    val land: LandHud?,
    val scene: SceneHud?,
)

/** The map editor: what is painted with, and whether the land is a scenario's. */
data class LandHud(
    val theme: String,
    val brush: Char,
    /** Whether single tiles can be given another land's look (not on a station). */
    val canMix: Boolean,
    val forScene: Boolean,
)

/** The scenario editor: which unit is placed for which side, and the scenario itself. */
data class SceneHud(
    val unit: String,
    val side: Int,
    val scene: Scene,
    val map: GameMap,
    /** A place is being picked on the board. */
    val picking: Picking?,
)

/**
 * The selected unit, for its card: what it is, how hurt it is, and its numbers as label and value.
 */
data class Sel(
    val kind: String,
    val name: String,
    val tag: String,
    val health: Float,
    val shield: Float,
    val chips: List<Pair<String, String>>,
    val mine: Boolean,
    val color: Int,
)

/** One side's numbers when the battle is over. */
data class Stat(
    val name: String,
    val color: Int,
    val alive: Boolean,
    val stations: Int,
    val built: Int,
    val kills: Int,
    val lost: Int,
    val damage: Int,
)

/** One side in the battle, for the row of names at the top. */
data class Who(val name: String, val color: Int, val alive: Boolean)
