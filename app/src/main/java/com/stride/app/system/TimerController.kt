package com.stride.app.system

import android.content.Context
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import com.stride.app.App
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TimerState(
    val countdown: Boolean = true,
    val total: Int = 60,
    /** Wall clock time the current run began; 0 while paused or idle. */
    val startedAt: Long = 0,
    val banked: Long = 0,
    val exerciseId: Long = 0,
    val label: String = "",
    val rest: Boolean = false,
) {
    val running get() = startedAt > 0
    val active get() = running || banked > 0
    fun elapsedMs(now: Long) = banked + if (running) now - startedAt else 0
    fun elapsed(now: Long) = (elapsedMs(now) / 1000).toInt()
    fun shown(now: Long) =
        if (countdown) ((total * 1000L - elapsedMs(now) + 999) / 1000).toInt().coerceAtLeast(0) else elapsed(now)
}

/**
 * Time is derived from timestamps, not counted, so it stays correct in the background.
 * State is persisted so a killed process picks up where it was.
 */
class TimerController(private val app: App) {
    private val prefs = app.getSharedPreferences("timer", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(load())
    val state = mutable.asStateFlow()
    private var watcher: Job? = null

    init { watch() }

    private fun load() = TimerState(
        prefs.getBoolean("countdown", true), prefs.getInt("total", 60), prefs.getLong("startedAt", 0),
        prefs.getLong("banked", 0), prefs.getLong("exercise", 0), prefs.getString("label", "") ?: "",
        prefs.getBoolean("rest", false),
    )

    private fun set(s: TimerState) {
        mutable.update { s }
        prefs.edit().putBoolean("countdown", s.countdown).putInt("total", s.total)
            .putLong("startedAt", s.startedAt).putLong("banked", s.banked)
            .putLong("exercise", s.exerciseId).putString("label", s.label).putBoolean("rest", s.rest).apply()
        watch()
    }

    private fun watch() {
        watcher?.cancel()
        val s = mutable.value
        if (!s.running || !s.countdown) return
        watcher = app.scope.launch {
            delay((s.total * 1000L - s.elapsedMs(System.currentTimeMillis())).coerceAtLeast(0))
            completed()
        }
    }

    private suspend fun completed() {
        val s = mutable.value
        // In the background the alarm posts a notification instead of this in-app signal.
        if (app.foreground) {
            app.scheduler.timer(null)
            signal()
        }
        mutable.value = s.copy(startedAt = 0, banked = 0)
        prefs.edit().putLong("startedAt", 0).putLong("banked", 0).apply()
        if (s.exerciseId != 0L) app.repository.addTime(s.exerciseId, s.total)
    }

    private suspend fun signal() {
        val settings = app.settings.current()
        if (settings.timerSound) {
            RingtoneManager.getRingtone(app, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
        }
        if (settings.timerVibrate) {
            app.getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 300, 150, 300), -1))
        }
    }

    fun configure(countdown: Boolean, total: Int, exerciseId: Long = 0, label: String = "") {
        app.scheduler.timer(null)
        set(TimerState(countdown, total.coerceAtLeast(1), exerciseId = exerciseId, label = label))
    }

    fun start() {
        val s = mutable.value
        if (s.running) return
        val now = System.currentTimeMillis()
        if (s.countdown) app.scheduler.timer(now + s.total * 1000L - s.banked)
        set(s.copy(startedAt = now))
    }

    fun pause() {
        val s = mutable.value
        if (!s.running) return
        app.scheduler.timer(null)
        set(s.copy(banked = s.elapsedMs(System.currentTimeMillis()), startedAt = 0))
    }

    /** Stops and records the time actually spent against the chosen exercise. */
    fun finish() {
        val s = mutable.value
        val seconds = s.elapsed(System.currentTimeMillis())
        app.scheduler.timer(null)
        set(s.copy(startedAt = 0, banked = 0, rest = false))
        if (s.exerciseId != 0L && seconds > 0) app.scope.launch { app.repository.addTime(s.exerciseId, seconds) }
    }

    fun reset() {
        app.scheduler.timer(null)
        set(mutable.value.copy(startedAt = 0, banked = 0, rest = false))
    }

    fun rest(seconds: Int) {
        if (mutable.value.active) return
        set(TimerState(true, seconds, label = "Rest", rest = true))
        start()
    }
}
