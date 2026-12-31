package com.prismui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import android.view.SoundEffectConstants
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.StoppedAnimation
import com.prismui.foundation.BorderSide
import com.prismui.foundation.BoxConstraints
import com.prismui.foundation.ShapeBorder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt

/** How a surface shows that it is held down. */
enum class PressLook {
    /** Lays the ink color over the fill while held and, on Android, sends a sparkle out. */
    Ink,

    /** Tints the whole surface, as iOS 27 tints a held button. */
    Tint,
    None,
}

@Immutable
internal data class Look(val fill: Color, val side: BorderSide, val foreground: Color?)

object PressSurfaceDefaults {
    const val lookDuration = 200L
    val lookCurve = Curves.fastOutSlowIn
}

private const val REVEAL_DELAY = 150L
private const val TINT_RELEASE = 250L
private const val INK_FADE = 200L
private const val HOVER_ALPHA = 0.04f
private const val INK_ALPHA = 0.1f
private const val TINT_FADE = 0.25f
private const val TINT_LIFT = 0.2f

/**
 * A surface that answers a press with ink or a tint, rings itself when a key
 * moves focus to it, and eases between fills.
 */
@Composable
fun PressSurface(
    fill: Color,
    shape: ShapeBorder,
    modifier: Modifier = Modifier,
    look: PressLook = PressLook.Ink,
    side: BorderSide = BorderSide.None,
    ringColor: Color? = null,
    ringStandsOff: Boolean = false,
    foreground: Color? = null,
    inkColor: Color? = null,
    iconSize: Float? = null,
    textStyle: TextStyle? = null,
    padding: EdgeInsets = EdgeInsets.Zero,
    minimum: BoxConstraints = BoxConstraints(),
    tapTarget: Size = Size.Zero,
    onPressed: (() -> Unit)? = null,
    inert: Boolean = false,
    selected: Boolean = false,
    statesController: WidgetStatesController? = null,
    reportsHover: Boolean = false,
    showsHover: Boolean = true,
    childFills: Boolean = false,
    clipsChild: Boolean = false,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val enabled = onPressed != null && !inert
    val colorScheme = Theme.colorScheme
    val view = LocalView.current
    val inScrollView = LocalInScrollView.current
    val inputMode = LocalInputModeManager.current
    val disableAnimations = LocalDisableAnimations.current
    fun dur(ms: Long) = if (disableAnimations) 0L else ms

    val st = remember { PressState(scope) }
    LocalSourceColorProbe.current?.let { if (it.color == null) it.color = fill }
    val currentOnPressed by rememberUpdatedState(onPressed)
    val currentLook by rememberUpdatedState(look)
    st.statesController = statesController
    statesController?.update(WidgetState.Disabled, !enabled)
    DisposableEffect(Unit) { onDispose { st.dispose() } }

    if (!enabled && (st.reveal != null || st.press.value > 0)) st.cancelPress(look, ::dur)

    val sparkling = true

    fun invoke() {
        if (!(currentOnPressed != null && !inert)) return
        view.playSoundEffect(SoundEffectConstants.CLICK)
        currentOnPressed?.invoke()
    }

    fun activate() {
        if (!enabled) return
        if (look == PressLook.Ink && sparkling) {
            st.sparkles.start(null, scope, dur(617))
        } else {
            st.showPress()
            st.releasePress(look, ::dur)
        }
        invoke()
    }

    // The ring shows only for focus a key moved.
    val ringed = st.focused && inputMode.inputMode == InputMode.Keyboard
    val effectiveSide = if (!ringed) side else focusRingSide(colorScheme, fill = fill, standsOff = ringStandsOff).let {
        if (ringColor != null) it.copy(color = ringColor) else it
    }
    val lookNow = Look(fill, effectiveSide, foreground)
    st.moveLook(lookNow, dur(PressSurfaceDefaults.lookDuration))
    val previousLook = st.previousLook ?: lookNow
    val transition = st.lookCurve ?: StoppedAnimation(1.0)

    val slop = LocalViewConfiguration.current.touchSlop
    val pointerModifier = if (!enabled) Modifier else Modifier.pointerInput(look, inScrollView, sparkling) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true, pass = PointerEventPass.Main)
            val inking = currentLook == PressLook.Ink
            st.inking = inking
            val mouse = down.type == PointerType.Mouse
            var downReported = false
            fun reportDown() {
                if (downReported) return
                downReported = true
                if (st.inking) {
                    if (sparkling) st.sparkles.start(down.position - st.visualOrigin, scope, dur(617))
                    st.fadeInInk(dur(INK_FADE))
                }
            }
            if (inking) {
                if (mouse) st.fadeInInk(dur(INK_FADE))
                // A tap alone in its arena wins at once; beside a scroll it
                // waits out Flutter's press timeout.
                if (!inScrollView) reportDown()
            } else {
                if (inScrollView) {
                    st.reveal = scope.launch { delay(REVEAL_DELAY); st.showPress() }
                } else {
                    st.showPress()
                }
            }
            val deadline = if (inScrollView && inking) scope.launch { delay(100); reportDown() } else null
            var canceled = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed) { canceled = true; break }
                if (!change.pressed) {
                    change.consume()
                    break
                }
                if ((change.position - down.position).getDistance() > slop) { canceled = true; break }
            }
            deadline?.cancel()
            if (canceled) {
                st.cancelPress(currentLook, ::dur)
            } else {
                reportDown()
                st.releasePress(currentLook, ::dur)
                invoke()
            }
        }
    }

    val hoverModifier = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Main)
                when (e.type) {
                    PointerEventType.Enter -> st.setHovered(true, reportsHover)
                    PointerEventType.Exit -> st.setHovered(false, reportsHover)
                }
            }
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val focusModifier = Modifier
        .onFocusChanged {
            if (it.isFocused != st.focused) {
                st.focused = it.isFocused
                statesController?.update(WidgetState.Focused, it.isFocused)
            }
        }
        .onKeyEvent {
            if (enabled && it.type == KeyEventType.KeyUp &&
                (it.key == Key.Enter || it.key == Key.Spacebar || it.key == Key.NumPadEnter || it.key == Key.DirectionCenter)
            ) {
                activate(); true
            } else false
        }
        .focusable(enabled, interactionSource)

    val semantics = Modifier.semantics(mergeDescendants = true) {
        role = Role.Button
        if (selected) this.selected = true
        if (!enabled) disabled()
        if (enabled) onClick { activate(); true }
    }

    val hover = if (showsHover && look != PressLook.None) colorScheme.onSurface.copy(alpha = HOVER_ALPHA) else Color.Transparent
    val ink = (inkColor ?: foreground ?: colorScheme.onSurface).let { it.copy(alpha = INK_ALPHA) }
    val dark = colorScheme.brightness == Brightness.Dark

    CardSurfaceLayout(
        modifier = modifier
            .then(semantics)
            .then(pointerModifier)
            .then(hoverModifier)
            .then(focusModifier),
        st = st,
        shape = shape,
        look = look,
        lookNow = lookNow,
        previousLook = previousLook,
        transition = transition,
        hover = hover,
        interactive = enabled,
        inkColor = ink,
        dark = dark,
        padding = padding,
        minimum = minimum,
        tapTarget = tapTarget,
        childFills = childFills,
        clipsChild = clipsChild,
    ) {
        ThemedContent(lookNow.foreground, previousLook.foreground, transition, iconSize, textStyle, content)
    }
}

@Composable
private fun ThemedContent(
    foreground: Color?,
    previous: Color?,
    transition: com.prismui.animation.DoubleAnimation,
    iconSize: Float?,
    textStyle: TextStyle?,
    content: @Composable () -> Unit,
) {
    if (foreground == null && iconSize == null && textStyle == null) {
        content()
        return
    }
    val t = transition.value.toFloat()
    val color = lerpNullable(previous, foreground, t)
    IconTheme(IconThemeData(color = color, size = iconSize)) {
        if (textStyle != null) {
            DefaultTextStyle(if (color != null) textStyle.copy(color = color) else textStyle, content = content)
        } else content()
    }
}

/** Flutter's Color.lerp with nulls as transparent. */
fun lerpNullable(a: Color?, b: Color?, t: Float): Color? = when {
    a == null && b == null -> null
    a == null -> b!!.copy(alpha = b.alpha * t)
    b == null -> a.copy(alpha = a.alpha * (1 - t))
    else -> lerp(a, b, t)
}

/** Flutter's Color.alphaBlend. */
fun alphaBlend(foreground: Color, background: Color): Color = foreground.compositeOver(background)

internal class PressState(private val scope: kotlinx.coroutines.CoroutineScope) {
    val press = AnimationController(scope)
    val sparkles = PressSparkles()
    var statesController: WidgetStatesController? = null
    var inking = false
    var inkHeld = false
    var reveal: Job? = null
    var focused by mutableStateOf(false)
    var hovered by mutableStateOf(false)
    var visualOrigin = Offset.Zero

    var current: Look? = null
    var previousLook: Look? by mutableStateOf(null)
    private var lookMotion: AnimationController? = null
    var lookCurve: CurvedAnimation? by mutableStateOf(null)

    fun moveLook(look: Look, durationMillis: Long) {
        val cur = current
        current = look
        if (cur == null || cur == look) return
        val from = previousLook ?: cur
        val progress = lookCurve?.value?.toFloat() ?: 1f
        previousLook = Look(
            lerp(from.fill, cur.fill, progress),
            BorderSide.lerp(from.side, cur.side, progress),
            lerpNullable(from.foreground, cur.foreground, progress),
        )
        val motion = lookMotion ?: AnimationController(scope).also { lookMotion = it }
        if (lookCurve == null) lookCurve = CurvedAnimation(motion, PressSurfaceDefaults.lookCurve)
        motion.durationMillis = durationMillis
        motion.forward(from = 0.0)
    }

    fun setHovered(h: Boolean, report: Boolean) {
        hovered = h
        if (report) statesController?.update(WidgetState.Hovered, h)
    }

    fun fadeInInk(durationMillis: Long) {
        if (inkHeld) return
        inkHeld = true
        press.animateTo(1.0, durationMillis)
        statesController?.update(WidgetState.Pressed, true)
    }

    fun showPress() {
        reveal = null
        press.value = 1.0
        statesController?.update(WidgetState.Pressed, true)
    }

    fun releasePress(look: PressLook, dur: (Long) -> Long) {
        inkHeld = false
        reveal?.cancel()
        reveal = null
        if (press.value == 0.0) {
            press.stop()
            statesController?.update(WidgetState.Pressed, false)
            return
        }
        if (look == PressLook.None) {
            cancelPress(look, dur)
            return
        }
        val ink = look == PressLook.Ink
        val f = press.animateTo(
            0.0,
            dur(if (ink) INK_FADE else TINT_RELEASE),
            if (ink) Curves.linear else Curves.easeInOut,
        )
        f.invokeOnCompletion {
            if (press.value == 0.0) statesController?.update(WidgetState.Pressed, false)
        }
    }

    fun cancelPress(look: PressLook, dur: (Long) -> Long) {
        if (look == PressLook.Ink) {
            releasePress(look, dur)
            return
        }
        reveal?.cancel()
        reveal = null
        press.value = 0.0
        statesController?.update(WidgetState.Pressed, false)
    }

    fun dispose() {
        reveal?.cancel()
        sparkles.dispose()
        press.dispose()
        lookMotion?.dispose()
    }
}

@Composable
private fun CardSurfaceLayout(
    modifier: Modifier,
    st: PressState,
    shape: ShapeBorder,
    look: PressLook,
    lookNow: Look,
    previousLook: Look,
    transition: com.prismui.animation.DoubleAnimation,
    hover: Color,
    interactive: Boolean,
    inkColor: Color,
    dark: Boolean,
    padding: EdgeInsets,
    minimum: BoxConstraints,
    tapTarget: Size,
    childFills: Boolean,
    clipsChild: Boolean,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current.density
    var visual by remember { mutableStateOf(Rect.Zero) }
    val exact = remember { ExactSize() }
    val tintModifier = Modifier.graphicsLayer {
        val p = st.press.value.toFloat()
        if (look == PressLook.Tint && p > 0f) {
            if (dark) {
                if (Build.VERSION.SDK_INT >= 31) {
                    val lift = TINT_LIFT * p
                    val keep = 1 - lift
                    val white = 255 * lift
                    val m = ColorMatrix(
                        floatArrayOf(
                            keep, 0f, 0f, 0f, white,
                            0f, keep, 0f, 0f, white,
                            0f, 0f, keep, 0f, white,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    )
                    renderEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m)).asComposeRenderEffect()
                }
                alpha = 1f
            } else {
                renderEffect = null
                alpha = 1 - TINT_FADE * p
            }
        } else {
            renderEffect = null
            alpha = 1f
        }
    }
    val paintModifier = Modifier.drawWithContent {
        val rect = visual
        val progress = transition.value.toFloat()
        var fill = lerp(previousLook.fill, lookNow.fill, progress)
        if (st.hovered && interactive && hover.alpha > 0f) fill = alphaBlend(hover, fill)
        val pressed = st.press.value.toFloat()
        if (pressed > 0f && look == PressLook.Ink) {
            fill = alphaBlend(inkColor.copy(alpha = inkColor.alpha * pressed), fill)
        }
        if (fill.alpha > 0f) drawPath(shape.getOuterPath(rect, density), fill)
        if (!st.sparkles.isEmpty || st.sparkles.version.intValue >= 0) {
            if (!st.sparkles.isEmpty) {
                val clip = shape.getOuterPath(rect, density)
                drawContext.canvas.save()
                drawContext.canvas.clipPath(clip)
                st.sparkles.paint(this, rect, inkColor)
                drawContext.canvas.restore()
            }
        }
        val s = BorderSide.lerp(previousLook.side, lookNow.side, progress)
        if (!s.none && s.width > 0f) shape.copyWith(side = s).paint(this, rect)
        if (clipsChild) {
            val clip = shape.getOuterPath(rect, density)
            drawContext.canvas.save()
            drawContext.canvas.clipPath(clip)
            drawContent()
            drawContext.canvas.restore()
        } else {
            drawContent()
        }
    }
    val policy = remember(padding, minimum, tapTarget, childFills, density) {
        fun IntrinsicMeasureScope.intrinsic(extent: Int, inset: Float, outerInset: Float, min: Float, tap: Float, measure: (IntrinsicMeasurable, Int) -> Int, ms: List<IntrinsicMeasurable>): Int {
            val inner = if (extent == Constraints.Infinity) extent else max(0, extent - (outerInset * density).roundToInt())
            val content = ms.firstOrNull()?.let { measure(it, inner) } ?: 0
            return max(max(content + (inset * density).roundToInt(), (min * density).roundToInt()), (tap * density).roundToInt())
        }
        intrinsicPolicy(
            minWidth = { ms, h -> intrinsic(h, padding.horizontal, padding.vertical, minimum.minWidth, tapTarget.width, { m, e -> m.minIntrinsicWidth(e) }, ms) },
            maxWidth = { ms, h -> intrinsic(h, padding.horizontal, padding.vertical, minimum.minWidth, tapTarget.width, { m, e -> m.maxIntrinsicWidth(e) }, ms) },
            minHeight = { ms, w -> intrinsic(w, padding.vertical, padding.horizontal, minimum.minHeight, tapTarget.height, { m, e -> m.minIntrinsicHeight(e) }, ms) },
            maxHeight = { ms, w -> intrinsic(w, padding.vertical, padding.horizontal, minimum.minHeight, tapTarget.height, { m, e -> m.maxIntrinsicHeight(e) }, ms) },
        ) { measurables, constraints ->
        val ec = ExactConstraints.take(constraints)
        val c = BoxConstraints(ec.minWidth / density, ec.maxWidth / density, ec.minHeight / density, ec.maxHeight / density)
        val outer = minimum.enforce(c)
        val inner = outer.deflate(padding)
        val childC = if (childFills) inner else inner.loosen()
        val placeable = measurables.firstOrNull()?.measureExact(
            ExactConstraints(childC.minWidth * density, childC.maxWidth * density, childC.minHeight * density, childC.maxHeight * density),
        )
        val childSize = if (placeable == null) Size.Zero else Size(placeable.exactWidth(placeable.width) / density, placeable.exactHeight(placeable.height) / density)
        val contentSize = inner.constrain(childSize)
        val visualSize = outer.constrain(Size(contentSize.width + padding.horizontal, contentSize.height + padding.vertical))
        val size = c.constrain(Size(max(visualSize.width, tapTarget.width), max(visualSize.height, tapTarget.height)))
        exact.width = size.width * density
        exact.height = size.height * density
        val w = (size.width * density).roundToInt().coerceIn(constraints.minWidth, if (constraints.hasBoundedWidth) constraints.maxWidth else Constraints.Infinity)
        val h = (size.height * density).roundToInt().coerceIn(constraints.minHeight, if (constraints.hasBoundedHeight) constraints.maxHeight else Constraints.Infinity)
        val vx = (size.width - visualSize.width) / 2
        val vy = (size.height - visualSize.height) / 2
        val newVisual = Rect(vx * density, vy * density, (vx + visualSize.width) * density, (vy + visualSize.height) * density)
        if (newVisual != visual) visual = newVisual
        st.visualOrigin = newVisual.topLeft
        val cx = vx + padding.left + (contentSize.width - childSize.width) / 2
        val cy = vy + padding.top + (contentSize.height - childSize.height) / 2
        layout(w, h) {
            placeable?.let { placeExact(it, cx * density, cy * density) }
        }
    }
    }
    Layout(
        content = { ExactBox { content() } },
        modifier = modifier.exactSize(exact).then(tintModifier).then(paintModifier),
        measurePolicy = policy,
    )
}
