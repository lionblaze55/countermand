package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.game.Battles
import io.github.lionblaze55.countermand.core.net.Net
import io.github.lionblaze55.countermand.core.net.Wire
import io.github.lionblaze55.countermand.core.sim.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A vehicle can be given its first orders together with the order to build it. */
class NewVehicleTest {
    private class Board {
        val cfg = Cfg("fords", 5L, null, false, List(2) { PlayerCfg("P$it", "human", it, it, it) })
        val sim = Sim.create(cfg)
        val pads = sim.map.zone.entries.filter { it.value == ("hq" to 0) }.map { it.key }
        val factory = sim.spawn("factory", 0, pads[0] % sim.w, pads[0] / sim.w)
        val hq = sim.s.ents.first { it.o == 0 && it.t == "hq" }
        val enemy = sim.s.ents.first { it.o == 1 && it.t == "hq" }

        init {
            sim.s.players[0].energy = 2000
            sim.occupancy()
            sim.refresh()
        }

        /**
         * Plays one turn in which the factory builds a vehicle, with the orders sent over the wire
         * and back, and returns the vehicle.
         */
        fun turn(kind: String, first: UnitOrder?, path: List<IntArray>? = null): Ent {
            val o =
                mapOf(
                    0 to
                        Orders(
                            units =
                                mapOf(factory.id to UnitOrder(p = path, make = kind, first = first))
                        ),
                    1 to Orders(),
                )
            val next = sim.s.nextId
            sim.begin(Wire.bundle(Json.parseToJsonElement(Wire.bundle(o).toString()) as JsonObject))
            val e = sim.byId.getValue(next)
            assertEquals(kind, e.t)
            repeat(sim.ticks) { sim.step() }
            sim.end()
            return e
        }

        fun open(d: IntRange) =
            (0 until sim.w * sim.h)
                .map { intArrayOf(it % sim.w, it / sim.w) }
                .filter {
                    sim.walk(sim.key(it[0], it[1]), false) &&
                        Hex.dist(it[0], it[1], factory.x, factory.y) in d &&
                        sim.s.ents.none { e -> e.x == it[0] && e.y == it[1] }
                }
    }

    @Test
    fun itSetsOffInTheTurnItAppears() {
        val b = Board()
        val to = b.open(4..4).first()
        val e = b.turn("tank", UnitOrder(p = listOf(to)))
        assertTrue(
            "it is at ${e.x},${e.y} and was sent to ${to.toList()}",
            Hex.dist(e.x, e.y, to[0], to[1]) <= 1,
        )
    }

    @Test
    fun itsOwnOrdersComeBeforeTheFactorysAndTheFactorysAreForTheNext() {
        val b = Board()
        val a = b.open(4..4).first()
        val z = b.open(4..4).last()
        assertTrue(Hex.dist(a[0], a[1], z[0], z[1]) > 4)
        val one = b.turn("hover", UnitOrder(p = listOf(a)), listOf(z))
        assertTrue(Hex.dist(one.x, one.y, a[0], a[1]) <= 1)
        val two = b.turn("hover", null)
        assertTrue(Hex.dist(two.x, two.y, z[0], z[1]) <= 1)
    }

    @Test
    fun itCanAttackAndFollowAndBeToldToStay() {
        val b = Board()
        val z = b.open(4..4).last()
        val hunter = b.turn("tank", UnitOrder(t = b.enemy.id))
        assertEquals(b.enemy.id, hunter.tgt)
        assertTrue(
            "it did not set off",
            Hex.dist(hunter.x, hunter.y, b.factory.x, b.factory.y) >= 3,
        )
        val friend = b.turn("hover", UnitOrder(t = hunter.id))
        assertEquals(hunter.id, friend.tgt)
        val stays = b.turn("tank", UnitOrder(p = emptyList()), listOf(z))
        assertTrue(
            "it was told to stay and went to ${stays.x},${stays.y}",
            Hex.dist(stays.x, stays.y, b.factory.x, b.factory.y) <= 2 && stays.path.isEmpty(),
        )
    }

    @Test
    fun itDoesNotAppearOnTopOfAnything() {
        val b = Board()
        repeat(3) { b.turn("tank", UnitOrder(p = emptyList())) }
        repeat(3) { b.turn("hover", UnitOrder(p = emptyList())) }
        b.turn("tank", UnitOrder(p = emptyList()))
        val at = b.sim.s.ents.map { it.x to it.y }
        assertEquals("$at", at.size, at.distinct().size)
    }

    @Test
    fun nonsenseIsHarmless() {
        val b = Board()
        val e =
            b.turn(
                "tank",
                UnitOrder(
                    p = listOf(intArrayOf(-5, 900)),
                    special = true,
                    strike = intArrayOf(1, 1),
                    make = "tank",
                ),
            )
        assertTrue(e.path.isEmpty())
        assertEquals(0, b.sim.s.strikes.size)
        b.turn("tank", UnitOrder(t = 9999))
        assertEquals(2, b.sim.s.ents.count { it.t == "tank" })
    }

    @Test
    fun battlesSavedBeforeThisCanStillBeContinued() {
        val dir = kotlin.io.path.createTempDirectory("battles").toFile()
        val battles = Battles(dir)
        for (v in listOf(1, 2, Net.RULES)) battles.start(
            "b$v",
            JsonObject(
                mapOf(
                    "v" to JsonPrimitive("$v"),
                    "kind" to JsonPrimitive("bots"),
                    "me" to JsonPrimitive("0"),
                    "cfg" to Wire.cfg(Board().cfg),
                )
            ),
        )
        assertEquals(
            mapOf("b1" to true, "b2" to false, "b${Net.RULES}" to false),
            Battles(dir).list().associate { it.id to it.old },
        )
    }
}
