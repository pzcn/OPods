package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * How a [Slider] looks. It paints in dp coordinates: the box the slider laid
 * out at, how far along the thumb is (0..1 in reading direction) and how active.
 */
abstract class SliderShape {
    abstract val height: Float

    /** How far from either end of the box the thumb's center stops. */
    abstract val thumbInset: Float

    abstract fun DrawScope.paint(
        size: Size,
        value: Float,
        activation: Float,
        enabled: Boolean,
        divisions: Int?,
        rtl: Boolean,
    )
}

class GappedSliderShape(private val colors: ColorScheme) : SliderShape() {
    private val trackHeight = 16f
    private val thumbHeight = 44f
    private val restWidth = 4f
    private val activeWidth = 2f
    private val gap = 6f
    private val outer = trackHeight / 2
    private val inner = 2f
    private val tickRadius = 2f

    override val height get() = thumbHeight
    override val thumbInset get() = restWidth / 2

    private fun DrawScope.track(rect: Rect, color: androidx.compose.ui.graphics.Color, roundsLeft: Boolean, roundsRight: Boolean) {
        if (rect.width <= 0f) return
        val l = if (roundsLeft) outer else inner
        val r = if (roundsRight) outer else inner
        val d = density
        val px = Rect(rect.left * d, rect.top * d, rect.right * d, rect.bottom * d)
        drawPath(roundedSuperellipsePath(px, CornerRadii.only(l * d, r * d, r * d, l * d)), color)
    }

    override fun DrawScope.paint(size: Size, value: Float, activation: Float, enabled: Boolean, divisions: Int?, rtl: Boolean) {
        val ltr = !rtl
        val top = (size.height - trackHeight) / 2
        val bottom = top + trackHeight
        val travel = size.width - thumbInset * 2
        val x = thumbInset + travel * (if (ltr) value else 1 - value)
        val active = if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f)
        val inactive = if (enabled) colors.secondaryContainer else colors.onSurface.copy(alpha = 0.12f)
        val (leftColor, rightColor) = if (ltr) active to inactive else inactive to active
        val thumbWidth = restWidth + (activeWidth - restWidth) * activation
        val leftEnd = x - thumbWidth / 2 - gap
        val rightStart = x + thumbWidth / 2 + gap
        track(Rect(0f, top, leftEnd, bottom), leftColor, roundsLeft = true, roundsRight = false)
        track(Rect(rightStart, top, size.width, bottom), rightColor, roundsLeft = false, roundsRight = true)
        val d = density
        if (divisions != null && divisions > 0) {
            val activeTick = if (enabled) colors.onPrimary else colors.onInverseSurface
            val inactiveTick = if (enabled) colors.onSecondaryContainer else colors.onSurface
            for (i in 0..divisions) {
                val tickX = thumbInset + travel * (i.toFloat() / divisions)
                if (tickX > leftEnd - tickRadius && tickX < rightStart + tickRadius) continue
                val isLeft = tickX < x
                drawCircle(if (isLeft == ltr) activeTick else inactiveTick, tickRadius * d, Offset(tickX * d, size.height / 2 * d))
            }
        }
        val thumb = Rect(Offset(x * d, size.height / 2 * d), 0f).let {
            Rect((x - thumbWidth / 2) * d, (size.height / 2 - thumbHeight / 2) * d, (x + thumbWidth / 2) * d, (size.height / 2 + thumbHeight / 2) * d)
        }
        drawPath(
            roundedSuperellipsePath(thumb, CornerRadii.all(AppCorner.full * d)),
            if (enabled) colors.primary else colors.onSurface.copy(alpha = 0.38f),
        )
    }
}

private const val ACTIVATION_DURATION = 100L
private const val LABEL_PADDING = 8f
private const val LABEL_HEIGHT = 32f
private const val LABEL_GAP = 10f

/** A value along a track, dragged or tapped to, or moved with the arrow keys. */
@Composable
fun Slider(
    value: Float,
    onChanged: ((Float) -> Unit)?,
    modifier: Modifier = Modifier,
    onChangeEnd: ((Float) -> Unit)? = null,
    min: Float = 0f,
    max: Float = 1f,
    divisions: Int? = null,
    /** Shown over the thumb while it moves (with divisions). */
    label: String? = null,
    shape: SliderShape? = null,
) {
    val scope = rememberCoroutineScope()
    val activation = remember { AnimationController(scope, durationMillis = ACTIVATION_DURATION) }
    DisposableEffect(Unit) { onDispose { activation.dispose() } }
    val cs = Theme.colorScheme
    val sh = shape ?: remember(cs) { GappedSliderShape(cs) }
    val enabled = onChanged != null
    val range = max - min
    val normalized = if (range == 0f) 0f else ((value - min) / range).coerceIn(0f, 1f)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentValue by rememberUpdatedState(value)
    val currentOnChanged by rememberUpdatedState(onChanged)
    val currentOnEnd by rememberUpdatedState(onChangeEnd)
    var dragValue by remember { mutableStateOf<Float?>(null) }

    fun snapped(n: Float): Float {
        val c = n.coerceIn(0f, 1f)
        val f = if (divisions == null) c else (c * divisions).roundToInt().toFloat() / divisions
        return min + f * range
    }
    fun set(n: Float) {
        val v = snapped(n)
        dragValue = v
        if (v != currentValue) currentOnChanged?.invoke(v)
    }
    fun normalizedAt(x: Float, width: Float, inset: Float): Float {
        val extent = width - inset * 2
        if (extent <= 0) return 0f
        val t = (x - inset) / extent
        return if (rtl) 1 - t else t
    }
    fun start(x: Float, width: Float) { activation.forward(); set(normalizedAt(x, width, sh.thumbInset)) }
    fun end() {
        activation.reverse()
        val v = dragValue
        dragValue = null
        if (v != null) currentOnEnd?.invoke(v)
    }
    fun adjust(direction: Int) {
        if (!enabled) return
        val step = 1f / (divisions ?: 10)
        val v = snapped(normalized + step * direction)
        if (v != currentValue) { currentOnChanged?.invoke(v); currentOnEnd?.invoke(v) }
    }

    val slop = LocalViewConfiguration.current.touchSlop
    val gestures = if (!enabled) Modifier else Modifier.pointerInput(rtl, sh) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            val widthDp = size.width / density
            fun dpX(px: Float) = px / density
            var started = false
            val timer: Job = scope.launch { delay(100); started = true; start(dpX(down.position.x), widthDp) }
            var dragging = false
            var acc = 0f
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Main)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) {
                    timer.cancel()
                    if (!dragging && !started) start(dpX(down.position.x), widthDp)
                    end()
                    return@awaitEachGesture
                }
                if (!dragging) {
                    acc = c.position.x - down.position.x
                    if (abs(acc) > slop) {
                        timer.cancel()
                        if (started) end()
                        dragging = true
                        start(dpX(down.position.x), widthDp)
                    }
                }
                if (dragging) {
                    c.consume()
                    set(normalizedAt(dpX(c.position.x), widthDp, sh.thumbInset))
                }
            }
            timer.cancel()
            if (started || dragging) end()
        }
    }

    val measurer = rememberTextMeasurer()
    val labelStyle: TextStyle = AppTextStyle.Subheadline.of(emphasized = true).copy(color = cs.onInverseSurface)
    val labelColor = cs.inverseSurface
    val step = 1f / (divisions ?: 10)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(sh.height.dp)
            .exactSizeDp(heightDp = sh.height)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(normalized, 0f..1f)
                stateDescription = "${(normalized * 100).roundToInt()}%"
                if (!enabled) disabled()
                if (enabled) setProgress { target -> set(target); end(); true }
            }
            .then(gestures)
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionRight -> { adjust(if (rtl) -1 else 1); true }
                    Key.DirectionLeft -> { adjust(if (rtl) 1 else -1); true }
                    else -> false
                }
            }
            .focusable(enabled),
    ) {
        val d = density
        val sizeDp = Size(size.width / d, size.height / d)
        val act = activation.fvalue
        with(sh) { paint(sizeDp, normalized, act, enabled, divisions, rtl) }
        val lbl = if (divisions == null) null else label
        if (lbl != null && act > 0f) {
            val layout = measurer.measure(lbl, labelStyle)
            val inset = sh.thumbInset
            val t = if (!rtl) normalized else 1 - normalized
            val x = inset + (sizeDp.width - inset * 2) * t
            val w = layout.size.width / d + LABEL_PADDING * 2
            val rect = Rect(x - w / 2, -LABEL_GAP - LABEL_HEIGHT, x + w / 2, -LABEL_GAP)
            scale(act, act, Offset(rect.center.x * d, rect.bottom * d)) {
                val px = Rect(rect.left * d, rect.top * d, rect.right * d, rect.bottom * d)
                drawPath(roundedSuperellipsePath(px, CornerRadii.all(AppCorner.md * d)), labelColor)
                drawText(layout, topLeft = Offset((rect.left + LABEL_PADDING) * d, rect.center.y * d - layout.size.height / 2f))
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = step + CornerRadius.Zero.x
}
