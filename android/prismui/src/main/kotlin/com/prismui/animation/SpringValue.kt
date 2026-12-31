package com.prismui.animation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * A value that springs to targets, keeping its velocity when retargeted
 * (navigation_dock.dart's _Spring). [rest] sets how near counts as there.
 */
@Stable
class SpringValue(private val scope: CoroutineScope, initial: Double, val rest: Double = 1e-3) {
    var value by mutableDoubleStateOf(initial)
        private set
    private var targetValue = 0.0
    private var simulation: SpringSimulation? = null
    private var spring: SpringDescription? = null
    private var now = 0.0
    private var start = 0.0
    private var job: Job? = null
    private val listeners = mutableListOf<() -> Unit>()

    val target: Double get() = if (simulation == null) value else targetValue
    val velocity: Double get() = simulation?.dx(now - start) ?: 0.0
    val isAnimating get() = simulation != null

    val acceleration: Double
        get() {
            val s = spring ?: return 0.0
            if (simulation == null) return 0.0
            return (s.stiffness * (targetValue - value) - s.damping * velocity) / s.mass
        }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    fun springTo(target: Double, spring: SpringDescription) {
        simulation = SpringSimulation(
            spring, value, target, velocity,
            tolerance = Tolerance(distance = rest, velocity = rest * sqrt(spring.stiffness / spring.mass)),
        )
        this.spring = spring
        targetValue = target
        if (job?.isActive == true) {
            start = now
            return
        }
        now = 0.0
        start = 0.0
        job = scope.launch {
            var origin = -1L
            while (true) {
                val done = withFrameNanos { t ->
                    if (origin < 0) origin = t
                    tick((t - origin) / 1e9)
                }
                if (done) break
            }
        }
    }

    fun jumpTo(v: Double) {
        simulation = null
        job?.cancel()
        job = null
        value = v
        listeners.toList().forEach { it() }
    }

    private fun tick(elapsed: Double): Boolean {
        now = elapsed
        val sim = simulation ?: return true
        val time = now - start
        val done = sim.isDone(time)
        if (done) {
            value = targetValue
            simulation = null
        } else {
            value = sim.x(time)
        }
        listeners.toList().forEach { it() }
        if (done) job = null
        return done
    }

    fun dispose() { job?.cancel(); job = null }
}
