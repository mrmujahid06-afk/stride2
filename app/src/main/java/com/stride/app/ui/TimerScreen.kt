package com.stride.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.core.Format

@Composable
fun TimerScreen(model: MainViewModel, back: () -> Unit) {
    val timer = model.app.timer
    val state by timer.state.collectAsStateWithLifecycle()
    val items by model.todayItems.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val time = now()

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Exercise Timer", style = MaterialTheme.typography.titleLarge)
        }
        if (!state.active) Chips(listOf(true, false), state.countdown, { if (it) "Countdown" else "Stopwatch" }) {
            timer.configure(it, state.total, state.exerciseId, state.label)
        }
        Text(state.label.ifBlank { " " }, style = MaterialTheme.typography.titleMedium)
        Text(Format.clock(state.shown(time)), fontSize = 72.sp, style = MaterialTheme.typography.headlineLarge)
        if (state.countdown && !state.active) {
            Chips(listOf(30, 60, 120, 300, 600), state.total, { Format.duration(it) }) {
                timer.configure(true, it, state.exerciseId, state.label)
            }
            NumberField("Seconds", state.total, Modifier.width(180.dp)) {
                if (it > 0) timer.configure(true, it, state.exerciseId, state.label)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ if (state.running) timer.pause() else timer.start() }, Modifier.height(56.dp)) {
                Text(if (state.running) "Pause" else if (state.active) "Resume" else "Start")
            }
            if (state.active) {
                FilledTonalButton({ timer.finish() }, Modifier.height(56.dp)) { Text("Finish") }
                OutlinedButton({ timer.reset() }, Modifier.height(56.dp)) { Text("Discard") }
            }
        }
        if (!state.active) {
            Text("Save the time to", style = MaterialTheme.typography.titleMedium)
            val options = listOf(0L to "Nothing") + items.map { it.exerciseId to it.name }
            Chips(options.map { it.first }, state.exerciseId, { id -> options.first { it.first == id }.second }) { id ->
                timer.configure(state.countdown, state.total, id, if (id == 0L) "" else options.first { it.first == id }.second)
            }
        }
        SwitchRow("Sound at zero", settings.timerSound) { model.save(settings.copy(timerSound = it)) }
        SwitchRow("Vibrate at zero", settings.timerVibrate) { model.save(settings.copy(timerVibrate = it)) }
        Hint("In the background, the end of a countdown arrives as a notification.")
    }
}
