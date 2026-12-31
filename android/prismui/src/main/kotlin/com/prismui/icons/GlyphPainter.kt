package com.prismui.icons

import com.prismui.exactSize
import com.prismui.placeExact

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.LocalIconTheme
import com.prismui.exactSizeDp
import com.prismui.animation.Curves
import com.prismui.animation.rememberAnimationController
import androidx.compose.runtime.LaunchedEffect
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

private val grid = Rect(0f, 0f, Glyph.SIZE, Glyph.SIZE)
private const val FILL_START = Glyph.STROKE_WIDTH / 2
private const val DETAIL_SWAP = 0.5f
private const val FILLED_LINE_WIDTH = 2.2f

private fun strokePaint(color: Color, width: Float) = Paint().apply {
    this.color = color
    style = PaintingStyle.Stroke
    strokeWidth = width
    strokeCap = StrokeCap.Round
    strokeJoin = StrokeJoin.Round
}

/** Paints [glyph] filled by [fill] in [color], scaled to the shortest side. */
fun DrawScope.drawGlyph(glyph: Glyph, fill: Float, color: Color) {
    val opaque = color.copy(alpha = 1f)
    val stroke = strokePaint(opaque, Glyph.STROKE_WIDTH)
    val lineWidth = Glyph.STROKE_WIDTH + (FILLED_LINE_WIDTH - Glyph.STROKE_WIDTH) * fill.coerceIn(0f, 1f)
    val line = strokePaint(opaque, lineWidth)
    val area = Paint().apply { this.color = opaque }
    fun paintFor(shape: GlyphShape) = when {
        shape.solid -> area
        shape.role == GlyphRole.Line -> line
        else -> stroke
    }

    val cut = fill > DETAIL_SWAP
    val detailScale = if (cut) (fill - DETAIL_SWAP) / (1 - DETAIL_SWAP) else 1 - fill / DETAIL_SWAP
    val scale = min(size.width, size.height) / Glyph.SIZE
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.scale(scale, scale)
        val cutsDetails = cut && detailScale > 0 && glyph.shapes.any { it.role == GlyphRole.Detail }
        if (color.alpha < 1f || cutsDetails) {
            canvas.saveLayer(grid, Paint().apply { this.color = Color(0f, 0f, 0f, color.alpha) })
        } else {
            canvas.save()
        }
        for (shape in glyph.shapes) {
            if (shape.role == GlyphRole.Body) paintFill(canvas, shape.path, opaque, fill)
        }
        if (detailScale > 0) {
            for (shape in glyph.shapes) {
                if (shape.role == GlyphRole.Detail) {
                    val mode = if (cut) BlendMode.Clear else BlendMode.SrcOver
                    if (!shape.solid) {
                        canvas.drawPath(shape.path, strokePaint(opaque, Glyph.STROKE_WIDTH * detailScale).apply { blendMode = mode })
                    } else {
                        drawScaled(canvas, shape.path, Paint().apply { this.color = opaque; blendMode = mode }, detailScale)
                    }
                }
            }
        }
        for (shape in glyph.shapes) {
            if (shape.role == GlyphRole.Line && shape.solid) {
                drawScaled(canvas, shape.path, area, lineWidth / Glyph.STROKE_WIDTH)
            } else if (shape.role != GlyphRole.Detail) {
                canvas.drawPath(shape.path, paintFor(shape))
            }
        }
        canvas.restore()
        canvas.restore()
    }
}

private fun paintFill(canvas: androidx.compose.ui.graphics.Canvas, body: Path, color: Color, fill: Float) {
    if (fill <= 0f) return
    if (fill >= 1f) {
        canvas.drawPath(body, Paint().apply { this.color = color })
        return
    }
    val bounds = body.getBounds()
    val depth = min(bounds.width, bounds.height) / 2
    val reach = FILL_START + (depth - FILL_START) * fill
    canvas.save()
    canvas.clipPath(body)
    canvas.drawPath(body, strokePaint(color, reach * 2))
    canvas.restore()
}

private fun drawScaled(canvas: androidx.compose.ui.graphics.Canvas, path: Path, paint: Paint, scale: Float) {
    val c = path.getBounds().center
    canvas.save()
    canvas.translate(c.x, c.y)
    canvas.scale(scale, scale)
    canvas.translate(-c.x, -c.y)
    canvas.drawPath(path, paint)
    canvas.restore()
}

/** Flutter's GlyphIcon: sized, colored and filled by the icon theme unless given. */
@Composable
fun GlyphIcon(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    fill: Float? = null,
    size: Float? = null,
    color: Color? = null,
) {
    val leadingSlot = com.prismui.LocalListLeadingFitSlot.current
    val leadingStyle = if (leadingSlot != null && !leadingSlot.reported) com.prismui.LocalListLeadingStyle.current else null
    if (leadingStyle != null && color == null && fill == null && size == null) {
        val toneOf = leadingStyle.toneOf
        if (toneOf != null) {
            com.prismui.GlyphBadge(glyph = glyph, tone = toneOf(glyph), modifier = modifier)
            return
        }
        if (leadingStyle.useItemIcon && LocalIconTheme.current.fill == 0f) {
            val lineSide = 22f
            com.prismui.ReportListLeadingFit(
                com.prismui.ListLeadingFit.lineIcon(com.prismui.listLeadingGlyphInkInset * lineSide / Glyph.SIZE),
            )
            GlyphIconRaw(glyph, modifier, fill = 0f, size = lineSide, color = null)
            return
        }
    }
    val theme = LocalIconTheme.current
    val side = size ?: theme.size ?: Glyph.SIZE
    if (leadingSlot != null && !leadingSlot.reported) {
        com.prismui.ReportListLeadingFit(
            com.prismui.ListLeadingFit.ink(com.prismui.listLeadingGlyphInkInset * side / Glyph.SIZE),
        )
    }
    GlyphIconRaw(glyph, modifier, fill = fill, size = size, color = color)
}

@Composable
private fun GlyphIconRaw(
    glyph: Glyph,
    modifier: Modifier = Modifier,
    fill: Float? = null,
    size: Float? = null,
    color: Color? = null,
) {
    val theme = LocalIconTheme.current
    val c = color ?: theme.color ?: Color.Black
    val opacity = theme.opacity ?: 1f
    val side = size ?: theme.size ?: Glyph.SIZE
    val f = fill ?: theme.fill ?: 0f
    val flip = glyph.matchTextDirection && LocalLayoutDirection.current == LayoutDirection.Rtl
    val painted = c.copy(alpha = c.alpha * opacity)
    // Flutter's Icon: a SizedBox of the size, which tight constraints may
    // stretch, with the glyph centered in it at its own size.
    val exact = androidx.compose.runtime.remember { com.prismui.ExactSize() }
    androidx.compose.ui.layout.Layout(
        content = {
            Canvas(
                Modifier
                    .requiredSize(side.dp)
                    .then(if (flip) Modifier.graphicsLayer { scaleX = -1f } else Modifier),
            ) { drawGlyph(glyph, f, painted) }
        },
        modifier = modifier.exactSize(exact),
    ) { ms, c ->
        val ec = com.prismui.ExactConstraints.take(c)
        val px = side * density
        val w = px.coerceIn(ec.minWidth, ec.maxWidth)
        val h = px.coerceIn(ec.minHeight, ec.maxHeight)
        exact.width = w
        exact.height = h
        val p = ms[0].measure(androidx.compose.ui.unit.Constraints())
        layout(kotlin.math.round(w).toInt().coerceIn(c.minWidth, c.maxWidth), kotlin.math.round(h).toInt().coerceIn(c.minHeight, c.maxHeight)) {
            placeExact(p, (w - px) / 2 + (p.width - px) / 2, (h - px) / 2 + (p.height - px) / 2)
        }
    }
}

private const val FILL_DURATION = 350L
private const val POP_SCALE = 0.1f

/** A glyph that fills and pops when [filled] turns on. */
@Composable
fun AnimatedGlyph(glyph: Glyph, filled: Boolean, modifier: Modifier = Modifier) {
    val controller = rememberAnimationController(if (filled) 1.0 else 0.0, FILL_DURATION)
    val pop = rememberAnimationController(durationMillis = FILL_DURATION)
    val curve = remember { com.prismui.animation.CurvedAnimation(controller, Curves.easeInOutCubic) }
    var last by remember { androidx.compose.runtime.mutableStateOf(filled) }
    LaunchedEffect(filled) {
        if (last == filled) return@LaunchedEffect
        last = filled
        if (filled) {
            controller.forward()
            if (!pop.isAnimating) pop.forward(from = 0.0)
        } else {
            controller.reverse()
        }
    }
    val p = if (pop.isAnimating) (sin(PI * pop.value) * POP_SCALE).toFloat() else 0f
    GlyphIcon(
        glyph,
        modifier.graphicsLayer { scaleX = 1 + p; scaleY = 1 + p },
        fill = curve.value.toFloat(),
    )
}
