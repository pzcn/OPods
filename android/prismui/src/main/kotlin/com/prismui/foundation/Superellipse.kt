// Port of Flutter's Impeller RoundSuperellipseParam (round_superellipse_param.cc,
// Copyright 2013 The Flutter Authors, BSD 3-Clause), so rounded superellipses
// trace exactly the outline Flutter draws.
package com.prismui.foundation

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

private const val EH_CLOSE_ENOUGH = 1e-3f
private const val GAP_FACTOR = 0.29289321881f

private data class P(val x: Float, val y: Float) {
    operator fun plus(o: P) = P(x + o.x, y + o.y)
    operator fun minus(o: P) = P(x - o.x, y - o.y)
    operator fun times(s: Float) = P(x * s, y * s)
    operator fun times(o: P) = P(x * o.x, y * o.y)
    operator fun div(s: Float) = P(x / s, y / s)
    operator fun div(o: P) = P(x / o.x, y / o.y)
    fun length() = sqrt(x * x + y * y)
    fun normalize(): P { val l = length(); return if (l == 0f) this else P(x / l, y / l) }
    fun abs() = P(abs(x), abs(y))
    fun cross(o: P) = x * o.y - y * o.x
    fun dot(o: P) = x * o.x + y * o.y
    fun angleTo(o: P) = atan2(cross(o), dot(o))
    fun rotate(a: Float): P { val c = cos(a); val s = sin(a); return P(x * c - y * s, x * s + y * c) }
    fun flip() = P(y, x)
    fun distSq(o: P): Float { val dx = x - o.x; val dy = y - o.y; return dx * dx + dy * dy }
}

private class Octant(
    val offset: P,
    val seA: Float,
    val seN: Float,
    val seMaxTheta: Float = 0f,
    val circleStart: P,
    val circleCenter: P = P(0f, 0f),
    val circleMaxAngle: Float = 0f,
    val circleRadius: Float = 0f,
)

private class Quadrant(val offset: P, val signedScale: P, val top: Octant, val right: Octant)

private val precomputed = arrayOf(
    floatArrayOf(2.00000000f, 1.13276676f),
    floatArrayOf(2.18349805f, 1.20311921f),
    floatArrayOf(2.33888662f, 1.28698796f),
    floatArrayOf(2.48660575f, 1.36351941f),
    floatArrayOf(2.62226596f, 1.44717976f),
    floatArrayOf(2.75148990f, 1.53385819f),
    floatArrayOf(3.36298265f, 1.98288283f),
    floatArrayOf(4.08649929f, 2.23811846f),
    floatArrayOf(4.85481134f, 2.47563463f),
    floatArrayOf(5.62945551f, 2.72948597f),
    floatArrayOf(6.43023796f, 2.98020421f),
)

private fun computeNAndXj(inRatio: Float): FloatArray {
    val n0 = precomputed.size
    if (inRatio > 5.00f) {
        val n = 1.559599389f * (inRatio - 5.00f) + precomputed[n0 - 1][0]
        val kxj = 0.522807185f * (inRatio - 5.00f) + precomputed[n0 - 1][1]
        return floatArrayOf(n, 1 - 1 / kxj)
    }
    val ratio = inRatio.coerceIn(2.00f, 5.00f)
    val steps = if (ratio < 2.50f) (ratio - 2.00f) * 10f else (ratio - 2.50f) * 2f + 6f - 1f
    val left = floor(steps).toInt().coerceIn(0, n0 - 2)
    val frac = steps - left
    val n = (1 - frac) * precomputed[left][0] + frac * precomputed[left + 1][0]
    val kxj = (1 - frac) * precomputed[left][1] + frac * precomputed[left + 1][1]
    return floatArrayOf(n, 1 - 1 / kxj)
}

private fun findCircleCenter(a: P, b: P, r: Float): P {
    val aToB = b - a
    val m = (a + b) / 2f
    val cToM = P(-aToB.y, aToB.x)
    val distanceAm = aToB.length() / 2
    val distanceCm = sqrt(r * r - distanceAm * distanceAm)
    return m - cToM.normalize() * distanceCm
}

private fun computeOctant(center: P, a: Float, radius: Float): Octant {
    if (radius <= EH_CLOSE_ENOUGH) {
        return Octant(offset = center, seA = a, seN = 0f, circleStart = P(a, a))
    }
    val ratio = a * 2 / radius
    val g = GAP_FACTOR * radius
    val v = computeNAndXj(ratio)
    val n = v[0]
    val xJ = v[1] * a
    val yJ = (1 - v[1].pow(n)).pow(1 / n) * a
    val maxTheta = asin(v[1].pow(n / 2))
    val tanPhiJ = (xJ / yJ).pow(n - 1)
    val d = (xJ - tanPhiJ * yJ) / (1 - tanPhiJ)
    val r = (a - d - g) * sqrt(2f)
    val pointM = P(a - g, a - g)
    val pointJ = P(xJ, yJ)
    val circleCenter = findCircleCenter(pointJ, pointM, r)
    val circleMaxAngle = (pointM - circleCenter).angleTo(pointJ - circleCenter)
    return Octant(center, a, n, maxTheta, pointJ, circleCenter, circleMaxAngle, r)
}

private fun computeQuadrant(center: P, corner: P, inRadii: P, sign: P): Quadrant {
    val cornerVector = corner - center
    val radii = P(min(abs(inRadii.x), abs(cornerVector.x)), min(abs(inRadii.y), abs(cornerVector.y)))
    val normRadius = min(radii.x, radii.y)
    val forwardScale = if (normRadius == 0f) P(1f, 1f) else radii / normRadius
    val normHalfSize = cornerVector.abs() / forwardScale
    val raw = cornerVector / normHalfSize
    val signedScale = P(if (raw.x.isNaN()) sign.x else raw.x, if (raw.y.isNaN()) sign.y else raw.y)
    val c = normHalfSize.x - normHalfSize.y
    return Quadrant(
        offset = center,
        signedScale = signedScale,
        top = computeOctant(P(0f, -c), normHalfSize.x, normRadius),
        right = computeOctant(P(c, 0f), normHalfSize.y, normRadius),
    )
}

private val bezierFactors = arrayOf(
    floatArrayOf(0.7078f, 8.3194f), floatArrayOf(0.7895f, 2.4523f), floatArrayOf(0.8379f, 1.8528f),
    floatArrayOf(0.8701f, 1.6891f), floatArrayOf(0.8932f, 1.5806f), floatArrayOf(0.9107f, 1.5043f),
    floatArrayOf(0.9244f, 1.4470f), floatArrayOf(0.9355f, 1.4037f), floatArrayOf(0.9448f, 1.3701f),
    floatArrayOf(0.9526f, 1.3431f), floatArrayOf(0.9594f, 1.3212f), floatArrayOf(0.9653f, 1.3032f),
    floatArrayOf(0.9705f, 1.2880f),
)

private fun superellipseBezierFactors(inN: Float, xJOverA: Float, yJOverA: Float): FloatArray {
    val num = bezierFactors.size
    val maxN = 2f + (num - 1)
    val n = if (inN >= maxN) maxN else inN
    val steps = ((n - 2f) / 1f).coerceIn(0f, (num - 1).toFloat())
    val left = floor(steps).toInt().coerceIn(0, num - 2)
    val frac = steps - left
    val weight1 = (1f - frac) * bezierFactors[left][0] + frac * bezierFactors[left + 1][0] * sqrt(n)
    val weight2 = (1f - frac) * bezierFactors[left][1] + frac * bezierFactors[left + 1][1] * xJOverA
    val yHProportion = sqrt(n)
    val yHOverA = (1f * yHProportion + yJOverA) / (yHProportion + 1f)
    return floatArrayOf(weight1, weight2, yHOverA)
}

private fun intersection(p1: P, k1: Float, p2: P, k2: Float): P {
    if (abs(k1 - k2) < EH_CLOSE_ENOUGH) return (p1 + p2) / 2f
    val x = (k1 * p1.x - k2 * p2.x + p2.y - p1.y) / (k1 - k2)
    val y = k1 * (x - p1.x) + p1.y
    return P(x, y)
}

/** Receives the outline in absolute coordinates. */
private class Receiver(val path: Path) {
    var cur = P(0f, 0f)
    fun moveTo(p: P) { path.moveTo(p.x, p.y); cur = p }
    fun lineTo(p: P) { path.lineTo(p.x, p.y); cur = p }
    fun cubicTo(c1: P, c2: P, p: P) { path.cubicTo(c1.x, c1.y, c2.x, c2.y, p.x, p.y); cur = p }

    /** A conic, chopped in four and each quarter traced as a cubic. */
    fun conicTo(c: P, p: P, w: Float) { conic(cur, c, p, w, 2); cur = p }

    private fun conic(p0: P, c: P, p2: P, w: Float, depth: Int) {
        if (depth == 0) {
            val k = 4f * w / (3f * (1f + w))
            val c1 = p0 + (c - p0) * k
            val c2 = p2 + (c - p2) * k
            path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
            return
        }
        val scale = 1f / (1f + w)
        val l = (p0 + c * w) * scale
        val r = (c * w + p2) * scale
        val m = (p0 + c * (2 * w) + p2) * (1f / (2f + 2f * w))
        val nw = sqrt((1f + w) / 2f)
        conic(p0, l, m, nw, depth - 1)
        conic(m, r, p2, nw, depth - 1)
    }
}

private class Transform(val scale: P, val translate: P) {
    fun apply(p: P) = p * scale + translate
}

private class Builder(val r: Receiver) {
    fun addQuadrant(param: Quadrant, reverse: Boolean, scaleSign: P = P(1f, 1f)) {
        val scale = param.signedScale * scaleSign
        if (param.top.seN < 2 || param.right.seN < 2) {
            val t = Transform(scale, param.offset)
            r.lineTo(t.apply(param.top.offset + P(param.top.seA, param.top.seA)))
            if (!reverse) {
                r.lineTo(t.apply(param.right.offset + P(param.right.seA, 0f)))
            } else {
                r.lineTo(t.apply(param.top.offset + P(0f, param.top.seA)))
            }
            return
        }
        if (!reverse) {
            addOctant(param.top, reverse = false, flip = false, scale, param.offset)
            addOctant(param.right, reverse = true, flip = true, scale, param.offset)
        } else {
            addOctant(param.right, reverse = false, flip = true, scale, param.offset)
            addOctant(param.top, reverse = true, flip = false, scale, param.offset)
        }
    }

    private fun addOctant(param: Octant, reverse: Boolean, flip: Boolean, scale: P, translate: P) {
        // Flutter flips before translating by the octant offset:
        // transform = external * translate(offset) * flip.
        fun t(p: P): P {
            val q = if (flip) p.flip() else p
            return (q + param.offset) * scale + translate
        }
        val circle = circularArcPoints(param)
        val se = superellipseArcPoints(param)
        if (!reverse) {
            r.conicTo(t(se[0].c), t(se[0].p2), se[0].w)
            r.conicTo(t(se[1].c), t(se[1].p2), se[1].w)
            r.cubicTo(t(circle[1]), t(circle[2]), t(circle[3]))
        } else {
            r.cubicTo(t(circle[2]), t(circle[1]), t(circle[0]))
            r.conicTo(t(se[1].c), t(se[1].p1), se[1].w)
            r.conicTo(t(se[0].c), t(se[0].p1), se[0].w)
        }
    }

    private class Conic(val p1: P, val c: P, val p2: P, val w: Float)

    private fun superellipseArcPoints(param: Octant): Array<Conic> {
        val a = P(0f, param.seA)
        val j = param.circleStart
        val f = superellipseBezierFactors(param.seN, j.x / param.seA, j.y / param.seA)
        val yHOverA = f[2]
        val h = P((1f - yHOverA.pow(param.seN)).pow(1f / param.seN) * param.seA, yHOverA * param.seA)
        val kA = 0f
        val kJ = -(j.x / j.y).pow(param.seN - 1f)
        val kH = -(h.x / h.y).pow(param.seN - 1f)
        return arrayOf(
            Conic(a, intersection(a, kA, h, kH), h, f[0]),
            Conic(h, intersection(h, kH, j, kJ), j, f[1]),
        )
    }

    private fun circularArcPoints(param: Octant): Array<P> {
        val startVector = param.circleStart - param.circleCenter
        val endVector = startVector.rotate(-param.circleMaxAngle)
        val circleEnd = param.circleCenter + endVector
        val startTangent = P(startVector.y, -startVector.x).normalize()
        val endTangent = P(-endVector.y, endVector.x).normalize()
        val bezierFactor = tan(param.circleMaxAngle / 4) * 4 / 3
        val radius = startVector.length()
        return arrayOf(
            param.circleStart,
            param.circleStart + startTangent * (bezierFactor * radius),
            circleEnd + endTangent * (bezierFactor * radius),
            circleEnd,
        )
    }
}

private fun split(left: Float, right: Float, ratioLeft: Float, ratioRight: Float): Float {
    if (ratioLeft == 0f && ratioRight == 0f) return (left + right) / 2
    return (left * ratioRight + right * ratioLeft) / (ratioLeft + ratioRight)
}

/** Per-corner radii, as Flutter's `BorderRadius` resolves them (x, y each). */
data class CornerRadii(
    val topLeft: CornerRadius = CornerRadius.Zero,
    val topRight: CornerRadius = CornerRadius.Zero,
    val bottomRight: CornerRadius = CornerRadius.Zero,
    val bottomLeft: CornerRadius = CornerRadius.Zero,
) {
    val isZero get() = this == ZERO

    fun scaled(t: Float) = CornerRadii(topLeft * t, topRight * t, bottomRight * t, bottomLeft * t)

    fun inflate(delta: Float): CornerRadii {
        fun f(r: CornerRadius) = CornerRadius(maxOf(0f, r.x + delta), maxOf(0f, r.y + delta))
        return CornerRadii(f(topLeft), f(topRight), f(bottomRight), f(bottomLeft))
    }

    companion object {
        val ZERO = CornerRadii()
        fun all(r: Float) = CornerRadius(r).let { CornerRadii(it, it, it, it) }
        fun vertical(top: Float = 0f, bottom: Float = 0f) =
            CornerRadii(CornerRadius(top), CornerRadius(top), CornerRadius(bottom), CornerRadius(bottom))
        fun only(topLeft: Float = 0f, topRight: Float = 0f, bottomRight: Float = 0f, bottomLeft: Float = 0f) =
            CornerRadii(CornerRadius(topLeft), CornerRadius(topRight), CornerRadius(bottomRight), CornerRadius(bottomLeft))

        fun lerp(a: CornerRadii, b: CornerRadii, t: Float): CornerRadii {
            fun l(x: CornerRadius, y: CornerRadius) = CornerRadius(x.x + (y.x - x.x) * t, x.y + (y.y - x.y) * t)
            return CornerRadii(l(a.topLeft, b.topLeft), l(a.topRight, b.topRight), l(a.bottomRight, b.bottomRight), l(a.bottomLeft, b.bottomLeft))
        }
    }
}

private fun CornerRadius.isEmptyRadius() = x <= 0f || y <= 0f

/** RoundingRadii::Scaled: keeps adjacent radii within the side they share. */
private fun scaledRadii(rect: Rect, radii: CornerRadii): CornerRadii {
    if (rect.width <= 0f || rect.height <= 0f) return CornerRadii.ZERO
    fun norm(r: CornerRadius) = if (r.isEmptyRadius()) CornerRadius.Zero else r
    val tl = norm(radii.topLeft); val tr = norm(radii.topRight)
    val br = norm(radii.bottomRight); val bl = norm(radii.bottomLeft)
    if (tl == CornerRadius.Zero && tr == CornerRadius.Zero && br == CornerRadius.Zero && bl == CornerRadius.Zero) {
        return CornerRadii.ZERO
    }
    var scale = 1f
    fun adjust(r1: Float, r2: Float, dim: Float) {
        if (r1 + r2 > dim) scale = min(scale, dim / (r1 + r2))
    }
    adjust(tl.x, tr.x, rect.width)
    adjust(bl.x, br.x, rect.width)
    adjust(tl.y, bl.y, rect.height)
    adjust(tr.y, br.y, rect.height)
    val r = CornerRadii(tl, tr, br, bl)
    return if (scale < 1f) r.scaled(scale) else r
}

private fun CornerRadius.toP() = P(x, y)

/** Adds Flutter's rounded superellipse of [radii] in [rect] to [path]. */
fun Path.addRoundedSuperellipse(rect: Rect, radii: CornerRadii) {
    val bounds = Rect(min(rect.left, rect.right), min(rect.top, rect.bottom), maxOf(rect.left, rect.right), maxOf(rect.top, rect.bottom))
    val r = scaledRadii(bounds, radii)
    if (r.isZero) {
        addRect(bounds)
        return
    }
    val receiver = Receiver(this)
    val builder = Builder(receiver)
    val c = P(bounds.center.x, bounds.center.y)
    val same = r.topLeft == r.topRight && r.topLeft == r.bottomLeft && r.topLeft == r.bottomRight
    if (same) {
        val q = computeQuadrant(c, P(bounds.right, bounds.top), r.topRight.toP(), P(-1f, 1f))
        val start = q.offset + q.signedScale * (q.top.offset + P(0f, q.top.seA))
        receiver.moveTo(start)
        builder.addQuadrant(q, false, P(1f, 1f))
        builder.addQuadrant(q, true, P(1f, -1f))
        builder.addQuadrant(q, false, P(-1f, -1f))
        builder.addQuadrant(q, true, P(-1f, 1f))
        receiver.lineTo(start)
        close()
        return
    }
    val topSplit = split(bounds.left, bounds.right, r.topLeft.x, r.topRight.x)
    val rightSplit = split(bounds.top, bounds.bottom, r.topRight.y, r.bottomRight.y)
    val bottomSplit = split(bounds.left, bounds.right, r.bottomLeft.x, r.bottomRight.x)
    val leftSplit = split(bounds.top, bounds.bottom, r.topLeft.y, r.bottomLeft.y)
    val topRight = computeQuadrant(P(topSplit, rightSplit), P(bounds.right, bounds.top), r.topRight.toP(), P(1f, -1f))
    val bottomRight = computeQuadrant(P(bottomSplit, rightSplit), P(bounds.right, bounds.bottom), r.bottomRight.toP(), P(1f, 1f))
    val bottomLeft = computeQuadrant(P(bottomSplit, leftSplit), P(bounds.left, bounds.bottom), r.bottomLeft.toP(), P(-1f, 1f))
    val topLeft = computeQuadrant(P(topSplit, leftSplit), P(bounds.left, bounds.top), r.topLeft.toP(), P(-1f, -1f))
    val start = topRight.offset + topRight.signedScale * (topRight.top.offset + P(0f, topRight.top.seA))
    receiver.moveTo(start)
    builder.addQuadrant(topRight, false)
    builder.addQuadrant(bottomRight, true)
    builder.addQuadrant(bottomLeft, false)
    builder.addQuadrant(topLeft, true)
    receiver.lineTo(start)
    close()
}

fun roundedSuperellipsePath(rect: Rect, radii: CornerRadii): Path =
    Path().apply { addRoundedSuperellipse(rect, radii) }
