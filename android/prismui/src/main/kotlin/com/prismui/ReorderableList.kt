package com.prismui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val LIST_GAP_DURATION = 250L
private const val LIST_DROP_DURATION = 250L

/** Flutter's EdgeDraggingAutoScroller: the list scrolls while the dragged row is within this of an end, px a frame at full depth. */
private const val AUTO_SCROLL_EDGE = 64f
private const val AUTO_SCROLL_SPEED = 20f

private class ListDrag {
    var from by mutableStateOf(-1)
    var to by mutableStateOf(-1)

    /** Where the finger has moved the row, in the list's content (px), scrolling included. */
    var offset by mutableFloatStateOf(0f)
    var pointerY = 0f
    var height = 0f
    var startTop = 0f
}

/**
 * SliverPrismReorderableList in a list of its own: rows lazily built at
 * Flutter's exact offsets, which a [SortableItem]'s row lifts out of on a
 * long press while its list sorts. The row rides above the list in its
 * [proxyDecorator], the others part for it, the list scrolls while it nears
 * an end, and it lands in its new place before [onReorderItem] runs.
 */
@Composable
fun PrismReorderableListView(
    itemCount: Int,
    onReorderItem: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    padding: EdgeInsets = EdgeInsets.Zero,
    header: (@Composable () -> Unit)? = null,
    footer: String? = null,
    estimatedItemExtent: Float = defaultEstimatedItemExtent,
    key: ((Int) -> Any)? = null,
    proxyDecorator: @Composable (animation: Double, content: @Composable () -> Unit) -> Unit = { a, c -> CommonProxyDecorator(a, c) },
    itemBuilder: @Composable (index: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val drag = remember { ListDrag() }
    val reorder by rememberUpdatedState(onReorderItem)
    val sortingNow by rememberUpdatedState(LocalSortMode.current)
    val lift = remember { AnimationController(scope, 0.0, LIST_GAP_DURATION) }
    val gaps = remember { mutableStateMapOf<Int, AnimationController>() }
    DisposableEffect(Unit) { onDispose { lift.dispose(); gaps.values.forEach { it.dispose() } } }
    val registry = rememberPrismListRegistry(estimatedItemExtent)
    val d = LocalDensity.current.density
    val top = padding.top * d
    registry.base = top - top.roundToInt()
    registry.gap = 0f
    val fling = rememberPrismFlingBehavior()
    val headerCount = if (header != null) 1 else 0

    fun gapOf(i: Int) = gaps.getOrPut(i) { AnimationController(scope, 0.0, LIST_GAP_DURATION, lowerBound = -1.0, upperBound = 1.0) }

    /** Rows between the drag's start and its target shift by the dragged row's height. */
    fun retarget(to: Int) {
        drag.to = to
        val from = drag.from
        val ends = setOf(from, to) + gaps.keys
        for (i in (minOf(ends.min(), from, to))..(maxOf(ends.max(), from, to))) {
            if (i == from) continue
            val target = when {
                to > from && i in (from + 1)..to -> -1.0
                to < from && i in to until from -> 1.0
                else -> 0.0
            }
            val g = gapOf(i)
            if (g.value != target) g.animateTo(target, LIST_GAP_DURATION, Curves.easeInOut)
        }
    }

    /** The row whose middle the dragged row's middle has passed, as Flutter's list picks its target. */
    fun targetFor(): Int {
        val infos = state.layoutInfo.visibleItemsInfo.filter { it.index >= headerCount && it.index < headerCount + itemCount }
        val center = drag.startTop + drag.offset + drag.height / 2
        var to = drag.from
        for (info in infos) {
            val i = info.index - headerCount
            val mid = info.offset + info.size / 2f
            if (i < drag.from && center < mid) { to = minOf(to, i) }
            if (i > drag.from && center > mid) { to = maxOf(to, i) }
        }
        return to
    }

    var autoScroll: Job? by remember { mutableStateOf(null) }

    fun startAutoScroll() {
        if (autoScroll?.isActive == true) return
        autoScroll = scope.launch {
            while (drag.from >= 0) {
                withFrameNanos { }
                val viewport = state.layoutInfo.viewportEndOffset - state.layoutInfo.viewportStartOffset
                val rowTop = drag.startTop + drag.offset - state.layoutInfo.viewportStartOffset
                val depth = when {
                    rowTop < AUTO_SCROLL_EDGE * d -> -(1 - rowTop / (AUTO_SCROLL_EDGE * d)).coerceIn(0f, 1f)
                    rowTop + drag.height > viewport - AUTO_SCROLL_EDGE * d -> ((rowTop + drag.height - (viewport - AUTO_SCROLL_EDGE * d)) / (AUTO_SCROLL_EDGE * d)).coerceIn(0f, 1f)
                    else -> 0f
                }
                if (depth == 0f) continue
                val moved = state.scrollBy(depth * AUTO_SCROLL_SPEED * d)
                // The row holds under the finger while the content moves past it.
                drag.startTop -= moved
                drag.offset += moved
                val t = targetFor()
                if (t != drag.to) retarget(t)
            }
        }
    }

    val controller = remember { ReorderController({ itemCount }) { f, t -> reorder(f, t) } }
    CompositionLocalProvider(LocalReorderController provides controller) {
        Box(
            modifier.pointerInput(itemCount, headerCount) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (sortingNow != true) return@awaitEachGesture
                    val long = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    // Item offsets count from the end of the list's top padding.
                    val y = long.position.y + state.layoutInfo.viewportStartOffset
                    val info = state.layoutInfo.visibleItemsInfo.firstOrNull {
                        y >= it.offset && y < it.offset + it.size
                    } ?: return@awaitEachGesture
                    val i = info.index - headerCount
                    if (i !in 0 until itemCount) return@awaitEachGesture
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    drag.from = i
                    drag.to = i
                    drag.offset = 0f
                    drag.height = info.size.toFloat()
                    drag.startTop = info.offset.toFloat()
                    lift.forward(from = 0.0)
                    startAutoScroll()
                    while (true) {
                        // The list takes no scroll from the finger while it holds a row.
                        val e = awaitPointerEvent(PointerEventPass.Initial)
                        val c = e.changes.firstOrNull { it.id == long.id } ?: break
                        if (!c.pressed) { c.consume(); break }
                        drag.offset += c.positionChangeIgnoreConsumed().y
                        c.consume()
                        val t = targetFor()
                        if (t != drag.to) retarget(t)
                    }
                    autoScroll?.cancel()
                    // Lands the row in its slot, then hands the move over.
                    val from = drag.from
                    val to = drag.to
                    val infos = state.layoutInfo.visibleItemsInfo
                    val slot = infos.firstOrNull { it.index - headerCount == to }
                    val fromInfo = infos.firstOrNull { it.index - headerCount == from }
                    val slotTop = when {
                        slot == null -> drag.startTop + drag.offset
                        to > from -> slot.offset + slot.size - drag.height
                        else -> slot.offset.toFloat()
                    }
                    val start = drag.offset
                    val end = slotTop - drag.startTop
                    scope.launch {
                        val drop = AnimationController(this, 0.0, LIST_DROP_DURATION)
                        lift.reverse()
                        drop.addListener { drag.offset = start + (end - start) * Curves.easeInOut.transform(drop.value).toFloat() }
                        drop.forward().await()
                        drop.dispose()
                        gaps.values.forEach { it.value = 0.0 }
                        drag.from = -1
                        drag.to = -1
                        drag.offset = 0f
                        if (from != to) reorder(from, to)
                    }
                    @Suppress("UNUSED_VARIABLE") val unused = fromInfo
                }
            },
        ) {
            androidx.compose.foundation.lazy.LazyColumn(
                modifier = Modifier.prismTracked(fling),
                state = state,
                flingBehavior = fling,
                userScrollEnabled = state.canScrollForward || state.canScrollBackward,
                contentPadding = PaddingValues(top = (top.roundToInt() / d).dp, bottom = padding.bottom.dp),
            ) {
                if (header != null) item { Padded(EdgeInsets(padding.left, 0f, padding.right, 0f)) { header() } }
                items(itemCount, key = key) { i ->
                    val dragged = drag.from == i
                    // Read at placement, where the gaps' animation is observed.
                    val rowModifier = Modifier
                        .layout { m, c ->
                            val p = m.measure(c)
                            layout(p.width, p.height) {
                                val shift = if (drag.from == i) 0f else ((gaps[i]?.value ?: 0.0) * drag.height).toFloat()
                                p.placeWithLayer(0, shift.roundToInt()) {
                                    // The lifted row rides above; its slot holds still and empty.
                                    alpha = if (drag.from == i) 0f else 1f
                                    translationY = shift - shift.roundToInt()
                                }
                            }
                        }
                    PrismListItem(i, registry, gapAfter = false) {
                        ExactBox(rowModifier) {
                            Padded(EdgeInsets(padding.left, 0f, padding.right, 0f)) {
                                itemBuilder(i)
                            }
                        }
                    }
                }
                if (footer != null) item { Padded(EdgeInsets(padding.left, 0f, padding.right, 0f)) { ListFooter(footer, last = true) } }
            }
            // The proxy: the dragged row, lifted over the list where the finger holds it.
            val from = drag.from
            if (from >= 0) {
                Layout(
                    content = {
                        Padded(EdgeInsets(padding.left, 0f, padding.right, 0f)) {
                            // The proxy rides in the overlay, outside the page's sort mode, as Flutter's does.
                            CompositionLocalProvider(LocalSortMode provides null) { proxyDecorator(lift.value) { itemBuilder(from) } }
                        }
                    },
                    modifier = Modifier.matchParentSize(),
                ) { ms, c ->
                    val p = ms.first().measure(Constraints(c.maxWidth, c.maxWidth, 0, Constraints.Infinity))
                    layout(c.maxWidth, c.maxHeight) {
                        p.placeWithLayer(0, 0) { translationY = drag.startTop + drag.offset - state.layoutInfo.viewportStartOffset }
                    }
                }
            }
        }
    }
}
