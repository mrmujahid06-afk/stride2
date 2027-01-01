package com.stride.app.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.stride.core.Days
import com.stride.core.DocumentJson
import com.stride.core.Format
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** A backup is a zip holding backup.json plus the note pictures. */
class Backup(private val context: Context, private val db: AppDatabase, private val images: ImageStore) {

    private val safeName = Regex("[A-Za-z0-9-]+\\.jpg")

    private fun <T> array(items: List<T>, f: JSONObject.(T) -> Unit) =
        JSONArray().also { a -> items.forEach { a.put(JSONObject().apply { f(it) }) } }

    private fun <T> JSONObject.list(key: String, f: (JSONObject) -> T): List<T> {
        val a = getJSONArray(key)
        return (0 until a.length()).map { f(a.getJSONObject(it)) }
    }

    private fun JSONObject.intOrNull(k: String) = if (isNull(k)) null else getInt(k)

    private fun output(uri: Uri) = context.contentResolver.openOutputStream(uri, "wt")
        ?: error("Cannot write to that location")

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        val notes = db.notes().all()
        val root = JSONObject().put("version", 1)
        root.put("notes", array(notes) {
            put("id", it.id); put("title", it.title); put("body", it.body); put("plainText", it.plainText)
            put("folder", it.folder); put("category", it.category); put("tags", it.tags)
            put("pinned", it.pinned); put("sync", it.syncExercises)
            put("createdAt", it.createdAt); put("updatedAt", it.updatedAt)
        })
        root.put("exercises", array(db.exercises().all()) {
            put("id", it.id); put("name", it.name); put("description", it.description)
            put("instructions", it.instructions); put("category", it.category); put("section", it.section)
            put("time", it.timeMinutes ?: JSONObject.NULL); put("days", it.daysMask)
            put("reps", it.reps); put("sets", it.sets); put("seconds", it.seconds)
            put("noteId", it.noteId ?: JSONObject.NULL); put("blockId", it.blockId); put("key", it.sourceKey)
            put("noteName", it.noteName); put("noteSection", it.noteSection)
            put("noteTime", it.noteTime ?: JSONObject.NULL); put("noteReps", it.noteReps)
            put("noteSets", it.noteSets); put("noteSeconds", it.noteSeconds)
            put("active", it.active); put("dismissed", it.dismissed); put("createdAt", it.createdAt)
        })
        root.put("records", array(db.records().all()) {
            put("id", it.id); put("exerciseId", it.exerciseId); put("day", it.day); put("name", it.name)
            put("tr", it.targetReps); put("ts", it.targetSets); put("tt", it.targetSeconds)
            put("ar", it.actualReps); put("as", it.actualSets); put("at", it.actualSeconds)
            put("completed", it.completed); put("updatedAt", it.updatedAt)
        })
        root.put("reminders", array(db.reminders().all()) {
            put("id", it.id); put("title", it.title); put("message", it.message); put("preset", it.preset)
            put("interval", it.intervalMinutes); put("start", it.startMinute); put("end", it.endMinute)
            put("days", it.daysMask); put("soundOn", it.soundOn); put("sound", it.soundUri ?: JSONObject.NULL)
            put("vibrate", it.vibrate); put("style", it.style.name); put("snooze", it.snoozeMinutes)
            put("enabled", it.enabled); put("paused", it.paused)
        })
        root.put("templates", array(db.extras().allTemplates()) {
            put("id", it.id); put("name", it.name); put("items", it.items)
        })
        root.put("daily", array(db.extras().allDaily()) {
            put("day", it.day); put("text", it.text); put("tomorrow", it.tomorrow)
        })

        ZipOutputStream(output(uri)).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(root.toString(2).toByteArray())
            zip.closeEntry()
            notes.flatMap { DocumentJson.decode(it.body).imageFiles }.distinct().forEach { name ->
                val f = File(images.dir, name)
                if (f.exists()) {
                    zip.putNextEntry(ZipEntry("images/$name"))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
    }

    /** Replaces all data. Nothing is touched unless the whole file parses. */
    suspend fun restore(uri: Uri) = withContext(Dispatchers.IO) {
        val staging = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var json: String? = null
        ZipInputStream(context.contentResolver.openInputStream(uri) ?: error("Cannot read that file")).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.removePrefix("images/")
                if (entry.name == "backup.json") json = zip.readBytes().decodeToString()
                // The name pattern also rejects path traversal.
                else if (safeName.matches(name)) File(staging, name).outputStream().use { zip.copyTo(it) }
            }
        }
        val root = JSONObject(json ?: error("Not a Stride backup"))
        require(root.getInt("version") == 1) { "Unsupported backup version" }

        val notes = root.list("notes") {
            DocumentJson.decode(it.getString("body"))
            Note(
                it.getLong("id"), it.getString("title"), it.getString("body"), it.getString("plainText"),
                it.getString("folder"), it.getString("category"), it.getString("tags"),
                it.getBoolean("pinned"), it.getBoolean("sync"), it.getLong("createdAt"), it.getLong("updatedAt"),
            )
        }
        val exercises = root.list("exercises") {
            Exercise(
                id = it.getLong("id"), name = it.getString("name"), description = it.getString("description"),
                instructions = it.getString("instructions"), category = it.getString("category"),
                section = it.getString("section"), timeMinutes = it.intOrNull("time"), daysMask = it.getInt("days"),
                reps = it.getInt("reps"), sets = it.getInt("sets"), seconds = it.getInt("seconds"),
                noteId = if (it.isNull("noteId")) null else it.getLong("noteId"),
                blockId = it.getString("blockId"), sourceKey = it.getString("key"),
                noteName = it.getString("noteName"), noteSection = it.getString("noteSection"),
                noteTime = it.intOrNull("noteTime"), noteReps = it.getInt("noteReps"),
                noteSets = it.getInt("noteSets"), noteSeconds = it.getInt("noteSeconds"),
                active = it.getBoolean("active"), dismissed = it.getBoolean("dismissed"),
                createdAt = it.getLong("createdAt"),
            )
        }
        val records = root.list("records") {
            Record(
                it.getLong("id"), it.getLong("exerciseId"), it.getLong("day"), it.getString("name"),
                it.getInt("tr"), it.getInt("ts"), it.getInt("tt"), it.getInt("ar"), it.getInt("as"),
                it.getInt("at"), it.getBoolean("completed"), it.getLong("updatedAt"),
            )
        }
        val reminders = root.list("reminders") {
            Reminder(
                id = it.getLong("id"), title = it.getString("title"), message = it.getString("message"),
                preset = it.getString("preset"), intervalMinutes = it.getInt("interval"),
                startMinute = it.getInt("start"), endMinute = it.getInt("end"),
                daysMask = it.getInt("days") and Days.ALL, soundOn = it.getBoolean("soundOn"),
                soundUri = if (it.isNull("sound")) null else it.getString("sound"),
                vibrate = it.getBoolean("vibrate"), style = ReminderStyle.valueOf(it.getString("style")),
                snoozeMinutes = it.getInt("snooze"), enabled = it.getBoolean("enabled"),
                paused = it.getBoolean("paused"),
            )
        }
        val templates = root.list("templates") { Template(it.getLong("id"), it.getString("name"), it.getString("items")) }
        val daily = root.list("daily") { DailyNote(it.getLong("day"), it.getString("text"), it.getString("tomorrow")) }

        staging.listFiles()?.forEach { it.copyTo(File(images.dir, it.name), overwrite = true) }
        db.withTransaction {
            db.notes().clear(); db.exercises().clear(); db.records().clear()
            db.reminders().clear(); db.extras().clearTemplates(); db.extras().clearDaily()
            notes.forEach { db.notes().upsert(it) }
            exercises.forEach { db.exercises().upsert(it) }
            records.forEach { db.records().put(it) }
            reminders.forEach { db.reminders().upsert(it) }
            templates.forEach { db.extras().putTemplate(it) }
            daily.forEach { db.extras().putDaily(it) }
        }
        staging.deleteRecursively()
        Unit
    }

    suspend fun exportRecordsCsv(uri: Uri) = withContext(Dispatchers.IO) {
        val rows = db.records().all()
        output(uri).bufferedWriter().use { w ->
            w.appendLine("date,exercise,target_reps,target_sets,target_seconds,actual_reps,actual_sets,actual_seconds,completed")
            rows.forEach {
                w.appendLine(
                    listOf(
                        LocalDate.ofEpochDay(it.day).toString(), Format.csv(it.name), it.targetReps, it.targetSets,
                        it.targetSeconds, it.actualReps, it.actualSets, it.actualSeconds, it.completed,
                    ).joinToString(",")
                )
            }
        }
    }

    /** Readable text export. Pictures travel only in the full backup. */
    suspend fun exportNotes(uri: Uri) = withContext(Dispatchers.IO) {
        val notes = db.notes().all()
        output(uri).bufferedWriter().use { w ->
            notes.forEach {
                w.appendLine("# ${it.title.ifBlank { "Untitled" }}")
                w.appendLine()
                w.appendLine(it.plainText)
                w.appendLine()
            }
        }
    }
}
