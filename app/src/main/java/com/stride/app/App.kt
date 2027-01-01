package com.stride.app

import android.app.Application
import android.util.Log
import com.stride.app.data.AppDatabase
import com.stride.app.data.Backup
import com.stride.app.data.ImageStore
import com.stride.app.data.Repository
import com.stride.app.data.SettingsStore
import com.stride.app.system.Notifications
import com.stride.app.system.Scheduler
import com.stride.app.system.TimerController
import com.stride.app.system.Widgets
import com.stride.core.DocumentJson
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-wired dependencies: small enough that a DI framework would only add build weight. */
class App : Application() {
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default +
            CoroutineExceptionHandler { _, e -> Log.e("Stride", "Unhandled", e) }
    )

    val database by lazy { AppDatabase.create(this) }
    val settings by lazy { SettingsStore(this) }
    val images by lazy { ImageStore(this) }
    val notifications by lazy { Notifications(this) }
    val scheduler by lazy { Scheduler(this, database, settings, notifications) }
    val backup by lazy { Backup(this, database, images) }
    val repository by lazy {
        Repository(database) {
            scheduler.scheduleSession()
            Widgets.refresh(this)
        }
    }
    val timer by lazy { TimerController(this) }

    /** True while an activity is visible. */
    @Volatile
    var foreground = false

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            val current = settings.current()
            if (!current.seeded) {
                repository.seedTemplates()
                settings.save(current.copy(seeded = true))
            }
            scheduler.rescheduleAll()
            val used = database.notes().all()
                .flatMap { DocumentJson.decode(it.body).imageFiles }.toSet()
            images.deleteUnused(used)
        }
    }
}
