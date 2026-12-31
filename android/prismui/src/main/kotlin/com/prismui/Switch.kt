package com.prismui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.prismui.animation.AnimationController
import com.prismui.animation.Curves
import com.prismui.animation.CurvedAnimation
import com.prismui.animation.FlippedCurve
import com.prismui.foundation.BoxShadow
import com.prismui.foundation.drawBoxShadows
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

object SwitchDefaults {
    const val trackWidth = 52f
    const val trackHeight = 32f

    /** M3's layout: 4 dp either side of the track, as tall as a tap target. */
    const val edgeInset = 4f
}

private const val THUMB = 24f
private val MID_THUMB = Size(34f, 22f)
private const val HELD_THUMB = 40f
private val HELD_STRETCH = Offset(10f, -2f)
private const val TOGGLE_DURATION = 300L
private const val PRESS_DURATION = 150L
private const val TAP_LIFT = 200L

private class SwitchState(scope: kotlinx.coroutines.CoroutineScope, value: Boolean) {
    val toggle = AnimationController(scope, if (value) 1.0 else 0.0, TOGGLE_DURATION)
    var positionCurve by mutableStateOf<com.prismui.animation.Curve>(Curves.easeOutBack)
    var positionReverse by mutableStateOf<com.prismui.animation.Curve>(FlippedCurve(Curves.easeOutBack))
    val pressController = AnimationController(scope, durationMillis = PRESS_DURATION)
    val press = CurvedAnimation(pressController, Curves.easeOutCubic)
    var position = CurvedAnimation(toggle, positionCurve, positionReverse)
    var tapLift: Job? = null
    var dragging = false
    var focused by mutableStateOf(false)
    var lastValue = value

    fun setCurves(c: com.prismui.animation.Curve, r: com.prismui.animation.Curve) {
        positionCurve = c; positionReverse = r
        position = CurvedAnimation(toggle, c, r)
    }
}

/**
 * The M3 switch's track and thumb, filled solid while off. A press lifts the
 * thumb out past the track, white as iOS's solid thumb is.
 */
@Composable
fun Switch(
    value: Boolean,
    onChanged: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    semanticLabel: String? = null,
) {
    val scope = rememberCoroutineScope()
    val st = remember { SwitchState(scope, value) }
    DisposableEffect(Unit) { onDispose { st.toggle.dispose(); st.pressController.dispose(); st.tapLift?.cancel() } }
    val enabled = onChanged != null
    val currentValue by rememberUpdatedState(value)
    val currentOnChanged by rememberUpdatedState(onChanged)
    st.toggle.durationMillis = motionDuration(TOGGLE_DURATION)
    st.pressController.durationMillis = motionDuration(PRESS_DURATION)
    val tapLiftMs = motionDuration(TAP_LIFT)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val cs = Theme.colorScheme
    val glass = LocalLiquidGlass.current.enabled

    fun settle() { if (currentValue) st.toggle.forward() else st.toggle.reverse() }
    fun flip() { currentOnChanged?.invoke(!currentValue) }
    fun handlePress() { st.tapLift?.cancel(); st.pressController.forward() }
    fun liftAcross() {
        handlePress()
        st.tapLift = scope.launch { delay(tapLiftMs); st.pressController.reverse() }
    }

    if (st.lastValue != value) {
        st.lastValue = value
        if (st.toggle.isDismissed || st.toggle.isCompleted) st.setCurves(Curves.easeOutBack, FlippedCurve(Curves.easeOutBack))
        // A drag hands over its flip with the thumb already past halfway.
        val across = abs(st.toggle.value - (if (value) 1.0 else 0.0)) > 0.5
        if (across && enabled) liftAcross()
        settle()
    }

    fun handleRelease() {
        if (!st.dragging) {
            flip(); liftAcross(); return
        }
        st.pressController.reverse()
        st.dragging = false
        if ((st.toggle.value >= 0.5) == currentValue) { settle(); return }
        flip()
        scope.launch { kotlinx.coroutines.yield(); settle() }
    }

    fun handleCancel() {
        st.pressController.reverse()
        if (st.dragging) { st.dragging = false; settle() }
    }

    val slop = LocalViewConfiguration.current.touchSlop
    val gesture = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            // Flutter's tap reports its down after the press timeout, or at the
            // up, while a drag still competes for the pointer.
            var downReported = false
            val timeout = scope.launch { delay(100); downReported = true; handlePress() }
            var dragging = false
            var acc = 0f
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Main)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (!c.pressed) {
                    timeout.cancel()
                    if (dragging) handleRelease()
                    else if (!c.isConsumed) {
                        if (!downReported) handlePress()
                        handleRelease()
                    } else handleCancel()
                    return@awaitEachGesture
                }
                if (c.isConsumed && !dragging) { timeout.cancel(); handleCancel(); return@awaitEachGesture }
                val dx = c.positionChange().x
                if (!dragging) {
                    acc += dx
                    if (abs(acc) > slop) {
                        timeout.cancel()
                        dragging = true
                        handlePress()
                        st.dragging = true
                        st.setCurves(Curves.linear, Curves.linear)
                    }
                }
                if (dragging) {
                    c.consume()
                    val d = dx / density
                    st.toggle.value = st.toggle.value + (if (rtl) -d else d) / (SwitchDefaults.trackWidth - SwitchDefaults.trackHeight)
                }
            }
            timeout.cancel()
            handleCancel()
        }
    }

    val inputMode = LocalInputModeManager.current
    val height = if (Theme.data.tapTargetSize == TapTargetSize.Padded) kMinInteractiveDimension else kMinInteractiveDimension - 8
    val size = Size(SwitchDefaults.trackWidth + SwitchDefaults.edgeInset * 2, height)
    val pane = rememberLiquidGlassPane()
    val glassCtx = rememberGlassContext()
    Canvas(
        modifier
            .then(if (glass) Modifier.liquidGlassPane(pane) else Modifier)
            .size(size.width.dp, size.height.dp)
            .exactSizeDp(size.width, size.height)
            .semantics {
                semanticLabel?.let { contentDescription = it }
                toggleableState = ToggleableState(value)
                stateDescription = if (value) "On" else "Off"
                if (!enabled) disabled()
                if (enabled) onClick { flip(); true }
            }
            .then(gesture)
            .onFocusChanged { st.focused = it.isFocused && inputMode.inputMode == InputMode.Keyboard }
            .onKeyEvent {
                if (enabled && it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.Spacebar)) { flip(); true } else false
            }
            .focusable(enabled),
    ) {
        val d = density
        val on = st.toggle.value.coerceIn(0.0, 1.0).toFloat()
        val lift = st.press.value.toFloat()
        val center = Offset(this.size.width / 2, this.size.height / 2)
        val track = Rect(center, SwitchDefaults.trackWidth * d / 2).let {
            Rect(center.x - SwitchDefaults.trackWidth * d / 2, center.y - SwitchDefaults.trackHeight * d / 2,
                center.x + SwitchDefaults.trackWidth * d / 2, center.y + SwitchDefaults.trackHeight * d / 2)
        }
        val trackColor = if (enabled) lerp(cs.surfaceContainerHighest, cs.primary, on)
        else lerp(cs.surfaceContainerHighest.copy(alpha = 0.12f), cs.onSurface.copy(alpha = 0.12f), on)
        val thumbColor = if (enabled) lerp(cs.outline, cs.onPrimary, on)
        else lerp(cs.onSurface.copy(alpha = 0.38f), cs.surface, on)
        val glassAmount = LensGlass.seen(lift)
        val lens = glass && glassAmount > 0f
        val shadows = if (lens) listOf(BoxShadow(cs.shadow.copy(alpha = 0.2f * glassAmount), Offset(0f, 2f), 6f))
        else if (lift > 0f) listOf(BoxShadow(cs.shadow.copy(alpha = 0.2f * lift), Offset(0f, 2f), 6f))
        else emptyList()
        val thumbFill = if (lens) thumbColor.copy(alpha = thumbColor.alpha * (1 - glassAmount)) else lerp(thumbColor, Colors.White, lift)

        val trackPath = AppShape.full.getOuterPath(track, d)
        drawPath(trackPath, trackColor)

        // The thumb.
        val stretch = sin(PI * on).toFloat()
        val base = Size(THUMB + (MID_THUMB.width - THUMB) * stretch, THUMB + (MID_THUMB.height - THUMB) * stretch)
        val held = Size(HELD_THUMB + HELD_STRETCH.x * stretch, HELD_THUMB + HELD_STRETCH.y * stretch)
        val ts = Size(base.width + (held.width - base.width) * lift, base.height + (held.height - base.height) * lift)
        val along = SwitchDefaults.trackHeight / 2 + (SwitchDefaults.trackWidth - SwitchDefaults.trackHeight) * st.position.value.toFloat()
        val cx = if (rtl) track.right - along * d else track.left + along * d
        val thumbRect = Rect(cx - ts.width * d / 2, track.center.y - ts.height * d / 2, cx + ts.width * d / 2, track.center.y + ts.height * d / 2)
        if (!lens) drawBoxShadows(AppShape.full, thumbRect, shadows)
        else drawLiquidGlass(
            pane, glassCtx, thumbRect, LiquidGlassShape.Corners(com.prismui.foundation.CornerRadii.all(thumbRect.minDimension / 2 / d)),
            LiquidGlassStyle.lens(cs).scale(glassAmount), shadows = shadows,
            // The lens bends the track under it, drawn just before.
            under = { drawPath(trackPath, trackColor) },
        )
        drawPath(AppShape.full.getOuterPath(thumbRect, d), thumbFill)
        if (st.focused) {
            AppShape.full.copyWith(side = focusRingSide(cs, standsOff = true)).paint(this, track)
        }
    }
    @Suppress("UNUSED_EXPRESSION") LaunchedEffect(Unit) {}
}
