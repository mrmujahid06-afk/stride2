package com.stride.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.ThemeMode
import com.stride.app.system.Widgets
import java.time.LocalDate

@Composable
fun SettingsScreen(model: MainViewModel, back: () -> Unit) {
    val s by model.settings.collectAsStateWithLifecycle()
    var restoreFrom by remember { mutableStateOf<android.net.Uri?>(null) }
    val stamp = LocalDate.now().toString()

    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) model.act("Backup saved") { this.backup.export(uri) }
    }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) model.act("Records exported") { this.backup.exportRecordsCsv(uri) }
    }
    val text = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null) model.act("Notes exported") { this.backup.exportNotes(uri) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreFrom = it }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text("Settings", style = MaterialTheme.typography.titleLarge)
        }
        Panel {
            Text("Theme", style = MaterialTheme.typography.titleMedium)
            Chips(ThemeMode.entries, s.theme, { it.name.lowercase().replaceFirstChar(Char::uppercase) }) {
                model.save(s.copy(theme = it))
            }
            Text("Accent")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                accentPresets.forEach { c ->
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(Color(c))
                            .border(if (s.accent == c) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            .clickable { model.save(s.copy(accent = c)) }
                    )
                }
            }
            var hue by remember(s.accent) {
                mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(s.accent, it) }[0])
            }
            Text("Custom colour")
            Slider(
                hue, { hue = it }, valueRange = 0f..359f,
                onValueChangeFinished = { model.save(s.copy(accent = Color.hsv(hue, 0.6f, 0.55f).toArgb())) },
            )
        }
        Panel {
            Text("Exercise", style = MaterialTheme.typography.titleMedium)
            SwitchRow("Notify at scheduled exercise times", s.sessionAlerts) { model.save(s.copy(sessionAlerts = it)) }
            Text("Rest timer after completing an exercise")
            Chips(listOf(0, 30, 60, 90), s.restSeconds, { if (it == 0) "Off" else "$it sec" }) {
                model.save(s.copy(restSeconds = it))
            }
        }
        Panel {
            Text("Your data", style = MaterialTheme.typography.titleMedium)
            Hint("Everything stays on this phone. Backups are zip files containing JSON and your pictures.")
            TextButton({ backup.launch("stride-backup-$stamp.zip") }) { Text("Back up everything") }
            TextButton({ pick.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Restore a backup") }
            TextButton({ csv.launch("stride-records-$stamp.csv") }) { Text("Export activity as CSV") }
            TextButton({ text.launch("stride-notes-$stamp.md") }) { Text("Export notes as text") }
        }
    }

    restoreFrom?.let { uri ->
        Confirm(
            "Restore backup?", "This replaces all notes, exercises, history and reminders on this phone.",
            "Replace", { restoreFrom = null },
        ) {
            model.act("Backup restored") {
                val old = database.reminders().all()
                // Throws before changing anything if the file is bad.
                this.backup.restore(uri)
                // Then drop alarms belonging to the replaced data.
                old.forEach { scheduler.cancel(it.id) }
                scheduler.rescheduleAll()
                Widgets.refresh(this)
            }
        }
    }
}
