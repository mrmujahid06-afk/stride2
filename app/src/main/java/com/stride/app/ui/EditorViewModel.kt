package com.stride.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.stride.app.App
import com.stride.app.data.Note
import com.stride.core.Block
import com.stride.core.Document
import com.stride.core.DocumentJson
import com.stride.core.History
import com.stride.core.ImageAlign
import com.stride.core.ImageBlock
import com.stride.core.Span
import com.stride.core.SpanKind
import com.stride.core.Spans
import com.stride.core.TextBlock
import com.stride.core.TextKind
import java.util.UUID
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private fun newId() = UUID.randomUUID().toString()

data class Page(val title: String, val doc: Document)

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App

    var note by mutableStateOf(Note(body = ""))
        private set
    var page by mutableStateOf(Page("", Document.empty(::newId)))
        private set
    var loaded by mutableStateOf(false)
        private set
    var focused by mutableStateOf<String?>(null)
    var selectedImage by mutableStateOf<String?>(null)
    var selection by mutableStateOf(TextRange.Zero)
        private set
    /** Block id and cursor position that should receive focus. */
    var focusRequest by mutableStateOf<Pair<String, Int>?>(null)
    /** Styles for the next typed text; null means inherit from the character before. */
    private var pending by mutableStateOf<List<Span>?>(null)
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var saveError by mutableStateOf<String?>(null)
        private set

    private val history = History<Page>()
    private var dirty = false
    private var deleted = false
    private var saveJob: Job? = null
    private val saving = Mutex()
    private var requested: Long? = null

    val doc get() = page.doc

    fun load(id: Long) {
        if (requested != null) return
        requested = id
        viewModelScope.launch {
            val existing = if (id != 0L) app.repository.note(id) else null
            if (existing != null) {
                try {
                    page = Page(existing.title, DocumentJson.decode(existing.body).ensureTrailingText(::newId))
                    note = existing
                } catch (e: Exception) {
                    // Never overwrite a note that could not be read.
                    saveError = "This note could not be opened."
                    return@launch
                }
            }
            loaded = true
        }
    }

    private fun flags() {
        canUndo = history.canUndo
        canRedo = history.canRedo
    }

    private fun change(next: Page, tag: String? = null) {
        if (next == page) return
        history.record(page, tag, System.currentTimeMillis())
        page = next
        flags()
        scheduleSave()
    }

    private fun changeDoc(next: Document, tag: String? = null) = change(page.copy(doc = next), tag)

    private fun scheduleSave() {
        dirty = true
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(500)
            flush()
        }
    }

    /** Runs in the application scope so leaving the screen cannot cancel a write. */
    fun flush() {
        if (!loaded || !dirty || deleted) return
        dirty = false
        app.scope.launch {
            saving.withLock {
                val current = page
                if (deleted) return@withLock
                if (note.id == 0L && current.title.isBlank() && current.doc.plainText.isBlank() &&
                    current.doc.imageFiles.isEmpty()
                ) return@withLock
                try {
                    val row = note.copy(title = current.title)
                    val id = app.repository.saveNote(row, current.doc)
                    note = note.copy(id = id)
                    saveError = null
                } catch (e: Exception) {
                    dirty = true
                    saveError = "Couldn't save: ${e.message}"
                }
            }
        }
    }

    override fun onCleared() = flush()

    fun setMeta(next: Note) {
        note = next
        scheduleSave()
    }

    fun delete() {
        deleted = true
        saveJob?.cancel()
        val target = note
        app.scope.launch {
            saving.withLock { if (note.id != 0L) app.repository.deleteNote(target.copy(id = note.id)) }
        }
    }

    fun setTitle(title: String) = change(page.copy(title = title), "title")

    fun undo() {
        history.undo(page)?.let { page = it; pending = null; scheduleSave() }
        flags()
    }

    fun redo() {
        history.redo(page)?.let { page = it; pending = null; scheduleSave() }
        flags()
    }

    fun textBlock(id: String? = focused) = doc.blocks.firstOrNull { it.id == id } as? TextBlock

    fun select(id: String, range: TextRange) {
        if (focused == id && range == selection) return
        focused = id
        selection = range
        selectedImage = null
        pending = null
    }

    fun setText(id: String, text: String, cursor: TextRange) {
        val block = textBlock(id) ?: return
        focused = id
        if (block.text != text) {
            var spans = Spans.adjust(block.text, text, block.spans)
            val (prefix, suffix) = Spans.commonEnds(block.text, text)
            val end = text.length - suffix
            if (end > prefix) {
                val style = pending ?: Spans.at(block.spans, prefix)
                SpanKind.entries.forEach { spans = Spans.clear(spans, prefix, end, it) }
                style.forEach { spans = Spans.set(spans, prefix, end, it.kind, it.value) }
            }
            changeDoc(doc.replace(block.copy(text = text, spans = spans)), "type$id")
        } else if (cursor != selection) {
            pending = null
        }
        selection = cursor
    }

    /** Enter pressed or several lines pasted: each line becomes its own block. */
    fun split(id: String, text: String) {
        val block = textBlock(id) ?: return
        val isList = block.kind == TextKind.BULLET || block.kind == TextKind.NUMBERED || block.kind == TextKind.CHECK
        if (isList && block.text.isEmpty() && text == "\n") {
            changeDoc(doc.replace(block.copy(kind = TextKind.PARAGRAPH, checked = false)))
            focusRequest = id to 0
            return
        }
        val spans = Spans.adjust(block.text, text, block.spans)
        var offset = 0
        val parts = text.split('\n').mapIndexed { i, line ->
            val part = Spans.slice(spans, offset, offset + line.length)
            offset += line.length + 1
            if (i == 0) block.copy(text = line, spans = part)
            else {
                val heading = block.kind in listOf(TextKind.H1, TextKind.H2, TextKind.H3)
                TextBlock(newId(), if (heading) TextKind.PARAGRAPH else block.kind, line, part)
            }
        }
        val list = doc.blocks.toMutableList()
        val at = list.indexOfFirst { it.id == id }
        list.removeAt(at)
        list.addAll(at, parts)
        changeDoc(Document(list))
        // Enter puts the cursor at the start of the new line; a paste leaves it at the end.
        val lines = text.count { it == '\n' }
        focusRequest = parts.last().id to if (lines == 1) 0 else parts.last().text.length
    }

    fun backspaceAtStart(id: String) {
        val block = textBlock(id) ?: return
        if (block.kind != TextKind.PARAGRAPH) {
            changeDoc(doc.replace(block.copy(kind = TextKind.PARAGRAPH, checked = false)))
            return
        }
        val at = doc.blocks.indexOfFirst { it.id == id }
        when (val previous = doc.blocks.getOrNull(at - 1)) {
            is TextBlock -> {
                val merged = previous.copy(
                    text = previous.text + block.text,
                    spans = previous.spans + Spans.shift(block.spans, previous.text.length),
                )
                changeDoc(doc.replace(merged).remove(id, ::newId))
                focusRequest = previous.id to previous.text.length
            }
            is ImageBlock -> {
                if (block.text.isEmpty() && at < doc.blocks.lastIndex) changeDoc(doc.remove(id, ::newId))
                selectedImage = previous.id
            }
            null -> {}
        }
    }

    fun setKind(kind: TextKind) {
        val block = textBlock() ?: return
        changeDoc(doc.replace(block.copy(kind = if (block.kind == kind) TextKind.PARAGRAPH else kind)))
    }

    fun toggleChecked(id: String) {
        val block = textBlock(id) ?: return
        changeDoc(doc.replace(block.copy(checked = !block.checked)))
    }

    fun activeStyles(): List<Span> {
        val block = textBlock() ?: return emptyList()
        if (selection.collapsed) return pending ?: Spans.at(block.spans, selection.start)
        return block.spans.filter { Spans.isCovered(block.spans, selection.min, selection.max, it.kind) }
    }

    /** [value] null removes a colour or size; for bold, italic and underline it toggles. */
    fun style(kind: SpanKind, value: Long?) {
        val block = textBlock() ?: return
        val toggles = kind == SpanKind.BOLD || kind == SpanKind.ITALIC || kind == SpanKind.UNDERLINE
        if (selection.collapsed) {
            val current = pending ?: Spans.at(block.spans, selection.start)
            val without = current.filter { it.kind != kind }
            val remove = if (toggles) current.any { it.kind == kind } else value == null
            pending = if (remove) without else without + Span(0, 0, kind, value ?: 0)
            return
        }
        val a = selection.min.coerceIn(0, block.text.length)
        val b = selection.max.coerceIn(0, block.text.length)
        val spans = when {
            toggles -> Spans.toggle(block.spans, a, b, kind)
            value == null -> Spans.clear(block.spans, a, b, kind)
            else -> Spans.set(block.spans, a, b, kind, value)
        }
        changeDoc(doc.replace(block.copy(spans = spans)))
    }

    fun addImage(uri: Uri) {
        val after = focused
        viewModelScope.launch {
            val imported = app.images.import(uri)
            if (imported == null) {
                saveError = "That picture couldn't be read."
                return@launch
            }
            val image = ImageBlock(newId(), imported.first, imported.second)
            changeDoc(doc.insertAfter(after, image).ensureTrailingText(::newId))
            selectedImage = image.id
        }
    }

    fun image(id: String? = selectedImage) = doc.blocks.firstOrNull { it.id == id } as? ImageBlock

    fun update(block: Block, tag: String? = null) = changeDoc(doc.replace(block), tag)

    fun align(block: ImageBlock, align: ImageAlign) {
        val width = when (align) {
            ImageAlign.FULL -> 1f
            ImageAlign.LEFT, ImageAlign.RIGHT -> block.widthFraction.coerceAtMost(0.45f)
            ImageAlign.INLINE -> block.widthFraction.coerceAtMost(0.7f)
        }
        update(block.copy(align = align, widthFraction = width))
    }

    fun moveImage(id: String, toIndex: Int) {
        val from = doc.blocks.indexOfFirst { it.id == id }
        if (from >= 0 && from != toIndex) changeDoc(doc.move(id, toIndex).ensureTrailingText(::newId), "drag$id")
    }

    fun removeImage(id: String) {
        changeDoc(doc.remove(id, ::newId))
        selectedImage = null
    }
}
