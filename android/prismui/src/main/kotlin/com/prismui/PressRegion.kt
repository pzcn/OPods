package com.prismui

import android.view.SoundEffectConstants
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import com.prismui.animation.animateColorTween
import com.prismui.foundation.RoundedSuperellipseBorder
import com.prismui.foundation.ShapeBorder

/** The plain state layer a [PressRegion] paints, resolved by brightness. */
open class StateOverlay(val hovered: Boolean, val pressed: Boolean = false) {
    open fun resolveFor(states: Set<WidgetState>, brightness: Brightness): Color? {
        val dark = brightness == Brightness.Dark
        if (pressed && WidgetState.Pressed in states) return if (dark) Color(0x40CCCCCC) else Color(0x66BCBCBC)
        if (WidgetState.Focused in states) return if (dark) Color(0x1FFFFFFF) else Color(0x1F000000)
        if (hovered && WidgetState.Hovered in states) return if (dark) Color(0x0AFFFFFF) else Color(0x0A000000)
        return null
    }

    companion object {
        /** Shows keyboard and remote focus only. */
        val focusOverlay = StateOverlay(hovered = false)

        /** Shows a hover and keyboard focus. */
        val hoverOverlay = StateOverlay(hovered = true)

        /** [hoverOverlay] with a press too. */
        val pressOverlay = StateOverlay(hovered = true, pressed = true)
    }
}

/**
 * Makes content pressable: tap, hover, focus and keyboard activation, with
 * the plain state layer [overlay] paints over [fill] inside [shape].
 */
@Composable
fun PressRegion(
    modifier: Modifier = Modifier,
    onTap: (() -> Unit)? = null,
    onHover: ((Boolean) -> Unit)? = null,
    /** Hears whether a press is down, as long as [overlay] would show it. A region removed while pressed reports the release as the tree unmounts it. */
    onPressChange: ((Boolean) -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    shape: ShapeBorder? = null,
    fill: Color? = null,
    overlay: StateOverlay? = null,
    hoverColor: Color? = null,
    canRequestFocus: Boolean = true,
    excludeFromSemantics: Boolean = false,
    content: @Composable () -> Unit,
) {
    val enabled = onTap != null
    var states by remember { mutableStateOf(emptySet<WidgetState>()) }
    val view = LocalView.current
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnPressChange by rememberUpdatedState(onPressChange)
    val currentOnHover by rememberUpdatedState(onHover)
    val brightness = Theme.brightness
    val density = LocalDensity.current.density
    val inputMode = LocalInputModeManager.current

    fun set(s: WidgetState, on: Boolean) {
        val next = if (on) states + s else states - s
        if (next == states) return
        states = next
        if (s == WidgetState.Pressed) currentOnPressChange?.invoke(on)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            if (WidgetState.Pressed in states) currentOnPressChange?.invoke(false)
        }
    }
    fun setPressed(p: Boolean) = set(WidgetState.Pressed, p)
    fun activate() {
        view.playSoundEffect(SoundEffectConstants.CLICK)
        currentOnTap?.invoke()
    }

    val resolvedShape = shape ?: RoundedSuperellipseBorder()
    val overlayColor = run {
        if (hoverColor != null && states == setOf(WidgetState.Hovered)) hoverColor
        else overlay?.resolveFor(states, brightness)
    }
    val animated = if (overlay != null) animateColorTween(overlayColor ?: Color(0x00000000), 50).value else null

    val slop = LocalViewConfiguration.current.touchSlop
    val gestures = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            setPressed(true)
            var canceled = false
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Main)
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                if (c.isConsumed || (c.position - down.position).getDistance() > slop) { canceled = true; break }
                if (!c.pressed) { c.consume(); break }
            }
            setPressed(false)
            if (!canceled) activate()
        }
    }
    val hover = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Main)
                if (e.type == PointerEventType.Enter) { set(WidgetState.Hovered, true); currentOnHover?.invoke(true) }
                if (e.type == PointerEventType.Exit) { set(WidgetState.Hovered, false); currentOnHover?.invoke(false) }
            }
        }
    }
    val focus = if (!canRequestFocus) Modifier else Modifier
        .onFocusChanged {
            val f = it.isFocused && inputMode.inputMode == InputMode.Keyboard
            set(WidgetState.Focused, f)
            onFocusChange?.invoke(it.isFocused)
        }
        .onKeyEvent {
            if (enabled && it.type == KeyEventType.KeyUp && (it.key == Key.Enter || it.key == Key.Spacebar)) { activate(); true } else false
        }
        .focusable(enabled)
    val semantics = if (excludeFromSemantics || !enabled) Modifier else Modifier.semantics { onClick { activate(); true } }
    val paint = Modifier.drawWithContent {
        val rect = Rect(Offset.Zero, size)
        if (fill != null) drawPath(resolvedShape.getOuterPath(rect, density), fill)
        drawContent()
        if (animated != null && animated.alpha > 0f) drawPath(resolvedShape.getOuterPath(rect, density), animated)
    }
    ExactBox(modifier.then(semantics).then(gestures).then(hover).then(focus).then(paint)) {
        content()
    }
}
