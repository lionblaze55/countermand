package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.sim.Ent
import io.github.lionblaze55.countermand.core.sim.Hex
import io.github.lionblaze55.countermand.core.sim.Orders
import io.github.lionblaze55.countermand.core.sim.Rules
import io.github.lionblaze55.countermand.core.sim.UnitOrder

/**
 * The three lessons. Each is a short battle against a side that does only what the lesson has it
 * do, and is learned by playing it: every step is something to do, one tap at a time. The first is
 * the campaign's first mission as well.
 */
object Lessons {
    private fun seats() = listOf(Seat("You", "you", 0), Seat("Target", "idle", 1))

    private fun hq(s: Seen) = s.mine("hq").first()

    private fun target(s: Seen) = s.theirs("hq").first()

    /** The tile beside a power station that is nearest to the player's headquarters. */
    private fun beside(s: Seen): IntArray {
        val n = s.sim.s.nodes.first()
        val h = hq(s)
        return Hex.around(n.x, n.y)
            .filter { s.sim.inside(it[0], it[1]) && s.sim.walk(s.sim.key(it[0], it[1]), false) }
            .minBy { Hex.dist(it[0], it[1], h.x, h.y) }
    }

    private fun Seen.station(x: Int, y: Int) = sim.s.nodes.any { Hex.dist(it.x, it.y, x, y) <= 1 }

    val FIRST =
        Mission(
            "drill",
            "First orders",
            "The basics, one tap at a time: the view, building, giving orders, and taking a power station. Then destroy a base that does not fight back much.",
            "c_drill",
            seats(),
            Rules(start = 600),
            steps =
                listOf(
                    Step("Look around", { it.moved }, skip = true) {
                        Cue(
                            "Drag the ground with one finger to move the view.",
                            Spot.Hand("drag"),
                            "Drag the ground to move the view.",
                        )
                    },
                    Step("Zoom", { it.zoomed }, skip = true) {
                        Cue(
                            "Move two fingers apart or together to zoom.",
                            Spot.Hand("zoom"),
                            "Turn the mouse wheel to zoom.",
                        )
                    },
                    Step("Turn", { it.turned }, skip = true) {
                        Cue(
                            "Twist two fingers to see the board from another side.",
                            Spot.Hand("turn"),
                            "Drag with the right button to see the board from another side.",
                        )
                    },
                    Step("Back to the start", { it.home }) {
                        Cue(
                            "Lost your way? The compass puts the view back. Tap it.",
                            Spot.Button("view"),
                        )
                    },
                    Step(
                        "Headquarters",
                        { it.chosen(hq(it)) || it.planned("factory") || it.mine("factory").any() },
                    ) {
                        Cue(
                            "This is your Headquarters. Lose it and you lose. Tap it.",
                            Spot.Unit(hq(it).id),
                        )
                    },
                    Step("Build a factory", { it.planned("factory") || it.mine("factory").any() }) {
                        it.put(
                            "factory",
                            hq(it).x + 1,
                            hq(it).y,
                            "The pads around it are for your buildings. Start with a factory: tap Build.",
                        )
                    },
                    Step(
                        "Run the turn",
                        { it.mine("factory").any() },
                        "Both sides carry out their orders at the same time, for five seconds.",
                    ) {
                        it.go("Nothing happens until you say so. Tap Execute turn.")
                    },
                    Step("Order a tank", { it.planned("tank") || it.mine("tank").any() }) {
                        it.make("tank", "Your factory builds one vehicle a turn. Tap it.")
                    },
                    Step("Run the turn", { it.mine("tank").any() }) {
                        it.go(
                            "The tank is ordered and stands where it will appear. Execute the turn."
                        )
                    },
                    Step(
                        "Move out",
                        { s -> s.stations() > 0 || s.mine("tank").any { s.station(it.x, it.y) } },
                        "It walks as far as it can, and goes on next turn.",
                    ) { s ->
                        val at = beside(s)
                        val e = s.mine("tank").firstOrNull()
                        if (e == null) s.replace("tank")
                        else
                            s.send(
                                e,
                                at[0],
                                at[1],
                                "That is a power station. Tap the marked tile beside it to send the tank there.",
                                "The full part of its line is how far it gets this turn. Execute the turn.",
                            ) { x, y ->
                                s.station(x, y)
                            }
                    },
                    Step(
                        "Take the station",
                        { it.stations() > 0 },
                        "A vehicle beside a station takes it in two seconds.",
                    ) { s ->
                        val at = beside(s)
                        val e = s.mine("tank").firstOrNull()
                        if (e == null) s.replace("tank")
                        else
                            s.send(
                                e,
                                at[0],
                                at[1],
                                "Send the tank back beside the station.",
                                "Beside a station for two seconds, and it is yours. Execute the turn.",
                            ) { x, y ->
                                s.station(x, y)
                            }
                    },
                    Step("Hold it", { it.mine("laser").any() }) { s ->
                        s.sim.s.nodes.first().let {
                            s.put(
                                "laser",
                                it.x + 1,
                                it.y,
                                "It pays you 100 energy every turn, and its pads are yours. Guard it with a Laser Cannon: tap Build.",
                            )
                        }
                    },
                    Step("A second tank", { it.mine("tank").size >= 2 }) {
                        it.make(
                            "tank",
                            "Two tanks are more than twice as good as one. Tap your factory.",
                        )
                    },
                    Step(
                        "Attack",
                        { it.theirs("tank").isEmpty() },
                        "Units shoot by themselves at whatever comes in range.",
                    ) {
                        it.attack(
                            target(it),
                            "Tap their Headquarters. Your tanks deal with whatever is in the way.",
                            "Orders stay until you change them, so just execute turns.",
                        )
                    },
                    Step(
                        "Finish it",
                        { it.sim.s.over != null },
                        "A side without a Headquarters is out.",
                    ) {
                        it.attack(
                            target(it),
                            "Their guard is gone. Tap their Headquarters.",
                            "Their guard is gone. Execute turns until the Headquarters falls.",
                        )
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
        )

    private fun Seen.worn() = mine("tank").minByOrNull { it.y }

    val SECOND =
        Mission(
            "range",
            "Fire and movement",
            "You have an army and a guarded base to take with it. Repairs, upgrades, scouting, artillery, and moving several units at once.",
            "c_range",
            seats(),
            Rules(start = 300),
            steps =
                listOf(
                    Step(
                        "Repairs",
                        { s -> s.worn().let { it == null || it.hp >= 100 } },
                        "It repairs whatever is beside it.",
                    ) { s ->
                        val e = s.worn()!!
                        val at =
                            Hex.around(e.x, e.y)
                                .filter {
                                    s.sim.inside(it[0], it[1]) && s.sim.free("droid", it[0], it[1])
                                }
                                .minByOrNull { Hex.dist(it[0], it[1], 3, 7) }
                                ?: intArrayOf(e.x, e.y)
                        val d = s.mine("droid").firstOrNull()
                        if (d == null) s.replace("droid")
                        else
                            s.send(
                                d,
                                at[0],
                                at[1],
                                "One of your tanks is badly hit. Tap the marked tile to send the droid beside it.",
                                "It repairs while the turn runs. Execute turns until the tank is whole.",
                            ) { x, y ->
                                Hex.dist(x, y, e.x, e.y) <= 1
                            }
                    },
                    Step(
                        "An upgrade",
                        { s -> s.mine("tank").any { it.up.isNotEmpty() || s.upgrading(it) } },
                    ) { s ->
                        s.mine("tank").firstOrNull()?.let {
                            s.upgrade(
                                it,
                                "gun",
                                "Its card shows what it can do. Tap Upgrade to make it better.",
                            )
                        } ?: s.replace("tank")
                    },
                    Step(
                        "Scout ahead",
                        { s -> s.theirs("laser").let { l -> l.isEmpty() || s.sim.sees(0, l[0]) } },
                        "You only see what your units can see.",
                    ) { s ->
                        val d = s.mine("drone").firstOrNull()
                        if (d == null) s.replace("drone")
                        else
                            s.send(
                                d,
                                12,
                                3,
                                "What is behind those cliffs? Drones see far and fly over anything. Tap the marked tile.",
                                "Execute the turn and see what it finds.",
                            ) { x, y ->
                                Hex.dist(x, y, 17, 5) in 5..6
                            }
                    },
                    Step(
                        "Artillery",
                        { it.theirs("laser").isEmpty() },
                        "Shells fly over the cliffs. Direct shots do not.",
                    ) { s ->
                        val a = s.mine("spider").firstOrNull()
                        val l = s.theirs("laser").first()
                        if (a == null) s.replace("spider")
                        else
                            s.attack(
                                a,
                                l,
                                "A Laser Cannon reaches four tiles and artillery six. Tap the cannon to shell it.",
                                "It walks into range by itself and stands still to fire. Execute turns until the cannon is gone.",
                            )
                    },
                    Step(
                        "The long way round",
                        { s ->
                            s.mine("tank").let { t ->
                                t.isEmpty() || t.any { s.way(it) >= 2 && !s.adding }
                            }
                        },
                    ) { s ->
                        s.stops(
                            s.mine("tank").minBy { it.y },
                            listOf(11 to 2, 15 to 2),
                            "Execute the turn.",
                        )
                    },
                    Step("Two at once", { it.mine("tank").size < 2 || it.picked >= 2 }) { s ->
                        val t = s.mine("tank").maxBy { it.y }
                        Cue(
                            "Tap a tank twice, quickly: that picks every one of them.",
                            Spot.Unit(t.id),
                        )
                    },
                    Step(
                        "Everyone in",
                        { it.sim.s.over != null },
                        "Damaged units can be pulled back to the droid at any time.",
                    ) {
                        it.attack(
                            target(it),
                            "Tap their Headquarters.",
                            "Everyone has orders. Execute turns until it falls.",
                        )
                    },
                ),
            setup = { sim ->
                sim.s.ents.first { it.o == 0 && it.t == "tank" && it.y == 3 }.hp = 70.0
                sim.s.ents.first { it.o == 1 && it.t == "hq" }.hp = 160.0
                for (e in sim.s.ents) if (e.o == 1 && e.t == "tank") e.hp = 45.0
                sim.s.ents.first { it.o == 1 && it.t == "laser" }.hp = 130.0
            },
        )

    private const val RAID = "Hold the line"

    val THIRD =
        Mission(
            "hold",
            "Holding ground",
            "They are coming to you. Guns and shields, room to build, a power station to put back together, and a strike from orbit to end it.",
            "c_hold",
            seats(),
            Rules(start = 900),
            steps =
                listOf(
                    Step("A gun", { it.planned("laser") || it.mine("laser").any() }) {
                        it.put(
                            "laser",
                            hq(it).x + 2,
                            hq(it).y,
                            "Two tanks are on their way here. Put a gun in front of your Headquarters: tap Build.",
                        )
                    },
                    Step("A shield", { it.mine("aegis").any() }) {
                        it.put(
                            "aegis",
                            hq(it).x + 1,
                            hq(it).y - 1,
                            "A Shield Generator covers every building within two tiles. Tap Build.",
                        )
                    },
                    Step("More room", { it.pads > 0 || it.sim.s.pads.isNotEmpty() }) {
                        it.put(
                            PAD,
                            hq(it).x - 2,
                            hq(it).y,
                            "Pads run out. You can lay new ones beside your own: tap Build.",
                        )
                    },
                    Step(
                        RAID,
                        { it.theirs("tank").isEmpty() },
                        "The gun reaches further than they do, and the shield takes the first hits.",
                    ) {
                        it.go("Here they come. Execute turns until the raid is beaten.")
                    },
                    Step("Your own power", { it.mine("reactor").any() }) {
                        it.put(
                            "reactor",
                            hq(it).x - 2,
                            hq(it).y,
                            "A Mini Reactor makes 25 energy every turn for the rest of the battle. Tap Build.",
                        )
                    },
                    Step(
                        "Rebuild",
                        { it.stations() > 0 },
                        "Any vehicle beside it rebuilds it. A Repair Droid is twice as fast.",
                    ) { s ->
                        val at = beside(s)
                        val d = s.mine("droid").firstOrNull()
                        if (d == null) s.replace("droid")
                        else
                            s.send(
                                d,
                                at[0],
                                at[1],
                                "Your power station is in ruins and pays nothing. Tap the marked tile to send the droid there.",
                                "It takes a few turns. Execute until the station stands again.",
                            ) { x, y ->
                                s.station(x, y)
                            }
                    },
                    Step(
                        "A drone",
                        { s ->
                            s.mine("drone").any {
                                Hex.dist(it.x, it.y, target(s).x, target(s).y) <= 5
                            }
                        },
                    ) { s ->
                        val d = s.mine("drone").firstOrNull()
                        if (d == null) s.replace("drone")
                        else
                            s.send(
                                d,
                                target(s).x - 4,
                                target(s).y,
                                "Time to hit back. A drone calls strikes from orbit, from five tiles away. Tap the marked tile.",
                                "Execute turns until the drone is there.",
                            ) { x, y ->
                                Hex.dist(x, y, target(s).x, target(s).y) <= 5
                            }
                    },
                    Step(
                        "Orbital strike",
                        { it.sim.s.over != null },
                        "It lands late in the turn, if the drone is still there by then.",
                    ) { s ->
                        val d = s.mine("drone").firstOrNull()
                        if (d == null) s.replace("drone")
                        else
                            s.strike(
                                d,
                                target(s),
                                "Tap Special to aim the strike.",
                                "Execute the turn, and keep your eyes on their Headquarters.",
                            )
                    },
                ),
            foe = { sim, step ->
                // the raid sets off when everything is ready for it, and waits out of sight until
                // then
                val gun = sim.s.ents.firstOrNull { it.o == 0 && it.t == "laser" }
                if (step.title != RAID || gun == null) Orders()
                else
                    Orders(
                        units =
                            sim.s.ents
                                .filter { it.o == 1 && it.t == "tank" }
                                .associate { it.id to UnitOrder(t = gun.id) }
                    )
            },
            setup = { sim ->
                val n = sim.s.nodes.first()
                n.owner = 0
                n.wreck = true
                n.body.o = 0
                n.body.hp /= 2 // (half rebuilt already, so that it does not take long)
                sim.s.ents.first { it.o == 1 && it.t == "hq" }.hp = 120.0
                for (e in sim.s.ents) if (e.o == 1 && e.t == "tank") e.hp = 70.0
            },
        )

    val ALL = listOf(FIRST, SECOND, THIRD)
}
