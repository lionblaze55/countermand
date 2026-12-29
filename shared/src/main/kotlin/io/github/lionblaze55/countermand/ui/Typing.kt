/*
 * Typing: a box for a short text, with whatever keyboard the device has, and the little panel that
 * asks for one.
 */
package io.github.lionblaze55.countermand.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lionblaze55.countermand.core.net.Net

/**
 * What a box for typing takes, by what is being typed: a name is anything, a room code only its own
 * alphabet in capitals, an address only digits and dots.
 */
internal fun typed(kind: String, text: String, max: Int): String =
    when (kind) {
        "code" -> Net.cleanCode(text)
        "address" -> text.replace(',', '.').filter { it.isDigit() || it == '.' }.take(max)
        else -> text.replace("\n", "").take(max)
    }

/**
 * A box to type a short text into with the device's own keyboard: the phone's, which comes up by
 * itself, or the real one on Linux. [kind] is "name", "text", "code" or "address" (see [typed]).
 * One with more than one line of room wraps; Enter still means done.
 */
@Composable
internal fun TextBox(
    host: Host,
    text: String,
    max: Int,
    modifier: Modifier = Modifier,
    kind: String = "name",
    lines: Int = 1,
    onDone: () -> Unit = {},
    onChange: (String) -> Unit,
) {
    val c = LocalAccent.current
    val box =
        modifier
            .clip(Look.small)
            .background(Look.Button)
            .border(1.dp, c, Look.small)
            .padding(horizontal = 12.dp, vertical = 9.dp)
    val wide = if (kind == "code") 3f else 0f
    val capture = host.typing
    if (capture != null) { // a real keyboard: the window hands over what is typed
        val now by rememberUpdatedState(text)
        val change by rememberUpdatedState(onChange)
        val done by rememberUpdatedState(onDone)
        DisposableEffect(Unit) {
            capture { ch ->
                when {
                    ch == '\b' -> change(now.dropLast(1))
                    ch == '\n' -> done()
                    ch >= ' ' -> change(typed(kind, now + ch, max))
                }
            }
            onDispose { capture(null) }
        }
        if (lines > 1) Box(box.heightIn(min = 64.dp)) { Txt("$text|", 16f) }
        else
            Row(box) {
                Txt(text, 18f, lines = 1, spacing = wide)
                Txt("|", 18f, c)
            }
    } else {
        val focus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        // the field keeps where the cursor is itself; what it shows is always the text as cleaned
        // up for its kind
        var field by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
        if (field.text != text) field = TextFieldValue(text, TextRange(text.length))
        BasicTextField(
            field,
            { v ->
                val clean = typed(kind, v.text, max)
                field = if (clean == v.text) v else TextFieldValue(clean, TextRange(clean.length))
                if (clean != text) onChange(clean)
            },
            box.focusRequester(focus),
            singleLine = lines == 1,
            maxLines = lines,
            cursorBrush = SolidColor(c),
            textStyle =
                TextStyle(
                    color = Look.Ink,
                    fontSize = (if (lines > 1) 16 else 18).sp,
                    fontFamily = LocalFont.current,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = wide.sp,
                ),
            keyboardOptions =
                when (kind) {
                    "code" ->
                        KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done,
                        )
                    "address" ->
                        KeyboardOptions(
                            autoCorrectEnabled = false,
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        )
                    else ->
                        KeyboardOptions(
                            capitalization =
                                if (kind == "text") KeyboardCapitalization.Sentences
                                else KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done,
                        )
                },
            keyboardActions =
                KeyboardActions(
                    onDone = {
                        keyboard?.hide()
                        onDone()
                    }
                ),
        )
        LaunchedEffect(Unit) { focus.requestFocus() }
        DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    }
}

/**
 * Asks for one short text. It sits at the top of the screen, so a phone's keyboard coming up from
 * the bottom does not cover it. A tap outside it is the same as its cancel button. [ready] says
 * whether what is typed so far will do; until it does, the button that goes ahead is off and Enter
 * does nothing.
 */
@Composable
internal fun Prompt(
    host: Host,
    title: String,
    hint: String,
    text: String,
    max: Int,
    ok: String,
    onChange: (String) -> Unit,
    cancel: String,
    onCancel: () -> Unit,
    kind: String = "name",
    ready: (String) -> Boolean = { it.isNotBlank() },
    sound: String = "buy",
    onOk: () -> Unit,
) {
    OnBack(onCancel)
    Box(
        Modifier.fillMaxSize()
            .background(Color(0xB305080C))
            .clickable(remember { MutableInteractionSource() }, null) { onCancel() }
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
        Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = 640.dp)
                .panel(Look.shape, Look.Sheet)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            Arrangement.spacedBy(6.dp),
        ) {
            val box: @Composable (Modifier) -> Unit = {
                TextBox(
                    host,
                    text,
                    max,
                    it,
                    kind,
                    if (kind == "text") 5 else 1,
                    { if (ready(text)) onOk() },
                    onChange,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Txt(title, Type.Head + 1f, bold = true)
                // a longer text has a row of its own under the buttons
                if (kind == "text") Spacer(Modifier.weight(1f)) else box(Modifier.weight(1f))
                QuietBtn(cancel) { onCancel() }
                TextBtn(ok, main = true, enabled = ready(text), minHeight = 46.dp, sound = sound) {
                    onOk()
                }
            }
            if (kind == "text") box(Modifier.fillMaxWidth())
            if (hint != "") Txt(hint, Type.Small, Look.Dim)
        }
    }
}
