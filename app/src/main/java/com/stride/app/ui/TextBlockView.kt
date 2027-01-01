package com.stride.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stride.core.SpanKind
import com.stride.core.TextBlock
import com.stride.core.TextKind

/*
 * Soft keyboards report nothing for backspace at position 0, so every field starts
 * with an invisible marker. Deleting the marker means "merge with the line above".
 */
private const val MARK = "\u200B"

private fun formatting(block: TextBlock) = VisualTransformation { text ->
    val out = AnnotatedString.Builder(text.text)
    block.spans.forEach { s ->
        val a = (s.start + 1).coerceIn(0, text.length)
        val b = (s.end + 1).coerceIn(a, text.length)
        val style = when (s.kind) {
            SpanKind.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
            SpanKind.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
            SpanKind.UNDERLINE -> SpanStyle()
            SpanKind.COLOR -> SpanStyle(color = Color(s.value.toInt()))
            SpanKind.HIGHLIGHT -> SpanStyle(background = Color(s.value.toInt()))
            SpanKind.SIZE -> SpanStyle(fontSize = s.value.toInt().sp)
        }
        if (s.kind != SpanKind.UNDERLINE) out.addStyle(style, a, b)
    }
    // Underline and the checked strike-through share one property, so combine them here.
    val struck = block.kind == TextKind.CHECK && block.checked
    if (struck) out.addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough), 0, text.length)
    block.spans.filter { it.kind == SpanKind.UNDERLINE }.forEach {
        val a = (it.start + 1).coerceIn(0, text.length)
        val b = (it.end + 1).coerceIn(a, text.length)
        val decoration = if (struck) TextDecoration.Underline + TextDecoration.LineThrough else TextDecoration.Underline
        out.addStyle(SpanStyle(textDecoration = decoration), a, b)
    }
    TransformedText(out.toAnnotatedString(), OffsetMapping.Identity)
}

@Composable
fun TextBlockView(model: EditorViewModel, block: TextBlock, number: Int) {
    val requester = remember { FocusRequester() }
    var field by remember { mutableStateOf(TextFieldValue(MARK + block.text, TextRange(block.text.length + 1))) }
    // The model is the truth: after undo, split or merge the field follows it.
    val value = if (field.text == MARK + block.text) field else TextFieldValue(
        MARK + block.text,
        TextRange(field.selection.end.coerceIn(1, block.text.length + 1)),
    )

    val request = model.focusRequest
    LaunchedEffect(request) {
        if (request?.first == block.id) {
            field = TextFieldValue(MARK + block.text, TextRange(request.second + 1))
            requester.requestFocus()
            model.select(block.id, TextRange(request.second))
            model.focusRequest = null
        }
    }

    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val style = when (block.kind) {
        TextKind.H1 -> type.headlineMedium
        TextKind.H2 -> type.titleLarge
        TextKind.H3 -> type.titleMedium
        else -> type.bodyLarge
    }.copy(color = if (block.checked) colors.onSurfaceVariant else colors.onSurface)

    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 3.dp), verticalAlignment = Alignment.Top) {
        when (block.kind) {
            TextKind.BULLET -> Text("•", Modifier.width(24.dp), style = style)
            TextKind.NUMBERED -> Text("$number.", Modifier.width(28.dp), style = style)
            TextKind.CHECK -> Checkbox(
                block.checked, { model.toggleChecked(block.id) },
                Modifier.size(32.dp).padding(end = 6.dp),
            )
            else -> {}
        }
        BasicTextField(
            value = value,
            onValueChange = { new ->
                val hasMark = new.text.startsWith(MARK)
                val text = new.text.replace(MARK, "")
                if (!hasMark && text == block.text && new.selection.collapsed && new.text.length < value.text.length) {
                    model.backspaceAtStart(block.id)
                    return@BasicTextField
                }
                val fixed = if (hasMark) new.copy(
                    selection = TextRange(new.selection.start.coerceAtLeast(1), new.selection.end.coerceAtLeast(1)),
                ) else TextFieldValue(
                    MARK + text,
                    TextRange((new.selection.start + 1).coerceAtMost(text.length + 1)),
                )
                field = fixed
                if (text.contains('\n')) model.split(block.id, text)
                else model.setText(
                    block.id, text,
                    TextRange((fixed.selection.start - 1).coerceAtLeast(0), (fixed.selection.end - 1).coerceAtLeast(0)),
                )
            },
            modifier = Modifier.weight(1f).focusRequester(requester).onFocusChanged {
                if (it.isFocused) model.select(
                    block.id,
                    TextRange((value.selection.start - 1).coerceAtLeast(0), (value.selection.end - 1).coerceAtLeast(0)),
                )
            },
            textStyle = style,
            cursorBrush = SolidColor(colors.primary),
            visualTransformation = formatting(block),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}
