package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import kotlin.math.roundToInt

@Composable
fun Chip(
    label: String,
    modifier: Modifier = Modifier,
    onDeleted: (() -> Unit)? = null,
    onPressed: (() -> Unit)? = null,
    selected: Boolean = false,
) {
    val cs = Theme.colorScheme
    val deletable = onDeleted != null
    val filled = selected && !deletable
    val trailing = if (deletable) Glyphs.close else null
    SizedBoxExact(modifier, heightDp = TonalButtonSize.Section.button) {
        Card(
            shape = AppShape.full,
            isSelected = filled,
            fillsSelection = true,
            inert = !deletable && onPressed == null,
            padding = EdgeInsets(16f, 0f, if (trailing != null) 12f else 16f, 0f),
            onPressed = onDeleted ?: onPressed,
        ) {
            FlutterRow(spacing = 6f) {
                Text(
                    label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = AppTextStyle.Subheadline.of(emphasized = true).copy(color = if (filled) cs.onPrimary else cs.onSurface),
                )
                if (trailing != null) {
                    GlyphIcon(trailing, size = 16f, color = if (filled) cs.onPrimary else cs.onSurfaceVariant)
                }
            }
        }
    }
}

private val tonalChipPadding = EdgeInsets.symmetric(horizontal = 6f, vertical = 1f)

/** A small tinted label, pressable when given [onPressed]. */
@Composable
fun TonalChip(
    label: String,
    color: Color,
    foregroundColor: Color,
    modifier: Modifier = Modifier,
    onPressed: (() -> Unit)? = null,
) {
    val style = AppTextStyle.Caption1.of(emphasized = true).copy(color = foregroundColor)
    val content: @Composable () -> Unit = {
        Padded(tonalChipPadding) {
            CapCentered(style.fontSize.value) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = style)
            }
        }
    }
    if (onPressed == null) {
        ExactBox(modifier.shapeDecoration(AppShape.sm, color)) { content() }
    } else {
        PressSurface(fill = color, shape = AppShape.sm, modifier = modifier, inkColor = foregroundColor, childFills = true, onPressed = onPressed, content = content)
    }
}

object TonalChipDefaults {
    @Composable
    fun widthOf(label: String): Float = chipLabelWidth(label) + tonalChipPadding.horizontal
}

@Composable
fun chipLabelWidth(label: String): Float = rememberMeasure().textSize(label, AppTextStyle.Caption1.of(emphasized = true)).width

/** A font's ascent outweighs its descent, so a centered line box sits low; this centers caps. */
@Composable
private fun CapCentered(fontSize: Float, content: @Composable () -> Unit) {
    val scale = textScale
    val exact = remember { ExactSize() }
    Layout(content, Modifier.exactSize(exact)) { ms, c ->
        val p = ms[0].measureExact(ExactConstraints.take(c))
        val cap = fontSize * scale * 0.7f * density
        val text = p.parentData as? ExactSize
        val h = p.exactHeight(p.height)
        // The text's alphabetic baseline as Flutter lays it out.
        val baseline = if (text != null) text.firstBaseline + text.baselineShift
            else (p[FirstBaseline].takeIf { it != androidx.compose.ui.layout.AlignmentLine.Unspecified } ?: p.height).toFloat()
        val shift = (h + cap) / 2 - baseline
        exact.width = p.exactWidth(p.width)
        exact.height = h
        layout(p.width, p.height) { placeExact(p, 0f, shift) }
    }
}

/** Flutter's SizedBox: tight to the given dp extents, kept fractional. */
@Composable
fun SizedBoxExact(modifier: Modifier = Modifier, widthDp: Float? = null, heightDp: Float? = null, content: @Composable () -> Unit) {
    val exact = remember { ExactSize() }
    Layout(content, modifier.exactSize(exact)) { ms, c ->
        val ec = ExactConstraints.take(c)
        val w = widthDp?.let { (it * density).coerceIn(ec.minWidth, ec.maxWidth) }
        val h = heightDp?.let { (it * density).coerceIn(ec.minHeight, ec.maxHeight) }
        val cc = ExactConstraints(w ?: ec.minWidth, w ?: ec.maxWidth, h ?: ec.minHeight, h ?: ec.maxHeight)
        val p = ms.firstOrNull()?.measureExact(cc)
        val ew = w ?: (p?.exactWidth(p.width) ?: 0f)
        val eh = h ?: (p?.exactHeight(p.height) ?: 0f)
        exact.width = ew
        exact.height = eh
        layout(ew.roundToInt(), eh.roundToInt()) { p?.place(0, 0) }
    }
}
