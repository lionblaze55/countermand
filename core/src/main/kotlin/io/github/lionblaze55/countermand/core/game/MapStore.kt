package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.MapText
import java.io.File

/** Where the player's own maps and scenarios are kept: one text file each. */
class MapStore(private val dir: File) {
    private fun file(name: String) =
        File(
            dir,
            name
                .lowercase()
                .map { if (it.isLetterOrDigit()) it else '-' }
                .joinToString("")
                .trim('-')
                .ifEmpty { "map" } + ".map",
        )

    /** Every saved map, read and ready, by name. Files that are not maps are skipped. */
    fun all(): List<GameMap> =
        (dir.listFiles { f -> f.name.endsWith(".map") } ?: emptyArray())
            .sortedBy { it.name }
            .mapNotNull { f ->
                runCatching { MapText.read("u_" + f.name.removeSuffix(".map"), f.readText()) }
                    .getOrNull()
            }

    /**
     * Saves what is being made in its own file. Under a name another map has already it gets a
     * number, so that nothing is ever written over but itself.
     */
    fun save(e: Edit): GameMap {
        dir.mkdirs()
        if (file(e.name).let { it.exists() && it.name != e.file }) e.name = freeName(e.name)
        val f = file(e.name)
        f.writeText(e.text())
        e.file = f.name
        e.saved()
        return MapText.read("u_" + f.name.removeSuffix(".map"), f.readText())!!
    }

    /** The file a saved map is in. */
    fun fileOf(m: GameMap) = m.id.removePrefix("u_") + ".map"

    fun delete(m: GameMap) {
        File(dir, fileOf(m)).delete()
    }

    /**
     * Takes in a map or scenario that came from somewhere else as text (see [MapText.text]): kept
     * under its own name, or that name with a number if one of the player's maps has it already.
     * Null if the text is not a map.
     */
    fun add(text: String): GameMap? {
        val m = MapText.read("u_in", text.replace("\r", "").trim()) ?: return null
        val name = freeName(m.name.ifBlank { "Map" })
        dir.mkdirs()
        val f = file(name)
        f.writeText(MapText.text(m.with(name = name)))
        return MapText.read("u_" + f.name.removeSuffix(".map"), f.readText())
    }

    /**
     * A name no saved map has yet: "My map", "My map 2", ... Names that would share a file ("Map 1"
     * and "map-1") count as the same.
     */
    fun freeName(base: String = "My map"): String =
        (sequenceOf(base) + generateSequence(2) { it + 1 }.map { "$base $it" }).first {
            !file(it).exists()
        }
}
