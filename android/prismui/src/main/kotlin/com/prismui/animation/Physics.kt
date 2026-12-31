// Flutter's physics (packages/flutter/lib/src/physics, Copyright 2014 The
// Flutter Authors, BSD 3-Clause).
package com.prismui.animation

import kotlin.math.E
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

data class Tolerance(val distance: Double = 1e-3, val time: Double = 1e-3, val velocity: Double = 1e-3) {
    companion object { val DEFAULT = Tolerance() }
}

fun nearZero(a: Double, epsilon: Double) = a > -epsilon && a < epsilon
fun nearEqual(a: Double, b: Double, epsilon: Double) = (a > b - epsilon) && (a < b + epsilon) || a == b

abstract class Simulation(var tolerance: Tolerance = Tolerance.DEFAULT) {
    abstract fun x(time: Double): Double
    abstract fun dx(time: Double): Double
    abstract fun isDone(time: Double): Boolean
}

class SpringDescription(val mass: Double, val stiffness: Double, val damping: Double) {
    /** Duration in milliseconds, as Flutter rounds it. */
    val durationMillis: Long get() = (sqrt((4 * PI * PI * mass) / stiffness) * 1000).roundToLong()

    val bounce: Double
        get() {
            val ratio = damping / (2.0 * sqrt(mass * stiffness))
            return if (ratio < 1.0) 1.0 - ratio else (1 / ratio) - 1
        }

    companion object {
        fun withDampingRatio(mass: Double, stiffness: Double, ratio: Double = 1.0) =
            SpringDescription(mass, stiffness, ratio * 2.0 * sqrt(mass * stiffness))

        /** [durationMillis] as Flutter's `Duration(milliseconds:)`. */
        fun withDurationAndBounce(durationMillis: Long = 500, bounce: Double = 0.0): SpringDescription {
            val seconds = durationMillis / 1000.0
            val mass = 1.0
            val stiffness = (4 * PI * PI * mass) / seconds.pow(2)
            val dampingRatio = if (bounce > 0) 1.0 - bounce else 1 / (bounce + 1)
            return SpringDescription(mass, stiffness, dampingRatio * 2.0 * sqrt(mass * stiffness))
        }
    }
}

enum class SpringType { CriticallyDamped, UnderDamped, OverDamped }

private interface SpringSolution {
    fun x(t: Double): Double
    fun dx(t: Double): Double
    val type: SpringType
}

private fun springSolution(spring: SpringDescription, distance: Double, velocity: Double): SpringSolution {
    val cmk = spring.damping * spring.damping - 4 * spring.mass * spring.stiffness
    return when {
        cmk > 0.0 -> {
            val r1 = (-spring.damping - sqrt(cmk)) / (2.0 * spring.mass)
            val r2 = (-spring.damping + sqrt(cmk)) / (2.0 * spring.mass)
            val c2 = (velocity - r1 * distance) / (r2 - r1)
            val c1 = distance - c2
            object : SpringSolution {
                override fun x(t: Double) = c1 * E.pow(r1 * t) + c2 * E.pow(r2 * t)
                override fun dx(t: Double) = c1 * r1 * E.pow(r1 * t) + c2 * r2 * E.pow(r2 * t)
                override val type = SpringType.OverDamped
            }
        }
        cmk < 0.0 -> {
            val w = sqrt(4.0 * spring.mass * spring.stiffness - spring.damping * spring.damping) / (2.0 * spring.mass)
            val r = -(spring.damping / 2.0 / spring.mass)
            val c1 = distance
            val c2 = (velocity - r * distance) / w
            object : SpringSolution {
                override fun x(t: Double) = E.pow(r * t) * (c1 * cos(w * t) + c2 * sin(w * t))
                override fun dx(t: Double): Double {
                    val power = E.pow(r * t)
                    val cosine = cos(w * t)
                    val sine = sin(w * t)
                    return power * (c2 * w * cosine - c1 * w * sine) + r * power * (c2 * sine + c1 * cosine)
                }
                override val type = SpringType.UnderDamped
            }
        }
        else -> {
            val r = -spring.damping / (2.0 * spring.mass)
            val c1 = distance
            val c2 = velocity - (r * distance)
            object : SpringSolution {
                override fun x(t: Double) = (c1 + c2 * t) * E.pow(r * t)
                override fun dx(t: Double): Double {
                    val power = E.pow(r * t)
                    return r * (c1 + c2 * t) * power + c2 * power
                }
                override val type = SpringType.CriticallyDamped
            }
        }
    }
}

open class SpringSimulation(
    spring: SpringDescription,
    start: Double,
    end: Double,
    velocity: Double,
    private val snapToEnd: Boolean = false,
    tolerance: Tolerance = Tolerance.DEFAULT,
) : Simulation(tolerance) {
    protected val endPosition = end
    private val solution = springSolution(spring, start - end, velocity)
    val type: SpringType get() = solution.type

    override fun x(time: Double): Double =
        if (snapToEnd && isDone(time)) endPosition else endPosition + solution.x(time)

    override fun dx(time: Double): Double = if (snapToEnd && isDone(time)) 0.0 else solution.dx(time)

    override fun isDone(time: Double): Boolean =
        nearZero(solution.x(time), tolerance.distance) && nearZero(solution.dx(time), tolerance.velocity)
}

class ScrollSpringSimulation(
    spring: SpringDescription, start: Double, end: Double, velocity: Double,
    tolerance: Tolerance = Tolerance.DEFAULT,
) : SpringSimulation(spring, start, end, velocity, tolerance = tolerance) {
    override fun x(time: Double) = if (isDone(time)) endPosition else super.x(time)
}

class InterpolationSimulation(
    private val begin: Double,
    private val end: Double,
    durationMillis: Double,
    private val curve: Curve,
    scale: Double = 1.0,
) : Simulation() {
    private val durationInSeconds = durationMillis * scale / 1000.0

    override fun x(time: Double): Double {
        val t = (time / durationInSeconds).coerceIn(0.0, 1.0)
        return when (t) {
            0.0 -> begin
            1.0 -> end
            else -> begin + (end - begin) * curve.transform(t)
        }
    }

    override fun dx(time: Double): Double {
        val epsilon = tolerance.time
        return (x(time + epsilon) - x(time - epsilon)) / (2 * epsilon)
    }

    override fun isDone(time: Double) = time > durationInSeconds
}

/** Plays [spring] over the first [seconds] of an animation, easing out the
 * remaining residual so the curve still ends exactly at 1. */
class SpringCurve(spring: SpringDescription, val seconds: Double) : Curve() {
    private val simulation = SpringSimulation(spring, 0.0, 1.0, 0.0)
    private val residual = 1 - simulation.x(seconds)
    override fun transformInternal(t: Double) = simulation.x(t * seconds) + residual * t
}

/** Ends [simulation] at [end], where a controller would hold an overshoot. */
class ArrivingSimulation(val simulation: Simulation, val end: Double) : Simulation(simulation.tolerance) {
    private val start = simulation.x(0.0)
    override fun x(time: Double) = simulation.x(time)
    override fun dx(time: Double) = simulation.dx(time)
    override fun isDone(time: Double) =
        simulation.isDone(time) || (start != end && (x(time) - end) * (start - end) <= 0)
}

val dropletSpring = SpringDescription.withDampingRatio(mass = 1.0, stiffness = 165.0, ratio = 0.8)

/** Rises to 1 at [peak] and back, as iOS 27's droplets overshoot and swell. */
fun riseAndFall(time: Double, peak: Double, sharpness: Double): Double {
    if (time <= 0) return 0.0
    val x = time / peak
    return x.pow(sharpness) * exp(sharpness * (1 - x))
}
