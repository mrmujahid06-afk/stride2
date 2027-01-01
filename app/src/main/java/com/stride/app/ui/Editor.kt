package com.stride.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.stride.core.Crop
import com.stride.core.ExerciseParser
import com.stride.core.ImageAlign
import com.stride.core.ImageBlock
import com.stride.core.SpanKind
import com.stride.core.TextBlock
import com.stride.core.TextKind
import java.io.File

@Composable
private fun Tool(icon: ImageVector, label: String, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) {
        Icon(icon, label, tint = if (active) MaterialTheme.colorScheme.primary else LocalContentColor.current)
    }
}

@Composable
fun EditorScreen(main: MainViewModel, noteId: Long, back: () -> Unit) {
    val model: EditorViewModel = viewModel()
    LaunchedEffect(noteId) { model.load(noteId) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.flush() }

    fun close() { model.flush(); back() }
    BackHandler { close() }

    val context = LocalContext.current
    var details by remember { mutableStateOf(false) }
    var cropping by remember { mutableStateOf<ImageBlock?>(null) }
    var cameraPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
        it.forEach(model::addImage)
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        if (taken) model.addImage(Uri.fromFile(File(cameraPath)))
    }
    fun takePhoto() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}.jpg")
        cameraPath = file.path
        try {
            camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.files", file))
        } catch (e: android.content.ActivityNotFoundException) {
            main.message.value = "No camera app found."
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Tool(Icons.AutoMirrored.Outlined.ArrowBack, "Back") { close() }
            Spacer(Modifier.weight(1f))
            Tool(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled = model.canUndo) { model.undo() }
            Tool(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled = model.canRedo) { model.redo() }
            Tool(Icons.Outlined.PushPin, "Pin", active = model.note.pinned) {
                model.setMeta(model.note.copy(pinned = !model.note.pinned))
            }
            Tool(Icons.Outlined.Folder, "Organise") { details = true }
        }
        model.saveError?.let {
            Text(it, Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
        }
        if (!model.loaded) return@Column

        DocumentBody(main, model, Modifier.weight(1f))

        val found = remember(model.page, model.note.syncExercises) {
            if (model.note.syncExercises) ExerciseParser.parse(model.page.title, model.doc).size else 0
        }
        if (found > 0) Text(
            "$found ${if (found == 1) "exercise" else "exercises"} added to your planner",
            Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
        )

        HorizontalDivider()
        val image = model.image()
        if (image != null) ImageTools(model, image) { cropping = image }
        else TextTools(
            model,
            onGallery = { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onCamera = ::takePhoto,
        )
    }

    cropping?.let { block ->
        CropDialog(main.app.images, block, { cropping = null }) {
            model.update(block.copy(crop = it, customAspect = null))
            cropping = null
        }
    }

    if (details) ModalBottomSheet({ details = false }) {
        val note = model.note
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextInput("Folder", note.folder) { model.setMeta(model.note.copy(folder = it)) }
            TextInput("Category", note.category) { model.setMeta(model.note.copy(category = it)) }
            TextInput("Tags, separated by commas", note.tags) { model.setMeta(model.note.copy(tags = it)) }
            SwitchRow("Add exercises from this note to the planner", note.syncExercises) {
                model.setMeta(model.note.copy(syncExercises = it))
            }
            TextButton({ details = false; model.delete(); back() }) {
                Text("Delete note", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun DocumentBody(main: MainViewModel, model: EditorViewModel, modifier: Modifier) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    var viewport by remember { mutableStateOf(Rect.Zero) }
    var pageBounds by remember { mutableStateOf(Rect.Zero) }
    val centers = remember { HashMap<String, Float>() }

    fun drag(id: String, finger: Offset) {
        val others = model.doc.blocks.filter { it.id != id }
        model.moveImage(id, others.count { (centers[it.id] ?: Float.MAX_VALUE) < finger.y })
        val edge = with(density) { 72.dp.toPx() }
        if (finger.y < viewport.top + edge) scroll.dispatchRawDelta(-edge / 5)
        if (finger.y > viewport.bottom - edge) scroll.dispatchRawDelta(edge / 5)
    }

    fun resize(block: ImageBlock, finger: Offset, topLeft: Offset) {
        if (pageBounds.width <= 0) return
        // A right-aligned picture grows towards the left.
        val raw = if (block.align == ImageAlign.RIGHT) pageBounds.right - finger.x else finger.x - topLeft.x
        val fraction = (raw / pageBounds.width).coerceIn(0.25f, 1f)
        val align = if (block.align == ImageAlign.FULL && fraction < 0.97f) ImageAlign.INLINE else block.align
        val height = (finger.y - topLeft.y).coerceAtLeast(with(density) { 48.dp.toPx() })
        val custom = if (block.customAspect == null) null
        else (fraction * pageBounds.width / height).coerceIn(0.2f, 6f)
        model.update(block.copy(widthFraction = fraction, align = align, customAspect = custom), "size${block.id}")
    }

    Column(modifier.fillMaxWidth().onGloballyPositioned { viewport = it.boundsInRoot() }.verticalScroll(scroll)) {
        BasicTextField(
            model.page.title, { model.setTitle(it.replace("\n", " ")) },
            Modifier.fillMaxWidth().padding(20.dp, 8.dp),
            textStyle = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            decorationBox = { inner ->
                Box {
                    if (model.page.title.isEmpty()) Hint("Title, e.g. Morning Exercise – 9:00 AM")
                    inner()
                }
            },
        )
        val blocks = model.doc.blocks
        DocumentLayout(
            blocks,
            Modifier.fillMaxWidth().padding(horizontal = 14.dp).onGloballyPositioned { pageBounds = it.boundsInRoot() },
        ) {
            var number = 0
            blocks.forEach { block ->
                key(block.id) {
                    // Unclipped position, so blocks scrolled out of view still count.
                    Box(Modifier.onGloballyPositioned { centers[block.id] = it.positionInRoot().y + it.size.height / 2f }) {
                        when (block) {
                            is TextBlock -> {
                                number = if (block.kind == TextKind.NUMBERED) number + 1 else 0
                                TextBlockView(model, block, number)
                            }
                            is ImageBlock -> {
                                number = 0
                                ImageBlockView(
                                    main.app.images, block, model.selectedImage == block.id,
                                    onSelect = { model.selectedImage = block.id },
                                    onDrag = { drag(block.id, it) },
                                    onResize = { finger, topLeft ->
                                        model.image(block.id)?.let { resize(it, finger, topLeft) }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
        // Tapping the empty space below continues the last paragraph.
        Box(
            Modifier.fillMaxWidth().height(240.dp).clickable(interactionSource = null, indication = null) {
                (model.doc.blocks.lastOrNull() as? TextBlock)?.let { model.focusRequest = it.id to it.text.length }
            }
        )
    }
}

private val textColors = listOf(0xFFD64545, 0xFFD9822B, 0xFF2E8B57, 0xFF3B6FD4, 0xFF8A56C2)
private val highlights = listOf(0x66FFD54FL, 0x6681C784L, 0x6664B5F6L, 0x66F48FB1L)
private val sizes = listOf(13, 16, 20, 24, 30)

@Composable
private fun TextTools(model: EditorViewModel, onGallery: () -> Unit, onCamera: () -> Unit) {
    var palette by remember { mutableStateOf("") }
    val styles = model.activeStyles().map { it.kind }.toSet()
    val kind = model.textBlock()?.kind

    if (palette.isNotEmpty()) Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (palette == "size") sizes.forEach {
            TextButton({ model.style(SpanKind.SIZE, it.toLong()); palette = "" }) { Text("$it") }
        } else {
            val spanKind = if (palette == "color") SpanKind.COLOR else SpanKind.HIGHLIGHT
            (if (palette == "color") textColors else highlights).forEach { c ->
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Color(c.toInt()))
                        .clickable { model.style(spanKind, c); palette = "" }
                )
            }
        }
        TextButton({
            val k = when (palette) {
                "color" -> SpanKind.COLOR
                "size" -> SpanKind.SIZE
                else -> SpanKind.HIGHLIGHT
            }
            model.style(k, null)
            palette = ""
        }) { Text("Default") }
    }

    Row(Modifier.horizontalScroll(rememberScrollState())) {
        Tool(Icons.Outlined.FormatBold, "Bold", SpanKind.BOLD in styles) { model.style(SpanKind.BOLD, 0) }
        Tool(Icons.Outlined.FormatItalic, "Italic", SpanKind.ITALIC in styles) { model.style(SpanKind.ITALIC, 0) }
        Tool(Icons.Outlined.FormatUnderlined, "Underline", SpanKind.UNDERLINE in styles) {
            model.style(SpanKind.UNDERLINE, 0)
        }
        Tool(Icons.Outlined.FormatColorText, "Text colour", SpanKind.COLOR in styles) {
            palette = if (palette == "color") "" else "color"
        }
        Tool(Icons.Outlined.BorderColor, "Highlight", SpanKind.HIGHLIGHT in styles) {
            palette = if (palette == "mark") "" else "mark"
        }
        Tool(Icons.Outlined.FormatSize, "Font size", SpanKind.SIZE in styles) {
            palette = if (palette == "size") "" else "size"
        }
        listOf(TextKind.H1 to "H1", TextKind.H2 to "H2", TextKind.H3 to "H3").forEach { (k, label) ->
            TextButton({ model.setKind(k) }) {
                Text(
                    label,
                    color = if (kind == k) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        Tool(Icons.AutoMirrored.Outlined.FormatListBulleted, "Bullets", kind == TextKind.BULLET) {
            model.setKind(TextKind.BULLET)
        }
        Tool(Icons.Outlined.FormatListNumbered, "Numbered list", kind == TextKind.NUMBERED) {
            model.setKind(TextKind.NUMBERED)
        }
        Tool(Icons.Outlined.CheckBox, "Checklist", kind == TextKind.CHECK) { model.setKind(TextKind.CHECK) }
        Tool(Icons.Outlined.Image, "Add from gallery") { onGallery() }
        Tool(Icons.Outlined.PhotoCamera, "Take photo") { onCamera() }
    }
}

@Composable
private fun ImageTools(model: EditorViewModel, image: ImageBlock, onCrop: () -> Unit) {
    val index = model.doc.blocks.indexOfFirst { it.id == image.id }
    Column {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ImageAlign.entries.forEach {
                FilterChip(image.align == it, { model.align(image, it) }, {
                    Text(it.name.lowercase().replaceFirstChar(Char::uppercase))
                })
            }
            FilterChip(image.customAspect == null, {
                model.update(image.copy(customAspect = if (image.customAspect == null) image.displayAspect else null))
            }, { Text("Lock ratio") })
        }
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Tool(Icons.Outlined.RotateRight, "Rotate") {
                val c = image.crop
                model.update(
                    image.copy(
                        rotation = (image.rotation + 90) % 360,
                        crop = Crop(1f - c.bottom, c.left, 1f - c.top, c.right),
                        customAspect = image.customAspect?.let { 1f / it },
                    )
                )
            }
            Tool(Icons.Outlined.Crop, "Crop") { onCrop() }
            Tool(Icons.Outlined.ArrowUpward, "Move up", enabled = index > 0) { model.moveImage(image.id, index - 1) }
            Tool(Icons.Outlined.ArrowDownward, "Move down", enabled = index < model.doc.blocks.lastIndex) {
                model.moveImage(image.id, index + 1)
            }
            Tool(Icons.Outlined.Delete, "Remove picture") { model.removeImage(image.id) }
            TextButton({ model.selectedImage = null }) { Text("Done") }
        }
    }
}
