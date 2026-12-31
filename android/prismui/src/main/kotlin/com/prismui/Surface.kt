package com.prismui

import com.prismui.foundation.drawPhysicalShadow
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import com.prismui.foundation.BorderSide
import com.prismui.foundation.ShapeBorder

/** The levels a surface sits on, page to inset. */
enum class SurfaceLevel {
    Page, Card, Block, Inset;

    val next: SurfaceLevel
        get() = when (this) {
            Page -> Card
            Card -> Block
            Block, Inset -> Inset
        }

    fun colorOf(cs: ColorScheme): Color {
        val dark = cs.brightness == Brightness.Dark
        return when (this) {
            Page -> if (dark) cs.surface else cs.surfaceContainer
            Card -> if (dark) cs.surfaceContainer else cs.surfaceBright
            Block -> if (dark) cs.surfaceContainerHigh else cs.surfaceContainer
            Inset -> cs.surfaceContainerHighest
        }
    }

    companion object {
        fun floatingOf(cs: ColorScheme) = if (cs.brightness == Brightness.Dark) Block else Card
    }
}

val LocalSurfaceLevel = compositionLocalOf { SurfaceLevel.Page }

@Composable
fun SurfaceScope(level: SurfaceLevel, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalSurfaceLevel provides level, content = content)

val surfaceLevel: SurfaceLevel
    @Composable @ReadOnlyComposable get() = LocalSurfaceLevel.current

val raisedSurfaceLevel: SurfaceLevel
    @Composable @ReadOnlyComposable get() = LocalSurfaceLevel.current.next

val ColorScheme.chromeSurface: Color
    get() = if (brightness == Brightness.Dark) surfaceContainerLow else surfaceContainerHighest

val ColorScheme.elevated: ColorScheme
    get() {
        if (brightness != Brightness.Dark) return this
        val lift = surfaceContainer.tone - surface.tone
        fun raise(c: Color) = c.shiftTone(lift)
        return copy(
            surface = surfaceContainer,
            surfaceBright = raise(surfaceBright),
            surfaceContainerLowest = raise(surfaceContainerLowest),
            surfaceContainerLow = raise(surfaceContainerLow),
            surfaceContainer = surfaceContainerHigh,
            surfaceContainerHigh = surfaceContainerHighest,
            surfaceContainerHighest = surfaceContainerHighest.shiftTone(
                surfaceContainerHighest.tone - surfaceContainerHigh.tone,
            ),
        )
    }

private val LocalElevatedSurface = compositionLocalOf { false }

object ElevatedSurfaceTheme {
    val isIn: Boolean @Composable @ReadOnlyComposable get() = LocalElevatedSurface.current
}

@Composable
fun ElevatedSurfaceTheme(content: @Composable () -> Unit) {
    val theme = Theme.data.elevated
    CompositionLocalProvider(LocalElevatedSurface provides true) {
        Theme(theme, content)
    }
}

private const val FOCUS_RING_WIDTH = 2f
private const val FOCUS_RING_GAP = 1f

fun focusRingSide(cs: ColorScheme, fill: Color? = null, standsOff: Boolean = false) = BorderSide(
    color = if (fill == cs.primary) cs.onSurface else cs.primary,
    width = FOCUS_RING_WIDTH,
    strokeAlign = if (standsOff) 1 + 2 * FOCUS_RING_GAP / FOCUS_RING_WIDTH else BorderSide.STROKE_ALIGN_INSIDE,
)

/** [focusRingSide] on [shape] while focus is within. */
@Composable
fun Modifier.focusRing(shape: ShapeBorder, standsOff: Boolean = false, fill: Color? = null): Modifier {
    val cs = Theme.colorScheme
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.hasFocus }
        .drawWithContent {
            drawContent()
            if (focused) {
                shape.copyWith(side = focusRingSide(cs, fill = fill, standsOff = standsOff)).paint(this, Rect(Offset.Zero, size))
            }
        }
}

/** Consumes nothing but counts as hit, so taps stop at this layer. */
fun Modifier.absorbHits(): Modifier = pointerInput(Unit) {}

/**
 * A fill that holds what lands on it: it paints [color] in [shape] with its
 * shadow, sets the text style beneath it, and takes the hits nothing on it does.
 * [color] null is Flutter's `Surface.transparent`.
 */
@Composable
fun Surface(
    modifier: Modifier = Modifier,
    color: Color? = Color.Transparent,
    shape: ShapeBorder? = null,
    clip: Boolean = false,
    elevation: Float = 0f,
    shadowColor: Color? = null,
    textStyle: TextStyle? = null,
    content: @Composable () -> Unit,
) {
    val style = textStyle ?: AppTextStyle.Subheadline.of()
    LocalSourceColorProbe.current?.let { if (it.color == null) it.color = color ?: Color.Transparent }
    val density = LocalDensity.current.density
    var m = modifier
    if (color != null) {
        val shadow = shadowColor ?: Theme.colorScheme.shadow
        if (elevation > 0f) {
            m = m.drawBehind {
                val rect = Rect(Offset.Zero, size)
                val path = shape?.getOuterPath(rect, density) ?: androidx.compose.ui.graphics.Path().apply { addRect(rect) }
                drawPhysicalShadow(path, shadow, elevation)
            }
        }
        m = if (shape != null) {
            m.drawBehind {
                drawPath(shape.getOuterPath(Rect(Offset.Zero, size), density), color)
            }
        } else {
            m.drawBehind { drawRect(color) }
        }
        m = m.absorbHits()
    }
    if (clip && shape != null) m = m.clip(shape.asShape())
    if (shape != null && !shape.side.none) {
        m = m.drawWithContent {
            drawContent()
            shape.paint(this, Rect(Offset.Zero, size))
        }
    }
    ExactBox(m) {
        DefaultTextStyle(style, content = content)
    }
}
