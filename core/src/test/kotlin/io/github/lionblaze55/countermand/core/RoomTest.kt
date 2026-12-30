package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.data.Side
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.game.SceneEdit
import io.github.lionblaze55.countermand.core.net.*
import io.github.lionblaze55.countermand.core.sim.Cfg
import io.github.lionblaze55.countermand.core.sim.Rules
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Setting up a battle: who has which base, on which team, in which colour. */
class RoomTest {
    @Test
    fun theAddressShownIsTheOneOthersCanReach() {
        val all = listOf("docker0", "rmnet_data0", "tun0", "usb0", "wlan0", "br-1f2e", "enp3s0")
        assertEquals(setOf("wlan0", "enp3s0"), all.filter { Net.rank(it) == 0 }.toSet())
        assertEquals(listOf("usb0"), all.filter { Net.rank(it) == 1 })
    }

    private fun here(map: String = "keep") =
        Session(HereRoom(), "me", "Ann").also { it.setMap(map) }

    private fun Session.names() = slots.map { it.name }

    private fun Session.sane() {
        assertEquals(
            "two bases have the same colour",
            slots.size,
            slots.map { it.color }.distinct().size,
        )
        assertEquals(1, slots.count { it.id == "me" })
        val ids = slots.filter { it.id != "" }.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test
    fun aPlayerTakesAnyBase() {
        val s = here()
        assertEquals(listOf("Ann", "Bot 1", "Bot 2", "Bot 3"), s.names())
        val was = s.slots[0].color
        s.move(0, 2)
        assertEquals(listOf("Bot 1", "Bot 2", "Ann", "Bot 3"), s.names())
        assertEquals("the colour goes with the player", was, s.slots[2].color)
        assertEquals("teams belong to the bases", listOf(0, 1, 2, 3), s.slots.map { it.team })
        s.seat(0, "human")
        assertEquals("Player 2", s.slots[0].name)
        s.move(0, 1)
        s.seat(0, "human")
        assertEquals(listOf("Player 2", "Player 3", "Ann", "Bot 1"), s.names())
        s.sane()
        var got: Pair<Cfg, Int>? = null
        s.onStart = { c, me -> got = c to me }
        s.seat(0, "closed")
        s.start()
        assertEquals("the player's number counts only bases in play", 1, got!!.second)
        assertEquals(2, got!!.first.players[1].seat)
        assertEquals("Ann", got!!.first.players[1].name)
    }

    @Test
    fun everyBotHasItsOwnLevelAndTeam() {
        val s = here()
        s.seat(1, "ai", "insane")
        s.seat(3, "ai", "easy")
        s.team(3, 0)
        assertEquals(listOf("insane", "normal", "easy"), s.slots.drop(1).map { it.level })
        assertEquals(listOf(0, 1, 2, 0), s.slots.map { it.team })
        s.team(3, 9)
        assertEquals("there is no such team", 0, s.slots[3].team)
        s.remove(1)
        s.remove(0)
        assertEquals(
            "nobody removes themselves",
            listOf("human", "closed", "ai", "ai"),
            s.slots.map { it.kind },
        )
        assertEquals("the others keep what was set", "easy", s.slots[3].level)
        s.sane()
    }

    @Test
    fun anotherMapKeepsPeopleInPlace() {
        val s = here("crown")
        s.move(0, 4)
        s.setMap("keep")
        assertEquals(
            "the base is gone, so another one is taken",
            1,
            s.slots.count { it.id == "me" },
        )
        assertEquals(4, s.slots.size)
        s.sane()
        s.setMap("crown")
        s.move(s.slots.indexOfFirst { it.id == "me" }, 5)
        s.setMap("fords")
        assertEquals(1, s.slots.count { it.id == "me" })
        assertTrue(s.canStart() == "")
        s.sane()
        s.setMap("country")
        s.sane()
    }

    @Test
    fun teamsGoByWhereTheBasesAre() {
        fun pairs(map: String, how: String): Set<Set<Int>> =
            here(map).let { s ->
                s.teams(how)
                assertEquals(how, s.teamSet)
                s.slots.indices.groupBy { s.slots[it].team }.values.map { it.toSet() }.toSet()
            }
        // the same choice means the same on every map with four corners, whatever order its bases
        // are in
        for (id in listOf("keep", "slag", "country")) {
            val at = Data.map(id).starts
            for (t in pairs(id, "near")) {
                val (a, b) = t.toList()
                assertTrue(
                    "$id: neighbours $a and $b",
                    at[a][0] == at[b][0] || at[a][1] == at[b][1],
                )
            }
            for (t in pairs(id, "far")) {
                val (a, b) = t.toList()
                assertTrue("$id: corners $a and $b", at[a][0] != at[b][0] && at[a][1] != at[b][1])
            }
        }
        assertEquals(setOf(setOf(0, 2, 4), setOf(1, 3, 5)), pairs("crown", "far"))
        for (t in pairs("crown", "near")) assertTrue(
            "$t are not side by side",
            t.toList().let { l -> l.count { (it + 1) % 6 in l } == 2 },
        )
        // with a base left out, the rest are split
        val s = here()
        s.seat(1, "closed")
        s.teams("near")
        assertEquals(
            listOf(1, 2),
            s.slots.filter { it.taken }.groupBy { it.team }.values.map { it.size }.sorted(),
        )
        s.team(0, (s.slots[0].team + 1) % 4)
        assertTrue(s.teamSet != "near")
        s.teams("each")
        assertEquals("each", s.teamSet)
    }

    /**
     * A colour is the player's: it goes where they go, and any colour can be had. With two teams
     * the bots of each take theirs from one set, so that the teams can be told apart.
     */
    @Test
    fun coloursBelongToPlayersAndBotsShowTheTeams() {
        val s = here("crown")
        s.teams("near")
        val (cool, warm) = Data.TEAM_COLORS
        val me = { s.slots.first { it.id == "me" } }
        fun check() {
            s.sane()
            val mine = if (me().color in cool) cool else warm
            for (x in s.slots) if (x.kind == "ai")
                assertTrue(
                    "the bot at base ${s.slots.indexOf(x)} of team ${x.team} is ${x.color}, the player of team ${me().team} is ${me().color}",
                    (x.color in mine) == (x.team == me().team),
                )
        }
        check()
        val seen = HashSet<Int>()
        repeat(6) {
            s.color(s.slots.indexOf(me()))
            seen.add(me().color)
            check()
        }
        assertEquals("every colour can be had", 6, seen.size)
        val mine = me().color
        s.move(s.slots.indexOf(me()), s.slots.indexOfFirst { it.team != me().team })
        assertEquals("the colour goes with the player", mine, me().color)
        check()
        s.setMap("keep")
        assertEquals("and to another map", mine, me().color)
        s.teams("each")
        assertEquals(mine, me().color)
        s.sane()
        // four against two: one set does not go round, so there are none
        s.setMap("crown")
        while (s.slots.count { it.team == 0 } < 4) s.team(s.slots.indexOfFirst { it.team != 0 }, 0)
        s.sane()
        assertEquals(mine, me().color)
    }

    /**
     * A map made for two against two with a side left to a bot sets the room up that way, and the
     * host can still change it.
     */
    @Test
    fun aScenarioSetsUpTheRoom() {
        val e = SceneEdit(Data.map("keep"), "Two on two")
        fun teams() = e.scene.sides.map { it.team }
        assertEquals(listOf(0, 1, 2, 3), teams())
        e.change { it.side(2) { s -> s.copy(team = 0) }.side(3) { s -> s.copy(team = 1) } }
        assertEquals(listOf(0, 1, 0, 1), teams())
        fun bot(i: Int) = e.change { sc -> sc.side(i) { it.copy(bot = true) } }
        bot(3)
        assertTrue(e.problems().isEmpty())
        assertTrue(e.undo())
        assertEquals(false, e.scene.sides[3].bot)
        bot(3)
        bot(0)
        val m = MapText.read("u_two", e.text())!!
        assertEquals(listOf(Side(0, true), Side(1, false), Side(0, false), Side(1, true)), m.sides)
        assertEquals(MapText.text(m), MapText.text(SceneEdit(m).map("u_y")))
        Data.register(m)
        // on this device: the player is at the first side for a player, with the teams of the map
        val s = here("u_two")
        assertEquals("map", s.teamSet)
        assertEquals(listOf(0, 1, 0, 1), s.slots.map { it.team })
        assertEquals(1, s.slots.indexOfFirst { it.id == "me" })
        assertTrue(s.canStart() == "")
        s.sane()
        s.teams("each")
        assertEquals("each", s.teamSet)
        s.teams("map")
        assertEquals(listOf(0, 1, 0, 1), s.slots.map { it.team })
        s.move(1, 0)
        assertEquals("the host may sit anywhere", 0, s.slots.indexOfFirst { it.id == "me" })
        s.setMap("slag")
        assertEquals(
            "the teams of a scenario stay with it",
            listOf(0, 1, 2, 3),
            s.slots.map { it.team },
        )
        assertEquals("each", s.teamSet)
        // all on one team, or nobody to play: the editor says so
        val one = SceneEdit(MapEdit.blank("One", "ice", 21, 15).map())
        one.change { sc -> sc.copy(sides = listOf(Side(0, true), Side(1, true))) }
        assertEquals(listOf("At least one side has to be for a player"), one.problems())
        one.change { sc -> sc.copy(sides = listOf(Side(1, true), Side(1, false))) }
        assertEquals(listOf("Every side is on the same team"), one.problems())
        one.change { it.side(1) { s -> s.copy(team = 0) } }
        assertTrue(one.problems().isEmpty())
        assertEquals(listOf(Side(0, true), Side(1, false)), one.map().sides)
        Data.forget("u_two")
    }

    /** A scenario brings its own rules along, and they go again with it. */
    @Test
    fun aScenarioBringsItsRules() {
        val s = here("fords")
        val mine = Rules(start = 750, siege = false)
        s.setRules(mine)
        s.setMap("s_causeway")
        assertEquals(Data.map("s_causeway").plot!!.rules, s.rules)
        s.setRules(s.rules.copy(start = 2000))
        s.setMap("s_holdout")
        assertEquals(Data.map("s_holdout").plot!!.rules, s.rules)
        s.setMap("gulch")
        assertEquals(mine, s.rules)
    }

    /**
     * Whatever is pressed in whatever order, one player is one player and every colour is there
     * once.
     */
    @Test
    fun anyOrderOfChangesLeavesARoomThatWorks() {
        for (seed in 1..60) {
            val r = Random(seed)
            val s = here()
            repeat(80) {
                val n = s.slots.size
                when (r.nextInt(7)) {
                    0 -> s.setMap((Data.BATTLE_MAPS.keys + Data.SCENARIOS.keys).random(r))
                    1 -> s.move(r.nextInt(n), r.nextInt(n))
                    2 -> s.seat(r.nextInt(n), listOf("ai", "human", "closed").random(r))
                    3 -> s.team(r.nextInt(n), r.nextInt(-1, n + 1))
                    5 -> s.remove(r.nextInt(n))
                    4 -> s.teams(listOf("each", "near", "far", "map").random(r))
                    else -> s.color(r.nextInt(n))
                }
                s.sane()
            }
        }
    }

    @Test
    fun listsAreGroupedAndGoFromCheapToDear() {
        assertEquals(Data.VEHICLES.sorted(), Data.VEHICLE_GROUPS.flatMap { it.second }.sorted())
        assertEquals(Data.STRUCTURES.sorted(), Data.STRUCTURE_GROUPS.flatMap { it.second }.sorted())
        for ((g, l) in Data.VEHICLE_GROUPS + Data.STRUCTURE_GROUPS) assertEquals(
            g,
            l.map { Data.T.getValue(it).cost }.sorted(),
            l.map { Data.T.getValue(it).cost },
        )
        for ((kind, l) in Data.UP) {
            val o = Data.upgrades(kind)
            assertEquals(kind, l.map { it.id }.sorted(), o.map { it.id }.sorted())
            if (l.any { it.id == "shield" }) assertEquals("shield", o[0].id)
            for (u in o) if (u.req != null)
                assertTrue(
                    "$kind ${u.id} comes before what it needs",
                    o.indexOfFirst { it.id == u.req } < o.indexOf(u),
                )
            assertEquals(
                kind,
                o.filter { it.req == null && it.id != "shield" }
                    .map { it.cost }
                    .let { it.sorted() },
                o.filter { it.req == null && it.id != "shield" }.map { it.cost },
            )
        }
        assertEquals(listOf("shield", "veil", "veil2"), Data.upgrades("hq").map { it.id })
    }
}
