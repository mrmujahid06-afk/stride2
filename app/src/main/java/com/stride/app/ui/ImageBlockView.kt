package com.stride.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.stride.app.data.ImageStore
import com.stride.core.Crop
import com.stride.core.ImageBlock

@Composable
private fun rememberPicture(images: ImageStore, block: ImageBlock, cropped: Boolean): State<Bitmap?> =
    produceState<Bitmap?>(null, block.file, block.rotation, block.crop, cropped) {
        value = images.load(block, cropped)
    }

/**
 * [onDrag] and [onResize] receive the finger position in root coordinates, which stays
 * valid while the picture itself moves during a reflow.
 */
@Composable
fun ImageBlockView(
    images: ImageStore,
    block: ImageBlock,
    selected: Boolean,
    onSelect: () -> Unit,
    onDrag: (Offset) -> Unit,
    onResize: (finger: Offset, imageTopLeft: Offset) -> Unit,
) {
    val bitmap by rememberPicture(images, block, true)
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var handle by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var dragging by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val drag by rememberUpdatedState(onDrag)
    val resize by rememberUpdatedState(onResize)
    val select by rememberUpdatedState(onSelect)
    val shape = RoundedCornerShape(14.dp)

    Box(Modifier.padding(6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(block.displayAspect.coerceIn(0.2f, 6f))
                .onGloballyPositioned { coords = it }
                .alpha(if (dragging) 0.6f else 1f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
                .clickable { select() }
                .pointerInput(block.id) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            dragging = true
                            select()
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onDrag = { change, _ ->
                            change.consume()
                            coords?.takeIf { it.isAttached }?.let { drag(it.localToRoot(change.position)) }
                        },
                    )
                }
        ) {
            bitmap?.let {
                Image(
                    it.asImageBitmap(), "Picture in note", Modifier.fillMaxSize(),
                    contentScale = if (block.customAspect != null) ContentScale.FillBounds else ContentScale.Crop,
                )
            }
        }
        if (selected) Box(
            Modifier.align(Alignment.BottomEnd).size(44.dp)
                .onGloballyPositioned { handle = it }
                .pointerInput(block.id) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val h = handle?.takeIf { it.isAttached }
                        val c = coords?.takeIf { it.isAttached }
                        if (h != null && c != null) resize(h.localToRoot(change.position), c.localToRoot(Offset.Zero))
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.OpenInFull, "Resize", Modifier.size(16.dp), MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

/** Drag a corner to reshape the crop, or drag inside it to move it. */
@Composable
fun CropDialog(images: ImageStore, block: ImageBlock, onDismiss: () -> Unit, onDone: (Crop) -> Unit) {
    val bitmap by rememberPicture(images, block, false)
    var crop by remember { mutableStateOf(block.crop) }
    val color = MaterialTheme.colorScheme.primary
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Crop") },
        text = {
            val picture = bitmap ?: return@AlertDialog
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.heightIn(max = 420.dp).aspectRatio(picture.width.toFloat() / picture.height)) {
                    Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                    Canvas(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            var corner = -1
                            detectDragGestures(
                                onDragStart = { p ->
                                    val x = p.x / size.width
                                    val y = p.y / size.height
                                    val corners = listOf(
                                        crop.left to crop.top, crop.right to crop.top,
                                        crop.left to crop.bottom, crop.right to crop.bottom,
                                    )
                                    corner = corners.indices.minBy {
                                        val dx = (corners[it].first - x) * size.width
                                        val dy = (corners[it].second - y) * size.height
                                        dx * dx + dy * dy
                                    }
                                    val dx = (corners[corner].first - x) * size.width
                                    val dy = (corners[corner].second - y) * size.height
                                    if (dx * dx + dy * dy > 56.dp.toPx() * 56.dp.toPx()) corner = -1
                                },
                                onDrag = { change, amount ->
                                    change.consume()
                                    val dx = amount.x / size.width
                                    val dy = amount.y / size.height
                                    crop = if (corner < 0) {
                                        val mx = dx.coerceIn(-crop.left, 1f - crop.right)
                                        val my = dy.coerceIn(-crop.top, 1f - crop.bottom)
                                        Crop(crop.left + mx, crop.top + my, crop.right + mx, crop.bottom + my)
                                    } else {
                                        val leftSide = corner % 2 == 0
                                        val topSide = corner < 2
                                        Crop(
                                            if (leftSide) (crop.left + dx).coerceIn(0f, crop.right - 0.1f) else crop.left,
                                            if (topSide) (crop.top + dy).coerceIn(0f, crop.bottom - 0.1f) else crop.top,
                                            if (!leftSide) (crop.right + dx).coerceIn(crop.left + 0.1f, 1f) else crop.right,
                                            if (!topSide) (crop.bottom + dy).coerceIn(crop.top + 0.1f, 1f) else crop.bottom,
                                        )
                                    }
                                },
                            )
                        }
                    ) {
                        val tl = Offset(crop.left * size.width, crop.top * size.height)
                        val br = Offset(crop.right * size.width, crop.bottom * size.height)
                        val dim = Color.Black.copy(alpha = 0.55f)
                        drawRect(dim, Offset.Zero, Size(size.width, tl.y))
                        drawRect(dim, Offset(0f, br.y), Size(size.width, size.height - br.y))
                        drawRect(dim, Offset(0f, tl.y), Size(tl.x, br.y - tl.y))
                        drawRect(dim, Offset(br.x, tl.y), Size(size.width - br.x, br.y - tl.y))
                        drawRect(color, tl, Size(br.x - tl.x, br.y - tl.y), style = Stroke(2.dp.toPx()))
                        listOf(tl, br, Offset(tl.x, br.y), Offset(br.x, tl.y)).forEach { drawCircle(color, 9.dp.toPx(), it) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ onDone(crop) }) { Text("Apply") } },
        dismissButton = {
            Row {
                TextButton({ crop = Crop() }) { Text("Reset") }
                TextButton(onDismiss) { Text("Cancel") }
            }
        },
    )
}
