// Flutter's curves (packages/flutter/lib/src/animation/curves.dart,
// Copyright 2014 The Flutter Authors, BSD 3-Clause), evaluated the same way.
package com.prismui.animation

import androidx.compose.animation.core.Easing
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

abstract class Curve : Easing {
    fun transform(t: Double): Double {
        if (t == 0.0 || t == 1.0) return t
        return transformInternal(t)
    }

    protected abstract fun transformInternal(t: Double): Double

    override fun transform(fraction: Float): Float = transform(fraction.toDouble()).toFloat()

    val flipped: Curve get() = FlippedCurve(this)
}

object Linear : Curve() {
    override fun transformInternal(t: Double) = t
}

class Cubic(val a: Double, val b: Double, val c: Double, val d: Double) : Curve() {
    constructor(a: Number, b: Number, c: Number, d: Number) :
        this(a.toDouble(), b.toDouble(), c.toDouble(), d.toDouble())

    private fun evaluateCubic(a: Double, b: Double, m: Double): Double =
        3 * a * (1 - m) * (1 - m) * m + 3 * b * (1 - m) * m * m + m * m * m

    override fun transformInternal(t: Double): Double {
        var start = 0.0
        var end = 1.0
        while (true) {
            val midpoint = (start + end) / 2
            val estimate = evaluateCubic(a, c, midpoint)
            if (abs(t - estimate) < 0.001) return evaluateCubic(b, d, midpoint)
            if (estimate < t) start = midpoint else end = midpoint
        }
    }

    override fun equals(other: Any?) = other is Cubic && a == other.a && b == other.b && c == other.c && d == other.d
    override fun hashCode() = listOf(a, b, c, d).hashCode()
}

class ThreePointCubic(
    val a1x: Double, val a1y: Double,
    val b1x: Double, val b1y: Double,
    val mx: Double, val my: Double,
    val a2x: Double, val a2y: Double,
    val b2x: Double, val b2y: Double,
) : Curve() {
    override fun transformInternal(t: Double): Double {
        val firstCurve = t < mx
        val scaleX = if (firstCurve) mx else 1.0 - mx
        val scaleY = if (firstCurve) my else 1.0 - my
        val scaledT = (t - (if (firstCurve) 0.0 else mx)) / scaleX
        return if (firstCurve) {
            Cubic(a1x / scaleX, a1y / scaleY, b1x / scaleX, b1y / scaleY).transform(scaledT) * scaleY
        } else {
            Cubic(
                (a2x - mx) / scaleX, (a2y - my) / scaleY,
                (b2x - mx) / scaleX, (b2y - my) / scaleY,
            ).transform(scaledT) * scaleY + my
        }
    }
}

class Interval(val begin: Double, val end: Double, val curve: Curve = Linear) : Curve() {
    constructor(begin: Number, end: Number, curve: Curve = Linear) : this(begin.toDouble(), end.toDouble(), curve)

    override fun transformInternal(t: Double): Double {
        val v = ((t - begin) / (end - begin)).coerceIn(0.0, 1.0)
        if (v == 0.0 || v == 1.0) return v
        return curve.transform(v)
    }
}

class FlippedCurve(val curve: Curve) : Curve() {
    override fun transformInternal(t: Double) = 1.0 - curve.transform(1.0 - t)
}

class ElasticOutCurve(val period: Double = 0.4) : Curve() {
    override fun transformInternal(t: Double): Double {
        val s = period / 4.0
        return 2.0.pow(-10 * t) * sin((t - s) * (PI * 2.0) / period) + 1.0
    }
}

/** Flutter's DecelerateCurve. */
object Decelerate : Curve() {
    override fun transformInternal(t: Double): Double {
        val u = 1.0 - t
        return 1.0 - u * u
    }
}

/** A curve from any function, for custom curves such as SpringCurve. */
class FunctionCurve(private val f: (Double) -> Double) : Curve() {
    override fun transformInternal(t: Double) = f(t)
}

object Curves {
    val linear: Curve = Linear
    val decelerate: Curve = Decelerate
    val ease = Cubic(0.25, 0.1, 0.25, 1.0)
    val easeIn = Cubic(0.42, 0.0, 1.0, 1.0)
    val easeInCubic = Cubic(0.55, 0.055, 0.675, 0.19)
    val easeInBack = Cubic(0.6, -0.28, 0.735, 0.045)
    val easeOut = Cubic(0.0, 0.0, 0.58, 1.0)
    val easeOutCubic = Cubic(0.215, 0.61, 0.355, 1.0)
    val easeOutBack = Cubic(0.175, 0.885, 0.32, 1.275)
    val easeInOut = Cubic(0.42, 0.0, 0.58, 1.0)
    val easeInOutCubic = Cubic(0.645, 0.045, 0.355, 1.0)
    val fastOutSlowIn = Cubic(0.4, 0.0, 0.2, 1.0)
    val easeInOutCubicEmphasized = ThreePointCubic(
        0.05, 0.0, 0.133333, 0.06, 0.166666, 0.4, 0.208333, 0.82, 0.25, 1.0,
    )
}

/** Material 3's easing curves, the ones the components move on. */
object Easings {
    val emphasizedDecelerate = Cubic(0.05, 0.7, 0.1, 1.0)
    val legacyDecelerate = Cubic(0.0, 0.0, 0.2, 1.0)
    val standard = Cubic(0.2, 0.0, 0.0, 1.0)
    val standardAccelerate = Cubic(0.3, 0.0, 1.0, 1.0)
    val standardDecelerate = Cubic(0.0, 0.0, 0.0, 1.0)
}
