package com.prismui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.prismui.animation.AnimationController
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

enum class TooltipTriggerMode { Manual, LongPress, Tap }

/** Flutter's positionDependentBox, in px. */
fun positionDependentBox(
    sizeW: Float, sizeH: Float, childW: Float, childH: Float, target: Offset,
    preferBelow: Boolean, verticalOffset: Float = 0f, margin: Float = 10f,
): Offset {
    val fitsBelow = target.y + verticalOffset + childH <= sizeH - margin
    val fitsAbove = target.y - verticalOffset - childH >= margin
    val below = if (fitsAbove == fitsBelow) preferBelow else fitsBelow
    val y = if (below) min(target.y + verticalOffset, sizeH - margin) else max(target.y - verticalOffset - childH, margin)
    val flexible = sizeW - childW
    val x = if (flexible <= 2 * margin) flexible / 2 else (target.x - childW / 2).coerceIn(margin, flexible - margin)
    return Offset(x, y)
}

/** A short message over a widget, shown by hovering or long pressing it. */
@Composable
fun Tooltip(
    message: String,
    modifier: Modifier = Modifier,
    preferBelow: Boolean = true,
    triggerMode: TooltipTriggerMode = TooltipTriggerMode.LongPress,
    content: @Composable () -> Unit,
) {
    if (message.isEmpty()) {
        ExactBox(modifier) { content() }
        return
    }
    val scope = rememberCoroutineScope()
    val controller = remember { AnimationController(scope, 0.0, 150, 75) }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var showing by remember { mutableStateOf(false) }
    var dismissJob by remember { mutableStateOf<Job?>(null) }
    val longPressTimeout = LocalViewConfiguration.current.longPressTimeoutMillis

    fun show() {
        dismissJob?.cancel()
        showing = true
        controller.forward()
    }

    fun dismiss(after: Long) {
        dismissJob?.cancel()
        dismissJob = scope.launch {
            delay(after)
            controller.reverse().await()
            if (controller.isDismissed) showing = false
        }
    }

    val gestures = Modifier
        .pointerInput(triggerMode) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (triggerMode == TooltipTriggerMode.Manual) return@awaitEachGesture
                var shown = false
                val job = if (triggerMode == TooltipTriggerMode.LongPress) scope.launch {
                    delay(longPressTimeout); show(); shown = true
                } else null
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val c = e.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) break
                }
                job?.cancel()
                if (triggerMode == TooltipTriggerMode.Tap) { show(); shown = true }
                if (shown) dismiss(1500)
            }
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.type == PointerEventType.Enter) show()
                    if (e.type == PointerEventType.Exit) dismiss(100)
                }
            }
        }
    ExactBox(
        modifier
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .then(gestures)
            .semantics { }
    ) { content() }

    if (showing) {
        TooltipPopup(bounds, preferBelow, controller, message)
    }
}

@Composable
private fun TooltipPopup(target: Rect, preferBelow: Boolean, controller: AnimationController, message: String) {
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val provider = remember(target, preferBelow, density) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val o = positionDependentBox(
                    windowSize.width.toFloat(), windowSize.height.toFloat(),
                    popupContentSize.width.toFloat(), popupContentSize.height.toFloat(),
                    target.center, preferBelow, 24f * density, 10f * density,
                )
                return IntOffset(o.x.toInt(), o.y.toInt())
            }
        }
    }
    Popup(popupPositionProvider = provider, properties = PopupProperties(focusable = false, clippingEnabled = false)) {
        Box(Modifier.graphicsLayer { alpha = controller.fvalue }) { TooltipBox(message) }
    }
}

@Composable
private fun TooltipBox(message: String) {
    val dark = Theme.data.brightness == Brightness.Dark
    val style = AppTextStyle.Subheadline.of().copy(
        color = if (dark) Colors.Black else Colors.White,
        fontSize = 14.sp,
    )
    val fill = if (dark) Color(0xE6FFFFFF) else Color(0xE6616161)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Box(
        Modifier
            .defaultMinSize(minHeight = 32.dp)
            .drawBehind { drawPath(AppShape.xs.getOuterPath(Rect(Offset.Zero, size), density), fill) }
            .padding(horizontal = 16.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        DefaultTextStyle(style) { Text(message, style = style) }
    }
}
