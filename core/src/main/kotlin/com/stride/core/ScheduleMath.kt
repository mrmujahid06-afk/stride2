package com.stride.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** Weekdays are a bit mask: bit 0 is Monday, bit 6 is Sunday. */
object Days {
    const val ALL = 0b1111111
    const val WEEKDAYS = 0b0011111
    fun has(mask: Int, day: DayOfWeek) = mask and (1 shl (day.value - 1)) != 0
    fun toggle(mask: Int, day: DayOfWeek) = mask xor (1 shl (day.value - 1))
}

object ScheduleMath {

    private fun at(date: LocalDate, minute: Int, zone: ZoneId): ZonedDateTime =
        ZonedDateTime.of(date, LocalTime.of(minute / 60, minute % 60), zone)

    /**
     * Next interval reminder strictly after [nowMs]. Slots are counted from the window
     * start, so a late alarm never shifts the following ones. An end at or before the
     * start means the window runs past midnight (equal values mean all 24 hours).
     */
    fun nextInterval(
        nowMs: Long,
        intervalMinutes: Int,
        startMinute: Int,
        endMinute: Int,
        daysMask: Int,
        zone: ZoneId,
    ): Long? {
        if (intervalMinutes <= 0 || daysMask and Days.ALL == 0) return null
        val step = intervalMinutes * 60_000L
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        var best: Long? = null
        for (offset in -1L..8L) {
            val date = today.plusDays(offset)
            if (!Days.has(daysMask, date.dayOfWeek)) continue
            val start = at(date, startMinute, zone).toInstant().toEpochMilli()
            val endDate = if (endMinute <= startMinute) date.plusDays(1) else date
            val end = at(endDate, endMinute, zone).toInstant().toEpochMilli()
            val k = if (nowMs < start) 1L else (nowMs - start) / step + 1
            val slot = start + k * step
            if (slot <= end && slot > nowMs && (best == null || slot < best)) best = slot
        }
        return best
    }

    /** Next time a fixed daily time (an exercise session) comes round. */
    fun nextDaily(nowMs: Long, minuteOfDay: Int, daysMask: Int, zone: ZoneId): Long? {
        val today = java.time.Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        for (offset in 0L..7L) {
            val date = today.plusDays(offset)
            if (!Days.has(daysMask, date.dayOfWeek)) continue
            val t = at(date, minuteOfDay, zone).toInstant().toEpochMilli()
            if (t > nowMs) return t
        }
        return null
    }
}

object Format {
    fun time(minuteOfDay: Int?): String {
        if (minuteOfDay == null) return "Any time"
        val h = minuteOfDay / 60
        val m = minuteOfDay % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "%d:%02d %s".format(h12, m, if (h < 12) "AM" else "PM")
    }

    fun clock(seconds: Int): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun target(t: Targets): String = when {
        t.seconds > 0 -> (if (t.sets > 0) "${t.sets} × " else "") + duration(t.seconds)
        t.sets > 0 && t.reps > 0 -> "${t.sets} × ${t.reps}"
        t.reps > 0 -> "${t.reps} reps"
        t.sets > 0 -> "${t.sets} sets"
        else -> "Complete"
    }

    fun duration(seconds: Int): String = when {
        seconds < 60 -> "$seconds sec"
        seconds % 60 == 0 -> "${seconds / 60} min"
        else -> "${seconds / 60} min ${seconds % 60} sec"
    }

    /** Quotes a CSV cell and neutralises spreadsheet formula injection. */
    fun csv(value: String): String {
        val safe = if (value.isNotEmpty() && value[0] in "=+-@\t\r") "'$value" else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
