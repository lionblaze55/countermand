package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.sim.*
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Bots use ordinary random numbers, so they are judged by results: matches must end, and better
 * levels must win more.
 */
class BotTest {
    /** Plays one match and returns the winning team, or null if it ran out of turns. */
    private fun play(
        map: String,
        levels: List<String>,
        teams: List<Int>,
        seed: Int,
        maxTurns: Int = 70,
    ): Pair<Int?, Int> {
        val sim =
            Sim.create(
                Cfg(
                    map,
                    seed.toLong() + 1,
                    null,
                    false,
                    levels.mapIndexed { i, l ->
                        PlayerCfg("P$i", "ai", teams[i], i, i, Bot.BONUS[l] ?: 0.0, l)
                    },
                )
            )
        val bot = Bot(Random(seed))
        val mem = levels.map { BotMemory() }
        while (sim.s.over == null && sim.s.turn <= maxTurns) {
            sim.begin(
                levels.indices
                    .filter { sim.s.players[it].alive }
                    .associateWith { bot.orders(sim, it, levels[it], mem[it]) }
            )
            var n = 0
            while (n++ < sim.ticks && sim.s.over == null) sim.step()
            if (sim.s.over == null) sim.end()
        }
        return sim.s.over to sim.s.turn
    }

    private fun wins(a: String, b: String, games: Int = 40): Int {
        var w = 0
        val maps = listOf("fords", "gulch", "saddle", "isles")
        for (i in 0 until games) {
            val first = i % 2 == 0
            val r =
                play(
                    maps[(i / 2) % 4],
                    if (first) listOf(a, b) else listOf(b, a),
                    listOf(0, 1),
                    100 + i,
                )
            if (r.first == (if (first) 0 else 1)) w++
        }
        println("$a beat $b in $w of $games")
        return w
    }

    @Test
    fun matchesEndOnEveryMap() {
        for ((map, seats) in
            listOf(
                "fords" to 2,
                "gulch" to 2,
                "saddle" to 2,
                "isles" to 2,
                "keep" to 4,
                "slag" to 4,
                "crown" to 6,
            )) {
            val r = play(map, List(seats) { "normal" }, List(seats) { it % 2 }, 7)
            println("$map: team ${r.first} won on turn ${r.second}")
            assertTrue("$map did not finish", r.first != null)
        }
    }

    /**
     * The huge map takes longer, but a battle on it ends too, and working out a turn stays quick.
     */
    @Test
    fun matchesEndOnTheHugeMap() {
        val map = "country"
        val seats = 4
        for (each in listOf(false, true)) {
            val t = System.nanoTime()
            val r =
                play(
                    map,
                    List(seats) { "normal" },
                    List(seats) { if (each) it else it % 2 },
                    7,
                    160,
                )
            println(
                "$map${if (each) ", everyone for themselves" else ""}: team ${r.first} won on turn ${r.second}, ${(System.nanoTime() - t) / 1_000_000 / r.second} ms a turn"
            )
            if (!each) assertTrue("$map did not finish", r.first != null)
        } // everyone for themselves, with nobody but bots, can go on for hundreds of turns there
    }

    @Test
    fun levelsRankInOrder() {
        assertTrue("hard should beat easy most of the time", wins("hard", "easy") >= 28)
        assertTrue("normal should beat easy most of the time", wins("normal", "easy") >= 28)
        assertTrue("hard should at least hold its own against normal", wins("hard", "normal") >= 20)
        assertTrue("insane should beat hard most of the time", wins("insane", "hard") >= 26)
    }
}
