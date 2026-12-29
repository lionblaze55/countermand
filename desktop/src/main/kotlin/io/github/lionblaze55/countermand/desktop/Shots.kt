// The shots of the trailer, in order. The music runs at 96 beats a minute, so a bar is 2.5 seconds:
// every shot is a whole number of bars, and the cuts fall on the beat.
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.sim.Ent

private const val BAR = 2.5f

/** When the finger presses Execute turn in the shot with the buttons; the music picks up there. */
internal const val PRESSED = 3 * BAR

internal val SHOTS: List<Shot> by lazy {
    listOf(
        Shot(
            "base",
            2 * BAR,
            "fords",
            Cam(9, 9, 32f, 0.25f),
            Cam(5, 11, 23f, 0.55f),
            "Both sides plan in secret",
            heat = 0f,
        ) {
            jungle()
        },
        plan(),
        Shot(
            "tanks",
            BAR,
            "gulch",
            Cam(10, 5, 16f, -0.4f),
            Cam(10, 5, 13f, -0.15f),
            "Then both plans play out at once",
            lead = 0.6f,
        ) {
            val a =
                listOf(7 to 4, 8 to 5, 8 to 7, 7 to 3).map { (x, y) -> put("tank", 0, x, y, "gun") }
            val b =
                listOf(12 to 4, 12 to 6, 13 to 7, 12 to 3).zip(listOf(0.24, 0.4, 0.5, 0.36)) {
                    (x, y),
                    hp ->
                    put("tank", 1, x, y, hp = hp)
                }
            for ((p, q) in a zip b) {
                attack(p, q)
                attack(q, p)
            }
        },
        Shot(
            "artillery",
            BAR,
            "saddle",
            Cam(11, 5, 19f, 0.25f),
            Cam(12, 5, 16f, 0.05f),
            lead = 0.35f,
        ) {
            val a = listOf(8 to 3, 9 to 5, 8 to 6).map { (x, y) -> put("spider", 0, x, y, "he") }
            val b =
                listOf(
                    put("laser", 1, 13, 4, hp = 0.3),
                    put("rocket", 1, 14, 5, hp = 0.35),
                    put("laser", 1, 13, 6, hp = 0.3),
                )
            for ((p, q) in a zip b) attack(p, q)
            put("tank", 0, 10, 5)
        },
        Shot("hover", BAR, "isles", Cam(10, 8, 17f, 0.2f), Cam(12, 7, 15f, -0.1f), lead = 0.7f) {
            val b =
                listOf(
                    put("tank", 1, 14, 6, hp = 0.7),
                    put("tank", 1, 14, 8, hp = 0.7),
                    put("spider", 1, 15, 7, hp = 0.7),
                )
            val a = listOf(9 to 6, 9 to 8, 8 to 7).map { (x, y) -> put("hover", 0, x, y, "nap") }
            for ((p, q) in a zip b) attack(p, q)
        },
        Shot("mech", BAR, "slag", Cam(11, 10, 18f, 0.6f), Cam(12, 10, 13f, 0.35f), lead = 0.7f) {
            val f = put("factory", 1, 12, 10, hp = 0.45)
            val g = put("laser", 1, 11, 8, hp = 0.6)
            put("tank", 1, 12, 9, hp = 0.5)
            attack(put("mech", 0, 10, 10, "fist"), f)
            attack(put("mech", 0, 9, 9, "fist"), g, special = true)
        },
        Shot(
            "strikers",
            BAR,
            "keep",
            Cam(11, 9, 19f, -0.5f),
            Cam(12, 9, 16f, -0.25f),
            lead = 0.7f,
        ) {
            val r = put("rocket", 1, 14, 8, hp = 0.3)
            val l = put("laser", 1, 14, 10, hp = 0.3)
            for ((x, y) in listOf(8 to 7, 8 to 8, 7 to 9)) attack(
                put("striker", 0, x, y, "twin"),
                r,
            )
            for ((x, y) in listOf(8 to 10, 7 to 11)) attack(put("striker", 0, x, y, "twin"), l)
        },
        Shot("silo", BAR, "crown", Cam(12, 14, 24f, 0.2f), Cam(15, 14, 21f, 0.3f), lead = 0.2f) {
            sim.s.nodes.minBy { kotlin.math.abs(it.x - 17) + kotlin.math.abs(it.y - 14) }.owner = 0
            val t =
                listOf(16 to 13, 17 to 13, 17 to 15, 18 to 14).map { (x, y) ->
                    put("tank", 1, x, y, hp = 0.7)
                }
            for (e in t) go(e, e.x, e.y)
            for ((i, p) in listOf(10 to 15, 10 to 13, 11 to 16).withIndex()) attack(
                put("silo", 0, p.first, p.second, "heavy"),
                t[i],
            )
            put("striker", 0, 15, 12)
        },
        Shot(
            "station",
            BAR,
            "gulch",
            Cam(10, 7, 17f, 0.8f),
            Cam(10, 6, 13f, 0.55f),
            "Shoot power stations to rubble",
            lead = 0.5f,
        ) {
            val n = sim.s.nodes.minBy { kotlin.math.abs(it.x - 10) + kotlin.math.abs(it.y - 6) }
            n.owner = 1
            n.body.hp = 70.0
            for ((x, y) in listOf(8 to 6, 9 to 8, 8 to 5)) attack(
                put("tank", 0, x, y, "gun"),
                n.body,
            )
            attack(put("plasma", 0, 5, 6), n.body)
        },
        Shot(
            "orbital",
            2 * BAR,
            "fords",
            Cam(11, 7, 24f, -0.2f),
            Cam(11, 6, 17f, 0.1f),
            "Call an orbital strike",
            lead = 1.1f,
        ) {
            sim.s.players[0].energy = 2000
            val n = sim.s.nodes.minBy { kotlin.math.abs(it.x - 11) + kotlin.math.abs(it.y - 6) }
            n.owner = 1
            put("laser", 1, 12, 5, hp = 0.5)
            put("rocket", 1, 11, 7, hp = 0.5)
            for ((x, y) in listOf(10 to 5, 11 to 4, 10 to 7, 12 to 6)) put("tank", 1, x, y).also {
                go(it, x, y)
            }
            put("spider", 1, 12, 7).also { go(it, 12, 7) }
            // it has to live until the strike lands
            strike(put("drone", 0, 6, 7, hp = 30.0), 11, 6)
        },
        Shot(
            "hq",
            2 * BAR,
            "saddle",
            Cam(15, 13, 22f, 0.4f),
            Cam(16, 14, 16f, 0.1f),
            "Destroy their headquarters",
            lead = 0.6f,
            speed = 0.7f,
        ) {
            val q = hq(1)
            q.hp = 230.0
            put("laser", 1, 15, 13, hp = 0.5)
            put("factory", 1, 17, 14, hp = 0.5)
            for ((x, y) in listOf(13 to 13, 13 to 14, 14 to 12)) attack(
                put("tank", 0, x, y, "gun"),
                q,
            )
            attack(put("spider", 0, 12, 12, "he"), q)
            for ((x, y) in listOf(12 to 14, 13 to 11)) attack(put("striker", 0, x, y, "twin"), q)
        },
        Shot(
            "end",
            2 * BAR,
            "fords",
            Cam(6, 11, 30f, 0.5f),
            Cam(8, 10, 34f, 0.65f),
            heat = 0f,
            card = true,
        ) {
            jungle()
        },
    )
}

/** A blue base with everything a few turns bring. */
private fun Stage.jungle(): List<Ent> {
    sim.s.nodes.filter { it.x < 9 }.forEach { it.owner = 0 }
    sim.s.nodes.filter { it.x >= 9 }.forEach { it.owner = 1 }
    put("factory", 0, 3, 10)
    put("laser", 0, 4, 12)
    put("aegis", 0, 2, 12)
    put("rocket", 0, 8, 12)
    put("laser", 0, 6, 12)
    put("tank", 0, 6, 10)
    put("tank", 0, 7, 11)
    put("mech", 0, 5, 10)
    return emptyList()
}

/** The plan is made with a finger on the game's own buttons, and the turn starts. */
private fun plan(): Shot {
    lateinit var tank: Ent
    lateinit var foe: Ent
    lateinit var gun: Ent
    lateinit var post: Ent
    return Shot(
        "plan",
        4 * BAR,
        "gulch",
        Cam(10, 5, 25f, 0f),
        Cam(10, 5, 25f, 0f),
        hand = {
            unit(0.7f, tank)
            button(1.7f, "All 3")
            unit(2.8f, foe)
            unit(4.1f, gun)
            unit(5.3f, post)
            button(PRESSED, "Execute turn")
        },
    ) {
        sim.s.players[0].energy = 420
        sim.s.turn = 7
        for (n in sim.s.nodes) n.owner = if (n.x < 8) 0 else 1
        tank = put("tank", 0, 7, 4, "gun")
        put("tank", 0, 7, 3, "gun")
        put("tank", 0, 8, 6, "gun")
        gun = put("spider", 0, 6, 5, "he")
        foe = put("tank", 1, 10, 4, hp = 0.6)
        put("tank", 1, 13, 5)
        post = put("laser", 1, 10, 7, hp = 0.4)
    }
}
