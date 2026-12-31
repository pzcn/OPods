package com.prismui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.zIndex
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val GAP_DURATION = 250L
private const val DROP_DURATION = 250L

/** The lift a dragged row shows: it swells to 1.02 and leaves its page's text style for the overlay. */
@Composable
fun CommonProxyDecorator(animation: Double, content: @Composable () -> Unit) {
    val v = Curves.easeInOut.transform(animation).toFloat()
    CompositionLocalProvider(LocalProxyDecorator provides ProxyDecorator(true, v)) {
        ExactBox(Modifier.graphicsLayer { val s = 1 + 0.02f * v; scaleX = s; scaleY = s }) {
            Surface(color = null) { content() }
        }
    }
}

private class DragState {
    var from by mutableStateOf(-1)
    var to by mutableStateOf(-1)
    var offset by mutableFloatStateOf(0f)
    var dropping by mutableStateOf(false)
}

/**
 * Flutter's ReorderableList for a few rows in a column: a [SortableItem]'s row
 * lifts on a long press while its list sorts, the others part to make room
 * for it, and it lands in its new place before [onReorder] runs.
 */
@Composable
fun ReorderableColumn(
    itemCount: Int,
    onReorder: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    key: (Int) -> Any = { it },
    proxyDecorator: @Composable (animation: Double, content: @Composable () -> Unit) -> Unit = { a, c -> CommonProxyDecorator(a, c) },
    itemContent: @Composable (index: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val state = remember { DragState() }
    val reorder by rememberUpdatedState(onReorder)
    val sortingNow by rememberUpdatedState(LocalSortMode.current)
    val lift = remember { AnimationController(scope, 0.0, GAP_DURATION) }
    val gaps = remember { mutableStateMapOf<Int, AnimationController>() }
    val heights = remember { mutableStateMapOf<Int, Float>() }
    val tops = remember { mutableStateMapOf<Int, Float>() }
    DisposableEffect(Unit) { onDispose { lift.dispose(); gaps.values.forEach { it.dispose() } } }

    fun gapOf(i: Int) = gaps.getOrPut(i) { AnimationController(scope, 0.0, GAP_DURATION, lowerBound = -1.0, upperBound = 1.0) }

    /** Rows between the drag's start and its target shift by the dragged row's height. */
    fun retarget(to: Int) {
        state.to = to
        val from = state.from
        for (i in 0 until itemCount) {
            if (i == from) continue
            val target = when {
                to > from && i in (from + 1)..to -> -1.0
                to < from && i in to until from -> 1.0
                else -> 0.0
            }
            val g = gapOf(i)
            if (g.value != target) g.animateTo(target, GAP_DURATION, Curves.easeInOut)
        }
    }

    fun targetFor(offset: Float): Int {
        val from = state.from
        val center = (tops[from] ?: 0f) + (heights[from] ?: 0f) / 2 + offset
        var to = from
        for (i in 0 until itemCount) {
            val top = tops[i] ?: continue
            val h = heights[i] ?: continue
            if (i < from && center < top + h / 2) { to = i; break }
        }
        if (to == from) for (i in itemCount - 1 downTo from + 1) {
            val top = tops[i] ?: continue
            val h = heights[i] ?: continue
            if (center > top + h / 2) { to = i; break }
        }
        return to
    }

    val controller = remember { ReorderController({ itemCount }) { f, t -> reorder(f, t) } }
    CompositionLocalProvider(LocalReorderController provides controller) {
        Layout(
            modifier = modifier,
            content = {
                for (i in 0 until itemCount) key(key(i)) {
                    val dragged = state.from == i
                    val rowModifier = Modifier
                        .zIndex(if (dragged) 1f else 0f)
                        .pointerInput(i, itemCount) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (sortingNow != true) return@awaitEachGesture
                                val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                                view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                state.from = i
                                state.to = i
                                state.offset = 0f
                                state.dropping = false
                                lift.forward(from = 0.0)
                                drag(long.id) { change ->
                                    state.offset += change.positionChange().y
                                    change.consume()
                                    val t = targetFor(state.offset)
                                    if (t != state.to) retarget(t)
                                }
                                // Lands the row in its slot, then hands the move over.
                                state.dropping = true
                                val from = state.from
                                val to = state.to
                                val slotTop = (tops[to] ?: 0f) + (if (to > from) (heights[to] ?: 0f) - (heights[from] ?: 0f) else 0f)
                                val start = state.offset
                                val end = slotTop - (tops[from] ?: 0f)
                                scope.launch {
                                    val drop = AnimationController(this, 0.0, DROP_DURATION)
                                    lift.reverse()
                                    drop.addListener { state.offset = start + (end - start) * Curves.easeInOut.transform(drop.value).toFloat() }
                                    drop.forward().await()
                                    drop.dispose()
                                    gaps.values.forEach { it.value = 0.0 }
                                    state.from = -1
                                    state.to = -1
                                    state.offset = 0f
                                    state.dropping = false
                                    if (from != to) reorder(from, to)
                                }
                            }
                        }
                    ExactBox(rowModifier) {
                        SortableItem(i) {
                            // The proxy rides in the overlay, outside the page's sort mode, as Flutter's does.
                            if (dragged) CompositionLocalProvider(LocalSortMode provides null) { proxyDecorator(lift.value) { itemContent(i) } }
                            else itemContent(i)
                        }
                    }
                }
            },
        ) { ms, c ->
            val ec = ExactConstraints.take(c)
            val ps = ms.map { it.measureExact(ExactConstraints(ec.minWidth, ec.maxWidth, 0f, Float.POSITIVE_INFINITY)) }
            var y = 0f
            ps.forEachIndexed { i, p ->
                tops[i] = y
                heights[i] = p.exactHeight(p.height)
                y += p.exactHeight(p.height)
            }
            val draggedH = if (state.from >= 0) heights[state.from] ?: 0f else 0f
            layout(c.maxWidth, y.roundToInt().coerceIn(c.minHeight, c.maxHeight)) {
                ps.forEachIndexed { i, p ->
                    val shift = if (i == state.from) state.offset else ((gaps[i]?.value ?: 0.0) * draggedH).toFloat()
                    placeExact(p, 0f, (tops[i] ?: 0f) + shift, zIndex = if (i == state.from) 1f else 0f)
                }
            }
        }
    }
}
