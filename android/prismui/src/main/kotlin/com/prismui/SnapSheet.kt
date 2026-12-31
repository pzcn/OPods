package com.prismui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import com.prismui.animation.AnimationStatus
import com.prismui.animation.Simulation
import com.prismui.animation.Tolerance
import com.prismui.animation.nearZero
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import com.prismui.navigation.NavigatorState
import com.prismui.navigation.Route
import com.prismui.navigation.displayRadius
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/** The heights a snap sheet rests at, as a fraction of the space it gets. */
val snapSheetDetents = listOf(9.0 / 16, 0.9)

/** A sheet shrinks back about its top behind a sheet that rises over it, and shows this much of itself above it. */
const val stackedSheetPeek = 10.0
const val stackedSheetScale = 0.9204
private const val SHEET_CORNER = 38f
const val sheetFloatInset = 8.0

/** UIKit's presentation spring, mass 3 and stiffness 1000, run critically damped. */
private const val STIFFNESS = sheetSpringStiffness
private val OMEGA = sqrt(STIFFNESS)

/** A sheet thrown at its detent overshoots it slightly on iOS. */
private const val THROWN_RATIO = 0.8
private const val FULL_THROW = 0.3
private const val HARDEST_THROW = 0.75

/** UIScrollView.DecelerationRate.fast, which iOS projects a release with. */
private const val PROJECTION_TIME = 0.99 / (1 - 0.99) / 1000

/** UIKit's rubber band past the tallest detent, read from iOS 27. */
private const val RUBBER_BAND_EXTENT = 100.0
private const val RUBBER_BAND_COEFFICIENT = 0.55

private val settleTolerance = Tolerance(distance = 0.5, velocity = 10.0)
private const val PEAK_EASE = 120.0

/** [settleTolerance] for a sheet about 500 pixels tall, in UIKit's 0.5 s. */
private val presentationTolerance = Tolerance(distance = 0.001, velocity = 0.02)
private const val STACKED_SCRIM_SHARE = 0.6f

/** iOS lifts a floating medium sheet to the large frame with the keyboard. */
private const val KEYBOARD_UNFLOAT = 120.0
private const val PRECISION = 1e-10

/**
 * A foot rounder than a square display's corners would show beside it;
 * where the platform reports no corners, a floating foot matches the top.
 */
fun floatingSheetRadius(display: CornerRadii?, float: Float): CornerRadii {
    val c = display ?: CornerRadii.ZERO
    fun top(r: Float) = if (r > 0) min(r, SHEET_CORNER) else AppCorner.xxl
    fun foot(r: Float): Float {
        val a = min(r, SHEET_CORNER)
        val b = if (r > 0) SHEET_CORNER else AppCorner.xxl
        return a + (b - a) * float
    }
    return CornerRadii.only(top(c.topLeft.x), top(c.topRight.x), foot(c.bottomRight.x), foot(c.bottomLeft.x))
}

/** The corners the sheet the content is in shows now. */
val LocalSheetCorners = compositionLocalOf<State<CornerRadii>?> { null }

private class Launch(val velocity: Double, val ratio: Double)

/** A throw away from the target is dropped, as UIKit drops it. */
private fun launch(distance: Double, velocity: Double, overshoots: Boolean): Launch {
    if (distance == 0.0 || velocity == 0.0 || velocity.sign != distance.sign) return Launch(0.0, 1.0)
    val reach = OMEGA * abs(distance)
    val strength = abs(velocity) / reach
    if (!overshoots) return Launch(velocity.sign * min(strength, 1.0) * reach, 1.0)
    return Launch(
        velocity.sign * min(strength, HARDEST_THROW) * reach,
        1 - (1 - THROWN_RATIO) * min(strength / FULL_THROW, 1.0),
    )
}

/** max(x, 0) with its corner rounded over [-width, width], never below it. */
private fun rounded(x: Double, width: Double): Double {
    if (x >= width) return x
    if (x <= -width) return 0.0
    val reach = x + width
    return reach * reach / (4 * width)
}

private fun sheetRubberBand(overshoot: Double, extent: Double): Double {
    if (overshoot <= 0 || extent <= 0) return 0.0
    return (1 - 1 / (overshoot * RUBBER_BAND_COEFFICIENT / extent + 1)) * extent
}

private fun overshootOf(stretch: Double, extent: Double): Double {
    if (stretch <= 0 || extent <= 0) return 0.0
    val reach = min(stretch, extent * 0.99)
    return extent / RUBBER_BAND_COEFFICIENT * reach / (extent - reach)
}

/** The sheet's spring, solved by the damping ratio rather than a discriminant rounding picks. */
private class SheetSpring(from: Double, val to: Double, private val v0: Double, val ratio: Double, tolerance: Tolerance) : Simulation(tolerance) {
    private val start = from - to
    private val damped = OMEGA * sqrt(max(0.0, 1 - ratio * ratio))

    private fun offset(t: Double): Double {
        if (ratio >= 1) return (start + (v0 + OMEGA * start) * t) * exp(-OMEGA * t)
        val s = (v0 + ratio * OMEGA * start) / damped
        return exp(-ratio * OMEGA * t) * (start * cos(damped * t) + s * sin(damped * t))
    }

    /** Lands exactly on [to], which a controller would otherwise stop a tolerance short of. */
    override fun x(time: Double) = if (isDone(time)) to else to + offset(time)

    override fun dx(time: Double): Double {
        if (ratio >= 1) return (v0 - OMEGA * (v0 + OMEGA * start) * time) * exp(-OMEGA * time)
        val s = (v0 + ratio * OMEGA * start) / damped
        val decay = ratio * OMEGA
        return exp(-decay * time) * ((s * damped - decay * start) * cos(damped * time) - (start * damped + decay * s) * sin(damped * time))
    }

    override fun isDone(time: Double) = nearZero(offset(time), tolerance.distance) && nearZero(dx(time), tolerance.velocity)
}

/** Receives the sheet's scrolling, or null where the content keeps its own. */
typealias SnapSheetBuilder = @Composable (scroll: SheetScroll?) -> Unit

/** A bottom sheet the reader drags between [detents]; tapping outside or dragging it down closes it. */
class SnapSheetRoute<T>(
    val builder: SnapSheetBuilder,
    val sheetBarrierColor: Color,
    val detents: List<Double> = snapSheetDetents,
    val fitsContent: Boolean = false,
) : Route<T>() {
    override val opaque = false
    override val barrierDismissible = true
    override val transitionDurationMillis = 500L

    // Its barrier fades linearly with the presentation, as AnimatedModalBarrier drives it there.
    override val barrierCurve: com.prismui.animation.Curve? get() = null

    override val barrierColor: Color
        get() = if (below == null) sheetBarrierColor else sheetBarrierColor.copy(alpha = sheetBarrierColor.alpha * STACKED_SCRIM_SHARE)

    internal val dismissHandler = SheetDismissHandlerHolder()

    /** iOS 27 shrinks a sheet back only behind a sheet at its tallest detent. */
    internal var coverReach by mutableDoubleStateOf(0.0)

    internal val below: SnapSheetRoute<*>? get() = routeBelow as? SnapSheetRoute<*>
    private var closingVelocity = 0.0
    private var trackedCoveredRoute: Route<*>? = null

    internal var coverMoves: Boolean = false
        set(value) {
            field = value
            syncCoveredMotion()
        }

    private fun syncCoveredMotion() {
        val target = if (isActive) routeBelow else null
        if (trackedCoveredRoute !== target) {
            trackedCoveredRoute?.coveredByMovingSheet = false
            trackedCoveredRoute = target
        }
        trackedCoveredRoute?.coveredByMovingSheet = coverMoves
    }

    override fun didChangeNext(next: Route<*>?) {
        if (next !is SnapSheetRoute<*>) coverReach = 0.0
        syncCoveredMotion()
    }

    override fun dispose() {
        trackedCoveredRoute?.coveredByMovingSheet = false
        trackedCoveredRoute = null
        super.dispose()
    }

    internal fun dismiss() {
        navigator.scope.launch {
            val h = dismissHandler.handler
            if (h != null) h() else navigator.maybePop()
        }
    }

    override fun onBarrierTap() = dismiss()

    internal fun drag(value: Double) { controller.value = value }

    internal fun restore(velocity: Double) { controller.animateWith(presentation(1.0, velocity)) }

    /** Springs back while a guard decides, and leaves from there with [velocity] if the sheet closes now. */
    internal fun close(velocity: Double) {
        restore(0.0)
        closingVelocity = velocity
        navigator.scope.launch { withFrameNanos { }; closingVelocity = 0.0 }
        dismiss()
    }

    private fun presentation(target: Double, velocity: Double): Simulation {
        val from = controller.value
        val l = launch(target - from, velocity, overshoots = false)
        return SheetSpring(from, target, l.velocity, l.ratio, presentationTolerance)
    }

    override fun didPush(): CompletableDeferred<Boolean> = controller.animateWith(presentation(1.0, 0.0))

    override fun didPop(result: T?): Boolean {
        val handled = super.didPop(result)
        if (handled) {
            val v = closingVelocity
            closingVelocity = 0.0
            controller.animateBackWith(presentation(0.0, v))
        }
        return handled
    }

    @Composable
    override fun BuildPage() {
        ElevatedSurfaceTheme { SnapSheetView(this) }
    }
}

private sealed class Activity {
    class Resting(val stop: Int) : Activity()
    class Holding(
        var height: Double,
        val dragged: Boolean,
        var overshoot: Double = 0.0,
        var outside: Double? = null,
    ) : Activity()

    /** An offset from the detent, which carries the sheet along as it moves. */
    class Settling(val stop: Int, var offset: Double, var velocity: Double, val ratio: Double) : Activity()

    /** Glides along the sheet spring while the keyboard departs. */
    class Gliding(val stop: Int, from: Double) : Activity() {
        val glide = DepartureGlide().apply { begin(from) }
    }
}

/**
 * Heights in dp, shown above the keyboard; layout resolves the detents every
 * frame; a drag below the shortest detent moves the route's presentation,
 * which the barrier follows too.
 */
class SheetModel internal constructor(private val route: SnapSheetRoute<*>) {
    private val detents = route.detents
    internal val fitsContent = route.fitsContent
    internal var version by mutableIntStateOf(0)
    internal var settling by mutableStateOf(false)
    internal var gliding by mutableStateOf(false)

    /** Whether the sheet stands at its tallest detent. */
    var open by mutableStateOf(false)
        internal set

    /** How far a drag has pulled the sheet down, for a footer that stays put. */
    internal val lift = mutableFloatStateOf(0f)
    private var liftFollows = false
    internal val corners = mutableStateOf(CornerRadii.ZERO)

    private var available = 0.0
    private var width = 0.0
    private var keyboard = 0.0
    private var liveKeyboard = 0.0
    internal val effectiveKeyboard: Double get() = keyboard
    internal var departure: KeyboardDeparture? = null
    internal var fitHeight = Double.POSITIVE_INFINITY
    internal var contentLimit = 0.0
    private var contentRoom = 0.0
    private var currentActivity: Activity = Activity.Resting(0)
    private var activity: Activity
        get() = currentActivity
        set(value) {
            currentActivity = value
            route.coverMoves = when (value) {
                is Activity.Settling -> true
                is Activity.Holding -> value.dragged
                is Activity.Resting, is Activity.Gliding -> false
            }
            gliding = value is Activity.Gliding
        }

    private val departing: Boolean get() = activity is Activity.Gliding && (departure?.isLeaving == true)
    private val dragged: Boolean get() = (activity as? Activity.Holding)?.dragged == true

    /** iOS floats a rising sheet in from the full width but leaves it floating. */
    internal var risen = false
    private var settleStart: Long? = null

    private val presentation get() = route.animation
    private val closing get() = presentation.status == AnimationStatus.Reverse
    private val peak get() = max(available - stackedSheetPeek, 0.0)

    /** The tallest detent, lifted by the keyboard up to a peek below the top. */
    private val top: Double get() = topFor(keyboard)

    private fun topFor(kb: Double): Double {
        val tallest = detents.last() * available
        val room = (peak - tallest).coerceIn(0.0, PEAK_EASE)
        return peak - rounded(peak - tallest - kb, room)
    }

    /** A fit sheet follows its content up to each detent but never rests below the shortest one. */
    private val stops: List<Double> get() = stopsFor(fitHeight)

    private fun stopsFor(fit: Double): List<Double> {
        val shortest = detents.first() * available
        val t = top
        return detents.map { max(stopFor(it * available, shortest, t, fit), keyboard) - keyboard }
    }

    private fun stopFor(detent: Double, shortest: Double, top: Double, fit: Double): Double {
        val rest = fit.coerceIn(shortest, max(shortest, detent))
        val blank = rest - min(fit, rest)
        return min(top, rest + rounded(keyboard - blank, blank / 2))
    }

    private fun outsideOf(h: Double, s: List<Double>): Double? =
        if (h > s.last() + PRECISION || h < s.first() - PRECISION) h else null

    val minHeight get() = stops.first()
    val maxHeight get() = stops.last()
    val height get() = heightIn(stops)

    private fun heightIn(stops: List<Double>): Double = when (val a = activity) {
        is Activity.Resting -> stops[a.stop]
        is Activity.Holding -> {
            val lo = min(stops.first(), a.outside ?: stops.first())
            val hi = max(stops.last(), a.outside ?: stops.last())
            a.height.coerceIn(lo, hi) + sheetRubberBand(a.overshoot, stretchExtent(stops.last()))
        }
        is Activity.Settling -> stops[a.stop] + a.offset
        is Activity.Gliding -> a.glide.value - keyboard
    }

    private fun stretchExtent(tallest: Double) = (peak - keyboard - tallest).coerceIn(0.0, RUBBER_BAND_EXTENT)

    val isSettling get() = activity is Activity.Settling

    /** Toward the tallest detent from the shortest; one detent counts only there. */
    val reach: Double
        get() {
            val shortest = detents.first() * available
            val tallest = detents.last() * available
            val h = when (val a = activity) {
                is Activity.Gliding -> stops[a.stop]
                else -> height
            }
            if (tallest - shortest < PRECISION) return if (h >= tallest - PRECISION) 1.0 else 0.0
            return ((h - shortest) / (tallest - shortest)).coerceIn(0.0, 1.0)
        }

    val float get() = (1 - reach) * (1 - (liveKeyboard / KEYBOARD_UNFLOAT).coerceIn(0.0, 1.0))

    fun scaleAt(float: Double) = if (width > 0) 1 - 2 * sheetFloatInset * float / width else 1.0

    /** Filling content lays out taller to reach the shrunk card's foot. */
    fun slackFor(height: Double): Double {
        val f = 1 - reach
        val scale = scaleAt(f)
        return max((height * (1 - scale) - sheetFloatInset * f) / scale, 0.0)
    }

    val isOpen: Boolean
        get() {
            val s = stops
            val h = when (val a = activity) {
                is Activity.Resting -> s[a.stop]
                is Activity.Settling -> s[a.stop]
                is Activity.Gliding -> s[a.stop]
                is Activity.Holding -> a.height
            }
            return h >= s.last() - PRECISION
        }

    /** The content's limit again after a refit, with the last layout's space. */
    internal fun relayoutLimit(nowNanos: Long = System.nanoTime()): Double = beginLayout(available, width, liveKeyboard, nowNanos)

    internal fun beginLayout(available: Double, width: Double, keyboard: Double, nowNanos: Long = System.nanoTime()): Double {
        this.available = available
        this.width = width
        this.liveKeyboard = keyboard
        val leaving = departure?.also { it.keyboardIs(keyboard) }?.isLeaving == true
        this.keyboard = if (leaving && !dragged) 0.0 else keyboard
        val s = stops
        val cur = activity
        if (cur is Activity.Gliding) {
            glideOn(cur, s, leaving, nowNanos)
        }
        val h = when (val a = activity) {
            is Activity.Gliding -> s[a.stop]
            else -> heightIn(s)
        }
        val measured = when (val a = activity) {
            is Activity.Resting -> if (h >= s.last() - PRECISION) detents.size - 1 else a.stop
            is Activity.Gliding -> if (h >= s.last() - PRECISION) detents.size - 1 else a.stop
            else -> if (h >= s.last() - PRECISION) detents.size - 1 else null
        }
        val above = if (leaving) topFor(0.0) else top - this.keyboard
        contentRoom = if (measured == null || !fitsContent) max(h, s.first())
        else max(min(detents[measured] * available, above), h)
        contentLimit = contentRoom
        return contentLimit
    }

    internal fun departed() {
        glideIfLeaving()
        changed()
    }

    private fun glideIfLeaving() {
        val a = activity
        if (departure?.isLeaving != true || a is Activity.Gliding || dragged) return
        val s = stops
        val h = heightIn(s)
        val stop = when (a) {
            is Activity.Resting -> a.stop
            is Activity.Settling -> a.stop
            else -> nearestStop(s, h)
        }
        stopTicker()
        activity = Activity.Gliding(stop, h + keyboard)
    }

    private fun nearestStop(s: List<Double>, h: Double): Int {
        var nearest = 0
        for (i in s.indices) {
            if (abs(s[i] - h) < abs(s[nearest] - h)) nearest = i
        }
        return nearest
    }

    private fun glideOn(glidingActivity: Activity.Gliding, s: List<Double>, leaving: Boolean, nowNanos: Long) {
        val end = if (fitsContent) departure?.destination else null
        val rest = if (end == null) s[glidingActivity.stop] else stopsFor(end)[glidingActivity.stop]
        val target = max(rest, s.first()) + keyboard
        glidingActivity.glide.at(target, nowNanos)
        if (glidingActivity.glide.isAt(target) && !leaving && end == null) {
            activity = Activity.Resting(glidingActivity.stop)
        }
    }

    internal val tallestRoom get() = min(detents.last() * available, top - keyboard)

    /** The natural height of fit content measured within the tallest room; fills → infinite. */
    internal fun refit(natural: Double, room: Double) {
        val fit = if (natural >= room - PRECISION) Double.POSITIVE_INFINITY else natural
        if (fit == fitHeight) return
        val shown = height
        fitHeight = fit
        keepSettlingFrom(shown)
    }

    private fun keepSettlingFrom(shown: Double) {
        val a = activity as? Activity.Settling ?: return
        val offset = shown - stops[a.stop]
        val l = launch(-offset, a.velocity, overshoots = true)
        activity = Activity.Settling(a.stop, offset, l.velocity, l.ratio)
    }

    internal fun endLayout(display: CornerRadii?) {
        syncLift()
        val o = isOpen
        if (open != o) open = o
        val c = floatingSheetRadius(display, float.toFloat())
        if (corners.value != c) corners.value = c
    }

    internal fun syncLift() {
        if (closing) return
        lift.floatValue = if (liftFollows) ((1 - presentation.value) * (minHeight + keyboard)).toFloat() else 0f
    }

    private fun changed() { version++ }

    private fun hold(dragged: Boolean): Boolean {
        if (closing && dragged) return false
        val a = activity
        if (a is Activity.Holding) {
            if (a.dragged == dragged || (a.dragged && !dragged)) return true
        }
        val s = stops
        val h = heightIn(s)
        stopTicker()
        val stretch = if (h > s.last()) overshootOf(h - s.last(), stretchExtent(s.last())) else 0.0
        val base = if (stretch > 0.0) s.last() else h
        activity = Activity.Holding(base, dragged, stretch, outsideOf(base, s))
        return true
    }

    /** Flutter measures a finger's moves at the scale the sheet had at its down. */
    private var fingerScale: Double? = null

    fun fingerDown() { fingerScale = scaleAt(float) }

    /** Returns how much of [delta] (dp, positive to grow) the sheet took. */
    fun dragBy(delta: Double, stretches: Boolean = false): Double {
        val pixels = delta * (fingerScale ?: scaleAt(float))
        val rest = pixels - dragByPixels(pixels, stretches)
        return delta - rest / scaleAt(float)
    }

    fun toContent(delta: Double) = delta * (fingerScale ?: scaleAt(float)) / scaleAt(float)

    fun dragEnd(velocity: Double) = dragEndPixels(velocity * (fingerScale ?: scaleAt(float)))

    private fun dragByPixels(delta: Double, stretches: Boolean): Double {
        // A drag the pop caught mid-gesture would hold the route from leaving.
        if (closing) return delta
        val prevActivity = activity
        if (!hold(dragged = true)) return delta
        val held = activity as Activity.Holding
        val s = stops
        val outside = held.outside
        val shortest = min(s.first(), outside ?: s.first())
        val tallest = max(s.last(), outside ?: s.last())
        val prevHeight = held.height
        val prevOvershoot = held.overshoot
        held.height = held.height.coerceIn(shortest, tallest)
        val extent = s.first() + keyboard
        var rest = delta
        if (rest < 0) {
            val relax = max(rest, -held.overshoot)
            held.overshoot += relax
            rest -= relax
            val shrink = max(rest, min(shortest - held.height, 0.0))
            held.height += shrink
            rest -= shrink
            if (rest < 0 && extent > 0) {
                liftFollows = true
                route.drag(max(presentation.value + rest / extent, 0.0))
                rest = 0.0
            }
        } else if (rest > 0) {
            val shown = presentation.value
            if (shown < 1 && extent > 0) {
                val restored = min(rest / extent, 1 - shown)
                route.drag(shown + restored)
                rest -= restored * extent
            }
            val grow = min(rest, max(tallest - held.height, 0.0))
            held.height += grow
            rest -= grow
            if (stretches && stretchExtent(s.last()) > 0) {
                held.overshoot += rest
                rest = 0.0
            }
        }
        if (outside != null) {
            held.outside = outsideOf(held.height, s)
        }
        if (activity !== prevActivity || held.height != prevHeight || held.overshoot != prevOvershoot) {
            changed()
        }
        return delta - rest
    }

    private fun dragEndPixels(velocity: Double) {
        val a = activity
        if (a !is Activity.Holding || !a.dragged) return
        if (closing) { hold(dragged = false); return }
        val s = stops
        val shown = presentation.value
        val extent = s.first() + keyboard
        val position = if (shown < 1) extent * shown else keyboard + heightIn(s)
        val projected = position + velocity * PROJECTION_TIME
        var target = -1
        var distance = abs(projected)
        s.forEachIndexed { i, stop ->
            val away = abs(stop + keyboard - projected)
            if (away < distance) { distance = away; target = i }
        }
        when {
            target < 0 -> closeAt(velocity, extent)
            shown < 1 -> { rest(0); route.restore(if (extent > 0) velocity / extent else 0.0) }
            else -> settleTo(target, velocity)
        }
    }

    private fun closeAt(velocity: Double, extent: Double) {
        if (presentation.value >= 1 && height > minHeight + PRECISION) settleTo(0, 0.0) else rest(0)
        route.close(if (extent > 0) velocity / extent else 0.0)
    }

    /** One detent toward [direction], as a turn of a wheel moves the sheet. */
    fun settleTowards(direction: Double) {
        if (departing) return
        val s = stops
        val h = heightIn(s)
        var target = 0
        if (direction > 0) {
            target = s.indexOfFirst { it > h + PRECISION }
            if (target < 0) target = s.size - 1
        } else if (direction < 0) {
            target = max(s.indexOfLast { it < h - PRECISION }, 0)
        }
        val current = when (val a = activity) {
            is Activity.Resting -> a.stop
            is Activity.Settling -> a.stop
            is Activity.Gliding -> a.stop
            is Activity.Holding -> null
        }
        if (current != null && s[current] == s[target]) return
        settleTo(target, 0.0)
    }

    private fun settleTo(stop: Int, velocity: Double) {
        val s = stops
        val offset = heightIn(s) - s[stop]
        if (abs(offset) < settleTolerance.distance && abs(velocity) < settleTolerance.velocity) { rest(stop); return }
        val l = launch(-offset, velocity, overshoots = true)
        activity = Activity.Settling(stop, offset, l.velocity, l.ratio)
        settling = true
        settleStart = null
        changed()
    }

    /** Advances a settle; returns whether it still runs. */
    internal fun tick(frameNanos: Long): Boolean {
        val a = activity as? Activity.Settling ?: run { stopTicker(); return false }
        // Timed from the frame the settle began in, so its first frame moves.
        val last = settleStart ?: frameNanos
        settleStart = frameNanos
        val time = (frameNanos - last) / 1e9
        val spring = SheetSpring(a.offset, 0.0, a.velocity, a.ratio, settleTolerance)
        if (spring.isDone(time)) { rest(a.stop); return false }
        a.offset = spring.x(time)
        a.velocity = spring.dx(time)
        changed()
        return true
    }

    private fun rest(stop: Int) {
        stopTicker()
        activity = Activity.Resting(stop)
        changed()
    }

    private fun stopTicker() {
        settleStart = null
        settling = false
    }

    /** Holds a settling sheet where it stands, as a closing route does. */
    fun stop() {
        if (activity is Activity.Settling) {
            hold(dragged = false)
            changed()
        }
    }
}

/** What a sheet's scrolling content attaches with [Modifier.sheetScroll]. */
class SheetScroll internal constructor(internal val model: SheetModel) {
    /** Whether the sheet stands at its tallest detent, for content that shows more there. */
    val open: Boolean get() = model.open
}

/**
 * As UIKit's prefersScrollingExpandsWhenScrolledToEdge: a drag up grows the
 * sheet and then scrolls the content in one gesture; a drag down takes the
 * sheet only when it began with the content at its top. [canScrollBackward]
 * tells whether the content has left that top edge.
 */
@Composable
fun Modifier.sheetScroll(scroll: SheetScroll?, canScrollBackward: () -> Boolean): Modifier {
    if (scroll == null) return this
    val latest = androidx.compose.runtime.rememberUpdatedState(canScrollBackward)
    val connection = remember(scroll) { SheetNestedScroll(scroll.model) { latest.value() } }
    connection.density = androidx.compose.ui.platform.LocalDensity.current.density
    return this.nestedScroll(connection)
}

private class SheetNestedScroll(val sheet: SheetModel, val contentScrolled: () -> Boolean) : NestedScrollConnection {
    private var active = false
    private var startedAtEdge = true
    private var held = false
    var density = 1f

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (!active) {
            active = true
            startedAtEdge = !contentScrolled()
            held = false
        }
        val d = density
        val delta = available.y / d
        if (delta == 0f) return Offset.Zero
        val grow = -delta.toDouble()
        if (grow > 0) {
            if (!held && (contentScrolled() || sheet.isOpen)) return Offset.Zero
            held = true
            val taken = sheet.dragBy(grow)
            val rest = grow - taken
            if (rest > 1e-6) {
                held = false
                return Offset(0f, (-taken * d).toFloat())
            }
            return available
        }
        if (!held && (!startedAtEdge || contentScrolled())) return Offset.Zero
        held = true
        sheet.dragBy(grow)
        return available
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val wasHeld = held
        active = false
        held = false
        if (!wasHeld) {
            sheet.dragEnd(0.0)
            return Velocity.Zero
        }
        sheet.dragEnd(-available.y.toDouble() / density)
        return available
    }
}

@Composable
private fun SnapSheetView(route: SnapSheetRoute<*>) {
    val scope = rememberCoroutineScope()
    val editingTracker = LocalEditingTextTracker.current
    val departure = remember(editingTracker) { KeyboardDeparture { editingTracker?.isEditing == true } }
    val model = remember { SheetModel(route).also { it.departure = departure } }
    model.departure = departure
    val scroll = remember { SheetScroll(model) }
    val cs = Theme.colorScheme
    val sheetColor = SurfaceLevel.Page.colorOf(cs)
    val theme = Theme.data
    val display = displayRadius()
    val keyboard = viewInsets.bottom
    var glideNanos by remember { mutableStateOf(System.nanoTime()) }
    androidx.compose.runtime.DisposableEffect(editingTracker, departure, model) {
        val onEditChange: () -> Unit = { departure.onFocusChanged() }
        val onDepart: () -> Unit = { model.departed() }
        editingTracker?.addListener(onEditChange)
        departure.addListener(onDepart)
        onDispose {
            editingTracker?.removeListener(onEditChange)
            departure.removeListener(onDepart)
        }
    }
    // The settle runs frame by frame while it lasts.
    LaunchedEffect(model.settling) {
        if (model.settling) while (true) { val now = withFrameNanos { it }; if (!model.tick(now)) break }
    }
    LaunchedEffect(model.gliding) {
        if (model.gliding) while (model.gliding) {
            glideNanos = withFrameNanos { it }
            model.version++
        }
    }
    LaunchedEffect(route.animation.status) {
        if (route.animation.status == AnimationStatus.Reverse) model.stop()
        model.syncLift()
    }
    var density = 1f
    val sheet: @Composable () -> Unit = {
        Theme(theme.copy(scaffoldBackgroundColor = sheetColor)) {
            Surface(color = sheetColor) {
                RemoveViewInsets {
                    CompositionLocalProvider(
                        LocalSheet provides SheetInfo(SheetType.BottomSheet),
                        LocalSheetCorners provides model.corners,
                        LocalSheetOverhang provides SheetOverhang(model.lift, route.fitsContent),
                        LocalSheetDismiss provides route.dismissHandler,
                        LocalKeyboardDeparture provides departure,
                    ) {
                        SheetContent(model) { route.builder(scroll) }
                    }
                }
            }
        }
    }
    val tracker = remember { VelocityTracker() }
    SafeArea(bottom = false) {
        Layout(
            content = {
                androidx.compose.foundation.layout.Box(
                    Modifier
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val e = awaitPointerEvent(PointerEventPass.Initial)
                                    if (e.changes.any { it.pressed && !it.previousPressed }) model.fingerDown()
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { tracker.resetTracking() },
                                onDragEnd = { model.dragEnd(-tracker.calculateVelocity().y.toDouble() / this.density) },
                                onDragCancel = { model.dragEnd(0.0) },
                            ) { change, dy ->
                                tracker.addPosition(change.uptimeMillis, change.position)
                                model.dragBy(-dy.toDouble() / this.density, stretches = true)
                            }
                        },
                ) { sheet() }
            },
        ) { ms, c ->
            density = this.density
            @Suppress("UNUSED_VARIABLE") val v = model.version
            val d = this.density
            val w = c.maxWidth
            val h = c.maxHeight
            val availableDp = h / d.toDouble()
            val widthDp = w / d.toDouble()
            val m = ms.first()
            model.beginLayout(availableDp, widthDp, keyboard.toDouble(), glideNanos)
            // The surface fills the viewport; the content lays out within its room.
            val p = m.measure(Constraints.fixed(w, h))
            val shown = model.height
            model.endLayout(display)
            route.below?.coverReach = model.reach
            layout(w, h) {
                p.placeWithLayer(0, 0) {
                    val pres = route.animation.value
                    if (pres >= 1) model.risen = true
                    val float = if (model.risen) model.float else model.float * pres.coerceIn(0.0, 1.0)
                    val sheetH = max(shown, model.minHeight) + model.effectiveKeyboard
                    val cover = route.secondaryAnimation.value * route.coverReach * model.reach
                    val scale = (1 - (1 - stackedSheetScale) * cover) * model.scaleAt(float)
                    val belowH = max(model.minHeight - shown, 0.0)
                    val topDp = availableDp - sheetH + belowH + (1 - pres) * sheetH - stackedSheetPeek * cover
                    val foot = max((sheetH - belowH + stackedSheetPeek * cover - sheetFloatInset * float) / scale, 0.0)
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale.toFloat()
                    scaleY = scale.toFloat()
                    translationX = (w / 2f * (1 - scale)).toFloat()
                    translationY = (topDp * d).toFloat()
                    clip = true
                    this.shape = SheetCardShape((foot * d).toFloat(), floatingSheetRadius(display, float.toFloat()))
                }
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = scope
}

/** The surface fills what the content leaves; the content lays out within the sheet's room. */
@Composable
private fun SheetContent(model: SheetModel, content: @Composable () -> Unit) {
    Layout(content) { ms, c ->
        @Suppress("UNUSED_VARIABLE") val v = model.version
        val d = density
        val w = c.maxWidth
        val m = ms.first()
        if (model.fitsContent) {
            val room = model.tallestRoom
            val natural = try {
                m.maxIntrinsicHeight(w) / d.toDouble()
            } catch (e: IllegalStateException) {
                Double.POSITIVE_INFINITY
            }
            model.refit(min(natural, room), room)
            model.relayoutLimit()
        }
        val limit = model.contentLimit
        val room = ((limit + model.slackFor(limit)) * d).roundToInt().coerceAtMost(c.maxHeight)
        val p = m.measure(
            if (model.fitsContent) Constraints(w, w, 0, room) else Constraints(w, w, room, room),
        )
        layout(w, c.maxHeight) { p.place(0, 0) }
    }
}

private class SheetCardShape(val foot: Float, val radii: CornerRadii) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val card = Rect(0f, 0f, size.width, min(foot, size.height))
        return Outline.Generic(roundedSuperellipsePath(card, radii.scaled(density.density)))
    }

    override fun equals(other: Any?) = other is SheetCardShape && other.foot == foot && other.radii == radii
    override fun hashCode() = foot.hashCode() * 31 + radii.hashCode()
}

/** Opens [builder] in a bottom sheet the reader can drag between [snapSheetDetents]. */
fun <T> NavigatorState.showSnapSheet(barrierColor: Color, detents: List<Double> = snapSheetDetents, fitsContent: Boolean = false, builder: SnapSheetBuilder): CompletableDeferred<T?> {
    val route = SnapSheetRoute<T>(builder, barrierColor, detents, fitsContent)
    push(route)
    return route.completer
}

@Suppress("unused") private val unusedIntrinsic: IntrinsicMeasurable? = null
