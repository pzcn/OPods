package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.prismui.animation.Curves
import com.prismui.animation.animateTween
import com.prismui.foundation.CornerRadii
import kotlin.math.roundToInt

private const val SELECT_DURATION = 240L

object ConnectedButtonGroupDefaults { const val spacing = 3f }

/**
 * A row of [ConnectedButton]s; the one pressed last paints on top. Children
 * given [weights] share the width left, as Expanded ones do; others take their own width.
 */
@Composable
fun ConnectedButtonGroup(
    modifier: Modifier = Modifier,
    stretch: Boolean = false,
    weights: List<Float>? = null,
    /** A SizedBox height around the group, in dp, kept fractional. */
    fixedHeight: Float? = null,
    content: @Composable () -> Unit,
) {
    val exact = remember { ExactSize() }
    var raised by remember { mutableIntStateOf(-1) }
    var lastLayout = remember { arrayOf(IntArray(0), IntArray(0)) }
    Layout(
        content = content,
        modifier = modifier.exactSize(exact).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.pressed && !it.previousPressed } ?: continue
                    val xs = lastLayout[0]; val ws = lastLayout[1]
                    for (i in xs.indices) if (c.position.x >= xs[i] && c.position.x < xs[i] + ws[i]) { raised = i; break }
                }
            }
        },
    ) { ms, c ->
        val ec = ExactConstraints.take(c)
        val gap = ConnectedButtonGroupDefaults.spacing * density
        val n = ms.size
        val ps = arrayOfNulls<androidx.compose.ui.layout.Placeable>(n)
        val crossH = fixedHeight?.let { it * density } ?: if (stretch && c.hasBoundedHeight) ec.maxHeight else 0f
        val maxH = fixedHeight?.let { it * density } ?: ec.maxHeight
        val ewidths = FloatArray(n)
        var used = gap * (n - 1)
        val ws = weights
        for (i in 0 until n) if (ws == null || ws[i] == 0f) {
            ps[i] = ms[i].measureExact(ExactConstraints(0f, Float.POSITIVE_INFINITY, crossH, maxH))
            ewidths[i] = ps[i]!!.exactWidth(ps[i]!!.width)
            used += ewidths[i]
        }
        if (ws != null) {
            val free = (ec.maxWidth - used).coerceAtLeast(0f)
            val total = ws.sum()
            for (i in 0 until n) if (ws[i] > 0f) {
                val w = free * ws[i] / total
                ps[i] = ms[i].measureExact(ExactConstraints(w, w, crossH, maxH))
                ewidths[i] = w
            }
        }
        val eh = fixedHeight?.let { it * density } ?: ps.maxOf { it!!.exactHeight(it.height) }
        val total = ewidths.sum() + gap * (n - 1)
        val ew = if (ws != null && c.hasBoundedWidth) ec.maxWidth else total
        exact.width = ew
        exact.height = eh
        val xsF = FloatArray(n)
        var x = 0f
        for (i in 0 until n) { xsF[i] = x; x += ewidths[i] + gap }
        lastLayout = arrayOf(IntArray(n) { xsF[it].roundToInt() }, IntArray(n) { ewidths[it].roundToInt() })
        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        layout(ew.roundToInt(), eh.roundToInt()) {
            for (i in 0 until n) {
                val p = ps[i]!!
                val px = if (rtl) ew - xsF[i] - ewidths[i] else xsF[i]
                placeExact(p, px, (eh - p.exactHeight(p.height)) / 2, zIndex = if (i == raised) 1f else 0f)
            }
        }
    }
}

/**
 * M3 Expressive connected buttons: the ends round off the group, the inner
 * corners stay tight, and the selected one turns into a full pill.
 */
@Composable
fun ConnectedButton(
    selected: Boolean,
    first: Boolean,
    last: Boolean,
    outer: Float,
    inner: Float,
    background: Color,
    onTap: () -> Unit,
    semanticLabel: String,
    modifier: Modifier = Modifier,
    content: @Composable (foreground: Color) -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val startRest = if (first) outer else inner
    val endRest = if (last) outer else inner
    val cs = Theme.colorScheme
    val amount = animateTween(if (selected) 1.0 else 0.0, motionDuration(SELECT_DURATION), Curves.easeOutCubic).value.toFloat()
    val start = startRest + (outer - startRest) * amount
    val end = endRest + (outer - endRest) * amount
    val left = if (rtl) end else start
    val right = if (rtl) start else end
    val shape = AppShape.of(CornerRadii.only(left, right, right, left))
    ElasticPress(
        modifier.semantics(mergeDescendants = true) {
            role = Role.Button
            this.selected = selected
            contentDescription = semanticLabel
            onClick { onTap(); true }
        },
    ) {
        ExactBox(
            Modifier
                .focusRing(shape, standsOff = selected, fill = if (selected) cs.primary else null)
                .shapeDecoration(shape, lerp(background, cs.primary, amount))
                .clip(shape.asShape())
        ) {
            PressRegion(shape = shape, overlay = StateOverlay.hoverOverlay, onTap = onTap, excludeFromSemantics = true) {
                content(if (selected) cs.onPrimary else cs.onSurfaceVariant)
            }
        }
    }
    @Suppress("UNUSED_VARIABLE") val z = Modifier.zIndex(0f)
}
