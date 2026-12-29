package io.github.lionblaze55.countermand.core.ai

import io.github.lionblaze55.countermand.core.sim.*
import kotlin.random.Random

/**
 * How a bot level plays. [save]: share of energy left unspent. [ups]: eagerness to upgrade. [push]:
 * how much stronger it wants to be before attacking. [cap]: stations it goes for at once. [max]:
 * army size it stops building at. [wary]: backs off from stronger groups. [group]: sends
 * reinforcements together. [focus]: agrees on targets.
 */
class Level(
    val save: Double,
    val ups: Double,
    val push: Double,
    val specials: Double,
    val cap: Int,
    val max: Int,
    val wary: Boolean,
    val group: Boolean,
    val focus: Boolean,
)

/** What a bot remembers between turns. One per bot, kept by whoever runs the match. */
class BotMemory {
    var seen = 0.0
    var push = false
    /** Sits tight: holds its own half, builds, and attacks late with everything. */
    var calm = false
}

/**
 * The computer opponent. It plays by the same rules and with the same orders as a person: it knows
 * where the bases and stations are, and otherwise only what its team can see. It runs on one device
 * and its orders are sent out like anyone else's, so it may use ordinary random numbers.
 *
 * Because of the random numbers it cannot be checked turn by turn like the rules; BotTest checks
 * instead that matches finish and that the levels rank in the right order.
 */
class Bot(private val rnd: Random = Random.Default) {
    companion object {
        val LEVEL =
            mapOf(
                "easy" to
                    Level(0.4, 0.2, 1.7, 0.1, 1, 6, wary = false, group = false, focus = false),
                "normal" to
                    Level(0.1, 0.6, 1.2, 0.6, 3, 14, wary = true, group = true, focus = false),
                "hard" to Level(0.0, 0.9, 1.0, 1.0, 4, 24, wary = true, group = true, focus = true),
            )
        /**
         * Extra (or missing) income per level. The lobby says so, nothing is hidden. "insane" plays
         * like hard with more income.
         */
        val BONUS = mapOf("easy" to -0.4, "normal" to -0.15, "hard" to 0.0, "insane" to 0.5)
        internal val SIEGE = setOf("spider", "plasma")
        /** Vehicles that do not fight. */
        internal val SUPPORT = setOf("drone", "droid")
        internal val WANTED =
            mapOf( // upgrades in the order a bot buys them
                "droid" to listOf("arms"),
                "tank" to listOf("gun", "plate", "gun2", "over", "servo"),
                "hover" to listOf("shield", "nap", "turbo"),
                "spider" to listOf("he", "barrel", "plate"),
                "mech" to listOf("fist", "shield", "chest", "coil"),
                "plasma" to listOf("hot", "lens", "shield"),
                "laser" to listOf("focus", "shield", "cutter", "lens"),
                "incend" to listOf("clust", "nap", "shield"),
                "repair" to listOf("boost", "reach"),
                "silo" to listOf("heavy", "boost"),
                "reactor" to listOf("over"),
                "aegis" to listOf("cap", "reach"),
            )
    }

    /** One player's orders for this turn. */
    fun orders(sim: Sim, pid: Int, level: String, mem: BotMemory): Orders {
        val hq = sim.s.ents.firstOrNull { it.o == pid && it.t == "hq" } ?: return Orders()
        val team = sim.s.players[pid].team
        val foe =
            sim.s.ents
                .filter { it.t == "hq" && sim.teamOf(it) != team }
                .minByOrNull { Hex.dist(it.x, it.y, hq.x, hq.y) } ?: return Orders()
        if (!sim.s.players[pid].alive) return Orders()
        // the insane level is the hard one with more income
        return BotTurn(sim, pid, if (level == "insane") "hard" else level, mem, rnd, hq, foe).plan()
    }
}
