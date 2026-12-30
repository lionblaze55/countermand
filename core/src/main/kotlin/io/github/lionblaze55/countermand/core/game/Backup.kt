package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.MapText
import java.io.File
import kotlinx.serialization.json.*

/**
 * Everything the game keeps on a device, as one piece of text: settings, battles in progress, the
 * player's maps, their name and how far they are in the campaign.
 */
object Backup {
    private fun kept(name: String) =
        name == "options.json" ||
            (name.startsWith("battles/") &&
                name.endsWith(".battle") &&
                name.count { it == '/' } == 1 &&
                ".." !in name)

    fun pack(dir: File, player: String, cleared: Int): String =
        buildJsonObject {
                put("countermand", 1)
                put("name", player)
                put("cleared", cleared)
                put("maps", JsonArray(Data.own().map { JsonPrimitive(MapText.text(it)) }))
                put(
                    "files",
                    buildJsonObject {
                        for (f in
                            listOf(File(dir, "options.json")) +
                                File(dir, "battles").listFiles().orEmpty()) {
                            val n = f.relativeTo(dir).path.replace(File.separatorChar, '/')
                            if (f.isFile && kept(n)) put(n, f.readText())
                        }
                    },
                )
            }
            .toString()

    /** Whether a text is a backup at all. */
    fun isOne(text: String) =
        runCatching { "countermand" in (Json.parseToJsonElement(text) as JsonObject) }
            .getOrDefault(false)

    /** What was in a backup besides the files, which are put in their place. */
    class Found(val name: String, val cleared: Int, val maps: Int)

    /**
     * Puts a backup back: battles and maps are added to what is there, settings are replaced. Null
     * if the text is not a backup, and then nothing is touched.
     */
    fun unpack(text: String, dir: File, store: MapStore?): Found? {
        val j =
            runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return null
        if ("countermand" !in j) return null
        val files = (j["files"] as? JsonObject)?.filterKeys(::kept) ?: return null
        File(dir, "battles").mkdirs()
        for ((n, t) in files) (t as? JsonPrimitive)?.let { File(dir, n).writeText(it.content) }
        // a map that is there already, tile for tile, is not added again
        val have = Data.own().map { MapText.text(it) }.toSet()
        val maps =
            (j["maps"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content }
                ?.filter { it !in have }
                ?.mapNotNull { store?.add(it) } ?: emptyList()
        maps.forEach(Data::register)
        return Found(
            (j["name"] as? JsonPrimitive)?.content?.take(12) ?: "",
            ((j["cleared"] as? JsonPrimitive)?.intOrNull ?: 0).coerceIn(0, Campaign.MISSIONS.size),
            maps.size,
        )
    }
}
