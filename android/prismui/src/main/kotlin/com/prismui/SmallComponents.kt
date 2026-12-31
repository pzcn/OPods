package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import com.prismui.foundation.CornerRadii
import com.prismui.foundation.roundedSuperellipsePath
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** Filled buttons as small as they go: 8 aside, no tap target margin. */
@Composable
fun MinFilledButtonTheme(content: @Composable () -> Unit) = MergeButtonTheme(
    ButtonThemeData(
        filled = ButtonStyle(
            padding = EdgeInsets(8f, 0f, 8f, 0f),
            tapTargetSize = TapTargetSize.ShrinkWrap,
        ),
    ),
    content,
)

object MinIconButtonTheme {
    private const val PADDING = 4f

    @Composable
    private fun glyphSize() = 20f.ap()

    /** What a button under this theme leaves beside its glyph: the minimum size, or the padding once the glyph outgrows it. */
    @Composable
    fun edgeInset(): Float {
        val glyph = glyphSize()
        return (max(IconButtonDefaults.minimumSize, glyph + 2 * PADDING) - glyph) / 2
    }

    @Composable
    operator fun invoke(content: @Composable () -> Unit) = MergeButtonTheme(
        ButtonThemeData(
            icon = ButtonStyle(
                padding = EdgeInsets(PADDING, 0f, PADDING, 0f),
                tapTargetSize = TapTargetSize.ShrinkWrap,
                iconSize = glyphSize(),
            ),
        ),
        content,
    )
}

/** Windows 11 renders every caption glyph as a 10x10 Segoe Fluent icon. */
const val captionGlyphSize = 10f

enum class CaptionGlyph { Minimize, Maximize, Restore, Close }

@Composable
fun CaptionIcon(glyph: CaptionGlyph, modifier: Modifier = Modifier) {
    val color = LocalIconTheme.current.color ?: Theme.colorScheme.onSurface
    Canvas(modifier.size(captionGlyphSize.dp).exactSizeDp(captionGlyphSize, captionGlyphSize)) {
        val d = density
        val stroke = Stroke(width = 1f * d, join = StrokeJoin.Round)
        val corner = CornerRadii.all(1f * d)
        // Every coordinate sits on a half pixel so a one pixel stroke covers a single device pixel at 100%.
        val box = Rect(0.5f * d, 0.5f * d, size.width - 0.5f * d, size.height - 0.5f * d)
        when (glyph) {
            CaptionGlyph.Minimize -> {
                val y = (floor(size.height / d / 2) + 0.5f) * d
                drawLine(color, Offset(0f, y), Offset(size.width, y), stroke.width)
            }
            CaptionGlyph.Maximize -> drawPath(roundedSuperellipsePath(box, corner), color, style = stroke)
            CaptionGlyph.Restore -> {
                val o = 2f * d
                val front = Rect(box.left, box.top + o, box.right - o, box.bottom)
                val back = front.translate(o, -o)
                drawPath(roundedSuperellipsePath(front, corner), color, style = stroke)
                val cut = front.inflate(0.5f * d)
                clipRect(cut.left, cut.top, cut.right, cut.bottom, ClipOp.Difference) {
                    drawPath(roundedSuperellipsePath(back, corner), color, style = stroke)
                }
            }
            CaptionGlyph.Close -> {
                drawLine(color, box.topLeft, box.bottomRight, stroke.width, StrokeCap.Round)
                drawLine(color, box.topRight, box.bottomLeft, stroke.width, StrokeCap.Round)
            }
        }
    }
}

/**
 * Floats [bar] over the foot of [body] as a sheet's docked search floats, in
 * the dock's fill and shadow, and lets [body] scroll clear of it.
 */
@Composable
fun FloatingFootBar(bar: @Composable () -> Unit, body: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val cs = Theme.colorScheme
    val level = SurfaceLevel.floatingOf(cs)
    val margin = BottomInsetScope.dockedSearchMargin
    val inset = LocalBottomInset.current
    val bottom = bottomInset
    val glass = LocalLiquidGlass.current.enabled
    Layout(
        modifier = modifier,
        content = {
            CompositionLocalProvider(LocalBottomInset provides inset + BottomInsetScope.dockedSearchInset) { body() }
            run {
                BarItemPresence(BarItemKind.Foot) {
                    Padded(EdgeInsets(margin, 0f, margin, margin + bottom)) {
                        val content: @Composable () -> Unit = {
                            SurfaceScope(level) {
                                ConstrainedBoxExact(com.prismui.foundation.BoxConstraints(minHeight = BottomInsetScope.dockedSearchHeight)) { bar() }
                            }
                        }
                        if (glass) LiquidGlass(LiquidGlassStyle.pill(cs)) { content() }
                        else ExactBox(Modifier.shapeDecoration(AppShape.full, level.colorOf(cs), dockShadows(cs))) { content() }
                    }
                }
            }
        },
    ) { ms, c ->
        val b = ms[0].measure(c.copy(minWidth = c.maxWidth, minHeight = c.maxHeight))
        val f = ms[1].measure(c.copy(minWidth = 0, minHeight = 0))
        layout(c.maxWidth, c.maxHeight) {
            b.place(0, 0)
            placeExact(f, (c.maxWidth - f.exactWidth(f.width)) / 2, c.maxHeight - f.exactHeight(f.height))
        }
    }
    @Suppress("UNUSED_VARIABLE") val unused = remember { 0 }.roundToIntSafe()
}

private fun Int.roundToIntSafe() = this.toFloat().roundToInt()
