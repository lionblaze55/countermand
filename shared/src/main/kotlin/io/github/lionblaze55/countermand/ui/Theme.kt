/*
 * The look of everything around the board, taken from the browser version's HUD (reference/web/src/index.html):
 * dark glass panels with a hairline edge, round icon buttons, pills, and the player's colour for the things
 * that act. Sizes are the browser version's CSS pixels, read as dp.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
    val Line = Color(0x1AFFFFFF)
    val Panel = Brush.verticalGradient(listOf(Color(0xED1E2A38), Color(0xF00E141C)))
    val Button = Brush.verticalGradient(listOf(Color(0xFF34485C), Color(0xFF243240)))
    val ButtonOff = Brush.verticalGradient(listOf(Color(0xCC18212B), Color(0xCC18212B)))
    val Card = Color(0x0BFFFFFF); val CardLine = Color(0x14FFFFFF)
}

/** The player's colour, which lights up the things that act; the game's typeface; and the size of a round button. */
val LocalAccent = compositionLocalOf { Color(0xFF2F9BFF) }
val LocalFont = staticCompositionLocalOf<FontFamily> { FontFamily.Default }
val LocalTap = compositionLocalOf { 46.dp }

@Composable fun Txt(text: String, size: Float = 15f, color: Color = Look.Ink, bold: Boolean = false, modifier: Modifier = Modifier, center: Boolean = false, lines: Int = Int.MAX_VALUE, spacing: Float = 0f, lineHeight: Float = 1.25f) =
    BasicText(text, modifier, TextStyle(color = color, fontSize = size.sp, fontFamily = LocalFont.current, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, textAlign = if (center) TextAlign.Center else TextAlign.Start,
        letterSpacing = spacing.sp, lineHeight = (size * lineHeight).sp), maxLines = lines, overflow = TextOverflow.Ellipsis)

/** A dark glass panel. */
fun Modifier.panel(shape: Shape = RoundedCornerShape(16.dp)) = this.shadow(10.dp, shape, clip = false).clip(shape).background(Look.Panel).border(1.dp, Look.Line, shape)

/** The icons, drawn from the same outlines the browser version used (24 x 24, stroked unless [filled]). */
object Icons {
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

/** A button: it shrinks a little while a finger is on it. [main] is the one in the player's colour, [on] is a lit one. */
@Composable fun Btn(modifier: Modifier = Modifier, enabled: Boolean = true, main: Boolean = false, on: Boolean = false, shape: Shape = RoundedCornerShape(14.dp), minHeight: Dp = 48.dp, pad: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 9.dp), onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState(); val c = LocalAccent.current
    val fill = when { !enabled -> Look.ButtonOff; main -> Brush.verticalGradient(listOf(lerp(c, Color.White, 0.1f), lerp(c, Color.Black, 0.24f))); on -> Brush.verticalGradient(listOf(lerp(Color(0xFF1B2733), c, 0.32f), lerp(Color(0xFF1B2733), c, 0.32f))); else -> Look.Button }
    val edge = when { !enabled -> Color(0x0FFFFFFF); main -> lerp(c, Color.White, 0.45f); on -> c; else -> Color(0x24FFFFFF) }
    Row(modifier.scale(if (down && enabled) 0.95f else 1f).then(if (main && enabled) Modifier.shadow(12.dp, shape, clip = false, ambientColor = c, spotColor = c) else Modifier).heightIn(min = minHeight).clip(shape).background(fill).border(1.dp, edge, shape)
        .clickable(src, null, enabled, onClick = onClick).padding(pad), Arrangement.Center, Alignment.CenterVertically, content)
}
/** A button with words on it. */
@Composable fun TextBtn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, main: Boolean = false, on: Boolean = false, size: Float = 15f, minHeight: Dp = 48.dp, onClick: () -> Unit) =
    Btn(modifier, enabled, main, on, minHeight = minHeight, onClick = onClick) { Txt(text, size, if (!enabled) Color(0xFF6C7F91) else if (main) Color(0xFF04121E) else Look.Ink, bold = true, spacing = 0.2f) }
/** A round button with an icon. */
@Composable fun IconBtn(icon: String, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = LocalTap.current, glyph: Dp = 24.dp, filled: Boolean = false, onClick: () -> Unit) =
    Btn(modifier.size(size), enabled, shape = CircleShape, minHeight = 0.dp, pad = PaddingValues(0.dp), onClick = onClick) { Icon(icon, glyph, if (enabled) Look.Ink else Color(0xFF5F7183), filled) }

/** A small section label inside a panel. */
@Composable fun Section(text: String) = Txt(text.uppercase(), 13f, Look.Dim, spacing = 1f, modifier = Modifier.padding(top = 8.dp))
