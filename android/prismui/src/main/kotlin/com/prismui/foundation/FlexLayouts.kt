package com.prismui

import com.prismui.foundation.BoxConstraints
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

// Compose snaps every size and gap to whole pixels; Flutter keeps layout
// fractional, so a 12 dp gap at 2.625x is 31.5 px, not 32. These lay their
// children out in floating point and round only each child's absolute offset,
// so a stack of gaps lands where Flutter's does. Their intrinsics follow
// Flutter's Row, Column and Padding, which IntrinsicWidth asks of them.

typealias IntrinsicFn = IntrinsicMeasureScope.(List<IntrinsicMeasurable>, Int) -> Int

/** A measure policy with explicit intrinsics. */
fun intrinsicPolicy(
    minWidth: IntrinsicFn,
    maxWidth: IntrinsicFn,
    minHeight: IntrinsicFn,
    maxHeight: IntrinsicFn,
    measure: MeasureScope.(List<Measurable>, Constraints) -> MeasureResult,
): MeasurePolicy = object : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints) = measure(measurables, constraints)
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = minWidth(measurables, height)
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = maxWidth(measurables, height)
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = minHeight(measurables, width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = maxHeight(measurables, width)
}

private fun gapPx(scope: IntrinsicMeasureScope, spacing: Float, n: Int) = with(scope) { (spacing * density * max(0, n - 1)).roundToInt() }

/** Flutter's Column(spacing:, crossAxisAlignment:) with fractional gaps. */
@Composable
fun FlutterColumn(
    modifier: Modifier = Modifier,
    spacing: Float = 0f,
    crossAxisAlignment: Alignment.Horizontal = Alignment.Start,
    /** CrossAxisAlignment.stretch: children take the full width. */
    stretch: Boolean = false,
    content: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    val policy = remember(spacing, crossAxisAlignment, stretch) {
        intrinsicPolicy(
            minWidth = { ms, h -> ms.maxOfOrNull { it.minIntrinsicWidth(h) } ?: 0 },
            maxWidth = { ms, h -> ms.maxOfOrNull { it.maxIntrinsicWidth(h) } ?: 0 },
            minHeight = { ms, w -> ms.sumOf { it.minIntrinsicHeight(w) } + gapPx(this, spacing, ms.size) },
            maxHeight = { ms, w -> ms.sumOf { it.maxIntrinsicHeight(w) } + gapPx(this, spacing, ms.size) },
        ) { ms, c ->
            val loose = if (stretch && c.hasBoundedWidth) c.copy(minWidth = c.maxWidth, minHeight = 0, maxHeight = Constraints.Infinity)
            else c.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
            val ps = ms.map { it.measure(loose) }
            val gap = spacing * density
            val width = max(c.minWidth, ps.maxOfOrNull { it.width } ?: 0).coerceAtMost(c.maxWidth)
            val total = ps.sumOf { it.exactHeight(it.height).toDouble() }.toFloat() + gap * max(0, ps.size - 1)
            val height = total.roundToInt().coerceIn(c.minHeight, c.maxHeight)
            exact.height = if (height == total.roundToInt()) total else height.toFloat()
            exact.width = ps.maxOfOrNull { it.exactWidth(it.width) }?.takeIf { width == it.roundToInt() } ?: width.toFloat()
            layout(width, height) {
                var y = 0f
                for (p in ps) {
                    val x = crossAxisAlignment.align(p.width, width, layoutDirection)
                    placeExact(p, x.toFloat(), y)
                    y += p.exactHeight(p.height) + gap
                }
            }
        }
    }
    Layout(content, modifier.exactSize(exact), policy)
}

/** Flutter's Row(spacing:, mainAxisSize: min) with fractional gaps. */
@Composable
fun FlutterRow(
    modifier: Modifier = Modifier,
    spacing: Float = 0f,
    crossAxisAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    val policy = remember(spacing, crossAxisAlignment) {
        intrinsicPolicy(
            minWidth = { ms, h -> ms.sumOf { it.minIntrinsicWidth(h) } + gapPx(this, spacing, ms.size) },
            maxWidth = { ms, h -> ms.sumOf { it.maxIntrinsicWidth(h) } + gapPx(this, spacing, ms.size) },
            minHeight = { ms, w -> ms.maxOfOrNull { it.minIntrinsicHeight(Constraints.Infinity) } ?: 0 },
            maxHeight = { ms, w -> ms.maxOfOrNull { it.maxIntrinsicHeight(Constraints.Infinity) } ?: 0 },
        ) { ms, c ->
            val loose = c.copy(minWidth = 0, minHeight = 0, maxWidth = Constraints.Infinity)
            val ps = ms.map { it.measure(loose) }
            val gap = spacing * density
            val height = max(c.minHeight, ps.maxOfOrNull { it.height } ?: 0).coerceAtMost(c.maxHeight)
            val total = ps.sumOf { it.exactWidth(it.width).toDouble() }.toFloat() + gap * max(0, ps.size - 1)
            val width = total.roundToInt().coerceIn(c.minWidth, c.maxWidth)
            exact.width = if (width == total.roundToInt()) total else width.toFloat()
            exact.height = ps.maxOfOrNull { it.exactHeight(it.height) }?.takeIf { height == it.roundToInt() } ?: height.toFloat()
            val eh = exact.height
            layout(width, height) {
                var x = 0f
                for (p in ps) {
                    val ph = p.exactHeight(p.height)
                    val cy = when (crossAxisAlignment) {
                        Alignment.Top -> 0f
                        Alignment.Bottom -> eh - ph
                        else -> (eh - ph) / 2
                    }
                    placeExactRelative(p, x, cy, width, p.exactWidth(p.width), rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                    x += p.exactWidth(p.width) + gap
                }
            }
        }
    }
    Layout(content, modifier.exactSize(exact), policy)
}

/** Flutter's Wrap (start-aligned runs) with fractional spacing. */
@Composable
fun Wrap(
    modifier: Modifier = Modifier,
    spacing: Float = 0f,
    runSpacing: Float = 0f,
    content: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    val policy = remember(spacing, runSpacing) {
        intrinsicPolicy(
            minWidth = { ms, h -> ms.maxOfOrNull { it.minIntrinsicWidth(h) } ?: 0 },
            maxWidth = { ms, h -> ms.sumOf { it.maxIntrinsicWidth(h) } + gapPx(this, spacing, ms.size) },
            minHeight = { ms, w -> ms.maxOfOrNull { it.minIntrinsicHeight(w) } ?: 0 },
            maxHeight = { ms, w -> ms.sumOf { it.maxIntrinsicHeight(w) } + gapPx(this, runSpacing, ms.size) },
        ) { ms, c ->
            val ps = ms.map { it.measure(c.copy(minWidth = 0, minHeight = 0)) }
            val gap = spacing * density
            val runGap = runSpacing * density
            val maxW = if (c.hasBoundedWidth) c.maxWidth.toFloat() else Float.POSITIVE_INFINITY
            class Run(val items: MutableList<Pair<Placeable, Float>> = mutableListOf(), var height: Float = 0f, var width: Float = 0f)
            val runs = mutableListOf(Run())
            for (p in ps) {
                val pw = p.exactWidth(p.width)
                val ph = p.exactHeight(p.height)
                var run = runs.last()
                val next = if (run.items.isEmpty()) pw else run.width + gap + pw
                if (run.items.isNotEmpty() && next > maxW + 0.01f) { run = Run(); runs += run }
                val x = if (run.items.isEmpty()) 0f else run.width + gap
                run.items += p to x
                run.width = x + pw
                run.height = max(run.height, ph)
            }
            val width = (runs.maxOf { it.width }).roundToInt().coerceIn(c.minWidth, c.maxWidth)
            val totalH = runs.sumOf { it.height.toDouble() }.toFloat() + runGap * (runs.size - 1)
            val height = totalH.roundToInt().coerceIn(c.minHeight, c.maxHeight)
            exact.height = totalH
            exact.width = runs.maxOf { it.width }
            layout(width, height) {
                var y = 0f
                for (r in runs) {
                    for ((p, x) in r.items) placeExactRelative(p, x, y, width, p.exactWidth(p.width), rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl)
                    y += r.height + runGap
                }
            }
        }
    }
    Layout(content, modifier.exactSize(exact), policy)
}

/**
 * Takes the least size the constraints allow, as a childless Flutter box
 * (CustomPaint, SizedBox.shrink) does; Compose's Canvas takes zero unless fixed.
 */
fun Modifier.smallest(): Modifier = this.then(
    Modifier.layout { m, c ->
        val p = m.measure(Constraints.fixed(c.minWidth, c.minHeight))
        layout(c.minWidth, c.minHeight) { p.place(0, 0) }
    },
)

/** Flutter's Padding with fractional insets: the child's exact size plus [insets]. */
@Composable
fun Padded(insets: EdgeInsets, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    val policy = remember(insets) {
        fun IntrinsicMeasureScope.h() = ((insets.left + insets.right) * density).roundToInt()
        fun IntrinsicMeasureScope.v() = ((insets.top + insets.bottom) * density).roundToInt()
        fun shrink(v: Int, by: Int) = if (v == Constraints.Infinity) v else max(0, v - by)
        intrinsicPolicy(
            minWidth = { ms, height -> (ms.firstOrNull()?.minIntrinsicWidth(shrink(height, v())) ?: 0) + h() },
            maxWidth = { ms, height -> (ms.firstOrNull()?.maxIntrinsicWidth(shrink(height, v())) ?: 0) + h() },
            minHeight = { ms, width -> (ms.firstOrNull()?.minIntrinsicHeight(shrink(width, h())) ?: 0) + v() },
            maxHeight = { ms, width -> (ms.firstOrNull()?.maxIntrinsicHeight(shrink(width, h())) ?: 0) + v() },
        ) { ms, c ->
            val ec = ExactConstraints.take(c)
            val l = insets.left * density; val t = insets.top * density
            val r = insets.right * density; val b = insets.bottom * density
            val p = ms.firstOrNull()?.measureExact(ec.deflate(l, t, r, b))
            val w = ((p?.exactWidth(p.width) ?: 0f) + l + r).coerceIn(ec.minWidth, ec.maxWidth)
            val hh = ((p?.exactHeight(p.height) ?: 0f) + t + b).coerceIn(ec.minHeight, ec.maxHeight)
            val width = w.roundToInt().coerceIn(c.minWidth, c.maxWidth)
            val height = hh.roundToInt().coerceIn(c.minHeight, c.maxHeight)
            exact.width = w
            exact.height = hh
            layout(width, height) { p?.let { placeExact(it, l, t) } }
        }
    }
    Layout(content, modifier.exactSize(exact), policy)
}

/**
 * A Box that passes its constraints through (minimums included, as Flutter's
 * single-child proxies do) and reports its child's exact size as its own.
 * Children stack; the largest decides the size.
 */
@Composable
fun ExactBox(modifier: Modifier = Modifier, propagateMinConstraints: Boolean = true, tag: Any? = null, content: @Composable () -> Unit) {
    val exact = remember(tag) { ExactSize(tag) }
    val policy = remember(propagateMinConstraints) {
        intrinsicPolicy(
            minWidth = { ms, h -> ms.maxOfOrNull { it.minIntrinsicWidth(h) } ?: 0 },
            maxWidth = { ms, h -> ms.maxOfOrNull { it.maxIntrinsicWidth(h) } ?: 0 },
            minHeight = { ms, w -> ms.maxOfOrNull { it.minIntrinsicHeight(w) } ?: 0 },
            maxHeight = { ms, w -> ms.maxOfOrNull { it.maxIntrinsicHeight(w) } ?: 0 },
        ) { ms, c ->
            val ec = ExactConstraints.take(c)
            val ecc = if (propagateMinConstraints) ec else ec.loosen()
            val ps = ms.map { it.measureExact(ecc) }
            val w = max(c.minWidth, ps.maxOfOrNull { it.width } ?: 0)
            val h = max(c.minHeight, ps.maxOfOrNull { it.height } ?: 0)
            val ew = max(ec.minWidth, ps.maxOfOrNull { it.exactWidth(it.width) } ?: 0f)
            val eh = max(ec.minHeight, ps.maxOfOrNull { it.exactHeight(it.height) } ?: 0f)
            exact.width = if (w == ew.roundToInt() || w == kotlin.math.ceil(ew).toInt()) ew else w.toFloat()
            exact.height = if (h == eh.roundToInt() || h == kotlin.math.ceil(eh).toInt()) eh else h.toFloat()
            layout(w, h) { ps.forEach { it.place(0, 0) } }
        }
    }
    Layout(content, modifier.exactSize(exact), policy)
}

/**
 * Places [p] at a fractional offset as Flutter paints it: at the whole-pixel
 * part, with the remainder as a layer translation, so its edges anti-alias
 * where Flutter's do instead of snapping to the pixel grid.
 */
fun Placeable.PlacementScope.placeExact(p: Placeable, x: Float, y: Float, zIndex: Float = 0f) {
    val ix = floor(x + 1e-3f)
    val iy = floor(y + 1e-3f)
    val fx = x - ix
    val fy = y - iy
    if (fx < 1e-3f && fy < 1e-3f) p.place(ix.toInt(), iy.toInt(), zIndex)
    else p.placeWithLayer(ix.toInt(), iy.toInt(), zIndex) { translationX = fx; translationY = fy }
}

/** [placeExact] in reading direction within a parent [parentWidth] px wide. */
fun Placeable.PlacementScope.placeExactRelative(p: Placeable, x: Float, y: Float, parentWidth: Int, pw: Float = p.width.toFloat(), rtl: Boolean = false) {
    if (rtl) placeExact(p, parentWidth - x - pw, y)
    else placeExact(p, x, y)
}

/**
 * Flutter's Align with width and height factors of 1 (Center inside a
 * button): as big as the child and no smaller than the minimums, the child
 * placed at [alignment]'s fractional spot inside.
 */
@Composable
fun ExactAlign(
    modifier: Modifier = Modifier,
    alignment: androidx.compose.ui.Alignment = androidx.compose.ui.Alignment.Center,
    content: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    val policy = remember(alignment) {
        intrinsicPolicy(
            minWidth = { ms, h -> ms.maxOfOrNull { it.minIntrinsicWidth(h) } ?: 0 },
            maxWidth = { ms, h -> ms.maxOfOrNull { it.maxIntrinsicWidth(h) } ?: 0 },
            minHeight = { ms, w -> ms.maxOfOrNull { it.minIntrinsicHeight(w) } ?: 0 },
            maxHeight = { ms, w -> ms.maxOfOrNull { it.maxIntrinsicHeight(w) } ?: 0 },
        ) { ms, c ->
            val ec = ExactConstraints.take(c)
            val p = ms.firstOrNull()?.measureExact(ec.loosen())
            val ew = max(ec.minWidth, p?.exactWidth(p.width) ?: 0f).coerceAtMost(ec.maxWidth)
            val eh = max(ec.minHeight, p?.exactHeight(p.height) ?: 0f).coerceAtMost(ec.maxHeight)
            exact.width = ew
            exact.height = eh
            val w = ew.roundToInt().coerceIn(c.minWidth, c.maxWidth)
            val h = eh.roundToInt().coerceIn(c.minHeight, c.maxHeight)
            layout(w, h) {
                if (p != null) {
                    val o = alignment.align(androidx.compose.ui.unit.IntSize.Zero, androidx.compose.ui.unit.IntSize(1000, 1000), layoutDirection)
                    val fx = o.x / 1000f
                    val fy = o.y / 1000f
                    placeExact(p, (ew - p.exactWidth(p.width)) * fx, (eh - p.exactHeight(p.height)) * fy)
                }
            }
        }
    }
    Layout(content, modifier.exactSize(exact), policy)
}

/** Flutter's ConstrainedBox, in dp: [constraints] enforced on the incoming ones. */
@Composable
fun ConstrainedBoxExact(constraints: BoxConstraints, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, modifier.exactSize(exact)) { ms, c ->
        val ec = ExactConstraints.take(c)
        val d = density
        fun e(v: Float) = if (v.isInfinite()) v else v * d
        val minW = e(constraints.minWidth).coerceIn(ec.minWidth, ec.maxWidth)
        val maxW = e(constraints.maxWidth).coerceIn(ec.minWidth, ec.maxWidth)
        val minH = e(constraints.minHeight).coerceIn(ec.minHeight, ec.maxHeight)
        val maxH = e(constraints.maxHeight).coerceIn(ec.minHeight, ec.maxHeight)
        val p = ms.firstOrNull()?.measureExact(ExactConstraints(minW, maxW, minH, maxH))
        val w = (p?.exactWidth(p.width) ?: minW).coerceIn(minW, maxW)
        val h = (p?.exactHeight(p.height) ?: minH).coerceIn(minH, maxH)
        exact.width = w
        exact.height = h
        layout(w.roundToInt().coerceIn(c.minWidth, c.maxWidth), h.roundToInt().coerceIn(c.minHeight, c.maxHeight)) { p?.place(0, 0) }
    }
}
