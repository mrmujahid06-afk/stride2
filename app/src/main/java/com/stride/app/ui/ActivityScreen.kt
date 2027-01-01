package com.stride.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.DayItem
import com.stride.app.data.Record
import com.stride.app.data.dayItems
import com.stride.core.Format
import com.stride.core.TrackType
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@Composable
fun ActivityScreen(model: MainViewModel, openTimer: () -> Unit) {
    val today by model.today.collectAsStateWithLifecycle()
    val exercises by model.exercises.collectAsStateWithLifecycle()
    val records by model.records.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(0) }
    // Days before today; storing the offset keeps "today" correct after midnight.
    var back by rememberSaveable { mutableStateOf(0L) }
    val date = today.minusDays(back)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Title("Activity", Modifier.padding(horizontal = 16.dp)) {
            IconButton(openTimer) { Icon(Icons.Outlined.Timer, "Exercise timer") }
        }
        TabRow(tab) {
            listOf("Record", "Progress", "Calendar").forEachIndexed { i, label ->
                Tab(tab == i, { tab = i }, text = { Text(label) })
            }
        }
        when (tab) {
            0 -> {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ back++ }) { Icon(Icons.Outlined.ChevronLeft, "Previous day") }
                    Text(
                        when (back) {
                            0L -> "Today"
                            1L -> "Yesterday"
                            else -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy"))
                        },
                        Modifier.weight(1f).clickable { back = 0 },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    IconButton({ back-- }, enabled = back > 0) { Icon(Icons.Outlined.ChevronRight, "Next day") }
                }
                val items = dayItems(date, exercises, records)
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (items.isEmpty()) item { Hint("No exercises for this day.") }
                    items(items, key = { "${date.toEpochDay()}-${it.exerciseId}" }) {
                        RecordCard(model, it, date == today, openTimer)
                    }
                }
            }
            1 -> Progress(model, today, records)
            else -> CalendarView(today, records) { back = today.toEpochDay() - it.toEpochDay(); tab = 0 }
        }
    }
}

@Composable
private fun RecordCard(model: MainViewModel, item: DayItem, isToday: Boolean, openTimer: () -> Unit) {
    val r = item.record
    fun save(next: Record) {
        // Reaching the target ticks the box; it can still be unticked by hand.
        val t = next.targets
        val reached = when (t.type) {
            TrackType.REPS -> next.actualReps >= t.reps && next.actualSets >= t.sets
            TrackType.DURATION -> next.actualSeconds >= t.seconds
            TrackType.CHECK -> false
        }
        model.act { repository.saveRecord(next.copy(completed = next.completed || reached)) }
    }
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            DoneBox(model, item)
            Column(Modifier.weight(1f)) {
                Text(item.name, style = MaterialTheme.typography.titleMedium)
                Hint("Target: ${Format.target(r.targets)}")
            }
            if (r.id != 0L) IconButton({ model.act { repository.deleteRecord(r) } }) {
                Icon(Icons.Outlined.Delete, "Clear record")
            }
        }
        item.exercise?.instructions?.takeIf { it.isNotBlank() }?.let { Hint(it) }
        when (r.targets.type) {
            TrackType.REPS -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.targetSets > 0) NumberField("Sets done", r.actualSets, Modifier.weight(1f)) {
                    if (it != r.actualSets) save(r.copy(actualSets = it))
                }
                NumberField("Reps done", r.actualReps, Modifier.weight(1f)) {
                    if (it != r.actualReps) save(r.copy(actualReps = it))
                }
            }
            TrackType.DURATION -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Minutes", r.actualSeconds / 60, Modifier.weight(1f)) {
                        val total = it * 60 + r.actualSeconds % 60
                        if (total != r.actualSeconds) save(r.copy(actualSeconds = total))
                    }
                    NumberField("Seconds", r.actualSeconds % 60, Modifier.weight(1f)) {
                        val total = r.actualSeconds / 60 * 60 + it
                        if (total != r.actualSeconds) save(r.copy(actualSeconds = total))
                    }
                }
                if (isToday && item.exercise != null) Row {
                    TextButton({
                        model.app.timer.configure(false, 1, item.exerciseId, item.name)
                        openTimer()
                    }) { Text("Stopwatch") }
                    TextButton({
                        model.app.timer.configure(true, r.targetSeconds, item.exerciseId, item.name)
                        openTimer()
                    }) { Text("Countdown") }
                }
            }
            TrackType.CHECK -> {}
        }
    }
}

@Composable
private fun Progress(model: MainViewModel, today: LocalDate, records: List<Record>) {
    var days by rememberSaveable { mutableStateOf(7) }
    var detail by remember { mutableStateOf<Long?>(null) }
    val from = today.toEpochDay() - days + 1
    val range = records.filter { it.day in from..today.toEpochDay() }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Chips(listOf(7, 30, 365), days, { if (it == 7) "Week" else if (it == 30) "Month" else "Year" }) { days = it } }
        item {
            Panel {
                Text("${range.count { it.completed }} completed", style = MaterialTheme.typography.titleLarge)
                Hint("on ${range.filter { it.completed }.map { it.day }.distinct().size} of the last $days days")
                Hint("${range.sumOf { it.totalReps }} total repetitions")
                Hint("${Format.duration(range.sumOf { it.actualSeconds })} total exercise time")
                val perDay = (from..today.toEpochDay()).map { d -> range.count { it.day == d && it.completed }.toFloat() }
                Bars(if (days > 31) perDay.chunked(7).map { it.sum() } else perDay)
                Hint(if (days > 31) "Completions per week" else "Completions per day")
            }
        }
        val byExercise = range.groupBy { it.exerciseId }.values.toList()
        if (byExercise.isNotEmpty()) item { Text("By exercise", style = MaterialTheme.typography.titleMedium) }
        items(byExercise, key = { it.first().exerciseId }) { list ->
            Panel(onClick = { detail = list.first().exerciseId }) {
                Text(list.maxBy { it.day }.name)
                val reps = list.sumOf { it.totalReps }
                val seconds = list.sumOf { it.actualSeconds }
                Hint(
                    listOfNotNull(
                        "${list.count { it.completed }} times",
                        if (reps > 0) "$reps reps" else null,
                        if (seconds > 0) Format.duration(seconds) else null,
                    ).joinToString(" · ")
                )
            }
        }
    }

    detail?.let { id ->
        val history = records.filter { it.exerciseId == id }.sortedBy { it.day }
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(history.lastOrNull()?.name ?: "History") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Bars(history.takeLast(30).map {
                        (if (it.actualSeconds > 0) it.actualSeconds else if (it.totalReps > 0) it.totalReps else if (it.completed) 1 else 0).toFloat()
                    })
                    Hint("Last 30 records")
                    history.reversed().forEach {
                        val amount = when {
                            it.actualSeconds > 0 -> Format.duration(it.actualSeconds)
                            it.totalReps > 0 -> "${it.totalReps} reps"
                            else -> ""
                        }
                        Text("${LocalDate.ofEpochDay(it.day)}  $amount ${if (it.completed) "✓" else ""}")
                    }
                }
            },
            confirmButton = { TextButton({ detail = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun CalendarView(today: LocalDate, records: List<Record>, pick: (LocalDate) -> Unit) {
    var offset by rememberSaveable { mutableStateOf(0L) }
    val month = YearMonth.from(today).minusMonths(offset)
    val done = records.filter { it.completed }.groupingBy { it.day }.eachCount()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ offset++ }) { Icon(Icons.Outlined.ChevronLeft, "Previous month") }
            Text(
                month.format(DateTimeFormatter.ofPattern("MMMM yyyy")), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton({ offset-- }, enabled = offset > 0) { Icon(Icons.Outlined.ChevronRight, "Next month") }
        }
        Row { listOf("M", "T", "W", "T", "F", "S", "S").forEach { Box(Modifier.weight(1f), Alignment.Center) { Hint(it) } } }
        val lead = month.atDay(1).dayOfWeek.value - 1
        (0 until (lead + month.lengthOfMonth() + 6) / 7).forEach { week ->
            Row {
                (0..6).forEach { column ->
                    val number = week * 7 + column - lead + 1
                    Box(Modifier.weight(1f).aspectRatio(1f).padding(3.dp), Alignment.Center) {
                        if (number in 1..month.lengthOfMonth()) {
                            val date = month.atDay(number)
                            val marked = done.containsKey(date.toEpochDay())
                            Box(
                                Modifier.fillMaxSize().clip(CircleShape)
                                    .background(
                                        if (marked) MaterialTheme.colorScheme.primary
                                        else if (date == today) MaterialTheme.colorScheme.primaryContainer
                                        else androidx.compose.ui.graphics.Color.Transparent
                                    )
                                    .clickable(enabled = !date.isAfter(today)) { pick(date) },
                                Alignment.Center,
                            ) {
                                Text(
                                    "$number",
                                    color = if (marked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
        Hint("Filled days have at least one completed exercise. Tap a day to view or correct it.")
    }
}
