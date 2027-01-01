package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.Cfg
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.PlayerCfg
import io.github.lionblaze55.countermand.core.sim.Rules
import io.github.lionblaze55.countermand.core.sim.Sim

/**
 * Who sits at a base in a mission. [kind]: "you", "bot", or "idle" for a side that gives no orders.
 */
class Seat(val name: String, val kind: String, val team: Int, val level: String = "normal")

/**
 * A campaign mission: a map, who sits where, the rules, and anything set up before the first turn.
 * A mission with [steps] is a lesson: see Lesson.kt. In one, [foe] says what the other side does in
 * a turn, by the step the player is at.
 */
class Mission(
    val id: String,
    val name: String,
    val brief: String,
    val map: String,
    val seats: List<Seat>,
    val rules: Rules = Rules(),
    val steps: List<Step> = emptyList(),
    val foe: ((Sim, Step) -> Orders)? = null,
    val setup: (Sim) -> Unit = {},
)

object Campaign {
    private fun you() = Seat("You", "you", 0)

    private fun foe(n: Int, level: String, team: Int = n) = Seat("Bot $n", "bot", team, level)

    private fun ally(n: Int, level: String = "normal") = Seat("Ally $n", "bot", 0, level)

    /** One of the scenarios that come with the game, against bots of a [level]. */
    private fun scenario(id: String, level: String): Mission {
        val m = Data.SCENARIOS.getValue("s_$id")
        val mine = m.sides.indexOfFirst { !it.bot }
        var n = 0
        return Mission(
            id,
            m.name,
            m.plot!!.brief,
            m.id,
            m.sides.mapIndexed { i, s ->
                if (i == mine) Seat("You", "you", s.team)
                else {
                    n++
                    val name = if (s.team == m.sides[mine].team) "Ally $n" else "Bot $n"
                    Seat(name, "bot", s.team, level)
                }
            },
            m.plot.rules,
        )
    }

    val MISSIONS: List<Mission> =
        listOf(
            Lessons.FIRST,
            Mission(
                "fords",
                "Twin Fords",
                "A river with two crossings and four stations. The other side is new to this too. Take the stations on your bank first, then cross where they are not looking.",
                "fords",
                listOf(you(), foe(1, "easy")),
            ),
            Mission(
                "gulch",
                "Short supply",
                "Copper Gulch, and the convoy never came: you start with 300 energy instead of 500. Stations matter more than ever. Their commander knows what they are doing.",
                "gulch",
                listOf(you(), foe(1, "normal")),
                Rules(start = 300),
            ),
            Mission(
                "isles",
                "Blackout",
                "Shoalwater is islands joined by teleporters, and a storm has taken the satellites: no orbital strikes for anyone. Flyers cross water, walkers need the gates.",
                "isles",
                listOf(you(), foe(1, "normal")),
                Rules(orbital = false),
            ),
            Mission(
                "keep",
                "Drydock Nine",
                "Two against two on a station's deck. Your ally holds the base next to yours. Bulkheads block every shot, so artillery that fires over them earns its price.",
                "keep",
                listOf(you(), foe(1, "normal", 1), foe(2, "normal", 1), ally(3)),
            ),
            Mission(
                "slag",
                "Slag Fields",
                "Four bases, everyone for themselves, and turns run eight seconds here. Let the others wear each other down, but do not let one of them take all the stations.",
                "slag",
                listOf(you(), foe(1, "normal"), foe(2, "normal"), foe(3, "normal")),
                Rules(len = 8.0),
            ),
            Mission(
                "crown",
                "Broken Crown",
                "Three against three for the crown. Their side is the best there is and yours is not. Thirteen stations: the side that holds the ring in the middle outlasts the other.",
                "crown",
                listOf(
                    you(),
                    foe(1, "hard", 1),
                    ally(2),
                    foe(3, "hard", 1),
                    ally(4),
                    foe(5, "hard", 1),
                ),
            ),
            scenario("holdout", "normal"),
            scenario("convoy", "normal"),
            scenario("causeway", "hard"),
        )

    /** A mission or a lesson, by what it is called in files. */
    fun find(id: String?) = (MISSIONS + Lessons.ALL).firstOrNull { it.id == id }

    /** The battle a mission starts as. */
    fun cfg(m: Mission, seed: Long) =
        Cfg(
            m.map,
            seed,
            m.seats.mapIndexed { i, s ->
                PlayerCfg(
                    s.name,
                    when (s.kind) {
                        "you" -> "human"
                        "idle" -> "idle"
                        else -> "ai"
                    },
                    s.team,
                    i,
                    i,
                    if (s.kind == "bot") Bot.BONUS[s.level] ?: 0.0 else 0.0,
                    s.level,
                )
            },
            m.rules,
        )

    init {
        for (m in MISSIONS + Lessons.ALL) check(m.seats.size == Data.map(m.map).starts.size) {
            "${m.id}: ${m.seats.size} seats for a map with ${Data.map(m.map).starts.size} bases"
        }
    }
}
