package com.stride.core

import com.stride.core.ExerciseSync.fields
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    private fun doc(vararg lines: String, kind: TextKind = TextKind.BULLET) =
        Document(lines.mapIndexed { i, s -> TextBlock("b$i", kind, s) })

    @Test fun parsesTheMorningExampleFromTheTitle() {
        val out = ExerciseParser.parse(
            "Morning Exercise – 9:00 AM",
            doc("Push-ups – 10 repetitions", "Plank – 30 seconds", "Squats – 15 repetitions", "Walking – 10 minutes"),
        )
        assertEquals(listOf("Push-ups", "Plank", "Squats", "Walking"), out.map { it.name })
        assertEquals(listOf(540, 540, 540, 540), out.map { it.timeMinutes })
        assertEquals(10, out[0].targets.reps)
        assertEquals(30, out[1].targets.seconds)
        assertEquals(600, out[3].targets.seconds)
        assertEquals("Morning Exercise", out[0].section)
    }

    @Test fun parsesBareNumbersAndHeadingsInsideANote() {
        val d = Document(
            listOf(
                TextBlock("h", TextKind.H2, "Evening Exercise – 7:00 PM"),
                TextBlock("a", TextKind.BULLET, "Push-ups – 10"),
                TextBlock("b", TextKind.BULLET, "Squats - 3x15"),
                TextBlock("h2", TextKind.H2, "Shopping"),
                TextBlock("c", TextKind.BULLET, "Eggs - 12"),
            )
        )
        val out = ExerciseParser.parse("My plan", d)
        assertEquals(listOf("Push-ups", "Squats"), out.map { it.name })
        assertEquals(19 * 60, out[0].timeMinutes)
        assertEquals(Targets(reps = 15, sets = 3), out[1].targets)
    }

    @Test fun ordinaryNotesProduceNoExercises() {
        assertTrue(ExerciseParser.parse("Groceries", doc("Milk - 2", "Call mum at 5 PM")).isEmpty())
        assertTrue(ExerciseParser.parse("Team meeting 3 PM", doc("Review budget", "Send notes")).isEmpty())
    }

    @Test fun plainParagraphLinesUnderATypedHeaderWork() {
        val d = doc("Desk Break Routine 14:30", "Neck stretch: 30 sec", "10 squats", kind = TextKind.PARAGRAPH)
        val out = ExerciseParser.parse("Untitled", d)
        assertEquals(listOf("Neck stretch"), out.map { it.name })
        assertEquals(870, out[0].timeMinutes)
    }

    @Test fun times() {
        assertEquals(0, ExerciseParser.parseTime("12 am"))
        assertEquals(720, ExerciseParser.parseTime("12:00 PM"))
        assertEquals(1140, ExerciseParser.parseTime("19:00"))
        assertNull(ExerciseParser.parseTime("10 repetitions"))
    }

    private fun linked(p: ParsedExercise, current: NoteFields = p.fields()) =
        LinkedExercise(1, p.blockId, p.key, p.fields(), current, true)

    @Test fun resyncingAnUnchangedNoteDoesNothing() {
        val parsed = ExerciseParser.parse("Workout", doc("Push-ups - 10"))
        val plan = ExerciseSync.plan(listOf(linked(parsed[0])), parsed)
        assertTrue(plan.insert.isEmpty() && plan.update.isEmpty() && plan.archive.isEmpty())
    }

    @Test fun renameKeepsTheSameExerciseAndPlannerEditsSurvive() {
        val before = ExerciseParser.parse("Workout", doc("Push-ups - 10"))[0]
        val edited = linked(before, before.fields().copy(targets = Targets(reps = 25)))
        val after = ExerciseParser.parse("Workout", doc("Wall push-ups - 10"))
        val plan = ExerciseSync.plan(listOf(edited), after)
        assertTrue(plan.insert.isEmpty())
        assertEquals("Wall push-ups", plan.update[0].current.name)
        assertEquals(25, plan.update[0].current.targets.reps)
    }

    @Test fun retypedLineMatchesByNameAndRemovedLineIsArchived() {
        val old = ExerciseParser.parse("Workout", doc("Push-ups - 10", "Plank - 30 sec"))
        val existing = old.mapIndexed { i, p -> linked(p).copy(id = i + 1L) }
        val after = ExerciseParser.parse("Workout", Document(listOf(TextBlock("new", TextKind.BULLET, "Push-ups - 12"))))
        val plan = ExerciseSync.plan(existing, after)
        assertTrue(plan.insert.isEmpty())
        assertEquals(1L, plan.update[0].id)
        assertEquals(12, plan.update[0].current.targets.reps)
        assertEquals(listOf(2L), plan.archive)
    }

    private val zone = ZoneId.of("Asia/Dhaka")
    private fun ms(day: Int, h: Int, m: Int) = ZonedDateTime.of(2027, 1, day, h, m, 0, 0, zone).toInstant().toEpochMilli()

    @Test fun intervalSlotsStayOnTheGrid() {
        fun next(now: Long) = ScheduleMath.nextInterval(now, 10, 540, 1020, Days.ALL, zone)
        assertEquals(ms(4, 9, 10), next(ms(4, 7, 0)))
        assertEquals(ms(4, 10, 10), next(ms(4, 10, 3)))
        assertEquals(ms(4, 10, 20), next(ms(4, 10, 10)))
        assertEquals(ms(4, 17, 0), next(ms(4, 16, 55)))
        assertEquals(ms(5, 9, 10), next(ms(4, 17, 0)))
    }

    @Test fun inactiveDaysAreSkippedAndWindowsCanCrossMidnight() {
        // 1 January 2027 is a Friday.
        assertEquals(ms(4, 9, 30), ScheduleMath.nextInterval(ms(1, 18, 0), 30, 540, 1020, Days.WEEKDAYS, zone))
        assertEquals(ms(5, 0, 30), ScheduleMath.nextInterval(ms(5, 0, 5), 30, 1320, 120, Days.ALL, zone))
        assertNull(ScheduleMath.nextInterval(ms(4, 9, 0), 10, 540, 1020, 0, zone))
        assertNotNull(ScheduleMath.nextDaily(ms(4, 9, 0), 540, Days.ALL, zone))
        assertEquals(ms(5, 9, 0), ScheduleMath.nextDaily(ms(4, 9, 0), 540, Days.ALL, zone))
    }

    @Test fun formattingFollowsTextEdits() {
        val bold = listOf(Span(6, 11, SpanKind.BOLD))
        assertEquals(listOf(Span(9, 14, SpanKind.BOLD)), Spans.adjust("hello world", "my hello world", bold))
        assertEquals(listOf(Span(6, 12, SpanKind.BOLD)), Spans.adjust("hello world", "hello worlld", bold))
        assertTrue(Spans.adjust("hello world", "hello ", bold).isEmpty())
        // Text inserted directly before a span stays outside it.
        assertEquals(listOf(Span(7, 12, SpanKind.BOLD)), Spans.adjust("hello world", "hello Xworld", bold))
    }

    @Test fun togglingPartOfASpanSplitsIt() {
        val out = Spans.toggle(listOf(Span(0, 10, SpanKind.BOLD)), 3, 6, SpanKind.BOLD)
        assertEquals(listOf(Span(0, 3, SpanKind.BOLD), Span(6, 10, SpanKind.BOLD)), out)
    }

    @Test fun layoutSurvivesSaveAndReopen() {
        val d = Document(
            listOf(
                TextBlock("t", TextKind.CHECK, "a \"quoted\"\nline", listOf(Span(0, 1, SpanKind.COLOR, 0xFFFF0000)), true),
                ImageBlock("i", "x.jpg", 1.5f, 0.45f, ImageAlign.RIGHT, 90, Crop(0.1f, 0.2f, 0.9f, 0.8f), 2f),
            )
        )
        assertEquals(d, DocumentJson.decode(DocumentJson.encode(d)))
    }

    @Test fun movingAnImageReordersWithoutLosingText() {
        var n = 0
        val d = Document(listOf(TextBlock("a", text = "one"), TextBlock("b", text = "two"), ImageBlock("i", "x", 1f)))
        val moved = d.move("i", 1).ensureTrailingText { "n${n++}" }
        assertEquals(listOf("a", "i", "b"), moved.blocks.map { it.id })
        assertEquals("one\ntwo", moved.plainText)
    }

    @Test fun undoMergesTypingAndRedoRestores() {
        val h = History<String>()
        h.record("", "type", 0)
        h.record("a", "type", 100)
        assertEquals("", h.undo("ab"))
        assertEquals("ab", h.redo(""))
    }

    @Test fun csvCellsAreSafe() {
        assertEquals("\"'=1+1\"", Format.csv("=1+1"))
        assertEquals("\"a\"\"b\"", Format.csv("a\"b"))
    }
}
