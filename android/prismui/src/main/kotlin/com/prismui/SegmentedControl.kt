package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringValue
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.CornerRadii
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/** Button sizes shared by tonal buttons and controls. */
enum class TonalButtonSize(val button: Float, val icon: Float) {
    Bar(44f, 24f),
    Docked(BottomInsetScope.dockedSearchHeight, 24f),
    Section(36f, 20f),
    Compact(32f, 20f),
}

// iOS 27's UISegmentedControl at 44 tall with a 4 inset and 15 pt labels,
// scaled by the ratio of the thumbs (36 to 28).
private const val SEG_INSET = 4f
private const val SEG_THUMB_HEIGHT = viewSwitcherHeight - 2 * SEG_INSET
private const val SEG_RATIO = SEG_THUMB_HEIGHT / 28f

private const val SEG_LIFT_X = 12f * SEG_RATIO
private const val SEG_LIFT_Y = 8f * SEG_RATIO
private const val SEG_SHADOW_BLUR = 3f * SEG_RATIO
private const val SEG_SHADOW_OFFSET = 7f * SEG_RATIO

/** How far the lens's center may go past the end segments' centers. */
private const val SEG_REACH = 12.0

/** A slide longer than this lifts the lens as well. */
private const val SEG_LIFT_DISTANCE = 25.0 * SEG_RATIO

private const val LIFT_K = 600.0
private const val LIFT_C = 48.0
private const val FOLLOW_K = 500.0
private const val FOLLOW_C = 39.0
private const val SLIDE_K = 240.25
private const val SLIDE_C = 26.35
private const val STRETCH_K = 162.0
private const val STRETCH_C = 7.6
private const val STRETCH_GAIN = 1.2e-4
private const val STRETCH_AREA = 1.07

private const val PRESSED_LABEL = 0.2
private val dimSpring = SpringDescription(mass = 1.0, stiffness = 169.0, damping = 26.0)

/**
 * The most a lens reaches above and below its control, over flicks and slides,
 * when it squashes on stopping. A page leaves this above and below a switcher,
 * or a clip cuts the lens and a later sibling paints over it.
 */
const val segmentedControlOverhangY = 10f

@Stable
private class SegmentedPhysics {
    var x = 0.0
    var vx = 0.0
    var lift = 0.0
    var vlift = 0.0
    var stretch = 1.0
    var vstretch = 0.0

    var target = -1
    var count = 0
    var segmentWidth = 1.0
    var width = 0.0
    var instant = false
    var rtl = false
    var dragging = false
    var grab = 0.0
    var finger = 0.0

    var active by androidx.compose.runtime.mutableStateOf(false)
    var frame by mutableIntStateOf(0)

    fun centerOf(index: Int): Double {
        val center = SEG_INSET + (index + 0.5) * segmentWidth
        return if (rtl) width - center else center
    }

    val leftmost: Double get() = centerOf(if (rtl) count - 1 else 0)
    val rightmost: Double get() = centerOf(if (rtl) 0 else count - 1)

    fun indexAt(posX: Double): Int {
        val from = if (rtl) width - posX else posX
        return floor((from - SEG_INSET) / segmentWidth).toInt().coerceIn(0, max(0, count - 1))
    }

    val goal: Double get() = if (dragging) finger else centerOf(max(target, 0))
    val liftGoal: Double get() = if (dragging || abs(goal - x) > SEG_LIFT_DISTANCE) 1.0 else 0.0

    fun lensRect(): Rect {
        val s = stretch.coerceIn(0.7, 1.6)
        val l = lift.coerceIn(0.0, 1.0)
        val w = (segmentWidth + 2 * SEG_LIFT_X * l) * s
        val h = (SEG_THUMB_HEIGHT + 2 * SEG_LIFT_Y * l) / s.pow(STRETCH_AREA)
        val cy = viewSwitcherHeight / 2.0
        return Rect((x - w / 2).toFloat(), (cy - h / 2).toFloat(), (x + w / 2).toFloat(), (cy + h / 2).toFloat())
    }

    fun grabs(localX: Double, hasSelection: Boolean): Boolean =
        hasSelection && abs(localX - x) <= lensRect().width / 2.0

    fun wake() {
        if (instant) {
            rest()
            frame++
        } else {
            active = true
        }
    }

    fun rest() {
        x = goal
        lift = liftGoal
        stretch = 1.0
        vx = 0.0
        vlift = 0.0
        vstretch = 0.0
        active = false
    }

    fun advance(dt: Double) {
        if (dt <= 0.0) return
        val steps = ceil(dt / 0.004).toInt()
        val h = dt / steps
        val k = if (dragging) FOLLOW_K else SLIDE_K
        val c = if (dragging) FOLLOW_C else SLIDE_C
        for (i in 0 until steps) {
            vx += (k * (goal - x) - c * vx) * h
            x += vx * h
            vlift += (LIFT_K * (liftGoal - lift) - LIFT_C * vlift) * h
            lift += vlift * h
            val stretching = 1.0 + STRETCH_GAIN * abs(vx) / SEG_RATIO
            vstretch += (STRETCH_K * (stretching - stretch) - STRETCH_C * vstretch) * h
            stretch += vstretch * h
        }
    }

    fun settled(): Boolean =
        abs(goal - x) < 0.01 &&
            abs(vx) < 0.05 &&
            abs(liftGoal - lift) < 0.002 &&
            abs(vlift) < 0.01 &&
            abs(stretch - 1.0) < 0.003 &&
            abs(vstretch) < 0.03
}

/**
 * iOS 27's segmented control: pressing its thumb lifts it into a clear glass
 * lens, dragging carries and stretches it, and releasing picks the segment
 * under the finger.
 */
@Composable
fun <T> SegmentedControl(
    segments: List<Pair<T, String>>,
    value: T,
    onChanged: (T) -> Unit,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    enabled: Boolean = true,
    semanticLabel: String? = null,
) {
    val cs = Theme.colorScheme
    val instant = LocalDisableAnimations.current
    val glassScope = LocalLiquidGlass.current
    val glass = glassScope.enabled
    val ultra = glassScope.quality == LiquidGlassQuality.Ultra
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val currentValue by rememberUpdatedState(value)
    val currentSegments by rememberUpdatedState(segments)
    val currentOnChanged by rememberUpdatedState(onChanged)

    val count = segments.size
    val index = segments.indexOfFirst { it.first == value }
    val shown = index >= 0 && count > 0

    val physics = remember { SegmentedPhysics().also { it.target = index } }
    physics.instant = instant
    physics.count = count

    if (!physics.dragging) {
        if (index >= 0 && index != physics.target) {
            physics.target = index
            physics.wake()
        }
        physics.target = index
    }

    LaunchedEffect(physics.active) {
        if (!physics.active) return@LaunchedEffect
        var lastNanos = 0L
        while (physics.active) {
            withFrameNanos { now ->
                if (lastNanos != 0L) {
                    val dt = ((now - lastNanos) / 1e9).coerceIn(0.0, 0.05)
                    physics.advance(dt)
                    if (physics.settled()) physics.rest()
                    physics.frame++
                }
                lastNanos = now
            }
        }
    }

    val restingFill = if (tonal) cs.primaryContainer else cs.primary
    val restingInk = if (tonal) cs.onPrimaryContainer else cs.onPrimary
    val alphaMul = if (enabled) 1f else 0.45f
    val regular = AppTextStyle.Subheadline.of(emphasized = false).toTabular.copy(
        color = cs.onSurfaceVariant.copy(alpha = cs.onSurfaceVariant.alpha * alphaMul),
    )
    val chosen = regular.copy(
        color = restingInk.copy(alpha = restingInk.alpha * alphaMul),
        fontWeight = FontWeight.W500,
    )
    val trackColor = raisedSurfaceLevel.colorOf(cs)
    val thumbPane = rememberLiquidGlassPane()
    val labelsPane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    val labelsLayer = rememberGraphicsLayer()
    val textMeasurer = rememberTextMeasurer()
    val exact = remember { ExactSize() }

    fun release(idx: Int) {
        physics.dragging = false
        if (idx < 0 || idx >= currentSegments.size) {
            physics.wake()
            return
        }
        physics.target = idx
        physics.wake()
        val option = currentSegments[idx].first
        if (option != currentValue) currentOnChanged(option)
        scope.launch {
            withFrameNanos { }
            if (physics.dragging) return@launch
            val held = currentSegments.indexOfFirst { it.first == currentValue }
            if (held >= 0 && held != physics.target) {
                physics.target = held
                physics.wake()
            }
        }
    }

    val dragModifier = if (!enabled) Modifier else Modifier.pointerInput(count, rtl) {
        try {
            awaitPointerEventScope {
                var pointerId: androidx.compose.ui.input.pointer.PointerId? = null
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val change = if (pointerId == null) e.changes.firstOrNull { !it.isConsumed && it.pressed && !it.previousPressed }
                    else e.changes.firstOrNull { it.id == pointerId }
                    if (change == null) continue
                    val localX = (change.position.x / density).toDouble()
                    when {
                        pointerId == null && e.type == PointerEventType.Press -> {
                            val hasSel = currentSegments.indexOfFirst { it.first == currentValue } >= 0
                            if (physics.grabs(localX, hasSel)) {
                                pointerId = change.id
                                physics.dragging = true
                                physics.grab = localX - physics.x
                                physics.finger = physics.x
                                physics.wake()
                                change.consume()
                            }
                        }
                        pointerId != null && !change.isConsumed && change.pressed -> {
                            physics.finger = (localX - physics.grab).coerceIn(
                                physics.leftmost - SEG_REACH,
                                physics.rightmost + SEG_REACH,
                            )
                            physics.wake()
                            change.consume()
                        }
                        pointerId != null -> {
                            pointerId = null
                            if (change.changedToUp()) {
                                change.consume()
                                release(physics.indexAt(physics.finger))
                            } else if (physics.dragging) {
                                release(currentSegments.indexOfFirst { it.first == currentValue })
                            }
                        }
                    }
                }
            }
        } finally {
            if (physics.dragging) {
                release(currentSegments.indexOfFirst { it.first == currentValue })
            }
        }
    }

    val labelResults = remember(segments, chosen, physics.segmentWidth, density) {
        val maxW = max(0, (physics.segmentWidth * density).roundToInt())
        segments.map { (_, label) ->
            textMeasurer.measure(
                text = label,
                style = chosen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = maxW),
            )
        }
    }

    val semanticsModifier = Modifier.semantics {
        if (semanticLabel != null) contentDescription = semanticLabel
        if (!enabled) disabled()
    }

    Layout(
        modifier = modifier
            .then(semanticsModifier)
            .exactSize(exact)
            .then(if (glass) Modifier.liquidGlassPane(thumbPane, labelsPane) else Modifier)
            .then(dragModifier)
            .drawBehind {
                drawPath(AppShape.full.getOuterPath(Rect(Offset.Zero, size), density), trackColor)
            }
            .drawWithContent {
                @Suppress("UNUSED_VARIABLE") val f = physics.frame
                val d = density
                val lensDp = if (shown) physics.lensRect() else null
                val lensPx = lensDp?.let { Rect(it.left * d, it.top * d, it.right * d, it.bottom * d) }
                // OutsideLens: paint segments everywhere outside the lens, keeping hits intact.
                if (lensPx == null) {
                    drawContent()
                    return@drawWithContent
                }
                val lensPath = AppShape.full.getOuterPath(lensPx, d)
                val outside = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addRect(Rect(-64 * d, -64 * d, size.width + 64 * d, size.height + 64 * d))
                    addPath(lensPath)
                }
                clipPath(outside) { this@drawWithContent.drawContent() }

                // Thumb: solid fill at rest, clear glass lens when lifted under Liquid Glass.
                val glassLift = if (glass) LensGlass.seen(physics.lift.toFloat()) else 0f
                val thumbFill = restingFill.copy(alpha = restingFill.alpha * alphaMul * (1f - glassLift))
                if (glassLift > 0f) {
                    drawLiquidGlass(
                        thumbPane,
                        glassCtx,
                        lensPx,
                        LiquidGlassShape.Corners(CornerRadii.all(lensPx.minDimension / 2 / d)),
                        LiquidGlassStyle.lens(cs).copy(dispersion = 0f).scale(glassLift),
                        shadows = listOf(
                            BoxShadow(
                                cs.shadow.copy(alpha = 0.06f * glassLift),
                                Offset(0f, SEG_SHADOW_OFFSET),
                                SEG_SHADOW_BLUR,
                            ),
                        ),
                        under = {
                            drawPath(AppShape.full.getOuterPath(Rect(Offset.Zero, size), d), trackColor)
                        },
                    )
                }
                if (thumbFill.alpha > 0f) {
                    drawPath(lensPath, thumbFill)
                }

                // Lens labels: clipped to the lens, in restingInk→glassInk, warped on Ultra.
                val ink = lerp(restingInk, cs.onSurface, glassLift).copy(alpha = alphaMul)
                val drawLabels: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = {
                    clipPath(lensPath) {
                        for (i in labelResults.indices) {
                            val layoutRes: TextLayoutResult = labelResults[i]
                            val center = (SEG_INSET + (i + 0.5) * physics.segmentWidth).toFloat() * d
                            val left = (if (rtl) size.width - center else center) - layoutRes.size.width / 2f
                            val top = (size.height - layoutRes.size.height) / 2f
                            drawText(layoutRes, color = ink, topLeft = Offset(left, top))
                        }
                    }
                }
                if (glass && ultra && glassLift > 0f) {
                    labelsLayer.record { drawLabels() }
                    clipPath(lensPath) {
                        drawLiquidGlass(
                            labelsPane,
                            glassCtx,
                            lensPx,
                            LiquidGlassShape.Corners(CornerRadii.all(lensPx.minDimension / 2 / d)),
                            LiquidGlassStyle.lensContent(cs)
                                .copy(refraction = 8f, dispersion = 1.5f, rimBlur = 1f, ground = trackColor)
                                .scale(glassLift),
                            under = { drawLayer(labelsLayer) },
                            isolated = true,
                        )
                    }
                } else {
                    drawLabels()
                }
            },
        content = {
            segments.forEach { (option, label) ->
                SegmentItem(
                    selected = option == value,
                    label = label,
                    style = regular,
                    enabled = enabled,
                    onPressed = { onChanged(option) },
                )
            }
        },
    ) { ms, c ->
        val d = density
        val ec = ExactConstraints.take(c)
        val ew = ec.maxWidth
        val eh = viewSwitcherHeight * d
        val widthDp = (ew / d).toDouble()
        val segW = if (count > 0) (widthDp - 2 * SEG_INSET) / count else 1.0
        if (widthDp != physics.width || segW != physics.segmentWidth || rtl != physics.rtl) {
            physics.width = widthDp
            physics.segmentWidth = segW
            physics.rtl = rtl
            if (!physics.active && !physics.dragging) physics.x = physics.goal
        }
        exact.width = ew
        exact.height = eh
        val insetPx = SEG_INSET * d
        val innerH = eh - 2 * insetPx
        val segPx = (segW * d).toFloat()
        val placed = ms.map { m -> m.measureExact(ExactConstraints.tight(segPx, innerH)) }
        layout(ew.roundToInt().coerceIn(c.minWidth, c.maxWidth), eh.roundToInt()) {
            placed.forEachIndexed { idx, p ->
                val x = insetPx + idx * segPx
                placeExact(p, if (rtl) ew - x - segPx else x, insetPx)
            }
        }
    }
}

@Composable
private fun SegmentItem(
    selected: Boolean,
    label: String,
    style: TextStyle,
    enabled: Boolean = true,
    onPressed: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val opacity = remember { SpringValue(scope, 1.0) }
    val instant = LocalDisableAnimations.current
    DisposableEffect(Unit) { onDispose { opacity.dispose() } }
    fun fadeTo(target: Double) {
        if (instant) opacity.jumpTo(target) else opacity.springTo(target, dimSpring)
    }
    ExactBox(
        Modifier.pointerInput(selected, instant, enabled) {
            if (!enabled) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    when (e.type) {
                        PointerEventType.Press -> if (!selected) fadeTo(PRESSED_LABEL)
                        PointerEventType.Release, PointerEventType.Exit -> fadeTo(1.0)
                    }
                }
            }
        },
    ) {
        PressSurface(
            modifier = Modifier.semantics { this.selected = selected },
            fill = Colors.Transparent,
            shape = AppShape.full,
            look = PressLook.None,
            ringStandsOff = selected,
            selected = selected,
            childFills = true,
            // A null onPressed would unfocus the selected segment.
            onPressed = if (!enabled) null else if (selected) ({}) else onPressed,
        ) {
            ExactAlign {
                ExactBox(Modifier.graphicsLayer { alpha = opacity.value.toFloat().coerceIn(0f, 1f) }) {
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
                }
            }
        }
    }
}

/** Takes the parent's full size without counting toward it. */
fun Modifier.matchParentSizeCompat(): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val p = measurable.measure(
            Constraints.fixed(
                constraints.maxWidth.coerceAtLeast(0).let { if (it == Constraints.Infinity) 0 else it },
                constraints.maxHeight.let { if (it == Constraints.Infinity) 0 else it },
            ),
        )
        layout(0, 0) { p.place(0, 0) }
    },
)
