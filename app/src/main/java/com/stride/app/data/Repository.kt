package com.stride.app.data

import androidx.room.withTransaction
import com.stride.core.Days
import com.stride.core.Document
import com.stride.core.DocumentJson
import com.stride.core.ExerciseParser
import com.stride.core.ExerciseSync
import com.stride.core.Format
import com.stride.core.TextBlock
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** One row of the tracker: an exercise planned for a day, the record of it, or both. */
data class DayItem(
    val exerciseId: Long,
    val name: String,
    val section: String,
    val timeMinutes: Int?,
    val record: Record,
    val exercise: Exercise?,
)

fun dayItems(day: LocalDate, exercises: List<Exercise>, records: List<Record>): List<DayItem> {
    val epoch = day.toEpochDay()
    val byExercise = records.filter { it.day == epoch }.associateBy { it.exerciseId }
    val planned = exercises.filter { e ->
        val created = java.time.Instant.ofEpochMilli(e.createdAt)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        e.active && Days.has(e.daysMask, day.dayOfWeek) && !day.isBefore(created)
    }
    val rows = planned.map { e ->
        val r = byExercise[e.id] ?: Record(
            exerciseId = e.id, day = epoch, name = e.name,
            targetReps = e.reps, targetSets = e.sets, targetSeconds = e.seconds,
        )
        DayItem(e.id, e.name, e.section, e.timeMinutes, r, e)
    }
    val ids = planned.map { it.id }.toSet()
    val extra = byExercise.values.filter { it.exerciseId !in ids }
        .map { DayItem(it.exerciseId, it.name, "", null, it, null) }
    return rows + extra
}

class Repository(
    private val db: AppDatabase,
    /** Refreshes widgets and exercise-time alarms after anything they show has changed. */
    private val onChanged: suspend () -> Unit,
) {
    val notes = db.notes().flow()
    val exercises = db.exercises().flowActive()
    val records = db.records().flow()
    val reminders = db.reminders().flow()
    val templates = db.extras().templates()
    val daily = db.extras().daily()

    suspend fun note(id: Long) = db.notes().get(id)

    /** Saves a note and, in the same transaction, brings its exercises up to date. */
    suspend fun saveNote(note: Note, doc: Document): Long {
        var id = note.id
        db.withTransaction {
            val row = note.copy(
                body = DocumentJson.encode(doc),
                plainText = doc.plainText,
                updatedAt = System.currentTimeMillis(),
            )
            val result = db.notes().upsert(row)
            if (row.id == 0L) id = result
            sync(row.copy(id = id), doc)
        }
        onChanged()
        return id
    }

    private suspend fun sync(note: Note, doc: Document) {
        val dao = db.exercises()
        val existing = dao.forNote(note.id)
        val parsed = if (note.syncExercises) ExerciseParser.parse(note.title, doc) else emptyList()
        val plan = ExerciseSync.plan(existing.map { it.toLinked() }, parsed)
        val byId = existing.associateBy { it.id }
        plan.update.forEach { dao.upsert(byId.getValue(it.id).apply(it)) }
        plan.archive.forEach { id -> dao.upsert(byId.getValue(id).copy(active = false)) }
        plan.insert.forEach { p ->
            dao.upsert(
                Exercise(
                    name = p.name, section = p.section, timeMinutes = p.timeMinutes,
                    reps = p.targets.reps, sets = p.targets.sets, seconds = p.targets.seconds,
                    noteId = note.id, blockId = p.blockId, sourceKey = p.key,
                    noteName = p.name, noteSection = p.section, noteTime = p.timeMinutes,
                    noteReps = p.targets.reps, noteSets = p.targets.sets, noteSeconds = p.targets.seconds,
                    category = note.category,
                )
            )
        }
    }

    suspend fun setPinned(note: Note, pinned: Boolean) {
        db.notes().upsert(note.copy(pinned = pinned))
    }

    suspend fun deleteNote(note: Note) {
        db.withTransaction {
            db.exercises().archiveNote(note.id)
            db.notes().delete(note.id)
        }
        onChanged()
    }

    suspend fun restoreNote(note: Note) {
        saveNote(note, DocumentJson.decode(note.body))
    }

    /**
     * Saves planner edits. With [updateNote] the source line is rewritten too, which
     * replaces that line's text formatting.
     */
    suspend fun saveExercise(e: Exercise, updateNote: Boolean = false) {
        val id = db.exercises().upsert(e).let { if (e.id == 0L) it else e.id }
        // A change of target applies to today's unfinished record as well.
        val today = LocalDate.now().toEpochDay()
        db.records().find(id, today)?.takeIf { !it.completed }?.let {
            db.records().put(it.copy(name = e.name, targetReps = e.reps, targetSets = e.sets, targetSeconds = e.seconds))
        }
        val noteId = e.noteId
        if (updateNote && noteId != null) {
            val note = db.notes().get(noteId)
            if (note != null) {
                val doc = DocumentJson.decode(note.body)
                val block = doc.blocks.filterIsInstance<TextBlock>().firstOrNull { it.id == e.blockId }
                if (block != null) {
                    val line = if (e.targets.type == com.stride.core.TrackType.CHECK) e.name
                    else "${e.name} – ${Format.target(e.targets).replace("×", "x")}"
                    saveNote(note, doc.replace(block.copy(text = line, spans = emptyList())))
                }
            }
        }
        onChanged()
    }

    suspend fun removeExercise(e: Exercise) {
        db.exercises().upsert(e.copy(active = false, dismissed = true))
        onChanged()
    }

    suspend fun saveRecord(r: Record) {
        db.withTransaction {
            val old = db.records().find(r.exerciseId, r.day)
            db.records().put(r.copy(id = old?.id ?: 0, updatedAt = System.currentTimeMillis()))
        }
        onChanged()
    }

    suspend fun toggleDone(exerciseId: Long, day: LocalDate) {
        val e = db.exercises().get(exerciseId) ?: return
        val old = db.records().find(exerciseId, day.toEpochDay())
        val base = old ?: Record(
            exerciseId = e.id, day = day.toEpochDay(), name = e.name,
            targetReps = e.reps, targetSets = e.sets, targetSeconds = e.seconds,
        )
        saveRecord(completed(base, !base.completed))
    }

    /** Ticking fills in the target when nothing was entered; unticking keeps entered numbers. */
    fun completed(r: Record, done: Boolean): Record =
        if (!done) r.copy(completed = false)
        else r.copy(
            completed = true,
            actualReps = if (r.actualReps == 0) r.targetReps else r.actualReps,
            actualSets = if (r.actualSets == 0) r.targetSets else r.actualSets,
            actualSeconds = if (r.actualSeconds == 0) r.targetSeconds else r.actualSeconds,
        )

    suspend fun addTime(exerciseId: Long, seconds: Int) {
        val e = db.exercises().get(exerciseId) ?: return
        val day = LocalDate.now().toEpochDay()
        val r = db.records().find(exerciseId, day) ?: Record(
            exerciseId = e.id, day = day, name = e.name,
            targetReps = e.reps, targetSets = e.sets, targetSeconds = e.seconds,
        )
        val total = r.actualSeconds + seconds
        saveRecord(r.copy(actualSeconds = total, completed = r.completed || (r.targetSeconds > 0 && total >= r.targetSeconds)))
    }

    suspend fun deleteRecord(r: Record) {
        db.records().delete(r.id)
        onChanged()
    }

    suspend fun saveDaily(n: DailyNote) = db.extras().putDaily(n)

    suspend fun saveTemplate(name: String, items: List<Exercise>) {
        val array = JSONArray()
        items.forEach { e ->
            array.put(
                JSONObject().put("name", e.name).put("description", e.description)
                    .put("instructions", e.instructions).put("category", e.category)
                    .put("reps", e.reps).put("sets", e.sets).put("seconds", e.seconds)
            )
        }
        db.extras().putTemplate(Template(name = name, items = array.toString()))
    }

    suspend fun deleteTemplate(t: Template) = db.extras().deleteTemplate(t.id)

    suspend fun applyTemplate(t: Template, timeMinutes: Int?, daysMask: Int) {
        val array = JSONArray(t.items)
        val present = db.exercises().active()
        db.withTransaction {
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val name = o.getString("name")
                // Applying a routine twice at the same time must not duplicate it.
                if (present.any { it.section == t.name && it.name == name && it.timeMinutes == timeMinutes }) continue
                db.exercises().upsert(
                    Exercise(
                        name = name, section = t.name, timeMinutes = timeMinutes, daysMask = daysMask,
                        description = o.optString("description"), instructions = o.optString("instructions"),
                        category = o.optString("category"), reps = o.optInt("reps"),
                        sets = o.optInt("sets"), seconds = o.optInt("seconds"),
                    )
                )
            }
        }
        onChanged()
    }

    suspend fun seedTemplates() {
        suspend fun add(name: String, vararg items: Triple<String, Int, Int>) =
            saveTemplate(name, items.map { Exercise(name = it.first, reps = it.second, seconds = it.third) })
        add("Morning Routine", Triple("Push-ups", 10, 0), Triple("Plank", 0, 30), Triple("Squats", 15, 0), Triple("Walking", 0, 600))
        add("Evening Routine", Triple("Hip stretch", 0, 60), Triple("Glute bridges", 12, 0), Triple("Walking", 0, 900))
        add("Desk Break Routine", Triple("Neck rolls", 8, 0), Triple("Shoulder circles", 10, 0), Triple("Stand and stretch", 0, 60))
    }
}
