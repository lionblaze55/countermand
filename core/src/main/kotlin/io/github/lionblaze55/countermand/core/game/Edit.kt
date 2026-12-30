package io.github.lionblaze55.countermand.core.game

import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.MapText
import io.github.lionblaze55.countermand.core.sim.Hex

/**
 * Something being made in one of the two editors: a map ([MapEdit]) or a scenario ([SceneEdit]).
 * This is what they have in common: a name, what a finger does, taking back, and being kept as a
 * map's text.
 */
abstract class Edit(var name: String, val w: Int, val h: Int) {
    /**
     * While on, whatever is placed is placed on the opposite side of the map too, so both sides get
     * the same.
     */
    var mirror = false
    var changed = false
        protected set

    /** Why the last tap changed nothing, or "". */
    var refused = ""
        protected set

    /** The file it was opened from or saved in ([MapStore]), or "" for something new. */
    var file = ""

    private val history = ArrayList<Any>()

    /** Everything that [undo] brings back, and bringing it back. */
    protected abstract fun keep(): Any

    protected abstract fun put(back: Any)

    /** Whether a finger changes something, instead of moving the view. */
    abstract val paints: Boolean

    /** Does what a finger on this tile does. False if that changed nothing. */
    abstract fun paint(x: Int, y: Int): Boolean

    /** The teams of the sides, for showing them in different colours. */
    abstract fun teams(): List<Int>

    /** What stops this from being played, in plain words. Empty when it is ready. */
    abstract fun problems(): List<String>

    abstract fun map(id: String = Data.EDIT): GameMap

    /** The same without anything that would happen on it: what the editor shows. */
    fun board(): GameMap = map().let { if (it.plot == null) it else it.with(plot = null) }

    open fun text() = MapText.text(map())

    val canUndo
        get() = history.isNotEmpty()

    /**
     * Call before a stroke (a tap, or a finger dragged over several tiles), so that undo takes back
     * the whole stroke.
     */
    fun stroke() {
        refused = ""
        history.add(keep())
        if (history.size > 80) history.removeAt(0)
    }

    fun undo(): Boolean {
        put(history.removeLastOrNull() ?: return false)
        changed = true
        return true
    }

    /**
     * Takes back a stroke that did nothing, leaving everything as it is, and why it was refused.
     */
    fun takeBack() {
        val why = refused
        val was = changed
        undo()
        changed = was
        refused = why
    }

    fun saved() {
        changed = false
    }

    /** It is not what is saved, even with nothing to take back. */
    fun unsaved() {
        changed = true
    }

    fun inside(x: Int, y: Int) = x in 0 until w && y in 0 until h

    /** The tile straight across the middle of the map from this one. */
    fun opposite(x: Int, y: Int): IntArray {
        val mx = Hex.planeX((w - 1) / 2, (h - 1) / 2)
        val my = Hex.planeY((h - 1) / 2)
        return Hex.fromPlane(2 * mx - Hex.planeX(x, y), 2 * my - Hex.planeY(y))
    }
}
