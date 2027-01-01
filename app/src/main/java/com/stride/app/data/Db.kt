package com.stride.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.stride.core.Days
import com.stride.core.LinkedExercise
import com.stride.core.NoteFields
import com.stride.core.Targets
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val body: String,
    val plainText: String = "",
    val folder: String = "",
    val category: String = "",
    /** Comma separated. */
    val tags: String = "",
    val pinned: Boolean = false,
    /** When false the note is never read for exercises. */
    val syncExercises: Boolean = true,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "exercises", indices = [Index("noteId")])
data class Exercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String = "",
    val instructions: String = "",
    val category: String = "",
    val section: String = "",
    val timeMinutes: Int? = null,
    val daysMask: Int = Days.ALL,
    val reps: Int = 0,
    val sets: Int = 0,
    val seconds: Int = 0,
    val noteId: Long? = null,
    val blockId: String = "",
    val sourceKey: String = "",
    val noteName: String = "",
    val noteSection: String = "",
    val noteTime: Int? = null,
    val noteReps: Int = 0,
    val noteSets: Int = 0,
    val noteSeconds: Int = 0,
    val active: Boolean = true,
    /** Set when the user removes an exercise, so a note sync cannot bring it back. */
    val dismissed: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val targets get() = Targets(reps, sets, seconds)

    fun toLinked() = LinkedExercise(
        id, blockId, sourceKey,
        NoteFields(noteName, noteSection, noteTime, Targets(noteReps, noteSets, noteSeconds)),
        NoteFields(name, section, timeMinutes, targets),
        active,
    )

    fun apply(l: LinkedExercise) = copy(
        blockId = l.blockId, sourceKey = l.key, active = l.active && !dismissed,
        name = l.current.name, section = l.current.section, timeMinutes = l.current.timeMinutes,
        reps = l.current.targets.reps, sets = l.current.targets.sets, seconds = l.current.targets.seconds,
        noteName = l.snapshot.name, noteSection = l.snapshot.section, noteTime = l.snapshot.timeMinutes,
        noteReps = l.snapshot.targets.reps, noteSets = l.snapshot.targets.sets, noteSeconds = l.snapshot.targets.seconds,
    )
}

/** One exercise on one day. Name and target are copied so history never changes retroactively. */
@Entity(tableName = "records", indices = [Index(value = ["exerciseId", "day"], unique = true), Index("day")])
data class Record(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: Long,
    /** LocalDate.toEpochDay() */
    val day: Long,
    val name: String,
    val targetReps: Int = 0,
    val targetSets: Int = 0,
    val targetSeconds: Int = 0,
    val actualReps: Int = 0,
    val actualSets: Int = 0,
    val actualSeconds: Int = 0,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val targets get() = Targets(targetReps, targetSets, targetSeconds)
    /** "reps" means repetitions per set, so totals multiply by sets. */
    val totalReps get() = actualReps * maxOf(actualSets, 1)
}

enum class ReminderStyle { QUIET, STANDARD, PROMINENT }
enum class ScheduleState { OFF, EXACT, APPROXIMATE, FAILED }

@Entity(tableName = "reminders")
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "Time to stand up!",
    val message: String = "Take a short break, stretch, and move around.",
    val preset: String = "Custom",
    val intervalMinutes: Int = 30,
    val startMinute: Int = 9 * 60,
    val endMinute: Int = 17 * 60,
    val daysMask: Int = Days.WEEKDAYS,
    val soundOn: Boolean = true,
    /** Null means the system default notification sound. */
    val soundUri: String? = null,
    val vibrate: Boolean = true,
    val style: ReminderStyle = ReminderStyle.PROMINENT,
    val snoozeMinutes: Int = 5,
    val enabled: Boolean = true,
    val paused: Boolean = false,
    val snoozeAt: Long = 0,
    /** What AlarmManager actually accepted; written only by the scheduler. */
    val nextAt: Long = 0,
    val state: ScheduleState = ScheduleState.OFF,
)

@Entity(tableName = "templates")
data class Template(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val items: String,
)

@Entity(tableName = "daily_notes")
data class DailyNote(@PrimaryKey val day: Long, val text: String = "", val tomorrow: String = "")

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, updatedAt DESC") fun flow(): Flow<List<Note>>
    @Query("SELECT * FROM notes") suspend fun all(): List<Note>
    @Query("SELECT * FROM notes WHERE id = :id") suspend fun get(id: Long): Note?
    @Upsert suspend fun upsert(note: Note): Long
    @Query("DELETE FROM notes WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM notes") suspend fun clear()
}

@Dao
interface ExerciseDao {
    @Query("SELECT * FROM exercises WHERE active = 1 ORDER BY timeMinutes IS NULL, timeMinutes, id")
    fun flowActive(): Flow<List<Exercise>>
    @Query("SELECT * FROM exercises WHERE active = 1 ORDER BY timeMinutes IS NULL, timeMinutes, id")
    suspend fun active(): List<Exercise>
    @Query("SELECT * FROM exercises") suspend fun all(): List<Exercise>
    @Query("SELECT * FROM exercises WHERE noteId = :noteId") suspend fun forNote(noteId: Long): List<Exercise>
    @Query("SELECT * FROM exercises WHERE id = :id") suspend fun get(id: Long): Exercise?
    @Upsert suspend fun upsert(e: Exercise): Long
    @Query("UPDATE exercises SET active = 0 WHERE noteId = :noteId") suspend fun archiveNote(noteId: Long)
    @Query("DELETE FROM exercises") suspend fun clear()
}

@Dao
interface RecordDao {
    @Query("SELECT * FROM records ORDER BY day DESC, id") fun flow(): Flow<List<Record>>
    @Query("SELECT * FROM records ORDER BY day, id") suspend fun all(): List<Record>
    @Query("SELECT * FROM records WHERE exerciseId = :exerciseId AND day = :day")
    suspend fun find(exerciseId: Long, day: Long): Record?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(r: Record): Long
    @Query("DELETE FROM records WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM records") suspend fun clear()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders ORDER BY id") fun flow(): Flow<List<Reminder>>
    @Query("SELECT * FROM reminders") suspend fun all(): List<Reminder>
    @Query("SELECT * FROM reminders WHERE id = :id") suspend fun get(id: Long): Reminder?
    @Upsert suspend fun upsert(r: Reminder): Long
    @Query("DELETE FROM reminders WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM reminders") suspend fun clear()
}

@Dao
interface ExtrasDao {
    @Query("SELECT * FROM templates ORDER BY id") fun templates(): Flow<List<Template>>
    @Query("SELECT * FROM templates") suspend fun allTemplates(): List<Template>
    @Upsert suspend fun putTemplate(t: Template): Long
    @Query("DELETE FROM templates WHERE id = :id") suspend fun deleteTemplate(id: Long)
    @Query("DELETE FROM templates") suspend fun clearTemplates()
    @Query("SELECT * FROM daily_notes") fun daily(): Flow<List<DailyNote>>
    @Query("SELECT * FROM daily_notes") suspend fun allDaily(): List<DailyNote>
    @Upsert suspend fun putDaily(n: DailyNote)
    @Query("DELETE FROM daily_notes") suspend fun clearDaily()
}

@Database(
    entities = [Note::class, Exercise::class, Record::class, Reminder::class, Template::class, DailyNote::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun exercises(): ExerciseDao
    abstract fun records(): RecordDao
    abstract fun reminders(): ReminderDao
    abstract fun extras(): ExtrasDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "stride.db").build()
    }
}
