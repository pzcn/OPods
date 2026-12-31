package com.prismui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.animateTween
import com.prismui.foundation.BoxShadow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val REST_THICKNESS = 6f
private const val ACTIVE_THICKNESS = 10f
private const val CROSS_AXIS_MARGIN = 2f
private const val MIN_THUMB_LENGTH = 48f
private const val BOTTOM_INSET_GAP = 8f
private const val FADE_DURATION = 250L
private const val TIME_TO_FADE = 1200L

// Every band the pointer strays sideways from where it grabbed the thumb
// halves how far the content moves per pixel of thumb travel.
private const val SCRUB_BAND_WIDTH = 48f
private val scrubRates = listOf(1f, 0.5f, 0.25f, 0.125f)

/** What a scrollbar reads and drives, in px. */
@Stable
interface ScrollbarSource {
    val offset: Float
    val maxOffset: Float
    val viewport: Float
    val isScrolling: Boolean
    fun jumpTo(px: Float)
}

/** A plain scroll's exact extent. */
fun ScrollState.asScrollbarSource(viewport: () -> Float): ScrollbarSource = object : ScrollbarSource {
    override val offset get() = value.toFloat()
    override val maxOffset get() = maxValue.toFloat()
    override val viewport get() = viewport()
    override val isScrolling get() = isScrollInProgress
    override fun jumpTo(px: Float) { dispatchRawDelta(px - value) }
}

/** A lazy list's extent, estimated from the rows it has laid out. */
fun LazyListState.asScrollbarSource(): ScrollbarSource = object : ScrollbarSource {
    private val info get() = layoutInfo
    private val average: Float
        get() = info.visibleItemsInfo.takeIf { it.isNotEmpty() }?.let { v -> v.sumOf { it.size }.toFloat() / v.size } ?: 1f
    override val offset get() = firstVisibleItemIndex * average + firstVisibleItemScrollOffset
    override val viewport get() = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
    override val maxOffset get() = max(0f, info.totalItemsCount * average - viewport)
    override val isScrolling get() = isScrollInProgress
    override fun jumpTo(px: Float) { dispatchRawDelta(px - offset) }
}

/**
 * The app's scrollbar over [content]: a thin pill at the trailing edge that
 * shows while the content scrolls and fades after, swelling under a held
 * thumb; on touch, straying sideways from where the thumb was grabbed slows
 * the scrub. [padding] keeps the track clear of bars over the content.
 */
@Composable
fun Scrollbar(
    source: ScrollbarSource,
    modifier: Modifier = Modifier,
    thumbVisibility: Boolean = false,
    padding: EdgeInsets = EdgeInsets.Zero,
    onScrub: ((Float?) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val cs = Theme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val media = mediaPadding
    val emphasis = remember { AnimationController(scope, 0.0, 120L) }
    val emphasisCurve = remember { CurvedAnimation(emphasis, Curves.easeOut) }
    val fade = remember { AnimationController(scope, if (thumbVisibility) 1.0 else 0.0, FADE_DURATION) }
    var dragging by remember { mutableStateOf(false) }
    val scrub by rememberUpdatedState(onScrub)
    DisposableEffect(Unit) { onDispose { emphasis.dispose(); fade.dispose() } }
    // Shows while scrolling, fades once it has rested a while.
    LaunchedEffect(source, thumbVisibility) {
        if (thumbVisibility) { fade.value = 1.0; return@LaunchedEffect }
        snapshotFlow { source.offset to source.isScrolling }.collect {
            if (source.maxOffset <= 0f) return@collect
            fade.forward()
        }
    }
    LaunchedEffect(source, thumbVisibility, dragging) {
        if (thumbVisibility || dragging) return@LaunchedEffect
        snapshotFlow { source.offset }.collect {
            delay(TIME_TO_FADE)
            if (!dragging) fade.reverse()
        }
    }
    val dark = cs.brightness == Brightness.Dark

    fun geometry(size: Size, density: Float): Rect? {
        val maxOffset = source.maxOffset
        if (maxOffset <= 0f) return null
        val top = (padding.top + media.top) * density
        val bottom = (padding.bottom + media.bottom) * density
        val track = size.height - top - bottom
        val viewport = source.viewport
        val total = maxOffset + viewport - (top + bottom)
        val visible = if (total > 0) ((viewport - top - bottom) / total).coerceIn(0f, 1f) else 1f
        val thumb = max(MIN_THUMB_LENGTH * density, track * visible).coerceIn(0f, track)
        val fraction = (source.offset / maxOffset).coerceIn(0f, 1f)
        val t = (REST_THICKNESS + (ACTIVE_THICKNESS - REST_THICKNESS) * emphasisCurve.value.toFloat()) * density
        val x = if (rtl) CROSS_AXIS_MARGIN * density else size.width - t - CROSS_AXIS_MARGIN * density
        val y = top + fraction * (track - thumb)
        return Rect(x, y, x + t, y + thumb)
    }

    var lastSize by remember { mutableStateOf(Size.Zero) }
    ExactBox(
        modifier
            .drawWithContent {
                drawContent()
                lastSize = size
                val r = geometry(size, density) ?: return@drawWithContent
                val t = emphasisCurve.value.toFloat()
                val color = lerp(cs.onSurface.copy(alpha = if (dark) 0.35f else 0.25f), cs.onSurface.copy(alpha = if (dark) 0.65f else 0.5f), t)
                val a = color.alpha * fade.value.toFloat()
                if (a > 0f) drawPath(AppShape.full.getOuterPath(r, density), color.copy(alpha = a))
            }
            .pointerInput(source) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val r = geometry(lastSize, density) ?: return@awaitEachGesture
                    // The thumb is grabbed only where it shows.
                    if (fade.value <= 0.0 || !r.inflate(8 * density).contains(down.position)) return@awaitEachGesture
                    down.consume()
                    dragging = true
                    emphasis.forward()
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    var rate = 1f
                    scrub?.invoke(rate)
                    val origin = down.position
                    var thumbY = r.top
                    drag(down.id) { change ->
                        val dy = change.position.y - change.previousPosition.y
                        val band = floor(abs(change.position.x - origin.x) / (SCRUB_BAND_WIDTH * density)).toInt()
                        val next = scrubRates[band.coerceIn(0, scrubRates.size - 1)]
                        if (next != rate) { rate = next; scrub?.invoke(rate) }
                        thumbY += dy * rate
                        val top = (padding.top + media.top) * density
                        val bottom = (padding.bottom + media.bottom) * density
                        val track = lastSize.height - top - bottom
                        val span = track - r.height
                        if (span > 0) source.jumpTo(((thumbY - top) / span).coerceIn(0f, 1f) * source.maxOffset)
                        change.consume()
                    }
                    dragging = false
                    emphasis.reverse()
                    scrub?.invoke(null)
                    scope.launch { delay(TIME_TO_FADE); if (!dragging && !thumbVisibility) fade.reverse() }
                }
            },
    ) { content() }
}

/** A [Scrollbar] that shows [hintBuilder]'s label beside the thumb while it is scrubbed. */
@Composable
fun FloatingScrollbar(
    source: ScrollbarSource,
    hintBuilder: (fraction: Float) -> String,
    modifier: Modifier = Modifier,
    thumbVisibility: Boolean = false,
    content: @Composable () -> Unit,
) {
    var rate by remember { mutableStateOf<Float?>(null) }
    var shown by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val opacity = animateTween(if (shown) 1.0 else 0.0, 150L)
    val bottom = bottomInset
    val media = mediaPadding
    Layout(
        modifier = modifier,
        content = {
            Scrollbar(source, thumbVisibility = thumbVisibility, onScrub = { r ->
                if (r != null) { rate = r; shown = true } else {
                    rate = null
                    scope.launch { delay(500); if (rate == null) shown = false }
                }
            }) { content() }
            if (opacity.value > 0.0 && source.maxOffset > 0f) {
                androidx.compose.foundation.layout.Box(Modifier.androidxAlpha(opacity.value.toFloat())) {
                    HintPill(hintBuilder((source.offset / source.maxOffset).coerceIn(0f, 1f)), rate)
                }
            }
        },
    ) { ms, c ->
        val main = ms[0].measure(c)
        val pill = ms.getOrNull(1)?.measure(androidx.compose.ui.unit.Constraints())
        layout(main.width, main.height) {
            main.place(0, 0)
            if (pill != null) {
                val d = density
                val hintGap = 40f * d
                val top = media.top * d
                val bot = media.bottom * d
                val track = main.height - top - bot
                val visible = (source.viewport / (source.maxOffset + source.viewport)).coerceIn(0f, 1f)
                val thumb = max(MIN_THUMB_LENGTH * d, track * visible).coerceIn(0f, track)
                val fraction = (source.offset / source.maxOffset).coerceIn(0f, 1f)
                val half = pill.height / 2f
                val limit = max(0f, main.height - (bottom + BOTTOM_INSET_GAP) * d)
                val center = (top + fraction * (track - thumb) + thumb / 2).coerceIn(half, max(half, limit - half))
                placeExact(pill, main.width - hintGap - pill.width, center - half)
            }
        }
    }
}

private fun Modifier.androidxAlpha(a: Float) = this.then(Modifier.graphicsLayer { alpha = a })

@Composable
private fun HintPill(label: String, rate: Float?) {
    val cs = Theme.colorScheme
    val style = AppTextStyle.Footnote.of(emphasized = true).copy(fontFeatureSettings = "tnum")
    ExactBox(
        Modifier.shapeDecoration(
            AppShape.full,
            SurfaceLevel.floatingOf(cs).colorOf(cs),
            listOf(BoxShadow(cs.shadow.copy(alpha = 0.12f), Offset(0f, 4f), 16f)),
        ),
    ) {
        Padded(EdgeInsets(12f, 6f, 12f, 6f)) {
            FlutterRow(spacing = 6f) {
                Text(label, style = style.copy(color = cs.onSurface))
                if (rate != null && rate < 1f) Text("${trimRate(rate)}×", style = style.copy(color = cs.onSurfaceVariant))
            }
        }
    }
}

/** As Dart prints a double: 0.5, 0.25, 0.125. */
private fun trimRate(r: Float): String = r.toString().trimEnd('0').trimEnd('.')

@Suppress("unused") private val unusedRound = 0.5f.roundToInt() + min(0, 0)
