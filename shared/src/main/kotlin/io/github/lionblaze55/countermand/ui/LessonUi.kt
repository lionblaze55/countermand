/*
 * What a lesson adds to the battle screen: the coach's panel, the marker on whatever has to be pressed next, and
 * the hand that shows how the view is moved. What the coach says and points at is worked out in core/game/Lesson.kt.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import io.github.lionblaze55.countermand.core.game.LessonHud
import io.github.lionblaze55.countermand.core.game.showMe
import io.github.lionblaze55.countermand.core.game.skipStep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

/** The button the coach of a lesson points at, by name, or "". */
internal val LocalPoint = compositionLocalOf { "" }

/** Whether the player has a mouse, and is told things that way. */
internal val LocalMouse = compositionLocalOf { false }

/**
 * Names a button for the coach. While that points at it, the button says where it is, and is
 * brought into view if it is in a list.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.spot(id: String): Modifier {
    val nav = LocalNav.current
    if (nav == null || id == "" || LocalPoint.current != id) return this
    val here = remember { BringIntoViewRequester() }
    LaunchedEffect(id) { here.bringIntoView() }
    DisposableEffect(id) { onDispose { if (nav.spot?.first == id) nav.spot = null } }
    return bringIntoViewRequester(here).onGloballyPositioned { nav.spot = id to it.boundsInRoot() }
}

/** A panel that hides the board behind it: what the coach points at is moved clear of it. */
@Composable
internal fun Modifier.cover(id: String): Modifier {
    val nav = LocalNav.current ?: return this
    DisposableEffect(id) { onDispose { nav.covers -= id } }
    return onGloballyPositioned { nav.covers[id] = it.boundsInRoot() }
}

/** The coach: which step this is, the one thing to do next, and how far along the lesson is. */
@Composable
internal fun Coach(host: Host, l: LessonHud, mouse: Boolean, modifier: Modifier) {
    // a step that was just done is celebrated for a moment
    var was by remember { mutableStateOf(l.at) }
    var cheer by remember { mutableStateOf(false) }
    LaunchedEffect(l.at) {
        if (l.at > was) {
            was = l.at
            cheer = true
            delay(900)
            cheer = false
        }
        was = l.at
    }
    val c = LocalAccent.current
    val nav = LocalNav.current
    Column(
        modifier
            .cover("coach")
            .width(284.dp)
            .panel(Look.shape)
            .then(if (cheer) Modifier.border(2.dp, Look.Ok, Look.shape) else Modifier)
            .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 12.dp)
    ) {
        // (always the same height: a panel that grew with its button could cover what it points at)
        Row(
            Modifier.fillMaxWidth().height(44.dp),
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Txt(
                if (cheer) "Well done" else l.title,
                Type.Body,
                if (cheer) Look.Ok else c,
                bold = true,
                lines = 1,
            )
            Txt(
                "${l.at + 1} of ${l.of}",
                Type.Small,
                Look.Dim,
                lines = 1,
                modifier = Modifier.weight(1f),
            )
            if (l.skip) QuietBtn("Skip") { host.game { it.skipStep() } }
            else if (nav?.lost == true) QuietBtn("Show me", c) { nav.lookFor++ }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 9.dp), Arrangement.spacedBy(3.dp)) {
            for (i in 0 until l.of) Box(
                Modifier.weight(1f)
                    .height(4.dp)
                    .clip(Look.small)
                    .background(if (i < l.at) Look.Ok else if (i == l.at) c else Look.Line)
            )
        }
        Txt(if (mouse) l.mouse else l.say, 15f, lineHeight = 1.3f)
    }
}

/**
 * The marker: a ring that pulses round the button or the place to press, with a fingertip that taps
 * there; or fingertips that show a movement. It only draws, and lets every touch through.
 */
@Composable
internal fun Pointer(host: Host, l: LessonHud, mouse: Boolean) {
    val nav = LocalNav.current ?: return
    KeepInSight(host, nav, l)
    val spot = nav.spot?.takeIf { it.first == l.button && l.button != "" }?.second
    if (spot == null && l.x < 0 && (l.hand == "" || mouse)) return
    val beat by
        rememberInfiniteTransition()
            .animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)))
    val slow by
        rememberInfiniteTransition()
            .animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing)))
    Canvas(Modifier.fillMaxSize()) {
        when {
            spot != null -> {
                ring(spot, beat)
                finger(
                    spot.center +
                        Offset(spot.width.coerceAtMost(120.dp.toPx()) * 0.22f, spot.height * 0.2f),
                    beat,
                )
            }
            l.button != "" -> {}
            l.hand != "" -> gesture(l.hand, slow)
            l.x in 0f..1f && l.y in 0f..1f -> {
                val at = Offset(size.width * l.x, size.height * l.y)
                val r = 27.dp.toPx()
                ring(Rect(at - Offset(r, r * 0.8f), Size(2 * r, 1.6f * r)), beat, true)
                finger(at, beat)
            }
        }
    }
}

/**
 * Moves the board once when what the coach points at is off the screen or under a panel. After that
 * the view is the player's own, and a button on the coach's panel does it again.
 */
@Composable
private fun KeepInSight(host: Host, nav: Nav, l: LessonHud) {
    var size by remember { mutableStateOf(Size.Zero) }
    Box(Modifier.fillMaxSize().onSizeChanged { size = it.toSize() })
    val dp = LocalDensity.current.density
    val bars = 62 * dp
    // how much room there is round a place, before an edge, the buttons along it or a panel
    fun room(p: Offset) =
        nav.covers.values.fold(
            minOf(minOf(p.x, size.width - p.x), minOf(p.y, size.height - p.y) - bars)
        ) { least, r ->
            val dx = maxOf(r.left - p.x, p.x - r.right)
            val dy = maxOf(r.top - p.y, p.y - r.bottom)
            minOf(least, maxOf(dx, dy))
        }
    val lost = l.place != 0 && room(Offset(l.x * size.width, l.y * size.height)) < 16 * dp
    SideEffect { nav.lost = lost }
    val now by rememberUpdatedState(lost)
    LaunchedEffect(l.place, nav.covers.keys.toSet(), nav.lookFor) {
        // a few looks: a panel that has just opened is still finding its place, and the view may
        // still be on its way somewhere
        for (wait in listOf(120L, 500L, 500L)) {
            // (counted in frames drawn, as the view moves with them)
            val from = withFrameMillis { it }
            while (withFrameMillis { it } < from + wait) {}
            if (!now) continue
            // the place nearest to the middle that has enough room, or the one that has most
            val mid = Offset(size.width / 2, size.height / 2)
            val best =
                (1..31)
                    .flatMap { i ->
                        (1..17).map { Offset(size.width * i / 32, size.height * it / 18) }
                    }
                    .maxBy { room(it).coerceAtMost(60 * dp) - (it - mid).getDistance() / 50 }
            host.game { it.showMe(best.x / size.width, best.y / size.height) }
        }
    }
}

private val Mark = Color(0xFFFFC857)

/** A steady outline, and one that grows out of it and fades. */
private fun DrawScope.ring(r: Rect, beat: Float, round: Boolean = false) {
    fun line(by: Float, alpha: Float, wide: Float) {
        val b = r.inflate(by)
        val k = if (round) b.height / 2 else 9.dp.toPx() + by
        drawRoundRect(
            Mark.copy(alpha = alpha),
            b.topLeft,
            b.size,
            CornerRadius(if (round) b.width / 2 else k, k),
            Stroke(wide),
        )
    }
    line(3.dp.toPx(), 1f, 3.dp.toPx())
    line(3.dp.toPx() + 15.dp.toPx() * beat, 0.8f * (1 - beat), 2.5.dp.toPx())
}

/** A fingertip that comes down on a place and lifts off again. */
private fun DrawScope.finger(at: Offset, beat: Float) {
    // down for the first third of the beat
    val up = if (beat < 0.15f) 1 - beat / 0.15f else if (beat < 0.4f) 0f else (beat - 0.4f) / 0.6f
    tip(at + Offset(7.dp.toPx(), 9.dp.toPx()) * up, 1f - 0.25f * up)
}

private fun DrawScope.tip(at: Offset, press: Float) {
    val r = 11.dp.toPx() * (1.35f - 0.35f * press)
    drawCircle(Color.White.copy(alpha = 0.28f + 0.3f * press), r, at)
    drawCircle(Color.White.copy(alpha = 0.95f), r, at, style = Stroke(2.dp.toPx()))
}

/** Fingertips that drag the board, spread and close, or turn round each other. */
private fun DrawScope.gesture(move: String, t: Float) {
    val mid = Offset(size.width * 0.62f, size.height * 0.5f)
    val far = 62.dp.toPx()
    // there and back, slowest at the ends
    val s = sin(t * 2 * PI).toFloat()
    fun trail(a: Offset, b: Offset) = drawLine(Mark.copy(alpha = 0.55f), a, b, 3.dp.toPx())
    when (move) {
        "drag" -> {
            trail(mid - Offset(far, 0f), mid + Offset(far, 0f))
            tip(mid + Offset(far * s, 0f), 1f)
        }
        "zoom" -> {
            val d = Offset(0.8f, -0.6f)
            val k = far * (0.65f + 0.4f * s)
            trail(mid - d * far * 1.05f, mid + d * far * 1.05f)
            tip(mid + d * k, 1f)
            tip(mid - d * k, 1f)
        }
        else -> {
            val a = 0.9f * s
            val d = Offset(cos(a), sin(a)) * far
            drawCircle(Mark.copy(alpha = 0.55f), far, mid, style = Stroke(3.dp.toPx()))
            tip(mid + d, 1f)
            tip(mid - d, 1f)
        }
    }
}
