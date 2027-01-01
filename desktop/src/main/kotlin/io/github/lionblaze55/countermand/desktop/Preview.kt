// The game checked on a computer without a phone: the real game code, fingers included, drawn
// off-screen. Pictures land in desktop/out/.
//   ./gradlew :desktop:run                          (everything, about half an hour)
//   ./gradlew :desktop:run --args="editor saves"    (only these; docs/Development.md has the list)
package io.github.lionblaze55.countermand.desktop

import io.github.lionblaze55.countermand.core.game.takeOver
import io.github.lionblaze55.countermand.desk.MainThread

/** What runs when nothing is asked for in particular, in this order. */
private val CHECKS =
    linkedMapOf<String, Bench.() -> Unit>(
        "pictures" to Bench::pictures,
        "sounds" to Bench::sounds,
        "menus" to Bench::menus,
        "view" to Bench::view,
        "battle" to Bench::battle,
        "editor" to Bench::editor,
        "scenario" to Bench::scenario,
        "rooms" to Bench::rooms,
        "saves" to Bench::saves,
        "orders" to Bench::orders,
        "device" to Bench::device,
        "planning" to Bench::planning,
        "allies" to Bench::allies,
        "endings" to Bench::endings,
        "walk" to { walk(Walker(this)) },
        "scenes" to { walkScenes(Walker(this)) },
        "lessons" to { lessons(Walker(this)) },
    )

/** Runs on its own, with a word or a number after its name. */
private val ALONE =
    mapOf<String, (List<String>) -> Unit>(
        "screens" to { run("screens", Bench::screens) },
        "monkey" to { a -> run("monkey") { monkey(this, a.number(0) ?: 1500, a.number(1) ?: 1) } },
        "slips" to { a -> run("slips") { slips(Walker(this), a.number(0) ?: 1) } },
        "duo" to { a -> duo(a.number(0) ?: 14) },
        "look" to ::look,
        "leak" to { leak() },
        "film" to ::film,
    )

private fun List<String>.number(i: Int) = getOrNull(i)?.toIntOrNull()

private val screen by lazy { Headless((wDp * DENSITY).toInt(), (hDp * DENSITY).toInt()) }

private fun run(name: String, check: Bench.() -> Unit) {
    val began = System.nanoTime()
    val bench = Bench(screen)
    bench.check()
    bench.close()
    println("$name: ok (${(System.nanoTime() - began) / 1_000_000_000} s)")
}

fun main(args: Array<String>) {
    MainThread.takeOver()
    val alone = ALONE[args.firstOrNull()]
    if (alone != null) {
        alone(args.drop(1))
        return
    }
    for (a in args) require(a in CHECKS) {
        "There is no check called '$a'. There are: ${(CHECKS.keys + ALONE.keys).joinToString()}"
    }
    for ((name, check) in CHECKS) if (args.isEmpty() || name in args) run(name, check)
}
