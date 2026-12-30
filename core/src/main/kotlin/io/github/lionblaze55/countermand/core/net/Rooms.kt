package io.github.lionblaze55.countermand.core.net

import java.io.BufferedReader
import java.io.DataInputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.*
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread
import kotlinx.serialization.json.*

/** A public MQTT server that passes room-code messages on. */
class Relay(val host: String, val port: Int, val tls: Boolean = true)

object Net {
    const val PORT = 47800
    /**
     * Counted up whenever the rules, a number or a built-in map changes, so that two versions of
     * the game would work a battle out differently. Devices on different numbers cannot share a
     * battle, so a room turns the other kind away, and battles saved by another number are cleared.
     */
    const val RULES = 8
    /** Public relays. Every one that answers is used at once, so one being down does not matter. */
    val RELAYS =
        listOf(
            Relay("broker.emqx.io", 8883),
            Relay("broker.hivemq.com", 8883),
            Relay("test.mosquitto.org", 8886),
            Relay("mqtt.eclipseprojects.io", 8883),
        )
    private const val ALPH = "ABCDEFGHJKMNPQRSTUVWXYZ23456789" // no look-alikes
    private val rnd = SecureRandom()

    fun makeCode() = String(CharArray(6) { ALPH[rnd.nextInt(ALPH.length)] })

    fun cleanCode(s: String) = s.uppercase().filter { it in ALPH }.take(6)

    fun newId() = ByteArray(6).also(rnd::nextBytes).joinToString("") { "%02x".format(it) }

    /**
     * How likely a network connection is the one the other players are on, by its name; lower is
     * better. Wi-Fi and cable come first. Mobile data, VPNs and the networks inside a computer
     * (Docker, virtual machines) have addresses of the same kind, but nobody can join on those.
     */
    fun rank(name: String): Int =
        when {
            Regex("wl|eth|en|ap|swlan|softap").matchesAt(name, 0) -> 0
            Regex(
                    "docker|br-|veth|virbr|vmnet|vbox|tun|tap|wg|tailscale|zt|ppp|v4-|rmnet|ccmni|pdp"
                )
                .matchesAt(name, 0) -> 2
            else -> 1
        }

    /** This device's address on the local network, for others to type in. */
    fun localAddress(): String =
        runCatching {
                NetworkInterface.getNetworkInterfaces()
                    .toList()
                    .filter { it.isUp && !it.isLoopback }
                    .sortedBy { rank(it.name) }
                    .flatMap { it.inetAddresses.toList() }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { it.isSiteLocalAddress }
                    ?.hostAddress
            }
            .getOrNull() ?: "this device"
}

/**
 * A way for the players of one battle to reach each other. There is one host; everyone else only
 * talks to the host. Messages come in on network threads and are handed out by [pump], which the
 * game calls from its own thread.
 */
abstract class Room(val host: Boolean, val kind: String) {
    private val events = ConcurrentLinkedQueue<() -> Unit>()
    var onMessage: (String, JsonObject) -> Unit = { _, _ -> }
    var onPeer: (String, Boolean) -> Unit = { _, _ -> }
    /** "connecting", "online", "reconnecting", or "failed" with [error] saying why. */
    @Volatile var state = "connecting"
    @Volatile var error = ""
    /** What the others need to join: the room code, or this device's address. */
    @Volatile var info = ""

    fun pump() {
        while (true) (events.poll() ?: break)()
    }

    protected fun msg(from: String, m: JsonObject) {
        events.add { onMessage(from, m) }
    }

    protected fun peer(id: String, joined: Boolean) {
        events.add { onPeer(id, joined) }
    }

    /**
     * Sends to one player, or to everyone if [to] is null. A guest's messages always go to the
     * host.
     */
    abstract fun send(to: String?, m: JsonObject)

    abstract fun close()

    /**
     * Host only: the ids of others who have this same room open. That happens when two players go
     * back to a battle at the same moment.
     */
    open fun rivals(): Set<String> = emptySet()
}

/** Nobody to reach: a battle set up on this device alone, against bots or passing it round. */
class HereRoom : Room(true, "here") {
    init {
        state = "online"
    }

    override fun send(to: String?, m: JsonObject) {}

    override fun close() {}
}

// ---------------------------------------------------------------- the local network

/** The host on a local network: listens for players and tells the network it is there. */
class LanHost(
    private val name: String,
    port: Int = Net.PORT,
    private val announce: Boolean = true,
    private val myId: String = "",
) : Room(true, "lan") {
    private class Conn(val socket: Socket) {
        val out: OutputStream = socket.getOutputStream()
        @Volatile var id = ""
    }

    private val conns = ConcurrentHashMap<String, Conn>()
    private var server: ServerSocket? = null
    @Volatile private var closed = false
    val port: Int

    init {
        var s: ServerSocket? = null
        var p = port
        while (s == null && p < port + 8) {
            s = runCatching { ServerSocket(p) }.getOrNull()
            if (s == null) p++
        }
        server = s
        this.port = p
        if (s == null) {
            state = "failed"
            error = "Could not open a port on this device."
        } else {
            state = "online"
            info = Net.localAddress() + if (p != Net.PORT) ":$p" else ""
            thread(isDaemon = true, name = "lan-accept") {
                while (!closed) {
                    val c = runCatching { s.accept() }.getOrNull() ?: break
                    thread(isDaemon = true, name = "lan-player") { serve(Conn(c)) }
                }
            }
            if (announce)
                thread(isDaemon = true, name = "lan-announce") {
                    runCatching {
                        DatagramSocket().use { d ->
                            d.broadcast = true
                            while (!closed) {
                                val b = "CMND1\t${name.take(24)}\t$p\t$myId".toByteArray()
                                for (a in targets()) runCatching {
                                    d.send(DatagramPacket(b, b.size, a, Net.PORT + 1))
                                }
                                Thread.sleep(1500)
                            }
                        }
                    }
                }
        }
    }

    private fun targets(): List<InetAddress> =
        runCatching {
                NetworkInterface.getNetworkInterfaces()
                    .toList()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.interfaceAddresses }
                    .mapNotNull { it.broadcast }
            }
            .getOrDefault(emptyList()) + InetAddress.getByName("255.255.255.255")

    private fun serve(c: Conn) {
        try {
            c.socket.tcpNoDelay = true
            val r = BufferedReader(InputStreamReader(c.socket.getInputStream(), Charsets.UTF_8))
            while (!closed) {
                val line = r.readLine() ?: break
                if (line.length > 2_000_000) break
                val m =
                    runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                if (c.id == "") {
                    val id = (m["id"] as? JsonPrimitive)?.content?.take(32) ?: break
                    conns.put(id, c)?.let { old -> runCatching { old.socket.close() } }
                    c.id = id
                    peer(id, true)
                } else msg(c.id, m)
            }
        } catch (_: Exception) {}
        runCatching { c.socket.close() }
        if (c.id != "" && conns.remove(c.id, c)) peer(c.id, false)
    }

    override fun send(to: String?, m: JsonObject) {
        val b = (m.toString() + "\n").toByteArray()
        for ((id, c) in conns) if (to == null || to == id)
            runCatching {
                synchronized(c) {
                    c.out.write(b)
                    c.out.flush()
                }
            }
    }

    override fun close() {
        closed = true
        runCatching { server?.close() }
        for (c in conns.values) runCatching { c.socket.close() }
    }
}

/**
 * A player joining a host on the local network by its address. With [hosts], the ids a battle's
 * players had, it is someone going back to that battle: the host may not have opened it yet, and
 * may have another address by now, so this keeps looking until the host is heard announcing itself
 * or answers at the old address.
 */
class LanGuest(
    private val address: String,
    private val myId: String,
    private val hosts: Set<String> = emptySet(),
) : Room(false, "lan") {
    @Volatile private var socket: Socket? = null
    @Volatile private var closed = false

    init {
        info = address
        thread(isDaemon = true, name = "lan-join") {
            try {
                val s = if (hosts.isEmpty()) dial(address) else seek() ?: return@thread
                s.tcpNoDelay = true
                socket = s
                send(
                    null,
                    buildJsonObject {
                        put("k", "id")
                        put("id", myId)
                    },
                )
                state = "online"
                peer("host", true)
                val r = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                while (!closed) {
                    val line = r.readLine() ?: break
                    runCatching { Json.parseToJsonElement(line).jsonObject }
                        .getOrNull()
                        ?.let { msg("host", it) }
                }
                if (!closed) {
                    state = "failed"
                    error = "The connection to the host was lost."
                    peer("host", false)
                }
            } catch (e: Exception) {
                if (!closed) {
                    state = "failed"
                    error = "Nobody answered at $address."
                    peer("host", false)
                }
            }
        }
    }

    private fun dial(a: String) =
        Socket().also {
            val at = a.trim().split(":")
            it.connect(InetSocketAddress(at[0], at.getOrNull(1)?.toIntOrNull() ?: Net.PORT), 5000)
        }

    private fun seek(): Socket? {
        val scan = LanScan()
        try {
            var n = 0
            while (!closed) {
                val at =
                    scan.list().firstOrNull { it.id in hosts }?.address
                        ?: address.takeIf { n % 3 == 1 }
                n++
                if (at != null)
                    runCatching { dial(at) }
                        .getOrNull()
                        ?.let {
                            info = at
                            return it
                        }
                Thread.sleep(1000)
            }
            return null
        } finally {
            scan.close()
        }
    }

    override fun send(to: String?, m: JsonObject) {
        val s = socket ?: return
        runCatching {
            synchronized(this) {
                s.getOutputStream().write((m.toString() + "\n").toByteArray())
                s.getOutputStream().flush()
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { socket?.close() }
    }
}

/** Listens for hosts announcing themselves on the local network. */
class LanScan {
    class Found(val address: String, val name: String, val at: Long, val id: String)

    private val found = ConcurrentHashMap<String, Found>()
    @Volatile private var closed = false
    private var socket: DatagramSocket? = null

    init {
        thread(isDaemon = true, name = "lan-scan") {
            runCatching {
                val d = DatagramSocket(null)
                d.reuseAddress = true
                d.bind(InetSocketAddress(Net.PORT + 1))
                socket = d
                val buf = ByteArray(256)
                while (!closed) {
                    val p = DatagramPacket(buf, buf.size)
                    d.receive(p)
                    val t = String(p.data, 0, p.length).split("\t")
                    if (t.size >= 3 && t[0] == "CMND1") {
                        val a =
                            p.address.hostAddress +
                                if (t[2] != Net.PORT.toString()) ":${t[2]}" else ""
                        found[a] =
                            Found(
                                a,
                                t[1].take(24),
                                System.currentTimeMillis(),
                                t.getOrElse(3) { "" },
                            )
                    }
                }
            }
        }
    }

    /** Hosts heard from in the last few seconds. */
    fun list(): List<Found> {
        val now = System.currentTimeMillis()
        found.values.removeIf { now - it.at > 5000 }
        return found.values.sortedBy { it.name }
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
    }
}

// ---------------------------------------------------------------- room codes

/** Just enough MQTT 3.1.1: connect, subscribe to one topic, publish, ping. Reconnects by itself. */
class Mqtt(
    private val relay: Relay,
    private val topic: String,
    private val clientId: String,
    private val onMsg: (ByteArray) -> Unit,
    private val onState: () -> Unit,
) {
    @Volatile
    var up = false
        private set

    @Volatile private var closed = false
    @Volatile private var out: OutputStream? = null
    @Volatile private var socket: Socket? = null

    init {
        thread(isDaemon = true, name = "relay-${relay.host}") {
            var tries = 0
            while (!closed) {
                val was = System.currentTimeMillis()
                runCatching { session() }
                if (up) {
                    up = false
                    onState()
                }
                runCatching { socket?.close() }
                if (System.currentTimeMillis() - was > 30_000) tries = 0
                if (!closed) Thread.sleep(minOf(15_000L, 1000L shl minOf(tries++, 4)))
            }
        }
    }

    private fun str(s: String): ByteArray {
        val b = s.toByteArray()
        return byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b
    }

    private fun packet(type: Int, body: ByteArray) {
        val o = out ?: return
        val head = java.io.ByteArrayOutputStream()
        head.write(type)
        var n = body.size
        do {
            var b = n % 128
            n /= 128
            if (n > 0) b = b or 128
            head.write(b)
        } while (n > 0)
        synchronized(this) {
            o.write(head.toByteArray() + body)
            o.flush()
        }
    }

    private fun session() {
        val plain = Socket()
        plain.connect(InetSocketAddress(relay.host, relay.port), 8000)
        val s =
            if (relay.tls)
                ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(
                        plain,
                        relay.host,
                        relay.port,
                        true,
                    ) as javax.net.ssl.SSLSocket)
                    .also { // and check that it really is that relay answering
                        val p = it.sslParameters
                        p.endpointIdentificationAlgorithm = "HTTPS"
                        it.sslParameters = p
                        it.soTimeout = 10_000
                        it.startHandshake()
                    }
            else plain
        socket = s
        s.soTimeout = 20_000
        s.tcpNoDelay = true
        out = s.getOutputStream()
        val inp = DataInputStream(s.getInputStream())
        packet(0x10, str("MQTT") + byteArrayOf(4, 2, 0, 60) + str(clientId))
        var quiet = 0
        while (!closed) {
            val first =
                try {
                    inp.readUnsignedByte()
                } catch (e: SocketTimeoutException) {
                    if (++quiet > 2) return
                    packet(0xc0, ByteArray(0))
                    continue
                }
            quiet = 0
            var n = 0
            var m = 1
            var c: Int
            do {
                c = inp.readUnsignedByte()
                n += (c and 127) * m
                m *= 128
            } while (c and 128 != 0)
            if (n > 2_000_000) return
            val d = ByteArray(n)
            inp.readFully(d)
            when (first shr 4) {
                2 -> {
                    if (d.size < 2 || d[1].toInt() != 0) return
                    packet(0x82, byteArrayOf(0, 1) + str(topic) + byteArrayOf(0))
                }
                9 -> {
                    up = true
                    onState()
                }
                3 -> {
                    val tl = ((d[0].toInt() and 255) shl 8) or (d[1].toInt() and 255)
                    val skip = 2 + tl + (if ((first shr 1) and 3 != 0) 2 else 0)
                    if (skip <= d.size) onMsg(d.copyOfRange(skip, d.size))
                }
            }
        }
    }

    fun publish(to: String, bytes: ByteArray) {
        if (up) runCatching { packet(0x30, str(to) + bytes) }
    }

    fun close() {
        closed = true
        runCatching { packet(0xe0, ByteArray(0)) }
        runCatching { socket?.close() }
    }
}

/**
 * A room reached by a six-character code, over the internet, with no server of our own: small
 * encrypted messages passed on by public relays. The code is the key, so the relays (and anyone
 * listening to them) see only noise. A turn is a few kilobytes, which is nothing to a relay.
 */
class CodeRoom(
    val code: String,
    host: Boolean,
    private val myId: String,
    relays: List<Relay> = Net.RELAYS,
) : Room(host, "code") {
    private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())

    private val key = SecretKeySpec(sha("countermand-key-$code"), "AES")
    private val hex = sha("countermand-room-$code").take(10).joinToString("") { "%02x".format(it) }
    private val inT = "cmand2/$hex/${if (host) "h" else "g"}"
    private val outT = "cmand2/$hex/${if (host) "g" else "h"}"
    private val rnd = SecureRandom()
    private var seq = 0
    private val seen = LinkedHashSet<String>()
    private val parts = HashMap<String, Array<String?>>()
    private val peers = ConcurrentHashMap<String, Long>()
    private val rivals = ConcurrentHashMap<String, Long>()
    @Volatile private var closed = false
    private val opened = System.currentTimeMillis()
    private val clients =
        relays.map { Mqtt(it, inT, "cm$myId${Net.newId().take(6)}", ::take, ::status) }

    init {
        info = code
        thread(isDaemon = true, name = "room-beat") {
            while (!closed) {
                Thread.sleep(3000)
                if (closed) break
                val now = System.currentTimeMillis()
                for ((id, at) in peers) if (now - at > 22_000 && peers.remove(id, at))
                    peer(id, false)
                send(null, buildJsonObject { put("k", "beat") })
                if (host)
                // to the others, and to anyone else hosting under this code
                publish(inT, null, buildJsonObject { put("k", "host") })
                rivals.values.removeIf { now - it > 10_000 }
                if (state == "connecting" && now - opened > 15_000) {
                    state = "failed"
                    error = "No relay server answered. Check the internet connection."
                }
            }
        }
    }

    private fun status() {
        if (closed) return
        val n = clients.count { it.up }
        state =
            if (n > 0) "online"
            else if (state == "connecting" || state == "failed") state else "reconnecting"
    }

    override fun rivals(): Set<String> = rivals.keys.toSet()

    override fun send(to: String?, m: JsonObject) = publish(outT, to, m)

    private fun publish(topic: String, to: String?, m: JsonObject) {
        val text = m.toString()
        val id = "$myId.${++seq}.${System.currentTimeMillis().toString(36)}"
        val size = 6000
        val n = maxOf(1, (text.length + size - 1) / size)
        for (i in 0 until n) {
            val body =
                buildJsonObject {
                        put("f", myId)
                        put("to", to ?: "")
                        put("id", id)
                        put("i", i)
                        put("n", n)
                        put("d", text.substring(i * size, minOf(text.length, (i + 1) * size)))
                    }
                    .toString()
                    .toByteArray()
            val iv = ByteArray(12).also(rnd::nextBytes)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val packet = iv + c.doFinal(body)
            for (cl in clients) cl.publish(topic, packet)
        }
    }

    /**
     * One piece from a relay. The same piece may arrive from several relays: the first copy counts.
     */
    private fun take(d: ByteArray) {
        val m =
            try {
                if (d.size < 28) return
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, d, 0, 12))
                Json.parseToJsonElement(String(c.doFinal(d, 12, d.size - 12))).jsonObject
            } catch (e: Exception) {
                return
            }
        val f = m["f"]!!.jsonPrimitive.content
        val to = m["to"]!!.jsonPrimitive.content
        val id = m["id"]!!.jsonPrimitive.content
        val i = m["i"]!!.jsonPrimitive.int
        val n = m["n"]!!.jsonPrimitive.int
        val whole: String
        synchronized(seen) {
            if (
                f == myId ||
                    (to != "" && to != myId) ||
                    n !in 1..200 ||
                    i !in 0 until n ||
                    !seen.add("$id/$i")
            )
                return
            if (seen.size > 4000) {
                val old = seen.iterator()
                repeat(2000) { _ ->
                    old.next()
                    old.remove()
                }
            }
            val p = parts.getOrPut(id) { arrayOfNulls(n) }
            if (p.size != n) return
            p[i] = m["d"]!!.jsonPrimitive.content
            if (p.any { it == null }) return
            parts.remove(id)
            whole = p.joinToString("")
        }
        val msg = runCatching { Json.parseToJsonElement(whole).jsonObject }.getOrNull() ?: return
        val k = (msg["k"] as? JsonPrimitive)?.content
        if (k == "host") {
            rivals[f] = System.currentTimeMillis()
            return
        }
        if (k == "bye") {
            if (peers.remove(f) != null) peer(f, false)
            return
        }
        if (peers.put(f, System.currentTimeMillis()) == null) peer(f, true)
        if (k != "beat") msg(f, msg)
    }

    override fun close() {
        if (closed) return
        send(null, buildJsonObject { put("k", "bye") })
        closed = true
        thread(isDaemon = true) {
            Thread.sleep(400)
            clients.forEach { it.close() }
        }
    }
}
