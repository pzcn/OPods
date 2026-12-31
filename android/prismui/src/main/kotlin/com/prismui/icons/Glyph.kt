package com.prismui.icons

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.PathParser
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import kotlin.math.min

enum class GlyphRole { Body, Detail, Line }

/** A stroke-based icon on a 24×24 grid. */
@Immutable
class Glyph(val shapes: List<GlyphShape>, val matchTextDirection: Boolean = false) {
    companion object {
        const val SIZE = 24f
        const val STROKE_WIDTH = 1.8f
    }
}

@Immutable
sealed class GlyphShape(val role: GlyphRole = GlyphRole.Body, val solid: Boolean = false) {
    abstract val path: Path
}

class GlyphBox(
    val left: Float, val top: Float, val right: Float, val bottom: Float, val radius: Float,
    role: GlyphRole = GlyphRole.Body,
) : GlyphShape(role) {
    override val path: Path by lazy { roundedSuperellipsePath(Rect(left, top, right, bottom), CornerRadii.all(radius)) }
}

class GlyphCircle(val x: Float, val y: Float, val radius: Float, role: GlyphRole = GlyphRole.Body, solid: Boolean = false) :
    GlyphShape(role, solid) {
    override val path: Path by lazy { Path().apply { addOval(Rect(Offset(x, y), radius)) } }
}

class GlyphOval(val left: Float, val top: Float, val right: Float, val bottom: Float, role: GlyphRole = GlyphRole.Body) :
    GlyphShape(role) {
    override val path: Path by lazy { Path().apply { addOval(Rect(left, top, right, bottom)) } }
}

/** An arc; [start] and [sweep] in radians, as Flutter's. */
class GlyphArc(
    val x: Float, val y: Float, val radius: Float, val start: Float, val sweep: Float,
    role: GlyphRole = GlyphRole.Body,
) : GlyphShape(role) {
    override val path: Path by lazy {
        Path().apply {
            arcToRad(Rect(Offset(x, y), radius), start, sweep, forceMoveTo = true)
        }
    }
}

/**
 * Joins two circles of [radius] with a line whose round caps end on their
 * strokes, so a cap never pokes into a hollow node.
 */
class GlyphLink(val from: Offset, val to: Offset, val radius: Float) : GlyphShape(GlyphRole.Line) {
    override val path: Path by lazy {
        val delta = to - from
        val inset = delta / delta.getDistance() * (radius + Glyph.STROKE_WIDTH)
        val start = from + inset
        val end = to - inset
        Path().apply { moveTo(start.x, start.y); lineTo(end.x, end.y) }
    }
}

/** SVG path data on the glyph grid, tracing the stroke's center. */
class GlyphPath(val data: String, role: GlyphRole = GlyphRole.Body, solid: Boolean = false) : GlyphShape(role, solid) {
    override val path: Path by lazy { PathParser().parsePathString(data).toPath() }
}

@Immutable
data class GlyphVertex(val x: Float, val y: Float, val radius: Float = 0f) {
    val offset get() = Offset(x, y)
}

class GlyphPolyline(val vertices: List<GlyphVertex>, val closed: Boolean = false, role: GlyphRole = GlyphRole.Body) :
    GlyphShape(role) {

    private fun corner(index: Int): Pair<Offset, Offset> {
        val count = vertices.size
        val vertex = vertices[index].offset
        val previous = vertices[(index - 1 + count) % count].offset
        val next = vertices[(index + 1) % count].offset
        val toPrevious = previous - vertex
        val toNext = next - vertex
        val radius = vertices[index].radius
        return Pair(
            vertex + toPrevious / toPrevious.getDistance() * min(radius, toPrevious.getDistance() / 2),
            vertex + toNext / toNext.getDistance() * min(radius, toNext.getDistance() / 2),
        )
    }

    override val path: Path by lazy {
        val path = Path()
        val count = vertices.size
        val first = if (closed) corner(0).second else vertices.first().offset
        path.moveTo(first.x, first.y)
        val last = if (closed) count else count - 1
        for (index in 1..last) {
            val vertex = vertices[index % count]
            if (!closed && index == count - 1) {
                path.lineTo(vertex.x, vertex.y)
                break
            }
            val (enter, exit) = corner(index % count)
            path.lineTo(enter.x, enter.y)
            path.quadraticTo(vertex.x, vertex.y, exit.x, exit.y)
        }
        if (closed) path.close()
        path
    }
}

/** Shorthands for building glyphs. */
fun v(x: Number, y: Number, radius: Number = 0) = GlyphVertex(x.toFloat(), y.toFloat(), radius.toFloat())
fun line(vararg vertices: GlyphVertex) = GlyphPolyline(vertices.toList(), role = GlyphRole.Line)
fun detail(vararg vertices: GlyphVertex) = GlyphPolyline(vertices.toList(), role = GlyphRole.Detail)
