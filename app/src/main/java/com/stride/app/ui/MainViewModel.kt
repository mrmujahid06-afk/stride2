package com.stride.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stride.app.App
import com.stride.app.data.Settings
import com.stride.app.data.dayItems
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val repo = app.repository

    private fun <T> Flow<T>.state(initial: T) =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val settings = app.settings.flow.state(Settings())
    val notes = repo.notes.state(emptyList())
    val exercises = repo.exercises.state(emptyList())
    val records = repo.records.state(emptyList())
    val reminders = repo.reminders.state(emptyList())
    val templates = repo.templates.state(emptyList())
    val daily = repo.daily.state(emptyList())

    /** Changes at midnight, so "today" never goes stale on an open screen. */
    private val date = flow {
        while (true) {
            emit(LocalDate.now())
            delay(15_000)
        }
    }.distinctUntilChanged()

    val today = date.state(LocalDate.now())
    val todayItems = combine(date, repo.exercises, repo.records) { d, e, r -> dayItems(d, e, r) }
        .state(emptyList())

    val requestedRoute = MutableStateFlow<String?>(null)
    val permissionTick = MutableStateFlow(0)
    val message = MutableStateFlow<String?>(null)
    /** "exercise" or "reminder" when quick capture wants a new-item dialog opened. */
    val pendingAdd = MutableStateFlow<String?>(null)

    /** Runs work that must finish even if the screen closes, and reports failures. */
    fun act(success: String? = null, block: suspend App.() -> Unit) {
        app.scope.launch {
            try {
                app.block()
                if (success != null) message.value = success
            } catch (e: Exception) {
                message.value = "That didn't work: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    fun save(s: Settings) = act { settings.save(s); scheduler.scheduleSession() }
}
