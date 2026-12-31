package com.prismui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.ShapeBorder
import com.prismui.foundation.drawBoxShadows

/** Flutter's DecoratedBox(ShapeDecoration): shadows, a fill in [shape], its side. */
fun Modifier.shapeDecoration(
    shape: ShapeBorder,
    color: Color? = null,
    shadows: List<BoxShadow> = emptyList(),
): Modifier = this.drawWithContent {
    val rect = Rect(Offset.Zero, size)
    drawBoxShadows(shape, rect, shadows)
    if (color != null && color.alpha > 0f) drawPath(shape.getOuterPath(rect, density), color)
    shape.paint(this, rect)
    drawContent()
}

/** Fills [shape] behind the content. */
fun Modifier.drawBehindShape(shape: ShapeBorder, color: Color): Modifier =
    this.drawBehind { drawPath(shape.getOuterPath(Rect(Offset.Zero, size), density), color) }
