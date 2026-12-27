/*
 * The look of everything around the board: flat and quiet, so the board stays the thing you look at.
 * Panels are one dark see-through colour with a hairline edge and slightly rounded corners; buttons are flat
 * blocks; the player's colour marks the things that act. The layout and the icons are the browser version's
 * (reference/web/src/index.html). Sizes are its CSS pixels, read as dp.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Look {
    val Ink = Color(0xFFEEF4FA); val Dim = Color(0xFF9DB0C2); val Energy = Color(0xFFFFC85A); val Bad = Color(0xFFFF6257); val Ok = Color(0xFF56E39A); val Shield = Color(0xFF7FDCFF)
    val Line = Color(0x1FFFFFFF)
    val Panel = Color(0xE00C131A); /** Behind text that is read rather than glanced at: menus. */ val Sheet = Color(0xFA0D151D); val Button = Color(0xF01B2631); val ButtonDown = Color(0xFF2A3A4A); val ButtonOff = Color(0xB3131B23)
    val Card = Color(0x0AFFFFFF); val CardLine = Color(0x14FFFFFF)
    /** How round corners are, everywhere. */
    var radius = 7.dp
    val shape: Shape get() = RoundedCornerShape(radius)
    val small: Shape get() = RoundedCornerShape(radius * 0.6f)
}

/** The player's colour, which lights up the things that act; the game's typeface; and the size of a round button. */
val LocalAccent = compositionLocalOf { Color(0xFF2F9BFF) }
val LocalFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
val LocalTap = compositionLocalOf { 46.dp }
/** Plays a sound effect by name: every button clicks. */
val LocalSound = staticCompositionLocalOf<(String) -> Unit> { {} }

/** For the checks only: every piece of text on screen and where it is, so that a check can find a button by its words and press it the way a finger would,
 *  and can tell whether the screen really changed. Nothing is given here in the real game, and then none of it happens. */
val LocalProbe = staticCompositionLocalOf<MutableMap<Any, Pair<String, androidx.compose.ui.geometry.Rect>>?> { null }

@Composable fun Txt(text: String, size: Float = 15f, color: Color = Look.Ink, bold: Boolean = false, modifier: Modifier = Modifier, center: Boolean = false, lines: Int = Int.MAX_VALUE, spacing: Float = 0f, lineHeight: Float = 1.25f) {
    val probe = LocalProbe.current
    val m = if (probe == null) modifier else { val key = remember { Any() }; DisposableEffect(key) { onDispose { probe.remove(key) } }; SideEffect { probe[key]?.let { probe[key] = text to it.second } }
        modifier.onGloballyPositioned { probe[key] = text to it.boundsInRoot() } }
    BasicText(text, m, TextStyle(color = color, fontSize = size.sp, fontFamily = LocalFont.current, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, textAlign = if (center) TextAlign.Center else TextAlign.Start,
        letterSpacing = spacing.sp, lineHeight = (size * lineHeight).sp), maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** A flat dark panel. */
fun Modifier.panel(shape: Shape = Look.shape, fill: Color = Look.Panel) = this.clip(shape).background(fill).border(1.dp, Look.Line, shape)

/** The icons, drawn from the same outlines the browser version used (24 x 24, stroked unless [filled]). */
object Icons {
    /** A dashed box: pick units by drawing round them. */
    const val BOX = "M4 8V4h4M11 4h2M16 4h4v4M20 11v2M20 16v4h-4M13 20h-2M8 20H4v-4M4 13v-2"; const val CHAT = "M4 5h16v11h-9l-5 4v-4H4z"; const val MARK = "M12 3a6 6 0 0 1 6 6c0 4-6 12-6 12S6 13 6 9a6 6 0 0 1 6-6M12 7.5a1.7 1.7 0 1 0 0 3.4a1.7 1.7 0 1 0 0-3.4"
    const val REPLAY = "M4 4v5h5M4.6 9a8.4 8.4 0 1 1-1 4.5M10.5 9.3v6l4.8-3z"
    const val BACK = "M14.5 5.5 8 12l6.5 6.5"
    const val X = "M6 6l12 12M18 6 6 18"; const val STOP = "M7 7h10v10H7z"
    const val BUILD = "m4 21 9-10M9 6l5-4 6 6-3 4-3-1-3-3z"; const val UP = "m3 21 8-9M7 7l5-4 5 5-3 4-2-1-3-3zM18 13v8M14 17h8"; const val SPECIAL = "M13 3 5 14h6l-1 7 8-11h-6z"
    const val UNDO = "M8 5 3 10l5 5M4 10h10a5 5 0 0 1 0 10h-4"; const val PLAY = "M7 4v16l13-8z"; const val MENU = "M5 7h14M5 12h14M5 17h14"; const val BOLT = "M14.4 1.2 3.6 16.8h7.2l-2.4 6 12-16.8h-7.2z"
    /** A compass needle in a ring: turn the view back to how it started. */
    const val NORTH = "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18M12 6.5l3 6.5h-6z"
}
@Composable fun Icon(path: String, size: Dp, color: Color = Look.Ink, filled: Boolean = false, stroke: Float = 2.2f) {
    val p = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(Modifier.size(size)) { scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(p, color, style = if (filled) Fill else Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)) } }
}

/** A button: a flat block that darkens while a finger is on it. [main] is the one in the player's colour, [on] is a lit one. */
@Composable fun Btn(modifier: Modifier = Modifier, enabled: Boolean = true, main: Boolean = false, on: Boolean = false, shape: Shape = Look.shape, minHeight: Dp = 48.dp, pad: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 9.dp), sound: String? = "click", onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = LocalAccent.current; val play = LocalSound.current
    val fill = when { !enabled -> Look.ButtonOff; main -> if (down) lerp(c, Color.Black, 0.18f) else c; on -> lerp(Color(0xFF16202A), c, 0.26f); down -> Look.ButtonDown; else -> Look.Button }
    val edge = when { !enabled -> Color(0x0DFFFFFF); main -> Color.Transparent; on -> c; else -> Look.Line }
    Row(modifier.heightIn(min = minHeight).clip(shape).background(fill).border(1.dp, edge, shape).clickable(src, null, enabled) { if (sound != null) play(sound); onClick() }.padding(pad), Arrangement.Center, Alignment.CenterVertically, content)
}
/** A button with words on it. */
@Composable fun TextBtn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, main: Boolean = false, on: Boolean = false, size: Float = 15f, minHeight: Dp = 48.dp, sound: String? = "click", onClick: () -> Unit) =
    Btn(modifier, enabled, main, on, minHeight = minHeight, sound = sound, onClick = onClick) { Txt(text, size, if (!enabled) Color(0xFF6C7F91) else if (main) Color(0xFF04121E) else Look.Ink, bold = true, spacing = 0.2f) }
/** A square button with an icon. */
@Composable fun IconBtn(icon: String, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = LocalTap.current, glyph: Dp = 22.dp, filled: Boolean = false, on: Boolean = false, onClick: () -> Unit) =
    Btn(modifier.size(size), enabled, on = on, minHeight = 0.dp, pad = PaddingValues(0.dp), onClick = onClick) { Icon(icon, glyph, if (enabled) Look.Ink else Color(0xFF5F7183), filled) }

/** A slider from 0 to 1: a flat track that fills with the player's colour up to a square handle. Drag or tap anywhere on it. */
@Composable fun Slider(value: Float, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (Float) -> Unit) {
    val c = LocalAccent.current
    BoxWithConstraints(modifier.height(44.dp).pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(); val w = size.width.toFloat(); val pad = 11.dp.toPx(); fun at(x: Float) = ((x - pad) / (w - pad * 2)).coerceIn(0f, 1f)
            onChange(at(down.position.x)); down.consume()
            drag(down.id) { onChange(at(it.position.x)); it.consume() }
            onDone()
        }
    }, Alignment.CenterStart) {
        val span = maxWidth - 22.dp
        Box(Modifier.padding(horizontal = 11.dp).fillMaxWidth().height(4.dp).background(Color(0x33FFFFFF)))
        Box(Modifier.padding(start = 11.dp).width(span * value.coerceIn(0f, 1f)).height(4.dp).background(c))
        Box(Modifier.padding(start = span * value.coerceIn(0f, 1f)).size(22.dp).clip(Look.small).background(Look.Ink))
    }
}
