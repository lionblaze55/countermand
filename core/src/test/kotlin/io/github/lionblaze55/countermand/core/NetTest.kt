package io.github.lionblaze55.countermand.core

import io.github.lionblaze55.countermand.core.ai.Bot
import io.github.lionblaze55.countermand.core.ai.BotMemory
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.game.MapEdit
import io.github.lionblaze55.countermand.core.net.*
import io.github.lionblaze55.countermand.core.sim.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.random.Random

class NetTest {
    /** One player's device: a session, and the battle as that device works it out. */
    private class Device(val s: Session, seed: Int) {
        var sim: Sim? = null; val bot = Bot(Random(seed)); var mem = listOf<BotMemory>(); val hashes = ArrayList<Long>(); var turns = 0
        /** The battle's checksum at the start of each turn, as this device saw it. */
        val byTurn = HashMap<Int, Long>()
        init {
            s.onResume = { cfg, _, played -> val g = Sim.create(cfg); sim = g; mem = cfg.players.map { BotMemory() }
                for (b in played) { g.begin(b); var n = 0; while (n++ < g.ticks && g.s.over == null) g.step(); if (g.s.over == null) g.end() }; byTurn[g.s.turn] = g.hash() }
            s.onStart = { cfg, _ -> sim = Sim.create(cfg); mem = cfg.players.map { BotMemory() } }
            s.onTurn = { b -> val g = sim!!; g.begin(b); var n = 0; while (n++ < g.ticks && g.s.over == null) g.step(); if (g.s.over == null) g.end(); hashes.add(g.hash()); byTurn[g.s.turn] = g.hash(); turns++; s.turnEnded(g.s.turn, g.hash(), g.s.over != null) }
            s.botOrders = { i -> bot.orders(sim!!, i, sim!!.s.cfg.players[i].diff ?: "normal", mem[i]) }
            s.alive = { sim!!.s.players[it].alive }; s.turn = { sim!!.s.turn }
        }
        /** Plays this device's own seat the way a person would: plans (here, with a bot's help) and locks. */
        fun act() { s.pump(); val g = sim ?: return; if (s.phase == "play" && !s.locked && s.me >= 0 && g.s.over == null && g.s.players[s.me].alive) s.lock(bot.orders(g, s.me, "normal", mem[s.me])) }
    }
    private fun until(ms: Long, devices: List<Device>, f: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { devices.forEach { it.s.pump() }; if (f()) return true; Thread.sleep(5) }; return false }

    /** A lobby with a host and two guests on a four-base map, one bot, two teams; then turns until the hashes have been compared many times. */
    private fun battle(host: Session, guests: List<Session>, map: String = "keep") {
        val all = (listOf(host) + guests).mapIndexed { i, s -> Device(s, 10 + i) }
        host.setMap(map)
        val seated = until(8000, all) { host.slots.count { it.kind == "human" } == 1 + guests.size && guests.all { g -> g.slots.any { it.id == g.myId } } }
        assertTrue("guests did not get a seat: host ${host.slots.map { it.kind }} '${host.note}', guests ${guests.map { it.phase + " " + it.room.state + " '" + it.note + "' " + it.slots.map { s -> s.kind } }}", seated)
        val empty = host.slots.indexOfFirst { it.kind == "open" }; if (empty >= 0) { host.cycle(empty); host.cycle(empty) }   // open -> easy bot -> normal bot
        host.teams(true); host.setRules(Rules(len = 3.0, start = 700))
        assertTrue("the host must wait until the guests are ready: '${host.canStart()}'", host.canStart().startsWith("Waiting for"))
        assertTrue(until(3000, all) { guests.all { it.rules.start == 700 } }); guests.forEach { it.ready(true) }
        assertTrue("Ready did not reach the host", until(3000, all) { host.canStart() == "" }); assertTrue(until(3000, all) { guests.all { it.rules.start == 700 && it.slots.size == host.slots.size && it.slots.map { s -> s.team } == host.slots.map { s -> s.team } } })
        host.start()
        assertTrue("the battle did not start everywhere", until(5000, all) { all.all { it.sim != null } })
        assertEquals("every device should know its own seat", listOf(0, 1, 2), all.map { it.s.me }.sorted())
        val end = System.currentTimeMillis() + 40_000
        while (System.currentTimeMillis() < end && all.minOf { it.turns } < 12 && all[0].sim!!.s.over == null) { all.forEach { it.act() }; Thread.sleep(2) }
        val n = all.minOf { it.turns }; assertTrue("only $n turns were played", n >= 12 || all[0].sim!!.s.over != null)
        for (d in all) assertEquals("the devices disagree about the battle", all[0].hashes.take(n), d.hashes.take(n))
        assertEquals("nobody should have been called out of step", "", host.note)
        println("$map over ${host.room.kind}: $n turns on ${all.size} devices, checksums equal every turn (${all[0].sim!!.s.cfg.players.size} players, 3.0 s turns)")
        // a guest leaves: the host is told, and a bot plays on for them
        val leaver = all.last(); leaver.s.close()
        assertTrue("the host did not notice a player leaving: '${host.note}'", until(30_000, all.dropLast(1)) { "left" in host.note })
        val before = all[0].turns; val stay = all.dropLast(1); val t2 = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < t2 && all[0].turns < before + 3 && all[0].sim!!.s.over == null) { stay.forEach { it.act() }; Thread.sleep(2) }
        assertTrue("the battle stalled after a player left", all[0].turns >= before + 3 || all[0].sim!!.s.over != null)
        stay.forEach { it.s.close() }
    }

    @Test fun ordersSurviveTheTrip() {
        val o = Orders(listOf(3 to "gun"), listOf(Triple("laser", 4, 5)), mapOf(7 to UnitOrder(p = listOf(intArrayOf(1, 2), intArrayOf(3, 4)), special = true), 9 to UnitOrder(t = 12, make = "tank", strike = intArrayOf(5, 6))), false)
        val b = Wire.orders(kotlinx.serialization.json.Json.parseToJsonElement(Wire.orders(o).toString()) as kotlinx.serialization.json.JsonObject)
        assertEquals(o.ups, b.ups); assertEquals(o.builds, b.builds); assertEquals(listOf(1, 2, 3, 4), b.units[7]!!.p!!.flatMap { it.toList() }); assertTrue(b.units[7]!!.special)
        assertEquals(12, b.units[9]!!.t); assertEquals("tank", b.units[9]!!.make); assertEquals(listOf(5, 6), b.units[9]!!.strike!!.toList()); assertEquals(null, b.units[9]!!.p)
        val c = Cfg("gulch", 99, null, false, listOf(PlayerCfg("A", "human", 0, 0, 0), PlayerCfg("B", "ai", 1, 1, 1, -0.15, "normal")), Rules(len = 8.0, orbital = false))
        val d = Wire.cfg(Wire.cfg(c)); assertEquals(c.rules, d.rules); assertEquals(99L, d.seed); assertEquals(listOf("A", "B"), d.players.map { it.name }); assertEquals("normal", d.players[1].diff); assertEquals(-0.15, d.players[1].bonus, 0.0)
    }

    @Test fun threeDevicesOnTheLocalNetworkSeeTheSameBattle() {
        val h = LanHost("Host", 47900, announce = false); assertEquals("online", h.state)
        val host = Session(h, Net.newId(), "Ann"); val ids = List(2) { Net.newId() }
        val gs = ids.mapIndexed { i, id -> Session(LanGuest("127.0.0.1:${h.port}", id), id, "Guest $i") }
        battle(host, gs)
    }

    @Test fun aDroppedPlayerIsWaitedForCanRejoinAndTheHostCanComeBackToo() {
        fun now() = System.currentTimeMillis()
        val h = LanHost("Host", 47920, announce = false); val hid = Net.newId(); val ids = List(2) { Net.newId() }; val at = "127.0.0.1:${h.port}"
        val host = Session(h, hid, "Ann").also { it.grace = 2500 }
        val all = (listOf(host) + ids.mapIndexed { i, id -> Session(LanGuest(at, id), id, "Guest $i") }).mapIndexed { i, s -> Device(s, 20 + i) }.toMutableList()
        host.setMap("keep"); assertTrue(until(8000, all) { host.slots.count { it.kind == "human" } == 3 })
        // uneven sides are the host's to choose: three players against one bot
        val bot = host.slots.indexOfFirst { it.kind == "open" }; host.cycle(bot); host.cycle(bot)
        host.slots.forEachIndexed { i, s -> while (s.team != (if (i == bot) 1 else 0)) host.team(i) }; host.setRules(Rules(len = 2.0))
        assertTrue(until(3000, all) { all.drop(1).all { it.s.rules.len == 2.0 } }); all.drop(1).forEach { it.s.ready(true) }
        assertTrue("three against one should be allowed: '${host.canStart()}'", until(3000, all) { host.canStart() == "" }); assertEquals(listOf(3, 1), host.slots.groupBy { it.team }.values.map { it.size })
        host.start(); assertTrue(until(5000, all) { all.all { it.sim != null } })
        fun play(who: List<Device>, n: Int, ms: Long = 20_000) { val to = who.minOf { it.turns } + n; val end = now() + ms; while (now() < end && who.minOf { it.turns } < to && who[0].sim!!.s.over == null) { who.forEach { it.act() }; Thread.sleep(2) }
            assertTrue("the battle stalled", who.minOf { it.turns } >= to || who[0].sim!!.s.over != null) }
        fun agree(who: List<Device>) { for (d in who) for ((t, hash) in d.byTurn) who[0].byTurn[t]?.let { assertEquals("turn $t differs between devices", it, hash) } }
        play(all, 3); agree(all)

        // a guest's connection drops with no goodbye. The host waits for them: the turn does not go on without their orders
        all[2].s.room.close(); val here = all.take(2)
        assertTrue("the host did not notice: '${host.note}'", until(5000, here) { "lost the connection" in host.note })
        var end = now() + 500; while (now() < end) { here.forEach { it.act() }; Thread.sleep(2) }
        val stuck = all[0].turns; end = now() + 500; while (now() < end) { here.forEach { it.act() }; Thread.sleep(2) }
        assertEquals("the turn should wait for the player who dropped out", stuck, all[0].turns)
        // they are back in time, on a new connection: their device works the battle out again and lands on the same state
        val back = Device(Session(LanGuest(at, ids[1]), ids[1], "Guest 1"), 30); all[2] = back
        assertTrue("the rejoining player was not let back in: '${host.note}' ${back.s.phase} '${back.s.note}'", until(8000, all) { back.sim != null && "is back" in host.note })
        assertEquals(all[0].sim!!.s.turn, back.sim!!.s.turn); assertEquals("the rejoined device sees a different battle", all[0].sim!!.hash(), back.sim!!.hash())
        play(all, 3); agree(all)

        // they drop again and stay away: after the wait a bot plays for them and the battle goes on
        back.s.room.close(); end = now() + 9000; while (now() < end && "did not come back" !in host.note) { here.forEach { it.act() }; Thread.sleep(2) }
        assertTrue("no bot took over: '${host.note}'", "did not come back" in host.note); play(here, 2); agree(here)

        // the host's game is closed and opened again. It picks the battle up from what it kept, and a guest rejoins it there
        val kept = kotlinx.serialization.json.Json.parseToJsonElement(host.snapshot()!!.toString()) as kotlinx.serialization.json.JsonObject
        val turnWas = all[0].sim!!.s.turn; val hashWas = all[0].sim!!.hash()
        h.close(); assertTrue("the guest should see the host go", until(5000, listOf(all[1])) { all[1].s.phase == "closed" })
        val h2 = LanHost("Host", h.port, announce = false); val host2 = Device(Session(h2, hid, "Ann").also { it.grace = 2500 }, 40); host2.s.restore(kept)
        assertEquals(turnWas, host2.sim!!.s.turn); assertEquals("the host came back to a different battle", hashWas, host2.sim!!.hash())
        val g = Device(Session(LanGuest("127.0.0.1:${h2.port}", ids[0]), ids[0], "Guest 0"), 41)
        assertTrue("the guest could not rejoin the host that came back: ${g.s.phase} '${g.s.note}'", until(8000, listOf(host2, g)) { g.sim != null })
        assertEquals(host2.sim!!.hash(), g.sim!!.hash())
        play(listOf(host2, g), 3); agree(listOf(host2, g))
        println("dropped, waited for, rejoined, replaced by a bot, and the host came back: turn ${host2.sim!!.s.turn}, checksums equal throughout")
        host2.s.close(); g.s.close()
    }

    @Test fun withAPlanningTimerTheTurnDoesNotWaitForeverForASlowPlayer() {
        val h = LanHost("Host", 47930, announce = false); val gid = Net.newId()
        val host = Session(h, Net.newId(), "Ann").also { it.slack = 400 }; val all = listOf(Device(host, 50), Device(Session(LanGuest("127.0.0.1:${h.port}", gid), gid, "Slow"), 51))
        host.setMap("gulch"); host.setRules(Rules(len = 2.0, plan = 1)); assertTrue(until(8000, all) { host.slots.count { it.kind == "human" } == 2 && all[1].s.rules.plan == 1 })
        all[1].s.ready(true); assertTrue(until(3000, all) { host.canStart() == "" }); host.start(); assertTrue(until(5000, all) { all.all { it.sim != null } })
        // the host plans and locks; the other player never does. Without a timer this would wait for ever
        val began = System.currentTimeMillis()
        assertTrue("the turn never started", until(6000, all) { all[0].act(); all[1].turns >= 1 })
        val took = System.currentTimeMillis() - began; assertTrue("the turn started after $took ms, before the planning time was up", took >= 1000)
        assertEquals(all[0].sim!!.hash(), all[1].sim!!.hash()); assertEquals("", host.note)
        // with no timer set, nothing of the kind happens
        assertEquals(0, Rules().plan); assertEquals(1, Wire.rules(Wire.rules(Rules(plan = 1))).plan)
        println("planning timer: a turn went ahead ${took} ms after it began, without the slow player's orders")
        all.forEach { it.s.close() }
    }

    @Test fun aRoomCodeWorksThroughTwoRelaysAtOnceAndCarriesAMapFromTheEditor() {
        val brokers = List(2) { Broker() }; val relays = brokers.map { Relay("127.0.0.1", it.port, tls = false) }
        val code = Net.makeCode(); assertEquals(6, code.length); assertEquals(code, Net.cleanCode(code.lowercase().chunked(3).joinToString("-")))
        // the host plays on a map of their own, which the guests have never seen
        val e = MapEdit.blank("Net test", "lava", 21, 15); e.brush = 'H'; e.stroke(); e.paint(10, 2); e.paint(10, 12); val own = e.map("u_host-map"); Data.register(own)
        val ids = List(3) { Net.newId() }
        val host = Session(CodeRoom(code, true, ids[0], relays), ids[0], "Ann")
        val guests = (1..2).map { Session(CodeRoom(code, false, ids[it], relays), ids[it], "Guest $it") }
        battle(host, guests, own.id)
        assertEquals("the guests should have been sent the map", "Net test", Data.map("u_net").name)
        // someone with the wrong code hears nothing
        val stray = Session(CodeRoom(Net.makeCode(), false, Net.newId(), relays), Net.newId(), "Stray"); val t = System.currentTimeMillis() + 2500
        while (System.currentTimeMillis() < t) { stray.pump(); Thread.sleep(20) }; assertTrue(stray.slots.isEmpty()); stray.close()
        brokers.forEach { it.close() }; Data.forget(own.id); Data.forget("u_net")
    }

    /** The least an MQTT relay does: lets clients subscribe to topics and passes every published message on to the subscribers. */
    private class Broker {
        private val server = ServerSocket(0); val port: Int = server.localPort
        private class Client(val socket: Socket) { val topics = HashSet<String>() }
        private val clients = CopyOnWriteArrayList<Client>()
        init { thread(isDaemon = true) { while (true) { val s = runCatching { server.accept() }.getOrNull() ?: break; thread(isDaemon = true) { serve(Client(s)) } } } }
        private fun write(c: Client, bytes: ByteArray) = runCatching { synchronized(c) { c.socket.getOutputStream().write(bytes); c.socket.getOutputStream().flush() } }
        private fun serve(c: Client) { clients.add(c); try { val inp = DataInputStream(c.socket.getInputStream())
            while (true) { val first = inp.readUnsignedByte(); var n = 0; var m = 1; var b: Int; do { b = inp.readUnsignedByte(); n += (b and 127) * m; m *= 128 } while (b and 128 != 0)
                val d = ByteArray(n); inp.readFully(d)
                when (first shr 4) {
                    1 -> write(c, byteArrayOf(0x20, 2, 0, 0))
                    8 -> { val tl = ((d[2].toInt() and 255) shl 8) or (d[3].toInt() and 255); c.topics.add(String(d, 4, tl)); write(c, byteArrayOf(0x90.toByte(), 3, d[0], d[1], 0)) }
                    3 -> { val tl = ((d[0].toInt() and 255) shl 8) or (d[1].toInt() and 255); val topic = String(d, 2, tl); val head = java.io.ByteArrayOutputStream(); head.write(0x30); var k = n; do { var x = k % 128; k /= 128; if (k > 0) x = x or 128; head.write(x) } while (k > 0)
                        for (o in clients) if (topic in o.topics) write(o, head.toByteArray() + d) }
                    12 -> write(c, byteArrayOf(0xd0.toByte(), 0))
                    14 -> return
                } } } catch (_: Exception) { } finally { clients.remove(c); runCatching { c.socket.close() } } }
        fun close() { runCatching { server.close() }; clients.forEach { runCatching { it.socket.close() } } }
    }
}
