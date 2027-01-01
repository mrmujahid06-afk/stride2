package com.stride.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stride.app.data.Note
import kotlinx.coroutines.launch

private fun Note.tagList() = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }

@Composable
fun NotesScreen(model: MainViewModel, open: (Long) -> Unit) {
    val notes by model.notes.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val filters = listOf("All") + notes.flatMap {
        listOfNotNull(
            it.folder.takeIf(String::isNotBlank),
            it.category.takeIf(String::isNotBlank),
        ) + it.tagList().map { tag -> "#$tag" }
    }.distinct()
    val shown = notes.filter { n ->
        (filter !in filters || filter == "All" || n.folder == filter || n.category == filter ||
            n.tagList().any { "#$it" == filter }) &&
            listOf(n.title, n.plainText, n.tags, n.folder, n.category).any { it.contains(query.trim(), true) }
    }

    fun delete(note: Note) {
        model.act { repository.deleteNote(note) }
        scope.launch {
            if (snackbar.showSnackbar("Note deleted", "Undo", duration = SnackbarDuration.Long) ==
                SnackbarResult.ActionPerformed
            ) model.act { repository.restoreNote(note) }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = { FloatingActionButton({ open(0) }) { Icon(Icons.Outlined.Add, "New note") } },
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).statusBarsPadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Title("My Notes") }
            item {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search notes") },
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    shape = MaterialTheme.shapes.large,
                )
            }
            if (filters.size > 1) item { Chips(filters, filter, { it }) { filter = it } }
            if (shown.isEmpty()) item {
                Hint(if (notes.isEmpty()) "No notes yet. Try one titled “Morning Exercise – 9:00 AM”." else "No matches.")
            }
            items(shown, key = { it.id }) { note ->
                Box(Modifier.animateItem()) {
                    NoteCard(model, note, open, ::delete)
                }
            }
        }
    }
}

@Composable
private fun NoteCard(model: MainViewModel, note: Note, open: (Long) -> Unit, delete: (Note) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val latest by rememberUpdatedState(note)
    fun pin() = model.act { repository.setPinned(latest, !latest.pinned) }
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = {
        when (it) {
            SwipeToDismissBoxValue.StartToEnd -> pin()
            SwipeToDismissBoxValue.EndToStart -> delete(latest)
            else -> {}
        }
        // The list updates from the database; the card itself springs back.
        false
    })
    SwipeToDismissBox(
        state = swipe,
        backgroundContent = {
            Row(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primaryContainer).padding(20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.PushPin, "Pin")
                Icon(Icons.Outlined.Delete, "Delete")
            }
        },
    ) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                Modifier.fillMaxWidth().combinedClickable(
                    onClick = { open(note.id) },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menu = true
                    },
                ).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        note.title.ifBlank { "Untitled" }, Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (note.pinned) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(18.dp))
                }
                if (note.plainText.isNotBlank()) Text(
                    note.plainText.trim(), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val meta = (listOf(note.folder, note.category) + note.tagList().map { "#$it" })
                    .filter { it.isNotBlank() }.joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall)
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(if (note.pinned) "Unpin" else "Pin") }, { menu = false; pin() })
                    DropdownMenuItem({ Text("Delete") }, { menu = false; delete(note) })
                }
            }
        }
    }
}
