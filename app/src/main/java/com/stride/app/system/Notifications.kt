package com.stride.app.system

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import com.stride.app.MainActivity
import com.stride.app.R
import com.stride.app.data.Reminder
import com.stride.app.data.ReminderStyle

class Notifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun allowed(): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled()

    /** Sound and vibration are fixed per channel, so each combination gets its own channel id. */
    private fun channelId(r: Reminder) =
        "rem_${r.id}_${listOf(r.soundOn, r.soundUri, r.vibrate, r.style).hashCode()}"

    fun ensureChannel(r: Reminder): String {
        val id = channelId(r)
        removeChannels(r.id, keep = id)
        val importance = when (r.style) {
            ReminderStyle.QUIET -> NotificationManager.IMPORTANCE_LOW
            ReminderStyle.STANDARD -> NotificationManager.IMPORTANCE_DEFAULT
            ReminderStyle.PROMINENT -> NotificationManager.IMPORTANCE_HIGH
        }
        val channel = NotificationChannel(id, "Reminder: ${r.title}", importance)
        val sound = if (!r.soundOn) null
        else r.soundUri?.let(Uri::parse) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        channel.setSound(sound, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
        channel.enableVibration(r.vibrate)
        if (r.vibrate) channel.vibrationPattern = longArrayOf(0, 250, 150, 250)
        manager.createNotificationChannel(channel)
        return id
    }

    fun removeChannels(reminderId: Long, keep: String? = null) {
        manager.notificationChannels
            .filter { it.id.startsWith("rem_${reminderId}_") && it.id != keep }
            .forEach { manager.deleteNotificationChannel(it.id) }
    }

    /** True when the user has switched this reminder's category off in system settings. */
    fun blocked(r: Reminder) =
        manager.getNotificationChannel(channelId(r))?.importance == NotificationManager.IMPORTANCE_NONE

    private fun open(route: String, code: Int): PendingIntent = PendingIntent.getActivity(
        context, code,
        Intent(context, MainActivity::class.java).putExtra("route", route)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun builder(channel: String, title: String, text: String, route: String, code: Int) =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(open(route, code))
            .setAutoCancel(true)

    fun showReminder(r: Reminder) {
        if (!allowed()) return
        val channel = ensureChannel(r)
        fun action(label: String, what: String) = Notification.Action.Builder(
            null, label, Scheduler.broadcast(context, what, r.id),
        ).build()
        val n = builder(channel, r.title, r.message, "reminders", 1000 + r.id.toInt())
            .setCategory(Notification.CATEGORY_REMINDER)
            .addAction(action("Snooze ${r.snoozeMinutes} min", Scheduler.SNOOZE))
            .addAction(action("Pause", Scheduler.PAUSE))
            .build()
        manager.notify(1000 + r.id.toInt(), n)
    }

    private fun simpleChannel(id: String, name: String): String {
        manager.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH))
        return id
    }

    fun showSession(title: String, lines: String) {
        if (!allowed()) return
        manager.notify(1, builder(simpleChannel("sessions", "Exercise times"), title, lines, "activity", 1).build())
    }

    fun showTimerDone() {
        if (!allowed()) return
        manager.notify(2, builder(simpleChannel("timer", "Timer"), "Time's up", "Your countdown has finished.", "timer", 2).build())
    }

    fun cancel(reminderId: Long) = manager.cancel(1000 + reminderId.toInt())
}
