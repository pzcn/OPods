package com.prismui

import android.view.HapticFeedbackConstants
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringValue
import com.prismui.foundation.BoxShadow
import com.prismui.hct.Hct
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

private const val BAR_HEIGHT = 62f
private const val BAR_PADDING = 4.0
private const val EDGE_MARGIN = 21f
private const val SHADOW_ROOM = 8f
private const val MAX_ITEM_EXTENT = 86f
private const val MIN_CELL = 54.0
private const val TITLE_ROOM = 12.0
private const val CROWDED_OVERLAP = 20.0
private const val MIN_FOUR_LENS = 94.0
private const val FULL_WIDTH_COUNT = 5
private const val WIDEST_PHONE = 440f
private const val ICON_SIZE = 28.0
private const val LABEL_GAP = 1f
private const val LABEL_INSET = 2.0
private const val LABEL_SIZE = 10f
private const val LABEL_LEADING = 12f
private const val CONTENT_LIFT = 1f
private const val MIN_LABEL_SIZE = 9f
private const val LENS_GROWTH = 8.0
private const val LENS_MAGNIFY = 0.16
private const val DOCK_LIFT_SNAP = 0.975
private const val LIFT_RELEASE = 0.04
private const val HOVER_MAGNET = 0.2
private const val HOVER_PARALLAX = 0.5
private const val HOVER_ALPHA = 0.08f
private const val DOCK_HOVER_SWELL = 0.4
private const val JELLY_SPEED = 3.0
private const val JELLY_STRETCH = 0.2
private const val JELLY_BRAKE = 25.0
private const val JELLY_SQUASH = 0.15
private const val JELLY_ASPECT = 1.4
private const val JELLY_REST = 3e-3
private const val OVERDRAG = 0.35
private const val DOCK_PULL_LIMIT = 7.0 / 32
private const val DOCK_PULL_STRETCH = 0.5
private const val FLING_PROJECTION = 0.1
private const val DOCK_MAX_PRESS_GROWTH = 16.0
private const val TOUCH_SLOP = 18f

private val dockTrackSpring = SpringDescription.withDurationAndBounce(120)
private val dockPressSpring = SpringDescription.withDampingRatio(mass = 1.0, stiffness = 311.0, ratio = 0.593)
private val followSpring = SpringDescription.withDampingRatio(mass = 1.0, stiffness = 1024.0, ratio = 0.9)
private val liftSpring = SpringDescription.withDurationAndBounce(250)
private val travelSpring = SpringDescription.withDurationAndBounce(400, bounce = 0.15)
private val jellySpring = SpringDescription.withDampingRatio(mass = 1.0, stiffness = 100.0, ratio = 0.4)
private val dockSettleSpring = SpringDescription.withDurationAndBounce(500, bounce = 0.32)
private val hoverSpring = SpringDescription.withDurationAndBounce(260, bounce = 0.18)
private val fadeSpring = SpringDescription.withDurationAndBounce(200)
private val glowInSpring = SpringDescription.withDurationAndBounce(100)
private val glowOutSpring = SpringDescription.withDurationAndBounce(500)
private const val GLOW_REACH = 28f
private const val GLOW_GROWTH = 3f
private const val GLOW_PEAK = 0.06f
private const val GLOW_WASH = 0.7f

private fun dockRubberBand(overshoot: Double, limit: Double): Double {
    val pull = 1 - 1 / (abs(overshoot) * 0.55 / limit + 1)
    return limit * pull * overshoot.sign
}

private fun saturate(v: Double) = 1 - 2 / (exp(2 * v) + 1)

/** Where the destinations rest along the bar: cells tiling it between insets, a lens centered on each. */
@Immutable
private class DockLayout(val inset: Double, val cells: List<Double>, val lenses: List<Double>) {
    val centers: List<Double> = run {
        var start = inset
        cells.map { c -> (start + c / 2).also { start += c } }
    }
    private val last get() = cells.size - 1

    fun cellStart(i: Int) = centers[i] - cells[i] / 2

    fun pitchAt(position: Double): Double {
        if (last < 1) return if (cells.isEmpty()) 1.0 else cells.first()
        val i = floor(position).toInt().coerceIn(0, last - 1)
        return centers[i + 1] - centers[i]
    }

    fun centerAt(position: Double): Double {
        if (cells.isEmpty()) return 0.0
        if (last < 1) return centers.first() + position * pitchAt(0.0)
        val i = floor(position).toInt().coerceIn(0, last - 1)
        return centers[i] + (position - i) * pitchAt(position)
    }

    fun lensAt(position: Double): Double {
        if (cells.isEmpty()) return 0.0
        val clamped = position.coerceIn(0.0, last.toDouble())
        val i = floor(clamped).toInt()
        if (i >= last) return lenses[last]
        return lenses[i] + (lenses[i + 1] - lenses[i]) * (clamped - i)
    }

    fun indexAt(dx: Double): Int {
        var end = inset
        for (i in 0 until last) {
            end += cells[i]
            if (dx < end) return i
        }
        return max(last, 0)
    }

    fun positionOf(dx: Double): Double {
        if (cells.isEmpty()) return 0.0
        var i = 0
        while (i < last - 1 && dx > centers[i + 1]) i++
        return i + (dx - centers[i]) / pitchAt(i.toDouble())
    }

    fun lensRect(position: Double, stretch: Double, height: Double, lift: Double): Rect {
        val growth = LENS_GROWTH * 2 * lift
        val w = (lensAt(position) + growth) * (1 + stretch)
        val h = (height + growth) * (1 - stretch * JELLY_ASPECT)
        return Rect((centerAt(position) - w / 2).toFloat(), ((height - h) / 2).toFloat(), (centerAt(position) + w / 2).toFloat(), ((height + h) / 2).toFloat())
    }

    override fun equals(other: Any?) = other is DockLayout && other.inset == inset && other.cells == cells && other.lenses == lenses
    override fun hashCode() = (inset.hashCode() * 31 + cells.hashCode()) * 31 + lenses.hashCode()

    companion object {
        fun even(span: Double, count: Int, lens: Double): DockLayout {
            if (count <= 1) return DockLayout(
                BAR_PADDING,
                if (count == 1) listOf(max(span - BAR_PADDING * 2, 0.0)) else emptyList(),
                if (count == 1) listOf(span) else emptyList(),
            )
            val overlap = (lens * count - span) / (count - 1)
            return DockLayout(overlap / 2, List(count) { max(lens - overlap, 0.0) }, List(count) { lens })
        }

        fun titled(span: Double, rooms: List<Double>, overlap: Double): DockLayout {
            val room = max(span - overlap, 0.0)
            val total = rooms.sum()
            val cells = if (total <= room) rooms.map { it * room / total } else squeeze(rooms, room)
            return DockLayout(overlap / 2, cells, cells.map { it + overlap })
        }

        /** Takes the same amount off every room to fit, never so much a cell can't hold its glyph. */
        private fun squeeze(rooms: List<Double>, room: Double): List<Double> {
            val floor = min(room / rooms.size, ICON_SIZE + LABEL_INSET * 2)
            val wide = rooms.sortedDescending()
            var cut = 0.0
            var taken = 0.0
            for (count in 1..wide.size) {
                taken += wide[count - 1]
                cut = (taken - (room - (wide.size - count) * floor)) / count
                if (count == wide.size || wide[count] - cut <= floor) break
            }
            return rooms.map { max(it - cut, floor) }
        }
    }
}

private class Spread(val rest: Double, val reach: Double, val most: Double, val loose: Double, val slack: Double)

/** How UIKit's floating tab bar (iOS 27) sets out five destinations. */
private val fiveSpread = Spread(8.25, 34.0, 20.0, 22.0, 78.0)
private fun fourSpread(shortTitles: Boolean) = Spread(if (shortTitles) 40.0 / 3 else 28.0 / 3, 40.0, 22.0, 28.0, 82.0)

private fun dockLayout(span: Double, titles: List<Double>): DockLayout {
    val count = titles.size
    if (count <= 3) return DockLayout.even(span, count, (span + BAR_PADDING * 2 * (count - 1)) / max(count, 1))
    val widest = titles.max()
    val rooms = titles.map { max(MIN_CELL, it + TITLE_ROOM) }
    val shortTitles = widest + TITLE_ROOM <= MIN_CELL
    val spread = if (count == 4) fourSpread(shortTitles) else fiveSpread
    val wanted = rooms.sum()
    if (span < wanted + spread.slack) return DockLayout.titled(span, rooms, CROWDED_OVERLAP)
    val lens = max((span + spread.rest * (count - 1)) / count, widest + spread.reach)
    if ((lens * count - span) / (count - 1) > spread.most) return DockLayout.titled(span, rooms, spread.loose)
    return DockLayout.even(span, count, if (count == 4 && shortTitles) max(lens, MIN_FOUR_LENS) else lens)
}

/** A soft, wide drop in the manner of iOS rather than a Material elevation. */
fun dockShadows(cs: ColorScheme): List<BoxShadow> {
    val strength = if (cs.brightness == Brightness.Dark) 3f else 1f
    return listOf(
        BoxShadow(cs.shadow.copy(alpha = 0.08f * strength), Offset(0f, 8f), 24f),
        BoxShadow(cs.shadow.copy(alpha = 0.04f * strength), Offset(0f, 1f), 3f),
    )
}

@Immutable
class NavigationDockDestination(val glyph: Glyph, val label: String)

object NavigationDockDefaults {
    @Composable
    fun height(): Float = BAR_HEIGHT + LABEL_SIZE * textScale - LABEL_SIZE

    @Composable
    fun bottomMargin(): Float = max(EDGE_MARGIN, mediaPadding.bottom)

    /** The room content scrolling under the dock leaves at its foot. */
    @Composable
    fun inset(): Float = height() + bottomMargin()
}

/** The floating dock of a phone: a [FloatingNavigationBar] centered at the foot. */
@Composable
fun NavigationDock(
    destinations: List<NavigationDockDestination>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val height = NavigationDockDefaults.height()
    val bottom = NavigationDockDefaults.bottomMargin()
    val maxWidth = if (destinations.size >= FULL_WIDTH_COUNT) WIDEST_PHONE - EDGE_MARGIN * 2
    else destinations.size * MAX_ITEM_EXTENT + BAR_PADDING.toFloat() * 4
    val exact = remember { ExactSize() }
    Layout(
        content = { FloatingNavigationBar(destinations, selectedIndex, onSelected) },
        modifier = modifier.exactSize(exact),
    ) { ms, c ->
        val d = density
        val w = c.maxWidth.toFloat()
        val total = (SHADOW_ROOM + height + bottom) * d
        val inner = max(0f, w - EDGE_MARGIN * 2 * d)
        val barW = min(inner, maxWidth * d)
        val p = ms.first().measureExact(ExactConstraints.tight(barW, height * d))
        exact.width = w
        exact.height = total
        layout(c.maxWidth, total.roundToInt()) {
            placeExact(p, EDGE_MARGIN * d + (inner - barW) / 2, SHADOW_ROOM * d)
        }
    }
}

/**
 * A floating pill of destinations whose selection is a lens that springs
 * between them, after iOS's tab bar. Pressing swells the bar and lifts the
 * lens under the finger; dragging slides the lens across, selecting where it
 * is let go, and stretches the bar past either end.
 */
@Composable
fun FloatingNavigationBar(
    destinations: List<NavigationDockDestination>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val cs = Theme.colorScheme
    val view = LocalView.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val lastIndex = max(0, destinations.size - 1)
    val selected = selectedIndex.coerceIn(0, lastIndex)
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelected by rememberUpdatedState(onSelected)

    val lens = remember { SpringValue(scope, selected.toDouble()) }
    val lift = remember { SpringValue(scope, 0.0) }
    val swell = remember { SpringValue(scope, 0.0) }
    val stretch = remember { SpringValue(scope, 0.0) }
    val jelly = remember { SpringValue(scope, 0.0, rest = JELLY_REST) }
    val hover = remember { SpringValue(scope, 0.0) }
    val hoverShow = remember { SpringValue(scope, 0.0) }
    val state = remember { DockPointerState() }
    // UIKit lights the bar from the finger, washing over the rest of it, and spreads the light out as it fades.
    val glow = remember { SpringValue(scope, 0.0) }
    val glowSpread = remember { SpringValue(scope, 0.0) }
    var glowAt by remember { mutableStateOf(Offset.Zero) }
    val glassScope = LocalLiquidGlass.current
    val glass = glassScope.enabled
    val ultra = glassScope.quality == LiquidGlassQuality.Ultra
    val barPane = rememberLiquidGlassPane()
    val lensPane = rememberLiquidGlassPane()
    val contentPane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    val insideLayers = remember { HashMap<Int, Pair<androidx.compose.ui.graphics.layer.GraphicsLayer, () -> Offset>>() }

    val labelStyle = AppTextStyle.custom(LABEL_SIZE, LABEL_LEADING, FontWeight.W500)
    val measure = rememberMeasure()
    val labels = destinations.map { measure.textSize(it.label, labelStyle) }
    val lineHeight = labels.maxOfOrNull { it.height } ?: 0f

    fun wobble() {
        val v = lens.velocity
        val braking = max(0.0, -lens.acceleration * v.sign)
        val target = JELLY_STRETCH * saturate(abs(v) / JELLY_SPEED) - JELLY_SQUASH * saturate(braking / JELLY_BRAKE)
        if (target != jelly.target) jelly.springTo(target, jellySpring)
    }

    // UIKit keeps the lens lifted until it has risen all the way and arrived.
    fun dropLift() {
        if (!state.dropping || state.pointer != null || lift.value < DOCK_LIFT_SNAP) return
        if (abs(lens.target - lens.value) > LIFT_RELEASE) return
        state.dropping = false
        lift.springTo(0.0, liftSpring)
    }
    DisposableEffect(Unit) {
        val w: () -> Unit = { wobble(); dropLift() }
        val l: () -> Unit = { dropLift() }
        lens.addListener(w)
        lift.addListener(l)
        onDispose { lens.removeListener(w); lift.removeListener(l) }
    }
    // A new selection from outside moves the lens there.
    if (state.pressedIndex == null && lens.target != selected.toDouble() && !state.dropping) {
        lens.springTo(selected.toDouble(), travelSpring)
    }

    var layoutNow by remember { mutableStateOf(DockLayout.even(0.0, 0, 0.0)) }
    var sizeNow by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }

    fun positionAt(local: Offset, density: Float): Double {
        val dx = (if (rtl) sizeNow.width - local.x else local.x) / density
        val position = layoutNow.positionOf(dx - BAR_PADDING)
        if (position < 0) return dockRubberBand(position, OVERDRAG)
        if (position > lastIndex) return lastIndex + dockRubberBand(position - lastIndex, OVERDRAG)
        return position
    }

    fun indexAt(position: Double) = layoutNow.indexAt(layoutNow.centerAt(position)).coerceIn(0, lastIndex)

    val pressGrowth = ElasticPressDefaults.growthOf(1.0, DOCK_MAX_PRESS_GROWTH)
    @Suppress("UNUSED_VARIABLE") val unusedGrowth = pressGrowth
    val floating = SurfaceLevel.floatingOf(cs)
    val barColor = floating.colorOf(cs)
    val densityNow = androidx.compose.ui.platform.LocalDensity.current.density
    val defaultHeightDp = NavigationDockDefaults.height()
    val shadows = dockShadows(cs)
    val exact = remember { ExactSize() }
    fun androidx.compose.ui.graphics.drawscope.DrawScope.lensRectPx(): Rect {
        val d = density
        val pad = (BAR_PADDING * d).toFloat()
        val r = layoutNow.lensRect(lens.value, jelly.value, (size.height - 2 * pad) / d.toDouble(), lift.value)
        val left = if (rtl) size.width - pad - r.right * d else pad + r.left * d
        return Rect(left, pad + r.top * d, left + r.width * d, pad + r.bottom * d)
    }
    val liftSeen = LensGlass.seen(lift.value)
    // Keep presses tied to their original destination when destinations change in crowded layouts.
    val pressedIdx = state.pressedIndex
    if (pressedIdx != null) {
        val after = destinations.getOrNull(pressedIdx)
        val pressedDest = state.pressedDestination
        if (pressedDest != null && (after == null || after.glyph != pressedDest.glyph || after.label != pressedDest.label)) {
            state.pointer = null
            state.pressedIndex = null
            state.pressedDestination = null
            state.dragging = false
            state.dropping = true
            lens.springTo(selected.toDouble(), travelSpring)
            dropLift()
            glow.springTo(0.0, glowOutSpring)
            glowSpread.springTo(1.0, glowOutSpring)
            stretch.springTo(0.0, dockPressSpring)
            if (swell.target != 0.0) swell.springTo(0.0, dockPressSpring)
        }
    }
    val lensed = glass && ultra && liftSeen > 0.0
    val insideTint = if (glass && !ultra) {
        // Without a pane of its own the copy takes the light that one adds.
        LensContent.lit(cs.primary, LiquidGlassStyle.lensContent(cs).brightness)
    } else cs.primary

    Layout(
        modifier = modifier
            .exactSize(exact)
            .graphicsLayer {
                // _PressTransform: the press swells the bar about its center; a pull stretches it.
                val panel = size
                val growth = ElasticPressDefaults.growthOf(max(panel.width, panel.height) / density.toDouble(), DOCK_MAX_PRESS_GROWTH)
                val s = 1 + swell.value * growth
                val pull = stretch.value * density
                scaleX = (s * (1 + abs(pull) / panel.width * DOCK_PULL_STRETCH)).toFloat()
                scaleY = s.toFloat()
                translationX = pull.toFloat()
                transformOrigin = TransformOrigin.Center
            }
            .then(if (glass) Modifier.liquidGlassPane(barPane, lensPane, contentPane) else Modifier.shapeDecoration(AppShape.full, barColor, shadows))
            .drawBehind {
                val d = density
                if (glass) {
                    val g = glow.value.toFloat()
                    drawLiquidGlass(
                        barPane, glassCtx, Rect(Offset.Zero, size),
                        LiquidGlassShape.Corners(com.prismui.foundation.CornerRadii.all(size.minDimension / 2 / d)),
                        LiquidGlassStyle.pill(cs),
                        glow = LiquidGlassGlow(glowAt / d, GLOW_REACH * (1 + GLOW_GROWTH * glowSpread.value.toFloat()), GLOW_PEAK * g * g, GLOW_WASH),
                    )
                }
                // _Lens: the platter behind the destinations, lightening as it lifts.
                if (destinations.isEmpty()) return@drawBehind
                val rect = lensRectPx()
                val l = LensGlass.seen(lift.value.toFloat())
                val platter = if (glass) {
                    // On glass it rests in the secondary hue, sunk in dark mode, and clears as it lifts.
                    val tone = if (cs.brightness == Brightness.Dark) 4.0 else 90.0
                    val secondary = Hct.fromInt(cs.secondary.toArgb())
                    val c = Color(Hct.from(secondary.hue, secondary.chroma, tone).toInt())
                    c.copy(alpha = 0.85f * (1 - l))
                } else alphaBlend(cs.onSurface.copy(alpha = 0.08f * lift.value.toFloat().coerceIn(0f, 1f)), floating.next.colorOf(cs))
                drawPath(AppShape.full.getOuterPath(rect, d), platter)
                if (glass && l > 0f) {
                    // The clear lens a lifted selection becomes, bending the bar's glass.
                    val strength = if (cs.brightness == Brightness.Dark) 3f else 1f
                    drawLiquidGlass(
                        lensPane, glassCtx, rect,
                        LiquidGlassShape.Corners(com.prismui.foundation.CornerRadii.all(rect.minDimension / 2 / d)),
                        LiquidGlassStyle.lens(cs).scale(l),
                        shadows = listOf(BoxShadow(cs.shadow.copy(alpha = 0.055f * strength * l), Offset(0f, 8f), 5f)),
                        under = barPane.replay,
                    )
                }
            }
            .drawWithContent {
                drawContent()
                val l = LensGlass.seen(lift.value.toFloat())
                if (!(glass && ultra && l > 0f) || destinations.isEmpty()) return@drawWithContent
                // What the lens shows of the destinations, warped by a pane of its own that reads only them.
                val d = density
                val rect = lensRectPx()
                val lensPath = AppShape.full.getOuterPath(rect, d)
                clipPath(lensPath) {
                    drawLiquidGlass(
                        contentPane, glassCtx, rect,
                        LiquidGlassShape.Corners(com.prismui.foundation.CornerRadii.all(rect.minDimension / 2 / d)),
                        LiquidGlassStyle.lensContent(cs).copy(ground = barColor).scale(l),
                        under = {
                            for ((layer, at) in insideLayers.values) {
                                val o = at()
                                translate(o.x, o.y) { drawLayer(layer) }
                            }
                        },
                        isolated = true,
                    )
                }
            }
            .pointerInput(destinations.size) {
                val tracker = VelocityTracker()
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val change = e.changes.first()
                        val d = density
                        when {
                            e.type == PointerEventType.Press && state.pointer == null -> {
                                state.pointer = change.id
                                glowAt = change.position
                                glowSpread.jumpTo(0.0)
                                glow.springTo(1.0, glowInSpring)
                                tracker.resetTracking()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                hoverShow.springTo(0.0, fadeSpring)
                                swell.springTo(1.0, dockPressSpring)
                                if (destinations.isNotEmpty()) {
                                    val index = indexAt(positionAt(change.position, d))
                                    state.pressedIndex = index
                                    state.pressedDestination = destinations[index]
                                    state.pressX = change.position.x
                                    state.dragging = false
                                    state.dropping = false
                                    lift.springTo(1.0, liftSpring)
                                    lens.springTo(index.toDouble(), travelSpring)
                                }
                            }
                            e.type == PointerEventType.Move && !change.isConsumed && change.id == state.pointer -> {
                                tracker.addPosition(change.uptimeMillis, change.position)
                                glowAt = change.position
                                val pressed = state.pressedIndex
                                if (pressed != null) {
                                    if (!state.dragging && abs(change.position.x - state.pressX) >= TOUCH_SLOP * d) state.dragging = true
                                    if (state.dragging) {
                                        val x = change.position.x
                                        val overshoot = (x - x.coerceIn(0f, sizeNow.width)) / d
                                        stretch.springTo(dockRubberBand(overshoot.toDouble(), min(sizeNow.width, sizeNow.height) / d * DOCK_PULL_LIMIT), dockTrackSpring)
                                        val position = positionAt(change.position, d)
                                        lens.springTo(position, followSpring)
                                        val index = indexAt(position)
                                        if (index != state.pressedIndex) {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            state.pressedIndex = index
                                            state.pressedDestination = destinations.getOrNull(index)
                                        }
                                    }
                                }
                                change.consume()
                            }
                            (e.type == PointerEventType.Release || !change.pressed || change.isConsumed) && change.id == state.pointer -> {
                                state.pointer = null
                                val commit = change.changedToUp()
                                if (commit) {
                                    // Carries a drag let go mid-flick on to the next destination.
                                    val pressed = state.pressedIndex
                                    if (state.dragging && pressed != null) {
                                        val vx = tracker.calculateVelocity().x / d
                                        val extent = layoutNow.pitchAt(lens.target)
                                        val lead = vx / extent * (if (rtl) -1 else 1) * FLING_PROJECTION
                                        val index = (lens.target + lead).roundToInt().coerceIn(pressed - 1, pressed + 1).coerceIn(0, lastIndex)
                                        if (index != pressed) {
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            state.pressedIndex = index
                                        }
                                    }
                                }
                                val index = state.pressedIndex
                                if (index != null) {
                                    state.pressedIndex = null
                                    state.pressedDestination = null
                                    state.dragging = false
                                    state.dropping = true
                                    lens.springTo((if (commit) index else currentSelected).toDouble(), travelSpring)
                                    dropLift()
                                    if (commit && index != currentSelected) currentOnSelected(index)
                                }
                                glow.springTo(0.0, glowOutSpring)
                                glowSpread.springTo(1.0, glowOutSpring)
                                stretch.springTo(0.0, dockPressSpring)
                                if (state.pointer == null && swell.target != 0.0) swell.springTo(0.0, dockPressSpring)
                            }
                        }
                    }
                }
            },
        content = {
            destinations.forEachIndexed { index, destination ->
                DockItem(
                    destination = destination,
                    selected = index == selected,
                    labelStyle = labelStyle,
                    labelHeight = lineHeight,
                    onActivate = { onSelected(index) },
                    lensBounds = { itemSize ->
                        val r = layoutNow.lensRect(lens.value, jelly.value, sizeNow.height / densityNow.toDouble() - BAR_PADDING * 2, lift.value)
                        val shifted = r.translate(-layoutNow.cellStart(index).toFloat(), 0f)
                        if (rtl) Rect(itemSize.width / densityNow - shifted.right, shifted.top, itemSize.width / densityNow - shifted.left, shifted.bottom) else shifted
                    },
                    lift = { lift.value },
                    tint = insideTint,
                    inside = if (lensed) DockInside(index, insideLayers) { barPane.coordinates } else null,
                    fontScale = { s -> s },
                )
            }
        },
    ) { ms, c ->
        val d = density
        val ec = ExactConstraints.take(c)
        val w = ec.maxWidth
        val h = if (ec.maxHeight.isFinite() && ec.maxHeight <= 160f * d) ec.maxHeight else defaultHeightDp * d
        sizeNow = androidx.compose.ui.geometry.Size(w, h)
        val pad = (BAR_PADDING * d).toFloat()
        val innerW = (w - 2 * pad) / d
        val layout = dockLayout(innerW.toDouble(), labels.map { it.width.toDouble() })
        if (layout != layoutNow) layoutNow = layout
        exact.width = w
        exact.height = h
        val placeables = ms.mapIndexed { i, m ->
            m.measureExact(ExactConstraints.tight((layout.cells[i] * d).toFloat(), h - 2 * pad))
        }
        layout(w.roundToInt(), h.roundToInt()) {
            var x = pad + (layout.inset * d).toFloat()
            placeables.forEachIndexed { i, p ->
                val cw = (layout.cells[i] * d).toFloat()
                placeExact(p, if (rtl) w - x - cw else x, pad)
                x += cw
            }
        }
    }
    // The lens platter is painted behind the items, inside the bar's padding.
    @Suppress("UNUSED_VARIABLE") val unusedHover = hover
}

private class DockPointerState {
    var pointer: androidx.compose.ui.input.pointer.PointerId? = null
    var pressedIndex: Int? = null
    var pressedDestination: NavigationDockDestination? = null
    var pressX = 0f
    var dragging = false
    var dropping = false
}

/**
 * A destination: glyph over label. The lens's platter is drawn behind it,
 * and what lies under the lens is redrawn tinted and magnified, cut to the
 * lens's own shape so a destination it passes over turns part by part.
 */
@Composable
private fun DockItem(
    destination: NavigationDockDestination,
    selected: Boolean,
    labelStyle: androidx.compose.ui.text.TextStyle,
    labelHeight: Float,
    onActivate: () -> Unit,
    lensBounds: (androidx.compose.ui.geometry.Size) -> Rect,
    lift: () -> Double,
    tint: Color,
    @Suppress("UNUSED_PARAMETER") fontScale: (Float) -> Float,
    inside: DockInside? = null,
) {
    val cs = Theme.colorScheme
    val insideLayer = rememberGraphicsLayer()
    var itemCoords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    if (inside != null) {
        DisposableEffect(inside.index, inside.layers) {
            inside.layers[inside.index] = insideLayer to {
                val dock = inside.dock()
                val item = itemCoords
                if (dock != null && item != null && dock.isAttached && item.isAttached) dock.localPositionOf(item, Offset.Zero) else Offset.Zero
            }
            onDispose { inside.layers.remove(inside.index) }
        }
    }
    val color = cs.onSurfaceVariant
    val platter = alphaBlend(cs.onSurface.copy(alpha = 0.08f * lift().toFloat().coerceIn(0f, 1f)), SurfaceLevel.floatingOf(cs).next.colorOf(cs))
    val floatingNext = SurfaceLevel.floatingOf(cs).next.colorOf(cs)
    val tintPaint = remember(tint) { Paint().apply { colorFilter = ColorFilter.tint(tint, BlendMode.SrcIn) } }
    ExactBox(
        Modifier
            .semantics(mergeDescendants = true) {
                role = Role.Button
                this.selected = selected
                contentDescription = destination.label
                onClick { onActivate(); true }
            }
            .onGloballyPositioned { itemCoords = it }
            .drawWithContent {
                val d = density
                val lensDp = lensBounds(size)
                val lensRect = Rect(lensDp.left * d, lensDp.top * d, lensDp.right * d, lensDp.bottom * d)
                val lensPath = AppShape.full.getOuterPath(lensRect, d)
                val bounds = Rect(Offset.Zero, size)
                // The lens rests [BAR_PADDING] past its destination, over the neighbours' empty edges.
                val reached = Rect(lensRect.left + (BAR_PADDING * d).toFloat(), lensRect.top, lensRect.right - (BAR_PADDING * d).toFloat(), lensRect.bottom)
                if (!reached.overlaps(bounds)) {
                    drawContent()
                    return@drawWithContent
                }
                val outside = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(bounds.inflate((LABEL_INSET * d).toFloat()))
                    addPath(lensPath)
                }
                clipPath(outside) { this@drawWithContent.drawContent() }
                val drawInside: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                    clipPath(lensPath, ClipOp.Intersect) {
                        val scale = (1 + LENS_MAGNIFY * lift()).toFloat()
                        drawIntoCanvas { canvas -> canvas.saveLayer(lensRect, tintPaint) }
                        withTransform({ scale(scale, scale, Offset(size.width / 2, size.height / 2)) }) {
                            this@drawWithContent.drawContent()
                        }
                        drawIntoCanvas { canvas -> canvas.restore() }
                    }
                }
                // Under a warping lens the part inside is drawn offscreen, for the lens's own pane to read.
                if (inside != null) insideLayer.record { drawInside() } else drawInside()
            },
    ) {
        Padded(EdgeInsets(LABEL_INSET.toFloat(), 0f, LABEL_INSET.toFloat(), CONTENT_LIFT)) {
            DockItemColumn {
                GlyphIcon(destination.glyph, size = ICON_SIZE.toFloat(), color = color, fill = 1f)
                SizedBoxExact(heightDp = labelHeight) {
                    ExactAlign {
                        Text(
                            destination.label,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            style = labelStyle.copy(color = color),
                        )
                    }
                }
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = platter
}

/** Where a destination leaves its part under a warping lens, for the dock to draw through the lens's pane. */
internal class DockInside(
    val index: Int,
    val layers: HashMap<Int, Pair<androidx.compose.ui.graphics.layer.GraphicsLayer, () -> Offset>>,
    val dock: () -> androidx.compose.ui.layout.LayoutCoordinates?,
)

/** Column(mainAxisAlignment: center) with the label gap. */
@Composable
private fun DockItemColumn(content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, Modifier.exactSize(exact)) { ms, c ->
        val ec = ExactConstraints.take(c)
        val ps = ms.map { it.measureExact(ExactConstraints(0f, ec.maxWidth, 0f, Float.POSITIVE_INFINITY)) }
        val gap = LABEL_GAP * density
        val total = ps.sumOf { it.exactHeight(it.height).toDouble() }.toFloat() + gap * (ps.size - 1)
        val w = ec.maxWidth
        val h = ec.maxHeight
        exact.width = w
        exact.height = h
        layout(w.roundToInt(), h.roundToInt()) {
            var y = (h - total) / 2
            for (p in ps) {
                placeExact(p, (w - p.exactWidth(p.width)) / 2, y)
                y += p.exactHeight(p.height) + gap
            }
        }
    }
}

@Suppress("unused") private val unusedHct: Hct? = null
@Suppress("unused") private val unusedPointerType = PointerType.Touch
