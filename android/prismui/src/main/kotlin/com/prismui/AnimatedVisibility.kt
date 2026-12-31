package com.prismui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.prismui.animation.AnimationController
import com.prismui.animation.AnimationStatus
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.Easings
import com.prismui.animation.FlippedCurve
import kotlin.math.max
import kotlin.math.roundToInt

private const val VISIBILITY_DURATION = 300L

/** How [AnimatedVisibility] moves its child in and out. */
enum class VisibilityMotion(val horizontal: Boolean, val alignEnd: Boolean) {
    /** Slides in from the start edge, the layout widening with it. */
    Sidebar(horizontal = true, alignEnd = false),

    /** Rises from the bottom edge, the layout growing with it. */
    BottomNavigation(horizontal = false, alignEnd = true),
}

/** Animates navigation visibility together with the surrounding layout. */
@Composable
fun AnimatedVisibility(
    visible: Boolean,
    motion: VisibilityMotion,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, if (visible) 1.0 else 0.0, VISIBILITY_DURATION, VISIBILITY_DURATION) }
    val animation = remember { CurvedAnimation(controller, Easings.standardDecelerate, FlippedCurve(Easings.standardAccelerate)) }
    var include by remember { mutableStateOf(visible) }
    var presented by remember { mutableStateOf(content) }
    var wasVisible by remember { mutableStateOf(visible) }
    DisposableEffect(Unit) {
        val l: (AnimationStatus) -> Unit = { s -> if (s == AnimationStatus.Dismissed && !controller.isForwardOrCompleted) include = false }
        controller.addStatusListener(l)
        onDispose { controller.removeStatusListener(l); controller.dispose() }
    }
    if (visible != wasVisible) {
        wasVisible = visible
        if (visible) {
            presented = content
            include = true
            controller.forward()
        } else if (controller.isDismissed) {
            include = false
        } else {
            controller.reverse()
        }
    } else if (visible) {
        presented = content
    }
    var m = modifier
    if (!visible) m = m.clearAndSetSemantics { }.focusProperties { canFocus = false }.absorbHits()
    if (!include) {
        Layout({}, m) { _, c -> layout(c.minWidth, c.minHeight) {} }
        return
    }
    val exact = remember { ExactSize() }
    // ClipRect while moving → Align(factor) → Fade → Slide from the hidden offset.
    Layout(
        content = {
            ExactBox(
                Modifier.graphicsLayer {
                    val t = animation.value.toFloat()
                    alpha = t.coerceIn(0f, 1f)
                    if (motion.horizontal) translationX = -(1 - t) * size.width
                    else translationY = (1 - t) * size.height
                },
            ) { presented() }
        },
        modifier = m.exactSize(exact).then(if (controller.isCompleted) Modifier else Modifier.clipToBounds()),
    ) { ms, c ->
        val ec = ExactConstraints.take(c)
        val p = ms.first().measureExact(ec.loosen())
        val f = max(animation.value, 0.0).toFloat()
        val cw = p.exactWidth(p.width)
        val ch = p.exactHeight(p.height)
        val w = (if (motion.horizontal) cw * f else cw).coerceIn(ec.minWidth, ec.maxWidth)
        val h = (if (motion.horizontal) ch else ch * f).coerceIn(ec.minHeight, ec.maxHeight)
        exact.width = w
        exact.height = h
        val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl
        layout(w.roundToInt(), h.roundToInt()) {
            // topStart / bottomStart alignment of the child inside the factor box.
            val x = if (rtl) w - cw else 0f
            val y = if (motion.alignEnd) h - ch else 0f
            placeExact(p, x, y)
        }
    }
}
