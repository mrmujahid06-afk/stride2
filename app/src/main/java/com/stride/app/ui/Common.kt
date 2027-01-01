package com.stride.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.stride.core.Days
import com.stride.core.Format
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            (if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

@Composable
fun Title(text: String, modifier: Modifier = Modifier, action: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, style = MaterialTheme.typography.bodyMedium,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
fun Ring(progress: Float, size: Dp, label: String) {
    val animated by animateFloatAsState(progress.coerceIn(0f, 1f), label = "ring")
    val track = MaterialTheme.colorScheme.outlineVariant
    val color = MaterialTheme.colorScheme.primary
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 9.dp.toPx()
            val inset = Offset(w / 2, w / 2)
            val area = Size(this.size.width - w, this.size.height - w)
            drawArc(track, 0f, 360f, false, inset, area, style = Stroke(w))
            drawArc(color, -90f, 360f * animated, false, inset, area, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun Bars(values: List<Float>, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.outlineVariant
    val max = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
    Canvas(modifier.fillMaxWidth().height(96.dp)) {
        if (values.isEmpty()) return@Canvas
        val slot = size.width / values.size
        val width = slot * 0.6f
        values.forEachIndexed { i, v ->
            val h = size.height * v / max
            val x = i * slot + (slot - width) / 2
            drawRect(track, Offset(x, size.height - 2.dp.toPx()), Size(width, 2.dp.toPx()))
            drawRect(color, Offset(x, size.height - h), Size(width, h))
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(it == selected, { onSelect(it) }, { Text(label(it)) }) }
    }
}

@Composable
fun DayPicker(mask: Int, onChange: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        DayOfWeek.values().forEach {
            FilterChip(
                Days.has(mask, it), { onChange(Days.toggle(mask, it)) },
                { Text(it.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
            )
        }
    }
}

@Composable
fun NumberField(label: String, value: Int, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(if (value == 0) "" else value.toString()) }
    // Values typed here come back from the database later; ignore those echoes so fast typing is not undone.
    val echoes = remember { HashSet<Int>() }
    LaunchedEffect(value) {
        if (!echoes.remove(value) && (text.toIntOrNull() ?: 0) != value) {
            text = if (value == 0) "" else value.toString()
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            text = new.filter { it.isDigit() }.take(5)
            val typed = text.toIntOrNull() ?: 0
            if (typed != value) echoes.add(typed)
            onChange(typed)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

@Composable
fun TextInput(label: String, value: String, single: Boolean = true, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = single)
}

@Composable
fun TimeButton(label: String, minute: Int?, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.heightIn(min = 48.dp)) { Text("$label: ${Format.time(minute)}") }
    if (open) {
        val state = rememberTimePickerState((minute ?: 540) / 60, (minute ?: 540) % 60, false)
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton({ onPick(state.hour * 60 + state.minute); open = false }) { Text("Set") } },
            dismissButton = { TextButton({ open = false }) { Text("Cancel") } },
            text = { TimePicker(state) },
        )
    }
}

@Composable
fun Confirm(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton({ onConfirm(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
