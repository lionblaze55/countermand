/*
 * The lessons, played by somebody who knows nothing: whatever the coach points at is pressed, and nothing else,
 * with the marker found where the screens draw it. All three have to be won that way. "slips" is a
 * clumsy player, who presses something else every few taps: the coach has to find the way back every time.
 *
 *   ./gradlew :desktop:run --args="lessons"
 *   ./gradlew :desktop:run --args="slips 3"    (another number, other slips)
 */
package io.github.lionblaze55.countermand.desktop

import androidx.compose.ui.geometry.Offset
import io.github.lionblaze55.countermand.core.game.LessonHud
import io.github.lionblaze55.countermand.core.game.Lessons
import io.github.lionblaze55.countermand.core.game.Mission
import io.github.lionblaze55.countermand.core.game.pointerDown
import io.github.lionblaze55.countermand.core.game.pointerMove
import io.github.lionblaze55.countermand.core.game.pointerUp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal fun lessons(walker: Walker) =
    with(walker) {
        start()
        step(12)
        nav.back()
        step(6)
        // somebody new is pointed to the lessons, and led from one to the next
        expect(
            "New here? Start with this",
            "the main menu does not point a newcomer to the lessons",
        )
        tap("How to play")
        expect("First orders", "the lessons are not on the page")
        shot("lessons")
        tap("Play", 0)
        for ((i, m) in Lessons.ALL.withIndex()) {
            follow(m, null)
            expect("You won", "lesson ${i + 1} has no end")
            shot("lesson-${i + 1}-won")
            val next = Lessons.ALL.getOrNull(i + 1)
            expect("Next: ${next?.name ?: "Twin Fords"}", "the end of a lesson does not lead on")
            if (next != null) tap("Next: ${next.name}")
        }
        check(game.opt.learned == 7) { "the lessons are not ticked off: ${game.opt.learned}" }
        tap("Main menu")
        menu()
        check(!sees("New here? Start with this")) { "a player who has learned is still new" }
        close()
    }

/**
 * The lessons once more, played badly: now and then something is pressed that was not asked for.
 */
internal fun slips(walker: Walker, seed: Int) =
    with(walker) {
        start()
        step(12)
        nav.back()
        step(6)
        for ((i, m) in Lessons.ALL.withIndex()) {
            tap("How to play")
            tapBeside(m.name, "Play")
            follow(m, Random(seed + i))
            tap("Main menu")
            menu()
        }
        close()
    }

/** Does what the coach says until the lesson is won; with [slips], not only that. */
private fun Walker.follow(m: Mission, slips: Random?) {
    until("the lesson '${m.name}' did not start") {
        nav.screen == "play" && game.hud.mission == m.name
    }
    step(10)
    var taps = 0
    var shown = -1
    while (game.hud.result == "") {
        if (!game.hud.planning) {
            // the turn plays out
            frames(1, 0.1f)
            continue
        }
        step(3)
        val l = game.hud.lesson ?: break
        check(++taps < 170) { "'${m.name}' goes round in circles at '${l.title}': ${l.say}" }
        if (slips != null && slips.nextInt(4) == 0) slip(slips)
        val now = settle()
        if (slips == null && now.at != shown) {
            shown = now.at
            shot("${m.id}-${(now.at + 1).toString().padStart(2, '0')}")
        }
        println(
            "  ${m.id} turn ${game.hud.turn} ${now.at + 1}/${now.of} ${now.title}: ${now.say} -> ${where(now)}"
        )
        press(now)
    }
    check(game.hud.result == "You won") { "'${m.name}' was lost by following its coach" }
    println(
        "${m.name}: won in ${game.hud.turn} turns and $taps taps" +
            if (slips != null) ", clumsily" else ""
    )
}

private fun where(l: LessonHud) =
    if (l.button != "") "[${l.button}]" else if (l.hand != "") "(${l.hand})" else "${l.x}, ${l.y}"

/** Waits until what the coach points at is there to be pressed, and the view is at rest. */
private fun Walker.settle(): LessonHud {
    var calm = 0
    var n = 0
    while (calm < 2) {
        val was = game.hud.lesson!! to nav.spot
        step(5)
        val l = game.hud.lesson!!
        val there =
            when {
                l.button != "" -> nav.spot?.let { it.first == l.button && shown(it.second) } == true
                l.hand != "" -> true
                else -> l.place != 0 && !nav.lost
            }
        if (there && nav.spot == was.second && near(l, was.first)) calm++ else calm = 0
        check(n++ < 100) {
            shot("lesson-stuck")
            "the coach points at nothing that is there: '${l.say}' ${where(l)}. On screen: ${screen()}"
        }
    }
    return game.hud.lesson!!
}

/** The same thing pointed at, in the same place but for the hovering of a drone. */
private fun near(a: LessonHud, b: LessonHud) =
    a.copy(x = b.x, y = b.y) == b && abs(a.x - b.x) < 0.01f && abs(a.y - b.y) < 0.01f

private fun Walker.press(l: LessonHud) {
    when {
        l.button != "" -> touch(nav.spot!!.second.center)
        l.hand != "" -> move(l.hand)
        else -> {
            val x = l.x * w
            val y = l.y * h
            check(nav.covers.values.none { it.contains(Offset(x, y)) }) {
                "a panel lies over what '${l.say}' points at"
            }
            board(x, y)
        }
    }
    step(2)
}

private fun Walker.board(x: Float, y: Float) {
    game.pointerDown(1, x, y)
    frames(1)
    game.pointerUp(1, x, y)
    frames(1)
}

/** The movement the hand on the screen shows. */
private fun Walker.move(how: String) {
    val cx = w * 0.62f
    val cy = h * 0.5f
    fun two(a: Float, r: Float, f: (Int, Float, Float) -> Unit) {
        f(1, cx + cos(a) * r, cy + sin(a) * r)
        f(2, cx - cos(a) * r, cy - sin(a) * r)
    }
    if (how == "drag") {
        game.pointerDown(1, cx, cy)
        for (i in 1..20) {
            game.pointerMove(1, cx - w * 0.3f * i / 20, cy)
            frames(1)
        }
        game.pointerUp(1, cx - w * 0.3f, cy)
    } else {
        val r = h * 0.15f
        two(0f, r) { i, x, y -> game.pointerDown(i, x, y) }
        for (i in 1..20) {
            if (how == "zoom") two(0f, r * (1 + i / 20f)) { k, x, y -> game.pointerMove(k, x, y) }
            else two(0.9f * i / 20, r) { k, x, y -> game.pointerMove(k, x, y) }
            frames(1)
        }
        two(if (how == "zoom") 0f else 0.9f, if (how == "zoom") 2 * r else r) { i, x, y ->
            game.pointerUp(i, x, y)
        }
    }
    step(12)
}

/** A slip: a tap somewhere on the board, or on a button that was not asked for. */
private fun Walker.slip(r: Random) {
    val name = listOf("", "", "Build", "Army", "Special", "Upgrade", "Vehicles")[r.nextInt(7)]
    val b = if (name != "") on(name) else null
    if (b != null) touch(b.second.center)
    else board(w * (0.4f + 0.5f * r.nextFloat()), h * (0.2f + 0.55f * r.nextFloat()))
    step(2)
}
