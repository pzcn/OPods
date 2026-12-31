package com.prismui.foundation

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Constraints
import com.prismui.EdgeInsets
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Flutter's BoxConstraints, in dp. */
@Immutable
data class BoxConstraints(
    val minWidth: Float = 0f,
    val maxWidth: Float = Float.POSITIVE_INFINITY,
    val minHeight: Float = 0f,
    val maxHeight: Float = Float.POSITIVE_INFINITY,
) {
    val hasBoundedWidth get() = maxWidth < Float.POSITIVE_INFINITY
    val hasBoundedHeight get() = maxHeight < Float.POSITIVE_INFINITY
    val biggest get() = Size(constrainWidth(Float.POSITIVE_INFINITY), constrainHeight(Float.POSITIVE_INFINITY))
    val smallest get() = Size(constrainWidth(0f), constrainHeight(0f))

    fun constrainWidth(w: Float = Float.POSITIVE_INFINITY) = w.coerceIn(minWidth, max(minWidth, maxWidth))
    fun constrainHeight(h: Float = Float.POSITIVE_INFINITY) = h.coerceIn(minHeight, max(minHeight, maxHeight))
    fun constrain(s: Size) = Size(constrainWidth(s.width), constrainHeight(s.height))

    /** The constraints closest to these that respect [constraints]. */
    fun enforce(c: BoxConstraints) = BoxConstraints(
        minWidth = minWidth.coerceIn(c.minWidth, c.maxWidth),
        maxWidth = maxWidth.coerceIn(c.minWidth, c.maxWidth),
        minHeight = minHeight.coerceIn(c.minHeight, c.maxHeight),
        maxHeight = maxHeight.coerceIn(c.minHeight, c.maxHeight),
    )

    fun deflate(e: EdgeInsets): BoxConstraints {
        val h = e.horizontal
        val v = e.vertical
        val dMinW = max(0f, minWidth - h)
        val dMinH = max(0f, minHeight - v)
        return BoxConstraints(dMinW, max(dMinW, maxWidth - h), dMinH, max(dMinH, maxHeight - v))
    }

    fun loosen() = BoxConstraints(0f, maxWidth, 0f, maxHeight)
    fun tighten(width: Float? = null, height: Float? = null) = BoxConstraints(
        width?.coerceIn(minWidth, maxWidth) ?: minWidth,
        width?.coerceIn(minWidth, maxWidth) ?: maxWidth,
        height?.coerceIn(minHeight, maxHeight) ?: minHeight,
        height?.coerceIn(minHeight, maxHeight) ?: maxHeight,
    )

    /** To Compose constraints in pixels. */
    fun toConstraints(density: Float): Constraints {
        fun px(v: Float) = if (v == Float.POSITIVE_INFINITY) Constraints.Infinity else (v * density).roundToInt()
        val minW = px(minWidth)
        val minH = px(minHeight)
        return Constraints(minW, max(minW, px(maxWidth)), minH, max(minH, px(maxHeight)))
    }

    companion object {
        fun tight(size: Size) = BoxConstraints(size.width, size.width, size.height, size.height)
        fun tightFor(width: Float? = null, height: Float? = null) = BoxConstraints(
            width ?: 0f, width ?: Float.POSITIVE_INFINITY, height ?: 0f, height ?: Float.POSITIVE_INFINITY,
        )
        fun loose(size: Size) = BoxConstraints(0f, size.width, 0f, size.height)

        /** From Compose constraints in pixels. */
        fun from(c: Constraints, density: Float): BoxConstraints {
            fun dp(v: Int, has: Boolean) = if (!has) Float.POSITIVE_INFINITY else v / density
            return BoxConstraints(
                c.minWidth / density, dp(c.maxWidth, c.hasBoundedWidth),
                c.minHeight / density, dp(c.maxHeight, c.hasBoundedHeight),
            )
        }
    }
}

@Suppress("unused")
private fun unusedMin() = min(0, 0)
