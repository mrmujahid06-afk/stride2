package com.stride.app.system

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.stride.app.App
import com.stride.app.MainActivity
import com.stride.app.R
import com.stride.app.data.DayItem
import com.stride.app.data.dayItems
import com.stride.core.Days
import com.stride.core.Format
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

data class WidgetConfig(
    /** 0 shows everything planned today. */
    val noteId: Long = 0,
    val showTime: Boolean = true,
    val showStatus: Boolean = true,
    val showUpcoming: Boolean = true,
    val translucent: Boolean = false,
) {
    fun save(context: Context, widgetId: Int) {
        context.getSharedPreferences("widgets", 0).edit()
            .putLong("note$widgetId", noteId).putBoolean("time$widgetId", showTime)
            .putBoolean("status$widgetId", showStatus).putBoolean("upcoming$widgetId", showUpcoming)
            .putBoolean("glass$widgetId", translucent).apply()
    }

    companion object {
        fun load(context: Context, id: Int): WidgetConfig {
            val p = context.getSharedPreferences("widgets", 0)
            return WidgetConfig(
                p.getLong("note$id", 0), p.getBoolean("time$id", true), p.getBoolean("status$id", true),
                p.getBoolean("upcoming$id", true), p.getBoolean("glass$id", false),
            )
        }
    }
}

private suspend fun widgetItems(app: App, config: WidgetConfig, day: LocalDate): List<DayItem> {
    val items = dayItems(day, app.repository.exercises.first(), app.repository.records.first())
    return if (config.noteId == 0L) items else items.filter { it.exercise?.noteId == config.noteId }
}

private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
    context, 10,
    Intent(context, MainActivity::class.java).putExtra("route", "activity")
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

object Widgets {
    fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        fun ids(c: Class<*>) = manager.getAppWidgetIds(ComponentName(context, c))
        ids(PlanWidget::class.java).forEach { updatePlan(context, manager, it) }
        manager.notifyAppWidgetViewDataChanged(ids(PlanWidget::class.java), R.id.widget_list)
        val small = ids(NextWidget::class.java)
        if (small.isNotEmpty()) updateNext(context.applicationContext as App, manager, small)
    }

    fun updatePlan(context: Context, manager: AppWidgetManager, id: Int) {
        val config = WidgetConfig.load(context, id)
        val views = RemoteViews(context.packageName, R.layout.widget_plan)
        views.setInt(
            R.id.widget_root, "setBackgroundResource",
            if (config.translucent) R.drawable.widget_bg_glass else R.drawable.widget_bg,
        )
        views.setTextViewText(R.id.widget_title, LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMM")))
        val service = Intent(context, PlanWidgetService::class.java)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .setData(Uri.parse("stride://widget/$id"))
        @Suppress("DEPRECATION")
        views.setRemoteAdapter(R.id.widget_list, service)
        views.setEmptyView(R.id.widget_list, R.id.widget_empty)
        views.setOnClickPendingIntent(R.id.widget_title, openApp(context))
        views.setOnClickPendingIntent(R.id.widget_empty, openApp(context))
        // Mutable so each row can add its exercise id.
        val template = PendingIntent.getBroadcast(
            context, 11, Intent(context, WidgetToggleReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        views.setPendingIntentTemplate(R.id.widget_list, template)
        manager.updateAppWidget(id, views)
    }

    fun updateNext(app: App, manager: AppWidgetManager, ids: IntArray) {
        app.scope.launch {
            val now = LocalTime.now().let { it.hour * 60 + it.minute }
            ids.forEach { id ->
                val config = WidgetConfig.load(app, id)
                val items = widgetItems(app, config, LocalDate.now())
                val open = items.filter { !it.record.completed }
                val next = open.firstOrNull { (it.timeMinutes ?: 0) >= now } ?: open.firstOrNull()
                val views = RemoteViews(app.packageName, R.layout.widget_next)
                views.setInt(
                    R.id.widget_root, "setBackgroundResource",
                    if (config.translucent) R.drawable.widget_bg_glass else R.drawable.widget_bg,
                )
                views.setTextViewText(
                    R.id.widget_title,
                    next?.section?.ifBlank { next.name } ?: if (items.isEmpty()) "Nothing planned" else "All done",
                )
                views.setTextViewText(R.id.widget_time, next?.let { Format.time(it.timeMinutes) } ?: "")
                views.setViewVisibility(R.id.widget_time, if (config.showTime) View.VISIBLE else View.GONE)
                views.setTextViewText(R.id.widget_status, "${items.count { it.record.completed }} of ${items.size} done")
                views.setViewVisibility(R.id.widget_status, if (config.showStatus) View.VISIBLE else View.GONE)
                views.setOnClickPendingIntent(R.id.widget_root, openApp(app))
                manager.updateAppWidget(id, views)
            }
        }
    }
}

class PlanWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { Widgets.updatePlan(context, manager, it) }
        manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
    }
}

class NextWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        async(context) { Widgets.updateNext(it, manager, ids) }
}

class WidgetToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra("exerciseId", 0)
        if (id == 0L) return
        async(context) { it.repository.toggleDone(id, LocalDate.now()) }
    }
}

class PlanWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = Factory(
        applicationContext as App,
        intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0),
    )

    private class Row(val text: String, val detail: String, val exerciseId: Long, val header: Boolean)

    private class Factory(private val app: App, private val widgetId: Int) : RemoteViewsService.RemoteViewsFactory {
        private var rows = emptyList<Row>()

        override fun onDataSetChanged() {
            rows = runBlocking {
                val config = WidgetConfig.load(app, widgetId)
                val out = mutableListOf<Row>()
                fun header(section: String, time: Int?) {
                    val title = section.ifBlank { "Exercises" }
                    out += Row(if (config.showTime) "$title · ${Format.time(time)}" else title, "", 0, true)
                }
                widgetItems(app, config, LocalDate.now())
                    .groupBy { it.section to it.timeMinutes }
                    .forEach { (key, items) ->
                        header(key.first, key.second)
                        items.forEach {
                            val mark = if (!config.showStatus) "•" else if (it.record.completed) "✓" else "○"
                            out += Row("$mark  ${it.name}", Format.target(it.record.targets), it.exerciseId, false)
                        }
                    }
                if (config.showUpcoming) {
                    val all = app.repository.exercises.first()
                        .filter { config.noteId == 0L || it.noteId == config.noteId }
                    val tomorrow = LocalDate.now().plusDays(1)
                    val later = all.filter { Days.has(it.daysMask, tomorrow.dayOfWeek) }
                        .distinctBy { it.section to it.timeMinutes }
                    if (later.isNotEmpty()) {
                        out += Row("Tomorrow", "", 0, true)
                        later.forEach {
                            out += Row(it.section.ifBlank { it.name }, Format.time(it.timeMinutes), 0, false)
                        }
                    }
                }
                out
            }
        }

        override fun getViewAt(position: Int): RemoteViews {
            val row = rows.getOrNull(position) ?: return RemoteViews(app.packageName, R.layout.widget_row)
            val layout = if (row.header) R.layout.widget_header else R.layout.widget_row
            return RemoteViews(app.packageName, layout).apply {
                setTextViewText(R.id.row_text, row.text)
                if (!row.header) {
                    setTextViewText(R.id.row_detail, row.detail)
                    setOnClickFillInIntent(R.id.row_root, Intent().putExtra("exerciseId", row.exerciseId))
                }
            }
        }

        override fun getCount() = rows.size
        override fun getViewTypeCount() = 2
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
        override fun getLoadingView(): RemoteViews? = null
        override fun onCreate() {}
        override fun onDestroy() {}
    }
}
