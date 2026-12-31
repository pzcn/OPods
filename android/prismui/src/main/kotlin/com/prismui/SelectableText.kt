package com.prismui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.magnifier
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Lets the [Text]s under it be selected together, with the edit menu.
 * Compose draws the platform magnifier for its own text, which cannot be
 * replaced; [textLoupe] is the iOS loupe for text drawn by hand.
 */
@Composable
fun SelectionArea(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val line = LocalTextStyle.current.let { s -> if (s.lineHeight.isSp) s.lineHeight.value else s.fontSize.value * 1.2f } *
        androidx.compose.ui.platform.LocalDensity.current.density
    SelectionContainer(modifier.prismLoupe(LocalLoupe.current) { line }) { content() }
}

/** Text on its own that can be selected, without a [SelectionArea] around it. */
@Composable
fun SelectableText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle? = null,
    textAlign: TextAlign = TextAlign.Start,
    maxLines: Int? = null,
    minLines: Int? = null,
) {
    val state = remember { TextFieldState(text) }
    if (state.text.toString() != text) state.setTextAndPlaceCursorAtEnd(text)
    TextField(
        state = state,
        modifier = modifier,
        decoration = null,
        readOnly = true,
        maxLines = maxLines,
        minLines = minLines,
        textAlign = textAlign,
        style = LocalTextStyle.current.merge(style),
    )
}

private const val POPUP_MAX_WIDTH = 400f
private const val POPUP_MAX_HEIGHT = 400f
private const val POPUP_GAP = 4f
private const val POPUP_MARGIN = 8f

/**
 * Lays [content] out below the caret line when it fits there or that side
 * has more room, and above it otherwise, measuring it rather than estimating
 * its height, inside the area less [padding]. [caretRect] is in px.
 */
@Composable
fun CaretPopupLayout(caretRect: Rect, modifier: Modifier = Modifier, padding: EdgeInsets = EdgeInsets.Zero, content: @Composable () -> Unit) {
    Layout(content, modifier) { ms, c ->
        val d = density
        val below = caretRect.bottom + POPUP_GAP * d
        val above = caretRect.top - POPUP_GAP * d
        val top = (padding.top + POPUP_MARGIN) * d
        fun bottom(h: Float) = h - (padding.bottom + POPUP_MARGIN) * d
        val h = c.maxHeight.toFloat()
        val w = c.maxWidth.toFloat()
        val room = max(bottom(h) - below, above - top)
        val maxW = min(POPUP_MAX_WIDTH * d, max(0f, w - (padding.horizontal + POPUP_MARGIN * 2) * d))
        val p = ms.first().measure(Constraints(0, maxW.roundToInt(), 0, room.coerceIn(0f, POPUP_MAX_HEIGHT * d).roundToInt()))
        val spaceBelow = bottom(h) - below
        val spaceAbove = above - top
        val opensBelow = p.height <= spaceBelow || spaceBelow >= spaceAbove
        val y0 = if (opensBelow) below else above - p.height
        fun clampInto(start: Float, extent: Float, lo: Float, hi: Float) = start.coerceIn(lo, max(lo, hi - extent))
        layout(c.maxWidth, c.maxHeight) {
            placeExact(
                p,
                clampInto(caretRect.left, p.width.toFloat(), (padding.left + POPUP_MARGIN) * d, w - (padding.right + POPUP_MARGIN) * d),
                clampInto(y0, p.height.toFloat(), top, bottom(h)),
            )
        }
    }
}

// --- text_loupe.dart ---

/** Measured on iOS 27. */
private val loupeSize = androidx.compose.ui.geometry.Size(115f, 85f)
private const val LOUPE_GAP_ABOVE_LINE_CENTER = 75f
private const val LOUPE_EDGE_PADDING = 8f
private const val LOUPE_MAX_GROWTH = 1.2
private val loupeGrowSpring = com.prismui.animation.SpringDescription(mass = 1.0, stiffness = 70.0, damping = 10.0)
private val loupeFollowSpring = com.prismui.animation.SpringDescription(mass = 1.0, stiffness = 506.0, damping = 37.8)

/** Where a loupe shows: the caret's line (px, in the node's space) and the finger (px). */
@androidx.compose.runtime.Immutable
data class MagnifierInfo(val caretRect: Rect, val gesturePosition: androidx.compose.ui.geometry.Offset)

/**
 * An iOS-style text loupe over the node it modifies while [info] is not null:
 * it grows out of the caret on a bouncy spring to 115×85 dp, 75 dp above the
 * line's center, follows the finger across within 8 dp of the screen's edges,
 * and magnifies 1.25×. Compose's own text fields draw the platform
 * magnifier, which cannot be replaced; this serves text drawn by hand.
 */
@Composable
fun Modifier.textLoupe(info: MagnifierInfo?): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val grow = remember { com.prismui.animation.AnimationController(scope, 0.0, lowerBound = 0.0, upperBound = LOUPE_MAX_GROWTH) }
    val x = remember { com.prismui.animation.AnimationController(scope, 0.0, lowerBound = Double.NEGATIVE_INFINITY, upperBound = Double.POSITIVE_INFINITY) }
    val target = remember { doubleArrayOf(Double.NaN) }
    val last = remember { androidx.compose.runtime.mutableStateOf<MagnifierInfo?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { grow.dispose(); x.dispose() } }
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val screenWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp * density
    androidx.compose.runtime.LaunchedEffect(info) {
        if (info != null) {
            last.value = info
            if (grow.status == com.prismui.animation.AnimationStatus.Dismissed || grow.status == com.prismui.animation.AnimationStatus.Reverse) {
                grow.animateWith(com.prismui.animation.SpringSimulation(loupeGrowSpring, grow.value, 1.0, grow.velocity))
            }
            val inset = (LOUPE_EDGE_PADDING + loupeSize.width / 2) * density
            val t = info.gesturePosition.x.toDouble().coerceIn(inset.toDouble(), max(inset, screenWidth - inset).toDouble())
            if (target[0].isNaN()) x.value = t
            else if (target[0] != t) x.animateWith(com.prismui.animation.SpringSimulation(loupeFollowSpring, x.value, t, x.velocity))
            target[0] = t
        } else if (grow.value > 0) {
            // Plays back into the caret before it goes.
            grow.animateBack(0.0, 276L)
            target[0] = Double.NaN
        }
    }
    val shown = last.value ?: return this
    if (grow.value <= 0.0 && info == null) return this
    val t = grow.value.toFloat()
    val travel = min(t, 1f)
    val caret = shown.caretRect
    val w = caret.width + (loupeSize.width * density - caret.width) * t
    val h = caret.height + (loupeSize.height * density - caret.height) * t
    val gap = LOUPE_GAP_ABOVE_LINE_CENTER * density * travel
    val center = androidx.compose.ui.geometry.Offset(caret.center.x + (x.value.toFloat() - caret.center.x) * travel, caret.center.y - gap)
    return this.magnifier(
        sourceCenter = { androidx.compose.ui.geometry.Offset(center.x, caret.center.y) },
        magnifierCenter = { center - androidx.compose.ui.geometry.Offset(center.x, caret.center.y) },
        zoom = 1.25f,
        size = androidx.compose.ui.unit.DpSize((w / density).dp, (h / density).dp),
        cornerRadius = (min(w, h) / 2 / density).dp,
        elevation = 4.dp,
    )
}
