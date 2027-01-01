package com.stride.core

/** The parts of an exercise that a note line controls. */
data class NoteFields(
    val name: String,
    val section: String,
    val timeMinutes: Int?,
    val targets: Targets,
)

data class LinkedExercise(
    val id: Long,
    val blockId: String,
    val key: String,
    /** What the note said at the previous sync. */
    val snapshot: NoteFields,
    /** What the planner shows now, possibly edited by the user. */
    val current: NoteFields,
    val active: Boolean,
)

data class SyncPlan(
    val insert: List<ParsedExercise>,
    val update: List<LinkedExercise>,
    /** Removed from the note. Archived, never deleted, so history survives. */
    val archive: List<Long>,
)

object ExerciseSync {

    fun ParsedExercise.fields() = NoteFields(name, section, timeMinutes, targets)

    fun plan(existing: List<LinkedExercise>, parsed: List<ParsedExercise>): SyncPlan {
        val unmatched = existing.toMutableList()
        val matches = arrayOfNulls<LinkedExercise>(parsed.size)

        fun match(predicate: (LinkedExercise, ParsedExercise) -> Boolean) {
            parsed.forEachIndexed { i, p ->
                if (matches[i] != null) return@forEachIndexed
                val hit = unmatched.firstOrNull { predicate(it, p) } ?: return@forEachIndexed
                matches[i] = hit
                unmatched.remove(hit)
            }
        }
        match { e, p -> e.blockId == p.blockId }
        match { e, p -> e.key == p.key }
        match { e, p -> e.snapshot.name.equals(p.name, ignoreCase = true) }

        val insert = mutableListOf<ParsedExercise>()
        val update = mutableListOf<LinkedExercise>()
        parsed.forEachIndexed { i, p ->
            val old = matches[i]
            if (old == null) {
                insert += p
                return@forEachIndexed
            }
            val note = p.fields()
            // Three-way merge: only what changed in the note overrides planner edits.
            val merged = NoteFields(
                name = if (note.name != old.snapshot.name) note.name else old.current.name,
                section = if (note.section != old.snapshot.section) note.section else old.current.section,
                timeMinutes = if (note.timeMinutes != old.snapshot.timeMinutes) note.timeMinutes else old.current.timeMinutes,
                targets = if (note.targets != old.snapshot.targets) note.targets else old.current.targets,
            )
            val next = old.copy(blockId = p.blockId, key = p.key, snapshot = note, current = merged, active = true)
            if (next != old) update += next
        }
        return SyncPlan(insert, update, unmatched.filter { it.active }.map { it.id })
    }
}
