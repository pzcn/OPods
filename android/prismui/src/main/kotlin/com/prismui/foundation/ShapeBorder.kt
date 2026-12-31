package com.prismui.foundation

import android.graphics.BlurMaskFilter
import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.max

/** Flutter's BorderSide; widths are in dp. */
@Immutable
data class BorderSide(
    val color: Color = Color(0xFF000000),
    val width: Float = 1f,
    val strokeAlign: Float = STROKE_ALIGN_INSIDE,
    val none: Boolean = false,
) {
    val strokeInset: Float get() = if (none) 0f else width * (1 - (1 + strokeAlign) / 2)
    val strokeOutset: Float get() = if (none) 0f else width * (1 + strokeAlign) / 2

    fun scale(t: Float) = copy(width = max(0f, width * t))

    companion object {
        const val STROKE_ALIGN_INSIDE = -1f
        const val STROKE_ALIGN_CENTER = 0f
        const val STROKE_ALIGN_OUTSIDE = 1f
        val None = BorderSide(color = Color(0x00000000), width = 0f, none = true)

        fun lerp(a: BorderSide, b: BorderSide, t: Float): BorderSide {
            if (t == 0f) return a
            if (t == 1f) return b
            val width = a.width + (b.width - a.width) * t
            if (width < 0f) return None
            if (a.none && b.none) return None
            val ca = if (a.none) b.color.copy(alpha = 0f) else a.color
            val cb = if (b.none) a.color.copy(alpha = 0f) else b.color
            return BorderSide(
                color = lerp(ca, cb, t),
                width = width,
                strokeAlign = a.strokeAlign + (b.strokeAlign - a.strokeAlign) * t,
            )
        }
    }
}

/**
 * Flutter's ShapeBorder, in dp. Paths are built in pixels: callers hand the
 * rect in pixels and the density to scale dp values by.
 */
@Immutable
abstract class ShapeBorder {
    abstract val side: BorderSide

    abstract fun getOuterPath(rect: Rect, density: Float): Path

    open fun getInnerPath(rect: Rect, density: Float): Path = getOuterPath(rect, density)

    abstract fun copyWith(side: BorderSide = this.side): ShapeBorder

    /** Paints [side] around [rect], as Flutter's `ShapeBorder.paint`. */
    abstract fun paint(scope: DrawScope, rect: Rect)

    open fun lerpTo(b: ShapeBorder, t: Float): ShapeBorder = if (t < 0.5f) this else b

    /** A Compose shape tracing the outer path. */
    fun asShape(): Shape = ShapeBorderShape(this)
}

private class ShapeBorderShape(val border: ShapeBorder) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(border.getOuterPath(Rect(Offset.Zero, size), density.density))

    override fun equals(other: Any?) = other is ShapeBorderShape && other.border == border
    override fun hashCode() = border.hashCode()
}

private fun Rect.inflate(d: Float) = Rect(left - d, top - d, right + d, bottom + d)

/** Flutter's RoundedSuperellipseBorder, radii in dp. */
@Immutable
data class RoundedSuperellipseBorder(
    val radii: CornerRadii = CornerRadii.ZERO,
    override val side: BorderSide = BorderSide.None,
) : ShapeBorder() {
    private fun px(density: Float) = radii.scaled(density)

    override fun getOuterPath(rect: Rect, density: Float): Path =
        if (radii.isZero) Path().apply { addRect(rect) } else roundedSuperellipsePath(rect, px(density))

    override fun getInnerPath(rect: Rect, density: Float): Path {
        val inset = side.strokeInset * density
        return if (radii.isZero) Path().apply { addRect(rect.inflate(-inset)) }
        else roundedSuperellipsePath(rect.inflate(-inset), px(density).inflate(-inset))
    }

    override fun copyWith(side: BorderSide) = copy(side = side)

    override fun paint(scope: DrawScope, rect: Rect) {
        if (side.none || side.width == 0f && side.color.alpha == 0f) return
        val d = scope.density
        val offset = (side.strokeOutset - side.strokeInset) / 2 * d
        val strokeWidth = side.width * d
        val path = if (radii.isZero) Path().apply { addRect(rect.inflate(offset)) }
        else roundedSuperellipsePath(rect.inflate(offset), px(d).inflate(offset))
        // A zero width is Flutter's hairline: one device pixel.
        scope.drawPath(path, side.color, style = Stroke(width = if (strokeWidth == 0f) 1f else strokeWidth))
    }

    override fun lerpTo(b: ShapeBorder, t: Float): ShapeBorder =
        if (b is RoundedSuperellipseBorder) RoundedSuperellipseBorder(
            CornerRadii.lerp(radii, b.radii, t),
            BorderSide.lerp(side, b.side, t),
        ) else super.lerpTo(b, t)
}

/** Flutter's CircleBorder (eccentricity 0). */
@Immutable
data class CircleBorder(override val side: BorderSide = BorderSide.None) : ShapeBorder() {
    private fun circle(rect: Rect, inset: Float): Path {
        val r = rect.minDimension / 2 - inset
        return Path().apply { addOval(Rect(rect.center, r)) }
    }

    override fun getOuterPath(rect: Rect, density: Float) = circle(rect, 0f)
    override fun getInnerPath(rect: Rect, density: Float) = circle(rect, side.strokeInset * density)
    override fun copyWith(side: BorderSide) = copy(side = side)

    override fun paint(scope: DrawScope, rect: Rect) {
        if (side.none) return
        val d = scope.density
        val delta = (side.strokeOutset - side.strokeInset) / 2 * d
        val r = rect.minDimension / 2 + delta
        val w = side.width * d
        scope.drawCircle(side.color, r, rect.center, style = Stroke(if (w == 0f) 1f else w))
    }
}

/** Flutter's BoxShadow, in dp. */
@Immutable
data class BoxShadow(
    val color: Color = Color(0xFF000000),
    val offset: Offset = Offset.Zero,
    val blurRadius: Float = 0f,
    val spreadRadius: Float = 0f,
    val outer: Boolean = false,
) {
    /** Flutter's `BoxShadow.convertRadiusToSigma`. */
    val blurSigma: Float get() = if (blurRadius > 0f) blurRadius * 0.57735f + 0.5f else 0f

    fun scale(t: Float) = copy(offset = offset * t, blurRadius = blurRadius * t, spreadRadius = spreadRadius * t)

    companion object {
        fun lerpList(a: List<BoxShadow>, b: List<BoxShadow>, t: Float): List<BoxShadow> {
            val n = max(a.size, b.size)
            return List(n) { i ->
                val x = a.getOrNull(i)
                val y = b.getOrNull(i)
                when {
                    x == null -> y!!.scale(t)
                    y == null -> x.scale(1 - t)
                    else -> BoxShadow(
                        lerp(x.color, y.color, t),
                        x.offset + (y.offset - x.offset) * t,
                        x.blurRadius + (y.blurRadius - x.blurRadius) * t,
                        x.spreadRadius + (y.spreadRadius - x.spreadRadius) * t,
                    )
                }
            }
        }
    }
}

/**
 * Paints [shadows] under [shape] in [rect] (pixels), as Flutter's
 * ShapeDecoration: each shadow is the shape's outer path, moved by its offset
 * and grown by its spread, blurred to the same sigma Flutter's mask filter
 * blurs it by.
 */
fun DrawScope.drawBoxShadows(shape: ShapeBorder, rect: Rect, shadows: List<BoxShadow>, densityPx: Float? = null) {
    if (shadows.isEmpty()) return
    // A nested layer recording cannot read its own density; a caller there hands it in.
    val d = densityPx ?: density
    drawIntoCanvas { canvas ->
        for (s in shadows) {
            if (s.color.alpha == 0f) continue
            val r = Rect(
                rect.left + s.offset.x * d - s.spreadRadius * d,
                rect.top + s.offset.y * d - s.spreadRadius * d,
                rect.right + s.offset.x * d + s.spreadRadius * d,
                rect.bottom + s.offset.y * d + s.spreadRadius * d,
            )
            val path = shape.getOuterPath(r, d)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = s.color.toArgb()
                style = android.graphics.Paint.Style.FILL
            }
            if (s.blurRadius > 0f) {
                // Flutter's sigma is in logical pixels and scales with the
                // canvas; Android's filter takes a radius it maps to a sigma
                // of radius * 0.57735 + 0.5 device pixels.
                val sigmaPx = s.blurSigma * d
                val radiusPx = max(0.01f, (sigmaPx - 0.5f) / 0.57735f)
                paint.maskFilter = BlurMaskFilter(
                    radiusPx,
                    if (s.outer) BlurMaskFilter.Blur.OUTER else BlurMaskFilter.Blur.NORMAL,
                )
            }
            canvas.nativeCanvas.drawPath(path.asAndroidPathCompat(), paint)
        }
    }
}

internal fun Path.asAndroidPathCompat(): android.graphics.Path = (this as androidx.compose.ui.graphics.AndroidPath).internalPath

/**
 * Flutter's `Canvas.drawShadow` as Impeller draws it (PhysicalShape,
 * Material elevation): a single tonal spot, the path dropped by [elevation]
 * and blurred by the sigma of a radius of [elevation], all in dp.
 */
fun DrawScope.drawPhysicalShadow(path: Path, color: Color, elevation: Float) {
    if (elevation <= 0f || color.alpha == 0f) return
    val d = density
    // SkShadowUtils::ComputeTonalColors on a quarter of the color's alpha.
    val a = color.alpha * 0.25f
    val mx = max(max(color.red, color.green), color.blue)
    val mn = kotlin.math.min(kotlin.math.min(color.red, color.green), color.blue)
    val lum = (mn + mx) * 0.5f
    val alphaAdjust = (2.6f + (-2.66667f + 1.06667f * a) * a) * a
    val colorAlpha = ((3.544762f + (-4.891428f + 2.3466f * lum) * lum) * lum * alphaAdjust).coerceIn(0f, 1f)
    val greyAlpha = (a * (1 - 0.4f * lum)).coerceIn(0f, 1f)
    val colorScale = colorAlpha * (1 - greyAlpha)
    val tonalAlpha = colorScale + greyAlpha
    val unpremul = if (tonalAlpha != 0f) colorScale / tonalAlpha else 0f
    val spot = Color(unpremul * color.red, unpremul * color.green, unpremul * color.blue, tonalAlpha)
    // Impeller's light radius (800 / 600 in integer math) is 1: a blur radius
    // of the elevation, converted to a sigma.
    val sigmaPx = (elevation * 0.57735f + 0.5f) * d
    val radiusPx = max(0.01f, (sigmaPx - 0.5f) / 0.57735f)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = spot.toArgb()
        style = android.graphics.Paint.Style.FILL
        maskFilter = BlurMaskFilter(radiusPx, BlurMaskFilter.Blur.NORMAL)
    }
    drawIntoCanvas { canvas ->
        canvas.nativeCanvas.save()
        canvas.nativeCanvas.translate(0f, elevation * d)
        canvas.nativeCanvas.drawPath(path.asAndroidPathCompat(), paint)
        canvas.nativeCanvas.restore()
    }
}
