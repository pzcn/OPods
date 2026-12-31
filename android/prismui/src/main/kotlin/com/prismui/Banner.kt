package com.prismui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringSimulation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

// iOS 27's notification banner as the simulator showed it in the foreground.
private const val ACTION_MIN_DURATION = 6000L
private const val QUEUED_HOLD = 3150L
private const val MAX_BUFFERED = 8
private const val STACKED_MAX_VISIBLE = 3
private const val BANNER_GAP = 8f
private const val BANNER_INSET = 8f
private const val BANNER_MAX_WIDTH = 556f
private const val BANNER_MIN_HEIGHT = 52f
private val dropSpring = SpringDescription(mass = 1.0, stiffness = 256.0, damping = 27.2)
private const val EXIT_DURATION = 170L
private const val DISMISS_VELOCITY = 700.0
private const val DISMISS_FRACTION = 0.5
private const val PULL_EXTENT = 40.0
private const val PULL_COEFFICIENT = 0.55

enum class BannerLevel {
    Info, Success, Warning, Error;

    val durationMillis: Long
        get() = when (this) {
            Info, Success -> 3000L
            Warning -> 5000L
            Error -> 6000L
        }

    /** The banner's fill, or null for the plain surface or glass. */
    fun fillOf(cs: ColorScheme) = when (this) {
        Info -> null
        Success -> cs.successContainer
        Warning -> cs.warningContainer
        Error -> cs.errorContainer
    }

    fun contentOf(cs: ColorScheme) = when (this) {
        Info -> cs.onSurface
        Success -> cs.onSuccessContainer
        Warning -> cs.onWarningContainer
        Error -> cs.onErrorContainer
    }
}

@Immutable
internal class BannerMessage(val id: Int, val text: String, val level: BannerLevel, val onTap: (() -> Unit)?) {
    val durationMillis: Long
        get() {
            val d = level.durationMillis
            return if (onTap == null || d >= ACTION_MIN_DURATION) d else ACTION_MIN_DURATION
        }

    fun repeats(other: BannerMessage) = text == other.text && level == other.level
}

@Immutable
internal class BannerEntry(val message: BannerMessage, val visible: Boolean) {
    val id get() = message.id
}

/** Shows banners; found with [LocalBannerHost]. */
class BannerHostState internal constructor(private val scope: CoroutineScope) {
    internal var stacked = false
    internal var entries by mutableStateOf<List<BannerEntry>>(emptyList())
        private set
    private val buffer = ArrayDeque<BannerMessage>()
    private val hideTimers = HashMap<Int, Job>()
    private val holdTimers = HashMap<Int, Job>()
    private val held = HashSet<Int>()
    private var nextId = 0
    private var draggingId: Int? = null

    private val visibleEntries get() = entries.filter { it.visible }

    /** A banner with [onTap] runs it when tapped, as an iOS notification opens what it tells of. */
    fun show(text: String, level: BannerLevel = BannerLevel.Info, onTap: (() -> Unit)? = null) {
        if (text.isEmpty()) return
        val message = BannerMessage(nextId++, text, level, onTap)
        if (merge(message)) return
        buffer.addLast(message)
        trimBuffer()
        processQueue()
    }

    private fun merge(message: BannerMessage): Boolean {
        val index = entries.indexOfFirst { it.visible && it.message.repeats(message) }
        if (index != -1) {
            val merged = BannerMessage(entries[index].id, message.text, message.level, message.onTap)
            entries = entries.toMutableList().also { it[index] = BannerEntry(merged, true) }
            startTimers(merged)
            return true
        }
        return buffer.any { it.repeats(message) }
    }

    private fun trimBuffer() {
        while (buffer.size > MAX_BUFFERED) {
            val dropped = buffer.firstOrNull { it.level != BannerLevel.Error } ?: buffer.first()
            buffer.remove(dropped)
        }
    }

    internal fun processQueue() {
        if (draggingId != null) return
        val maxVisible = if (stacked) STACKED_MAX_VISIBLE else 1
        while (buffer.isNotEmpty()) {
            val visible = visibleEntries
            if (visible.size >= maxVisible) {
                val oldest = visible.last()
                if (oldest.id in held && oldest.message.onTap == null) {
                    hide(oldest.id)
                    continue
                }
                return
            }
            // A lone banner's successor waits until it has risen off the screen.
            if (!stacked && entries.isNotEmpty()) return
            val next = buffer.firstOrNull { it.level == BannerLevel.Error } ?: buffer.first()
            buffer.remove(next)
            entries = listOf(BannerEntry(next, true)) + entries
            startTimers(next)
        }
    }

    private fun startTimers(message: BannerMessage) {
        val id = message.id
        cancelTimersOf(id)
        if (draggingId != null) return
        holdTimers[id] = scope.launch {
            delay(QUEUED_HOLD)
            holdTimers.remove(id)
            held.add(id)
            processQueue()
        }
        hideTimers[id] = scope.launch {
            delay(message.durationMillis)
            hideTimers.remove(id)
            hide(id)
        }
    }

    private fun cancelTimersOf(id: Int) {
        hideTimers.remove(id)?.cancel()
        holdTimers.remove(id)?.cancel()
        held.remove(id)
    }

    internal fun cancelTimers() {
        (hideTimers.values + holdTimers.values).forEach { it.cancel() }
        hideTimers.clear()
        holdTimers.clear()
        held.clear()
    }

    private fun hide(id: Int) {
        val index = entries.indexOfFirst { it.id == id }
        if (index == -1 || !entries[index].visible) return
        cancelTimersOf(id)
        entries = entries.toMutableList().also { it[index] = BannerEntry(it[index].message, false) }
        processQueue()
    }

    internal fun dismiss(id: Int) {
        if (draggingId == id) {
            draggingId = null
            resumeTimers()
        }
        buffer.removeAll { it.id == id }
        hide(id)
    }

    internal fun setDragging(id: Int, dragging: Boolean) {
        if (dragging) {
            if (draggingId == id) return
            draggingId = id
            cancelTimers()
            return
        }
        if (draggingId != id) return
        draggingId = null
        resumeTimers()
        processQueue()
    }

    private fun resumeTimers() {
        for (e in visibleEntries) startTimers(e.message)
    }

    internal fun remove(id: Int) {
        if (entries.none { it.id == id }) return
        entries = entries.filter { it.id != id }
        processQueue()
    }
}

/** The nearest [BannerHost]'s state (BannerHost.maybeOf). */
val LocalBannerHost = staticCompositionLocalOf<BannerHostState?> { null }

/**
 * Shows banners over [content]: one at a time when not [stacked], as iOS
 * does, else a column of up to three. Once every slot is taken, the oldest
 * banner leaves when it has shown for a while and the next drops in.
 *
 * [topInset] is what the app keeps clear below the safe area at the top.
 */
@Composable
fun BannerHost(stacked: Boolean, topInset: Float, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val state = remember { BannerHostState(scope) }
    state.stacked = stacked
    DisposableEffect(state) { onDispose { state.cancelTimers() } }
    val top = max(mediaPadding.top + topInset, BANNER_INSET)
    CompositionLocalProvider(LocalBannerHost provides state) {
        Layout(
            modifier = modifier,
            content = {
                content()
                for (entry in state.entries) key(entry.id) {
                    val message = entry.message
                    val onTap = message.onTap
                    BannerItem(
                        visible = entry.visible,
                        stacked = stacked,
                        level = message.level,
                        top = top,
                        onHidden = { state.remove(entry.id) },
                        onDismiss = { state.dismiss(entry.id) },
                        onTap = if (onTap == null) null else ({ state.dismiss(entry.id); onTap() }),
                        onDragging = { state.setDragging(entry.id, it) },
                    ) { BannerContent(message) }
                }
            },
        ) { measurables, c ->
            val child = measurables.first().measure(c)
            val areaW = if (c.hasBoundedWidth) c.maxWidth else child.width
            val areaH = if (c.hasBoundedHeight) c.maxHeight else child.height
            val width = ((areaW - BANNER_INSET * 2 * density).coerceIn(0f, BANNER_MAX_WIDTH * density))
            val wPx = width.roundToInt()
            val banners = measurables.drop(1).map { it.measure(Constraints(wPx, wPx, 0, Constraints.Infinity)) }
            layout(areaW, areaH) {
                child.place(0, 0)
                val left = (areaW - width) / 2
                // A stacked column hangs from the top; each item opens its own slot.
                var y = if (stacked) top * density else 0f
                for (b in banners) {
                    placeExact(b, left, y)
                    if (stacked) y += b.exactHeight(b.height)
                }
            }
        }
    }
}

/**
 * Drops straight in from above the screen and rises straight back out, or in
 * a [stacked] column drops into a slot it opens and fades as it closes it.
 */
@Composable
private fun BannerItem(
    visible: Boolean,
    stacked: Boolean,
    level: BannerLevel,
    top: Float,
    onHidden: () -> Unit,
    onDismiss: () -> Unit,
    onTap: (() -> Unit)?,
    onDragging: (Boolean) -> Unit,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val drop = remember { AnimationController(scope, 0.0, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY) }
    val drag = remember { AnimationController(scope, 0.0, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY) }
    val fade = remember { AnimationController(scope, 1.0, EXIT_DURATION) }
    val hidden by rememberUpdatedState(onHidden)
    val dismiss by rememberUpdatedState(onDismiss)
    val dragging by rememberUpdatedState(onDragging)
    val isVisible by rememberUpdatedState(visible)
    val topNow by rememberUpdatedState(top)
    var heightPx by remember { mutableStateOf(-1f) }
    DisposableEffect(Unit) {
        onDispose { drop.dispose(); drag.dispose(); fade.dispose() }
    }

    fun settle(c: AnimationController, from: Double, to: Double, velocity: Double = 0.0) {
        val f = c.animateWith(SpringSimulation(dropSpring, from, to, velocity))
        scope.launch { if (f.await()) c.value = to }
    }

    val started = remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (visible) settle(drop, 0.0, 1.0) else hidden()
        started.value = true
    }
    var wasVisible by remember { mutableStateOf(visible) }
    if (wasVisible != visible) {
        wasVisible = visible
        if (!visible) LaunchedEffect(Unit) {
            drag.stop()
            if (stacked) fade.animateBack(0.0, curve = Curves.easeIn)
            drop.animateTo(0.0, EXIT_DURATION, Curves.easeIn).await()
            hidden()
        }
    }

    val density = androidx.compose.ui.platform.LocalDensity.current.density
    var isDragging = remember { booleanArrayOf(false) }
    var pull = remember { doubleArrayOf(0.0) }

    fun dragEnd(velocity: Double) {
        if (!isDragging[0]) return
        isDragging[0] = false
        val offset = drag.value
        val h = if (heightPx >= 0) heightPx / density else BANNER_MIN_HEIGHT
        if (velocity <= -DISMISS_VELOCITY || offset <= -(topNow + h) * DISMISS_FRACTION) {
            dismiss()
            return
        }
        dragging(false)
        settle(drag, offset, 0.0, velocity)
    }

    val gestures = Modifier
        .pointerInput(onTap) { if (onTap != null) detectTapGestures { if (isVisible) onTap() } }
        .pointerInput(Unit) {
            val tracker = VelocityTracker()
            detectVerticalDragGestures(
                onDragStart = {
                    tracker.resetTracking()
                    if (isVisible) {
                        isDragging[0] = true
                        pull[0] = drag.value
                        drag.stop()
                        dragging(true)
                    }
                },
                onDragEnd = { dragEnd((tracker.calculateVelocity().y / density).toDouble()) },
                onDragCancel = { dragEnd(0.0) },
            ) { change, dy ->
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!isDragging[0]) return@detectVerticalDragGestures
                pull[0] += dy / density
                val p = pull[0]
                drag.value = if (p <= 0) p else PULL_EXTENT * (1 - 1 / (PULL_COEFFICIENT * p / PULL_EXTENT + 1))
            }
        }

    val surface = @Composable {
        BannerSurface(level, gestures) { content() }
    }

    if (stacked) {
        // Align(heightFactor: drop) over the banner and its gap, carried by the drag.
        Layout(
            content = {
                Box(Modifier.graphicsLayer { alpha = fade.fvalue }) {
                    Padded(EdgeInsets(bottom = BANNER_GAP)) { surface() }
                }
            },
        ) { ms, c ->
            val p = ms.first().measure(c)
            val h = p.exactHeight(p.height)
            heightPx = h - BANNER_GAP * density
            val slot = h * max(0.0, drop.value).toFloat()
            layout(p.width, slot.roundToInt()) {
                val y = (if (isVisible) slot - h else 0f) + (drag.value * density).toFloat()
                placeExact(p, 0f, y)
            }
        }
    } else {
        Layout(content = { surface() }) { ms, c ->
            val p = ms.first().measure(c)
            val h = p.exactHeight(p.height)
            heightPx = h
            val d = drop.value.toFloat()
            // Lerps the top from a banner's height above the screen to its rest.
            val y = (topNow * d + drag.value.toFloat()) * density + (d - 1) * h
            layout(p.width, 0) { placeExact(p, 0f, y) }
        }
    }
}

@Composable
private fun BannerSurface(level: BannerLevel, modifier: Modifier, content: @Composable () -> Unit) {
    val cs = Theme.colorScheme
    val surface = SurfaceLevel.floatingOf(cs)
    val fill = level.fillOf(cs)
    if (LocalLiquidGlass.current.enabled) {
        LiquidGlass(
            LiquidGlassStyle.banner(cs, fill),
            modifier,
            borderRadius = com.prismui.foundation.CornerRadii.all(AppCorner.xl),
            shadows = listOf(com.prismui.foundation.BoxShadow(cs.shadow.copy(alpha = 0.04f), Offset(0f, 2f), 10f)),
        ) { SurfaceScope(surface) { content() } }
        return
    }
    Surface(
        modifier = modifier,
        color = fill ?: surface.colorOf(cs),
        shadowColor = cs.shadow.copy(alpha = 0.6f),
        elevation = 3f,
        shape = AppShape.xl,
    ) {
        SurfaceScope(surface) { content() }
    }
}

@Composable
private fun BannerContent(message: BannerMessage) {
    // Padding(18, 12) → Align(centerStart) inside a 52 min height.
    val exact = remember { ExactSize() }
    Layout(
        modifier = Modifier.exactSize(exact),
        content = {
            Text(
                message.text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = AppTextStyle.Subheadline.of(emphasized = true).copy(color = message.level.contentOf(Theme.colorScheme)),
            )
        },
    ) { ms, c ->
        val padH = 18 * density
        val padV = 12 * density
        val inner = Constraints(0, max(0, c.maxWidth - (padH * 2).roundToInt()), 0, Constraints.Infinity)
        val p = ms.first().measure(inner)
        val th = p.exactHeight(p.height)
        val h = max(th + padV * 2, BANNER_MIN_HEIGHT * density)
        val w = c.maxWidth
        exact.width = w.toFloat()
        exact.height = h
        layout(w, h.roundToInt()) {
            placeExact(p, padH, padV + (h - padV * 2 - th) / 2)
        }
    }
}
