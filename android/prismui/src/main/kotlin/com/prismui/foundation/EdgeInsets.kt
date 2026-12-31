package com.prismui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.dp

/** Flutter's EdgeInsets in dp, with its arithmetic. */
@Immutable
data class EdgeInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    val horizontal get() = left + right
    val vertical get() = top + bottom

    operator fun times(s: Float) = EdgeInsets(left * s, top * s, right * s, bottom * s)
    operator fun plus(o: EdgeInsets) = EdgeInsets(left + o.left, top + o.top, right + o.right, bottom + o.bottom)
    operator fun minus(o: EdgeInsets) = EdgeInsets(left - o.left, top - o.top, right - o.right, bottom - o.bottom)

    fun toPadding() = PaddingValues(left.dp, top.dp, right.dp, bottom.dp)

    companion object {
        val Zero = EdgeInsets()
        fun all(v: Float) = EdgeInsets(v, v, v, v)
        fun symmetric(horizontal: Float = 0f, vertical: Float = 0f) = EdgeInsets(horizontal, vertical, horizontal, vertical)
        fun only(left: Float = 0f, top: Float = 0f, right: Float = 0f, bottom: Float = 0f) = EdgeInsets(left, top, right, bottom)
        fun lerp(a: EdgeInsets, b: EdgeInsets, t: Float) = EdgeInsets(
            a.left + (b.left - a.left) * t, a.top + (b.top - a.top) * t,
            a.right + (b.right - a.right) * t, a.bottom + (b.bottom - a.bottom) * t,
        )
    }
}
