// A port of Flutter's AnimationController (Copyright 2014 The Flutter
// Authors, BSD 3-Clause) driven by Compose's frame clock, so the components
// animate on exactly the timing and simulations Flutter's do.
package com.prismui.animation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class AnimationStatus {
    Dismissed, Forward, Reverse, Completed;

    val isAnimating get() = this == Forward || this == Reverse
    val isCompleted get() = this == Completed
    val isDismissed get() = this == Dismissed
    val isForwardOrCompleted get() = this == Forward || this == Completed
}

/** Resolves true once the animation ends on its own, false if stopped. */
typealias TickerFuture = CompletableDeferred<Boolean>

/** A read-only animated value, as Flutter's `Animation<double>`. */
interface DoubleAnimation {
    val value: Double
    val status: AnimationStatus
}

/** Flutter's AlwaysStoppedAnimation. */
class StoppedAnimation(override val value: Double) : DoubleAnimation {
    override val status = when (value) {
        0.0 -> AnimationStatus.Dismissed
        1.0 -> AnimationStatus.Completed
        else -> AnimationStatus.Forward
    }
}

/** Flutter's CurvedAnimation (reverse curve supported). */
class CurvedAnimation(
    val parent: DoubleAnimation,
    val curve: Curve,
    val reverseCurve: Curve? = null,
) : DoubleAnimation {
    private var curveDirection: AnimationStatus? = null

    override val status get() = parent.status

    override val value: Double
        get() {
            val t = parent.value
            val s = parent.status
            // Flutter holds the curve's direction for the whole run.
            if (s == AnimationStatus.Dismissed || s == AnimationStatus.Completed) curveDirection = null
            else if (curveDirection == null) curveDirection = s
            val useReverse = reverseCurve != null &&
                (curveDirection ?: s) == AnimationStatus.Reverse
            val active = if (useReverse) reverseCurve else curve
            if (t == 0.0 || t == 1.0) return t
            return active.transform(t)
        }
}

private enum class Direction { Forward, Reverse }

@Stable
class AnimationController(
    private val scope: CoroutineScope,
    initialValue: Double? = null,
    var durationMillis: Long? = null,
    var reverseDurationMillis: Long? = null,
    val lowerBound: Double = 0.0,
    val upperBound: Double = 1.0,
) : DoubleAnimation {
    private var valueState by mutableDoubleStateOf((initialValue ?: lowerBound).coerceIn(lowerBound, upperBound))
    private var statusState by mutableStateOf(AnimationStatus.Dismissed)
    private var direction = Direction.Forward
    private var simulation: Simulation? = null
    private var job: Job? = null
    private var future: TickerFuture? = null
    private val statusListeners = mutableListOf<(AnimationStatus) -> Unit>()
    private val listeners = mutableListOf<() -> Unit>()
    private var lastReportedStatus: AnimationStatus

    /** The velocity in units per second, as Flutter reports it. */
    var velocity: Double = 0.0
        private set
    private var lastElapsed: Double = 0.0

    init {
        statusState = statusFromValue()
        lastReportedStatus = statusState
    }

    override var value: Double
        get() = valueState
        set(newValue) {
            stop()
            internalSetValue(newValue)
            notifyListeners()
            checkStatusChanged()
        }

    val fvalue: Float get() = valueState.toFloat()

    override val status: AnimationStatus get() = statusState

    val isAnimating: Boolean get() = job?.isActive == true
    val isCompleted get() = status == AnimationStatus.Completed
    val isDismissed get() = status == AnimationStatus.Dismissed
    val isForwardOrCompleted get() = status.isForwardOrCompleted

    private fun statusFromValue(): AnimationStatus = when (valueState) {
        lowerBound -> AnimationStatus.Dismissed
        upperBound -> AnimationStatus.Completed
        else -> if (direction == Direction.Forward) AnimationStatus.Forward else AnimationStatus.Reverse
    }

    private fun internalSetValue(newValue: Double) {
        valueState = newValue.coerceIn(lowerBound, upperBound)
        statusState = statusFromValue()
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    fun addStatusListener(l: (AnimationStatus) -> Unit) { statusListeners += l }
    fun removeStatusListener(l: (AnimationStatus) -> Unit) { statusListeners -= l }

    private fun notifyListeners() { for (l in listeners.toList()) l() }

    private fun checkStatusChanged() {
        val s = statusState
        if (lastReportedStatus != s) {
            lastReportedStatus = s
            for (l in statusListeners.toList()) l(s)
        }
    }

    fun reset() { value = lowerBound }

    fun forward(from: Double? = null): TickerFuture {
        direction = Direction.Forward
        if (from != null) value = from
        return animateToInternal(upperBound)
    }

    fun reverse(from: Double? = null): TickerFuture {
        direction = Direction.Reverse
        if (from != null) value = from
        return animateToInternal(lowerBound)
    }

    fun toggle(from: Double? = null): TickerFuture {
        direction = if (isForwardOrCompleted) Direction.Reverse else Direction.Forward
        if (from != null) value = from
        return animateToInternal(if (direction == Direction.Forward) upperBound else lowerBound)
    }

    fun animateTo(target: Double, durationMillis: Long? = null, curve: Curve = Curves.linear): TickerFuture {
        direction = Direction.Forward
        return animateToInternal(target, durationMillis, curve)
    }

    fun animateBack(target: Double, durationMillis: Long? = null, curve: Curve = Curves.linear): TickerFuture {
        direction = Direction.Reverse
        return animateToInternal(target, durationMillis, curve)
    }

    private fun animateToInternal(target: Double, durationMillis: Long? = null, curve: Curve = Curves.linear): TickerFuture {
        var simDuration: Double? = durationMillis?.toDouble()
        if (simDuration == null) {
            val range = upperBound - lowerBound
            val remaining = if (range.isFinite()) abs(target - valueState) / range else 1.0
            val dirDuration = if (direction == Direction.Reverse && reverseDurationMillis != null) reverseDurationMillis!!
            else this.durationMillis ?: reverseDurationMillis ?: error("AnimationController has no duration")
            simDuration = dirDuration * remaining
        } else if (target == valueState) {
            simDuration = 0.0
        }
        stop()
        if (simDuration == 0.0) {
            if (valueState != target) {
                valueState = target.coerceIn(lowerBound, upperBound)
                notifyListeners()
            }
            statusState = if (direction == Direction.Forward) AnimationStatus.Completed else AnimationStatus.Dismissed
            checkStatusChanged()
            return CompletableDeferred(true)
        }
        return startSimulation(InterpolationSimulation(valueState, target, simDuration, curve))
    }

    fun repeat(min: Double? = null, max: Double? = null, reverse: Boolean = false, periodMillis: Long? = null): TickerFuture {
        val lo = min ?: lowerBound
        val hi = max ?: upperBound
        val period = (periodMillis ?: durationMillis)!! / 1000.0
        stop()
        val initial = valueState
        val sim = object : Simulation() {
            private val initialT = if (hi == lo) 0.0 else (initial.coerceIn(lo, hi) - lo) / (hi - lo) * period
            override fun x(time: Double): Double {
                val totalTime = time + initialT
                val t = (totalTime / period) % 1.0
                val isPlayingReverse = reverse && (totalTime / period).toInt() % 2 == 1
                return if (isPlayingReverse) {
                    if (direction != Direction.Reverse) { direction = Direction.Reverse; statusState = AnimationStatus.Reverse; checkStatusChanged() }
                    lo + (hi - lo) * (1 - t)
                } else {
                    if (direction != Direction.Forward) { direction = Direction.Forward; statusState = AnimationStatus.Forward; checkStatusChanged() }
                    lo + (hi - lo) * t
                }
            }
            override fun dx(time: Double) = (hi - lo) / period
            override fun isDone(time: Double) = false
        }
        return startSimulation(sim)
    }

    fun fling(velocity: Double = 1.0, spring: SpringDescription? = null): TickerFuture {
        val desc = spring ?: SpringDescription.withDampingRatio(mass = 1.0, stiffness = 500.0, ratio = 1.0)
        direction = if (velocity < 0.0) Direction.Reverse else Direction.Forward
        val tol = Tolerance(velocity = Double.POSITIVE_INFINITY, distance = 0.01)
        val target = if (velocity < 0.0) lowerBound - tol.distance else upperBound + tol.distance
        val sim = SpringSimulation(desc, valueState, target, velocity, tolerance = tol)
        stop()
        return startSimulation(sim)
    }

    fun animateWith(simulation: Simulation): TickerFuture {
        stop()
        direction = Direction.Forward
        return startSimulation(simulation)
    }

    fun animateBackWith(simulation: Simulation): TickerFuture {
        stop()
        direction = Direction.Reverse
        return startSimulation(simulation)
    }

    private fun startSimulation(sim: Simulation): TickerFuture {
        simulation = sim
        lastElapsed = 0.0
        valueState = sim.x(0.0).coerceIn(lowerBound, upperBound)
        velocity = sim.dx(0.0)
        val f = CompletableDeferred<Boolean>()
        future = f
        statusState = if (direction == Direction.Forward) AnimationStatus.Forward else AnimationStatus.Reverse
        checkStatusChanged()
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var start = -1L
            while (true) {
                val done = withFrameNanos { now ->
                    if (start < 0) start = now
                    tick((now - start) / 1_000_000_000.0, sim)
                }
                if (done) break
            }
        }
        return f
    }

    private fun tick(elapsed: Double, sim: Simulation): Boolean {
        if (simulation !== sim) return true
        lastElapsed = elapsed
        valueState = sim.x(elapsed).coerceIn(lowerBound, upperBound)
        velocity = sim.dx(elapsed)
        var done = false
        if (sim.isDone(elapsed)) {
            statusState = if (direction == Direction.Forward) AnimationStatus.Completed else AnimationStatus.Dismissed
            simulation = null
            velocity = 0.0
            val f = future
            future = null
            job = null
            f?.complete(true)
            done = true
        }
        notifyListeners()
        checkStatusChanged()
        return done
    }

    fun stop() {
        simulation = null
        velocity = 0.0
        job?.cancel()
        job = null
        val f = future
        future = null
        f?.complete(false)
    }

    fun dispose() = stop()
}

@Composable
fun rememberAnimationController(
    initialValue: Double? = null,
    durationMillis: Long? = null,
    reverseDurationMillis: Long? = null,
    lowerBound: Double = 0.0,
    upperBound: Double = 1.0,
): AnimationController {
    val scope = rememberCoroutineScope()
    val controller = remember {
        AnimationController(scope, initialValue, durationMillis, reverseDurationMillis, lowerBound, upperBound)
    }
    controller.durationMillis = durationMillis ?: controller.durationMillis
    controller.reverseDurationMillis = reverseDurationMillis ?: controller.reverseDurationMillis
    DisposableEffect(controller) { onDispose { controller.dispose() } }
    return controller
}

fun lerpDouble(a: Double, b: Double, t: Double) = a + (b - a) * t
fun lerpFloat(a: Float, b: Float, t: Float) = a + (b - a) * t
