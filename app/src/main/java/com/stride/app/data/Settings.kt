package com.stride.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val accent: Int = 0xFF3D6B5C.toInt(),
    val restSeconds: Int = 0,
    val sessionAlerts: Boolean = true,
    val timerSound: Boolean = true,
    val timerVibrate: Boolean = true,
    val seeded: Boolean = false,
)

private val Context.dataStore by preferencesDataStore("settings")

class SettingsStore(private val context: Context) {
    private val theme = intPreferencesKey("theme")
    private val accent = intPreferencesKey("accent")
    private val rest = intPreferencesKey("rest")
    private val sessions = booleanPreferencesKey("sessionAlerts")
    private val sound = booleanPreferencesKey("timerSound")
    private val vibrate = booleanPreferencesKey("timerVibrate")
    private val seeded = booleanPreferencesKey("seeded")

    val flow: Flow<Settings> = context.dataStore.data.map { p ->
        val d = Settings()
        Settings(
            theme = ThemeMode.entries.getOrElse(p[theme] ?: 0) { ThemeMode.SYSTEM },
            accent = p[accent] ?: d.accent,
            restSeconds = p[rest] ?: d.restSeconds,
            sessionAlerts = p[sessions] ?: d.sessionAlerts,
            timerSound = p[sound] ?: d.timerSound,
            timerVibrate = p[vibrate] ?: d.timerVibrate,
            seeded = p[seeded] ?: false,
        )
    }

    suspend fun current() = flow.first()

    suspend fun save(s: Settings) {
        context.dataStore.edit {
            it[theme] = s.theme.ordinal
            it[accent] = s.accent
            it[rest] = s.restSeconds
            it[sessions] = s.sessionAlerts
            it[sound] = s.timerSound
            it[vibrate] = s.timerVibrate
            it[seeded] = s.seeded
        }
    }
}
