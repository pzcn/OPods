package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt

const val tableColumnMinWidth = 48f
private const val RESIZE_HANDLE_WIDTH = 12f

@Immutable
data class TableColumn(
    val id: String,
    val label: String,
    val width: Float? = null,
    val flex: Float = 0f,
    val end: Boolean = false,
) {
    init { require((width == null) != (flex == 0f)) }
}

/** Each column's width in dp within [width], dragged [overrides] first. */
fun tableColumnWidths(columns: List<TableColumn>, width: Float, overrides: Map<String, Float> = emptyMap()): List<Float> {
    val sized = columns.map { overrides[it.id] ?: it.width }
    var fixed = 0f
    var flex = 0f
    var flexCount = 0
    columns.forEachIndexed { i, c ->
        val size = sized[i]
        if (size == null) { flex += c.flex; flexCount++ } else fixed += size
    }
    val free = width - fixed
    if (overrides.isEmpty() || (flexCount > 0 && free >= flexCount * tableColumnMinWidth)) {
        val share = free.coerceAtLeast(0f)
        return columns.mapIndexed { i, c -> sized[i] ?: share * c.flex / flex }
    }
    // The window has shrunk below the dragged widths, or they left no column
    // to take up the slack: everything scales to fit.
    val natural = sized.map { it ?: tableColumnMinWidth }
    val total = natural.sum()
    return natural.map { it * width / total }
}

/** The overrides after the edge after [boundary] moves by [delta] dp. */
fun resizedTableColumns(
    columns: List<TableColumn>,
    widths: List<Float>,
    overrides: Map<String, Float>,
    boundary: Int,
    delta: Float,
): Map<String, Float> {
    val resized = widths.toMutableList()
    if (delta > 0) {
        var rest = delta
        for (i in boundary + 1 until columns.size) {
            if (rest <= 0) break
            val taken = rest.coerceIn(0f, (resized[i] - tableColumnMinWidth).coerceAtLeast(0f))
            resized[i] -= taken
            rest -= taken
        }
        resized[boundary] += delta - rest
    } else {
        val given = (-delta).coerceIn(0f, (resized[boundary] - tableColumnMinWidth).coerceAtLeast(0f))
        resized[boundary] -= given
        resized[boundary + 1] += given
    }
    val out = overrides.toMutableMap()
    columns.forEachIndexed { i, c -> if (resized[i] != widths[i]) out[c.id] = resized[i] }
    return out
}

/** A row of cells at the columns' [widths], each padded by [inset] and aligned to its column's side. */
@Composable
fun TableCells(
    columns: List<TableColumn>,
    widths: List<Float>,
    height: Float,
    inset: Float,
    modifier: Modifier = Modifier,
    cells: List<@Composable () -> Unit>,
) {
    val exact = remember { ExactSize() }
    Layout(
        content = {
            cells.forEachIndexed { i, cell ->
                Padded(EdgeInsets(inset, 0f, inset, 0f)) {
                    ExactAlign(alignment = if (columns[i].end) Alignment.CenterEnd else Alignment.CenterStart) { cell() }
                }
            }
        },
        modifier = modifier.exactSize(exact),
    ) { ms, c ->
        val h = height * density
        val rtl = layoutDirection == LayoutDirection.Rtl
        var x = 0f
        val placed = ms.mapIndexed { i, m ->
            val w = widths[i] * density
            // Sized whole, a cell keeps a change of its content from the row.
            val p = m.measureExact(ExactConstraints.tight(w, h))
            val at = x
            x += w
            Triple(p, at, w)
        }
        val total = x
        exact.width = total
        exact.height = h
        layout(total.roundToInt().coerceIn(c.minWidth, c.maxWidth), h.roundToInt()) {
            for ((p, at, w) in placed) placeExact(p, if (rtl) total - at - w else at, 0f)
        }
    }
}

/** Lays drag handles over [content] at the edges between resizable columns. */
@Composable
fun TableColumnResizer(
    columns: List<TableColumn>,
    widths: List<Float>,
    onResize: (boundary: Int, delta: Float) -> Unit,
    onResizeEnd: () -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val edges = ArrayList<Pair<Int, Float>>()
    var edge = 0f
    for (b in 0 until columns.size - 1) {
        edge += widths[b]
        edges += b to edge
    }
    val exact = remember { ExactSize() }
    Layout(
        content = {
            content()
            for ((b, _) in edges) ResizeHandle(onDrag = { onResize(b, it * direction) }, onDragEnd = onResizeEnd, onReset = onReset)
        },
        modifier = modifier.exactSize(exact),
    ) { ms, c ->
        val child = ms.first().measureExact(ExactConstraints.take(c))
        val cw = child.exactWidth(child.width)
        val ch = child.exactHeight(child.height)
        exact.width = cw
        exact.height = ch
        val rtl = layoutDirection == LayoutDirection.Rtl
        val hw = RESIZE_HANDLE_WIDTH * density
        val handles = ms.drop(1).map { it.measureExact(ExactConstraints.tight(hw, ch)) }
        layout(child.width, child.height) {
            child.place(0, 0)
            handles.forEachIndexed { i, p ->
                val start = edges[i].second * density - hw / 2
                placeExact(p, if (rtl) cw - start - hw else start, 0f)
            }
        }
    }
}

@Composable
private fun ResizeHandle(onDrag: (Float) -> Unit, onDragEnd: () -> Unit, onReset: () -> Unit) {
    var hovered by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val reset by rememberUpdatedState(onReset)
    val color = Theme.colorScheme.outline
    Canvas(
        Modifier
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        if (e.type == PointerEventType.Enter) hovered = true
                        if (e.type == PointerEventType.Exit) hovered = false
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false; end() },
                    onDragCancel = { dragging = false; end() },
                ) { _, dx -> drag(dx / density) }
            }
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset() }) },
    ) {
        if (!hovered && !dragging) return@Canvas
        val w = 2 * density
        val h = 16 * density
        val r = Rect(Offset((size.width - w) / 2, (size.height - h) / 2), androidx.compose.ui.geometry.Size(w, h))
        drawPath(AppShape.full.getOuterPath(r, density), color)
    }
}
