package com.stride.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.stride.app.App
import kotlinx.coroutines.launch

/** Keeps the process alive until [block] finishes. */
fun BroadcastReceiver.async(context: Context, block: suspend (App) -> Unit) {
    val app = context.applicationContext as App
    val pending = goAsync()
    app.scope.launch {
        try {
            block(app)
        } catch (e: Exception) {
            Log.e("Stride", "Background work failed", e)
        } finally {
            pending.finish()
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = async(context) { app ->
        val id = intent.data?.lastPathSegment?.toLongOrNull() ?: 0
        when (intent.action) {
            Scheduler.FIRE -> app.scheduler.onAlarm(id)
            Scheduler.SNOOZE -> app.scheduler.onSnooze(id)
            Scheduler.PAUSE -> app.scheduler.onPause(id)
            Scheduler.SESSION -> app.scheduler.onSession()
            Scheduler.TIMER -> app.notifications.showTimerDone()
        }
    }
}

/** Alarms are lost on reboot and go stale when the clock or permission changes. */
class RescheduleReceiver : BroadcastReceiver() {
    private val accepted = setOf(
        Intent.ACTION_BOOT_COMPLETED,
        Intent.ACTION_MY_PACKAGE_REPLACED,
        Intent.ACTION_TIME_CHANGED,
        Intent.ACTION_TIMEZONE_CHANGED,
        "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
    )

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in accepted) return
        async(context) { app ->
            app.scheduler.rescheduleAll()
            Widgets.refresh(app)
        }
    }
}
