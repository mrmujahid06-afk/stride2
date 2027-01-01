package com.stride.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.Reminder
import com.stride.app.data.ReminderStyle
import com.stride.app.data.ScheduleState
import com.stride.core.Days
import com.stride.core.Format

private val presets = listOf(
    Reminder(preset = "Desk Worker", intervalMinutes = 30),
    Reminder(
        preset = "Short Break", intervalMinutes = 15, title = "Short break",
        message = "Look away, roll your shoulders and stand for a minute.",
    ),
    Reminder(
        preset = "Focus Mode", intervalMinutes = 50, startMinute = 9 * 60, endMinute = 12 * 60,
        title = "Focus block done", message = "Get up and move before the next block.",
    ),
    Reminder(preset = "Custom", intervalMinutes = 10),
)

private fun Context.openSettings(action: String, withPackage: Boolean = true) {
    val intent = Intent(action)
    if (withPackage) intent.data = Uri.parse("package:$packageName")
    runCatching { startActivity(intent) }.onFailure {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
    }
}

private fun status(r: Reminder) = when {
    !r.enabled -> "Stopped"
    r.paused -> "Paused"
    r.state == ScheduleState.FAILED -> "Not scheduled: Android refused the alarm"
    r.nextAt == 0L -> "Not scheduled: check the active days"
    r.state == ScheduleState.APPROXIMATE -> "Next around ${wallTime(r.nextAt)} (may be late)"
    else -> "Next at ${wallTime(r.nextAt)}"
}

@Composable
fun RemindersScreen(model: MainViewModel) {
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val pending by model.pendingAdd.collectAsStateWithLifecycle()
    // Re-read permission state whenever the app resumes.
    val tick by model.permissionTick.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Reminder?>(null) }
    val context = LocalContext.current
    val notifications = model.app.notifications
    var allowed by remember(tick) { mutableStateOf(notifications.allowed()) }
    val exact = remember(tick) { model.app.scheduler.canExact() }
    val restricted = remember(tick) { model.app.scheduler.batteryRestricted() }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = notifications.allowed()
    }
    fun askNotifications() {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LaunchedEffect(pending) {
        if (pending == "reminder") {
            editing = presets.last()
            model.pendingAdd.value = null
        }
    }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Title("Reminders") }
        if (!allowed && reminders.isNotEmpty()) item {
            Panel {
                Text("Notifications are off", color = MaterialTheme.colorScheme.error)
                Hint("Alarms may run, but you will not see or hear them.")
                Row {
                    TextButton({ askNotifications() }) { Text("Allow") }
                    TextButton({
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        )
                    }) { Text("Open settings") }
                }
            }
        }
        if (!exact && reminders.isNotEmpty()) item {
            Panel {
                Text("Timing is approximate")
                Hint("Without exact alarm access Android can delay reminders by several minutes or more.")
                TextButton({
                    if (Build.VERSION.SDK_INT >= 31) context.openSettings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                }) { Text("Allow exact alarms") }
            }
        }
        if (restricted && reminders.isNotEmpty()) item {
            Panel {
                Text("Battery settings can affect reliability")
                Hint(
                    "Some phones stop background apps. If reminders go missing, set Stride to unrestricted. " +
                        "Force-stopping the app cancels alarms until you open it again."
                )
                TextButton({
                    context.openSettings(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, withPackage = false)
                }) { Text("Battery settings") }
            }
        }
        item {
            Text("New from preset", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { p -> AssistChip({ editing = p }, { Text(p.preset) }) }
            }
        }
        items(reminders, key = { it.id }) { r ->
            Panel(onClick = { editing = r }) {
                Text(r.title, style = MaterialTheme.typography.titleMedium)
                Hint("Every ${r.intervalMinutes} min · ${Format.time(r.startMinute)} to ${Format.time(r.endMinute)}")
                Text(
                    status(r),
                    color = if (r.state == ScheduleState.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.primary,
                )
                if (notifications.blocked(r)) Text("Blocked in system settings", color = MaterialTheme.colorScheme.error)
                Row {
                    if (r.enabled && !r.paused) TextButton({ model.act { scheduler.pause(r) } }) { Text("Pause") }
                    else TextButton({ model.act { scheduler.resume(r) } }) { Text(if (r.paused) "Resume" else "Start") }
                    if (r.enabled) TextButton({ model.act { scheduler.stop(r) } }) { Text("Stop") }
                }
            }
        }
    }

    editing?.let { initial ->
        ReminderDialog(
            initial,
            onDelete = if (initial.id == 0L) null else {
                { model.act { scheduler.delete(initial) }; editing = null }
            },
            onDismiss = { editing = null },
        ) {
            if (!notifications.allowed()) askNotifications()
            model.act { scheduler.save(it) }
            editing = null
        }
    }
}

@Composable
private fun ReminderDialog(initial: Reminder, onDelete: (() -> Unit)?, onDismiss: () -> Unit, onSave: (Reminder) -> Unit) {
    var r by remember { mutableStateOf(initial) }
    val ringtone = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            r = r.copy(soundUri = uri?.toString(), soundOn = uri != null)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(r.preset) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextInput("Title", r.title) { r = r.copy(title = it) }
                TextInput("Message", r.message, single = false) { r = r.copy(message = it) }
                Text("Every")
                Chips(listOf(5, 10, 15, 20, 30, 45, 60), r.intervalMinutes, { "$it min" }) { r = r.copy(intervalMinutes = it) }
                NumberField("Custom minutes", r.intervalMinutes, Modifier.fillMaxWidth()) { r = r.copy(intervalMinutes = it) }
                TimeButton("Start", r.startMinute) { r = r.copy(startMinute = it) }
                TimeButton("End", r.endMinute) { r = r.copy(endMinute = it) }
                Hint("The same start and end time means all day.")
                DayPicker(r.daysMask) { r = r.copy(daysMask = it) }
                SwitchRow("Sound", r.soundOn) { r = r.copy(soundOn = it) }
                if (r.soundOn) TextButton({
                    ringtone.launch(
                        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION or RingtoneManager.TYPE_ALARM)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, r.soundUri?.let(Uri::parse))
                    )
                }) { Text("Choose sound") }
                SwitchRow("Vibration", r.vibrate) { r = r.copy(vibrate = it) }
                Text("Notification style")
                Chips(ReminderStyle.entries, r.style, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) {
                    r = r.copy(style = it)
                }
                if (r.style == ReminderStyle.QUIET) Hint("Quiet reminders make no sound.")
                NumberField("Snooze minutes", r.snoozeMinutes, Modifier.fillMaxWidth()) { r = r.copy(snoozeMinutes = it) }
                SwitchRow("Enabled", r.enabled) { r = r.copy(enabled = it) }
                if (onDelete != null) TextButton(onDelete) { Text("Delete reminder", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                { onSave(r.copy(paused = false, snoozeAt = 0)) },
                enabled = r.intervalMinutes in 1..1440 && r.snoozeMinutes > 0 && r.title.isNotBlank() &&
                    r.daysMask and Days.ALL != 0,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
