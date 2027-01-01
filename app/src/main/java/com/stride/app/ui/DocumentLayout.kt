package com.stride.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import com.stride.core.Block
import com.stride.core.ImageAlign
import com.stride.core.ImageBlock
import com.stride.core.TextBlock

/**
 * Lays blocks out like a document. Every block gets its own rectangle, so nothing can
 * overlap. A left or right picture has the following text blocks stacked beside it
 * until they pass its bottom edge. [content] must emit exactly one child per block,
 * in order; keeping them flat means focus and drags survive any re-flow.
 */
@Composable
fun DocumentLayout(blocks: List<Block>, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val placed = ArrayList<Triple<Placeable, Int, Int>>(measurables.size)
        var y = 0
        // The picture text is currently flowing beside.
        var floatBottom = 0
        var floatWidth = 0
        var floatLeft = true

        measurables.forEachIndexed { i, measurable ->
            val block = blocks.getOrNull(i)
            if (block is ImageBlock) {
                y = maxOf(y, floatBottom)
                val side = block.align == ImageAlign.LEFT || block.align == ImageAlign.RIGHT
                val fraction = if (block.align == ImageAlign.FULL) 1f else block.widthFraction.coerceIn(0.25f, 1f)
                val w = (width * if (side) fraction.coerceAtMost(0.65f) else fraction).toInt()
                val p = measurable.measure(Constraints.fixedWidth(w))
                val beside = side && blocks.getOrNull(i + 1) is TextBlock
                val x = if (block.align == ImageAlign.RIGHT) width - w else 0
                placed += Triple(p, x, y)
                if (beside) {
                    floatBottom = y + p.height
                    floatWidth = w
                    floatLeft = block.align == ImageAlign.LEFT
                } else {
                    y += p.height
                }
            } else {
                val narrow = y < floatBottom
                val w = if (narrow) width - floatWidth else width
                val p = measurable.measure(Constraints.fixedWidth(w))
                placed += Triple(p, if (narrow && floatLeft) floatWidth else 0, y)
                y += p.height
            }
        }
        val height = maxOf(y, floatBottom).coerceAtLeast(constraints.minHeight)
        layout(width, height) { placed.forEach { (p, x, top) -> p.placeRelative(x, top) } }
    }
}
