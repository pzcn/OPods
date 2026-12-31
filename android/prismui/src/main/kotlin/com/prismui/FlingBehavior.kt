package com.prismui

import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.verticalScroll
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

private val DECELERATION_RATE = ln(0.78) / ln(0.9)
private const val INFLEXION = 0.35
private const val PHYSICAL_COEFF = 9.80665 * 39.37 * 160.0 * 0.84
private const val MIN_FLING = 50.0
private const val MAX_FLING = 8000.0

/** Flutter's ClampingScrollSimulation (Android's spline fling), in logical px. */
class ClampingFling(private val velocity: Double, private val friction: Double = 0.015) {
    val duration: Double = run {
        val reference = friction * PHYSICAL_COEFF / INFLEXION
        val android = (abs(velocity) / reference).pow(1 / (DECELERATION_RATE - 1.0))
        DECELERATION_RATE * INFLEXION * android
    }
    private val distance = velocity * duration / DECELERATION_RATE

    fun x(time: Double): Double {
        val t = (time / duration).coerceIn(0.0, 1.0)
        return distance * (1.0 - (1.0 - t).pow(DECELERATION_RATE))
    }

    fun dx(time: Double): Double {
        val t = (time / duration).coerceIn(0.0, 1.0)
        return velocity * (1.0 - t).pow(DECELERATION_RATE - 1.0)
    }
}

/** Flings as Flutter's ClampingScrollPhysics does on Android: 50 to 8000 dp/s, the spline curve. */
class PrismFlingBehavior(private val density: Float) : FlingBehavior {
    val tracker = FlutterVelocityTracker()

    /** The finger's velocity at its lift (px/s, y down), as Flutter estimates it. */
    var upVelocity: Float? = null

    override suspend fun ScrollScope.performFling(initialVelocity: Float): Float {
        // Flutter's estimate in place of Compose's, toward where Compose was going.
        val estimated = upVelocity?.let { -it }
        upVelocity = null
        var v = (estimated ?: initialVelocity) / density.toDouble()
        if (abs(v) < MIN_FLING) return initialVelocity
        v = v.coerceIn(-MAX_FLING, MAX_FLING)
        val sim = ClampingFling(v)
        var start = -1L
        var last = 0.0
        while (true) {
            val (done, left) = withFrameNanos { now ->
                if (start < 0) start = now
                val t = (now - start) / 1e9
                val x = sim.x(t)
                val delta = ((x - last) * density).toFloat()
                last = x
                val consumed = scrollBy(delta)
                val blocked = abs(delta - consumed) > 0.5f
                (t >= sim.duration || blocked) to if (blocked) (sim.dx(t) * density).toFloat() else 0f
            }
            if (done) return left
        }
    }
}

@Composable
fun rememberPrismFlingBehavior(): FlingBehavior {
    val d = LocalDensity.current.density
    return remember(d) { PrismFlingBehavior(d) }
}

/**
 * Flutter's touch VelocityTracker: a least-squares quadratic over the last
 * 100 ms of samples (at most 20), none if the finger rested 40 ms first.
 */
class FlutterVelocityTracker {
    private val times = LongArray(20)
    private val ys = FloatArray(20)
    private var count = 0
    private var index = -1
    private var lastUptime = 0L

    fun reset() { count = 0; index = -1 }

    fun add(uptimeMillis: Long, y: Float) {
        index = (index + 1) % 20
        times[index] = uptimeMillis
        ys[index] = y
        if (count < 20) count++
        lastUptime = uptimeMillis
    }

    /** px per second along y at [upTime], or 0. */
    fun velocity(upTime: Long): Float {
        if (count == 0 || upTime - lastUptime > 40) return 0f
        val t = ArrayList<Double>(); val v = ArrayList<Double>()
        var i = index
        val newest = times[index]
        var previous = newest
        for (n in 0 until count) {
            val age = (newest - times[i]).toDouble()
            val delta = kotlin.math.abs(times[i] - previous).toDouble()
            previous = times[i]
            if (age > 100 || delta > 40) break
            t += -age; v += ys[i].toDouble()
            i = (i - 1 + 20) % 20
        }
        if (t.size < 3) return 0f
        // Normal equations for y = c0 + c1 t + c2 t².
        val s = DoubleArray(5); val r = DoubleArray(3)
        for (k in t.indices) {
            var p = 1.0
            for (e in 0..4) { s[e] += p; if (e < 3) r[e] += p * v[k]; p *= t[k] }
        }
        val m = arrayOf(doubleArrayOf(s[0], s[1], s[2]), doubleArrayOf(s[1], s[2], s[3]), doubleArrayOf(s[2], s[3], s[4]))
        val c1 = solve3(m, r)?.get(1) ?: return 0f
        return (c1 * 1000).toFloat()
    }

    private fun solve3(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val m = Array(3) { i -> doubleArrayOf(a[i][0], a[i][1], a[i][2], b[i]) }
        for (col in 0 until 3) {
            val piv = (col until 3).maxByOrNull { kotlin.math.abs(m[it][col]) }!!
            if (kotlin.math.abs(m[piv][col]) < 1e-12) return null
            val tmp = m[col]; m[col] = m[piv]; m[piv] = tmp
            for (r in 0 until 3) if (r != col) {
                val f = m[r][col] / m[col][col]
                for (c in col until 4) m[r][c] -= f * m[col][c]
            }
        }
        return DoubleArray(3) { m[it][3] / m[it][it] }
    }
}

/** Feeds [tracker] every touch sample (historical ones too) the scrollable below sees. */
fun androidx.compose.ui.Modifier.flutterVelocity(tracker: FlutterVelocityTracker, onUp: (Long) -> Unit): androidx.compose.ui.Modifier =
    this.then(
        androidx.compose.ui.Modifier.pointerInput(tracker) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val c = e.changes.firstOrNull() ?: continue
                    if (c.pressed && !c.previousPressed) tracker.reset()
                    for (h in c.historical) tracker.add(h.uptimeMillis, h.position.y)
                    if (c.pressed) tracker.add(c.uptimeMillis, c.position.y) else onUp(c.uptimeMillis)
                }
            }
        },
    )

/** A vertical scroll that drags and flings as Flutter's Android scroll views do. */
@Composable
fun androidx.compose.ui.Modifier.prismVerticalScroll(state: androidx.compose.foundation.ScrollState): androidx.compose.ui.Modifier {
    val fling = rememberPrismFlingBehavior()
    // Flutter's scroll view takes no drag while its content fits, leaving it to a route's dismiss.
    return this.prismTracked(fling).verticalScroll(state, enabled = state.maxValue > 0, flingBehavior = fling)
}

/** The velocity tracking [fling] takes its speed from. */
fun androidx.compose.ui.Modifier.prismTracked(fling: FlingBehavior): androidx.compose.ui.Modifier {
    val f = fling as? PrismFlingBehavior ?: return this
    return this.flutterVelocity(f.tracker) { up -> f.upVelocity = f.tracker.velocity(up) }
}
