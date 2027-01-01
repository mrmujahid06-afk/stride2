package com.stride.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.stride.app.data.ScheduleState
import com.stride.core.Format
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

private val tabs = listOf(
    Triple("today", "Today", Icons.Outlined.Dashboard),
    Triple("notes", "Notes", Icons.Outlined.Description),
    Triple("planner", "Planner", Icons.Outlined.EventNote),
    Triple("activity", "Activity", Icons.Outlined.TaskAlt),
    Triple("reminders", "Reminders", Icons.Outlined.NotificationsActive),
)

fun wallTime(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).let { Format.time(it.hour * 60 + it.minute) }

/** Current time, ticking once a second while shown. */
@Composable
fun now(): Long {
    val value by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(500)
        }
    }
    return value
}

@Composable
fun Root(model: MainViewModel) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val snackbar = remember { SnackbarHostState() }
    val message by model.message.collectAsStateWithLifecycle()
    val requested by model.requestedRoute.collectAsStateWithLifecycle()

    fun tab(target: String) = nav.navigate(target) {
        popUpTo("today") { saveState = true }
        launchSingleTop = true
        restoreState = target != "today"
    }

    LaunchedEffect(message) {
        message?.let { snackbar.showSnackbar(it); model.message.value = null }
    }
    LaunchedEffect(requested, route) {
        val target = requested ?: return@LaunchedEffect
        if (route == null) return@LaunchedEffect
        model.requestedRoute.value = null
        if (tabs.any { it.first == target }) tab(target) else nav.navigate(target)
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (tabs.any { it.first == route }) Column {
                ActiveBanner(model, onTimer = { nav.navigate("timer") }, onReminders = { tab("reminders") })
                NavigationBar {
                    tabs.forEach { (target, label, icon) ->
                        NavigationBarItem(
                            selected = route == target,
                            onClick = { tab(target) },
                            icon = { Icon(icon, null) },
                            label = { Text(label, maxLines = 1) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, "today", Modifier.padding(padding).consumeWindowInsets(padding)) {
            composable("today") {
                DashboardScreen(model, open = { nav.navigate(it) }, tab = ::tab)
            }
            composable("notes") { NotesScreen(model) { nav.navigate("note/$it") } }
            composable("planner") { PlannerScreen(model, open = { nav.navigate(it) }) }
            composable("activity") { ActivityScreen(model) { nav.navigate("timer") } }
            composable("reminders") { RemindersScreen(model) }
            composable("timer") { TimerScreen(model) { nav.popBackStack() } }
            composable("settings") { SettingsScreen(model) { nav.popBackStack() } }
            composable("note/{id}", listOf(navArgument("id") { type = NavType.LongType })) {
                EditorScreen(model, it.arguments?.getLong("id") ?: 0) { nav.popBackStack() }
            }
        }
    }
}

/** Always-visible status of a running timer or the next movement reminder. */
@Composable
private fun ActiveBanner(model: MainViewModel, onTimer: () -> Unit, onReminders: () -> Unit) {
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val timer by model.app.timer.state.collectAsStateWithLifecycle()
    val next = reminders.filter { it.nextAt > 0 }.minByOrNull { it.nextAt }
    AnimatedVisibility(timer.active || next != null) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            if (timer.active) {
                val time = now()
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onTimer).padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${timer.label.ifBlank { "Timer" }} · ${Format.clock(timer.shown(time))}", Modifier.weight(1f))
                    TextButton({ model.app.timer.reset() }) { Text(if (timer.rest) "Skip" else "Cancel") }
                }
            } else if (next != null) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onReminders).padding(start = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val about = if (next.state == ScheduleState.APPROXIMATE) "around " else "at "
                    Text("${next.title} · $about${wallTime(next.nextAt)}", Modifier.weight(1f), maxLines = 1)
                    TextButton({ model.act { scheduler.pause(next) } }) { Text("Pause") }
                }
            }
        }
    }
}
