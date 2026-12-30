package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.MapText
import java.io.File

/**
 * Work in an editor that was not saved when the game was closed, or cleared away by the system in
 * the background. It is kept in one file in [dir], and the editor's list offers to go on with it.
 */
class Unsaved(dir: File) {
    private val at = File(dir, "unsaved.map")
    /** Whether what is in the file is what is being made now, and not left from an earlier day. */
    private var own = false

    /** Writes down what is being made, if anything about it is not saved. */
    fun keep(e: Edit) {
        if (!e.changed) return
        // the land of a scenario goes with the scenario, as soon as it is fit to be used
        val of =
            (e as? MapEdit)?.scene?.let { s ->
                SceneEdit(s.map()).also {
                    it.file = s.file
                    if (e.problems().isEmpty()) it.onLand(e)
                }
            } ?: e
        runCatching {
            at.writeText("${of.file}\n${of.text()}")
            own = true
        }
    }

    /** What was left, to go on with, or null. */
    fun left(): Edit? =
        runCatching {
                val (file, text) = at.readText().split("\n", limit = 2)
                val m = MapText.read("u_in", text)!!
                (if (m.plot != null) SceneEdit(m) else MapEdit.from(m)).also {
                    it.file = file
                    it.unsaved()
                }
            }
            .getOrNull()

    /** What was being made is saved, or was closed by the player. */
    fun done() {
        if (own) clear()
    }

    /** It is being gone on with, or not wanted. */
    fun clear() {
        at.delete()
        own = false
    }
}
