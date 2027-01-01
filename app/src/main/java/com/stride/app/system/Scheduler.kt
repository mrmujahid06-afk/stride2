package com.stride.app.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import com.stride.app.MainActivity
import com.stride.app.data.AppDatabase
import com.stride.app.data.Reminder
import com.stride.app.data.ScheduleState
import com.stride.app.data.SettingsStore
import com.stride.core.ScheduleMath
import java.time.ZoneId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One pending alarm per reminder, identified by its data URI, so scheduling again
 * replaces it and duplicates are impossible. Each firing schedules the next.
 */
class Scheduler(
    private val context: Context,
    private val db: AppDatabase,
    private val settings: SettingsStore,
    private val notifications: Notifications,
) {
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val lock = Mutex()

    fun canExact() = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()

    fun batteryRestricted() =
        !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Returns the state Android actually accepted. */
    private fun set(at: Long, operation: PendingIntent, alarmClock: Boolean): ScheduleState = try {
        when {
            !canExact() -> {
                alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
                ScheduleState.APPROXIMATE
            }
            alarmClock -> {
                val show = PendingIntent.getActivity(
                    context, 3, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
                )
                alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), operation)
                ScheduleState.EXACT
            }
            else -> {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, operation)
                ScheduleState.EXACT
            }
        }
    } catch (e: SecurityException) {
        ScheduleState.FAILED
    } catch (e: IllegalStateException) {
        ScheduleState.FAILED
    }

    private suspend fun scheduleLocked(r: Reminder) {
        val op = broadcast(context, FIRE, r.id)
        alarms.cancel(op)
        val now = System.currentTimeMillis()
        val next = when {
            !r.enabled || r.paused -> null
            r.snoozeAt > now -> r.snoozeAt
            else -> ScheduleMath.nextInterval(
                now, r.intervalMinutes, r.startMinute, r.endMinute, r.daysMask, ZoneId.systemDefault(),
            )
        }
        // Doze throttles ordinary allow-while-idle alarms to about one per nine minutes,
        // so shorter intervals use an alarm clock, which shows the status bar alarm icon.
        val state = if (next == null) ScheduleState.OFF else set(next, op, r.intervalMinutes < 10)
        if (next != null) notifications.ensureChannel(r)
        val accepted = state == ScheduleState.EXACT || state == ScheduleState.APPROXIMATE
        db.reminders().upsert(r.copy(state = state, nextAt = if (accepted) next ?: 0 else 0))
    }

    suspend fun save(r: Reminder) = lock.withLock {
        val id = db.reminders().upsert(r)
        scheduleLocked(if (r.id == 0L) r.copy(id = id) else r)
    }

    /** Removes the alarm and notification without touching stored data. */
    fun cancel(id: Long) {
        alarms.cancel(broadcast(context, FIRE, id))
        notifications.cancel(id)
        notifications.removeChannels(id)
    }

    suspend fun delete(r: Reminder) = lock.withLock {
        cancel(r.id)
        db.reminders().delete(r.id)
    }

    suspend fun resume(r: Reminder) = save(r.copy(enabled = true, paused = false, snoozeAt = 0))
    suspend fun pause(r: Reminder) = save(r.copy(paused = true, snoozeAt = 0))
    suspend fun stop(r: Reminder) = save(r.copy(enabled = false, paused = false, snoozeAt = 0))

    suspend fun onAlarm(id: Long) = lock.withLock {
        val r = db.reminders().get(id) ?: return@withLock
        if (!r.enabled || r.paused) return@withLock
        notifications.showReminder(r)
        scheduleLocked(r.copy(snoozeAt = 0))
    }

    suspend fun onSnooze(id: Long) = lock.withLock {
        val r = db.reminders().get(id) ?: return@withLock
        notifications.cancel(id)
        scheduleLocked(r.copy(snoozeAt = System.currentTimeMillis() + r.snoozeMinutes * 60_000L))
    }

    suspend fun onPause(id: Long) {
        db.reminders().get(id)?.let { notifications.cancel(id); pause(it) }
    }

    /** Safe to call at any time: after boot, clock changes, permission changes and app start. */
    suspend fun rescheduleAll() {
        lock.withLock { db.reminders().all().forEach { scheduleLocked(it) } }
        scheduleSession()
    }

    /** A single alarm for the next time any exercise is due. */
    suspend fun scheduleSession() = lock.withLock {
        val op = broadcast(context, SESSION, 0)
        alarms.cancel(op)
        if (!settings.current().sessionAlerts) return@withLock
        val now = System.currentTimeMillis()
        val next = db.exercises().active().mapNotNull { e ->
            e.timeMinutes?.let { ScheduleMath.nextDaily(now, it, e.daysMask, ZoneId.systemDefault()) }
        }.minOrNull() ?: return@withLock
        set(next, op, false)
    }

    suspend fun onSession() {
        val now = java.time.LocalDateTime.now()
        val minute = now.hour * 60 + now.minute
        val due = db.exercises().active().filter { e ->
            val t = e.timeMinutes ?: return@filter false
            // Inexact alarms can be late, so accept anything due in the last quarter hour.
            com.stride.core.Days.has(e.daysMask, now.dayOfWeek) && minute - t in 0..15
        }
        if (due.isNotEmpty()) {
            notifications.showSession(
                due.first().section.ifBlank { "Exercise time" },
                due.joinToString("\n") { "${it.name} – ${com.stride.core.Format.target(it.targets)}" },
            )
        }
        scheduleSession()
    }

    fun timer(atWallClock: Long?) {
        val op = broadcast(context, TIMER, 0)
        alarms.cancel(op)
        if (atWallClock != null) set(atWallClock, op, false)
    }

    companion object {
        const val FIRE = "com.stride.app.FIRE"
        const val SNOOZE = "com.stride.app.SNOOZE"
        const val PAUSE = "com.stride.app.PAUSE"
        const val SESSION = "com.stride.app.SESSION"
        const val TIMER = "com.stride.app.TIMER"

        fun broadcast(context: Context, action: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.parse("stride://alarm/$id")),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
