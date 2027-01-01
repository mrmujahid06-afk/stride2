package com.stride.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.DailyNote
import com.stride.app.data.DayItem
import com.stride.core.Format
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Marks an item done or not, with haptics and the optional rest timer. */
@Composable
fun DoneBox(model: MainViewModel, item: DayItem) {
    val haptics = LocalHapticFeedback.current
    val rest = model.settings.collectAsStateWithLifecycle().value.restSeconds
    Checkbox(item.record.completed, { done ->
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        model.act {
            repository.saveRecord(repository.completed(item.record, done))
            if (done && rest > 0) timer.rest(rest)
        }
    })
}

@Composable
fun DashboardScreen(model: MainViewModel, open: (String) -> Unit, tab: (String) -> Unit) {
    val items by model.todayItems.collectAsStateWithLifecycle()
    val today by model.today.collectAsStateWithLifecycle()
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val notes by model.notes.collectAsStateWithLifecycle()
    val daily by model.daily.collectAsStateWithLifecycle()
    var capture by remember { mutableStateOf(false) }
    var journal by remember { mutableStateOf(false) }

    val time = now()
    val minute = remember(time / 60_000) { LocalTime.now().let { it.hour * 60 + it.minute } }
    val done = items.count { it.record.completed }
    val remaining = items.filter { !it.record.completed }
    val current = items.filter { it.timeMinutes != null && it.timeMinutes <= minute }.maxByOrNull { it.timeMinutes!! }
    val next = remaining.filter { (it.timeMinutes ?: -1) > minute }.minByOrNull { it.timeMinutes!! }
    val reminder = reminders.filter { it.nextAt > time }.minByOrNull { it.nextAt }

    Scaffold(
        floatingActionButton = { FloatingActionButton({ capture = true }) { Icon(Icons.Outlined.Add, "Quick add") } },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Title(today.format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))) {
                    IconButton({ open("settings") }) { Icon(Icons.Outlined.Settings, "Settings") }
                }
            }
            item {
                Panel(onClick = { tab("activity") }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Ring(if (items.isEmpty()) 0f else done.toFloat() / items.size, 92.dp, "$done/${items.size}")
                        Spacer(Modifier.width(20.dp))
                        Column {
                            Text("Today's progress", style = MaterialTheme.typography.titleMedium)
                            Hint(
                                when {
                                    items.isEmpty() -> "Nothing planned yet"
                                    remaining.isEmpty() -> "Everything done"
                                    else -> "${remaining.size} remaining"
                                }
                            )
                        }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Panel(Modifier.weight(1f), onClick = { tab("planner") }) {
                        Hint("Current")
                        Text(current?.section?.ifBlank { current.name } ?: "—", maxLines = 2)
                        Hint(current?.let { Format.time(it.timeMinutes) } ?: "")
                    }
                    Panel(Modifier.weight(1f), onClick = { tab("planner") }) {
                        Hint("Next")
                        Text(next?.name ?: "—", maxLines = 2)
                        Hint(next?.let { Format.time(it.timeMinutes) } ?: "")
                    }
                }
            }
            item {
                Panel(onClick = { tab("reminders") }) {
                    Hint("Movement reminder")
                    if (reminder == null) Text("None active. Tap to set one up.")
                    else {
                        Text(reminder.title, style = MaterialTheme.typography.titleMedium)
                        Text("In ${Format.clock(((reminder.nextAt - time) / 1000).toInt())}")
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip({ tab("notes") }, { Text("Notes") }, leadingIcon = { Icon(Icons.Outlined.Description, null) })
                    AssistChip({ tab("activity") }, { Text("Record activity") }, leadingIcon = { Icon(Icons.Outlined.TaskAlt, null) })
                    AssistChip({ open("timer") }, { Text("Timer") }, leadingIcon = { Icon(Icons.Outlined.Timer, null) })
                }
            }
            if (items.isNotEmpty()) item { Text("Exercises", style = MaterialTheme.typography.titleMedium) }
            items(items.sortedBy { it.record.completed }, key = { it.exerciseId }) { item ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.animateItem()) {
                    DoneBox(model, item)
                    Text(
                        item.name, Modifier.weight(1f),
                        textDecoration = if (item.record.completed) TextDecoration.LineThrough else null,
                    )
                    Hint(Format.target(item.record.targets))
                }
            }
            if (notes.isNotEmpty()) item { Text("Recent notes", style = MaterialTheme.typography.titleMedium) }
            items(notes.take(3), key = { "note${it.id}" }) { note ->
                Panel(onClick = { open("note/${note.id}") }) {
                    Text(note.title.ifBlank { "Untitled" })
                    if (note.plainText.isNotBlank()) Hint(note.plainText.take(80))
                }
            }
            item {
                val entry = daily.firstOrNull { it.day == today.toEpochDay() }
                Panel(onClick = { journal = true }) {
                    Text("Daily note", style = MaterialTheme.typography.titleMedium)
                    Hint(entry?.text?.ifBlank { null } ?: "How did your day go?")
                    if (!entry?.tomorrow.isNullOrBlank()) Hint("Tomorrow: ${entry?.tomorrow}")
                }
            }
        }
    }

    if (capture) ModalBottomSheet({ capture = false }) {
        fun choose(action: () -> Unit) { capture = false; action() }
        listOf(
            "New note" to { choose { open("note/0") } },
            "Add exercise" to { choose { model.pendingAdd.value = "exercise"; tab("planner") } },
            "Add reminder" to { choose { model.pendingAdd.value = "reminder"; tab("reminders") } },
            "Record activity" to { choose { tab("activity") } },
        ).forEach { (label, action) ->
            TextButton(action, Modifier.fillMaxWidth().height(56.dp)) { Text(label) }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (journal) {
        val day = today.toEpochDay()
        val entry = daily.firstOrNull { it.day == day } ?: DailyNote(day)
        var text by remember { mutableStateOf(entry.text) }
        var tomorrow by remember { mutableStateOf(entry.tomorrow) }
        AlertDialog(
            onDismissRequest = { journal = false },
            title = { Text("Daily note") },
            text = {
                Column {
                    TextInput("How the day went", text, single = false) { text = it }
                    TextInput("For tomorrow", tomorrow, single = false) { tomorrow = it }
                }
            },
            confirmButton = {
                TextButton({
                    model.act { repository.saveDaily(DailyNote(day, text, tomorrow)) }
                    journal = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ journal = false }) { Text("Cancel") } },
        )
    }
}
