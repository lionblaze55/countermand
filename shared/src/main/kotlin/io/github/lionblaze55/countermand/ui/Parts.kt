/*
 * The parts every menu is built from: the panel itself, and the few kinds of control that go in it.
 *
 * A panel has one row at the top that never scrolls (what it is, its tabs, and a way out), one at the bottom
 * that never scrolls (a line saying where things stand, and the one button that goes ahead), and between them
 * whatever the panel is for, which scrolls only if the screen is too short. A tap outside the panel closes it.
 *
 * Text comes in a few sizes that are far enough apart to tell a title from a label from a note at a glance,
 * and bold is kept for titles, for what is chosen and for the button that goes ahead.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lionblaze55.countermand.core.data.Data
import io.github.lionblaze55.countermand.core.data.GameMap
import io.github.lionblaze55.countermand.core.data.Tile
import io.github.lionblaze55.countermand.core.game.Dot
import io.github.lionblaze55.countermand.core.game.Hud
import io.github.lionblaze55.countermand.core.gfx.Terrain
import io.github.lionblaze55.countermand.core.sim.Hex
import kotlin.math.min
import kotlinx.coroutines.launch

/** The sizes text comes in. */
object Type {
    const val Game = 40f
    const val Title = 21f
    const val Head = 16f
    const val Body = 14.5f
    const val Small = 12.5f
    const val Tiny = 12f
}

/**
 * A panel in the middle of a dimmed screen.
 *
 * The top row holds [title] (or [head], for something other than a line of text), the [tabs] if
 * there are any, whatever [top] adds on the right, and a close button. [pinned] stays in view under
 * it. The bottom row holds [note] on the left and [footer]'s buttons on the right. [onDismiss] is
 * what closing does: the close button and a tap anywhere outside the panel both call it. Give null
 * for a panel that must be answered. A panel that was opened from another one has [onBack], which
 * goes back to that one. The device's Back does the same as those; [backKey] is for a panel where
 * it means something else. In one that must be answered it does nothing.
 */
@Composable
internal fun Sheet(
    width: Int = 700,
    onDismiss: (() -> Unit)?,
    title: String = "",
    tabs: List<String> = emptyList(),
    tab: String = "",
    onTab: (String) -> Unit = {},
    head: (@Composable RowScope.() -> Unit)? = null,
    top: (@Composable RowScope.() -> Unit)? = null,
    pinned: (@Composable ColumnScope.() -> Unit)? = null,
    note: String = "",
    noteColor: Color = Look.Dim,
    footer: (@Composable RowScope.() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    backKey: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    OnBack(backKey ?: onBack ?: onDismiss ?: {})
    Box(
        Modifier.fillMaxSize()
            .background(Color(0xB305080C))
            .clickable(remember { MutableInteractionSource() }, null) { onDismiss?.invoke() }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        Alignment.Center,
    ) {
        // the panel takes its own taps, so only one that misses it closes it
        Column(
            Modifier.widthIn(max = width.dp)
                .panel(Look.shape, Look.Sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(start = 18.dp, top = 10.dp, end = 18.dp, bottom = 12.dp),
            Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 40.dp),
                Arrangement.spacedBy(14.dp),
                Alignment.CenterVertically,
            ) {
                if (onBack != null)
                    IconBtn(Icons.BACK, "Back", size = 46.dp, glyph = 20.dp) { onBack() }
                if (head != null) head() else Txt(title, Type.Title, bold = true, lines = 1)
                if (tabs.isNotEmpty()) Choice(tabs.map { it to it }, tab, set = onTab)
                Row(
                    Modifier.weight(1f),
                    Arrangement.spacedBy(8.dp, Alignment.End),
                    Alignment.CenterVertically,
                ) {
                    top?.invoke(this)
                }
                if (onDismiss != null)
                    IconBtn(Icons.X, "Close", key = "Esc", size = 46.dp, glyph = 18.dp) {
                        onDismiss()
                    }
            }
            if (pinned != null)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = pinned)
            ScrollList(Modifier.weight(1f, fill = false), 8.dp, content)
            if (footer != null || note != "")
                Row(
                    Modifier.fillMaxWidth(),
                    Arrangement.spacedBy(9.dp, Alignment.End),
                    Alignment.CenterVertically,
                ) {
                    if (note != "")
                        Txt(
                            note,
                            Type.Small,
                            noteColor,
                            lineHeight = 1.3f,
                            modifier = Modifier.weight(1f),
                        )
                    footer?.invoke(this)
                }
        }
    }
}

/**
 * A list that scrolls when it is too long. One that ends where its panel does would look complete,
 * so it fades out at the bottom, with an arrow, while there is more.
 */
@Composable
internal fun ScrollList(modifier: Modifier, gap: Dp, content: @Composable ColumnScope.() -> Unit) {
    val at = rememberScrollState()
    Box(modifier) {
        Column(Modifier.verticalScroll(at), Arrangement.spacedBy(gap), content = content)
        if (at.canScrollForward)
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(24.dp)
                    .background(
                        Brush.verticalGradient(listOf(Look.Sheet.copy(alpha = 0f), Look.Sheet))
                    ),
                Alignment.BottomCenter,
            ) {
                Canvas(Modifier.size(20.dp, 11.dp)) {
                    val low = size.height * 0.8f
                    for (x in listOf(0.1f, 0.9f)) drawLine(
                        Look.Ink,
                        Offset(size.width * x, size.height * 0.15f),
                        Offset(size.width / 2, low),
                        2.5.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
            }
    }
}

/**
 * One line of a list or of a choice between things to do: what it is, a note under it, and its
 * buttons on the right.
 */
@Composable
internal fun Line(
    title: String,
    note: String,
    lead: (@Composable () -> Unit)? = null,
    buttons: @Composable RowScope.() -> Unit,
) =
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        if (lead != null) lead()
        Column(Modifier.weight(1f)) {
            Txt(title, Type.Head, bold = true, lines = 1)
            if (note != "") Txt(note, Type.Small, Look.Dim, lines = 1)
        }
        buttons()
    }

/** A button for something that can't be taken back: the first tap asks, the second does it. */
@Composable
internal fun SureBtn(text: String, again: String, asked: (Boolean) -> Unit = {}, act: () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    QuietBtn(if (sure) again else text, if (sure) Look.Bad else Look.Dim) {
        if (sure) act()
        else {
            sure = true
            asked(true)
        }
    }
}

/**
 * One choice out of a few, side by side in one strip: the chosen one is lit. Tabs are this too.
 * Without [set] it can only be read.
 */
@Composable
fun <T> Choice(
    options: List<Pair<T, String>>,
    now: T,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    set: ((T) -> Unit)?,
) {
    if (set == null) {
        Box(modifier.height(height), Alignment.CenterStart) {
            Txt(
                options.firstOrNull { it.first == now }?.second ?: "$now",
                Type.Head,
                bold = true,
                lines = 1,
            )
        }
        return
    }
    val c = LocalAccent.current
    val play = LocalSound.current
    Row(modifier.height(height).clip(Look.small).border(1.dp, Look.Line, Look.small)) {
        options.forEachIndexed { i, (v, name) ->
            val on = v == now
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Look.Line))
            Box(
                Modifier.fillMaxHeight()
                    .widthIn(min = 50.dp)
                    .background(if (on) c.copy(alpha = 0.26f) else Color.Transparent)
                    .clickable {
                        play("click")
                        set(v)
                    }
                    .padding(horizontal = 13.dp),
                Alignment.Center,
            ) {
                Txt(name, 14f, if (on) Color.White else Look.Dim, bold = on, lines = 1)
            }
        }
    }
}

/**
 * A number to turn up and down with a button on either side, through [steps] of sizes that make
 * sense. [say] is how it reads.
 */
@Composable
fun Stepper(now: Int, steps: List<Int>, say: (Int) -> String = { "$it" }, set: (Int) -> Unit) {
    val down = steps.lastOrNull { it < now }
    val up = steps.firstOrNull { it > now }
    val play = LocalSound.current
    @Composable
    fun end(sign: String, to: Int?) =
        Box(
            Modifier.size(46.dp, 44.dp)
                .background(if (to == null) Color.Transparent else Look.Button)
                .clickable(enabled = to != null) {
                    play("click")
                    set(to!!)
                },
            Alignment.Center,
        ) {
            Txt(
                sign,
                20f,
                if (to == null) Color(0xFF55677A) else Look.Ink,
                bold = true,
                lineHeight = 1f,
            )
        }
    Row(
        Modifier.height(44.dp).clip(Look.small).border(1.dp, Look.Line, Look.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        end("\u2212", down)
        Txt(
            say(now),
            14f,
            bold = true,
            center = true,
            lines = 1,
            modifier = Modifier.widthIn(min = 58.dp).padding(horizontal = 8.dp),
        )
        end("+", up)
    }
}

/** A setting on one line: what it is on the left, the control for it on the right. */
@Composable
fun Field(label: String, labelWidth: Dp = 128.dp, content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Txt(
            label,
            Type.Small + 0.5f,
            Look.Dim,
            modifier = Modifier.width(labelWidth).padding(end = 10.dp),
        )
        content()
    }

/** Something that is on or off, on one line. The whole line is the button. */
@Composable
fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    val c = LocalAccent.current
    val play = LocalSound.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable {
            play("click")
            set(!on)
        },
        Arrangement.spacedBy(12.dp),
        Alignment.CenterVertically,
    ) {
        Txt(label, Type.Body, modifier = Modifier.weight(1f))
        Box(
            Modifier.size(46.dp, 26.dp)
                .clip(Look.small)
                .background(if (on) c.copy(alpha = 0.3f) else Color(0x0DFFFFFF))
                .border(1.dp, if (on) c else Look.Line, Look.small)
                .padding(3.dp),
            if (on) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier.size(18.dp)
                    .clip(Look.small)
                    .background(if (on) Look.Ink else Color(0xFF7C8FA2))
            )
        }
    }
}

/** A button that is only its words: for the things a panel also offers but is not about. */
@Composable
fun QuietBtn(text: String, color: Color = Look.Dim, sound: String? = "click", onClick: () -> Unit) {
    val play = LocalSound.current
    Box(
        Modifier.heightIn(min = 44.dp)
            .clip(Look.small)
            .clickable {
                if (sound != null) play(sound)
                onClick()
            }
            .padding(horizontal = 10.dp),
        Alignment.Center,
    ) {
        Txt(text, 14f, color, bold = true, lines = 1)
    }
}

/**
 * Things side by side that slide when there are more than fit. An arrow at either end says so, and
 * slides them when pressed: a row that happens to end where the panel does would look complete.
 */
@Composable
internal fun SlideRow(content: @Composable RowScope.() -> Unit) {
    val at = rememberScrollState()
    val run = rememberCoroutineScope()
    val play = LocalSound.current
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(at),
            Arrangement.spacedBy(6.dp),
            content = content,
        )
        @Composable
        fun more(right: Boolean) =
            Box(
                Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart)
                    .fillMaxHeight()
                    .width(44.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Look.Sheet.copy(alpha = 0f), Look.Sheet).let {
                                if (right) it else it.reversed()
                            }
                        )
                    )
                    .clickable {
                        play("click")
                        run.launch {
                            at.animateScrollBy(at.viewportSize * (if (right) 0.7f else -0.7f))
                        }
                    },
                if (right) Alignment.CenterEnd else Alignment.CenterStart,
            ) {
                Canvas(Modifier.size(16.dp, 22.dp)) {
                    val a = size.width * (if (right) 0.3f else 0.7f)
                    val b = size.width * (if (right) 0.75f else 0.25f)
                    for (y in listOf(0.15f, 0.85f)) drawLine(
                        Look.Ink,
                        Offset(a, size.height * y),
                        Offset(b, size.height * 0.5f),
                        2.5.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
            }
        if (at.canScrollBackward) more(false)
        if (at.canScrollForward) more(true)
    }
}

/**
 * A side's letter on a square: in the colour of whoever has it, or dark while nobody does. The same
 * wherever sides are shown: the room, the map in it, and the map editor.
 */
@Composable
internal fun SideChip(
    letter: String,
    color: Int?,
    size: Dp = 28.dp,
    ring: Color? = null,
    ringWidth: Dp = 2.5.dp,
    modifier: Modifier = Modifier,
) {
    val fill = color?.let { Color(0xFF000000 or it.toLong()) }
    val ink =
        fill?.let {
            if (it.red * 0.3f + it.green * 0.6f + it.blue * 0.1f > 0.6f) Color(0xFF10161D)
            else Color.White
        } ?: Look.Dim
    Box(
        modifier
            .size(size)
            .clip(Look.small)
            .background(fill ?: Color(0xE6162029))
            .border(
                if (ring != null) ringWidth else 1.dp,
                ring ?: if (fill != null) Color(0x59000000) else Look.Line,
                Look.small,
            ),
        Alignment.Center,
    ) {
        Txt(letter, size.value * 0.5f, ink, bold = true, lines = 1, lineHeight = 1f)
    }
}

/**
 * A map with a letter on every base. [colors]: whose colour each base has, or null where nobody is.
 * [ring]: the bases to mark, with the colour of the mark.
 */
@Composable
internal fun SideMap(
    m: GameMap,
    modifier: Modifier,
    colors: List<Int?>,
    ring: Map<Int, Color> = emptyMap(),
    onTap: ((Int) -> Unit)? = null,
) =
    BoxWithConstraints(
        modifier
            .aspectRatio(((m.w + 0.5f) / ((m.h - 1) * Hex.ROW.toFloat() + 1)).coerceIn(1.1f, 1.75f))
            .clip(Look.small)
            .background(Color(0xFF0B1118))
    ) {
        MapPicture(m, Modifier.fillMaxSize(), sides = colors)
        val (k, ox, oy) = mapFit(m, maxWidth.value, maxHeight.value)
        val touch = 42f
        for ((i, p) in m.starts.withIndex()) {
            val x =
                (ox + Hex.planeX(p[0], p[1]).toFloat() * k - touch / 2).coerceIn(
                    -6f,
                    maxWidth.value - touch + 6f,
                )
            val y =
                (oy + Hex.planeY(p[1]).toFloat() * k - touch / 2).coerceIn(
                    -6f,
                    maxHeight.value - touch + 6f,
                )
            Box(
                Modifier.offset(x.dp, y.dp)
                    .size(touch.dp)
                    .then(
                        if (onTap != null)
                            Modifier.clickable(remember { MutableInteractionSource() }, null) {
                                onTap(i)
                            }
                        else Modifier
                    ),
                Alignment.Center,
            ) {
                SideChip("${'A' + i}", colors.getOrNull(i), 26.dp, ring[i])
            }
        }
    }

/**
 * How many sides a map has, or the teams it was made for: "2 v 2", with the sides left to bots said
 * too.
 */
internal fun sidesNote(m: GameMap): String {
    if (m.sides.isEmpty()) return "${m.starts.size} sides"
    val bots = m.sides.count { it.bot }
    return m.sides.groupBy { it.team }.values.joinToString(" v ") { "${it.size}" } +
        if (bots > 0) ", $bots ${if (bots == 1) "bot" else "bots"}" else ""
}

/** A thin line between rows of a list. */
@Composable fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))

/**
 * Where a map is in a picture of it of some size: how large a tile is, and where the middle of the
 * first one is.
 */
internal fun mapFit(m: GameMap, w: Float, h: Float): FloatArray {
    val wide = m.w + 0.5f
    val high = ((m.h - 1) * Hex.ROW + 1).toFloat()
    val k = min(w / wide, h / high)
    return floatArrayOf(k, (w - wide * k) / 2 + 0.5f * k, (h - high * k) / 2 + 0.5f * k)
}

/**
 * A map seen from straight above, drawn from its tiles: ground in its land's colour, cliffs, water,
 * trees, pads, every base and every power station. It needs nothing from the 3D view, so it is
 * there at once for any map, the player's own included. [sides] are the colours of whoever has each
 * side; without them the bases are pale, since a map decides nobody's colour. [dots] are things to
 * mark on it (see [Dot]); [onTap] is told where on the map's plane a finger is, from touching down
 * until it lifts. [over] makes it the overview of a battle: stations in the colour of whoever holds
 * them, dark where nothing can be seen, and an outline of what the screen shows.
 */
@Composable
fun MapPicture(
    m: GameMap,
    modifier: Modifier = Modifier,
    dots: List<Int> = emptyList(),
    over: Hud? = null,
    sides: List<Int?> = emptyList(),
    onTap: ((Float, Float) -> Unit)? = null,
) {
    fun fit(w: Float, h: Float) = mapFit(m, w, h)
    // a side has no colour of its own: its players bring theirs. Without them, bases and their
    // units are pale
    fun side(i: Int) = sides.getOrNull(i) ?: 0xDDE6EE
    val tapped = rememberUpdatedState(onTap ?: { _, _ -> })
    val tap =
        if (onTap == null) Modifier
        else
            Modifier.pointerInput(m.id) {
                val (k, ox, oy) = fit(size.width.toFloat(), size.height.toFloat())
                fun go(p: Offset) = tapped.value((p.x - ox) / k, (p.y - oy) / k)
                awaitEachGesture {
                    val d = awaitFirstDown()
                    d.consume()
                    go(d.position)
                    drag(d.id) {
                        it.consume()
                        go(it.position)
                    }
                }
            }
    // the tiles are drawn once into a picture of their own, and again only when what can be seen
    // changes: on a huge map there are thousands of them, and this is drawn with every frame
    val tiles = remember(m, over?.seen) { arrayOfNulls<ImageBitmap>(1) }
    Canvas(modifier.then(tap)) {
        val (k, ox, oy) = fit(size.width, size.height)
        fun ink(hex: Int, dim: Float = 1f) =
            Color(0xFF000000 or hex.toLong()).let {
                if (dim == 1f) it else Color(it.red * dim, it.green * dim, it.blue * dim)
            }
        val pw = size.width.toInt().coerceAtLeast(1)
        val ph = size.height.toInt().coerceAtLeast(1)
        val base =
            tiles[0]?.takeIf { it.width == pw && it.height == ph }
                ?: ImageBitmap(pw, ph).also {
                    tiles[0] = it
                    CanvasDrawScope().draw(
                        this,
                        layoutDirection,
                        androidx.compose.ui.graphics.Canvas(it),
                        size,
                    ) {
                        val own = Terrain.THEMES[m.theme] ?: Terrain.THEMES.getValue("jungle")
                        for (r in 0 until m.h) for (c in 0 until m.w) {
                            val t = m.t[r * m.w + c]
                            if (t == Tile.OUT) continue
                            val th = Terrain.THEMES[m.land(r * m.w + c)] ?: own
                            val col =
                                when (t) {
                                    Tile.ROCK -> ink(th.rock, 0.8f)
                                    Tile.WATER ->
                                        ink(
                                            if (m.lava(r * m.w + c)) th.water
                                            else if (own.hard) 0x0A111C else Terrain.water(m.theme)
                                        )
                                    Tile.TREES -> ink(th.b, 0.7f)
                                    Tile.COVER -> ink(th.rock)
                                    Tile.PAD -> ink(0xA9A796)
                                    Tile.TELE -> ink(0x59E0FF)
                                    else -> ink(th.a)
                                }
                            drawCircle(
                                col,
                                k * 0.6f,
                                Offset(
                                    ox + Hex.planeX(c, r).toFloat() * k,
                                    oy + Hex.planeY(r).toFloat() * k,
                                ),
                            )
                        }
                        over?.seen?.let { seen ->
                            for (r in 0 until m.h) for (c in 0 until m.w) if (
                                !seen[r * m.w + c] && m.t[r * m.w + c] != Tile.OUT
                            )
                                drawCircle(
                                    Color(0x8C050A10),
                                    k * 0.6f,
                                    Offset(
                                        ox + Hex.planeX(c, r).toFloat() * k,
                                        oy + Hex.planeY(r).toFloat() * k,
                                    ),
                                )
                        }
                    }
                }
        drawImage(base)
        m.nodes.forEachIndexed { i, n ->
            val x = ox + Hex.planeX(n[0], n[1]).toFloat() * k
            val y = oy + Hex.planeY(n[1]).toFloat() * k
            val s = k * 0.75f
            drawRect(Color(0xFF10161D), Offset(x - s, y - s), Size(s * 2, s * 2))
            drawRect(
                over?.owners?.getOrNull(i)?.let {
                    if (it == -2) Color(0xFF3A434D)
                    else if (it < 0) Color(0xFFC9D4DE) else ink(Data.COLORS[it])
                } ?: Look.Energy,
                Offset(x - s * 0.6f, y - s * 0.6f),
                Size(s * 1.2f, s * 1.2f),
            )
        }
        if (over == null)
            m.starts.forEachIndexed { i, p ->
                val x = ox + Hex.planeX(p[0], p[1]).toFloat() * k
                val y = oy + Hex.planeY(p[1]).toFloat() * k
                val s = k * 1.05f
                drawRect(Color(0xFF10161D), Offset(x - s, y - s), Size(s * 2, s * 2))
                drawRect(
                    ink(side(i)),
                    Offset(x - s * 0.72f, y - s * 0.72f),
                    Size(s * 1.44f, s * 1.44f),
                )
            }
        // units that are there from the start, as small marks in their side's colour
        if (over == null)
            for (u in m.units) {
                val x = ox + Hex.planeX(u.x, u.y).toFloat() * k
                val y = oy + Hex.planeY(u.y).toFloat() * k
                val s = k * 0.55f
                drawRect(Color(0xFF10161D), Offset(x - s, y - s), Size(s * 2, s * 2))
                drawRect(
                    ink(side(u.side)),
                    Offset(x - s * 0.65f, y - s * 0.65f),
                    Size(s * 1.3f, s * 1.3f),
                )
            }
        for (d in dots) {
            val x = ox + Dot.x(d) * k
            val y = oy + Dot.y(d) * k
            val s = k * (if (Dot.big(d)) 0.62f else 0.42f)
            val col =
                Dot.color(d).let {
                    if (it == 15) Look.Energy else ink(Data.COLORS[it % Data.COLORS.size])
                }
            drawRect(Color(0xFF0B1118), Offset(x - s - 1, y - s - 1), Size(s * 2 + 2, s * 2 + 2))
            drawRect(col, Offset(x - s, y - s), Size(s * 2, s * 2))
        }
        over?.frame?.let { f ->
            if (f.size == 8)
                clipRect {
                    for (i in 0 until 4) {
                        val a = i * 2
                        val b = (i * 2 + 2) % 8
                        drawLine(
                            Color(0xD9FFFFFF),
                            Offset(ox + f[a] * k, oy + f[a + 1] * k),
                            Offset(ox + f[b] * k, oy + f[b + 1] * k),
                            1.5f * density,
                        )
                    }
                }
        }
    }
}
