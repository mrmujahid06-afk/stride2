package com.stride.core

enum class TrackType { CHECK, REPS, DURATION }

data class Targets(
    val reps: Int = 0,
    val sets: Int = 0,
    val seconds: Int = 0,
) {
    val type: TrackType
        get() = when {
            seconds > 0 -> TrackType.DURATION
            reps > 0 || sets > 0 -> TrackType.REPS
            else -> TrackType.CHECK
        }
}

data class ParsedExercise(
    val blockId: String,
    val section: String,
    val name: String,
    val timeMinutes: Int?,
    val targets: Targets,
    /** Stable identity used when a block is retyped and gets a new id. */
    val key: String,
)

object ExerciseParser {

    private val TIME = Regex(
        """(?<![\d:.])(?:([01]?\d)(?::([0-5]\d))?\s*([ap])\.?m\.?(?![a-z])|([01]?\d|2[0-3]):([0-5]\d)(?![\d:]))""",
        RegexOption.IGNORE_CASE,
    )
    private val KEYWORD = Regex("""\b(exercises?|workouts?|routine|stretch(es|ing)?|training|yoga|cardio)\b""", RegexOption.IGNORE_CASE)
    private val SEPARATOR = Regex("""\s+[–—-]\s+|\s*[–—]\s*|:\s+""")
    private val SETS_REPS = Regex("""\b(\d{1,3})\s*(?:x|×|sets?\s+of)\s*(\d{1,4})\b(?!\s*(?:sec|min|s\b|h))(?:\s*(?:reps?|repetitions?|times))?""", RegexOption.IGNORE_CASE)
    private val SETS = Regex("""\b(\d{1,3})\s*sets?\b""", RegexOption.IGNORE_CASE)
    private val REPS = Regex("""\b(\d{1,4})\s*(?:reps?|repetitions?|times)\b""", RegexOption.IGNORE_CASE)
    private val DURATION = Regex("""\b(\d{1,4}(?:\.\d+)?)\s*(seconds?|secs?|s|minutes?|mins?|hours?|hrs?)\b""", RegexOption.IGNORE_CASE)
    private val BARE = Regex("""^\s*(\d{1,4})\s*$""")
    private val LIST_MARK = Regex("""^\s*(?:[-*•]|\d{1,2}[.)])\s+""")

    fun parseTime(text: String): Int? = TIME.find(text)?.let { m ->
        val (h12, min12, ap, h24, min24) = m.destructured
        if (ap.isNotEmpty()) {
            val h = h12.toInt()
            if (h !in 1..12) return null
            val base = (h % 12) + if (ap.lowercase() == "p") 12 else 0
            base * 60 + (min12.ifEmpty { "0" }.toInt())
        } else {
            h24.toInt() * 60 + min24.toInt()
        }
    }

    private fun stripTime(text: String): String =
        TIME.replace(text, "")
            .replace(Regex("""\(\s*\)"""), "")
            .replace(Regex("""\s+at\s*$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .trim('–', '—', '-', '@', '|', ',', ':', ' ')

    private class Section(val name: String, val time: Int?, val explicit: Boolean)

    private fun header(line: String, isHeading: Boolean): Section? {
        if (line.length > 70 || line.isBlank()) return null
        val time = parseTime(line)
        val keyword = KEYWORD.containsMatchIn(line)
        val looksLikeTitle = isHeading || (!line.trimEnd().endsWith('.') && line.split(Regex("\\s+")).size <= 8)
        if (!looksLikeTitle || (time == null && !keyword)) return null
        val name = stripTime(line).ifEmpty { "Exercise" }
        return Section(name, time, keyword)
    }

    /** Reads "Push-ups – 3x10", "Plank 30 sec" or "10 squats". Returns null for blank input. */
    fun parseItem(raw: String): Triple<String, Targets, Int?>? {
        var line = LIST_MARK.replace(raw, "").trim()
        if (line.isEmpty()) return null
        val time = parseTime(line)
        if (time != null) line = stripTime(line)

        val sep = SEPARATOR.find(line)
        var namePart = if (sep != null) line.substring(0, sep.range.first) else line
        val rest = if (sep != null) line.substring(sep.range.last + 1) else line

        var sets = 0
        var reps = 0
        var seconds = 0
        SETS_REPS.find(rest)?.let { sets = it.groupValues[1].toInt(); reps = it.groupValues[2].toInt() }
        if (sets == 0) SETS.find(rest)?.let { sets = it.groupValues[1].toInt() }
        if (reps == 0) REPS.find(rest)?.let { reps = it.groupValues[1].toInt() }
        DURATION.find(rest)?.let {
            val n = it.groupValues[1].toDouble()
            val unit = it.groupValues[2].lowercase()
            val factor = when {
                unit.startsWith("h") -> 3600
                unit.startsWith("m") -> 60
                else -> 1
            }
            seconds = (n * factor).toInt()
        }
        if (reps == 0 && seconds == 0 && sep != null) BARE.find(rest)?.let { reps = it.groupValues[1].toInt() }

        if (sep == null) {
            listOf(SETS_REPS, SETS, REPS, DURATION).forEach { namePart = it.replace(namePart, " ") }
            // "10 squats"
            Regex("""^(\d{1,4})\s+(\D.*)$""").find(namePart.trim())?.let {
                if (reps == 0 && seconds == 0) reps = it.groupValues[1].toInt()
                namePart = it.groupValues[2]
            }
        }
        val name = namePart.replace(Regex("\\s+"), " ").trim().trim('–', '—', '-', ':', ',', ' ')
        if (name.isEmpty()) return null
        return Triple(name, Targets(reps, sets, seconds), time)
    }

    fun parse(title: String, doc: Document): List<ParsedExercise> {
        val out = mutableListOf<ParsedExercise>()
        val seen = HashMap<String, Int>()
        var section = header(title, isHeading = true)

        for (block in doc.blocks) {
            if (block !is TextBlock) continue
            val text = block.text.trim()
            if (text.isEmpty()) continue
            val isList = block.kind == TextKind.BULLET || block.kind == TextKind.NUMBERED ||
                block.kind == TextKind.CHECK || LIST_MARK.containsMatchIn(text)
            val isHeading = block.kind == TextKind.H1 || block.kind == TextKind.H2 || block.kind == TextKind.H3

            if (!isList) {
                val h = header(text, isHeading)
                // A line with its own quantity ("Walk - 10 min at 9:00") is an item, not a header.
                val quantity = parseItem(text)?.second?.type != TrackType.CHECK
                if (h != null && (isHeading || !quantity)) {
                    section = h
                    continue
                }
                if (isHeading) {
                    section = null
                    continue
                }
            }
            val current = section ?: continue
            val (name, targets, ownTime) = parseItem(text) ?: continue
            val hasQuantity = targets.type != TrackType.CHECK
            val qualifies = if (isList) hasQuantity || current.explicit
            else hasQuantity && SEPARATOR.containsMatchIn(text)
            if (!qualifies) continue

            val base = "${current.name.lowercase()}|${name.lowercase()}"
            val n = (seen[base] ?: 0) + 1
            seen[base] = n
            out += ParsedExercise(block.id, current.name, name, ownTime ?: current.time, targets, "$base|$n")
        }
        return out
    }
}
