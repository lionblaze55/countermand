package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.net.Net
import java.io.File
import kotlinx.serialization.json.*

/**
 * A battle that can be gone back to, as the list shows it. [kind]: "bots", or "lan" or "code" for
 * multiplayer. [with] is who else is in it.
 */
data class Saved(
    val id: String,
    val kind: String,
    val name: String,
    val mapId: String,
    val turn: Int,
    val with: String,
    val at: Long,
)

/**
 * Every battle in progress, against bots and against people alike, one file each in [dir].
 *
 * A battle is the same every time it is worked out from the same start and the same orders, so that
 * is all a file holds: the first line says how the battle began, and every line after it is one
 * turn's orders. Playing a turn adds a line, so there is never a moment where a battle is not
 * saved. Opening one plays its lines again unseen. That only works by the rules it was played by,
 * so battles from a version with others (see [Net.RULES]) are cleared, and [expired] says how many
 * they were. What was planned for the turn after the last one is in a second file beside it.
 */
class Battles(private val dir: File) {
    private val heads = HashMap<String, JsonObject>()
    private var now = emptyList<Saved>()
    /** How many battles had to go because this version of the game has other rules. */
    var expired = 0
        private set

    init {
        dir.mkdirs()
        for (f in dir.listFiles().orEmpty()) if (f.extension == "battle")
            runCatching {
                val head = f.useLines { Json.parseToJsonElement(it.first()).jsonObject }
                if ((head["v"] as? JsonPrimitive)?.content != "${Net.RULES}") {
                    drop(f.nameWithoutExtension)
                    expired++
                } else
                    note(f.nameWithoutExtension, head, f.useLines { it.count() }, f.lastModified())
            }
    }

    private fun file(id: String) = File(dir, "$id.battle")

    private fun planFile(id: String) = File(dir, "$id.plan")

    /** What there is to go back to, the last one played first. */
    fun list(): List<Saved> = now

    private fun note(id: String, h: JsonObject, turn: Int, at: Long) {
        fun s(k: String) = (h[k] as? JsonPrimitive)?.content ?: ""
        heads[id] = h
        // a map somebody made travels in the file, so the battle outlives any change to that map
        val map =
            (h["mt"] as? JsonPrimitive)?.let { t ->
                MapText.read("u_net$id", t.content)!!.also(Data::register)
            } ?: Data.map(h["cfg"]!!.jsonObject["map"]!!.jsonPrimitive.content)
        val others =
            h["cfg"]!!
                .jsonObject["players"]!!
                .jsonArray
                .map { it.jsonObject }
                .filterIndexed { i, _ -> i.toString() != s("me") }
        val (people, bots) = others.partition { it["k"]!!.jsonPrimitive.content == "human" }
        val with =
            people.map { it["n"]!!.jsonPrimitive.content } +
                when (bots.size) {
                    0 -> emptyList()
                    1 -> listOf("a bot")
                    else -> listOf("${bots.size} bots")
                }
        now =
            (now.filter { it.id != id } +
                    Saved(
                        id,
                        s("kind"),
                        Campaign.MISSIONS.firstOrNull { it.id == s("mission") }?.name ?: map.name,
                        map.id,
                        turn,
                        if (with.size < 2) with.joinToString()
                        else with.dropLast(1).joinToString() + " and " + with.last(),
                        at,
                    ))
                .sortedByDescending { it.at }
    }

    /** Writes a battle down from its beginning, with the turns played so far. */
    fun start(id: String, head: JsonObject, turns: List<JsonObject> = emptyList()) {
        runCatching {
            file(id).writeText((listOf(head) + turns).joinToString("\n", postfix = "\n"))
            note(id, head, turns.size + 1, System.currentTimeMillis())
        }
    }

    /** One more turn was played. */
    fun add(id: String, turn: JsonObject) {
        val was = now.firstOrNull { it.id == id } ?: return
        runCatching { file(id).appendText("$turn\n") }
        planFile(id).delete()
        now =
            listOf(was.copy(turn = was.turn + 1, at = System.currentTimeMillis())) +
                now.filter { it.id != id }
    }

    /**
     * How a battle began and every turn since. A line cut short by the game being killed as it was
     * written is left out: that turn is simply planned again.
     */
    fun read(id: String): Pair<JsonObject, List<JsonObject>>? {
        val h = heads[id] ?: return null
        val lines = runCatching { file(id).readLines() }.getOrNull() ?: return null
        val turns = ArrayList<JsonObject>()
        for (l in lines.drop(1)) turns.add(
            runCatching { Json.parseToJsonElement(l).jsonObject }.getOrNull() ?: break
        )
        // the cut line has to leave the file too, or the next turn is written onto the end of it
        // and lost with it
        if (turns.size < lines.size - 1)
            runCatching {
                file(id).writeText(lines.take(turns.size + 1).joinToString("\n", postfix = "\n"))
            }
        return h to turns
    }

    /** Keeps the orders planned for the coming turn, or null if there are none. */
    fun plan(id: String, orders: JsonObject?) {
        if (id !in heads) return
        if (orders == null) planFile(id).delete()
        else runCatching { planFile(id).writeText("$orders") }
    }

    /** The orders that were planned when the battle was left. */
    fun plan(id: String): JsonObject? =
        runCatching { Json.parseToJsonElement(planFile(id).readText()).jsonObject }.getOrNull()

    fun drop(id: String) {
        file(id).delete()
        planFile(id).delete()
        heads.remove(id)
        now = now.filter { it.id != id }
    }
}
