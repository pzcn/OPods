package com.prismui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Flutter's SliverPrismList estimate for a row not yet laid out. */
const val defaultEstimatedItemExtent = 64f

/**
 * Where each row of a [PrismListView] starts as Flutter lays a sliver list
 * out: at the exact sum of the rows before it. Rows take whole pixels between
 * the rounded starts, so the list never drifts from Flutter's.
 */
@Stable
class PrismListRegistry internal constructor(private val estimate: Float) {
    /** Exact heights (px) by index, as last measured. */
    private val heights = HashMap<Int, Float>()
    internal var base = 0f
    internal var gap = 0f

    internal fun startOf(index: Int): Float {
        var y = base
        for (i in 0 until index) y += (heights[i] ?: estimate) + gap
        return y
    }

    internal fun record(index: Int, height: Float) { heights[index] = height }
}

@Composable
fun rememberPrismListRegistry(estimatedItemExtent: Float = defaultEstimatedItemExtent): PrismListRegistry {
    val d = LocalDensity.current.density
    return remember(d) { PrismListRegistry(estimatedItemExtent * d) }
}

/** One row of a prism list, sized to its share of whole pixels and drawn at its exact start. */
@Composable
fun PrismListItem(index: Int, registry: PrismListRegistry, gapAfter: Boolean, content: @Composable () -> Unit) {
    Layout(content) { ms, c ->
        val p = ms.first().measureExact(ExactConstraints(c.minWidth.toFloat(), c.maxWidth.toFloat(), 0f, Float.POSITIVE_INFINITY))
        val h = p.exactHeight(p.height)
        registry.record(index, h)
        val start = registry.startOf(index)
        val end = start + h + (if (gapAfter) registry.gap else 0f)
        val top = start.roundToInt()
        val height = end.roundToInt() - top
        layout(c.maxWidth, height.coerceAtLeast(0)) { placeExact(p, 0f, start - top) }
    }
}

/** The rows of a prism list inside a [LazyColumn], [gap] (dp) apart. */
fun LazyListScope.prismItems(
    count: Int,
    registry: PrismListRegistry,
    key: ((Int) -> Any)? = null,
    itemContent: @Composable (index: Int) -> Unit,
) {
    items(count, key = key) { i -> PrismListItem(i, registry, gapAfter = i < count - 1) { itemContent(i) } }
}

/**
 * The app's lazily built list: rows at Flutter's exact offsets, [gap] dp
 * apart, inside [padding].
 */
@Composable
fun PrismListView(
    itemCount: Int,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    padding: EdgeInsets = EdgeInsets.Zero,
    gap: Float = 0f,
    estimatedItemExtent: Float = defaultEstimatedItemExtent,
    key: ((Int) -> Any)? = null,
    itemContent: @Composable (index: Int) -> Unit,
) {
    val registry = rememberPrismListRegistry(estimatedItemExtent)
    val d = LocalDensity.current.density
    val top = padding.top * d
    // The list's own padding is whole pixels; the fraction goes into the rows' starts.
    registry.base = top - top.roundToInt()
    registry.gap = gap * d
    val fling = rememberPrismFlingBehavior()
    AmbientScrollbar(state) { LazyColumn(
        modifier = modifier.prismTracked(fling),
        state = state,
        flingBehavior = fling,
        // Flutter's list takes no drag while its rows fit.
        userScrollEnabled = state.canScrollForward || state.canScrollBackward,
        contentPadding = PaddingValues(top = (top.roundToInt() / d).dp, bottom = padding.bottom.dp),
    ) {
        // The side insets stay fractional inside each row.
        prismItems(itemCount, registry, key) { i -> Padded(EdgeInsets(padding.left, 0f, padding.right, 0f)) { itemContent(i) } }
    } }
}

/**
 * A lazy list of slivers at Flutter's exact offsets: [content] adds them
 * with the [PrismListRegistry] they lay out through, inside [padding] (the
 * side insets go into the rows).
 */
@Composable
fun PrismLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    padding: EdgeInsets = EdgeInsets.Zero,
    estimatedItemExtent: Float = defaultEstimatedItemExtent,
    content: LazyListScope.(PrismListRegistry) -> Unit,
) {
    val registry = rememberPrismListRegistry(estimatedItemExtent)
    val d = LocalDensity.current.density
    val top = padding.top * d
    registry.base = top - top.roundToInt()
    registry.gap = 0f
    val fling = rememberPrismFlingBehavior()
    AmbientScrollbar(state) { LazyColumn(
        modifier = modifier.prismTracked(fling),
        state = state,
        flingBehavior = fling,
        userScrollEnabled = state.canScrollForward || state.canScrollBackward,
        contentPadding = PaddingValues(start = padding.left.dp, top = (top.roundToInt() / d).dp, end = padding.right.dp, bottom = padding.bottom.dp),
    ) { content(registry) } }
}

@Suppress("unused") private val unusedConstraints = Constraints()
