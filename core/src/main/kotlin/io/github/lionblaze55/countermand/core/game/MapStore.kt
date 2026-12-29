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

    fun save(e: Edit): GameMap {
        dir.mkdirs()
        val f = file(e.name)
        f.writeText(e.text())
        e.saved()
        return MapText.read("u_" + f.name.removeSuffix(".map"), f.readText())!!
    }

    fun delete(m: GameMap) {
        File(dir, m.id.removePrefix("u_") + ".map").delete()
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

    /** A name no saved map has yet: "My map", "My map 2", ... */
    fun freeName(base: String = "My map"): String {
        val taken = all().map { it.name.lowercase() }.toSet()
        if (base.lowercase() !in taken) return base
        var n = 2
        while ("$base $n".lowercase() in taken) n++
        return "$base $n"
    }
}
