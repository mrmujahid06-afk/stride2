package com.stride.core

/*
 * A note is an ordered list of blocks. Images are blocks of their own, so they can
 * never be drawn on top of text: moving or resizing one re-lays out everything else.
 */

enum class TextKind { PARAGRAPH, H1, H2, H3, BULLET, NUMBERED, CHECK }

enum class SpanKind { BOLD, ITALIC, UNDERLINE, COLOR, HIGHLIGHT, SIZE }

/** [value] is an ARGB color for COLOR/HIGHLIGHT and a size in sp for SIZE. */
data class Span(val start: Int, val end: Int, val kind: SpanKind, val value: Long = 0)

enum class ImageAlign { INLINE, LEFT, RIGHT, FULL }

/** Crop edges as fractions of the rotated picture. The original file is never modified. */
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f)

sealed interface Block {
    val id: String
}

data class TextBlock(
    override val id: String,
    val kind: TextKind = TextKind.PARAGRAPH,
    val text: String = "",
    val spans: List<Span> = emptyList(),
    val checked: Boolean = false,
) : Block

data class ImageBlock(
    override val id: String,
    val file: String,
    /** Pixel width / height of the source file. */
    val sourceAspect: Float,
    val widthFraction: Float = 1f,
    val align: ImageAlign = ImageAlign.FULL,
    /** 0, 90, 180 or 270. */
    val rotation: Int = 0,
    val crop: Crop = Crop(),
    /** Non-null when the user resized freely instead of keeping the aspect ratio. */
    val customAspect: Float? = null,
) : Block {
    val displayAspect: Float
        get() {
            customAspect?.let { return it }
            val rotated = if (rotation % 180 == 0) sourceAspect else 1f / sourceAspect
            val w = (crop.right - crop.left).coerceAtLeast(0.05f)
            val h = (crop.bottom - crop.top).coerceAtLeast(0.05f)
            return rotated * w / h
        }
}

data class Document(val blocks: List<Block>) {

    fun replace(block: Block) = Document(blocks.map { if (it.id == block.id) block else it })

    fun insertAfter(afterId: String?, block: Block): Document {
        val i = blocks.indexOfFirst { it.id == afterId }
        val at = if (i < 0) blocks.size else i + 1
        return Document(blocks.toMutableList().apply { add(at, block) })
    }

    fun remove(id: String, newId: () -> String): Document {
        val rest = blocks.filterNot { it.id == id }
        return Document(rest.ifEmpty { listOf(TextBlock(newId())) })
    }

    fun move(id: String, toIndex: Int): Document {
        val from = blocks.indexOfFirst { it.id == id }
        if (from < 0) return this
        val list = blocks.toMutableList()
        val b = list.removeAt(from)
        list.add(toIndex.coerceIn(0, list.size), b)
        return Document(list)
    }

    /** Guarantees there is always somewhere to type after a trailing image. */
    fun ensureTrailingText(newId: () -> String): Document =
        if (blocks.lastOrNull() is TextBlock) this else Document(blocks + TextBlock(newId()))

    val plainText: String
        get() = blocks.filterIsInstance<TextBlock>().joinToString("\n") { it.text }

    val imageFiles: List<String>
        get() = blocks.filterIsInstance<ImageBlock>().map { it.file }

    companion object {
        fun empty(newId: () -> String) = Document(listOf(TextBlock(newId())))
    }
}

object Spans {

    /** Moves formatting along with the text after an edit turned [old] into [new]. */
    fun adjust(old: String, new: String, spans: List<Span>): List<Span> {
        if (old == new) return spans
        val (prefix, suffix) = commonEnds(old, new)
        val oldEditEnd = old.length - suffix
        val delta = new.length - old.length
        return spans.mapNotNull { s ->
            val start = when {
                s.start < prefix -> s.start
                s.start >= oldEditEnd -> s.start + delta
                else -> prefix
            }
            val end = when {
                s.end <= prefix -> s.end
                s.end >= oldEditEnd -> s.end + delta
                else -> prefix
            }
            if (end > start) s.copy(start = start, end = end) else null
        }
    }

    /** Lengths of the unchanged prefix and suffix, never overlapping. */
    fun commonEnds(old: String, new: String): Pair<Int, Int> {
        val max = minOf(old.length, new.length)
        var p = 0
        while (p < max && old[p] == new[p]) p++
        var s = 0
        while (s < max - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
        return p to s
    }

    fun isCovered(spans: List<Span>, start: Int, end: Int, kind: SpanKind): Boolean {
        var reached = start
        for (s in spans.filter { it.kind == kind }.sortedBy { it.start }) {
            if (s.start <= reached && s.end > reached) reached = s.end
        }
        return reached >= end
    }

    fun clear(spans: List<Span>, start: Int, end: Int, kind: SpanKind): List<Span> =
        spans.flatMap { s ->
            if (s.kind != kind || s.end <= start || s.start >= end) listOf(s)
            else listOfNotNull(
                if (s.start < start) s.copy(end = start) else null,
                if (s.end > end) s.copy(start = end) else null,
            )
        }

    fun set(spans: List<Span>, start: Int, end: Int, kind: SpanKind, value: Long = 0): List<Span> =
        if (end <= start) spans else clear(spans, start, end, kind) + Span(start, end, kind, value)

    fun toggle(spans: List<Span>, start: Int, end: Int, kind: SpanKind): List<Span> =
        if (isCovered(spans, start, end, kind)) clear(spans, start, end, kind)
        else set(spans, start, end, kind)

    /** Formatting that text typed at [cursor] should inherit. */
    fun at(spans: List<Span>, cursor: Int): List<Span> =
        spans.filter { it.start < cursor && it.end >= cursor }

    fun slice(spans: List<Span>, from: Int, to: Int): List<Span> =
        spans.mapNotNull { s ->
            val a = maxOf(s.start, from)
            val b = minOf(s.end, to)
            if (b > a) s.copy(start = a - from, end = b - from) else null
        }

    fun shift(spans: List<Span>, by: Int): List<Span> =
        spans.map { it.copy(start = it.start + by, end = it.end + by) }
}

/** Snapshot undo/redo. Edits sharing a [tag] in quick succession collapse into one step. */
class History<T>(private val limit: Int = 100, private val mergeWindowMs: Long = 1_000) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    private var lastTag: String? = null
    private var lastAt = 0L

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(before: T, tag: String?, now: Long) {
        val merge = tag != null && tag == lastTag && now - lastAt < mergeWindowMs
        if (!merge) {
            past.addLast(before)
            if (past.size > limit) past.removeFirst()
        }
        future.clear()
        lastTag = tag
        lastAt = now
    }

    fun undo(current: T): T? {
        val prev = past.removeLastOrNull() ?: return null
        future.addLast(current)
        lastTag = null
        return prev
    }

    fun redo(current: T): T? {
        val next = future.removeLastOrNull() ?: return null
        past.addLast(current)
        lastTag = null
        return next
    }
}
