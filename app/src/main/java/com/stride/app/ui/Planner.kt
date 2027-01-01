package com.stride.app.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.Exercise
import com.stride.app.data.Template
import com.stride.core.Days
import com.stride.core.ExerciseParser
import com.stride.core.Format
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun PlannerScreen(model: MainViewModel, open: (String) -> Unit) {
    val exercises by model.exercises.collectAsStateWithLifecycle()
    val templates by model.templates.collectAsStateWithLifecycle()
    val today by model.todayItems.collectAsStateWithLifecycle()
    val pending by model.pendingAdd.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Exercise?>(null) }
    var applying by remember { mutableStateOf<Template?>(null) }
    var template by remember { mutableStateOf<Template?>(null) }

    LaunchedEffect(pending) {
        if (pending == "exercise") {
            editing = Exercise(name = "")
            model.pendingAdd.value = null
        }
    }
    val done = today.filter { it.record.completed }.map { it.exerciseId }.toSet()
    val groups = exercises.groupBy { it.section to it.timeMinutes }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton({ editing = Exercise(name = "") }) { Icon(Icons.Outlined.Add, "Add exercise") }
        },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Title("Exercise Planner") }
            item {
                Text("Routines", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    templates.forEach { t -> AssistChip({ applying = t }, { Text(t.name) }) }
                    AssistChip({ template = Template(name = "Custom Routine", items = "[]") }, { Text("+ New") })
                }
            }
            if (exercises.isEmpty()) item {
                Hint("Write an exercise list in a note, apply a routine, or tap + to add one.")
            }
            groups.forEach { (key, list) ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(key.first.ifBlank { "Exercises" }, style = MaterialTheme.typography.titleMedium)
                            Hint(Format.time(key.second))
                        }
                        TextButton({
                            model.act("Saved as a routine") {
                                repository.saveTemplate(key.first.ifBlank { "Custom Routine" }, list)
                            }
                        }) { Text("Save routine") }
                    }
                }
                items(list, key = { it.id }) { e ->
                    Panel(onClick = { editing = e }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.name)
                                Hint(
                                    listOf(Format.target(e.targets), e.category, e.description)
                                        .filter { it.isNotBlank() }.joinToString(" · ")
                                )
                            }
                            if (e.id in done) Icon(Icons.Outlined.CheckCircle, "Done today", tint = MaterialTheme.colorScheme.primary)
                            if (e.noteId != null) IconButton({ open("note/${e.noteId}") }) {
                                Icon(Icons.Outlined.Description, "Open note")
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { ExerciseDialog(model, it) { editing = null } }

    applying?.let { t ->
        var time by remember { mutableStateOf(9 * 60) }
        var days by remember { mutableStateOf(Days.ALL) }
        AlertDialog(
            onDismissRequest = { applying = null },
            title = { Text(t.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val array = remember(t) { JSONArray(t.items) }
                    for (i in 0 until array.length()) Text("• ${array.getJSONObject(i).getString("name")}")
                    TimeButton("Time", time) { time = it }
                    DayPicker(days) { days = it }
                }
            },
            confirmButton = {
                TextButton({
                    model.act("Added to your planner") { repository.applyTemplate(t, time, days) }
                    applying = null
                }) { Text("Add to planner") }
            },
            dismissButton = {
                Row {
                    TextButton({ template = t; applying = null }) { Text("Edit") }
                    TextButton({ model.act { repository.deleteTemplate(t) }; applying = null }) { Text("Delete") }
                }
            },
        )
    }

    template?.let { t -> TemplateDialog(model, t) { template = null } }
}

/** A routine is edited as plain lines, read by the same parser as notes. */
@Composable
private fun TemplateDialog(model: MainViewModel, t: Template, close: () -> Unit) {
    val original = remember {
        JSONArray(t.items).let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    }
    var name by remember { mutableStateOf(t.name) }
    var lines by remember {
        mutableStateOf(original.joinToString("\n") { o ->
            val target = com.stride.core.Targets(o.optInt("reps"), o.optInt("sets"), o.optInt("seconds"))
            if (target.type == com.stride.core.TrackType.CHECK) o.getString("name")
            else "${o.getString("name")} - ${Format.target(target).replace("×", "x")}"
        })
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Routine") },
        text = {
            Column {
                TextInput("Name", name) { name = it }
                TextInput("One exercise per line", lines, single = false) { lines = it }
                Hint("For example: Squats - 3x15")
            }
        },
        confirmButton = {
            TextButton({
                val array = JSONArray()
                lines.lines().mapNotNull(ExerciseParser::parseItem).forEach { (n, target, _) ->
                    val kept = original.firstOrNull { it.optString("name") == n }
                    val o = kept?.let { JSONObject(it.toString()) } ?: JSONObject()
                    array.put(o.put("name", n).put("reps", target.reps).put("sets", target.sets).put("seconds", target.seconds))
                }
                model.act { database.extras().putTemplate(t.copy(name = name.ifBlank { "Custom Routine" }, items = array.toString())) }
                close()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@Composable
fun ExerciseDialog(model: MainViewModel, initial: Exercise, close: () -> Unit) {
    var e by remember { mutableStateOf(initial) }
    var updateNote by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (initial.id == 0L) "New exercise" else "Edit exercise") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextInput("Name", e.name) { e = e.copy(name = it) }
                TextInput("Routine", e.section) { e = e.copy(section = it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Sets", e.sets, Modifier.weight(1f)) { e = e.copy(sets = it) }
                    NumberField("Reps", e.reps, Modifier.weight(1f)) { e = e.copy(reps = it) }
                }
                NumberField("Duration in seconds", e.seconds, Modifier.fillMaxWidth()) { e = e.copy(seconds = it) }
                TimeButton("Time", e.timeMinutes) { e = e.copy(timeMinutes = it) }
                if (e.timeMinutes != null) TextButton({ e = e.copy(timeMinutes = null) }) { Text("Clear time") }
                DayPicker(e.daysMask) { e = e.copy(daysMask = it) }
                TextInput("Category", e.category) { e = e.copy(category = it) }
                TextInput("Description", e.description, single = false) { e = e.copy(description = it) }
                TextInput("Instructions", e.instructions, single = false) { e = e.copy(instructions = it) }
                if (e.noteId != null) {
                    SwitchRow("Also update the line in the note", updateNote) { updateNote = it }
                    if (updateNote) Hint("Rewrites name and target; that line loses its text formatting.")
                }
                if (initial.id != 0L) TextButton({
                    model.act { repository.removeExercise(initial) }
                    close()
                }) { Text("Remove from planner", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                {
                    model.act { repository.saveExercise(e.copy(name = e.name.trim()), updateNote) }
                    close()
                },
                enabled = e.name.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}
