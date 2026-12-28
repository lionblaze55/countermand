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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.animateScrollBy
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.ImageBitmap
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
import kotlinx.coroutines.launch
import kotlin.math.min

/** The sizes text comes in. */
object Type { const val Game = 40f; const val Title = 21f; const val Head = 16f; const val Body = 14.5f; const val Small = 12.5f; const val Tiny = 12f }

/**
 * A panel in the middle of a dimmed screen.
 *
 * The top row holds [title] (or [head], for something other than a line of text), the [tabs] if there are any,
 * whatever [top] adds on the right, and a close button. [pinned] stays in view under it. The bottom row holds
 * [note] on the left and [footer]'s buttons on the right. [onDismiss] is what closing does: the close button
 * and a tap anywhere outside the panel both call it. Give null for a panel that must be answered. A panel that
 * was opened from another one has [onBack], which goes back to that one. The device's Back does the same as those;
 * [backKey] is for a panel where it means something else. In one that must be answered it does nothing.
 */
@Composable internal fun Sheet(width: Int = 700, onDismiss: (() -> Unit)?, title: String = "", tabs: List<String> = emptyList(), tab: String = "", onTab: (String) -> Unit = {},
                               head: (@Composable RowScope.() -> Unit)? = null, top: (@Composable RowScope.() -> Unit)? = null, pinned: (@Composable ColumnScope.() -> Unit)? = null,
                               note: String = "", noteColor: Color = Look.Dim, footer: (@Composable RowScope.() -> Unit)? = null, onBack: (() -> Unit)? = null, backKey: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    OnBack(backKey ?: onBack ?: onDismiss ?: {})
    Box(Modifier.fillMaxSize().background(Color(0xB305080C)).clickable(remember { MutableInteractionSource() }, null) { onDismiss?.invoke() }.windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 12.dp, vertical = 10.dp), Alignment.Center) {
        // the panel takes its own taps, so only one that misses it closes it
        Column(Modifier.widthIn(max = width.dp).panel(Look.shape, Look.Sheet).clickable(remember { MutableInteractionSource() }, null) { }.padding(start = 18.dp, top = 10.dp, end = 18.dp, bottom = 12.dp), Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                if (onBack != null) IconBtn(Icons.BACK, "Back", size = 46.dp, glyph = 20.dp) { onBack() }
                if (head != null) head() else Txt(title, Type.Title, bold = true, lines = 1)
                if (tabs.isNotEmpty()) Choice(tabs.map { it to it }, tab, set = onTab)
                Row(Modifier.weight(1f), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) { top?.invoke(this) }
                if (onDismiss != null) IconBtn(Icons.X, "Close", key = "Esc", size = 46.dp, glyph = 18.dp) { onDismiss() }
            }
            if (pinned != null) Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = pinned)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), content = content)
            if (footer != null || note != "") Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(9.dp, Alignment.End), Alignment.CenterVertically) {
                if (note != "") Txt(note, Type.Small, noteColor, lineHeight = 1.3f, modifier = Modifier.weight(1f))
                footer?.invoke(this)
            }
        }
    }
}

/** One line of a list or of a choice between things to do: what it is, a note under it, and its buttons on the right. */
@Composable internal fun Line(title: String, note: String, lead: (@Composable () -> Unit)? = null, buttons: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (lead != null) lead()
        Column(Modifier.weight(1f)) { Txt(title, Type.Head, bold = true, lines = 1); if (note != "") Txt(note, Type.Small, Look.Dim, lines = 1) }
        buttons() }

/** A button for something that can't be taken back: the first tap asks, the second does it. */
@Composable internal fun SureBtn(text: String, again: String, asked: (Boolean) -> Unit = {}, act: () -> Unit) { var sure by remember { mutableStateOf(false) }
    QuietBtn(if (sure) again else text, if (sure) Look.Bad else Look.Dim) { if (sure) act() else { sure = true; asked(true) } } }

/** One choice out of a few, side by side in one strip: the chosen one is lit. Tabs are this too. Without [set] it can only be read. */
@Composable fun <T> Choice(options: List<Pair<T, String>>, now: T, modifier: Modifier = Modifier, height: Dp = 44.dp, set: ((T) -> Unit)?) {
    if (set == null) { Box(modifier.height(height), Alignment.CenterStart) { Txt(options.firstOrNull { it.first == now }?.second ?: "$now", Type.Head, bold = true, lines = 1) }; return }
    val c = LocalAccent.current; val play = LocalSound.current
    Row(modifier.height(height).clip(Look.small).border(1.dp, Look.Line, Look.small)) {
        options.forEachIndexed { i, (v, name) -> val on = v == now
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(Look.Line))
            Box(Modifier.fillMaxHeight().widthIn(min = 50.dp).background(if (on) c.copy(alpha = 0.26f) else Color.Transparent).clickable { play("click"); set(v) }.padding(horizontal = 13.dp), Alignment.Center) {
                Txt(name, 14f, if (on) Color.White else Look.Dim, bold = on, lines = 1) }
        }
    }
}

/** A setting on one line: what it is on the left, the control for it on the right. */
@Composable fun Field(label: String, labelWidth: Dp = 128.dp, content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Txt(label, Type.Small + 0.5f, Look.Dim, modifier = Modifier.width(labelWidth).padding(end = 10.dp)); content() }

/** Something that is on or off, on one line. The whole line is the button. */
@Composable fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) {
    val c = LocalAccent.current; val play = LocalSound.current
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable { play("click"); set(!on) }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Txt(label, Type.Body, modifier = Modifier.weight(1f))
        Box(Modifier.size(46.dp, 26.dp).clip(Look.small).background(if (on) c.copy(alpha = 0.3f) else Color(0x0DFFFFFF)).border(1.dp, if (on) c else Look.Line, Look.small).padding(3.dp), if (on) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(18.dp).clip(Look.small).background(if (on) Look.Ink else Color(0xFF7C8FA2))) }
    }
}

/** A button that is only its words: for the things a panel also offers but is not about. */
@Composable fun QuietBtn(text: String, color: Color = Look.Dim, sound: String? = "click", onClick: () -> Unit) {
    val play = LocalSound.current
    Box(Modifier.heightIn(min = 44.dp).clip(Look.small).clickable { if (sound != null) play(sound); onClick() }.padding(horizontal = 10.dp), Alignment.Center) { Txt(text, 14f, color, bold = true, lines = 1) }
}

/** Things side by side that slide when there are more than fit. An arrow at either end says so, and slides them when pressed: a row that happens to end where the panel does would look complete. */
@Composable internal fun SlideRow(content: @Composable RowScope.() -> Unit) { val at = rememberScrollState(); val run = rememberCoroutineScope(); val play = LocalSound.current
    Box(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) { Row(Modifier.fillMaxWidth().horizontalScroll(at), Arrangement.spacedBy(6.dp), content = content)
        @Composable fun more(right: Boolean) = Box(Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).fillMaxHeight().width(44.dp).background(Brush.horizontalGradient(listOf(Look.Sheet.copy(alpha = 0f), Look.Sheet).let { if (right) it else it.reversed() })).clickable { play("click"); run.launch { at.animateScrollBy(at.viewportSize * (if (right) 0.7f else -0.7f)) } }, if (right) Alignment.CenterEnd else Alignment.CenterStart) {
            Canvas(Modifier.size(16.dp, 22.dp)) { val a = size.width * (if (right) 0.3f else 0.7f); val b = size.width * (if (right) 0.75f else 0.25f); for (y in listOf(0.15f, 0.85f)) drawLine(Look.Ink, Offset(a, size.height * y), Offset(b, size.height * 0.5f), 2.5.dp.toPx(), StrokeCap.Round) } }
        if (at.canScrollBackward) more(false); if (at.canScrollForward) more(true) } }

/** A thin line between rows of a list. */
@Composable fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))

/**
 * A map seen from straight above, drawn from its tiles: ground in its land's colour, cliffs, water, trees, pads,
 * every base in its side's colour and every power station. It needs nothing from the 3D view, so it is there at
 * once for any map, the player's own included. [dots] are things to mark on it (see [Dot]); [onTap] is told
 * where on the map's plane a finger is, from touching down until it lifts. [over] makes it the overview of a battle:
 * stations in the colour of whoever holds them, dark where nothing can be seen, and an outline of what the screen shows.
 */
@Composable fun MapPicture(m: GameMap, modifier: Modifier = Modifier, dots: List<Int> = emptyList(), over: Hud? = null, onTap: ((Float, Float) -> Unit)? = null) {
    val wide = m.w + 0.5f; val high = ((m.h - 1) * Hex.ROW + 1).toFloat()
    fun fit(w: Float, h: Float): FloatArray { val k = min(w / wide, h / high); return floatArrayOf(k, (w - wide * k) / 2 + 0.5f * k, (h - high * k) / 2 + 0.5f * k) }
    val tapped = rememberUpdatedState(onTap ?: { _, _ -> })
    val tap = if (onTap == null) Modifier else Modifier.pointerInput(m.id) { val (k, ox, oy) = fit(size.width.toFloat(), size.height.toFloat()); fun go(p: Offset) = tapped.value((p.x - ox) / k, (p.y - oy) / k)
        awaitEachGesture { val d = awaitFirstDown(); d.consume(); go(d.position); drag(d.id) { it.consume(); go(it.position) } } }
    // the tiles are drawn once into a picture of their own, and again only when what can be seen changes: on a huge map there are thousands of them, and this is drawn with every frame
    val tiles = remember(m, over?.seen) { arrayOfNulls<ImageBitmap>(1) }
    Canvas(modifier.then(tap)) {
        val (k, ox, oy) = fit(size.width, size.height)
        fun ink(hex: Int, dim: Float = 1f) = Color(0xFF000000 or hex.toLong()).let { if (dim == 1f) it else Color(it.red * dim, it.green * dim, it.blue * dim) }
        val pw = size.width.toInt().coerceAtLeast(1); val ph = size.height.toInt().coerceAtLeast(1)
        val base = tiles[0]?.takeIf { it.width == pw && it.height == ph } ?: ImageBitmap(pw, ph).also { tiles[0] = it; CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(it), size) {
        val own = Terrain.THEMES[m.theme] ?: Terrain.THEMES.getValue("jungle")
        for (r in 0 until m.h) for (c in 0 until m.w) { val t = m.t[r * m.w + c]; if (t == Tile.OUT) continue
            val th = Terrain.THEMES[m.land(r * m.w + c)] ?: own
            val col = when (t) { Tile.ROCK -> ink(th.rock, 0.8f); Tile.WATER -> ink(if (own.hard) 0x0A111C else own.water); Tile.TREES -> ink(th.b, 0.7f); Tile.COVER -> ink(th.rock); Tile.PAD -> ink(0xA9A796); Tile.TELE -> ink(0x59E0FF); else -> ink(th.a) }
            drawCircle(col, k * 0.6f, Offset(ox + Hex.planeX(c, r).toFloat() * k, oy + Hex.planeY(r).toFloat() * k)) }
        over?.seen?.let { seen -> for (r in 0 until m.h) for (c in 0 until m.w) if (!seen[r * m.w + c] && m.t[r * m.w + c] != Tile.OUT) drawCircle(Color(0x8C050A10), k * 0.6f, Offset(ox + Hex.planeX(c, r).toFloat() * k, oy + Hex.planeY(r).toFloat() * k)) }
        } }
        drawImage(base)
        m.nodes.forEachIndexed { i, n -> val x = ox + Hex.planeX(n[0], n[1]).toFloat() * k; val y = oy + Hex.planeY(n[1]).toFloat() * k; val s = k * 0.75f
            drawRect(Color(0xFF10161D), Offset(x - s, y - s), Size(s * 2, s * 2)); drawRect(over?.owners?.getOrNull(i)?.let { if (it < 0) Color(0xFFC9D4DE) else ink(Data.COLORS[it]) } ?: Look.Energy, Offset(x - s * 0.6f, y - s * 0.6f), Size(s * 1.2f, s * 1.2f)) }
        if (over == null) m.starts.forEachIndexed { i, p -> val x = ox + Hex.planeX(p[0], p[1]).toFloat() * k; val y = oy + Hex.planeY(p[1]).toFloat() * k; val s = k * 1.05f
            drawRect(Color(0xFF10161D), Offset(x - s, y - s), Size(s * 2, s * 2)); drawRect(ink(Data.COLORS[i % Data.COLORS.size]), Offset(x - s * 0.72f, y - s * 0.72f), Size(s * 1.44f, s * 1.44f)) }
        // units that are there from the start, as small marks in their side's colour
        if (over == null) for (u in m.units) { val x = ox + Hex.planeX(u.x, u.y).toFloat() * k; val y = oy + Hex.planeY(u.y).toFloat() * k; val s = k * 0.55f
            drawRect(Color(0xFF10161D), Offset(x - s, y - s), Size(s * 2, s * 2)); drawRect(ink(Data.COLORS[u.side % Data.COLORS.size]), Offset(x - s * 0.65f, y - s * 0.65f), Size(s * 1.3f, s * 1.3f)) }
        for (d in dots) { val x = ox + Dot.x(d) * k; val y = oy + Dot.y(d) * k; val s = k * (if (Dot.big(d)) 0.62f else 0.42f); val col = Dot.color(d).let { if (it == 15) Look.Energy else ink(Data.COLORS[it % Data.COLORS.size]) }
            drawRect(Color(0xFF0B1118), Offset(x - s - 1, y - s - 1), Size(s * 2 + 2, s * 2 + 2)); drawRect(col, Offset(x - s, y - s), Size(s * 2, s * 2)) }
        over?.frame?.let { f -> if (f.size == 8) clipRect { for (i in 0 until 4) { val a = i * 2; val b = (i * 2 + 2) % 8; drawLine(Color(0xD9FFFFFF), Offset(ox + f[a] * k, oy + f[a + 1] * k), Offset(ox + f[b] * k, oy + f[b + 1] * k), 1.5f * density) } } }
    }
}
