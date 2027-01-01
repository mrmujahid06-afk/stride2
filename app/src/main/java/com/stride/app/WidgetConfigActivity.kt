package com.stride.app

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.system.WidgetConfig
import com.stride.app.system.Widgets
import com.stride.app.ui.MainViewModel
import com.stride.app.ui.StrideTheme
import com.stride.app.ui.SwitchRow

class WidgetConfigActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        setContent {
            StrideTheme(model) {
                val notes by model.notes.collectAsStateWithLifecycle()
                var config by remember { mutableStateOf(WidgetConfig.load(this, id)) }
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Widget", style = MaterialTheme.typography.headlineMedium)
                        Text("Show", style = MaterialTheme.typography.titleMedium)
                        (listOf(0L to "Everything planned today") +
                            notes.map { it.id to it.title.ifBlank { "Untitled" } }).forEach { (noteId, title) ->
                            Row(
                                Modifier.fillMaxWidth().clickable { config = config.copy(noteId = noteId) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(config.noteId == noteId, { config = config.copy(noteId = noteId) })
                                Text(title)
                            }
                        }
                        HorizontalDivider()
                        SwitchRow("Scheduled time", config.showTime) { config = config.copy(showTime = it) }
                        SwitchRow("Completion status", config.showStatus) { config = config.copy(showStatus = it) }
                        SwitchRow("Upcoming schedule", config.showUpcoming) { config = config.copy(showUpcoming = it) }
                        SwitchRow("Translucent background", config.translucent) { config = config.copy(translucent = it) }
                        Button(
                            onClick = {
                                config.save(this@WidgetConfigActivity, id)
                                Widgets.refresh(application)
                                setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) { Text("Save widget") }
                    }
                }
            }
        }
    }
}
