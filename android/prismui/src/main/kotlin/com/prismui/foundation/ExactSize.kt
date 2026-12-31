package com.prismui

import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.Measured
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.unit.Constraints
import kotlin.math.max
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.unit.Density

/**
 * A size in fractional pixels a child reports beside its whole-pixel one, as
 * text laid out 57.75 px tall does: Flutter-style layouts advance by it.
 */
class ExactSize(val tag: Any? = null) {
    var width = -1f
    var height = -1f

    /** For text: how far to draw it to land on Flutter's baseline, in px. */
    var baselineShift by androidx.compose.runtime.mutableFloatStateOf(0f)

    /** For text: Compose's first baseline below the box top, in px. */
    var firstBaseline = 0f
}

/** The tag an exact-size child carries, as a layoutId would. */
internal val androidx.compose.ui.layout.Measurable.exactTag: Any? get() = (parentData as? ExactSize)?.tag

private class ExactSizeNode(var holder: ExactSize) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = holder
}

private class ExactSizeElement(val holder: ExactSize) : ModifierNodeElement<ExactSizeNode>() {
    override fun create() = ExactSizeNode(holder)
    override fun update(node: ExactSizeNode) { node.holder = holder }
    override fun equals(other: Any?) = other is ExactSizeElement && other.holder === holder
    override fun hashCode() = System.identityHashCode(holder)
}

fun Modifier.exactSize(holder: ExactSize): Modifier = this.then(ExactSizeElement(holder))

/** The child's exact height in px, else its whole-pixel one. */
internal fun Measured.exactHeight(px: Int): Float = (parentData as? ExactSize)?.height?.takeIf { it >= 0 } ?: px.toFloat()

/** The child's exact width in px, else its whole-pixel one. */
internal fun Measured.exactWidth(px: Int): Float = (parentData as? ExactSize)?.width?.takeIf { it >= 0 } ?: px.toFloat()

private class ExactDpNode(var widthDp: Float, var heightDp: Float) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any = ExactSize().also {
        it.width = if (widthDp >= 0) widthDp * density else -1f
        it.height = if (heightDp >= 0) heightDp * density else -1f
    }
}

private class ExactDpElement(val widthDp: Float, val heightDp: Float) : ModifierNodeElement<ExactDpNode>() {
    override fun create() = ExactDpNode(widthDp, heightDp)
    override fun update(node: ExactDpNode) { node.widthDp = widthDp; node.heightDp = heightDp }
    override fun equals(other: Any?) = other is ExactDpElement && other.widthDp == widthDp && other.heightDp == heightDp
    override fun hashCode() = widthDp.hashCode() * 31 + heightDp.hashCode()
}

/** Reports a fixed size in dp (negative: unknown) as this child's exact size. */
fun Modifier.exactSizeDp(widthDp: Float = -1f, heightDp: Float = -1f): Modifier = this.then(ExactDpElement(widthDp, heightDp))

/**
 * Fractional constraints alongside Compose's whole-pixel ones. A parent that
 * means a box 73.5 px tall measures its child with [measureExact]; a child
 * that lays out exactly calls [ExactConstraints.take] first thing in its
 * measure and gets the fractional bounds back when they match its integer
 * constraints. Measuring is synchronous, so a single slot suffices.
 */
class ExactConstraints(val minWidth: Float, val maxWidth: Float, val minHeight: Float, val maxHeight: Float) {
    companion object {
        private var pending: Pair<Constraints, ExactConstraints>? = null

        /** The fractional form of [c] if the parent left one; otherwise [c] as floats. */
        fun take(c: Constraints): ExactConstraints {
            val p = pending
            pending = null
            if (p != null && p.first == c) return p.second
            return of(c)
        }

        fun of(c: Constraints) = ExactConstraints(
            c.minWidth.toFloat(), if (c.hasBoundedWidth) c.maxWidth.toFloat() else Float.POSITIVE_INFINITY,
            c.minHeight.toFloat(), if (c.hasBoundedHeight) c.maxHeight.toFloat() else Float.POSITIVE_INFINITY,
        )

        internal fun offer(c: Constraints, e: ExactConstraints) { pending = c to e }
        internal fun clear() { pending = null }

        fun tight(w: Float, h: Float) = ExactConstraints(w, w, h, h)
    }

    /** Whole-pixel constraints for these bounds. */
    fun toConstraints(): Constraints {
        fun r(v: Float) = if (v.isInfinite()) Constraints.Infinity else kotlin.math.round(v).toInt().coerceAtLeast(0)
        val minW = r(minWidth); val minH = r(minHeight)
        return Constraints(minW, max(minW, r(maxWidth)).let { if (maxWidth.isInfinite()) Constraints.Infinity else it }, minH, max(minH, r(maxHeight)).let { if (maxHeight.isInfinite()) Constraints.Infinity else it })
    }

    fun deflate(l: Float, t: Float, r: Float, b: Float) = ExactConstraints(
        max(0f, minWidth - l - r), max(0f, maxWidth - l - r), max(0f, minHeight - t - b), max(0f, maxHeight - t - b),
    )

    fun loosen() = ExactConstraints(0f, maxWidth, 0f, maxHeight)
}

/** Measures [m] with [e], whole-pixel for Compose and fractional for an exact child. */
fun Measurable.measureExact(e: ExactConstraints): Placeable {
    val c = e.toConstraints()
    ExactConstraints.offer(c, e)
    try {
        return measure(c)
    } finally {
        ExactConstraints.clear()
    }
}
