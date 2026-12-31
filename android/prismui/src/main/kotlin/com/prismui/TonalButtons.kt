package com.prismui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.prismui.animation.SpringDescription
import com.prismui.animation.SpringValue
import com.prismui.icons.Glyph
import com.prismui.icons.GlyphIcon
import com.prismui.icons.Glyphs
import kotlin.math.min

// iOS 27 on iPad marks the button of a group under a pointer with a capsule
// 4 pt inside the group, sliding to the next on a spring and fading in place.
private const val MARK_ALPHA = 0.08f
private val markInsets = EdgeInsets.symmetric(horizontal = 2f, vertical = 4f)
private val markSlide = SpringDescription.withDampingRatio(mass = 1.0, stiffness = 2350.0, ratio = 0.95)
private val markFade = SpringDescription.withDurationAndBounce(380)

@Stable
internal class HoverMark(scope: kotlinx.coroutines.CoroutineScope) {
    val travel = SpringValue(scope, 1.0)
    val shown = SpringValue(scope, 0.0)
    var area: LayoutCoordinates? = null
    var slot: Any? = null
    var box: LayoutCoordinates? = null
    var from: Rect? = null
    var painted: Rect? = null
    private val hidden get() = shown.value < 0.01

    fun enter(slot: Any, box: LayoutCoordinates) {
        this.slot = slot
        this.box = box
        from = if (hidden) null else painted
        if (from == null) travel.jumpTo(1.0) else { travel.jumpTo(0.0); travel.springTo(1.0, markSlide) }
        shown.springTo(1.0, markFade)
    }

    fun leave(slot: Any) {
        if (this.slot == slot) {
            this.slot = null
            box = null
            from = painted
            shown.springTo(0.0, markFade)
        }
    }

    private fun slotRect(density: Float): Rect? {
        val b = box ?: return null
        val a = area ?: return null
        if (!b.isAttached || !a.isAttached) return null
        val r = a.localBoundingBoxOf(b, clipBounds = true)
        return Rect(r.left + markInsets.left * density, r.top + markInsets.top * density, r.right - markInsets.right * density, r.bottom - markInsets.bottom * density)
    }

    fun rect(density: Float): Rect? {
        if (hidden) { painted = null; return null }
        val s = slotRect(density)
        val f = from
        val t = travel.value.toFloat()
        val r = when {
            s == null -> f
            f == null -> s
            else -> Rect(f.left + (s.left - f.left) * t, f.top + (s.top - f.top) * t, f.right + (s.right - f.right) * t, f.bottom + (s.bottom - f.bottom) * t)
        }
        painted = r
        return r
    }

    fun dispose() { travel.dispose(); shown.dispose() }
}

internal val LocalHoverMark = compositionLocalOf<HoverMark?> { null }

@Composable
private fun HoverSlot(mark: HoverMark, enabled: Boolean, content: @Composable () -> Unit) {
    val key = remember { Any() }
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    DisposableEffect(mark, enabled) {
        if (!enabled) mark.leave(key)
        onDispose { mark.leave(key) }
    }
    ExactBox(
        Modifier
            .onGloballyPositioned { coords = it }
            .pointerInput(enabled) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent(PointerEventPass.Main)
                        val touch = e.changes.firstOrNull()?.type == PointerType.Touch
                        if (e.type == PointerEventType.Enter && enabled && !touch) coords?.let { mark.enter(key, it) }
                        if (e.type == PointerEventType.Exit) mark.leave(key)
                    }
                }
            }
    ) { content() }
}

/** Buttons sharing one filled pill, which answers a press as a single button does. */
@Composable
fun TonalButtonGroup(modifier: Modifier = Modifier, size: TonalButtonSize = TonalButtonSize.Bar, count: Int = 2, content: @Composable () -> Unit) {
    val cs = Theme.colorScheme
    val scope = rememberCoroutineScope()
    val mark = if (count > 1) remember { HoverMark(scope) } else null
    DisposableEffect(mark) { onDispose { mark?.dispose() } }
    val row: @Composable () -> Unit = { FlutterRow { content() } }
    val buttons: @Composable () -> Unit = {
        TonalButtonTheme(grouped = true, size = size) {
            if (mark == null) row() else CompositionLocalProvider(LocalHoverMark provides mark) {
                ExactBox(
                    Modifier
                        .onGloballyPositioned { mark.area = it }
                        .drawBehind {
                            val r = mark.rect(density) ?: return@drawBehind
                            if (r.width <= 0 || r.height <= 0) return@drawBehind
                            drawPath(AppShape.full.getOuterPath(r, density), cs.onSurface.copy(alpha = MARK_ALPHA * min(mark.shown.value, 1.0).toFloat()))
                        },
                ) { row() }
            }
        }
    }
    if (LocalGooSurface.current) {
        ElasticPress(modifier) { GooPane { buttons() } }
        return
    }
    if (LocalGlassButtons.current) {
        // The group's glass lights from wherever a finger is down on it.
        var down by remember { mutableStateOf(false) }
        ElasticPress(modifier) {
            ExactBox(
                Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            down = e.changes.any { it.pressed }
                        }
                    }
                },
            ) { LiquidGlass(LiquidGlassStyle.regular(cs), pressed = down) { buttons() } }
        }
        return
    }
    ElasticPress(modifier) {
        ExactBox(Modifier.shapeDecoration(AppShape.full, raisedSurfaceLevel.colorOf(cs))) { buttons() }
    }
}

/** A labelled button on the fill of a tonal group, for an action that is not the screen's main one. */
@Composable
fun TonalButton(
    label: String,
    onPressed: (() -> Unit)?,
    modifier: Modifier = Modifier,
    size: TonalButtonSize = TonalButtonSize.Section,
    glyph: Glyph? = null,
) {
    val cs = Theme.colorScheme
    ElasticPress(modifier, enabled = onPressed != null) {
        ExactBox(Modifier.shapeDecoration(AppShape.full, raisedSurfaceLevel.colorOf(cs))) {
            TonalButtonTheme(grouped = true, size = size) {
                if (glyph == null) FilledButton(onPressed) { Text(label) }
                else FilledButton(onPressed, icon = { GlyphIcon(glyph, fill = 1f) }) { Text(label) }
            }
        }
    }
}

private val LocalGlassButtons = compositionLocalOf { false }

object TonalButtonThemeDefaults {
    const val filledHorizontalPadding = 14f

    /** Whether a button here stands on glass of its own. */
    val glass: Boolean @Composable get() = LocalGlassButtons.current
}

/**
 * Fills every button below and leaves a press to the swell of [ElasticPress];
 * inside a [TonalButtonGroup] the group is filled.
 */
@Composable
fun TonalButtonTheme(
    grouped: Boolean = false,
    glass: Boolean = false,
    size: TonalButtonSize = TonalButtonSize.Bar,
    content: @Composable () -> Unit,
) {
    val cs = Theme.colorScheme
    val goo = !grouped && LocalGooSurface.current
    val paned = glass && !grouped && !goo
    val fill = if (grouped || paned || goo) Colors.Transparent else raisedSurfaceLevel.colorOf(cs)
    val foreground = cs.onSurface
    val disabledForeground = foreground.copy(alpha = 0.38f)
    fun paneOf(tinted: (Set<WidgetState>) -> Boolean): ButtonBackground? {
        if (!paned) return null
        return liquidGlassButtonBackground(cs) { states -> if (tinted(states)) cs.primary else null }
    }
    val iconPane: ButtonBackground? = if (goo) ButtonBackground(gooButtonBackground) else paneOf { WidgetState.Selected in it }
    val filledPane = paneOf { WidgetState.Disabled !in it }
    fun feedback(pane: ButtonBackground?): ButtonBackground = ButtonBackground(
        builder = { states, child ->
            val content: @Composable () -> Unit = if (pane == null) child else ({ pane.builder(states, child) })
            val mark = LocalHoverMark.current
            if (mark == null) ElasticHover { content() }
            else HoverSlot(mark, WidgetState.Disabled !in states) { content() }
        },
        fill = pane?.fill,
    )
    val filledFill: Color? = if (grouped) fill else if (filledPane == null) null else Colors.Transparent
    val theme = LocalButtonTheme.current.copy(
        icon = ButtonStyle.from(
            backgroundColor = fill,
            foregroundColor = foreground,
            disabledBackgroundColor = fill,
            disabledForegroundColor = disabledForeground,
            fixedSize = Size(size.button, size.button),
            minimumSize = Size(size.button, size.button),
            padding = EdgeInsets.Zero,
            iconSize = size.icon,
            tapTargetSize = TapTargetSize.ShrinkWrap,
            backgroundLayer = feedback(iconPane),
            pressLook = PressLook.None,
            ringStandsOff = paned,
        ),
        filled = ButtonStyle.from(
            backgroundColor = filledFill,
            disabledBackgroundColor = filledFill,
            foregroundColor = if (grouped) foreground else if (paned) cs.onPrimary else null,
            disabledForegroundColor = if (grouped) disabledForeground else null,
            minimumSize = Size(size.button, size.button),
            padding = EdgeInsets.symmetric(horizontal = TonalButtonThemeDefaults.filledHorizontalPadding),
            tapTargetSize = TapTargetSize.ShrinkWrap,
            backgroundLayer = feedback(filledPane),
            pressLook = PressLook.None,
            ringStandsOff = !grouped,
        ),
    )
    CompositionLocalProvider(LocalGlassButtons provides paned) {
        ButtonTheme(theme) { IconTheme(IconThemeData(fill = 1f), content) }
    }
}

/** Whether buttons here stand on a goo surface's panes. */
val LocalGooSurface = compositionLocalOf { false }

@Suppress("unused") private fun unusedBounds(c: LayoutCoordinates) = c.boundsInParent()
@Suppress("unused") private val unusedOffset = Offset.Zero
