package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Cubic
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.Curves
import com.prismui.animation.DoubleAnimation
import com.prismui.animation.Interval
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import com.prismui.icons.Glyph
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private fun DrawScope.pill(rect: Rect, color: Color, radius: Float = AppCorner.full * density) {
    if (rect.width <= 0f) return
    drawPath(roundedSuperellipsePath(rect, CornerRadii.all(radius)), color)
}

@Composable
private fun rememberRepeating(durationMillis: Long, initial: Double = 0.0, run: Boolean = true): AnimationController {
    val scope = rememberCoroutineScope()
    val c = remember { AnimationController(scope, initial, durationMillis) }
    DisposableEffect(Unit) { onDispose { c.dispose() } }
    LaunchedEffect(run) { if (run) { if (!c.isAnimating) c.repeat() } else c.stop() }
    return c
}

private val line1Head = Interval(0.0, 750 / 1800.0, Cubic(0.2, 0, 0.8, 1))
private val line1Tail = Interval(333 / 1800.0, (333 + 750) / 1800.0, Cubic(0.4, 0, 1, 1))
private val line2Head = Interval(1000 / 1800.0, (1000 + 567) / 1800.0, Cubic(0, 0, 0.65, 1))
private val line2Tail = Interval(1267 / 1800.0, (1267 + 533) / 1800.0, Cubic(0.1, 0, 0.45, 1))

/** A pill that fills with [value], or runs two lines along itself while [value] is null. */
@Composable
fun LinearProgressIndicator(
    modifier: Modifier = Modifier,
    value: Float? = null,
    backgroundColor: Color? = null,
    minHeight: Float = 4f,
) {
    val cs = Theme.colorScheme
    val c = rememberRepeating(1800, run = value == null)
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    val track = backgroundColor ?: cs.secondaryContainer
    val v = value?.coerceIn(0f, 1f)
    var m = modifier.fillMaxWidth().heightIn(min = minHeight.dp).smallest().exactSizeDp(heightDp = minHeight)
    if (value == null) m = m.clip(AppShape.full.asShape())
    Canvas(m.semantics { if (value != null) stateDescription = "${(value * 100).roundToInt()}%" }) {
        fun seg(start: Float, end: Float, color: Color) {
            if (end - start <= 0) return
            pill(Rect((if (ltr) start else 1 - end) * size.width, 0f, (if (ltr) end else 1 - start) * size.width, size.height), color)
        }
        seg(0f, 1f, track)
        if (v != null) { seg(0f, v, cs.primary); return@Canvas }
        val t = c.value
        seg(line1Tail.transform(t).toFloat(), line1Head.transform(t).toFloat(), cs.primary)
        seg(line2Tail.transform(t).toFloat(), line2Head.transform(t).toFloat(), cs.primary)
    }
}

/** Hands a switcher's transition to a page activity indicator inside it. */
val LocalActivityPresence = compositionLocalOf<DoubleAnimation?> { null }

@Composable
fun ActivityPresence(animation: DoubleAnimation, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalActivityPresence provides animation, content = content)

private val activityClockStart = System.nanoTime()
private const val TRACK_INK = 0.2f
private const val ARC_LOOP = 3200L
private const val RELAY_LOOP = 1200L

object ActivityIndicatorDefaults {
    const val pageLoop: Long = RELAY_LOOP
}

/** Drives [ActivityIndicator] (page mode) during a pull-to-refresh gesture. */
@androidx.compose.runtime.Immutable
data class RefreshIndicatorMotion(
    val motion: DoubleAnimation,
    /** Non-null (0..1) while pulling before commit; null once refreshing. */
    val pull: Float? = null,
)

/** A spinning arc; [page] draws three hopping shapes instead, for a page's load. */
@Composable
fun ActivityIndicator(
    modifier: Modifier = Modifier,
    size: Float? = null,
    color: Color? = null,
    semanticLabel: String? = null,
    page: Boolean = false,
    refresh: RefreshIndicatorMotion? = null,
) {
    val loop = if (page) RELAY_LOOP else ARC_LOOP
    val initial = remember { ((System.nanoTime() - activityClockStart) / 1000 % (loop * 1000)).toDouble() / (loop * 1000) }
    val progress = if (refresh == null) rememberRepeating(loop, initial) else null
    val still = LocalDisableAnimations.current
    val start = remember { progress?.value ?: 0.0 }
    var riseDone by remember { mutableStateOf(still) }
    val c = color ?: Theme.colorScheme.primary
    val presence = LocalActivityPresence.current
    val sem = Modifier.semantics { semanticLabel?.let { contentDescription = it } }
    if (page) {
        val dim = EmptyIllustrationDefaults.dimension() * 0.8f
        Canvas(modifier.size(dim.dp).then(sem)) {
            val t = refresh?.motion?.value ?: progress!!.value
            val pulling = refresh?.pull != null
            val rise = when {
                refresh != null -> (refresh.pull ?: 1f).toDouble()
                riseDone -> 1.0
                else -> {
                    val elapsed = ((t - start) % 1 + 1) % 1 * loop
                    if (elapsed >= 240) { riseDone = true; 1.0 } else Curves.easeOutCubic.transform(elapsed / 240)
                }
            }
            drawRelay(t, rise, pulling, presence?.value ?: 1.0, c, still)
        }
    } else {
        val side = size ?: LocalIconTheme.current.size ?: Glyph.SIZE
        Canvas(modifier.size(side.dp).then(sem)) { drawArcIndicator(progress!!.value, c, still) }
    }
}

private fun DrawScope.drawArcIndicator(t: Double, color: Color, still: Boolean) {
    val d = density
    val side = min(size.width, size.height) / d
    val strokeWidth = (side / 9).coerceIn(1.5f, 4f)
    val radius = (side * (20f / 24f) - strokeWidth) / 2
    if (radius <= 0) return
    val center = Offset(size.width / 2, size.height / 2)
    val track = color.copy(alpha = color.alpha * TRACK_INK)
    drawCircle(track, radius * d, center, style = Stroke(strokeWidth * d))
    if (still) {
        val breath = 0.5 - 0.5 * cos(t * 4 * PI)
        drawCircle(color.copy(alpha = color.alpha * (0.3f + 0.5f * breath.toFloat())), radius * d, center, style = Stroke(strokeWidth * d))
        return
    }
    val stretch = 0.5 - 0.5 * cos(t * 2 * 2 * PI)
    val startAngle = (t * 3 + 0.14 * stretch) * 360
    val sweep = (0.1 + (0.62 - 0.1) * stretch) * 360
    drawArc(
        color, startAngle.toFloat(), sweep.toFloat(), false,
        topLeft = Offset(center.x - radius * d, center.y - radius * d),
        size = Size(radius * 2 * d, radius * 2 * d),
        style = Stroke(strokeWidth * d, cap = StrokeCap.Round),
    )
}

private fun outline(radius: (Double) -> Double): Path {
    val path = Path()
    val points = 96
    for (i in 0 until points) {
        val angle = i.toDouble() / points * 2 * PI
        val r = radius(angle)
        val x = (cos(angle) * r).toFloat()
        val y = (sin(angle) * r).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}

private val relayShapes by lazy {
    listOf(
        outline { 1.0 },
        outline { a -> 1 + 0.055 * cos(12 * a) },
        outline { a ->
            val c = abs(cos(a)).pow(4.5)
            val s = abs(sin(a)).pow(4.5)
            0.92 / (c + s).pow(1 / 4.5)
        },
    )
}

private val hopCurve = Cubic(0.3, 0, 0.3, 1)

private const val RELAY_STAGGER = 1.0 / 6.0
private const val RELAY_HOP_SHARE = 0.5
private const val RELAY_GROUND_Y = 41f
private const val RELAY_SHAPE_Y = 6f

private fun DrawScope.drawRelay(
    t: Double,
    rise: Double,
    pulling: Boolean,
    presence: Double,
    color: Color,
    still: Boolean,
) {
    val k = min(if (pulling) 1.0 else rise, presence)
    if (min(size.width, size.height) <= 0 || k <= 0) return
    val fade = min(k * 3, 1.0).toFloat()
    fun height(phase: Double): Double = when {
        phase >= RELAY_HOP_SHARE -> 0.0
        phase < RELAY_HOP_SHARE / 2 -> hopCurve.transform(phase / (RELAY_HOP_SHARE / 2))
        else -> 1 - hopCurve.transform(phase / (RELAY_HOP_SHARE / 2) - 1)
    }
    val scale = (min(size.width, size.height) / 160f * k).toFloat()
    translate(size.width / 2, size.height / 2) {
        scale(scale, scale, Offset.Zero) {
            for (i in relayShapes.indices) {
                val x = (i - 1) * 52f
                val phase = if (pulling) t * 2 * RELAY_HOP_SHARE else ((t - i * RELAY_STAGGER) % 1 + 1) % 1
                val amount = if (pulling) {
                    kotlin.math.sqrt(((rise - i * RELAY_STAGGER) / (1 - 2 * RELAY_STAGGER)).coerceIn(0.0, 1.0)).toFloat()
                } else 1f
                if (amount == 0f) continue
                drawPath(
                    roundedSuperellipsePath(Rect(x - 22f, RELAY_GROUND_Y - 3f, x + 22f, RELAY_GROUND_Y + 3f), CornerRadii.all(3f)),
                    color.copy(alpha = color.alpha * 0.4f * fade * amount),
                )
                val breath = 0.5 - 0.5 * cos(phase * 2 * PI)
                val a = color.alpha * fade * amount * (if (still) (0.4 + 0.6 * breath).toFloat() else 1f)
                val y = if (pulling) RELAY_GROUND_Y + (RELAY_SHAPE_Y - RELAY_GROUND_Y) * amount else RELAY_SHAPE_Y
                translate(x, y - (if (still) 0f else (height(phase) * 30).toFloat())) {
                    scale(20f * amount, 20f * amount, Offset.Zero) { drawPath(relayShapes[i], color.copy(alpha = a)) }
                }
            }
        }
    }
}

object EmptyIllustrationDefaults {
    @Composable
    fun dimension(): Float = if (LocalConfiguration.current.screenHeightDp < 600) 120f else 160f
}

object LoadingBarDefaults {
    /** How far the bar reaches below the app bar, painted over the page. */
    const val extent = 3f
}

private val leadCurve = Cubic(0.65, 0.8, 0.35, 0.95)
private val trailCurve = Cubic(0.15, 0.55, 0.5, 1)

/** The bar under a page's app bar while it works. */
@Composable
fun LoadingBar(active: Boolean, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val presenceC = remember { AnimationController(scope, if (active) 1.0 else 0.0, 240, 200) }
    val height = remember { CurvedAnimation(presenceC, Curves.easeOutCubic, Curves.easeInOut) }
    val loop = remember { AnimationController(scope, 0.0, 1800) }
    var shown by remember { mutableStateOf(active) }
    DisposableEffect(Unit) {
        presenceC.addStatusListener { if (it == AnimationStatus.Dismissed) { loop.stop(); shown = false } }
        onDispose { presenceC.dispose(); loop.dispose() }
    }
    var last by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(active) {
        if (last == null) { last = active; if (active) loop.repeat(); return@LaunchedEffect }
        last = active
        if (active) { shown = true; loop.repeat(); presenceC.forward() } else presenceC.reverse()
    }
    if (!active && !shown) return
    val color = Theme.colorScheme.primary
    val still = LocalDisableAnimations.current
    Canvas(modifier.fillMaxWidth().height(LoadingBarDefaults.extent.dp)) {
        val rise = height.value.toFloat()
        if (rise <= 0 || size.width <= 0) return@Canvas
        val fade = min(rise * 4, 1f)
        val barH = size.height * rise
        drawRect(color.copy(alpha = color.alpha * TRACK_INK * fade), size = Size(size.width, barH))
        val t = loop.value
        if (still) {
            val breath = 0.5 - 0.5 * cos(t * 2 * PI)
            drawRect(color.copy(alpha = color.alpha * fade * (0.3f + 0.5f * breath.toFloat())), size = Size(size.width, barH))
            return@Canvas
        }
        val c = color.copy(alpha = color.alpha * fade)
        fun segment(start: Double, end: Double) {
            val l = start.coerceIn(0.0, 1.0).toFloat() * size.width
            val r = end.coerceIn(0.0, 1.0).toFloat() * size.width
            if (r <= l) return
            pill(Rect(l, 0f, r, barH), c, barH / 2)
        }
        val lead = leadCurve.transform((t / 0.6).coerceIn(0.0, 1.0))
        segment(-0.35 + 1.35 * lead, 1.9 * lead)
        val trail = trailCurve.transform(((t - 0.45) / 0.55).coerceIn(0.0, 1.0))
        segment(-2 + 3.07 * trail, 1.08 * trail)
    }
}

/** A pulsing pill that holds the place of a block of a known size. */
@Composable
fun SkeletonPill(width: Float, height: Float, modifier: Modifier = Modifier) {
    val still = LocalDisableAnimations.current
    val initial = remember { (System.currentTimeMillis() % 1600).toDouble() / 1600 }
    val c = rememberRepeating(1600, initial, run = !still)
    val color = Theme.colorScheme.surfaceContainerHighest
    val w = if (width.isInfinite()) Modifier.fillMaxWidth() else Modifier.width(width.dp)
    Canvas(modifier.then(w).height(height.dp).exactSizeDp(if (width.isInfinite()) -1f else width, height).clearAndSetSemantics { }) {
        val alpha = if (still) 1f else (0.75 + 0.25 * cos(2 * PI * c.value)).toFloat()
        pill(Rect(Offset.Zero, size), color.copy(alpha = color.alpha * alpha))
    }
}

/** A pulsing bar that holds the place of one line of [style] text. */
@Composable
fun SkeletonText(width: Float, modifier: Modifier = Modifier, style: androidx.compose.ui.text.TextStyle? = null) {
    val merged = LocalTextStyle.current.merge(style)
    val fontSize = merged.fontSize.let { if (it.isSp) it.value else 14f } * textScale
    Box(modifier.width(width.dp).clearAndSetSemantics { }) {
        Text(" ", style = merged)
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            SkeletonPill(Float.POSITIVE_INFINITY, fontSize)
        }
    }
}
