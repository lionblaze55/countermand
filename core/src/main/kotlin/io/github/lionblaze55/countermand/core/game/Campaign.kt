package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.sim.Cfg
import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.PlayerCfg
import io.github.lionblaze55.countermand.core.sim.Rules
import io.github.lionblaze55.countermand.core.sim.Sim

/**
 * Who sits at a base in a mission. [kind]: "you", "bot", or "idle" for a side that gives no orders.
 */
class Seat(val name: String, val kind: String, val team: Int, val level: String = "normal")

/**
 * What a guided step can look at: the battle, and what the player has planned for the coming turn
 * but not yet executed.
 */
class Seen(val sim: Sim, val me: Int, val planned: List<String>) {
    fun mine(kind: String) = sim.s.ents.count { it.o == me && it.t == kind && !it.dead }

    fun stations() = sim.s.nodes.count { it.owner == me }
}

/** One step of a guided mission: what to tell the player, and how to know they have done it. */
class Step(val text: String, val done: (Seen) -> Boolean)

/**
 * A campaign mission: a map, who sits where, the rules, and anything set up before the first turn.
 * A mission with [steps] walks the player through them one at a time; without, it is a battle with
 * a briefing.
 */
class Mission(
    val id: String,
    val name: String,
    val brief: String,
    val map: String,
    val seats: List<Seat>,
    val rules: Rules = Rules(),
    val steps: List<Step> = emptyList(),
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
            Mission(
                "drill",
                "First orders",
                "Learn the game one step at a time: build, give orders, take a power station and destroy a base that does not fight back much.",
                "c_drill",
                listOf(you(), Seat("Target", "idle", 1)),
                Rules(start = 600),
                steps =
                    listOf(
                        Step(
                            "This is your Headquarters. Lose it and you lose the battle. Tap Build, pick the Vehicle Factory, then tap one of the lit pads beside the Headquarters."
                        ) {
                            it.mine("factory") > 0 || "factory" in it.planned
                        },
                        Step(
                            "Nothing happens until the turn runs. Tap Execute turn: both sides then carry out their orders at the same time, for five seconds."
                        ) {
                            it.mine("factory") > 0
                        },
                        Step(
                            "Tap your factory, tap Vehicles and pick the Walker Tank. A factory builds one vehicle a turn. It shows beside the factory, where it will appear. Then execute the turn."
                        ) {
                            it.mine("tank") > 0
                        },
                        Step(
                            "There is a power station east of here. Drag to move the view, pinch to zoom, twist with two fingers to turn it. Tap your tank, then a tile next to the station, and execute the turn."
                        ) { s ->
                            s.stations() > 0 ||
                                s.sim.s.ents.any { e ->
                                    e.o == s.me &&
                                        e.t == "tank" &&
                                        s.sim.s.nodes.any { n -> Hex.dist(e.x, e.y, n.x, n.y) <= 1 }
                                }
                        },
                        Step(
                            "A vehicle that stands next to a station for two seconds of action takes it. Units keep their orders from turn to turn, so just execute turns until the station is yours."
                        ) {
                            it.stations() > 0
                        },
                        Step(
                            "The station adds 100 energy every turn, and its pads are now yours. Tap Build and put a Laser Cannon on a pad by the station, and order a second tank from the factory. Then execute the turn."
                        ) {
                            it.mine("laser") > 0 && it.mine("tank") >= 2
                        },
                        Step(
                            "Their base is in the east, guarded by one tank. Tap a tank of yours, then tap the enemy tank to attack it. Send both. Units also fire by themselves at whatever comes in range."
                        ) { s ->
                            s.sim.s.ents.none { it.o != s.me && it.t == "tank" && !it.dead }
                        },
                        Step(
                            "Now their Headquarters. Tap each tank, then tap the Headquarters, and execute turns until it falls. Destroying every enemy Headquarters wins the battle."
                        ) {
                            it.sim.s.over != null
                        },
                    ),
                setup = { sim -> // the target: a worn-down base with a single guard
                    val hq = sim.s.ents.first { it.o == 1 && it.t == "hq" }
                    hq.hp = 160.0
                    sim.exit(hq, "tank", null)?.let { p ->
                        val g: Ent = sim.spawn("tank", 1, p[0], p[1])
                        g.hp = 60.0
                    }
                },
            ),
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

    /** The battle a mission starts as. */
    fun cfg(m: Mission, seed: Long) =
        Cfg(
            m.map,
            seed,
            null,
            false,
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
        for (m in MISSIONS) check(m.seats.size == Data.map(m.map).starts.size) {
            "${m.id}: ${m.seats.size} seats for a map with ${Data.map(m.map).starts.size} bases"
        }
    }
}
