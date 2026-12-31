package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringValue
import com.prismui.icons.Glyph
import com.prismui.icons.drawGlyph
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val REFRESH_THRESHOLD_DP = 88f
private const val REFRESH_HELD_EXTENT_DP = 72f
private const val REFRESH_ARM_DURATION = 320L
private val refreshSpring = SpringDescription.withDurationAndBounce(350)

private enum class PullPhase { Dragging, Armed, Withdrawn }

/**
 * Pull-to-refresh container that holds its leading refresh indicator open
 * under the bar (at 72 dp) until [onRefresh] completes.
 *
 * A pull past 88 dp traces [glyph] and orbits it while refreshing, or raises
 * the page indicator shapes when [glyph] is null.
 */
@Composable
fun RefreshScrollView(
    onRefresh: (suspend () -> Unit)?,
    modifier: Modifier = Modifier,
    topPadding: Float = contentTopPadding,
    onArmed: (() -> Unit)? = null,
    refreshing: Boolean = false,
    label: String? = null,
    refreshingLabel: String? = null,
    glyph: Glyph? = null,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val enabled = onRefresh != null
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val currentOnArmed by rememberUpdatedState(onArmed)
    val currentRefreshing by rememberUpdatedState(refreshing)

    var holding by remember { mutableStateOf(false) }
    var pullPhase by remember { mutableStateOf<PullPhase?>(null) }
    var pullDp by remember { mutableFloatStateOf(0f) }
    val heldExtent = remember { SpringValue(scope, 0.0) }
    val settlePull = remember { SpringValue(scope, 0.0) }

    DisposableEffect(Unit) {
        onDispose { heldExtent.dispose(); settlePull.dispose() }
    }

    val disableAnimations = LocalDisableAnimations.current
    LaunchedEffect(holding, disableAnimations) {
        val target = if (holding) REFRESH_HELD_EXTENT_DP.toDouble() else 0.0
        if (disableAnimations) heldExtent.jumpTo(target) else heldExtent.springTo(target, refreshSpring)
    }

    fun triggerRefresh(fromSemantics: Boolean = false) {
        val fn = currentOnRefresh ?: return
        if (currentRefreshing || holding) return
        if (fromSemantics) currentOnArmed?.invoke()
        holding = true
        scope.launch {
            try {
                fn()
            } finally {
                holding = false
            }
        }
    }

    val connection = remember(enabled, density) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!enabled || source != NestedScrollSource.UserInput) return Offset.Zero
                if (pullDp > 0f && available.y < 0f) {
                    val deltaDp = available.y / density
                    val next = max(0f, pullDp + deltaDp)
                    val consumed = (next - pullDp) * density
                    pullDp = next
                    settlePull.jumpTo(next.toDouble())
                    if (pullPhase == PullPhase.Armed && pullDp < REFRESH_THRESHOLD_DP) {
                        pullPhase = PullPhase.Withdrawn
                    }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (!enabled || source != NestedScrollSource.UserInput) return Offset.Zero
                if (available.y > 0f && !currentRefreshing && !holding) {
                    if (pullPhase == null) pullPhase = PullPhase.Dragging
                    // Rubber-band resistance on overscroll pull.
                    val deltaDp = (available.y / density) * 0.5f
                    pullDp = (pullDp + deltaDp).coerceAtMost(REFRESH_THRESHOLD_DP * 1.6f)
                    settlePull.jumpTo(pullDp.toDouble())
                    if (pullDp >= REFRESH_THRESHOLD_DP) {
                        if (pullPhase == PullPhase.Dragging) currentOnArmed?.invoke()
                        pullPhase = PullPhase.Armed
                    }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pullPhase != null || pullDp > 0f) {
                    val submit = pullPhase == PullPhase.Armed
                    pullPhase = null
                    pullDp = 0f
                    if (disableAnimations) settlePull.jumpTo(0.0) else settlePull.springTo(0.0, refreshSpring)
                    if (submit) triggerRefresh()
                }
                return Velocity.Zero
            }
        }
    }

    val visible = holding || !refreshing
    val indicatorHeight = (heldExtent.value + settlePull.value).toFloat().coerceAtLeast(0f)
    val progress = (indicatorHeight / REFRESH_THRESHOLD_DP).coerceIn(0f, 1f)
    val effectiveLabel = if (holding) refreshingLabel ?: label else label

    val sem = if (enabled && label != null) {
        Modifier.semantics {
            customActions = listOf(CustomAccessibilityAction(label) { triggerRefresh(fromSemantics = true); true })
        }
    } else Modifier

    Box(modifier.fillMaxSize().then(sem).nestedScroll(connection)) {
        Box(Modifier.fillMaxSize().graphicsLayer { translationY = indicatorHeight * density }) {
            content()
        }
        if (enabled && visible && indicatorHeight > 0.5f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = topPadding.dp)
                    .height(indicatorHeight.dp)
                    .clipToBounds()
                    .semantics {
                        if (effectiveLabel != null) contentDescription = effectiveLabel
                        if (holding) liveRegion = LiveRegionMode.Polite
                    },
                contentAlignment = Alignment.Center,
            ) {
                RefreshIndicator(glyph = glyph, progress = progress, held = holding)
            }
        }
    }
}

@Composable
fun RefreshIndicator(glyph: Glyph?, progress: Float, held: Boolean) {
    val cs = Theme.colorScheme
    val still = LocalDisableAnimations.current
    val scope = rememberCoroutineScope()
    val motion = remember { AnimationController(scope, 0.0, REFRESH_ARM_DURATION) }
    DisposableEffect(Unit) { onDispose { motion.dispose() } }
    val armed = !held && progress >= 1f

    LaunchedEffect(held, armed, still, glyph) {
        when {
            still -> motion.value = 1.0
            held -> {
                motion.value = 1.0
                motion.durationMillis = ActivityIndicatorDefaults.pageLoop
                motion.repeat()
            }
            armed -> {
                motion.durationMillis = REFRESH_ARM_DURATION
                motion.forward(from = if (glyph == null) null else 0.0)
            }
            motion.isAnimating -> motion.value = 1.0
        }
    }

    if (glyph == null) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            ActivityIndicator(
                page = true,
                color = if (held || armed) cs.primary else cs.onSurfaceVariant,
                refresh = RefreshIndicatorMotion(motion = motion, pull = if (held) null else progress),
            )
        }
        return
    }

    val pull = !held && !armed
    val pathMeasures = remember(glyph) {
        glyph.shapes.map { shape -> PathMeasure().apply { setPath(shape.path, false) } }
    }
    Canvas(Modifier.size(40.dp)) {
        val t = motion.value.toFloat()
        val color = if (pull) cs.onSurfaceVariant else cs.primary
        val stroke = Stroke(width = Glyph.STROKE_WIDTH, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val s = min(28f * density, size.minDimension) / Glyph.SIZE
        translate(size.width / 2, size.height / 2) {
            scale(s, s, Offset.Zero) {
                if (pull) {
                    translate(-12f, -12f) {
                        for (shape in glyph.shapes) {
                            drawPath(shape.path, color.copy(alpha = color.alpha * 0.11f), style = stroke)
                        }
                        val segment = Path()
                        for (pm in pathMeasures) {
                            segment.reset()
                            pm.getSegment(0f, pm.length * progress, segment, true)
                            drawPath(segment, color, style = stroke)
                        }
                    }
                } else {
                    val pulse = if (held) 1f else sin(PI * min(1f, t * 1.6f)).toFloat()
                    val angleDeg = if (held) t * 360f else 0f
                    val radius = 13f + pulse
                    val arcStroke = Stroke(width = 1.15f, cap = StrokeCap.Round)
                    val arcColor = color.copy(alpha = color.alpha * pulse * 0.55f)
                    val sweepDeg = (0.7 * 180.0 / PI).toFloat()
                    val halfSweep = sweepDeg / 2f
                    val topLeft = Offset(-radius, -radius)
                    val arcSize = Size(radius * 2, radius * 2)
                    drawArc(arcColor, angleDeg - halfSweep, sweepDeg, false, topLeft, arcSize, style = arcStroke)
                    drawArc(arcColor, angleDeg + 180f - halfSweep, sweepDeg, false, topLeft, arcSize, style = arcStroke)
                }
            }
        }
        if (!pull) {
            val pulse = if (held) 1f else sin(PI * min(1f, t * 1.6f)).toFloat()
            val popScale = 1f + if (held) 0f else 0.1f * pulse
            val glyphPx = min(28f * density, size.minDimension) * popScale
            val left = (size.width - glyphPx) / 2f
            val top = (size.height - glyphPx) / 2f
            inset(left, top, left, top) {
                drawGlyph(glyph, fill = if (held) 1f else min(1f, t * 5f), color = color)
            }
        }
    }
}
