package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.net.*
import io.github.lionblaze55.countermand.core.sim.*
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetTest {
    /** One player's device: a session, and the battle as that device works it out. */
    private class Device(val s: Session, seed: Int) {
        var sim: Sim? = null
        val bot = Bot(Random(seed))
        var mem = listOf<BotMemory>()
        val hashes = ArrayList<Long>()
        var turns = 0
        /** The battle's checksum at the start of each turn, as this device saw it. */
        val byTurn = HashMap<Int, Long>()
        val log = ArrayList<kotlinx.serialization.json.JsonObject>()

        init {
            s.onResume = { cfg, _, played ->
                val g = Sim.create(cfg)
                sim = g
                mem = cfg.players.map { BotMemory() }
                log.clear()
                log.addAll(played)
                for (b in played.map(Wire::bundle)) {
                    g.begin(b)
                    var n = 0
                    while (n++ < g.ticks && g.s.over == null) g.step()
                    if (g.s.over == null) g.end()
                }
                byTurn[g.s.turn] = g.hash()
            }
            s.onStart = { cfg, _ ->
                sim = Sim.create(cfg)
                mem = cfg.players.map { BotMemory() }
            }
            s.onTurn = { b ->
                log.add(Wire.bundle(b))
                val g = sim!!
                g.begin(b)
                var n = 0
                while (n++ < g.ticks && g.s.over == null) g.step()
                if (g.s.over == null) g.end()
                hashes.add(g.hash())
                byTurn[g.s.turn] = g.hash()
                turns++
                s.turnEnded(g.s.turn, g.hash(), g.s.over != null)
            }
            s.botOrders = { i ->
                bot.orders(sim!!, i, sim!!.s.cfg.players[i].diff ?: "normal", mem[i])
            }
            s.alive = { sim!!.s.players[it].alive }
            s.turn = { sim!!.s.turn }
            s.hash = { sim!!.hash() }
        }

        /**
         * Plays this device's own seat the way a person would: plans (here, with a bot's help) and
         * locks.
         */
        fun act() {
            s.pump()
            val g = sim ?: return
            if (
                s.phase == "play" &&
                    !s.locked &&
                    s.me >= 0 &&
                    g.s.over == null &&
                    g.s.players[s.me].alive
            )
                s.lock(bot.orders(g, s.me, "normal", mem[s.me]))
        }
    }

    private fun until(ms: Long, devices: List<Device>, f: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            devices.forEach { it.s.pump() }
            if (f()) return true
            Thread.sleep(5)
        }
        return false
    }

    /**
     * A lobby with a host and two guests on a four-base map, one bot, two teams; then turns until
     * the hashes have been compared many times.
     */
    private fun battle(host: Session, guests: List<Session>, map: String = "keep") {
        val all = (listOf(host) + guests).mapIndexed { i, s -> Device(s, 10 + i) }
        host.setMap(map)
        val seated =
            until(8000, all) {
                host.slots.count { it.kind == "human" } == 1 + guests.size &&
                    guests.all { g -> g.slots.any { it.id == g.myId } }
            }
        assertTrue(
            "guests did not get a seat: host ${host.slots.map { it.kind }} '${host.note}', guests ${guests.map { it.phase + " " + it.room.state + " '" + it.note + "' " + it.slots.map { s -> s.kind } }}",
            seated,
        )
        val empty = host.slots.indexOfFirst { it.kind == "open" }
        if (empty >= 0) {
            host.seat(empty, "ai", "normal")
        }
        host.teams("near")
        host.setRules(Rules(len = 3.0, start = 700))
        assertTrue(
            "the host must wait until the guests are ready: '${host.canStart()}'",
            host.canStart().startsWith("Waiting for"),
        )
        assertTrue(until(3000, all) { guests.all { it.rules.start == 700 } })
        guests.forEach { it.ready(true) }
        assertTrue("Ready did not reach the host", until(3000, all) { host.canStart() == "" })
        assertTrue(
            until(3000, all) {
                guests.all {
                    it.rules.start == 700 &&
                        it.slots.size == host.slots.size &&
                        it.slots.map { s -> s.team } == host.slots.map { s -> s.team }
                }
            }
        )
        host.start()
        assertTrue(
            "the battle did not start everywhere",
            until(5000, all) { all.all { it.sim != null } },
        )
        assertEquals(
            "every device should know its own seat",
            listOf(0, 1, 2),
            all.map { it.s.me }.sorted(),
        )
        val end = System.currentTimeMillis() + 40_000
        while (
            System.currentTimeMillis() < end &&
                all.minOf { it.turns } < 12 &&
                all[0].sim!!.s.over == null
        ) {
            all.forEach { it.act() }
            Thread.sleep(2)
        }
        val n = all.minOf { it.turns }
        assertTrue("only $n turns were played", n >= 12 || all[0].sim!!.s.over != null)
        for (d in all) assertEquals(
            "the devices disagree about the battle",
            all[0].hashes.take(n),
            d.hashes.take(n),
        )
        assertEquals("nobody should have been called out of step", "", host.note)
        println(
            "$map over ${host.room.kind}: $n turns on ${all.size} devices, checksums equal every turn (${all[0].sim!!.s.cfg.players.size} players, 3.0 s turns)"
        )
        // a guest leaves: the host is told, and a bot plays on for them
        val leaver = all.last()
        leaver.s.close()
        assertTrue(
            "the host did not notice a player leaving: '${host.note}'",
            until(30_000, all.dropLast(1)) { "left" in host.note },
        )
        val before = all[0].turns
        val stay = all.dropLast(1)
        // everyone still there is asked whether they stop too, and nothing moves until all of them
        // have said they play on
        assertTrue(
            "nobody was asked whether to stop too",
            until(5000, stay) { stay.all { it.s.notice?.what == "pause" } },
        )
        host.keep()
        val still = System.currentTimeMillis() + 600
        while (System.currentTimeMillis() < still) {
            stay.forEach { it.act() }
            Thread.sleep(2)
        }
        assertEquals("the battle went on before everyone had answered", before, all[0].turns)
        stay.drop(1).forEach { it.s.keep() }
        val t2 = System.currentTimeMillis() + 15_000
        while (
            System.currentTimeMillis() < t2 &&
                all[0].turns < before + 3 &&
                all[0].sim!!.s.over == null
        ) {
            stay.forEach { it.act() }
            Thread.sleep(2)
        }
        assertTrue(
            "the battle stalled after a player left",
            all[0].turns >= before + 3 || all[0].sim!!.s.over != null,
        )
        stay.forEach { it.s.close() }
    }

    @Test
    fun ordersSurviveTheTrip() {
        val o =
            Orders(
                listOf(3 to "gun"),
                listOf(Triple("laser", 4, 5)),
                mapOf(
                    7 to UnitOrder(p = listOf(intArrayOf(1, 2), intArrayOf(3, 4)), special = true),
                    9 to UnitOrder(t = 12, make = "tank", strike = intArrayOf(5, 6)),
                ),
                false,
            )
        val b =
            Wire.orders(
                kotlinx.serialization.json.Json.parseToJsonElement(Wire.orders(o).toString())
                    as kotlinx.serialization.json.JsonObject
            )
        assertEquals(o.ups, b.ups)
        assertEquals(o.builds, b.builds)
        assertEquals(listOf(1, 2, 3, 4), b.units[7]!!.p!!.flatMap { it.toList() })
        assertTrue(b.units[7]!!.special)
        assertEquals(12, b.units[9]!!.t)
        assertEquals("tank", b.units[9]!!.make)
        assertEquals(listOf(5, 6), b.units[9]!!.strike!!.toList())
        assertEquals(null, b.units[9]!!.p)
        val c =
            Cfg(
                "gulch",
                99,
                listOf(
                    PlayerCfg("A", "human", 0, 0, 0),
                    PlayerCfg("B", "ai", 1, 1, 1, -0.15, "normal"),
                ),
                Rules(len = 8.0, orbital = false),
            )
        val d = Wire.cfg(Wire.cfg(c))
        assertEquals(c.rules, d.rules)
        assertEquals(99L, d.seed)
        assertEquals(listOf("A", "B"), d.players.map { it.name })
        assertEquals("normal", d.players[1].diff)
        assertEquals(-0.15, d.players[1].bonus, 0.0)
    }

    @Test
    fun threeDevicesOnTheLocalNetworkSeeTheSameBattle() {
        val h = LanHost("Host", 47900, announce = false)
        assertEquals("online", h.state)
        val host = Session(h, Net.newId(), "Ann")
        val ids = List(2) { Net.newId() }
        val gs =
            ids.mapIndexed { i, id -> Session(LanGuest("127.0.0.1:${h.port}", id), id, "Guest $i") }
        battle(host, gs)
    }

    @Test
    fun theHostSendsPlayersAndBotsAway() {
        val h = LanHost("Host", 47990, announce = false)
        val host = Session(h, Net.newId(), "Ann")
        fun guest(n: String) =
            Net.newId().let { Session(LanGuest("127.0.0.1:${h.port}", it), it, n) }
        val ben = guest("Ben")
        val all = listOf(host, ben).mapIndexed { i, s -> Device(s, 60 + i) }.toMutableList()
        host.setMap("keep")
        assertTrue(until(8000, all) { host.slots.count { it.kind == "human" } == 2 })
        host.seat(2, "ai", "hard")
        host.team(2, 0)
        assertTrue(
            until(3000, all) {
                ben.slots.getOrNull(2)?.let { it.level == "hard" && it.team == 0 } == true
            }
        )
        // a guest has no say in any of it
        ben.team(2, 3)
        ben.remove(2)
        ben.seat(3, "ai")
        ben.ready(true)
        assertTrue(until(3000, all) { host.slots[1].ready })
        assertEquals(listOf("human", "human", "ai", "open"), host.slots.map { it.kind })
        assertEquals(0, host.slots[2].team)
        // a bot gone: its base is for a player again, and those who were ready look again
        host.remove(2)
        assertTrue(until(3000, all) { ben.slots[2].kind == "open" && !ben.slots[1].ready })
        host.remove(1)
        assertTrue(until(3000, all) { ben.phase == "closed" })
        assertEquals("The host took you out of the room.", ben.note)
        assertEquals("open", host.slots[1].kind)
        // the room goes on, and the base is there for the next one
        val cy = guest("Cy")
        all.add(Device(cy, 62))
        assertTrue(until(8000, all) { host.slots[1].name == "Cy" && cy.slots.isNotEmpty() })
        all.forEach { it.s.close() }
    }

    @Test
    fun devicesThatDisagreeWorkTheBattleOutAgain() {
        val h = LanHost("Host", 47980, announce = false)
        val host = Session(h, Net.newId(), "Ann")
        val ids = List(2) { Net.newId() }
        val all =
            (listOf(host) +
                    ids.mapIndexed { i, id ->
                        Session(LanGuest("127.0.0.1:${h.port}", id), id, "Guest $i")
                    })
                .mapIndexed { i, s -> Device(s, 40 + i) }
        host.setMap("keep")
        assertTrue(until(8000, all) { host.slots.count { it.kind == "human" } == 3 })
        host.seat(host.slots.indexOfFirst { it.kind == "open" }, "ai", "normal")
        host.setRules(Rules(len = 2.0))
        assertTrue(until(3000, all) { all.all { it.s.rules.len == 2.0 } })
        all.drop(1).forEach { it.s.ready(true) }
        assertTrue(until(3000, all) { host.canStart() == "" })
        host.start()
        assertTrue(until(5000, all) { all.all { it.sim != null } })
        fun play(n: Int) {
            val to = all.minOf { it.sim!!.s.turn } + n
            val end = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < end && all.minOf { it.sim!!.s.turn } < to) {
                all.forEach { it.act() }
                Thread.sleep(2)
            }
            assertTrue(
                "the battle stalled at ${all.map { it.sim!!.s.turn }} for $to: '${host.note}'",
                all.minOf { it.sim!!.s.turn } >= to,
            )
        }
        play(2)
        // something goes wrong on a guest's device, and later on the host's own: energy that is not
        // there, a station that changed hands
        for (d in listOf(all[1], all[0])) {
            d.sim!!.s.players[0].energy += 500
            d.sim!!.s.nodes[0].owner = 1
            play(3)
            assertTrue(
                until(4000, all) {
                    all.map { it.sim!!.s.turn }.distinct().size == 1 &&
                        all.map { it.sim!!.hash() }.distinct().size == 1
                }
            )
            assertTrue("nobody was told: '${host.note}'", "worked out again" in host.note)
            play(2)
        }
        assertEquals(1, all.map { it.sim!!.hash() }.distinct().size)
        all.forEach { it.s.close() }
    }

    @Test
    fun aDroppedPlayerIsWaitedForCanRejoinAndTheHostCanComeBackToo() {
        fun now() = System.currentTimeMillis()
        val h = LanHost("Host", 47920, announce = false)
        val hid = Net.newId()
        val ids = List(2) { Net.newId() }
        val at = "127.0.0.1:${h.port}"
        val host = Session(h, hid, "Ann").also { it.grace = 2500 }
        val all =
            (listOf(host) + ids.mapIndexed { i, id -> Session(LanGuest(at, id), id, "Guest $i") })
                .mapIndexed { i, s -> Device(s, 20 + i) }
                .toMutableList()
        host.setMap("keep")
        assertTrue(until(8000, all) { host.slots.count { it.kind == "human" } == 3 })
        // uneven sides are the host's to choose: three players against one bot
        val bot = host.slots.indexOfFirst { it.kind == "open" }
        host.seat(bot, "ai", "normal")
        host.slots.forEachIndexed { i, s -> host.team(i, if (i == bot) 1 else 0) }
        host.setRules(Rules(len = 2.0))
        assertTrue(until(3000, all) { all.drop(1).all { it.s.rules.len == 2.0 } })
        all.drop(1).forEach { it.s.ready(true) }
        assertTrue(
            "three against one should be allowed: '${host.canStart()}'",
            until(3000, all) { host.canStart() == "" },
        )
        assertEquals(listOf(3, 1), host.slots.groupBy { it.team }.values.map { it.size })
        host.start()
        assertTrue(until(5000, all) { all.all { it.sim != null } })
        fun play(who: List<Device>, n: Int, ms: Long = 20_000) {
            val to = who.minOf { it.turns } + n
            val end = now() + ms
            while (now() < end && who.minOf { it.turns } < to && who[0].sim!!.s.over == null) {
                who.forEach { it.act() }
                Thread.sleep(2)
            }
            assertTrue(
                "the battle stalled",
                who.minOf { it.turns } >= to || who[0].sim!!.s.over != null,
            )
        }
        fun agree(who: List<Device>) {
            for (d in who) for ((t, hash) in d.byTurn) who[0].byTurn[t]?.let {
                assertEquals("turn $t differs between devices", it, hash)
            }
        }
        play(all, 3)
        agree(all)

        // a guest's connection drops with no goodbye. The host waits for them: the turn does not go
        // on without their orders
        all[2].s.room.close()
        val here = all.take(2)
        assertTrue(
            "the host did not notice: '${host.note}'",
            until(5000, here) { "lost the connection" in host.note },
        )
        var end = now() + 500
        while (now() < end) {
            here.forEach { it.act() }
            Thread.sleep(2)
        }
        val stuck = all[0].turns
        end = now() + 500
        while (now() < end) {
            here.forEach { it.act() }
            Thread.sleep(2)
        }
        assertEquals("the turn should wait for the player who dropped out", stuck, all[0].turns)
        // they are back in time, on a new connection: their device works the battle out again and
        // lands on the same state
        val back = Device(Session(LanGuest(at, ids[1]), ids[1], "Guest 1"), 30)
        all[2] = back
        assertTrue(
            "the rejoining player was not let back in: '${host.note}' ${back.s.phase} '${back.s.note}'",
            until(8000, all) { back.sim != null && "is back" in host.note },
        )
        assertEquals(all[0].sim!!.s.turn, back.sim!!.s.turn)
        assertEquals(
            "the rejoined device sees a different battle",
            all[0].sim!!.hash(),
            back.sim!!.hash(),
        )
        play(all, 3)
        agree(all)

        // they drop again and stay away: after the wait a bot plays for them and the battle goes on
        back.s.room.close()
        end = now() + 9000
        while (now() < end && "did not come back" !in host.note) {
            here.forEach { it.act() }
            Thread.sleep(2)
        }
        assertTrue("no bot took over: '${host.note}'", "did not come back" in host.note)
        play(here, 2)
        agree(here)

        // the host's game is closed and opened again. It picks the battle up from what it kept, and
        // a guest rejoins it there
        val kept =
            kotlinx.serialization.json.Json.parseToJsonElement(host.about().toString())
                as kotlinx.serialization.json.JsonObject
        val log = all[0].log.toList()
        val turnWas = all[0].sim!!.s.turn
        val hashWas = all[0].sim!!.hash()
        h.close()
        assertTrue(
            "the guest should see the host go",
            until(5000, listOf(all[1])) { all[1].s.phase == "closed" },
        )
        val h2 = LanHost("Host", h.port, announce = false)
        val host2 = Device(Session(h2, hid, "Ann").also { it.grace = 2500 }, 40)
        host2.s.restore(kept, log)
        assertEquals(turnWas, host2.sim!!.s.turn)
        assertEquals("the host came back to a different battle", hashWas, host2.sim!!.hash())
        val g = Device(Session(LanGuest("127.0.0.1:${h2.port}", ids[0]), ids[0], "Guest 0"), 41)
        assertTrue(
            "the guest could not rejoin the host that came back: ${g.s.phase} '${g.s.note}'",
            until(8000, listOf(host2, g)) { g.sim != null },
        )
        assertEquals(host2.sim!!.hash(), g.sim!!.hash())
        // a battle that was opened again waits for everyone without end, until somebody says to go
        // on without them
        val stop = now() + 4000
        val stood = host2.turns
        while (now() < stop) {
            host2.act()
            g.act()
            Thread.sleep(2)
        }
        assertEquals("it did not wait for the player who is not back", stood, host2.turns)
        assertEquals(listOf("Guest 1"), g.s.missing())
        g.s.playOn()
        play(listOf(host2, g), 3)
        agree(listOf(host2, g))
        // everyone stops for now. Another day somebody who was only a guest is there first: they
        // open it from their own copy
        val seed =
            0L + (kept["cfg"] as kotlinx.serialization.json.JsonObject)["seed"].toString().toLong()
        g.s.close()
        assertTrue(until(5000, listOf(host2)) { host2.s.notice?.by == "Guest 0" })
        host2.s.close()
        val h3 = LanHost("Host", h2.port, announce = false)
        val first = Device(Session(h3, ids[0], "Guest 0"), 42)
        first.s.restore(kept, log) // from an older copy, which is behind
        val late =
            Device(
                Session(
                    LanGuest("127.0.0.1:${h3.port}", hid, setOf(ids[0])),
                    hid,
                    "Ann",
                    Session.Back(seed, host2.log.toList()),
                ),
                43,
            )
        assertTrue(
            "the longer battle did not win: ${first.log.size} ${late.log.size} for ${host2.log.size}",
            until(8000, listOf(first, late)) {
                late.sim != null &&
                    first.log.size == host2.log.size &&
                    late.log.size == host2.log.size
            },
        )
        assertEquals(host2.sim!!.hash(), first.sim!!.hash())
        assertEquals(first.sim!!.hash(), late.sim!!.hash())
        assertEquals(listOf("Guest 1"), first.s.missing())
        first.s.playOn()
        play(listOf(first, late), 2)
        agree(listOf(first, late))
        // somebody on the way back to another battle is not taken in
        val lost =
            Session(
                LanGuest("127.0.0.1:${h3.port}", ids[1]),
                ids[1],
                "Guest 1",
                Session.Back(seed + 1, emptyList()),
            )
        val away =
            until(5000, listOf(first, late)) {
                lost.pump()
                lost.phase == "closed"
            }
        assertTrue(
            "somebody looking for another battle was not turned away: ${lost.phase} '${lost.note}' ${lost.room.state}, host ${first.s.phase} '${first.s.note}'",
            away,
        )
        assertTrue(lost.note, "another battle" in lost.note)
        // giving up: the other is told so
        late.s.close("end")
        assertTrue(until(5000, listOf(first)) { first.s.notice?.what == "end" })
        first.s.close()
        println(
            "dropped, waited for, rejoined, replaced by a bot, and the host came back: turn ${host2.sim!!.s.turn}, checksums equal throughout"
        )
    }

    @Test
    fun alliesTalkOrdersCanBeTakenBackAndTheRoomPlaysAgain() {
        val h = LanHost("Host", 47940, announce = false)
        val ids = List(2) { Net.newId() }
        val host = Session(h, Net.newId(), "Ann")
        // one after the other, so that Ben has the second base and Cy the third
        val all = arrayListOf(Device(host, 60))
        host.setMap("keep")
        ids.forEachIndexed { i, id ->
            all += Device(Session(LanGuest("127.0.0.1:${h.port}", id), id, "Guest $i"), 61 + i)
            assertTrue(
                until(8000, all) {
                    host.slots[i + 1].id == id &&
                        all.drop(1).all { d -> d.s.slots.getOrNull(i + 1)?.id == id }
                }
            )
        }
        val (ann, ben, cy) = all
        host.seat(3, "ai", "easy")
        // a colour is the next one nobody has; a guest may change their own and nobody else's
        val was = host.slots[1].color
        ben.s.color(1)
        assertTrue(
            until(3000, all) {
                host.slots[1].color != was && ben.s.slots[1].color == host.slots[1].color
            }
        )
        assertEquals(4, host.slots.map { it.color }.distinct().size)
        val annWas = host.slots[0].color
        ben.s.color(0)
        until(400, all) { false }
        assertEquals("a guest changed the host's colour", annWas, host.slots[0].color)
        // a guest moves to a bot's base by themselves, not to a person's; the host can move anyone
        fun at(id: String) = host.slots.indexOfFirst { it.id == id }
        cy.s.move(2, 1)
        until(400, all) { false }
        assertEquals("a guest pushed another player out", 1, at(ids[0]))
        cy.s.move(2, 3)
        assertTrue(
            until(3000, all) {
                at(ids[1]) == 3 &&
                    cy.s.slots.getOrNull(3)?.id == ids[1] &&
                    ben.s.slots[2].kind == "ai"
            }
        )
        ben.s.move(3, 2)
        until(400, all) { false }
        assertEquals("a guest moved someone else", 3, at(ids[1]))
        host.move(3, 2)
        assertTrue(until(3000, all) { all.all { it.s.slots[2].id == ids[1] } })
        // wherever they are moved, their colours go with them
        val colours = ids.associateWith { id -> host.slots[at(id)].color }
        host.move(at(ids[0]), 3)
        host.move(at(ids[1]), 1)
        assertTrue(
            until(3000, all) {
                ben.s.slots.getOrNull(3)?.id == ids[0] && ben.s.slots[1].id == ids[1]
            }
        )
        for (id in ids) assertEquals(colours[id], host.slots[at(id)].color)
        host.move(at(ids[0]), 1)
        host.move(at(ids[1]), 2)
        assertTrue(
            until(3000, all) {
                all.all { it.s.slots[1].id == ids[0] && it.s.slots[2].id == ids[1] }
            }
        )
        for (id in ids) assertEquals(colours[id], ben.s.slots[at(id)].color)
        // Ann and Ben against Cy and a bot
        host.team(1, 0)
        host.team(2, 1)
        host.team(3, 1)
        host.setRules(Rules(len = 2.0, siege = true))
        assertTrue(until(3000, all) { all.all { it.s.rules.siege } })
        listOf(ben, cy).forEach { it.s.ready(true) }
        assertTrue(until(3000, all) { host.canStart() == "" })
        host.start()
        assertTrue(until(5000, all) { all.all { it.sim != null } })
        assertTrue(ann.sim!!.s.cfg.rules.siege && cy.sim!!.s.cfg.rules.siege)
        assertEquals(host.slots.map { it.color }, ben.sim!!.s.cfg.players.map { it.color })
        // what is said to allies reaches allies only; what is said to everyone reaches everyone
        val heard = List(3) { ArrayList<String>() }
        all.forEachIndexed { i, d ->
            d.s.onTalk = { who, kind, data -> heard[i].add("$who $kind ${data["x"]}") }
        }
        fun said(x: Int) =
            kotlinx.serialization.json.JsonObject(
                mapOf("x" to kotlinx.serialization.json.JsonPrimitive(x))
            )
        ben.s.talk("plan", said(1))
        ann.s.talk("ping", said(2))
        cy.s.talk("ping", said(3))
        cy.s.talk("chat", said(4))
        assertTrue(until(4000, all) { heard[0].size == 2 && heard[1].size == 2 })
        until(300, all) { false }
        assertEquals(listOf("1 plan 1", "2 chat 4"), heard[0].sorted())
        assertEquals(listOf("0 ping 2", "2 chat 4"), heard[1].sorted())
        assertEquals(emptyList<String>(), heard[2])
        // orders taken back: the turn waits again until they are given once more
        ben.s.lock(Orders())
        assertTrue(until(3000, all) { "Guest 0" !in host.waiting() })
        ben.s.unlock()
        assertTrue(until(3000, all) { "Guest 0" in host.waiting() })
        ann.s.lock(Orders())
        cy.s.lock(Orders())
        until(500, all) { false }
        assertEquals(0, ann.turns)
        ann.s.unlock()
        assertTrue("Ann" in host.waiting())
        ann.s.lock(Orders())
        ben.s.lock(Orders(quit = true))
        assertTrue(until(4000, all) { all.all { it.turns == 1 } })
        // the battle ends, and the host takes everyone back to the room with everything as it was
        host.again()
        assertEquals("a battle that is not over must not be broken off", "play", host.phase)
        ann.s.lock(Orders(quit = true))
        cy.s.lock(Orders())
        assertTrue(until(4000, all) { all.all { it.sim!!.s.over != null } })
        host.again()
        assertTrue(
            until(4000, all) {
                all.all {
                    it.s.phase == "lobby" && it.s.slots.count { s -> s.kind == "human" } == 3
                }
            }
        )
        assertEquals(listOf(0, 0, 1, 1), cy.s.slots.map { it.team })
        assertTrue(host.canStart().startsWith("Waiting for"))
        listOf(ben, cy).forEach { it.s.ready(true) }
        assertTrue(until(3000, all) { host.canStart() == "" })
        all.forEach {
            it.sim = null
            it.turns = 0
        }
        host.start()
        assertTrue(until(5000, all) { all.all { it.sim != null && it.s.phase == "play" } })
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end && all.minOf { it.turns } < 2) {
            all.forEach { it.act() }
            Thread.sleep(2)
        }
        assertTrue("the second battle does not run", all.minOf { it.turns } >= 2)
        assertEquals(ann.sim!!.hash(), cy.sim!!.hash())
        all.forEach { it.s.close() }
        // a player the host takes out of the room is told so, and the base is free again
        val h2 = LanHost("Host", 47945, announce = false)
        val a = Session(h2, Net.newId(), "Ann")
        val id = Net.newId()
        val g = Session(LanGuest("127.0.0.1:${h2.port}", id), id, "Eve")
        val two = listOf(Device(a, 70), Device(g, 71))
        assertTrue(until(5000, two) { a.slots[1].kind == "human" })
        a.remove(1)
        assertTrue(until(3000, two) { g.phase == "closed" })
        assertTrue(g.note, "took you out" in g.note)
        assertEquals("open", a.slots[1].kind)
        a.close()
        println(
            "colours, talk between allies, orders taken back, another battle in the same room and removing a player: ok"
        )
    }

    @Test
    fun withAPlanningTimerTheTurnDoesNotWaitForeverForASlowPlayer() {
        val h = LanHost("Host", 47930, announce = false)
        val gid = Net.newId()
        val host = Session(h, Net.newId(), "Ann").also { it.slack = 400 }
        val all =
            listOf(
                Device(host, 50),
                Device(Session(LanGuest("127.0.0.1:${h.port}", gid), gid, "Slow"), 51),
            )
        host.setMap("gulch")
        host.setRules(Rules(len = 2.0, plan = 1))
        assertTrue(
            until(8000, all) {
                host.slots.count { it.kind == "human" } == 2 && all[1].s.rules.plan == 1
            }
        )
        all[1].s.ready(true)
        assertTrue(until(3000, all) { host.canStart() == "" })
        host.start()
        assertTrue(until(5000, all) { all.all { it.sim != null } })
        // the host plans and locks; the other player never does. Without a timer this would wait
        // for ever
        val began = System.currentTimeMillis()
        assertTrue(
            "the turn never started",
            until(6000, all) {
                all[0].act()
                all[1].turns >= 1
            },
        )
        val took = System.currentTimeMillis() - began
        assertTrue("the turn started after $took ms, before the planning time was up", took >= 1000)
        assertEquals(all[0].sim!!.hash(), all[1].sim!!.hash())
        assertEquals("", host.note)
        // with no timer set, nothing of the kind happens
        assertEquals(0, Rules().plan)
        assertEquals(1, Wire.rules(Wire.rules(Rules(plan = 1))).plan)
        println(
            "planning timer: a turn went ahead ${took} ms after it began, without the slow player's orders"
        )
        all.forEach { it.s.close() }
    }

    @Test
    fun aRoomCodeWorksThroughTwoRelaysAtOnceAndCarriesAMapFromTheEditor() {
        val brokers = List(2) { Broker() }
        val relays = brokers.map { Relay("127.0.0.1", it.port, tls = false) }
        val code = Net.makeCode()
        assertEquals(6, code.length)
        assertEquals(code, Net.cleanCode(code.lowercase().chunked(3).joinToString("-")))
        // the host plays on a map of their own, which the guests have never seen
        val e = MapEdit.blank("Net test", "lava", 21, 15)
        e.brush = 'H'
        e.stroke()
        e.paint(10, 2)
        e.paint(10, 12)
        val own = e.map("u_host-map")
        Data.register(own)
        val ids = List(3) { Net.newId() }
        val host = Session(CodeRoom(code, true, ids[0], relays), ids[0], "Ann")
        val guests =
            (1..2).map { Session(CodeRoom(code, false, ids[it], relays), ids[it], "Guest $it") }
        battle(host, guests, own.id)
        assertEquals("the guests should have been sent the map", "Net test", Data.map("u_net").name)
        // someone with the wrong code hears nothing
        val stray =
            Session(CodeRoom(Net.makeCode(), false, Net.newId(), relays), Net.newId(), "Stray")
        val t = System.currentTimeMillis() + 2500
        while (System.currentTimeMillis() < t) {
            stray.pump()
            Thread.sleep(20)
        }
        assertTrue(stray.slots.isEmpty())
        stray.close()
        // two who open the same room at the same moment hear of each other
        val two = List(2) { CodeRoom(code, true, ids[it], relays) }
        val until = System.currentTimeMillis() + 12_000
        while (System.currentTimeMillis() < until && two.any { it.rivals().isEmpty() }) Thread
            .sleep(50)
        assertEquals(setOf(ids[1]), two[0].rivals())
        assertEquals(setOf(ids[0]), two[1].rivals())
        two.forEach { it.close() }
        brokers.forEach { it.close() }
        Data.forget(own.id)
        Data.forget("u_net")
    }

    /**
     * The least an MQTT relay does: lets clients subscribe to topics and passes every published
     * message on to the subscribers.
     */
    private class Broker {
        private val server = ServerSocket(0)
        val port: Int = server.localPort

        private class Client(val socket: Socket) {
            val topics = HashSet<String>()
        }

        private val clients = CopyOnWriteArrayList<Client>()

        init {
            thread(isDaemon = true) {
                while (true) {
                    val s = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { serve(Client(s)) }
                }
            }
        }

        private fun write(c: Client, bytes: ByteArray) = runCatching {
            synchronized(c) {
                c.socket.getOutputStream().write(bytes)
                c.socket.getOutputStream().flush()
            }
        }

        private fun serve(c: Client) {
            clients.add(c)
            try {
                val inp = DataInputStream(c.socket.getInputStream())
                while (true) {
                    val first = inp.readUnsignedByte()
                    var n = 0
                    var m = 1
                    var b: Int
                    do {
                        b = inp.readUnsignedByte()
                        n += (b and 127) * m
                        m *= 128
                    } while (b and 128 != 0)
                    val d = ByteArray(n)
                    inp.readFully(d)
                    when (first shr 4) {
                        1 -> write(c, byteArrayOf(0x20, 2, 0, 0))
                        8 -> {
                            val tl = ((d[2].toInt() and 255) shl 8) or (d[3].toInt() and 255)
                            c.topics.add(String(d, 4, tl))
                            write(c, byteArrayOf(0x90.toByte(), 3, d[0], d[1], 0))
                        }
                        3 -> {
                            val tl = ((d[0].toInt() and 255) shl 8) or (d[1].toInt() and 255)
                            val topic = String(d, 2, tl)
                            val head = java.io.ByteArrayOutputStream()
                            head.write(0x30)
                            var k = n
                            do {
                                var x = k % 128
                                k /= 128
                                if (k > 0) x = x or 128
                                head.write(x)
                            } while (k > 0)
                            for (o in clients) if (topic in o.topics)
                                write(o, head.toByteArray() + d)
                        }
                        12 -> write(c, byteArrayOf(0xd0.toByte(), 0))
                        14 -> return
                    }
                }
            } catch (_: Exception) {} finally {
                clients.remove(c)
                runCatching { c.socket.close() }
            }
        }

        fun close() {
            runCatching { server.close() }
            clients.forEach { runCatching { it.socket.close() } }
        }
    }
}
