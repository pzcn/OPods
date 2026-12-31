package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.prismui.animation.Curves
import com.prismui.animation.animateTween
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs

object CheckboxDefaults {
    internal const val TARGET = 48f
    internal const val BOX = 18f

    /** What the tap target leaves on each side of the drawn box. */
    const val edgeInset = (TARGET - BOX) / 2
    internal const val PRESS_RADIUS = TARGET / 2 - 4
    internal const val DURATION = 150L
}

/** A checkbox; a null [value] is the mixed state. */
@Composable
fun Checkbox(value: Boolean?, onChanged: ((Boolean?) -> Unit)?, modifier: Modifier = Modifier, isCircle: Boolean = false) {
    val cs = Theme.colorScheme
    val enabled = onChanged != null
    val checked = value ?: true
    val shape = if (isCircle) AppShape.circle else AppShape.all(2f)
    val active = if (enabled) cs.primary else cs.onSurface.copy(alpha = 0.38f)
    val idle = if (enabled) cs.onSurfaceVariant else cs.onSurface.copy(alpha = 0.38f)
    val mark = if (enabled) cs.onPrimary else cs.surface
    val progress = animateTween(if (checked) 1.0 else 0.0, motionDuration(CheckboxDefaults.DURATION), Curves.easeOut)
    Box(
        modifier
            .size(CheckboxDefaults.TARGET.dp)
            .exactSizeDp(CheckboxDefaults.TARGET, CheckboxDefaults.TARGET)
            .semantics {
                toggleableState = when (value) { true -> ToggleableState.On; false -> ToggleableState.Off; null -> ToggleableState.Indeterminate }
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        PressRegion(
            modifier = Modifier.size((CheckboxDefaults.PRESS_RADIUS * 2).dp),
            onTap = if (onChanged != null) ({ onChanged(value != true) }) else null,
            shape = AppShape.circle,
            excludeFromSemantics = false,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(CheckboxDefaults.BOX.dp)) {
                    val p = progress.value.toFloat()
                    val d = density
                    val rect = Rect(Offset.Zero, size)
                    if (p < 1f) {
                        drawPath(
                            shape.getOuterPath(Rect(d, d, size.width - d, size.height - d), d),
                            idle.copy(alpha = idle.alpha * (1 - p)),
                            style = Stroke(2 * d),
                        )
                    }
                    if (p == 0f) return@Canvas
                    drawPath(shape.getOuterPath(rect, d), active.copy(alpha = active.alpha * p))
                    val s = size.width
                    val path = Path().apply {
                        if (value == null) { moveTo(s * 0.25f, s * 0.5f); lineTo(s * 0.75f, s * 0.5f) }
                        else { moveTo(s * 0.22f, s * 0.52f); lineTo(s * 0.42f, s * 0.72f); lineTo(s * 0.78f, s * 0.3f) }
                    }
                    val measure = PathMeasure().apply { setPath(path, false) }
                    val out = Path()
                    measure.getSegment(0f, measure.length * p, out, true)
                    drawPath(out, mark, style = Stroke(2 * d, cap = StrokeCap.Square))
                }
            }
        }
    }
}

object SelectionCheckDefaults { const val size = 24f }

/** Off, [visible] = false stands as an empty box, so rows leading with it line up. */
@Composable
fun SelectionCheck(modifier: Modifier = Modifier, visible: Boolean = true) {
    ReportListLeadingFit(ListLeadingFit.ink(listLeadingGlyphInkInset * SelectionCheckDefaults.size / Glyph.SIZE))
    if (!visible) {
        Box(modifier.size(SelectionCheckDefaults.size.dp).exactSizeDp(SelectionCheckDefaults.size, SelectionCheckDefaults.size))
        return
    }
    GlyphIcon(Glyphs.check, modifier, fill = 1f, size = SelectionCheckDefaults.size, color = Theme.colorScheme.primary)
}

@Composable
fun SelectionBadge(modifier: Modifier = Modifier, size: Float = 22f, glyph: Glyph = Glyphs.check, tonal: Boolean = false) {
    val cs = Theme.colorScheme
    val fill: Color = if (tonal) cs.primary.copy(alpha = 0.14f) else cs.primary
    Box(
        modifier.size(size.dp).then(Modifier.drawBehindShape(AppShape.circle, fill)),
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, size = size - 6, fill = 1f, color = if (tonal) cs.primary else cs.onPrimary)
    }
}
